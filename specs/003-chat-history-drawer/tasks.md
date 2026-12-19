# Tasks: 对话页内嵌历史会话侧边面板

**Input**: Design documents from `/specs/003-chat-history-drawer/`

**Prerequisites**: plan.md (required), spec.md (required for user stories), research.md, data-model.md, contracts/

**Tests**: 必须包含。项目宪法 II（测试优先，不可协商）要求先编写失败的 ViewModel/仪器化测试，
再实现生产代码；现有对话行为、动态字号与对比度测试必须保持通过（`spec.md` FR-023/SC-011）。
依据 2026-12-19 澄清，不含 TalkBack/无障碍语义新要求，并清理冲突的旧 TalkBack 测试。

**Organization**: Tasks are grouped by user story to enable independent implementation and testing of each story.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: Can run in parallel (different files, no dependencies)
- **[Story]**: Which user story this task belongs to (e.g., US1, US2, US3)
- Include exact file paths in descriptions

## Path Conventions

- Android 单模块应用：源码位于 `app/src/main/kotlin/com/specktest/chat/`，JVM 单元测试位于
  `app/src/test/kotlin/com/specktest/chat/`，仪器化测试位于
  `app/src/androidTest/kotlin/com/specktest/chat/`。
- 状态字段与转换以 `specs/003-chat-history-drawer/data-model.md` 为准，任务中通过
  `ChatUiState.<field>` / `HistoryConversationUiModel.<field>` 显式引用。
- 交互与测试锚点以 `specs/003-chat-history-drawer/contracts/ui-history-contract.md` 为准；
  既有消息行为以 `specs/001-multi-turn-chat/contracts/ui-contract.md` 为准，不得修改。
- 本特性不修改 `app/src/main/kotlin/com/specktest/chat/data/**`、`domain/**`、`di/**`、
  模型/网络层、Room schema、DataStore key、`local.properties` 与依赖版本。

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: 变更前基线确认与清理范围对齐

- [ ] T001 Run baseline verification before changes: execute `./gradlew :app:testDebugUnitTest` and (when an emulator/device is available) `./gradlew :app:connectedDebugAndroidTest` to confirm existing tests pass; review `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt`, `ChatViewModel.kt`, `ChatUiState.kt`, `ChatIntent.kt`, `ui/navigation/AppNavHost.kt`, `ui/conversations/` and the cleanup list in `specs/003-chat-history-drawer/research.md` D8

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: 历史面板状态模型/Intent 基础、TalkBack 清理与既有测试基线

**⚠️ CRITICAL**: No user story work can begin until this phase is complete

- [X] T002 [P] Write failing JVM tests in `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatHistoryViewModelTest.kt` for foundational history state per `data-model.md`: `ChatUiState.isHistoryOpen` defaults false and `ChatUiState.historyConversations` empty before load; `observeConversations()` maps to `HistoryConversationUiModel.id`、`HistoryConversationUiModel.title`、`HistoryConversationUiModel.updatedAt` preserving source order; `ToggleHistory`/`CloseHistory` change only `ChatUiState.isHistoryOpen` while preserving `ChatUiState.conversationId`, `ChatUiState.inputText`, `ChatUiState.messages`, `ChatUiState.isGenerating`
- [ ] T003 [P] Clean up TalkBack-only implementation/tests per 2026-12-19 clarification (`research.md` D8): remove `accessibilityDescription()` from `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatVisualState.kt`; remove `contentDescription` semantics modifiers from `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt`; remove accessibility-description tests from `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatVisualStateTest.kt`; remove `contentDescription` assertions from `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatVisualStyleTest.kt` (assert tags/text instead); delete `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatAccessibilityTest.kt`; keep dynamic font/contrast tests intact
- [X] T004 Implement foundational history state and intents: update `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatUiState.kt` with `HistoryConversationUiModel` and fields per `data-model.md` (`ChatUiState.isHistoryOpen`, `ChatUiState.historyConversations`, `HistoryConversationUiModel.id`, `HistoryConversationUiModel.title`, `HistoryConversationUiModel.updatedAt`), update `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatIntent.kt` with `ToggleHistory`/`CloseHistory`/`SelectConversation`/`NewConversation`, and update `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatViewModel.kt` to collect `repository.observeConversations()` and implement `ToggleHistory`/`CloseHistory` only (select/new no-op placeholders until US2/US3), preserving `ChatUiState.conversationId`, `ChatUiState.inputText`, `ChatUiState.messages`, `ChatUiState.isGenerating`, `ChatUiState.isLoaded`, `ChatUiState.title` per `data-model.md`; make T002 pass
- [X] T005 Run `./gradlew :app:testDebugUnitTest` for `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatHistoryViewModelTest.kt` and existing unit tests; fix `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatUiState.kt`, `ChatIntent.kt`, `ChatViewModel.kt` until foundational tests pass

