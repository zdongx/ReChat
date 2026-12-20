# Implementation Plan: AI 回复 Markdown 富文本渲染

**Branch**: `006-chat-markdown-rendering` | **Date**: 2026-12-20 | **Spec**: [spec.md](./spec.md)

## Summary

为 AI 回复消息增加 Markdown 富文本渲染：AI 回复中的 `#`/`##` 段落标题显示为加粗蓝色文字并隐藏
标记；`**文本**`、`*斜体*` 等强调语法转为对应字形效果；常见列表、引用、行内代码、围栏代码块、
分隔线与链接按排版呈现；流式生成过程中增量稳定显示；用户消息保持纯文本；原始消息内容与持久化
数据不变。

技术方案：
- 不引入新依赖，在 `ui/chat/markdown/` 新增纯 Kotlin 解析器 `MarkdownParser` 与不可变 AST
  `MarkdownDocument`（块级/行内节点），以及纯函数 `MarkdownRenderModelBuilder` 生成包含
  `AnnotatedString` 与语义样式的渲染模型，均可在 JVM 单元测试中直接验证。
- 新增 `ui/chat/markdown/MarkdownContent.kt` Compose 渲染器：按块映射为 `Text`/列表 `Row`/
  引用/代码块容器/分隔线；标题统一使用 `FontWeight.Bold` + 新增蓝色 token；文本跟随
  `MaterialTheme.typography` 与动态字号。
- 在 `ui/theme/MarkdownPalette.kt` 集中定义浅色/深色标题蓝（`#0B57D0` / `#8AB4F8`），扩展
  `ChatVisualTokens` 增加 Markdown 样式颜色字段；`ThemeTokensTest` 增加蓝色色相/对比度断言，
  并仅将集中色板加入硬编码颜色扫描白名单。
- `ChatScreen.kt` 的 `MessageBubble` 仅对 AI 消息在内容非空时以 `MarkdownContent` 替换原纯文本
  `Text`；气泡容器、宽度/对齐/状态行/重试/tag、自动滚动、流式与上下文压缩行为保持不变。
- 验证遵循宪法 v2.0.0：仅新增/更新 JVM 单元测试（解析器、渲染模型、主题 token），界面效果通过
  模拟器人工验收（`quickstart.md`）。

## Technical Context

**Language/Version**: Kotlin 2.0.21（JVM 17）；新增纯 Kotlin 解析/模型代码与 Compose 渲染代码

**Primary Dependencies**: 沿用现有锁定版本，不新增任何依赖：Jetpack Compose（Compose BOM
2024.12.01 / Material3）、lifecycle-viewmodel-compose 2.8.7、kotlinx-coroutines 1.9.0 等；
不引入 Markdown 第三方库、WebView、图片加载库或网络库。

**Storage**: 不涉及变更；不修改 Room schema、`MessageEntity`、`Message` 领域模型、DataStore 或
历史数据格式；渲染仅作用于展示层，原始消息内容原样保存与恢复。

**Testing**:
- 既有 JUnit 4.13.2 + kotlinx-coroutines-test 1.9.0（JVM 单元测试）；
- 新增 `MarkdownParserTest`、`MarkdownRenderModelTest`（JVM 纯函数测试），更新 `ThemeTokensTest`
  （蓝色 token 角色/色相/浅深对比度、颜色扫描白名单）；既有全部 JVM 单元测试作为回归门禁；
- 遵循测试优先：先写失败 JVM 测试并观察失败，再实现生产代码；界面通过模拟器人工验收
  （`quickstart.md`）。

**Target Platform**: Android 手机应用；`minSdk 26`、`targetSdk 35`、`compileSdk 35`；支持系统
浅色/深色主题与 100%–200% 动态字号；仅竖屏手机形态

**Project Type**: Android 单模块移动应用（`app/`）；本特性集中在 `ui/chat/markdown/`、
`ui/theme/`、`ui/chat/ChatScreen.kt` 与对应 JVM 测试

**Performance Goals**:
- `MarkdownParser`/`MarkdownRenderModelBuilder` 线性扫描（O(n)），长消息（≥ 10,000 字符）解析与
  模型构建无超时、无异常、内容完整；
