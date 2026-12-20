# Research: 会话上下文窗口管理与压缩摘要

**Feature**: `specs/005-context-window-management/spec.md` | **Date**: 2026-12-20

本阶段解决 `plan.md` 中所有技术未知项，固化上下文容量、估算、触发、摘要生成、持久化、
界面状态与失败/取消处理的设计决策。所有决策均在不新增第三方依赖、不偏离既有 Android /
Kotlin / MVI / 流式架构的前提下作出。

---

## R-1 上下文容量上限的来源

**Decision**: 在现有 `ModelConfig` 中新增 `contextWindowTokens: Int`，默认值
`DEFAULT_CONTEXT_WINDOW_TOKENS = 32_768`；`fromBuildConfig(...)` 增加可选参数
`contextWindowRaw: String = ""`，解析为正整数时覆盖默认值，否则回退默认值。`BuildConfig`
新增字符串字段 `MODEL_CONTEXT_WINDOW`，取自 `local.properties`（或同名环境变量），
`local.properties.example` 增加注释示例；模型配置仍不新增用户可编辑的设置界面。

**Rationale**:
- 规格 FR-001 要求“配置未明确指定时使用适用于当前模型的默认容量”，且假设中明确不新增设置
  界面。32,768 对当前主流 OpenAI 兼容模型是保守下界，不会低估容量需求；对更大窗口模型，
  只是更早触发压缩，安全且行为一致。
- 通过 `MODEL_CONTEXT_WINDOW` 允许开发/测试把容量调小（例如 1024）以快速端到端验证压缩路径，
  满足 `quickstart.md` 的可验证性。
- 保持 `ModelConfig` 构造参数末尾新增默认值，现有三参数调用（测试与 `AppContainer`）兼容。

**Alternatives considered**:
- 按模型名硬编码容量映射表：模型名/接入点 ID 不可枚举且易失效，维护成本高于收益，违背简洁性。
- 新增应用内设置页让用户填写窗口大小：超出规格范围且增加 UI/持久化复杂度。
- 固定容量常量并禁止覆盖：无法在开发验证时低成本触发压缩，测试只能构造超长文本。

---

## R-2 上下文长度估算

**Decision**: 采用确定性、偏保守的本地估算，不引入 tokenizer 依赖：
- 文本估算：`ceil(UTF-8 字节数 / 2)`；
- 每条消息额外计 `MESSAGE_OVERHEAD_TOKENS = 8`；
- 每次请求额外计 `REQUEST_OVERHEAD_TOKENS = 256`（角色标记、协议包装与系统开销）；
- 摘要消息按实际文本估算并计入消息开销；
- 估算函数纯函数、无副作用，独立单元测试覆盖中英文、emoji、空串与大批量消息。

**Rationale**:
- 不新增依赖（宪法 III）；结果确定性、可复现、可单元测试，且对中文（约 1~1.5 token/字）与
  英文（约 4 字符/token）均为 1.5~2 倍以上的保守高估，符合规格“确保估算不低估实际发送内容”。
- 保守估计的代价是更早触发压缩、保留的最近消息略少，但不影响正确性。

**Alternatives considered**:
- 引入 tiktoken/模型 tokenizer 绑定：依赖体积/版本绑定复杂，且不同兼容服务分词器不同。
- 简单按字符数估算：对中文/emoji 与多字节字符严重低估，可能超限。

---

## R-3 触发阈值、硬上限与最近消息保留策略

**Decision**: 以容量 `C` 计算派生预算（整数运算，向下取整）：
- 自动触发阈值 `T = floor(0.80 × C)`；
- 硬上限 `H = floor(0.90 × C)`（保留至少 10% 安全余量）；
- 最近消息保留预算 `R = floor(0.35 × C)`；
- 摘要预留预算 `S = floor(0.20 × C)`（用于规划阶段预留，最终以实际摘要长度校验）；
- 最近保留至少 `MIN_RETAINED_MESSAGES = 4` 条非空内容消息（正常交替下即最近 2 轮完整对话）。

规划规则：
1. 构造基线上下文：若会话已有摘要，基线 = 摘要消息 + 覆盖边界之后的消息；否则基线 = 全部
   非空内容消息（按 `id ASC`，排除当前目标 AI 占位消息、仅取 `id < 目标消息 id` 的消息）。
2. 若 `estimate(基线) ≤ T`：不压缩，直接发送基线（若仍超过 `H` 则走降级裁剪）。
3. 若 `estimate(基线) > T`：从最新消息向前选择保留尾部：
   - 始终保留最新一条消息（当前用户消息）原文；
   - 保留尾部不足 4 条时，只要“已有摘要 + 候选 + 已保留”估算不超过 `H` 就继续向前保留；
   - 已保留 ≥ 4 条后，仅当“候选 + 已保留”消息估算不超过 `R` 且“已有摘要 + 候选 + 已保留”
     不超过 `T` 时继续保留；
   - 其余位于摘要覆盖边界之后、保留尾部之前的非空消息为“可压缩较早历史”；
   - 当前最新消息绝不被纳入摘要。
