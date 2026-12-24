# Implementation Plan: 通用任务规划与调度（Agent Task Planning & Orchestration）

**Branch**: `013-agent-task-orchestration` | **Date**: 2026-12-23 | **Spec**: [spec.md](./spec.md)

## Summary

在 012 的单层 Function Calling 工具循环之上增加**通用 Planner → Scheduler → Synthesizer** 编排层，不针对任何业务场景写规则：

1. **规划器 `TaskPlanner` + 内部规划工具**：工具开启时先向现有 Chat Completions 端点发起规划请求（`submit_task_plan` 内部函数，参数为计划 Schema），携带通用工具目录与中性运行时环境信息，产出 `TaskPlanDraft`；解析/校验失败或 provider 不支持时可从普通 JSON content 提取，仍不可用则降级回 012 工具循环；计划可声明 `tasks: []`（无需工具直接回答）。规划默认自动执行、不需要用户确认。
2. **纯逻辑校验/绑定/调度**：`TaskPlanValidator` 校验 ID、工具存在、参数结构、DAG 无环、输出引用、并行标记、任务/执行上限；`TaskOutputBinder` 绑定 `{{taskId.output}}`；`TaskScheduler` 按 DAG 调度（只读无依赖可并行、Semaphore 限制并发）、超时/失败/跳过、重规划（有限次数）、最大任务/执行步数限制、取消传播。
3. **持久化与 UI**：Room schema v3→v4 新增 `task_plans`/`task_steps`（保留旧数据）；任务与工具记录随 assistant 消息保存；`TaskPlanCard` 展示计划/步骤状态/依赖/结果摘要，工具调用卡片继续保留；历史重开还原；停止/重试/切换/新建/启动恢复清理无悬挂状态。
4. **上下文、安全与兼容**：任务计划/结果/工具定义/结果计入上下文预算并保持配对；不可信结果隔离；日志白名单新增 `planId`/`taskId` 并脱敏；工具关闭路径、012 工具循环/卡片/偏好、既有 UI 与数据全部兼容；零新增依赖。

## Technical Context

**Language/Version**: Kotlin 2.0.21（JVM 17）

**Primary Dependencies**: 沿用现有锁定版本，不新增依赖：kotlinx-serialization-json（计划 Schema/参数解析）、Room 2.6.1（v4 迁移）、DataStore（现有工具偏好）、kotlinx-coroutines 1.9.0（并行/取消/超时）、Compose BOM 2024.12.01、Retrofit/OkHttp（现有模型与搜索接口）。

**Storage**:
- Room schema v3 → v4：新增 `task_plans`、`task_steps` 表与索引（`MIGRATION_3_4` 仅新增，旧表/旧数据保留）；
- 复用现有 DataStore 工具开关偏好；
- 任务/工具/结果本地持久化，不引入新存储/新依赖。

**Testing**:
- 纯逻辑 JVM 测试：`TaskPlanParserTest`、`TaskPlanValidatorTest`、`TaskOutputBinderTest`、`TaskSchedulerTest`（DAG/并行/依赖失败/超时/取消/最大执行数/重规划）、`TaskPlannerTest`（合法/空/非法计划/降级/无场景硬编码）、`RuntimeEnvironmentInfoTest`、`TaskRepositoryTest`/`ChatRepositoryImplTest`（持久化/取消/重试/切换/启动恢复）、`ChatViewModelTest`/`ChatHistoryViewModelTest`（任务计划映射/历史还原）、`ContextPlannerTest`/`ContextSummaryGeneratorTest`（任务/工具预算配对）、`AppLoggerTest`（planId/taskId 白名单脱敏）；
- 既有全量 JVM 测试回归；`compileDebugAndroidTestKotlin` 编译检查；不新增/运行仪器化测试；
- 测试优先：先写失败纯逻辑/协议/调度测试再实现；真实模型/搜索/UI/主题/生命周期通过 `quickstart.md` 模拟器人工验收。

**Target Platform**: Android 手机应用；`minSdk 26`、`targetSdk 35`、`compileSdk 35`；浅色/深色主题、100%–200% 动态字号、edge-to-edge/软键盘。

