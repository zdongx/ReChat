# Data Model: 任务步骤合并工具信息与任务编号

**Feature**: `specs/016-task-step-tool-merge/spec.md` | **Date**: 2026-12-23

本特性为展示层合并与交互调整：**不修改 Room schema、领域模型既有字段、仓库接口、网络协议或持久化数据**。复用已有 `TaskStep.toolInvocationId`、`TaskPlanUiModel`/`TaskStepUiModel`、`ToolInvocationUiModel`、`SearchSource` 数据，新增纯展示派生模型与步骤内来源展开临时状态。

## 1. 输入展示模型（保持兼容）

| 模型 | 字段 | 本特性使用 |
|---|---|---|
| `TaskPlanUiModel` | `planId`、`goal`、`status`、`replanCount`、`steps` | 任务步骤顺序、默认收起摘要、重规划统计 |
| `TaskStepUiModel` | `taskKey`、`title`、`toolName`、`displayToolName`、`status`、`dependsOn`、`resultSummary`、`errorMessage`、`parallelizable`、`stepOrder`、新增 `toolInvocationId` | 任务编号、标题、工具展示名、依赖、状态、结果/错误回退、并行标记、关联工具 |
| `ToolInvocationUiModel` | `id`、`callId`、`toolName`、`displayName`、`status`、`argumentsSummary`、`resultSummary`、`sources`、`errorMessage`、`truncated`、`stepIndex`、`callOrder` | 关联工具展示名、结果/错误、来源、截断状态 |
| `SearchSource` | `title`、`url`、`snippet` | 步骤内展开来源列表 |
| `MessageUiModel` | `id`、`role`、`content`、`status`、`canRetry`、`errorMessage`、`toolInvocations`、`taskPlan` | 决定是否渲染任务步骤合并/独立工具卡/最终回答 |

### 1.1 `TaskStepUiModel` 新增字段

| 字段 | 类型 | 约束/说明 |
|---|---|---|
| `TaskStepUiModel.toolInvocationId` | `Long?` | 放在字段列表末尾，默认 `null`；由 `TaskStep.toolInvocationId` 映射而来，兼容既有构造与测试；用于关联 `ToolInvocationUiModel.id` |

## 2. 任务步骤合并派生模型（新增纯逻辑）

文件：`app/src/main/kotlin/com/specktest/chat/ui/chat/TaskStepToolPresentation.kt`

### 2.1 模型字段

| 字段 | 类型 | 约束/说明 |
|---|---|---|
| `TaskStepToolUiModel.step` | `TaskStepUiModel` | 原步骤对象 |
| `TaskStepToolUiModel.taskNumber` | `Int` | 1-based 展示序号（按 `stepOrder` 排序） |
| `TaskStepToolUiModel.taskLabel` | `String` | 固定格式 `"任务$taskNumber"`（如“任务1”“任务2”） |
| `TaskStepToolUiModel.dependencyLabels` | `List<String>` | 依赖标签，如 `"依赖 任务1"`；去重；未知依赖 key 安全省略 |
| `TaskStepToolUiModel.toolDisplayName` | `String` | 关联 `ToolInvocationUiModel.displayName` 优先；否则 `TaskStepUiModel.displayToolName`；空时回退 `TaskStepUiModel.toolName` |
| `TaskStepToolUiModel.resultText` | `String` | 结果/错误/取消/跳过摘要；运行中/待执行无结果时可空 |
| `TaskStepToolUiModel.isFailure` | `Boolean` | 步骤或关联工具失败/错误非空 |
| `TaskStepToolUiModel.truncated` | `Boolean` | 仅成功步骤且关联工具 `truncated=true` |
| `TaskStepToolUiModel.sources` | `List<SearchSource>` | 仅成功且关联工具成功、无错误、来源非空时返回；否则空列表 |
| `TaskStepToolUiModel.showSourcesAction` | `Boolean` | 当且仅当 `sources.isNotEmpty()` 且允许展示来源（步骤成功、非失败/取消/跳过） |
| `TaskStepToolUiModel.parallelizable` | `Boolean` | 来自 `TaskStepUiModel.parallelizable` |
| `TaskStepToolUiModel.sourceCount` | `Int` | `sources.size`（便捷派生，与入口“查看 N 条来源”一致） |

### 2.2 纯函数

- `fun taskLabel(index: Int): String = "任务${index + 1}"`（`index` 为 0-based）
- `fun buildTaskStepToolUiModels(plan: TaskPlanUiModel, invocations: List<ToolInvocationUiModel>): List<TaskStepToolUiModel>`

**计算规则**：

