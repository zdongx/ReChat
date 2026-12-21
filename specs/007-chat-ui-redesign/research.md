# Research: 聊天界面视觉升级

**Feature**: `specs/007-chat-ui-redesign/spec.md` | **Date**: 2026-12-20

本阶段确定品牌配色体系、图标/头像绘制方式、各组件改造方式、会话摘要数据来源、日期分组规则与验证策略。全部决策遵循宪法 v2.0.0（仅 JVM 单元测试自动化 + 模拟器人工验收），不新增第三方依赖。

---

## R-1 品牌配色体系与对比度

**Decision**: 新增集中色板文件 `ui/theme/BrandPalette.kt`（唯一允许写颜色字面量的主题文件，连同保留的 `MarkdownPalette.kt` 一起加入硬编码颜色扫描白名单），并扩展 `ChatVisualTokens` 承载全部界面颜色角色。起始色值（以 `ThemeTokensTest` 的对比度断言为准，不达标则微调明度）：

| 角色 | 浅色 | 深色 |
|---|---|---|
| 页面背景 | `#F6F8FC` | `#0E1118` |
| 卡片/表面 | `#FFFFFF` | `#171C27` |
| 描边/分隔 | `#E6EAF2` | `#272F3E` |
| 主文字 | `#1B2233` | `#E8ECF4` |
| 辅助文字 | `#667085` | `#98A2B3` |
| 品牌蓝渐变起点 / 终点 | `#2F6BFF` / `#2556DB` | `#3A6BF0` / `#2E58D6` |
| 浅蓝底（chip/当前会话/徽章） | `#EDF2FF` | `#1B2542` |
| 标题蓝 / 链接蓝 | `#0B57D0` | `#8AB4F8` |
| 引用底 | `#EEF4FF` | `#162036` |
| 行内代码底 | `#EBF0F8` | `#252D3D` |
| 代码卡背景 / 文字 / 标签 | `#1D2330` / `#E4E9F2` / `#8B97AD` | `#090C12` / `#E4E9F2` / `#8B97AD` |
| 停止警示色 | `#E5484D` | `#FF6B6F` |
| 抽屉遮罩 | `#0F172A` @ 38% | `#000000` @ 55% |

**Rationale**:
- 用户气泡文字为白色，浅色/深色渐变两端均必须与白色文字对比度 ≥ 4.5:1，因此渐变两端取较深的蓝（视觉稿中的浅端 `#5B8BFF` 与白字仅约 3.3:1，不可直接采用）；渐变幅度保持克制，只提供质感。
- 停止键图标为图形元素，按非文本 ≥ 3:1 要求；弱化的发送键为不可用态，不作对比度要求。
- 沿用 002 确立的“颜色全部来自 token、组件内零字面量”约束；颜色字面量只出现在 `BrandPalette.kt`/`MarkdownPalette.kt`。

**Alternatives considered**: 动态取色（Material You）：不同设备品牌色漂移，无法保证标题蓝与对比度，排除；继续使用 Material 默认紫色方案：不满足品牌化目标，排除。

---

## R-2 图标与品牌头像绘制

**Decision**: 不新增图标依赖（不引入 `material-icons-extended`）。在 `ui/components/ChatIcons.kt` 用 `ImageVector.Builder` 手绘所需图标：菜单（历史）、加号、发送箭头、停止方块、关闭、星芒（品牌标识）、箭头（建议问题）。品牌标识与 AI 头像由 `ui/components/BrandMark.kt` 绘制：圆角方块 + 品牌渐变 + 星芒图标，大小可配置（头像 28dp、欢迎页 64dp）。

**Rationale**: 满足“无新增依赖”，图标数量少且几何简单；矢量绘制随字号/密度缩放清晰，颜色可来自 token。

**Alternatives considered**: `material-icons-extended`：体积增加显著且仅用 7 个图标，排除；位图资源：不随主题/缩放，排除。

---

## R-3 顶栏、消息卡片与输入栏改造方式

