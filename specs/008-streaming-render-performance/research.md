# Research: 流式渲染性能优化

**Feature**: `specs/008-streaming-render-performance/spec.md` | **Date**: 2026-12-21

本文件记录技术决策与依据，供 `plan.md`、`data-model.md` 与实施阶段参考。所有决策均以“不新增依赖、不改持久化/协议/既有行为”为前提。

## R-1 流式 UI 更新节奏：前缘立即 + 尾部合并（leading + trailing coalescing）

**现状**：`ChatViewModel` 每收到一个 `StreamEvent.Delta` 就执行 `streamingContent.append` + `sync()`：重建全部 `MessageUiModel` 并发射 `ChatUiState`；随后组合层对整段 Markdown 重新解析、构建 `AnnotatedString` 并对整条消息重新测量布局。模型每秒可产生数十至上百个增量，全部压在主线程上。

**决策**：
- 精确累积与展示发布分离：`streamingContent` 仍对每个增量即时、精确追加（终态/停止/重试始终以完整累积内容为准）。
- 发布节流：首个增量到达时立即发布一次（前缘）；之后在流式期间最多每 `50ms` 发布一次最新的累积内容（尾部），即同一窗口内的高频增量只合并发布一次；流式终止（完成/失败/停止/重试）时立即发布最终内容；其他用户意图引起的 `sync()` 保持即时，且自然带上当时最新累积内容。
- 发布间隔作为可注入参数（默认 `50ms`），测试用虚拟时间控制。
- 可观测性：终态记录聚合摘要（`chunkCount`、`updateCount`、`durationMs`），不逐次记录。

**理由**：50ms 间隔对应约 20 次/秒的文本刷新，阅读体验流畅；最坏情况下内容延迟 ≤ 50ms + 一帧，满足 SC-002 的 100ms 可见要求；前缘发布保证首字即时出现；终态发布保证内容完整一致。相比每增量发布，解析与排版次数下降一个数量级。

**备选方案**：
- 每增量即时发布（现状）：高频增量下主线程过载，不可行。
- 固定 100ms 节流：延迟贴近 100ms 上限，交互反馈偏迟钝。
- 仅在界面层合并：界面层无法避免 ViewModel 侧每增量的状态重建，且难以用 JVM 单测验证发布语义。

## R-2 状态发布与重组隔离

**现状**：`sync()` 每次为所有消息创建新 `MessageUiModel` 和新列表；`ChatScreen` 收集整个 `ChatUiState`，`ChatComposer`、`ChatTopBar`、`ContextStatusBar` 均以整个或大对象为参数；生命周期使用无条件 `collectAsState`。

**决策**：
- `sync()` 对内容未变化的非流式消息复用上一次的 `MessageUiModel` 实例（仅正在流式生成的消息生成新实例），保证已完成消息在组合层因参数相等而跳过。
- 界面参数收敛：`ChatScreen` 在流式内容更新时只让消息列表与当前消息卡片无效化；顶栏、上下文胶囊、输入栏接收其所需的最小稳定参数（由 `ChatUiState` 派生的不可变子状态或拆分为字段参数），参数相等时跳过重组。`ChatUiState` 既有字段与语义保持不变，不新增 Intent。
- `LazyColumn` 保持 `key = { it.id }` 与恒定内容。
- 生命周期感知收集：仅在前台（`STARTED` 及以上）收集 `uiState` 驱动组合，后台期间停止界面渲染；返回前台立即呈现最新状态。使用现有依赖传递已提供的 `lifecycle-runtime-compose` 的 `collectAsStateWithLifecycle()`，不新增显式依赖。

**理由**：满足 FR-003、FR-013；避免流式更新波及输入框、顶栏和胶囊，保证输入与停止按钮的响应性（FR-004）。保持单一 `ChatUiState` 数据源，符合宪法 VI（MVI 单一状态源）。

**备选方案**：
- 将流式文本拆成独立 `StateFlow` 供卡片单独收集：会形成第二状态源、增加状态一致性风险与测试复杂度，不符合单一数据源原则。
- 仅依赖 Compose 强跳过而不收敛参数：`state` 对象每次变化仍会使输入栏等重组的收益不可控。

## R-3 增量 Markdown 解析与渲染块缓存

