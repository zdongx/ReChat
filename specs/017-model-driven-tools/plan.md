# Implementation Plan: 移除工具开关并由模型自主决定工具调用

**Branch**: `017-model-driven-tools` | **Date**: 2026-12-23 | **Spec**: [spec.md](./spec.md)

## Summary

移除“工具”开关，把工具选择交还模型：

1. **UI/状态清理**：`ToolToggleBar` 只保留“联网搜索”开关；删除 `ChatUiState.toolsEnabled`、`ChatIntent.SetToolsEnabled`、`ChatViewModel` 相关状态/收集/处理、`ChatScreen` 回调与 `AppPreferences` 的 `toolsEnabled`/`setToolsEnabled`（旧 DataStore `tools_enabled` 键保留但不读取、不迁移）。
2. **默认工具目录**：`ToolRegistry.definitionsFor(webSearchEnabled)` 始终返回已注册本地工具（`current_time`、`calculator` 等），仅在 `webSearchEnabled=true` 时加入 `web_search`；移除 `toolsEnabled` 参数。
3. **自主规划**：`ChatRepositoryImpl.streamAssistantReply` 不再读取 `toolsEnabled`；`planningPotential = activeToolDefinitions.isNotEmpty() && taskPlanner != null`，默认始终提供本地工具给规划器/模型；空计划走普通直答，规划不支持/失败沿用既有降级；`observeContextUsage` 按新的默认工具策略计算工具/规划开销（随 `webSearchEnabled` 变化）。
4. **搜索开关与兼容**：保留“联网搜索”默认关闭/持久化/对勾/48dp/testTag；关闭时不暴露 `web_search`、不请求外部搜索；开启时沿用配置/额度/来源/失败处理（未配置搜索返回“搜索服务未配置”可读错误）。不改 Room schema、不新增依赖、不改任务/工具展示/流式/主题/日志。
5. **测试清理与新增**：移除/改写 `toolsEnabled` 相关测试与 Fakes；新增默认本地工具目录、自动规划+空计划直答、联网搜索开/关过滤、旧工具偏好忽略等价路径、上下文开销等 JVM 测试；全量回归 + 模拟器人工验收。

## Technical Context

**Language/Version**: Kotlin 2.0.21（JVM 17）

**Primary Dependencies**: 沿用现有锁定版本，不新增依赖：Jetpack Compose、Lifecycle/ViewModel、Coroutines/Flow、DataStore、Room、Retrofit/OkHttp、kotlinx.serialization。

**Storage**: 不修改 Room schema/实体/DAO；DataStore 保留既有键值读取兼容，移除 `toolsEnabled`/`setToolsEnabled` 代码使用；旧 `tools_enabled` 存储值不读取、不删除、不迁移；`web_search_enabled` 继续默认 `false` 并持久化。

**Testing**:
- JVM 单测：`ToolRegistryTest`/现有工具测试验证 `definitionsFor(webSearchEnabled)` 本地工具始终存在、`web_search` 仅开启时存在；`TaskRepositoryTest` 验证无用户开关时自动规划、空计划直答、联网搜索关/不开源工具目录、旧 `toolsEnabled=false` 兼容忽略路径、上下文工具/规划开销、规划降级；`ToolLoopTest` 更新默认工具行为与空工具目录 ToolUnsupported 场景；`ChatViewModelTest` 更新为仅“联网搜索”开关；
- 回归 `ContextCompactionRepositoryTest`、`ToolContextTest`、`ToolCardPresentationTest`、`CardCollapsePolicyTest`、`ThemeTokensTest`、流式/逐字/自动跟随/Markdown/历史等全部既有 JVM 测试；
- 模拟器人工验收 `quickstart.md` 3.1~3.4：工具按钮移除、模型自主调用本地工具、联网搜索开/关/未配置、旧偏好/历史/任务步骤/默认收起/主题字号/流式回归；不新增/运行仪器化测试（项目约定）。

**Target Platform**: Android 手机应用；`minSdk 26`、`targetSdk 35`、`compileSdk 35`；浅色/深色主题、100%–200% 动态字号、edge-to-edge、软键盘。

**Project Type**: Android 单模块移动应用（`app/`）；改动涉及 `data/prefs`、`domain/tools`、`data/repository`、`domain/repository`、`ui/chat`、`di`（如需要）与 JVM 测试；不改数据表、网络协议、任务调度/工具执行/展示模型。

**Performance Goals**:
- 保留既有 50ms 流式发布窗口、逐字显示与自动跟随性能；
- 取消 `toolsEnabled` 分支后每次消息在存在工具与规划器时默认执行规划判断（可能增加一次模型规划请求的延迟/token 开销，规格已明确为模型自主判断的预期代价）；规划返回空计划直接走普通回答；
- 工具目录/上下文估算纯内存操作，无额外存储访问。

