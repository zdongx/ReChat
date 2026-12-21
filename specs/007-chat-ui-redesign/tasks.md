# Tasks: 聊天界面视觉升级

**Input**: Design documents from `/specs/007-chat-ui-redesign/`

**Prerequisites**: plan.md (required), spec.md (required for user stories), research.md, data-model.md, contracts/

**Tests**: 必须包含。项目宪法 v2.0.0（测试优先，不可协商）要求先编写失败的 JVM 单元测试、观察失败后再实现生产代码；既有全部 JVM 单元测试作为回归门禁（`spec.md` FR-024、SC-006）。本清单只包含 JVM 单元测试任务与模拟器人工验收，不新增或运行设备侧自动化测试。

**Organization**: Tasks are grouped by user story to enable independent implementation and testing of each story.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: Can run in parallel (different files, no dependencies)
- **[Story]**: Which user story this task belongs to (e.g., US1, US2, US3, US4, US5)
- Include exact file paths in descriptions

## Path Conventions

- Android 单模块应用：生产代码 `app/src/main/kotlin/com/specktest/chat/`；JVM 单元测试 `app/src/test/kotlin/com/specktest/chat/`。
- Token、数据与纯函数字段以 `specs/007-chat-ui-redesign/data-model.md` 为准，任务通过 `Entity.field` 显式引用（如 `ChatVisualTokens.userBubbleStart`、`Conversation.lastMessagePreview`、`HistoryConversationUiModel.preview`）。
- 组件结构、testTag、纯函数接口与对比度契约以 `specs/007-chat-ui-redesign/contracts/ui-redesign-contract.md` 为准；视觉参考为本机 `/tmp/rechat-ui-mockup.html`（缺失时以 `research.md` R-1/R-3 的数值为准）。
- 不新增依赖；不改 Room schema（保持版本 2）、DataStore、网络层、`local.properties`；006 的 Markdown 渲染模型文本结果与 005 的上下文逻辑保持不变。
- 项目内遗留的 `app/src/androidTest` 代码不运行、不新增；仅当 token/模型字段重命名导致其编译引用失效时做最小引用修正（见 T007）。

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: 变更前基线确认与范围对齐

- [X] T001 Run baseline verification before changes: execute `./gradlew :app:testDebugUnitTest` to confirm all existing JVM unit tests pass; review `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt`, `ChatUiState.kt`, `ChatViewModel.kt`, `HistoryDrawer.kt`, `ContextStatusBar.kt`, `markdown/MarkdownContent.kt`, `ui/theme/ChatVisualTokens.kt`, `Theme.kt`, `MarkdownPalette.kt`, `data/local/ConversationDao.kt`, `data/repository/ChatRepositoryImpl.kt`, `app/src/test/kotlin/com/specktest/chat/ui/theme/ThemeTokensTest.kt` and `TestFixtures.kt` against `plan.md`, `research.md` and `contracts/ui-redesign-contract.md`

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: 品牌色板与 Token 体系、手绘图标与品牌标识 — 所有用户故事共享的阻塞前提

**⚠️ CRITICAL**: No user story work can begin until this phase is complete

