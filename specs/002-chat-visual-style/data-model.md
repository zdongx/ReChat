# Data Model: 聊天页面视觉样式升级

**Feature**: `specs/002-chat-visual-style/spec.md` | **Date**: 2026-12-19

本特性**不新增、不修改任何持久化实体或数据存储**：

- Room 表（`conversations`、`messages`）、DataStore key（`last_active_conversation_id`）、
  领域模型（`Conversation`、`Message`、`MessageStatus` 既有状态）与流式协议均保持不变；
- 下述“Token 模型”与“视觉状态映射”均为界面层内存中的呈现定义，不落库、不改变状态语义。

## 1. 视觉 Token 模型（`ChatVisualTokens`）

**位置**：`ui/theme/ChatVisualTokens.kt`（`@Immutable data class` + `LocalChatVisualTokens`）
**来源**：由 `SpeckTestTheme` 根据 `MaterialTheme.colorScheme`（浅/深色基线方案）构造。

### 1.1 颜色 Token

| Token（`ChatVisualTokens.<field>`） | 来源角色（浅/深色自动） | 适用元素 | 约束 |
|---|---|---|---|
| `pageBackground` | `colorScheme.background` | 对话页与会话列表页根背景 | 页面级背景 |
| `topBarContainer` | `colorScheme.surface` | 两个页面的顶部栏容器 | 与页面背景形成层级 |
| `topBarContent` | `colorScheme.onSurface` | 顶部栏标题与导航按钮内容 | 对 `topBarContainer` ≥ 4.5:1 |
| `userBubbleContainer` | `colorScheme.primary` | 用户消息气泡背景 | 主色背景，右对齐 |
| `userBubbleContent` | `colorScheme.onPrimary` | 用户消息文本 | 对 `userBubbleContainer` ≥ 4.5:1 |
| `aiBubbleContainer` | `colorScheme.surfaceContainerHigh` | AI 消息气泡背景 | 表面色且与 `pageBackground` 可区分 |
| `aiBubbleContent` | `colorScheme.onSurface` | AI 消息文本 | 对 `aiBubbleContainer` ≥ 4.5:1 |
| `statusContent` | `colorScheme.onSurfaceVariant` | 生成中、发送中、已停止等次级状态文字 | 对页面背景 ≥ 4.5:1（不达标则回退 `onSurface`） |
| `errorContent` | `colorScheme.error` | 失败/中断说明文字 | 对页面背景 ≥ 4.5:1 |
| `errorActionContent` | `colorScheme.error` | 重试操作文字 | 对页面背景 ≥ 4.5:1 |
| `emptyStateContent` | `colorScheme.onSurfaceVariant`（不达标回退 `onSurface`） | 空态说明文字 | 对页面背景 ≥ 4.5:1 |
| `inputContainer` | `colorScheme.surfaceContainerLow` | 圆角输入框容器 | — |
| `inputContent` | `colorScheme.onSurface` | 输入文本 | 对 `inputContainer` ≥ 4.5:1 |
| `inputPlaceholder` | `colorScheme.onSurfaceVariant` | 占位符“输入消息” | 对比度满足可访问性（不达标回退 `onSurface`） |
| `inputOutline` | `colorScheme.outline` | 输入框边框/聚焦边框 | 对 `pageBackground`/`inputContainer` ≥ 3:1 |
| `loadingIndicator` | `colorScheme.primary` | 加载态、发送中、流式中进度指示 | 对页面背景 ≥ 3:1 |

### 1.2 形状、尺寸与布局 Token

| Token | 类型 | 值 | 约束/用途 |
|---|---|---|---|
| `bubbleShape` | `Shape` | 圆角 16dp | 所有用户/AI 消息气泡四角一致 |
| `inputShape` | `Shape` | 圆角 24dp | 输入框圆角外观 |
| `messageVerticalSpacing` | `Dp` | 8dp | 相邻消息之间的垂直间距 |
| `bubbleMaxWidthFraction` | `Float` | 0.8f | 气泡最大宽度占消息列表可用宽度比例，长文本自动换行 |
| `listContentPadding` | `Dp` | 12dp | 消息列表内容内边距（与既有布局一致） |
| `statusRowSpacing` | `Dp` | 2dp | 气泡内容与状态/错误行内部间距 |
| `minTouchTarget` | `Dp` | 48dp | 所有交互控件最小触控目标 |