**Constraints**:
- 底部只保留“联网搜索”开关；`tools_toggle` 不再存在；`web_search_toggle` 保留其 testTag、对勾选中态、主题 token 与 ≥48dp 触控；
- `current_time`/`calculator` 始终出现在可用工具目录（已注册前提下）；`web_search` 仅在 `webSearchEnabled=true` 时出现；关闭时不得向规划器/模型暴露也不得发起外部请求；开启但未配置搜索 key 时沿用现有可读失败“搜索服务未配置”，不影响本地工具和普通回答；
- 不再有用户工具模式开关；旧 `tools_enabled=false` 存储值被忽略，不影响规划/本地工具，无数据库迁移；
- 模型/接口不支持规划时沿用既有 012 工具循环/可读失败降级；不写死问题类型/业务场景规则；不新增用户确认；
- 上下文占用估算（`observeContextUsage`/stream overhead）始终按当前可用工具目录 + 规划开销计算，不再依赖已移除开关；日志保持脱敏白名单；
- 不改任务规划/调度/输出绑定/失败重规划/取消重试、任务步骤合并展示/`任务1`编号/默认收起/来源按需展开、无任务计划工具卡、流式/逐字/Markdown/自动跟随、主题/字号、Room schema、依赖版本与既有数据。

**Scale/Scope**: 小范围策略/开关清理：修改约 10 个主源码文件与对应测试/Fakes；删除 `toolsEnabled` 状态/偏好/意图/UI 入口与旧分支；不新增主功能模块、不新增依赖/数据表。

**Key Dependency Versions**: 无新增或升级依赖。

**Compatibility**: `AppPreferences` 移除 `toolsEnabled`/`setToolsEnabled`；`ChatRepository` 移除 `observeToolsEnabled`/`setToolsEnabled`（内部接口，更新 Fakes/测试）；`ToolRegistry.definitionsFor` 签名由 `(Boolean, Boolean)` 改为 `(Boolean)`；旧 DataStore `tools_enabled` 键被忽略但保留数据；`ChatUiState`/`ChatIntent` 移除工具开关字段/意图；所有既有消息/任务/工具/历史数据结构不变。

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| 原则/约束 | 结论 | 计划中的落实方式 |
|---|---|---|
| I. 规格驱动开发 | PASS | 严格映射 FR-001~016、SC-001~006；`spec.md`/`plan.md`/`tasks.md` 与代码同变更提交；不扩展范围。 |
| II. 测试优先（不可协商） | PASS | 先写/更新失败 JVM 测试（默认工具目录、自动规划、空计划直答、搜索开关过滤、旧偏好兼容、上下文开销、降级、ViewModel 映射），再实现；全量既有测试回归；UI/真实模型人工验收；不新增仪器化测试。 |
| III. 简洁性 | PASS | 删除开关/死代码而非新增配置；复用既有规划/工具循环/上下文逻辑；不新增依赖/表/新状态；仅改动必要接口与测试。 |
| IV. 可观测性 | PASS | 日志保持既有脱敏事件；搜索未配置/规划失败给出既有可读错误；不记录用户内容/参数/结果/网页/Key。 |
| V. 版本与兼容性 | PASS | 无数据库/数据格式变更；旧 `tools_enabled` 值忽略不迁移；历史消息/任务/工具/展示数据完整；内部接口签名变更同步更新 Fakes/测试。 |
| VI. Kotlin 与 MVI 架构 | PASS | 全 Kotlin/Compose；`ChatUiState` 仍为单一业务状态源；移除 toolsEnabled 后状态更精简；搜索偏好仍由 Flow/ViewModel 驱动，规划/工具执行仍在仓库/领域层。 |
| VII. 流式响应与多轮对话 | PASS | 保留 SSE 流式/逐字/Markdown/自动跟随；无工具需求空计划仍直接流式回答；停止/重试/切换/历史行为不变。 |
| 附加约束：Android + Kotlin/MVI/流式 | PASS | 保持单模块 Android/Kotlin/MVI/流式架构。 |
| 附加约束：密钥/隐私 | PASS | 搜索开关继续保护外部网络/额度；未配置 Key 时不发起请求且返回可读错误；不记录 Key/用户内容。 |
| 附加约束：生成文件不手改 | PASS | 不涉及生成文件；Room schema 不变。 |
| 附加约束：偏离需记录 | PASS | 无 MUST 类规则偏离；Complexity Tracking 记录自动规划额外请求与旧偏好保留说明。 |

**Phase 0 gate**: PASS（无 NEEDS CLARIFICATION；决策见 `research.md` R-1~R-6）。
**Post-Phase 1 re-check**: PASS（`data-model.md`、`contracts/model-driven-tools-contract.md`、`quickstart.md` 与上述原则一致）。

## Project Structure

### Documentation (this feature)

