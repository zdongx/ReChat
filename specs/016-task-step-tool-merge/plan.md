# Implementation Plan: 任务步骤合并工具信息与任务编号

**Branch**: `016-task-step-tool-merge` | **Date**: 2026-12-23 | **Spec**: [spec.md](./spec.md)

## Summary

按照新版设计稿 `design/rechat-ui-mockup.html` 中的「任务与工具（新一版）」调整 AI 回复：

1. **存在任务计划时合并展示**：`AssistantMessageCard` 不再渲染独立工具卡片；将 `message.toolInvocations` 传给 `TaskPlanCard`，每个步骤显示“任务N”编号，并在步骤内整合工具展示名、依赖（“依赖 任务X”）、状态、结果摘要与来源入口。
2. **任务步骤纯展示合并逻辑**：新增 `TaskStepToolPresentation`（按展示顺序生成任务编号与依赖标签、按 `toolInvocationId` 关联工具调用、优先使用关联工具的结果/错误/来源/截断并安全回退步骤数据、决定是否显示“查看 N 条来源”）。
3. **来源按需展开**：任务步骤结果旁提供“查看 N 条来源 / 收起来源”入口，展开后在工作步骤内显示序号 + 单行标题 + 域名的来源列表；来源展开状态按步骤本地临时保存，不影响任务计划/其他步骤；无任务计划消息继续保留 feature 014/015 的紧凑工具卡及默认收起行为。
4. **兼容与测试**：`TaskStepUiModel` 增加可选 `toolInvocationId` 并映射；不改 Room/领域/仓库/工具/调度/上下文/日志；新增 JVM 合并逻辑测试，既有全量测试与模拟器人工验收回归。

## Technical Context

**Language/Version**: Kotlin 2.0.21（JVM 17）

**Primary Dependencies**: 沿用现有锁定版本，不新增依赖：Jetpack Compose（BOM 2024.12.01、Material3）、Lifecycle/ViewModel、Coroutines/Flow、kotlinx.serialization（现有）。

**Storage**: 不修改 Room schema、DataStore、网络协议与持久化字段。`TaskStepEntity.toolInvocationId` 已持久化并由领域模型 `TaskStep.toolInvocationId` 携带；仅需在 `TaskStepUiModel` 暴露该字段用于展示合并。任务步骤来源展开状态为组件本地临时状态，不持久化。

**Testing**:
- 新增 JVM `TaskStepToolPresentationTest`：任务编号（按 stepOrder 排序）、依赖标签映射与未知依赖安全处理、按 `toolInvocationId` 合并工具展示名/结果摘要/错误/截断/来源、无关联回退步骤数据、失败/取消/跳过优先且隐藏来源入口、来源 0/1/N 条入口规则；
- 更新 `ChatViewModelTest`：`TaskStepUiModel.toolInvocationId` 映射；
- 回归 `ToolCardPresentationTest`、`CardCollapsePolicyTest`、`ThemeTokensTest`、`StreamingPublishTest`、`AutoFollowPolicyTest`、`TypewriterRevealTest` 及全量既有 JVM 测试；
- 真实布局、交互、来源点击、主题/200% 字号、历史与流式行为通过 `quickstart.md` 模拟器人工对照设计稿验收；不新增/运行仪器化测试（项目约定）。

**Target Platform**: Android 手机应用；`minSdk 26`、`targetSdk 35`、`compileSdk 35`；浅色/深色主题、100%–200% 动态字号、edge-to-edge、软键盘。

**Project Type**: Android 单模块移动应用（`app/`）；改动集中于 `ui/chat` 展示模型/纯逻辑/卡片组合/ViewModel 映射与对应 JVM 测试；不改 `data/`、`domain/`（除复用现有字段）、`di/` 业务语义。

**Performance Goals**:
- 任务计划存在时不再组合独立工具卡，减少节点与高度；步骤合并为纯函数计算（步骤 ≤10、来源 ≤5），开销可忽略；
- 保持 50ms 流式发布窗口、逐字显示与自动跟随不回退；来源按需展开仅渲染当前步骤展开的来源。

