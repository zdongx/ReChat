---
description: "Task list for removing tools toggle and model-driven tool selection"
---

# Tasks: 移除工具开关并由模型自主决定工具调用

**Input**: Design documents from `/specs/017-model-driven-tools/`

**Prerequisites**: plan.md (required), spec.md (required for user stories), research.md, data-model.md, contracts/model-driven-tools-contract.md, quickstart.md

**Tests**: 包含 JVM 单元测试任务（宪法 II 测试优先）；不新增/运行仪器化测试，界面、真实模型/搜索、旧偏好升级与主题字号通过 `quickstart.md` 模拟器人工验收。

**Organization**: 任务按用户故事分组；实现任务显式引用 `data-model.md` 与 `contracts/model-driven-tools-contract.md` 的字段/规则。

## Format: `[ID] [P?] [Story] Description with file path`

- **[P]**: 可并行（不同文件，无未完成依赖）
- **[Story]**: 所属用户故事（US1–US3）
- 所有任务包含精确文件路径

## Path Conventions

- 主源码：`app/src/main/kotlin/com/specktest/chat/`
- JVM 测试：`app/src/test/kotlin/com/specktest/chat/`
- 特性文档：`specs/017-model-driven-tools/`

---

## Phase 1: Setup (Shared Infrastructure)

- [X] T001 确认基线：检查 `gradle/libs.versions.toml`、`app/build.gradle.kts`、`app/schemas/` 无变更计划；运行 `./gradlew :app:testDebugUnitTest` 确认 feature 016 及全量既有 JVM 测试通过并记录基线。

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: 工具目录默认策略、偏好/接口清理、Fakes 清理与相应 JVM 测试，供全部用户故事复用。

- [X] T002 [P] 新建 `app/src/test/kotlin/com/specktest/chat/domain/tools/ToolRegistryTest.kt` 失败测试：断言 `definitionsFor(false)` 包含 `calculator`/`current_time` 等本地工具且不含 `web_search`；`definitionsFor(true)` 包含本地工具 + `web_search`；空注册表返回空；按 `data-model.md` §2 `ToolRegistry.definitionsFor(webSearchEnabled)` 输出行与契约 §2。
- [X] T003 [P] 更新 `app/src/test/kotlin/com/specktest/chat/repository/TaskRepositoryTest.kt` 失败测试（TDD）：默认偏好无用户工具开关时自动调用 planner 且工具目录含本地工具；空计划直接普通回答（无任务/工具卡、无工具请求）；`webSearchEnabled=false` 时 planner 工具目录不含 `web_search`、开启时包含；旧版本 `toolsEnabled=false` 等价路径不再禁用规划/本地工具；规划失败/不支持降级仍可用；上下文开销随本地工具/搜索开关变化（对应 `data-model.md` §2 工具目录输出、§3 `planningPotential`/规划结果/`observeContextUsage`/stream overhead；契约 §2/§3/§4）。
- [X] T004 [P] 更新 `app/src/test/kotlin/com/specktest/chat/domain/tools/ToolLoopTest.kt` 与 `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatViewModelTest.kt` 失败测试：移除 `toolsEnabled` 场景，验证无规划器时默认工具循环携带本地工具、空工具目录仍映射 ToolUnsupported、步数限制回归；ViewModel 仅验证“联网搜索”默认关闭/持久化/观察、无 `toolsEnabled` 状态/Intent；按 `data-model.md` §1 `ChatUiState.toolsEnabled`/`ChatIntent.SetToolsEnabled`/`ChatViewModel.toolsEnabled` 移除规则、§3 规划/工具路径与契约 §1/§3。
- [X] T005 修改 `app/src/main/kotlin/com/specktest/chat/domain/tools/ToolRegistry.kt`：将 `definitionsFor` 改为 `definitionsFor(webSearchEnabled: Boolean)`，本地工具始终返回、`WebSearchTool.NAME` 仅在开关开启时返回；使 T002 通过（对应 `data-model.md` §2 `ToolRegistry.definitionsFor(webSearchEnabled)`；契约 §2）。
- [X] T006 修改 `app/src/main/kotlin/com/specktest/chat/data/prefs/AppPreferencesDataStore.kt` 与 `app/src/main/kotlin/com/specktest/chat/domain/repository/ChatRepository.kt`：删除 `AppPreferences.toolsEnabled`/`setToolsEnabled`、`ChatRepository.observeToolsEnabled`/`setToolsEnabled` 及 DataStore 的 `tools_enabled` 读写（旧键保留不读取/不删除/不迁移）；保留 `webSearchEnabled`/`setWebSearchEnabled` 默认 false 与观察方法（对应 `data-model.md` §1 `AppPreferences.toolsEnabled`/`setToolsEnabled`、`ChatRepository.observeToolsEnabled`/`setToolsEnabled` 行与 §4；契约 §1.2）。
- [X] T007 修改 `app/src/test/kotlin/com/specktest/chat/TestFixtures.kt`（清理 `FakeAppPreferences`/`FakeChatRepository` 中 `toolsEnabled`/`initialToolsEnabled`/`toolsEnabledFlow` 及对应方法，保留 `webSearchEnabled`）并同步清理测试中不再使用的传参；确认 T003/T004 可编译（对应 `data-model.md` §1 `FakeAppPreferences`/`FakeChatRepository` 清理行；契约 §1.2）。

