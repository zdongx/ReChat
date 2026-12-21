# Research: 历史会话抽屉对齐与搜索完善

**Feature**: `specs/010-history-drawer-search-ui/spec.md` | **Date**: 2026-12-21

## R-1 抽屉整屏对齐与系统栏适配

**现状**：`ChatScreen` 把 `HistoryDrawer` 放在 `Scaffold` 内容区内（`Box(Modifier.padding(padding))`），因此抽屉从顶栏下方才开始、底部也被输入栏区域限制；`MainActivity` 未启用 edge-to-edge，绘制区域本身不包含状态栏；`ChatTopBar` 依赖 Scaffold 默认 insets，未自行处理状态栏。结果是抽屉背景顶部存在断层、高度不足，与设计稿 `inset: 0 auto 0 0` 不一致。

**决策**：
- `MainActivity` 调用 `enableEdgeToEdge()`，让整个 Activity 窗口可绘制到状态栏与导航栏区域。
- `ChatScreen` 根布局改为 `Box(fillMaxSize)`：内部放原有 `Scaffold`，`HistoryDrawer` 作为其后同级的顶层覆盖层（仅在 `state.isHistoryOpen` 为真时组合），不再受 Scaffold `innerPadding` 影响 → 遮罩和抽屉面板覆盖整个窗口（包含顶栏和系统栏区域）。
- `ChatTopBar` 自行应用状态栏安全区：背景色先铺满顶部（延伸到状态栏后），内容行再 `statusBarsPadding()`，保证启用 edge-to-edge 后顶栏内容不被状态栏遮挡且视觉不变。
- `HistoryDrawer` 面板背景（`Surface`）铺满屏幕高度；内容 `Column` 按 WindowInsets 处理安全区：
  - 顶部内容（标题/关闭/搜索）避开状态栏/刘海（`WindowInsets.safeDrawing` / `statusBarsPadding`）；
  - 底部 footer 避开系统导航栏/手势条（`navigationBarsPadding`）；
  - 键盘弹出时通过 `imePadding` 收缩内容区，让列表可滚动、底部“新建会话”按钮可达（注意 insets 消费避免 nav bar 与 IME 双重叠加）。
- 遮罩铺满整个窗口并拦截点击（`clickable` 无涟漪），原顶栏/消息/输入栏在遮罩下不可点击。

**理由**：完全还原设计稿的整屏抽屉，同时修复 edge-to-edge 下既有界面的状态栏/导航栏适配；不改变顶栏/消息/输入栏的视觉，只补充正确的 insets。

**备选方案**：仅把抽屉移出 Scaffold 内容区但不启用 edge-to-edge：抽屉顶部只能到状态栏下方，仍与设计稿“背景铺到屏幕顶部”不一致；改用 `Dialog`/`ModalDrawerSheet`：会改变返回键/布局层级与现有抽屉交互，收益不明确。

## R-2 设计稿视觉度量对照

从 `/tmp/rechat-ui-mockup.html` 提取抽屉关键度量与现有 token 对照：