**现状**：`MarkdownContent` 每次内容变化都调用 `MarkdownParser.parse(content)`（整段分词/分块）与 `MarkdownRenderModelBuilder.build(...)`（重建全部 `AnnotatedString` 与 span），复杂度随整条回复长度线性增长。

**决策**：
- 新增纯 Kotlin 的流式渲染会话 `MarkdownStreamCache`（位于 `ui/chat/markdown`）：
  - 将流式内容划分为“稳定前缀”和“待定尾部”。稳定边界取“非未闭合围栏代码块内的、位于空行之后的顶层块边界”——与现有 `MarkdownParser` 的块结束规则一致（标题单行、段落/列表/引用/围栏均在空行或围栏闭合处结束；未闭合围栏整体归入尾部）。
  - 稳定前缀的解析结果与渲染块（`MarkdownRenderBlock`）缓存并跨更新复用实例；增量到达后只解析新增的稳定段与待定尾部，再拼装结果；未变化的块直接复用上一次对象。
  - 输出保证与“对完整内容直接调用现有 parser + render model builder”的结果完全一致（文本与样式）；尾部的部分标记（未闭合的强调、代码、引用、列表）每次随尾部重解析，格式在标记完整后自然生效。
  - 缓存以主题 token 为键的一部分；主题/字体 token 变化时重建。
- 仅在流式生成中（`STREAMING` 状态）使用增量缓存；生成结束/停止后按既有一次性完整构建路径渲染最终消息，确保最终展示与历史消息渲染完全一致（SC-003/FR-008），并释放流式缓存。
- 保留既有异常降级：解析/构建异常时回退纯文本并记录 `markdown_render_failed`（不含内容）。

**理由**：避免每帧对整段 1 万字内容重新解析和构建 span；块级复用使已完成块跳过组合与布局，只有尾部块增长；单次完整构建成本仅在生成结束时发生一次。

**备选方案**：
- 每次全量解析（现状）：O(n) 每帧，超长回复卡顿。
- 自研完整增量流式解析器状态机：复杂度高、易与既有解析规则产生偏差，不满足简洁性。
- 引入第三方 Markdown 库：新增依赖且会改变既有排版契约，否决。

## R-4 块视图的组合跳过与布局隔离

**现状**：`MarkdownContent` 在 `Column` 中遍历 `List<MarkdownRenderBlock>`，块为 data class，`equals` 会逐字比较 `AnnotatedString`，且每次全部重新生成导致参数必然变化。

**决策**：
- 增量缓存返回的块视图包装为引用稳定的不可变对象（复用未变化块的同一实例；新块为新实例），`MarkdownContent` 按块列表渲染；未变化块的参数引用相等，跳过重组与文本测量；仅尾部新增/变化块需要组合与测量。
- 保留既有全部块级样式、间距与 `MarkdownRenderModel` 结构；不改变 006/007 的排版规则。

**理由**：满足 FR-003、FR-007、FR-008；块级隔离使每帧工作量与“尾部块大小”而非“整条回复长度”相关。

**备选方案**：整段合并为单一 `Text` 会丢失标题/列表/代码块样式，否决；保持现有每次重建所有块，达不到性能目标。

## R-5 自动跟随与用户滚动策略

**现状**：`ChatScreen` 用 `LaunchedEffect(messages.size, lastMessage.content.length) { animateScrollToItem(lastIndex) }`，每个增量都会取消上一次动画并强制滚动到最后一个条目的顶部；用户上滑阅读会被反复拉回；对高于视口的消息也只对齐条目顶部，看不到最新生成的内容。

**决策**：
- 抽取纯逻辑 `AutoFollowPolicy`：维护 `following: Boolean`。
  - 初始/发送新消息/切换或加载会话完成时 `following = true`。
  - 用户主动滚动（拖动、惯性滑动）且离开底部 → `following = false`。
  - 用户滚动回到底部（或在底部阈值内，例如距底部 ≤ 1 个条目高度或固定小阈值）→ `following = true`。
  - 生成期间由应用触发的跟随滚动不改变 `following` 状态。
- 界面集成：通过 `snapshotFlow` 观察 `LazyListState` 的布局与滚动信息判定用户位于底部与否；只有 `following == true` 时，在节流发布的内容更新后把视图滚到真正的列表底部。
- 底部对齐采用布局测量：计算最后条目底部与视口底部的差值后滚动补差（非动画滚动，系统关闭动画时同样生效）；列表新增条目（发送新消息）时先定位到新条目，再在布局后补足溢出，使高于视口的消息尾部可见。
- 移除以内容长度为 key 的 `animateScrollToItem` 强制滚动。

