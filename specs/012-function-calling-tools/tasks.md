---
description: "Task list for function calling tool support"
---

# Tasks: Function Calling 工具调用能力

**Input**: Design documents from `/specs/012-function-calling-tools/`

**Prerequisites**: plan.md (required), spec.md (required for user stories), research.md, data-model.md, contracts/function-calling-contract.md, quickstart.md

**Tests**: 包含 JVM 单元测试任务（宪法 II 测试优先）；不新增/运行仪器化测试，真实模型/搜索集成与 UI/主题/生命周期通过 `quickstart.md` 在模拟器人工验收。

**Organization**: 任务按用户故事分组；每项引用 `data-model.md` 的实体/字段与契约条目。

## Format: `[ID] [P?] [Story] Description with file path`

- **[P]**: 可并行（不同文件，无未完成依赖）
- **[Story]**: 所属用户故事（US1–US4）
- 所有任务包含精确文件路径

## Path Conventions

- 主源码：`app/src/main/kotlin/com/specktest/chat/`
- JVM 测试：`app/src/test/kotlin/com/specktest/chat/`
- 特性文档：`specs/012-function-calling-tools/`

---

## Phase 1: Setup (Shared Infrastructure)

- [X] T001 确认无依赖变更并记录基线：检查 `gradle/libs.versions.toml` 与 `app/build.gradle.kts` 不新增依赖；运行 `./gradlew :app:testDebugUnitTest` 确认既有 JVM 测试通过，保存基线结果。

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: 工具领域模型、参数校验/结果格式化与工具偏好存储，供所有用户故事复用。

- [X] T002 [P] 新建 `app/src/main/kotlin/com/specktest/chat/domain/tools/Tool.kt`（定义 `ToolRiskLevel`、`ToolDefinition`、`ToolCall`、`SearchSource`/`ToolSource`、`ToolExecutionResult`、`Tool` 接口及默认常量），按契约 §2 与 `data-model.md` §2 `ToolDefinition.name`/`ToolDefinition.description`/`ToolDefinition.parameters`/`ToolDefinition.risk`、§3 `ToolCall.id`/`ToolCall.name`/`ToolCall.argumentsJson`、`SearchSource.title`/`SearchSource.url`/`SearchSource.snippet`、`ToolExecutionResult.Success.content`/`summary`/`sources`/`truncated`、`ToolExecutionResult.Failure.message` 定义字段。
- [X] T003 [P] 新建 `app/src/test/kotlin/com/specktest/chat/domain/tools/ToolArgumentValidatorTest.kt` 与 `ToolResultFormatterTest.kt` 失败测试：覆盖 JSON 解析/object/必填/类型/范围/长度/额外字段校验；结果内容 2000 字符截断、摘要 200 字符、来源最多 5 条、失败信息脱敏/不可信资料边界包装（对应契约 §2.1、`data-model.md` §3 `ToolExecutionResult.Success.content`/`summary`/`sources`/`truncated`/`Failure.message`）。
- [X] T004 新建 `app/src/main/kotlin/com/specktest/chat/domain/tools/ToolArgumentValidator.kt` 与 `ToolResultFormatter.kt`，实现 T003 并使测试通过（对应 `data-model.md` §3 `ToolExecutionResult` 约束与 §2 参数结构约定）。
- [X] T005 [P] 更新工具偏好存储：`app/src/main/kotlin/com/specktest/chat/data/prefs/AppPreferencesDataStore.kt` 增加 `tools_enabled`/`web_search_enabled` Flow 与 setter（默认 false）；`domain/repository/ChatRepository.kt` 增加观察/设置方法；`ChatRepositoryImpl.kt` 实现；`app/src/test/kotlin/com/specktest/chat/TestFixtures.kt` 更新 FakePreferences/FakeChatRepository（对应 `data-model.md` §5 `tools_enabled`/`web_search_enabled`）。

**Checkpoint**: 工具模型、校验/格式化与偏好基础就绪。

---

## Phase 3: User Story 1 - 模型自主调用工具完成回答 (Priority: P1) 🎯 MVP