**Project Type**: Android 单模块移动应用（`app/`）；改动集中于 `domain/tasks`（新增）、`data/remote`、`data/local`、`data/repository`、`di`、`ui/chat`、`logging` 与测试。

**Performance Goals**:
- 规划请求与最终回答复用现有模型/搜索超时机制；默认 `MAX_PLAN_TASKS=10`、`MAX_TOTAL_EXECUTIONS=12`、`MAX_REPLANS=2`、`MAX_PARALLEL_TASKS=4`、单任务超时复用工具（web_search 15s/本地 5s）；
- 并行调度限制并发，任务/步骤状态写入 Room 驱动 UI；规划失败快速降级；
- 任务结果截断沿用 012 规则（2000 字符内容/200 字符摘要/来源≤5），不撑爆上下文；
- 现有流式发布/逐字/自动跟随/工具卡片性能不回退。

**Constraints**:
- **Planner 通用性**：只依赖工具目录、中性运行时环境信息与用户输入；不得含天气/新闻等业务关键词/分支、按问题类型写死提示词或场景路由（spec FR-004/SC-002）。
- 规划自动执行，不弹用户确认；低风险只读/查询/计算任务自动执行；本阶段不新增高风险工具。
- 任务依赖/输出绑定/并行/限制/重规划/取消/重试/切换/启动恢复语义严格按契约；停止/失败/完成后无 RUNNING 任务/工具。
- 任务计划/步骤/工具调用与结果随消息持久化，历史还原；兼容 012 与旧 DB 数据；`Message`/`MessageUiModel` 新字段默认 null。
- 工具关闭路径、旧纯文本、012 工具循环/卡片/偏好、既有 UI 功能全部保持；零新依赖；日志只记白名单脱敏元数据。
- 上下文压缩/裁剪保持任务/工具配对；工具结果不可信隔离；不记录用户内容/参数/结果/网页/Key。

**Scale/Scope**: 单用户本地应用；新增约 10–14 个主源码文件（`domain/tasks`：Plan/Step/Status/Validator/Binder/Scheduler/Planner/EnvironmentInfo；`data/local` 新实体/DAO/迁移；`data/remote` 规划请求支持；`ui/chat` TaskPlanCard；测试），修改 `ChatRepositoryImpl`/`ChatUiState`/`ChatViewModel`/`MessageItems`/`AppLogger`/`AppContainer` 等；一次数据库迁移。

**Key Dependency Versions**: 无新增或升级依赖。
**Compatibility**: Room 迁移 v3→v4 保留旧数据；`Message`/`MessageUiModel` 新字段带默认值；既有 `ChatRepository` 接口新增带默认实现的方法以兼容既有 fakes；012/现有 UI 行为与 testTag 不变；应用版本遵循 SemVer，无需主版本递增。

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| 原则/约束 | 结论 | 计划中的落实方式 |
|---|---|---|
| I. 规格驱动开发 | PASS | 映射 FR-001~026、SC-001~008；`spec.md`/`plan.md`/`tasks.md` 与代码同变更提交；范围外（用户自定义工具/MCP/多模型路由/垂类 API/用户确认）明确排除；规划逻辑通用无场景硬编码。 |
| II. 测试优先（不可协商） | PASS | 先写失败 JVM 测试覆盖计划解析/校验、输出绑定、DAG 调度、并行/取消/限制/重规划、持久化与上下文配对，再实现；既有全量测试回归；真实模型/搜索/UI 人工验收；不新增仪器化测试。 |
| III. 简洁性 | PASS | 零新依赖；复用现有工具抽象/工具循环/上下文/持久化基础；纯 Kotlin planner 协议/Schema/校验/调度器；不引入 Agent 框架/场景分支；只扩展必要表与 UI 卡片。 |
| IV. 可观测性 | PASS | 新增脱敏事件（`task_plan_generated`、`task_started`/`task_finished`、`task_plan_cancelled` 等）仅含 `planId`/`taskId`/`toolName`/`status`/`durationMs`/`stepCount`/`errorType`；禁止记录用户内容/计划 goal/参数/结果/网页/Key；`AppLoggerTest` 验证白名单。 |
| V. 版本与兼容性 | PASS | 零新依赖；Room v3→v4 迁移保留旧数据；新模型字段默认值；接口新增方法带默认实现兼容既有实现；无破坏性接口变更，无需主版本递增。 |
| VI. Kotlin 与 MVI 架构 | PASS | 全 Kotlin；`ChatUiState` 仍为业务状态源，任务计划/步骤通过持久化 Flow 映射进不可变 `MessageUiModel.taskPlan`；规划/调度/校验/绑定纯逻辑在 domain 层，UI 只读状态/发 Intent；协程结构化并发（并行子任务取消传播、NonCancellable 收尾）。 |
| VII. 流式响应与多轮对话 | PASS | 最终回答继续 SSE 流式/逐字/Markdown/自动跟随；规划/调度不破坏消息顺序与上下文；停止/失败/重试/切换/启动恢复语义与既有约束一致；任务/工具调用结果配对不丢不重。 |
| 附加约束：Android + Kotlin/MVI/流式 | PASS | 保持单模块 Android/Kotlin/MVI/流式架构。 |
| 附加约束：密钥/隐私 | PASS | 不触碰 Key 处理；日志只记脱敏元数据；不记录用户输入/任务参数/结果/网页内容；本地 DB 存储。 |
| 附加约束：生成文件不手改 | PASS | 不手改 Room schema JSON/生成文件；迁移手写由 Room 编译校验。 |
| 附加约束：偏离需记录 | PASS | 无 MUST 类规则偏离；Complexity Tracking 记录规划降级/任务独立表/上下文预算等设计说明。 |

