---
description: "Task list for history drawer exit animation"
---

# Tasks: 历史会话抽屉退场动画

**Input**: Design documents from `/specs/011-history-drawer-exit-animation/`

**Prerequisites**: plan.md (required), spec.md (required for user stories), research.md, data-model.md, contracts/drawer-exit-animation-contract.md, quickstart.md

**Tests**: 包含 JVM 单元测试任务（宪法 II 测试优先）；不新增/运行仪器化测试，动画观感、手势拦截与生命周期通过 `quickstart.md` 在模拟器人工验收。

**Organization**: 任务按用户故事分组，每个故事可独立实现与验证。

## Format: `[ID] [P?] [Story] Description with file path`

- **[P]**: 可并行（不同文件，无未完成依赖）
- **[Story]**: 所属用户故事（US1–US3）
- 所有任务包含精确文件路径

## Path Conventions

- 主源码：`app/src/main/kotlin/com/specktest/chat/`
- JVM 测试：`app/src/test/kotlin/com/specktest/chat/`
- 特性文档：`specs/011-history-drawer-exit-animation/`

---

## Phase 1: Setup (Shared Infrastructure)

- [X] T001 确认无依赖变更并记录基线：检查 `gradle/libs.versions.toml` 与 `app/build.gradle.kts` 无需修改；运行 `./gradlew :app:testDebugUnitTest` 确认既有 JVM 测试通过，作为红-绿基线。

## Phase 2: Foundational (Blocking Prerequisites)

> 本特性无跨故事的共享实现基础设施；`DrawerExitTransition` 从 US1 的测试先行任务开始建立，供 US1/US2/US3 共同使用。

- [X] T002 [P] 确认测试环境与既有 `HistoryDrawer` 调用方式（`app/src/androidTest/kotlin/com/specktest/chat/ui/ChatHistoryDrawerTest.kt`、`app/src/main/kotlin/com/specktest/chat/ui/chat/HistoryDrawer.kt`）无需修改既有参数签名即可兼容（新增参数带默认值）；确认 `compileDebugAndroidTestKotlin` 基线可编译。

**Checkpoint**: 基线与兼容约束明确，进入 US1。

---

## Phase 3: User Story 1 - 关闭历史抽屉时向左平滑退场 (Priority: P1) 🎯 MVP

**Goal**: 点击“×”时抽屉整体向左滑出屏幕、遮罩同步淡出，约 220ms 完成，内容全程可见；结束后卸载并恢复页面交互；退场中不会误触或重复关闭。

**Independent Test**: 打开抽屉点击“×”，观察面板向左滑出 + 遮罩淡出、动画结束无残影、页面恢复可点击；连续重复操作结果一致（quickstart 3.1）。

### Tests for User Story 1 ⚠️（先写测试并确认失败）

- [X] T003 [P] [US1] 新建 `app/src/test/kotlin/com/specktest/chat/ui/chat/DrawerExitTransitionTest.kt`：断言 `DURATION_MILLIS` 在 200–300ms 范围内；`panelTranslationFraction` 在 progress=1 返回 0、progress=0 返回 -1、中间值始终 ≤0 且随 progress 单调递增、越界 progress 被钳制；`scrimAlpha` 在 progress=1 返回 1、progress=0 返回 0 且单调、越界被钳制（对应契约 §1 与 `data-model.md` §2 `DrawerExitTransition.DURATION_MILLIS`、`DrawerExitTransition.panelTranslationFraction`、`DrawerExitTransition.scrimAlpha`）。

### Implementation for User Story 1

