# Data Model: 聊天界面视觉升级

**Feature**: `specs/007-chat-ui-redesign/spec.md` | **Date**: 2026-12-20

本特性**不新增持久化表、不修改 Room schema（保持版本 2）、不修改消息与会话的存储格式**。数据模型仅描述：视觉 token、会话摘要派生数据（只读）、历史分组/时间格式化结果与输入栏三态逻辑。

## 1. 视觉 Token（`ui/theme/ChatVisualTokens.kt` 扩展）

`ChatVisualTokens` 在既有颜色/几何字段基础上调整与新增（旧字段保留语义，值按新设计调整）。

### 1.1 颜色字段

| 字段 | 角色 | 说明 |
|---|---|---|
| `pageBackground` | 页面背景 | 浅 `#F6F8FC` / 深 `#0E1118`（色值见 `research.md` R-1） |
| `topBarContainer` / `topBarContent` | 顶栏背景/文字 | 与页面背景一致，文字用主文字色 |
| `topBarDivider`（新增） | 顶栏底部分隔 | 描边色 |
| `surface`（新增） | 卡片/输入栏/抽屉表面 | 浅白 / 深灰蓝 |
| `outline`（新增） | 通用描边 | 浅 `#E6EAF2` / 深 `#272F3E` |
| `userBubbleStart` / `userBubbleEnd` / `userBubbleContent`（替换 `userBubbleContainer`） | 用户气泡渐变两端与文字 | 渐变两端与白字对比度均 ≥ 4.5:1 |
| `aiBubbleContainer` / `aiBubbleContent` | AI 卡片背景/文字 | 浅用 `surface`，深用深灰蓝 |
| `aiCardBorder`（新增） | AI 卡片描边 | = `outline` |
| `brand` / `brandContainer`（新增） | 品牌蓝 / 浅蓝底 | 用于发送键、徽章、当前会话、胶囊按钮 |
| `onBrandContainer`（新增） | 浅蓝底上的品牌文字 | 浅色 `#2F6BFF` 加深以满足 ≥ 4.5:1（深色用标题蓝） |
| `statusContent` / `errorContent` / `errorActionContent` / `emptyStateContent` | 状态/错误/空态文字 | 辅助文字色 / 错误色 |
| `stop`（新增） | 停止键警示色 | 浅 `#E5484D` / 深 `#FF6B6F` |
| `inputContainer` / `inputContent` / `inputPlaceholder` / `inputOutline` | 输入栏 | 容器改为悬浮 `surface`；描边 `outline` |
| `loadingIndicator` | 加载指示 | `brand` |
| `markdownHeadingColor` / `markdownLinkColor` | 标题/链接蓝 | 沿用 006（色板值） |
| `markdownInlineCodeBackground` | 行内代码底 | 浅 `#EBF0F8` / 深 `#252D3D` |
| `codeCardBackground` / `codeCardText` / `codeCardLabel`（替换 `markdownCodeBlockBackground`） | 代码卡背景/文字/语言标签 | 两种主题均为深色卡 |
| `quoteBackground`（新增）与 `markdownQuoteBarColor` | 引用底 / 竖条 | 竖条为品牌蓝 |
| `markdownDividerColor` / `markdownListMarkerColor` | 分隔线 / 列表标记 | 分隔线 `outline`；圆点/徽章用品牌蓝 |
| `drawerScrim`（新增） | 抽屉遮罩 | 浅 38% 暗 / 深 55% 黑 |

### 1.2 几何与排版字段

| 字段 | 值 | 说明 |
|---|---|---|
| `userBubbleShape` | 圆角 20/20/6/20dp | 右下角小圆角形成方向感 |
| `aiCardShape` | 圆角 6/20/20/20dp | 左上角小圆角 |
| `composerShape` | 26dp 圆角 | 悬浮输入栏 |
| `capsuleShape` | 22dp 圆角 | 上下文胶囊 |
| `drawerShape` | 右侧 28dp 圆角 | 历史抽屉 |
| `messageVerticalSpacing` | 14dp（原 8dp） | FR-007：不小于 12dp |
| `messageLineHeightMultiplier` | 1.55f | FR-007：行高 ≥ 字号 × 1.5 |
| `bubbleMaxWidthFraction` | 用户 0.78f；AI 卡片行 0.92f | 沿用“≤ 80% / 90%”规则（`aiRowMaxWidthFraction` 新增） |
| `avatarSize` | 28dp | AI 头像 |
| `minTouchTarget` | 48dp（沿用） | 圆形按钮视觉 38–44dp，点击区域扩展至 ≥ 48dp |

### 1.3 色板（`BrandPalette.kt`）

`BrandPalette.light`/`BrandPalette.dark`：各含上表全部颜色字面量（唯一写字面量的位置之一，另一为 `MarkdownPalette.kt`，后者对标题/链接蓝委托至 `BrandPalette`）；`buildChatVisualTokens(colorScheme, isDark)` 按 `isDark` 选色并保持与 Material `colorScheme` 兼容（Material 控件颜色仍可来自 `colorScheme`，但自绘组件一律读 token）。