- [X] T002 [P] Write failing JVM tests in `app/src/test/kotlin/com/specktest/chat/ui/theme/ThemeTokensTest.kt` per `data-model.md` §1 and `contracts/ui-redesign-contract.md` §3: role mapping for the new/changed tokens `ChatVisualTokens.surface`、`ChatVisualTokens.outline`、`ChatVisualTokens.topBarDivider`、`ChatVisualTokens.userBubbleStart`、`ChatVisualTokens.userBubbleEnd`、`ChatVisualTokens.userBubbleContent`、`ChatVisualTokens.aiBubbleContainer`、`ChatVisualTokens.aiCardBorder`、`ChatVisualTokens.brand`、`ChatVisualTokens.brandContainer`、`ChatVisualTokens.onBrandContainer`、`ChatVisualTokens.stop`、`ChatVisualTokens.codeCardBackground`、`ChatVisualTokens.codeCardText`、`ChatVisualTokens.codeCardLabel`、`ChatVisualTokens.quoteBackground`、`ChatVisualTokens.drawerScrim` for light and dark; text contrast ≥ 4.5:1 for `userBubbleContent` on both `userBubbleStart` and `userBubbleEnd`, `aiBubbleContent` on `aiBubbleContainer`, `statusContent` on `pageBackground` and `surface`, `onBrandContainer` on `brandContainer`, `markdownHeadingColor`/`markdownLinkColor` on `aiBubbleContainer` and `quoteBackground`, `codeCardText` on `codeCardBackground`, `inputContent`/`inputPlaceholder` on `surface`; non-text contrast ≥ 3:1 for white icon on `stop`, `brand` on `pageBackground`, `outline` on `pageBackground`; geometry/typography tokens `ChatVisualTokens.messageVerticalSpacing` ≥ 12dp (14dp), `ChatVisualTokens.messageLineHeightMultiplier` ≥ 1.5 (1.55f), `ChatVisualTokens.bubbleMaxWidthFraction` 0.78f, `ChatVisualTokens.aiRowMaxWidthFraction` 0.92f, `ChatVisualTokens.minTouchTarget` 48dp, shape tokens `userBubbleShape`/`aiCardShape`/`composerShape`/`capsuleShape`/`drawerShape` values; light and dark values differ for each role; `uiSourcesContainNoHardcodedColorValues` whitelists only `BrandPalette.kt` and `MarkdownPalette.kt`
- [X] T003 Implement the brand palette and tokens per `data-model.md` §1 and `research.md` R-1: create `app/src/main/kotlin/com/specktest/chat/ui/theme/BrandPalette.kt` (light/dark full color sets with the values in `research.md` R-1; gradient ends chosen so white text keeps ≥ 4.5:1); extend `app/src/main/kotlin/com/specktest/chat/ui/theme/ChatVisualTokens.kt` with every field in `data-model.md` §1.1/§1.2 (replace `userBubbleContainer` with `userBubbleStart`/`userBubbleEnd`, replace `markdownCodeBlockBackground` with `codeCardBackground`/`codeCardText`/`codeCardLabel`, add `ChatVisualTokens.stop`, `brand`, `brandContainer`, `onBrandContainer`, `surface`, `outline`, `topBarDivider`, `aiCardBorder`, `quoteBackground`, `drawerScrim`, shapes, `messageVerticalSpacing` 14dp, `messageLineHeightMultiplier` 1.55f, `bubbleMaxWidthFraction` 0.78f, `aiRowMaxWidthFraction` 0.92f, `avatarSize` 28dp) keeping `buildChatVisualTokens(colorScheme, isDark)`; make `app/src/main/kotlin/com/specktest/chat/ui/theme/MarkdownPalette.kt` delegate heading/link blue to `BrandPalette`; keep `Theme.kt` passing `darkTheme`; tune color values until T002 passes
- [X] T004 [P] Create hand-drawn icons and brand mark per `research.md` R-2 and `contracts/ui-redesign-contract.md` §1: `app/src/main/kotlin/com/specktest/chat/ui/components/ChatIcons.kt` (`ImageVector.Builder` icons: menu, plus, send arrow, stop square, close, spark, diagonal arrow) and `app/src/main/kotlin/com/specktest/chat/ui/components/BrandMark.kt` (rounded-square brand gradient + spark icon, size parameter; used as 28dp AI avatar and 64dp welcome mark); colors only from `ChatVisualTokens`, no dependency added
- [X] T005 Keep the project compiling after token renames: update `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt`, `app/src/main/kotlin/com/specktest/chat/ui/chat/markdown/MarkdownContent.kt` and `app/src/main/kotlin/com/specktest/chat/ui/chat/markdown/MarkdownRenderModel.kt` to use the new token names (`userBubbleStart`/`userBubbleEnd`, `codeCardBackground`/`codeCardText`) without changing visuals yet; update `app/src/test/kotlin/com/specktest/chat/ui/chat/markdown/MarkdownRenderModelTest.kt` token references only if renamed fields are used
- [X] T006 Run `./gradlew :app:testDebugUnitTest` for `ThemeTokensTest` and all existing JVM tests; fix `BrandPalette.kt`, `ChatVisualTokens.kt`, `MarkdownPalette.kt` until green (depends on T002–T005)
- [X] T007 Keep legacy sources compiling without running them: update only the token/field references that no longer exist in `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatVisualStyleTest.kt` and `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatHistoryDrawerTest.kt` (e.g. `userBubbleContainer` → `userBubbleStart`, `HistoryConversationUiModel` construction relying on the defaulted `HistoryConversationUiModel.preview = ""`), then confirm `./gradlew :app:compileDebugAndroidTestKotlin` succeeds; do not add or run any device-side test

**Checkpoint**: 品牌色板/Token 体系、图标与品牌标识就绪，项目可编译且既有测试通过

