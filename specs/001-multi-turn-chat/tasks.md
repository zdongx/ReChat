# Tasks: 基础多轮文本对话

**Input**: Design documents from `/specs/001-multi-turn-chat/`

**Prerequisites**: plan.md (required), spec.md (required for user stories), research.md, data-model.md, contracts/

**Tests**: 必须包含。项目宪法 II（测试优先，不可协商）与 `research.md` 的 FR→测试映射要求所有行为先写测试、观察失败，再实现生产代码。

**Organization**: Tasks are grouped by user story to enable independent implementation and testing of each story.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: Can run in parallel (different files, no dependencies)
- **[Story]**: Which user story this task belongs to (e.g., US1, US2, US3)
- Include exact file paths in descriptions

## Path Conventions

- Android 单模块应用：源码位于 `app/src/main/kotlin/com/specktest/chat/`，JVM 单元测试位于
  `app/src/test/kotlin/com/specktest/chat/`，仪器化测试位于 `app/src/androidTest/kotlin/com/specktest/chat/`。
- 所有字段约束以 `specs/001-multi-turn-chat/data-model.md` 为准，任务中通过 `Entity.field`
  显式引用，不重复抄写约束。
- 接口契约以 `specs/001-multi-turn-chat/contracts/model-api.md` 与
  `specs/001-multi-turn-chat/contracts/ui-contract.md` 为准。

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: 项目初始化、构建配置与基础骨架