**Decision**:
- **顶栏**：用自定义 `ChatTopBar` Composable 取代 Material `TopAppBar`：`Row` 含圆形历史按钮（`history_button`）、`Column`（品牌小标 “ReChat” 11sp 品牌蓝加粗 + 会话标题 17sp 单行省略）、胶囊“新建”按钮（`new_conversation_button`，加号图标 + “新建”）；底部 1dp 分隔线；状态栏区域沿用 `Scaffold` 内边距。
- **消息**：`MessageBubble` 拆为 `UserMessageBubble`（右对齐、`Brush.linearGradient` 渐变、圆角 20/20/6/20）与 `AssistantMessageCard`（左侧 `BrandMark` 头像 + 白色卡片，圆角 6/20/20/20、1dp 描边、`shadow` 1–2dp）；内容区复用 `MarkdownContent`；状态行（生成中/已停止/失败/已中断/重试）保持原位与文案，置于卡片下方；流式生成的末尾光标仅在 `STREAMING` 且内容非空时显示（闪烁，尊重减少动画偏好）。
- **间距与行高**：`messageVerticalSpacing` 12dp→14dp，正文 `lineHeight = fontSize × 1.55`（token `messageLineHeightMultiplier = 1.55f`，测试断言 ≥ 1.5）。
- **输入栏**：`ChatComposer` 取代 `ChatInputBar`：外层 `Surface`（26dp 圆角、`shadow` 6dp、1dp 描边）内含无边框 `BasicTextField`（占位文案、最多 4 行）与 44dp 圆形主按钮；三态由纯函数 `composerAction(state)` 决定（`SEND_DISABLED`/`SEND`/`STOP`），分别对应弱化发送键、品牌蓝渐变发送键、警示色停止键；错误提示（`input_error`）显示在容器下方。
- 既有 testTag（`history_button`、`new_conversation_button`、`chat_input`、`message_bubble_{id}`、`send_indicator`、`send_button`、`stop_button`、`input_error`）保持不变。

**Rationale**: 自定义 Composable 在不改变 ViewModel/状态的前提下实现视觉升级；纯函数决定按钮三态可 JVM 测试；沿用 tag 保证人工与未来自动化定位一致。

**Alternatives considered**: 继续使用 `TopAppBar`/`OutlinedTextField` 并仅改颜色：圆形图标按钮、胶囊布局与无边框悬浮输入无法达成，排除。

---

## R-4 上下文状态胶囊

**Decision**: 重写 `ContextStatusBar`：一枚圆角胶囊（22dp 圆角、1dp 描边、表面色）依次为：64dp×5dp 进度条（轨道浅蓝底，填充品牌渐变；占用 ≥ 80%（自动压缩阈值）时填充切换为警示色）、文字（普通：“上下文 N%”；压缩中：“正在整理上下文…”；已压缩：“上下文已压缩 · N%”）、右侧“整理上下文”小胶囊按钮（品牌蓝文字、浅蓝底；不可用时弱化）。`context_notice` 失败提示置于胶囊下方，错误色。占用数值、可用性与 `ChatUiState.context` 完全沿用 005，不改仓库与 ViewModel 逻辑。进度比例由纯函数 `contextProgress(usagePercent)`（钳制到 0..1）与 `isContextNearLimit(usagePercent)`（≥ 80）给出。

**Rationale**: 仅改变视觉载体；两个纯函数覆盖 FR-013 的比例与强调规则，可 JVM 测试。

---

## R-5 Markdown 样式升级（沿用 006 的渲染规则）

**Decision**: 仅调整 `MarkdownContent.kt` 与 token，不改解析器/渲染模型的文本结果：
- 标题：保持蓝色加粗；上方留白 12dp（首块为 0）、下方 4dp。
- 无序列表：用 `Canvas`/`Box` 绘制 6dp 蓝色圆点作为标记（渲染模型 `marker` 仍为 `•`，由渲染层替换为圆点图形，避免改动模型契约）；有序列表：20dp 圆角方块徽章，浅蓝底 + 品牌蓝加粗序号（序号文字取自模型 `marker` 去掉末尾 `.`）。
- 代码块：深色卡片（`codeCardBackground`），圆角 12dp；仅当 `language` 非空时在顶部显示语言标签行（`codeCardLabel` 色，等宽 11sp）；主体等宽 `bodyMedium`，`horizontalScroll`；文字颜色 `codeCardText`（深浅主题通用）。
- 引用：左侧 3dp 品牌蓝竖条 + `quoteBackground` 背景 + 右上右下圆角 10dp；内部子块递归渲染。
- 行内代码：背景 `inlineCodeBackground`；链接、分隔线沿用 006 并改用新 token。

