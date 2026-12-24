# Implementation Plan: AI 回复任务与工具卡片视觉改版

**Branch**: `014-ai-reply-card-redesign` | **Date**: 2026-12-23 | **Spec**: [spec.md](./spec.md)

## Summary

按照本地设计稿 `design/rechat-ui-mockup.html` 中「任务与工具卡片（改版）」重新实现 AI 回复区域展示：

1. **信息层级与卡片结构**：`TaskPlanCard` 改为扁平的任务计划摘要区（完成后默认单行折叠、可展开步骤；执行中默认展开步骤）；`ToolInvocationCard` 改为紧凑头部（工具图标/名称、状态徽章、展开箭头）+ 人类可读参数摘要行 + 结果摘要/前 3 条来源；最终回答紧接其后；减少旧版“卡片套卡片”的厚重嵌套。
2. **摘要与交互纯逻辑**：新增 `ToolCardPresentation` 纯 Kotlin 格式化/展示逻辑（工具参数友好摘要、来源域名/标题兜底、计划摘要统计与文案、默认 3 条来源预览、结果标题），组件只负责渲染与本卡片的展开/收起临时状态。
3. **视觉与状态**：沿用 `ChatVisualTokens`，新增成功状态色 token（浅/深主题），添加对勾/展开箭头/工具图标；状态徽章使用图标 + 文案 + 颜色；保持无硬编码颜色与对比度要求。
4. **底部与布局协同**：`ContextStatusBar` 文案单行省略，`ToolToggleBar` 选中态增加对勾图标；保留现有 MVI 数据流、流式/逐字/Markdown/自动跟随、停止/重试/历史还原与持久化模型，不改 Room/领域接口/工具执行逻辑。

## Technical Context

**Language/Version**: Kotlin 2.0.21（JVM 17）

**Primary Dependencies**: 沿用现有锁定版本，不新增依赖：Jetpack Compose（BOM 2024.12.01、Material3）、Lifecycle/ViewModel、Coroutines/Flow；现有图标为手绘 `ImageVector`（`ChatIcons`），无图片/图标库依赖。

**Storage**: 不修改 Room schema、DataStore 或持久化字段；任务计划/工具调用数据继续来自现有 `MessageUiModel.taskPlan` / `ToolInvocationUiModel`；卡片展开/收起与来源展开为界面临时状态，不持久化。

**Testing**:
- 纯逻辑 JVM 测试：新增 `ToolCardPresentationTest`（参数摘要、来源标题/域名、计划摘要、结果标题、可见来源默认/展开）、`ThemeTokensTest` 扩展（成功状态 token 浅/深对比度、无硬编码颜色）；更新/回归 `ChatViewModelTest`（`argumentsSummary` 人类可读映射）、`ContextCapsuleLogicTest`、`AutoFollowPolicyTest`、`StreamingPublishTest`、`TypewriterRevealTest` 等既有全量 JVM 测试；
- 真实布局、主题、100%–200% 字号、触控、滚动与流式表现通过 `quickstart.md` 在模拟器人工对照 `design/rechat-ui-mockup.html`（文件不存在时按本计划/契约度量）验收；不新增/运行仪器化测试（项目约定）。

**Target Platform**: Android 手机应用；`minSdk 26`、`targetSdk 35`、`compileSdk 35`；浅色/深色主题、100%–200% 动态字号、edge-to-edge、软键盘。

**Project Type**: Android 单模块移动应用（`app/`）；改动集中于 `ui/chat`、`ui/components/ChatIcons`、`ui/theme` 与对应 JVM 测试；不触及 `data/`、`domain/`、`di/` 业务语义。

**Performance Goals**:
- 保持现有流式发布窗口（50ms leading/trailing 合并）、逐字显示（15 字/秒基准）与自动跟随性能不回退；
- 卡片展开/收起只影响本地 Compose 状态，不触发仓库/数据库读写、不重建流式内容解析缓存；
- 来源默认最多渲染 3 条，展开后最多展示工具上限 5 条，避免长列表一次性撑高消息项。

