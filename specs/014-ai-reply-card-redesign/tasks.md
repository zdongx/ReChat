---
description: "Task list for AI reply task/tool card visual redesign"
---

# Tasks: AI 回复任务与工具卡片视觉改版

**Input**: Design documents from `/specs/014-ai-reply-card-redesign/`

**Prerequisites**: plan.md (required), spec.md (required for user stories), research.md, data-model.md, contracts/ui-tool-card-contract.md, quickstart.md

**Tests**: 包含 JVM 单元测试任务（宪法 II 测试优先）；不新增/运行仪器化测试，真实布局、主题、动态字号、触控与流式表现通过 `quickstart.md` 在模拟器人工对照 `design/rechat-ui-mockup.html` 验收。

**Organization**: 任务按用户故事分组；实现任务显式引用 `data-model.md` 与 `contracts/ui-tool-card-contract.md` 的字段/规则。

## Format: `[ID] [P?] [Story] Description with file path`

- **[P]**: 可并行（不同文件，无未完成依赖）
- **[Story]**: 所属用户故事（US1–US4）
- 所有任务包含精确文件路径

## Path Conventions

- 主源码：`app/src/main/kotlin/com/specktest/chat/`
- JVM 测试：`app/src/test/kotlin/com/specktest/chat/`
- 特性文档：`specs/014-ai-reply-card-redesign/`
- 本地设计稿：`design/rechat-ui-mockup.html`（ignored，不提交）

---

## Phase 1: Setup (Shared Infrastructure)

- [X] T001 确认无依赖/数据库/协议变更并记录基线：检查 `gradle/libs.versions.toml`、`app/build.gradle.kts`、`app/schemas/` 无变更计划；运行 `./gradlew :app:testDebugUnitTest` 确认既有全量 JVM 测试通过并记录基线。

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: 展示纯逻辑、成功状态 token/图标与 ViewModel 参数摘要映射，供全部用户故事复用。