## 2. 会话摘要（只读派生）

| 实体 | 字段 | 说明 |
|---|---|---|
| `ConversationWithPreview`（Room 查询结果，非表） | `conversation: ConversationEntity`（`@Embedded`）、`lastPreview: String?`（`@ColumnInfo(name = "last_preview")`） | 由子查询得出：该会话最近一条 `content != ''` 的消息前 200 字符；无则 `null` |
| `Conversation`（领域） | 新增 `lastMessagePreview: String? = null` | 默认值保持既有构造兼容 |
| `HistoryConversationUiModel` | 新增 `preview: String` | `HistoryFormatter.previewText(lastMessagePreview)` 的结果；无消息为“暂无消息” |

校验规则：
- `lastPreview` 仅供展示，不参与任何业务逻辑、不写回数据库、不记录日志。
- 摘要随消息或会话更新自动刷新（Room 查询涉及 `conversations` 与 `messages` 两表）。

## 3. 历史分组与时间标签（`HistoryFormatter`）

```kotlin
enum class HistoryGroup { TODAY, YESTERDAY, EARLIER }  // 标题：今天 / 昨天 / 更早

data class HistorySection(val group: HistoryGroup, val items: List<HistoryConversationUiModel>)

object HistoryFormatter {
    fun group(updatedAt: Long, now: Long, zone: ZoneId): HistoryGroup
    fun sections(items: List<HistoryConversationUiModel>, now: Long, zone: ZoneId): List<HistorySection>
    fun timeLabel(updatedAt: Long, now: Long, zone: ZoneId): String
    fun previewText(raw: String?): String
}
```

| 输入条件 | 分组 | 时间标签 |
|---|---|---|
| 本地日期 == 今日 | `TODAY` | `now - updatedAt < 60s` → “刚刚”；否则 `HH:mm` |
| 本地日期 == 昨日 | `YESTERDAY` | “昨天” |
| 其余、同年 | `EARLIER` | `M月d日` |
| 其余、跨年 | `EARLIER` | `yyyy年M月d日` |
| 未来时间（时钟偏差） | `TODAY` | `HH:mm` |

`sections` 保持传入顺序（已按更新时间倒序），组按 `TODAY`→`YESTERDAY`→`EARLIER` 排列，空组不输出；`previewText` 规则：去除标题/强调/删除线/行内代码/引用/列表/围栏/图片与链接语法标记（保留可见文字），折叠连续空白与换行为单个空格，超过 40 个字符截断并追加 “…”，`null`/空白返回 “暂无消息”。

## 4. 输入栏三态（`composerAction`）

```kotlin
enum class ComposerAction { SEND_DISABLED, SEND, STOP }

fun composerAction(state: ChatUiState): ComposerAction = when {
    state.isGenerating || state.isCompacting -> ComposerAction.STOP
    state.canSend -> ComposerAction.SEND
    else -> ComposerAction.SEND_DISABLED
}
```

状态转换：`SEND_DISABLED --输入有效文字--> SEND --发送--> STOP --完成/停止/失败--> SEND_DISABLED`（输入清空）；STOP 期间输入框仍可编辑，输入内容在停止后保持。按钮三态的位置/尺寸一致；功能映射：`SEND` → `ChatIntent.Send`，`STOP` → `ChatIntent.StopGeneration`，`SEND_DISABLED` 无动作。

## 5. 上下文胶囊展示逻辑

| 函数 | 规则 |
|---|---|
| `contextProgress(usagePercent: Int): Float` | `usagePercent.coerceIn(0, 100) / 100f` |
| `isContextNearLimit(usagePercent: Int): Boolean` | `usagePercent >= 80`（与自动压缩触发阈值一致） |
| 文案 | `NORMAL`：“上下文 N%”；`COMPACTING`：“正在整理上下文…”；`COMPACTED`：“上下文已压缩 · N%”（来自 `ChatUiState.context.status` 与 `usagePercent`） |
| 入口可用性 | 沿用 005：`canCompact && !isGenerating && !isCompacting` |

## 6. 欢迎页与建议问题

`SuggestedPrompts.defaults: List<String>`（固定 4 条，非空、互不重复、每条 ≤ 30 字）；显示条件 `state.isLoaded && state.messages.isEmpty()`；点击 → `ChatIntent.InputChanged(prompt)`（替换输入）+ 请求输入框焦点；不触发发送。

## 7. 兼容与持久化保证

- Room schema 版本保持 2，无迁移；`Conversation` 新字段为领域层可空默认值，不入库。
- 消息原文、顺序、状态、上下文摘要表（005）、DataStore 均不改动。
- 既有 `ChatUiState`/`ChatIntent` 字段与语义保持；仅 `HistoryConversationUiModel` 增加 `preview` 字段。
