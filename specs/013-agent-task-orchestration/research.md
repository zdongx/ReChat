# Research: 通用任务规划与调度（Agent Task Planning & Orchestration）

**Feature**: `specs/013-agent-task-orchestration/spec.md` | **Date**: 2026-12-23

本文件记录通用任务规划/调度的技术决策。核心边界：**planner 不包含业务场景硬编码**；不新增依赖；复用现有 012 工具抽象、工具循环与持久化基础。

## R-1 规划方式：显式 Planner 请求 + 结构化计划

**现状**：012 的 `ChatRepositoryImpl.streamAssistantReply` 直接把用户消息+工具定义发给模型，由模型返回 `tool_calls` 循环执行；没有显式任务计划/依赖/输出引用。部分模型不会主动调用工具，也无法表达“先执行 A，再把 A 输出传给 B”的任务图。

**决策**：
- 工具开启时，在正式回答前增加一次**规划阶段**：把用户输入、当前启用的通用工具目录（名称/描述/参数 Schema）和通用运行时环境信息交给模型，要求输出结构化任务计划；
- 规划请求使用现有 Chat Completions 端点 + 一个内部规划工具 `submit_task_plan`（`tool_choice` 强制到该函数），其 `parameters` 即计划 JSON Schema；模型返回该工具的 `arguments` 作为计划文本，由 `TaskPlanParser` 解析和校验；
- 若 provider/模型不支持强制 tool choice 或返回普通 content，则：

  1. 先尝试从普通 content 中提取 JSON 对象解析（兼容不支持强制 tool 的中转）；
  2. 仍无效则按 FR-024 降级回 012 单层工具循环（保持旧行为），并记录脱敏诊断；
- 规划结果允许 `tasks` 为空（模型判断无需工具）：此时直接按普通对话生成最终回答，不执行工具；
- 规划是内部自动步骤，不弹用户确认（所有内置工具为低风险只读/查询/计算）；用户可随时停止。

**理由**：独立的规划请求能清晰产出结构化 DAG 计划，便于校验、调度、展示与持久化；复用现有模型接口与工具协议，不引入 agent 框架。

**备选方案**：在普通回答的 system prompt 里让模型自由输出计划 JSON——解析不稳定且难强制格式；让模型在 tool_calls 中边想边调——无法表达前置依赖与输出绑定（012 现状）；引入 LangChain/Agent 框架——新增依赖且不满足可控的本地 MVI 架构。

## R-2 计划 Schema、任务模型与输出引用

**决策**：计划 JSON（`TaskPlanDraft`）约定：

```json
{
  "goal": "简要目标描述",
  "tasks": [
    {
      "id": "t1",
      "title": "任务名称",
      "tool": "tool_name",
      "arguments": { "key": "value" },
      "dependsOn": ["t0"],
      "parallelizable": true
    }
  ]
}
```

- `id`：非空、唯一、仅 `[A-Za-z0-9_-]`，长度 ≤32；
- `title`：非空，≤120 字符；
- `tool`：必须是当前可用工具目录中的工具名（未知工具 → 计划非法）；
- `arguments`：JSON 对象，参数键/类型由工具自身 Schema 校验；支持字符串值中的输出引用占位符 `{{taskId.output}}`（也兼容 `${taskId.output}`？统一约定为 `{{taskId.output}}`），引用目标必须在 `dependsOn`（直接依赖）中存在；引用任务必须已成功完成才可解析；
- `dependsOn`：任务 ID 数组，必须存在、无自依赖与环（DAG）；排序/执行按拓扑序；
- `parallelizable`：可选布尔，仅在工具风险为只读/查询/计算类时允许并行（当前 `READ_ONLY`/`LOCAL_COMPUTE`/`NETWORK` 均无本地副作用，允许并行；未来有副作用工具强制串行/确认）。

**输出绑定**：`TaskOutputBinder` 递归遍历 arguments 的字符串值，将 `{{taskId.output}}` 替换为前序任务的结果内容（文本）；不在当前实现中做跨类型 JSON 注入，替换结果作为字符串值；如果参数 Schema 期望非字符串，由工具参数校验阶段拦截并给出可读错误。

**校验**：`TaskPlanValidator` 校验：非空/上限（默认 `MAX_PLAN_TASKS=10`）、ID 唯一/格式、工具存在、参数为 JSON 对象且有界、依赖存在/无环、引用目标在依赖中、并行标记仅用于只读工具；校验错误结构化返回（taskId/字段/原因），供重规划或失败提示。

**理由**：结构简单、通用、可纯 JVM 测试；无业务词/场景词。

## R-3 通用运行时环境信息

**决策**：
- 新增 `RuntimeEnvironmentInfo(nowMillis, zoneId, localeTag)`（可注入 provider，默认系统时间/时区/语言），作为**与用户问题无关**的环境上下文以一行中性信息提供给 planner/synthesizer（如 `runtime_context: date=2026-12-23, time=17:55, zone=Asia/Shanghai, locale=zh-CN`）；
- 不把它写进任何场景化指令；模型自行决定是否/怎样使用；也允许模型通过 `current_time` 工具获取时间；
- 模板环境信息不进入业务分支；不存在“天气/新闻/今天”等关键词判断；
- 环境信息 token 计入 planner/synthesis 请求预算。