- [X] T001 Create Gradle/Kotlin DSL scaffold: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`, `gradle/wrapper/gradle-wrapper.properties` with pinned versions from `plan.md` (Gradle 8.9, AGP 8.7.3, Kotlin 2.0.21, Compose BOM 2024.12.01, Room 2.6.1, Retrofit 2.11.0, OkHttp 4.12.0, DataStore 1.1.1, kotlinx-serialization-json 1.7.3)
- [X] T002 Configure `app/build.gradle.kts`: Kotlin/Compose/KSP/serialization plugins, `compileSdk 35`, `targetSdk 35`, `minSdk 26`, JVM 17, Room schema export, test dependencies per `plan.md`, and `BuildConfig` fields `MODEL_BASE_URL`/`MODEL_NAME`/`MODEL_API_KEY` read from root `local.properties` with empty-string defaults
- [X] T003 [P] Create `.gitignore` (include `local.properties`, `.gradle/`, `build/`, `app/build/`, `.idea/`, `*.iml`, `captures/`) and `local.properties.example` with placeholder `MODEL_BASE_URL`/`MODEL_NAME`/`MODEL_API_KEY` (no real secrets)
- [X] T004 [P] Create `app/src/main/AndroidManifest.xml` (only `INTERNET` permission; `SpeckTestApplication`; `MainActivity` launcher) and `app/src/main/kotlin/com/specktest/chat/SpeckTestApplication.kt` holding the `AppContainer`
- [X] T005 [P] Create `app/src/main/kotlin/com/specktest/chat/ui/theme/Theme.kt` and `app/src/main/res/values/strings.xml` with Material3 theme and base app resources

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: 领域模型、Room、DataStore、模型配置、SSE 流客户端与仓库基础 — 所有用户故事都依赖

**⚠️ CRITICAL**: No user story work can begin until this phase is complete

- [X] T006 [P] Create domain models in `app/src/main/kotlin/com/specktest/chat/domain/models/Conversation.kt`, `Message.kt`, `MessageStatus.kt` (`MessageRole`, `MessageStatus` enums) obeying field constraints in `data-model.md`: `Conversation.id`, `Conversation.title`, `Conversation.createdAt`, `Conversation.updatedAt`, `Message.id`, `Message.conversationId`, `Message.role`, `Message.content`, `Message.status`, `Message.createdAt`, `Message.updatedAt`
- [X] T007 [P] Create Room entities and converters in `app/src/main/kotlin/com/specktest/chat/data/local/entities/ConversationEntity.kt`, `MessageEntity.kt`, `data/local/Converters.kt` including FK `Message.conversationId` → `Conversation.id` (`CASCADE`), index on `conversation_id`, and conversions for `Message.role`/`Message.status`; field constraints per `data-model.md`: `Conversation.id`, `Conversation.title`, `Conversation.createdAt`, `Conversation.updatedAt`, `Message.id`, `Message.conversationId`, `Message.role`, `Message.content`, `Message.status`, `Message.createdAt`, `Message.updatedAt`
- [X] T008 Create DAO interfaces in `app/src/main/kotlin/com/specktest/chat/data/local/ConversationDao.kt` and `MessageDao.kt` (Flow queries: conversations `updatedAt DESC, id DESC`, messages by conversation `id ASC`; insert/update content/status/title/updatedAt; `markGeneratingAsInterrupted(now)`); depends on T007 (constraints: `data-model.md` `Conversation.updatedAt`, `Message.conversationId`, `Message.status`)
- [X] T009 Create `app/src/main/kotlin/com/specktest/chat/data/local/AppDatabase.kt` Room database schema v1 wiring entities, converters and DAOs; depends on T007, T008 (constraints: `data-model.md` `Conversation.id`, `Message.id`, `Message.conversationId`)
- [X] T010 [P] Create DataStore preferences wrapper in `app/src/main/kotlin/com/specktest/chat/data/prefs/AppPreferencesDataStore.kt` for `last_active_conversation_id` (constraints: `data-model.md` `AppPreferences.last_active_conversation_id`)
- [X] T011 [P] Create `app/src/main/kotlin/com/specktest/chat/config/ModelConfig.kt` reading `BuildConfig.MODEL_BASE_URL`/`MODEL_NAME`/`MODEL_API_KEY`, trimming and normalizing `baseUrl` trailing `/`, validating non-blank fields (constraints: `data-model.md` `ModelConfig.baseUrl`, `ModelConfig.modelName`, `ModelConfig.apiKey`)
- [X] T012 [P] Create redacted logger wrapper `app/src/main/kotlin/com/specktest/chat/logging/AppLogger.kt` (events, IDs, status codes, durations, error classes only; never message text or API key)
- [X] T013 [P] Create `app/src/main/kotlin/com/specktest/chat/domain/StreamEvent.kt` with `StreamEvent` (`Delta`, `Completed`, `Failed`) and `StreamFailure` (`MissingConfig`, `NetworkUnavailable`, `Timeout`, `HttpError(code)`, `StreamError`) per `contracts/model-api.md` §5
- [X] T014 [P] Write failing JVM unit tests in `app/src/test/kotlin/com/specktest/chat/remote/SseParserTest.kt` for all parsing rules in `contracts/model-api.md` §3.1 (multi-line data, comments/keep-alive, blank/empty delta ignored, `[DONE]`, `error` payload, malformed JSON, order preservation)
- [X] T015 [P] Write failing JVM unit tests in `app/src/test/kotlin/com/specktest/chat/remote/ModelStreamClientTest.kt` using OkHttp MockWebServer per `contracts/model-api.md` §2–§5 (incremental deltas, non-2xx `HttpError`, malformed JSON/error payload/unexpected EOF `StreamError`, timeout/network failures, missing config does not send request, coroutine cancel closes call promptly)
- [X] T016 [P] Implement `app/src/main/kotlin/com/specktest/chat/data/remote/ChatCompletionDtos.kt` (kotlinx.serialization DTOs, `ignoreUnknownKeys = true`) and `ModelApiService.kt` (Retrofit `@Streaming @POST("chat/completions")` returning `Response<ResponseBody>`) per `contracts/model-api.md` §2–§3
- [X] T017 Implement `app/src/main/kotlin/com/specktest/chat/data/remote/SseParser.kt` per `contracts/model-api.md` §3.1 and make T014 tests pass
- [X] T018 Implement `app/src/main/kotlin/com/specktest/chat/data/remote/ModelStreamClient.kt` (OkHttp/Retrofit client factory, Flow streaming, cancellation, error mapping) per `contracts/model-api.md` §4–§5 and make T015 tests pass
- [X] T019 [P] Create repository interface `app/src/main/kotlin/com/specktest/chat/domain/repository/ChatRepository.kt` covering all story operations: observe conversations/messages, create/select active conversation, send message, stream reply, stop generation, retry failed/interrupted reply, startup recovery (`markGeneratingAsInterrupted`), active conversation preference
- [X] T020 [P] Write failing foundational unit tests in `app/src/test/kotlin/com/specktest/chat/repository/ChatRepositoryImplTest.kt` (using fake DAO/prefs/stream client implementations) for create/observe conversations and messages, active conversation persistence, startup `markGeneratingAsInterrupted`, and entity/domain mapping respecting `data-model.md` `Message.status` and `Message.role`
- [X] T021 Implement `app/src/main/kotlin/com/specktest/chat/data/repository/ChatRepositoryImpl.kt` foundational data operations and entity↔domain mapping, and complete base wiring in `app/src/main/kotlin/com/specktest/chat/di/AppContainer.kt` (Database, DataStore, OkHttp/Retrofit, `ModelConfig`, logger, repository); make T020 pass

**Checkpoint**: Foundation ready - user story implementation can now begin in priority order

---

## Phase 3: User Story 1 - 创建会话并接收流式回复 (Priority: P1) 🎯 MVP

**Goal**: 创建会话、发送文本消息并以流式方式逐段展示 AI 回复（单轮 MVP 闭环）。

**Independent Test**: 新建会话并发送一条文本消息，立即看到用户消息与逐步追加的 AI 回复，发给模型服务的请求不包含其他会话历史；仅完成本故事即可交付可用的对话 Demo。

### Tests for User Story 1 ⚠️

> **NOTE: Write these tests FIRST, ensure they FAIL before implementation**

- [X] T022 [P] [US1] Add failing US1 unit tests to `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatViewModelTest.kt` covering FR-002、FR-003、FR-004、FR-005、FR-006、FR-007: send clears input, user message appears immediately, blank/whitespace rejected, streaming deltas append in order without duplication/regression, generating disables send while keeping `inputText`
- [X] T023 [P] [US1] Add failing US1 repository tests to `app/src/test/kotlin/com/specktest/chat/repository/ChatRepositoryImplTest.kt` covering FR-002、FR-003、FR-004、FR-005: atomic insert of user message + `GENERATING` assistant placeholder, conversation title/`updatedAt` update, request contains current user message, `Completed` persists full content and status
- [X] T024 [P] [US1] Add failing US1 Compose UI tests to `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatScreenTest.kt` covering FR-002、FR-004、FR-005、FR-015（部分）、FR-021: input/send flow renders user message, incremental assistant text, send disabled while generating, no login/voice/image entries

### Implementation for User Story 1

- [X] T025 [US1] Implement send + single-turn streaming in `app/src/main/kotlin/com/specktest/chat/domain/repository/ChatRepository.kt` and `data/repository/ChatRepositoryImpl.kt` per `contracts/model-api.md` §2 and `data-model.md` §4 rule 1/2/3 (`Message.role`, `Message.content`, `Message.status`, `Message.createdAt`, `Message.updatedAt`); make T023 pass
- [X] T026 [US1] Implement `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatUiState.kt`, `ChatIntent.kt`, `ChatViewModel.kt` per `contracts/ui-contract.md` §1 (immutable `ChatUiState`, sealed `ChatIntent`, `StateFlow`, Room Flow + delta merging, input/send gating, redacted logs); make T022 pass
- [X] T027 [US1] Implement `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt` per `contracts/ui-contract.md` §1.3 (message list/bubbles, streaming indicator, input bar, send button states, auto-scroll); make T024 pass
- [X] T028 [US1] Implement `app/src/main/kotlin/com/specktest/chat/MainActivity.kt` and `ui/navigation/AppNavHost.kt` (launch auto-creates a new conversation and opens chat route) plus ViewModel factory wiring in `di/AppContainer.kt`

**Checkpoint**: At this point, User Story 1 should be fully functional and testable independently

---

## Phase 4: User Story 2 - 多轮上下文连续对话 (Priority: P2)

**Goal**: 同一会话中的后续消息携带该会话此前全部消息作为上下文，且会话间上下文隔离。

**Independent Test**: 同一会话连续发送多条消息，验证每次请求按序包含该会话此前全部历史；在另一会话发送消息时不包含本会话历史。

### Tests for User Story 2 ⚠️

- [X] T029 [P] [US2] Add failing multi-turn context tests to `app/src/test/kotlin/com/specktest/chat/repository/ChatRepositoryImplTest.kt` covering FR-008: request `messages` contains all prior messages of current conversation ordered by `id ASC`, excludes current AI placeholder, excludes other conversations (`data-model.md` §5, `Message.conversationId`, `Message.role`, `Message.content`)
- [X] T030 [P] [US2] Add failing multi-turn follow-up tests to `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatViewModelTest.kt` covering FR-008: sending follow-up in same conversation retains prior messages in state and triggers request with full ordered history

### Implementation for User Story 2

- [X] T031 [US2] Implement full ordered conversation-history assembly in `app/src/main/kotlin/com/specktest/chat/data/repository/ChatRepositoryImpl.kt` (all messages of current conversation ordered `id ASC`, excluding active assistant placeholder; conversation-filtered queries) and make T029–T030 pass

**Checkpoint**: User Stories 1 AND 2 both work independently

---

## Phase 5: User Story 3 - 停止生成 (Priority: P2)

**Goal**: 生成过程中可停止，保留已展示部分并标记“已停止”，无内容时不保存空消息。

**Independent Test**: 流式回复中途点击停止，1 秒内不再追加，已显示文本保留并显示“已停止”；未收到内容前停止不产生空 AI 消息；停止后可继续发送。

### Tests for User Story 3 ⚠️

- [X] T032 [P] [US3] Add failing stop tests to `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatViewModelTest.kt` covering FR-007、FR-009、FR-010: `StopGeneration` cancels active job, partial content kept as `STOPPED`, no-content case deletes placeholder, can send next message afterward
- [X] T033 [P] [US3] Add failing cancellation tests to `app/src/test/kotlin/com/specktest/chat/remote/ModelStreamClientTest.kt` covering `contracts/model-api.md` §4: cancelling collector stops emissions promptly and closes OkHttp call/response
- [X] T034 [P] [US3] Add failing stop persistence tests to `app/src/test/kotlin/com/specktest/chat/repository/ChatRepositoryImplTest.kt` covering FR-010 and `data-model.md` §4 rules 4/5 (`Message.status`, `Message.content`)
- [X] T035 [P] [US3] Add failing stop UI tests to `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatScreenTest.kt` covering FR-009、FR-010、FR-015: stop button visible while generating, `STOPPED` label rendered with retained content, no retry button on stopped reply

### Implementation for User Story 3

- [X] T036 [US3] Implement stop persistence in `app/src/main/kotlin/com/specktest/chat/repository/ChatRepositoryImpl.kt` (persist partial as `STOPPED`; delete empty placeholder) and make T034 pass
- [X] T037 [US3] Implement `StopGeneration` in `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatViewModel.kt`/`ChatIntent.kt` and stop button + `STOPPED` rendering in `ChatScreen.kt`; make T032、T033、T035 pass

**Checkpoint**: Stopping works without breaking US1/US2

---

## Phase 6: User Story 4 - 失败提示与重试 (Priority: P2)

**Goal**: 生成失败时展示明确失败状态与重试入口；重试替换原失败/部分回复，不重复用户消息与 AI 消息。

**Independent Test**: 模拟网络/HTTP/协议失败，界面出现失败与重试；恢复后重试仅发起一次请求，同一 AI 消息位置更新为新回复，会话中无重复消息。

### Tests for User Story 4 ⚠️

- [X] T038 [P] [US4] Add failing failure/retry tests to `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatViewModelTest.kt` covering FR-011、FR-012、FR-013、FR-014、FR-015: failure state with retry eligibility, retry only allowed for last `FAILED`/`INTERRUPTED` AI message, duplicate send/retry ignored while generating, retry updates same message ID
- [X] T039 [P] [US4] Add failing error/retry tests to `app/src/test/kotlin/com/specktest/chat/repository/ChatRepositoryImplTest.kt` covering FR-011~FR-014 and `data-model.md` §4 rules 6/8 and §5: all `StreamFailure` variants persist `FAILED` with partial content retained, retry clears content/resets status to `GENERATING`, request history uses `id < target id`, no duplicate user message row, same message row reused
- [X] T040 [P] [US4] Add failing retry UI tests to `app/src/androidTest/kotlin/com/specktest/chat/ui/ChatScreenTest.kt` covering FR-011、FR-013、FR-015: inline failure message + retry button, retry streams into same bubble replacing content, distinct visuals for `FAILED` vs other statuses

### Implementation for User Story 4

- [X] T041 [US4] Implement failure mapping and retry operation in `app/src/main/kotlin/com/specktest/chat/data/repository/ChatRepositoryImpl.kt` (map `StreamFailure` to `FAILED`, eligibility check on last message, clear content / reset `Message.status` to `GENERATING`, history excluding target, write back same `Message.id`); make T039 pass
- [X] T042 [US4] Implement failure/retry state handling in `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatViewModel.kt`/`ChatIntent.kt` and inline error + retry UI in `ChatScreen.kt` (user-friendly Chinese messages per `contracts/ui-contract.md` §1.3); make T038、T040 pass
- [X] T043 [US4] Add redacted logging for request start/failure/retry events in `app/src/main/kotlin/com/specktest/chat/logging/AppLogger.kt`, `data/repository/ChatRepositoryImpl.kt`, `ui/chat/ChatViewModel.kt` (event, IDs, status code, duration, error class only; never content or API key)

**Checkpoint**: Failure and retry work without duplicating messages

---

## Phase 7: User Story 5 - 会话与消息本地保存 (Priority: P2)

**Goal**: 应用重启后会话与消息内容、顺序、状态完整恢复；生成中进程被终止的回复标记为“已中断”并可重试。

**Independent Test**: 创建含已完成/已停止/失败消息的会话，杀掉进程并重启，验证内容、顺序、状态与上次活跃会话恢复；生成中杀进程后重启显示 `INTERRUPTED` 且可重试。

### Tests for User Story 5 ⚠️

- [X] T044 [P] [US5] Write failing instrumented tests in `app/src/androidTest/kotlin/com/specktest/chat/data/ChatPersistenceAndRecoveryTest.kt` covering FR-016、FR-017: Room reopen restores conversations/messages content, order and status; startup converts leftover `GENERATING` to `INTERRUPTED` and allows retry; DataStore restores `last_active_conversation_id`; all fields per `data-model.md` `Conversation.id`, `Message.id`, `Message.content`, `Message.status`
- [X] T045 [P] [US5] Add failing startup recovery/preference unit tests to `app/src/test/kotlin/com/specktest/chat/repository/ChatRepositoryImplTest.kt` covering FR-016、FR-017: `markGeneratingAsInterrupted` on init, active conversation restore and fallback when conversation missing

### Implementation for User Story 5

- [X] T046 [US5] Implement startup recovery and active-conversation restore in `app/src/main/kotlin/com/specktest/chat/data/repository/ChatRepositoryImpl.kt`, `SpeckTestApplication.kt`, `MainActivity.kt`, `ui/navigation/AppNavHost.kt` (call recovery on startup; read `last_active_conversation_id`; fallback when missing); make T044、T045 pass
- [X] T047 [US5] Implement `INTERRUPTED` status presentation and retry in `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatUiState.kt`, `ChatViewModel.kt`, `ChatScreen.kt` (distinct “生成已中断” label + retry entry per `contracts/ui-contract.md` §1.3) and ensure entity↔domain round-trip preserves all `Message.status` values in `data/repository/ChatRepositoryImpl.kt`

**Checkpoint**: Persistence and recovery complete across app restarts

---

## Phase 8: User Story 6 - 会话列表、切换与上下文隔离 (Priority: P3)

**Goal**: 会话列表按更新时间排序、自动标题；可新建/切换会话；切换时原会话生成停止且上下文隔离。

**Independent Test**: 创建多个会话并分别发送消息，列表按更新时间降序展示不同标题；切换会话只显示所选会话消息；在 A 生成中切换到 B，A 保留为“已停止”且 B 正常。

### Tests for User Story 6 ⚠️

- [X] T048 [P] [US6] Write failing tests in `app/src/test/kotlin/com/specktest/chat/ui/conversations/ConversationListViewModelTest.kt` covering FR-001、FR-018、FR-019: list state ordering, `NewConversation`/`OpenConversation` select active conversation, active ID updates
- [X] T049 [P] [US6] Add failing auto-title and ordering tests to `app/src/test/kotlin/com/specktest/chat/repository/ChatRepositoryImplTest.kt` covering FR-019 and `data-model.md` `Conversation.title`/`Conversation.updatedAt` (first message auto-title ≤20 chars + `…`, default `新对话`, `updatedAt DESC` with `id DESC` tie-break)
- [X] T050 [P] [US6] Add failing switch-while-generating tests to `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatViewModelTest.kt` covering FR-020: leaving/switching conversation during generation cancels and persists original as `STOPPED`, target conversation unaffected
- [X] T051 [P] [US6] Write failing Compose UI tests in `app/src/androidTest/kotlin/com/specktest/chat/ui/ConversationListScreenTest.kt` covering FR-018、FR-019、FR-021: list rendering sorted with distinguishable titles, empty state with new-conversation entry, open/switch navigation, zero login/register/voice/image entries

### Implementation for User Story 6

- [X] T052 [US6] Implement auto-title generation on first user message and conversation list ordering in `app/src/main/kotlin/com/specktest/chat/data/local/ConversationDao.kt` and `data/repository/ChatRepositoryImpl.kt` per `data-model.md` §2/`Conversation.title`/`Conversation.updatedAt`; make T049 pass
- [X] T053 [US6] Implement `app/src/main/kotlin/com/specktest/chat/ui/conversations/ConversationListUiState.kt`, `ConversationListIntent.kt`, `ConversationListViewModel.kt` per `contracts/ui-contract.md` §2; make T048 pass
- [X] T054 [US6] Implement `app/src/main/kotlin/com/specktest/chat/ui/conversations/ConversationListScreen.kt` per `contracts/ui-contract.md` §2.3 (list, empty state, new conversation entry; no login/voice/image UI); make T051 pass
- [X] T055 [US6] Implement navigation between list and chat, conversation switching/leaving with stop behavior, and `last_active_conversation_id` persistence in `app/src/main/kotlin/com/specktest/chat/ui/navigation/AppNavHost.kt`, `MainActivity.kt`, `ui/chat/ChatViewModel.kt`, `ChatScreen.kt`; make T050 pass

**Checkpoint**: All user stories should now be independently functional

---

## Phase 9: Polish & Cross-Cutting Concerns

**Purpose**: 跨故事安全性、性能、范围与最终验证

- [X] T056 [P] Security/privacy hardening: add `app/src/test/kotlin/com/specktest/chat/logging/AppLoggerTest.kt` asserting logs never contain message content or API key; audit `.gitignore` and `app/src/main/AndroidManifest.xml` permissions; fix `logging/AppLogger.kt` if needed
- [X] T057 [P] Performance & UI polish in `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt` and `ChatViewModel.kt` (stable LazyColumn keys, streaming auto-scroll, no main-thread stream parsing, input preserved while generating) to satisfy SC-009 with 20+ message conversations
- [X] T058 [P] Scope & constitution review across `specs/001-multi-turn-chat/spec.md`, `plan.md`, `tasks.md`, `research.md`: confirm no voice/image/account/backend scope creep, dependencies pinned, constraints cited; sync artifacts in the same change if implementation deviated
- [X] T059 Run full verification: `./gradlew :app:testDebugUnitTest :app:connectedDebugAndroidTest :app:assembleDebug` and validate `specs/001-multi-turn-chat/quickstart.md` scenarios S1–S7; fix any failures in `app/src/main`, `app/src/test`, `app/src/androidTest`

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: No dependencies - can start immediately
- **Foundational (Phase 2)**: Depends on Setup completion - BLOCKS all user stories
- **User Stories (Phase 3+)**: All depend on Foundational phase completion
  - US1 (P1) is the base chat stack; US2–US5 build on US1's send/view-model/UI
  - US6 (P3) depends on US1 and US3 (needs list + stop-on-switch)
  - Recommended execution: Phase 3 → 4 → 5 → 6 → 7 → 8 in priority order
- **Polish (Phase 9)**: Depends on all desired user stories being complete

### User Story Dependencies

- **User Story 1 (P1)**: Can start after Foundational (Phase 2) - No dependencies on other stories
- **User Story 2 (P2)**: Starts after US1 (multi-turn extends US1 send path)
- **User Story 3 (P2)**: Starts after US1 (stop cancels US1 streaming)
- **User Story 4 (P2)**: Starts after US3 (retry reuses stop/terminal persistence, but can be implemented after US1)
- **User Story 5 (P2)**: Starts after US1 (persistence extends Room/DataStore foundation and chat flow)
- **User Story 6 (P3)**: Starts after US1 and US3 (list/switch; switch reuses stop behavior)

### Within Each User Story

- Tests MUST be written and FAIL before implementation (constitution II)
- Models before services
- Repository logic before ViewModel state handling
- ViewModel before Compose UI
- Story complete before moving to next priority

### Parallel Opportunities

- Setup: T003, T004, T005 can run in parallel after T001/T002
- Foundational: T006, T007, T010, T011, T012, T013, T014, T015, T016, T019, T020 are parallel-safe (different files); T008 depends on T007, T009 depends on T007–T008, T017 depends on T014, T018 depends on T015–T017, T021 depends on T008–T011, T016–T020
- Each user story's test tasks ([P]) touch different files and can be run in parallel
- Different user stories should be executed sequentially because US2–US6 extend the US1 UI/repository files

---

## Parallel Example: User Story 3

```bash
# Write all failing US3 tests in parallel (different files):
Task: "Add failing stop tests to app/src/test/kotlin/com/specktest/chat/ui/chat/ChatViewModelTest.kt"
Task: "Add failing cancellation tests to app/src/test/kotlin/com/specktest/chat/remote/ModelStreamClientTest.kt"
Task: "Add failing stop persistence tests to app/src/test/kotlin/com/specktest/chat/repository/ChatRepositoryImplTest.kt"
Task: "Add failing stop UI tests to app/src/androidTest/kotlin/com/specktest/chat/ui/ChatScreenTest.kt"
```

---

## Implementation Strategy

### MVP First (User Story 1 Only)

1. Complete Phase 1: Setup
2. Complete Phase 2: Foundational (CRITICAL - blocks all stories)
3. Complete Phase 3: User Story 1
4. **STOP and VALIDATE**: Test User Story 1 independently (send message → streamed reply)
5. Demo locally with configured `local.properties`

### Incremental Delivery

1. Setup + Foundational → Foundation ready
2. US1 → Test independently → Demo (MVP: single-turn streaming chat)
3. US2 → Multi-turn context validated
4. US3 → Stop generation validated
5. US4 → Failure/retry validated
6. US5 → Persistence/restart recovery validated
7. US6 → Conversation list/switching validated
8. Polish → Security, performance, quickstart validation

### Parallel Team Strategy

With multiple developers:

1. Team completes Setup + Foundational together
2. Once Foundational is done, developer A does US1 (base chat stack)
3. After US1: US2/US3/US4/US5 can be split by different developers if coordinated on
   `ChatRepositoryImpl.kt`/`ChatViewModel.kt` edits; US6 starts after US1 + US3
4. Each story's tests are independent and can be authored in parallel

---

## Notes

- [P] tasks = different files, no dependencies on incomplete tasks
- [Story] label maps task to specific user story for traceability
- Every task cites exact file paths; field constraints cite `data-model.md` `Entity.field`
- All behavior changes follow red → green → refactor; tests must fail before implementation
- Commit after each task or logical group; Spec Kit artifacts stay in sync with code changes
- Stop at any checkpoint to validate story independently
