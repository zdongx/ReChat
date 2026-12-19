# Contract: MVI 界面状态与意图

**Feature**: `specs/001-multi-turn-chat/spec.md` | **Date**: 2026-12-19

本契约定义界面层（Compose）与状态层（ViewModel）之间的单向数据流边界。界面只能读取不可变
`UiState` 并把用户操作发送为 `UiIntent`；不得直接访问 Repository、数据库或网络。所有状态
以中文界面文案呈现（本契约中的文案可微调，但状态语义不得改变）。

## 1. 对话页（Chat）

### 1.1 `ChatUiState`（不可变 `data class`）

| 字段 | 类型 | 说明 |
|---|---|---|
| conversationId | `Long?` | 当前会话 ID；未加载时为 `null` |
| title | `String` | 会话标题（默认 `新对话`） |
| messages | `List<MessageUiModel>` | 按顺序展示的消息列表（`id ASC`） |
| inputText | `String` | 输入框当前文本；发送后清空；生成期间仍可编辑 |
| isGenerating | `Boolean` | 是否存在进行中的生成（当前会话） |
| canSend | `Boolean` | `inputText.isNotBlank() && !isGenerating && conversationId != null` |
| isLoaded | `Boolean` | 首次加载是否完成（用于展示加载态） |

`MessageUiModel`:

| 字段 | 类型 | 说明 |
|---|---|---|
| id | `Long` | 消息 ID |
| role | `USER` / `ASSISTANT` | 展示气泡样式 |
| content | `String` | 文本内容（生成中为已累积内容） |
| status | `MessageStatus?` | 仅 AI 消息非空；状态标识与操作据此渲染 |
| canRetry | `Boolean` | `role == ASSISTANT && status in {FAILED, INTERRUPTED}` 且为会话最后一条消息且不处于生成中 |

### 1.2 `ChatIntent`（sealed interface）

| Intent | 触发时机 | 状态效果 |
|---|---|---|
| `Load(conversationId: Long?)` | 进入对话页 | 加载会话与消息；无 ID 时创建新会话或恢复上次活跃会话（由入口决定） |
| `InputChanged(text: String)` | 输入框文本变化 | 更新 `inputText`（即使生成中也允许编辑） |
| `Send` | 点击发送 | 仅当 `canSend` 时生效：清空输入、插入用户消息与 AI 占位消息、开始流式生成；`canSend` 为 false 时静默忽略 |
| `StopGeneration` | 点击停止 | 仅 `isGenerating` 时生效：取消生成；有内容→`STOPPED`，无内容→删除占位消息 |
| `Retry(messageId: Long)` | 点击某条 AI 消息的重试 | 仅当该消息 `canRetry` 时生效：清空并重设该消息为 `GENERATING`、重新请求；否则忽略 |
| `LeaveConversation` | 返回列表/切换会话 | 若正在生成，先执行停止逻辑再离开/切换 |

### 1.3 UI 展示规则（可测）

| 状态/条件 | 界面表现 |
|---|---|
| `isGenerating == true` | 当前 AI 消息显示流式追加文本与“生成中”指示；显示“停止”按钮；发送按钮不可用；输入框仍可编辑且 `inputText` 不丢失 |
| `COMPLETED` | 展示完整文本，无额外操作按钮 |
| `STOPPED` | 展示已保留文本并带“已停止”标识；无重试按钮 |
| `FAILED` | 展示已保留文本（可能为空）与“生成失败，点击重试”错误提示 + 重试按钮 |
| `INTERRUPTED` | 展示已保留文本（可能为空）与“生成已中断，点击重试”提示 + 重试按钮 |
| `inputText` 为空或仅空白 | 发送按钮不可用；点击不产生消息/请求 |
| 流式增量 | 内容只按到达顺序追加；不闪烁、不重复、不回退；列表可滚动浏览 |
| 无 `conversationId` | 自动创建新会话后进入对话页；不要求登录或账号 |
| 配置缺失/失败 | 失败状态展示可读中文提示（如“模型配置缺失，请检查 local.properties”），保留用户消息与重试入口 |

### 1.4 流式与持久化行为绑定

- 流式 `Delta` 仅更新内存中的 `UiState`；`Completed`/`STOPPED`/`FAILED` 时写入数据库终态。
- `messages` 由 Room Flow 与当前生成中的临时内容合并派生，保证：
  - 正在生成的消息始终只有一条且 ID 不变；
  - 重试写回同一消息 ID，消息数量不增加；
  - 停止（无内容）后该临时消息从列表消失。
- 所有流式收集任务绑定 `viewModelScope`；取消后不再发出增量。

## 2. 会话列表页（ConversationList）

### 2.1 `ConversationListUiState`（不可变 `data class`）

| 字段 | 类型 | 说明 |
|---|---|---|
| conversations | `List<ConversationUiModel>` | 按 `updatedAt DESC` 排序 |
| activeConversationId | `Long?` | 上次活跃会话（用于高亮/恢复） |
| isLoaded | `Boolean` | 是否完成首次加载 |

`ConversationUiModel`: `id: Long`、`title: String`、`updatedAt: Long`。

### 2.2 `ConversationListIntent`（sealed interface）

| Intent | 效果 |
|---|---|
| `Load` | 加载会话列表；若存在有效 `last_active_conversation_id` 则导航回上次会话 |
| `NewConversation` | 创建新会话、设置活跃会话并导航进入对话页 |
| `OpenConversation(id: Long)` | 设置活跃会话并导航进入对应对话页 |

### 2.3 展示规则

- 列表按最近更新时间从新到旧；每条显示标题（`新对话` 或自动摘要）。
- 无会话时显示空状态并提供“新建会话”入口。
- 不显示登录、注册、账号、语音、图片入口（FR-021、范围约束）。
- 从生成中的会话返回/切换时，先停止原生成并保留已生成部分为 `STOPPED`（FR-020）。

## 3. 导航契约

- 单 Activity；路由：`conversation_list`、`chat?conversationId={id}`。
- 应用启动：读取 DataStore 中 `last_active_conversation_id`；若会话存在则直接进入对该会话的
  对话页，否则进入会话列表页（FR-016、假设）。
- 不提供登录/注册路由或页面。
