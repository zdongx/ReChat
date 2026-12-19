# Research: 聊天页面视觉样式升级

**Feature**: `specs/002-chat-visual-style/spec.md` | **Date**: 2026-12-19

本文件记录 Phase 0 技术决策与备选方案。`plan.md` 的 Technical Context 中无未决项
（无 NEEDS CLARIFICATION）。

## D1. Material 3 主题与 Token 管理方式

**Decision**:
- 继续使用现有 Jetpack Compose Material 3 与 `SpeckTestTheme`，保留系统浅色/深色跟随
  （`isSystemInDarkTheme()`），不引入应用内主题切换开关。
- 新增轻量语义 token 容器 `ChatVisualTokens`（`@Immutable data class`），封装：
  - 颜色：页面背景、顶部栏容器/内容、用户气泡容器/内容、AI 气泡容器/内容、状态标签、
    错误提示、空态文本、输入框容器/边框/占位符、加载指示器；
  - 形状：`bubbleShape`（16dp 圆角）、`inputShape`（24dp 圆角）；
  - 尺寸/间距：`messageVerticalSpacing`（8dp）、列表内容内边距、气泡最大宽度比例。
- `SpeckTestTheme` 根据 `MaterialTheme.colorScheme`（基线 `lightColorScheme()` /
  `darkColorScheme()`）构造 `ChatVisualTokens`，并通过 `LocalChatVisualTokens`
  （`staticCompositionLocalOf`）向 UI 树提供；所有界面组件只读取 token，不出现 `Color(...)`
  字面量或调色板常量。
- 颜色角色映射（全部为 Material 3 语义角色，浅/深色自动适配）：

| Token | Material 3 角色 | 用途 |
|---|---|---|
| `pageBackground` | `colorScheme.background` | 页面背景 |
| `topBarContainer` / `topBarContent` | `colorScheme.surface` / `onSurface` | 顶部栏 |
| `userBubbleContainer` / `userBubbleContent` | `colorScheme.primary` / `onPrimary` | 用户消息气泡 |
| `aiBubbleContainer` / `aiBubbleContent` | `colorScheme.surfaceContainerHigh` / `onSurface` | AI 消息气泡（与页面背景可区分的表面色） |
| `statusContent` | `colorScheme.onSurfaceVariant` | 生成中/已停止等次级状态 |
| `errorContent` | `colorScheme.error` | 失败/中断提示文字 |
| `errorActionContent` | `colorScheme.error` | 重试操作文字/图标 |
| `emptyStateContent` | `colorScheme.onSurfaceVariant`（若对比度测试未达 4.5:1 则回退 `onSurface`） | 空态说明文字 |
| `inputContainer` / `inputContent` / `inputPlaceholder` / `inputOutline` | `surfaceContainerLow` / `onSurface` / `onSurfaceVariant` / `outline` | 圆角输入框 |
| `loadingIndicator` | `colorScheme.primary` | 加载/发送中/流式中的进度指示 |

- 若对比度测试发现某个基线角色组合未达阈值（如 `onSurfaceVariant` 与 `background`），
  在 token 映射层替换为同语义的高对比角色（如 `onSurface`），不在组件内散落调整。

**Rationale**: 满足 FR-001（Material 3、token 管理、零硬编码颜色）、FR-014（跟随系统深浅色）
与 FR-015（对比度）；把“用户气泡=主色、AI 气泡=表面色”的语义集中在一处，便于验收与对比度
测试；沿用基线 M3 方案避免自定义调色板带来的可访问性风险。

**Alternatives considered**:
- 在组件中直接使用 `MaterialTheme.colorScheme` 而不建 token：难以集中约束语义角色与对比度，
  排除。
- 自定义完整浅/深强调色板：增加设计/对比度验证复杂度且无必要，排除。
- 引入 Design System 库或主题生成工具：违反宪法 III（简洁性）且超出范围，排除。

## D2. 气泡几何与对齐

**Decision**:
- 用户消息：`Row` 内右对齐；气泡背景 `userBubbleContainer`，内容 `userBubbleContent`，
  16dp 圆角（全部四角一致），文本 `bodyLarge`，无固定高度。
- AI 消息：左对齐；气泡背景 `aiBubbleContainer`，内容 `aiBubbleContent`，16dp 圆角，
  文本 `bodyLarge`。
