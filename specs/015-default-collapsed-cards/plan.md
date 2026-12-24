# Implementation Plan: 任务计划与结果卡片默认收起

**Branch**: `015-default-collapsed-cards` | **Date**: 2026-12-23 | **Spec**: [spec.md](./spec.md)

## Summary

在 feature 014 改版后的卡片样式基础上，把**默认展开**调整为**默认收起**：

1. **任务计划卡片**：所有状态（规划中/执行中/已完成/失败/已取消）初始与重新进入会话均收起为单行摘要；移除“执行中默认展开/状态变化自动展开”逻辑；用户点击摘要行才展开，展开后状态更新保持展开，手动收起或卡片/会话切换恢复默认收起。
2. **工具/结果卡片**：所有状态（运行中/成功/失败/已取消）初始与重新进入会话均收起为紧凑头部（图标/名称/状态徽章/展开箭头）；参数摘要、结果/错误、截断提示、来源与“查看全部来源”默认全部隐藏；用户点击头部展开，状态更新保持用户选择，其他卡片不受影响。
3. **纯逻辑策略与测试**：新增 `CardCollapsePolicy`（默认收起、切换、内容更新保持状态），用 JVM 测试锁定默认与更新语义；复用 feature 014 既有展示格式化/状态/来源规则，不改持久化、调度、工具、上下文、主题与流式逻辑。

## Technical Context

**Language/Version**: Kotlin 2.0.21（JVM 17）

**Primary Dependencies**: 沿用现有锁定版本，不新增依赖：Jetpack Compose（BOM 2024.12.01、Material3）、Lifecycle/ViewModel、Coroutines/Flow、kotlinx.serialization（现有）。

**Storage**: 不修改 Room schema、DataStore、网络协议或持久化字段；卡片展开/来源展开仍为 Composable 本地临时状态（`rememberSaveable`），切换会话/重新打开历史/重启后恢复默认收起。

**Testing**:
- 新增 JVM `CardCollapsePolicyTest`：默认值 `DEFAULT_EXPANDED=false`、`toggled` 反转、`afterContentUpdate` 保持展开/收起状态不变；
- 回归 `ToolCardPresentationTest`、`ThemeTokensTest`、`ChatViewModelTest`、`ContextCapsuleLogicTest`、`AutoFollowPolicyTest`、`StreamingPublishTest`、`TypewriterRevealTest` 等全量既有 JVM 测试；
- 模拟器人工验收 `quickstart.md` §3.1~3.5：各状态默认收起、独立展开/收起、状态更新保持、会话切换/历史恢复默认收起、主题/字号/流式与旧历史兼容；不新增/运行仪器化测试（项目约定）。

**Target Platform**: Android 手机应用；`minSdk 26`、`targetSdk 35`、`compileSdk 35`；浅色/深色主题、100%–200% 动态字号、edge-to-edge、软键盘。

**Project Type**: Android 单模块移动应用（`app/`）；改动仅限 `ui/chat` 两张卡片与新增小策略文件及 JVM 测试；不触及 `data/`、`domain/`、`di/` 业务语义。

**Performance Goals**:
- 默认收起减少首帧/流式更新时需组合的内容，保持既有 50ms 流式发布窗口、逐字显示与自动跟随性能不回退；
- 展开/收起只改变本地 Boolean 状态，不触发数据库/仓库读写、不重建消息数据或流式解析缓存。

**Constraints**:
- 任务计划卡片：所有状态默认 `planExpanded=false`，只显示现有 `planSummary` 摘要行（状态图标、“任务计划”、`x/y 步骤成功 · 状态`、重规划标记、展开箭头）；点击 >48dp 摘要行展开/收起；状态变化绝不自动展开默认收起卡片；已手动展开后状态更新保持展开；
- 工具/结果卡片：所有状态默认 `toolExpanded=false`，只显示头部（工具图标、`displayName`、状态徽章、展开箭头）；参数摘要/结果/错误/截断提示/来源/查看全部全部隐藏；状态变化头部实时更新但保持收起；已手动展开后保持展开并更新内容；
- 各卡片展开状态互相独立；`showAllSources` 默认 `false`，仅展开工具卡后可操作；切会话/历史重开/重启恢复默认收起；
- 保留 feature 014 的展示规则、testTag（`task_plan_card_{messageId}`/`task_plan_summary_{messageId}`/`task_plan_toggle_{messageId}`/`task_step_{taskKey}`/`task_step_status_{taskKey}`/`tool_card_{id}`/`tool_card_header_{id}`/`tool_status_{id}`/`tool_argument_summary_{id}`/`tool_result_summary_{id}`/`tool_show_all_sources_{id}`/`tool_source_{id}_{index}`/`tool_source_domain_{id}_{index}`）、48dp 触控、主题 token 与状态语义；
- 普通纯文本回答、旧历史缺失字段、无参数/无来源/0 结果工具正常降级；最终回答 Markdown/流式/逐字/自动跟随与停止/重试/历史恢复不变；零新依赖、无硬编码颜色。

