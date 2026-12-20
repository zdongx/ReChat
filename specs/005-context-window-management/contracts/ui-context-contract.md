# Contract: 上下文状态、手动整理与 MVI/仓库边界

**Feature**: `specs/005-context-window-management/spec.md` | **Date**: 2026-12-20

本契约定义 ViewModel/Compose 与仓库之间的上下文管理边界、状态语义、界面表现、可测试标识与
日志契约。界面只能读取不可变 `ChatUiState` 并上报 `ChatIntent`；不得直接访问摘要表、策略或
网络层。中文文案可微调，但状态语义与可测试锚点不得改变。

## 1. 仓库接口扩展（`ChatRepository` / `ChatRepositoryImpl`）

```kotlin
sealed interface SendMessageOutcome {
    data class Sent(val result: SendMessageResult) : SendMessageOutcome
    data object TooLong : SendMessageOutcome   // 写入前拒绝，FR-017
    data object Ignored : SendMessageOutcome   // 空白文本 / 会话不存在
}

sealed interface ManualCompactionOutcome {
    data object Completed : ManualCompactionOutcome
    data object NothingToCompact : ManualCompactionOutcome
    data object Failed : ManualCompactionOutcome
}

data class ContextUsage(
    val usagePercent: Int,   // 0..100，向下取整
    val isCompacted: Boolean,
    val canCompact: Boolean,
)

sealed interface StreamEvent {
    data class Delta(val text: String) : StreamEvent
    data object Compacting : StreamEvent          // 开始生成摘要时发出（新增）
    data object Completed : StreamEvent
    data class Failed(val error: StreamFailure) : StreamEvent
}

interface ChatRepository {
    // 既有方法语义不变，仅 sendMessage 返回值改为 SendMessageOutcome
    suspend fun sendMessage(conversationId: Long, text: String): SendMessageOutcome
    fun streamAssistantReply(conversationId: Long, assistantMessageId: Long): Flow<StreamEvent>
    suspend fun retryMessage(conversationId: Long, assistantMessageId: Long): Boolean

    // 新增
    fun observeContextUsage(conversationId: Long): Flow<ContextUsage>
    suspend fun compactContext(conversationId: Long): ManualCompactionOutcome
}
```

- `StreamFailure` 新增 `data object ContextTooLong : StreamFailure`（仅用于无法在硬上限内构造
  重试/生成请求的情况；`sendMessage` 前置校验已拒绝的新消息不会走到这里）。
- `observeContextUsage` 合并消息流与摘要流重新计算基线估算、是否已压缩与是否可手动整理；
  `COMPACTING` 状态不由此 Flow 表达（属于 ViewModel 临时叠加）。
- `streamAssistantReply`:
  - 在开始流式请求前执行上下文规划；需要生成摘要时先发出一次 `StreamEvent.Compacting`，随后
    生成并持久化摘要，再调用 `ModelStreamClient.stream` 发出 `Delta`/`Completed`/`Failed`；
  - 压缩未被触发时不发 `Compacting`，首帧/事件与既有行为一致；
  - 摘要失败按降级继续流式；构造请求仍超硬上限时发出 `StreamEvent.Failed(StreamFailure.ContextTooLong)`；
  - 取消（停止/切换/离开）时取消摘要调用与流式调用，不写半成品摘要，不留下重复/残缺消息；
  - 同一会话同一时刻最多一个压缩任务（仓库内互斥锁保护规划→生成→持久化，锁内重读最新摘要与
    消息）；重复/并发调用不产生重复摘要请求或重复摘要。
- `compactContext`:
  - 不依赖自动触发阈值；存在可压缩较早历史时生成/增量更新摘要并持久化 → `Completed`；
  - 无可压缩较早历史 → `NothingToCompact`（不发起模型调用）；
  - 摘要失败 → `Failed`（不降级裁剪、不写摘要、不损坏旧摘要）；取消时抛出取消异常且不写库。
