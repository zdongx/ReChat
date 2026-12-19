# Tasks: 聊天页面视觉样式升级

**Input**: Design documents from `/specs/002-chat-visual-style/`

**Prerequisites**: plan.md (required), spec.md (required for user stories), research.md, data-model.md, contracts/

**Tests**: 必须包含。项目宪法 II（测试优先，不可协商）与 `spec.md` FR-020 要求先编写失败的
token/对比度/视觉状态/界面/无障碍测试，再实现生产代码；现有 48 个单元测试与 10 个仪器化测试
必须保持通过且行为断言不被修改。

**Organization**: Tasks are grouped by user story to enable independent implementation and testing of each story.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: Can run in parallel (different files, no dependencies)
- **[Story]**: Which user story this task belongs to (e.g., US1, US2, US3)
- Include exact file paths in descriptions

## Path Conventions

- Android 单模块应用：源码位于 `app/src/main/kotlin/com/specktest/chat/`，JVM 单元测试位于
  `app/src/test/kotlin/com/specktest/chat/`，仪器化测试位于
  `app/src/androidTest/kotlin/com/specktest/chat/`。
- 视觉 Token 与视觉状态约束以 `specs/002-chat-visual-style/data-model.md` 为准，任务中通过
  `ChatVisualTokens.<field>` / `MessageVisualState.<state>` 显式引用。
- 呈现规则以 `specs/002-chat-visual-style/contracts/visual-contract.md` 为准；行为语义以
  `specs/001-multi-turn-chat/contracts/ui-contract.md` 与现有测试为准，不得修改。
- 本特性不修改 `data/**`、`domain/**`、`di/**`、`ChatViewModel.kt`、`ChatIntent.kt`、
  `ConversationListViewModel.kt`、`ConversationListIntent.kt`、`AppNavHost.kt`、依赖版本与
  `local.properties`。

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: 变更前基线确认与范围对齐

- [X] T01 Run baseline verification before visual changes: execute `./gradlew :app:testDebugUnitTest` and (when an emulator/device is available) `./gradlew :app:connectedDebugAndroidTest` to confirm the existing 48 unit tests and 10 instrumented tests pass; review current UI files `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt`, `app/src/main/kotlin/com/specktest/chat/ui/conversations/ConversationListScreen.kt`, `app/src/main/kotlin/com/specktest/chat/ui/theme/Theme.kt` against `specs/002-chat-visual-style/contracts/visual-contract.md`

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: 主题 Token 基础设施、视觉状态派生与共享空态组件 — 所有用户故事依赖

**⚠️ CRITICAL**: No user story work can begin until this phase is complete