**Scale/Scope**: 小范围交互改版：新增 1 个纯策略文件与 1 个 JVM 测试文件，修改 `TaskPlanCard.kt`、`ToolInvocationCard.kt` 两个文件；不修改展示纯逻辑/主题/消息组合/底部栏/数据库。

**Key Dependency Versions**: 无新增或升级依赖。

**Compatibility**: 保留 feature 014 展示纯函数、tokens、testTags 与组件对外签名；`MessageUiModel`/`TaskPlanUiModel`/`ToolInvocationUiModel` 数据不变；feature 014 文档保留历史记录，本特性契约覆盖默认展开状态规则。

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| 原则/约束 | 结论 | 计划中的落实方式 |
|---|---|---|
| I. 规格驱动开发 | PASS | 映射 FR-001~016、SC-001~006；`spec.md`/`plan.md`/`tasks.md` 与代码同变更提交；仅调整卡片默认展开/收起状态，不扩展范围。 |
| II. 测试优先（不可协商） | PASS | 新增 `CardCollapsePolicyTest` 先失败后实现，覆盖默认收起/切换/内容更新保持；全量既有 JVM 测试回归；视觉/交互/字号通过模拟器人工验收；不新增仪器化测试。 |
| III. 简洁性 | PASS | 不新增依赖/状态源/持久化字段；仅新增极小纯策略对象并修改两处初始状态与自动展开逻辑为默认收起；复用 feature 014 全部展示逻辑。 |
| IV. 可观测性 | PASS | 不新增敏感日志；不改变现有任务/工具/流式日志；错误脱敏文本仅在展开后展示，不写日志。 |
| V. 版本与兼容性 | PASS | 无数据库/协议/依赖变更；组件签名、testTag、展示规则、状态语义保持不变；展开状态本就不持久化，满足历史兼容。 |
| VI. Kotlin 与 MVI 架构 | PASS | 全 Kotlin/Compose；仍以 `ChatUiState` 单一业务状态源；展开状态为组件本地临时 UI 状态，业务/副作用不变。 |
| VII. 流式响应与多轮对话 | PASS | 不改流式/逐字/Markdown/自动跟随路径；收起卡片仅减少展示高度，最终回答仍实时流式；停止/重试/切换语义不变。 |
| 附加约束：Android + Kotlin/MVI/流式 | PASS | 保持单模块 Android/Kotlin/MVI/流式架构。 |
| 附加约束：密钥/隐私 | PASS | 不触碰密钥/网络/存储；不在日志新增用户内容；来源链接点击沿用既有安全捕获。 |
| 附加约束：生成文件不手改 | PASS | 不涉及生成文件；Room schema 不变。 |
| 附加约束：偏离需记录 | PASS | 无 MUST 类规则偏离；Complexity Tracking 记录纯策略文件与本地展开状态说明。 |

**Phase 0 gate**: PASS（无 NEEDS CLARIFICATION；决策见 `research.md` R-1~R-6）。
**Post-Phase 1 re-check**: PASS（`data-model.md`、`contracts/card-default-collapse-contract.md`、`quickstart.md` 与上述原则一致）。

## Project Structure

### Documentation (this feature)

```text
specs/015-default-collapsed-cards/
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/
│   └── card-default-collapse-contract.md
├── checklists/
│   └── requirements.md
└── tasks.md                 # 由 /speckit-tasks 生成，不在本阶段创建
```

### Source Code (repository root)

```text
app/src/main/kotlin/com/specktest/chat/ui/chat/
├── CardCollapsePolicy.kt        # 新增：默认收起/切换/内容更新保持策略
├── TaskPlanCard.kt              # 修改：移除活跃默认展开/状态自动展开；所有状态默认收起
├── ToolInvocationCard.kt        # 修改：所有状态默认收起，仅展示头部；展开后展示完整详情
app/src/test/kotlin/com/specktest/chat/ui/chat/
├── CardCollapsePolicyTest.kt    # 新增：默认值/toggle/内容更新保持
└── ...                          # 既有 ToolCardPresentationTest 等全量回归
specs/015-default-collapsed-cards/  # 本特性文档
design/rechat-ui-mockup.html         # 本地设计稿（ignored，不提交）
```

