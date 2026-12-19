# Research: 对话页内嵌历史会话侧边面板

**Feature**: `specs/003-chat-history-drawer/spec.md` | **Date**: 2026-12-19

本文件记录 Phase 0 技术决策与备选方案。`plan.md` 的 Technical Context 中无未决项
（无 NEEDS CLARIFICATION）。

## D1. 单一 ChatViewModel 承载历史面板与页内会话切换

**Decision**:
- 不新建第二个 ViewModel 或独立历史页面状态源；将历史会话与面板状态纳入现有
  `ChatViewModel` + `ChatUiState` + `ChatIntent`：
  - `ChatUiState` 新增 `isHistoryOpen: Boolean = false` 与
    `historyConversations: List<HistoryConversationUiModel>`（含 `id`、`title`、`updatedAt`）；
  - `ChatIntent` 新增 `ToggleHistory`、`CloseHistory`、`SelectConversation(conversationId)`、
    `NewConversation`；保留既有 `Load/InputChanged/Send/StopGeneration/Retry/LeaveConversation`
    的语义以兼容现有行为测试（`LeaveConversation` 仍只停止生成，不再由 UI 顶部返回按钮调用）；
  - 历史列表通过 `repository.observeConversations()` 持续收集并映射到 `historyConversations`，
    当前会话标识由 `state.conversationId == item.id` 在 UI 推导，不额外存冗余布尔字段。
- 会话切换与新建会话在 `ChatViewModel` 内部完成：
  - `SelectConversation(id)`：若 `id` 等于当前会话 → 仅关闭历史面板（不重载、不停止生成）；
    否则 → 关闭面板，如正在生成先执行既有“停止生成”逻辑，取消旧会话的
    `observeConversation`/`observeMessages` 收集任务，重置消息快照，设置当前会话并写入活跃
    会话（`setLastActiveConversationId`），重新订阅目标会话的消息/标题，清空输入框草稿；
  - `NewConversation`：关闭面板（如展开），如正在生成先停止生成，按顺序创建新会话
    （`createConversation`），设为活跃会话并切换到新会话空白状态；
  - 使用 `Mutex` 串行化切换/新建/初始加载操作，避免连续快速点击时竞态覆盖；每次新建仍创建
    独立会话（即使当前已是空白新会话）。
- 打开/关闭历史面板只修改 `isHistoryOpen`，不触碰 `generationJob`、消息快照或输入草稿。

**Rationale**: 保持单屏 MVI 单一数据源，避免新 ViewModel 与现有对话状态同步问题；
现有 Repository 接口已提供所需全部方法（`observeConversations`、`createConversation`、
`setLastActiveConversationId`、`getConversation`、`stopGeneration`），无需修改数据层。

**Alternatives considered**:
- 新增 `HistoryViewModel` + 事件回调切换 ChatViewModel：多状态源、需跨 VM 协调活跃会话与消息
  收集，复杂度高，排除。
- 用 NavHost 路由 `chat/{id}` 实现切换：会产生页面/返回栈行为并违背“不单独跳转”的体验，
  且难以保持生成状态，排除。
- 在 Repository 新增专用切换方法：无规格收益，保持数据层不变，排除。

## D2. 左侧历史面板的布局与交互架构

**Decision**:
- 在 `ChatScreen` 中以 `Box` 将 `Scaffold` 与历史面板 overlay 分层：
  - 顶部栏始终位于最上层且不被遮罩覆盖，左上角“历史会话”与右上角“新建会话”始终可点击
    （满足 FR-010 再次点击历史按钮收起、FR-014 面板展开时点击新建会话关闭面板并新建）；
  - 历史面板与遮罩覆盖顶部栏以下的内容区；点击“历史会话”按钮或面板关闭入口/遮罩关闭面板；
  - 面板从内容区左侧展开，宽度占内容区约 80%（`historyPanelWidthFraction` 常量），
    右侧剩余区域为可点击遮罩（`colorScheme.scrim` 透明色 token + alpha 0.32，不使用颜色字面量）；
  - 面板 `Surface` 使用 `MaterialTheme.colorScheme.surfaceContainerLow` 背景、
    `onSurface` 文本、当前会话行使用 `primaryContainer`/`onPrimaryContainer` 高亮与
    “当前会话”标签（`onSurfaceVariant`），标题单行省略；面板头部显示“历史会话”标题与
    “关闭”入口；列表为 `LazyColumn`（key = 会话 id），空列表复用共享 `EmptyState`
    （文案“还没有历史会话”，testTag `history_empty_state`）；
  - 不引入额外动画；`isHistoryOpen` 状态切换直接显示/隐藏 overlay，保证测试与交互确定性。