**Goal**: 支持 OpenAI 兼容 tools/tool_calls/tool 协议、流式参数累积、多步工具循环与首批三个内置工具，完成“调用→执行→回传→最终回答”闭环。

**Independent Test**: 用 FakeModelStreamClient/FakeSearchClient/假工具测试单/多步循环、多 tool call 顺序、失败/最大步数；开启工具后三类工具可得到正确回答（quickstart 3.1/3.2）。

### Tests for User Story 1 ⚠️（先写测试并确认失败）

- [X] T006 [P] [US1] 新建 `app/src/test/kotlin/com/specktest/chat/domain/tools/ToolCallAccumulatorTest.kt`：断言流式 tool_calls 按 `index` 分片累积 `id`/`name`/`arguments`、多调用排序、missing id/name、重复 index、finish 结果（对应契约 §1.4 与 `data-model.md` §3 `ToolCall.id`/`ToolCall.name`/`ToolCall.argumentsJson`）。
- [X] T007 [P] [US1] 新建 `app/src/test/kotlin/com/specktest/chat/remote/ToolDefinitionSerializationTest.kt`：断言工具开启时请求包含 `tools`/`tool_choice`、关闭时请求 JSON 不含 tools 字段、assistant tool_calls/tool 消息序列化与空字段省略（对应契约 §1.1~§1.3 与 `data-model.md` §6.1 `ChatCompletionRequest.tools`/`ChatCompletionRequest.tool_choice`/`ChatMessageDto.tool_calls`/`ChatMessageDto.tool_call_id`）。
- [X] T008 [P] [US1] 扩展 `app/src/test/kotlin/com/specktest/chat/remote/SseParserTest.kt`：覆盖流式 `tool_calls` delta 分片、`finish_reason=tool_calls`、error/非法片段与既有规则回归（对应契约 §1.2、`data-model.md` §6.2 `SsePayload.ToolCallDelta`/`SsePayload.Finish`）。
- [X] T009 [P] [US1] 新建 `app/src/test/kotlin/com/specktest/chat/domain/tools/CalculatorEvaluatorTest.kt`、`CurrentTimeToolTest.kt`、`WebSearchToolTest.kt`：覆盖算术合法/非法/除零/注入、时间注入 clock/zone、搜索成功/空结果/HTTP 错误/超时/未配置 Key/截断/来源列表（对应契约 §2.2、`data-model.md` §2.2 首批工具与 §3 `SearchSource`/`ToolExecutionResult` 字段）。
- [X] T010 [P] [US1] 新建 `app/src/test/kotlin/com/specktest/chat/domain/tools/ToolLoopTest.kt`（或扩展 `ChatRepositoryImplTest.kt` 使用 FakeModelStreamClient/FakeTool）：覆盖单步/多步工具循环、同一响应多个 tool_calls 顺序配对、工具失败错误回传模型、达到 `MAX_TOOL_STEPS=5`/`MAX_TOOL_CALLS_PER_ROUND=8` 收尾、工具开关关闭时不带 tools（对应契约 §3.1~§3.3、§3.8 与 `data-model.md` §4.1 状态转换）。

### Implementation for User Story 1

