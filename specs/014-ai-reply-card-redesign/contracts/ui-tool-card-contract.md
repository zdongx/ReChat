# Contract: AI 回复任务与工具卡片展示契约

**Feature**: `specs/014-ai-reply-card-redesign/spec.md` | **Date**: 2026-12-23

本契约定义改版后 AI 回复区域的结构、交互、展示规则、testTag 与可测试纯函数接口。视觉参考：本地 `design/rechat-ui-mockup.html` 第 5 个界面「任务与工具卡片（改版）」；字段与 token 见 `data-model.md`。

## 1. 组件结构与顺序

```text
AssistantMessageCard (message_bubble_{messageId})
├── BrandMark avatar
└── Column
    ├── Surface(aiBubbleContainer, aiCardBorder, aiCardShape)
    │   ├── TaskPlanCard?                # 扁平区域，无独立外边距卡片
    │   ├── ToolInvocationCard*          # 按 toolInvocations 顺序
    │   ├── StreamingAssistantContent    # 最终回答（含逐字光标/Markdown）
    │   └── （无 plan/tools/content 时不显示卡片）
    └── StatusRow                        # 现有发送中/停止/失败重试等
```

- 最终回答位于任务/工具区域之后；空白区域不渲染空组件。
- `TaskPlanCard` 不再嵌套独立 bordered `Surface`；`ToolInvocationCard` 使用 `pageBackground` + `outline` + 14dp 圆角、无阴影子面板。

## 2. 展示纯函数契约

文件：`app/src/main/kotlin/com/specktest/chat/ui/chat/ToolCardPresentation.kt`

```kotlin
const val DEFAULT_VISIBLE_SOURCE_COUNT = 3

data class SourceUiModel(
    val index: Int,
    val title: String,
    val url: String,
    val domain: String,
)

data class PlanSummaryUi(
    val successCount: Int,
    val totalCount: Int,
    val metaText: String,
    val isActive: Boolean,
    val isFailure: Boolean,
)

sealed interface ToolResultPresentation {
    data class Failure(val message: String) : ToolResultPresentation
    data class SuccessSummary(
        val text: String,
        val sourceCount: Int? = null,
        val showSourceCount: Boolean = false,
    ) : ToolResultPresentation
}

fun toolArgumentSummary(toolName: String, argumentsJson: String): String
fun sourceDomain(url: String): String
fun sourceDisplayTitle(title: String, url: String): String
fun visibleSources(
    sources: List<SearchSource>,
    expanded: Boolean,
    previewCount: Int = DEFAULT_VISIBLE_SOURCE_COUNT,
): List<SourceUiModel>
fun planSummary(plan: TaskPlanUiModel): PlanSummaryUi
fun resultPresentation(invocation: ToolInvocationUiModel): ToolResultPresentation
```

### 2.1 参数摘要规则

- `web_search` → `搜索：<query>`；`calculator` → `计算：<expression>`；`current_time` → `""`；
- 其他工具 → 对象标量 `key=value` 拼接，去外层 JSON 符号，长度有界；非法/空/无可用键 → `""`；
- 永不返回原始 JSON 结构；`argumentsJson` 缺失/不是对象时安全返回空。

### 2.2 来源规则

- `sourceDomain(url)`：合法 host 去 `www.`；无/非法 URL → `""`；
- `sourceDisplayTitle(title, url)`：标题非空用标题，否则 URL，否则 `"来源"`；
- `visibleSources`：默认前 `3` 条，`expanded=true` 全部；编号从 1 连续；空列表返回空。

### 2.3 计划摘要规则

- `metaText = "$successCount/$totalCount 步骤成功 · $planStatusLabel"`；`replanCount > 0` 追加 `" · 重规划 N"`；
- `isActive` 仅 `PLANNING/EXECUTING`；`isFailure` 仅 `FAILED`；
- 文案中文与 `data-model.md` §2.4 一致。

### 2.4 结果规则

- 失败（`errorMessage` 非空）优先呈现 `Failure(errorMessage)`，不展示来源；
- 成功且来源非空 → `SuccessSummary("找到 N 条结果", sourceCount=N, showSourceCount=true)`；
- 成功且来源为空 → `SuccessSummary(resultSummary.ifBlank { "已完成" })`；
- `truncated` 单独显示截断提示。

## 3. 交互与 testTag 契约

### 3.1 任务计划卡片

