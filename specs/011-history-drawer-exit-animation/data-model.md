# Data Model: 历史会话抽屉退场动画

**Feature**: `specs/011-history-drawer-exit-animation/spec.md` | **Date**: 2026-12-21

本特性**不新增持久化表、不修改 Room schema（保持版本 2）、不修改会话/消息存储与仓库接口**；`ChatUiState`/`ChatIntent`/`ChatViewModel` 及其 `isHistoryOpen` 语义不变。新增模型均为界面运行期动画状态。

## 1. 既有模型（不变）

- `ChatUiState.isHistoryOpen`：业务开关；`true` 时打开历史抽屉，关闭操作（`CloseHistory`/`SelectConversation`/`NewConversation` 等）将其置为 `false`。
- `HistoryConversationUiModel`、`HistoryFormatter`、`HistorySearch` 与 010 的布局/搜索行为保持不变。
- 抽屉内部搜索查询（`rememberSaveable`）在抽屉挂载期间保留，卸载后清空（沿用 010 规则）。

## 2. DrawerExitTransition（纯逻辑常量/计算，运行期）

| 字段/函数 | 类型 | 约束/取值 | 说明 |
|---|---|---|---|
| `DURATION_MILLIS` | `Int` | `220`，位于 200–300ms 范围内 | 退场动画时长 |
| `panelTranslationFraction(progress)` | `(Float) -> Float` | `progress` 先钳制到 `0..1`；`1f -> 0f`，`0f -> -1f`，公式 `-(1f - progress)` | 面板水平位移占面板宽度的比例（负值表示向左） |
| `scrimAlpha(progress)` | `(Float) -> Float` | `progress` 先钳制到 `0..1`；等于 `progress` | 遮罩不透明度比例（1 不透明，0 完全透明） |
| `shouldAnimate(animationsEnabled)` | `(Boolean) -> Boolean` | 与输入一致 | 系统动画关闭时为 `false`，跳过过渡 |

**不变量**：`panelTranslationFraction` 恒 ≤ 0（只向左移）且随 `progress` 单调递增；`scrimAlpha` 在 0..1 内单调递增；两者均接受并钳制越界输入；动画时长固定为 200–300ms 内。

## 3. 抽屉挂载与退场动画状态（界面层，运行期）

| 字段 | 类型 | 初始/约束 | 说明 |
|---|---|---|---|
| `isDrawerMounted` | `Boolean`（`ChatScreen` 组合状态） | 初始 `false`；`state.isHistoryOpen == true` 时置 `true`；退场动画完成后置 `false` | 控制 `HistoryDrawer` 是否存在于组合中 |
| `isOpen` | `Boolean`（`HistoryDrawer` 参数） | 等于 `state.isHistoryOpen` | 为 `false` 表示进入退场；退场中保持 `false` |
| `progress` | `Float`（`Animatable<Float>`） | 初始 `1f`；打开稳定为 `1f`；关闭动画目标 `0f` | 驱动面板位移与遮罩透明度 |
| `animationsEnabled` | `Boolean` | 来自系统动画时长缩放设置（非 0 为 `true`） | 为 `false` 时关闭立即完成 |
| `onExitFinished` | `() -> Unit` | 仅在退场完成或跳过动画时调用一次 | 通知 `ChatScreen` 卸载覆盖层 |

### 3.1 状态转换

| 条件/事件 | 行为 |
|---|---|
| `state.isHistoryOpen` 由 `false -> true` | `isDrawerMounted = true`；`HistoryDrawer` 以 `isOpen = true`、`progress = 1f` 显示（打开方式保持现状，无进场动画） |
| 任意关闭入口触发（×、遮罩、返回键、选择会话、当前会话、新建会话） | ViewModel 将 `isHistoryOpen` 置为 `false`（同时执行业务动作）；`HistoryDrawer` 保持挂载并收到 `isOpen = false` |
| `isOpen` 变为 `false` 且系统动画开启且 `progress > 0f` | 启动 `progress.animateTo(0f, tween(220ms))`；面板按 `panelTranslationFraction(progress)` 左移，遮罩按 `scrimAlpha(progress)` 淡出；动画完成后调用 `onExitFinished()` → `isDrawerMounted = false` |
| `isOpen` 变为 `false` 且系统动画关闭 | 直接 `progress = 0f` 并调用 `onExitFinished()`，无可见动画 |
| 退场中（已挂载且 `isOpen == false`） | 覆盖层保持全屏触摸拦截；面板/遮罩/关闭按钮/原页面点击均不触发操作；`BackHandler` 消费返回键但不重复关闭 |
| 退场中应用进入后台/生命周期低于 `STARTED`/配置变化卸载 | 立即完成退场（不等待动画），返回或重建后抽屉为关闭状态、无遮罩残留 |
| 动画完成卸载后再次打开抽屉 | 重新挂载，`progress = 1f`，搜索查询已清空（卸载重置） |

**不变量**：
- `progress` 始终在 `0f..1f`；面板从不向右移动；遮罩透明度与进度同步。
- 退场动画期间抽屉内容不提前清空或卸载；卸载只发生在进度归零且回调触发后。
- 每次关闭最多调用一次 `onExitFinished`；退场期间不产生重复业务动作。

## 4. 交互与可访问性状态

| 状态 | 遮罩 | 抽屉内容 | 底层页面 | 系统返回键 |
|---|---|---|---|---|
| 打开（`isOpen=true`） | 可见、可点击关闭 | 可交互（搜索/列表/关闭/新建） | 不可点击 | 关闭抽屉 |
| 退场中（挂载且 `isOpen=false`，progress>0） | 随进度淡出、拦截点击 | 视觉保留、不可交互 | 不可点击 | 仅消费不动作 |
| 已卸载（`isDrawerMounted=false`） | 不存在 | 不存在 | 恢复可交互 | 正常页面行为 |

主题/字号变化时，面板尺寸、圆角与内容沿用当前 `ChatVisualTokens` 与 `MaterialTheme.typography`；退场动画使用同一 `progress` 不受主题/字号影响。

## 5. 关系

```text
ChatUiState.isHistoryOpen（业务开关，不变）
        │
        ▼
ChatScreen.isDrawerMounted（挂载保持到动画结束）
        │ isOpen
        ▼
HistoryDrawer
  progress(Animatable 1..0) ──┬──▶ 面板 translationX = -width × (1 - progress)
                              └──▶ 遮罩 alpha = progress
        │ progress==0 / 跳过动画
        ▼
onExitFinished → isDrawerMounted=false（卸载、交互恢复、搜索清空）
```