**Constraints**:
- 设计基准为 `design/rechat-ui-mockup.html` 第 5 个界面「任务与工具（新一版）」：步骤编号“任务1/任务2”、步骤内工具名/依赖/状态/结果、搜索结果旁“查看 N 条来源”、无重复工具卡、最终回答紧随其后；
- 任务编号按当前有效步骤展示顺序（`stepOrder` 排序）从 1 连续生成；依赖展示为“依赖 任务X”，未知/缺失依赖安全省略；
- 存在任务计划时在整个助手消息中隐藏独立工具卡（包括未被当前步骤关联的遗留工具记录，不删除数据）；无任务计划消息保留既有默认收起的工具卡；
- 任务步骤工具数据优先来自 `toolInvocationId` 关联的 `ToolInvocationUiModel`（displayName/status/resultSummary/errorMessage/sources/truncated），关联缺失时回退步骤自身 `displayToolName`/`resultSummary`/`errorMessage`；
- 成功且有来源时步骤结果展示“找到 N 条结果”+“查看 N 条来源”；点击在步骤内展开全部来源（现有工具上限 ≤5），显示序号/单行标题/域名，有效 URL 可点击；失败/取消/跳过不显示来源入口；0 条来源不显示入口；
- 任务计划默认收起沿用 015；收起态不显示步骤/编号/工具/结果/来源入口；步骤来源展开状态按步骤本地保存，不影响计划/其他步骤；来源行/入口触控 ≥48dp，状态不只靠颜色；
- 不修改既有展示格式化 `ToolCardPresentation`（除新增复用必要时保持函数兼容）、主题 tokens、最终回答 `StreamingAssistantContent`/StatusRow、流式/逐字/Markdown/自动跟随、消息状态/停止/重试/历史恢复；零新依赖、无硬编码颜色、无敏感日志。

**Scale/Scope**: 新增 1 个纯展示逻辑文件与 1 个 JVM 测试文件；修改 `ChatUiState.kt`（TaskStepUiModel 可选字段）、`ChatViewModel.kt`（映射）、`TaskPlanCard.kt`（步骤展示与来源展开）、`MessageItems.kt`（任务计划存在时隐藏工具卡并传参）；复用 `ToolInvocationCard.kt` 无任务计划路径与 `ToolCardPresentation.kt` 既有结果/来源格式化；不改数据库/网络/领域逻辑。

**Key Dependency Versions**: 无新增或升级依赖。

**Compatibility**: `TaskStepUiModel.toolInvocationId` 带默认 null 兼容既有构造/测试；无任务计划消息工具卡完全保持 feature 014/015 行为；现有 testTag 保留，新增任务步骤标签/依赖/结果/来源锚点；旧历史缺关联时回退步骤数据安全展示。

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| 原则/约束 | 结论 | 计划中的落实方式 |
|---|---|---|
| I. 规格驱动开发 | PASS | 严格映射 FR-001~016、SC-001~006；`spec.md`/`plan.md`/`tasks.md` 与代码同变更提交；设计稿第 5 界面为基准。 |
| II. 测试优先（不可协商） | PASS | 新增 `TaskStepToolPresentationTest` 先失败再实现，覆盖编号/依赖/合并/来源入口/失败回退；更新 ViewModel 映射测试；全量既有 JVM 回归；视觉交互人工验收；不新增仪器化测试。 |
| III. 简洁性 | PASS | 零新依赖/新表/新状态源；复用 ToolInvocation 数据与 `ToolCardPresentation` 结果/来源规则；仅新增必要合并纯逻辑与步骤来源本地状态；`toolInvocationId` 为已有领域字段的展示透传。 |
| IV. 可观测性 | PASS | 不新增敏感日志；保持既有任务/工具/流式日志；错误信息沿用脱敏文案，仅在 UI 展示，不写入日志。 |
| V. 版本与兼容性 | PASS | 无数据库/协议/依赖破坏性变更；`TaskStepUiModel` 新字段带默认值；无任务计划消息工具卡行为不变；历史数据安全回退。 |
| VI. Kotlin 与 MVI 架构 | PASS | 全 Kotlin/Compose；`ChatUiState` 仍为单一业务状态源；合并逻辑纯函数在 UI 展示层；来源/卡片展开为组件临时状态；业务/副作用不变。 |
| VII. 流式响应与多轮对话 | PASS | 最终回答继续使用现有流式/逐字/Markdown/自动跟随；合并只影响任务/工具展示区域；停止/重试/历史/多轮上下文不变。 |
| 附加约束：Android + Kotlin/MVI/流式 | PASS | 保持单模块 Android/Kotlin/MVI/流式架构。 |
| 附加约束：密钥/隐私 | PASS | 不触碰密钥/网络/存储；来源点击沿用 `LocalUriHandler` + 安全捕获；不记录用户内容/参数/结果。 |
| 附加约束：生成文件不手改 | PASS | 不涉及生成文件；Room schema 不变。 |
| 附加约束：偏离需记录 | PASS | 无 MUST 类规则偏离；Complexity Tracking 记录映射字段与来源本地状态说明。 |