**Structure Decision**: 复用 feature 014 的卡片与纯展示逻辑；仅新增一个无副作用 `CardCollapsePolicy` 纯对象承载可测试的默认/保持规则，改动限定在两张卡片的本地展开状态初始化与交互切换，不改任何数据/业务层。

## 实现要点

1. **折叠策略纯逻辑（FR-001、FR-004、FR-005、FR-008~011）**
   - `CardCollapsePolicy`：
     - `const val DEFAULT_EXPANDED = false`
     - `fun toggled(current: Boolean): Boolean = !current`
     - `fun afterContentUpdate(current: Boolean): Boolean = current`
   - 语义：任何卡片首次/重新进入默认收起；用户点击切换；状态/结果/计划步骤更新不改变当前展开状态（既不会自动展开也不会自动收起）。
   - JVM `CardCollapsePolicyTest` 覆盖默认 false、从 false/true 切换、内容更新保持 false/true。
2. **任务计划卡片（FR-001~004、FR-012~013）**
   - `TaskPlanCard.kt`：移除 `defaultPlanExpanded(status)` 与 `LaunchedEffect(plan.status)` 自动同步逻辑；`expanded` 初始化 `CardCollapsePolicy.DEFAULT_EXPANDED`（`rememberSaveable(messageId, plan.planId)`），点击摘要行调用 `CardCollapsePolicy.toggled(expanded)`；无需 `userToggled`（状态更新不改 `expanded`）。
   - 收起态仅渲染单行摘要（`PlanStatusGlyph` + “任务计划” + `planSummary.metaText` + 展开箭头），保持 `task_plan_summary_*`/`task_plan_toggle_*`/`task_plan_card_*` 与可访问性语义；展开态保留现有目标与步骤满足 feature 014 所有展示规则；底部现有分隔线保留。
   - 重规划/new plan（planId 变化）重新默认收起；同 plan 状态更新保持用户选择。
3. **工具/结果卡片（FR-005~010、FR-012~013）**
   - `ToolInvocationCard.kt`：`expanded` 初始化 `CardCollapsePolicy.DEFAULT_EXPANDED`（`rememberSaveable(invocation.id)`）；头部点击使用 `CardCollapsePolicy.toggled(expanded)`；`showAllSources` 仍默认 false。
   - 收起态只渲染头部（工具图标 + `displayName` + `ToolStatusBadge` + 展开箭头）；`if (expanded)` 内的参数摘要、结果/错误、截断提示、来源列表、查看全部来源全部隐藏；头部状态徽章随现有 Flow 状态实时更新。
   - 展开态完全沿用 feature 014 行为（参数摘要、`resultPresentation`、来源前 3 条、展开全部、来源点击、48dp 触控、testTag、语义）；状态/结果更新不改变 `expanded`，已展开卡片内容实时刷新。
4. **交互与兼容验证（FR-009~016）**
   - 不修改 `MessageItems.kt` 顺序/最终回答、`ChatScreen.kt` 自动跟随、`ToolCardPresentation.kt` 格式化、主题 tokens、`ChatViewModel` 映射、仓库/数据库；
   - 多卡片各自独立状态；切换会话重新组合新 key 的 `rememberSaveable` 默认收起；历史重新打开/重启默认收起；普通纯文本消息无卡片逻辑变化；
   - 检查 200%/深色/窄屏下收起头部与展开内容仍符合 feature 014 的 48dp/无重叠/省略规则。

## Complexity Tracking

| Violation/说明 | Why Needed | Simpler Alternative Rejected Because |
|---|---|---|
| 新增 `CardCollapsePolicy.kt` 纯策略对象 | 默认收起与“内容更新保持状态”需要明确、可测试的契约；避免两处卡片各自写死初始值与更新逻辑 | 直接在每个 Composable 写 `false`/`!expanded` 无法用 JVM 单测锁定默认与状态更新语义，后续容易回归为自动展开 |
| 卡片展开状态继续保留在组件本地 `rememberSaveable` | 规格要求临时状态、不持久化、切会话/历史默认收起；保持 feature 014 架构 | 放入 `ChatUiState`/Room 会引入第二状态源与持久化语义，超出纯展示改版范围 |

无宪法 MUST 规则违反；仅新增极小纯策略对象与两处默认状态调整。
