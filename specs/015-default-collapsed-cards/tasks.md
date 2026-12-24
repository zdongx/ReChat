---
description: "Task list for default-collapsed task and tool result cards"
---

# Tasks: 任务计划与结果卡片默认收起

**Input**: Design documents from `/specs/015-default-collapsed-cards/`

**Prerequisites**: plan.md (required), spec.md (required for user stories), research.md, data-model.md, contracts/card-default-collapse-contract.md, quickstart.md

**Tests**: 包含 JVM 单元测试任务（宪法 II 测试优先）；不新增/运行仪器化测试，界面默认状态、展开/收起交互、会话切换/历史恢复、主题字号与流式通过 `quickstart.md` 在模拟器人工验收。

**Organization**: 任务按用户故事分组；实现任务显式引用 `data-model.md` 与 `contracts/card-default-collapse-contract.md` 的字段/规则。

## Format: `[ID] [P?] [Story] Description with file path`

- **[P]**: 可并行（不同文件，无未完成依赖）
- **[Story]**: 所属用户故事（US1–US3）
- 所有任务包含精确文件路径

## Path Conventions

- 主源码：`app/src/main/kotlin/com/specktest/chat/`
- JVM 测试：`app/src/test/kotlin/com/specktest/chat/`
- 特性文档：`specs/015-default-collapsed-cards/`

---

## Phase 1: Setup (Shared Infrastructure)

- [X] T001 确认基线：检查 `gradle/libs.versions.toml`、`app/build.gradle.kts`、`app/schemas/` 无变更计划；运行 `./gradlew :app:testDebugUnitTest` 确认 feature 014 及既有全量 JVM 测试通过并记录基线。

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: 默认收起/切换/内容更新保持的纯策略与 JVM 测试，供两张卡片共用。

- [X] T002 [P] 新建 `app/src/test/kotlin/com/specktest/chat/ui/chat/CardCollapsePolicyTest.kt` 失败测试：断言 `CardCollapsePolicy.DEFAULT_EXPANDED == false`、`CardCollapsePolicy.toggled(false) == true`、`CardCollapsePolicy.toggled(true) == false`、`CardCollapsePolicy.afterContentUpdate(false) == false`、`CardCollapsePolicy.afterContentUpdate(true) == true`（对应 `data-model.md` §1 `CardCollapsePolicy.DEFAULT_EXPANDED`/`CardCollapsePolicy.toggled`/`CardCollapsePolicy.afterContentUpdate` 与契约 §1）。
- [X] T003 新建 `app/src/main/kotlin/com/specktest/chat/ui/chat/CardCollapsePolicy.kt`，按 `data-model.md` §1 实现 `CardCollapsePolicy.DEFAULT_EXPANDED`（`false`）、`CardCollapsePolicy.toggled`、`CardCollapsePolicy.afterContentUpdate` 并使 T002 通过（契约 §1）。

**Checkpoint**: 默认收起策略可复用且经 JVM 测试锁定。

---

## Phase 3: User Story 1 - 任务计划卡片默认收起为单行摘要 (Priority: P1) 🎯 MVP

**Goal**: 所有计划状态默认收起为单行摘要；移除活跃默认展开/状态自动展开；点击摘要展开步骤，状态更新保持当前状态。

**Independent Test**: 分别查看执行中、已完成、失败、已取消、重规划的任务计划，确认初始仅单行摘要；点击展开/收起；状态更新不自动展开或收起（quickstart 3.1）。

### Implementation for User Story 1

- [X] T004 [US1] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/TaskPlanCard.kt` 状态逻辑：移除 `defaultPlanExpanded`、`LaunchedEffect(plan.status)` 与 `userToggled`；`planExpanded` 通过 `rememberSaveable(messageId, plan.planId)` 初始化 `CardCollapsePolicy.DEFAULT_EXPANDED`；点击摘要行使用 `CardCollapsePolicy.toggled` 切换；计划/步骤更新不修改 `planExpanded`（等价 `CardCollapsePolicy.afterContentUpdate` 保持当前状态）；所有 `TaskPlanStatus` 默认收起（对应 `data-model.md` §1 `CardCollapsePolicy.DEFAULT_EXPANDED`/`toggled`/`afterContentUpdate`，§2 `planExpanded` 初始/更新规则，§4 生命周期表；契约 §2.1）。
- [X] T005 [US1] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/TaskPlanCard.kt` 渲染可见性：收起态仅显示单行摘要（`PlanStatusGlyph`、标题“任务计划”、`planSummary` 的 `PlanSummaryUi.metaText`/`successCount`/`totalCount`/`isActive`/`isFailure`、`task_plan_toggle_{messageId}` 箭头），隐藏 `TaskPlanUiModel.goal` 与 `TaskPlanUiModel.steps`（`TaskStepUiModel.taskKey`/`title`/`displayToolName`/`status`/`dependsOn`/`resultSummary`/`errorMessage`/`parallelizable`）；展开态保留 feature 014 的目标/步骤/状态详情、`task_plan_card_{messageId}`/`task_plan_summary_{messageId}`/`task_step_{taskKey}`/`task_step_status_{taskKey}`、48dp 触控与可访问性语义（对应 `data-model.md` §2 收起态/展开态字段规则与 §4；契约 §2.2/§2.3）。