- 根容器：`task_plan_card_{messageId}`；
- 摘要行（可点击，最小高度 48dp，`Role.Button`/展开语义）：`task_plan_summary_{messageId}`，包含状态图标、标题“任务计划”、`PlanSummaryUi.metaText`、展开箭头；
- 展开/收起指示：`task_plan_toggle_{messageId}`；
- 展开区：`plan.goal`（非空时）+ 每个步骤 `task_step_{taskKey}`，状态区 `task_step_status_{taskKey}`；
- 步骤状态文案与视觉：成功→成功色/对勾；执行中→spinner/品牌色；失败→`errorContent`；待执行/已取消/已跳过→`statusContent`；依赖/工具/结果/错误摘要保留；
- 展开行为：活跃状态默认展开，终态默认折叠；点击摘要行切换当次卡片的 `userToggled`；未手动切换时随状态变化应用默认策略。

### 3.2 工具调用卡片

- 根容器：`tool_card_{id}`；
- 头部（可点击，最小高度 48dp）：`tool_card_header_{id}`，包含工具图标（`web_search`→Search、`calculator`→Calculator、`current_time`→Clock、默认→通用图标）、`displayName`、状态徽章 `tool_status_{id}`、展开箭头；
- 参数摘要行：`tool_argument_summary_{id}`，仅 `argumentsSummary` 非空时渲染，单行省略；
- 结果/错误行：`tool_result_summary_{id}`（失败文案使用 `errorContent`；成功来源行左侧结果摘要、右侧 `来源 N`）；截断提示 `tool_truncated_{id}`（存在时）；
- 来源列表：默认最多 3 条；每条 `tool_source_{id}_{index}`（索引从 1 起）：
  - 行内包含序号、单行省略标题、下方域名 `tool_source_domain_{id}_{index}`；
  - URL 有效时可点击打开（`LocalUriHandler.openUri` + `runCatching`）；触控高度 ≥ 48dp；点击不触发工具卡收起/展开；
- 来源展开按钮：`tool_show_all_sources_{id}`，仅 `sources.size > 3` 显示，文案“查看全部 N 条来源”/“收起来源”，触控高度 ≥ 48dp；
- 工具卡正文默认展示；点击头部切换 `toolExpanded`，各工具卡独立；失败状态不展示来源。

### 3.3 底部栏

- `ContextStatusBar`：保留 `context_status_bar`、`context_status_text`、`context_compact_button`；`context_status_text` 单行省略，文案沿用 `contextCapsuleLabel`（如“上下文已压缩 · 18%”）；“整理上下文”触控/禁用语义不变；
- `ToolToggleBar`：保留 `tools_toggle`、`web_search_toggle`；选中 chip 增加 `Check` 图标（颜色 `onBrandContainer`）+ 现有背景色，非仅颜色区分；触控 ≥ 48dp；开关行为/持久化不变。

### 3.4 现有行为保留

- `AssistantMessageCard` 保留 `message_bubble_{messageId}`、`StatusRow`、停止/重试/错误/中断状态、`StreamingAssistantContent` 的逐字显示与光标；
- 现有 `tool_card_{id}`、`tool_status_{id}`、`tool_source_{id}_{index}`、`task_plan_card_{messageId}`、`task_step_{taskKey}`、`task_step_status_{taskKey}` 不得移除或改语义；
- 新 testTag 仅作为额外锚点；点击语义不与来源点击冲突。

## 4. 视觉/无障碍契约

- 颜色全部来自 `ChatVisualTokens`（新增 `successContent`/`successContainer`），无 UI 硬编码色值；
- 浅/深主题下 `successContent` 在 `successContainer` 上对比度 ≥ 4.5:1；正文/次级文字对比度回归通过；
- 状态不得仅靠颜色：成功/失败/运行中/取消有对应图标或 spinner + 文案；展开箭头带 contentDescription/状态语义；
- 100%–200% 动态字号、窄屏：任务计划摘要、工具头、参数行、来源标题/域名、错误文本按宽度省略/换行，不遮挡徽章/箭头；来源行高度随字号扩展但保持 ≥48dp；
- 普通回答、旧历史（plan/tools 为空或仅其一）、无来源工具（计算器/当前时间）、0 条结果搜索、缺失来源 URL/标题均安全降级；不显示空卡片/空白行。

## 5. 需求与验证映射

| 需求 | JVM 自动化 | 模拟器人工（quickstart） |
|---|---|---|
| FR-001~010、016、020 展示/摘要/来源/展开逻辑 | `ToolCardPresentationTest`、`ChatViewModelTest` | 3.1、3.2、3.3 |
| FR-002~004、013~015 状态/历史/兼容 | `ChatViewModelTest`、既有仓库/任务测试回归 | 3.2、3.4 |
| FR-011~012、022 最终回答/布局/流式无回归 | `StreamingPublishTest`、`AutoFollowPolicyTest`、`TypewriterRevealTest` | 3.1、3.2、3.4 |
| FR-017~019、021 主题/字号/触控/底部栏 | `ThemeTokensTest`、`ContextCapsuleLogicTest` | 3.5 |