**Constraints**:
- 视觉严格对齐设计稿第 5 个界面「任务与工具卡片（改版）」：计划摘要行、工具卡头部、查询摘要行、结果数量、编号来源（标题单行 + 域名副行）、查看全部入口、最终回答、紧凑上下文胶囊与带对勾的工具开关；
- 任务计划完成态默认折叠单行；执行中默认展开步骤；工具卡默认展示紧凑正文（头部 + 参数摘要 + 结果 + 前 3 条来源），头部可收起/展开；每个卡片状态独立；
- 不显示原始参数 JSON；搜索结果摘要不重复列标题；来源缺失安全兜底；触控区域 ≥ 48dp；不新增硬编码颜色，浅/深主题满足 WCAG 对比度；
- 200% 动态字号、窄屏下无重叠/裁切；普通纯文本回复、旧历史（plan/tools 为空）、无来源工具与 0 条搜索结果正常降级；
- 保持现有 MVI 单一状态源、消息状态/重试/停止/历史恢复、Markdown/流式/逐字/自动跟随与 012/013 数据模型完全兼容；零新依赖。

**Scale/Scope**: 单用户本地应用；新增约 1 个纯展示逻辑文件与 1 个契约测试文件，修改 `TaskPlanCard.kt`、`ToolInvocationCard.kt`、`MessageItems.kt`、`ChatUiState.kt`（如需展示辅助类型）、`ChatViewModel.kt` 映射、`ContextStatusBar.kt`、`ToolToggleBar.kt`、`ChatIcons.kt`、`BrandPalette.kt`/`ChatVisualTokens.kt`、`ChatScreen.kt`（仅必要间距）及测试；不改数据库与网络协议。

**Key Dependency Versions**: 无新增或升级依赖。

**Compatibility**: `MessageUiModel`/`TaskPlanUiModel`/`TaskStepUiModel`/`ToolInvocationUiModel` 现有字段保持可用；`ToolInvocationUiModel.argumentsSummary` 仍为参数摘要字段但内容改为人类可读摘要；现有 testTag（`message_bubble_{id}`、`task_plan_card_{messageId}`、`task_step_{taskKey}`、`task_step_status_{taskKey}`、`tool_card_{id}`、`tool_status_{id}`、`tool_source_{id}_{index}`、`context_status_text`、`context_compact_button`、`tools_toggle`、`web_search_toggle`）保留；旧历史数据展示自动降级。

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| 原则/约束 | 结论 | 计划中的落实方式 |
|---|---|---|
| I. 规格驱动开发 | PASS | 实现严格映射 FR-001~022、SC-001~008；`spec.md`/`plan.md`/`tasks.md` 与代码同变更提交；视觉基准为本地设计稿，不引入规格外行为。 |
| II. 测试优先（不可协商） | PASS | 先写失败 JVM 测试覆盖展示纯逻辑与 token 对比度，再实现；全量既有测试回归；视觉/主题/字号/触控通过模拟器人工验收；不新增仪器化测试。 |
| III. 简洁性 | PASS | 零新依赖；复用现有 UI 模型与 tokens；只增加一个纯展示逻辑文件和必要图标/token，不引入第二状态源或持久化展开状态；无投机抽象。 |
| IV. 可观测性 | PASS | 不新增敏感日志；保留现有流式/任务/工具日志行为；展示层错误使用既有脱敏错误文本，不输出原始参数/结果到日志。 |
| V. 版本与兼容性 | PASS | 无数据库/协议/依赖变更；UI 模型字段与 testTag 兼容；普通消息与旧历史数据降级展示；无需主版本递增。 |
| VI. Kotlin 与 MVI 架构 | PASS | 全 Kotlin/Compose；仍以 `ChatUiState` 单一状态源渲染；展示派生逻辑放纯函数，展开/收起为组件内临时 UI 状态，业务/副作用仍在 ViewModel/仓库。 |
| VII. 流式响应与多轮对话 | PASS | 不改流式发布/逐字/Markdown/自动跟随；最终回答仍由现有 `StreamingAssistantContent` 渲染；卡片展开/收起不打断流式内容或滚动跟随。 |
| 附加约束：Android + Kotlin/MVI/流式 | PASS | 保持单模块 Android/Kotlin/MVI/流式架构。 |
| 附加约束：密钥/隐私 | PASS | 不触碰密钥/网络/存储；不记录用户内容；来源 URL 点击沿用 `LocalUriHandler` 并安全捕获异常。 |
| 附加约束：生成文件不手改 | PASS | 不涉及生成文件；Room schema 不变。 |
| 附加约束：偏离需记录 | PASS | 无 MUST 类规则偏离；Complexity Tracking 记录展示状态本地化与纯函数抽取说明。 |

**Phase 0 gate**: PASS（无 NEEDS CLARIFICATION；决策见 `research.md` R-1~R-7）。
**Post-Phase 1 re-check**: PASS（`data-model.md`、`contracts/ui-tool-card-contract.md`、`quickstart.md` 与上述原则一致）。

## Project Structure