**理由**：满足 FR-005、FR-006、FR-004 与 SC-005；把“用户意图”和“内容增长”分开判断，避免与手势竞争。

**备选方案**：基于 `animateScrollToItem` 加防抖：动画与用户手势竞争、仍会被拉回，且对超高条目对齐错误；仅在收到用户手势回调时判断底部可能漏掉惯性滑动。

## R-6 生命周期、取消与资源释放

**决策**：
- 生成、节流定时与 Markdown 缓存均归属 `viewModelScope`/组合作用域，遵循结构化并发：
  - 完成、失败、停止、重试、离开/切换/新建会话时，立即取消除生成外的节流与缓存任务，丢弃增量缓存。
  - 停止时先以完整累积内容发布终态，再终止节流任务，保证已接收内容 100% 保留且停止后无后续更新。
- 对话页不在前台时停止界面收集；后台仍精确累积；终态立即发布；回到前台后展示最新内容。
- 空闲时无定时任务、无滚动监听副作用。

**理由**：满足 FR-010~FR-013、FR-016 与宪法 VI/VII（结构化并发与取消语义）。

## R-7 可观测性设计

**决策**：
- 沿用 `AppLogger`/`RedactingLogger`：在流式终态（完成/失败/停止）记录 `stream_render_summary`，字段为 `chunkCount`、`updateCount`、`durationMs`、`phase`（`completed`/`failed`/`stopped`）。
- `RedactingLogger.allowedKeys` 新增 `updateCount`（数字，非敏感），并在 `AppLoggerTest` 增加对应脱敏/白名单断言；不记录消息内容、增量文本或会话标题。
- 不逐次 flush 记录日志，避免日志本身成为开销；解析失败沿用 `markdown_render_failed` 错误日志（仅 `errorType`）。
- 记录前判定为终态一次，异常路径同样写入摘要，保证不静默失败。

**理由**：满足 FR-015 与宪法 IV；字段可安全脱敏且足以定位渲染节奏与耗时问题。

**备选方案**：记录每次刷新耗时：日志量过大且污染性能测量，否决。

## R-8 测试与验证策略

**决策**（遵循宪法 II 与项目约定：仅 JVM 单元测试，不新增/运行仪器化测试；界面与流畅度由模拟器人工验收）：
- 新增/更新纯逻辑 JVM 测试：
  - `StreamCoalesce` 发布语义（虚拟时间）：前缘即发、窗口内合并、尾部最迟 50ms、终态立即、内容逐字符一致、无额外发布。
  - `MarkdownStreamCache`：对固定样例的全部前缀输出与完整解析结果一致；稳定前缀块对象引用复用；未闭合围栏/部分标记；token 变化失效；异常降级。
  - `AutoFollowPolicy`：底部跟随、用户上滑暂停、回底恢复、发送新消息重置、程序化滚动不改状态。
  - `ChatViewModelTest`/`ChatHistoryViewModelTest`：更新既有增量断言以推进虚拟时间；新增“仅流式消息 UI 模型更新（其余引用不变）”“停止完整保留”“终止后无后续发布”“切换/新建取消节流任务”“终态摘要日志字段不含内容”等用例。
  - `AppLoggerTest`：`updateCount` 白名单。
- 界面流畅度、滚动跟随、后台、长会话等需真实布局与帧率的验收：按 `quickstart.md` 在模拟器/真机人工验证，并用 Android Studio Profiler 或 `dumpsys gfxinfo` 观察帧耗时。

**理由**：与既有测试栈一致（JUnit 4 + kotlinx-coroutines-test + 虚拟时间），不引入新依赖；可自动化部分全部落在纯 Kotlin 逻辑，UI 集成行为由人工验收覆盖。

## R-9 依赖与兼容性

**决策**：不新增或升级任何依赖；不改 Room schema/数据层、不改模型协议与 `ChatUiState`/`ChatIntent` 字段语义；保留所有现有 `testTag`；Markdown 排版与既有行为保持。`MessageUiModel` 复用实例仅依赖值不变，测试可断言引用相等而不改变数据契约。

**理由**：满足宪法 III、V 与 FR-014；变更集中于 `ui/chat`、`ui/chat/markdown` 与日志白名单。