**Rationale**: 保持渲染模型与既有 JVM 测试不变（`MarkdownRenderModelTest` 断言 marker 为 `•`/`N.`），样式差异全部在 Compose 渲染层；`MarkdownRenderModelBuilder` 仅将新颜色 token 传入行内样式。

**Alternatives considered**: 修改渲染模型输出列表标记类型：会破坏 006 的测试与契约，且收益只在视觉，排除。

---

## R-6 欢迎页与建议问题

**Decision**: 新增 `WelcomePanel`（品牌标识 64dp、欢迎语“今天想聊点什么？”、简介一句、建议问题列表）；建议问题为 `SuggestedPrompts.defaults`（固定内置 4 条中文文案，非空、互不重复）。显示条件：`state.isLoaded && state.messages.isEmpty()`（加载中显示既有加载状态）。点击建议问题通过既有 `ChatIntent.InputChanged(text)` 填入输入框（替换原内容），并请求输入框焦点；不触发发送，不新增 Intent 或状态字段。欢迎页根节点保留 testTag `chat_empty_state`。

**Rationale**: 复用现有 Intent 满足“只填入、不发送”，零 ViewModel 改动；固定文案无需网络与数据。

---

## R-7 会话摘要与时间数据来源（无新增持久化）

**Decision**:
- 会话摘要来自“该会话最近一条内容非空的消息”：在 `ConversationDao` 新增查询 `observeConversationsWithPreview()`，用子查询取 `substr(content, 1, 200)` 作为 `lastPreview`（`ORDER BY id DESC LIMIT 1`，条件 `content != ''`），返回 `ConversationWithPreview`（`@Embedded ConversationEntity` + `lastPreview: String?`）；Room 会因涉及 `conversations` 与 `messages` 两表而在任一表变化时刷新。不新增表/列，不改 schema 版本。
- 领域模型 `Conversation` 增加可空字段 `lastMessagePreview: String? = null`（默认值保持既有构造兼容）；`ChatRepositoryImpl.observeConversations()` 改用新 DAO 查询并映射；`getConversation`/`observeConversation` 不含摘要（保持原样）。
- 展示前清理：纯函数 `HistoryFormatter.previewText(raw)` 去除常见 Markdown 标记（标题 `#`、强调 `*`/`_`/`~~`、反引号、引用 `>`、列表标记、链接/图片语法保留文字）、折叠空白并截断为单行（约 40 字符加 “…”）；空/无消息返回占位“暂无消息”。
- `HistoryConversationUiModel` 增加 `preview: String`；`ChatViewModel` 映射时调用 `previewText`。

**Rationale**: 摘要为派生只读数据，满足 FR-022 “仅来自本地已有数据、不新增持久化”；SQL 子查询避免在 ViewModel 为每个会话加载全部消息（性能）。

**Alternatives considered**: 在 `conversations` 表新增 `last_preview` 列：需迁移且需在每次写消息时同步，违背简洁性，排除；ViewModel 内为每会话订阅消息流：N 个订阅，性能差，排除。

---

## R-8 日期分组与时间标签

**Decision**: 纯函数 `HistoryFormatter`（`ui/chat/history/HistoryFormatter.kt`，使用 `java.time`，`minSdk 26` 可直接使用，无需脱糖），输入 `now`、`zone`：
- 分组：同一本地日期 → `TODAY`（“今天”）；前一日 → `YESTERDAY`（“昨天”）；其余 → `EARLIER`（“更早”）。组内保持传入顺序（仓库已按 `updated_at DESC, id DESC`）；空组不显示。
- 时间标签：今天且距 `now` < 60 秒 → “刚刚”，否则 `HH:mm`；昨天 → “昨天”；今年内更早 → `M月d日`；跨年 → `yyyy年M月d日`。
- UI 层以 `remember` 持有进入组合时的 `now`，并随列表更新重新计算（`updatedAt` 或列表变化触发）；不引入定时刷新。