- [X] T02 [P] Write failing JVM tests in `app/src/test/kotlin/com/specktest/chat/ui/theme/ThemeTokensTest.kt` covering `data-model.md` §1: all color token role mappings in light/dark schemes, WCAG contrast thresholds (normal text ≥ 4.5:1; large/non-text ≥ 3:1), geometry token values (`bubbleShape` 16dp、`inputShape` 24dp、`messageVerticalSpacing` 8dp、`bubbleMaxWidthFraction` 0.8f、`minTouchTarget` 48dp), and a source scan asserting zero hardcoded color literals in `app/src/main/kotlin/com/specktest/chat/ui/`
- [X] T03 [P] Write failing JVM tests in `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatVisualStateTest.kt` covering `data-model.md` §2.1: derive `MessageVisualState.SENDING` for `GENERATING` with empty content, `MessageVisualState.STREAMING` for `GENERATING` with non-empty content, and map `MessageVisualState.COMPLETED`、`MessageVisualState.STOPPED`、`MessageVisualState.FAILED`、`MessageVisualState.INTERRUPTED` correctly; user messages are not given assistant visual states
- [X] T04 Implement `app/src/main/kotlin/com/specktest/chat/ui/theme/ChatVisualTokens.kt` defining immutable `ChatVisualTokens` and `LocalChatVisualTokens` per `data-model.md`: color fields `ChatVisualTokens.pageBackground`、`ChatVisualTokens.topBarContainer`、`ChatVisualTokens.topBarContent`、`ChatVisualTokens.userBubbleContainer`、`ChatVisualTokens.userBubbleContent`、`ChatVisualTokens.aiBubbleContainer`、`ChatVisualTokens.aiBubbleContent`、`ChatVisualTokens.statusContent`、`ChatVisualTokens.errorContent`、`ChatVisualTokens.errorActionContent`、`ChatVisualTokens.emptyStateContent`、`ChatVisualTokens.inputContainer`、`ChatVisualTokens.inputContent`、`ChatVisualTokens.inputPlaceholder`、`ChatVisualTokens.inputOutline`、`ChatVisualTokens.loadingIndicator`; geometry fields `ChatVisualTokens.bubbleShape`、`ChatVisualTokens.inputShape`、`ChatVisualTokens.messageVerticalSpacing`、`ChatVisualTokens.bubbleMaxWidthFraction`、`ChatVisualTokens.listContentPadding`、`ChatVisualTokens.statusRowSpacing`、`ChatVisualTokens.minTouchTarget`
- [X] T05 Update `app/src/main/kotlin/com/specktest/chat/ui/theme/Theme.kt` so `SpeckTestTheme(darkTheme = isSystemInDarkTheme(), content)` builds `ChatVisualTokens` from `MaterialTheme.colorScheme` for light/dark schemes and provides it via `LocalChatVisualTokens` per `data-model.md` §1.1 and `research.md` D1; preserve existing theme signature and system-theme following (constraints: `data-model.md` `ChatVisualTokens.pageBackground` through `ChatVisualTokens.loadingIndicator`)
- [X] T06 Implement `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatVisualState.kt` with pure mapping from `MessageUiModel` to `MessageVisualState` per `data-model.md` §2.1 (`MessageVisualState.SENDING`、`MessageVisualState.STREAMING`、`MessageVisualState.COMPLETED`、`MessageVisualState.STOPPED`、`MessageVisualState.FAILED`、`MessageVisualState.INTERRUPTED`); make T003 pass
- [X] T07 Create shared empty-state composable `app/src/main/kotlin/com/specktest/chat/ui/components/EmptyState.kt` using `LocalChatVisualTokens.current.emptyStateContent` and `MaterialTheme.typography` with centered layout and optional testTag parameter (constraints: `data-model.md` `ChatVisualTokens.emptyStateContent`)
- [X] T08 Run `./gradlew :app:testDebugUnitTest` for `app/src/test/kotlin/com/specktest/chat/ui/theme/ThemeTokensTest.kt` and `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatVisualStateTest.kt`; fix `ChatVisualTokens.kt`、`Theme.kt`、`ChatVisualState.kt` until both pass (depends on T002–T007)

**Checkpoint**: Foundation ready — token infrastructure, visual state mapping and shared empty state are available

---

## Phase 3: User Story 1 - 对话页核心视觉样式 (Priority: P1) 🎯 MVP

**Goal**: 对话页气泡、输入栏、顶部栏与页面背景符合 Material 3 视觉规范（用户右对齐主色气泡、AI 左对齐表面色气泡、16dp 圆角、8dp 间距、圆角多行输入框与发送/停止按钮）。

**Independent Test**: 在已有用户与 AI 消息的会话中，检查气泡对齐/背景/圆角/间距、长文本换行、圆角多行输入框与发送/停止按钮，并确认现有对话行为与测试保持通过。

### Tests for User Story 1 ⚠️

> **NOTE: Write these tests FIRST, ensure they FAIL before implementation**

- [X] T09 [P] [US1] Add failing instrumented tests in `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatVisualStyleTest.kt` for US1: seeded user/AI messages render `message_bubble_{id}` containers with user bubble right-aligned and AI bubble left-aligned within `message_list` bounds; long content stays within list width; `chat_input` accepts multi-line input and preserves all text; `发送`/`停止` actions remain available and existing visible labels/tags (`chat_input`、`message_list`) are preserved

### Implementation for User Story 1