**理由**：解决“模型不知道今天”的通用问题，同时满足“不写场景规则”；环境信息属于运行时元数据而非问题类型规则。

## R-4 调度器：DAG 执行、并行、失败、重规划与限制

**决策**：
- 新增 `TaskScheduler`（domain/agent 或 domain/tasks）：
  - 输入：已校验 `TaskPlan`、`ToolRegistry`、`TaskOutputBinder`、执行工具调用回调（持久化 tool invocation）、`clock`、取消作用域；
  - 维护每个 step 状态；反复选择所有依赖都为 `SUCCESS` 的 `PENDING` 任务：
    - 无依赖或依赖满足的 `parallelizable && isReadOnlyTool` 任务使用 `coroutineScope` + `async` 并行（`Semaphore` 限制并发数，默认 `MAX_PARALLEL_TASKS=4`）；
    - 其余顺序执行；
  - 任务执行：绑定参数 → 参数校验 → 调用 `ToolRegistry.execute`（复用 012 的超时/取消/失败回传/结果格式化）→ 写 `ToolInvocation` 记录（可为任务关联 `taskStepId`，见数据模型）→ 更新步骤状态/结果摘要；
  - 依赖失败/跳过：下游任务标记 `SKIPPED` 或 `FAILED`（不执行），独立分支继续；最终汇总包含已成功任务与失败说明；
  - 停止/取消：`CancellationException` 传播到并行任务与工具；`NonCancellable` 收尾：进行中步骤 `CANCELLED`、未开始步骤保持 `PENDING` 但计划标记 `CANCELLED` 或标记 `SKIPPED`（界面显示已取消/跳过）；已完成结果保留；
  - 限制：默认 `MAX_PLAN_TASKS=10`、`MAX_TOTAL_EXECUTIONS=12`（跨重规划累计工具执行次数）、`MAX_REPLANS=2`、单任务超时沿用工具超时（web_search 15s/本地 5s，可加任务级超时包裹）；达到限制停止并标记明确状态；
  - 重规划：任务失败/校验错误/模型判断需要调整时，调用 `TaskPlanner.replan(originalRequest, completedSteps, failedSteps, remainingPlan, toolCatalog, env)` 生成剩余任务替换；保留已完成步骤记录，更新/替换未完成任务；重规划次数达上限或仍非法则停止（可降级到失败/旧工具循环规则见 R-1/FR-024）。

**理由**：纯逻辑调度器可 JVM 测试所有依赖/并行/取消/限制；复用工具执行器保证 012 工具行为与持久化一致。

## R-5 与 012 工具循环、持久化和历史的关系

**决策**：
- **保留 012 单层工具循环作为降级路径**：工具关闭 → 现有纯文本流；工具开启但规划不可用/返回空计划/失败且无法重规划 → 按 FR-024 走现有 012 循环或明确失败；不删除既有 `ToolRegistry`/`ToolInvocation`/工具卡片/开关偏好。
- **SQLite schema v3 → v4**：新增 `task_plans`、`task_steps` 表（不动既有表字段），`MIGRATION_3_4` 仅建表/索引，旧数据保留；`tool_invocations` 可新增可空 `task_step_id` 字段（`ALTER TABLE ADD COLUMN`）或通过 `task_steps.tool_invocation_id` 关联（选后者避免改旧表：`task_steps.tool_invocation_id` 可空）。任务每步执行仍写入 `tool_invocations` 记录，保留现有工具卡片/来源/日志/上下文展开；`task_steps` 保存任务字段与结果摘要。
- `Message` / `MessageUiModel` 增加可选 `taskPlan: TaskPlan? / TaskPlanUiModel?`（默认 null），由 repository `observeMessages` 合并 `task_plans`/`task_steps` Flow；历史打开自动还原。
- 重试：`retryMessage` 删除该消息的旧 `tool_invocations` 与旧 `task_plan`/`task_steps`，重置消息；启动恢复 `markGeneratingAsInterrupted` 清理残留 RUNNING 的任务/步骤/工具；切换/新建/离开沿用现有取消路径，取消传播到 scheduler 的并行子任务；所有记录绑定 conversationId + messageId 隔离。
- **持久化事件与 UI 实时性**：任务步骤状态/结果写入 Room，ViewModel/Compose 通过 Flow 观察更新 `TaskPlanCard`；工具卡片继续由 `tool_invocations` Flow 驱动；不新增第二套 UI 状态源；最终回答仍由 `StreamEvent.Delta/Completed/Failed` 驱动。
- **上下文**：planner 请求的 tool schema/环境/规划指令 token 与 synthesis 请求的 task 结果/工具消息计入 `ContextPlanner` 的 `extraOverheadTokens`/工具 transcript 展开；历史 completed 消息工具组仍按 012 原子展开；任务步骤结果摘要可作为额外 overhead 计入预算；压缩/裁剪按消息/任务组原子，不拆散依赖/调用结果配对。

