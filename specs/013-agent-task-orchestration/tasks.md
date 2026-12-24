---
description: "Task list for generic agent task planning and orchestration"
---

# Tasks: 通用任务规划与调度（Agent Task Planning & Orchestration）

**Input**: Design documents from `/specs/013-agent-task-orchestration/`

**Prerequisites**: plan.md (required), spec.md (required for user stories), research.md, data-model.md, contracts/task-planning-contract.md, quickstart.md

**Tests**: 包含 JVM 单元测试任务（宪法 II 测试优先）；不新增/运行仪器化测试，真实模型/搜索、UI/主题与生命周期通过 `quickstart.md` 在模拟器人工验收。

**Organization**: 任务按用户故事分组；实现任务引用 `data-model.md` 的实体/字段与契约条目。

## Format: `[ID] [P?] [Story] Description with file path`

- **[P]**: 可并行（不同文件，无未完成依赖）
- **[Story]**: 所属用户故事（US1–US4）
- 所有任务包含精确文件路径

## Path Conventions

- 主源码：`app/src/main/kotlin/com/specktest/chat/`
- JVM 测试：`app/src/test/kotlin/com/specktest/chat/`
- 特性文档：`specs/013-agent-task-orchestration/`

---

## Phase 1: Setup (Shared Infrastructure)

- [X] T001 确认无依赖变更并记录基线：检查 `gradle/libs.versions.toml`/`app/build.gradle.kts` 不新增依赖；运行 `./gradlew :app:testDebugUnitTest` 确认 012 全部 JVM 测试通过并记录基线。

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: 通用任务领域模型、计划解析/校验、输出绑定、运行时环境信息与限制常量，供所有用户故事复用。

- [X] T002 [P] 新建 `app/src/main/kotlin/com/specktest/chat/domain/tasks/TaskModels.kt`（及 `TaskLimits.kt`、`RuntimeEnvironmentInfo.kt` 如拆分）：定义 `TaskPlanDraft`/计划任务草稿、`TaskPlan`、`TaskStep`、`TaskPlanStatus`、`TaskStatus`、`TaskLimits`、`RuntimeEnvironmentInfo` 及计划 JSON 序列化模型；按 `data-model.md` §2 `TaskPlanDraft.goal`/`tasks` 与任务字段 `id`/`title`/`tool`/`arguments`/`dependsOn`/`parallelizable`、§3 `TaskPlan.id`/`conversationId`/`messageId`/`goal`/`status`/`replanCount`/`createdAt`/`updatedAt`、`TaskStep.id`/`planId`/`conversationId`/`messageId`/`taskKey`/`title`/`toolName`/`argumentsTemplateJson`/`resolvedArgumentsJson`/`dependsOnJson`/`status`/`resultContent`/`resultSummary`/`errorMessage`/`toolInvocationId`/`stepOrder`/`parallelizable`/`createdAt`/`updatedAt` 定义字段，并引用 §5 `RuntimeEnvironmentInfo.nowMillis`/`zoneId`/`localeTag` 与 `TaskExecutionBudget`（`maxTasks=10`/`maxTotalExecutions=12`/`maxReplans=2`/`maxParallelTasks=4`/单任务超时）常量。
- [X] T003 [P] 新建 `app/src/test/kotlin/com/specktest/chat/domain/tasks/TaskPlanParserTest.kt` 与 `TaskPlanValidatorTest.kt` 失败测试：覆盖合法/非法 JSON、空计划（无需工具）、ID 唯一/格式、title 长度、未知工具、arguments 非对象、重复/缺失/自依赖/循环依赖、输出引用不在直接依赖、并行标记仅用于只读工具、超过 `maxTasks` 上限、参数长度约束（对应契约 §1.4 与 `data-model.md` §2 计划 Schema 字段约束、§3 任务不变量）。
- [X] T004 新建 `app/src/main/kotlin/com/specktest/chat/domain/tasks/TaskPlanParser.kt` 与 `TaskPlanValidator.kt`，实现 T003 并使测试通过（对应 `data-model.md` §2 `TaskPlanDraft.id`/`title`/`tool`/`arguments`/`dependsOn`/`parallelizable` 约束与 §3 任务不变量；契约 §1.4）。
- [X] T005 [P] 新建 `app/src/test/kotlin/com/specktest/chat/domain/tasks/TaskOutputBinderTest.kt` 与 `RuntimeEnvironmentInfoTest.kt` 失败测试：覆盖 `{{taskId.output}}` 替换（单个/多个/嵌套/缺失输出/非依赖引用/非法占位）、结果按任务隔离；验证注入 clock/zone/locale 的环境信息静态格式与无业务场景判断（对应契约 §2.3 与 `data-model.md` §2 输出引用、§5 `RuntimeEnvironmentInfo.nowMillis`/`zoneId`/`localeTag`）。
- [X] T006 新建 `app/src/main/kotlin/com/specktest/chat/domain/tasks/TaskOutputBinder.kt` 与 `RuntimeEnvironmentInfo.kt`，实现 T005 并使测试通过（对应 `data-model.md` §2 输出引用与 §5 `RuntimeEnvironmentInfo.nowMillis`/`zoneId`/`localeTag`；契约 §2.3）。

