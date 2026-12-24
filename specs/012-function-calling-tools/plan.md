# Implementation Plan: Function Calling 工具调用能力

**Branch**: `012-function-calling-tools` | **Date**: 2026-12-23 | **Spec**: [spec.md](./spec.md)

## Summary

为 ReChat 增加 OpenAI 兼容 Chat Completions 的工具调用能力（本地 MVP）：

1. **协议层**：扩展请求/响应/SSE DTO 与解析，支持 `tools` / `tool_choice` / 流式 `tool_calls` 分片累积 / `role=tool` 回传；工具关闭时不改变既有请求与行为。
2. **工具层**：纯 Kotlin 工具抽象/注册/参数校验/结果截断/超时取消；首批内置 `calculator`（本地安全表达式求值）、`current_time`（可注入时钟）、`web_search`（可配置搜索 API 适配，Key 本地配置不提交）。
3. **编排层**：在 `ChatRepositoryImpl` 实现多步工具循环（最大 5 轮、单轮顺序执行多个调用、失败回传、达到上限收尾、取消/重试/切换一致性），工具记录持久化到 Room 新表 `tool_invocations`（schema v3）。
4. **界面层**：对话页工具/联网搜索开关（默认关闭、DataStore 持久化）、工具调用卡片（状态/参数摘要/结果摘要/来源链接）、历史重开还原；最终回答继续沿用流式、逐字显示、Markdown 与自动跟随。
5. **上下文与安全**：工具定义与工具消息计入上下文预算，历史工具 transcript 按消息组原子展开/压缩；工具结果作为不可信资料隔离；日志仅记录脱敏元数据；不新增依赖。

## Technical Context

**Language/Version**: Kotlin 2.0.21（JVM 17）

**Primary Dependencies**: 沿用现有锁定版本，不新增依赖：kotlinx-serialization-json（JSON/JsonElement 工具 schema 与参数）、OkHttp 4.12.0/Retrofit 2.11.0（搜索 API 与流式模型接口）、Room 2.6.1（schema v3 迁移）、DataStore Preferences（工具偏好）、java.time、kotlinx-coroutines 1.9.0（超时/取消）、Compose BOM 2024.12.01（工具开关/卡片）。

**Storage**:
- Room schema v2 → v3：新增 `tool_invocations` 表及索引/外键，不修改既有 `conversations/messages/context_summaries` 表字段，`MIGRATION_2_3` 保留旧数据；
- DataStore 新增布尔偏好 `tools_enabled`、`web_search_enabled`（默认 false）；
- 搜索服务地址/Key 来自本地 `local.properties`/构建环境变量（`SEARCH_API_BASE_URL`、`SEARCH_API_KEY`/`TAVILY_API_KEY`），不入库、不写日志。

**Testing**:
- JVM 单测：`ToolCallAccumulatorTest`、`ToolArgumentValidatorTest`、`CalculatorEvaluatorTest`、`CurrentTimeToolTest`、`WebSearchToolTest`、`ToolDefinitionSerializationTest`、`ToolLoopTest`、`SseParserTest` 扩展、`ContextPlannerTest`/`ContextSummaryGeneratorTest` 扩展、`ChatRepositoryImplTest`/`ChatViewModelTest`/`ChatHistoryViewModelTest` 扩展、`AppLoggerTest`；
- 既有全量 JVM 测试回归；`compileDebugAndroidTestKotlin` 编译检查；不新增/运行仪器化测试；
- 测试优先：先写失败纯逻辑/协议/循环测试再实现；真实模型/搜索、UI 与生命周期通过 `quickstart.md` 模拟器人工验收。

**Target Platform**: Android 手机应用；`minSdk 26`、`targetSdk 35`、`compileSdk 35`；浅色/深色主题、100%–200% 动态字号、edge-to-edge 与软键盘场景。

**Project Type**: Android 单模块移动应用（`app/`）；改动覆盖 `data/remote`、`data/local`、`data/prefs`、`data/repository`、`domain/tools`、`domain/context`、`domain/repository`、`di`、`ui/chat`、`logging` 与测试。

**Performance Goals**:
- 工具开关关闭时请求/响应链路与旧版一致，无额外网络/解析开销；
- 流式 tool_calls 分片累积 O(总参数长度)，多步循环受 `MAX_TOOL_STEPS=5`、`MAX_TOOL_CALLS_PER_ROUND=8` 限制；
- 工具结果默认截断 2000 字符（模型回传）、UI 摘要 200 字符、来源最多 5 条，避免上下文/界面膨胀；
- 搜索超时 15s、本地工具 5s，取消即时传播；工具卡片/流式/逐字性能不回退。

