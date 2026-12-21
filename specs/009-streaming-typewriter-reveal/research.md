# Research: 流式回复逐字显示

**Feature**: `specs/009-streaming-typewriter-reveal/spec.md` | **Date**: 2026-12-21

## R-1 展示节奏与网络接收解耦

**现状**：`ChatViewModel` 每 50ms 合并发布累积增量，`MarkdownContent` 直接把收到的完整内容渲染出来；模型服务一次下发一句/一段时界面就整块跳变。

**决策**：
- ViewModel 与 `ChatUiState` 保持完整已接收内容为唯一数据源（不改 008 发布语义）。
- 界面层新增**展示进度**（已显示字素簇数），由帧时钟驱动逐字推进；渲染时取完整内容的前缀 `graphemes[0..displayed)` 交给既有 `MarkdownContent(streaming = true)`。
- 展示进度是界面临时状态，不改 `ChatUiState`、不新增 Intent、不写日志。

**理由**：不改动已验证的网络/MVI/持久化逻辑，把闪烁问题局限在展示层；每帧只把前缀增长 1–3 字，增量 Markdown 缓存只重排尾部块。

**备选方案**：在 ViewModel 中用定时器逐字发布状态（60Hz 状态流导致全屏幕重组与测试复杂）；由服务端控制逐字（不可控且增加延迟）。

## R-2 揭示速度模型（基础速率 + 积压自适应 + 收尾）

**决策**：纯 Kotlin `TypewriterReveal` 控制器：
- 常规速率：`baseRate = 15 字/秒`；积压加速：`rate = min(maxRate=30, baseRate + max(0, backlog - deadZone=12) × acceleration(1.5))`。
- 小数累加器保留亚字符进度；15 字/秒在 60fps 下正好每 4 帧输出一个字（约 67ms/字），避免帧间节奏抖动；设 12 字积压死区避免网络分块到达时忽快忽慢。
- 收尾模式（完成）：进入收尾时按 `rate = max(baseRate, backlog / 0.5s × 1.05)` 计算一次并保持不变，保证剩余内容约 600ms 内播完。
- 控制器的推进函数接受 `dtSeconds` 与目标长度，状态只在控制器内部（小数累加器），JVM 可用确定性步长测试。

**理由**：15 字/秒接近中文舒适阅读速度（用户反馈 20 字/秒仍偏快，进一步降低至 15 字/秒）；死区与更温和的加速（上限 30 字/秒）避免成块内容到达时先猛追再停顿；小数累加与 15 字/秒的帧比例使 60fps 下节奏稳定，100 字积压约 3.9 秒追平，满足 SC-002。

**备选方案**：固定每帧 1 字（中文 30 字/秒偏快且不可调）；固定速率不加速（长段落后会长期滞后）；逐 delta 队列动画（复杂且难测试）。

## R-3 字素簇切分

**决策**：新增 `GraphemeText` 封装 `java.text.BreakIterator.getCharacterInstance()` 计算字素簇边界（`IntArray` 存 UTF-16 边界偏移）；按单位数量截取前缀，自动保护代理对与组合字符。文本内容变化时（最多 20Hz 发布）重新计算边界；每帧展示只需按边界 O(1) 取偏移。

**理由**：JDK/Android 平台自带、无新依赖；避免 emoji 被切成半个代理项或组合音标被拆开；重新计算频率受 008 发布窗口约束，成本可控。

**备选方案**：按 `String.length` 切分（会切坏 emoji/组合字符）；按 code point 切分（组合字符仍可能被拆）；自研 Unicode 规则（复杂且易错）。

## R-4 帧驱动与状态生命周期（完成/停止/后台/切换）

**决策**：在 `MessageItems` 的助手内容渲染处新增 `StreamingAssistantContent`：
- 仅 `STREAMING` 状态（或 `COMPLETED` 收尾中）运行 `LaunchedEffect` + `withFrameNanos` 循环；`remember(message.id)` 持有展示进度与控制器。
- 完成：状态变 `COMPLETED` 后进入收尾模式，播完后停止循环并切换为静态完整渲染（MarkdownContent streaming=false），与历史一致。
- 停止/失败/中断：立即把展示进度设为完整长度并退出循环。
- 后台返回：若相邻帧间隔超过 0.5s（后台暂停帧回调），直接把进度设为最新完整长度，避免重播积压（满足 008 FR-013 与本次 FR-008）。
- 新消息/重试：消息卡片重新进入 `STREAMING` 时重新初始化进度为 0；切换会话随 key(message.id) 重建。
- 系统动画关闭（沿用现有 `Settings.Global.ANIMATOR_DURATION_SCALE` 检测方式）：直接使用完整长度展示，不运行逐字循环。
- 循环在非 STREAMING 且收尾完成后退出，空闲无帧活动。

**理由**：帧时钟只在动画需要时注册回调；展示状态随消息 ID 作用域释放；不改 ViewModel。

**备选方案**：在 ViewModel 里保存 progress（违反 MVI 单一状态与性能）；全局协程持续 tick（空闲耗电）。

## R-5 与增量 Markdown / 自动滚动协同

**决策**：`StreamingAssistantContent` 将截取后的前缀传给现有 `MarkdownContent(content=visibleText, streaming=true)`；在 `COMPLETED` 收尾期间仍走流式缓存，收尾完成或非流式状态切换为静态构建。008 的自动跟随继续通过布局信息在每帧增长时平滑补差，用户上滑暂停逻辑不变。

**理由**：复用已验证的增量缓存与块级跳过；每帧新增字符只影响尾部块；最终静态渲染保证与历史消息一致。

## R-6 测试与可访问性

**决策**：JVM 单元测试覆盖 `TypewriterReveal`（基础速率、小数累加、积压加速、上限、收尾 600ms、非法 dt、重置）与 `GraphemeText`（中英文、emoji 代理对、组合字符、空串、截取与越界）；既有 008 与全部回归测试保持通过。动画关闭、后台返回、停止/切换视觉行为通过模拟器人工验收（`quickstart.md`）；不新增仪器化测试。

## R-7 依赖与兼容性

**决策**：零新增依赖；不改 `ChatUiState`/`MessageUiModel`/`ChatIntent`、Room schema、网络协议、Markdown 排版与 008 发布窗口；新增文件仅位于 `ui/chat`。