| 设计稿元素 | 设计值 | 现有实现/token |
|---|---|---|
| 抽屉位置/尺寸 | 左侧贴边、整高、宽 82% | 宽度分率 `0.82f`；高度改为整屏覆盖 |
| 圆角 | 右上/右下 28dp，左侧 0 | `tokens.drawerShape` 已是 0/28/28/0 |
| 顶部状态区留白 | `padding-top: 30px`（状态栏高度） | 改为真实系统状态栏安全区 insets + header 内边距 |
| 头部 | `padding: 14px 16px 10px`；标题 18sp 粗体；关闭按钮 32dp 视觉、圆形描边 | 现有 header 调整为等效 dp：标题 `titleLarge` 粗体，关闭视觉 32dp（点击区 ≥48dp） |
| 搜索框 | 左右边距 14dp，高 38dp，圆角 19dp，背景 `--p-chip`，搜索图标 15dp，占位“搜索会话”，文字 13sp 次要色 | `tokens.brandContainer` 即 `--p-chip`（浅 `#EDF2FF` / 深 `#1B2542`）；新增 `ChatIcons.Search` 手绘图标；前景用满足对比度的既有 token |
| 分组标题 | 水平内边距 18dp，上 10dp 下 4dp，11sp 字距加宽、次要色、全大写视觉 | 现有分组标题接近，微调间距/字距 |
| 会话项 | 左右外边距 10dp，内边距 10/12dp，圆角 14dp，右侧时间 11sp，摘要 12.5sp；当前项浅蓝底 + 左侧 4dp 蓝条 | 现有实现一致，保留 |
| 底部 | 分隔线 + `padding: 12px 14px 18px`，胶囊按钮视觉高 42dp、圆角 21dp，宽度撑满 | 现有 footer 高度 48dp，按设计稿调整视觉 42dp 并保留 ≥48dp 触控区，底部叠加导航栏安全区 |
| 遮罩 | 覆盖整屏，`--p-scrim` | `tokens.drawerScrim` 已对应 |

颜色沿用现有 `ChatVisualTokens`/`BrandPalette`，不新增颜色字面量；搜索框前景色在 `ThemeTokensTest` 中补充对比度断言（`statusContent` 或 `onBrandContainer` 对 `brandContainer` 达到 4.5:1，必要时选用 `onBrandContainer` 作为图标/输入文字色）。

## R-3 搜索匹配与筛选纯逻辑

**决策**：新增纯 Kotlin `HistorySearch`（`ui/chat/history/HistorySearch.kt`）：
- `normalizeQuery(raw: String): String`：去除首尾空白（含全角/半角空白经 `trim()` 处理），保留中间字符。
- `matches(conversation: HistoryConversationUiModel, rawQuery: String): Boolean`：规范化查询为空返回 `true`；否则 `title` 或 `preview` 使用 `contains(query, ignoreCase = true)` 匹配。`preview` 已是 `HistoryFormatter.previewText` 清理后的可读文本（含占位“暂无消息”），与界面展示一致。
- `filter(items, rawQuery): List<HistoryConversationUiModel>`：保持输入顺序（ViewModel/历史列表已按更新时间倒序）。
- `sections(items, rawQuery, now, zone): List<HistorySection>`：对筛选结果调用 `HistoryFormatter.sections`，自动跳过无匹配分组。

复杂度 O(n × m)，100 条会话内单次筛选远小于 1ms；无需防抖、无需异步或缓存。

**理由**：规则与规格一致、纯函数易测；分组/排序/分组标题逻辑完全复用 `HistoryFormatter`，避免重复与偏差。

**备选方案**：放入 ViewModel 状态与 Intent：查询只在抽屉打开期间存在，属于临时界面状态；放入 ViewModel 会扩大 MVI 状态/Intent 面并影响所有现有 ViewModel 测试。全文搜索全部消息：需要额外 DAO/索引，超出本次范围且规格限定为标题与摘要。

## R-4 搜索界面状态、清空与键盘处理

**决策**：
- 搜索查询作为 `HistoryDrawer` 内部的 `remember { mutableStateOf("") }` 临时状态：抽屉由 `if (state.isHistoryOpen) HistoryDrawer(...)` 条件组合，关闭即离开组合，重新打开自动重置为空（FR-012）；主题/字体/重组不丢失。
- 输入框使用 `BasicTextField`（单行、`ImeAction.Search`），外层胶囊 `Row` 背景 `tokens.brandContainer`、圆角 19dp、视觉高度 38dp、外层触控高度 ≥48dp；左侧 `ChatIcons.Search` 图标，空内容显示占位“搜索会话”，右侧在有内容时显示清除按钮（使用现有 `ChatIcons.Close`，`contentDescription = "清除搜索"`，点击清空并保持/请求输入焦点）。
- 列表数据源由 `HistorySearch.sections(conversations, query, now, zone)` 计算；`now` 继续 `remember(conversations)`，筛选不重置时间标签。
- 空态分支优先级：`conversations.isEmpty()` → 既有 `history_empty_state`（无论查询）；否则查询非空且筛选结果为空 → `history_search_empty`（“未找到相关会话” + “清除搜索”按钮，`testTag` `history_search_clear_empty`）；否则显示分组列表。
- 键盘：抽屉 Column 应用 IME insets，列表 `weight(1f)` 可滚动，底部“新建会话”在键盘上方仍可达；搜索框保持可见；不改变抽屉外聊天页输入框焦点行为。
- 搜索框、清除按钮、关闭按钮、空结果清空按钮、会话项与新建按钮保持/补充语义描述；输入框语义包含占位提示，清空按钮有明确标签。