- 流式回复过程中增量内容追加保持界面可滚动、可输入、可停止（SC-007）；
- 历史消息内容不变时复用缓存解析结果，不重复计算；
- 无新增网络请求、后台线程或阻塞式 I/O。

**Constraints**:
- 仅 AI 消息渲染 Markdown；用户消息保持纯文本原文（FR-001）；
- 原始消息内容/存储/顺序/状态与历史 100% 不变，不修改 Room schema（FR-002、FR-003）；
- 支持语法范围固定为：1–6 级 ATX 标题、加粗/斜体/组合、删除线、行内代码、围栏代码块、
  无序/有序及嵌套列表、引用、分隔线、行内链接；其余语法与未知/畸形输入按普通文本保留
  （FR-004~FR-017）；
- 标题全部加粗 + 蓝色且层级可区分；蓝色在浅/深主题与 AI 气泡背景对比度 ≥ 4.5:1（FR-005、
  FR-006、FR-022）；
- 流式未闭合标记不丢字、不重复、不回退，最终渲染与完整内容解析一致（FR-018~FR-020）；
- 不执行原始 HTML、不加载图片或远程资源、链接不自动跳转（FR-016、FR-017）；
- 既有消息气泡行为、流式/停止/重试/历史/上下文压缩/主题/动态字号不回归（FR-021、FR-023、
  FR-024）；
- 不新增依赖、不新增权限、不记录消息原文到日志（宪法 III/IV/V）。

**Scale/Scope**: 单用户本地应用；现有会话/消息规模不变；新增约 5 个生产文件（解析模型、
解析器、渲染模型、渲染 Composable、Markdown 色板）与 2 个新 JVM 测试文件 + 1 个测试更新；
不涉及数据迁移与模型协议变更。

**Key Dependency Versions**: 无新增或升级依赖，全部沿用 `gradle/libs.versions.toml` 既有锁定
版本。

**Compatibility**:
- 无持久化/schema/接口不兼容变更；既有纯文本消息解析为普通段落，展示与原实现一致；
- 应用版本遵循 SemVer；本特性无需主版本递增。

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| 原则/约束 | 结论 | 计划中的落实方式 |
|---|---|---|
| I. 规格驱动开发 | PASS | 设计严格映射 `spec.md` FR-001~FR-024 与 SC-001~SC-010；支持语法范围与不做的范围（表格/图片/HTML）在规格与 `research.md` 明确；`spec.md`/`plan.md`/`tasks.md` 与代码同变更同步。 |
| II. 测试优先（不可协商） | PASS | 按宪法 v2.0.0 仅使用 JVM 单元测试：先写失败的 `MarkdownParserTest`、`MarkdownRenderModelTest`、`ThemeTokensTest` 更新，观察失败后实现；既有 JVM 测试作为回归门禁；界面由 `quickstart.md` 人工验收。 |
| III. 简洁性 | PASS | 不新增依赖（拒绝第三方 Markdown 库/WebView）；AST + 渲染模型 + 薄 Composable 的最小分层；支持语法限定为明确子集；无投机扩展点；集中色板仅一个文件。 |
| IV. 可观测性 | PASS | 解析器对任意输入确定性返回不抛异常；渲染意外异常时退化为纯文本并保持内容可见；不记录消息原文/解析结果/链接目标，符合脱敏日志约束。 |
| V. 版本与兼容性 | PASS | 不修改依赖版本、不修改数据库/接口契约；历史纯文本与 Markdown 数据均无需迁移；遵循 SemVer。 |
| VI. Kotlin 与 MVI 架构 | PASS | 解析/渲染为纯 Kotlin 函数，无副作用；界面仍由不可变 `ChatUiState` 驱动，渲染仅为状态→视图的纯展示派生，不新增状态源或 ViewModel 业务逻辑；Compose 组件保持单向数据流。 |
| VII. 流式响应与多轮对话 | PASS | 流式追加内容仍由既有状态流驱动；解析/渲染对当前内容确定计算，不改变增量顺序、不求值阻塞；未闭合标记安全回退并在闭合后生效；停止/重试/历史切换保持一致；既有流式状态机与上下文压缩不受影响。 |
| 附加约束：Android + Kotlin/MVI/流式 | PASS | 保持 Android 单模块、Kotlin、MVI 与流式响应；无偏离。 |
| 附加约束：密钥不入库/不泄露 | PASS | 不触碰 `local.properties`、BuildConfig、网络层；无新增配置或密钥处理。 |
| 附加约束：对话数据隐私 | PASS | 渲染仅本地内存计算；不新增网络请求/权限/日志内容；链接不自动访问。 |
| 附加约束：生成文件不手改 | PASS | 不修改生成文件或 Room schema。 |
| 附加约束：偏离需记录 | PASS | 无宪法 MUST 类规则偏离；无 `Complexity Tracking` 记录项。 |