```text
specs/017-model-driven-tools/
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/
│   └── model-driven-tools-contract.md
├── checklists/
│   └── requirements.md
└── tasks.md                 # 由 /speckit-tasks 生成，不在本阶段创建
```

### Source Code (repository root)

```text
app/src/main/kotlin/com/specktest/chat/
├── data/prefs/AppPreferencesDataStore.kt      # 移除 toolsEnabled/setToolsEnabled；保留 webSearchEnabled；旧键不读取不迁移
├── domain/tools/ToolRegistry.kt               # definitionsFor(webSearchEnabled)：本地工具始终可用，web_search 仅开启时
├── domain/repository/ChatRepository.kt        # 移除 observeToolsEnabled/setToolsEnabled；保留 webSearch 方法
├── data/repository/ChatRepositoryImpl.kt      # 去掉 toolsEnabled 读取/分支；默认规划+本地工具；上下文开销随 webSearch
├── ui/chat/ToolToggleBar.kt                   # 移除“工具”chip/参数，只保留“联网搜索”
├── ui/chat/ChatUiState.kt                     # 移除 toolsEnabled
├── ui/chat/ChatIntent.kt                      # 移除 SetToolsEnabled
├── ui/chat/ChatViewModel.kt                   # 移除 toolsEnabled 字段/收集/处理/sync
├── ui/chat/ChatScreen.kt                      # 移除 onToolsEnabledChange 与 ToolToggleBar 参数
└── di/AppContainer.kt                         # 如构造签名变化同步（通常无需业务变更）
app/src/test/kotlin/com/specktest/chat/
├── domain/tools/ToolRegistryTest.kt           # 新增默认工具目录/搜索开关测试（如需）
├── repository/TaskRepositoryTest.kt           # 更新自动规划/空计划/搜索开关/旧偏好/上下文/降级
├── domain/tools/ToolLoopTest.kt               # 更新默认本地工具行为与空工具目录降级
├── ui/chat/ChatViewModelTest.kt               # 更新仅 web search 开关测试
├── TestFixtures.kt                            # 清理 toolsEnabled fakes/参数
└── ...
```

**Structure Decision**: 复用现有分层与测试基础；删除用户工具开关相关 UI/状态/偏好/意图及仓库分支，改为 `ToolRegistry` 默认本地工具目录 + `ChatRepositoryImpl` 默认自主规划；不改数据层表结构与任务/工具展示模型。

## 实现要点

1. **工具目录（FR-002、003、006、007）**
   - `ToolRegistry.definitionsFor(webSearchEnabled: Boolean)`：返回全部已注册工具定义，但 `WebSearchTool.NAME` 仅在 `webSearchEnabled=true` 时包含；其余（`current_time`、`calculator` 及未来本地工具）始终包含。
   - 移除旧 `(toolsEnabled, webSearchEnabled)` 签名（无既有外部调用，仅仓库使用）；搜索未配置仍由 `TavilySearchClient` 返回可读失败“搜索服务未配置”，不影响本地工具/普通回答。
2. **偏好与接口清理（FR-001、005、012、015）**
   - `AppPreferencesDataStore`：移除 `toolsEnabledKey` 读取/写入、`toolsEnabled`/`setToolsEnabled` 接口方法与实现；保留 `webSearchEnabled`（默认 `false`）与 `setWebSearchEnabled`；旧 DataStore `tools_enabled` 键保持原样不读取、不删除、不迁移。
   - `ChatRepository` 移除 `observeToolsEnabled`/`setToolsEnabled` 默认方法；更新 `ChatRepositoryImpl`、`FakeChatRepository`、`FakeAppPreferences`、`TestFixtures` 及所有测试构造参数/Fakes（删除 `initialToolsEnabled`/`toolsEnabledFlow` 等死代码）。
3. **仓库自主规划与上下文（FR-002~004、006、008~010）**
   - `streamAssistantReply`：只读取 `preferences.webSearchEnabled.first()`；`activeToolDefinitions = toolRegistry?.definitionsFor(webSearchEnabled).orEmpty()`；`planningPotential = activeToolDefinitions.isNotEmpty() && taskPlanner != null`（移除 `toolsEnabled &&`）。
   - 存在规划器与可用工具（默认始终有本地工具）时始终先调用 `TaskPlanner.plan`：空计划 → `OrchestrationOutcome.PlainAnswer` 普通流式回答；非空合法计划 → 既有调度/最终回答；规划 Unsupported/Failed/Invalid → 既有 012 工具循环/失败降级（此时 `loopToolDtos = activeToolDtos` 含本地工具，按 `webSearchEnabled` 决定是否含 web_search）；无规划器/无工具目录时保持既有普通流式/工具循环路径。
   - `observeContextUsage`：combine 移除 `preferences.toolsEnabled`；`activeDefinitions = toolRegistry?.definitionsFor(webSearchEnabled).orEmpty()`；`toolTokens = estimateToolDefinitionsTokens(activeDefinitions) + if (activeDefinitions.isNotEmpty() && taskPlanner != null) estimatePlannerOverheadTokens(runtimeEnvironmentProvider()) else 0`；不依赖已移除开关。
   - 日志事件/字段保持脱敏，不记录用户内容/参数/结果/Key。
