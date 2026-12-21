# Data Model: 流式回复逐字显示

**Feature**: `specs/009-streaming-typewriter-reveal/spec.md` | **Date**: 2026-12-21

本特性**不新增持久化表、不修改 Room schema（保持版本 2）、不修改消息/会话存储格式与模型协议**。`ChatUiState` 与 `MessageUiModel` 字段不变；所有新增模型均为运行期/界面展示状态。

## 1. 既有模型（不变）

- `ChatUiState`、`MessageUiModel`、`MessageStatus`（`GENERATING`/`COMPLETED`/`STOPPED`/`FAILED`/`INTERRUPTED`）、`ChatIntent` 及 008 的流式发布窗口语义保持。
- 流式消息的 `MessageUiModel.content` 始终是**完整已接收内容**，是展示文本的唯一来源；逐字进度不写回状态。

## 2. TypewriterReveal（纯逻辑控制器，运行期）

| 字段 | 类型 | 约束/默认 | 说明 |
|---|---|---|---|
| `baseUnitsPerSecond` | `Double` | 默认 `15.0`，> 0 | 无积压时的基础揭示速率（字素簇/秒） |
| `maxUnitsPerSecond` | `Double` | 默认 `30.0`，≥ base | 自适应加速上限 |
| `accelerationPerUnit` | `Double` | 默认 `1.5`，≥ 0 | 超出死区后每个积压单位增加的速率 |
| `drainWindowSeconds` | `Double` | 默认 `0.5`，> 0 | 完成收尾目标时间 |
| `backlogDeadZoneUnits` | `Double` | 默认 `12.0`，≥ 0 | 积压死区：不超过该积压量时保持基础速率，避免分块到达造成忽快忽慢 |
| `accumulatedUnits` | `Double` | 初值 `0.0`，内部 | 亚字符进度累加器，随 `advance` 更新；`reset()` 清零 |

### 2.1 推进规则

`advance(displayedUnits, targetUnits, dtSeconds, draining=false): Int`

1. `targetUnits <= displayedUnits` → 返回 `targetUnits`（不累加）。
2. `dtSeconds <= 0` → 返回 `displayedUnits`（不推进）。
3. `backlog = targetUnits - displayedUnits`。
4. 速率：
   - 常规：`effectiveBacklog = max(0, backlog - backlogDeadZoneUnits)`；`rate = min(maxUnitsPerSecond, baseUnitsPerSecond + effectiveBacklog * accelerationPerUnit)`
   - 收尾（`draining=true`）：`rate = max(baseRate, backlog / drainWindowSeconds * 1.05)`（进入收尾时计算一次并保持不变）
5. `accumulatedUnits += rate * dtSeconds`；取整数部分 `whole = floor(accumulatedUnits)`，累加器保留小数部分。
6. 返回 `min(targetUnits, displayedUnits + whole)`。

**不变量**：返回值非递减且不超过 `targetUnits`；`reset()` 后累加器为 0；60fps 常规速率下长时间平均值趋近请求速率；收尾模式下约 `drainWindowSeconds` 内完成目标（允许一帧误差 ±1 帧）。

## 3. GraphemeText（字素文本，运行期）

| 字段 | 类型 | 说明 |
|---|---|---|
| `text` | `String` | 原始文本 |
| `boundaries` | `IntArray` | UTF-16 偏移边界，`boundaries[0] = 0`，`boundaries[last] = text.length`，单调递增 |
| `unitCount` | `Int` | `boundaries.size - 1`，字素簇数量；空串为 0 |

### 3.1 方法约束

- `offsetForUnits(units): Int`：返回第 `units` 个字素簇之后对应的 UTF-16 偏移；`units` 被限制在 `0..unitCount`。
- `substringForUnits(units): String`：`text.substring(0, offsetForUnits(units))`。
- 边界由平台字符迭代器（`BreakIterator.getCharacterInstance`）计算；任何偏移都不允许落在代理对中间；组合字符作为同一字素簇不拆分。

## 4. StreamingAssistantContent 展示状态（界面层，运行期）

以消息 ID 为作用域持有（`remember(message.id)`），消息卡片离开组合或 ID 变化时释放。

| 字段 | 类型 | 说明 |
|---|---|---|
| `revealedUnits` | `Int`（Compose 状态） | 当前已显示的字素簇数；初始值：进入流式且动画开启为 `0`，否则为 `unitCount` |
| `reveal` | `TypewriterReveal` | 帧推进控制器 |
| `lastFrameNanos` | `Long` | 上一帧时间戳（循环局部变量） |

### 4.1 状态转换

| 条件 | 行为 |
|---|---|
| 首次以 `STREAMING` 呈现且系统动画开启 | `revealedUnits = 0`，启动帧循环；首帧至少揭示 1 个单位（若 target > 0） |
| `STREAMING` 期间每帧 | 用 `dt = now - lastFrame` 调 `reveal.advance(..., draining=false)`；若 `dt > 0.5s`（后台返回/帧暂停后恢复）直接 `revealedUnits = targetUnits` |
| 正常完成（状态进入 `COMPLETED`）且 `revealedUnits < targetUnits` | 以 `draining=true` 继续推进，播完即停止循环；随后以静态完整渲染展示 |
| 初始即 `COMPLETED`（历史消息）或无进行中动画 | `revealedUnits = targetUnits`，不启动帧循环，直接静态渲染 |
| `STOPPED` / `FAILED` / `INTERRUPTED` | `revealedUnits = targetUnits`，立即停止循环 |
| 系统动画关闭 | 始终使用 `targetUnits` 作为展示长度，不启动逐字循环 |
| 目标内容变短或变为空 | `revealedUnits` 限制到 `0..targetUnits`；空内容不渲染卡片 |
| 消息 ID 改变/离开组合 | 状态与控制器释放 |

**展示文本**：`graphemeText.substringForUnits(effectiveRevealedUnits)`；`effectiveRevealedUnits = targetUnits`（动画关闭）或 `revealedUnits.coerceIn(0, targetUnits)`。

**流式渲染开关**：`MarkdownContent(streaming = visualState == STREAMING || effectiveRevealedUnits < unitCount)`；收尾结束或停止/失败后切换为静态完整构建。

## 5. 关系

```text
ChatUiState.messages: List<MessageUiModel>（完整内容，唯一数据源）
            │
            ▼ 仅助手消息内容区
GraphemeText(content) ──▶ 字素边界
            │
TypewriterReveal.advance(帧 dt) ──▶ revealedUnits（界面临时状态）
            │
visiblePrefix = substringForUnits(revealedUnits)
            │
MarkdownContent(visiblePrefix, streaming = ...) ──▶ MarkdownStreamCache / 静态构建
```