---

## Phase 3: User Story 1 - 统一品牌配色下的对话页重做 (Priority: P1) 🎯 MVP

**Goal**: 顶栏（圆形历史按钮、品牌小标 + 标题、胶囊新建）、AI 带头像白色卡片与用户渐变气泡、更宽松的间距与行高、悬浮输入栏与圆形发送/停止三态按钮；功能行为不变。

**Independent Test**: 运行输入栏三态纯函数测试；在模拟器中打开多轮会话，对照视觉参考检查顶栏、两类消息样式、输入栏与发送/停止/重试行为与改版前一致。

### Tests for User Story 1 ⚠️

> **NOTE: Write these tests FIRST, ensure they FAIL before implementation**

- [X] T008 [P] [US1] Add failing JVM tests in `app/src/test/kotlin/com/specktest/chat/ui/chat/ComposerActionTest.kt` for `composerAction(state: ChatUiState)` per `data-model.md` §4 and `contracts/ui-redesign-contract.md` §1.3: empty/blank input → `ComposerAction.SEND_DISABLED`; valid input with conversation loaded → `ComposerAction.SEND`; `ChatUiState.isGenerating` → `ComposerAction.STOP`; `ChatUiState.isCompacting` → `ComposerAction.STOP`; generating with input text still `STOP`; no conversation id → `SEND_DISABLED`; transition sequence idle → typed → generating → finished returns to `SEND_DISABLED` when input cleared

### Implementation for User Story 1

- [X] T009 [US1] Create `app/src/main/kotlin/com/specktest/chat/ui/chat/ComposerAction.kt` with `enum class ComposerAction { SEND_DISABLED, SEND, STOP }` and `composerAction(state: ChatUiState)` per `data-model.md` §4; make T008 pass
- [X] T010 [P] [US1] Create `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatTopBar.kt` per `contracts/ui-redesign-contract.md` §1.1: round history icon button (`history_button` → `ChatIntent.ToggleHistory`), brand eyebrow “ReChat” (11sp, `ChatVisualTokens.brand`, bold) above single-line ellipsis conversation title (17sp), capsule “新建” button with plus icon (`new_conversation_button` → `ChatIntent.NewConversation`), 1dp bottom divider `ChatVisualTokens.topBarDivider`, all click areas ≥ `ChatVisualTokens.minTouchTarget`, pressed/focus feedback
- [X] T011 [P] [US1] Create `app/src/main/kotlin/com/specktest/chat/ui/chat/MessageItems.kt` per `contracts/ui-redesign-contract.md` §1.2 and `research.md` R-3: `UserMessageBubble` (right aligned, `ChatVisualTokens.bubbleMaxWidthFraction`, cached `Brush.linearGradient` from `userBubbleStart`→`userBubbleEnd`, `ChatVisualTokens.userBubbleShape`, plain text, line height `fontSize × ChatVisualTokens.messageLineHeightMultiplier`) and `AssistantMessageCard` (28dp `BrandMark` avatar + card with `ChatVisualTokens.aiBubbleContainer`, 1dp `ChatVisualTokens.aiCardBorder`, `ChatVisualTokens.aiCardShape`, light elevation, `MarkdownContent` body, `ChatVisualTokens.aiRowMaxWidthFraction`); keep `message_bubble_{id}` tag, status rows (`send_indicator` “发送中…”/“生成中…”, “已停止”, failure/interrupted + retry) below the card with existing copy, blinking cursor only for streaming non-empty content (static when animations are disabled via `Settings.Global.ANIMATOR_DURATION_SCALE`)
- [X] T012 [P] [US1] Create `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatComposer.kt` per `contracts/ui-redesign-contract.md` §1.3: floating `ChatVisualTokens.composerShape` container (`ChatVisualTokens.surface`, `ChatVisualTokens.outline`, shadow ≤ 6dp) with borderless multi-line input (`chat_input`, placeholder “输入消息”, max 4 lines) and 44dp circular main button driven by `composerAction`: `SEND_DISABLED` weak (`ChatVisualTokens.brandContainer`, disabled), `SEND` (`send_button`, brand gradient, send icon → `ChatIntent.Send`), `STOP` (`stop_button`, `ChatVisualTokens.stop`, stop icon → `ChatIntent.StopGeneration`); same position/size across states; `input_error` text below container in `ChatVisualTokens.errorContent`; IME inset handling keeps composer visible
- [X] T013 [US1] Update `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt` to assemble the new UI: replace `TopAppBar` with `ChatTopBar`, replace `MessageBubble`/`ChatInputBar` with `UserMessageBubble`/`AssistantMessageCard`/`ChatComposer`, apply `ChatVisualTokens.messageVerticalSpacing` and token page background/padding, keep list auto-scroll, `message_list`, `chat_loading` and `HistoryDrawer` wiring and every existing intent mapping unchanged; remove obsolete private composables
- [X] T014 [US1] Run `./gradlew :app:testDebugUnitTest :app:assembleDebug` and verify US1 on the emulator per `specs/007-chat-ui-redesign/quickstart.md` §3.1 (top bar, bubbles/cards, composer three states, send/stop/retry/超长提示); fix `ChatTopBar.kt`/`MessageItems.kt`/`ChatComposer.kt`/`ChatScreen.kt` until JVM tests are green and behavior matches

