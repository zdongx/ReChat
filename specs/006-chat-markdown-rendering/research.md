# Research: AI 回复 Markdown 富文本渲染

**Feature**: `specs/006-chat-markdown-rendering/spec.md` | **Date**: 2026-12-20

本阶段确定 Markdown 解析/渲染的技术方案、支持语法边界、样式与颜色策略、流式行为与验证方式。
所有决策均遵循当前宪法（v2.0.0：自动化验证仅使用 JVM 单元测试）与既有 Android/Kotlin/MVI 架构。

---

## R-1 解析与渲染技术选型

**Decision**: 不引入第三方 Markdown 库或新依赖；在应用内实现轻量、纯 Kotlin 的 Markdown
解析器与渲染模型，Compose 层只负责薄渲染。
- `MarkdownParser`（`ui/chat/markdown/MarkdownParser.kt`）：输入原始字符串，输出不可变 AST
  `MarkdownDocument`（块级 + 行内结构），无 Android/Compose 依赖，可在 JVM 单元测试直接验证。
- `MarkdownRenderModelBuilder`（`ui/chat/markdown/MarkdownRenderModel.kt`）：将 AST + 样式颜色
  映射为可直接渲染的块模型（`AnnotatedString` 承载行内 SpanStyle），纯函数、JVM 可测。
- `MarkdownContent`（`ui/chat/markdown/MarkdownContent.kt`）：Compose Composable，把渲染模型
  映射为 `Text`/`Column`/`Row`/`Surface` 等布局，使用现有 `ChatVisualTokens`/`MaterialTheme`
  与 `LocalDensity` 字号。

**Rationale**:
- 项目宪法 III 要求最小设计与不引入不必要依赖；本需求语法范围有限（常见 Markdown 子集），
  自建线性解析器约数百行即可覆盖，且能精确控制流式未闭合标记、无 HTML/图片执行与样式颜色。
- 纯 Kotlin AST + 渲染模型可在 JVM 单元测试中覆盖所有解析/样式规则（不依赖界面运行环境），
  与当前宪法仅使用 JVM 单元测试的质量门禁一致。
- Compose 层仅遍历渲染模型，结构简单，便于主题/动态字号适配与后续维护。

**Alternatives considered**:
- 引入第三方 Markdown 渲染库：新增依赖与体积、样式定制受限（难以精确满足“标题蓝色加粗”与
  现有 token 体系）、流式未闭合语法行为不可控，且需要额外版本锁定与兼容性审查，排除。
- 在 Composable 内边解析边绘制：难以单测且易产生重组副作用，排除。
- 仅用正则替换 `**`/`#`：难以正确处理嵌套、代码块、转义与未闭合标记，容易吞字，排除。

---

## R-2 支持的 Markdown 语法范围与精确规则

**Decision**: 支持以下确定性语法子集（其余按普通文本保留，不丢字）：

### 块级
- **标题**：行首最多 3 个空格后跟 1–6 个 `#`，且 `#` 后必须有空白（空格/Tab 或行尾）；
  可选去除行尾闭合 `#` 串（前有空白）。层级 `level = # 数量`。`##标题`、行中 `C#` 不识别。