**Phase 0 gate**: PASS（无 NEEDS CLARIFICATION；决策见 `research.md` R-1~R-6）。
**Post-Phase 1 re-check**: PASS（`data-model.md`、`contracts/task-step-tool-merge-contract.md`、`quickstart.md` 与上述原则一致）。

## Project Structure

### Documentation (this feature)

```text
specs/016-task-step-tool-merge/
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/
│   └── task-step-tool-merge-contract.md
├── checklists/
│   └── requirements.md
└── tasks.md                 # 由 /speckit-tasks 生成，不在本阶段创建
```

### Source Code (repository root)

```text
app/src/main/kotlin/com/specktest/chat/
├── ui/chat/
│   ├── TaskStepToolPresentation.kt    # 新增：任务编号/依赖标签/合并工具数据/来源入口规则
│   ├── ChatUiState.kt                 # TaskStepUiModel 增加可选 toolInvocationId
│   ├── ChatViewModel.kt               # TaskStep 映射补 toolInvocationId
│   ├── TaskPlanCard.kt                # 步骤显示任务N、合并工具信息、来源按需展开
│   ├── MessageItems.kt                # 有 taskPlan 时隐藏独立工具卡并传入 toolInvocations
│   ├── ToolInvocationCard.kt          # 无任务计划消息保留既有工具卡路径（不改或最小复用）
│   ├── ToolCardPresentation.kt        # 复用 resultPresentation/visibleSources（保持兼容）
│   └── CardCollapsePolicy.kt          # 复用默认收起策略（不改）
app/src/test/kotlin/com/specktest/chat/
├── ui/chat/TaskStepToolPresentationTest.kt  # 新增纯逻辑测试
└── ui/chat/ChatViewModelTest.kt             # 映射 toolInvocationId 断言
design/rechat-ui-mockup.html                  # 本地设计稿（ignored，不提交）
```

**Structure Decision**: 复用 feature 014/015 的卡片体系与纯展示逻辑；新增一个纯合并展示文件承载编号/依赖/合并回退/来源入口规则；`TaskStepUiModel` 仅透传已有 `toolInvocationId`；`MessageItems` 根据任务计划存在性切换工具卡可见性，不改领域/数据/调度逻辑。

## 实现要点

1. **合并纯逻辑（FR-001~010、FR-012）**
   - `TaskStepToolPresentation.kt`：
     - `fun taskLabel(index: Int): String = "任务${index + 1}"`（按展示顺序 0-based 调用）
     - `data class TaskStepToolUiModel(...)` 字段：`step: TaskStepUiModel`、`taskNumber: Int`、`taskLabel: String`、`dependencyLabels: List<String>`、`toolDisplayName: String`、`resultText: String`、`isFailure: Boolean`、`truncated: Boolean`、`sources: List<SearchSource>`、`showSourcesAction: Boolean`、`parallelizable: Boolean`（展示派生，不持久化）
     - `fun buildTaskStepToolUiModels(plan: TaskPlanUiModel, invocations: List<ToolInvocationUiModel>): List<TaskStepToolUiModel>`：
       - 步骤先按 `stepOrder` 排序再编号；建立 `taskKey -> "任务N"` 映射；
       - 依赖标签遍历 `step.dependsOn`：存在于映射则 `"依赖 ${label}"`（去重），未知省略；
       - 通过 `step.toolInvocationId` 在 `invocations` 中查找关联工具；工具展示名优先关联 `displayName`，否则 `step.displayToolName.ifBlank { toolName }`；
       - 结果规则：失败（步骤/关联失败或错误非空）→ 脱敏错误（步骤 errorMessage 优先、否则关联 errorMessage）；取消/跳过 → 对应状态文案；成功 → 关联有来源时 `"找到 N 条结果"`，否则关联 `resultSummary`/步骤 `resultSummary`/`"已完成"`；运行中/待执行无结果时为空；
       - 来源规则：仅步骤状态为 SUCCESS、关联工具无失败且 `sources` 非空时返回来源并 `showSourcesAction=true`；否则空/false；
       - 截断：仅成功且关联 `truncated=true` 时 true。
   - 纯函数 JVM 测试覆盖编号、依赖、合并/回退、状态优先级、来源入口 0/1/N、截断。
2. **展示模型与 ViewModel 映射（FR-009、FR-012）**
   - `ChatUiState.kt` `TaskStepUiModel` 末尾新增 `val toolInvocationId: Long? = null`（默认保持现有构造兼容）；
   - `ChatViewModel.TaskStep.toUiModel()` 映射 `toolInvocationId = toolInvocationId`；`ChatViewModelTest` 更新/补充断言；
   - 不修改 `MessageUiModel`/`ToolInvocationUiModel`/领域模型/数据库。
