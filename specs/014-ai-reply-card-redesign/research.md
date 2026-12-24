# Research: AI 回复任务与工具卡片视觉改版

**Feature**: `specs/014-ai-reply-card-redesign/spec.md` | **Date**: 2026-12-23

本文件记录 AI 回复卡片与工具/任务展示改版的技术决策。视觉基准为本地设计稿 `design/rechat-ui-mockup.html` 中「任务与工具卡片（改版）」（本地 ignored 文件）。

## R-1 卡片层级与默认状态

**现状**：`TaskPlanCard` 使用独立 `Surface` + border 嵌套在 AI 白色卡片内，所有步骤无条件展开；`ToolInvocationCard` 同样嵌套 `Surface`，参数直接展示 `argumentsSummary`（原 JSON 截断文本），结果摘要可能包含所有标题，来源全部展开且每条完整多行下划线链接，垂直占用大，最终回答被推到视口外。

**决策**：
- `TaskPlanCard` 改为 AI 卡片内的扁平摘要区（无独立 card border/背景），头部一行显示状态图标 + “任务计划” + `x/y 步骤成功 · 状态`（含重规划标记）+ 展开箭头；`PLANNING/EXECUTING` 默认展开步骤，终态默认折叠；用户手动切换优先。
- `ToolInvocationCard` 保留浅 `pageBackground` 子面板（14dp 圆角、无阴影），头部一行：工具图标 + 名称 + 状态徽章（图标/文案/颜色）+ 展开箭头；下方参数摘要行（如果有）、结果摘要行、最多 3 条紧凑来源；超过 3 条显示“查看全部 N 条来源”。默认展示紧凑正文（符合设计稿），点击头部可收起/展开；来源展开独立。
- `AssistantMessageCard` 顺序保持任务计划区 → 工具卡 → 最终回答，但间距收紧；最终回答仍用现有 `StreamingAssistantContent`。

**理由**：在保留所有必要信息（计划进度、状态、来源）前提下将单张工具卡高度显著降低，最终回答优先可见；扁平任务区减少旧版套卡视觉。

**备选方案**：默认完全折叠工具卡只显示一行——会隐藏设计稿要求展示的查询摘要/结果数量与来源预览；全部折叠到“执行过程”分组——需要新增交互层级与发现成本，超出当前设计稿。

## R-2 参数人类可读摘要（拒绝原始 JSON）

**决策**：新增 `ToolCardPresentation.toolArgumentSummary(toolName, argumentsJson)`：

| 工具 | 展示 | 示例 |
|---|---|---|
| `web_search` | `搜索：<query>` | `搜索：南京今天天气 实时天气` |
| `calculator` | `计算：<expression>` | `计算：(12+8)*3` |
| `current_time` | 空（不显示参数行） | — |
| 其他工具 | 解析 JSON 对象后按 `key=value` 拼接并限制长度（字符串值；嵌套/复杂值用简短占位），非法 JSON 返回空 | `city=南京` |
| 任何工具 | 最终不输出 `{...}` 原始 JSON | — |

**理由**：设计稿用 `搜索：...` 替代 `参数：{"query":...}`，降低技术感并节省宽度；纯函数可独立单测，避免 UI 内散落解析分支。

**备选方案**：仅隐藏参数行——用户无法确认工具查询/计算内容；继续显示 JSON——与设计稿及规格 FR-005/006 冲突。

## R-3 结果摘要与来源展示/域名

**决策**：
- 有来源时结果行显示 `找到 N 条结果`（右侧 `来源 N`），不再重复展示 `resultSummary` 中拼接的标题列表；无来源时展示既有 `resultSummary`（如计算器 `2+3 = 5`、当前时间）；失败展示脱敏 `errorMessage`，截断保留提示。
- 来源默认最多 3 条；每行 `序号 + 单行省略标题 + 下一行域名/来源标识`；`sourceDomain(url)` 解析 host 并去掉 `www.`，非法/缺失时回退空；标题空时回退 URL/域名。
- 点击来源仅在 URL 非空时打开，使用 `LocalUriHandler` 并 `runCatching` 捕获异常；行最小触控高度 48dp，点击来源不冒泡到工具卡头部。
- `visibleSources(sources, showAll)` 纯函数：折叠取前 3，展开全部；超过 3 条显示 `查看全部 N 条来源` / `收起来源`。