**Checkpoint**: 任务模型/解析校验/输出绑定/环境信息就绪，可按故事实现。

---

## Phase 3: User Story 1 - 通用任务规划：模型先拆解任务计划 (Priority: P1) 🎯 MVP

**Goal**: 工具开启时由模型基于通用工具目录与中性环境信息生成结构化计划并校验；无场景硬编码；空计划直接回答；规划不支持/非法时降级或明确失败。

**Independent Test**: 使用 fake completion client 验证合法计划、空计划、非法 JSON、工具不支持降级；检查 planner 请求只包含通用工具目录/环境/输入且不含场景硬编码；工具关闭不进入 planner（quickstart 3.1/3.5 部分）。

### Tests for User Story 1 ⚠️（先写测试并确认失败）

- [X] T007 [P] [US1] 新建 `app/src/test/kotlin/com/specktest/chat/domain/tasks/TaskPlannerTest.kt`（配合 `app/src/test/kotlin/com/specktest/chat/TestFixtures.kt` 中的 fake completion/planner 辅助）：断言规划请求包含当前启用工具目录、`RuntimeEnvironmentInfo` 中性环境信息、通用计划 Schema 说明，不含天气/新闻等场景关键词/固定路由；覆盖合法计划、空 `tasks`、非法/缺失工具调用响应、普通 JSON content 兼容解析与不支持规划降级（对应契约 §1.1~§1.6、`data-model.md` §2 `TaskPlanDraft.goal`/`tasks`、§5 `RuntimeEnvironmentInfo`）。

### Implementation for User Story 1

- [X] T008 [US1] 扩展规划所需模型客户端：修改 `app/src/main/kotlin/com/specktest/chat/data/remote/ChatCompletionDtos.kt`（响应 `ResponseMessageDto` 支持 `tool_calls` 如需）、`ModelCompletionClient.kt`（支持可选 `tools`/`tool_choice` 并解析工具调用响应，保持无工具调用路径与既有摘要生成兼容）；新建 `app/src/main/kotlin/com/specktest/chat/domain/tasks/TaskPlanner.kt` 与 `OpenAiTaskPlanner.kt`：通过内部 `submit_task_plan` 工具/兼容 JSON content 生成 `TaskPlanDraft`，使用通用工具目录与中性环境信息，规划失败返回结构化结果供降级（对应契约 §1.1~§1.6、`data-model.md` §2 计划 Schema、§5 `RuntimeEnvironmentInfo`）。
- [X] T009 [US1] 修改 `app/src/main/kotlin/com/specktest/chat/data/repository/ChatRepositoryImpl.kt`：工具关闭保持既有纯文本路径；工具开启先调用 `TaskPlanner` 并校验计划；空计划直接走普通回答；非法/不支持时按契约降级既有 012 工具循环或明确失败；将规划结果交给调度阶段的挂载点（`extraOverheadTokens`/上下文准备逻辑保持兼容）（对应契约 §1.1~§1.6、§4.4；`data-model.md` §2/§5）。

