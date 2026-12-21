# Implementation Plan: 历史会话抽屉退场动画

**Branch**: `011-history-drawer-exit-animation` | **Date**: 2026-12-21 | **Spec**: [spec.md](./spec.md)

## Summary

解决历史会话抽屉点击“×”关闭时瞬间消失的问题，为所有关闭入口增加统一的向左滑出退场动画：

1. **挂载保持**：`ChatScreen` 增加 `isDrawerMounted`；`state.isHistoryOpen` 变为 `false` 后不立即卸载 `HistoryDrawer`，而是以 `isOpen = false` 保持挂载，直到退场动画完成回调 `onExitFinished` 再卸载。
2. **进度驱动动画**：新增纯逻辑 `DrawerExitTransition`（时长 220ms、位移比例、遮罩透明度、动画开关判断）；`HistoryDrawer` 用 `Animatable(1f→0f)` + `tween(220ms)` 驱动：面板 `graphicsLayer.translationX = -width × (1 - progress)` 向左滑出，遮罩 `alpha = progress` 同步淡出；动画结束/跳过时调用 `onExitFinished` 一次。
3. **交互与边界**：退场期间保持全屏触摸拦截（不重复关闭、不误触底层页面）、`BackHandler` 消费返回键、搜索内容保持到卸载后重置；系统动画关闭时立即完成；退场中离开前台/配置变化立即结束退场并清理。
4. **零业务改动**：ViewModel、`ChatUiState`/`ChatIntent`、Room schema、日志、依赖不变；所有关闭入口共享同一动画路径。

## Technical Context

**Language/Version**: Kotlin 2.0.21（JVM 17）

**Primary Dependencies**: 沿用现有锁定版本，不新增依赖：Compose BOM 2024.12.01（`androidx.compose.animation.core.Animatable`/`tween`/`FastOutSlowInEasing`、`ui.graphics.graphicsLayer`、`pointerInput`）、lifecycle 2.8.7、activity 1.9.3 等。

**Storage**: 无变更（Room schema v2、DataStore、会话/消息存储不变）。

**Testing**:
- 新增 `DrawerExitTransitionTest`（JVM：时长范围、位移比例端点/方向/单调/钳制、遮罩透明度端点/单调/钳制、`shouldAnimate`）。
- 既有全部 JVM 测试回归（010 的 `HistorySearchTest`、`HistoryFormatterTest`、主题 token、`ChatViewModelTest` 等）；`compileDebugAndroidTestKotlin` 编译通过（不运行仪器化测试）。
- 测试优先：先写失败测试再实现；动画观感、手势拦截、生命周期与系统动画关闭通过 `quickstart.md` 模拟器人工验收。

**Target Platform**: Android 手机应用；`minSdk 26`、`targetSdk 35`、`compileSdk 35`；Android 12+ 模拟器；浅色/深色主题、100%–200% 动态字号、系统动画关闭、软键盘、横竖屏。

**Project Type**: Android 单模块移动应用（`app/`）；改动集中在 `ui/chat/ChatScreen.kt`、`HistoryDrawer.kt` 与新增 `DrawerExitTransition.kt` 及测试。

**Performance Goals**:
- 退场动画时长 220ms（200–300ms 范围），面板与遮罩同步；
- 使用绘制层变换（位移/透明度），不触发布局重排，保持约 60fps、无可感知掉帧；
- 不阻塞底层流式/逐字渲染。

**Constraints**:
- 所有关闭入口（×、遮罩、返回键、选择会话、当前会话、新建会话）统一向左滑出 + 遮罩淡出；
- 退场期间面板内容不提前清空、底层页面与面板均不可交互、返回键被消费、回调不重复；
- 动画结束后覆盖层完全卸载，页面恢复交互；搜索查询随卸载清空（010 规则）；
- 系统动画关闭时跳过动画立即完成；退场中离开前台/配置变化立即清理；
- `ChatUiState`/`ChatIntent`/`ChatViewModel`、数据库/仓库/依赖不变；既有 `HistoryDrawer` 参数与 testTag 保持兼容（新增参数带默认值）；
- 全部颜色/尺寸沿用当前 `ChatVisualTokens` 与 `MaterialTheme.typography`，退场跟随主题/字号。