**Checkpoint**: 工具目录测试与偏好/接口/Fakes 清理就绪，可按故事实现仓库与 UI。

---

## Phase 3: User Story 1 - 移除“工具”开关，模型自主规划与调用本地工具 (Priority: P1) 🎯 MVP

**Goal**: 底部无“工具”按钮；无用户设置时自动规划并提供本地工具（当前时间/计算器）；空计划普通直答；规划失败/不支持沿用既有降级；旧工具关闭偏好不再禁用。

**Independent Test**: 底部仅联网搜索开关；发送普通/计算/时间请求，确认自动规划与本地工具调用；问候类请求空计划直接回答；旧 `tools_enabled=false` 不阻止本地工具（quickstart 3.1/3.3）。

### Implementation for User Story 1

- [X] T008 [US1] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatUiState.kt`、`ChatIntent.kt`、`ChatViewModel.kt`：删除 `ChatUiState.toolsEnabled`、`ChatIntent.SetToolsEnabled`、`ChatViewModel` 的 `toolsEnabled` 字段/`observeToolsEnabled` 收集/`setToolsEnabled`/intent 分支/sync 输出；保留 web search 观察/设置与其余消息/任务/工具/上下文逻辑；使 T004 的 ViewModel 断言通过（对应 `data-model.md` §1 `ChatUiState.toolsEnabled`/`ChatIntent.SetToolsEnabled`/`ChatViewModel.toolsEnabled` 清理行；契约 §1.2）。
- [X] T009 [US1] 修改 `app/src/main/kotlin/com/specktest/chat/data/repository/ChatRepositoryImpl.kt`：删除 `observeToolsEnabled`/`setToolsEnabled` 重写与 `toolsEnabled` 读取/分支；`activeToolDefinitions = toolRegistry?.definitionsFor(webSearchEnabled).orEmpty()`；`planningPotential = activeToolDefinitions.isNotEmpty() && taskPlanner != null`；保持规划合法计划/空计划 PlainAnswer/Unsupported/Failed/Invalid 既有降级与日志；使 T003 的 US1 断言通过（对应 `data-model.md` §2 工具目录、§3 `streamAssistantReply` 偏好读取/`activeToolDefinitions`/`planningPotential`/规划结果/降级行；契约 §3）。

**Checkpoint**: US1 可独立验收——无“工具”按钮状态逻辑，默认自动规划与本地工具可用（quickstart 3.1）。

---

## Phase 4: User Story 2 - 保留“联网搜索”开关作为外部搜索授权 (Priority: P1)

**Goal**: 底部只保留“联网搜索”开关，默认关闭并持久化；关闭时不暴露/不调用 `web_search`、无外部请求；开启时沿用搜索配置/来源/失败处理。

**Independent Test**: 底部仅“联网搜索”；关闭/开启发送搜索请求验证 planner/工具目录与外部调用；未配置搜索失败可读且不影响本地工具（quickstart 3.2）。

### Implementation for User Story 2

- [X] T010 [US2] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/ToolToggleBar.kt` 与 `ChatScreen.kt`：`ToolToggleBar` 移除 `toolsEnabled`/`onToolsEnabledChange` 参数与“工具”chip，只保留“联网搜索”chip（保留 `web_search_toggle` testTag、Check 选中态、48dp、主题/字号样式）；`ChatScreen` 删除 `onToolsEnabledChange`、`SetToolsEnabled` 调用与 `toolsEnabled` 传参；对应 `data-model.md` §1 `ToolToggleBar`/`ChatScreen` 变更行；契约 §1.1。
- [X] T011 [US2] 完善并验证联网搜索过滤与失败路径：更新 `app/src/test/kotlin/com/specktest/chat/repository/TaskRepositoryTest.kt`（或已有 `WebSearchToolTest.kt`）覆盖关闭时 planner/loop 工具目录无 `web_search` 且不触发搜索客户端、开启时包含并可调用、未配置搜索服务时返回“搜索服务未配置”可读失败且本地工具/普通回答不受影响；必要时修正 `ChatRepositoryImpl.kt`/`ToolRegistry.kt` 调用（对应 `data-model.md` §2 输出行、§3 降级/规划结果行、§4 保留行；契约 §2/§3/§4；规格 FR-005~007）。