**Phase 0 gate**: PASS（无 NEEDS CLARIFICATION；技术选型与语法边界见 `research.md`）。
**Post-Phase 1 re-check**: PASS（`data-model.md`、`contracts/markdown-rendering-contract.md`、
`quickstart.md` 与上述原则一致，无新增偏离）。

## Project Structure

### Documentation (this feature)

```text
specs/006-chat-markdown-rendering/
├── plan.md                                   # This file (/speckit-plan command output)
├── research.md                               # Phase 0 output
├── data-model.md                             # Phase 1 output
├── quickstart.md                             # Phase 1 output
├── contracts/
│   └── markdown-rendering-contract.md        # 解析/渲染模型/界面接入契约
├── checklists/
│   └── requirements.md                       # 规格质量检查清单
└── tasks.md                                  # Phase 2 output (/speckit-tasks command - NOT created here)
```

### Source Code (repository root)

```text
app/
└── src/
    ├── main/kotlin/com/specktest/chat/
    │   ├── ui/
    │   │   ├── theme/
    │   │   │   ├── MarkdownPalette.kt       # 新增：集中定义浅/深标题蓝与链接蓝
    │   │   │   ├── ChatVisualTokens.kt      # 更新：增加 Markdown 样式颜色 token
    │   │   │   └── Theme.kt                 # 更新：按浅/深主题注入 Markdown 色板
    │   │   └── chat/
    │   │       ├── ChatScreen.kt            # 更新：AI 消息气泡使用 MarkdownContent 渲染
    │   │       └── markdown/
    │   │           ├── MarkdownModels.kt    # 新增：AST（MarkdownDocument/Block/Inline）
    │   │           ├── MarkdownParser.kt    # 新增：纯 Kotlin 线性解析器
    │   │           ├── MarkdownRenderModel.kt # 新增：渲染模型 + AnnotatedString/SpanStyle 构建
    │   │           └── MarkdownContent.kt   # 新增：Compose 富文本渲染 Composable
    └── test/kotlin/com/specktest/chat/
        └── ui/
            ├── theme/
            │   └── ThemeTokensTest.kt       # 更新：蓝色 token 断言/对比度/色板白名单
            └── chat/
                └── markdown/
                    ├── MarkdownParserTest.kt      # 新增：块级/行内/边界/流式/长输入
                    └── MarkdownRenderModelTest.kt # 新增：标题/加粗/列表/代码/链接样式模型
```

**Structure Decision**: 保持单 `app` 模块与既有 `ui/theme`、`ui/chat` 分层。Markdown 模块作为
`ui/chat/markdown` 内的纯逻辑 + 薄渲染组件，避免与 ViewModel/Repository 耦合；数据与网络层不变。

## 实现要点

1. **主题色板与 Token**（FR-005、FR-022）
   - 新增 `ui/theme/MarkdownPalette.kt`：浅色蓝 `#0B57D0`、深色蓝 `#8AB4F8`，提供按深色主题选择
     的入口；
   - `ChatVisualTokens` 新增 `markdownHeadingColor`、`markdownLinkColor`、
     `markdownInlineCodeBackground`、`markdownCodeBlockBackground`、`markdownQuoteBarColor`、
     `markdownDividerColor`、`markdownListMarkerColor`；`buildChatVisualTokens` 结合色板与
     `colorScheme` 角色填充；`Theme.kt` 传递深色状态；
   - 更新 `ThemeTokensTest`：断言 token 角色、蓝色色相（蓝通道 > 红/绿）、浅/深标题蓝不同、
     标题/链接蓝与 `aiBubbleContainer` 对比度 ≥ 4.5:1；硬编码颜色扫描仅白名单
     `MarkdownPalette.kt`，其余 UI 源码保持零字面量。