- [X] T011 [US1] 更新协议层：`app/src/main/kotlin/com/specktest/chat/data/remote/ChatCompletionDtos.kt`、`SseParser.kt`、`ModelStreamClient.kt`、`domain/StreamEvent.kt`，并新建 `domain/tools/ToolCallAccumulator.kt`；支持 `tools/tool_choice/tool_calls/tool` 消息、流式分片事件、`ToolUnsupported`（工具开启遇 400/404/422 或无法解析工具响应）与既有纯文本路径兼容（对应 `data-model.md` §6.1 `ChatMessageDto.tool_calls`/`tool_call_id`、§6.2 `StreamEvent.ToolCallDelta`/`ToolCallsReady`/`StreamFailure.ToolUnsupported`）。
- [X] T012 [P] [US1] 新建 `app/src/main/kotlin/com/specktest/chat/config/SearchConfig.kt` 与 `data/remote/SearchClient.kt`（Tavily 兼容搜索客户端与 DTO），更新 `app/build.gradle.kts` 增加 `SEARCH_API_BASE_URL`/`SEARCH_API_KEY`（支持本地属性/环境变量，空 Key 不崩溃），`di/AppContainer.kt` 注入 SearchConfig/SearchClient；错误信息不包含 Key（对应契约 §2.2 搜索配置与错误约束、`data-model.md` §3 `SearchSource.title`/`url`/`snippet`）。
- [X] T013 [US1] 新建 `domain/tools/CalculatorEvaluator.kt`、`CalculatorTool.kt`、`CurrentTimeTool.kt`、`WebSearchTool.kt`、`ToolRegistry.kt`；实现安全表达式求值、时间查询、搜索调用/结果格式化/超时/截断/未配置错误，并按开关生成 `ToolDefinition`（对应 `data-model.md` §2 `ToolDefinition.name`/`description`/`parameters`/`risk`、§3 `ToolExecutionResult.Success.content`/`summary`/`sources`/`truncated`/`Failure.message`、§2.2 三工具）。
- [X] T014 [US1] 实现持久化：新建 `app/src/main/kotlin/com/specktest/chat/data/local/entities/ToolInvocationEntity.kt`、`ToolInvocationStatus.kt`、`ToolInvocationDao.kt`；更新 `AppDatabase.kt`（version 3 + DAO）、`Migrations.kt`（MIGRATION_2_3 创建 `tool_invocations` 表/外键/索引）、`domain/models/Message.kt`（末尾 `toolInvocations` 默认空列表）、`data/repository/ChatRepositoryImpl.kt`（消息映射/observe、DAO 读取）、`di/AppContainer.kt` 注入 DAO。字段严格按 `data-model.md` §4 `ToolInvocation.id`/`conversation_id`/`message_id`/`call_id`/`tool_name`/`arguments_json`/`status`/`result_content`/`result_summary`/`sources_json`/`error_message`/`step_index`/`call_order`/`created_at`/`updated_at` 与 `ToolInvocationStatus.RUNNING`/`SUCCESS`/`FAILED`/`CANCELLED`；迁移仅新增表/索引，既有数据不改。
- [X] T015 [US1] 在 `app/src/main/kotlin/com/specktest/chat/data/repository/ChatRepositoryImpl.kt` 的 `streamAssistantReply` 中实现工具循环：读取工具偏好生成启用工具声明、解析/累积 `tool_calls`、持久化 RUNNING→SUCCESS/FAILED 记录、顺序执行工具并将结果以 `role=tool`/`tool_call_id` 回传模型、继续请求直至最终文本；支持最大步数/单轮调用数限制、工具失败可读错误回传、搜索/工具超时取消、结果截断与不可信资料包装；对 ViewModel 保持既有 Delta/Compacting/Completed/Failed 事件语义，工具状态由 `tool_invocations` Flow 驱动（对应 `data-model.md` §4.1 状态转换、§4 全部 `ToolInvocation` 字段、§6 协议字段；契约 §3.1~§3.8）。

**Checkpoint**: US1 可独立验证——`./gradlew :app:testDebugUnitTest --tests "*Tool*" --tests "com.specktest.chat.remote.SseParserTest"` 通过；模拟器开启工具后三工具闭环可用（quickstart 3.1/3.2 部分）。

---

## Phase 4: User Story 2 - 对话中工具调用透明展示并持久化到历史 (Priority: P1)

**Goal**: 工具调用卡片展示状态/参数摘要/结果摘要/来源链接，随消息持久化并在历史重开还原；历史预览不被工具记录污染。

### Tests for User Story 2 ⚠️（先写测试并确认失败）