**Checkpoint**: 对话页新视觉与三态按钮独立可用，既有行为无回归

---

## Phase 4: User Story 2 - 上下文状态胶囊与 Markdown 排版升级 (Priority: P2)

**Goal**: 上下文状态改为带进度条的胶囊并收纳“整理上下文”入口；Markdown 排版升级为蓝点/编号徽章/深色代码卡/引用蓝条/行内浅底。

**Independent Test**: 运行胶囊逻辑纯函数测试与既有 Markdown 回归测试；模拟器中检查胶囊各状态与含各类 Markdown 的长回复排版。

### Tests for User Story 2 ⚠️

> **NOTE: Write these tests FIRST, ensure they FAIL before implementation**

- [X] T015 [P] [US2] Add failing JVM tests in `app/src/test/kotlin/com/specktest/chat/ui/chat/ContextCapsuleLogicTest.kt` for `contextProgress(usagePercent: Int)` (clamps to 0f..1f; 0→0f, 4→0.04f, 100→1f, 130→1f, -5→0f) and `isContextNearLimit(usagePercent: Int)` (false below 80, true at 80 and above), and `contextCapsuleLabel(status, usagePercent)` mapping `ContextStatus.NORMAL` → “上下文 N%”, `ContextStatus.COMPACTING` → “正在整理上下文…”, `ContextStatus.COMPACTED` → “上下文已压缩 · N%” per `data-model.md` §5
- [X] T016 [P] [US2] Update `app/src/test/kotlin/com/specktest/chat/ui/chat/markdown/MarkdownRenderModelTest.kt` with failing assertions that rendering text results stay unchanged under the new style tokens (`MarkdownRenderBlock.ListBlock` `RenderListItem.marker` still `•`/`N.`, `MarkdownRenderBlock.CodeBlock.language` preserved, inline code span background equals `ChatVisualTokens.markdownInlineCodeBackground`, link span uses `ChatVisualTokens.markdownLinkColor`) and that heading spans use `ChatVisualTokens.markdownHeadingColor` in both light and dark tokens

### Implementation for User Story 2

- [X] T017 [US2] Create `app/src/main/kotlin/com/specktest/chat/ui/chat/ContextCapsuleLogic.kt` with `contextProgress`, `isContextNearLimit`, `contextCapsuleLabel` per `data-model.md` §5; make T015 pass
- [X] T018 [US2] Rewrite `app/src/main/kotlin/com/specktest/chat/ui/chat/ContextStatusBar.kt` per `contracts/ui-redesign-contract.md` §1.4 and `research.md` R-4: `ChatVisualTokens.capsuleShape` capsule with 64dp×5dp progress track (`ChatVisualTokens.brandContainer`) and brand-gradient fill (`ChatVisualTokens.stop` color when `isContextNearLimit`), label from `contextCapsuleLabel`, trailing “整理上下文” capsule button (`context_compact_button`; disabled unless `canCompact && !isGenerating && !isCompacting`), keep tags `context_status_bar`/`context_status_text`/`context_notice` (failure text below the capsule in `ChatVisualTokens.errorContent`), no change to `ChatUiState.context` logic
- [X] T019 [US2] Upgrade Markdown presentation in `app/src/main/kotlin/com/specktest/chat/ui/chat/markdown/MarkdownContent.kt` per `research.md` R-5 and `contracts/ui-redesign-contract.md`: heading top spacing 12dp (none for first block) / bottom 4dp; unordered markers drawn as 6dp `ChatVisualTokens.brand` dots; ordered markers as 20dp rounded badges (`ChatVisualTokens.brandContainer`, `ChatVisualTokens.onBrandContainer` bold number taken from the model `marker` without the trailing dot); code block as dark card (`ChatVisualTokens.codeCardBackground`, 12dp radius) with a language label row (`ChatVisualTokens.codeCardLabel`, shown only when `CodeBlock.language` is non-empty), monospace body `ChatVisualTokens.codeCardText`, horizontal scroll; quote with 3dp `ChatVisualTokens.brand` bar + `ChatVisualTokens.quoteBackground` + right-side rounded corners, nested blocks recursive; divider/link/inline-code use the new tokens; no change to `MarkdownParser.kt`/`MarkdownRenderModel.kt` text output; make T016 pass
- [X] T020 [US2] Run `./gradlew :app:testDebugUnitTest :app:assembleDebug` and verify on the emulator per `specs/007-chat-ui-redesign/quickstart.md` §3.2 (capsule states, near-limit emphasis, manual compaction, Markdown samples with headings/lists/code/quote/inline code); fix until green