4. 若存在可压缩较早历史：生成/增量更新摘要并持久化，压缩后构造
   `[system: 较早对话摘要] + 保留尾部原文`；若实际摘要导致总估算 > `T`，从保留尾部最旧且
   非当前消息开始剔除直到 ≤ `T`；若仅剩当前消息仍超 `T`，按预算确定性截断摘要文本前缀；
   最终必须 ≤ `H`，否则判定为 `TooLongForWindow`。
5. 若无可压缩较早历史且总估算 > `T`：不生成摘要，按硬上限 `H` 确定性剔除最旧且非当前消息；
   若仍 > `H` 则 `TooLongForWindow`。
6. 手动整理使用与规则 3 相同的保留尾部划分（不依赖 `T`）：只要覆盖边界之后、保留尾部之前
   存在非空消息即可压缩；否则返回 `NothingToCompact`。

**Rationale**:
- 80% 触发 + 90% 硬上限与规格 FR-003/SC-002 一致，压缩后目标 ≤ 80%，并保证任何正常请求
  不超过容量上限。
- 摘要预留 20% 让规划阶段可预期压缩后能回到阈值以内；最终仍以实际摘要逐级裁剪兜底。
- 至少 4 条消息保证最近 2 轮对话原文与指代关系。

**Alternatives considered**:
- 按固定消息条数（如最近 10 条）保留：长消息/短消息下上下文占用不可控。
- 仅保留最近 1 轮：多轮指代容易丢失。
- 触发即压缩到固定百分比且不再校验：摘要过长时仍可能超限。

---

## R-4 摘要生成方式与模型调用

**Decision**: 使用当前已配置的同一模型发起 OpenAI 兼容的**非流式**内部补全请求
（`stream = false`），新增独立接口 `ModelCompletionClient` 与实现
`OpenAiCompatModelCompletionClient`（Retrofit `Call<ResponseBody>` + 可取消协程桥接 +
`kotlinx.serialization` 手动解析响应）。摘要提示词约定：
- 系统提示：将会话较早历史压缩为摘要，保留关键事实、用户偏好与约束、已达成结论或决定、未完成
  事项与指代关系，去除寒暄，不添加新信息，只输出摘要正文，目标不超过约 400 个中文字符；
- 用户消息：已有摘要（如有）+ 本轮待汇总的较早消息转录（标注用户/AI 角色）；
- 输出校验：去除首尾空白后为空 → 视为摘要失败。

增量合并与分段汇总：
- 输入为“已有摘要（如有）+ 覆盖边界之后新增的可压缩较早消息”，按时间顺序；
- 若汇总输入超出单次摘要输入预算 `floor(0.50 × C)`（计入固定提示词与已有摘要），按消息边界
  分段；单条消息本身超预算时对其文本做确定性前缀截断并加省略标记；分段顺序折叠：每一段把
  “当前累计摘要 + 本段消息”合并为新的累计摘要，最终结果为最后一段输出；
- 任何一段失败/超时/空结果 → 整次压缩失败，不写入摘要；
- 单次摘要调用超时 `SUMMARY_TIMEOUT_MS = 20_000`（`withTimeoutOrNull` 包装；超时转为失败，
  外层协程取消仍按取消传播并取消底层请求）。

**Rationale**:
- 模型自身生成的摘要对语义压缩质量最高，且完全复用现有模型配置与协议；非流式调用不干扰
  流式回复的生命周期与界面状态。
- 分段折叠保证超长会话（远超容量数倍）下摘要请求自身不超限，满足规格 Edge Case。
- 超时 20s 与 SC-004（95% 在 15s 内完成）兼容，慢请求可在超时后降级而不是无限等待。

**Alternatives considered**:
- 本地抽取式/截取式摘要：无需网络但丢失语义与指代关系，无法满足 FR-006。
- 复用流式接口拼接完整摘要：需要额外状态机与流式错误处理，非流式接口更简单可靠。
- 直接把历史截断后继续对话：会丢失早期关键信息，用户不可感知，不满足“摘要/压缩”目标。

---

## R-5 摘要注入方式与请求上下文格式

**Decision**:
- 在发往模型的对话请求中，摘要作为首条 `{"role":"system","content":"本会话较早对话摘要：\n<摘要正文>"}`
  消息注入；随后为未压缩的最近消息原文与当前最新用户消息原文（保持 `user`/`assistant` 角色，
  按时间顺序）。