- [X] T016 [P] [US2] 扩展 `app/src/test/kotlin/com/specktest/chat/repository/ChatRepositoryImplTest.kt` 与 `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatViewModelTest.kt`：断言工具记录按 `step_index`/`call_order` 映射到消息、状态/摘要/来源正确、重开/观察历史还原一致、历史会话预览与标题不受工具记录影响、`MessageUiModel.toolInvocations` 在无工具消息时为空默认（对应 `data-model.md` §1 既有模型不变、§4 `ToolInvocation` 字段/顺序、§8 `ToolInvocationUiModel` 字段与契约 §4.3、§5.2）。

### Implementation for User Story 2

- [X] T017 [US2] 更新 `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatUiState.kt`：新增 `ToolInvocationUiModel`（对应 `data-model.md` §8 `ToolInvocationUiModel.id`/`callId`/`toolName`/`displayName`/`status`/`argumentsSummary`/`resultSummary`/`sources`/`errorMessage`/`truncated`/顺序 index）与 `MessageUiModel.toolInvocations: List<ToolInvocationUiModel> = emptyList()`；更新 `ChatViewModel.kt` `sync()` 映射 `Message.toolInvocations`，新流式/历史消息均复用/生成正确实例。
- [X] T018 [US2] 新建 `app/src/main/kotlin/com/specktest/chat/ui/chat/ToolInvocationCard.kt` 并修改 `MessageItems.kt`：助手消息 `showCard` 在 `content` 为空但有工具记录时仍展示容器；按顺序渲染工具卡片（工具显示名、调用中/成功/失败/已取消/已停止状态、参数/结果摘要、失败原因、web_search 来源标题链接可点击打开）；工具 JSON 不作为正文 Markdown；使用 `ChatVisualTokens`/`MaterialTheme.typography`、浅/深主题、动态字号、触控 ≥48dp 与 testTag（`tool_card_{id}`、`tool_status_{id}`、`tool_source_{id}_{index}`）（对应 `data-model.md` §8、契约 §5.2、§5.3、§5.4）。

**Checkpoint**: US2 可独立验证——工具有卡片/来源、历史重开还原、历史摘要正常（quickstart 3.2/3.5 部分）。

---

## Phase 5: User Story 3 - 停止、失败、重试与切换会话下工具调用正确收尾 (Priority: P1)

**Goal**: 工具/生成进行中的停止、失败、重试、切换/新建/离开全程取消收尾，无悬空调用、重复结果、跨会话泄漏；启动恢复清理残留 RUNNING。

### Tests for User Story 3 ⚠️（先写测试并确认失败）

- [X] T019 [P] [US3] 扩展 `app/src/test/kotlin/com/specktest/chat/domain/tools/ToolLoopTest.kt`、`app/src/test/kotlin/com/specktest/chat/repository/ChatRepositoryImplTest.kt`、`app/src/test/kotlin/com/specktest/chat/ui/chat/ChatHistoryViewModelTest.kt`：断言工具执行/流式参数应收取消→RUNNING 记录置 CANCELLED、无迟到结果；重试删除旧 ToolInvocation 并从同消息重建；切换/新建/离开停止旧任务且工具记录按会话隔离、不泄漏；启动恢复 `markGeneratingAsInterrupted` 清理 RUNNING；工具超时/不可用/未配置/参数非法收尾与最大步数清理（对应 `data-model.md` §4.1 状态转换、§4 `ToolInvocation.status`/`ToolInvocation.call_id`/`ToolInvocation.message_id`、契约 §3.4~§3.8）。

### Implementation for User Story 3

- [X] T020 [US3] 修改 `app/src/main/kotlin/com/specktest/chat/data/repository/ChatRepositoryImpl.kt`、`data/local/ToolInvocationDao.kt`、`app/src/main/kotlin/com/specktest/chat/ui/chat/ChatViewModel.kt`（及必要时 `TestFixtures.kt`）：实现取消处理（NonCancellable 收尾 STOPPED + 当前消息 RUNNING→CANCELLED、取消传播到工具/网络）、工具超时/失败状态与清理、重试 `deleteByMessageId`、`markGeneratingAsInterrupted` 清理 RUNNING、切换/新建/离开取消与隔离、最大步数失败收尾（对应 `data-model.md` §4.1 全部状态转换、§4 `ToolInvocation` 字段；契约 §3.4~§3.8）。

