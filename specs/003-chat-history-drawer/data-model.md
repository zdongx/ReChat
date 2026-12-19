# Data Model: 对话页内嵌历史会话侧边面板

**Feature**: `specs/003-chat-history-drawer/spec.md` | **Date**: 2026-12-19

本特性**不新增、不修改任何持久化实体或存储 schema**：

- 会话 `Conversation`（`id`、`title`、`createdAt`、`updatedAt`）、消息 `Message` 与
  `MessageStatus`（`GENERATING` / `COMPLETED` / `STOPPED` / `FAILED` / `INTERRUPTED`）保持
  `specs/001-multi-turn-chat/data-model.md` 定义的字段、约束与状态机不变；
- Room 表结构、索引、DataStore 的 `last_active_conversation_id` key 与查询均不变；
- 下述历史面板相关模型均为 `ChatUiState` 的界面临时字段，只在内存中存在，不落库。

## 1. 数据来源（既有实体，复用）

- **历史会话列表数据**：来自 `ChatRepository.observeConversations(): Flow<List<Conversation>>`，
  即本地 Room 中全部会话，按 `updated_at DESC, id DESC`（最近更新时间从新到旧）排序；
  无需新增查询或字段。
- **当前会话**：由既有 `ChatUiState.conversationId: Long?` 表示，同时通过
  `ChatRepository.setLastActiveConversationId(id)` 持久化到 DataStore，用于应用重启后恢复。
- **当前会话消息**：继续来自 `ChatRepository.observeMessages(conversationId)`（既有实现与状态机
  不变）；历史面板不读取/缓存消息正文，仅展示会话标题与更新时间。

## 2. 界面状态模型（`ChatUiState` 扩展）

**位置**：`app/src/main/kotlin/com/specktest/chat/ui/chat/ChatUiState.kt`

| 字段/类型 | 类型 | 默认值 | 约束与语义 |
|---|---|---|---|
| `ChatUiState.isHistoryOpen` | `Boolean` | `false` | 历史面板是否展开；应用启动、切换会话、新建会话后为 `false`；仅 `ToggleHistory`/`CloseHistory` 改变；不持久化 |
| `ChatUiState.historyConversations` | `List<HistoryConversationUiModel>` | `emptyList()` | 由 `observeConversations()` 实时映射；顺序与数据源一致（最近更新降序）；包含当前会话 |
| `ChatUiState.conversationId` | `Long?`（既有） | `null` | 当前会话 ID；作为历史列表“当前会话”判据；切换/新建后更新并写入活跃会话 |
| `ChatUiState.inputText` | `String`（既有） | `""` | 打开/关闭历史面板时保留；切换会话或新建会话时清空 |
| `ChatUiState.messages` / `ChatUiState.isGenerating` / `ChatUiState.isLoaded` / `ChatUiState.title` | 既有字段 | 不变 | 打开/关闭面板不得改变；切换/新建按既有加载/停止规则更新 |

### `HistoryConversationUiModel`（新增展示模型）

**位置**：`ui/chat/ChatUiState.kt`

| 字段 | 类型 | 约束 | 说明 |
|---|---|---|---|
| `HistoryConversationUiModel.id` | `Long` | 非空，唯一（同 `Conversation.id`） | 会话标识；用于 `history_item_{id}` 与选择事件 |
| `HistoryConversationUiModel.title` | `String` | 来自 `Conversation.title`，非空 | 列表展示标题；长标题在 UI 单行省略（不修改原值） |
| `HistoryConversationUiModel.updatedAt` | `Long` | 来自 `Conversation.updatedAt` | 排序/展示用途；不在 UI 重新排序，保持数据源顺序 |

- `isCurrent` 不单独存储，由 UI 使用 `item.id == state.conversationId` 推导，避免状态冗余不一致。
- 列表项展示契约：标题单行省略；当前项显示“当前会话”标识；空列表时显示空态提示
  “还没有历史会话”。

## 3. `ChatIntent` 扩展（交互事件）

**位置**：`app/src/main/kotlin/com/specktest/chat/ui/chat/ChatIntent.kt`