**Checkpoint**: US2 可独立验收——仅保留联网搜索开关，开关过滤/失败/持久化正确（quickstart 3.2）。

---

## Phase 5: User Story 3 - 默认工具策略下的上下文、兼容性与既有能力保持 (Priority: P2)

**Goal**: 上下文工具/规划开销随新默认策略（本地工具 + 搜索开关）计算；旧偏好兼容忽略；死代码清理；任务/工具展示/流式/主题/字号/日志无回归。

**Independent Test**: 检查上下文占用随搜索开关/工具目录变化、旧偏好升级、历史任务步骤合并/默认收起、流式/主题/日志；全量回归 + 模拟器人工验收（quickstart 3.3/3.4）。

### Implementation for User Story 3

- [X] T012 [US3] 修改 `app/src/main/kotlin/com/specktest/chat/data/repository/ChatRepositoryImpl.kt` 的上下文逻辑：`observeContextUsage` 的 combine 移除 `preferences.toolsEnabled`，使用 `activeDefinitions = toolRegistry?.definitionsFor(webSearchEnabled).orEmpty()`；`toolTokens = estimateToolDefinitionsTokens(activeDefinitions) + if (activeDefinitions.isNotEmpty() && taskPlanner != null) estimatePlannerOverheadTokens(runtimeEnvironmentProvider()) else 0`；`streamAssistantReply` 的 extra overhead 使用同一公式；使 T003 上下文断言通过（对应 `data-model.md` §3 `observeContextUsage`/stream overhead 行与 §4；契约 §4）。
- [X] T013 [US3] 兼容与死代码审计：全仓库检索并清理残留 `toolsEnabled`/`SetToolsEnabled`/`tools_toggle`/`observeToolsEnabled`/`setToolsEnabled`/`toolsEnabledFlow`/`initialToolsEnabled` 引用（`app/src/main`、`app/src/test`、`app/src/androidTest`）；确认旧 DataStore `tools_enabled` 键不被读取/删除/迁移，`web_search_enabled` 默认 false 持久化；确认 Room schema/任务步骤合并/编号/默认收起/无计划工具卡/流式/主题/字号/日志白名单未改；补齐必要的遗留测试/编译修正（对应 `data-model.md` §1 清理行、§4 保留不变契约；契约 §1.2/§4；规格 FR-011~015）。

**Checkpoint**: US3 可独立验收——上下文、兼容、死代码清理与既有展示/流式/主题回归通过（quickstart 3.3/3.4）。

---

## Phase 6: Polish & Cross-Cutting Concerns

- [X] T014 [P] 运行完整验证：`./gradlew :app:testDebugUnitTest`、`./gradlew :app:assembleDebug`、`./gradlew :app:compileDebugAndroidTestKotlin`；确认新增/更新测试与全量既有 JVM 测试通过、无新增警告/错误、无新增依赖、无 Room schema 变化、UI 源码无硬编码颜色、无残留 `toolsEnabled` 死代码。
- [ ] T015 按 `specs/017-model-driven-tools/quickstart.md` §3.1–3.4 在模拟器完成人工验收：底部仅“联网搜索”、模型自主调用当前时间/计算器、空计划直答、联网搜索开/关/未配置失败、旧偏好升级兼容、任务步骤/默认收起/历史/主题/200% 字号/流式回归；记录并修复偏离直到通过。

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: 无依赖。
- **Foundational (Phase 2)**: 依赖 Setup；T002/T003/T004 可并行编写；T005 依赖 T002；T006 跟随 T005（接口/偏好清理）；T007 依赖 T006 并清理 Fakes（使测试恢复编译）。
- **US1 (Phase 3)**: 依赖 Foundational（T005/T006/T007）；T008 与 T009 修改不同文件可并行准备（均依赖 T007）。
- **US2 (Phase 4)**: 依赖 US1（T008/T009）与 Foundational；T010 依赖 T008（ChatScreen/ChatUiState 参数移除）；T011 依赖 T005/T009 并可复用 T003 测试基础设施。
- **US3 (Phase 5)**: 依赖 US1/US2；T012 依赖 T009；T013 依赖 T010/T011/T012 后全局审计清理。
- **Polish (Phase 6)**: 依赖全部用户故事；T014 先于 T015。