**Checkpoint**: US3 可独立验证——停止/重试/切换/新建/启动恢复无悬空/重复/泄漏（quickstart 3.3）。

---

## Phase 6: User Story 4 - 工具开关、配置、安全边界与既有功能兼容 (Priority: P2)

**Goal**: 工具/联网搜索开关默认关闭并本地持久化；上下文预算/配对安全；结果不可信隔离与日志脱敏；既有功能与主题字号回归不变。

### Tests for User Story 4 ⚠️（先写测试并确认失败）

- [X] T021 [P] [US4] 扩展/新建 JVM 测试：
  - `app/src/test/kotlin/com/specktest/chat/domain/context/ContextPlannerTest.kt` 与 `ContextSummaryGeneratorTest.kt`：工具定义 token 估算计入请求预算、工具调用/结果消息组原子展开与压缩/裁剪配对、STOPPED/FAILED 不展开悬空组、结果截断参与估算（对应 `data-model.md` §7 上下文展开与预算、`ContextRequestMessage` 工具字段与契约 §4.3）；
  - `app/src/test/kotlin/com/specktest/chat/logging/AppLoggerTest.kt`：`toolName`、`stepCount` 白名单可格式化，参数/结果/网页/对话/Key 字段被过滤（对应契约 §5.5、`data-model.md` §4.1/§5）；
  - `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatViewModelTest.kt`：偏好开关默认 false、切换持久化与重启恢复、关闭工具时请求不带定义（对应 `data-model.md` §5 `tools_enabled`/`web_search_enabled`、契约 §5.1）；
  - `ToolDefinitionSerializationTest.kt`/`WebSearchToolTest.kt` 补充工具关闭省略字段、未配置 Key 错误脱敏与不可信资料包装断言。

### Implementation for User Story 4

- [X] T022 [US4] 修改 `app/src/main/kotlin/com/specktest/chat/domain/context/ContextPlanner.kt`、`ContextSummaryGenerator.kt` 与 `ChatRepositoryImpl.kt`：扩展 `ContextRequestMessage` 支持工具调用/结果字段并按完成助手消息原子展开工具组；将工具定义与工具消息 token 计入预算/阈值/裁剪；压缩摘要包含工具调用摘要且不破坏配对；`STOPPED/FAILED/INTERRUPTED` 消息不展开悬空工具组（对应 `data-model.md` §7、§4 `ToolInvocation.call_id`/`arguments_json`/`result_content`/`status` 与 `Message.toolInvocations`；契约 §4.3、§4.4）。
- [X] T023 [US4] 实现对话页工具偏好 UI：更新 `ChatUiState.kt` 增加 `toolsEnabled`/`webSearchEnabled`（默认 false）、`ChatIntent.kt` 增加 `SetToolsEnabled`/`SetWebSearchEnabled`、`ChatViewModel.kt` 观察偏好/处理保存；新建 `app/src/main/kotlin/com/specktest/chat/ui/chat/ToolToggleBar.kt` 并在 `ChatScreen.kt` 上下文胶囊与输入栏之间接入“工具”“联网搜索”两个开关（testTag `tools_toggle`、`web_search_toggle`，触控 ≥48dp，主题/动态字号适配）（对应 `data-model.md` §5 `tools_enabled`/`web_search_enabled`、§8；契约 §5.1）。
- [X] T024 [US4] 完善安全与日志：更新 `app/src/main/kotlin/com/specktest/chat/logging/AppLogger.kt` 的 `RedactingLogger.allowedKeys` 增加 `toolName`、`stepCount`；审查 `ChatRepositoryImpl.kt`/工具类日志仅记录 `toolName`/`status`/`durationMs`/`stepCount`/`errorType`，确保工具参数/结果/网页内容/用户内容/API Key 不写入日志；确认 `ToolResultFormatter` 的不可信资料隔离包装在回传模型时生效（对应契约 §2.1 日志限制、§5.5；`data-model.md` §3 失败信息约束）。
- [X] T025 [US4] 更新文档与配置示例：在 `README.md` 与 `local.properties.example` 增加工具调用能力说明、搜索服务配置（`SEARCH_API_BASE_URL`/`SEARCH_API_KEY` 或 `TAVILY_API_KEY`，强调 Key 不提交仓库、默认关闭不消耗搜索额度）及模型需支持 tools 的提示；不写入真实密钥。

