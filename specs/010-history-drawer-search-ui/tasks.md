---
description: "Task list for history drawer alignment and search"
---

# Tasks: 历史会话抽屉对齐与搜索完善

**Input**: Design documents from `/specs/010-history-drawer-search-ui/`

**Prerequisites**: plan.md (required), spec.md (required for user stories), research.md, data-model.md, contracts/history-drawer-contract.md, quickstart.md

**Tests**: 包含 JVM 单元测试任务（宪法 II 测试优先）；不新增/运行仪器化测试，抽屉整屏对齐、遮罩、键盘、主题字号与 TalkBack 通过 `quickstart.md` 在模拟器人工验收。

**Organization**: 任务按用户故事分组，每个故事可独立实现与验收。

## Format: `[ID] [P?] [Story] Description with file path`

- **[P]**: 可并行（不同文件，无未完成依赖）
- **[Story]**: 所属用户故事（US1–US3）
- 所有任务包含精确文件路径

## Path Conventions

- 主源码：`app/src/main/kotlin/com/specktest/chat/`
- JVM 测试：`app/src/test/kotlin/com/specktest/chat/`
- 特性文档：`specs/010-history-drawer-search-ui/`

---

## Phase 1: Setup (Shared Infrastructure)

- [X] T001 确认无依赖变更并记录基线：检查 `gradle/libs.versions.toml` 与 `app/build.gradle.kts` 无需修改；运行 `./gradlew :app:testDebugUnitTest` 确认既有全部 JVM 测试通过，作为红-绿基线。

## Phase 2: Foundational (Blocking Prerequisites)

- [X] T002 [P] 在 `app/src/main/kotlin/com/specktest/chat/ui/components/ChatIcons.kt` 新增手绘 `Search` 图标（圆 + 斜柄，风格同现有图标，使用现有 `icon()`/`stroke()` 构建，不新增依赖），供抽屉搜索框使用（对应契约 §1.5 搜索图标、`data-model.md` §4 `搜索输入框` 图标）。

**Checkpoint**: 搜索图标就绪，用户故事可开始。

---

## Phase 3: User Story 1 - 历史抽屉按设计稿整屏对齐并完整还原视觉 (Priority: P1) 🎯 MVP

**Goal**: 启用 edge-to-edge，抽屉作为顶层覆盖层铺满窗口（背景贴屏幕顶/底），内容避开状态栏/导航栏/刘海安全区，遮罩覆盖顶栏并拦截交互，视觉度量对齐设计稿。

**Independent Test**: 在带状态栏与导航栏的模拟器打开抽屉：背景顶部/底部与屏幕边缘对齐、内容位于安全区、遮罩覆盖顶栏且顶栏不可点击；关闭方式与既有规则一致（quickstart 3.1）。

### Implementation for User Story 1

- [X] T003 [P] [US1] 修改 `app/src/main/kotlin/com/specktest/chat/MainActivity.kt`：调用 `enableEdgeToEdge()` 启用 edge-to-edge，使窗口可绘制到状态栏与导航栏区域（对应 `data-model.md` §3 `抽屉布局状态.顶部安全区`、`抽屉布局状态.底部安全区` 与契约 §1.6）。
- [X] T004 [P] [US1] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatTopBar.kt`：顶栏背景（`tokens.topBarContainer`）铺满到状态栏后，内容行应用 `statusBarsPadding()`，确保 edge-to-edge 下顶栏内容不被状态栏遮挡且视觉与既有保持一致（对应 `data-model.md` §3 `抽屉布局状态.顶部安全区`；契约 §1.6）。
- [X] T005 [P] [US1] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt`：最外层改为 `Box(fillMaxSize)` 包裹原有 `Scaffold`，将 `HistoryDrawer` 从 `Scaffold` 内容 `padding` 内移到 `Box` 顶层覆盖层（仅 `state.isHistoryOpen` 时组合，绘制在 `Scaffold` 之后），保持页面根背景与现有对话/欢迎/输入区布局不变（对应 `data-model.md` §3 `抽屉布局状态.遮罩`、`抽屉布局状态.面板高度`；契约 §1.1）。
- [X] T006 [US1] 重写 `app/src/main/kotlin/com/specktest/chat/ui/chat/HistoryDrawer.kt` 的布局骨架与视觉度量：面板 `Surface` 占满窗口高度、宽 `HISTORY_PANEL_WIDTH_FRACTION`、`tokens.drawerShape`；Column 按 `WindowInsets.safeDrawing`/`statusBarsPadding`/`navigationBarsPadding` 处理安全区；固定结构为头部（调整内边距、视觉 32dp 关闭按钮、触控 ≥48dp）→ 搜索区占位 → `LazyColumn(weight(1f))` → 分隔线 + 底部新建按钮（视觉 42dp、触控 ≥48dp、底部导航安全区）；分组标题/会话项按 mockup 微调间距与字号；遮罩 `history_scrim` 覆盖整屏拦截点击；保留全部既有 testTag（对应 `data-model.md` §3 `抽屉布局状态.面板宽度`、`面板高度`、`形状`、`顶部安全区`、`底部安全区`、`遮罩`、`固定区域` 与 §4 既有标识；契约 §1.2~§1.5、§1.7）。