**约束校验**：
- 颜色 token 必须全部来源于 `MaterialTheme.colorScheme`，`ui/` 源文件不得出现颜色字面量
  （如 `Color(0xFF...)`）或自定义硬编码色值；
- 浅色与深色主题下，上表有对比度要求的组合必须通过 `ThemeTokensTest` 数值断言；
- 若某个基线角色不满足对比度门槛，只在 token 映射层改用同语义高对比角色，并保留
  token 名称不变。

## 2. 视觉状态映射（`MessageVisualState`）

**位置**：`ui/chat/ChatVisualState.kt`（纯函数，无副作用）
**输入**：`MessageUiModel`（既有 UI 状态模型，字段不变）

### 2.1 消息级视觉状态

| `MessageVisualState` | 派生条件（基于既有 `MessageUiModel`） | 视觉呈现 | 既有行为映射 |
|---|---|---|---|
| `SENDING` | `role == ASSISTANT && status == GENERATING && content.isEmpty()` | AI 气泡位置显示发送中进度指示 + “发送中…”文字 | 仍为既有 `GENERATING` |
| `STREAMING` | `role == ASSISTANT && status == GENERATING && content.isNotEmpty()` | 气泡内容增量显示 + “生成中…”标识 | 仍为既有 `GENERATING` |
| `COMPLETED` | `status == COMPLETED` | 气泡正常展示完整内容，无状态操作 | `COMPLETED` |
| `STOPPED` | `status == STOPPED` | 气泡保留内容 + “已停止”标识，无重试入口 | `STOPPED` |
| `FAILED` | `status == FAILED` | 气泡保留内容 + “生成失败，点击重试” + 可用时显示“重试” | `FAILED` |
| `INTERRUPTED` | `status == INTERRUPTED` | 气泡保留内容 + “生成已中断，点击重试” + 可用时显示“重试” | `INTERRUPTED` |

- 用户消息（`role == USER`）不参与上述 AI 视觉状态映射，始终以用户气泡规则呈现。
- 当 `SENDING` 状态内容为空时，不渲染空白气泡背景；仅展示发送中指示与文字。
- 状态派生函数不得改变 `MessageUiModel.status`、`canRetry` 或任何 ViewModel/Repository 状态。

### 2.2 页面级呈现状态

| 页面状态 | 派生条件（既有 `ChatUiState` / `ConversationListUiState`） | 呈现 |
|---|---|---|
| 加载态 | `isLoaded == false` | 背景/顶部栏按 token 渲染，内容区居中进度指示（语义“加载中”） |
| 对话空态 | `isLoaded == true && messages.isEmpty()` | 居中 `EmptyState`：“还没有消息，输入内容开始对话” |
| 有消息/对话内容态 | `isLoaded == true && messages.isNotEmpty()` | `LazyColumn` 消息列表，间距 `messageVerticalSpacing` |
| 会话列表空态 | `isLoaded == true && conversations.isEmpty()` | 居中 `EmptyState`：“还没有会话，点击“新建会话”开始对话” |
| 会话列表有内容态 | `isLoaded == true && conversations.isNotEmpty()` | 列表项按 Material 3 `ListItem` 与主题 token 展示 |

## 3. 既有模型不变性声明

- `Conversation` / `Message` / `MessageStatus` 字段与语义不变；
- `ChatUiState`、`MessageUiModel`、`ConversationListUiState` 字段与派生逻辑不变；
- 不新增状态枚举到领域层或 ViewModel；`MessageVisualState` 仅存在于 UI 呈现层；
- 不修改 Room schema（v1 导出 schema 不变）、DataStore key 或任何持久化查询。