- 相邻消息垂直间距：消息列表 `verticalArrangement = spacedBy(8.dp)`（token 常量），
  单条消息内部的状态/错误行不属于相邻消息间距。
- 气泡宽度：自适应内容，最大宽度为消息列表可用宽度的 80%（`bubbleMaxWidthFraction = 0.8f`，
  使用 `BoxWithConstraints` 计算并约束 `widthIn(max = ...)`），长文本自动换行；不横向滚动、
  不截断。
- 移除现有 `primaryContainer` / `surfaceVariant` / 12dp 圆角实现，统一改为上述规则。

**Rationale**: 直接落实 FR-002~FR-005 与 FR-013；80% 最大宽度保持聊天气泡识别性，同时让
无空格长串与多行文本在可用宽度内换行。

**Alternatives considered**:
- 仅让文本按内容宽度铺满整行：短消息不够像气泡、长消息接近全宽；80% 是常见聊天模式且不违背
  规格（规格不强制具体最大宽度），排除全宽方案。
- 保留现有 `primaryContainer`/`surfaceVariant`/12dp：不满足“主色背景/表面色/16dp”，排除。

## D3. 输入栏视觉与多行输入

**Decision**:
- 输入栏位于屏幕底部，随 Scaffold padding 与现有 `adjustResize` 位于键盘上方；
  `OutlinedTextField` 使用 `inputShape`（圆角 24dp）、`inputContainer`/`inputOutline` token，
  占位符“输入消息”使用 `inputPlaceholder` token；保留当前 `maxLines = 4` 多行输入与
  `KeyboardOptions(imeAction = Send)`，内容自动换行/内部滚动且不截断。
- 发送/停止按钮使用 Material 3 `Button` 默认形状与 token 配色，保证最小触控目标 ≥ 48dp；
  生成中按现有行为显示“停止”按钮，非生成中显示“发送”按钮并以 `state.canSend` 控制可用态
  （视觉上通过 Material 3 禁用色呈现），不改变任何发送/停止逻辑。
- 保留 `testTag("chat_input")` 与按钮文案“发送”/“停止”。

**Rationale**: 满足 FR-006 及现有行为契约（`contracts/ui-contract.md` 与 UI 测试依赖文案/
标签）；Material 3 输入框与按钮自带动态字体与状态层支持。

**Alternatives considered**:
- 改写为 `BasicTextField` 自绘：增加无障碍与文本编辑行为风险，排除。
- 引入底部浮动输入栏/动画：无规格收益且可能影响现有测试，排除。

## D4. 空态、加载态、发送中、流式中、失败/停止/中断状态统一

**Decision**:
- 抽出共享 `EmptyState` 组件（居中、`bodyLarge`、`emptyStateContent`、统一 padding），用于：
  - 对话页已加载且消息为空（新会话）：展示“还没有消息，输入内容开始对话”；
  - 会话列表已加载且无会话：保留现有文案“还没有会话，点击“新建会话”开始对话”。
- 加载态：`state.isLoaded == false` 时，Scaffold 背景/顶部栏已按 token 渲染，内容区居中
  `CircularProgressIndicator(color = loadingIndicator)`，并附加语义描述“加载中”。
- 视觉状态派生：新增纯函数 `MessageUiModel.visualState()`（`ChatVisualState.kt`）：
  - `GENERATING && content.isEmpty()` → `SENDING`（发送中）；
  - `GENERATING && content.isNotEmpty()` → `STREAMING`（流式中）；
  - 其余按 `MessageStatus` 映射：`COMPLETED`、`STOPPED`、`FAILED`、`INTERRUPTED`。
- 呈现规则：
  - `SENDING`：在 AI 气泡位置展示统一样式的发送中指示（小型进度指示 + 文案“发送中…”），
    不渲染空白气泡背景装饰；行为/状态仍为既有 `GENERATING`。
  - `STREAMING`：内容追加在同一气泡内（16dp 圆角与颜色不随片段变化），显示“生成中…”标识；
    停止按钮由现有 `isGenerating` 控制。
  - `FAILED`：使用 `errorContent` 展示现有文案“生成失败，点击重试”，可重试时显示“重试”
    操作（`errorActionContent`）；`INTERRUPTED` 同理使用“生成已中断，点击重试”；
    `STOPPED` 使用 `statusContent` 展示“已停止”，无重试入口。
  - 状态行与错误行位于对应 AI 消息下方，与气泡保持 2dp 内部间距，不改变消息间 8dp 间距。