| Intent | 载荷 | 效果 | 不改变 |
|---|---|---|---|
| `ToggleHistory` | 无 | `isHistoryOpen = !isHistoryOpen` 并刷新 UI 状态 | 当前会话、消息、输入、生成任务、历史数据 |
| `CloseHistory` | 无 | `isHistoryOpen = false` 并刷新 UI 状态 | 当前会话、消息、输入、生成任务 |
| `SelectConversation(conversationId)` | `Long` | 若 `conversationId == 当前会话 ID`：仅关闭面板；否则：关闭面板 → 如有生成则停止并保留 `STOPPED` → 切换并加载目标会话、写入活跃会话、清空输入 | 目标会话既有消息/状态；其他历史会话数据 |
| `NewConversation` | 无 | 关闭面板 → 如有生成则停止并保留 `STOPPED` → 创建新会话、写入活跃会话、切换到空白新会话 | 原有会话及其消息（保留在历史） |

- 既有 `Load`、`InputChanged`、`Send`、`StopGeneration`、`Retry`、`LeaveConversation` 保持既有语义；
  `LeaveConversation` 仍执行停止生成逻辑（不再由顶部返回按钮使用）。
- 切换/新建操作 MUST 串行化（互斥锁），连续 `NewConversation` 每次创建独立会话。

## 4. 会话切换与面板状态转换

```text
面板默认关闭（false）
      │ ToggleHistory / 打开
      ▼
面板展开（true）
   │      │        │            │
   │      │        │            └── NewConversation（右上角按钮）→ 面板关闭 + 新建会话
   │      │        └── SelectConversation(id ≠ current) → 面板关闭 + 切换会话
   │      └── SelectConversation(id == current) → 面板关闭，保持当前会话/生成
   └── ToggleHistory / CloseHistory / 遮罩 / 关闭入口 / 系统返回 → 面板关闭，当前会话不变
```

**转换规则**:
1. **打开/关闭面板**：不调用 Repository、不取消 `generationJob`、不清空 `inputText`、
   不改变 `messagesSnapshot`；仅 `isHistoryOpen` 与 UI 同步。
2. **切换到其他会话**：
   - 记录切换前会话 ID/生成状态；若 `isGenerating` 则执行既有停止流程（取消收集协程，
     有内容保留 `STOPPED`、无内容删除占位，并调用 `repository.stopGeneration`）；
   - 取消旧会话 `observeConversation`/`observeMessages` 收集任务，清空消息快照与流式缓冲，
     避免旧会话数据串入；
   - 设置新 `conversationId`，调用 `setLastActiveConversationId`，重新订阅目标会话的标题与
     消息 Flow，清空 `inputText`；`isLoaded` 恢复 true；
   - 目标会话的消息、状态与生成负载不受原会话影响；原会话与部分回复已在步骤 1 持久化。
3. **选择当前会话**：仅关闭面板，不触发停止/加载，不修改 `messages` 与生成任务。
4. **新建会话**：
   - 关闭面板；如正在生成先执行停止流程；
   - 在互斥保护下 `createConversation()` → `setLastActiveConversationId(newId)` →
     清空旧消息并订阅新会话；新会话消息为空，页面显示既有对话空态；
   - 历史列表 Flow 收到新会话（最新 `updatedAt`）排在顶部并成为当前会话；原会话保留；
   - 连续点击每次创建独立新会话；最终停留在最后创建的新会话。
5. **失败/目标不存在处理**：创建失败或目标会话已不存在时，记录脱敏日志，保持当前会话与
   `messagesSnapshot` 可见状态，不崩溃；面板收起（若为面板触发的选择）或保持关闭（新建失败）。

**状态不变量**:
- 任一时刻只有一个 `conversationId` 对应 `messages`；切换期间旧会话消息不得出现在新会话页面；
- 历史面板 `historyConversations` 与 Room `observeConversations()` 最新快照一致；
- `isHistoryOpen` 不影响 `isGenerating`/`messages`/`inputText`；
- 面板开合状态不写入 Room/DataStore；应用重启后恢复为 `false`。

## 5. 持久化与恢复

- 不新增持久化字段；仅使用既有 `last_active_conversation_id` 记录当前会话。
- 应用启动：解析到有效活跃会话则加载该会话；会话不存在/无记录则调用现有
  `Load(null)` 创建新会话（既有行为）并写入活跃会话记录。
- 历史列表在应用重启后由 Room 恢复全部会话；标题/顺序与既有持久化一致。

## 6. 与既有数据契约的关系

- 遵循 `specs/001-multi-turn-chat/data-model.md` 中 `Conversation` / `Message` /
  `MessageStatus` 的字段约束与状态转换，不修改任何数据库字段或状态枚举；
- 历史面板仅新增 UI 展示模型与 `ChatUiState` 临时字段，不改变持久化模型。
