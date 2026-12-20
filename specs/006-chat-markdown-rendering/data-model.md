# Data Model: AI 回复 Markdown 富文本渲染

**Feature**: `specs/006-chat-markdown-rendering/spec.md` | **Date**: 2026-12-20

本特性不新增持久化表、不修改 Room schema 或消息存储格式。数据模型仅描述运行时由 AI 消息原始
文本派生的解析结构（AST）、渲染模型与样式 token。

## 1. 数据流与边界

```text
Message.content（原始字符串，持久化不变）
        │  MarkdownParser.parse(content)
        ▼
MarkdownDocument（不可变 AST，块级 + 行内）
        │  MarkdownRenderModelBuilder.build(document, style)
        ▼
List<MarkdownRenderBlock>（渲染模型，含 AnnotatedString 与语义样式）
        │  MarkdownContent composable
        ▼
Compose 界面（Text / Row / Column / Surface / HorizontalDivider 等）
```

- 仅 `MessageRole.ASSISTANT` 的消息进入该流程；`MessageRole.USER` 直接原文显示。
- 渲染流程无副作用、不修改 `Message.content`、不持久化 AST/渲染模型、不发起网络请求。
- 同一输入字符串 + 同一主题 token 必然产生相同渲染模型（确定性）。

## 2. 解析 AST（`ui/chat/markdown/MarkdownModels.kt`）

### 2.1 `MarkdownDocument`

| 字段 | 类型 | 说明 |
|---|---|---|
| blocks | `List<MarkdownBlock>` | 按原文顺序排列的块级元素 |

### 2.2 `MarkdownBlock`（sealed interface）