**Checkpoint**: US4 可独立验证——Context/Logger/偏好测试通过；模拟器默认关闭、开关持久化、未配置错误与既有功能回归（quickstart 3.4/3.5）。

---

## Phase 7: Polish & Cross-Cutting Concerns

- [X] T026 [P] 运行完整验证：`./gradlew :app:testDebugUnitTest`、`./gradlew :app:assembleDebug`、`./gradlew :app:compileDebugAndroidTestKotlin`，确认 0 失败、无新增警告/错误、Room schema v3 导出与迁移校验正常，并修复回归（涉及 `app/src/test/kotlin/com/specktest/chat/` 与主源码）。
- [X] T027 [P] 清理与文档同步：移除未用导入/临时测试代码（`app/src/main/kotlin/com/specktest/chat/domain/tools/`、`data/`、`ui/chat/`），核对 `git status` 不含 `local.properties`/Key/新密钥文件与日志泄露；如实现与设计有差异同步更新 `specs/012-function-calling-tools/` 文档（宪法 I、III、IV）。
- [ ] T028 按 `specs/012-function-calling-tools/quickstart.md` §3.1–3.5 在模拟器完成人工验收：默认关闭无搜索消耗、工具开关/偏好持久化、calculator/current_time/web_search、多步/多调用/最大步数、工具卡片/来源/历史重开、停止/失败/重试/切换/新建/启动恢复、未配置/不支持模型、安全日志脱敏、上下文压缩配对、主题字号与既有功能回归；记录偏离项并修复。

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: 无依赖。
- **Foundational (Phase 2)**: 依赖 Setup；T002 先于 T003/T004；T005 可与 T003/T004 并行（不同文件但更新 `ChatRepository`/Fake，注意与后续任务文件串行）。
- **US1 (Phase 3)**: 依赖 Foundational；测试 T006–T010 先于实现 T011–T015；T011 协议层先于 T012/T013/T015；T014 持久化先于 T015 仓库循环；T015 依赖 T011–T014。
- **US2 (Phase 4)**: 依赖 US1 的持久化与循环（T014/T015）；T016 测试先于 T017/T018；T017→T018（同 UI 文件链）。
- **US3 (Phase 5)**: 依赖 US1/US2 实现；T019 测试先于 T020。
- **US4 (Phase 6)**: 依赖 US1/US2/US3（上下文/偏好/UI 基础）；T021 测试先于 T022–T024；T025 文档可在代码完成后并行。
- **Polish (Phase 7)**: 依赖全部用户故事；T026/T027 可并行，T028 最后执行。

### User Story Dependencies

- **US1 (P1)**: Foundational 后开始，是工具调用 MVP；其他故事依赖它。
- **US2 (P1)**: 依赖 US1 的持久化记录与消息映射，实现工具卡片/历史还原。
- **US3 (P1)**: 依赖 US1/US2 的循环与持久化，保证取消/重试/切换收尾。
- **US4 (P2)**: 依赖前三项，补齐开关偏好、上下文预算、安全日志与兼容回归。

### Within Each User Story

- 每个故事先写测试并确认失败，再实现；同一文件任务串行：
  - `ChatCompletionDtos.kt`/`SseParser.kt`/`ModelStreamClient.kt`/`StreamEvent.kt`：T011；
  - `ChatRepositoryImpl.kt`：T005→T014/T015→T020→T022；
  - `ToolInvocationDao.kt`：T014→T020；
  - `ChatUiState.kt`/`ChatIntent.kt`/`ChatViewModel.kt`：T017→T023（T016/T019/T021 测试文件串行扩展）；
  - `MessageItems.kt`：T018；
  - `ContextPlanner.kt`/`ContextSummaryGenerator.kt`：T022；
  - `README.md`/`local.properties.example`：T025。