- `BackHandler(enabled = state.isHistoryOpen) { viewModel.onIntent(ChatIntent.CloseHistory) }`
  实现系统返回键优先收起面板；面板关闭时不拦截返回。
- 新 testTag 契约：`history_button`（左上）、`new_conversation_button`（右上，沿用旧名）、
  `history_panel`、`history_panel_close`、`history_scrim`、`history_empty_state`、
  `history_item_{conversationId}`、`history_current_badge`。

**Rationale**: 自绘 overlay 状态完全由 MVI `isHistoryOpen` 单向驱动，顶部栏按钮保持可访问，
且便于精确控制遮罩/返回键/测试锚点；Material 3 `ModalNavigationDrawer` 会引入独立
`DrawerState` 与 MVI 双状态源，并可能遮挡顶部栏导致“面板打开时点击新建按钮”交互难以满足。

**Alternatives considered**:
- `ModalNavigationDrawer` + `rememberDrawerState`：状态与 `ChatUiState` 同步复杂、动画/手势
  副作用与测试不稳定，排除。
- 常驻分栏（永久左侧列表）：不符合“点击按钮后展示”的开关交互且在小屏挤压对话区，排除。
- 独立页面/路由：明确被规格禁止，排除。

## D3. 历史数据来源、排序与实时更新

**Decision**:
- 历史列表直接使用现有 `ChatRepository.observeConversations()`（Room Flow，已按
  `updated_at DESC, id DESC` 排序，映射为 `Conversation`）；`ChatViewModel` 在
  `viewModelScope` 中收集此 Flow，映射为 `HistoryConversationUiModel(id, title, updatedAt)`
  并调用 `sync()` 更新 `ChatUiState.historyConversations`。
- 当前会话包含在列表中；UI 用 `conversationId == item.id` 标记“当前会话”。
- 新建会话、首条消息自动标题、`updatedAt` 更新由既有 Repository/ViewModel 逻辑写入 Room，
  Flow 自动推送，面板无需手动刷新；面板展开或收起状态均保持订阅。
- 不新增表、字段、查询或 schema 变更；不修改 DataStore key。

**Rationale**: 满足 FR-003~FR-005 的排序、当前标识与实时更新，并保持 001/002 的单一数据源；
`observeConversations()` 已存在且被原列表页使用，迁移成本最低。

**Alternatives considered**:
- 面板单独查询/快照并在打开时刷新：会错过展开期间变化，增加手动刷新状态，排除。
- 在 DataStore 中记录历史列表/顺序：与 Room 单一数据源冲突，排除。

## D4. 切换/新建会话时的生成、上下文与持久化规则

**Decision**:
- 复用现有 `stopGeneration()` 同步+异步流程：取消收集 `streamAssistantReply` 的
  `generationJob`、乐观更新当前 UI 状态、调用 `repository.stopGeneration(convId,
  assistantId, partialContent)`（无内容删除占位；有内容保留为 `STOPPED`），并在完成后更新
  会话 `updatedAt`。Room 的取消处理（`NonCancellable`）继续兜底。
- 切换会话流程（目标 id 与当前不同）：
  1. 关闭历史面板（`isHistoryOpen = false`）；
  2. 若 `generating` 为 true，调用 `stopGeneration()`；
  3. 取消 `conversationCollectJob`/`messageCollectJob`，清空 `messagesSnapshot` 与流式缓冲；
  4. 设置 `currentConversationId`/`handledConversationId`，写入
     `repository.setLastActiveConversationId(id)`，启动目标会话的观察任务；
  5. 清空 `inputText`（避免草稿误发到另一会话），`loaded = true`，`sync()`。
