# Contract: Markdown 解析、渲染与界面接入

**Feature**: `specs/006-chat-markdown-rendering/spec.md` | **Date**: 2026-12-20

本契约定义 Markdown 解析/渲染模块的边界、界面接入方式、语法与样式契约。语法 AST 字段与样式
token 详见 `data-model.md`；本文件聚焦模块接口与可验证行为。

## 1. 模块接口（纯 Kotlin，可 JVM 单测）

### 1.1 解析器

```kotlin
object MarkdownParser {
    fun parse(source: String): MarkdownDocument
}
```
- 输入任意字符串，输出不可变 `MarkdownDocument`；空串返回空块列表。
- 纯函数、无副作用、无 I/O、无网络、无线程切换；不得抛出未捕获异常。
- 同输入必然产生相同 AST；流式未闭合语法按字面文本回退，闭合后自然转为对应节点。
- 解析规则与语法优先级见 `data-model.md` §2 与 `research.md` R-2（围栏代码块 > 引用 > 分隔线 >
  列表 > 标题 > 段落；行内：转义 > 行内代码 > 强调/删除线 > 链接 > 普通文本）。

### 1.2 渲染模型构建器

```kotlin
object MarkdownRenderModelBuilder {
    fun build(
        document: MarkdownDocument,
        tokens: ChatVisualTokens,
    ): List<MarkdownRenderBlock>
}
```
- 纯函数，将 AST 映射为 `List<MarkdownRenderBlock>`（见 `data-model.md` §3）。
- 标题：`AnnotatedString` 文字必须应用 `FontWeight.Bold` 与 `tokens.markdownHeadingColor`；
  层级通过 `MarkdownRenderBlock.Heading.level` 表达（渲染层映射排版样式）。
- 行内强调/删除线/行内代码/链接写入对应 `SpanStyle`（加粗、斜体、删除线、等宽+背景、链接蓝色
  下划线）；已支持的定界符不得出现在 `AnnotatedString.text` 中。
- 列表项 `marker` 为 `•` 或 `N.`；`level` 保留解析缩进层级。
- 围栏代码块、引用子块、分隔线按对应渲染块输出；代码块 `code` 与解析输入逐字一致（仅不含围栏
  与语言标识行）。
- 链接仅样式呈现：不得包含点击动作、Intent 或网络访问。

### 1.3 界面接入

```kotlin
@Composable
fun MarkdownContent(
    content: String,
    tokens: ChatVisualTokens,
    modifier: Modifier = Modifier,
)
```
- 仅 `MessageRole.ASSISTANT` 消息使用 `MarkdownContent` 渲染（`ChatScreen.kt` 的 `MessageBubble`
  中当 `!isUser && showBubble` 时替换原 `Text(message.content)`）；`MessageRole.USER` 仍使用
  纯文本 `Text` 展示原始输入。
- 解析与渲染模型构建在组合内按内容缓存（同内容复用）；流式内容变化时仅当前气泡重算。
- 意外异常兜底：若解析/模型构建抛出非预期异常，退化为纯文本显示当前 `content`，不丢失文字、
  不崩溃；不记录消息原文到日志。
- 保持既有气泡契约：`Surface` 容器颜色/圆角、80% 最大宽度、左右对齐、padding、状态行
  （生成中/已停止/失败/已中断/重试）、自动滚动与 `message_bubble_{id}` 等 testTag 均不变。
- 所有状态（GENERATING/COMPLETED/STOPPED/FAILED/INTERRUPTED）中内容非空的 AI 消息均渲染为
  富文本；空内容占位不显示气泡（沿用现有行为）。

## 2. 语法契约（可测要点）

完整规则见 `data-model.md` §2；关键行为：