**Checkpoint**: US1 可独立验证——`TaskPlannerTest` 与既有测试通过；模拟器工具开启时出现任务计划/无计划直答；关闭工具无规划（quickstart 3.1/3.5 部分）。

---

## Phase 4: User Story 2 - 通用任务调度：按依赖执行与结果传递 (Priority: P1)

**Goal**: 调度器按 DAG 依赖执行、只读无依赖任务并行、输出绑定、失败/跳过/超时、有限重规划、最大任务/执行步数限制与停止取消。

**Independent Test**: 使用测试工具桩与 fake planner 验证拓扑顺序、并行与并发上限、`{{taskId.output}}` 绑定、依赖失败跳过、超时/取消、最大执行数/重规划上限；模拟器多步工具请求按计划执行并得到最终回答（quickstart 3.1/3.2）。

### Tests for User Story 2 ⚠️（先写测试并确认失败）

- [X] T010 [P] [US2] 新建 `app/src/test/kotlin/com/specktest/chat/domain/tasks/TaskSchedulerTest.kt`：断言 DAG 拓扑顺序、无依赖只读任务并行且受 `MAX_PARALLEL_TASKS` 限制、任务输出绑定后执行、依赖任务失败时下游 SKIPPED 而独立分支继续、工具超时/失败状态、`MAX_TOTAL_EXECUTIONS`/`MAX_REPLANS` 限制生效、重规划保留已完成步骤、取消传播且无 RUNNING 残留（对应契约 §2.1~§2.7、§3.3 与 `data-model.md` §3 `TaskStep.status`/`TaskPlan.status` 状态转换、§3 不变量、§5 `TaskExecutionBudget` 字段）。

### Implementation for User Story 2

- [X] T011 [US2] 新建 `app/src/main/kotlin/com/specktest/chat/domain/tasks/TaskScheduler.kt`：实现 DAG 调度、只读任务并行（Semaphore 限制并发）、`TaskOutputBinder` 参数绑定、复用 `ToolRegistry` 执行与参数校验/超时/取消、失败/跳过状态传播、总执行数/任务数/重规划限制、重规划合并与取消收尾，满足 T010（对应 `data-model.md` §3 `TaskPlan.status`/`TaskStep.status` 状态表与不变量、§5 `TaskExecutionBudget.maxTasks`/`maxTotalExecutions`/`maxReplans`/`maxParallelTasks`；契约 §2）。
- [X] T012 [US2] 修改 `app/src/main/kotlin/com/specktest/chat/data/repository/ChatRepositoryImpl.kt`：接入 `TaskScheduler` 执行通过校验的计划（工具调用复用现有 `tool_invocations` 记录/结果包装/失败语义），任务结果汇总后调用模型流式生成最终回答；接入重规划（有限次数）与达到上限/规划不可用的降级/失败收尾；最终回答继续输出既有 `StreamEvent.Delta/Completed/Failed`（对应契约 §2.1~§2.8、§4.4；`data-model.md` §3 `TaskStep.resultContent`/`resultSummary`/`errorMessage` 与 §5 限制）。

**Checkpoint**: US2 可独立验证——`TaskSchedulerTest` 与仓库集成测试通过；模拟器多步请求按计划执行、结果传递正确（quickstart 3.1/3.2）。

---

## Phase 5: User Story 3 - 任务计划进度展示、历史持久化与一致性收尾 (Priority: P1)

**Goal**: 任务计划/步骤与工具卡片实时展示、随消息持久化并在历史重开还原；停止/重试/切换/新建/离开/启动恢复正确取消收尾、无重复/无跨会话泄漏。

**Independent Test**: 执行多步计划观察进度；关闭重开会话还原；执行停止/失败重试/切换/新建/重启，验证状态与记录一致、无悬空 RUNNING、无重复（quickstart 3.3/3.4）。

### Tests for User Story 3 ⚠️（先写测试并确认失败）

