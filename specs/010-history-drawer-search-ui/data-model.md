# Data Model: 历史会话抽屉对齐与搜索完善

**Feature**: `specs/010-history-drawer-search-ui/spec.md` | **Date**: 2026-12-21

本特性**不新增持久化表、不修改 Room schema（保持版本 2）、不修改会话/消息存储与仓库接口**；`ChatUiState` 与 `ChatIntent` 字段不变。新增数据均为运行期展示与筛选状态。

## 1. 既有模型（不变）

- `HistoryConversationUiModel`：`id: Long`、`title: String`、`updatedAt: Long`、`preview: String`（可读摘要，由 `HistoryFormatter.previewText` 清理生成，空摘要为“暂无消息”）。字段与来源不变。
- `HistoryFormatter`：`group`、`sections(items, now, zone)`、`timeLabel`、`previewText` 行为不变。
- 会话列表排序（最近更新时间倒序）由 ViewModel/仓库提供，本特性不改变。

## 2. 搜索查询与筛选（运行期，纯逻辑）

| 模型/字段 | 类型 | 约束 | 说明 |
|---|---|---|---|
| `searchQuery` | `String`（界面临时状态） | 默认为空；抽屉关闭/离开组合时自动重置 | 用户输入原文；展示过滤时先 `normalizeQuery` 去除首尾空白 |
| `normalizeQuery(raw)` | `(String) -> String` | 仅去除首尾空白，保留中间空格与大小写 | 用于判定查询是否为空及匹配 |
| `matches(conversation, rawQuery)` | `(HistoryConversationUiModel, String) -> Boolean` | 查询为空 → `true`；否则标题或 `preview` 忽略大小写包含查询即 `true` | 不修改输入对象；不解析 Markdown（`preview` 已清理） |
| `filter(items, rawQuery)` | `(List<HistoryConversationUiModel>, String) -> List<HistoryConversationUiModel>` | 保持输入顺序；空查询返回全部 | 无副作用、可重复调用 |
| `sections(items, rawQuery, now, zone)` | `(...) -> List<HistorySection>` | 对 `filter` 结果调用 `HistoryFormatter.sections`；仅返回非空分组 | 分组归属/组内排序与未搜索时一致 |

### 2.1 分支与空态规则

| 条件 | 列表区域展示 |
|---|---|
| `conversations.isEmpty()`（无论查询） | 既有 `history_empty_state`（“还没有历史会话”） |
| 规范化查询为空且会话非空 | 全部分组列表（既有行为） |
| 规范化查询非空且 `filter` 结果非空 | 筛选后的分组列表（跳过无结果分组） |
| 规范化查询非空且 `filter` 结果为空且会话非空 | `history_search_empty` 空结果提示（“未找到相关会话”）+ 清空搜索入口；不显示分组标题 |

### 2.2 清空/重置转换

| 事件 | 结果 |
|---|---|
| 用户点击清除按钮 / 空结果清空入口 | `searchQuery = ""`；列表恢复完整 |
| 抽屉关闭（关闭按钮/遮罩/返回键/选择会话/新建会话） | 抽屉离开组合，下次打开 `searchQuery = ""` |
| 主题、字号、重组、滚动 | `searchQuery` 保持 |
| 会话列表更新（新会话/新消息摘要变化） | 保持当前查询，实时重新筛选与分组 |

## 3. 抽屉布局状态（运行期，无持久化）

| 维度 | 取值/规则 | 说明 |
|---|---|---|
| 面板宽度 | 屏幕宽 × `HISTORY_PANEL_WIDTH_FRACTION = 0.82f` | 与既有常量一致 |
| 面板高度 | 整个窗口高度（包含状态栏与导航栏背景区域） | 由顶层覆盖层 `fillMaxHeight` 实现 |
| 形状 | 右上/右下 28dp 圆角，左侧 0 | `tokens.drawerShape` |
| 顶部安全区 | 状态栏/刘海/挖孔高度 | 标题等顶部内容从安全区下开始；面板背景延伸到屏幕顶 |
| 底部安全区 | 系统导航栏/手势条高度；软键盘高度（IME） | footer 与列表避开导航区；键盘弹出时内容区收缩，底部按钮仍可达 |
| 遮罩 | 覆盖整个窗口，`tokens.drawerScrim`，拦截点击 | 覆盖顶栏/消息/输入栏 |
| 固定区域 | 头部（标题+关闭）、搜索框、底部新建按钮固定；分组列表 `weight(1f)` 滚动 | 列表滚动不影响头尾 |

## 4. 界面元素与测试标识

| 元素 | testTag | 语义/说明 |
|---|---|---|
| 抽屉面板 | `history_panel`（既有） | 整屏高度、82% 宽；容器 |
| 遮罩 | `history_scrim`（既有） | 覆盖整屏、点击关闭 |
| 关闭按钮 | `history_panel_close`（既有） | contentDescription “关闭”，视觉 32dp、触控 ≥48dp |
| 搜索输入框 | `history_search_input`（新增） | 单行输入，占位“搜索会话”；语义标签“搜索会话” |
| 搜索清除按钮 | `history_search_clear`（新增） | 仅查询非空时显示；contentDescription “清除搜索” |
| 搜索空结果 | `history_search_empty`（新增） | 无匹配提示与清空入口容器 |
| 空结果清空入口 | `history_search_clear_empty`（新增） | 清空查询 |
| 分组列表 | `history_list`（既有） | 筛选结果列表 |
| 分组标题 | 无独立 tag（既有） | 仅非空分组显示 |
| 会话项 | `history_item_{id}`（既有） | 保留标题/时间/摘要/点击 |
| 当前会话蓝条 | `history_current_badge`（既有） | 匹配的当前会话仍显示 |
| 空历史提示 | `history_empty_state`（既有） | 仅历史本身为空时显示 |
| 新建会话按钮 | `history_new_conversation`（既有） | 固定底部，键盘弹出时仍可达 |

## 5. 关系

```text
ChatUiState.historyConversations（既有完整列表，不变）
             │
             ▼
HistoryDrawer 本地 searchQuery（remember，关闭即释放）
             │
HistorySearch.sections(conversations, query, now, zone)
             ├── 空历史 → history_empty_state
             ├── 无匹配 → history_search_empty
             └── 有结果 → LazyColumn(分组 + history_item_{id})
```
