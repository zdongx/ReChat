# Data Model: 流式渲染性能优化

**Feature**: `specs/008-streaming-render-performance/spec.md` | **Date**: 2026-12-21

本特性**不新增持久化表、不修改 Room schema（保持版本 2）、不修改消息/会话/摘要存储格式与模型协议**。以下为内存中的运行期模型与状态契约，用于流式发布、Markdown 增量渲染与自动跟随。

## 1. 既有持久化模型（不变）

- **Conversation**、**Message**、**ContextSummary**：字段、状态值与流转完全沿用现状；`MessageStatus`（`GENERATING`/`COMPLETED`/`STOPPED`/`FAILED`/`INTERRUPTED`）语义不变。
- 本特性不新增列、不新增迁移、不改变仓库接口。

## 2. 流式发布缓冲（ViewModel 内部，运行期）

流式文本的精确累积与界面发布分离。

| 字段 | 类型 | 说明 |
|---|---|---|
| `streamingMessageId` | `Long?` | 当前正在流式生成的消息 ID（沿用现有字段） |
| `streamingContent` | 可追加字符串缓冲 | 每个增量**立即、精确**追加；是停止/完成/重试时的唯一内容来源 |
| `dirty` | `Boolean` | 自上次发布以来是否收到新增量 |
| `flushJob` | `Job?` | 节流窗口定时任务（尾发布）；空闲/终态时为 `null` |
| `flushIntervalMs` | `Long` | 发布窗口，默认 `50`，可注入用于测试 |
| `chunkCount` / `updateCount` | `Int` | 本次生成收到的增量数与已发布次数（仅用于终态摘要日志） |
| `streamStartedAt` | 时间戳/时长起点 | 生成开始时刻，用于 `durationMs`（测试可用虚拟时钟或等价方式） |

### 2.1 发布状态转换

| 事件/条件 | 行为 | 发布到 `ChatUiState` |
|---|---|---|
| 流开始 / 发送成功进入 `beginStream` | 重置缓冲、计数、脏标记 | 立即（沿用现有 SENDING 状态） |
| 增量到达且窗口空闲（无 `flushJob`） | 追加内容、发布、启动窗口定时 | **立即**（前缘发布） |
| 增量到达且窗口活动中 | 仅追加内容、标记 `dirty` | 不发布（等待尾部） |
| 窗口定时到期 | 若 `dirty`：发布最新累积内容并清除 `dirty`；继续/结束窗口 | **合并发布**（距上一个增量 ≤ 50ms） |
| 无新增量到达且窗口到期 | 结束窗口，无发布 | 无 |
| 完成 / 失败 / 中断 / 停止 / 重试开始 | 先发布终态完整内容（使用全部已接收累积），再取消 `flushJob` 并清空缓冲 | **立即**（终态发布） |
| 其他意图（输入、历史开关等）触发的 `sync()` | 不改变节流状态；自然读取当时最新累积内容 | 即时 |

**不变量**：
- 任意时刻界面展示的流式内容都是已接收内容的前缀；终态展示 == 完整接收内容（逐字符一致）。
- 停止/完成/失败后不得再发生任何流式发布或窗口定时。
- 同一连续流期间相邻两次“内容发布”间隔 ≥ 窗口（终态发布与由其他意图触发的刷新除外）；首次增量无等待。

## 3. 消息 UI 模型复用（`MessageUiModel`，字段不变）

- 字段保持：`id`、`role`、`content`、`status`、`canRetry`、`errorMessage`。
- 每次 `sync()` 生成新列表时：
  - 内容、状态与派生字段均与上次相同的非流式消息 → **复用上一次的同一 `MessageUiModel` 实例**。
  - 当前正在流式生成的消息（或状态/重试标记发生变化的消息）→ 生成新实例。
- 契约：一次增量发布中，除流式消息外，其余消息的 `MessageUiModel` 引用相等（供测试断言，也作为组合跳过的依据）。