**Scale/Scope**: 单用户本地应用；新增 1 个纯 Kotlin 文件与 1 个测试文件，修改 `ChatScreen.kt`、`HistoryDrawer.kt` 两个主源码文件；无数据/协议变更。

**Key Dependency Versions**: 无新增或升级依赖。
**Compatibility**: 无 schema/接口不兼容变更；`HistoryDrawer` 新增参数带默认值保持直接调用兼容；应用版本遵循 SemVer，无需主版本递增。

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| 原则/约束 | 结论 | 计划中的落实方式 |
|---|---|---|
| I. 规格驱动开发 | PASS | 映射 FR-001~FR-014、SC-001~SC-007；`spec.md`/`plan.md`/`tasks.md` 与代码同变更提交。 |
| II. 测试优先（不可协商） | PASS | 先写失败 `DrawerExitTransitionTest` 再实现；既有全量 JVM 测试回归；动画观感/手势/生命周期通过模拟器人工验收（不新增仪器化测试）。 |
| III. 简洁性 | PASS | 不新增依赖；一个纯逻辑常量/计算对象 + 挂载状态 + 单 `Animatable` 进度；不修改 ViewModel/数据层/业务逻辑。 |
| IV. 可观测性 | PASS | 不新增日志、不记录对话或搜索内容；不吞错（退场仅动画状态，无业务错误路径）。 |
| V. 版本与兼容性 | PASS | 依赖、schema、状态/Intent 不变；`HistoryDrawer` 新参数默认值兼容既有调用；无主版本递增。 |
| VI. Kotlin 与 MVI 架构 | PASS | 全部 Kotlin；`ChatUiState` 仍为业务唯一数据源；`isDrawerMounted`/`progress` 仅为界面瞬时动画状态，不回写业务状态、不新增 Intent（Complexity Tracking 说明）；动画协程绑定组合作用域并在卸载时取消（结构化并发）。 |
| VII. 流式响应与多轮对话 | PASS | 不触碰流式/发布/停止/重试/逐字揭示逻辑；退场不阻塞 ViewModel；生成中切换/新建的停止规则不变。 |
| 附加约束：Android + Kotlin/MVI/流式 | PASS | 保持单模块 Android 应用与既有架构。 |
| 附加约束：密钥/隐私 | PASS | 不触碰配置/网络层；不写用户内容/搜索词到日志。 |
| 附加约束：生成文件不手改 | PASS | 无生成文件或 schema 变更。 |
| 附加约束：偏离需记录 | PASS | 无 MUST 类规则偏离；Complexity Tracking 记录界面瞬时动画状态说明。 |

**Phase 0 gate**: PASS（无 NEEDS CLARIFICATION；决策见 `research.md` R-1~R-6）。
**Post-Phase 1 re-check**: PASS（`data-model.md`、`contracts/drawer-exit-animation-contract.md`、`quickstart.md` 与上述原则一致）。

## Project Structure

### Documentation (this feature)

```text
specs/011-history-drawer-exit-animation/
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/drawer-exit-animation-contract.md
├── checklists/requirements.md
└── tasks.md
```

### Source Code (repository root)

```text
app/src/
├── main/kotlin/com/specktest/chat/ui/chat/
│   ├── DrawerExitTransition.kt        # 新增：时长/位移/遮罩/动画开关纯逻辑
│   ├── ChatScreen.kt                  # 更新：isDrawerMounted 挂载保持、退场中 BackHandler 消费、传入 isOpen/onExitFinished
│   └── HistoryDrawer.kt               # 更新：Animatable 进度 + 面板位移/遮罩淡出、退场触摸拦截、系统动画关闭/生命周期结束
└── test/kotlin/com/specktest/chat/ui/chat/
    └── DrawerExitTransitionTest.kt    # 新增：纯逻辑测试
```

**Structure Decision**: 只改动 `ui/chat` 展示层；退场动画仅依赖 Compose 现有动画 API 与系统动画检测，不修改 `MarkdownContent`/流式/ViewModel/数据层。`HistoryDrawer` 新增 `isOpen: Boolean = true` 与 `onExitFinished: () -> Unit = {}` 参数，保持既有调用/测试编译兼容。

## 实现要点