- [X] T013 [P] [US3] 扩展/新建仓库与 ViewModel 测试（`app/src/test/kotlin/com/specktest/chat/repository/TaskRepositoryTest.kt`、`ChatRepositoryImplTest.kt`、`ChatViewModelTest.kt`、`ChatHistoryViewModelTest.kt`、`TestFixtures.kt` 中 fake DAO/repo）：断言任务计划/步骤/工具记录持久化与历史观察还原、顺序与状态一致、旧消息 `taskPlan=null` 正常；停止/失败/重试删除旧计划步骤工具且不重复执行；切换/新建/离开隔离与原会话保留；启动恢复清理 RUNNING 计划/步骤/工具；`MessageUiModel.taskPlan` 映射与复用（对应 `data-model.md` §3 `TaskPlan`/`TaskStep` 字段、§4 `task_plans`/`task_steps` 字段、§7 `TaskPlanUiModel`/`TaskStepUiModel` 字段与 `MessageUiModel.taskPlan`；契约 §3）。

### Implementation for User Story 3

- [X] T014 [US3] 实现 Room v4 持久化：新建 `app/src/main/kotlin/com/specktest/chat/data/local/entities/TaskPlanEntity.kt`、`TaskStepEntity.kt`、`TaskPlanDao.kt`、`TaskStepDao.kt`；更新 `AppDatabase.kt`（version 4 + 新 DAO/实体）、`Migrations.kt`（`MIGRATION_3_4` 仅 CREATE TABLE/索引，字段严格按 `data-model.md` §4.1 `task_plans` 的 `id`/`conversation_id`/`message_id`/`goal`/`status`/`replan_count`/`created_at`/`updated_at` 与 §4.2 `task_steps` 的 `id`/`plan_id`/`conversation_id`/`message_id`/`task_key`/`title`/`tool_name`/`arguments_template_json`/`resolved_arguments_json`/`depends_on_json`/`status`/`result_content`/`result_summary`/`error_message`/`tool_invocation_id`/`step_order`/`parallelizable`/`created_at`/`updated_at`）、`Converters.kt`（新枚举转换）、`domain/models/Message.kt`（`taskPlan` 默认 null）、`ui/chat/ChatUiState.kt`（`MessageUiModel.taskPlan` 默认 null 与 UI 模型类型）、`ChatRepositoryImpl.kt`（`observeMessages` 合并计划/步骤 Flow）、`di/AppContainer.kt` 注入 DAO。
- [X] T015 [US3] 修改 `app/src/main/kotlin/com/specktest/chat/data/repository/ChatRepositoryImpl.kt` 与 `data/local/TaskPlanDao.kt`/`TaskStepDao.kt`/`ToolInvocationDao.kt`：在规划/调度过程中持久化任务计划与步骤（创建/更新状态/结果摘要/关联 `tool_invocation_id`/`replan_count`）；停止/取消/失败在 NonCancellable 收尾将 RUNNING 步骤/工具标记 CANCELLED、未开始步骤 SKIPPED、计划状态正确；`retryMessage` 删除旧 `task_plans`/`task_steps`/`tool_invocations`；`markGeneratingAsInterrupted` 清理残留 RUNNING 计划/步骤/工具；切换/新建/离开沿用取消路径并保持 conversation/message 隔离（对应 `data-model.md` §3.1 全部状态转换、§4 表字段、§3 不变量；契约 §2.5/§2.6/§3.2/§3.3）。
- [X] T016 [US3] 实现任务 UI：新建 `app/src/main/kotlin/com/specktest/chat/ui/chat/TaskPlanCard.kt`，更新 `MessageItems.kt`（`AssistantMessageCard` 展示 `taskPlan` 任务计划/步骤进度卡片，保留工具调用卡片与来源，调整 `showCard` 包含 taskPlan；不渲染任务/工具 JSON 正文；testTag `task_plan_card_{messageId}`、`task_step_{taskKey}`、`task_step_status_{taskKey}`）、`ChatViewModel.kt`（`sync()` 映射 `Message.taskPlan` → `TaskPlanUiModel`/`TaskStepUiModel`，按 `data-model.md` §7 `TaskPlanUiModel.planId`/`goal`/`status`/`replanCount`/`steps` 与 `TaskStepUiModel.taskKey`/`title`/`toolName`/`displayToolName`/`status`/`dependsOn`/`resultSummary`/`errorMessage`/`parallelizable`/`stepOrder`）；使用现有 `ChatVisualTokens`/`MaterialTheme.typography`、主题/字号/无障碍适配（契约 §3.1、§3.2）。

