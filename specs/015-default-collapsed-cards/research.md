# Research: 任务计划与结果卡片默认收起

**Feature**: `specs/015-default-collapsed-cards/spec.md` | **Date**: 2026-12-23

## R-1 当前实现状态与差异

**现状（feature 014 实现后）**：
- `TaskPlanCard.kt`：活跃计划（`PLANNING/EXECUTING`）默认展开，终态默认折叠；通过 `defaultPlanExpanded(status)` 与 `LaunchedEffect(plan.status)` 在未手动切换时随状态自动展开/折叠。
- `ToolInvocationCard.kt`：`expanded` 通过 `rememberSaveable(invocation.id)` 初始值为 `true`，工具卡默认展示完整紧凑正文（参数摘要/结果/前 3 条来源/查看全部）。
- 两处状态均为 `rememberSaveable` 本地状态，未持久化到 Room/业务状态。

**需求**：任务计划与工具/结果卡片在所有状态下默认收起；用户点击才展开，状态/结果更新不得自动展开；手动展开后保持展开；切会话/历史/重启恢复默认收起。

## R-2 默认状态与更新策略

**决策**：
- 新增 `ui/chat/CardCollapsePolicy` 纯对象：
  - `const val DEFAULT_EXPANDED = false`
  - `fun toggled(current: Boolean): Boolean = !current`
  - `fun afterContentUpdate(current: Boolean): Boolean = current`
- `TaskPlanCard` 移除 `defaultPlanExpanded` 与 `LaunchedEffect(plan.status)` 自动展开逻辑，移除 `userToggled`；`expanded` 初始为 `DEFAULT_EXPANDED`，点击调用 `toggled`，状态变化不回写 `expanded`。
- `ToolInvocationCard` `expanded` 初始值由 `true` 改为 `DEFAULT_EXPANDED`，点击调用 `toggled`；`showAllSources` 仍默认 false。
- 内容/状态更新（Compose 重组）不修改 `expanded`，天然满足“默认收起不自动展开；手动展开保持展开”。

**理由**：策略集中、可 JVM 单测，改动最小且行为确定；移除自动同步避免状态更新把用户收起卡片重新展开或把手动展开卡片自动收起。

**备选方案**：仅在组件中把初始值改成 `false` 保留 `LaunchedEffect`——活跃状态变化仍可能自动展开，违反 FR-004/FR-008；把展开状态放 `ChatUiState`——违反“不持久化/无第二状态源”的范围约束。

## R-3 收起态展示内容

**决策**：
- 任务计划收起态仅展示现有单行摘要行：`PlanStatusGlyph` + “任务计划” + `planSummary(plan).metaText`（成功统计/状态/重规划标记）+ 展开箭头/可访问性；隐藏计划目标与步骤列表。
- 工具/结果卡片收起态仅展示现有紧凑头部：工具图标（`toolIcon(toolName)`）+ `displayName` + `ToolStatusBadge`（图标/文案/颜色随状态实时更新）+ 展开箭头；隐藏 `argumentsSummary` 行、结果/错误行、截断提示、来源列表与“查看全部 N 条来源”按钮。
- 展开态内容与 feature 014 完全一致（`ToolCardPresentation` 的格式化/来源分页/结果规则，`TaskPlanCard` 的目标/步骤/状态/错误展示）。

**理由**：满足“默认收起”同时保留状态可判断性；最小展示面让最终回答优先可见，用户需要时可展开完整内容。

**备选方案**：收起态保留参数摘要一行——不符合“默认收起”最小化目标且查询词可能很长；收起态隐藏状态徽章——用户无法在收起时判断成功/失败/运行中，违反 FR-006/012。

## R-4 展开状态生命周期与独立性

**决策**：
- 继续使用组件本地 `rememberSaveable(messageId, plan.planId)` / `rememberSaveable(invocation.id)`，不写入业务状态/数据库；
- 多张卡片各自的 Boolean 独立；点击头部/摘要行只改当前卡片；
- 切会话/历史重开会重新组合消息列表卡片（或 planId/invocation 不同），默认策略恢复收起；同一 `invocation.id` 状态更新时保持当前展开状态；`showAllSources` 默认 false；
- 来源点击仍只在展开后的来源行触发，不冒泡到卡片头部；收起后来源与展开全部按钮不可见。

**理由**：符合规格 FR-009~011 与 feature 014 既有临时状态约定；不增加持久化复杂度。

**备选方案**：把展开状态放入 ViewModel/DataStore——超出需求并引入跨会话/重启持久化问题；每次状态更新强制重置 `expanded=false`——会打断用户查看，违反 FR-008。

## R-5 兼容性、无障碍与主题/字号

**决策**：
- 保留 feature 014 所有组件签名、testTags、`ToolStatusBadge`/`PlanStatusGlyph`、48dp 最小触控、语义 `contentDescription`/`stateDescription`、颜色 tokens（`successContent`/`successContainer` 等）与无硬编码颜色；
- 收起态与展开态继续使用既有 `sizeIn(minHeight=tokens.minTouchTarget)`、单行省略/换行规则；200% 字号/窄屏下收起仅影响内容显隐，不改变头部布局；
- 最终回答 `StreamingAssistantContent`、`StatusRow`、流式/逐字/Markdown/自动跟随、主题与历史恢复路径不改。

**理由**：本特性只调整默认可见性与切换；复用常量和展示逻辑可避免视觉/行为回归。

## R-6 测试与验证

**决策**：
- 新增 `app/src/test/kotlin/com/specktest/chat/ui/chat/CardCollapsePolicyTest.kt`：断言默认 `false`、`toggled(false)==true`、`toggled(true)==false`、`afterContentUpdate(false)==false`、`afterContentUpdate(true)==true`；
- 全量既有 JVM 测试回归（`ToolCardPresentationTest`、`ThemeTokensTest`、`ChatViewModelTest`、`ContextCapsuleLogicTest`、`AutoFollowPolicyTest`、`StreamingPublishTest`、`TypewriterRevealTest` 等）；
- `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:compileDebugAndroidTestKotlin`；
- 模拟器人工验收 `quickstart.md` §3.1~3.5：各状态默认收起、展开/收起交互、状态更新保持、多卡片独立、会话切换/历史恢复默认收起、普通消息/主题/字号/流式回归；不新增/运行仪器化测试。

**理由**：默认/更新策略可自动锁定，UI 可见性与手势通过模拟器对照验收；符合项目 JVM 测试 + 人工验收约定。
