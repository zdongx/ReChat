# Data Model: 任务计划与结果卡片默认收起

**Feature**: `specs/015-default-collapsed-cards/spec.md` | **Date**: 2026-12-23

本特性仅调整卡片默认展开/收起状态与交互策略：**不修改 Room schema、领域模型、仓库接口、网络协议或持久化数据**。以下定义新增纯策略对象、两张卡片的界面临时状态与既有展示字段的可见性规则。

## 1. 折叠策略（新增纯逻辑）

文件：`app/src/main/kotlin/com/specktest/chat/ui/chat/CardCollapsePolicy.kt`

| 成员 | 类型/签名 | 约束/语义 |
|---|---|---|
| `CardCollapsePolicy.DEFAULT_EXPANDED` | `Boolean` 常量 | 固定为 `false`；任务计划与工具/结果卡片首次/重新进入的初始展开状态 |
| `CardCollapsePolicy.toggled(current)` | `(Boolean) -> Boolean` | 返回 `!current`；用户点击卡片摘要/头部时切换当前卡片状态 |
| `CardCollapsePolicy.afterContentUpdate(current)` | `(Boolean) -> Boolean` | 返回 `current`；任务/工具/消息内容或状态更新时保持当前状态，不自动展开或收起 |

**验证**：JVM `CardCollapsePolicyTest` 覆盖默认 `false`、双向切换、内容更新保持 `false`/`true`。

## 2. 任务计划卡片界面临时状态

| 状态字段 | 归属 | 初始值 | 更新规则 |
|---|---|---|---|
| `planExpanded` | `TaskPlanCard`（`rememberSaveable(messageId, plan.planId)`） | `CardCollapsePolicy.DEFAULT_EXPANDED`（`false`） | 点击摘要行 → `CardCollapsePolicy.toggled(planExpanded)`；`plan.status`/步骤更新 → `afterContentUpdate` 保持原值；`planId`/`messageId` 变化或重新进入会话 → 重新初始化 `false` |

- 移除 feature 014 的 `defaultPlanExpanded(status)`、`LaunchedEffect(plan.status)` 与 `userToggled` 逻辑；所有 `TaskPlanStatus`（`PLANNING`/`EXECUTING`/`COMPLETED`/`FAILED`/`CANCELLED`）统一默认收起。
- 收起态可见字段：`PlanStatusGlyph`、标题“任务计划”、`planSummary(plan)` 生成的 `PlanSummaryUi.metaText`（`PlanSummaryUi.successCount`/`totalCount`/`isActive`/`isFailure` 派生）、展开箭头；隐藏 `TaskPlanUiModel.goal` 与 `TaskPlanUiModel.steps`（`TaskStepUiModel.*` 全部步骤详情）。
- 展开态沿用 feature 014：`TaskPlanUiModel.goal`（非空）、按 `stepOrder` 的步骤列表（`TaskStepUiModel.taskKey`/`title`/`displayToolName`/`status`/`dependsOn`/`resultSummary`/`errorMessage`/`parallelizable`）及既有状态/错误/结果样式。
- `TaskPlanUiModel.status`/`replanCount`/`steps` 更新不修改 `planExpanded`；摘要行始终显示最新状态与重规划标记。

## 3. 工具/结果卡片界面临时状态

| 状态字段 | 归属 | 初始值 | 更新规则 |
|---|---|---|---|
| `toolExpanded` | 每个 `ToolInvocationCard`（`rememberSaveable(invocation.id)`） | `CardCollapsePolicy.DEFAULT_EXPANDED`（`false`） | 点击头部 → `CardCollapsePolicy.toggled(toolExpanded)`；状态/结果更新 → 保持原值；不同 `invocation.id` 各自独立；重新进入/历史重开重新初始化 `false` |
| `showAllSources` | 每个 `ToolInvocationCard`（`rememberSaveable(invocation.id)`） | `false` | 仅 `toolExpanded=true` 且 `sources.size > 3` 时可见并可切换“查看全部 N 条来源”/“收起来源”；收起卡片时按钮不可见 |
| 来源点击 | `SourceRow` 点击事件 | 无 | 仅在展开态来源行 URL 非空时触发 `LocalUriHandler.openUri` + `runCatching`；不触发头部收起/展开 |

- 收起态可见字段：工具图标（按 `ToolInvocationUiModel.toolName` 映射）、`ToolInvocationUiModel.displayName`、`ToolStatusBadge`（按 `ToolInvocationUiModel.status` 实时显示运行中/成功/失败/已取消）、展开箭头；隐藏 `ToolInvocationUiModel.argumentsSummary`、`resultSummary`、`errorMessage`、`truncated`、`sources`（`SearchSource.title`/`url`/`snippet`）及 `visibleSources` 生成的来源/`tool_show_all_sources` 入口。
- 展开态沿用 feature 014：`argumentsSummary`（人类可读）、`resultPresentation`（`Failure.message`/`SuccessSummary.text`/`sourceCount`/`showSourceCount`）、`truncated` 提示、`visibleSources`（默认 3 条、展开全部、`SourceUiModel.index`/`title`/`url`/`domain`）、来源点击与 48dp 触控。
- `ToolInvocationUiModel.status`/`resultSummary`/`sources`/`errorMessage`/`truncated` 更新时：`toolExpanded=false` 保持收起但头部状态实时更新；`toolExpanded=true` 保持展开并刷新内容。

## 4. 会话与消息生命周期

| 场景 | 任务计划卡片 | 工具/结果卡片 |
|---|---|---|
| 新消息/新计划首次出现 | `planExpanded=false` | 每个卡片 `toolExpanded=false` |
| 同计划状态/步骤更新 | 保持当前 `planExpanded` | 保持各卡片当前 `toolExpanded` |
| 重规划产生新 plan/steps | 若 `planId` 变化则按新卡片默认 `false`；同 planId 更新保持 | 新 invocation 默认 `false`；既有 invocation 保持当前状态 |
| 切换会话后返回/重新打开历史/应用重启 | 卡片重新组合/状态重新初始化 `false` | 卡片重新组合/状态重新初始化 `false` |
| 普通纯文本消息/无计划无工具 | 不渲染任务计划卡片 | 不渲染工具卡片 |

- `MessageUiModel`、`TaskPlanUiModel`、`TaskStepUiModel`、`ToolInvocationUiModel`、`SearchSource` 字段与映射不变；
- 展开状态不进入 `ChatUiState`、ViewModel 或 Room/DataStore，不写入消息数据；
- 既有 feature 014 展示格式化、状态文案、主题 token（`successContent`/`successContainer` 等）与 testTag 保持不变。

## 5. 关系

```text
TaskPlanCard(messageId, plan) ── planExpanded (local, default false) ──▶ 收起：PlanSummaryUi 摘要行
                                                                       └▶ 展开：goal + TaskStepUiModel 列表
ToolInvocationCard(invocation) ── toolExpanded (local, default false) ──▶ 收起：图标/displayName/status/箭头
                                 └─ showAllSources (local, default false) └▶ 展开：argumentsSummary + result + sources
CardCollapsePolicy ──▶ 初始值 / toggle / 内容更新保持
```