1. **纯逻辑 `DrawerExitTransition`（FR-001、FR-003、FR-004、FR-010、FR-013；契约 §1）**
   - `DURATION_MILLIS = 220`；`panelTranslationFraction(progress) = -(1f - clamp(progress))`；`scrimAlpha(progress) = clamp(progress)`；`shouldAnimate(animationsEnabled)`。
   - 先写 `DrawerExitTransitionTest` 断言端点、方向、单调、钳制、时长范围并确认失败后实现。

2. **挂载保持与关闭入口统一（FR-005~FR-009；契约 §3）**
   - `ChatScreen`：新增 `var isDrawerMounted by remember { mutableStateOf(false) }`；`LaunchedEffect(state.isHistoryOpen)` 在 `true` 时置 `true`；当 `isDrawerMounted` 为真时渲染 `HistoryDrawer(isOpen = state.isHistoryOpen, onExitFinished = { isDrawerMounted = false }, ...)`，其余参数与回调不变（所有关闭入口通过 ViewModel 将 `isHistoryOpen` 置 false，统一触发退场）。
   - `BackHandler(enabled = isDrawerMounted)`：仅 `state.isHistoryOpen == true` 时发送 `CloseHistory`，退场中消费返回键不动作。
   - `HistoryDrawer` 新增 `isOpen: Boolean = true`、`onExitFinished: () -> Unit = {}` 参数。

3. **动画渲染（FR-001~FR-005、FR-011、FR-013；契约 §2）**
   - `HistoryDrawer` 内 `val progress = remember { Animatable(1f) }`；`val context = LocalContext.current` 检测系统动画（`Settings.Global.ANIMATOR_DURATION_SCALE != 0f`）。
   - `LaunchedEffect(isOpen, animationsEnabled)`：
     - `isOpen == true`：`progress.snapTo(1f)`（或保持）；
     - `isOpen == false`：若 `!animationsEnabled` 则 `progress.snapTo(0f); onExitFinished(); return`；否则 `progress.animateTo(0f, tween(DURATION_MILLIS, easing = FastOutSlowInEasing)); onExitFinished()`。
   - 渲染：遮罩 Box `Modifier.graphicsLayer { alpha = DrawerExitTransition.scrimAlpha(progress.value) }`；面板 `Surface` 在原有 align/size/shape 基础上 `.graphicsLayer { translationX = size.width * DrawerExitTransition.panelTranslationFraction(progress.value) }`；面板内容在进度过程中保持不变。
   - 退场期间（挂载且 `!isOpen`）在根 Box 最上层添加全屏触摸拦截层（`pointerInput` 消费点击/拖拽）覆盖面板、遮罩与底层页面；关闭/选择/新建回调不会重复触发。
   - 生命周期：在退场时监听/检查页面生命周期，低于 `STARTED`（切后台）或组合销毁/配置变化时立即完成关闭（`onExitFinished` 或在重建后 `isDrawerMounted` 初始 false）；不等待动画。退场完成后搜索查询随 `HistoryDrawer` 卸载自然清空。
   - 动画使用绘制变换，不修改布局尺寸；主题/字号样式沿用 010 实现。

4. **验证（FR-014、SC-001~SC-007）**
   - 先写测试 T00x；实现后运行 `./gradlew :app:testDebugUnitTest`（全量）、`assembleDebug`、`compileDebugAndroidTestKotlin`。
   - 模拟器人工验收按 `quickstart.md` §3.1–3.4：× 退场方向/时长/内容可见、遮罩淡出、全部关闭入口、退场中误触与返回键、系统动画关闭、切后台/旋转、键盘、深色/字号、流式并发与回归。

## Complexity Tracking

| Violation/说明 | Why Needed | Simpler Alternative Rejected Because |
|---|---|---|
| `ChatScreen` 持有 `isDrawerMounted` 与 `HistoryDrawer` 持有 `Animatable` 进度（业务状态之外） | 退场动画需要在 `isHistoryOpen=false` 后继续组合并渲染中间帧；动画结束才卸载。它们仅为界面瞬时状态，不参与业务逻辑、不持久化、不回写 `ChatUiState` | 把“延迟关闭/动画进度”放入 ViewModel：耦合业务状态与计时器，影响会话切换/搜索清空及全部 ViewModel 测试；用 `AnimatedVisibility` 整层淡出无法单独控制面板滑动与遮罩淡出且难以拦截退场交互 |

无宪法 MUST 规则违反；新增纯逻辑对象与动画状态为满足 FR-001~FR-013 的最小设计。