## 4. 增量 Markdown 渲染会话（`MarkdownStreamCache`，运行期）

纯 Kotlin 对象，仅在消息处于 `STREAMING` 时于组合层持有；生成结束/停止、消息切换或组合释放时丢弃。

| 字段 | 类型 | 说明 |
|---|---|---|
| `tokensKey` | 主题 token 标识 | token（浅/深色）变化时整体失效重建 |
| `content` | `String` | 上一次输入的内容（前缀校验用） |
| `stablePrefix` | `String` | 已确认稳定、可缓存的前缀内容（以空行/块边界结束，且不在未闭合围栏内） |
| `stableBlocks` | `List<MarkdownRenderBlock>` | 稳定前缀的解析+渲染结果（可复用实例） |
| `cachedBlocks` | `List<MarkdownRenderBlock>` | 上次完整输出（含尾部），用于对比与复用 |
| `cachedViews` | 块视图包装列表 | 引用稳定的展示包装；未变化块的包装实例复用 |

### 4.1 稳定性规则

- 稳定边界：位于围栏代码块之外的**空行之后的顶层块边界**；未闭合的围栏代码块整体留在待定尾部。
- 增量更新时：若新内容以上次 `content` 为前缀，则保留 `stableBlocks`，只重新解析「新增稳定段 + 待定尾部」；块对象与视图包装对未变化部分复用同一实例。
- 输出必须与 `MarkdownRenderModelBuilder.build(MarkdownParser.parse(content), tokens)` 的结果完全一致（按块文本、块类型、行内样式）。
- `STREAMING` 结束时（或无流式会话时）走一次性完整构建，保证最终展示与历史消息渲染一致。

### 4.2 异常降级

解析/构建抛出异常时与现状一致：记录 `markdown_render_failed`（仅 `errorType`），以纯文本展示完整内容，并丢弃当前缓存；下一次更新重新尝试或继续降级。

## 5. 自动跟随状态（`AutoFollowPolicy`，运行期）

| 字段 | 类型 | 说明 |
|---|---|---|
| `following` | `Boolean` | 为 `true` 时内容增长后自动滚到底部 |

### 5.1 事件与转换

| 事件 | 条件 | `following` 结果 |
|---|---|---|
| 会话加载完成 / 切换会话 / 新建会话 | — | `true` |
| 用户发送新消息（消息列表新增条目） | — | `true`（并滚到新消息） |
| 用户主动滚动（拖动/惯性） | 不处于底部（可继续向下滚动） | `false` |
| 用户主动滚动（拖动/惯性） | 到达/处于底部阈值内 | `true` |
| 系统程序化跟随滚动 | — | 不变 |
| 新内容发布且 `following == true` | — | 不变，执行滚动到底部 |
| 新内容发布且 `following == false` | — | 不变，不滚动 |

**底部判定**：列表无法继续向下滚动（`canScrollForward == false`），或最后条目底部与视口底部距离不超过阈值（阈值取小型固定值，如 24dp，换算为像素）。消息不足一屏时视为底部且不产生滚动。

## 6. 可观测事件字段（日志白名单）

沿用 `RedactingLogger.allowedKeys` 并在本特性新增 `updateCount`（整数）。新增终态事件：

| 事件名 | 字段 | 说明 |
|---|---|---|
| `stream_render_summary` | `chunkCount`、`updateCount`、`durationMs`、`phase`（`completed`/`failed`/`stopped`）、`errorType`（失败时） | 每次生成终态记录一次；不含任何对话文本 |

## 7. 数据关系

```text
Conversation 1 ── * Message（持久化，不变）
                     │
                     ▼
           ChatUiState.messages: List<MessageUiModel>
           （仅流式消息实例随发布更新，其余实例复用）
                     │
                     ▼ 仅 STREAMING 消息
           MarkdownStreamCache ──▶ 块列表 ──▶ 引用稳定的块视图
                     │
           ChatScreen LazyListState ──▶ AutoFollowPolicy（跟随/暂停）
```