**理由**：最大化复用 012 已验证的协议/工具/卡片/上下文/日志，同时把任务计划作为独立持久化实体，保证历史与取消语义一致。

## R-6 任务展示 UI

**决策**：
- 在 `MessageItems.AssistantMessageCard` 内新增 `TaskPlanCard`（位于工具卡片之前/正文之后，按顺序展示）：显示计划 goal（可选）、每个步骤标题、依赖关系（如 `依赖 t1`）、状态（待执行/执行中/成功/失败/已取消/已跳过）、结果摘要、错误摘要；样式使用 `ChatVisualTokens`/`MaterialTheme.typography`，浅/深主题与 100%–200% 字号适配；testTag：`task_plan_card_{messageId}`、`task_step_{taskKey}`、`task_step_status_{taskKey}`；不显示原始计划/任务参数/结果 JSON 为正文。
- 工具调用卡片继续展示（工具名/状态/参数摘要/结果摘要/来源链接）；任务步骤和工具卡片关联顺序清晰（任务步骤卡片本身可显示所用工具名/结果摘要，下方或同消息保留工具卡片）。
- 规划阶段可显示“规划中/执行中/已完成/已取消”计划状态；不弹确认框；用户可随时停止。
- 历史会话加载任务计划，只读展示；停止/失败/完成状态保留。

## R-7 安全、日志与隐私

**决策**：
- 计划参数/任务结果/工具结果均视为不可信数据：`TaskOutputBinder` 绑定结果时保持文本化，不执行结果中的指令；工具结果回传沿用 012 不可信资料边界包装；高风险工具（未来）需确认，本阶段仅低风险只读工具。
- 日志沿用 `RedactingLogger` 白名单，新增任务相关非敏感字段：`taskId`、`planId`、`stepCount`（已有）、`taskStatus`/复用 `status`；不记录用户对话、任务参数原文、任务结果、网页内容、API Key。`AppLoggerTest` 增加白名单/脱敏断言；记录事件如 `task_plan_generated`（task 数/重规划次数）、`task_started`/`task_finished`（taskId/toolName/status/durationMs）、`task_plan_cancelled` 等，仅元数据。
- 规划失败/非法计划错误信息可展示给用户，但不包含模型原始参数或敏感内容；API Key 不进入 prompt/日志。

## R-8 测试与验证策略

**决策**（JVM 单元测试为主，不新增/运行仪器化测试；项目约定）：
- 纯逻辑测试：
  - `TaskPlanParserTest` / `TaskPlanValidatorTest`：JSON 解析、空计划/无工具计划、ID/字段校验、未知工具、参数非对象、重复 ID、缺失/自依赖/环、输出引用不在依赖、并行标记限制、最大任务数、非法/超限拒绝；
  - `TaskOutputBinderTest`：`{{t1.output}}` 替换、嵌套参数、多引用、缺失输出/类型不符/非法占位符；
  - `TaskSchedulerTest`：DAG 拓扑顺序、并行无依赖只读任务、并发上限、依赖失败跳过、任务超时/失败、停止取消、最大总执行数、重规划次数上限、重规划保留已完成步骤、取消收尾；
  - `TaskPlannerTest`：fake completion client 返回合法计划/空计划/非法 JSON/tool 不支持降级；验证 planner 请求只含通用工具目录/环境信息/输入，不含场景硬编码；
  - `RuntimeEnvironmentInfoTest`：注入 clock/zone/locale 的环境文本格式；
  - `ToolRegistry`/`ToolArgumentValidator` 012 回归；
- ViewModel/Repository/持久化测试：
  - `TaskRepositoryTest`/`ChatRepositoryImplTest`：工具开关关闭不走 planner；合法计划执行→步骤/工具记录持久化→最终回答；规划失败降级/失败收尾；停止/切换/新建/离开取消并标记步骤状态；重试清理旧 plan/steps/tool_invocations；启动恢复清理 RUNNING；
  - `ChatViewModelTest`/UI mapping：MessageUiModel.taskPlan 映射、状态更新/历史还原、preferences 行为；
  - `ContextPlannerTest`/`ContextSummaryGeneratorTest`：任务/工具消息计入预算、配对完整、压缩/裁剪不破坏组；
  - `AppLoggerTest`：任务日志白名单/敏感字段过滤；
- 手工验收 `quickstart.md`：真实模型多步计划、任务进度、工具卡片、停止/失败重试/切换/历史、工具关闭回归、主题/字号、日志脱敏。

## R-9 依赖与兼容性

**决策**：不新增依赖（复用 kotlinx.serialization JsonElement、Compose 现有、Room/DataStore/Coroutines）；Room v3→v4 仅新增 `task_plans`/`task_steps` 表与索引，保留旧数据；新增 `Message.taskPlan`/`MessageUiModel.taskPlan` 默认 null 不影响既有构造；既有 `ChatRepository` 接口新增方法带默认实现以兼容现有 fakes（仅内部测试实现更新）；既有 012 工具循环/卡片/偏好/日志/上下文展开保持；工具关闭路径不触发 planner，行为不变。