**Checkpoint**: 上下文胶囊与 Markdown 新排版独立可用

---

## Phase 5: User Story 3 - 空状态欢迎页与建议问题 (Priority: P2)

**Goal**: 无消息的已加载会话显示欢迎页（品牌标识、欢迎语、简介、建议问题）；点击建议问题只填入输入框、不发送。

**Independent Test**: 运行建议问题测试；模拟器中新建会话查看欢迎页，点击建议问题确认只填入输入框且未发送，发送后欢迎页消失。

### Tests for User Story 3 ⚠️

> **NOTE: Write these tests FIRST, ensure they FAIL before implementation**

- [X] T021 [P] [US3] Add failing JVM tests in `app/src/test/kotlin/com/specktest/chat/ui/chat/SuggestedPromptsTest.kt` per `data-model.md` §6: `SuggestedPrompts.defaults` has ≥ 3 entries (4), every entry non-blank, no duplicates, each ≤ 30 characters; plus `shouldShowWelcome(isLoaded, messageCount)` is true only when loaded and no messages (false while loading and when messages exist); add a case in `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatViewModelTest.kt` that `ChatIntent.InputChanged(prompt)` replaces existing input text and triggers zero sends (`FakeChatRepository.sendCalls == 0`)

### Implementation for User Story 3

- [X] T022 [US3] Create `app/src/main/kotlin/com/specktest/chat/ui/chat/SuggestedPrompts.kt` (`SuggestedPrompts.defaults`, 4 fixed Chinese prompts; `shouldShowWelcome(isLoaded: Boolean, messageCount: Int)`); make T021 pass
- [X] T023 [US3] Create `app/src/main/kotlin/com/specktest/chat/ui/chat/WelcomePanel.kt` per `contracts/ui-redesign-contract.md` §1.5: 64dp `BrandMark`, title “今天想聊点什么？”, intro “提问、写作、翻译或写代码，我都可以帮你。”, suggestion rows from `SuggestedPrompts.defaults` (surface card, outline, trailing diagonal-arrow icon, tags `suggested_prompt_{index}`), root tag `chat_empty_state`, scrollable for large font scales; wire into `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt` to replace the old empty state when `shouldShowWelcome(state.isLoaded, state.messages.size)`, sending `ChatIntent.InputChanged(prompt)` and requesting focus for `chat_input` (via a `FocusRequester` passed to `ChatComposer`), never calling send
- [X] T024 [US3] Run `./gradlew :app:testDebugUnitTest :app:assembleDebug` and verify on the emulator per `specs/007-chat-ui-redesign/quickstart.md` §3.3 (welcome shown only for empty loaded sessions, tap fills input without sending, disappears after sending); fix until green

**Checkpoint**: 欢迎页与建议问题独立可用

---

## Phase 6: User Story 4 - 历史会话抽屉重做 (Priority: P3)

**Goal**: 圆角历史抽屉：日期分组、会话摘要与时间标签、当前会话浅蓝底 + 左侧蓝条、底部新建会话入口；交互行为不变；摘要仅来自本地已有数据。

**Independent Test**: 运行分组/时间/摘要纯函数、仓库摘要与 ViewModel 映射测试；模拟器中用跨日期会话检查抽屉与交互。

### Tests for User Story 4 ⚠️

> **NOTE: Write these tests FIRST, ensure they FAIL before implementation**