- **围栏代码块**：行首最多 3 个空格 + 连续 ≥3 个 `` ` `` 或 `~`；首个单词作为语言标识（仅
  记录/不作为正文）；直到同字符且数量 ≥ 开头数量的闭合围栏或输入结束；内容逐字保留。
- **分隔线**：行首最多 3 个空格，仅由 ≥3 个相同 `-`/`*`/`_` 与空白组成（如 `---`、`* * *`）；
  优先于列表识别。
- **引用块**：连续行首最多 3 个空格 + `>`（后可跟一个可选空格）；剥离一层 `>` 后对其余
  内容按块级规则递归解析并放入引用容器；支持嵌套引用。
- **列表**：行首缩进（空格/Tab，Tab 按 2 个空格等价）+ 无序标记（`-`、`*`、`+` 后跟空白）
  或有序标记（1–9 位数字 + `.` 或 `)` 后跟空白）。连续列表项构成一个列表块；每项记录
  `level = 缩进列数 / 2 + 1`（顶层 0 列对应 1，每 2 个空格增加一级）、`ordered`、`number`（有序时）与行内内容；紧邻且
  缩进的普通行作为上一列表项的续行内容（以换行连接，内容不丢失）。空行结束当前列表块。
- **段落**：其余连续非空且不开启新块的行合并为一个段落块，保留行间换行为 `LineBreak`；空行
  分隔段落。

### 行内
- **转义**：`\` 后跟 ASCII 标点（`* _ ~ ` [ ] ( ) # \` 等）显示被转义字符本身，不触发格式。
- **行内代码**：由一个或多个反引号开启，寻找相同数量反引号闭合；内容逐字保留、不解析其他
  格式；未闭合时按未匹配处理。
- **加粗/斜体**：`**...**`/`__...__` 为加粗；`*...*`/`_..._` 为斜体；`***...***`/`___...___`
  为加粗+斜体；支持嵌套（如 `**加粗 *斜体***`）。定界符需配对且内部非空（或按标准允许单字符）；
  `_` 强调不作用于单词内部（如 `snake_case` 保持普通文本）；未配对定界符按字面文本输出。
- **删除线**：`~~...~~` 为删除线；`~` 单个不处理。
- **链接**：`[显示文字](目标)`（目标不含空白/右括号；显示文字支持行内格式）；目标为空时按原
  文保留；括号/方括号未配对时不识别，按字面输出。
- **普通文本**：以上规则之外的字符原样保留。

**Rationale**: 与规格 FR-004 一致，采用可验证、确定性的简化规则；避免 CommonMark 全量规则的
复杂边界和不可预期行为。覆盖模型回答中常见标题、强调、列表、引用、代码、分隔线与链接。

**Alternatives considered**: 完整 CommonMark/GFM：实现与测试范围远超本次需求，且包含表格、
HTML、自动链接等未要求能力，违背简洁性；仅标题 + 加粗：列表/代码仍会大量暴露符号，不满足
US2。

---

## R-3 流式未闭合语法与确定性

**Decision**:
- 对当前已收到的全部字符串执行同一解析器（无状态增量解析）；未闭合的标记按 R-2 回退为字面
  字符（例如 `**偏` 暂显示 `**偏`，文字不丢失；收到闭合 `**` 后立即转为加粗并不再显示定界符）。
- 未闭合围栏代码块：从围栏行到当前末尾全部按代码块样式显示（避免后续正文被误解析）；闭合后
  行为一致。
- 未闭合的 `##` 标题标记在缺少空白分隔时按普通文本显示，收到空格后转为标题。
- 解析器输出只依赖输入字符串与规则，保证同一完整内容无论经历怎样分片都得到相同的最终渲染模型
  （FR-019、SC-005）。
- 界面层在渲染前对当前消息内容使用 `remember(content)` 缓存解析/渲染模型，流式每次新片段仅
  重算当前消息的模型，不重算历史消息。

**Rationale**: 纯函数全量解析最简单、确定性最强；常见回复长度（数千至数万字符）下线性扫描
成本很低，避免增量解析状态机的复杂度与不一致风险。

**Alternatives considered**: 增量状态机解析：需维护跨片段状态，边界 bug 多且难以保证与完整解析
一致；不采用。流式期间隐藏未闭合标记尾部：会隐藏已到达文字或导致闪烁，违反 FR-019，不采用。

---

## R-4 样式与蓝色标题配色

**Decision**:
- 新增主题色板 `ui/theme/MarkdownPalette.kt`，集中定义两套蓝色：
  - 浅色主题标题/链接蓝：`#0B57D0`（与浅色 AI 气泡背景 `surfaceContainerHigh` 对比度 ≥ 4.5:1）；
  - 深色主题标题/链接蓝：`#8AB4F8`（与深色 AI 气泡背景对比度 ≥ 4.5:1）。
- 扩展 `ChatVisualTokens` 增加 Markdown 样式颜色字段（由 `buildChatVisualTokens(colorScheme,
  isDark)` 或等价入口注入）：
  - `markdownHeadingColor`（标题蓝）、`markdownLinkColor`（链接蓝，同色板）；
  - `markdownInlineCodeBackground`（`colorScheme.surfaceContainerHighest`）、
    `markdownCodeBlockBackground`（`colorScheme.surfaceContainerHighest`）；
  - `markdownQuoteBarColor`（`colorScheme.outlineVariant`）、`markdownDividerColor`
    （`colorScheme.outlineVariant`）、`markdownListMarkerColor`（`colorScheme.onSurfaceVariant`）。