**Checkpoint**: History state, intents and list mapping foundation ready

---

## Phase 3: User Story 1 - 左上角历史按钮与当前页左侧历史面板 (Priority: P1) 🎯 MVP

**Goal**: 对话页左上角提供“历史会话”按钮，点击在当前页左侧展开历史面板（不跳转独立页），
展示按最近更新排序的会话并标识当前会话，可通过按钮/关闭入口/遮罩/返回键收起且不影响当前会话。

**Independent Test**: 在已有当前会话与历史会话的对话页点击左上角按钮，验证左侧面板出现、列表
顺序与当前会话标识正确、无页面跳转；关闭面板后当前消息/输入/生成保持不变；空历史显示空态。

### Tests for User Story 1 ⚠️

> **NOTE: Write these tests FIRST, ensure they FAIL before implementation**

- [X] T006 [P] [US1] Add failing instrumented tests in `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatHistoryDrawerTest.kt` for US1: `history_button` visible with text “历史会话”; click opens `history_panel` inside current ChatScreen without route/page change; `history_item_{id}` shows conversations in `updatedAt` order and `history_current_badge` marks current; closing via history button toggle, `history_panel_close`, `history_scrim` preserves current messages/input/generation; empty history shows `history_empty_state` with “还没有历史会话”

### Implementation for User Story 1

- [X] T007 [P] [US1] Create `app/src/main/kotlin/com/specktest/chat/ui/chat/HistoryDrawer.kt` overlay composable (rendered below top bar by ChatScreen) per `contracts/ui-history-contract.md` §2 and `data-model.md`: header “历史会话” + `history_panel_close`, `history_panel`, `history_scrim`, `LazyColumn` rows `history_item_{id}` with single-line ellipsis titles from `HistoryConversationUiModel.id`/`HistoryConversationUiModel.title`/`HistoryConversationUiModel.updatedAt`, current highlight/`history_current_badge` comparing with `ChatUiState.conversationId`, `history_empty_state` via shared `EmptyState`; callbacks `onSelectConversation`/`onClose`; colors exclusively from `ChatVisualTokens`/`MaterialTheme.colorScheme` tokens (no hardcoded color literals)
- [X] T008 [US1] Update `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt`: replace top bar navigationIcon “返回” with left “历史会话” button (`history_button`, `ChatIntent.ToggleHistory`), render `HistoryDrawer` overlay in the content area below `TopAppBar` when `ChatUiState.isHistoryOpen`, wire `history_scrim`/`history_panel_close` to `ChatIntent.CloseHistory`, add `BackHandler(enabled = state.isHistoryOpen)` closing history, keep existing message/input/status UI and testTags; change `ChatScreen` signature to `ChatScreen(viewModel, conversationId)` and update call sites in `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatScreenTest.kt` and `ChatVisualStyleTest.kt`; make T006 pass
- [ ] T009 [US1] Run `./gradlew :app:testDebugUnitTest :app:connectedDebugAndroidTest` focusing `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatHistoryDrawerTest.kt` US1 cases and existing chat tests; fix `HistoryDrawer.kt`/`ChatScreen.kt` until all pass

**Checkpoint**: History button and in-page left panel work independently

---

## Phase 4: User Story 2 - 在左侧面板中切换会话 (Priority: P2)

**Goal**: 在历史面板点击其他会话切换当前对话页消息与上下文并关闭面板，无页面跳转；
点击当前会话仅关闭面板；生成中切换停止原生成并保留“已停止”。

**Independent Test**: 准备两个有消息的会话，在 A 打开面板点击 B，验证同页切换 B 消息、面板关闭、
活跃会话更新、A 消息保留、上下文隔离；生成中切换保留 A 为已停止且 B 不受影响；点击当前会话
仅关闭面板且不停止生成。

### Tests for User Story 2 ⚠️

- [X] T010 [P] [US2] Add failing JVM tests to `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatHistoryViewModelTest.kt` for US2: `SelectConversation(currentId)` closes `ChatUiState.isHistoryOpen` without stopping generation/reloading; `SelectConversation(otherId)` closes panel, stops active generation (repository stopGeneration called with partial; status becomes `STOPPED`/empty placeholder removed per existing), cancels old observation/context isolation, switches `ChatUiState.conversationId`/`ChatUiState.messages`/title to target, persists active conversation, clears `ChatUiState.inputText`; target unaffected; missing target keeps current conversation (`data-model.md` fields `ChatUiState.isHistoryOpen`, `ChatUiState.conversationId`, `ChatUiState.inputText`, `ChatUiState.messages`, `ChatUiState.isGenerating`)
- [X] T011 [P] [US2] Add failing instrumented tests to `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatHistoryDrawerTest.kt` for US2: clicking non-current `history_item_{id}` loads target messages in same page and closes panel; clicking current row closes panel preserving content; opening/closing panel while streaming keeps generation/content progressing; switching during streaming stops original and preserves partial as “已停止”, target normal