- [X] T025 [P] [US4] Add failing JVM tests in `app/src/test/kotlin/com/specktest/chat/ui/chat/history/HistoryFormatterTest.kt` per `data-model.md` §3 with injected `now`/`zone`: `HistoryFormatter.group` (same local date → `HistoryGroup.TODAY`, previous date → `YESTERDAY`, otherwise `EARLIER`, near-midnight boundary 23:59/00:01, future timestamp → `TODAY`); `HistoryFormatter.sections` (order TODAY→YESTERDAY→EARLIER, empty groups omitted, in-group order preserved); `HistoryFormatter.timeLabel` (“刚刚” under 60s, `HH:mm` later today, “昨天”, `M月d日` same year, `yyyy年M月d日` other year); `HistoryFormatter.previewText` (strips `#`/`**`/`*`/`_`/`~~`/backticks/`>`/list markers/fences, keeps link and image text, collapses whitespace/newlines, truncates to 40 chars + “…”, null/blank → “暂无消息”)
- [X] T026 [P] [US4] Add failing JVM tests to `app/src/test/kotlin/com/specktest/chat/repository/ChatRepositoryImplTest.kt` and update `FakeConversationDao` in `app/src/test/kotlin/com/specktest/chat/TestFixtures.kt` for the new `observeConversationsWithPreview()`: `Conversation.lastMessagePreview` equals the latest non-empty message content truncated to 200 chars per `ConversationWithPreview.lastPreview` (`data-model.md` §2); conversation without messages or only empty placeholders → `null`; preview refreshes after a new message is sent and when the last message content changes; `getConversation`/`observeConversation` unchanged; ordering still `updatedAt DESC`
- [X] T027 [P] [US4] Add failing JVM tests to `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatHistoryViewModelTest.kt` for `HistoryConversationUiModel.preview`: model maps `Conversation.lastMessagePreview` through `HistoryFormatter.previewText` (Markdown markers removed, “暂无消息” for null), updates when the repository emits a changed preview, and existing `id`/`title`/`updatedAt` mapping and ordering assertions still pass (extend `FakeChatRepository` conversation fixtures in `TestFixtures.kt` if needed)

### Implementation for User Story 4

- [X] T028 [US4] Implement the read-only preview query per `data-model.md` §2 and `research.md` R-7: add `app/src/main/kotlin/com/specktest/chat/data/local/entities/ConversationWithPreview.kt` (`@Embedded` `ConversationEntity` + `@ColumnInfo(name = "last_preview") lastPreview: String?`); add `observeConversationsWithPreview()` to `app/src/main/kotlin/com/specktest/chat/data/local/ConversationDao.kt` (subquery `substr(content, 1, 200)` of the latest message with `content != ''`, ordered `updated_at DESC, id DESC`); add `lastMessagePreview: String? = null` to `app/src/main/kotlin/com/specktest/chat/domain/models/Conversation.kt`; switch `ChatRepositoryImpl.observeConversations()` in `app/src/main/kotlin/com/specktest/chat/data/repository/ChatRepositoryImpl.kt` to the new query and map the preview; no schema/version change; make T026 pass
- [X] T029 [P] [US4] Create `app/src/main/kotlin/com/specktest/chat/ui/chat/history/HistoryFormatter.kt` (`HistoryGroup`, `HistorySection`, `HistoryFormatter.group/sections/timeLabel/previewText` using `java.time`, injectable `now`/`zone`) per `data-model.md` §3; make T025 pass
- [X] T030 [US4] Extend `HistoryConversationUiModel` in `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatUiState.kt` with `preview: String = ""` (default keeps legacy constructions compiling) and populate it in the history mapping of `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatViewModel.kt` via `HistoryFormatter.previewText(conversation.lastMessagePreview)`; make T027 pass
- [X] T031 [US4] Rewrite `app/src/main/kotlin/com/specktest/chat/ui/chat/HistoryDrawer.kt` per `contracts/ui-redesign-contract.md` §1.6 and `research.md` R-9: left rounded drawer (82% width, `ChatVisualTokens.drawerShape`, `ChatVisualTokens.surface`) with `history_scrim` using `ChatVisualTokens.drawerScrim`, header title + round close button (`history_panel_close`), `history_list` with section headers from `HistoryFormatter.sections` (remember `now` per composition), rows `history_item_{id}` (single-line ellipsis title, right time label from `HistoryFormatter.timeLabel`, single-line ellipsis `HistoryConversationUiModel.preview`), current row with `ChatVisualTokens.brandContainer` background and 4dp `ChatVisualTokens.brand` left bar (tag `history_current_badge`), bottom capsule “新建会话” (`history_new_conversation` → `ChatIntent.NewConversation`), empty state `history_empty_state` + same entry, scrollable; keep scrim not covering the top bar buttons and all existing intents/callbacks (select/close) unchanged
- [X] T032 [US4] Run `./gradlew :app:testDebugUnitTest :app:assembleDebug` and verify on the emulator per `specs/007-chat-ui-redesign/quickstart.md` §3.4 with sessions across today/yesterday/earlier (grouping, summaries without raw Markdown, “暂无消息”, current highlight, switch/close/back/new behaviors, generating switch keeps stopped content); fix until green

