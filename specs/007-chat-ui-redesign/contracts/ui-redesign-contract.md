# Contract: 聊天界面视觉升级（组件、测试锚点与展示规则）

**Feature**: `specs/007-chat-ui-redesign/spec.md` | **Date**: 2026-12-20

本契约定义改版后各界面组件的结构、状态展示规则、测试锚点（testTag）与纯函数接口。行为语义沿用 001/003/005/006，视觉细节取自 `/tmp/rechat-ui-mockup.html`。字段与取值见 `data-model.md`。

## 1. 组件与结构

### 1.1 顶栏 `ChatTopBar`
- 结构：`[历史圆形按钮] [品牌小标 + 会话标题] [胶囊新建按钮]`，底部 1dp 分隔线。
- 历史按钮：testTag `history_button`，点击发送 `ChatIntent.ToggleHistory`；新建胶囊：testTag `new_conversation_button`，点击发送 `ChatIntent.NewConversation`。
- 小标 “ReChat”（11sp、品牌蓝、加粗）；标题 17sp、单行省略；两个可点击元素触控区域 ≥ 48dp；按压反馈、键盘焦点可见。

### 1.2 消息
- `UserMessageBubble`：右对齐、最大宽度 78%、品牌蓝渐变、圆角 20/20/6/20dp、白色文字；纯文本原样展示（不经 Markdown 解析）。
- `AssistantMessageCard`：左对齐；左侧 28dp `BrandMark` 头像 + 卡片（`surface` 背景、1dp 描边、圆角 6/20/20/20dp、轻阴影）；内容区 `MarkdownContent`；AI 行最大宽度 92%。
- 容器 testTag 保持 `message_bubble_{id}`；状态行（`send_indicator` “发送中…”/“生成中…”/“已停止”/失败+重试/已中断+重试）位置与文案不变，置于卡片下方，重试入口沿用。
- 流式（`STREAMING`）内容末尾显示闪烁光标；其余状态不显示；系统关闭动画时光标静态显示。
- 消息间距 14dp；正文行高 = 字号 × 1.55。

### 1.3 输入栏 `ChatComposer`
- 悬浮容器（26dp 圆角、`surface` 背景、描边与阴影），内含输入区域（testTag `chat_input`，占位“输入消息”，最多 4 行）与 44dp 圆形主按钮。
- 主按钮三态（见 `data-model.md` §4）：
  - `SEND_DISABLED`：弱化（浅蓝底、品牌色图标、低透明度），不可点击，testTag `send_button`；
  - `SEND`：品牌蓝渐变、白色上箭头图标，点击发送 `ChatIntent.Send`，testTag `send_button`；
  - `STOP`：`stop` 警示色、白色方块图标，点击发送 `ChatIntent.StopGeneration`，testTag `stop_button`。
- 三态按钮位置与尺寸一致；`input_error` 提示显示在容器下方（错误色）。键盘弹出时输入栏与上下文胶囊保持可见。

### 1.4 上下文状态胶囊 `ContextStatusBar`
- 位于输入栏上方：`[进度条] [文字] [整理上下文 小胶囊按钮]`；testTag 保持 `context_status_bar`、`context_status_text`、`context_compact_button`、`context_notice`。
- 进度条填充为品牌渐变，`isContextNearLimit` 为真时使用警示色；文案规则见 `data-model.md` §5；失败提示 `context_notice` 位于胶囊下方。
- “整理上下文”按钮可用性与点击行为沿用 005（`ChatIntent.CompactContext`）。

### 1.5 空状态欢迎页 `WelcomePanel`
- 内容：64dp `BrandMark`、标题“今天想聊点什么？”、简介“提问、写作、翻译或写代码，我都可以帮你。”、建议问题列表（`SuggestedPrompts.defaults`，每条带右上箭头图标）。
- 根节点 testTag `chat_empty_state`；建议问题项 testTag `suggested_prompt_{index}`；点击发送 `ChatIntent.InputChanged(text)` 并请求输入框焦点，**不触发发送**。
- 显示条件：`isLoaded && messages.isEmpty()`；加载中显示既有 `chat_loading`，有消息不显示。