- [X] T002 [P] 新建 `app/src/test/kotlin/com/specktest/chat/ui/chat/ToolCardPresentationTest.kt` 失败测试：覆盖 `toolArgumentSummary`（`web_search`、`calculator`、`current_time`、其他工具、空/非法 JSON）、`sourceDomain`、`sourceDisplayTitle`、`visibleSources`（默认 3 条/展开全部/空列表/连续编号）、`planSummary`（计划状态、成功计数、重规划次数、空步骤）、`resultPresentation`（失败、有来源、无来源、截断组合）；按 `data-model.md` §2.1 `toolArgumentSummary`、§2.2 `SourceUiModel.index`/`SourceUiModel.title`/`SourceUiModel.url`/`SourceUiModel.domain`/`sourceDomain`/`sourceDisplayTitle`/`visibleSources`/`DEFAULT_VISIBLE_SOURCE_COUNT`、§2.3 `ToolResultPresentation.Failure.message`/`SuccessSummary.text`/`SuccessSummary.sourceCount`/`SuccessSummary.showSourceCount`、§2.4 `PlanSummaryUi.successCount`/`totalCount`/`metaText`/`isActive`/`isFailure` 与 §1 `SearchSource.title`/`url`/`snippet` 断言。
- [X] T003 [P] 扩展 `app/src/test/kotlin/com/specktest/chat/ui/theme/ThemeTokensTest.kt` 失败测试：断言 `data-model.md` §4 `successContent`/`successContainer` 在浅色/深色主题的对比度 ≥ 4.5:1，并保持“UI 源码无硬编码颜色”审计通过。
- [X] T004 新建 `app/src/main/kotlin/com/specktest/chat/ui/chat/ToolCardPresentation.kt`，实现 T002 并使测试通过：按 `data-model.md` §2.1 ~ §2.4 实现 `toolArgumentSummary`、`sourceDomain`、`sourceDisplayTitle`、`visibleSources`、`planSummary`、`resultPresentation` 及 `SourceUiModel.index`/`title`/`url`/`domain`、`PlanSummaryUi.successCount`/`totalCount`/`metaText`/`isActive`/`isFailure`、`ToolResultPresentation.Failure.message`/`SuccessSummary.text`/`sourceCount`/`showSourceCount`、`DEFAULT_VISIBLE_SOURCE_COUNT=3`（契约 §2）。
- [X] T005 修改 `app/src/main/kotlin/com/specktest/chat/ui/theme/BrandPalette.kt`、`ChatVisualTokens.kt`、`app/src/main/kotlin/com/specktest/chat/ui/components/ChatIcons.kt`：按 `data-model.md` §4 新增浅/深主题 `successContent`/`successContainer`（浅 `#177A4C`/`#E9F8F0`，深 `#7AD6A7`/`#153326`）并透传到 `ChatVisualTokens`；新增手绘 `Check`、`ChevronDown`、`Calculator`、`Clock` 图标（复用现有 `ImageVector.Builder` 风格，无新依赖）；使 T003 通过。
- [X] T006 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatViewModel.kt` 与 `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatViewModelTest.kt`：`ToolInvocation.toUiModel()` 的 `argumentsSummary` 改为调用 T004 的 `toolArgumentSummary(toolName, argumentsJson)`（`data-model.md` §1 `ToolInvocationUiModel.argumentsSummary` 与 §2.1）；保持 `ToolInvocationUiModel.id`/`callId`/`toolName`/`displayName`/`status`/`resultSummary`/`sources`/`errorMessage`/`truncated`/`stepIndex`/`callOrder` 现有映射不变；更新映射测试断言（如网页搜索摘要显示“搜索：…”而非 JSON，且非法/无参数安全为空）。

**Checkpoint**: 展示纯逻辑、token/图标与 ViewModel 摘要映射就绪，可按故事实现 UI。

---

## Phase 3: User Story 1 - 完成态 AI 回复按新设计呈现 (Priority: P1) 🎯 MVP

**Goal**: 完成态 AI 回复按设计稿呈现：任务计划单行摘要、紧凑工具卡（头部/参数摘要/结果/前 3 来源/查看全部视觉入口）、最终回答紧随其后，无原始 JSON/重复标题。

**Independent Test**: 打开含 1 个任务计划、1 次 5 条来源网页搜索与最终回答的完成态消息，对照设计稿检查摘要行、工具卡头部、查询摘要、结果数量、前 3 条来源+域名、查看全部入口与最终回答可见性（quickstart 3.1）。

### Implementation for User Story 1

- [X] T007 [P] [US1] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/ToolInvocationCard.kt`：实现完成态紧凑工具卡——头部（工具图标容器 + `ToolInvocationUiModel.displayName` + 状态徽章 + 展开箭头）、参数摘要行（`ToolInvocationUiModel.argumentsSummary`，空则隐藏）、结果行（`resultPresentation` 的 `SuccessSummary.text`/`sourceCount`/`showSourceCount`）、来源列表（`visibleSources` → `SourceUiModel.index`/`title`/`url`/`domain` 默认 3 条，标题单行省略、域名副行、`tool_source_{id}_{index}` / `tool_source_domain_{id}_{index}`）、超过 3 条时“查看全部 N 条来源”入口；使用 `pageBackground`/`outline`/`aiBubbleContent`/`statusContent`/`successContent`/`successContainer`，不显示原始 JSON，保留 `tool_card_{id}`/`tool_status_{id}`（数据模型 §1 `ToolInvocationUiModel.*`、§2.2、§2.3、§4；契约 §1、§3.2）。
- [X] T008 [US1] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/TaskPlanCard.kt`：将根容器改为 AI 卡片内扁平摘要区（去除独立 bordered Surface）；完成态显示单行摘要（状态图标 + “任务计划” + `planSummary` 的 `PlanSummaryUi.metaText` + 箭头），保留 `task_plan_card_{messageId}` 与步骤详情渲染结构供后续状态/交互使用；按 `data-model.md` §1 `TaskPlanUiModel.planId`/`goal`/`status`/`replanCount`/`steps`、`TaskStepUiModel.taskKey`/`title`/`toolName`/`displayToolName`/`status`/`dependsOn`/`resultSummary`/`errorMessage`/`parallelizable`/`stepOrder`、§2.4 `PlanSummaryUi.metaText`/`isActive`/`isFailure` 与 §3 终态默认折叠规则。
- [X] T009 [US1] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/MessageItems.kt`：按“任务计划区（可选）→ 工具卡列表 → 最终回答”组织 `AssistantMessageCard` 内容与间距；任务计划不再嵌套独立卡片；最终回答紧接其下；纯文本消息保持现有样式且不渲染空任务/工具区；保留 `message_bubble_{messageId}`、`StreamingAssistantContent`、状态行与重试行为（数据模型 §1 `MessageUiModel.id`/`content`/`status`/`canRetry`/`errorMessage`/`toolInvocations`/`taskPlan`；契约 §1、§3.4）。