- 保留现有状态文案与重试行为，只统一视觉 token、间距和语义。

**Rationale**: 满足 FR-008~FR-012、FR-015 与 SC-002；将“发送中/流式中”定义为既有状态的
派生视觉表现，不触碰 ViewModel/Repository，符合 FR-019 与宪法 VI/VII。

**Alternatives considered**:
- 在 ViewModel 增加 `SENDING` 业务状态：会改变状态机与持久化行为，违反“行为不变”，排除。
- 用 Activity/Fragment 级状态控制样式：与 MVI 单一数据流不符，排除。

## D5. 浅色/深色切换与对比度可验证性

**Decision**:
- 保留 `SpeckTestTheme(darkTheme = isSystemInDarkTheme(), content)`，Compose 会在系统配置变化
  时重组；`ChatVisualTokens` 在主题组合内基于 `MaterialTheme.colorScheme` 重新计算，因此
  切换深浅色时界面即时更新且不经过 ViewModel，不丢失会话/生成状态。
- 新增纯 Kotlin 对比度工具与单元测试 `ThemeTokensTest.kt`：根据 token 对应颜色计算 WCAG
  相对亮度与对比度，断言浅色与深色下：
  - 普通文本（`onPrimary/primary`、`onSurface/surfaceContainerHigh`、`onSurface/background`、
    `onSurfaceVariant/background`、`error/background` 等）≥ 4.5:1；
  - 非文本关键元素（`outline` 对输入框容器/背景、禁用态等）≥ 3:1（对用于交互边界的组合）；
  - 如基线角色不达标，调整 token 映射（见 D1）并重新测试。
- 截图验收由 quickstart 指导在模拟器上切换系统深浅色并对比同一状态的截图。

**Rationale**: 把可访问性对比度从主观视觉检查变为可自动执行的数值断言（SC-003）；
Compose 响应系统主题是现成能力，不额外实现状态。

**Alternatives considered**:
- 仅人工肉眼检查对比度：不满足“可验证”的 SC，排除。
- 自建主题状态管理器/DataStore 开关：超出“支持系统深浅色”范围，排除。

## D6. 动态字体与布局弹性

**Decision**:
- 全部文本使用 `MaterialTheme.typography` 的 `sp` 字号样式（消息 `bodyLarge`、状态
  `labelMedium`/`labelSmall`、顶部栏默认 `titleLarge`、空态 `bodyLarge`），不硬编码 `sp`。
- 文本节点不设置会裁剪内容的固定高度或 `maxLines`：消息文本无限行自动换行；空态/错误说明
  允许折行；顶部栏标题按 Material 3 规范单行省略（`maxLines = 1` + `TextOverflow.Ellipsis`），
  不挤压返回按钮。
- 输入框保留多行 `maxLines = 4`（内部可滚动），按钮与状态行不设固定高度；自定义点击区域
  使用 `minimumInteractiveComponentSize()` 或 `sizeIn(minWidth = 48.dp, minHeight = 48.dp)`
  保证放大字号下触控目标与文本不被裁切。
- 在仪器化测试中通过 `CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 2f))`
  包裹界面验证 200% 字体下关键节点存在、可点击且布局不超出屏幕；quickstart 另在模拟器系统
  设置中切换字体缩放进行人工验收。

**Rationale**: 满足 FR-016 与 SC-004；使用主题 typography 是 Material 3 与 Compose 处理
动态字号的标准方式；不设固定高度可避免最大字号下文字被裁切。

**Alternatives considered**:
- 手动监听 `Configuration.fontScale` 并缩放字号：与系统自动缩放重复且易双重放大，排除。
- 固定气泡/按钮高度：200% 字号下必然裁切，排除。

## D7. TalkBack 语义与可访问性

**Decision**:
- 交互控件保留可见文本名称（“返回”“发送”“停止”“重试”“新建会话”），Material 3 组件
  自带 `Role.Button` / 输入框语义；为自定义点击区域补充可访问标签与 `Role.Button`；
  所有交互控件触控目标 ≥ 48dp。
- 消息气泡容器附加语义描述，标明发送方与内容，例如“用户消息：{content}”/
  “AI 消息：{content}”；AI 消息状态存在时追加状态（如“发送中”“生成中”“已停止”“失败”
  “已中断”），但不使用 `clearAndSetSemantics` 清除子节点文本，以免破坏现有测试文本查询。