**理由**：符合 FR-007~009、019；紧凑来源显著降低高度，同时域名保留来源可信线索，全部来源仍可访问。

**备选方案**：继续展示完整标题下划线——多行换行仍会撑高卡片；只显示域名不显示标题——信息不足无法判断结果。

## R-4 展开/收起状态归属与生命周期

**决策**：`TaskPlanCard` 与每张 `ToolInvocationCard` 内部使用本地 Compose 状态（`remember/rememberSaveable` 按 `messageId`、`planId`、`invocation.id` 区分），不写入 `ChatUiState`/Room；任务计划跟踪 `userToggled`，状态变化时仅在未手动操作时按默认策略切换展开；来源展开状态按工具卡独立且默认收起（只展示前 3）。

**理由**：规格 FR-020 要求不改消息/任务/工具持久化；作为视图临时状态最简；避免为纯 UI 折叠引入新 Intent/仓库字段。

**备选方案**：把展开状态放进 `ChatUiState`——需要新 Intent 与 Flow 映射且与“重启不持久化”假设复杂化；持久化到数据库——超出范围。

## R-5 主题 token 与图标

**决策**：
- `BrandPalette`/`ChatVisualTokens` 新增 `success`（浅 `#177A4C` / 深 `#7AD6A7`）与 `successContainer`（浅 `#E9F8F0` / 深 `#153326`）；失败复用 `errorContent`，运行中复用 `brand`+`brandContainer`，中性/取消/跳过使用 `statusContent`+`surface`/`outline`。
- `ChatIcons` 增加 `Check`、`ChevronDown`、`Calculator`、`Clock` 手绘 `ImageVector`（复用现有 Builder/stroke 风格）；`Search` 复用现有图标；所有图标颜色由 `tokens` 传入，不在 UI 中写死颜色。
- `ThemeTokensTest` 校验新增 token 浅/深对比度与无硬编码色；`ToolToggleBar` 选中 chip 使用 `Check` 图标 + 文案，不只靠颜色；`ContextStatusBar` 文案 `maxLines=1` + `Ellipsis`。

**理由**：设计稿需要绿色成功徽章与对勾语义；延续现有 token 体系与手绘图标，无新依赖。

**备选方案**：用品牌蓝代替成功绿——失去成功/运行中区分；只用文字——状态扫视效率低且不满足 FR-004/021。

## R-6 布局、底部栏与滚动协同

**决策**：保留 `ChatScreen` 的 `Column` 布局（消息列表 `weight(1f)`，上下文栏、工具开关、输入栏在下方固定区域）与现有 `AutoFollowPolicy`/滚动逻辑；仅检查列表底部 `contentPadding` 与间距，避免最后一条内容贴边；`ContextStatusBar`/`ToolToggleBar` 采用紧凑单行样式，不覆盖消息列表。最终回答出现后由现有自动跟随观察布局高度变化滚动到底部。

**理由**：当前底部栏并非浮层覆盖；截图中的截断来自大卡片撑高内容与固定区域占用。缩小卡片 + 紧凑底部控件可改善，无需重写滚动机制。

**备选方案**：把上下文/工具开关改为浮层或隐藏——改变既有交互与可发现性，超出改版范围。

## R-7 测试与验证

**决策**：
- 新增 JVM `ToolCardPresentationTest`：覆盖三种内置工具与未知/非法参数摘要、结果标题/错误/无来源、来源标题/域名兜底、`visibleSources` 默认 3/展开全部、`planSummary` 各状态/重规划/空步骤；
- 扩展 `ThemeTokensTest`：成功 token 浅/深对比度、无硬编码色；
- 回归 `ChatViewModelTest`（`argumentsSummary` 人类可读映射）、`ContextCapsuleLogicTest`、`AutoFollowPolicyTest`、`StreamingPublishTest`、`TypewriterRevealTest`、Markdown/History 等全量测试；
- 全量 `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:compileDebugAndroidTestKotlin`；
- 模拟器人工验收 `quickstart.md` 3.1~3.5：完成态、执行/失败/取消/重规划、展开收起/来源、主题/字号、历史与纯文本回归；不新增/运行仪器化测试。

**理由**：遵循宪法 II 与项目“JVM 单元测试 + 模拟器人工验收”约定；纯逻辑与 token 可自动回归，视觉与手势人工对照设计稿。