- 标题：全部层级文字加粗 + 蓝色；层级字号使用 `MaterialTheme.typography` 映射：
  H1 `headlineSmall`、H2 `titleLarge`、H3 `titleMedium`、H4 `titleSmall`、H5 `titleSmall`（仍加粗）、
  H6 `bodyLarge`（加粗）；标题与正文间保留垂直间距。
- 行内样式：
  - 加粗 `FontWeight.Bold`；斜体 `FontStyle.Italic`；加粗斜体组合；删除线 `TextDecoration.LineThrough`；
  - 行内代码：等宽字体 `FontFamily.Monospace` + 背景色 `markdownInlineCodeBackground`，文字颜色
    继承气泡正文（标题内继承标题色）；
  - 链接：显示文字 `markdownLinkColor` + `TextDecoration.Underline`，不自动打开链接、不发起网络请求
    （规格 FR-016 仅要求链接样式；如需跳转由用户后续显式触发，不在本次范围）。
- 代码块：独立块容器，`markdownCodeBlockBackground` 背景、圆角 8dp、内边距 8dp；等宽字体
  `bodyMedium`；文本不自动换行并支持横向滚动（长代码行可查看）；代码内容颜色继承正文 token。
- 列表：每项 `Row`，左侧标记列（无序 `•`，有序 `N.`）使用 `markdownListMarkerColor`，按层级缩进
  16dp/层；列表项正文使用 `AnnotatedString` 渲染行内格式。
- 引用：左侧 3dp 竖条 `markdownQuoteBarColor` + 左侧 8dp 内边距，内部递归渲染子块。
- 分隔线：`HorizontalDivider` 颜色 `markdownDividerColor`。
- 既有 `ThemeTokensTest.uiSourcesContainNoHardcodedColorValues` 保持对所有 UI 组件的零硬编码
  约束；仅将该测试扫描范围中的集中式色板文件 `ui/theme/MarkdownPalette.kt` 作为唯一白名单
  （并在主题测试中对其蓝度、浅/深主题区分及对比度做断言）。

**Rationale**: Material 默认 `colorScheme.primary` 在默认基线配色中偏紫，不能直接满足用户明确
要求的“蓝色”；集中式色板是可测试、可主题化、无组件硬编码颜色的最小方案。行内/代码/引用颜色
复用现有 Material 角色 token，避免引入多余色值。

**Alternatives considered**:
- 使用 `colorScheme.primary`：默认主题不是蓝色，不符合用户要求，排除。
- 在各 Composable 内直接写蓝色值：违反既有 UI 零硬编码颜色约束且无法统一浅/深色对比度，排除。
- 引入自定义完整蓝色 ColorScheme：影响全应用既有视觉规范（002 已固定 token 角色），超出范围，
  排除。

---

## R-5 渲染接入范围与数据边界

**Decision**:
- 仅 AI 消息（`MessageRole.ASSISTANT`）在气泡中使用 `MarkdownContent(content, tokens)` 渲染；
  用户消息保持现有 `Text(message.content)` 原文显示。
- 渲染接入 `ChatScreen.kt` 的 `MessageBubble`：当 `!isUser && showBubble` 时以
  `MarkdownContent` 替换纯 `Text`；消息气泡容器、宽度约束（80%）、对齐、圆角、padding、
  状态行（生成中/已停止/失败/已中断/重试）、自动滚动与 testTag 保持不变。
- 适用范围包含所有 AI 消息状态：COMPLETED、STOPPED、FAILED、INTERRUPTED 以及 GENERATING 中的
  流式内容（只要内容非空），保证流式与最终状态样式一致。
- 消息原始 `content` 字符串在所有层（内存 State、Room、历史/会话切换、复制/未来导出等）保持
  原样，不因渲染修改或回写。
- 渲染失败/异常（极端畸形输入）：解析器对任意字符串都有确定输出（不抛出未捕获异常）；若出现
  意外异常，回退为纯文本显示当前内容，不丢失文字。

**Rationale**: 用户需求仅针对 AI 返回内容；用户输入原文展示符合直觉并避免误解析。保持气泡外层
与行为不变，将变更局限在内容呈现层，降低回归风险（FR-001~FR-003、FR-021）。

**Alternatives considered**: 用户消息也渲染 Markdown：可能把用户输入的 `*`/`#` 误转义显示，且
规格未要求，排除。修改存储内容为富文本结构：破坏数据兼容与原有内容，排除。

---