1. 将 `plan.steps` 按 `stepOrder`（同序稳定）排序后 `mapIndexed`，生成 `taskNumber=index+1`、`taskLabel="任务${index+1}"`；建立 `taskKey -> taskLabel`。
2. 依赖标签：遍历步骤 `dependsOn`，仅当 key 存在于映射时输出 `"依赖 ${label}"`；去重保序；不存在/空 key 省略。
3. 关联工具：`step.toolInvocationId?.let { id -> invocations.firstOrNull { it.id == id } }`；不按工具名/顺序猜测匹配。
4. 状态与结果优先级：
   - `FAILED`（步骤失败或关联 `errorMessage` 非空/工具失败）：`isFailure=true`；`resultText` 取步骤 `errorMessage`，否则关联 `errorMessage`，否则 `"任务失败"`；`sources=emptyList()`、`showSourcesAction=false`、`truncated=false`。
   - `CANCELLED`：`isFailure=false`；`resultText` 优先步骤 `errorMessage`/`"已取消"`；不展示来源。
   - `SKIPPED`：`isFailure=false`；`resultText` 优先步骤 `errorMessage`/`"已跳过"`；不展示来源。
   - `PENDING`/`RUNNING`：无错误时 `resultText` 为空（不显示“已完成”）；若关联工具已有部分 `resultSummary` 可按现有结果摘要展示；不展示来源入口（除非步骤成功）。
   - `SUCCESS`：`isFailure=false`；若关联工具存在：
     - 关联工具 `errorMessage` 非空 → 按失败处理；
     - 关联 `sources` 非空 → `resultText = "找到 ${sources.size} 条结果"`，`sources` 保留，`showSourcesAction=true`；
     - 关联 `sources` 空 → `resultText = 关联 resultSummary.trim()`，空时 `"已完成"`；
     - 关联不存在 → 回退步骤 `resultSummary.trim()`，空时 `"已完成"`。
   - 截断：仅 `SUCCESS` 且关联 `truncated=true` 时 `truncated=true`。
5. 来源列表展示时使用既有 `visibleSources(sources, expanded=true)` 与 `SourceUiModel.index`/`title`/`url`/`domain`（最多现有工具返回上限 5 条；0 条不显示入口，1 条文案“查看 1 条来源”）。

**状态/文案沿用**：步骤状态中文（待执行/执行中/成功/失败/已取消/已跳过）、计划摘要（规划中/执行中/已完成/失败/已取消）与工具状态（调用中/成功/失败/已取消）保持 feature 014/015 规则。

## 3. 任务步骤来源展开状态（界面临时状态）

| 状态 | 归属 | 默认值 | 规则 |
|---|---|---|---|
| `sourcesExpanded` | 每个 `TaskStepRow`（`rememberSaveable(messageId, planId, taskKey, stepOrder, toolName)`） | `false` | 点击“查看 N 条来源”切换为 true 并展示全部来源；点击“收起来源”切回 false；仅影响当前步骤，不影响任务计划/其他步骤 |
| 来源点击 | 来源行点击事件 | 无 | 仅 URL 非空时调用 `LocalUriHandler.openUri` + `runCatching`；不切换步骤/计划展开状态 |
| 任务计划展开 | `TaskPlanCard.planExpanded` | `CardCollapsePolicy.DEFAULT_EXPANDED`（false） | 沿用 feature 015：所有状态默认收起，点击展开/收起，状态更新保持；收起态隐藏步骤/来源入口 |

- 来源展开状态不持久化到 `ChatUiState`/Room/DataStore；切换会话、重新打开历史、应用重启后重置 false；`planId` 变化或步骤被替换/移除后对应步骤来源状态随组合重置。
- 任务步骤来源入口仅步骤成功且有来源时可见；展示全部来源（不嵌套“查看全部”）。

## 4. 助手消息渲染规则（展示可见性）

| 条件 | 任务计划 | 独立工具卡 | 最终回答 |
|---|---|---|---|
| `taskPlan != null` 且 `toolInvocations` 任意（含空/未关联遗留） | 渲染 `TaskPlanCard`（传入 `toolInvocations` 做合并）；默认收起，展开显示任务步骤合并信息 | **不渲染** `ToolInvocationCard` 列表 | 保持原位置与样式 |
| `taskPlan == null` 且 `toolInvocations` 非空 | 不渲染任务计划 | 保留现有 `ToolInvocationCard` 列表（默认收起/展开/来源规则沿用 014/015） | 保持原位置与样式 |
| `taskPlan == null` 且 `toolInvocations` 为空 | 不渲染 | 不渲染 | 纯文本消息保持既有展示 |

- 工具调用记录仍保存在消息数据中，不被删除/修改；隐藏独立工具卡只影响展示。
- 任务计划存在时，未与当前步骤关联的遗留工具记录不渲染独立卡片。

## 5. 关系

```text
MessageUiModel
├── taskPlan: TaskPlanUiModel? ──▶ buildTaskStepToolUiModels(plan, toolInvocations)
│                                   ├── TaskStepToolUiModel.taskLabel / dependencyLabels
│                                   ├── 合并关联 ToolInvocationUiModel（displayName/result/sources/error/truncated）
│                                   ├── TaskStepUiModel 回退字段
│                                   └── 步骤内 sourcesExpanded（local） ──▶ visibleSources()
└── toolInvocations: List<ToolInvocationUiModel>
        ├── 有 taskPlan：仅作为步骤合并/来源数据输入，不渲染独立卡片
        └── 无 taskPlan：保留 ToolInvocationCard（feature 014/015）
```