**Phase 0 gate**: PASS（无 NEEDS CLARIFICATION；决策见 `research.md` R-1~R-9）。
**Post-Phase 1 re-check**: PASS（`data-model.md`、`contracts/task-planning-contract.md`、`quickstart.md` 与上述原则一致）。

## Project Structure

### Documentation (this feature)

```text
specs/013-agent-task-orchestration/
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/task-planning-contract.md
├── checklists/requirements.md
└── tasks.md
```

### Source Code (repository root)

```text
app/src/main/kotlin/com/specktest/chat/
├── config/                                 # 现有 ModelConfig/SearchConfig（不改协议）
├── data/
│   ├── local/
│   │   ├── AppDatabase.kt                  # 更新：version 4 + TaskPlanDao/TaskStepDao
│   │   ├── Migrations.kt                   # 更新：MIGRATION_3_4（新增 task_plans/task_steps）
│   │   ├── TaskPlanDao.kt / TaskStepDao.kt # 新增
│   │   └── entities/TaskPlanEntity.kt / TaskStepEntity.kt  # 新增
│   ├── remote/
│   │   ├── ChatCompletionDtos.kt           # 如需要：规划工具 Schema/响应（复用 tool_calls）
│   │   ├── ModelCompletionClient.kt        # 更新：支持可选 tools/toolChoice 返回 tool_calls（如实现规划请求）
│   │   ├── ModelStreamClient.kt / SseParser.kt # 复用现有流式工具事件（如需微调）
│   │   └── ModelApiService.kt
│   └── repository/
│       └── ChatRepositoryImpl.kt           # 更新：规划/调度流程、降级 012 循环、持久化/取消/重试/上下文
├── domain/
│   ├── StreamEvent.kt                      # 如需要：任务相关失败类型（TaskPlanInvalid/TaskLimitExceeded 等）
│   ├── models/Message.kt                   # 更新：taskPlan 默认 null
│   ├── models/TaskPlan.kt / TaskStep.kt / TaskStatus.kt  # 新增领域模型
│   ├── context/ContextPlanner.kt / TokenEstimator.kt     # 更新：任务/工具预算与配对
│   ├── repository/ChatRepository.kt        # 更新：如需要任务偏好/查询（默认实现兼容）
│   └── tasks/
│       ├── TaskPlanDraft.kt / TaskPlanParser.kt           # 新增：计划 JSON 解析
│       ├── TaskPlanValidator.kt                          # 新增：Schema/工具/环路/引用/上限校验
│       ├── TaskOutputBinder.kt                           # 新增：{{taskId.output}} 绑定
│       ├── TaskPlanner.kt                                # 新增：规划请求/降级接口
│       ├── OpenAiTaskPlanner.kt                          # 新增：通过模型 + submit_task_plan 生成计划
│       ├── TaskScheduler.kt                              # 新增：DAG 并行/顺序/失败/取消/重规划/限制
│       ├── RuntimeEnvironmentInfo.kt                     # 新增：通用运行时环境信息
│       └── TaskLimits.kt                                 # 新增：maxTasks/executions/replans/parallel/timeouts
├── di/AppContainer.kt                      # 更新：Task DAO/Planner/Environment 注入
├── logging/AppLogger.kt                    # 更新：allowedKeys 增加 planId/taskId；任务事件
└── ui/chat/
    ├── ChatUiState.kt                      # 更新：TaskPlanUiModel/TaskStepUiModel、MessageUiModel.taskPlan
    ├── ChatViewModel.kt                    # 更新：映射 taskPlan / 事件/取消重试
    ├── MessageItems.kt                     # 更新：渲染 TaskPlanCard + 既有工具卡片
    └── TaskPlanCard.kt                      # 新增：任务计划/步骤进度 Composable
app/src/test/kotlin/com/specktest/chat/     # 新增/更新对应测试与 TestFixtures
README.md / .specify?                       # 更新 README 工具/规划说明（按任务需要）
```