### Implementation for User Story 2

- [X] T012 [US2] Implement conversation switching in `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatViewModel.kt` for `SelectConversation(conversationId)` per `data-model.md` §3–§4 and `contracts/ui-history-contract.md` §3: current id → close only; other → close panel, stop active generation via existing stop logic, cancel old observation jobs, reset snapshot/streaming buffer, set new `ChatUiState.conversationId`, persist active conversation, subscribe to target, clear `ChatUiState.inputText`, sync; serialize switch/new/load with a `Mutex`; handle missing/failed target by keeping current state and logging redacted error; make T010 pass
- [ ] T013 [US2] Wire `HistoryDrawer.kt`/`ChatScreen.kt` row selection to `ChatIntent.SelectConversation(id)` and run tests focusing `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatHistoryDrawerTest.kt` US2 and existing behavior tests; fix `ChatViewModel.kt`/`HistoryDrawer.kt`/`ChatScreen.kt` until all pass

**Checkpoint**: History switching works with context isolation and generation safety

---

## Phase 5: User Story 3 - 右上角新建会话按钮 (Priority: P2)

**Goal**: 对话页右上角提供“新建会话”按钮，点击在当前页创建并切换到空白新会话，原会话保留在历史
列表，生成中新建会停止原生成并保留“已停止”，面板展开时点击会收起面板并新建。

**Independent Test**: 在已有会话的对话页点击右上角“新建会话”，验证页面切到空白新会话、
历史列表顶部出现新会话并标记当前、原会话保留；面板展开时点击同样生效；连续点击创建多会话；
生成中新建保留原会话部分回复为已停止。

### Tests for User Story 3 ⚠️

- [X] T014 [P] [US3] Add failing JVM tests to `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatHistoryViewModelTest.kt` for US3: `NewConversation` closes `ChatUiState.isHistoryOpen`, stops active generation preserving partial `STOPPED`, creates conversation, persists active, switches to new empty conversation, clears input, updates `ChatUiState.historyConversations` with new conversation first/current and old retained; repeated `NewConversation` creates distinct conversations sequentially; creation failure keeps current conversation
- [X] T015 [P] [US3] Add failing instrumented tests to `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatHistoryDrawerTest.kt` for US3: top-right `new_conversation_button` visible “新建会话”; click creates/switches to `chat_empty_state`; opening panel shows new conversation at top with `history_current_badge` and old conversation retained; click top-right while panel open closes panel and creates new conversation; repeated clicks create multiple history items

### Implementation for User Story 3

- [X] T016 [US3] Implement `NewConversation` in `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatViewModel.kt` per `data-model.md` §3–§4 and `contracts/ui-history-contract.md` §3: close panel, stop generation if active, inside mutex call `repository.createConversation()` → `setLastActiveConversationId(newId)` → switch/load new conversation with cleared snapshot/input; handle failure by preserving current state; cite `data-model.md` fields `ChatUiState.isHistoryOpen`, `ChatUiState.conversationId`, `ChatUiState.historyConversations`, `ChatUiState.inputText`, `ChatUiState.messages`, `ChatUiState.isGenerating`; make T014 pass
- [ ] T017 [US3] Add top-right “新建会话” action button in `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt` top bar actions (`new_conversation_button`, text “新建会话”, `ChatIntent.NewConversation`, token colors), ensure top bar remains above history overlay; run tests focusing US3 `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatHistoryDrawerTest.kt` and `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatHistoryViewModelTest.kt` plus existing behavior tests; fix until all pass

**Checkpoint**: Top-right new conversation works independently and updates history

---

## Phase 6: User Story 4 - 页面流转与系统返回行为 (Priority: P2)

**Goal**: 应用启动直接进入对话页，不出现独立历史/会话列表页面；左上角为历史按钮、右上角为
新建按钮；系统返回键在面板展开时仅关闭面板；无返回独立列表入口。

**Independent Test**: 启动应用验证直接进入对话页且无独立列表页；展开面板按返回键仅收起面板；
全流程无未进入独立历史页/无返回列表按钮。

### Tests for User Story 4 ⚠️

