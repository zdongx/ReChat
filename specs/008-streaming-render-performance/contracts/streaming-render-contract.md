# Contract: 流式渲染性能优化

**Feature**: `specs/008-streaming-render-performance/spec.md` | **Date**: 2026-12-21

本契约约束流式内容发布、消息状态模型、增量 Markdown 渲染、自动跟随、生命周期/清理与可观测性，供实现与测试共同遵守。界面外观、排版、Intent 语义与数据层契约保持 007 及之前版本不变。

## 1. 流式发布契约（FR-001~FR-004、FR-010、SC-001、SC-002、SC-006）

- 输入：`StreamEvent.Delta(text)` 序列；`StreamEvent.Compacted`/`Completed`/`Failed`。
- 输出：`ChatUiState.messages` 中流式消息的内容与状态。

必须满足：
1. **精确累积**：每个 `Delta` 文本按到达顺序立即追加到内部完整内容；停止、重试替换、终态持久化均使用该完整内容。
2. **可见延迟**：单个增量到达后，界面内容最多滞后一个发布窗口（默认 50ms）加上一帧；连续流开始后的首个增量立即发布（无等待）。
3. **合并频率**：连续流期间，除终止发布与其他用户意图导致的刷新外，内容发布间隔不小于发布窗口（默认 50ms）。
4. **终态一致**：`Completed` / `Failed` / `Stopped` 发布时，展示内容与完整接收内容逐字符一致；此后不得再有该消息的内容发布、节流任务或滚动跟随动作。
5. **停止顺序**：`StopGeneration` 先以当前完整累积内容生成 `STOPPED`（内容为空则移除占位消息，沿用 005 规则）并发布，再取消节流任务；返回的 `uiState` 立即反映停止结果。
6. **其他意图**：`InputChanged`、`ToggleHistory`、`Send` 等产生的状态更新立即发布，并携带当时最新累积内容；不改变节流窗口的节奏。
7. **发布窗口可注入**：`ChatViewModel` 接受默认 `50ms` 的发布间隔参数（或等价注入方式），测试通过虚拟时间控制，不依赖真实时钟。

非契约约束（实现自定）：节流任务的具体协程组织方式、字段命名。

## 2. 消息模型与重组契约（FR-003、FR-007、FR-014）

1. `ChatUiState`、`MessageUiModel`、`ChatIntent` 的字段与既有语义不变；不新增 Intent 或持久化字段。
2. 在一次仅由流式发布引起的 `sync()` 中：
   - 正在生成的消息获得新的 `MessageUiModel` 实例；
   - 所有其他消息（内容、状态、`canRetry`、`errorMessage` 均未变化）复用上一次发布的同一 `MessageUiModel` 实例（引用相等）。
3. 流式内容更新时，顶栏、上下文状态胶囊、输入栏的输入参数（或其派生不可变子状态）保持不变，不因流式文本变化而重组/重建输入框状态。
4. `LazyColumn` 以消息 ID 为 key；已完成消息的块列表与块视图引用保持不变。
5. 既有 `testTag`（`message_list`、`message_bubble_<id>`、`send_indicator`、`history_button`、`new_conversation_button`、`chat_input`、`send_button`、`stop_button`、`chat_loading` 等）保持。

## 3. 增量 Markdown 渲染契约（FR-008、FR-009、FR-015、SC-003）

纯逻辑契约（`MarkdownStreamCache` 或等价纯 Kotlin 组件）：

1. **结果等价**：对任意流式文本 `content` 与任一前缀 `content[0..k)`，增量渲染会话产出的块序列必须与 `MarkdownRenderModelBuilder.build(MarkdownParser.parse(content), tokens)` 完全一致（块类型、文本、行内 span 样式、代码语言、列表标记与层级）。
2. **实例复用**：内容仅追加时，落在已确认稳定前缀内的块的解析结果/渲染块/块视图实例与上一次输出引用相等；仅待定尾部块为新实例。
3. **稳定边界**：围栏代码块（含未闭合状态）内部不得作为稳定边界；未闭合围栏及其后内容一律留在待定尾部，闭合后才可进入稳定前缀。
4. **部分标记**：未闭合的强调、行内代码/链接、列表项、引用在生成中按现有解析规则展示；标记补全后的下一次渲染输出与完整解析一致。
5. **主题/字号变化**：token 变化时缓存失效并全量重建；重建结果与直接构建一致；不得残留旧颜色。
6. **流式结束**：消息离开 `STREAMING`（`COMPLETED`/`STOPPED`/`FAILED`/`INTERRUPTED`）后，展示改为一次性完整构建结果；结果与流式过程最后一次输出等价。
7. **异常降级**：解析/构建异常时输出纯文本降级视图并记录 `markdown_render_failed`（仅 `errorType`），不崩溃；缓存被丢弃。
8. **无缓存路径保持**：历史（非流式）消息渲染行为与 006/007 完全一致。

