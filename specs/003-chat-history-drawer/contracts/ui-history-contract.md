# Contract: 对话页内嵌历史会话面板与顶部操作

**Feature**: `specs/003-chat-history-drawer/spec.md` | **Version**: v1（2026-12-19）

本契约定义对话页顶部按钮、内嵌历史面板、会话切换/新建、返回键与启动流程的交互契约。
既有消息发送/流式/停止/重试/持久化以
`specs/001-multi-turn-chat/contracts/ui-contract.md` 为准，本特性不修改其语义。

## 1. 页面模型与导航契约

- 应用只有一个对话主页面（`ChatScreen` 承载）；`AppNavHost` 作为单屏宿主解析活跃会话后
  直接渲染对话页：
  - 存在有效上次活跃会话 → 加载该会话；
  - 否则 → `ChatViewModel.Load(null)` 创建新会话并显示空白对话框；
  - 不渲染独立的会话列表/历史页面，不存在 `conversation_list` 路由。
- 对话页顶部栏：
  - **左上角**：`历史会话` 按钮（`testTag = "history_button"`，可见文本“历史会话”）；
  - **右上角**：`新建会话` 按钮（`testTag = "new_conversation_button"`，可见文本“新建会话”）；
  - 顶部栏中间为当前会话标题（单行省略）；不提供“返回/返回会话列表”按钮。
- 按钮颜色/背景沿用 `ChatVisualTokens.topBarContainer` / `topBarContent`，并保持现有最小
  交互尺寸 token（`minTouchTarget`）；任何新增 `ui/` 源文件不得出现硬编码颜色字面量。

## 2. 历史会话面板布局契约

- 面板为覆盖在**顶部栏下方内容区**左侧的 overlay（`HistoryDrawer.kt`），不覆盖顶部栏，
  因此在面板展开期间顶部栏的“历史会话”与“新建会话”仍可点击。
- 展开时内容区布局：
  - 左侧面板：宽度占内容区约 80%（常量 `HISTORY_PANEL_WIDTH_FRACTION = 0.8f`），全高，
    背景使用 `MaterialTheme.colorScheme.surfaceContainerLow`，文本 `onSurface`；
  - 右侧剩余区域：遮罩（背景 `MaterialTheme.colorScheme.scrim` 约 32% alpha），点击遮罩
    触发 `CloseHistory`；
  - 面板使用 `testTag = "history_panel"`，遮罩使用 `testTag = "history_scrim"`。
- 面板内容结构（从上到下）：
  1. 头部：标题“历史会话” + 关闭入口 `关闭`（`testTag = "history_panel_close"`）；
  2. 列表/空态：
     - `historyConversations` 为空 → 复用 `EmptyState`（`testTag = "history_empty_state"`，
       文案“还没有历史会话”）；
     - 否则 `LazyColumn` 按 `historyConversations` 顺序（`updatedAt DESC, id DESC`）展示，
       key 为会话 id；每项 `testTag = "history_item_{id}"`；
     - 行内容：会话标题（单行省略 `maxLines=1` + `TextOverflow.Ellipsis`）；
       若 `item.id == state.conversationId`，显示“当前会话”标识
       （`testTag = "history_current_badge"`）并使用 `primaryContainer`/`onPrimaryContainer`
       高亮；其他行使用 `onSurface`/`onSurfaceVariant` 与面板容器背景；
     - 点击其他会话行 → `SelectConversation(id)`；点击当前会话行 → 关闭面板（语义见 §3）。
- 面板开合状态完全由 `ChatUiState.isHistoryOpen` 驱动；不使用独立抽屉状态源/手势；
  打开/关闭无页面跳转、无路由变化。
- 面板展开期间消息列表与流式内容继续在后台接收与更新；面板不显示消息正文。

## 3. 交互与状态契约（MVI）

`ChatUiState` 新增：
- `isHistoryOpen: Boolean = false`
- `historyConversations: List<HistoryConversationUiModel>`（字段见 `data-model.md` §2）

`ChatIntent` 新增与原有效行为：

| 用户操作 | Intent | 呈现/行为效果 |
|---|---|---|
| 点击“历史会话”按钮 | `ToggleHistory` | 反转 `isHistoryOpen`；不改当前会话/消息/输入/生成 |
| 点击遮罩 / 关闭入口 / 面板展开时按系统返回 | `CloseHistory` | `isHistoryOpen=false`；当前会话、消息、输入、生成保持不变 |
| 面板中点击其他会话 | `SelectConversation(id)` | 关闭面板；如正在生成先停止并保留 `STOPPED`；切换至目标会话消息与上下文，更新活跃会话，清空输入草稿 |
| 面板中点击当前会话 | `SelectConversation(currentId)` | 仅关闭面板；不重载、不停止生成、不改变消息/输入 |
| 点击右上角“新建会话” | `NewConversation` | 关闭面板（若展开）；如正在生成先停止并保留 `STOPPED`；创建新会话、设为活跃会话并切到空白新会话，清空输入 |
| 系统返回键（面板展开） | `BackHandler` → `CloseHistory` | 仅关闭面板并保持对话页 |
| 系统返回键（面板关闭） | 不拦截 | 正常页面退出行为 |