- [X] T018 [P] [US4] Add failing tests for startup/back/navigation: create `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatStartupNavigationTest.kt` launching `MainActivity` and asserting direct chat entry with `history_button` and `new_conversation_button`, no “返回” button and no standalone list empty state (`conversation_empty_state` / old “会话” list page); assert system back (`onBackPressedDispatcher`) with `history_panel` open closes panel while chat remains; assert no navigation to a standalone history page

### Implementation for User Story 4

- [ ] T019 [US4] Simplify `app/src/main/kotlin/com/specktest/chat/ui/navigation/AppNavHost.kt` to a single-screen host: resolve valid last active conversation via existing `getLastActiveConversationId()`/`getConversation()`, show loading while resolving, then render `ChatScreen` directly with resolved id or null; remove `conversation_list` route/NavHost/ConversationList imports; delete obsolete standalone list sources and tests: `app/src/main/kotlin/com/specktest/chat/ui/conversations/ConversationListScreen.kt`, `ConversationListViewModel.kt`, `ConversationListIntent.kt`, `ConversationListUiState.kt`, `app/src/test/kotlin/com/specktest/chat/ui/conversations/ConversationListViewModelTest.kt`, `app/src/androidTest/kotlin/com/specktest/chat/ui/ConversationListScreenTest.kt`, `app/src/androidTest/kotlin/com/specktest/chat/ui/ConversationListVisualTest.kt`; make T018 start/navigation assertions pass
- [ ] T020 [US4] Run `./gradlew :app:testDebugUnitTest :app:connectedDebugAndroidTest` focusing `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatStartupNavigationTest.kt`, `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatHistoryDrawerTest.kt` back/close cases and existing tests; fix `app/src/main/kotlin/com/specktest/chat/ui/navigation/AppNavHost.kt`/`app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt` until all pass and confirm removed list/TalkBack sources have no references

**Checkpoint**: Single-screen flow and back behavior complete without standalone history page

---

## Phase 7: User Story 5 - 视觉一致性与列表边界展示 (Priority: P3)

**Goal**: 顶部按钮/历史面板沿用 Material 3 主题 token 与动态字号（浅/深色、100%–200%）；
20+ 会话、长标题、实时更新与空态等边界展示稳定一致。

**Independent Test**: 浅/深色主题切换、200% fontScale、20+ 会话长标题与面板实时数据变化下验证
按钮/面板可操作、滚动的标题单行省略、当前标识与样式 token 正确。

### Tests for User Story 5 ⚠️

- [ ] T021 [P] [US5] Add failing instrumented tests to `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatHistoryDrawerTest.kt` for US5: 20+ conversations with long titles scroll and show single-line ellipsis + current badge; light/dark `SpeckTestTheme` toggle updates history panel/buttons styling without losing `isHistoryOpen`/current conversation/stream; 200% fontScale via `LocalDensity` keeps history/new buttons and panel close/list usable within screen; panel updates live when a conversation's title/order changes while open

### Implementation for User Story 5

- [ ] T022 [US5] Refine `app/src/main/kotlin/com/specktest/chat/ui/chat/HistoryDrawer.kt` and `ChatScreen.kt` styling/layout per `contracts/ui-history-contract.md` §2/§5: token-based panel/highlight/button colors (`ChatVisualTokens`/`MaterialTheme.colorScheme`), 80% content width overlay, single-line ellipsis titles, scrollable list, token typography supporting 100%–200% font scale without clipping/blocked actions; remove any hardcoded color literals; make T021 pass and keep `ThemeTokensTest.uiSourcesContainNoHardcodedColorValues` passing
- [ ] T023 [US5] Run `./gradlew :app:testDebugUnitTest :app:connectedDebugAndroidTest` focusing `ChatHistoryDrawerTest.kt` US5 cases, `app/src/test/kotlin/com/specktest/chat/ui/theme/ThemeTokensTest.kt`, and existing visual/dynamic-font tests; fix `HistoryDrawer.kt`/`ChatScreen.kt` until all pass

**Checkpoint**: Visual tokens, light/dark, dynamic font and boundary list behavior complete

---

## Phase 8: Polish & Cross-Cutting Concerns

**Purpose**: 人工验收、范围回归审计与全量验证