**Constraints**:
- OpenAI 兼容 Chat Completions tools 协议；不实现其他 provider 原生协议/MCP/插件市场/自定义用户工具/RAG；
- 工具关闭或模型不支持时保持既有纯文本行为或给出明确失败提示；默认 `tools_enabled=false`、`web_search_enabled=false`；
- 工具定义清晰、参数校验、只读低风险首批工具；不提供任意代码/文件写/系统设置修改；
- 停止/取消/重试/切换/新建/离开必须取消正在进行的模型流与工具、无迟到结果/重复卡片/跨会话泄漏；
- 工具调用记录持久化与历史还原；既有数据兼容；不新增依赖；日志不泄露参数/结果/网页内容/Key；`RedactingLogger` 新增白名单字段 `toolName`、`stepCount`；
- 工具结果不可信，防 prompt injection；上下文压缩/裁剪保持 tool_call 与 tool 结果配对；既有功能/UI 回归保持不变。

**Scale/Scope**: 单用户本地应用；新增约 8–12 个主源码文件（tools 抽象/实现/搜索客户端/validator/formatter、ToolCallAccumulator、ToolInvocation DAO/Entity/Mapper 等），修改协议/仓库/ViewModel/UI/上下文/偏好/构建配置，约 10+ 个测试文件新增/扩展；数据库一次迁移。

**Key Dependency Versions**: 无新增或升级依赖。
**Compatibility**: Room 迁移 v2→v3 保留旧数据；`Message`/`MessageUiModel` 新增字段带默认值；`ChatUiState` 仅新增带默认值字段；`ChatRepository` 新增方法同步更新 Fake；`HistoryDrawer`/既有 UI 行为不变；应用版本遵循 SemVer，无需主版本递增。

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| 原则/约束 | 结论 | 计划中的落实方式 |
|---|---|---|
| I. 规格驱动开发 | PASS | 映射 FR-001~030、SC-001~008；`spec.md`/`plan.md`/`tasks.md` 与代码同变更提交；范围外（MCP/RAG/自定义工具/后端代理）明确排除。 |
| II. 测试优先（不可协商） | PASS | 纯逻辑/协议/循环先写失败 JVM 测试再实现；既有全量测试回归；界面/真实工具/搜索集成通过 quickstart 模拟器人工验收；不新增仪器化测试。 |
| III. 简洁性 | PASS | 不新增依赖；自研轻量 JSON 校验、安全计算表达式求值、Tavily 兼容搜索适配；不引入 agent 框架/MCP/插件系统；只做三个内置工具与必要 UI。 |
| IV. 可观测性 | PASS | 新增/扩展脱敏日志事件（工具名、状态、耗时、步数、错误类型）；禁止记录参数/结果/网页内容/Key；错误按工具卡片与失败状态显式呈现，不静默吞错；更新 `AppLoggerTest` 白名单验证。 |
| V. 版本与兼容性 | PASS | 零新依赖；Room v2→v3 迁移保留旧数据；请求工具关闭时等价旧行为；新增模型字段带默认值；无破坏性接口变更，无需主版本递增。 |
| VI. Kotlin 与 MVI 架构 | PASS | 全 Kotlin；工具逻辑/编排在 domain/data 层，UI 只通过 Intent/State 更新并观察持久化工具记录；消除/取消遵循结构化并发（withTimeout/Job.cancel/NonCancellable 收尾）；纯逻辑可单测。 |
| VII. 流式响应与多轮对话 | PASS | 最终回答继续 SSE 流式/逐字/Markdown；工具循环保持消息顺序与历史上下文；停止/取消/重试/切换隔离语义与既有约束一致；工具调用/结果配对不丢不重。 |
| 附加约束：Android + Kotlin/MVI/流式 | PASS | 保持单模块 Android/Kotlin/MVI/流式架构。 |
| 附加约束：密钥/隐私 | PASS | 搜索/模型 Key 仅本地配置/环境变量，不入库不写日志不显示在错误详情；工具参数/结果/对话内容不写日志；数据库仅本地存储。 |
| 附加约束：生成文件不手改 | PASS | 不手改 Room schema JSON/生成文件；迁移代码手写由 Room 编译校验。 |
| 附加约束：偏离需记录 | PASS | 无宪法 MUST 规则偏离；Complexity Tracking 记录本地搜索适配/上下文展开等设计合理性与边界。 |

**Phase 0 gate**: PASS（无 NEEDS CLARIFICATION；决策见 `research.md` R-1~R-10）。
**Post-Phase 1 re-check**: PASS（`data-model.md`、`contracts/function-calling-contract.md`、`quickstart.md` 与上述原则一致）。

## Project Structure

### Documentation (this feature)

```text
specs/012-function-calling-tools/
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/function-calling-contract.md
├── checklists/requirements.md
└── tasks.md
```

### Source Code (repository root)