**Checkpoint**: 历史抽屉分组、摘要、时间与强调独立可用

---

## Phase 7: User Story 5 - 浅色/深色主题与动态字号下保持一致 (Priority: P3)

**Goal**: 全部新样式在浅/深主题与 100%–200% 字体下可读、对比度达标、不重叠不截断，主题切换即时生效，键盘弹出时输入栏与胶囊可见。

**Independent Test**: 运行 token 浅/深差异与对比度测试；在模拟器两种主题 × 100/150/200% 字号下遍历对话页、欢迎页、抽屉。

### Tests for User Story 5 ⚠️

> **NOTE: Write these tests FIRST, ensure they FAIL before implementation**

- [X] T033 [P] [US5] Add failing JVM tests in `app/src/test/kotlin/com/specktest/chat/ui/theme/ThemeTokensTest.kt` for FR-003/FR-025: every color role of `BrandPalette` light differs from dark where a theme-specific value is required (`ChatVisualTokens.pageBackground`, `surface`, `outline`, `aiBubbleContainer`, `brandContainer`, `quoteBackground`, `stop`, `drawerScrim`); `ChatVisualTokens.brand`/`ChatVisualTokens.markdownHeadingColor` stay blue-dominant in both themes; `ChatVisualTokens.minTouchTarget` is ≥ 48dp and the visual sizes of circular controls (composer button 44dp, top bar buttons 38–40dp) are not larger than their click areas; `messageLineHeightMultiplier` and spacing remain ≥ FR-007 thresholds across both builds

### Implementation for User Story 5

- [X] T034 [US5] Audit and fix adaptation in `ChatTopBar.kt`, `MessageItems.kt`, `ChatComposer.kt`, `ContextStatusBar.kt`, `WelcomePanel.kt`, `HistoryDrawer.kt` and `markdown/MarkdownContent.kt` (all under `app/src/main/kotlin/com/specktest/chat/ui/`): text uses `MaterialTheme.typography` with no fixed heights or clipping `maxLines` (except single-line ellipsis titles/previews), capsule/top bar wrap or reflow at 200% font scale, click areas expanded to ≥ `ChatVisualTokens.minTouchTarget`, `imePadding` keeps `ChatComposer` and `ContextStatusBar` visible, shadows/gradients stay within the budget in `research.md` R-10; make T033 pass
- [X] T035 [US5] Run `./gradlew :app:testDebugUnitTest :app:assembleDebug` and verify on the emulator per `specs/007-chat-ui-redesign/quickstart.md` §3.5 (light/dark switch, 150%/200% font scale, keyboard, 50+ message long session responsiveness); fix defects until green

**Checkpoint**: 主题、字号、键盘与性能一致性达标

---

## Phase 8: Polish & Cross-Cutting Concerns

**Purpose**: 范围/隐私审计、全量回归、人工视觉对照与文档同步