- [ ] T024 Execute manual validation per `specs/003-chat-history-drawer/quickstart.md` §3 on an emulator/device: startup direct chat, history button/panel open/close (button/close/scrim/back), conversation switching, top-right new conversation (including while panel open/during generation), empty history, 20+ long-title list, light/dark and font scale 100%/150%/200%; fix defects in `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatViewModel.kt`, `ChatScreen.kt`, `HistoryDrawer.kt`, `ui/navigation/AppNavHost.kt`
- [ ] T025 Scope and regression audit: verify `git status`/diff does not modify protected files (`app/src/main/kotlin/com/specktest/chat/data/**`, `domain/**`, `di/**`, `gradle/libs.versions.toml`, `app/build.gradle.kts`, `local.properties`, Room schema/DataStore); confirm removed `ui/conversations/*` and old ConversationList/TalkBack test files are gone; confirm existing chat behavior tests and dynamic font/contrast tests remain intact (`app/src/test`, `app/src/androidTest`; cross-check `specs/003-chat-history-drawer/plan.md` D8/D10 and `research.md`)
- [ ] T026 Run full verification `./gradlew :app:testDebugUnitTest :app:connectedDebugAndroidTest :app:assembleDebug` and complete the `specs/003-chat-history-drawer/quickstart.md` checklist; fix remaining failures in `app/src/main`, `app/src/test`, `app/src/androidTest`

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: T001 no dependencies — run first
- **Foundational (Phase 2)**: T002/T003 tests/cleanup first; T004 implements state/ViewModel foundation; T005 verifies — BLOCKS all user stories
- **User Stories (Phase 3+)**:
  - US1 (P1) depends on Foundational (T002–T005)
  - US2 (P2) depends on US1 (`ChatScreen`/`HistoryDrawer` and selection callback exist)
  - US3 (P2) depends on US1 + US2 (new conversation reuses switch/load pipeline; top bar actions added in US3)
  - US4 (P2) depends on US1 + US2 + US3 (single-screen host, no back button, remove old list sources/tests)
  - US5 (P3) depends on US1–US3 UI + US4 cleaned navigation
  - Recommended execution: US1 → US2 → US3 → US4 → US5 → Polish
- **Polish (Phase 8)**: T024–T026 depend on all desired user stories complete

### User Story Dependencies

- **User Story 1 (P1)**: Starts after Foundational — no dependencies on other stories
- **User Story 2 (P2)**: Starts after US1
- **User Story 3 (P2)**: Starts after US1 + US2
- **User Story 4 (P2)**: Starts after US1–US3
- **User Story 5 (P3)**: Starts after US1–US4

### Within Each User Story

- Tests MUST be written and FAIL before implementation (constitution II)
- Foundations (state/intent) before UI wiring/ViewModel behavior
- Implementation before verification task
- Story complete before moving to next priority

### Parallel Opportunities

- Foundational T002 (new JVM test file) and T003 (cleanup across different files) are `[P]`
- US1 T006 (`ChatHistoryDrawerTest.kt`) and T007 (`HistoryDrawer.kt`) can proceed in parallel after
  Foundational; T008 integrates `ChatScreen.kt`
- US2 T010 (ChatHistoryViewModelTest) and T011 (ChatHistoryDrawerTest) touch different files and are `[P]`
- US3 T014/T015 touch different test files and are `[P]`
- US5 T021 is a single test-file task (no parallel partner)

---

## Parallel Example: Foundational

```bash
# Write foundational JVM tests and clean up TalkBack-only artifacts in parallel:
Task: "T002 ChatHistoryViewModelTest.kt foundational state tests"
Task: "T003 Remove ChatVisualState accessibilityDescription / semantics / ChatAccessibilityTest"
```

---

## Implementation Strategy

### MVP First (User Story 1 Only)

1. Complete Phase 1: Setup (baseline verification)
2. Complete Phase 2: Foundational (state/intents/VM list + toggle/close, TalkBack cleanup)
3. Complete Phase 3: User Story 1 (history button + left panel overlay + close/back)
4. **STOP and VALIDATE**: run US1 tests and existing chat behavior tests

### Incremental Delivery

1. Foundational → history state/list/toggle foundation
2. US1 → history button + in-page left panel
3. US2 → switch conversation in page + stop generation safety
4. US3 → top-right new conversation
5. US4 → single-screen startup/back/no standalone list page + cleanup old list files/tests
6. US5 → visual tokens/dynamic font/boundary list polish
7. Polish → manual quickstart validation, scope audit, full verification

---

## Notes

- [P] tasks = different files, no dependencies on incomplete tasks
- [Story] label maps task to specific user story for traceability
- All tasks include exact file paths; constrained fields cite `data-model.md` with exact
  `ChatUiState.<field>` / `HistoryConversationUiModel.<field>` names
- Tests must be observed failing before implementation; existing behavior/dynamic-font/contrast tests
  are regression gates and must not be weakened
- Commit after each task or logical group; Spec Kit artifacts stay in sync with code changes
- Stop at any checkpoint to validate story independently
