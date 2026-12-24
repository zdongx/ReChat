# Contract: 任务步骤合并工具信息与任务编号契约

**Feature**: `specs/016-task-step-tool-merge/spec.md` | **Date**: 2026-12-23

本契约定义任务步骤合并纯逻辑、渲染分支、来源按需展开交互、testTag、无障碍与验证映射。视觉样式、主题 tokens、来源格式、工具卡（无任务计划路径）与默认收起沿用 feature 014/015 契约。

## 1. 纯逻辑契约

文件：`app/src/main/kotlin/com/specktest/chat/ui/chat/TaskStepToolPresentation.kt`

```kotlin
data class TaskStepToolUiModel(
    val step: TaskStepUiModel,
    val taskNumber: Int,
    val taskLabel: String,
    val dependencyLabels: List<String>,
    val toolDisplayName: String,
    val resultText: String,
    val isFailure: Boolean,
    val truncated: Boolean,
    val sources: List<SearchSource>,
    val showSourcesAction: Boolean,
    val parallelizable: Boolean,
) {
    val sourceCount: Int get() = sources.size
}

fun taskLabel(index: Int): String = "任务${index + 1}"

fun buildTaskStepToolUiModels(
    plan: TaskPlanUiModel,
    invocations: List<ToolInvocationUiModel>,
): List<TaskStepToolUiModel>
```

### 1.1 编号与依赖

- 步骤按 `stepOrder` 稳定排序后从 1 编号；`taskLabel` 格式严格为 `任务1`、`任务2`…；
- `dependencyLabels` 按 `dependsOn` 去重保序映射为 `"依赖 任务X"`；引用不存在的 key 安全省略；
- 重规划/步骤变化后使用最新 `plan.steps` 重新计算，不保存旧编号。

### 1.2 工具合并与回退

- 关联：只按 `step.toolInvocationId == invocation.id` 匹配；无匹配不回退按名称猜测；
- 展示名：关联 `displayName` 非空 > `step.displayToolName` 非空 > `step.toolName`；
- 成功结果：关联存在且来源非空 → `找到 N 条结果`；否则关联/步骤 `resultSummary`；仍空 → `已完成`；
- 失败：步骤或关联 `errorMessage` 非空/工具失败 → `isFailure=true`，错误优先步骤 `errorMessage`，否则关联，否则 `任务失败`；不返回来源、`showSourcesAction=false`、`truncated=false`；
- CANCELLED/SKIPPED：结果/错误文案优先步骤 errorMessage，否则 `已取消`/`已跳过`；无来源入口；
- PENDING/RUNNING：无结果时 `resultText=""`；不显示来源入口；
- 截断：仅 SUCCESS 且关联 `truncated=true`；
- 来源：仅 SUCCESS、关联无错误且 `sources` 非空时返回，`showSourcesAction = sources.isNotEmpty()`；0 条无入口。

### 1.3 输入模型字段

- `TaskStepUiModel.toolInvocationId: Long? = null`（`app/src/main/kotlin/com/specktest/chat/ui/chat/ChatUiState.kt`），由 `ChatViewModel.TaskStep.toUiModel()` 映射领域 `TaskStep.toolInvocationId`；
- 复用 `ToolInvocationUiModel.id`/`displayName`/`status`/`resultSummary`/`sources`/`errorMessage`/`truncated`、`TaskStepUiModel.taskKey`/`title`/`displayToolName`/`toolName`/`status`/`dependsOn`/`resultSummary`/`errorMessage`/`parallelizable`/`stepOrder` 与 `SearchSource.title`/`url`/`snippet`。

## 2. 助手消息渲染分支契约

文件：`app/src/main/kotlin/com/specktest/chat/ui/chat/MessageItems.kt`

- `message.taskPlan != null`：
  - 渲染 `TaskPlanCard(messageId, plan, toolInvocations = message.toolInvocations, tokens)`；
  - **不渲染** `ToolInvocationCard` 列表（无论 `toolInvocations` 是否与步骤关联）；
  - 最终回答 `StreamingAssistantContent` 保持在其后；
- `message.taskPlan == null && message.toolInvocations.isNotEmpty()`：
  - 不渲染任务计划；
  - 保持现有 `ToolInvocationCard` 列表，默认收起/头部展开/来源规则与 testTag 不变；
- `message.taskPlan == null && message.toolInvocations.isEmpty()`：纯文本按既有展示；
- 不删除/不修改消息与工具持久化数据。

## 3. 任务计划/步骤 UI 契约

文件：`app/src/main/kotlin/com/specktest/chat/ui/chat/TaskPlanCard.kt`

### 3.1 保留的既有行为