- 新建会话流程：
  1. 关闭历史面板；如正在生成先停止；
  2. 在 `Mutex` 保护下调用 `repository.createConversation()` 获得新 id；
  3. 写入活跃会话并走切换流程加载新会话；新会话消息为空 → 空白空态；历史列表 Flow 自动
     将新会话（默认标题 `新对话`，最新 `updatedAt`）置于顶部；
  4. 连续点击时每次在锁内顺序创建独立会话并最终停留在最后创建的会话，先前会话均保留。
- 选择当前会话：仅 `isHistoryOpen = false` + `sync()`，不走停止/加载流程。
- 打开/关闭历史面板：仅更新 `isHistoryOpen` 并 `sync()`；`generationJob` 与流式收集保持运行。
- 若目标会话在切换时已不存在或创建失败：记录脱敏日志，关闭面板并保持当前会话不变（不清空
  当前消息/生成状态）；切换流程捕获异常并恢复 `loaded` 状态。
- 面板开合不持久化；应用重启默认 `isHistoryOpen = false`。
- 切换/新建后的活跃会话写入沿用现有 `last_active_conversation_id`，应用重启恢复该会话。

**Rationale**: 精确复用既有停止/重试/持久化语义，保证“生成中切换/新建 → 原会话保留为
已停止、目标不受影响”（FR-008、FR-013、FR-015）；取消旧观察任务避免 A 会话数据串入 B；
清空输入草稿是跨会话切换的合理默认（打开/关闭面板仍保留草稿）。

**Alternatives considered**:
- 切会话时保留输入框草稿：容易把为 A 编写的内容误发到 B，排除（面板开关仍保留输入）。
- 切换时保留旧消息直到新消息加载完成：可能短暂显示错误会话消息，排除（立即清空快照）。
- 新建会话按钮点击时若已存在空会话则复用：规格要求每次点击创建新会话，排除。

## D5. 启动与导航简化（移除独立会话列表页面）

**Decision**:
- `AppNavHost` 改为单屏宿主（保留文件与函数名，`MainActivity` 调用不变）：
  - 启动时通过现有 `repository.getLastActiveConversationId()`/`getConversation()` 解析有效
    活跃会话；解析期间显示加载占位；
  - 解析完成后直接渲染 `ChatScreen`：有效活跃会话 id 传入（恢复该会话），否则传入 `null`
    （`ChatViewModel.Load(null)` 创建新会话空白页）；不渲染独立会话列表页面。
- 删除 `ui/conversations/` 下 4 个源文件及对应测试；移除 `conversation_list` 路由常量与
  `ChatScreen` 顶部“返回”按钮及其 `onBack` 参数（`ChatScreen(viewModel, conversationId)`）。
- 对话页左上角导航槽由“历史会话”按钮占用，右上角 actions 槽为“新建会话”按钮；
  系统返回键在面板关闭时使用默认 Activity 返回行为。
- 保留 `navigation-compose` 依赖版本不修改（不再使用其 NavHost/路由），不新增依赖；
  `BackHandler` 使用现有 `activity-compose`。

**Rationale**: 满足 FR-017~FR-019 与“不要单独再跳转到一个历史页面”；单屏宿主消除路由
返回栈与 VM 生命周期切换问题，切换/新建全程操作同一 `ChatViewModel`，保证流式生成状态与
输入状态可控。

**Alternatives considered**:
- 保留旧会话列表路由但仅隐藏入口：不可达页面与测试维护负担仍存在，且可能被误导航，
  排除（直接删除）。
- 单 `NavHost` 仅保留 `chat` 路由：增加无收益的路由层；直接单屏渲染更简洁，排除。
- 保留返回列表按钮：与 FR-018（左上角为历史按钮）冲突，排除。

## D6. 顶部按钮、面板样式与动态字号