- `sendMessage`:
  - 任何写入前以硬上限校验当前用户消息本身，超限 → `TooLong`（不插消息/占位、不改标题/时间、
    不发请求）；
  - 成功 → `Sent(SendMessageResult)`，其余与既有行为一致。
- 所有持久化访问按 `conversationId` 过滤；摘要只属于当前会话。

## 2. `ChatUiState` 扩展（不可变 `data class`）

| 字段 | 类型 | 默认值 | 说明 |
|---|---|---|---|
| context | `ContextUsageUi` | `ContextUsageUi(ContextStatus.NORMAL, 0, false)` | 当前会话上下文展示模型 |
| isCompacting | `Boolean` | `false` | 自动或手动压缩是否在途 |
| inputError | `String?` | `null` | 发送前超长提示；输入变化/成功发送/切换会话时清除 |
| contextNotice | `String?` | `null` | 手动整理失败提示；重新整理/成功/切换会话时清除 |

派生属性 `canSend` 更新为：
`inputText.isNotBlank() && !isGenerating && !isCompacting && conversationId != null`。

`ContextStatus`: `NORMAL` / `COMPACTING` / `COMPACTED`。
`ContextUsageUi`: `status: ContextStatus`、`usagePercent: Int`、`canCompact: Boolean`。

View 映射：
- `context.status = COMPACTING` 当 `isCompacting` 为真；否则 `COMPACTED` 当仓库 `isCompacted`
  为真；否则 `NORMAL`。
- `context.canCompact` 直接取仓库值；`context.usagePercent` 取仓库值（0..100）。

## 3. `ChatIntent` 扩展

| Intent | 触发时机 | 状态效果 |
|---|---|---|
| `CompactContext`（新增） | 点击“整理上下文” | 仅当非生成中、非压缩中且 `context.canCompact` 时生效；置 `isCompacting=true`、清除旧 `contextNotice`、取消可取消 Job 调用 `repository.compactContext`；`Completed` → 清除压缩中（状态随摘要流更新为 `COMPACTED`）；`NothingToCompact` → 清除压缩中；`Failed` → 清除压缩中并设 `contextNotice="上下文整理失败，请稍后重试"`；不满足条件时静默忽略 |
| `Send`（既有，更新） | 点击发送 | 置 `isGenerating=true`；若 `sendMessage` 返回 `TooLong`：恢复 `inputText` 原文（不清空用户输入）、设 `inputError="消息过长，超出模型上下文容量"`、`isGenerating=false`，不产生消息/占位/请求；`Ignored` 保持既有静默处理；`Sent` 后清除 `inputError` 并进入既有流式流程 |
| `StopGeneration`（既有，扩展） | 点击停止 | 若正在生成：沿用既有取消逻辑并清除 `isCompacting`/占位；若仅手动整理在途（非生成）：取消手动整理 Job、清除 `isCompacting` 与临时状态（无 AI 占位需清理）；未在生成/压缩时忽略 |
| `InputChanged`（既有，扩展） | 输入变化 | 更新 `inputText` 并清除 `inputError`（原有其他行为不变） |
| `SelectConversation` / `NewConversation` / `Load` / `LeaveConversation`（既有，扩展） | 切换/新建/加载/离开 | 取消在途生成/手动整理并重置上下文临时状态（`isCompacting=false`、`contextNotice=null`、`inputError=null`）；目标会话从自身 `observeContextUsage` 更新，源会话不受影响 |

流式事件映射：
- `StreamEvent.Compacting` → `isCompacting=true`（同步 `context.status=COMPACTING`）。
- 首个 `Delta`/`Completed`/`Failed` 或生成协程终止 → `isCompacting=false`。
- 流因取消终止 → `isCompacting=false`、`isGenerating=false`，清理空占位（沿用既有）。
- 失败为 `ContextTooLong` 时该 AI 消息状态按 `FAILED` 展示，界面错误文案区分为
  “消息过长，超出模型上下文容量”（非通用“生成失败，点击重试”文案）。

## 4. 界面展示规则与测试标识

