# Contract: 聊天页面视觉呈现契约

**Feature**: `specs/002-chat-visual-style/spec.md` | **Version**: v1（2026-12-19）

本契约定义对话页与会话列表页在本次视觉升级中的呈现规则、语义约束与测试锚点。
**行为契约仍以 `specs/001-multi-turn-chat/contracts/ui-contract.md` 与
`contracts/model-api.md` 为准，本特性不修改任何行为语义、状态流转、文案操作或数据契约。**

## 1. 全局不变量

- 发送消息、流式接收、停止生成、失败重试、状态语义、本地持久化、导航、输入行为保持不变。
- 保留现有可见文案与测试标识：
  - 文案：`"发送"`、`"停止"`、`"重试"`、`"返回"`、`"新建会话"`、`"输入消息"`、
    `"生成中…"`、`"已停止"`、`"生成失败，点击重试"`、`"生成已中断，点击重试"`、
    会话列表空态文案 `"还没有会话，点击“新建会话”开始对话"`、会话列表标题 `"会话"`、
    当前会话标记 `"当前会话"`；
  - testTag：`chat_input`、`message_list`、`new_conversation_button`；
  - 新增测试锚点：`chat_empty_state`（对话空态容器）、`message_bubble_{id}`（消息气泡容器）、
    `chat_loading`（加载态容器）、`send_indicator`（发送中/流式中指示）。
- 所有颜色通过 `ChatVisualTokens`（来源 `MaterialTheme.colorScheme`）获取；
  `ui/` 组件源码中不得出现硬编码颜色字面量。
- 不修改以下文件：`data/**`、`domain/**`、`di/**`、`ChatViewModel.kt`、`ChatIntent.kt`、
  `ConversationListViewModel.kt`、`ConversationListIntent.kt`、`AppNavHost.kt`。

## 2. 主题 Token 契约

`ChatVisualTokens` 字段及映射必须与 `data-model.md` §1 完全一致：

- 页面背景：`pageBackground`
- 顶部栏：`topBarContainer` / `topBarContent`
- 用户气泡：`userBubbleContainer`（primary）/ `userBubbleContent`（onPrimary）
- AI 气泡：`aiBubbleContainer`（surfaceContainerHigh）/ `aiBubbleContent`（onSurface）
- 次级状态：`statusContent`
- 错误/重试：`errorContent` / `errorActionContent`
- 空态：`emptyStateContent`
- 输入栏：`inputContainer` / `inputContent` / `inputPlaceholder` / `inputOutline`
- 进度指示：`loadingIndicator`
- 形状/尺寸：`bubbleShape`（16dp 圆角）、`inputShape`（24dp 圆角）、
  `messageVerticalSpacing`（8dp）、`bubbleMaxWidthFraction`（0.8）、`listContentPadding`（12dp）、
  `statusRowSpacing`（2dp）、`minTouchTarget`（48dp）

浅色/深色主题下所有 token 由 `SpeckTestTheme(darkTheme = isSystemInDarkTheme())` 自动计算，
系统主题切换时即时重新渲染，不重启、不重置会话/生成状态。

## 3. 气泡与输入栏几何契约

| 元素 | 规则 |
|---|---|
| 用户消息气泡 | 靠右对齐；背景 `userBubbleContainer`；文本 `userBubbleContent`；圆角 `bubbleShape`（16dp） |
| AI 消息气泡 | 靠左对齐；背景 `aiBubbleContainer`；文本 `aiBubbleContent`；圆角 `bubbleShape`（16dp） |
| 气泡宽度 | 自适应内容，最大 `bubbleMaxWidthFraction`（80%）可用宽度；长文本自动换行，无横向溢出/截断 |
| 消息垂直间距 | `LazyColumn` 相邻项间距 `messageVerticalSpacing`（8dp）；10 轮以上一致 |
| 气泡内边距 | 水平 12dp、垂直 8dp（与既有视觉尺度一致，使用 token 常量维护） |
| 输入框 | 圆角 `inputShape`（24dp）；`OutlinedTextField` 多行（`maxLines = 4`，内容可滚动/换行不截断）；颜色使用 `input*` token |
| 操作按钮 | Material 3 `Button`；生成中显示“停止”，否则显示“发送”（`state.canSend` 控制启用）；最小触控目标 ≥ `minTouchTarget`（48dp） |

## 4. 状态呈现契约

### 4.1 页面级状态

| 状态 | 条件 | 契约 |
|---|---|---|
| 加载态 | `!state.isLoaded` | Scaffold 背景与顶部栏已使用 token；内容区居中 `CircularProgressIndicator(color = loadingIndicator)`，testTag `chat_loading`，语义描述“加载中” |
| 对话空态 | `state.isLoaded && state.messages.isEmpty()` | 居中 `EmptyState`，testTag `chat_empty_state`；文案“还没有消息，输入内容开始对话”；`emptyStateContent` + 正文样式 |
| 对话内容态 | `state.isLoaded && state.messages.isNotEmpty()` | `LazyColumn`（`message_list`）展示消息；`bubble` 布局规则 |
| 会话列表加载/空态 | `isLoaded` / `conversations.isEmpty()` | 空态复用 `EmptyState` 与相同 token；保留既有文案与 `new_conversation_button` |
| 会话列表内容态 | `conversations.isNotEmpty()` | Material 3 `ListItem` 默认主题色彩与排版；标题单行省略；保留点击行为与文案 |