- [X] T10 [US1] Update bubble rendering in `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt` per `contracts/visual-contract.md` §3 and `data-model.md`: user bubbles right-aligned with `ChatVisualTokens.userBubbleContainer`/`ChatVisualTokens.userBubbleContent`, AI bubbles left-aligned with `ChatVisualTokens.aiBubbleContainer`/`ChatVisualTokens.aiBubbleContent`, both using `ChatVisualTokens.bubbleShape` (16dp); list uses `ChatVisualTokens.messageVerticalSpacing` (8dp), `ChatVisualTokens.listContentPadding` (12dp), and enforces `ChatVisualTokens.bubbleMaxWidthFraction` (80%) with wrapping for long text; add `message_bubble_{id}` test tags
- [X] T11 [US1] Update input bar, top bar and page background in `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt` per `contracts/visual-contract.md` §3: Scaffold uses `ChatVisualTokens.pageBackground`; TopAppBar uses `ChatVisualTokens.topBarContainer`/`ChatVisualTokens.topBarContent` with single-line ellipsis title; `OutlinedTextField` uses `ChatVisualTokens.inputShape` (24dp)、`ChatVisualTokens.inputContainer`、`ChatVisualTokens.inputContent`、`ChatVisualTokens.inputPlaceholder`、`ChatVisualTokens.inputOutline`, keeps multiline `maxLines = 4` and `chat_input` tag; send/stop buttons meet `ChatVisualTokens.minTouchTarget` (48dp) and preserve `发送`/`停止` behavior
- [X] T12 [US1] Run `./gradlew :app:testDebugUnitTest :app:connectedDebugAndroidTest` (with emulator/device) focusing on `ChatVisualStyleTest.kt` and existing `ChatScreenTest.kt`/unit tests; fix `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt` until US1 tests and existing regressions pass

**Checkpoint**: User Story 1 core chat visuals work independently

---

## Phase 4: User Story 2 - 全状态视觉统一 (Priority: P2)

**Goal**: 空态、加载态、发送中、流式中、已停止、失败、已中断、长消息与多轮对话在统一 Material 3 样式下呈现，状态可区分且视觉稳定。

**Independent Test**: 在模拟器或 Compose UI 测试中分别触发空态、加载、发送中、流式、停止、失败、中断、长消息与多轮场景，验证各状态锚点、文案、样式 token 与几何规则一致且不破坏既有行为。

### Tests for User Story 2 ⚠️

- [X] T13 [US2] Add failing instrumented tests in `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatVisualStyleTest.kt` for US2: loading (`chat_loading` + “加载中” semantics), chat empty state (`chat_empty_state` + “还没有消息，输入内容开始对话”), sending (`send_indicator` + “发送中…” without empty bubble decoration), streaming (“生成中…” + appended content + stop button), stopped (“已停止”, no retry), failed (“生成失败，点击重试” + “重试”), interrupted (“生成已中断，点击重试” + “重试”), long message/unbroken text bounds within list width, and multi-turn alignment/spacing consistency

### Implementation for User Story 2

- [X] T14 [US2] Update loading and chat empty states in `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt` per `contracts/visual-contract.md` §4.1 and `data-model.md` §2.2: loading container testTag `chat_loading` with `CircularProgressIndicator` using `ChatVisualTokens.loadingIndicator` and “加载中” semantics; empty state uses `EmptyState` from `app/src/main/kotlin/com/specktest/chat/ui/components/EmptyState.kt` with testTag `chat_empty_state` and copy “还没有消息，输入内容开始对话”; make loading/empty assertions pass
- [X] T15 [US2] Update message state presentation in `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt` per `contracts/visual-contract.md` §4.2 and `data-model.md` §2.1 using `MessageVisualState`: SENDING shows `send_indicator` + “发送中…” without empty bubble; STREAMING shows “生成中…”; COMPLETED shows no status; STOPPED shows “已停止” (`ChatVisualTokens.statusContent`); FAILED shows “生成失败，点击重试” (`ChatVisualTokens.errorContent`) + retry (`ChatVisualTokens.errorActionContent`); INTERRUPTED shows “生成已中断，点击重试” + retry; preserve existing retry/stop behavior, visible texts, and `ChatVisualTokens.statusRowSpacing`; make T013 pass
- [X] T16 [US2] Run `./gradlew :app:testDebugUnitTest :app:connectedDebugAndroidTest` focusing on `ChatVisualStyleTest.kt` long-message/multi-turn/US2 tests and existing UI tests; fix `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt` and `app/src/main/kotlin/com/specktest/chat/ui/components/EmptyState.kt` until all pass

**Checkpoint**: All chat page states are visually unified and independently testable

---

## Phase 5: User Story 3 - 浅色/深色主题与主题 Token (Priority: P2)