3. **助手消息与任务步骤渲染（FR-001~008、FR-010~013）**
   - `MessageItems.AssistantMessageCard`：`val hasTaskPlan = message.taskPlan != null`；仅当 `!hasTaskPlan && message.toolInvocations.isNotEmpty()` 渲染 `ToolInvocationCard` 列表；将 `message.toolInvocations` 传入 `TaskPlanCard(toolInvocations = ...)`；最终回答保持原位置。
   - `TaskPlanCard` 增加 `toolInvocations: List<ToolInvocationUiModel> = emptyList()` 参数；使用 `buildTaskStepToolUiModels(plan, toolInvocations)` 渲染步骤；保留默认收起与 `rememberSaveable` 展开/状态、摘要行与既有 testTags。
   - `TaskStepRow` 改版：
     - 头部：`任务N` 标签（`brandContainer`/`onBrandContainer` 小胶囊）+ 标题（weight/maxLines 2）+ 状态图标/文案（成功 Check、运行中 spinner、失败 Close、其他无图标；颜色沿用 014 状态规则）；
     - 元信息行：`toolDisplayName` + 各 `依赖 任务X` + `可并行`；
     - 结果行：非空时显示 `结果：$resultText`（失败使用 `errorContent`）；成功且有来源时同一行/紧随显示“查看 N 条来源”按钮（可点击，≥48dp，带展开箭头；`testTag("task_step_sources_toggle_${taskKey}")`）；
     - 失败/取消/跳过不显示来源入口；截断时显示“结果已截断”（`task_step_truncated_${taskKey}`）；步骤行根 `task_step_{taskKey}`、状态 `task_step_status_{taskKey}` 保留；新增 `task_step_label_{taskKey}`、`task_step_result_{taskKey}`；
     - 来源展开：每个 `TaskStepRow` 本地 `sourcesExpanded` 默认 false（`rememberSaveable(messageId, planId, step.taskKey, step.stepOrder, step.toolName)`；新计划/reset 时默认收起）；展开时调用 `visibleSources(sources, expanded = true)` 并渲染步骤内来源行（序号、单行标题、域名、有效 URL 点击 `LocalUriHandler.openUri` + `runCatching`，≥48dp；`testTag("task_source_${taskKey}_${index}")`/`domain`），不影响任务计划或其他步骤；文案切换“查看 N 条来源”/“收起来源”。
   - 任务步骤编号/依赖/结果在重规划/步骤变化后由重新计算的 `buildTaskStepToolUiModels` 自动更新；旧步骤消失后其来源状态随组合销毁。
4. **兼容与回归（FR-011、FR-014~016）**
   - 无任务计划且存在工具调用：`MessageItems` 保持原 `ToolInvocationCard` 列表（feature 014/015 默认收起/展开/来源交互不改）；
   - 同时存在任务计划与工具调用：不渲染 `ToolInvocationCard`，不论工具记录是否被当前步骤关联；不修改消息/工具持久化数据；
   - 最终回答 `StreamingAssistantContent`/光标/逐字/Markdown/自动跟随、`StatusRow`、停止/重试/历史恢复、主题 token、`ContextStatusBar`/`ToolToggleBar` 不改；
   - 旧历史无 `toolInvocationId` 或步骤无关联时回退步骤现有数据；无任务计划历史消息保留工具卡；普通纯文本消息不变。

## Complexity Tracking

| Violation/说明 | Why Needed | Simpler Alternative Rejected Because |
|---|---|---|
| `TaskStepUiModel` 新增可选 `toolInvocationId` | 展示层需将步骤与已持久化的工具调用（结果/来源/截断）准确关联；领域模型 `TaskStep.toolInvocationId` 已有，仅透传 UI 模型 | 仅按工具名/顺序猜测关联会在多工具/重规划/并行场景错配结果与来源 |
| 新增 `TaskStepToolPresentation.kt` 合并纯逻辑 | 任务编号、依赖标签、工具数据合并/回退、失败优先、来源入口规则需要统一且可 JVM 单测 | 写在 Composable 内难单测且容易与工具卡/任务步骤规则分叉 |
| 任务步骤来源展开状态保存在 `TaskStepRow` 本地 | 规格要求按步骤按需展开且不持久化/不影响计划与其他步骤 | 放入 `ChatUiState`/Room 会引入第二状态源与持久化语义 |

无宪法 MUST 规则违反；新增展示字段/纯逻辑/本地状态为满足 FR-001~016 的最小设计。