**Decision**:
- 顶部栏沿用现有 `TopAppBar` 与 `ChatVisualTokens.topBarContainer`/`topBarContent`：
  - left `navigationIcon`：`TextButton` 文本“历史会话”，`testTag("history_button")`，
    保持 `minTouchTarget` 尺寸；
  - right `actions`：`TextButton` 文本“新建会话”，`testTag("new_conversation_button")`；
  - 标题保持单行省略，不挤压两侧按钮；按钮使用短中文标签与紧凑 padding；不新增图标依赖。
- 面板与列表样式全部使用现有 Material 3 主题 token/`ChatVisualTokens`（见 D2），不在
  `HistoryDrawer.kt` 中出现颜色字面量；现有 `ThemeTokensTest.uiSourcesContainNoHardcodedColorValues`
  扫描继续覆盖新增文件。
- 动态字号：按钮、面板标题/列表项/关闭入口/空态文本使用 `MaterialTheme.typography`，
  不设固定高度/截断性 `maxLines`（列表项标题按 FR-021 单行省略）；面板宽 80% 内容区，
  LazyColumn 可滚动；在 100%/150%/200% 字体缩放下按钮与面板操作可用（仪器化测试 + 人工截图）。
- 按 2026-12-19 澄清：本特性不新增 TalkBack/无障碍语义要求；同步移除与澄清/新按钮冲突的
  TalkBack 专用测试与语义能力（见 D8）。

**Rationale**: 与 002 的主题体系保持一致（FR-022），并满足左上/右上按钮布局与动态字号约束。

**Alternatives considered**:
- 使用 Material 图标（菜单/加号）+ `IconButton`：需要新增图标依赖或自绘图标，且可见文字
  标签“历史会话/新建会话”更直接符合需求，排除。
- 把历史面板做成覆盖整屏含顶栏：会导致面板打开时无法点击右上角新建按钮（违背 FR-014），
  排除。

## D7. 测试策略与回归保护

**Decision**:
- 先写失败测试（宪法 II）：
  - JVM `ChatHistoryViewModelTest.kt`（使用现有 `FakeChatRepository`）：
    - 初始/加载会话、历史列表从 `observeConversations()` 映射与更新；
    - `ToggleHistory`/`CloseHistory` 不改消息、输入、生成；
    - `SelectConversation` 当前会话仅关闭面板且不停生成；其他会话切换、活跃会话持久化、
      旧消息清空/新消息加载、输入清空、上下文隔离（fake 行为）；
    - 生成中切换/新建：生成任务取消、调用 `stopGeneration` 保留部分、目标/新会话正常；
      面板打开/关闭期间生成任务保持运行（可断言未调用 stopGeneration 且流事件继续追加）；
    - `NewConversation` 创建新会话、切换到空态、关闭面板、历史列表更新、重复点击创建多个；
    - 失败/目标不存在时的防御行为（可选）。
  - 仪器化 `ChatHistoryDrawerTest.kt`：
    - 对话页显示左上“历史会话”与右上“新建会话”按钮、无“返回”/独立列表页面；
    - 打开面板展示列表、当前会话标识、空态；通过按钮/关闭入口/遮罩/系统返回键关闭；
    - 面板内点击其他会话切换消息且面板关闭；点击当前会话保持生成；
    - 右上角新建会话切换空态、面板更新；面板展开时点击右上角新建会话关闭面板并新建；
    - 生成中打开面板内容继续追加；切换/新建停止原生成（与既有 fake/流控配合）；
    - 20+ 会话/长标题滚动与单行省略；100%/150%/200% fontScale 布局可用。
  - 更新/清理过时测试：删除 `ConversationListScreenTest.kt`、
    `ConversationListVisualTest.kt`、`ConversationListViewModelTest.kt`、
    `ChatAccessibilityTest.kt`；`ChatScreenTest.kt`、`ChatVisualStyleTest.kt` 适配
    `ChatScreen` 新签名并移除与已移除返回按钮/TalkBack 语义相关的断言；`ChatVisualStateTest.kt`
    移除 `accessibilityDescription` 测试；其余对话行为/动态字号/对比度测试必须保持通过。
