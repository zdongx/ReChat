# Data Model: 会话上下文窗口管理与压缩摘要

**Feature**: `specs/005-context-window-management/spec.md` | **Date**: 2026-12-20

本文件定义上下文窗口与摘要相关的持久化模型、领域模型、预算策略、状态转换与不变量。设计
延续 `specs/001-multi-turn-chat/data-model.md`：消息与会话表保持不变，新增 1:1 的会话摘要表。

## 1. 实体与关系

```text
Conversation (1) ──────< (N) Message
     │
     └── (0..1) ContextSummary   （外键 conversation_id → conversations.id，级联删除）
```

- `Conversation` 与 `Message` 结构、语义、状态机完全不变（见 001 `data-model.md`）。
- 每个会话最多保存一份当前有效 `ContextSummary`（较早历史的增量摘要）；会话不存在时摘要不存在。
- 原始消息永不被压缩流程修改或删除；摘要只影响发往模型的请求上下文。

## 2. ContextSummary（上下文摘要）

**领域模型** `com.specktest.chat.domain.models.ContextSummary`
**Room 表** `context_summaries`（`ContextSummaryEntity`，schema v2）

| 字段 | 类型（领域/Kotlin） | Room 列 | 约束 | 说明 |
|---|---|---|---|---|
| conversationId | `Long` | `conversation_id INTEGER NOT NULL PRIMARY KEY` | 主键；FK → `conversations(id)` ON DELETE CASCADE | 所属会话，1:1 |
| content | `String` | `content TEXT NOT NULL` | 去首尾空白后非空；不得存空摘要 | 摘要正文，不包含 `system` 包装前缀 |
| coveredThroughMessageId | `Long` | `covered_through_message_id INTEGER NOT NULL` | 单调递增（同一会话内） | 已纳入摘要的最后一条消息 ID；所有 `id ≤ 该值` 的消息视作已覆盖 |
| updatedAt | `Long` | `updated_at INTEGER NOT NULL` | epoch millis | 最近生成/更新时间 |

**校验与派生规则**:
- 仅当摘要生成完整成功且通过非空校验后才写入；失败/取消不写入、不覆盖旧摘要。
- 新摘要的 `coveredThroughMessageId` = 本次纳入摘要的最后一条可压缩较早消息的 `id`，且必须
  ≥ 旧摘要的 `coveredThroughMessageId`；增量合并只处理 `id > 旧 coveredThroughMessageId` 的
  可压缩较早消息。
- 摘要正文不得写入日志、不得修改标题或消息表。
- 读取时若 `content.isBlank()`（异常数据）视为无摘要（按降级路径容错，不崩溃）。
- 会话删除时由外键级联删除该摘要（FR-013）。

**DAO 契约**（`ContextSummaryDao`）:
- `observeSummary(conversationId): Flow<ContextSummaryEntity?>` — 观察单个会话摘要；
- `getSummary(conversationId): ContextSummaryEntity?` — 读取当前摘要；
- `upsert(entity)` — `INSERT OR REPLACE` 原子写入/更新。

## 3. ContextWindowPolicy（上下文窗口策略，非持久化）

**领域对象** `com.specktest.chat.domain.context.ContextWindowPolicy`，由 `ModelConfig.contextWindowTokens`
构造；无用户设置界面。

| 项 | 规则/默认值 | 说明 |
|---|---|---|
| capacity (`C`) | `ModelConfig.contextWindowTokens`，默认 `32_768`；可经 `MODEL_CONTEXT_WINDOW` 覆盖 | 模型上下文容量上限（token 估算单位） |
| trigger (`T`) | `floor(0.80 × C)` | 估算长度 > T 时自动压缩（FR-003） |
| hardLimit (`H`) | `floor(0.90 × C)` | 任何正常请求的硬上限，保留 10% 安全余量 |
| recentBudget (`R`) | `floor(0.35 × C)` | 超过最少保留条数后，最近原文消息的估算预算 |
| summaryReserve (`S`) | `floor(0.20 × C)` | 规划阶段摘要预留预算（最终仍以实际摘要裁剪校验） |
| minRetainedMessages | `4` | 最近至少保留的非空消息条数（正常交替下为最近 2 轮完整对话） |
| requestOverheadTokens | `256` | 每次请求固定开销估算 |
| messageOverheadTokens | `8` | 每条消息固定开销估算 |
| summaryInputBudget | `floor(0.50 × C)` | 单次摘要调用输入估算上限（含提示词与已有摘要） |
| summaryTimeoutMs | `20_000` | 单次摘要调用超时，超时按失败降级 |

