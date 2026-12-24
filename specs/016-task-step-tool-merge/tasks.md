---
description: "Task list for merging tool info into task steps with task numbering"
---

# Tasks: 任务步骤合并工具信息与任务编号

**Input**: Design documents from `/specs/016-task-step-tool-merge/`

**Prerequisites**: plan.md (required), spec.md (required for user stories), research.md, data-model.md, contracts/task-step-tool-merge-contract.md, quickstart.md

**Tests**: 包含 JVM 单元测试任务（宪法 II 测试优先）；不新增/运行仪器化测试，界面合并展示、来源展开/点击、历史兼容、主题/字号与流式表现通过 `quickstart.md` 模拟器人工对照 `design/rechat-ui-mockup.html` 验收。

**Organization**: 任务按用户故事分组；实现任务显式引用 `data-model.md` 与 `contracts/task-step-tool-merge-contract.md` 的字段/规则。

## Format: `[ID] [P?] [Story] Description with file path`

- **[P]**: 可并行（不同文件，无未完成依赖）
- **[Story]**: 所属用户故事（US1–US3）
- 所有任务包含精确文件路径

## Path Conventions

- 主源码：`app/src/main/kotlin/com/specktest/chat/`
- JVM 测试：`app/src/test/kotlin/com/specktest/chat/`
- 特性文档：`specs/016-task-step-tool-merge/`

---

## Phase 1: Setup (Shared Infrastructure)

- [X] T001 确认基线：检查 `gradle/libs.versions.toml`、`app/build.gradle.kts`、`app/schemas/` 无变更计划；运行 `./gradlew :app:testDebugUnitTest` 确认 feature 014/015 及全量既有 JVM 测试通过并记录基线。

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: 任务步骤合并纯逻辑、`toolInvocationId` 展示映射及对应 JVM 测试，供全部用户故事复用。