## 4. 自动跟随契约（FR-005、FR-006、SC-005）

纯逻辑契约（`AutoFollowPolicy`）：

- 输入事件：`SessionLoaded`、`NewMessageSent`、`UserScrolled(isAtBottom)`、`ProgrammaticScroll`、`ContentGrew`；状态：`following: Boolean`。
- 转换：
  - `SessionLoaded` / `NewMessageSent` → `following = true`。
  - `UserScrolled(true)` → `following = true`；`UserScrolled(false)` → `following = false`。
  - `ProgrammaticScroll` / `ContentGrew` → `following` 不变。
- 判定：`ContentGrew` 且 `following == true` 时必须请求滚动到底部；`following == false` 时不得请求滚动。

界面集成契约（`ChatScreen`）：

1. 已移除按内容长度重启 `animateScrollToItem` 的行为。
2. 用户拖动或惯性滑动离开底部后，后续内容更新不改变可见区域位置（偏移为 0）；用户回到距底部阈值内后，下一次内容更新恢复跟随。
3. 跟随滚动以列表真实底部对齐（含高于视口的条目）：滚动后最新内容尾部可见；滚动不依赖动画开关（关闭动画时使用即时滚动）。
4. 发送新消息后视图定位到新消息并恢复跟随；消息不足一屏时不产生滚动副作用。
5. 切换/新建/加载会话完成时视图定位到会话底部并恢复跟随。
6. 无用户操作、无内容更新的生成后空闲期间，不触发周期性滚动或布局。

## 5. 生命周期与资源契约（FR-010~FR-013、FR-016、SC-007）

1. 界面仅在生命周期 `STARTED` 及以上时收集 `ChatUiState` 并驱动组合；后台期间不产生组合与 Markdown 解析工作。
2. 后台期间增量仍精确累积；终态立即更新状态；回到前台后无需等待即可显示最新完整已接收内容与正确状态。
3. 完成/失败/停止/重试、切换会话、新建会话、离开对话页时：节流定时任务被取消、流式 Markdown 缓存被释放、自动跟随状态重置；无悬挂的定时器或滚动协程。
4. 连续多轮生成后，不保留已结束消息的流式缓存；内存不随轮次增长。
5. 系统动画关闭（`ANIMATOR_DURATION_SCALE == 0`）时，状态切换与跟随仍正确。

## 6. 可观测性契约（FR-015、宪法 IV）

- 终态事件：`stream_render_summary`
  - 字段：`chunkCount: Int`、`updateCount: Int`、`durationMs: Long`、`phase: "completed"|"failed"|"stopped"`；失败时附 `errorType`（异常类型名）。
  - 每次生成结束/失败/停止恰好记录一次（异常路径同样记录）。
  - 不得包含消息内容、增量文本、会话标题或任何用户数据。
- `RedactingLogger.allowedKeys` 增加 `updateCount`；`AppLoggerTest` 校验其被格式化且未知/敏感字段仍被过滤。
- 解析异常：沿用 `markdown_render_failed`，字段仅 `errorType`。
- 不逐次 flush 记录日志。

## 7. 测试映射

| 契约/需求 | 自动化（JVM） | 人工验收（模拟器） |
|---|---|---|
| §1 发布节奏/终态/停止 | `ChatViewModelTest`、新增节流纯逻辑测试 | quickstart 2、3 |
| §2 消息复用/重组隔离 | `ChatViewModelTest`（引用相等）；参数收敛由代码评审 + quickstart | quickstart 2（输入/停止响应） |
| §3 增量 Markdown | `MarkdownStreamCacheTest`、既有 `MarkdownParserTest`/`MarkdownRenderModelTest` 回归 | quickstart 3 |
| §4 自动跟随 | `AutoFollowPolicyTest` | quickstart 2、3（真实滚动） |
| §5 生命周期/清理 | `ChatViewModelTest`/`ChatHistoryViewModelTest`（取消、无后续发布、引用释放） | quickstart 2、4（后台/切换） |
| §6 可观测性 | `AppLoggerTest`、`ChatViewModelTest` 日志断言 | — |
| SC-001/004/007 帧率与内存 | —（无仪器化测试） | quickstart 4（Profiler / gfxinfo） |
