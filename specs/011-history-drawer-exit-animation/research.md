# Research: 历史会话抽屉退场动画

**Feature**: `specs/011-history-drawer-exit-animation/spec.md` | **Date**: 2026-12-21

## R-1 退场动画实现方式（保持组合 + 动画进度）

**现状**：`ChatScreen` 使用 `if (state.isHistoryOpen) HistoryDrawer(...)` 条件组合；点击关闭后 ViewModel 立即将 `isHistoryOpen` 置为 `false`，抽屉在下一帧直接从组合树移除，没有任何退场过渡。

**决策**：
- 在 `ChatScreen` 引入顶层挂载状态 `isDrawerMounted`：当 `state.isHistoryOpen` 变为 `true` 时挂载 `HistoryDrawer`；当 `state.isHistoryOpen` 变为 `false` 后不立即卸载，而是把 `isOpen = false` 传给抽屉，待退场动画完成回调 `onExitFinished` 后才卸载（`isDrawerMounted = false`）。
- `HistoryDrawer` 内部使用 `Animatable(1f)` 作为过渡进度 `progress`：打开/稳定状态为 `1f`；当 `isOpen` 变为 `false` 时 `animateTo(0f, tween(220ms, easing = FastOutSlowInEasing))`，结束后调用 `onExitFinished()`。
- 面板 `Surface` 使用 `Modifier.graphicsLayer { translationX = -size.width * (1f - progress) }`：`progress=1` 时原位，`progress=0` 时整体平移自身宽度到屏幕左侧之外；面板内容随 `Surface` 一起移动，保持完整可见。
- 遮罩独立使用 `Modifier.graphicsLayer { alpha = progress }`（或 `graphicsLayer` 包裹遮罩背景）：`progress` 从 1→0 线性/同步淡出；与面板动画使用同一 `progress`，保证节奏同步。
- `animationsEnabled`（系统动画时长缩放非 0）为 `false` 时不播放动画：直接 `progress.snapTo(0f)` 并调用 `onExitFinished()`（或首次关闭即卸载）。

**理由**：单一进度同时驱动位移与透明度，天然同步；组合保持到动画结束才能渲染中间帧；`graphicsLayer` 位移/透明度只影响绘制层，不触发布局重排，性能开销低；自定义进度便于在退场期间统一拦截交互与处理生命周期边界，比 `AnimatedVisibility` 分别控制面板/遮罩更直接。

**备选方案**：
- `AnimatedVisibility(exit = slideOutHorizontally + fadeOut)` 包裹整个抽屉：遮罩与面板会一起淡出，无法做到“面板滑出 + 遮罩单独淡出且内容不透明”，且难以在退场中精确拦截所有点击/返回键。
- 在 ViewModel 中延迟 `isHistoryOpen=false`：会把动画时长耦合进业务状态与计时器，影响所有既有 ViewModel 测试与会话切换逻辑。

## R-2 退场期间的交互拦截与关闭入口一致性

**决策**：
- `ChatScreen` 的 `BackHandler` 启用条件从 `state.isHistoryOpen` 改为 `isDrawerMounted`：退场期间仍拦截系统返回键，但只在 `state.isHistoryOpen == true` 时发送 `CloseHistory`，退场中按返回键仅被消费、不退出页面/不重复关闭。
- 抽屉挂载期间，当 `isOpen == false`（退场中）在根容器最上层放一个全屏透明触摸拦截层（例如 `pointerInput` 消费点击/手势），使退场中的抽屉面板、遮罩以及底层对话页均不响应点击；关闭回调不会重复触发。
- 所有关闭入口（“×”、遮罩、返回键、选择会话/当前会话、新建会话）均通过 ViewModel 将 `isHistoryOpen` 置为 `false`，因此自动统一走同一退场动画，无需为每个入口单独处理；业务动作（切换/新建/停止生成）仍由 ViewModel 在点击时立即执行，退场动画仅负责视觉收尾。
- 退场中面板仍显示当前会话列表与搜索内容；`HistoryDrawer` 保持挂载直到动画结束，因此内部 `rememberSaveable` 搜索查询在动画结束后随卸载自然重置（满足既有关闭后清空搜索规则）。若选择会话导致 `currentConversationId` 立即变化，退场期间高亮可能即时切换到目标会话——不影响退场动画与最终一致性；可在动画期间冻结快照但会增加状态复杂度，默认不冻结（假设可接受；如需可后续优化）。
- 动画结束卸载后，覆盖层不再存在于组合中，底层页面恢复全部交互。