**Structure Decision**: 新增 `domain/tasks` 纯 Kotlin 规划/校验/绑定/调度/环境信息模块（不依赖 Android UI/Room，可 JVM 单测）；数据层按现有 Room/Data 分层扩展任务表与映射；`ChatRepositoryImpl` 负责编排规划→调度→汇总并与 012 工具执行/持久化/取消/上下文复用；UI 只通过持久化 Flow 展示任务计划与工具卡片。Planner 不包含业务场景分支。

## 实现要点

1. **规划器与协议（FR-001~006、024；契约 §1）**
   - `TaskPlanDraft`/`TaskPlanParser`：解析规划工具 arguments 或兼容 JSON content；
   - `OpenAiTaskPlanner`：用现有模型配置/接口发起规划请求（内部 `submit_task_plan` 工具 + 强制 tool_choice，或兼容解析），输入包含用户请求、当前启用的通用工具目录（`ToolRegistry.definitionsFor`）、`RuntimeEnvironmentInfo` 中性环境信息与通用计划格式说明；不出现天气/新闻等场景词/分支；
   - `TaskPlanValidator`：ID/字段/工具存在/参数 object/依赖存在无环/输出引用仅限直接依赖/并行工具风险/任务数与执行上限；返回结构化错误；
   - 空计划 → 直接普通回答；非法/不支持 → 有限重规划或按 FR-024 降级 012 工具循环/明确失败；规划自动执行不确认。
2. **任务输出绑定与调度（FR-007~013；契约 §2）**
   - `TaskOutputBinder`：递归替换 `{{taskId.output}}`（仅字符串值），引用任务须已成功；绑定后再走 `ToolArgumentValidator`；
   - `TaskScheduler`：DAG 调度，计算 ready 任务；`parallelizable && 只读工具` 无依赖任务 `coroutineScope` 并行（Semaphore `MAX_PARALLEL_TASKS=4`），其他顺序；任务状态 PENDING→RUNNING→SUCCESS/FAILED/CANCELLED/SKIPPED；依赖失败跳过下游、独立继续；复用 `ToolRegistry.execute` 超时/取消/失败；记录工具调用与任务结果；
   - 限制：`MAX_PLAN_TASKS=10`、`MAX_TOTAL_EXECUTIONS=12`、`MAX_REPLANS=2`、任务超时；超限/停止收尾；
   - 重规划：失败/校验错误触发 `TaskPlanner.replan(...)`，保留已完成步骤结果、替换/新增未完成步骤，`replanCount` 限制；
   - 取消：协程取消传播到并行任务/工具，NonCancellable 收尾标记步骤/工具 CANCELLED/SKIPPED、计划 CANCELLED，保留已完成结果。