**Checkpoint**: US1 可独立验收——所有计划状态默认单行摘要，点击展开/收起，状态更新保持当前状态（quickstart 3.1）。

---

## Phase 4: User Story 2 - 工具结果卡片默认收起为紧凑头部 (Priority: P1)

**Goal**: 所有工具/结果状态默认收起为紧凑头部；参数/结果/错误/截断/来源与查看全部入口默认隐藏；点击头部展开详情，状态更新保持当前状态。

**Independent Test**: 对成功、运行中、失败、已取消工具卡分别查看消息，确认初始仅头部；点击头部展开参数/结果/来源并再次收起；状态更新保持当前状态且多卡独立（quickstart 3.2）。

### Implementation for User Story 2

- [X] T006 [US2] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/ToolInvocationCard.kt` 状态逻辑：`toolExpanded` 通过 `rememberSaveable(invocation.id)` 初始化 `CardCollapsePolicy.DEFAULT_EXPANDED`；头部点击使用 `CardCollapsePolicy.toggled`；`showAllSources` 保持默认 `false`；`ToolInvocationUiModel.status`/`resultSummary`/`errorMessage`/`truncated`/`sources` 更新时保持 `toolExpanded` 不变（等价 `CardCollapsePolicy.afterContentUpdate`），已展开卡片持续刷新内容；所有 `ToolInvocationStatus` 默认收起（对应 `data-model.md` §1 `CardCollapsePolicy.DEFAULT_EXPANDED`/`toggled`/`afterContentUpdate`，§3 `toolExpanded`/`showAllSources` 初始/更新规则，§4 生命周期表；契约 §3.1）。
- [X] T007 [US2] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/ToolInvocationCard.kt` 渲染可见性：收起态仅显示头部（按 `ToolInvocationUiModel.toolName` 的图标、`displayName`、按 `status` 的 `ToolStatusBadge` 与 `tool_status_{id}`、展开箭头），隐藏 `argumentsSummary`（`tool_argument_summary_{id}`）、`resultPresentation`（`ToolResultPresentation.Failure.message`/`SuccessSummary.text`/`sourceCount`/`showSourceCount`，`tool_result_summary_{id}`）、`truncated`（`tool_truncated_{id}`）、`sources`（`SearchSource.title`/`url`/`snippet`、`visibleSources`/`SourceUiModel.index`/`title`/`url`/`domain`、`tool_source_{id}_{index}`/`tool_source_domain_{id}_{index}`）与 `tool_show_all_sources_{id}`；展开态完整保留 feature 014 参数/结果/错误/截断/前 3 条来源/查看全部/来源点击（不触头部，`LocalUriHandler.openUri` + `runCatching`）、`tool_card_{id}`/`tool_card_header_{id}`、48dp 触控与可访问性语义（对应 `data-model.md` §3 `toolExpanded`/`showAllSources`/来源点击与收起/展开可见字段规则；契约 §3.2/§3.3）。

**Checkpoint**: US2 可独立验收——所有工具状态默认仅头部，点击展开/收起，状态更新保持当前状态（quickstart 3.2）。

---

## Phase 5: User Story 3 - 收起交互一致、独立且不影响最终回答与既有兼容性 (Priority: P2)

**Goal**: 多卡片状态相互独立；会话切换/历史重开/重启恢复默认收起；最终回答与流式/主题/字号/旧历史/普通消息不受影响。

**Independent Test**: 多卡片依次展开/收起；展开后切换会话再切回/重开历史；检查最终回答、流式逐字/自动跟随、主题与 200% 字号（quickstart 3.3–3.5）。

### Implementation for User Story 3

- [X] T008 [US3] 核对并修正 `app/src/main/kotlin/com/specktest/chat/ui/chat/TaskPlanCard.kt` 与 `ToolInvocationCard.kt` 的状态隔离/生命周期/兼容细节：确认 `planExpanded` 按 `messageId`/`planId`、`toolExpanded`/`showAllSources` 按 `invocation.id` 独立初始化且不写入 `ChatUiState`/Room/DataStore；`planId` 变化与重新进入会话恢复默认 `false`；来源点击不切换卡片；保留 `MessageUiModel`/`TaskPlanUiModel`/`TaskStepUiModel`/`ToolInvocationUiModel`/`SearchSource` 既有数据与映射、testTag、48dp 触控、可访问性语义、主题 token/无硬编码颜色；不修改 `MessageItems.kt`/`ChatScreen.kt` 最终回答、流式/逐字/Markdown/自动跟随与 `StatusRow`（对应 `data-model.md` §2 `planExpanded`、§3 `toolExpanded`/`showAllSources`/来源点击、§4 生命周期表与字段不变说明；契约 §4；规格 FR-009~016）。