- [X] T004 [US1] 新建 `app/src/main/kotlin/com/specktest/chat/ui/chat/DrawerExitTransition.kt`：按契约 §1 实现常量与纯函数，使 T003 通过（对应 `data-model.md` §2 全部字段 `DrawerExitTransition.DURATION_MILLIS`、`DrawerExitTransition.panelTranslationFraction`、`DrawerExitTransition.scrimAlpha`）。
- [X] T005 [P] [US1] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt`：新增界面状态 `isDrawerMounted`（`state.isHistoryOpen` 为真时置 true；仅在 `HistoryDrawer` 回调 `onExitFinished` 后置 false），将 `HistoryDrawer` 改为受 `isDrawerMounted` 控制并传入 `isOpen = state.isHistoryOpen`、`onExitFinished = { isDrawerMounted = false }`；`BackHandler` 启用条件改为 `isDrawerMounted` 且仅在 `state.isHistoryOpen` 时发送 `CloseHistory`（退场中消费返回键不动作）（对应 `data-model.md` §3 `抽屉挂载与退场动画状态.isDrawerMounted`、`抽屉挂载与退场动画状态.isOpen`、`抽屉挂载与退场动画状态.onExitFinished` 与 §3.1 关闭/退场中转换）。
- [X] T006 [US1] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/HistoryDrawer.kt`：新增带默认值的 `isOpen: Boolean = true` 与 `onExitFinished: () -> Unit = {}` 参数；使用 `Animatable(1f)` 作为进度，在 `isOpen` 变为 false 且系统动画开启时 `animateTo(0f, tween(DrawerExitTransition.DURATION_MILLIS, easing = FastOutSlowInEasing))`，完成后调用 `onExitFinished()` 一次；遮罩使用 `graphicsLayer { alpha = DrawerExitTransition.scrimAlpha(progress.value) }`，面板 `Surface` 使用 `graphicsLayer { translationX = size.width * DrawerExitTransition.panelTranslationFraction(progress.value) }` 向左滑出；面板内容在动画期间保持完整渲染（对应 `data-model.md` §3 `抽屉挂载与退场动画状态.progress`、`抽屉挂载与退场动画状态.isOpen`、`抽屉挂载与退场动画状态.onExitFinished` 与 §3.1 动画转换；契约 §2.1~§2.4）。
- [X] T007 [US1] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/HistoryDrawer.kt`：在挂载且 `isOpen == false`（退场中）时于根容器最上层添加全屏触摸拦截层（消费点击/手势），确保面板、遮罩、关闭按钮与底层对话页在退场期间均不可交互、不重复触发关闭/选择/新建/输入；动画结束卸载后自动恢复底层页面交互（对应 `data-model.md` §4 退场中状态与 §3.1 退场中行；契约 §3.3）。

**Checkpoint**: US1 可独立验证——JVM 纯逻辑测试通过；模拟器点击“×”呈现向左滑出 + 遮罩淡出，结束后页面恢复（quickstart 3.1）。

---

## Phase 4: User Story 2 - 其他关闭方式与既有交互保持一致 (Priority: P2)

**Goal**: 遮罩点击、系统返回键、选择会话、当前会话、新建会话与“×”使用同一退场动画，且既有业务结果（切换/新建/生成中停止/搜索清空）保持不变。

**Independent Test**: 分别通过遮罩、返回键、选择其他/当前会话、新建会话关闭抽屉，均播放相同向左退场动画并达到正确页面状态（quickstart 3.2）。

### Implementation for User Story 2

- [X] T008 [US2] 核对并调整 `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt` 与 `app/src/main/kotlin/com/specktest/chat/ui/chat/HistoryDrawer.kt`：确保遮罩点击、返回键、选择会话、选择当前会话、新建会话与“×”均通过 ViewModel 将 `isHistoryOpen` 置 false 进入同一挂载/退场路径，不存在任何直接移除抽屉的旁路；退场期间选择/新建/遮罩回调不会重复执行；业务动作发生后目标会话/新建状态按既有规则生效，搜索查询在抽屉卸载后才重置；生成中切换/新建的停止并保留内容规则不变（对应 `data-model.md` §1 既有模型不变、§3.1 “任意关闭入口触发”转换、§3 不变量；契约 §3.1~§3.5）。
- [X] T009 [US2] 回归验证既有业务语义：运行 `./gradlew :app:testDebugUnitTest --tests "com.specktest.chat.ui.chat.ChatHistoryViewModelTest" --tests "com.specktest.chat.ui.chat.history.HistorySearchTest"`，确认关闭/选择/新建/生成停止语义与搜索规则未受影响；如有差异仅调整界面层接线，不修改 ViewModel 语义。

**Checkpoint**: US2 可独立验证——所有关闭入口动画一致且业务结果无回归（quickstart 3.2）。

---

## Phase 5: User Story 3 - 动画的可访问性、性能与边界一致性 (Priority: P3)

**Goal**: 系统关闭动画时立即关闭；退场中切后台/旋转返回后已关闭无残留；动画流畅不阻塞流式/逐字更新；主题/字号跟随。

### Tests for User Story 3 ⚠️（先写测试并确认失败）

- [X] T010 [P] [US3] 扩展 `app/src/test/kotlin/com/specktest/chat/ui/chat/DrawerExitTransitionTest.kt`：断言 `shouldAnimate(true) == true`、`shouldAnimate(false) == false`；越界 progress（如 `-1f`、`2f`、`NaN` 防护行为按实现约定）不产生越界位移/透明度；重复调用结果确定（对应契约 §1 与 `data-model.md` §2 `DrawerExitTransition.shouldAnimate`、`DrawerExitTransition.panelTranslationFraction`、`DrawerExitTransition.scrimAlpha`）。

### Implementation for User Story 3

- [X] T011 [US3] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/HistoryDrawer.kt`：接入系统动画开关检测（`Settings.Global.ANIMATOR_DURATION_SCALE != 0f` 沿用现有方式）；动画关闭时关闭抽屉直接 `progress.snapTo(0f)` 并立即调用 `onExitFinished()` 一次（无可见动画）；在退场期间监听页面生命周期，当生命周期低于 `STARTED`（切后台）或发生配置变化/组合销毁时立即结束退场并完成关闭，避免返回后残留遮罩或重放动画；确保 `onExitFinished` 幂等（每次关闭最多调用一次）（对应 `data-model.md` §3 `抽屉挂载与退场动画状态.animationsEnabled`、`抽屉挂载与退场动画状态.onExitFinished` 与 §3.1 动画关闭/生命周期行；契约 §2.5、§4.1、§4.4）。
- [X] T012 [US3] 审查并确保 `app/src/main/kotlin/com/specktest/chat/ui/chat/HistoryDrawer.kt` 退场动画仅使用绘制层变换（`graphicsLayer` 位移/透明度），不触发布局重排或重建列表；面板颜色、圆角、宽度与内容继续使用当前 `ChatVisualTokens` 与 `MaterialTheme.typography`；不阻塞底层 ViewModel 流式/逐字更新；既有 testTag 与语义保持不变（对应契约 §2.6、§4.2、§4.3；`data-model.md` §4 状态表）。