| 变体 | 字段 | 规则 |
|---|---|---|
| `Heading` | `level: Int`（1..6）, `content: List<MarkdownInline>` | 行首最多 3 空格 + `#`×level + 空白；`##标题` 不识别；移除行尾可选闭合 `#` |
| `Paragraph` | `content: List<MarkdownInline>` | 连续普通行；行间以 `Inline.LineBreak` 分隔；空行分段 |
| `ListBlock` | `items: List<ListItem>` | 连续列表项；`ListItem(level: Int, ordered: Boolean, number: Int?, content: List<MarkdownInline>)`；无序标记 `-`/`*`/`+`，有序 `N.`/`N)`；`level = 缩进列数 / 2 + 1`（顶层 0 列为 1，每 2 个空格增加一级）；续行并入上一项 `content` |
| `BlockQuote` | `blocks: List<MarkdownBlock>` | 连续 `>` 行去掉一层引用前缀后递归解析；支持嵌套引用 |
| `CodeBlock` | `language: String?`, `code: String` | 围栏 `` ``` `` 或 `~~~`（≥3）；内容逐字保留、保留内部换行；未闭合时到输入末尾视为代码块内容 |
| `HorizontalRule` | — | 仅由 ≥3 个相同的 `-`/`*`/`_` 与空白组成（最多 3 前导空格）；优先于无序列表识别 |

### 2.3 `MarkdownInline`（sealed interface）

| 变体 | 字段 | 规则 |
|---|---|---|
| `Text` | `text: String` | 普通文本；转义字符合并为字面文本；未匹配定界符按字面保留 |
| `Emphasis` | `children: List<MarkdownInline>`, `bold: Boolean`, `italic: Boolean`, `strikethrough: Boolean` | `**`/`__` 加粗；`*`/`_` 斜体；`***`/`___` 加粗斜体；`~~` 删除线；`_` 不作用于单词内部 |
| `InlineCode` | `code: String` | 一个或多个反引号包裹；内容逐字保留，不解析内部其他格式；未闭合回退为字面文本 |
| `Link` | `label: List<MarkdownInline>`, `destination: String` | `[label](destination)`；`destination` 不含空白与未转义 `)`；空目标/未配对括号回退为字面文本 |
| `LineBreak` | — | 段落内换行 |

**解析校验与确定性规则**:
- 输入为空字符串 → `MarkdownDocument(emptyList())`。
- 任意输入字符串都必须返回结果，不得抛出未捕获异常；解析失败/无法匹配的语法一律以 `Text`
  保留其原始字符（FR-004、FR-010）。
- 解析器不做任何网络/资源访问；不识别 Markdown 图片、表格、原始 HTML 为富文本节点，均按普通
  文本处理（FR-017）。
- 未闭合语法（流式常见）：强调定界符按字面 `Text`；围栏代码块到输入末尾；链接按字面文本。
  标记闭合后，同一解析规则自然转为对应 AST（FR-019）。

## 3. 渲染模型（`ui/chat/markdown/MarkdownRenderModel.kt`）

`MarkdownRenderBlock`（sealed interface，仅内存呈现模型，不持久化）：

| 变体 | 字段 | 含义 |
|---|---|---|
| `Heading` | `level: Int`, `text: AnnotatedString`, `semanticStyle: MarkdownSemanticStyle` | 标题；`text` 已应用加粗 + `markdownHeadingColor` + 行内 SpanStyle |
| `Paragraph` | `text: AnnotatedString` | 段落正文（含行内 SpanStyle） |
| `ListBlock` | `items: List<RenderListItem>`；`RenderListItem(level, marker: String, text: AnnotatedString)` | `marker` 为 `•` 或 `N.`（已移除原始 `-`/`*`/`+`/`1.` 标记） |
| `BlockQuote` | `blocks: List<MarkdownRenderBlock>` | 引用容器内的子渲染块 |
| `CodeBlock` | `language: String?`, `code: String` | 代码块原文（不解析行内格式） |
| `HorizontalRule` | — | 分隔线 |

`MarkdownSemanticStyle`（用于 JVM 测试断言与渲染层映射的语义枚举）：
`HEADING(level)`、`BODY`、`LIST_MARKER`、`QUOTE`、`CODE_BLOCK`、`DIVIDER`。

**行内样式映射**（构建 `AnnotatedString` 时写入 `SpanStyle`）：
- 加粗 → `fontWeight = FontWeight.Bold`；斜体 → `fontStyle = FontStyle.Italic`；
  删除线 → `textDecoration = TextDecoration.LineThrough`；组合时合并属性。
- 行内代码 → `fontFamily = FontFamily.Monospace` + `background = markdownInlineCodeBackground`；
  其文字不回退/不丢失。标题内的行内代码保持标题蓝色作为前景色。
- 链接 → `color = markdownLinkColor` + `textDecoration = TextDecoration.Underline`；仅样式呈现，
  不生成可跳转动作、不访问目标地址。
- 标题基础样式：所有层级 `fontWeight = FontWeight.Bold`、`color = markdownHeadingColor`，
  覆盖其内部行内文本（行内代码背景可保留，前景仍为标题蓝色）；层级仅通过字体排版样式区分
  （H1 最大 → H6 最小，见 `contracts/markdown-rendering-contract.md` 样式表）。
- 原始定界符（`#`、`**`、`*`、`~~`、反引号、`>`、列表标记、围栏）不得作为文字进入 `text`；
  仅未闭合/未识别的语法按规则保留字面文本。

## 4. 样式 Token 扩展（`ui/theme/`）

`MarkdownPalette`（集中色板文件，唯一允许显式十六进制蓝色的主题文件）：

| Token | 浅色主题 | 深色主题 | 约束 |
|---|---|---|---|
| `headingBlue` | `#0B57D0` | `#8AB4F8` | 蓝色（蓝通道明显高于红/绿）；与 AI 气泡背景对比度 ≥ 4.5:1 |
| `linkBlue` | 同 `headingBlue` | 同 `headingBlue` | 与 AI 气泡背景对比度 ≥ 4.5:1 |

`ChatVisualTokens` 新增字段（由 `buildChatVisualTokens` 按 `colorScheme` 是否为深色选择色板，
或由 `SpeckTestTheme` 显式传入 `darkTheme` 计算）：

