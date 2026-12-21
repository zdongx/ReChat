# Contract: 流式回复逐字显示

**Feature**: `specs/009-streaming-typewriter-reveal/spec.md` | **Date**: 2026-12-21

## 1. 纯逻辑契约（JVM 可测）

### 1.1 `TypewriterReveal`

- 构造参数默认值：`baseUnitsPerSecond = 15.0`、`maxUnitsPerSecond = 30.0`、`accelerationPerUnit = 1.5`、`drainWindowSeconds = 0.5`、`backlogDeadZoneUnits = 12.0`；非法参数（base ≤ 0、max < base、acceleration < 0、drainWindow ≤ 0、deadZone < 0）必须被拒绝。
- `advance(displayedUnits: Int, targetUnits: Int, dtSeconds: Double, draining: Boolean = false): Int`
  - 返回非递减整数，且在 `0..targetUnits` 内；`displayedUnits >= targetUnits` 时返回 `targetUnits` 且不累积小数进度；`dtSeconds <= 0` 返回 `displayedUnits`。
  - 常规：`rate = min(maxRate, base + max(0, backlog - deadZone) * acceleration)`；积压不超过死区时保持基础速率；按小数累加器推进，不允许出现“每帧强制至少 1 字”导致低速时超速。
  - 收尾（`draining = true`）：`rate = max(baseRate, backlog / drainWindow * 1.05)`（进入收尾时计算一次并保持不变）；以 60fps 步长从任意 backlog 出发，在 `drainWindowSeconds + 一帧` 内达到 target。
  - 无积压时累加器对象不产生变化；`reset()` 清零累加器。
- 确定性：相同状态与相同 `(displayed, target, dt, draining)` 输入序列产生相同输出。

### 1.2 `GraphemeText`

- `GraphemeText.of(text)`；`unitCount`、`offsetForUnits(units)`、`substringForUnits(units)`。
- 边界单调递增，首边界 0，末边界 `text.length`；空串 `unitCount == 0`。
- 任何返回偏移不得处于 UTF-16 代理对中间；组合字符与 emoji 作为完整字素簇（按平台字符迭代器边界）切分。
- 越界 `units` 被钳制到 `0..unitCount`。

## 2. 界面行为契约

1. **逐字揭示**：助手回复 `STREAMING` 且系统动画开启时，展示文本为完整内容的前缀，展示长度按帧由 `TypewriterReveal` 推进；首帧至少显示 1 个字素簇（内容非空时），首字符 100ms 内可见。
2. **积压追赶**：模型单次下发大段文本时，展示速率自适应加快且不超过上限；该过程中文本仍连续增长而非整段跳出。
3. **完成收尾**：状态进入 `COMPLETED` 且尚未显示完时，以 `draining = true` 继续推进，播完即停止帧循环；之后 `MarkdownContent` 使用静态完整构建（与历史消息渲染一致）。既有 `MessageUiModel`/状态语义不变。
4. **停止/失败/中断**：状态为 `STOPPED`/`FAILED`/`INTERRUPTED` 时立即将展示长度设为完整长度并退出帧循环，不再有动画或内容更新；保留内容与 008 一致。
5. **后台返回**：帧循环检测到相邻帧间隔 `> 0.5s` 时直接将展示长度设为最新完整长度，不重播积压内容。
6. **重试/切换/新建**：新流式消息（新消息 ID 或卡片重新进入 `STREAMING`）从 0 开始；消息 ID 变更/离开组合时状态释放。
7. **动画关闭**：系统 `ANIMATOR_DURATION_SCALE == 0` 时始终展示完整已接收内容，不运行逐字循环。
8. **空闲**：帧循环在完成后、停止/失败后或非流式历史消息上不得持续运行；空闲无逐字相关帧回调。
9. **增量渲染与滚动**：展示前缀继续走 `MarkdownContent(streaming = true)` 的增量缓存；收尾结束切静态；008 自动跟随策略不变，用户上滑暂停/回底恢复。
10. **状态契约不变**：`ChatUiState`、`MessageUiModel`、`ChatIntent`、Room schema、日志字段语义不变；不得新增第二 UI 状态流或持久化字段。

## 3. 测试映射

| 契约/需求 | 自动化（JVM） | 人工验收（模拟器） |
|---|---|---|
| 速率/加速/上限/收尾/重置（FR-001~003、006、015） | `TypewriterRevealTest` | quickstart 3.1、3.2 |
| 字素切分安全（FR-004） | `GraphemeTextTest` | quickstart 3.1 |
| 前缀/最终一致、Markdown 兼容（FR-005、013） | 既有 `MarkdownStreamCacheTest`/`MarkdownParserTest`/`MarkdownRenderModelTest` 回归 + quickstart | quickstart 3.1、3.5 |
| 停止/失败/重试/切换（FR-007、009） | 既有 `ChatViewModelTest`/`ChatHistoryViewModelTest` 回归（状态语义不变） | quickstart 3.2 |
| 后台返回（FR-008） | — | quickstart 3.3 |
| 动画关闭、空闲帧（FR-010、011） | `TypewriterReveal` 边界测试 + 代码评审 | quickstart 3.4 |
| 全量回归（FR-013、014） | `./gradlew :app:testDebugUnitTest` 全部通过 | quickstart 3.5 |
