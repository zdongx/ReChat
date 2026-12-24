# Research: 任务步骤合并工具信息与任务编号

**Feature**: `specs/016-task-step-tool-merge/spec.md` | **Date**: 2026-12-23

视觉基准：本地 `design/rechat-ui-mockup.html` 第 5 个界面「任务与工具（新一版）」（ignored）。

## R-1 当前实现与重复来源

**现状**：
- `AssistantMessageCard` 在 `message.taskPlan` 与 `message.toolInvocations` 同时存在时，先后渲染 `TaskPlanCard`（展开步骤显示工具名/结果）和`ToolInvocationCard` 列表（显示工具图标/工具名/状态/结果/来源），造成工具名、状态、结果重复，且占据大量高度。
- 领域 `TaskStep.toolInvocationId` 已存在并持久化，但 `TaskStepUiModel` 未携带该字段；`ChatViewModel.TaskStep.toUiModel()` 丢弃了它，导致任务步骤无法直接关联工具调用结果/来源/截断。
- `ToolCardPresentation` 已有 `resultPresentation`、`visibleSources`、`planSummary` 等纯展示规则，可复用。

**决策**：任务计划存在时隐藏独立工具卡；把工具调用展示数据合并进任务步骤；无任务计划消息继续保留现有工具卡。

## R-2 任务编号与依赖标签

**决策**：
- `buildTaskStepToolUiModels(plan, invocations)` 先按 `stepOrder` 排序步骤，再按 index 生成 `taskLabel = "任务${index+1}"`、`taskNumber = index+1`；
- 建立 `taskKey -> 任务N` 映射；步骤 `dependsOn` 映射为 `"依赖 ${label}"` 列表（去重）；未知/不存在依赖省略；
- 重规划步骤替换后按最新有效步骤重新排序编号，旧编号不残留；步骤 key 与标题/tool 仍保留供 internal/test 使用，但 UI 主标签显示任务N。

**理由**：设计稿明确“任务1/任务2”，依赖展示“依赖 任务1”；基于展示顺序编号对重规划/乱序 stepOrder 也稳定。

**备选方案**：直接显示原始 taskKey（t1/t2）——不符合设计稿与用户要求；按 taskKey 字符串排序编号——可能与实际执行/展示顺序不一致。

## R-3 步骤与工具数据合并规则

**决策**：`TaskStepToolUiModel` 由纯函数生成，合并优先级：

1. **关联**：通过 `TaskStepUiModel.toolInvocationId` 匹配 `List<ToolInvocationUiModel>` 中 `id`；无关联则不强行按工具名匹配。
2. **工具展示名**：关联工具 `displayName` 非空优先，否则步骤 `displayToolName`，再否则 `toolName`。
3. **状态**：以步骤 `TaskStepUiModel.status` 为任务状态（成功/失败/运行中/待执行/取消/跳过）；关联工具状态用于关联失败/来源可用性判断。
4. **结果**：
   - 步骤失败或关联工具失败/errorMessage 非空 → 可读脱敏错误（步骤 errorMessage 优先，否则关联 errorMessage，否则“任务失败”）；
   - 步骤 CANCELLED → “已取消”；SKIPPED → “已跳过”；PENDING/RUNNING 无结果时显示空（不显示假“已完成”）；
   - 步骤 SUCCESS：关联工具存在时用 `resultPresentation` 规则（有来源→“找到 N 条结果”；无来源→关联 resultSummary；空→“已完成”），无关联工具时回退步骤 `resultSummary`/“已完成”；
   - 截断：仅步骤 SUCCESS 且关联 `truncated=true` 显示。
5. **来源**：仅步骤 SUCCESS、关联工具无错误且 `sources` 非空时携带来源并 `showSourcesAction=true`；失败/取消/跳过/无来源不展示入口。
6. **回退**：无关联/旧历史字段缺失时使用步骤已有 `displayToolName`/`resultSummary`/`errorMessage`，不崩溃、不误报成功。