- 不同文件任务可并行：T002/T003/T005；T006~T010 测试可并行；T012/T013 可并行（T012 先于 T013 搜索工具使用 SearchClient）。

### Parallel Opportunities

- Phase 2: T002、T003、T005 可并行（T004 依赖 T003）。
- Phase 3: T006–T010 五个测试文件可并行；T012 SearchConfig/SearchClient 与 T014 持久化可在协议层 T011 后并行；T013 工具实现与 T014 持久化可并行。
- Phase 4: T016 测试与 T017/T018 依赖关系串行（先测试）；T017/T018 同 UI 逻辑先状态后卡片。
- Phase 6: T021 测试可并行编写；T024 日志与 T025 文档可并行；T022/T023 不同文件可并行（均依赖 T021）。

---

## Parallel Example: User Story 1

```bash
Task: "T006 新建 ToolCallAccumulatorTest.kt"
Task: "T007 新建 ToolDefinitionSerializationTest.kt"
Task: "T008 扩展 SseParserTest.kt"
Task: "T009 新建 CalculatorEvaluatorTest/CurrentTimeToolTest/WebSearchToolTest"
Task: "T010 新建 ToolLoopTest.kt"
# 观察失败后并行实现：
Task: "T011 更新协议 DTO/SSE/StreamEvent/Accumulator"
Task: "T012 新建 SearchConfig/SearchClient + build config"
Task: "T013 新建工具实现与 ToolRegistry"
Task: "T014 新建 Room 持久化/迁移/Message 字段"
# 随后：
Task: "T015 修改 ChatRepositoryImpl.kt 实现工具循环"
```

## Parallel Example: User Story 4

```bash
Task: "T021 扩展 ContextPlannerTest/ContextSummaryGeneratorTest/AppLoggerTest/ChatViewModelTest"
# 观察失败后：
Task: "T022 修改 ContextPlanner/ContextSummaryGenerator/ChatRepositoryImpl 上下文预算与配对"
Task: "T023 新增 ToolToggleBar + ChatUiState/ChatIntent/ChatViewModel 偏好开关"
Task: "T024 更新 AppLogger 白名单并审查日志脱敏"
Task: "T025 更新 README/local.properties.example"
```

---

## Implementation Strategy

### MVP First (User Story 1 Only)

1. 完成 Phase 1 Setup 与 Phase 2 Foundational（模型/校验/格式化/偏好）；
2. 完成 Phase 3 US1（T006–T015）：协议、搜索客户端、三个内置工具、Room 工具记录、仓库多步循环；
3. **STOP and VALIDATE**：JVM 工具/协议/循环测试通过；模拟器开启工具后 `current_time`/`calculator`/`web_search` 能完成“调用→执行→回传→最终回答”（quickstart 3.1/3.2）；
4. 此时模型自主工具调用闭环已可用，可作为最小交付。

### Incremental Delivery

1. Foundational → 工具模型/校验/格式化/偏好就绪；
2. US1 → 协议/工具/循环/持久化闭环 → 验证；
3. US2 → 工具卡片/来源/历史还原 → 验证；
4. US3 → 取消/重试/切换/启动恢复收尾 → 验证；
5. US4 → 开关 UI/偏好、上下文预算配对、安全日志、文档与回归 → 验证；
6. Polish → 全量测试构建、清理文档与模拟器人工验收。

### Notes

- `[P]` 任务为不同文件且无未完成依赖；同一文件任务必须串行。
- 测试先于实现并观察失败；保持“红-绿-重构”。
- 不新增依赖；不修改既有消息/摘要表字段及既有数据；工具开关默认关闭；搜索/模型 Key 不提交、不写日志。
- 工具结果不可信、日志仅白名单字段；停止/失败/完成后不得留下 RUNNING 工具记录。
- 每个检查点可独立验证对应故事；提交时同步包含 `spec.md`/`plan.md`/`tasks.md` 与代码（宪法附加约束）。
