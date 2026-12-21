# Contract: 历史会话抽屉对齐与搜索完善

**Feature**: `specs/010-history-drawer-search-ui/spec.md` | **Date**: 2026-12-21

## 1. 布局与对齐契约

1. **顶层覆盖**：`HistoryDrawer` 必须作为页面顶层覆盖层（位于 `Scaffold` 之外/之上）组合，覆盖当前窗口全部区域；遮罩 `history_scrim` 铺满全窗口并拦截全部点击（包括顶栏历史/新建按钮、消息列表、输入栏）。
2. **面板几何**：`history_panel` 左侧贴屏幕边缘，宽 = 窗口宽 × 0.82，高 = 窗口全高；右上/右下角 `tokens.drawerShape`（28dp 圆角）；面板背景（`tokens.surface`）延伸到屏幕顶部与底部边缘。
3. **安全区**：
   - 顶部内容（标题、关闭按钮、搜索框、列表）起始位置必须位于状态栏/刘海/挖孔安全区下方；面板背景仍延伸到屏幕顶部。
   - 底部 footer（分隔线 + 新建会话按钮）位于系统导航栏/手势条安全区上方；面板背景延伸到屏幕底部。
   - 软键盘（IME）弹出时，抽屉内容区收缩到键盘上方，列表可滚动、底部“新建会话”仍可达；不得出现导航栏与 IME 双重留白导致内容异常压缩。
4. **固定结构**：`[头部: 标题 + 关闭按钮] → [搜索框] → [可滚动列表 weight(1f)] → [分隔线 + 新建会话按钮]`；头尾不随列表滚动。
5. **视觉度量**（对照 `/tmp/rechat-ui-mockup.html`，允许为动态字号/触控目标做不小于 48dp 的安全调整）：
   - 头部：水平内边距约 16dp、上约 14dp、下约 10dp；标题约 18sp 粗体；关闭按钮视觉直径 32dp、圆形描边、触控 ≥48dp。
   - 搜索框：左右外边距约 14dp，底部间距约 8dp；视觉高度 38dp（`heightIn(min)` 可随字号增长）、圆角 19dp、背景 `tokens.brandContainer`；左侧搜索图标约 15dp；占位文字“搜索会话”约 13sp；录入文字与图标颜色对背景对比度 ≥4.5:1（优先复用 `statusContent` 且经 `ThemeTokensTest` 验证达标，否则使用 `onBrandContainer` 等已有 token）。
   - 列表：分组标题约 11sp、字距加宽、次要色，水平约 18dp、上 10dp 下 4dp；会话项保持既有布局（外边距 10dp、内边距 10/12dp、圆角 14dp、标题 14sp 半粗、摘要 12.5sp、时间右上）。
   - 底部：上分隔线；内边距约 12/14/18dp（底部叠加导航安全区）；按钮视觉高度 42dp、圆角 21dp、通栏渐变，触控 ≥48dp。
6. **Edge-to-edge 兼容**：`MainActivity` 启用 edge-to-edge；`ChatTopBar` 背景铺到状态栏后且内容用状态栏安全区 insets 避让；既有对话页/欢迎页/输入栏/上下文胶囊在 edge-to-edge 下内容不被系统栏遮挡、视觉与既有截图一致。
7. **交互**：打开抽屉期间原页面不可点击；关闭按钮、遮罩点击、系统返回键、选择会话/新建会话按既有规则关闭并恢复页面交互。生成中切换/新建仍遵守停止并保留已生成内容的规则。

## 2. 搜索纯逻辑契约（JVM 可测）

`HistorySearch`（`ui/chat/history/HistorySearch.kt`）：

| 函数 | 约定 |
|---|---|
| `normalizeQuery(raw: String): String` | 返回 `raw.trim()`；仅去除首尾空白，不改动中间内容 |
| `matches(conversation, rawQuery)` | 规范化查询为空 → `true`；否则 `title.contains(query, ignoreCase = true) \|\| preview.contains(query, ignoreCase = true)` |
| `filter(items, rawQuery)` | 保持输入顺序返回匹配项；空查询返回全部（可返回等价列表） |
| `sections(items, rawQuery, now, zone)` | `HistoryFormatter.sections(filter(items, rawQuery), now, zone)`；不包含空分组 |

必须满足：
- 输入不被修改（无副作用）。
- 查询仅空格 → 等同于空查询。
- 英文大小写混合不影响匹配；中文/英文/数字/符号按原字符匹配。
- 匹配摘要时使用 `HistoryConversationUiModel.preview`（已清理的可读文本）。
- 分组顺序（今天/昨天/更早）、组内顺序、当前会话信息与未搜索时一致。

## 3. 界面搜索契约

1. **搜索框**：位于头部下方；`history_search_input` 单行输入，空内容显示占位“搜索会话”，左侧 `ChatIcons.Search` 图标；输入变化立即更新 `query` 并重新筛选。
2. **清除按钮**：`history_search_clear` 仅在查询原文非空时显示（或空查询时隐藏）；点击后查询置空，列表恢复全部，输入框显示占位。
3. **列表**：由 `HistorySearch.sections(conversations, query, now, zone)` 驱动；无结果分组不渲染分组标题；当前会话匹配时保持浅蓝底与 `history_current_badge`。
4. **空态优先级**：`conversations.isEmpty()` → `history_empty_state`；否则规范化查询非空且结果为空 → `history_search_empty`（“未找到相关会话” + `history_search_clear_empty` 清空入口）；否则列表。
5. **重置**：抽屉关闭/离开组合后查询清空；再次打开为完整列表。主题/字号/重组/列表更新不丢失当前查询。
6. **键盘**：搜索框聚焦弹出键盘时，列表可滚动，底部“新建会话”在键盘上方可达且不遮挡搜索框。
7. **语义与触控**：搜索框语义标签“搜索会话”；清除按钮“清除搜索”；关闭按钮“关闭”；空结果清空入口有可读标签；所有可点击控件触控区域 ≥48dp；200% 字号无重叠遮挡。
8. **既有标识保留**：`history_panel`、`history_scrim`、`history_panel_close`、`history_item_{id}`、`history_current_badge`、`history_list`、`history_empty_state`、`history_new_conversation`；新增 `history_search_input`、`history_search_clear`、`history_search_empty`、`history_search_clear_empty`。

## 4. 状态与兼容契约

- `ChatUiState`、`ChatIntent`、`ChatViewModel`、仓库接口与数据库 schema 不变；搜索查询仅为 `HistoryDrawer` 内部界面状态，不新增 MVI 状态/意图。
- `HistoryDrawer` 对外函数参数保持既有调用兼容（`conversations`、`currentConversationId`、`tokens`、`onSelectConversation`、`onClose`、`modifier`、`onNewConversation` 默认参数）。
- 不新增依赖；不新增硬编码颜色（`ThemeTokensTest` 通过，补充搜索前景/背景对比度断言）。
- 既有日志与隐私约束不变：不记录搜索关键词或会话标题/摘要到日志。

## 5. 测试映射

| 需求 | 自动化（JVM） | 人工验收（模拟器） |
|---|---|---|
| FR-006~FR-013、FR-018 | `HistorySearchTest`、`HistoryFormatterTest` 回归 | quickstart 3.2、3.3 |
| FR-001~FR-005、FR-014 | —（布局/手势/键盘） | quickstart 3.1、3.2 |
| FR-015、FR-016、FR-017 | `ThemeTokensTest`（白名单 + 对比度）、既有主题测试 | quickstart 3.4 |
| FR-019、FR-020 | 全量 JVM 回归 + `ChatHistoryDrawerTest` 编译检查 | quickstart 3.5 |