4. **UI/ViewModel（FR-001、005、014、015）**
   - `ToolToggleBar(toolsEnabled, webSearchEnabled, tokens, onToolsEnabledChange, onWebSearchEnabledChange...)` 简化为仅 `webSearchEnabled`/`onWebSearchEnabledChange`，只渲染“联网搜索”chip（保留 `web_search_toggle`、Check 选中图标、48dp、主题/字号适配）；删除“工具”chip 与 `tools_toggle`。
   - `ChatScreen` 删除 `onToolsEnabledChange` 与传递 `toolsEnabled`；`ChatUiState` 删除 `toolsEnabled`；`ChatIntent` 删除 `SetToolsEnabled`；`ChatViewModel` 删除 `toolsEnabled` 字段、observeToolsEnabled 收集、intent 分支、`setToolsEnabled`、sync 中字段。
   - 保留 `ChatViewModel`/UI 现有 webSearch 开关观察/设置与 `ChatScreen` 布局、欢迎页/消息卡片/底部栏/自动跟随不变。
5. **兼容与降级（FR-004、009、011~014）**
   - 旧版本保存 `tools_enabled=false`（或任意值）在升级后不被读取，因此不阻止本地工具目录与规划；历史会话/消息/任务步骤/工具调用/来源数据原样加载；无 Room/DataStore 迁移。
   - 工具/规划失败/不支持路径保持既有：规划失败/不支持 → 012 工具循环；工具不支持/限制 → 现有 `StreamFailure.ToolUnsupported`/`ToolStepLimit` 等；不静默丢消息、不无限循环。
   - 不修改 `ToolCardPresentation`、`CardCollapsePolicy`、`TaskStepToolPresentation`、`TaskPlanCard`、`ToolInvocationCard`、主题 tokens、数据库/实体/迁移、流式/逐字/Markdown/自动跟随/停止重试逻辑。
6. **测试与验证（FR-015 与 quickstart）**
   - `ToolRegistryTest`（新增或现有工具测试）：`definitionsFor(false)` 包含 `calculator`/`current_time` 且不含 `web_search`；`definitionsFor(true)` 包含 `web_search`；空/自定义工具集合安全。
   - `TaskRepositoryTest`：默认无用户开关自动调用 planner；空计划普通流式无工具卡/无计划；webSearch off 时 planner 请求工具集合无 `web_search`、本地工具存在；on 时包含 `web_search`；旧 `toolsEnabled` 语义不再影响（用默认偏好/不再有 tools 参数验证）；planner 失败/Invalid/Unsupported 降级仍可用；上下文 token 开销随 webSearch/工具目录变化；保留现有任务调度/持久化/取消/重试测试。
   - `ToolLoopTest`：更新原 “tools disabled” 用例（本地工具默认可用/无规划器时工具循环发送本地工具；空工具目录返回 ToolUnsupported；ToolStepLimit 等回归）。
   - `ChatViewModelTest`：仅 webSearch 开关默认关闭/持久化/观察；移除 tools toggle 断言与 `SetToolsEnabled` 测试；`ChatUiState` 不再有 toolsEnabled。
   - `TestFixtures`/Fakes/AndroidTest 编译同步清理；运行 `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:compileDebugAndroidTestKotlin`。
   - 模拟器人工验收 `quickstart.md` 3.1~3.4。

## Complexity Tracking

| Violation/说明 | Why Needed | Simpler Alternative Rejected Because |
|---|---|---|
| 保留旧 DataStore `tools_enabled` 键不读取不迁移 | 规格要求旧偏好兼容且不要求数据库/存储迁移，删除旧键可能影响升级/回滚数据 | 迁移删除旧键需要 DataStore 迁移逻辑/额外风险，超出最小变更；保留但不读取已满足“不阻止工具/规划” |
| 默认每轮都执行规划请求（含普通闲聊） | 模型自主判断是否需要工具的必然实现方式（现有显式 Planner 架构） | 保留用户开关会违背 FR-002；按问题关键词/规则跳过规划会违背 FR-008/024 的通用性要求 |
| 新增 `ToolRegistryTest`（若现有工具测试不足以覆盖） | 工具目录过滤是本次核心行为，需独立锁定本地工具始终可用/搜索开关过滤 | 只靠仓库集成测试难以精确定位工具目录回归，且无法覆盖自定义工具集合 |

无宪法 MUST 规则违反；删除用户开关与死代码为满足 FR-001~016 的最小设计。
