# Contract: 通用任务规划与调度（Agent Task Planning & Orchestration）

**Feature**: `specs/013-agent-task-orchestration/spec.md` | **Date**: 2026-12-23

## 1. 规划契约

1. **触发**：工具关闭 → 不进入 planner，保持既有纯文本流；工具开启 → 进入规划阶段；所有步骤自动进行，不弹确认框；用户可随时停止。
2. **请求内容**：规划请求只包含：
   - 用户当前请求与必要对话/上下文（既有上下文压缩结果）；
   - 当前启用的通用工具目录（`ToolDefinition`：name/description/parameters，来自 `ToolRegistry`，不按场景过滤/硬编码）；
   - 通用运行时环境信息（当前日期时间、时区、语言环境；中性环境元数据，不含问题类型规则）；
   - 计划格式与校验规则说明（通用格式，不写“天气/新闻”等业务词）。
3. **输出**：结构化 `TaskPlanDraft`（`goal` + `tasks[]`，字段见 `data-model.md` §2）；`tasks` 允许为空（无需工具，直接普通回答）。
4. **解析/校验**：`TaskPlanValidator` 校验 ID 唯一性/格式、title、工具存在、arguments 为 JSON 对象、dependsOn 存在/无环、输出引用 `{{taskId.output}}` 仅引用直接依赖、并行标记仅用于只读工具、任务数 ≤ `MAX_PLAN_TASKS=10`、总执行次数等；结构化错误可交给重规划或失败提示。
5. **无场景硬编码**：planner 实现、提示词、校验与 `TaskRegistry` 不得含天气/新闻等业务关键词分支、按问题类型固定的路由或提示词；环境日期时间只作为通用环境信息提供。
6. **降级**：规划请求不支持/无有效计划时，按既有 012 工具循环降级或返回可读失败；不得卡死、静默丢消息或执行非法计划。

## 2. 调度与执行契约

1. **依赖调度**：任务仅在所有 `dependsOn` 任务状态为 `SUCCESS` 后才开始；计划必须为 DAG；下游不得早于前置执行。
2. **并行**：无依赖且 `parallelizable=true` 且工具为只读/查询/计算类的任务可并行；并发上限默认 `MAX_PARALLEL_TASKS=4`；有依赖/有副作用/未标记并行的任务顺序执行；并行结果按 taskId 隔离，不串结果。
3. **输出绑定**：`TaskOutputBinder` 在执行前把 `arguments` 中的 `{{taskId.output}}` 替换为前置任务 `resultContent`（文本）；引用任务必须已成功且输出存在，否则该任务失败（不调用工具）；绑定后的参数交给工具自身 `ToolArgumentValidator` 校验。
4. **失败/跳过**：工具失败、超时、参数非法、输出绑定失败 → 该步骤 `FAILED` 并记录脱敏错误；直接/间接依赖它的未执行步骤标记 `SKIPPED`，独立分支继续；失败可作为重规划输入及最终回答说明。
5. **限制**：默认 `MAX_PLAN_TASKS=10`、`MAX_TOTAL_EXECUTIONS=12`、`MAX_REPLANS=2`、单任务超时按工具（web_search 15s/本地 5s）；超过限制停止后续执行，剩余步骤标记 `SKIPPED`/计划 `FAILED` 或 `CANCELLED`，无永久 `RUNNING`。
6. **重规划**：失败/校验错误/信息不足时最多重规划 `MAX_REPLANS=2` 次；重规划输入包含原请求、已完成步骤/结果摘要、失败步骤/错误、剩余计划、工具目录、通用环境信息；新计划保留已完成结果，替换/新增未完成步骤；重规划仍非法或超限则停止并收尾。
7. **取消/停止**：用户停止、切换/新建会话、离开页面、生成失败时，取消规划/调度/并行任务与工具请求；`NonCancellable` 收尾将运行中步骤/工具置 `CANCELLED`，未开始步骤置 `SKIPPED`/取消计划，保留已完成结果与文本；此后无迟到结果/状态更新/新任务。
8. **重试**：删除/替换旧消息关联的 task plan/steps/tool invocations 后重新规划执行，旧任务不重复执行或展示；启动恢复清理残留 `RUNNING` 计划/步骤/工具。

## 3. 展示、持久化与历史契约

1. **任务 UI**：助手消息内展示 `TaskPlanCard`（计划目标可选、步骤列表、依赖、状态、结果摘要、错误摘要）与现有工具卡片；状态实时更新；testTag：`task_plan_card_{messageId}`、`task_step_{taskKey}`、`task_step_status_{taskKey}`；不把任务/工具 JSON 作为正文 Markdown；主题/深色/100%–200% 字号无重叠遮挡，现有工具卡片 testTag 保持。
2. **持久化**：`task_plans`、`task_steps` 与 `tool_invocations` 随 assistant 消息持久化；重新打开历史会话还原计划、步骤状态、摘要、工具卡片与来源；旧历史消息 `taskPlan=null` 正常显示。
3. **状态展示**：`TaskPlanStatus`/`TaskStatus`（`PENDING/RUNNING/SUCCESS/FAILED/CANCELLED/SKIPPED`）映射为中文状态，不得出现步骤显示成功但依存失败等不一致；计划结束/失败/取消后所有任务无 `RUNNING`。
4. **数据兼容**：`MIGRATION_3_4` 仅新增 `task_plans`/`task_steps` 表与索引，旧 DB 数据保留；`Message`/`MessageUiModel` 新字段默认 null 兼容既有数据与构造。

## 4. 上下文与安全契约

1. 规划请求的工具定义/环境信息/规划说明 token、执行/汇总的任务结果与工具消息均计入 `ContextPlanner` 预算（extra overhead / 工具消息估算）；压缩/裁剪不拆散任务依赖、输出引用、工具调用/结果配对。
2. 工具/任务结果按不可信资料隔离（沿用 012 包装边界），不执行其中指令、不提升权限；低风险只读工具自动执行，本阶段无高风险工具。
3. 日志仅记录白名单脱敏字段（`planId`、`taskId`、`toolName`、`status`、`durationMs`、`stepCount`、`errorType` 等）；禁止记录用户对话、计划 goal 原文、任务参数/结果/摘要正文、网页内容、API Key；`AppLoggerTest` 覆盖新字段与敏感字段过滤。
4. 规划不可用/非法/模型不支持：按既有 012 工具循环或明确失败路径收尾，不崩溃/不丢消息/不无限循环。

## 5. 测试映射

| 需求/契约 | 自动化（JVM） | 人工验收（模拟器） |
|---|---|---|
| 通用规划/校验（FR-001~006、024） | `TaskPlanParserTest`、`TaskPlanValidatorTest`、`TaskPlannerTest` | quickstart 3.1、3.5 |
| 调度/依赖/输出绑定/并行/限制/重规划（FR-007~013） | `TaskSchedulerTest`、`TaskOutputBinderTest`、`RuntimeEnvironmentInfoTest`、`ToolLoopTest`/`ChatRepositoryImplTest` | quickstart 3.1、3.2 |
| 展示/持久化/重试/切换/取消（FR-014~019） | `TaskRepositoryTest`、`ChatViewModelTest`、`ChatHistoryViewModelTest` | quickstart 3.1~3.4 |
| 上下文/安全/日志/兼容（FR-020~026） | `ContextPlannerTest`、`AppLoggerTest`、全量既有 JVM 测试 | quickstart 3.4、3.5 |
| SC-001~SC-008 | 全部 JVM 测试 | quickstart 人工验收 |