**Checkpoint**: US3 可独立验证——`DrawerExitTransitionTest` 通过；模拟器 quickstart 3.3 通过。

---

## Phase 6: Polish & Cross-Cutting Concerns

- [X] T013 [P] 运行完整验证：`./gradlew :app:testDebugUnitTest`、`./gradlew :app:assembleDebug`、`./gradlew :app:compileDebugAndroidTestKotlin`，确认 0 失败、无新增警告/错误并修复回归（涉及 `app/src/test/kotlin/com/specktest/chat/` 与相关主源码）。
- [X] T014 [P] 清理与文档同步：移除被替换的旧抽屉直接条件卸载/未用导入（`app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt`、`HistoryDrawer.kt`），确认无会话/搜索内容写入日志；若实现与设计有差异同步更新 `specs/011-history-drawer-exit-animation/` 文档（宪法 I、III、IV）。
- [ ] T015 按 `specs/011-history-drawer-exit-animation/quickstart.md` §3.1–3.4 在模拟器完成人工验收：× 退场方向/时长/内容可见与遮罩淡出、全部关闭入口一致性、退场中误触与返回键、系统动画关闭、切后台/旋转、软键盘、深色主题与字号、流式并发与既有功能回归；记录偏离项并修复。

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: 无依赖，可立即开始。
- **Foundational (Phase 2)**: 依赖 Setup；仅兼容性检查，不阻塞实现。
- **US1 (Phase 3)**: 测试 T003 先于实现 T004；T005（`ChatScreen.kt`）与 T004/T006 文件不同可并行准备，但需 T006 参数就绪后整体联调；T006→T007 同文件 `HistoryDrawer.kt` 串行。
- **US2 (Phase 4)**: 依赖 US1 的挂载与动画实现（T005/T006/T007）；T008→T009。
- **US3 (Phase 5)**: 依赖 US2；T010 测试先写；T011→T012 同文件 `HistoryDrawer.kt` 串行。
- **Polish (Phase 6)**: 依赖全部用户故事；T013/T014 可并行，T015 最后执行。