**Rationale**: 时间相关逻辑集中在可注入 `now/zone` 的纯函数中，JVM 测试可覆盖跨日边界（FR-021/FR-022 边界用例）。

---

## R-9 历史抽屉与欢迎页的组合方式

**Decision**: `HistoryDrawer` 保持现有参数（会话列表、当前会话、选择/关闭回调）并扩展 `HistoryConversationUiModel` 字段；抽屉面板 `fillMaxWidth(0.82f)`、右侧 28dp 圆角、遮罩色取 token；顶部标题 + 圆形关闭按钮（`history_panel_close`）；列表使用 `LazyColumn` + 分组标题项（`stickyHeader` 不使用，保持简单）；当前会话项浅蓝底 + 左侧 4dp 蓝条；底部固定“新建会话”胶囊按钮（点击发送 `NewConversation`，与顶栏新建行为一致，抽屉关闭由 ViewModel 既有逻辑完成）。既有 testTag（`history_panel`、`history_scrim`、`history_panel_close`、`history_item_{id}`、`history_current_badge`、`history_empty_state`）保持；`history_current_badge` 改为当前项左侧蓝条/小标记节点保留该 tag。

**Rationale**: 保持交互契约不变，仅改外观与展示信息。

---

## R-10 性能与动效

**Decision**: 渐变用 `Brush.linearGradient`（`remember` 缓存 brush）；阴影使用 `Modifier.shadow` 低 elevation（≤ 6dp），避免在长列表每项叠加重阴影（AI 卡片 1dp 描边为主，仅轻微阴影）；流式光标闪烁与消息进入动效尊重“减少动画”设置（读取 `Settings.Global.ANIMATOR_DURATION_SCALE == 0` 时关闭光标闪烁，静态显示）；不引入入场动画以外的复杂动效。

**Rationale**: 满足 FR-026（滚动与流式追加不卡顿）；动效只用于流式光标这一功能性提示。

---

## R-11 验证策略（仅 JVM + 模拟器人工）

**Decision**:
- 新增/更新 JVM 单元测试：
  - `ThemeTokensTest`（更新）：新增 token 角色映射；用户气泡渐变两端对白字、标题蓝对 AI 卡片/引用底、代码文字对代码卡背景、辅助文字对页面/卡片、品牌蓝对浅蓝底的对比度；停止键对图标 ≥ 3:1；深浅色差异；几何与行高 token（`messageLineHeightMultiplier ≥ 1.5`、间距 ≥ 12dp）；颜色字面量扫描白名单增加 `BrandPalette.kt`。
  - `HistoryFormatterTest`（新增）：分组边界（临近零点、跨年）、时间标签、摘要清理与截断、空会话占位。
  - `SuggestedPromptsTest`（新增）：不少于 3 条、非空、不重复。
  - `ComposerActionTest`（新增）：空输入/有输入/生成中/整理中/压缩+生成的三态映射；`ContextCapsuleLogicTest`（新增）：进度钳制与接近上限判定。
  - `ChatRepositoryImplTest`（更新）：`observeConversations()` 带出最近非空消息摘要、无消息为 null、更新随新消息刷新；`ChatHistoryViewModelTest`（更新）：`HistoryConversationUiModel.preview` 清理与占位。
  - 既有 JVM 测试保持通过（含 005/006 的行为断言）。
- 人工验收（`quickstart.md`）：对照 `/tmp/rechat-ui-mockup.html` 视觉参考，在模拟器逐屏检查浅/深主题与 100/150/200% 字号。

**Rationale**: 颜色、分组、摘要、按钮三态、进度逻辑均为可纯函数化的逻辑，JVM 覆盖；像素级观感由人工验收。