**Goal**: 浅色/深色主题即时切换、全部颜色来自主题 token、零硬编码颜色且对比度满足可访问性阈值。

**Independent Test**: 切换 `darkTheme`/系统深浅色主题并读取主题 token，比较浅色与深色 token 映射、对比度测试与界面状态保持情况。

### Tests for User Story 3 ⚠️

- [X] T17 [US3] Add theme-switching tests to `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatVisualStyleTest.kt` (and verify `ThemeTokensTest.kt` contrast cases): render `SpeckTestTheme(darkTheme = false/true)` around `ChatScreen`, capture `LocalChatVisualTokens.current` for both themes, assert light/dark token sets match `lightColorScheme()`/`darkColorScheme()` role mappings and differ appropriately, and assert existing messages/generation state remain intact across recomposition

### Implementation for User Story 3

- [X] T18 [US3] Harden theme/token mapping and remove any remaining hardcoded color usage in `app/src/main/kotlin/com/specktest/chat/ui/theme/ChatVisualTokens.kt`, `app/src/main/kotlin/com/specktest/chat/ui/theme/Theme.kt`, and `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt` per `data-model.md` §1.1 (adjust token role fallbacks for any contrast failure such as `ChatVisualTokens.emptyStateContent`/`ChatVisualTokens.statusContent`/`ChatVisualTokens.inputPlaceholder`; ensure `SpeckTestTheme` recomputes tokens on theme change); make T017, `ThemeTokensTest.kt` and the no-hardcoded-color source scan pass
- [X] T19 [US3] Verify theme/contrast tests and existing tests by running `./gradlew :app:testDebugUnitTest :app:connectedDebugAndroidTest`; fix `app/src/main/kotlin/com/specktest/chat/ui/theme/Theme.kt`/`ChatVisualTokens.kt`/`ChatScreen.kt` as needed

**Checkpoint**: Light/dark themes, token management and contrast pass independently

---

## Phase 6: User Story 4 - 无障碍与系统动态字号 (Priority: P2)

**Goal**: TalkBack 可完整操作与理解界面；100%–200% 系统动态字号下布局自适应、关键内容不截断/不重叠，触控目标 ≥ 48dp。

**Independent Test**: 在 Compose 无障碍测试与模拟器 TalkBack/字体缩放下验证语义标签、角色、触控目标、消息朗读与 200% 字体布局/操作。

### Tests for User Story 4 ⚠️

- [X] T20 [P] [US4] Add failing instrumented tests in `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatAccessibilityTest.kt`: interactive controls expose accessible names + button/input roles and `boundsInRoot` ≥ 48dp; message semantics distinguish user vs AI content and status; loading/sending progress exposes text semantics; retry/stop controls are focusable; wrapping content in `CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 100f/1.5f/2f))` keeps empty/streaming/failed/long/multi-turn key text and actions present, clickable and within screen bounds

### Implementation for User Story 4

- [X] T21 [US4] Add accessibility semantics in `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt`, `app/src/main/kotlin/com/specktest/chat/ui/components/EmptyState.kt` and `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatVisualState.kt`: message content descriptions with sender (“用户消息：…”, “AI 消息：…”) plus AI status semantics, progress descriptions “加载中”/“发送中”, button roles/names for 返回/发送/停止/重试/新建会话, touch targets using `ChatVisualTokens.minTouchTarget` (48dp), without clearing child text semantics or changing existing visible texts/testTags; make T020 semantic assertions pass
- [X] T22 [US4] Adjust layout for dynamic font scaling in `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt` and `app/src/main/kotlin/com/specktest/chat/ui/components/EmptyState.kt`: use `MaterialTheme.typography` styles, remove fixed heights/truncating maxLines except top-bar title single-line ellipsis, keep multiline input, allow status/error rows and buttons to wrap/reflow, preserve 8dp message spacing and 48dp `ChatVisualTokens.minTouchTarget`; make T020 fontScale assertions pass
- [X] T23 [US4] Run `./gradlew :app:connectedDebugAndroidTest` focusing on `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatAccessibilityTest.kt` and existing `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatScreenTest.kt`/`ConversationListScreenTest.kt`; fix `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt`, `app/src/main/kotlin/com/specktest/chat/ui/components/EmptyState.kt`, and `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatVisualState.kt` accessibility or font-scale regressions until all pass