- 这是对 `specs/001-multi-turn-chat/contracts/model-api.md` v1 的兼容扩展：原请求仅含
  `user`/`assistant`；新增可选的前置 `system` 摘要消息与 `stream=false` 的内部摘要请求。
  不修改既有 `stream=true` 流式请求/响应格式与解析规则。
- 摘要生成请求本身不显示在会话消息列表中，不写入消息表，不影响标题/消息状态。

**Rationale**: OpenAI 兼容协议原生支持 `system` 角色；单条前缀 system 消息清晰表达“这是较早
历史摘要”且便于测试断言；不侵入原有消息 DTO 的 user/assistant 约定。

**Alternatives considered**: 把摘要作为伪造的 assistant/user 消息注入：会污染角色语义并可能
被模型当作真实对话；追加到当前用户消息内：干扰用户原文且难以测试。

---

## R-6 摘要持久化与数据库迁移

**Decision**: Room schema 升级到 v2，新增 `context_summaries` 表（`ContextSummaryEntity`）：
- `conversation_id` 主键、外键 `conversations(id) ON DELETE CASCADE`；
- `content` 摘要正文；
- `covered_through_message_id` 摘要已覆盖的最后一条消息 ID（单调递增）；
- `updated_at` 更新时间。

新增 `ContextSummaryDao`（观察、读取、upsert）；`AppDatabase` 注册实体、版本 2，并提供
`MIGRATION_1_2`（仅 `CREATE TABLE context_summaries ...`，不修改既有表）；`AppContainer`
通过 `.addMigrations(MIGRATION_1_2)` 构建数据库，不使用破坏性迁移。导出 schema `2.json`
（由 KSP 重新生成，不手工修改）。会话删除（未来若提供）通过外键级联清理摘要。

**Rationale**: 1:1 摘要数据独立存表，保持消息表不可变；外键级联天然满足 FR-013；增量迁移
保证既有用户会话/消息零丢失（宪法 V 与既有兼容承诺）。

**Alternatives considered**:
- 在 `conversations` 表加摘要列：会话行膨胀且每次更新会话元数据都会触及大文本，查询投影变复杂。
- 存 DataStore/文件：无法与会话外键级联、难以原子更新与 Flow 观察。
- 破坏性重建数据库：会丢失用户历史，绝对不可接受。

---

## R-7 失败降级、取消与并发安全

**Decision**:
- **摘要失败降级**：任何摘要阶段失败（配置缺失、网络、超时、HTTP 错误、解析错误、空结果、
  摘要输入无法构造）→ 记录诊断日志，保持已有摘要不变（不写入新摘要），使用“已有摘要（如有）
  + 覆盖边界之后的全部消息”作为基线，按硬上限 `H` 剔除最旧且非当前消息；若仍超 `H`，按预算
  截断已有摘要前缀；仍超限则返回 `TooLongForWindow`。本轮回复继续（若网络中断导致回复本身
  失败，走既有失败/重试路径）。
- **发送前超长校验**：`sendMessage` 在写入任何消息前以硬上限 `H` 估算当前用户消息本身（含
  请求/消息开销）；超限返回 `SendMessageOutcome.TooLong`，不插入消息、不发起请求。
- **取消**：摘要调用通过 `suspendCancellableCoroutine` 绑定 Retrofit `Call.cancel()`；流式回复
  在压缩阶段被取消时，`streamAssistantReply` 既有 `CancellationException` 路径删除空 AI 占位并
  保留用户消息；摘要仅在完整生成并校验通过后、且协程仍活跃时写入（单条 upsert 原子），取消
  不会留下半成品摘要；手动整理被取消同样不写入。切换/新建会话通过 ViewModel 取消生成或手动
  整理 Job 复用同一取消路径。
- **并发互斥**：仓库内单个 `compactionMutex`（`Mutex.withLock`）保护“规划→生成→持久化”临界区；
  持有锁后重新读取最新消息与摘要再规划，重复触发自然变为 no-op 或基于新摘要继续；手动整理
  与自动压缩不会并发发出摘要请求。手动整理在生成期间、任一压缩进行中由 ViewModel 拒绝。
- **进程终止**：摘要生成过程不写库；终止后重启只看到旧摘要或无摘要，消息表按既有规则恢复，
  不产生半成品摘要。

**Rationale**: 压缩是辅助流程，不能成为新失败点；写入发生在完整校验之后保证原子性；锁内
重读保证与流式/手动操作的顺序一致性（FR-015~FR-021）。

**Alternatives considered**:
- 摘要写入后再校验：可能持久化无效/超长摘要。
- 全局禁用压缩直到网络恢复：阻塞用户对话。
- 无锁依赖 UI 单线程：仓库层并发测试与未来入口无法保证 FR-020。