| 输入示例 | 预期解析/显示 |
|---|---|
| `## 一、整体特点` | `Heading(level=2, [Text("一、整体特点")])`；渲染为加粗蓝色，不显示 `##` |
| `# 标题` / `###### 标题` | 对应 level 1..6；全部加粗蓝色，层级有字号/视觉差异 |
| `**偏咸鲜**` | `Emphasis(bold=true, [Text("偏咸鲜")])`；粗体，不显示 `**` |
| `*斜体*` / `***加粗斜体***` | 斜体 / 粗斜体组合；定界符不显示 |
| `~~删除~~` | `Emphasis(strikethrough=true)`；删除线，不显示 `~~` |
| `` `code` `` | `InlineCode("code")`；等宽+背景，不显示反引号，内部不解析格式 |
| ```` ```kotlin\n## x **y**\n``` ```` | `CodeBlock(language="kotlin", code="## x **y**")`；内部字面保留，不解析标题/加粗 |
| `- 项1\n- 项2` / `1. 项` | `ListBlock`，marker `•` 或 `1.`，原始标记不显示；嵌套缩进层级可辨 |
| `> 引用 **重点**` | `BlockQuote` 内段落含加粗；`>` 不显示 |
| `---`（单独成行） | `HorizontalRule`；不显示原始连字符 |
| `[文字](https://example.com)` | `Link(label=[Text("文字")], destination=...)`；显示“文字”蓝+下划线，不显示 `[]()`，不自动访问 |
| `C#`、`##标题`、`snake_case` | 普通文本，不误识别/不丢字 |
| `\*literal\*` | 字面 `*literal*`，不触发斜体 |
| `**未闭合`（流式中间态） | 字面显示 `**未闭合`，文字不丢失；收到闭合 `**` 后转为加粗 |
| `<b>raw</b>`、`![alt](x)` | 普通文本原样显示文字内容；不执行 HTML、不加载图片/网络 |

## 3. 样式契约

样式数值与 token 见 `data-model.md` §4/§5，关键约束：
- 标题：`FontWeight.Bold` + `tokens.markdownHeadingColor`（蓝色）；层级字号 H1 > H2 > H3 > H4 ≥ H5 ≥ H6，
  全部保持加粗蓝色。
- 正文：`MaterialTheme.typography.bodyLarge`、颜色 `tokens.aiBubbleContent`（保持既有气泡正文色）。
- 行内代码：等宽 + `tokens.markdownInlineCodeBackground`；代码块：块级容器 + 相同背景 + 等宽 +
  横向滚动。
- 引用竖条与分隔线：`markdownQuoteBarColor`/`markdownDividerColor`；列表 marker：
  `markdownListMarkerColor`。
- 链接：`tokens.markdownLinkColor` + 下划线。
- 浅色/深色标题蓝来自 `MarkdownPalette`；与 `aiBubbleContainer` 对比度 ≥ 4.5:1；蓝通道明显高于
  红/绿通道。
- UI 组件中不得出现颜色字面量；`ThemeTokensTest.uiSourcesContainNoHardcodedColorValues` 仅允许
  `ui/theme/MarkdownPalette.kt` 集中色板文件。

## 4. 流式与性能契约

- 对任意分片序列 `s1 ⊂ s2 ⊂ ... ⊂ sn`，每一步解析只依赖当前字符串；最终模型与一次解析 `sn`
  完全一致。
- 流式增量不改变消息顺序、不触发消息重复/回退；渲染解析不能用阻塞或其他方式影响既有发送、
  停止、重试、历史面板与上下文压缩行为。
- 解析与模型构建为线性扫描；界面按内容缓存；不新增后台线程/网络请求。

## 5. 数据与日志约束

- `Message.content`、Room 数据库、DataStore 与领域模型不因本特性修改；不新增 schema 迁移。
- 不记录消息原文、解析结果或链接目标到日志；如发生渲染兜底，仅可按现有脱敏规范记录不含内容的
  元数据（如错误类型，且不得包含原文）。
- 不新增依赖；不引入 WebView、图片加载或网络组件。