- 回归门禁：现有 Repository/SSE/流式/停止/重试/持久化测试与动态字号/对比度测试全部通过
  （FR-023、SC-011）。
- 不引入截图基准库或新测试依赖；视觉验收沿用模拟器截图人工对比（`quickstart.md`）。

**Rationale**: 测试覆盖 `spec.md` 全部 FR/SC 关键路径，尤其生成状态与面板交互的交叉场景；
删除死代码/死测试避免双入口回归；TDD 与宪法 II 一致。

**Alternatives considered**:
- 保留旧 ConversationListViewModel/测试作为“未使用代码”：增加维护负担且与新规格冲突，排除。
- 仅手工验证：不满足宪法 II，排除。

## D8. 清理项（移除独立列表页面与 TalkBack 专用能力）

**Decision**:
- 删除：`ui/conversations/ConversationListScreen.kt`、`ConversationListViewModel.kt`、
  `ConversationListIntent.kt`、`ConversationListUiState.kt`；
  `app/src/test/.../ui/conversations/ConversationListViewModelTest.kt`；
  `app/src/androidTest/.../ui/ConversationListScreenTest.kt`、
  `ConversationListVisualTest.kt`；`ChatAccessibilityTest.kt`。
- 移除 TalkBack 专用实现/测试（依据 `specs/002-chat-visual-style` 2026-12-19 澄清）：
  `ChatVisualState.kt` 中 `accessibilityDescription()`；`ChatScreen.kt` 中仅用于 TalkBack 的
  `contentDescription`/语义修饰；`ChatVisualStateTest.kt` 中 accessibility descriptions 测试；
  `ChatVisualStyleTest.kt` 中对“加载中”等 `contentDescription` 的断言（改为断言 testTag/可见
  元素）。保留动态字号、对比度与所有对话行为逻辑。
- `EmptyState.kt` 保持现有签名复用；历史面板空态使用相同样式与 token。

**Rationale**: 满足 2026-12-19 澄清与 003 规格 FR-018、FR-023；避免删除路线后出现不可达
代码与失效测试；保持重构后测试套件可编译并通过。

**Alternatives considered**:
- 保留 `ChatAccessibilityTest.kt` 并仅修改“返回”断言：与用户“不要无障碍/TalkBack 相关测试”
  的澄清冲突，排除。
- 保留 `ConversationListScreen` 文件但不再路由：死代码，违反宪法 III（简洁性），排除。

## D9. 错误处理与状态保持

**Decision**:
- 切换/新建/初始加载统一在 `viewModelScope` 协程中执行，并通过 `Mutex` 串行化；操作失败
  （`createConversation`/`getConversation` 异常或目标不存在）捕获后使用脱敏 `AppLogger`
  记录（仅事件名/会话 ID/错误类别），保持当前会话与面板可用状态，不崩溃。
- 打开/关闭面板不产生仓库/网络调用；不触发停止生成；不修改 `inputText`。
- 切换会话清空 `inputText`；新建会话清空 `inputText`；面板开关保留 `inputText`。
- 切换/新建会话时取消旧 `conversationCollectJob`/`messageCollectJob`，并确保旧 Flow 的延迟
  发射不会覆盖新会话消息（在设置新 `currentConversationId` 后启动新收集任务）。
- 历史面板打开时消息列表仍持续收集（生成内容在面板后方更新）；关闭面板后立即可见最新内容。
- 面板默认关闭；应用重启后 `isHistoryOpen=false`；活跃会话按既有 DataStore 恢复。

**Rationale**: 覆盖规格 Edge Cases（目标不存在/快速点击/生成中开关面板/上下文隔离）并保持
既有可观测性/隐私约束（日志不含消息内容/密钥）。

**Alternatives considered**:
- 切换失败时清空界面或弹出全局错误：无规格要求，增加状态复杂度，排除。
- 切换前等待 Room 完全落库再加载：无必要且增加延迟；已有 Flow/事务保证，排除。