### Documentation (this feature)

```text
specs/014-ai-reply-card-redesign/
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/
│   └── ui-tool-card-contract.md
├── checklists/
│   └── requirements.md
└── tasks.md                 # 由 /speckit-tasks 生成，不在本阶段创建
```

### Source Code (repository root)

```text
app/src/main/kotlin/com/specktest/chat/
├── ui/
│   ├── components/
│   │   └── ChatIcons.kt                 # 新增 Check/ChevronDown/Calculator/Clock 等手绘图标（如需要）
│   ├── theme/
│   │   ├── BrandPalette.kt              # 新增 success/successContainer 浅/深色
│   │   └── ChatVisualTokens.kt          # 透传 successContent/successContainer
│   └── chat/
│       ├── ToolCardPresentation.kt      # 新增：参数摘要、来源标题/域名、计划摘要、结果标题、默认来源预览
│       ├── TaskPlanCard.kt              # 改版：扁平单行摘要 + 可展开步骤
│       ├── ToolInvocationCard.kt        # 改版：紧凑头部/参数行/结果行/紧凑来源/展开收起
│       ├── MessageItems.kt              # 调整 AI 回复卡内层次/间距，最终回答紧随工具区
│       ├── ChatViewModel.kt             # 仅调整 ToolInvocationUiModel.argumentsSummary 映射为人类可读摘要
│       ├── ChatUiState.kt               # 如需新增展示辅助类型（尽量少改，不改业务字段）
│       ├── ContextStatusBar.kt          # 文案单行省略/紧凑适配
│       ├── ToolToggleBar.kt             # 选中态增加对勾图标
│       └── ChatScreen.kt                # 仅必要布局/底部间距协调（不改自动跟随逻辑）
app/src/test/kotlin/com/specktest/chat/
├── ui/chat/ToolCardPresentationTest.kt  # 新增纯逻辑测试
├── ui/chat/ChatViewModelTest.kt         # 更新/补充映射断言
├── ui/theme/ThemeTokensTest.kt          # 扩展成功状态色对比度/无硬编码色
└── ui/chat/...                          # 既有 ContextCapsule/Streaming/AutoFollow 回归
design/rechat-ui-mockup.html             # 本地设计稿（被 .gitignore 忽略，不提交）
```

**Structure Decision**: 复用现有单模块 Compose UI 结构，只新增 `ui/chat/ToolCardPresentation.kt` 纯逻辑文件；`TaskPlanCard`/`ToolInvocationCard`/`MessageItems` 负责渲染与本地交互状态；`ChatViewModel` 只做展示字段映射；不新增业务状态、不修改 Room/领域模型/接口。

## 实现要点

1. **展示纯逻辑（FR-002~009、016、019）**
   - `ToolCardPresentation.kt` 提供纯函数：
     - `toolArgumentSummary(toolName, argumentsJson)`：`web_search` → `搜索：<query>`；`calculator` → `计算：<expression>`；`current_time` → 空；其他工具解析对象生成安全键值摘要，非法 JSON 返回空或原始截断安全文本（不显示花括号 JSON）；
     - `sourceDomain(url)`：从合法 URL 提取 host 并去除 `www.`，失败返回空/安全占位；
     - `sourceDisplayTitle(title, url)`：标题空白回退 URL/域名；
     - `planSummary(plan)`：统计成功步骤/总步骤、计划状态文案、重规划次数，生成 `"x/y 步骤成功 · 状态"`；成功/活跃/失败标识；
     - `toolResultHeadline(invocation)`：失败返回脱敏错误；有来源返回 `"找到 N 条结果"`；无来源返回现有 `resultSummary`/空；
     - `visibleSources(sources, expanded)`：默认前 3 条，展开全部（不重复编号）。
   - 所有函数纯 Kotlin 可 JVM 单测，组件不内嵌格式化分支。

2. **任务计划卡片（FR-002~004、011、013~014）**
   - `TaskPlanCard` 改为 AI 卡片内的扁平摘要区：单行行首为成功/活跃/失败状态图标，标题“任务计划”，中间摘要 `x/y 步骤成功 · 状态`（含重规划次数），尾部展开/收起箭头；整行可点击且触控高度 ≥ 48dp。
   - 默认状态：`PLANNING/EXECUTING` 默认展开步骤；`COMPLETED/FAILED/CANCELLED` 默认折叠；用户手动切换后保留本次卡片实例选择；保留 `task_plan_card_{messageId}`、`task_step_{taskKey}`、`task_step_status_{taskKey}`；新增 `task_plan_toggle_{messageId}`、`task_plan_summary_{messageId}` 等锚点。
   - 展开区域：可选计划目标、步骤列表（标题/工具/依赖/状态徽章/结果摘要/错误摘要/并行标记），保持步骤顺序与既有状态文案；成功使用成功色+对勾，运行中 spinner+brand，失败 error，跳过/取消中性。