**Checkpoint**: TalkBack semantics and 100%–200% dynamic font behavior are usable and tested

---

## Phase 7: User Story 5 - 会话列表视觉语言一致 (Priority: P3)

**Goal**: 会话列表页与对话页共享同一套背景、顶部栏、空态与 Material 3 视觉语言，行为与文案保持不变。

**Independent Test**: 查看会话列表页在浅色/深色下的顶部栏、背景、空态与列表项，并验证新建/打开会话行为、空态文案与“无登录/语音/图片入口”保持不变。

### Tests for User Story 5 ⚠️

- [X] T24 [P] [US5] Add failing instrumented tests in `app/src/androidTest/kotlin/com/specktest/chat/ui/ConversationListVisualTest.kt`: empty list shows shared `EmptyState` with `conversation_empty_state` and existing copy “还没有会话，点击“新建会话”开始对话”; `new_conversation_button` and existing title/click behavior remain; no login/register/voice/image entries; titles render with single-line ellipsis behavior where applicable

### Implementation for User Story 5

- [X] T25 [US5] Update `app/src/main/kotlin/com/specktest/chat/ui/conversations/ConversationListScreen.kt` per `contracts/visual-contract.md` §4.1 and `data-model.md` §2.2: Scaffold uses `ChatVisualTokens.pageBackground`; TopAppBar uses `ChatVisualTokens.topBarContainer`/`ChatVisualTokens.topBarContent`; empty list reuses `EmptyState` from `app/src/main/kotlin/com/specktest/chat/ui/components/EmptyState.kt` with testTag `conversation_empty_state` and existing copy; Material 3 `ListItem` typography/colors with title single-line ellipsis; buttons meet `ChatVisualTokens.minTouchTarget`; preserve all intents, navigation, texts and `new_conversation_button` testTag; make T024 pass
- [X] T26 [US5] Run `./gradlew :app:connectedDebugAndroidTest` focusing on `app/src/androidTest/kotlin/com/specktest/chat/ui/ConversationListVisualTest.kt` and existing `app/src/androidTest/kotlin/com/specktest/chat/ui/ConversationListScreenTest.kt`, plus `./gradlew :app:testDebugUnitTest` no-hardcoded-color scan; fix `app/src/main/kotlin/com/specktest/chat/ui/conversations/ConversationListScreen.kt` until all pass

**Checkpoint**: Conversation list and chat pages share consistent Material 3 styling without behavior changes

---

## Phase 8: Polish & Cross-Cutting Concerns

**Purpose**: 端到端截图/可访问性人工验收、回归范围审计与全量验证

- [ ] T27 Execute light/dark screenshot comparison per `specs/002-chat-visual-style/quickstart.md` §3.2 using synthetic content for empty/loading/sending/streaming/failed/stopped/interrupted/long/multi-turn states; verify token/geometry rules against `specs/002-chat-visual-style/contracts/visual-contract.md` and fix visual defects in `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt`/`ui/conversations/ConversationListScreen.kt` if found
- [ ] T28 Execute manual TalkBack traversal and font-scale 100%/150%/200% validation per `specs/002-chat-visual-style/quickstart.md` §3.3–§3.4; fix any accessibility/layout defects in `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt`/`ui/components/EmptyState.kt`
- [ ] T29 Verify scope and behavior invariants: confirm `git status`/diff does not modify protected files (`app/src/main/kotlin/com/specktest/chat/data/**`, `domain/**`, `di/**`, `ChatViewModel.kt`, `ChatIntent.kt`, `ConversationListViewModel.kt`, `ConversationListIntent.kt`, `ui/navigation/AppNavHost.kt`, `gradle/libs.versions.toml`, `app/build.gradle.kts`, `local.properties`); confirm existing 48 unit tests and 10 instrumented tests remain unmodified/passing (see `specs/002-chat-visual-style/plan.md` §Research D10 and test dirs)
- [ ] T30 Run full verification `./gradlew :app:testDebugUnitTest :app:connectedDebugAndroidTest :app:assembleDebug` and complete the `specs/002-chat-visual-style/quickstart.md` checklist; fix remaining failures in `app/src/main`, `app/src/test`, `app/src/androidTest`

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: T001 no dependencies — run first to capture baseline
- **Foundational (Phase 2)**: T002–T008 depend on T001 — BLOCKS all user stories
  - T002/T003 (tests) written first; T004/T005/T006/T007 implement; T008 verifies