2. **AST 与解析器**（FR-004~FR-017、FR-019）
   - `MarkdownModels.kt` 定义 `MarkdownDocument`、`MarkdownBlock`（Heading/Paragraph/ListBlock/
     BlockQuote/CodeBlock/HorizontalRule）、`ListItem`、`MarkdownInline`（Text/Emphasis/InlineCode/
     Link/LineBreak）；
   - `MarkdownParser.parse`：规范化换行 → 行级块解析（围栏代码块、空行、引用递归、分隔线、列表
     含续行/缩进层级、ATX 标题、段落合并）→ 行内扫描（转义、行内代码、强调/删除线/组合、链接、
     普通文本）；优先级与未闭合回退按 `research.md` R-2/R-3；所有输入确定性返回、不抛异常；
     不支持语法（HTML/图片/表格）按普通文本保留。
3. **渲染模型构建**（FR-005~FR-017）
   - `MarkdownRenderModel.kt`：`MarkdownSemanticStyle`、`MarkdownRenderBlock`、
     `RenderListItem`、`MarkdownRenderModelBuilder.build(document, tokens)`；
   - 行内 SpanStyle：加粗/斜体/删除线合并、行内代码等宽+背景、链接蓝+下划线；标题基础 SpanStyle
     为加粗 + `markdownHeadingColor`（层级记录在块 field）；定界符不进入文本；列表 marker
     转换为 `•`/`N.`；代码块保留字面内容。
4. **Compose 渲染与接入**（FR-001~FR-003、FR-020~FR-024）
   - `MarkdownContent(content, tokens, modifier)`：`remember(content)` 构建渲染模型（构建异常时
     捕获并退化为 `Text(content)`，不记录内容）；遍历块渲染标题（按 level 映射 typography，
     强制加粗蓝色）、段落、列表（缩进/项目符号）、引用（竖条+子块）、代码块（背景容器+等宽+
     横向滚动）、分隔线；
   - `ChatScreen.kt` `MessageBubble`：仅 `!isUser && showBubble` 使用 `MarkdownContent`；用户消息
     保持 `Text(message.content)`；保持现有气泡容器、布局、状态行、重试按钮与 testTags 不变；
     支撑全部 AI 消息状态（GENERATING/COMPLETED/STOPPED/FAILED/INTERRUPTED）非空内容渲染。
5. **流式与性能**（FR-018~FR-021、SC-005、SC-007）
   - 同一解析器处理任意中间态字符串；未闭合标记按字面回退，闭合后收敛为最终模型；
   - 渲染模型按内容缓存；解析/构建线性无正则回溯；长消息 JVM 测试验证完整与确定性；
     代码块独立横向滚动；不引入后台线程/I/O。
6. **测试优先（JVM 单元测试）**

| 需求/标准 | 测试工件 |
|---|---|
| FR-004~FR-017、SC-001~SC-005 | `MarkdownParserTest`、`MarkdownRenderModelTest` |
| FR-005/006/022、SC-001/SC-008 | `MarkdownRenderModelTest`、`ThemeTokensTest` |
| FR-018~FR-021、SC-005/SC-007 | `MarkdownParserTest`（流式部分/长输入）、既有 `ChatViewModelTest` 回归 |
| FR-001~FR-003、FR-022~FR-024、SC-006/SC-009/SC-010 | `MarkdownRenderModelTest` 确定性用例、既有 JVM 回归测试、`quickstart.md` 模拟器人工验收 |

## Complexity Tracking

> **Fill ONLY if Constitution Check has violations that must be justified**

无宪法违规项，无需记录。新增的纯解析/渲染模型与集中式 Markdown 色板均为满足 FR-005、FR-022
（标题蓝色加粗与对比度）及 JVM 可测性的最小设计；不引入新依赖。