### User Story Dependencies

- **US1 (P1)**: 无其他故事依赖，是退场动画的最小可交付 MVP。
- **US2 (P2)**: 依赖 US1 的退场机制，覆盖所有关闭入口一致性与业务回归。
- **US3 (P3)**: 依赖 US1/US2 实现，覆盖系统动画关闭、生命周期边界与性能/可访问性。

### Within Each User Story

- 测试任务先写并观察失败（T003→T004；T010→T011/T012）。
- 同一文件任务串行：`HistoryDrawer.kt`（T006 → T007 → T008 → T011 → T012）、`ChatScreen.kt`（T005 → T008）、`DrawerExitTransitionTest.kt`（T003 → T010）。
- 不同文件任务可并行：T003 与 T005 可并行准备；T013 与 T014 可并行。

### Parallel Opportunities

- Phase 2: T002 独立。
- Phase 3: T003 测试与 T005 `ChatScreen` 改造可并行；T004（纯逻辑）与 T005 可并行。
- Phase 5: T010 测试独立编写。
- Phase 6: T013、T014 可并行，T015 最后。

---

## Parallel Example: User Story 1

```bash
Task: "T003 新建 DrawerExitTransitionTest.kt（先写失败测试）"
Task: "T005 修改 ChatScreen.kt（isDrawerMounted/BackHandler）"
# 观察失败后：
Task: "T004 新建 DrawerExitTransition.kt"
# 随后串行修改抽屉：
Task: "T006 修改 HistoryDrawer.kt（进度动画/位移/遮罩淡出）"
Task: "T007 修改 HistoryDrawer.kt（退场中触摸拦截）"
```

## Parallel Example: User Story 2

```bash
Task: "T008 核对/调整 ChatScreen.kt 与 HistoryDrawer.kt 所有关闭入口统一路径"
Task: "T009 运行 ChatHistoryViewModelTest 与 HistorySearchTest 回归"
```

## Parallel Example: User Story 3

```bash
Task: "T010 扩展 DrawerExitTransitionTest.kt（shouldAnimate/钳制/确定性）"
# 观察失败后：
Task: "T011 修改 HistoryDrawer.kt（系统动画关闭/生命周期清理/幂等回调）"
Task: "T012 审查 HistoryDrawer.kt（绘制层变换/主题字号/不阻塞流式）"
```

---

## Implementation Strategy

### MVP First (User Story 1 Only)

1. 完成 Phase 1 Setup 与 Phase 2 Foundational；
2. 完成 Phase 3 US1（T003–T007）；
3. **STOP and VALIDATE**：模拟器点击“×”验证向左滑出 + 遮罩淡出与动画结束卸载（quickstart 3.1）；
4. 此时已解决用户反馈的“直接消失”问题，可作为独立交付。

### Incremental Delivery

1. Setup + Foundational → 基线与兼容性确认；
2. US1 → 关闭按钮退场动画、遮罩淡出与退场交互拦截 → 验证；
3. US2 → 所有关闭入口统一与业务语义回归 → 验证；
4. US3 → 系统动画关闭、后台/配置变化清理、性能与主题字号 → 验证；
5. Polish → 全量测试构建、清理文档与模拟器人工验收。

### Notes

- `[P]` 任务为不同文件且无未完成依赖；同一文件任务必须串行。
- 测试先于实现并观察失败；保持“红-绿-重构”。
- 不修改 ViewModel/`ChatUiState`/`ChatIntent`/数据库/依赖；不记录用户内容到日志。
- 每次关闭 `onExitFinished` 最多调用一次；退场完成后覆盖层完全卸载。
- 每个检查点可独立验证对应故事；提交时同步包含 `spec.md`/`plan.md`/`tasks.md` 与代码（宪法附加约束）。