**Checkpoint**: US3 可独立验证——持久化/映射测试通过；模拟器任务进度/历史重开/停止/重试/切换一致（quickstart 3.3/3.4）。

---

## Phase 6: User Story 4 - 上下文、安全、兼容性与可验证性 (Priority: P2)

**Goal**: 任务/工具定义与结果计入上下文预算且配对完整；结果不可信隔离、日志脱敏；工具关闭/012/既有功能兼容；文档与回归验证。

### Tests for User Story 4 ⚠️（先写测试并确认失败）

- [X] T017 [P] [US4] 扩展 `app/src/test/kotlin/com/specktest/chat/domain/context/ContextPlannerTest.kt`、`ContextSummaryGeneratorTest.kt`、`app/src/test/kotlin/com/specktest/chat/logging/AppLoggerTest.kt` 与相关仓库测试：断言 planning/synthesis 的 tool schema/环境/说明 token 与任务结果/工具消息计入预算、压缩/裁剪不破坏任务依赖/输出引用/工具调用结果配对；日志白名单新增 `planId`/`taskId` 可格式化且 goal/参数/结果/网页/对话/Key 被过滤（对应契约 §4.1~§4.3、`data-model.md` §2/§3 `TaskStep.resultContent`/`resultSummary`/`argumentsTemplateJson` 与 §6 日志字段）。

### Implementation for User Story 4

- [X] T018 [US4] 修改 `app/src/main/kotlin/com/specktest/chat/domain/context/ContextPlanner.kt`/`TokenEstimator.kt` 与 `ChatRepositoryImpl.kt`：将规划请求的工具目录/环境信息/通用说明 token、任务计划/任务结果/工具结果纳入上下文估算与 `extraOverheadTokens`；任务结果截断沿用 `ToolResultFormatter`；历史/压缩/裁剪以消息/任务组原子，保证依赖/输出引用与工具配对不断裂（对应 `data-model.md` §3 `TaskStep.resultContent`/`resultSummary` 与 §5 `RuntimeEnvironmentInfo`；契约 §4.1）。
- [X] T019 [US4] 完善安全与日志：更新 `app/src/main/kotlin/com/specktest/chat/logging/AppLogger.kt` 的 `RedactingLogger.allowedKeys` 增加 `planId`、`taskId`；在 `ChatRepositoryImpl.kt`/`domain/tasks/` 记录脱敏任务事件（`task_plan_generated`/`task_started`/`task_finished`/`task_plan_cancelled` 等，仅 planId/taskId/toolName/status/durationMs/stepCount/errorType），确保不记录用户对话、计划 goal 原文、任务参数/结果、网页内容或 API Key；确认不可信结果包装/结果不执行指令（对应契约 §4.2/§4.3、`data-model.md` §6 日志字段）。
- [X] T020 [US4] 兼容性与范围守卫：核对 `ChatRepositoryImpl.kt` 工具关闭路径与原 012 工具循环/卡片/偏好/历史上下文行为一致；检查 `ChatRepository` 接口新增方法带默认实现兼容既有 fakes；审计 `domain/tasks/` 与提示词无天气/新闻等场景硬编码或按问题类型写死的规则；修复发现的不兼容（对应 spec FR-004/FR-023~FR-025、契约 §1.5/§4.4）。
- [X] T021 [US4] 更新文档 `README.md`：说明通用任务规划与调度能力（自动规划无需确认、任务进度展示、依赖/输出绑定、停止/重试/历史、工具关闭保持纯文本、无场景硬编码）；按需同步 `specs/013-agent-task-orchestration/` 设计与实现差异（宪法 I、III、IV）。

**Checkpoint**: US4 可独立验证——Context/Logger/兼容测试通过；工具关闭/012/既有 UI 回归与日志脱敏符合 quickstart 3.4/3.5。