- [X] T002 [P] 新建 `app/src/test/kotlin/com/specktest/chat/ui/chat/TaskStepToolPresentationTest.kt` 失败测试：覆盖 `taskLabel`（0-based → 任务1/任务2）、`buildTaskStepToolUiModels` 按 `stepOrder` 排序编号、依赖标签 `依赖 任务X` 去重与未知依赖省略、按 `toolInvocationId` 匹配关联工具、`toolDisplayName` 优先级、成功有来源→`找到 N 条结果`/`isFailure`/`truncated`/`sources`/`showSourcesAction`/`sourceCount`、成功无来源与无关联回退、失败/取消/跳过/待执行/运行中状态优先级与来源隐藏、来源 0/1/N 条入口规则；按 `data-model.md` §2.1 `TaskStepToolUiModel.step`/`taskNumber`/`taskLabel`/`dependencyLabels`/`toolDisplayName`/`resultText`/`isFailure`/`truncated`/`sources`/`showSourcesAction`/`parallelizable`/`sourceCount`、§2.2 `taskLabel`/`buildTaskStepToolUiModels` 与 §1 `SearchSource.title`/`url`/`snippet` 断言。
- [X] T003 [P] 更新 `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatViewModelTest.kt` 失败测试：在已有任务计划映射用例中断言 `TaskStepUiModel.toolInvocationId` 与领域 `TaskStep.toolInvocationId` 一致（含 null 与非空）；按 `data-model.md` §1.1 `TaskStepUiModel.toolInvocationId` 与契约 §1.3。
- [X] T004 新建 `app/src/main/kotlin/com/specktest/chat/ui/chat/TaskStepToolPresentation.kt`，实现 T002 并使测试通过：按 `data-model.md` §2.1~§2.2 实现 `TaskStepToolUiModel.step`/`taskNumber`/`taskLabel`/`dependencyLabels`/`toolDisplayName`/`resultText`/`isFailure`/`truncated`/`sources`/`showSourcesAction`/`parallelizable`/`sourceCount`、`taskLabel(index)`、`buildTaskStepToolUiModels(plan, invocations)`（契约 §1）。
- [X] T005 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatUiState.kt`（在 `TaskStepUiModel` 末尾新增 `toolInvocationId: Long? = null`）与 `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatViewModel.kt`（`TaskStep.toUiModel()` 映射 `toolInvocationId`），使 T003 通过；保持 `TaskStepUiModel.taskKey`/`title`/`toolName`/`displayToolName`/`status`/`dependsOn`/`resultSummary`/`errorMessage`/`parallelizable`/`stepOrder` 现有字段兼容（对应 `data-model.md` §1.1 `TaskStepUiModel.toolInvocationId` 与 §1 输入模型；契约 §1.3）。

**Checkpoint**: 合并纯逻辑与步骤工具关联字段就绪，可按故事实现 UI。

---

## Phase 3: User Story 1 - 任务步骤合并工具信息并移除重复工具卡 (Priority: P1) 🎯 MVP

**Goal**: 存在任务计划时不再渲染独立工具卡；展开任务计划后每个步骤显示“任务N”、标题、工具名、依赖、状态与结果摘要，最终回答保持可见；无任务计划消息保留紧凑工具卡。

**Independent Test**: 打开含 2 个任务步骤（当前时间+网页搜索）的完成态消息，确认任务1/任务2、步骤内工具/依赖/状态/结果、无独立工具卡、无来源入口重复；仅有工具调用的消息仍显示工具卡（quickstart 3.1/3.3）。

### Implementation for User Story 1

- [X] T006 [US1] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/MessageItems.kt`：在 `AssistantMessageCard` 中判断 `hasTaskPlan = message.taskPlan != null`；仅当 `!hasTaskPlan && message.toolInvocations.isNotEmpty()` 渲染 `ToolInvocationCard` 列表；存在任务计划时隐藏独立工具卡并将 `message.toolInvocations` 传入 `TaskPlanCard(toolInvocations = ...)`；保留纯文本/最终回答/StatusRow/`message_bubble_{messageId}` 与无计划工具卡原有行为（对应 `data-model.md` §1 `MessageUiModel.id`/`content`/`status`/`canRetry`/`errorMessage`/`toolInvocations`/`taskPlan`、§4 渲染规则表；契约 §2）。
- [X] T007 [US1] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/TaskPlanCard.kt`：新增 `toolInvocations: List<ToolInvocationUiModel> = emptyList()` 参数；使用 `buildTaskStepToolUiModels(plan, toolInvocations)` 渲染步骤；步骤头部显示 `TaskStepToolUiModel.taskLabel`（`task_step_label_{taskKey}`）、“任务N”胶囊、标题与状态；元信息行显示 `toolDisplayName` + `dependencyLabels` + `parallelizable` 的“可并行”；结果行显示 `结果：${resultText}`（`task_step_result_{taskKey}`）与成功有来源时的“查看 ${sourceCount} 条来源”入口占位（`task_step_sources_toggle_{taskKey}`，≥48dp）；失败/取消/跳过不显示来源入口，`truncated` 显示“结果已截断”；保留默认收起/摘要行/计划展开状态与 `task_plan_card_{messageId}`/`task_plan_summary_{messageId}`/`task_plan_toggle_{messageId}`/`task_step_{taskKey}`/`task_step_status_{taskKey}`；支持关联缺失回退（对应 `data-model.md` §2 `TaskStepToolUiModel.taskNumber`/`taskLabel`/`dependencyLabels`/`toolDisplayName`/`resultText`/`isFailure`/`truncated`/`parallelizable`/`sourceCount`，§1 `TaskPlanUiModel.planId`/`goal`/`status`/`replanCount`/`steps`、`TaskStepUiModel.*`、`ToolInvocationUiModel.id`/`displayName`/`status`/`resultSummary`/`sources`/`errorMessage`/`truncated`，§4；契约 §3）。

**Checkpoint**: US1 可独立验收——任务1/任务2 合并展示、无重复工具卡，无任务计划消息保持工具卡（quickstart 3.1/3.3）。

---

## Phase 4: User Story 2 - 任务步骤内按需查看工具结果与来源 (Priority: P1)

**Goal**: 网页搜索等任务步骤可在结果旁展开/收起全部来源，点击来源打开链接且不影响任务计划/其他步骤；失败/取消/跳过不显示来源入口。

**Independent Test**: 展开含网页搜索任务的计划，点击“查看 5 条来源”展开来源列表并点击来源，再次点击收起；其他步骤/计划状态不变；0/1/N 条来源入口符合规则（quickstart 3.2）。

### Implementation for User Story 2

- [X] T008 [US2] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/TaskPlanCard.kt`：为每个 `TaskStepRow` 增加本地 `sourcesExpanded`（`rememberSaveable(messageId, plan.planId, step.taskKey, step.stepOrder, step.toolName)`，默认 false）；实现 `task_step_sources_toggle_{taskKey}` 点击切换与“查看 N 条来源 / 收起来源”文案、方向指示、`Role.Button`、`stateDescription` 与 48dp 触控；仅 `showSourcesAction` 为 true 时显示，展开/收起不影响任务计划展开状态或其他步骤（对应 `data-model.md` §3 `sourcesExpanded` 与 §2 `TaskStepToolUiModel.sources`/`showSourcesAction`/`sourceCount`；契约 §3.2）。
- [X] T009 [US2] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/TaskPlanCard.kt`：在步骤内渲染来源列表——仅 `showSourcesAction && sourcesExpanded` 时使用 `visibleSources(sources, expanded = true)` 生成全部来源（`SourceUiModel.index`/`title`/`url`/`domain`）；每行显示序号、单行省略标题、下方域名（`task_source_{taskKey}_{index}`/`task_source_domain_{taskKey}_{index}`，≥48dp）；URL 非空时点击 `LocalUriHandler.openUri` + `runCatching` 且不切换步骤/计划展开；无 URL 不可点击；保留失败/取消/跳过不展示来源；来源展开不影响其他步骤（对应 `data-model.md` §3 `sourcesExpanded`/来源点击、§2 `TaskStepToolUiModel.sources`/`showSourcesAction`/`SourceUiModel.index`/`title`/`url`/`domain`、§1 `SearchSource.title`/`url`/`snippet`；契约 §3.2、§4）。

**Checkpoint**: US2 可独立验收——任务步骤内来源按需展开/收起/点击，无独立工具卡（quickstart 3.2）。

---

## Phase 5: User Story 3 - 编号、状态与历史/主题/流式兼容 (Priority: P2)

**Goal**: 重规划/历史/无计划消息/主题字号/流式下编号、依赖、状态、结果与来源入口一致且无回归。

**Independent Test**: 检查重规划后编号/依赖、失败/取消/跳过/截断状态、旧历史与无任务计划消息、主题/200% 字号、流式最终回答与停止/重试（quickstart 3.3–3.5）。

### Implementation for User Story 3

- [X] T010 [US3] 核对并修正 `app/src/main/kotlin/com/specktest/chat/ui/chat/TaskPlanCard.kt`、`MessageItems.kt` 的兼容细节：重规划/步骤替换后按最新 `plan.steps` 重算编号与依赖（旧编号不残留，被替换步骤的 sourcesExpanded 随组合/键重置）；失败/取消/跳过/截断状态优先且不展示来源；来源展开只影响当前步骤；无任务计划消息保持 `ToolInvocationCard` 默认收起/展开/来源交互；旧历史缺 `toolInvocationId` 回退步骤数据、有任务计划时未关联遗留工具不展示独立卡；200% 字号/窄屏下任务N/状态/依赖/结果/来源入口不重叠/裁切、触控 ≥48dp、状态不只靠颜色（对应 `data-model.md` §1 `TaskStepUiModel.toolInvocationId`、§2 状态/来源规则、§3 `sourcesExpanded`/任务计划默认收起、§4 渲染规则表；契约 §3/§4；规格 FR-009~016）。

**Checkpoint**: US3 可独立验收——重规划/历史/无计划/主题字号/流式兼容通过（quickstart 3.3–3.5）。

---

## Phase 6: Polish & Cross-Cutting Concerns

- [X] T011 [P] 运行完整验证：`./gradlew :app:testDebugUnitTest`、`./gradlew :app:assembleDebug`、`./gradlew :app:compileDebugAndroidTestKotlin`；确认 `TaskStepToolPresentationTest`、更新后的 `ChatViewModelTest` 与全量既有 JVM 测试通过、无新增警告/错误、无新增依赖、无 Room schema 变化、UI 源码无硬编码颜色（除既有 `BrandPalette.kt`/`MarkdownPalette.kt`/`ChatIcons.kt`）。
- [ ] T012 按 `specs/016-task-step-tool-merge/quickstart.md` §3.1–3.5 在模拟器对照 `design/rechat-ui-mockup.html` 完成人工验收：任务1/任务2 合并展示、无重复工具卡、来源按需展开/点击、失败/取消/重规划、无计划工具卡回退、旧历史/普通消息、主题/200% 字号、默认收起与流式最终回答；记录并修复偏离直到通过。

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: 无依赖。
- **Foundational (Phase 2)**: 依赖 Setup；T002 测试先于 T004；T003 测试先于 T005；T004/T005 可并行（不同文件）。
- **US1 (Phase 3)**: 依赖 Foundational（T004/T005）；T006 与 T007 共同完成合并展示（不同文件，可并行准备但需一起验证；T007 依赖 T004）。
- **US2 (Phase 4)**: 依赖 US1（T007）；T008 先于 T009（同文件串行）。
- **US3 (Phase 5)**: 依赖 US1/US2（T006~T009）；T010 收尾兼容与适配。
- **Polish (Phase 6)**: 依赖全部用户故事；T011 与 T010 可衔接，T012 最后执行。

### User Story Dependencies

- **US1 (P1)**: Foundational 后开始，是任务合并展示 MVP；US2 依赖其步骤渲染。
- **US2 (P1)**: 依赖 US1 的 `TaskStepRow`/`TaskPlanCard` 结构，实现来源按需展开。
- **US3 (P2)**: 依赖 US1/US2，完成重规划/旧历史/无计划/主题字号/流式兼容核对。

### Within Each User Story

- 测试先于实现并观察失败：T002→T004；T003→T005；
- 同一文件任务串行：
  - `TaskStepToolPresentationTest.kt`/`TaskStepToolPresentation.kt`：T002→T004；
  - `ChatViewModelTest.kt`/`ChatUiState.kt`/`ChatViewModel.kt`：T003→T005；
  - `MessageItems.kt`：T006→T010；
  - `TaskPlanCard.kt`：T007→T008→T009→T010。

### Parallel Opportunities

- Phase 2：T002 与 T003 可并行；T004 与 T005 可并行（分别依赖各自测试）。
- Phase 3：T006（`MessageItems.kt`）与 T007（`TaskPlanCard.kt`）不同文件可并行，完成后一起验证编译/展示。
- Phase 4：T008 与 T009 同文件串行。
- Phase 5：T010 在 T006/T009 后串行核对。
- Phase 6：T011 自动验证与文档审计可并行；T012 人工验收最后执行。

---

## Parallel Example: Foundational

```bash
Task: "T002 新建 TaskStepToolPresentationTest.kt"
Task: "T003 更新 ChatViewModelTest.kt 的 toolInvocationId 断言"
```

## Parallel Example: US1

```bash
Task: "T006 修改 MessageItems.kt 隐藏有任务计划时的工具卡"
Task: "T007 修改 TaskPlanCard.kt 渲染任务N与合并工具步骤"
```

## Parallel Example: Polish

```bash
Task: "T011 全量 JVM 测试/assemble/androidTest 编译检查"
Task: "T012 模拟器按 quickstart 3.1-3.5 人工验收"
```

---

## Implementation Strategy

### MVP First (US1 + US2)

1. 完成 Phase 1 Setup 与 Phase 2 Foundational（合并纯逻辑、toolInvocationId 映射与测试）；
2. 完成 US1（T006–T007）：任务步骤合并展示、移除重复工具卡、任务N编号与依赖；
3. 完成 US2（T008–T009）：任务步骤内来源按需展开/收起/点击；
4. **STOP and VALIDATE**：JVM 测试通过；模拟器确认任务1/任务2、步骤内工具/依赖/状态/结果、无重复工具卡、来源按需展开（quickstart 3.1/3.2）。

### Incremental Delivery

1. Foundational → 合并纯逻辑/字段映射；
2. US1 → 任务步骤合并与无重复工具卡 → 验收；
3. US2 → 来源步骤内按需展开 → 验收；
4. US3 → 重规划/历史/无计划/主题字号/流式兼容 → 验收；
5. Polish → 全量测试构建 + 模拟器人工验收。

### Notes

- `[P]` 任务为不同文件且无未完成依赖；同一文件任务必须串行。
- 所有实现遵守测试优先；纯逻辑/映射用 JVM 测试，视觉/手势/历史/流式用模拟器人工验收，不新增仪器化测试。
- 不修改 Room schema、领域模型既有字段、仓库/调度/工具执行/上下文/日志/主题 tokens/最终回答流式逻辑；来源展开状态不持久化。
- 对照本地设计稿 `design/rechat-ui-mockup.html`（ignored，不提交）；设计缺失时以 `spec.md`/`plan.md`/`contracts/task-step-tool-merge-contract.md` 为准。
- 每个检查点可独立验收；提交时同步包含 `spec.md`/`plan.md`/`tasks.md` 与代码（宪法附加约束）。