**Checkpoint**: US3 可独立验收——多卡片独立、会话/历史恢复默认收起、最终回答与既有行为无回归（quickstart 3.3–3.5）。

---

## Phase 6: Polish & Cross-Cutting Concerns

- [X] T009 [P] 运行完整验证：`./gradlew :app:testDebugUnitTest`、`./gradlew :app:assembleDebug`、`./gradlew :app:compileDebugAndroidTestKotlin`；确认 `CardCollapsePolicyTest` 与全量既有 JVM 测试通过、无新增警告/错误、无新增依赖、无 Room schema 变化、UI 源码无硬编码颜色（除既有 `BrandPalette.kt`/`MarkdownPalette.kt`/`ChatIcons.kt`）。
- [ ] T010 按 `specs/015-default-collapsed-cards/quickstart.md` §3.1–3.5 在模拟器完成人工验收：各状态默认收起、展开/收起交互、状态更新保持、多卡片独立、会话切换/历史重开默认收起、普通消息/旧历史/主题/200% 字号/流式自动跟随；记录并修复偏离直到通过。

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: 无依赖。
- **Foundational (Phase 2)**: 依赖 Setup；T002 测试先于 T003。
- **US1 (Phase 3)**: 依赖 Foundational（T003）；T004 先于 T005（同文件串行）。
- **US2 (Phase 4)**: 依赖 Foundational（T003）；T006 先于 T007（同文件串行）；可与 US1 并行准备（不同文件）。
- **US3 (Phase 5)**: 依赖 US1/US2（T005/T007）完成；T008 核对两个卡片文件（同文件依赖 T005/T007）。
- **Polish (Phase 6)**: 依赖全部用户故事；T009 先于 T010。

### User Story Dependencies

- **US1 (P1)**: Foundational 后开始；任务计划默认收起 MVP。
- **US2 (P1)**: Foundational 后开始；与 US1 文件不同可并行；工具结果卡默认收起 MVP 的另一半。
- **US3 (P2)**: 依赖 US1/US2 完成，进行状态隔离/生命周期/兼容收尾与整体验收。

### Within Each User Story

- 测试先于实现并观察失败：T002→T003；
- 同一文件任务串行：`TaskPlanCard.kt` T004→T005→T008；`ToolInvocationCard.kt` T006→T007→T008；
- 不修改 `ToolCardPresentation.kt`、`MessageItems.kt`、`ChatScreen.kt`、`ChatViewModel.kt`、主题/数据/领域文件（除非审计发现与本特性直接冲突，需同步更新文档）。

### Parallel Opportunities

- Phase 1 与 T002 可独立准备；T002 完成后 T003。
- Phase 3（T004/T005）与 Phase 4（T006/T007）修改不同文件，可在 T003 后并行推进。
- Phase 6 的 T009 与文档/审计可并行；T010 人工验收最后执行。

---

## Parallel Example: Foundational

```bash
Task: "T002 新建 CardCollapsePolicyTest.kt"
Task: "T003 新建 CardCollapsePolicy.kt"
```

## Parallel Example: US1 + US2

```bash
Task: "T004/T005 修改 TaskPlanCard.kt 默认收起与可见性"
Task: "T006/T007 修改 ToolInvocationCard.kt 默认收起与可见性"
```

## Parallel Example: Polish

```bash
Task: "T009 全量 JVM 测试/assemble/androidTest 编译检查"
Task: "T010 模拟器按 quickstart 3.1-3.5 人工验收"
```

---

## Implementation Strategy

### MVP First (US1 + US2)

1. 完成 Phase 1 Setup 与 Phase 2 Foundational（CardCollapsePolicy 测试与实现）；
2. 完成 US1（T004–T005）任务计划默认收起与 US2（T006–T007）工具结果卡默认收起；
3. **STOP and VALIDATE**：JVM 测试通过；模拟器确认所有卡片默认仅摘要/头部、点击可展开收起、状态更新不自动展开（quickstart 3.1/3.2）。

### Incremental Delivery

1. Foundational → 策略与测试；
2. US1 → 任务计划默认收起 → 验收；
3. US2 → 工具结果卡默认收起 → 验收；
4. US3 → 状态隔离/生命周期/兼容核对 → 验收；
5. Polish → 全量验证 + 模拟器人工验收。

### Notes

- `[P]` 任务为不同文件且无未完成依赖；同一文件任务必须串行。
- 不改数据库/领域/仓库/网络/依赖；展开状态不持久化；不新增仪器化测试。
- 每个检查点可独立验收；提交时同步包含 `spec.md`/`plan.md`/`tasks.md` 与代码（宪法附加约束）。