---

## Phase 7: Polish & Cross-Cutting Concerns

- [X] T022 [P] 运行完整验证：`./gradlew :app:testDebugUnitTest`、`./gradlew :app:assembleDebug`、`./gradlew :app:compileDebugAndroidTestKotlin`，确认 0 失败、无新增警告/错误、Room schema v4 导出与 `MIGRATION_3_4` 校验正常，并修复回归。
- [X] T023 [P] 清理与审查：移除未用导入/临时测试辅助（`app/src/main/kotlin/com/specktest/chat/domain/tasks/`、`data/`、`ui/chat/`），审查无场景硬编码规则/提示词、无用户内容/参数/结果/Key 日志、`git status` 不含 `local.properties`/Key；如实现与设计有差异同步更新 `specs/013-agent-task-orchestration/`（宪法 I、III、IV）。
- [ ] T024 按 `specs/013-agent-task-orchestration/quickstart.md` §3.1–3.5 在模拟器完成人工验收：通用多步规划/任务进度/输出绑定/并行、失败/超时/重规划/限制、停止/重试/切换/新建/重启、历史还原、上下文配对、日志脱敏、工具关闭与 012/既有 UI 回归、主题与字号；记录偏离项并修复。

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: 无依赖。
- **Foundational (Phase 2)**: 依赖 Setup；T003 测试先于 T004；T005 测试先于 T006；T002 先于 T003/T005。
- **US1 (Phase 3)**: 依赖 Foundational；T007 测试先于 T008/T009；T008 规划器先于 T009 仓库接入。
- **US2 (Phase 4)**: 依赖 US1（TaskPlan/Planner 与仓库接入）；T010 测试先于 T011/T012；T011 调度器先于 T012 仓库调度集成。
- **US3 (Phase 5)**: 依赖 US1/US2 的规划与调度执行；T013 测试先于 T014/T015/T016；T014 持久化先于 T015 状态持久化/清理；T015 先于 T016 展示映射测试验证。
- **US4 (Phase 6)**: 依赖 US1/US2/US3；T017 测试先于 T018/T019/T020；T021 文档可并行收尾。
- **Polish (Phase 7)**: 依赖全部用户故事；T022/T023 可并行，T024 最后执行。

### User Story Dependencies

- **US1 (P1)**: Foundational 后开始，是任务规划 MVP；US2 依赖其计划模型/Planner。
- **US2 (P1)**: 依赖 US1 的计划与仓库接入，实现调度/重规划/限制。
- **US3 (P1)**: 依赖 US1/US2 生成的任务计划与步骤状态，实现持久化/展示/取消重试一致性。
- **US4 (P2)**: 依赖前三项，完成上下文/安全日志/兼容回归与文档。

### Within Each User Story

- 每个故事先写失败测试再实现；同一文件任务串行：
  - `TaskModels.kt`/`TaskLimits.kt`/`RuntimeEnvironmentInfo.kt`：T002→T006；
  - `TaskPlanParser.kt`/`TaskPlanValidator.kt`：T004；
  - `TaskOutputBinder.kt`：T006；
  - `TaskPlanner.kt`/`OpenAiTaskPlanner.kt`：T008；
  - `ChatRepositoryImpl.kt`：T009→T012→T015→T018/T019/T020；
  - `ChatCompletionDtos.kt`/`ModelCompletionClient.kt`：T008（与 US1）；
  - `AppDatabase.kt`/`Migrations.kt`/`Converters.kt`：T014；
  - `ChatUiState.kt`/`ChatViewModel.kt`：T014→T016；
  - `MessageItems.kt`/`TaskPlanCard.kt`：T016；
  - `AppLogger.kt`：T019；
  - `README.md`：T021。
- 不同文件任务可并行：T002/T003/T005；T007 测试与 T008 不同文件可并行准备；T010 测试与 T011 不同文件；T013 测试文件与 T014/T016 不同文件（测试先行）；T017 测试文件与 T018/T019 不同文件；T022/T023 可并行。

### Parallel Opportunities