**Checkpoint**: US1 可独立验证——模拟器打开抽屉整屏对齐、遮罩覆盖顶栏、既有交互正常（quickstart 3.1）。

---

## Phase 4: User Story 2 - 在抽屉中搜索历史会话 (Priority: P1)

**Goal**: 抽屉头部下方提供搜索框，按标题/摘要忽略大小写实时筛选并保留分组/排序/当前会话高亮；支持清除、空结果提示、关闭重置与键盘可达。

**Independent Test**: 准备 20+ 跨日期会话，验证空查询/标题匹配/摘要匹配/大小写与空白/无结果空态/清除恢复/关闭重开重置/键盘弹出场景（quickstart 3.2、3.3）。

### Tests for User Story 2 ⚠️（先写测试并确认失败）

- [X] T007 [P] [US2] 新建 `app/src/test/kotlin/com/specktest/chat/ui/chat/history/HistorySearchTest.kt`：断言 `normalizeQuery`（仅去首尾空白、保留中间空格）、`matches`（空查询全匹配、标题匹配、摘要匹配、英文忽略大小写、首尾空白忽略、中间空格整体匹配、无匹配）、`filter`（保持顺序、不改输入）、`sections`（保留今天/昨天/更早分组与组内顺序、跳过空分组、当前会话信息保留）（对应契约 §2 与 `data-model.md` §2 `搜索查询.normalizeQuery`、`搜索查询.matches`、`搜索查询.filter`、`搜索查询.sections`、`搜索查询.searchQuery`）。
- [X] T008 [P] [US2] 在 `app/src/test/kotlin/com/specktest/chat/ui/theme/ThemeTokensTest.kt` 中先添加失败断言：搜索框前景色（选定的既有 token）对 `tokens.brandContainer` 的对比度 ≥4.5:1（浅色与深色两套），同时保持无硬编码颜色检查通过（对应契约 §1.5 搜索框对比度、`data-model.md` §4 `搜索输入框`）。

### Implementation for User Story 2

- [X] T009 [US2] 新建 `app/src/main/kotlin/com/specktest/chat/ui/chat/history/HistorySearch.kt`：按契约 §2 实现 `normalizeQuery`、`matches`、`filter`、`sections`（复用 `HistoryFormatter.sections`），使 T007 通过（对应 `data-model.md` §2 搜索查询与筛选全部字段 `搜索查询.searchQuery`、`搜索查询.normalizeQuery`、`搜索查询.matches`、`搜索查询.filter`、`搜索查询.sections`）。
- [X] T010 [US2] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/HistoryDrawer.kt`：内部以 `remember { mutableStateOf("") }` 保存查询（关闭离开组合自动清空）；新增胶囊搜索框（`BasicTextField` 单行、占位“搜索会话”、左侧 `ChatIcons.Search` 图标、`tokens.brandContainer` 背景、圆角 19dp、`heightIn(min = 38.dp)`、外层触控 ≥48dp、`testTag("history_search_input")`）；查询非空显示 `history_search_clear` 清除按钮（`ChatIcons.Close`，contentDescription “清除搜索”）；列表数据改为 `remember(conversations, query, now, zone) { HistorySearch.sections(conversations, query, now, zone) }` 驱动（对应 `data-model.md` §2 `搜索查询.searchQuery`、§4 `搜索输入框`/`搜索清除按钮`；契约 §3.1、§3.2、§3.3）。
- [X] T011 [US2] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/HistoryDrawer.kt`：实现空态分支优先级与键盘处理——`conversations.isEmpty()` 显示既有 `history_empty_state`；否则规范化查询非空且无结果时显示 `history_search_empty`（“未找到相关会话” + `history_search_clear_empty` 清空入口），不显示分组标题；底部新建按钮始终保留；抽屉内容应用 IME insets（`imePadding` 与导航安全区不双重叠加），保证键盘弹出时搜索框可见、列表可滚动、底部按钮可达（对应 `data-model.md` §2.1 分支与空态规则、§2.2 清空/重置转换、§4 测试标识；契约 §3.4~§3.6）。