**长度估算规则**（`TokenEstimator`，纯函数、确定性、保守）:
- `estimateText(text) = ceil(text.toByteArray(UTF_8).size / 2.0)`；
- `estimateMessage(content) = estimateText(content) + messageOverheadTokens`；
- `estimateRequest(messages) = requestOverheadTokens + Σ estimateMessage(content)`；
- 空字符串估算为 0 文本 token（仍含消息开销）；所有计算结果均为非负整数。

**预算派生（整数向下取整）**: `T = C * 80 / 100`、`H = C * 90 / 100`、`R = C * 35 / 100`、
`S = C * 20 / 100`、`summaryInputBudget = C * 50 / 100`。

## 4. ContextUsage 与界面上下文状态（非持久化）

**领域模型** `com.specktest.chat.domain.models.ContextUsage`（仓库经 `observeContextUsage` 暴露）:

| 字段 | 类型 | 说明 |
|---|---|---|
| usagePercent | `Int` | 当前基线估算占用百分比：`min(100, estimate(基线) * 100 / C)` 向下取整；基线 = 有摘要时“摘要消息 + 覆盖边界之后非空消息”，否则“全部非空消息”（排除空占位） |
| isCompacted | `Boolean` | 当前会话是否存在有效摘要 |
| canCompact | `Boolean` | 覆盖边界之后、最近 4 条非空消息之前是否存在至少一条非空消息（可手动整理） |

**界面模型**（`ContextUsageUi`，`ChatUiState` 内）:
- `status: ContextStatus` = `NORMAL`（无摘要且未在压缩）/ `COMPACTING`（自动或手动压缩在途）/
  `COMPACTED`（存在有效摘要且未在压缩）；
- `usagePercent: Int`；
- `canCompact: Boolean`；
- `COMPACTING` 为 ViewModel 临时叠加状态：自动压缩由 `StreamEvent.Compacting` 置位并在首个
  `Delta`/`Completed`/`Failed` 或协程终止时清除；手动整理由 Intent 置位并在完成/失败/取消时清除；
- `usagePercent` 来自 `observeContextUsage`，在消息/摘要持久化变化后更新（不包含流式内存中
  的未完成回复文本）。

## 5. 上下文规划模型（纯函数，输入输出）

**组件** `com.specktest.chat.domain.context.ContextPlanner`（无 Android/IO 依赖）。

输入：`messages`（按 `id ASC`、仅目标消息之前的非空内容消息）、`summary: ContextSummary?`、
`policy`。输出 sealed `ContextPlan`:

| 类型 | 载荷 | 含义 |
|---|---|---|
| `NoCompaction` | `requestMessages`、`estimatedTokens`、`trimsApplied` | 基线未超阈值，直接发送（或仅做硬上限裁剪） |
| `Compact` | `existingSummary`、`eligibleMessages`（按时间顺序）、`retainedMessages` | 需要生成/更新摘要；`eligibleMessages` 全部在保留尾部之前、旧覆盖边界之后；`retainedMessages` 含最新消息原文 |
| `TooLongForWindow` | — | 当前消息（连同年开销）无法适配硬上限 |
| `ManualCompact` | `existingSummary`、`eligibleMessages`、`retainedMessages` | 手动整理规划；无可压缩较早消息时由调用方映射为 no-op |

规划不变量：
1. `eligibleMessages` 与 `retainedMessages` 互斥，且 `eligible` 全部早于 `retained`；
2. 最新一条消息始终在 `retainedMessages` 中且绝不出现在 `eligibleMessages`；
3. 已有摘要时，`eligible` 与 `retained` 仅取 `id > summary.coveredThroughMessageId` 的消息；
4. 正常交替消息下，`retainedMessages.size ≥ min(4, 可用消息数)`（受硬上限约束除外）；
5. `NoCompaction.requestMessages` 长度估算 ≤ `H`（否则为 `TooLongForWindow`）；
6. 覆盖边界单调：新摘要边界 = `eligibleMessages.last().id` > 旧边界。

`ContextSummaryGenerator` 依赖 `ModelCompletionClient`，输入 `existingSummary`、`eligibleMessages`、
`policy`，输出 `Success(content)` 或 `Failure(failure)`；内部按 `summaryInputBudget` 分段并顺序
折叠合并（见 `research.md` R-4）。

## 6. 摘要与压缩状态转换

### 6.1 持久化摘要状态

```text
(无摘要) --压缩成功且完整校验--> 摘要 A（covered = m_k）
摘要 A   --再次压缩成功（仅 m_k 之后新 eligible）--> 摘要 B（covered = m_j, j > k）
摘要 A   --摘要失败 / 取消 / 进程终止--> 摘要 A（不变）
(无摘要) --摘要失败 / 取消 / 进程终止--> (无摘要)（不变）
摘要 A   --FALLBACK 降级裁剪（不生成摘要）--> 摘要 A（不变）；仅请求上下文被裁剪
```