- Phase 2: T002、T003、T005 可并行（T004 依赖 T003，T006 依赖 T005）。
- Phase 3: T007 测试独立；T008 模型/规划器与 T002/T004 不同文件但依赖模型；T009 依赖 T008。
- Phase 4: T010 测试独立编写；T011 调度器与 T012 仓库集成串行依赖；T012 可与 T010 并行准备。
- Phase 5: T013 测试可并行编写；T014 持久化与 T016 UI 文件不同，可在模型就绪后并行；T015 依赖 T014。
- Phase 6: T017 测试可并行编写；T018 上下文、T019 日志、T021 文档可在 T017 后并行；T020 兼容检查可在各实现后收尾。
- Phase 7: T022/T023 可并行，T024 最后执行。

---

## Parallel Example: User Story 1

```bash
Task: "T007 新建 TaskPlannerTest.kt（fake completion client/通用性断言）"
Task: "T008 扩展 ModelCompletionClient 并新建 TaskPlanner/OpenAiTaskPlanner"
Task: "T009 修改 ChatRepositoryImpl.kt 接入规划/降级"
```

## Parallel Example: User Story 2

```bash
Task: "T010 新建 TaskSchedulerTest.kt（DAG/并行/绑定/限制/取消）"
Task: "T011 新建 TaskScheduler.kt"
Task: "T012 修改 ChatRepositoryImpl.kt 接入调度/重规划/最终流式回答"
```

## Parallel Example: User Story 3

```bash
Task: "T013 扩展 TaskRepositoryTest/ChatRepositoryImplTest/ChatViewModelTest/ChatHistoryViewModelTest"
Task: "T014 新建 Room v4 TaskPlan/TaskStep Entity/DAO/Migration"
Task: "T015 修改 ChatRepositoryImpl.kt 持久化/取消/重试/启动恢复"
Task: "T016 新建 TaskPlanCard.kt + 更新 MessageItems.kt/ChatViewModel.kt 任务 UI"
```

## Parallel Example: User Story 4

```bash
Task: "T017 扩展 ContextPlannerTest/ContextSummaryGeneratorTest/AppLoggerTest"
Task: "T018 修改 ContextPlanner/TokenEstimator/ChatRepositoryImpl 上下文预算与配对"
Task: "T019 更新 AppLogger 白名单与脱敏日志"
Task: "T020 兼容性/无场景硬编码审计"
Task: "T021 更新 README.md"
```

---

## Implementation Strategy

### MVP First (User Story 1 Only)

1. 完成 Phase 1 Setup 与 Phase 2 Foundational（模型/解析/校验/输出绑定/环境信息）；
2. 完成 Phase 3 US1（T007–T009）：规划请求/解析/校验/空计划/降级；
3. **STOP and VALIDATE**：JVM 规划/校验测试通过；模拟器工具开启出现任务计划（无计划时直接回答），工具关闭保持纯文本；
4. 此时显式通用任务规划已可用，可独立演示。

### Incremental Delivery

1. Foundational → 任务领域模型/解析校验/绑定/环境信息；
2. US1 → 通用 Planner 与仓库规划阶段 → 验证；
3. US2 → DAG 调度/并行/输出绑定/重规划/限制 → 验证；
4. US3 → Room v4 持久化/任务进度 UI/取消重试切换一致性 → 验证；
5. US4 → 上下文预算配对/安全日志/兼容回归/文档 → 验证；
6. Polish → 全量测试构建、清理审计与模拟器人工验收。

### Notes

- `[P]` 任务为不同文件且无未完成依赖；同一文件任务必须串行。
- 测试先于实现并观察失败；保持“红-绿-重构”。
- 不新增依赖；不修改既有消息/摘要/工具表字段及旧数据；规划器/提示词不得含天气/新闻等业务场景硬编码或按问题类型写死规则；默认自动规划/执行无需用户确认。
- 工具结果不可信隔离；日志仅白名单脱敏元数据；停止/失败/完成后不得留下 RUNNING 任务/工具。
- 每个检查点可独立验证对应故事；提交时同步包含 `spec.md`/`plan.md`/`tasks.md` 与代码（宪法附加约束）。