- 发送中/加载中进度指示器提供 `contentDescription`（如“发送中”“加载中”），避免仅靠颜色
  传递状态；失败/停止/中断状态同时有文字标签（不仅依赖颜色）。
- 保持现有测试文本与标签不变；新增语义断言在 `ChatAccessibilityTest` 中验证
  `SemanticsProperties.ContentDescription`、`Role`、节点触控尺寸与操作可用性。

**Rationale**: 满足 FR-017/SC-005；保留子节点文本可同时通过现有 `onNodeWithText` 测试与
TalkBack 语义检查，降低回归风险。

**Alternatives considered**:
- `mergeDescendants = true` + `clearAndSetSemantics` 重构整个气泡语义树：可能破坏现有 UI
  测试文本查找，且需要改大量测试；采用最小增量语义标注，排除。
- 仅依赖文字标签无 contentDescription：进度指示等纯视觉元素对读屏不友好，排除。

## D8. 会话列表页视觉一致

**Decision**:
- `ConversationListScreen` 同样显式使用 `pageBackground`、`topBarContainer`/`topBarContent`
  token；空态复用 `EmptyState`；按钮沿用 Material 3 默认形状与主题色；列表项使用 Material 3
  `ListItem` 默认 token 排版，标题过长单行省略；保持“新建会话”testTag、文案、
  点击/导航行为与“还没有会话，点击“新建会话”开始对话”文案不变。

**Rationale**: 满足 FR-018 与 US5；改动局限在样式属性，不改变导航与列表行为。

**Alternatives considered**:
- 重写会话列表布局与卡片样式：超出“视觉统一”必要性，增加现有测试风险，排除。

## D9. 验证与截图策略

**Decision**:
- 自动化验证分三层：
  1. JVM 单元测试：token 映射、对比度计算、字体/形状常量、`MessageUiModel.visualState()`
     派生、现有全部 48 个单元测试回归；
  2. 仪器化 Compose 测试：全状态呈现（空态/发送中/流式中/失败/停止/中断/长消息/多轮）、
     气泡对齐/几何 token 断言（通过 semantics bounds 与 testTag 检查左右位置）、TalkBack
     语义/触控目标、200% fontScale 布局与操作、会话列表一致性；现有 10 个仪器化测试回归；
  3. 人工截图对比（quickstart）：在浅色与深色下分别截取空态/发送中/流式中/失败/长消息/
     多轮等状态截图并逐项核对 token 与几何规则。
- 不引入 Paparazzi/Roborazzi 等截图库（避免新依赖与基准图片维护成本）；截图由模拟器
  `adb exec-out screencap -p` 捕获用于人工对比（截图中仅使用合成测试内容，不含密钥或真实数据）。

**Rationale**: 与宪法 II（测试优先）和宪法 III（简洁性）一致；自动化覆盖可量化规则
（token、对比度、几何、无障碍、状态可见性），截图覆盖主观视觉对比。

**Alternatives considered**:
- 引入截图基准库并自动比对像素：新增依赖且对字体/渲染环境敏感，超出本特性需求，排除。
- 仅手工验证：不满足宪法 II 与可重复性，排除。

## D10. 范围与回归保护

**Decision**:
- 不修改文件：`data/**`、`domain/**`、`di/**`、`ui/chat/ChatViewModel.kt`、`ChatIntent.kt`、
  `ui/conversations/ConversationListViewModel.kt`、`ui/navigation/AppNavHost.kt`、网络/模型配置；
  仅修改/新增 UI 呈现层文件与测试。
- 保留现有可见文案（“发送”“停止”“重试”“返回”“新建会话”“输入消息”“生成中…”“已停止”
  “生成失败，点击重试”“生成已中断，点击重试”等）与 testTag；现有测试文件尽量不改动，
  通过新增测试文件覆盖新视觉需求。
- 不改变依赖版本、权限、`BuildConfig` 配置、Room schema 与 DataStore key。

**Rationale**: 直接满足 FR-019/FR-020 与 SC-006，保证本特性为纯视觉升级。

**Alternatives considered**:
- 顺带重构 ViewModel/状态机以简化样式：风险高于收益且违反行为不变要求，排除。