**Checkpoint**: US1 可独立验收——完成态消息按设计稿展示，原始 JSON 消失，最终回答优先可见（quickstart 3.1）。

---

## Phase 4: User Story 2 - 执行中、失败、取消与重规划状态清晰可读 (Priority: P1)

**Goal**: 活跃/失败/取消/跳过/重规划状态在任务计划与工具卡上清晰可辨，所有终态无永久运行指示，最终回答流式/逐字/自动跟随保持正常。

**Independent Test**: 依次触发多步执行、工具失败/重规划、用户停止和最终流式回答，检查计划摘要/步骤、工具状态徽章、错误、重规划次数、无 RUNNING 残留与回答跟随（quickstart 3.2）。

### Implementation for User Story 2

- [X] T010 [US2] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/TaskPlanCard.kt`：实现活跃/失败/取消/重规划展示——活跃计划（`PLANNING`/`EXECUTING`）默认展开且摘要带 spinner/进度，终态默认折叠；失败使用 `errorContent` 与错误摘要，步骤成功使用 `successContent`+对勾、运行中 spinner+`brand`、失败错误色、待执行/取消/跳过中性；显示 `replanCount` 重规划标记与 `goal`（展开时非空）；步骤行显示标题/工具/依赖/结果/错误，保留 `task_step_{taskKey}`、`task_step_status_{taskKey}`（数据模型 §2.4 `PlanSummaryUi.isActive`/`isFailure`/`metaText`、§3 `planExpanded` 默认规则、§4 `successContent`/`errorContent`；契约 §3.1）。
- [X] T011 [US2] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/ToolInvocationCard.kt`：完善 RUNNING/FAILED/CANCELLED 状态徽章（运行中 spinner+`brand`+“调用中”，成功成功色+对勾+“成功”，失败 `errorContent`+“失败”，取消中性+“已取消”）；失败优先展示 `ToolResultPresentation.Failure.message` 且不渲染来源；成功无来源展示 `SuccessSummary.text`，有来源显示 `找到 N 条结果`/`来源 N`；保留 `truncated` 截断提示；状态不只依赖颜色（数据模型 §1 `ToolInvocationUiModel.status`/`errorMessage`/`truncated`、§2.3 `ToolResultPresentation.Failure.message`/`SuccessSummary.text`/`sourceCount`/`showSourceCount`、§4；契约 §3.2、§4）。
- [X] T012 [US2] 检查并最小修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/MessageItems.kt` 与 `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt`：确保最终回答在任务/工具状态变化时继续使用现有流式/逐字/Markdown/自动跟随，`MessageVisualState`/`StatusRow`/停止/失败/重试语义保持不变；必要处调整卡片间距与列表底部间距，避免状态徽章/错误文本裁切或最后消息被遮挡（数据模型 §1 `MessageUiModel.status`/`content`/`canRetry`/`errorMessage`；契约 §1、§3.4；计划 R-6）。

**Checkpoint**: US2 可独立验收——执行/失败/取消/重规划状态与最终回答流式行为正常（quickstart 3.2）。

---

## Phase 5: User Story 3 - 任务、工具与来源的展开收起交互 (Priority: P2)

**Goal**: 任务计划摘要、每张工具卡、来源“查看全部”均可独立展开/收起，来源可点击打开且不误触卡片，触控 ≥48dp、无障碍语义完整。

**Independent Test**: 对含多步骤与 5 条来源的完成态消息，依次点击任务摘要、工具卡头部、查看全部来源与来源链接，验证显隐、状态独立、链接打开与触控（quickstart 3.3）。

### Implementation for User Story 3

- [X] T013 [US3] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/TaskPlanCard.kt`：实现摘要行交互——最小高度 48dp、点击切换展开/收起、`rememberSaveable` 保存 `planExpanded`/`userToggled`（按 messageId/planId）、未手动切换时按 `data-model.md` §3 `planExpanded` 默认策略随状态切换、箭头旋转与 contentDescription/展开语义；保留 `task_plan_card_{messageId}`，新增 `task_plan_summary_{messageId}`/`task_plan_toggle_{messageId}`（数据模型 §3 `planExpanded`/`userToggled`；契约 §3.1）。
- [X] T014 [US3] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/ToolInvocationCard.kt`：实现交互——头部点击切换 `toolExpanded`（默认 `true` 紧凑正文，每张卡独立）、`showAllSources` 默认 `false` 并支持“查看全部 N 条来源”/“收起来源”切换（≥48dp）、来源行 URL 有效时 `LocalUriHandler.openUri` + `runCatching` 且不触发卡片头部点击（`sourceLinkOpen` 行为）、来源行最小高度 48dp 与可访问描述；保留 `tool_card_{id}`/`tool_status_{id}`/`tool_source_{id}_{index}`，新增 `tool_card_header_{id}`/`tool_argument_summary_{id}`/`tool_result_summary_{id}`/`tool_show_all_sources_{id}`（数据模型 §2.2 `visibleSources`/`SourceUiModel`/`DEFAULT_VISIBLE_SOURCE_COUNT`、§3 `toolExpanded`/`showAllSources`/`sourceLinkOpen`；契约 §3.2）。

**Checkpoint**: US3 可独立验收——所有展开/收起/来源/链接交互正常且相互独立（quickstart 3.3）。

---

## Phase 6: User Story 4 - 主题、字号、长文本与页面布局适配 (Priority: P2)

**Goal**: 浅/深主题、100%–200% 字号、长文本与窄屏下任务/工具卡片无重叠裁切；底部上下文胶囊单行紧凑、工具开关选中态带对勾且不遮挡消息。

**Independent Test**: 在浅/深主题与 100%/150%/200% 字号下打开含长标题、长查询、长来源、失败原因、重规划与底部栏的会话，检查重叠/截断/遮挡与对比度（quickstart 3.5）。

### Implementation for User Story 4

- [X] T015 [P] [US4] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/ContextStatusBar.kt`：`context_status_text` 文案单行显示并安全省略，保持 `context_status_bar`/`context_compact_button`、文案与禁用语义不变；检查小屏/大字不换行撑高遮挡列表（数据模型 §4 现有 `statusContent`/`brandContainer`/`onBrandContainer`；契约 §3.3）。
- [X] T016 [P] [US4] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/ToolToggleBar.kt`：选中 `ToolToggleChip` 添加 `ChatIcons.Check` 图标（颜色 `onBrandContainer`）与间距，确保选中态非仅颜色区分；保持 `tools_toggle`/`web_search_toggle`、最小 48dp 触控与开关行为（数据模型 §4 `brandContainer`/`onBrandContainer`/`surface`/`outline`/`statusContent`；契约 §3.3）。
- [X] T017 [US4] 调整 `app/src/main/kotlin/com/specktest/chat/ui/chat/TaskPlanCard.kt`、`ToolInvocationCard.kt`、`MessageItems.kt`、`ChatScreen.kt`：为长任务标题/查询词/来源标题/域名/错误文案设置单行省略或可读换行，避免 200% 字号下徽章/箭头/状态重叠裁切；检查卡片间距与列表底部 `contentPadding`，确保展开/收起后最后内容不被底部栏或列表边缘遮挡；不得引入硬编码颜色（数据模型 §4 `successContent`/`successContainer` 与现有 tokens；契约 §4；规格 FR-017~019）。

**Checkpoint**: US4 可独立验收——主题/字号/长文本/底部栏适配通过（quickstart 3.5）。

---

## Phase 7: Polish & Cross-Cutting Concerns

- [X] T018 [P] 运行完整验证：`./gradlew :app:testDebugUnitTest`、`./gradlew :app:assembleDebug`、`./gradlew :app:compileDebugAndroidTestKotlin`，修复回归/警告；确认无新增依赖、无 Room schema 变化、无敏感日志新增。
- [X] T019 [P] 范围与契约审计：检查 `app/src/main/kotlin/com/specktest/chat/ui/` 无硬编码颜色（除既有 `BrandPalette.kt`/`MarkdownPalette.kt`）；核对 `contracts/ui-tool-card-contract.md` 的纯函数、testTag、状态文案、48dp 触控与现有行为保留；清理未用导入/临时辅助，必要时同步更新 `specs/014-ai-reply-card-redesign/` 文档（宪法 I、III、IV）。
- [ ] T020 按 `specs/014-ai-reply-card-redesign/quickstart.md` §3.1–3.5 在模拟器对照 `design/rechat-ui-mockup.html` 完成人工验收：完成态、执行/失败/取消/重规划、展开收起/来源链接、旧历史与纯文本兼容、浅/深主题与 100%–200% 字号、底部胶囊/开关与流式自动跟随；记录并修复偏离直到通过。

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: 无依赖。
- **Foundational (Phase 2)**: 依赖 Setup；T002 测试先于 T004；T003 测试先于 T005；T004 先于 T006。
- **US1 (Phase 3)**: 依赖 Foundational（T004/T005/T006）；T007 工具卡、T008 任务卡、T009 消息组合可并行准备，但 T009 完成后统一验收。
- **US2 (Phase 4)**: 依赖 US1（同文件状态扩展）；T010 Edit `TaskPlanCard.kt` 应在 T008 之后；T011 Edit `ToolInvocationCard.kt` 应在 T007 之后；T012 在 T009/T010/T011 后。
- **US3 (Phase 5)**: 依赖 US1/US2（同文件交互扩展）；T013 在 T010 后；T014 在 T011 后。
- **US4 (Phase 6)**: 依赖 Foundational + US1~US3；T015/T016 可并行；T017 在 T010/T011/T013/T014 后调整全局适配。
- **Polish (Phase 7)**: 依赖全部用户故事；T018/T019 可并行，T020 最后执行。

### User Story Dependencies

- **US1 (P1)**: Foundational 后开始；完成态展示 MVP，是 US2/US3/US4 的基础。
- **US2 (P1)**: 依赖 US1 的组件结构，补充状态/失败/取消/重规划视觉与流式验证。
- **US3 (P2)**: 依赖 US1/US2 的组件，增加展开/收起/来源交互。
- **US4 (P2)**: 依赖既有组件与 tokens，完成主题/字号/底部栏/布局适配。

### Within Each User Story

- 测试先于实现并观察失败；同一文件任务串行：
  - `ToolCardPresentationTest.kt`/`ToolCardPresentation.kt`：T002→T004；
  - `ThemeTokensTest.kt`/`BrandPalette.kt`/`ChatVisualTokens.kt`/`ChatIcons.kt`：T003→T005；
  - `ChatViewModel.kt`/`ChatViewModelTest.kt`：T004→T006；
  - `ToolInvocationCard.kt`：T007→T011→T014→T017；
  - `TaskPlanCard.kt`：T008→T010→T013→T017；
  - `MessageItems.kt`：T009→T012→T017；
  - `ChatScreen.kt`：T012→T017；
  - `ContextStatusBar.kt`/`ToolToggleBar.kt`：T015/T016 可并行，T017 统一检查。

### Parallel Opportunities

- Phase 2: T002 与 T003 可并行；T004 依赖 T002，T005 依赖 T003，T006 依赖 T004/T005。
- Phase 3: T007 与 T008 不同文件可并行；T009 依赖完成 T007/T008 的结构约定。
- Phase 4: T010 与 T011 不同文件可并行；T012 在两者后。
- Phase 5: T013 与 T014 不同文件可并行（均依赖对应 US1/US2 前置）。
- Phase 6: T015 与 T016 可并行；T017 最后统一适配。
- Phase 7: T018 与 T019 可并行；T020 最后执行。

---

## Parallel Example: Foundational

```bash
Task: "T002 新建 ToolCardPresentationTest.kt"
Task: "T003 扩展 ThemeTokensTest.kt 成功色/无硬编码色"
```

## Parallel Example: User Story 1

```bash
Task: "T007 改版 ToolInvocationCard.kt 完成态紧凑卡"
Task: "T008 改版 TaskPlanCard.kt 扁平完成摘要"
Task: "T009 调整 MessageItems.kt 层级与最终回答位置"
```

## Parallel Example: User Story 2

```bash
Task: "T010 TaskPlanCard.kt 活跃/失败/取消/重规划状态"
Task: "T011 ToolInvocationCard.kt 状态徽章/失败/截断"
Task: "T012 MessageItems.kt/ChatScreen.kt 流式与布局检查"
```

## Parallel Example: User Story 3

```bash
Task: "T013 TaskPlanCard.kt 摘要展开收起交互"
Task: "T014 ToolInvocationCard.kt 工具卡与来源展开交互"
```

## Parallel Example: User Story 4

```bash
Task: "T015 ContextStatusBar.kt 单行紧凑"
Task: "T016 ToolToggleBar.kt 选中对勾"
Task: "T017 全局长文本/字号/底部间距适配"
```

---

## Implementation Strategy

### MVP First (User Story 1 Only)

1. 完成 Phase 1 Setup 与 Phase 2 Foundational（纯展示逻辑、成功 token/图标、ViewModel 摘要映射）；
2. 完成 Phase 3 US1（T007–T009）：完成态任务摘要、紧凑工具卡、最终回答优先层级；
3. **STOP and VALIDATE**：JVM 测试通过；模拟器对照设计稿确认完成态、无原始 JSON、来源默认 3 条与最终回答可见（quickstart 3.1）。

### Incremental Delivery

1. Foundational → 纯逻辑/token/映射；
2. US1 → 完成态 AI 回复新样式 → 验收；
3. US2 → 执行/失败/取消/重规划状态与流式保持 → 验收；
4. US3 → 卡片与来源展开收起/点击交互 → 验收；
5. US4 → 主题、字号、底部栏与布局适配 → 验收；
6. Polish → 全量测试构建、契约审计、模拟器人工验收。

### Notes

- `[P]` 任务为不同文件且无未完成依赖；同一文件任务必须串行。
- 所有实现遵守测试优先；纯逻辑与 token 用 JVM 测试，视觉/手势/流式用模拟器人工验收，不新增仪器化测试。
- 不修改 Room schema、领域模型、仓库接口、网络协议或依赖；不改任务/工具执行与上下文/日志语义；卡片展开/收起不持久化。
- 对照本地设计稿 `design/rechat-ui-mockup.html`（ignored，不提交）；设计缺失时以 `spec.md`/`plan.md`/`contracts/ui-tool-card-contract.md` 为准。
- 每个检查点可独立验收；提交时同步包含 `spec.md`/`plan.md`/`tasks.md` 与代码（宪法附加约束）。