**Checkpoint**: US2 可独立验证——JVM 测试通过；模拟器搜索/清除/空态/重置/键盘符合 quickstart 3.2、3.3。

---

## Phase 5: User Story 3 - 搜索与对齐调整下的主题、字号与可访问性 (Priority: P2)

**Goal**: 浅/深色与 100%–200% 字号下无重叠遮挡，触控 ≥48dp，语义明确，20–100+ 会话筛选流畅。

### Tests for User Story 3 ⚠️（先写测试并确认失败）

- [X] T012 [P] [US3] 扩展 `app/src/test/kotlin/com/specktest/chat/ui/chat/history/HistorySearchTest.kt`：新增 100+ 会话筛选规模测试（结果正确、顺序保持、无匹配分组跳过）、查询无关输入不被修改与重复调用确定性断言（对应契约 §2 纯逻辑契约、`data-model.md` §2 `搜索查询.filter`、`搜索查询.sections`）。

### Implementation for User Story 3

- [X] T013 [US3] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/HistoryDrawer.kt`：完成字号与无障碍适配——搜索框/底部按钮使用 `heightIn(min)` 避免 200% 字号截断、列表可滚动；所有可点击控件（关闭、搜索框、清除、空结果清空、会话项、新建）触控区域 ≥48dp；为搜索框、清除、空结果清空入口补充明确语义/描述（搜索框标签“搜索会话”并报告当前内容），装饰性图标不重复朗读；若 T008 对比度断言要求，改用满足对比度的既有 token（如 `onBrandContainer`）而不新增硬编码颜色（对应 `data-model.md` §4 界面元素 `搜索输入框`、`搜索清除按钮`、`搜索空结果`、`空结果清空入口`、`关闭按钮`、`新建会话按钮`；契约 §1.5、§3.7）。
- [X] T014 [US3] 优化 `app/src/main/kotlin/com/specktest/chat/ui/chat/HistoryDrawer.kt`：筛选/分组结果使用 `remember(conversations, query, now, zone)` 缓存避免每次重组重复计算；`LazyColumn` 保持稳定 key（分组/`history_item_{id}`）与仅渲染可见项；确认主题/字号/条件重组时不丢失搜索查询与滚动位置（对应 `data-model.md` §1 既有模型不变、§2 `搜索查询.filter`/`搜索查询.sections`；契约 §2、§3.5、§3.6）。

**Checkpoint**: US3 可独立验证——JVM 对比度与规模测试通过；模拟器 quickstart 3.4 通过。

---

## Phase 6: Polish & Cross-Cutting Concerns

- [X] T015 [P] 运行完整验证：`./gradlew :app:testDebugUnitTest`、`./gradlew :app:assembleDebug`、`./gradlew :app:compileDebugAndroidTestKotlin`，确认 0 失败、无新增警告/错误并修复回归（涉及 `app/src/test/kotlin/com/specktest/chat/` 与相关主源码）。
- [X] T016 [P] 清理与文档同步：移除被替换的旧抽屉布局/未用导入（`app/src/main/kotlin/com/specktest/chat/ui/chat/HistoryDrawer.kt`、`ChatScreen.kt`），确认无搜索关键词/会话内容写入日志；更新 `README.md` 历史会话功能描述（补充搜索会话）；如实现与设计有差异同步更新 `specs/010-history-drawer-search-ui/` 文档（宪法 I、III、IV）。
- [ ] T017 按 `specs/010-history-drawer-search-ui/quickstart.md` §3.1–3.5 在模拟器完成人工验收：抽屉整屏对齐/安全区、遮罩覆盖顶栏且不可点击、搜索/清除/空结果/关闭重置、键盘弹出、浅/深主题、100%/150%/200% 字号、TalkBack、20+ 与 100 会话性能、既有功能与 edge-to-edge 回归；记录偏离项并修复。

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: 无依赖，可立即开始。
- **Foundational (Phase 2)**: 依赖 Setup 完成；T002 图标为 US2 搜索框前置。
- **US1 (Phase 3)**: 依赖 Setup；T003/T004/T005 可并行（不同文件），T006 依赖 T005（布局覆盖层就绪后重写抽屉），并与 T004 的 insets 约定一致。
- **US2 (Phase 4)**: 依赖 US1 的 `HistoryDrawer` 骨架（T006）与 T002 图标；测试 T007/T008 先于实现 T009–T011，且先观察失败；T010/T011 同文件 `HistoryDrawer.kt` 串行。
- **US3 (Phase 5)**: 依赖 US2 实现（T010/T011）；T012 测试先写；T013/T014 同文件 `HistoryDrawer.kt` 串行。
- **Polish (Phase 6)**: 依赖全部用户故事；T015/T016 可并行，T017 最后执行。

### User Story Dependencies

- **US1 (P1)**: 无其他故事依赖，是布局对齐的最小可交付 MVP。
- **US2 (P1)**: 依赖 US1 的抽屉骨架与 T002 搜索图标，可独立验收搜索行为。
- **US3 (P2)**: 依赖 US1/US2 实现，覆盖主题字号无障碍与性能验收。

### Within Each User Story

- 测试任务先写并确认失败（T007/T008 先于 T009–T011；T012 先于 T013/T014 相关断言）。
- 同一文件任务串行：`HistoryDrawer.kt`（T006 → T010 → T011 → T013 → T014）、`HistorySearchTest.kt`（T007 → T012）、`ThemeTokensTest.kt`（T008）。
- 不同文件任务可并行：T003/T004/T005。
- 每完成一个故事检查点，可按 `quickstart.md` 对应场景独立验证。

### Parallel Opportunities

- Phase 2: T002 独立。
- Phase 3: T003、T004、T005 可并行（不同文件）。
- Phase 4: T007、T008 测试可并行；T009（`HistorySearch.kt`）与 T010/T011 有依赖（T010 需编译调用 T009），T009 可与 T008 并行。
- Phase 5: T012 测试独立编写，T013/T014 串行。
- Phase 6: T015、T016 可并行，T017 最后。

---

## Parallel Example: User Story 1

```bash
Task: "T003 修改 MainActivity.kt 启用 edge-to-edge"
Task: "T004 修改 ChatTopBar.kt 状态栏背景与安全区"
Task: "T005 修改 ChatScreen.kt 根 Box 与历史抽屉顶层覆盖"
# 完成后：
Task: "T006 重写 HistoryDrawer.kt 整屏对齐/insets/视觉度量"
```

## Parallel Example: User Story 2

```bash
Task: "T007 新建 HistorySearchTest.kt"
Task: "T008 更新 ThemeTokensTest.kt 搜索对比度断言"
# 观察失败后：
Task: "T009 新建 HistorySearch.kt"
# 随后串行：
Task: "T010 修改 HistoryDrawer.kt 搜索框/清除/筛选"
Task: "T011 修改 HistoryDrawer.kt 空态/键盘"
```

## Parallel Example: User Story 3

```bash
Task: "T012 扩展 HistorySearchTest.kt 规模与确定性断言"
Task: "T013 修改 HistoryDrawer.kt 字号/触控/语义适配"
Task: "T014 修改 HistoryDrawer.kt 筛选缓存与性能"
```

---

## Implementation Strategy

### MVP First (User Story 1 Only)

1. 完成 Phase 1 Setup 与 Phase 2 Foundational；
2. 完成 Phase 3 US1（T003–T006）；
3. **STOP and VALIDATE**：模拟器按 quickstart 3.1 验证整屏对齐、遮罩覆盖顶栏与既有交互正常；
4. 此时已解决用户反馈的“高度不对、没有跟顶部对齐”问题，可作为独立交付。

### Incremental Delivery

1. Setup + Foundational → 基础就绪；
2. US1 → 整屏对齐、安全区与设计稿视觉 → 验证；
3. US2 → 搜索框、筛选、清除、空态、重置与键盘 → 验证；
4. US3 → 字号/触控/语义/性能适配与测试 → 验证；
5. Polish → 全量测试构建、清理文档与模拟器人工验收。

### Notes

- `[P]` 任务为不同文件且无未完成依赖；同一文件任务必须串行。
- 测试先于实现并观察失败；保持"红-绿-重构"。
- 不修改 ViewModel/`ChatUiState`/`ChatIntent`/数据库/依赖；不记录搜索关键词或会话内容到日志。
- 所有颜色来自既有 `ChatVisualTokens`；无硬编码颜色字面量。
- 每个检查点可独立验证对应故事；提交时同步包含 `spec.md`/`plan.md`/`tasks.md` 与代码（宪法附加约束）。