```text
app/src/main/kotlin/com/specktest/chat/
├── config/
│   └── SearchConfig.kt                         # 新增：搜索服务 URL/Key 配置与 isConfigured
├── data/
│   ├── local/
│   │   ├── AppDatabase.kt                      # 更新：version 3 + ToolInvocationDao
│   │   ├── Migrations.kt                       # 更新：MIGRATION_2_3
│   │   ├── ToolInvocationDao.kt                # 新增
│   │   └── entities/
│   │       ├── ToolInvocationEntity.kt         # 新增
│   │       └── ToolInvocationStatus.kt         # 新增（或 enum 文件）
│   ├── prefs/AppPreferencesDataStore.kt        # 更新：tools_enabled/web_search_enabled
│   ├── remote/
│   │   ├── ChatCompletionDtos.kt               # 更新：tools/tool_calls/tool 消息 DTO
│   │   ├── SseParser.kt                        # 更新：ToolCallDelta/Finish 解析
│   │   ├── ModelStreamClient.kt                # 更新：流式工具事件/不支持工具错误映射
│   │   ├── SearchClient.kt                     # 新增：搜索抽象 + Tavily 兼容实现/DTO
│   │   ├── ModelApiService.kt                  # 如需要（搜索 Retrofit/OkHttp 接口）
│   │   └── ...                                 # 现有 completion client 按需共用模型配置
│   └── repository/
│       ├── ChatRepositoryImpl.kt               # 更新：工具循环、持久化、取消/重试、上下文展开/预算
│       └── ChatRepositoryImplTest.kt 等        # 更新测试
├── domain/
│   ├── StreamEvent.kt                          # 更新：ToolCallDelta/ToolCallsReady/ToolStepLimit/ToolUnsupported
│   ├── models/Message.kt                       # 更新：toolInvocations 默认空列表
│   ├── context/ContextPlanner.kt               # 更新：工具定义/消息组展开与预算
│   ├── context/ContextWindowPolicy.kt          # 如需要（工具 token 预留常量）
│   ├── repository/ChatRepository.kt            # 更新：工具偏好 Flow/setter；observeMessages 带工具
│   └── tools/
│       ├── Tool.kt / ToolDefinition.kt / ToolCall.kt / ToolResult.kt / ToolRiskLevel.kt   # 新增
│       ├── ToolRegistry.kt                     # 新增
│       ├── ToolArgumentValidator.kt            # 新增
│       ├── ToolResultFormatter.kt              # 新增（截断/摘要/不可信包装）
│       ├── ToolCallAccumulator.kt              # 新增
│       ├── CalculatorEvaluator.kt              # 新增
│       ├── CalculatorTool.kt                   # 新增
│       ├── CurrentTimeTool.kt                  # 新增
│       └── WebSearchTool.kt                    # 新增（依赖 SearchClient）
├── di/AppContainer.kt                          # 更新：SearchConfig/SearchClient/ToolRegistry/DAO 注入
├── logging/AppLogger.kt                        # 更新：allowedKeys 增加 toolName/stepCount
└── ui/chat/
    ├── ChatUiState.kt                          # 更新：MessageUiModel.toolInvocations、toolsEnabled/webSearchEnabled
    ├── ChatIntent.kt                           # 更新：SetToolsEnabled/SetWebSearchEnabled
    ├── ChatViewModel.kt                        # 更新：偏好同步、工具卡片映射、事件收尾
    ├── ChatScreen.kt                           # 更新：工具开关行（ToolToggleBar）与回调
    ├── ChatComposer.kt / MessageItems.kt       # 更新：工具开关/卡片展示（showCard 含工具有内容）
    └── ToolInvocationCard.kt                   # 新增（工具卡片 Composable）
app/src/test/kotlin/com/specktest/chat/         # 新增/更新对应测试与 Fake（TestFixtures）
app/build.gradle.kts                            # 更新：SEARCH_API_BASE_URL/SEARCH_API_KEY BuildConfig
README.md / local.properties.example            # 更新：工具能力与搜索配置说明（不含真实 Key）
```

**Structure Decision**: 工具抽象与纯逻辑放 `domain/tools`，协议/搜索/持久化在 `data/*`，编排在 `ChatRepositoryImpl`（复用现有流式与上下文管理），UI 只消费持久化工具记录与偏好；不引入第二套状态管理或新依赖。

## 实现要点

1. **协议与流式解析（FR-001~003、006；契约 §1）**
   - 扩展 DTO/请求 JSON（工具关闭时省略 tools/tool_choice；测试序列化）；`ChatMessageDto` 支持 assistant tool_calls/tool 消息；`DeltaDto.tool_calls` 分片；`SseParser` 新增 ToolCallDelta/Finish；`ToolCallAccumulator` 纯逻辑累积；`ModelStreamClient` 映射事件及 ToolUnsupported。