转换规则：
1. **自动压缩**：仅在基线估算 > `T` 且存在 `eligibleMessages` 时进入；先发 `StreamEvent.Compacting`，
   生成摘要成功后、协程仍活跃时原子 upsert，再构造请求并进入流式回复。
2. **增量更新**：先读取当前摘要，规划只包含 `id > coveredThroughMessageId` 的较早消息；生成时
   把旧摘要文本作为折叠起点；成功后写入新正文与新边界。
3. **失败降级**：任一步失败 → 不写摘要、不删旧摘要；以旧基线按 `H` 裁剪最旧非当前消息（必要时
   确定性截断摘要前缀）后继续本轮回复，并记录 `compaction_failed`/`compaction_fallback_trimmed`。
4. **取消**：压缩取消（用户停止、切换/新建会话、离开页面）→ 不写摘要、不覆盖旧摘要、删除
   空 AI 占位（生成中取消时由既有 `persistStopped` 完成）、解除互斥锁；手动整理取消同样不写库。
5. **手动整理**：不依赖阈值；有 `eligible` 才执行，成功后写入摘要；无 `eligible` 返回
   `NothingToCompact`；失败返回 `Failed`（不降级、不写库，界面显示提示）。
6. **会话隔离**：所有查询与写入必须带 `conversationId` 过滤；新会话无摘要；禁止跨会话读取或
   复用摘要。

### 6.2 请求上下文构造

```text
无摘要、未超阈值：
  [最近消息原文...（含当前用户消息）]

有摘要、未超阈值：
  [system: "本会话较早对话摘要：\n<content>", 覆盖边界之后的消息原文...]

自动压缩成功后：
  [system: 较早对话摘要（新建/更新）] + [retained 消息原文...（含当前用户消息）]
  （若实际估算 > T：剔除最旧非当前 retained；若仅当前消息仍 > T：确定性截断摘要前缀；
    最终必须 ≤ H）
```

- 目标 AI 占位消息（本次生成的新占位或重试目标）不进入上下文；只取 `id < 目标消息 id` 的
  非空内容消息。
- `STOPPED` 且含部分内容的 AI 回复参与；内容为空的失败/占位消息不参与。
- 摘要消息与原始消息按上述时间顺序排列，无重复、无遗漏、无乱序。

## 7. 发送前超长校验

- `sendMessage(conversationId, text)` 在任何数据库写入之前，以 `hardLimit H` 估算
  `estimateMessage(text) + requestOverheadTokens`；超过 `H` 时返回 `TooLong`，不创建用户消息、
  不创建 AI 占位、不改变会话标题/时间、不发起请求。
- 重试路径若既有历史 + 当前消息无法在硬上限内构造请求，流式返回值 `StreamFailure.ContextTooLong`，
  消息终态为 `FAILED`（可重试，但界面展示明确的超长错误文案）。

## 8. 数据库迁移（Room v1 → v2）

- `AppDatabase` 版本 1 → 2，实体集合新增 `ContextSummaryEntity`；导出 schema `2.json`（KSP 生成）。
- `MIGRATION_1_2` 仅新增表，不触碰 `conversations` / `messages`：

```sql
CREATE TABLE IF NOT EXISTS `context_summaries` (
    `conversation_id` INTEGER NOT NULL,
    `content` TEXT NOT NULL,
    `covered_through_message_id` INTEGER NOT NULL,
    `updated_at` INTEGER NOT NULL,
    PRIMARY KEY(`conversation_id`),
    FOREIGN KEY(`conversation_id`) REFERENCES `conversations`(`id`)
        ON UPDATE NO ACTION ON DELETE CASCADE
)
```

- 迁移保证既有会话/消息/活跃会话偏好完整保留；回退不涉及旧 schema 变更。数据库构建器不得使用
  `fallbackToDestructiveMigration`。

## 9. ModelConfig 扩展（非持久化）

| 字段 | 类型 | 来源与规则 |
|---|---|---|
| baseUrl / modelName / apiKey | `String` | 既有行为不变 |
| contextWindowTokens | `Int` | 默认 `32_768`；`fromBuildConfig` 解析 `MODEL_CONTEXT_WINDOW`（`local.properties` 或同名环境变量），为正整数时采用，否则回退默认值；`BuildConfig.MODEL_CONTEXT_WINDOW` 以字符串注入 |

## 10. 持久化与恢复保证

- 原始消息：任何压缩/降级/取消/失败后，内容、顺序、状态 100% 不变（SC-003）。
- 摘要：仅在完整生成并校验成功后原子写入；重启后直接复用（SC-005）。
- 进程终止发生在摘要生成中：不产生半成品摘要；既有摘要与消息保持完整（SC-008）。
- 会话删除级联清理摘要；不会产生孤立摘要行（FR-013）。
- Room v2 与既有 v1 数据完全兼容（宪法 V）。