| 字段 | 来源 | 用途 |
|---|---|---|
| `markdownHeadingColor` | `MarkdownPalette.headingBlue(dark)` | 标题及标题内文本 |
| `markdownLinkColor` | `MarkdownPalette.linkBlue(dark)` | 链接文字与下划线 |
| `markdownInlineCodeBackground` | `colorScheme.surfaceContainerHighest` | 行内代码背景 |
| `markdownCodeBlockBackground` | `colorScheme.surfaceContainerHighest` | 代码块容器背景 |
| `markdownQuoteBarColor` | `colorScheme.outlineVariant` | 引用竖条 |
| `markdownDividerColor` | `colorScheme.outlineVariant` | 分隔线 |
| `markdownListMarkerColor` | `colorScheme.onSurfaceVariant` | 列表项目符号/序号 |

**校验**:
- `ThemeTokensTest` 断言两份主题下 `markdownHeadingColor`/`markdownLinkColor` 蓝通道 > 红通道且
  > 绿通道，浅/深不由同一色值，且与 `aiBubbleContainer` 对比度 ≥ 4.5:1。
- `uiSourcesContainNoHardcodedColorValues` 继续扫描 `ui/` 全部 `.kt`，仅白名单
  `ui/theme/MarkdownPalette.kt`；其余组件不得出现颜色字面量。

## 5. 渲染与布局规则

| 块级/元素 | 排版规则 |
|---|---|
| Heading H1–H6 | `headlineSmall` / `titleLarge` / `titleMedium` / `titleSmall` / `titleSmall` / `bodyLarge`（均覆盖 `FontWeight.Bold` 与蓝色）；垂直间距 4dp（顶部）/2dp（底部）；自动换行 |
| Paragraph | `bodyLarge`，正文色 `aiBubbleContent`；块间垂直间距 6dp；自动换行 |
| ListBlock | `Column`；每项 `Row` 起始内边距 `(level - 1) * 16dp`；marker 最小宽度 16dp（`markdownListMarkerColor`），内容 `bodyLarge` 自动换行；项间 2dp 间距 |
| BlockQuote | `Row`：3dp 竖条（`markdownQuoteBarColor`）+ 8dp 内边距 + 递归渲染子块；整体左侧缩进 4dp |
| CodeBlock | `Surface(color = markdownCodeBlockBackground, shape = RoundedCornerShape(8.dp))` 内 8dp padding；`Text(fontFamily = Monospace, style = bodyMedium)` 不自动换行，外层 `horizontalScroll`；长内容可横向查看 |
| HorizontalRule | `HorizontalDivider(color = markdownDividerColor)`，上下留 4dp 间距 |
| InlineCode | 背景 `markdownInlineCodeBackground`、等宽字体；无独立 padding（SpanStyle 限制），可读性由背景色保证 |
| Link | 蓝色 + 下划线；不可点击跳转（无 Intent/网络） |
| 用户消息 | 保持现有 `Text(message.content)` 纯文本，不经过解析器 |

## 6. 流式状态与一致性

```text
流式增量内容 s1 ⊂ s2 ⊂ ... ⊂ sn
  每次收到新内容：parse(s_i) → build(s_i, tokens) → 只重绘当前消息气泡
  任意 i：已到达文字不丢失、不重复、不回退；未闭合标记按字面显示
  最终：parse(sn) 的结果与流式结束时最后一次渲染模型一致
```

- 渲染模型构建是纯函数；`remember(message.content) { ... }` 对相同内容复用结果。
- 状态（GENERATING / COMPLETED / STOPPED / FAILED / INTERRUPTED）不改变解析与样式规则，只影响
  气泡外层状态行与可重试入口；非空内容在任意状态下均以富文本渲染。
- 消息内容为空（SENDING 占位）不显示气泡，与既有行为一致。

## 7. 持久化与兼容

- 不新增/修改 Room 表、`MessageEntity`、`Message` 领域模型或数据库 schema。
- 所有已保存的 Markdown 文本无需迁移，在读取/展示时按同一规则渲染。
- 纯文本历史消息解析为单段落普通文本，显示与原实现一致。