- 任务计划根 `task_plan_card_{messageId}`、摘要行 `task_plan_summary_{messageId}`、箭头 `task_plan_toggle_{messageId}`；
- 所有状态默认收起（`CardCollapsePolicy.DEFAULT_EXPANDED=false`），点击摘要行切换；状态更新不自动展开/收起；
- 收起态仅显示摘要行（状态图标、“任务计划”、`PlanSummaryUi.metaText`、箭头），不显示步骤/编号/工具/结果/来源入口；
- 展开后步骤按 `plan.steps` 合并模型顺序展示。

### 3.2 步骤行展示与 testTag

每个 `TaskStepToolUiModel` 渲染一个步骤行：

- 根：`task_step_{taskKey}`；
- 头部：
  - 任务编号标签：`task_step_label_{taskKey}`，文案为 `taskLabel`（“任务N”），样式沿用设计稿小胶囊（`brandContainer`/`onBrandContainer`）；
  - 标题：`step.title.ifBlank { step.taskKey }`，最多 2 行省略；
  - 状态：`task_step_status_{taskKey}`，成功 `Check`+`successContent`+“成功”；运行中 spinner+`brand`+“执行中”；失败 `Close`+`errorContent`+“失败”；待执行/已取消/已跳过中性/对应文案；状态不可仅靠颜色；
- 元信息行：`toolDisplayName` + 各 `dependencyLabels`（如 `依赖 任务1`）+ `parallelizable` 时 `可并行`；
- 结果行（`resultText` 非空时）：
  - 展示 `结果：$resultText`（失败使用 `errorContent`）；`testTag("task_step_result_{taskKey}")`；
  - 成功且有 `showSourcesAction` 时，同一结果行右侧/下方提供 `task_step_sources_toggle_{taskKey}` 按钮：文案 `查看 ${sourceCount} 条来源` / `收起来源`，带方向箭头，最小高度 48dp、`Role.Button`、可访问性 `stateDescription`；
  - 失败/取消/跳过/无来源时不显示入口；
  - `truncated=true` 时显示“结果已截断”（`task_step_truncated_{taskKey}`，`statusContent`）。
- 来源列表（仅 `showSourcesAction && sourcesExpanded`）：
  - 使用 `visibleSources(sources, expanded = true)` 生成全部来源；每行：
    - `task_source_{taskKey}_{index}`（1-based），最小高度 48dp；
    - 序号块（`brandContainer`/`onBrandContainer`）、单行省略标题、下方域名 `task_source_domain_{taskKey}_{index}`；
    - URL 非空时点击 `LocalUriHandler.openUri` + `runCatching`，不触发步骤/计划展开收起；无 URL 不可点击；
- `sourcesExpanded` 默认 false，按 `rememberSaveable(messageId, planId, taskKey, stepOrder, toolName)` 本地保存；展开/收起不影响任务计划或其他步骤；
- 保留 `task_step_{taskKey}`/`task_step_status_{taskKey}`/`task_step_result_{taskKey}` 等既有或新增锚点，不出现独立 `tool_card_{id}`。

## 4. 无障碍、主题与兼容契约

- 所有颜色来自 `ChatVisualTokens`（复用 `successContent`/`successContainer`/`errorContent`/`brand`/`brandContainer`/`onBrandContainer`/`statusContent`/`outline`/`surface`/`pageBackground`/`linkColor` 等）；不新增/写死颜色；
- 来源入口/来源行/摘要行最小触控高度 ≥48dp；状态图标/文案/方向指示具备可读语义，不只靠颜色；
- 100%–200% 字号/窄屏：`任务N` 标签、标题、状态、依赖/结果、来源入口不重叠/裁切；长结果摘要与来源标题单行省略或按既有规则换行；
- 无任务计划消息工具卡保持 feature 014/015 全部行为（默认收起、头部展开、来源前 3 条/全部、来源点击）；旧历史缺失 `toolInvocationId` 回退步骤数据；失败/取消/跳过不展示来源；普通消息不变；
- 不改 `ToolCardPresentation` 既有函数签名/行为、`CardCollapsePolicy`、主题 tokens、`ChatScreen` 自动跟随、最终回答流式/逐字/Markdown/StatusRow/停止重试/日志。

## 5. 需求与验证映射

| 需求 | JVM 自动化 | 模拟器人工（quickstart） |
|---|---|---|
| FR-001~004、FR-012 编号/依赖/合并/重规划 | `TaskStepToolPresentationTest` | 3.1、3.3、3.4 |
| FR-005~008 状态/结果/来源展开/点击 | `TaskStepToolPresentationTest`（状态/来源入口） | 3.1、3.2、3.4 |
| FR-009~011、FR-013 数据合并/无计划工具卡/默认收起 | `ChatViewModelTest`、`CardCollapsePolicyTest`、既有 `ToolCardPresentationTest` | 3.3、3.4 |
| FR-014~016 最终回答/主题字号/兼容/流式 | `StreamingPublishTest`、`AutoFollowPolicyTest`、`TypewriterRevealTest`、全量回归 | 3.3、3.4、3.5 |
