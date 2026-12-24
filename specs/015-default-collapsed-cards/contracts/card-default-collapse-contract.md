# Contract: 任务计划与结果卡片默认收起契约

**Feature**: `specs/015-default-collapsed-cards/spec.md` | **Date**: 2026-12-23

本契约定义默认收起策略、组件初始/更新/交互行为、保留的 testTag 与验证映射。展示格式化、来源分页、状态文案、主题 token 与可访问性约定沿用 feature 014 契约（`specs/014-ai-reply-card-redesign/contracts/ui-tool-card-contract.md`），仅默认展开状态与自动展开规则由本契约覆盖。

## 1. 纯策略契约

文件：`app/src/main/kotlin/com/specktest/chat/ui/chat/CardCollapsePolicy.kt`

```kotlin
object CardCollapsePolicy {
    const val DEFAULT_EXPANDED: Boolean = false

    fun toggled(current: Boolean): Boolean = !current

    fun afterContentUpdate(current: Boolean): Boolean = current
}
```

- 默认展开状态必须为 `false`；
- `toggled` 必须双向切换；
- `afterContentUpdate` 必须返回原值（内容/状态更新不自动展开或收起）；
- JVM 测试：`app/src/test/kotlin/com/specktest/chat/ui/chat/CardCollapsePolicyTest.kt`。

## 2. 任务计划卡片契约

文件：`app/src/main/kotlin/com/specktest/chat/ui/chat/TaskPlanCard.kt`

### 2.1 初始与更新

- `planExpanded` 通过 `rememberSaveable(messageId, plan.planId)` 初始化 `CardCollapsePolicy.DEFAULT_EXPANDED`；
- 移除 `defaultPlanExpanded(status)`、`LaunchedEffect(plan.status)` 与 `userToggled`，不得再按计划状态自动展开；
- 所有 `TaskPlanStatus` 初始默认收起；
- `plan.status`、`plan.steps`、`plan.replanCount`、`plan.goal` 更新时不得修改 `planExpanded`；
- 点击摘要行：`planExpanded = CardCollapsePolicy.toggled(planExpanded)`。

### 2.2 收起态

- 仅渲染单行摘要行：
  - 根容器 `task_plan_card_{messageId}`；
  - 摘要行 `task_plan_summary_{messageId}`，最小高度 `tokens.minTouchTarget`（48dp）、`Role.Button`、`clickable`、可访问性语义（`contentDescription` 包含“任务计划”与摘要；`stateDescription` 展开/收起）；
  - 内容：`PlanStatusGlyph` + “任务计划” + `PlanSummaryUi.metaText`（`successCount`/`totalCount`/状态/重规划）+ `task_plan_toggle_{messageId}` 箭头（收起时朝下）；
  - 隐藏 `plan.goal`、`TaskStepRow`（`task_step_{taskKey}`/`task_step_status_{taskKey}`）与步骤详情。
- 底部 1dp 分隔线保持 feature 014。

### 2.3 展开态

- 展开后渲染 `plan.goal`（非空）与按 `stepOrder` 的所有步骤，内容/样式/testTag/状态图标沿用 feature 014；
- 再次点击摘要行收起详情，摘要行仍保留。
- 所有状态（规划中/执行中/已完成/失败/已取消）展开后均显示对应状态；状态更新时若已展开则实时更新内容且保持展开。

## 3. 工具/结果卡片契约

文件：`app/src/main/kotlin/com/specktest/chat/ui/chat/ToolInvocationCard.kt`

### 3.1 初始与更新

- `toolExpanded` 通过 `rememberSaveable(invocation.id)` 初始化 `CardCollapsePolicy.DEFAULT_EXPANDED`；
- `showAllSources` 默认 `false`；
- 所有 `ToolInvocationStatus` 初始默认收起；
- `invocation.status`/`resultSummary`/`errorMessage`/`truncated`/`sources` 更新时不得修改 `toolExpanded`；已展开卡片保持展开并刷新内容；收起卡片保持收起但头部状态徽章更新；
- 点击头部：`toolExpanded = CardCollapsePolicy.toggled(toolExpanded)`。

### 3.2 收起态

- 仅渲染头部行：
  - 根容器 `tool_card_{id}`；
  - 头部 `tool_card_header_{id}`，最小高度 48dp、`Role.Button`、`clickable`、语义描述展开/收起；
  - 内容：工具图标（`web_search`→Search、`calculator`→Calculator、`current_time`→Clock、默认→Spark）、`invocation.displayName`、`ToolStatusBadge`（`tool_status_{id}`，实时状态图标/文案/颜色）、展开箭头（收起时朝下）；
  - 隐藏：`argumentsSummary`（`tool_argument_summary_{id}`）、`ToolResultContent`（`tool_result_summary_{id}`）、截断提示（`tool_truncated_{id}`）、来源列表（`tool_source_{id}_{index}`/`tool_source_domain_{id}_{index}`）、查看全部入口（`tool_show_all_sources_{id}`）。
- 来源不可见/不可点击；不得渲染空行或空白详情区域。

### 3.3 展开态

- 点击头部后渲染 feature 014 完整内容：参数摘要行、结果/错误（`resultPresentation`）、截断提示、默认最多 3 条来源 + 域名 + 来源点击（有效 URL 时 `LocalUriHandler.openUri` + `runCatching`，不触头部）、超过 3 条显示 `tool_show_all_sources_{id}` 并在 `showAllSources=false/true` 间切换；
- 再次点击头部收起全部详情，恢复仅头部状态；
- 每张卡片 `toolExpanded`/`showAllSources` 独立；点击来源不切换卡片头部。

## 4. 独立性、生命周期与可访问性

- 任务计划卡片与每张工具/结果卡片状态独立；点击某一张不影响其他卡片；
- 切换会话、重新打开历史会话、重新进入消息列表/应用重启后，卡片重新初始化为收起；`planId` 变化产生的新计划卡片默认收起；
- 展开/收起状态仅存在组件本地状态，不写入 `ChatUiState`/ViewModel/Room/DataStore；不修改 `MessageUiModel`/`TaskPlanUiModel`/`ToolInvocationUiModel` 数据；
- 保留 feature 014 的 48dp 触控、可访问性语义、状态图标/色彩对比度、无硬编码颜色、圆角/间距与长文本省略/换行规则；
- 最终回答 `StreamingAssistantContent`、`StatusRow`、停止/重试、Markdown/流式逐字/自动跟随、主题/字号与旧历史兼容路径不改。

## 5. 需求与验证映射

| 需求 | JVM 自动化 | 模拟器人工（quickstart） |
|---|---|---|
| FR-001~008、FR-011 默认收起/更新保持/切换 | `CardCollapsePolicyTest`（默认/toggle/afterContentUpdate） | 3.1、3.2、3.3 |
| FR-009~010、FR-012~014 独立性/最终回答/主题字号 | 既有 `ToolCardPresentationTest`、`ThemeTokensTest`、全量回归 | 3.3、3.5 |
| FR-015~016 兼容/普通消息/历史/流式 | `ChatViewModelTest`、`AutoFollowPolicyTest`、`StreamingPublishTest`、`TypewriterRevealTest` | 3.4、3.5 |