### User Story Dependencies

- **US1 (P1)**: Foundational 后开始，是移除工具开关/默认本地工具/自主规划 MVP。
- **US2 (P1)**: 依赖 US1 的 ViewModel/ChatScreen 状态清理与仓库工具目录逻辑，保留并验证联网搜索开关。
- **US3 (P2)**: 依赖 US1/US2，收尾上下文策略、旧偏好/死代码兼容与既有展示/流式/主题回归。

### Within Each User Story

- 测试先于实现并观察失败：T002→T005；T003→T009；T004→T007/T008/T010；
- 同一文件任务串行：
  - `ToolRegistry.kt`：T005；`AppPreferencesDataStore.kt`/`ChatRepository.kt`：T006；
  - `TestFixtures.kt`：T007→T013；
  - `ChatUiState.kt`/`ChatIntent.kt`/`ChatViewModel.kt`：T008；
  - `ChatRepositoryImpl.kt`：T009→T011（如需）→T012；
  - `ToolToggleBar.kt`/`ChatScreen.kt`：T010→T013；
  - `TaskRepositoryTest.kt`：T003→T011；
  - `ToolLoopTest.kt`/`ChatViewModelTest.kt`：T004。

### Parallel Opportunities

- Phase 2：T002/T003/T004 可并行编写；T005 完成后可与 T006（不同文件）并行推进；T007 在 T006 后。
- Phase 3：T008 与 T009 不同文件可并行（均依赖 T007）。
- Phase 4：T010 与 T011 可并行（UI 与测试/仓库路径不同文件；T011 依赖 T009）。
- Phase 5：T012 在 T009 后；T013 全局收尾串行。
- Phase 6：T014 自动验证与文档/审计可并行准备；T015 人工验收最后执行。

---

## Parallel Example: Foundational

```bash
Task: "T002 新建 ToolRegistryTest.kt"
Task: "T003 更新 TaskRepositoryTest.kt"
Task: "T004 更新 ToolLoopTest.kt 与 ChatViewModelTest.kt"
```

## Parallel Example: US1 + US2

```bash
Task: "T008 清理 ChatUiState/ChatIntent/ChatViewModel 工具开关状态"
Task: "T009 修改 ChatRepositoryImpl 默认规划与本地工具目录"
Task: "T010 修改 ToolToggleBar/ChatScreen 仅保留联网搜索"
```

## Parallel Example: Polish

```bash
Task: "T014 全量 JVM 测试/assemble/androidTest 编译检查"
Task: "T015 模拟器按 quickstart 3.1-3.4 人工验收"
```

---

## Implementation Strategy

### MVP First (US1 + US2)

1. 完成 Phase 1 Setup 与 Phase 2 Foundational（工具目录策略、偏好/接口/Fakes 清理、测试红转绿）；
2. 完成 US1（T008–T009）：移除工具状态/分支、默认自主规划与本地工具；
3. 完成 US2（T010–T011）：底部只留联网搜索开关、搜索过滤与失败路径验证；
4. **STOP and VALIDATE**：JVM 测试通过；模拟器确认“工具”按钮消失、本地工具自主调用、空计划直答、联网搜索开/关行为（quickstart 3.1/3.2）。

### Incremental Delivery

1. Foundational → 工具目录 + 偏好/接口/Fakes 清理；
2. US1 → 移除工具状态与默认自主规划 → 验收；
3. US2 → 联网搜索开关保留与过滤验证 → 验收；
4. US3 → 上下文策略/旧偏好/死代码/既有展示/流式/主题回归 → 验收；
5. Polish → 全量测试构建 + 模拟器人工验收。

### Notes

- `[P]` 任务为不同文件且无未完成依赖；同一文件任务必须串行。
- 所有实现遵守测试优先；纯逻辑/仓库/映射用 JVM 测试，UI/真实模型/旧偏好升级/主题字号用模拟器人工验收，不新增仪器化测试。
- 不修改 Room schema、任务/工具数据模型、调度/工具执行/展示逻辑、主题 tokens、流式/逐字/Markdown/自动跟随/日志白名单；旧 DataStore `tools_enabled` 键保留不读取不迁移。
- 每个检查点可独立验收；提交时同步包含 `spec.md`/`plan.md`/`tasks.md` 与代码（宪法附加约束）。