3. **工具卡片（FR-005~010、012、014）**
   - `ToolInvocationCard` 改为轻量 `pageBackground` 子面板（圆角 14dp、边框 `outline`、无阴影/弱层次）：头部（图标容器 + `displayName` + 状态徽章 + 展开箭头）点击切换正文；参数摘要行（`argumentsSummary` 为空则不显示）；结果行（有来源：`找到 N 条结果` + `来源 N`；无来源：结果摘要；失败：错误；截断提示）；来源列表默认最多 3 条，每条 `序号 + 单行省略标题 + 下一行域名`，来源行触控高度 ≥ 48dp 且点击调用 `LocalUriHandler.openUri`（安全捕获异常）；超过 3 条显示 `查看全部 N 条来源` / `收起来源` 按钮（≥48dp）。
   - 默认展示紧凑正文（设计稿状态），头部可收起仅保留头部；每张卡 `expanded`/`showAllSources` 本地独立；保留 `tool_card_{id}`、`tool_status_{id}`、`tool_source_{id}_{index}`，新增 `tool_card_header_{id}`、`tool_argument_summary_{id}`、`tool_result_summary_{id}`、`tool_show_all_sources_{id}`、`tool_source_domain_{id}_{index}`。
   - `ChatViewModel.toUiModel` 的 `argumentsSummary` 改为调用 `toolArgumentSummary`。
4. **AI 消息组合与最终回答（FR-001、011、012、015~016）**
   - `AssistantMessageCard` 内按任务计划区（可选）→ 工具卡列表 → 最终回答顺序排列；任务计划直接嵌在外层 AI 卡片内不再套一层独立 bordered card；工具卡间距 6–8dp；最终回答保留 `StreamingAssistantContent`/光标/逐字/Markdown 不变。
   - 纯文本消息不渲染空任务/工具区域；`showCard` 仍由正文/工具/计划任一存在决定。
   - `ChatScreen` 保持现有列布局与自动跟随；卡片高度变化由现有 `FollowLayoutObservation` 处理；检查底部 `contentPadding` 与底部栏间距，确保最后消息不被裁切。
5. **主题、图标、底部栏（FR-017~019、021）**
   - `BrandPalette`/`ChatVisualTokens` 新增 `success`、`successContainer`（浅色 `#177A4C` on `#E9F8F0`，深色 `#7AD6A7` on `#153326`，实现时通过对比度测试校验）；`ChatIcons` 增加 `Check`、`ChevronDown`（可旋转）、`Calculator`、`Clock` 等手绘图标。
   - `ContextStatusBar` 的 `contextCapsuleLabel` 文本 `maxLines = 1`、`overflow = Ellipsis`，保持现有文案与 testTag；`ToolToggleBar` 选中 chip 添加 `Check` 图标 + 间距，保持 48dp 触控与 testTag。
   - 不新增硬编码颜色（`ThemeTokensTest` 审计）；状态不只依赖颜色（图标/文案）。
6. **兼容与回归（FR-013~016、020、022）**
   - 不改 `TaskPlanUiModel`/`TaskStepUiModel` 业务字段与仓库映射；不持久化展开状态；旧历史 `taskPlan=null`/`toolInvocations=[]` 与无来源工具正常；保留现有 `MessageVisualState`、状态行/重试/停止/复制行为与流式发布/逐字/自动跟随测试。

## Complexity Tracking

| Violation/说明 | Why Needed | Simpler Alternative Rejected Because |
|---|---|---|
| 新增 `ToolCardPresentation.kt` 纯展示逻辑文件 | 参数摘要、来源域名/标题、计划摘要、来源分页等规则需要 JVM 单测且避免在多个 Composable 中重复分支 | 全部写在 Composable 内无法低成本单测，且容易在计划/工具卡中产生重复格式化逻辑 |
| 卡片展开/收起、来源展开状态放在组件本地临时状态 | 规范要求临时交互且不修改持久化数据；每张卡片独立 | 放进 `ChatUiState` 会引入第二状态源/需要新 Intent 与持久化假设，超出纯展示改版范围 |

无宪法 MUST 规则违反；新增纯逻辑文件与本地 UI 状态为满足 FR-002~010、021 的最小设计。