- **User Stories (Phase 3+)**:
  - US1 (P1) depends on Foundational (T002–T008)
  - US2 (P2) depends on US1 (extends `ChatScreen.kt`)
  - US3 (P2) depends on Foundational + US1/US2 theme usage (tests T017 before hardening T018)
  - US4 (P2) depends on US1 + US2 (`ChatScreen.kt` and `EmptyState.kt` present)
  - US5 (P3) depends on Foundational + empty state component; independent of US2–US4 UI states
  - Recommended execution: US1 → US2 → US3 → US4 → US5 → Polish
- **Polish (Phase 8)**: T027–T030 depend on all desired user stories complete

### User Story Dependencies

- **User Story 1 (P1)**: Starts after Foundational — no dependencies on other stories
- **User Story 2 (P2)**: Starts after US1 — extends `ChatScreen.kt`
- **User Story 3 (P2)**: Starts after US1/US2 — validates/hardens theme tokens
- **User Story 4 (P2)**: Starts after US1/US2 — adds semantics and font-scale-safe layout
- **User Story 5 (P3)**: Can start after Foundational; uses shared `EmptyState`; independent of chat states

### Within Each User Story

- Tests MUST be written and FAIL before implementation (constitution II)
- Token/visual-state foundations before UI usage
- Implementation before verification task
- Story complete before moving to next priority

### Parallel Opportunities

- Foundational tests T002 and T003 (different files) are `[P]`
- US1 test T009 (`ChatVisualStyleTest.kt`), US4 test T020 (`ChatAccessibilityTest.kt`),
  US5 test T024 (`ConversationListVisualTest.kt`) are different files; within their respective
  phases they are marked `[P]` where no same-file dependency exists
- Story phases are recommended sequential because US2–US4 edit `ChatScreen.kt` and US5 edits
  `ConversationListScreen.kt`; parallel teams can split US5 (ConversationList files) from the
  chat screen work after Foundational completes

---

## Parallel Example: Foundational tests

```bash
# Author both failing JVM test files in parallel:
Task: "Write ThemeTokensTest.kt token/contrast/no-hardcoded-color tests"
Task: "Write ChatVisualStateTest.kt visual state derivation tests"
```

---

## Implementation Strategy

### MVP First (User Story 1 Only)

1. Complete Phase 1: Setup (baseline verification)
2. Complete Phase 2: Foundational (tokens, theme provider, visual state, EmptyState)
3. Complete Phase 3: User Story 1
4. **STOP and VALIDATE**: run US1 instrumented tests and existing tests; inspect bubble/input/top bar visuals

### Incremental Delivery

1. Foundational → token infrastructure ready
2. US1 → Core bubble/input/top bar visuals
3. US2 → All chat states unified (empty/loading/sending/streaming/failed/stopped/interrupted/long/multi-turn)
4. US3 → Theme hardening + contrast + zero hardcoded colors
5. US4 → TalkBack semantics + dynamic font 100%–200% + 48dp touch targets
6. US5 → Conversation list consistency
7. Polish → Light/dark screenshots, manual accessibility validation, regression audit, full verification

### Parallel Team Strategy

1. Team completes Setup + Foundational together
2. Once Foundational is done:
   - Developer A: US1 → US2 → US3 → US4 (`ChatScreen.kt` ownership)
   - Developer B: US5 (`ConversationListScreen.kt`, `ConversationListVisualTest.kt`) after T007
3. Tests for different story files can be authored in parallel; edits to shared
   `ChatScreen.kt`/`ChatVisualTokens.kt`/`Theme.kt` must be sequential

---

## Notes

- [P] tasks = different files, no dependencies on incomplete tasks
- [Story] label maps task to specific user story for traceability
- All tasks include exact file paths; constrained fields cite `data-model.md` with exact `ChatVisualTokens.<field>` / `MessageVisualState.<state>` names
- Tests must be observed failing before implementation; existing tests are regression gates and must not have behavior assertions weakened
- Commit after each task or logical group; Spec Kit artifacts stay in sync with code changes
- Stop at any checkpoint to validate story independently