| 条件/状态 | 界面表现 | testTag |
|---|---|---|
| 会话已加载且存在会话 ID | 消息列表与输入栏之间展示上下文状态栏（不遮挡消息、不干扰滚动/输入） | `context_status_bar` |
| `context.status == NORMAL` | 文案：`上下文占用 {usagePercent}%` | `context_status_text` |
| `context.status == COMPACTED` | 文案：`上下文已压缩 · 占用 {usagePercent}%` | `context_status_text` |
| `context.status == COMPACTING` | 文案：`正在整理上下文…`（同时保持停止可用） | `context_status_text` |
| `context.canCompact == false` 或 `isGenerating` 或 `isCompacting` | “整理上下文”按钮不可用（禁用态）；仍可见但不可点击 | `context_compact_button` |
| `context.canCompact == true` 且非生成/压缩中 | “整理上下文”按钮可用；点击发 `CompactContext` | `context_compact_button` |
| `contextNotice != null` | 状态栏下方展示错误提示文案（使用错误色 token） | `context_notice` |
| `inputError != null` | 输入栏区域展示 `消息过长，超出模型上下文容量`（错误色 token），输入内容保留 | `input_error` |
| 生成中或压缩中 | 输入栏“停止”按钮可用（生成中按既有；压缩中取消压缩）；发送不可用 | 既有 `stop` 按钮测试锚点 |
| `AI 消息 FAILED` 且失败原因为 `ContextTooLong` | 展示保留内容（如有）与“消息过长，超出模型上下文容量”，可重试入口按既有 `canRetry` 规则 | 既有消息气泡测试锚点 |

视觉约束：
- 上下文状态栏只使用 `ChatVisualTokens` 与 Material3 主题颜色，不在 `ui/` 中硬编码颜色；
  跟随系统浅/深色与动态字号，文本不因动态字号溢出/截断关键状态信息。
- 状态栏高度紧凑，始终可见但不抢占消息列表主要空间；消息列表滚动/流式追加不因状态更新抖动。

## 5. 可观测性契约（日志事件与允许字段）

事件名（`AppLogger.event` / `error`）:
- `compaction_started`：自动/手动压缩开始（字段：`conversationId`, `phase`, `messageCount` 可选）；
- `summary_generated`：摘要生成成功（`conversationId`, `coveredCount`, `chunkCount`, `durationMs`）；
- `compaction_completed`：摘要持久化完成（`conversationId`, `coveredCount`, `durationMs`, `usagePercent`）；
- `compaction_failed`：摘要失败（`error` 日志，`conversationId`, `errorType`, `phase`, `durationMs`）；
- `compaction_fallback_trimmed`：降级裁剪应用（`conversationId`, `messageCount`, `fallback=true`）；
- `compaction_cancelled`：压缩被取消（`conversationId`, `phase`）；
- `context_too_long_rejected`：发送前超长拒绝（`conversationId` 可选）；
- `model_completion_failed`：摘要补全请求失败（`errorType`/`code`/`status`）。
- `RedactingLogger.allowedKeys` 新增仅限数值/枚举元数据：`messageCount`、`coveredCount`、
  `chunkCount`、`usagePercent`、`fallback`、`phase`；其余字段按白名单丢弃。

隐私禁止项：任何日志、异常消息、UI 错误详情、测试快照均不得包含消息原文、摘要正文、摘要
提示词、API Key 或用户身份信息；测试仅用合成数据。

## 6. 并发、资源与恢复约束

- ViewModel：生成 Job 与手动整理 Job 均在 `viewModelScope` 管理；切换/新建/离开/停止时取消；
  `resetConversationState` 同时取消 `observeContextUsage` 收集 Job 并重置上下文临时字段。
- 仓库：压缩临界区由互斥锁保护；摘要调用可取消并关闭底层连接；摘要持久化仅在完整成功且协程
  仍活跃时执行；摘要查询/写入均带 `conversationId`。
- 进程终止：无半成品摘要；重启后既有摘要与消息完整恢复；遗留 `GENERATING` 消息按既有规则
  标记为 `INTERRUPTED` 并可重试。