### 1.6 历史会话抽屉 `HistoryDrawer`
- 右侧圆角面板（宽度 82%，右侧 28dp 圆角），遮罩 `history_scrim`；顶部标题 + 圆形关闭按钮 `history_panel_close`；根面板 testTag `history_panel`。
- 列表 testTag `history_list`；分组标题（今天/昨天/更早）；会话项 `history_item_{id}`：单行省略标题 + 时间标签（右上）+ 单行省略摘要；当前会话浅蓝底 + 左侧 4dp 蓝条（蓝条节点 testTag `history_current_badge`）。
- 底部固定“新建会话”胶囊按钮（testTag `history_new_conversation`），发送 `ChatIntent.NewConversation`；空历史显示 `history_empty_state` 与同一新建入口。
- 交互沿用 003：选择其他会话切换并关闭；选择当前会话仅关闭；遮罩/关闭按钮/返回键关闭；生成中切换保留“已停止”部分内容。

## 2. 纯函数接口（JVM 可测）

| 接口 | 位置 | 约定 |
|---|---|---|
| `composerAction(state: ChatUiState): ComposerAction` | `ui/chat/ComposerAction.kt` | 三态映射，见 `data-model.md` §4 |
| `contextProgress(usagePercent: Int): Float` | `ui/chat/ContextCapsuleLogic.kt` | 钳制到 0..1 |
| `isContextNearLimit(usagePercent: Int): Boolean` | 同上 | `>= 80` |
| `HistoryFormatter.group/sections/timeLabel/previewText` | `ui/chat/history/HistoryFormatter.kt` | 见 `data-model.md` §3，输入 `now`/`zone` 可注入 |
| `SuggestedPrompts.defaults` | `ui/chat/SuggestedPrompts.kt` | ≥ 3 条、非空、不重复 |
| `shouldShowWelcome(isLoaded, messageCount)` | `ui/chat/SuggestedPrompts.kt` | 仅 `isLoaded && messageCount == 0` 为真 |
| `contextCapsuleLabel(status, usagePercent)` | `ui/chat/ContextCapsuleLogic.kt` | 文案规则见 `data-model.md` §5 |
| `buildChatVisualTokens(colorScheme, isDark)` | `ui/theme/ChatVisualTokens.kt` | 返回完整 token，满足 §3 对比度 |

## 3. 颜色与对比度契约

- 全部界面颜色来自 `ChatVisualTokens`/`MaterialTheme.colorScheme`；颜色字面量仅允许出现在 `ui/theme/BrandPalette.kt` 与 `ui/theme/MarkdownPalette.kt`，以及图标文件 `ui/components/ChatIcons.kt` 中的不透明占位填充（调用处一律用 token 着色）；`ThemeTokensTest.uiSourcesContainNoHardcodedColorValues` 据此设白名单。
- 文字对比度 ≥ 4.5:1（浅/深各一遍）：`userBubbleContent` 对 `userBubbleStart` 与 `userBubbleEnd`；`aiBubbleContent` 对 `aiBubbleContainer`；`statusContent` 对 `pageBackground` 与 `surface`；`onBrandContainer` 对 `brandContainer`；`markdownHeadingColor`/`markdownLinkColor` 对 `aiBubbleContainer` 与 `quoteBackground`；`codeCardText` 对 `codeCardBackground`；`inputContent`/`inputPlaceholder` 对输入栏 `surface`。
- 非文本对比度 ≥ 3:1：`stop` 对白色图标；`brand` 对 `pageBackground`（描边 `outline` 为装饰元素，不作对比度要求）。
- 浅/深两套同角色颜色必须不同；`markdownHeadingColor` 与 `markdownLinkColor` 保持蓝色（蓝通道大于红/绿通道）。

## 4. 布局与适配契约

- 全部文本使用 `MaterialTheme.typography` 并跟随系统字号（100%–200%）；无固定高度或截断性 `maxLines`（会话标题、会话项标题/摘要的单行省略除外）；代码块内部横向滚动。
- 所有可点击元素触控区域 ≥ 48dp（视觉尺寸可更小，通过扩展点击区域满足）。
- 欢迎页建议问题、抽屉列表在 200% 字号下可滚动，不遮挡输入栏与底部新建入口。
- 保留 003 的点击避让规则：抽屉遮罩不覆盖顶栏的历史/新建按钮。

## 5. 兼容性契约

- `ChatUiState`、`ChatIntent`、`ChatViewModel`、仓库接口与数据库 schema 的既有字段/方法/语义保持不变；仅新增：`Conversation.lastMessagePreview`（领域可空默认值）、`HistoryConversationUiModel.preview`、`ConversationDao.observeConversationsWithPreview()`。
- 006 的 Markdown 解析与渲染模型文本结果保持不变（`MarkdownRenderBlock.ListBlock` 的 `marker` 仍为 `•`/`N.`），仅渲染层样式变化。
- 不记录消息原文、摘要内容到日志；不新增网络请求、权限或依赖。