2. **工具抽象与三个内置工具（FR-007~015；契约 §2）**
   - `ToolDefinition`/`ToolRegistry` 根据 `tools_enabled`/`web_search_enabled` 生成 definitions；`ToolArgumentValidator` 校验 JSON、必填、类型、长度/范围；`ToolResultFormatter` 截断/摘要/不可信资料包装/来源限制；
   - `CalculatorEvaluator` 安全递归下降求值（无 eval）；`CurrentTimeTool` 注入 clock/zone；`WebSearchTool` + `SearchClient`（Tavily 兼容、本地配置、超时/错误映射）；
   - `AppContainer` 构建 `SearchConfig`/`SearchClient`/`ToolRegistry`/`ToolInvocationDao`；`AppPreferences` 增加开关 Flow/setter。
3. **工具调用循环与持久化（FR-004、005、023~026；契约 §3、§4）**
   - `ChatRepositoryImpl.streamAssistantReply` 改为多轮循环：累积正文/tool calls → 持久化 RUNNING ToolInvocation → 顺序执行（参数校验/超时/取消/失败）→ 更新记录 SUCCESS/FAILED → 构造 assistant(tool_calls)+tool 结果消息继续请求；最大 5 轮/单轮 8 调用；最终文本沿用现有 Delta/Completed 持久化；
   - 取消 `CancellationException` 下 NonCancellable 收尾：消息 STOPPED、当前消息 RUNNING→CANCELLED；重试删除旧 ToolInvocation；启动恢复中断 RUNNING；切换/新建/离开依赖 ViewModel 取消当前流；
   - `ToolInvocationDao` 与 `MIGRATION_2_3`、`AppDatabase` v3；Repository `observeMessages` 合并工具记录；摘要/历史预览不受工具记录污染。
4. **上下文展开与预算（FR-022；契约 §4）**
   - `ContextPlanner` 支持 `ContextRequestMessage` 工具字段；COMPLETED 助手消息工具组原子展开；STOPPED/FAILED 不展开；工具定义 token 估算计入 request overhead/阈值；压缩/裁剪以消息组为单位；`ContextSummaryGenerator` 添加工具摘要（不放大原文）。
5. **UI 与偏好（FR-016~021；契约 §5）**
   - `ChatViewModel` 观察工具偏好与 `Message.toolInvocations`，映射 `MessageUiModel.toolInvocations`；新增 `SetToolsEnabled`/`SetWebSearchEnabled` Intents；
   - `ChatScreen` 增加工具开关行（两个 Chip，testTag `tools_toggle`/`web_search_toggle`，默认关闭，≥48dp）；`MessageItems`/`ToolInvocationCard` 显示状态/摘要/来源链接（点击打开），`showCard` 包含工具执行中状态；主题/字号 tokens；
   - 既有 UI 行为与 testTag 保持；HistoryDrawer/ChatTopBar/上下文胶囊不变。
6. **日志脱敏与测试（FR-027~030；契约 §5、§6）**
   - `RedactingLogger.allowedKeys` 增 `toolName`、`stepCount`，更新 `AppLoggerTest`；工具执行事件只记白名单字段；
   - 先写纯逻辑/协议/循环测试并确认失败；再实现；最后全量 `testDebugUnitTest`、`assembleDebug`、`compileDebugAndroidTestKotlin` 与 `quickstart.md` 模拟器人工验收（含搜索 Key 配置、工具卡片、停止/重试/切换、历史持久化、主题字号与回归）。

## Complexity Tracking

| Violation/说明 | Why Needed | Simpler Alternative Rejected Because |
|---|---|---|
| 工具记录独立表 `tool_invocations` + schema v3 迁移 | 工具调用/结果/来源需要随消息持久化、支持历史重开、上下文重建与取消/重试清理；与可见消息正文分离能避免污染历史摘要与正常消息查询 | 把工具记录塞进 Message.content JSON 会破坏既有 Markdown/摘要/上下文解析，且难以按 call/status 更新；直接扩展 messages 表增加大量可空列耦合度高 |
| 上下文按助手消息展开为原子工具组并计入预算 | 满足 OpenAI 协议 tool_call/tool 配对与 FR-022，避免压缩/裁剪拆散调用与结果 | 仅当前轮带工具消息、历史轮次丢弃：不满足上下文预算/历史工具记录参与估算的要求且对话后续无法复盘工具来源 |
| 在 `ChatRepositoryImpl` 内实现工具循环而非新增远程 Agent 服务 | 保持零依赖、复用现有流式/持久化/取消/重试/上下文链路，单测可通过 FakeModelStreamClient/FakeTool 驱动 | 新引入 Agent 框架/后端服务：超出本地 MVP 范围、增加依赖与部署成本 |

无宪法 MUST 规则违反；新增工具抽象、搜索客户端与迁移为满足 FR-001~FR-022 的最小设计。