**关键不变量**:
- `isHistoryOpen` 变化不得调用停止生成、不得取消/重启生成任务、不得清空或重放消息。
- `SelectConversation(currentId)` 不得调用 `stopGeneration`、不得重设消息收集。
- 切换会话/新建会话：旧会话若有生成，MUST 取消生成任务并持久化已生成部分为 `STOPPED`
  （无内容则删除占位，沿用既有 `stopGeneration` 语义）；旧会话消息/状态保留，目标会话
  不包含旧会话消息；切换后 `inputText` 清空。
- 历史列表 `historyConversations` 来源为 `observeConversations()`，顺序与数据源一致；
  当前会话由 `conversationId` 判定；新建会话/自动标题/消息更新后列表自动更新。
- 连续 `NewConversation` 在互斥保护下顺序处理，每次点击产生独立会话；最终当前会话为最后
  创建者；先创建的会话均保留在历史。
- 切换/新建操作失败（目标不存在/创建异常）：保持当前会话内容，记录脱敏日志，不崩溃。
- 面板状态不持久化；应用启动/重启后 `isHistoryOpen=false`。

## 4. 启动与恢复契约

- 启动解析沿用既有 `getLastActiveConversationId()` + `getConversation(id)`：
  - 有效 → 直接打开该会话；
  - 无效/不存在 → 以 `conversationId = null` 启动 `ChatScreen`，由 `Load(null)` 创建新会话
    （空白空态）并写入活跃会话。
- 切换/新建会话后通过 `setLastActiveConversationId(id)` 持久化；重启后恢复最后活跃会话。
- 历史列表启动后由 Room 恢复；不依赖任何内存缓存或第二个数据源。

## 5. 视觉与动态字号契约

- 顶部栏按钮、面板容器、列表行、当前会话标识、空态与关闭入口必须使用现有
  `ChatVisualTokens` / `MaterialTheme.colorScheme` 语义 token（浅/深色自动适配）；
  禁止颜色字面量（`ThemeTokensTest` 源文件扫描继续覆盖）。
- 面板/列表文本使用 `MaterialTheme.typography`（`sp`）并随系统字号缩放；100%–200% 字体下：
  - 顶部两按钮文本完整可见可点击（标题可省略且不挤压按钮导致不可用）；
  - 面板标题、列表项、关闭入口与空态可滚动/可见，不出现关键按钮被遮挡；
  - 列表项标题允许单行省略，但会话数据与点击区域完整。
- 按 2026-12-19 澄清：本特性不新增 TalkBack/无障碍语义标签、读屏朗读或无障碍测试；
  既有 TalkBack 专用实现与测试按 `plan.md`/`research.md` 清理，保留动态字号与对比度测试。
- 既有聊天气泡/输入栏/状态样式（002）保持不变；历史面板不修改对话页其余视觉规则。

## 6. 测试锚点契约

- 保留：`chat_input`、`message_list`、`chat_empty_state`、`chat_loading`、`send_indicator`、
  `message_bubble_{id}`（既有对话状态锚点不变）。
- 新增/迁移：
  - `history_button`（左上角“历史会话”按钮）；
  - `new_conversation_button`（右上角“新建会话”按钮）；
  - `history_panel`、`history_scrim`、`history_panel_close`、`history_empty_state`；
  - `history_item_{conversationId}`、`history_current_badge`。
- 移除：旧 `ui/conversations` 独立列表页面、`conversation_list` 路由、顶部“返回”按钮与
  依赖它的测试/断言；删除 `ChatAccessibilityTest.kt` 及 TalkBack 专用语义断言。
- 行为回归：既有 `ChatScreenTest`/`ChatVisualStyleTest` 中发送、流式、停止、重试、状态文案
  断言保持语义不变（仅适配 `ChatScreen` 调用签名与移除的返回/TalkBack 断言）。

## 7. 验收映射

- 面板与按钮：SC-001、SC-002、SC-003、SC-007、SC-008、SC-009。
- 切换/新建：SC-004、SC-005、SC-011。
- 生成交互：SC-006、SC-011。
- 视觉：SC-010（浅/深色、token、动态字号）、SC-009（边界）。