### 4.2 消息级视觉状态（`MessageVisualState`）

| 视觉状态 | 派生条件 | 必须呈现 | 禁止改变 |
|---|---|---|---|
| `SENDING` | 助手消息 `status == GENERATING && content.isEmpty()` | 进度指示（`send_indicator`）+ 文案“发送中…”；位置在 AI 气泡区域 | 不新增/修改业务状态；不显示空白气泡背景 |
| `STREAMING` | 助手消息 `status == GENERATING && content.isNotEmpty()` | 增量内容气泡（16dp 圆角、`aiBubble*`）+ 文案“生成中…”；`isGenerating` 时显示“停止”按钮 | 不改变增量追加/滚动/取消行为 |
| `COMPLETED` | `status == COMPLETED` | 内容气泡，无状态标签/操作 | 不改变完成状态 |
| `STOPPED` | `status == STOPPED` | 内容气泡（若有）+ “已停止”（`statusContent`），无重试入口 | 不改变停止行为 |
| `FAILED` | `status == FAILED` | 内容气泡（若有）+ “生成失败，点击重试”（`errorContent`）；`canRetry` 时显示“重试”（`errorActionContent`） | 不改变失败与重试行为 |
| `INTERRUPTED` | `status == INTERRUPTED` | 内容气泡（若有）+ “生成已中断，点击重试”（`errorContent`）；`canRetry` 时显示“重试” | 不改变中断与重试行为 |

- 用户消息（`role == USER`）始终按用户气泡呈现，不显示 AI 状态行。
- 流式追加过程中圆角、背景、间距与状态行样式保持不变，无样式抖动或闪烁。

## 5. 排版与动态字体契约

- 所有文本必须使用 `MaterialTheme.typography` 的样式（`sp` 单位），不使用固定像素字号或
  硬编码 `sp` 文本尺寸。
- 消息正文、空态说明、错误说明不得设置截断性 `maxLines`；随系统字体缩放自动换行。
- 顶部栏标题允许 `maxLines = 1` + `TextOverflow.Ellipsis`，不得挤压导航按钮或溢出。
- 输入框保持多行能力，200% 字体缩放时仍可输入、发送、停止且按钮不被遮挡。
- 在 100%、150%、200% 字体缩放下，空态/多轮/长消息/流式中/失败态不得出现文本重叠、
  关键文本截断或控件不可点击。

## 6. 可访问性契约

- 所有交互控件必须暴露可理解的名称与角色（按钮/输入框等）：
  - “发送”“停止”“重试”“返回”“新建会话”具备按钮角色与对应可见文本名称；
  - 输入框具备可读名称（占位符“输入消息”/语义标签）与编辑角色；
  - 所有交互控件触控目标 ≥ 48dp。
- 消息阅读顺序与视觉顺序一致；消息气泡提供发送方与内容语义（如“用户消息：…”、
  “AI 消息：…”），AI 消息状态存在时补充状态语义（发送中/生成中/已停止/失败/已中断）；
  不得清除子节点文本语义，以保持现有测试文本可查找。
- 加载/发送中进度指示提供文字语义（“加载中”/“发送中”），状态不得只靠颜色区分。
- 对比度：浅色与深色主题下普通文本 ≥ 4.5:1；大号文本（≥ 18pt 或 ≥ 14pt 粗体）、
  图标、输入框边框与状态指示等非文本关键元素 ≥ 3:1。
- 键盘弹出时输入栏与按钮保持可见可操作（继承现有 `adjustResize`）。

## 7. 验证契约

- 现有 `app/src/test` 下 48 个单元测试与 `app/src/androidTest` 下 10 个仪器化测试必须全部
  通过且行为断言不被修改/放宽。
- 新增测试必须覆盖：
  - `ThemeTokensTest`：浅/深色 token 映射与 WCAG 对比度阈值；
  - `ChatVisualStateTest`：`SENDING/STREAMING/COMPLETED/STOPPED/FAILED/INTERRUPTED`
    派生规则；
  - `ChatVisualStyleTest`：空态/加载/发送中/流式中/失败/停止/中断/长消息/多轮样式锚点、
    气泡左右对齐几何（testTag 容器 bounds）；
  - `ChatAccessibilityTest`：语义名称/角色/触控目标、200% fontScale 下可操作且关键内容存在；
  - `ConversationListVisualTest`：空态复用、配色/顶部栏一致、无登录/语音/图片入口。
- 人工截图对比由 `quickstart.md` 定义：浅色与深色各覆盖空态、发送中、流式中、失败、
  长消息、多轮对话，均使用合成测试文本。