**理由**：查询生命周期与抽屉一致，不污染业务状态；UI 逻辑简单、可测部分集中在 `HistorySearch`；键盘/空态按规格明确处理。

## R-5 主题、动态字号与性能

**决策**：
- 所有新元素使用既有 `ChatVisualTokens` 颜色（`brandContainer`、`statusContent`/`onBrandContainer`、`outline`、`surface`、`emptyStateContent`、`brand` 等），无硬编码颜色；`ThemeTokensTest` 补充搜索前景对 `brandContainer` 的对比度断言。
- 文字使用 `MaterialTheme.typography`；搜索输入框高度可随字号增长（`heightIn(min = 38.dp)` 而非固定高度），底部按钮视觉 42dp 用 `heightIn(min = 42.dp)` 并按触控目标扩展；200% 字号下头部/搜索/列表项自然增高并可滚动。
- 搜索过滤在组合内 `remember(conversations, query, now, zone)` 计算，100 条内即时；列表继续使用 `LazyColumn` 与稳定 key（`history_item_{id}`），只重绘变化项。
- 无障碍：搜索输入框 `semantics` 提供标签/占位；关闭在现有 `contentDescription = "关闭"` 基础上保持；清除/空结果清空/新建按钮均有可读标签；图标装饰性节点不重复朗读。

## R-6 测试与验证策略

**决策**（遵循项目约定：仅 JVM 单元测试，不新增/运行仪器化测试；界面与对齐由模拟器人工验收）：
- 新增 `HistorySearchTest`：空/空白查询返回全部、标题匹配、摘要匹配、英文大小写忽略、首尾空白忽略、中间空格按整体匹配、无匹配返回空、分组保留/空分组跳过、当前会话与顺序保持、占位摘要匹配行为。
- `ThemeTokensTest`：补充搜索前景/背景对比度断言（若需要）；保持无硬编码颜色检查通过。
- 既有全部 JVM 测试回归（`HistoryFormatterTest`、`ChatViewModelTest`、`ChatHistoryViewModelTest`、`HistoryFormatter` 等）；`ChatHistoryDrawerTest` 等仪器化源码仅做编译检查，不运行。
- 模拟器人工验收（`quickstart.md`）：状态栏/导航栏对齐、遮罩覆盖顶栏且不可点击、搜索输入/清除/空结果/关闭重置、键盘弹出、浅/深主题、100%/150%/200% 字号、20+ 会话滚动。

## R-7 依赖与兼容性

**决策**：零新增依赖（`enableEdgeToEdge` 已由现有 activity-compose/activity 1.9.3 提供；insets API 属于现有 Compose foundation）；不修改 Room schema、仓库接口、`ChatUiState`/`ChatIntent` 字段与 ViewModel 逻辑；`HistoryDrawer` 对外参数保持兼容（新增搜索为内部状态）；既有 `testTag` 保留，新增 `history_search_input`、`history_search_clear`、`history_search_empty`、`history_search_clear_empty`。更新 007 文档中与本次冲突的抽屉范围说明（通过 010 规格显式取代并在 README 可保持不变）。