**理由**：权威步骤状态 + 关联工具细节，避免重复与状态打架；纯函数可完全覆盖测试。

**备选方案**：只展示步骤 resultSummary——丢失网页搜索结构化来源与失败/截断细节；直接用关联工具状态覆盖步骤状态——可能与调度步骤状态不一致。

## R-4 来源按需展开交互

**决策**：
- 步骤成功且有来源时，结果行旁显示“查看 N 条来源”入口（带箭头，`task_step_sources_toggle_{taskKey}`，≥48dp）；点击展开在步骤内显示**全部**来源（工具上限最多 5 条）：
  - 序号块 + 单行省略标题 + 下一行域名，复用 `visibleSources(sources, expanded=true)`/`SourceUiModel.index`/`title`/`url`/`domain`；
  - 有效 URL 点击 `LocalUriHandler.openUri` + `runCatching`；不触发步骤/计划展开收起；
  - 按钮切换为“收起来源”再点收起；来源行 ≥48dp，`task_source_{taskKey}_{index}`/`task_source_domain_{taskKey}_{index}`。
- 每步 `sourcesExpanded` 为 `rememberSaveable(messageId, planId, taskKey, stepOrder, toolName)` 本地状态，默认 false；展开/收起只影响当前步骤，不改变任务计划或其他步骤；新 planId/重新进入会话/重启默认收起。

**理由**：用户明确要求“查看 N 条来源”按需展开，不重复工具卡；每步独立避免整页膨胀。

**备选方案**：复用工具卡前 3 条+展开全部两级——入口文案已是“查看 N 条来源”，再分两级增加交互成本；来源持久化展开状态——违反临时状态约定。

## R-5 助手消息渲染分支与兼容

**决策**：
- `MessageItems.AssistantMessageCard`：`hasTaskPlan = message.taskPlan != null`；仅 `!hasTaskPlan && message.toolInvocations.isNotEmpty()` 渲染 `ToolInvocationCard` 列表；有任务计划时将 `message.toolInvocations` 传入 `TaskPlanCard`，不再渲染工具卡（包含未被当前步骤关联的遗留记录）；消息数据/工具记录不删除。
- 无任务计划消息：完全沿用 feature 014/015 的 `ToolInvocationCard`（默认收起、头部展开、来源前 3 条/全部、来源点击）与 `CardCollapsePolicy`。
- 任务计划默认收起与摘要行沿用 015；`TaskPlanCard` 保留 `messageId/plan/tokens/modifier` 并对新增 `toolInvocations` 给默认空列表以兼容既有调用。
- 最终回答位置/`StreamingAssistantContent`/StatusRow/流式/自动跟随、`ContextStatusBar`/`ToolToggleBar`、主题 tokens、日志均不改。

**理由**：满足“有任务计划就不重复工具卡、无任务计划保留工具卡”的精确边界，最小回归面。

**备选方案**：全局删除工具卡组件——会破坏仅工具调用/旧历史/降级工具循环消息；只隐藏关联到步骤的工具卡——遗留未关联工具卡仍可能与任务步骤视觉重复。

## R-6 测试与验证

**决策**：
- 新增 `TaskStepToolPresentationTest`（JVM）：按步骤排序编号、依赖标签/未知依赖、关联工具合并结果/来源/截断、无关联回退、失败/取消/跳过优先且无来源入口、来源 0/1/N 条入口规则；
- 更新 `ChatViewModelTest`：验证 `TaskStepUiModel.toolInvocationId` 从领域步骤映射；既有 `ToolCardPresentationTest`/`CardCollapsePolicyTest`/`ThemeTokensTest` 等全量回归；
- `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:compileDebugAndroidTestKotlin`；
- 模拟器人工验收 `quickstart.md` 3.1~3.5：任务编号/合并展示/无重复工具卡、来源展开点击、失败/重规划/无计划回退、默认收起、历史/主题/字号/流式；不新增/运行仪器化测试。

**理由**：合并规则均为纯逻辑可自动锁定；来源/布局/视觉通过模拟器对照设计稿验收，符合项目约定。