---

## R-8 界面状态与手动整理（MVI）

**Decision**:
- 领域/仓库暴露 `observeContextUsage(conversationId): Flow<ContextUsage>`（合并消息流与摘要流）：
  计算当前基线估算占用百分比（`floor(estimate × 100 / C)` 截断到 0..100）、是否已压缩
  （存在摘要）、是否可手动整理（覆盖边界之后、最近 4 条非空消息之前存在非空消息）。
- `ChatUiState` 新增：
  - `context: ContextUsageUi`（`ContextStatus` = `NORMAL` / `COMPACTING` / `COMPACTED`，
    `usagePercent: Int`，`canCompact: Boolean`）；
  - `isCompacting: Boolean`（独立于 `isGenerating`；自动压缩设前者，手动整理也设前者）；
  - `inputError: String?`（发送前超长提示，输入变化即清除）；
  - `contextNotice: String?`（手动整理失败提示，切换会话/重新整理/成功时清除）。
- `ChatIntent` 新增 `CompactContext`；`StreamEvent` 新增 `Compacting` 供自动压缩开始时通知
  ViewModel 进入压缩中状态。`canSend` 收紧为 `!isGenerating && !isCompacting`；停止按钮在
  `isGenerating || isCompacting` 时可用：生成中的停止沿用既有逻辑，纯手动压缩中停止仅取消
  手动整理 Job 并复原状态（无 AI 占位可清理）。
- UI 在消息列表与输入栏之间新增紧凑、不干扰阅读的状态栏（`ContextStatusBar`），沿用
  `ChatVisualTokens`/Material3 颜色，不引入硬编码颜色与新依赖：显示状态文案、占用百分比、
  “整理上下文”按钮与错误提示；新 testTag 见 `contracts/ui-context-contract.md`。

**Rationale**: 完全沿用单 `ChatViewModel` MVI 单向数据流；`isCompacting` 与 `isGenerating`
分离使“压缩中可停止、手动压缩不显示 AI 占位生成”等状态可区分且可测；手动整理失败必须可见
（宪法 IV）。

**Alternatives considered**:
- 新建独立 ContextViewModel/状态源：破坏单一数据源与既有架构简洁性。
- 仅用日志暴露压缩状态：不满足 FR-022/FR-023 的可感知与手动操作要求。

---

## R-9 可观测性与隐私

**Decision**: 复用 `AppLogger`/`RedactingLogger`，新增事件：
`compaction_started`、`compaction_completed`、`compaction_failed`、`compaction_fallback_trimmed`、
`compaction_cancelled`、`summary_generated`、`context_too_long_rejected`、
`model_completion_failed`。`RedactingLogger.allowedKeys` 仅增加数值/枚举类元数据：
`messageCount`、`coveredCount`、`chunkCount`、`usagePercent`、`fallback`、`phase`；
`durationMs`、`errorType`、`code`、`conversationId`、`messageId`、`status` 已存在。
禁止记录消息原文、摘要正文、提示词、API Key 或用户身份；未列入白名单的字段被丢弃。

**Rationale**: 满足宪法 IV 与 FR-024：能观测压缩阶段、失败原因、覆盖/分段数量与耗时，同时
维持既有白名单脱敏模型。

**Alternatives considered**: 自由格式日志输出摘要文本用于调试：违反隐私约束，不可接受。

---

## R-10 测试策略（测试优先）

**Decision**: 遵循红-绿-重构，新增/更新测试如下（FR→测试映射见 `plan.md`）：
- 纯函数单测：`TokenEstimatorTest`、`ContextPlannerTest`、`ModelConfigTest`；
- 网络层：`ModelCompletionClientTest`（MockWebServer 验证 `stream=false` 请求、响应解析、
  HTTP/网络/超时/空内容/畸形 JSON 失败、取消）；
- 仓库层：`ContextCompactionRepositoryTest`（自动压缩、请求装配、增量摘要、失败降级、
  取消不落库、超长拒绝、重试复用、跨会话隔离、并发互斥、手动整理、日志不含内容）；
- 数据库与持久化：`ContextCompactionRepositoryTest`（基于 fake DAO 验证摘要读写、覆盖边界
  递增、跨会话隔离与删除级联清理行为）；
- 界面状态：更新 `ChatViewModelTest`/`ChatHistoryViewModelTest`，新增上下文状态、压缩中、
  停止取消、手动整理、超长输入错误等用例；
- 回归：既有全部 JVM 单元测试保持通过。

**Rationale**: 覆盖 FR-001~FR-025 与 SC-001~SC-010 的可自动化验证；纯函数与 fake 仓库层
在 JVM 验证边界算法与状态行为，界面交互通过模拟器人工验证（`quickstart.md`）。