## R-6 性能与长消息处理

**Decision**:
- `MarkdownParser` 与 `MarkdownRenderModelBuilder` 均为单次线性扫描（O(n)），不使用回溯敏感的
  复杂正则；块级按行切分，行内按字符扫描。
- Compose 层对每条消息用 `remember(message.content) { buildRenderModel(...) }` 缓存，历史消息
  内容不变时不重复解析；流式生成仅当前消息随新内容重算。
- 代码块使用独立滚动容器，避免超长代码行撑破气泡宽度；标题/段落/列表文本允许自动换行。
- 对典型长消息（≥ 10,000 字符、含大量标记/列表/代码）在 JVM 单元测试中验证解析+模型构建完成
  且输出字符完整；不设置脆弱的毫秒级断言，而是验证线性处理不超时且结果确定。
- 渲染在 Compose 组合阶段完成（纯 CPU、线性）；不产生额外线程或网络请求。

**Rationale**: 线性纯函数解析在移动端对单条消息成本可控；缓存避免历史消息在流式期间重复计算；
代码块横向滚动满足长代码行可读性（FR-021、SC-007）。

**Alternatives considered**: 将解析放到后台线程并通过 State 异步返回：增加竞态与状态管理复杂度，
对线性文本解析收益有限，排除；使用 WebView 渲染 Markdown：引入重量级组件与安全/性能问题，排除。

---

## R-7 主题、动态字号与无障碍文本语义

**Decision**:
- Markdown 渲染全部使用 `MaterialTheme.typography` 与 `LocalDensity` 自动响应系统字号；
  所有文本允许自然换行，不设置固定高度或截断 `maxLines`（代码块内容使用横向滚动）。
- 颜色全部来自 `ChatVisualTokens`/`MaterialTheme.colorScheme`；浅色/深色标题蓝使用 R-4 色板，
  在主题切换时由 token 更新即时生效。
- 段落/标题/列表项文本保持可被 Compose 语义识别的可见文字；不额外引入 Image/HTML 节点，
  不改变消息气泡既有语义结构与 testTag。
- `ThemeTokensTest` 扩展断言：蓝色色相（蓝通道明显高于红/绿）、浅色与深色标题蓝不同、
  标题蓝/链接蓝与对应 AI 气泡背景对比度 ≥ 4.5:1；`uiSourcesContainNoHardcodedColorValues`
  仅白名单集中色板文件并继续扫描其余 UI 源码。

**Rationale**: 满足 FR-022~FR-024 与既有 002 视觉体系；使用统一主题 token 保证主题切换与对比度。

**Alternatives considered**: 为 Markdown 单独定义硬编码字号（sp）：不跟随动态字号，违反 FR-023，
排除；仅使用 ColorScheme.primary：不满足蓝色与对比度目标，排除。

---

## R-8 验证策略（JVM 单元测试 + 模拟器人工验收）

**Decision**: 遵循当前宪法 v2.0.0（自动化验证仅使用 JVM 单元测试）：
- `MarkdownParserTest`（JVM）：覆盖 R-2 全部块级/行内语法、边界与错误用例、转义、代码块字面、
  嵌套/混合格式、未闭合/流式分片与最终一致性、超长输入线性完成。
- `MarkdownRenderModelTest`（JVM）：验证渲染模型的语义样式——标题为加粗 + `markdownHeadingColor`、
  各层级区分、强调/删除线/行内代码/链接 SpanStyle、列表标记/缩进、引用/代码块/分隔线结构、
  原始标记不残留在文本中、代码块内容字面保留。
- `ThemeTokensTest`（更新，JVM）：新增 Markdown 颜色 token 角色与蓝色色相、浅/深对比度断言，
  更新集中色板白名单扫描。
- 既有 JVM 测试（`ChatViewModelTest`、`ChatVisualStyleTest` 等）保持不变并全部通过作为回归门禁。
- 模拟器人工验收（`quickstart.md`）：实际发送含标题/加粗/列表/代码/引用的模型回复，检查浅色/
  深色、动态字号、流式生成、停止与重试、历史切换与重启后的呈现效果。

**Rationale**: 解析与样式映射为纯逻辑，JVM 单元测试可完整覆盖；界面布局与视觉对比通过模拟器
人工验收确认，符合项目约定且不增加维护负担。

**Alternatives considered**: 使用依赖设备的界面自动化验证：按项目最新治理约定不采用，排除。