**理由**：ViewModel 语义不变、所有关闭入口统一；用挂载状态与触摸拦截保证退场过程不会误触或重复关闭。

## R-3 系统动画关闭与生命周期边界

**决策**：
- 沿用现有动画开关检测方式（`Settings.Global.ANIMATOR_DURATION_SCALE != 0f`，与 `MessageItems` 中既有检测一致；在抽屉内读取一次或封装小型共享工具）：关闭动画时关闭操作立即完成、不播放过渡。
- 生命周期：退场进行中若页面离开前台（生命周期低于 `STARTED`，例如按 Home 切后台）、发生配置变化或窗口销毁，则立即结束退场（`onExitFinished()`），避免返回后出现残留遮罩、半开面板或重新播放退场动画；Activity 重建后 `isDrawerMounted` 从 `false` 初始化，且 `state.isHistoryOpen` 已为 `false`，抽屉保持关闭。
- 退场动画使用 Compose 帧时钟（`Animatable`/`tween`），不阻塞主线程与 ViewModel 流式状态更新；底层流式/逐字刷新继续运行。

**理由**：满足 FR-010、FR-012、FR-011；减少生命周期边界上的视觉残留。

**备选方案**：忽略后台暂停（返回后继续播放剩余动画）：与规格“返回后抽屉已关闭完成”冲突，且可能出现遮罩残留状态。

## R-4 视觉参数与可测纯逻辑

**决策**：
- 新增纯 Kotlin `DrawerExitTransition`（`ui/chat/DrawerExitTransition.kt`）集中定义与计算：
  - `DURATION_MILLIS: Int = 220`（200–300ms 范围内）；
  - `panelTranslationFraction(progress: Float): Float = -(1f - progress.coerceIn(0f, 1f))`（0 表示原位，-1 表示面板完全移出左侧；实际像素偏移 = 面板宽度 × 该比例）；
  - `scrimAlpha(progress: Float): Float = progress.coerceIn(0f, 1f)`；
  - `shouldAnimate(animationsEnabled: Boolean): Boolean = animationsEnabled`。
- 缓动曲线使用 Compose 既有 `FastOutSlowInEasing`/等价标准曲线，不新增动画库依赖；面板与遮罩共享同一 `progress`，不存在时间差。
- `HistoryDrawer` 接收 `isOpen: Boolean` 与 `onExitFinished: () -> Unit`（带默认值保持既有直接调用测试/预览兼容？若默认 `isOpen=true, onExitFinished={}` 则可保持旧签名调用兼容，但 ChatScreen 传入真实值；测试 `ChatHistoryDrawerTest` 直接构造 HistoryDrawer 时无需修改仍能编译；但直接调用且点关闭回调只触发 onClose 不播放动画，符合单测场景）。
- 既有 `HistoryDrawer` 其他参数与 testTag 保持不变；新增可测试标识无需变更既有。

**理由**：动画的数值/方向/端点/时长可被 JVM 单元测试确定性验证；Compose 动画本身依赖帧调度，由模拟器人工验收。

## R-5 测试与验证策略

**决策**（遵循项目约定：仅 JVM 单元测试，不新增/运行仪器化测试）：
- 新增 `DrawerExitTransitionTest`：时长在 200–300ms、progress 端点（1 原位/遮罩不透明，0 完全左移/透明）、位移方向为向左（负值）且随 progress 单调、`scrimAlpha` 单调、越界 progress 被钳制、动画关闭标志判断。
- 既有全量 JVM 测试回归（`HistorySearchTest`、`HistoryFormatterTest`、`ChatViewModelTest`、`ChatHistoryViewModelTest` 等）；`compileDebugAndroidTestKotlin` 编译通过。
- 模拟器人工验收（`quickstart.md`）：点击“×”观察向左滑出 + 遮罩淡出（约 220ms）、所有关闭入口一致性、退场中点击/返回键/重复点击、搜索重置、键盘场景、系统动画关闭、后台/旋转、深色主题与字号、既有功能回归。

## R-6 依赖与兼容性

**决策**：零新增依赖（使用 Compose 现有 `Animatable`、`tween`、`FastOutSlowInEasing`、`graphicsLayer`）；不修改 Room schema、仓库、`ChatUiState`/`ChatIntent`/`ChatViewModel` 语义；`HistoryDrawer` 新参数带默认值以兼容直接调用；不改 010 抽屉打开布局与搜索逻辑。