3. **持久化与编排（FR-014~019、FR-023；契约 §3）**
   - Room v4：`task_plans`/`task_steps` Entity/DAO/Migration 3→4；`Message.taskPlan` / `MessageUiModel.taskPlan` 默认 null；repository `observeMessages` 合并任务 Flow（含 steps）；任务步骤执行时写入 `tool_invocations`（关联 `tool_invocation_id`）及步骤结果摘要；
   - `ChatRepositoryImpl.streamAssistantReply`：工具关闭走原逻辑；工具开启走 Planner→Scheduler→最终回答（流式）；规划不可用降级既有 012 工具循环；停止/取消/失败/重试删除/替换计划/步骤/工具；`markGeneratingAsInterrupted` 清理残留 RUNNING 计划/步骤/工具；切换/新建/离开沿用取消；
   - 历史会话重开通过 `observeMessages` 还原计划/步骤/工具卡片；历史预览仍只取 messages 内容。
4. **展示（FR-014~016；契约 §3）**
   - 新增 `TaskPlanCard`（计划目标可选、步骤标题/工具名/依赖/状态/结果摘要/错误摘要、plan 状态/重规划标记；testTag `task_plan_card_{messageId}`、`task_step_{taskKey}`、`task_step_status_{taskKey}`），插入 `AssistantMessageCard`（工具卡片与正文保持）；`showCard` 包含 taskPlan/工具/正文；主题/字号/无障碍；
   - `ChatUiState` 增加 TaskPlanUiModel/TaskStepUiModel；`ChatViewModel.sync` 映射/复用实例；不新增第二状态源。
5. **上下文、安全、日志、兼容（FR-020~026；契约 §4）**
   - `ContextPlanner`/`TokenEstimator`：planner 请求的 tool schema/环境/说明 token、synthesizer 中的任务结果/工具消息计入预算；`assembleRequest`/压缩/裁剪按消息/任务组原子，不拆散依赖/配对；任务结果截断沿用 `ToolResultFormatter`；
   - 不可信结果隔离沿用 012 包装；`AppLogger` 白名单新增 `planId`、`taskId`，记录脱敏任务事件，禁止 goal/参数/结果/内容/Key；`AppLoggerTest` 验证；
   - 兼容：工具关闭/012 工具循环/卡片/偏好/上下文/主题/字号/历史全部回归；零新依赖；`Message`/`MessageUiModel` 默认值；接口默认实现兼容 fakes。
6. **测试优先与验证（FR-026、SC-001~008；契约 §5）**
   - 先写失败测试：Parser/Validator/Binder/Scheduler/Environment/Planner（fake completion client）、Repository/ViewModel/Context/Logger 测试；再实现并全绿；
   - 全量 `./gradlew :app:testDebugUnitTest`、`assembleDebug`、`compileDebugAndroidTestKotlin`；`quickstart.md` 模拟器人工验收（真实模型多步计划、工具/任务进度、停止/重试/切换/历史、安全日志、主题字号与回归）。

## Complexity Tracking

| Violation/说明 | Why Needed | Simpler Alternative Rejected Because |
|---|---|---|
| 新增 `task_plans`/`task_steps` 表（schema v4） | 任务计划/步骤/依赖/结果需随消息持久化并在历史重开还原；与 012 `tool_invocations` 分离保存计划语义，同时通过 `tool_invocation_id` 关联工具记录 | 只存工具调用无法还原任务计划/依赖/步骤状态；把计划塞进 messages.content 会破坏 Markdown/预览/上下文解析 |
| 独立 Planner 请求（内部 `submit_task_plan` + JSON Schema） | 需要显式的结构化 DAG 计划才能做依赖/输出绑定/校验；复用现有模型接口与 JSON 序列化，无新增依赖 | 直接在 012 tool loop 边执行边规划无法表达前置依赖与参数引用；引入 Agent 框架/新依赖不符合简洁性 |
| 保留 012 单层工具循环作为降级路径 | 工具开启但模型/接口不支持结构化规划或计划不可用时，不破坏既有能力和用户消息；保证兼容与可恢复 | 直接失败会回归 012 已有能力；强制所有模型支持规划不现实 |

无宪法 MUST 规则违反；新增任务模块/表/Planner 为满足 FR-001~FR-026 的最小设计。