- [X] T036 [P] Audit scope and privacy: confirm no new dependency in `gradle/libs.versions.toml`/`app/build.gradle.kts`; Room schema version still 2 with no new migration; no color literals under `app/src/main/kotlin/com/specktest/chat/ui/` except `BrandPalette.kt`/`MarkdownPalette.kt`; conversation preview/summary never logged; `ChatUiState`/`ChatIntent`/repository interfaces changed only as listed in `contracts/ui-redesign-contract.md` §5; 006 Markdown model text results and 005 context logic untouched
- [X] T037 [P] Run full verification `./gradlew :app:testDebugUnitTest :app:assembleDebug`; ensure zero test failures and no new warnings in changed files; fix all affected files
- [X] T038 Execute the remaining manual scenarios in `specs/007-chat-ui-redesign/quickstart.md` §3.6 on the emulator comparing screenshots with `/tmp/rechat-ui-mockup.html` across the six regions (top bar, messages, composer, context capsule, welcome, drawer); record and fix visual defects; confirm SC-001~SC-009 coverage
- [X] T039 [P] Update documentation in the same change: refresh `README.md` feature list and replace `screenshot/home_page.png`/`screenshot/recent_history.png` with screenshots of the new UI; update `spec.md`/`plan.md`/`tasks.md` if implementation differs from the approved design; final cleanup of unused imports/helpers and obsolete composables

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: T001 first; no code changes.
- **Foundational (Phase 2)**: T002~T007; blocks all user stories. T002 (tests) and T004 (icons) are independent; T003 depends on T002 (make tests pass); T005 depends on T003; T006 depends on T002–T005; T007 depends on T003 and T030's default field (apply the `preview` default when T030 lands; if T007 runs first, reference the existing constructor only and re-verify compile after T030).
- **US1 (Phase 3)**: depends on Foundational. T008 test first; T009 depends on T008; T010/T011/T012 depend on T003/T004 and are parallel (different files); T013 depends on T009–T012; T014 depends on T013.
- **US2 (Phase 4)**: depends on Foundational + T013 (ChatScreen assembly). T015/T016 tests parallel; T017 depends on T015; T018 depends on T017; T019 depends on T016; T020 depends on T018/T019.
- **US3 (Phase 5)**: depends on Foundational + T012/T013. T021 test first; T022 depends on T021; T023 depends on T022; T024 depends on T023.
- **US4 (Phase 6)**: depends on Foundational + T013. T025/T026/T027 tests parallel; T028 depends on T026; T029 depends on T025; T030 depends on T027/T029; T031 depends on T029/T030; T032 depends on T031. (US4 data/formatter tasks can start in parallel with US2/US3.)
- **US5 (Phase 7)**: depends on US1–US4 components existing; T033 test first; T034 depends on T033; T035 depends on T034.
- **Polish (Phase 8)**: depends on US1–US5; T036/T037/T039 parallel; T038 after T037.

### User Story Completion Order

```text
Foundational (T002–T007)
        │
        ▼
US1 P1 (T008–T014)  ← MVP
        │
        ├──────────► US2 P2 (T015–T020) ──┐
        ├──────────► US3 P2 (T021–T024) ──┼──► US5 P3 (T033–T035) ──► Polish (T036–T039)
        └──────────► US4 P3 (T025–T032) ──┘
```

### Parallel Execution Examples

- **Foundational**: T002 (`ThemeTokensTest`) and T004 (`ChatIcons.kt`/`BrandMark.kt`) in parallel; then T003 → T005 → T006.
- **US1**: T010 (`ChatTopBar.kt`), T011 (`MessageItems.kt`), T012 (`ChatComposer.kt`) in parallel after T003/T004/T009; T013 integrates them in `ChatScreen.kt`.
- **US2/US3/US4**: after T013, US2 (`ContextStatusBar.kt` + `MarkdownContent.kt`), US3 (`WelcomePanel.kt` + `SuggestedPrompts.kt`) and the US4 data/formatter tasks (T025–T030) touch different files and can proceed in parallel; `ChatScreen.kt` edits (T023) and `HistoryDrawer.kt` (T031) should be serialized with other `ChatScreen.kt` changes.
- **US4 tests**: T025 (`HistoryFormatterTest.kt`), T026 (`ChatRepositoryImplTest.kt` + `TestFixtures.kt`), T027 (`ChatHistoryViewModelTest.kt`) in parallel (T026/T027 both touch `TestFixtures.kt` — coordinate that one file).

## Implementation Strategy

- **MVP first**: complete Setup + Foundational + US1 (T001–T014) to deliver the new brand palette, top bar, message cards/bubbles, floating composer and three-state send/stop button on the chat page; stop and validate on the emulator before continuing.
- **Incremental delivery**: US2 (context capsule + Markdown typography) → US3 (welcome page) → US4 (history drawer + preview data) → US5 (theme/font/keyboard consistency) → Polish. Each story starts with failing JVM tests and ends with a build + emulator checkpoint.
- **Testing first**: per constitution v2.0.0, write failing JVM unit tests before implementation; keep all existing JVM tests green as regression gates; verify visual fidelity manually against `/tmp/rechat-ui-mockup.html`. No device-side automated tests are added or run.
- **Compatibility**: no dependency/schema/network changes; behavior, Intents and persistence unchanged; only the read-only preview query and defaulted model fields are added.
