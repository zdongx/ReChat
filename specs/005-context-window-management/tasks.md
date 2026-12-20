# Tasks: 会话上下文窗口管理与压缩摘要

**Input**: Design documents from `/specs/005-context-window-management/`

**Prerequisites**: plan.md (required), spec.md (required for user stories), research.md, data-model.md, contracts/

**Tests**: 必须包含。项目宪法 II（测试优先，不可协商）要求每条功能需求先写失败测试、观察失败后
再写实现；本清单中所有测试任务均排在对应实现任务之前，既有全部 JVM 单元测试作为回归门禁
（FR-025、SC-009）。

**Organization**: Tasks are grouped by user story to enable independent implementation and testing of each story.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: Can run in parallel (different files, no dependencies)
- **[Story]**: Which user story this task belongs to (e.g., US1, US2, US3, US4)
- Include exact file paths in descriptions

## Path Conventions

- Android 单模块应用：生产代码 `app/src/main/kotlin/com/specktest/chat/`；JVM 单元测试
  `app/src/test/kotlin/com/specktest/chat/`。
- 数据字段与约束以 `specs/005-context-window-management/data-model.md` 为准，任务通过
  `data-model.md` 与 `Entity.field` 显式引用（如 `ContextSummary.coveredThroughMessageId`）。
- 接口/状态/文案/testTag 以 `specs/005-context-window-management/contracts/model-completion-contract.md`
  与 `contracts/ui-context-contract.md` 为准；既有消息/流式行为以
  `specs/001-multi-turn-chat/contracts/*` 为准，不得回归。
- 不新增任何依赖；不手改生成的 Room schema（由 KSP 生成 `app/schemas/.../2.json`）。

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: 变更前基线确认与范围对齐

- [X] T001 Run baseline verification before changes: execute `./gradlew :app:testDebugUnitTest`
  to confirm existing JVM unit tests pass; review `app/build.gradle.kts`, `app/src/main/kotlin/com/specktest/chat/config/ModelConfig.kt`,
  `di/AppContainer.kt`, `data/local/AppDatabase.kt`, `data/repository/ChatRepositoryImpl.kt`,
  `data/remote/ModelApiService.kt`, `ui/chat/ChatViewModel.kt`, `ui/chat/ChatScreen.kt`,
  `ui/chat/ChatUiState.kt`, `ui/chat/ChatIntent.kt`, `logging/AppLogger.kt`,
  `app/src/test/kotlin/com/specktest/chat/TestFixtures.kt`, and `local.properties.example`
  against `plan.md`/`research.md`

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: 上下文容量配置、估算/规划纯函数、摘要表与迁移、摘要模型客户端/生成器、日志白名单
与测试夹具等所有用户故事共享的基础设施

**⚠️ CRITICAL**: No user story work can begin until this phase is complete

- [X] T002 [P] Write failing JVM tests in `app/src/test/kotlin/com/specktest/chat/config/ModelConfigTest.kt`:
  `ModelConfig.contextWindowTokens` per `data-model.md` §9 defaults to `32_768`; valid positive
  `MODEL_CONTEXT_WINDOW` raw value overrides; empty/zero/negative/non-numeric falls back to default;
  existing `fromBuildConfig(baseUrl, modelName, apiKey)` three-argument call remains compatible
- [X] T003 [P] Write failing JVM tests in `app/src/test/kotlin/com/specktest/chat/domain/context/TokenEstimatorTest.kt`
  for `data-model.md` §3: text estimate `ceil(UTF-8 bytes / 2)`, empty text 0, CJK/ASCII/emoji cases,
  `MESSAGE_OVERHEAD_TOKENS = 8`, `REQUEST_OVERHEAD_TOKENS = 256`, message/request estimation and
  non-negative integer results
- [X] T004 [P] Write failing JVM tests in `app/src/test/kotlin/com/specktest/chat/domain/context/ContextPlannerTest.kt`
  for `data-model.md` §3/§5 and `ContextPlanner` invariants: `ContextWindowPolicy.capacity`-derived
  `trigger`/`hardLimit`/`recentBudget`/`summaryReserve`/`summaryInputBudget`/`minRetainedMessages`
  boundaries; no compaction under trigger (baseline all messages or existing summary + after
  `ContextSummary.coveredThroughMessageId`); compaction above trigger keeps latest message and at
  least 4 recent non-empty messages when possible, excludes current message from eligible, filters
  `id > ContextSummary.coveredThroughMessageId`; no eligible falls back to hard-limit trimming;
  post-compaction target ≤ trigger and hard limit; summary prefix truncation; `TooLongForWindow`
  when current message alone exceeds hard limit; manual plan returns eligible only beyond last 4
  messages; empty content messages excluded
- [X] T006 [P] Write failing JVM tests in `app/src/test/kotlin/com/specktest/chat/remote/ModelCompletionClientTest.kt`
  (OkHttp MockWebServer) per `contracts/model-completion-contract.md` §1: request goes to
  `{baseUrl}chat/completions` with `Authorization: Bearer <key>`, body has `model`, `messages`,
  `stream: false` and no undefined fields; parses `choices[0].message.content`; trims content;
  empty/whitespace content, missing choices, `error` field, malformed JSON → `Failed(StreamError)`;
  HTTP non-2xx → `Failed(HttpError(code))`; network failure → `Failed(NetworkUnavailable)`; timeout →
  `Failed(Timeout)`; missing config → `Failed(MissingConfig)`; cancellation cancels HTTP call and
  propagates `CancellationException`
- [X] T007 [P] Write failing JVM tests in `app/src/test/kotlin/com/specktest/chat/repository/ContextSummaryGeneratorTest.kt`
  for `research.md` R-4 and `data-model.md` §5: prompt includes summarization instructions and
  existing summary (when present) + role-labeled transcript; chunks eligible messages so each call
  input estimate ≤ `ContextWindowPolicy.summaryInputBudget`; oversized single message is
  deterministically prefix-truncated; sequential folding sends each chunk with accumulated summary
  and returns final summary; empty/failure from any chunk fails whole generation without returning
  partial summary; timeout uses `ContextWindowPolicy.summaryTimeoutMs`; no message/summary content is
  written to logger
- [X] T008 Implement `ModelConfig` capacity extension per `data-model.md` §9: add
  `ModelConfig.contextWindowTokens` (`Int = DEFAULT_CONTEXT_WINDOW_TOKENS`) to
  `app/src/main/kotlin/com/specktest/chat/config/ModelConfig.kt`; add optional
  `contextWindowRaw: String = ""` to `fromBuildConfig` parsing valid positive integers else default;
  add `BuildConfig.MODEL_CONTEXT_WINDOW` string field in `app/build.gradle.kts` via
  `configValue("MODEL_CONTEXT_WINDOW", "MODEL_CONTEXT_WINDOW")`; document optional
  `MODEL_CONTEXT_WINDOW` in `local.properties.example`; make T002 pass
- [X] T009 [P] Implement `TokenEstimator` and `ContextWindowPolicy` in
  `app/src/main/kotlin/com/specktest/chat/domain/context/TokenEstimator.kt` and
  `ContextWindowPolicy.kt` per `data-model.md` §3, explicitly realizing
  `ContextWindowPolicy.capacity`, `ContextWindowPolicy.trigger`, `ContextWindowPolicy.hardLimit`,
  `ContextWindowPolicy.recentBudget`, `ContextWindowPolicy.summaryReserve`,
  `ContextWindowPolicy.minRetainedMessages`, `ContextWindowPolicy.requestOverheadTokens`,
  `ContextWindowPolicy.messageOverheadTokens`, `ContextWindowPolicy.summaryInputBudget`,
  `ContextWindowPolicy.summaryTimeoutMs`; make T003 pass
- [X] T010 [P] Implement `ContextPlanner` in
  `app/src/main/kotlin/com/specktest/chat/domain/context/ContextPlanner.kt` per `data-model.md` §5
  (`NoCompaction`, `Compact`, `TooLongForWindow`, `ManualCompact`, request assembly with optional
  leading `system` summary message, summary prefix truncation, deterministic hard-limit trim);
  make T004 pass
- [X] T011 [P] Implement summary persistence per `data-model.md` §2/§8: add
  `app/src/main/kotlin/com/specktest/chat/domain/models/ContextSummary.kt` (`conversationId`,
  `content`, `coveredThroughMessageId`, `updatedAt`); add
  `app/src/main/kotlin/com/specktest/chat/data/local/entities/ContextSummaryEntity.kt` (table
  `context_summaries`, PK/FK `ContextSummary.conversationId` ON DELETE CASCADE,
  `ContextSummary.content`, `ContextSummary.coveredThroughMessageId`, `ContextSummary.updatedAt`);
  add `app/src/main/kotlin/com/specktest/chat/data/local/ContextSummaryDao.kt`
  (`observeSummary`, `getSummary`, `upsert`); add
  `app/src/main/kotlin/com/specktest/chat/data/local/Migrations.kt` with `MIGRATION_1_2` SQL per
  `data-model.md` §8; update `AppDatabase.kt` to version 2 registering entity/DAO; wire
  `.addMigrations(MIGRATION_1_2)` in `di/AppContainer.kt` (no destructive fallback);
  run `./gradlew :app:assembleDebug` to generate schema `2.json` (do not
  hand-edit)
- [X] T012 [P] Implement non-streaming completion contract per `contracts/model-completion-contract.md`
  §1/§1.2 and `data-model.md` §3: extend
  `app/src/main/kotlin/com/specktest/chat/data/remote/ChatCompletionDtos.kt` with response DTOs
  (`ChatCompletionResponse`, `ResponseChoiceDto`, `ResponseMessageDto`); add `completeChat` method
  to `ModelApiService.kt` (POST `chat/completions`, `Accept: application/json`, `Call<ResponseBody>`);
  create `app/src/main/kotlin/com/specktest/chat/data/remote/ModelCompletionClient.kt` with
  `CompletionResult` (`Success`/`Failed`), interface `ModelCompletionClient.complete(config, messages)`,
  and `OpenAiCompatModelCompletionClient` using `suspendCancellableCoroutine` +
  `invokeOnCancellation { call.cancel() }`, `Json { ignoreUnknownKeys; isLenient }` parsing,
  `withTimeoutOrNull(summaryTimeoutMs)` timeout mapping, and `StreamFailure` mapping; register in
  `AppContainer.kt`; make T006 pass
- [X] T013 [P] Implement `ContextSummaryGenerator` in
  `app/src/main/kotlin/com/specktest/chat/repository/ContextSummaryGenerator.kt` per `research.md` R-4
  and `data-model.md` §5/§6: fixed system summarization instruction + user transcript with role
  labels and optional existing summary; chunk eligible messages within
  `ContextWindowPolicy.summaryInputBudget`; deterministic prefix truncation of oversized single
  message; sequential fold via `ModelCompletionClient`; return final non-empty `content` or failure;
  no persistence/logging of content; wire in `AppContainer.kt`; make T007 pass
- [X] T014 [P] Extend failing logging tests in `app/src/test/kotlin/com/specktest/chat/logging/AppLoggerTest.kt`
  for `contracts/ui-context-contract.md` §5: new allowed metadata keys `messageCount`,
  `coveredCount`, `chunkCount`, `usagePercent`, `fallback`, `phase` are rendered; all other keys
  (including keys resembling message/summary content, prompts, API keys) are dropped
- [X] T015 Implement logging allowlist update in
  `app/src/main/kotlin/com/specktest/chat/logging/AppLogger.kt` (`RedactingLogger.allowedKeys`) per
  `contracts/ui-context-contract.md` §5; make T014 pass
- [X] T016 Update shared wiring/fixtures without changing behavior: extend
  `ChatRepositoryImpl` constructor in `app/src/main/kotlin/com/specktest/chat/data/repository/ChatRepositoryImpl.kt`
  to accept `summaryDao: ContextSummaryDao` and `summaryGenerator: ContextSummaryGenerator` and
  update `di/AppContainer.kt` construction; add `FakeContextSummaryDao` and
  `FakeModelCompletionClient` in `app/src/test/kotlin/com/specktest/chat/TestFixtures.kt`; update
  `app/src/test/kotlin/com/specktest/chat/repository/ChatRepositoryImplTest.kt` construction and
  any fixture call sites so existing tests compile/pass; keep current streaming behavior unchanged
- [X] T017 Run foundational verification: `./gradlew :app:testDebugUnitTest` for all JVM tests
  (T002/T003/T004/T006/T007/T014 + existing); fix foundational files until green

**Checkpoint**: 配置、估算/规划、摘要持久化与迁移、摘要生成客户端/生成器、日志与夹具就绪

---

## Phase 3: User Story 1 - 长对话自动压缩上下文并持续回复 (Priority: P1) 🎯 MVP

**Goal**: 会话历史接近容量上限时，在下次请求前自动将较早历史压缩为摘要并持久化，请求由
“较早历史摘要（system）+ 最近消息原文 + 当前用户消息原文”组成，流式回复正常继续，原始消息
完整保留，压缩中界面有明确提示。

**Independent Test**: 用较小 `contextWindowTokens` 构造超阈值会话并调用流式回复，验证
`StreamEvent.Compacting`、摘要持久化、模型请求由 system 摘要 + 最近原文 + 当前消息组成且不超限、
流式 Delta/Completed 正常、原始消息未变、压缩中提示可见。

### Tests for User Story 1 ⚠️

> **NOTE: Write these tests FIRST, ensure they FAIL before implementation**

- [X] T018 [P] [US1] Add failing JVM tests in
  `app/src/test/kotlin/com/specktest/chat/repository/ContextCompactionRepositoryTest.kt` for US1
  (FR-001~FR-009, FR-015): seeded conversation over trigger emits `StreamEvent.Compacting` before
  model stream and calls `ModelCompletionClient` once with older messages; successful summary is
  persisted via `FakeContextSummaryDao` with `data-model.md` fields
  `ContextSummary.conversationId`, `ContextSummary.content`,
  `ContextSummary.coveredThroughMessageId`, `ContextSummary.updatedAt`; outgoing
  `ModelStreamClient.stream` messages begin with `{"role":"system","content":"本会话较早对话摘要：\n..."}`
  then retained recent messages then current user message in order with no duplicates; request
  estimate ≤ trigger/hard limit; under-threshold conversation does NOT emit `Compacting`, does not
  call completion client, and sends existing v1 user/assistant sequence; original `MessageDao`
  messages unchanged in content/order/status; empty-content messages and target assistant
  placeholder excluded; no message/summary text logged
- [X] T019 [P] [US1] Add failing JVM tests in
  `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatViewModelTest.kt` for US1 streaming integration:
  `StreamEvent.Compacting` sets `ChatUiState.isCompacting = true` while `isGenerating` stays true;
  first `Delta`, `Completed`, `Failed`, or generation cancellation resets `isCompacting = false`;
  existing send/stream tests still pass with the new event (use fake repository stream emitting
  `Compacting` then `Delta`)

### Implementation for User Story 1

- [X] T021 [US1] Extend `StreamEvent` and MVI compacting state: add `data object Compacting` in
  `app/src/main/kotlin/com/specktest/chat/domain/StreamEvent.kt`; add `isCompacting: Boolean = false`
  to `ChatUiState` in `ui/chat/ChatUiState.kt` (per `data-model.md` §4 / `contracts/ui-context-contract.md`
  §2); update `ChatViewModel.kt` event handling (`Compacting` → true; Delta/Completed/Failed/finally
  → false) and exhaustive `when` usages; create minimal `ui/chat/ContextStatusBar.kt` showing
  “正在整理上下文…” when `isCompacting` and wire into `ChatScreen.kt` between message area and
  `ChatInputBar` with testTags `context_status_bar`/`context_status_text`; make T019 pass
- [X] T022 [US1] Implement automatic compaction and request assembly in
  `app/src/main/kotlin/com/specktest/chat/data/repository/ChatRepositoryImpl.kt` per
  `data-model.md` §5/§6 and `contracts/model-completion-contract.md` §2~§4: in
  `streamAssistantReply`, read messages with `id < assistantMessageId` non-empty content + summary,
  build `ContextWindowPolicy` from `modelConfig.contextWindowTokens`, plan via `ContextPlanner`;
  if `Compact`: emit `StreamEvent.Compacting`, acquire repository compaction `Mutex`, re-read latest
  messages/summary, generate summary via `ContextSummaryGenerator`, persist atomically only if
  coroutine remains active (cite `ContextSummary.conversationId`, `ContextSummary.content`,
  `ContextSummary.coveredThroughMessageId`, `ContextSummary.updatedAt`), assemble
  summary system message + retained messages (trim oldest non-current / truncate summary prefix if
  over trigger/hard limit); if `NoCompaction` use baseline request; stream via
  `streamClient.stream(modelConfig, requestMessages)` while preserving existing `Delta`/`Completed`/
  `Failed`/cancellation persistence semantics; never mutate message rows; make T018 pass
- [X] T023 [US1] Run `./gradlew :app:testDebugUnitTest`; fix US1 implementation until all JVM
  tests are green

**Checkpoint**: 自动压缩、摘要持久化、请求装配、流式兼容与压缩中提示独立可用

---

## Phase 4: User Story 2 - 摘要持久化、增量更新与会话隔离 (Priority: P2)

**Goal**: 已生成摘要持久保存并在重启后复用；再次压缩基于旧摘要与新增较早消息增量合并；
不同会话摘要与请求上下文严格隔离；重试复用摘要且不重复。

**Independent Test**: 摘要生成后模拟重启复用而不重新生成；第二次压缩只汇总覆盖边界之后的
新较早消息且边界单调推进；两会话互不串扰；失败重试不产生重复摘要/重复上下文条目。

### Tests for User Story 2 ⚠️

> **NOTE: Write these tests FIRST, ensure they FAIL before implementation**

- [X] T024 [P] [US2] Add failing JVM tests in
  `app/src/test/kotlin/com/specktest/chat/repository/ContextCompactionRepositoryTest.kt` for US2
  (FR-010~FR-014, SC-005~SC-006): after summary persisted, a new repository instance backed by same
  fake DAO reuses summary without calling `ModelCompletionClient` when baseline estimate ≤ trigger
  and sends `system` summary + messages with `id > ContextSummary.coveredThroughMessageId`; second
  compaction sends old `ContextSummary.content` + only newly eligible messages, updates
  `ContextSummary.coveredThroughMessageId` monotonically (never re-summarizes covered messages) and
  increments `ContextSummary.updatedAt`; conversation A summary never appears in conversation B /
  new conversation requests, and B summary never appears in A; `retryMessage`/`streamAssistantReply`
  on failed reply reuses summary, excludes target assistant message, and produces no duplicate
  summary row or duplicate request entries; delete-conversation cascade verified at DAO/仓库层
- [X] T025 [US2] Refine incremental summary reuse and isolation in
  `app/src/main/kotlin/com/specktest/chat/repository/ChatRepositoryImpl.kt`,
  `domain/context/ContextPlanner.kt`, and `data/repository/ContextSummaryGenerator.kt` per
  `data-model.md` §2/§5/§6: when summary exists, baseline always starts from summary + after
  coverage even if under trigger; planner filters `id > ContextSummary.coveredThroughMessageId`;
  generator folds existing `ContextSummary.content` with only new eligible messages and returns
  replacement summary; persist new `ContextSummary.coveredThroughMessageId` only if >= old; all
  queries/writes filter by `conversationId`; retry path excludes target assistant message; ensure
  summary persists across repository instances via DAO; make T024 pass
- [X] T026 [US2] Run `./gradlew :app:testDebugUnitTest` focusing
  `app/src/test/kotlin/com/specktest/chat/repository/ContextCompactionRepositoryTest.kt` US2 + all existing unit tests; fix until green

**Checkpoint**: 摘要持久化复用、增量更新与跨会话隔离正确

---

## Phase 5: User Story 3 - 压缩失败、取消或切换会话时的安全降级 (Priority: P2)

**Goal**: 摘要失败时按硬上限确定性裁剪旧历史继续本轮回复且不损坏旧摘要；取消压缩不留半成品
摘要/空 AI 消息；切换/新建安全取消；重试不重复；发送前超长消息拒绝并保留输入提示。

**Independent Test**: 依次模拟摘要失败/空摘要、压缩中停止、压缩中切换/新建、超长发送与重试，
验证降级裁剪、无半成品摘要、无空消息、无重复上下文、输入保留提示，既有流式/重试行为不回归。

### Tests for User Story 3 ⚠️

> **NOTE: Write these tests FIRST, ensure they FAIL before implementation**

- [X] T027 [P] [US3] Add failing JVM tests in
  `app/src/test/kotlin/com/specktest/chat/repository/ContextCompactionRepositoryTest.kt` for US3
  (FR-015~FR-021, SC-007~SC-008): summary failure each kind (network/HTTP/timeout/empty/malformed)
  → no new summary upsert, old summary preserved, reply stream continues after deterministic
  oldest-non-current trim to ≤ `ContextWindowPolicy.hardLimit`; summary request failure still allows
  later trigger to retry summary successfully; if cannot fit hard limit (e.g., retry with oversized
  legacy history) emits `StreamEvent.Failed(StreamFailure.ContextTooLong)` and no over-limit request;
  cancellation during summary generation propagates `CancellationException`, no summary write,
  `stopGeneration` persists/removes empty placeholder per existing semantics; duplicate/concurrent
  compaction calls result in at most one completion call and one summary row; send pre-check with
  oversized current message returns `SendMessageOutcome.TooLong` with no message/placeholder/
  conversation title/update writes; `SendMessageOutcome` preserves `Sent`/`Ignored` semantics
- [X] T028 [P] [US3] Add failing JVM ViewModel tests in
  `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatViewModelTest.kt` and
  `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatHistoryViewModelTest.kt` for US3: `Send`
  receiving `TooLong` restores original `ChatUiState.inputText`, sets
  `ChatUiState.inputError = "消息过长，超出模型上下文容量"`, clears `isGenerating`, creates no message;
  `InputChanged` clears `inputError`; stop during auto compaction cancels generation Job, clears
  `isCompacting`, removes empty assistant placeholder and preserves user message; switching/
  creating/loading/leaving conversation cancels in-flight compaction Job, resets transient
  states, target conversation unaffected; `StreamFailure.ContextTooLong` marks failed message with
  explicit too-long state; existing tests updated for `SendMessageOutcome`

### Implementation for User Story 3

- [X] T030 [US3] Implement failure fallback, cancellation and concurrency in
  `app/src/main/kotlin/com/specktest/chat/data/repository/ChatRepositoryImpl.kt`,
  `domain/context/ContextPlanner.kt`, `data/repository/ContextSummaryGenerator.kt`, and
  `domain/StreamEvent.kt` per `data-model.md` §6/§7 and `contracts/model-completion-contract.md`
  §4: add `StreamFailure.ContextTooLong`; wrap summary failure (any `CompletionResult.Failed`,
  blank/invalid, timeout) → log metadata only, keep old summary, apply deterministic trim to hard
  limit (summary prefix truncation if needed), continue streaming or emit
  `Failed(ContextTooLong)`; persist summary only when coroutine active after successful generation
  and guard with `compactionMutex` (re-read latest state inside lock; repeated calls no-op/re-evaluate);
  ensure cancellation cancels Retrofit call and skips persistence without swallowing outer cancel;
  make T027 pass
- [X] T031 [US3] Implement pre-write length rejection per `contracts/ui-context-contract.md` §1 and
  `data-model.md` §7: add `SendMessageOutcome` (`Sent`, `TooLong`, `Ignored`) in
  `app/src/main/kotlin/com/specktest/chat/domain/repository/ChatRepository.kt`; change
  `sendMessage` signature/implementation in `ChatRepositoryImpl.kt` to estimate
  `estimateMessage(text) + requestOverheadTokens` against `hardLimit` before any DB write, return
  `TooLong` without inserting messages/updating conversation, return `Ignored` for blank/missing
  conversation, `Sent` otherwise; update `FakeChatRepository` in `TestFixtures.kt` and existing
  repository tests; make the repository part of T027 pass
- [X] T032 [US3] Implement ViewModel/UI error & cancellation handling per
  `contracts/ui-context-contract.md` §3/§4 and `data-model.md` §4: add
  `ChatUiState.inputError: String? = null`;
  update `ChatViewModel.kt` `send` (handle `TooLong` restore input, set `inputError`, clear
  `isGenerating`), `inputChanged` (clear error), `beginStream` (reset `isCompacting`, map
  `ContextTooLong`), `stopGeneration` (clear `isCompacting`), `selectConversation`/`newConversation`/
  `load`/`resetConversationState` (cancel compaction jobs and reset transient states); update
  `ChatScreen.kt`/`ChatInputBar` to show `input_error` text using error token and distinct
  `ContextTooLong` failure text; add `Stop` visibility while compacting if not already covered by
  T021; update existing tests/fakes for new signature; make T028 pass
- [X] T033 [US3] Run `./gradlew :app:testDebugUnitTest`; fix until all JVM tests are green

**Checkpoint**: 失败降级、取消/切换安全、并发互斥、超长拒绝与既有重试正确

---

## Phase 6: User Story 4 - 压缩状态可见与用户手动整理上下文 (Priority: P3)

**Goal**: 状态栏持续展示上下文状态（NORMAL/COMPACTING/COMPACTED 与占用百分比），提供可用的
“整理上下文”手动操作与失败提示；无可用历史/生成中/压缩中不可重复触发；原始消息保持完整。

**Independent Test**: 在足够历史会话中观察状态与占用；点击手动整理后较早历史变为摘要、状态
更新且原始消息不丢；无 eligible 或生成/压缩中触发被忽略；纯手动压缩可停止/切换取消；失败提示
可见。

### Tests for User Story 4 ⚠️

> **NOTE: Write these tests FIRST, ensure they FAIL before implementation**

- [X] T034 [P] [US4] Add failing JVM tests in
  `app/src/test/kotlin/com/specktest/chat/repository/ContextCompactionRepositoryTest.kt` for US4
  (FR-011, FR-023, SC-010): `observeContextUsage(conversationId)` emits `ContextUsage.usagePercent`
  (floor `estimate * 100 / capacity`, clamped 0..100), `ContextUsage.isCompacted` (true after
  summary), `ContextUsage.canCompact` (true only with non-empty eligible messages beyond last 4 per
  `data-model.md` §4) and updates on message/summary changes per conversation; `compactContext`
  returns `Completed` and increments summary/`coveredThroughMessageId` for eligible history without
  needing trigger threshold; `NothingToCompact` when ≤ 4 non-empty messages/no eligible with zero
  completion calls; `Failed` when summary generation fails with no write/trim; cancellation no
  write; manual compaction respects `compactionMutex` and conversation isolation
- [X] T035 [P] [US4] Add failing JVM ViewModel tests in
  `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatViewModelTest.kt` /
  `ChatHistoryViewModelTest.kt` for US4: `ChatUiState.context` (`ContextUsageUi.status` NORMAL/
  COMPACTING/COMPACTED, `ContextUsageUi.usagePercent`, `ContextUsageUi.canCompact`) maps from
  repository `observeContextUsage` and `isCompacting` overlay; `ChatIntent.CompactContext` guards
  (ignored while generating/compacting/!canCompact), sets `isCompacting`/`context.status =
  COMPACTING`, clears `contextNotice`, calls `compactContext`, `Completed`/`NothingToCompact` clear
  compacting, `Failed` sets `ChatUiState.contextNotice = "上下文整理失败，请稍后重试"`; stop during
  manual compaction cancels job and clears state without AI placeholder; `canSend` false while
  compacting; switching/new/reset clears `contextNotice`/`isCompacting` and new conversation starts
  NORMAL; context observation Job cancelled on reset

### Implementation for User Story 4

- [X] T037 [US4] Implement context usage observation and manual compaction per
  `contracts/ui-context-contract.md` §1 and `data-model.md` §4: add
  `app/src/main/kotlin/com/specktest/chat/domain/models/ContextUsage.kt` per `data-model.md` §4
  (`ContextUsage.usagePercent`, `ContextUsage.isCompacted`, `ContextUsage.canCompact`); add `ManualCompactionOutcome` and
  `observeContextUsage`/`compactContext` to `ChatRepository.kt`; implement in
  `ChatRepositoryImpl.kt` using `combine(messageDao.observeMessages, summaryDao.observeSummary)`
  with `ContextPlanner`/`ContextWindowPolicy` (no explicit `conversationId` cross-talk, blank summary
  treated as no summary), and manual compaction inside `compactionMutex` re-reading latest state,
  `ContextSummaryGenerator` + atomic upsert (cite `ContextSummary.conversationId`,
  `ContextSummary.content`, `ContextSummary.coveredThroughMessageId`,
  `ContextSummary.updatedAt`), `NothingToCompact` no model call, `Failed` no write/trim, cancel
  propagates; update `FakeChatRepository` in `TestFixtures.kt`; make T034 pass
- [X] T038 [US4] Extend MVI state/intents and ViewModel per `contracts/ui-context-contract.md`
  §2/§3 and `data-model.md` §4: add `ContextStatus` enum and `ContextUsageUi` per `data-model.md`
  (`ContextUsageUi.status`, `ContextUsageUi.usagePercent`, `ContextUsageUi.canCompact`),
  `ChatUiState.context = ContextUsageUi(ContextStatus.NORMAL, 0, false)`,
  `ChatUiState.contextNotice: String? = null`, tighten `canSend` to exclude
  `ChatUiState.isCompacting`; add
  `ChatIntent.CompactContext`; update `ChatViewModel.kt` to collect `observeContextUsage` Job
  (cancel on reset/switch/new), map status with `isCompacting` overlay, implement manual compaction
  flow with `manualCompactionJob` cancellation, stop handling for manual compaction, rounding/
  formatting, clear notices; update existing tests/fakes; make T035 pass
- [X] T039 [US4] Implement full `ContextStatusBar` and input/stop UI per
  `contracts/ui-context-contract.md` §4: complete
  `app/src/main/kotlin/com/specktest/chat/ui/chat/ContextStatusBar.kt` (status text variants,
  usage percent, `context_compact_button` disabled/enabled logic, `context_notice` error text,
  tags `context_status_bar`/`context_status_text`/`context_compact_button`/`context_notice`, tokens
  only); wire `CompactContext` intent and stop visibility (`isGenerating || isCompacting`) in
  `ChatScreen.kt`
- [X] T040 [US4] Run `./gradlew :app:testDebugUnitTest`; fix until all JVM tests are green

**Checkpoint**: 上下文状态可见、手动整理、停止/切换取消与失败提示独立可用

---

## Phase 7: Polish & Cross-Cutting Concerns

**Purpose**: 日志隐私审计、全量回归、quickstart 验证与清理

- [X] T041 [P] Audit observability/privacy per `contracts/ui-context-contract.md` §5 and
  constitution IV: ensure all new events (`compaction_started`, `summary_generated`,
  `compaction_completed`, `compaction_failed`, `compaction_fallback_trimmed`,
  `compaction_cancelled`, `context_too_long_rejected`, `model_completion_failed`) emit only allowed
  metadata fields via `AppLogger`; verify no message/summary/prompt/API key content in logs, error
  messages, or UI; add/extend assertions in
  `app/src/test/kotlin/com/specktest/chat/logging/AppLoggerTest.kt` and
  `ContextCompactionRepositoryTest.kt`; fix any leaks
- [X] T042 [P] Run full JVM suite `./gradlew :app:testDebugUnitTest` and verify no new warnings or
  failures; fix all affected files (include existing SSE/stream/repository/ViewModel/theme tests)
- [X] T044 Execute/verify `specs/005-context-window-management/quickstart.md` validation scenarios
  (automated where possible; manual steps documented) and confirm SC-001~SC-010 coverage; confirm
  generated Room schema `app/schemas/com.specktest.chat.data.local.AppDatabase/2.json` exists and
  was not hand-edited; update `spec.md`/`plan.md`/`tasks.md` in the same change if behavior differs
  from approved design
- [X] T045 [P] Cleanup/simplify: remove unused code/placeholders from new context components,
  ensure no duplicate helpers, confirm no new dependencies in `gradle/libs.versions.toml`, review
  `ChatRepositoryImpl.kt`/`ContextStatusBar.kt`/`ChatViewModel.kt` for minimal clear structure

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: T001 first; no code changes.
- **Foundational (Phase 2)**: T002~T017（保留编号，部分编号空缺）; blocks all user stories. Within it:
  - Test tasks T002/T003/T004/T006/T007 can run in parallel.
  - T008 depends on T002; T009 depends on T003; T010 depends on T004; T011 runs standalone;
    T012 depends on T006; T013 depends on T007; T015 depends on T014; T016 depends on T011~T013;
    T017 depends on T008~T016.
- **US1 (Phase 3)**: T018/T019 (tests) can run in parallel; T021 depends on T019;
  T022 depends on T018/T021; T023 depends on T021/T022.
- **US2 (Phase 4)**: depends on US1 complete; T024 first then T025 then T026.
- **US3 (Phase 5)**: depends on US1 complete (can start after US1; independent of US2 in behavior
  but touches same repository files, so run sequentially after US2 or coordinate edits); T027/T028
  tests parallel; T030 depends on T027; T031 depends on T027; T032 depends on T028/T031;
  T033 depends on T030/T031/T032.
- **US4 (Phase 6)**: depends on US1 + US2 + US3 (uses summary engine, cancel paths, error fields);
  T034/T035 tests parallel; T037 depends on T034; T038 depends on T035; T039 depends on
  T038; T040 depends on T037/T038/T039.
- **Polish (Phase 7)**: T041/T042/T045 can run in parallel after US4; T044 after T041~T042.

### User Story Completion Order

```text
Foundational (T002–T017)
        │
        ▼
US1 P1 (T018–T023)  ← MVP
        │
        ├──────────────► US2 P2 (T024–T026) ─────────┐
        │                                            │
        └──────────────► US3 P2 (T027–T033) ─────────┼──► US4 P3 (T034–T040)
                                                     │
                                                     ▼
                                              Polish (T041–T045)
```

### Parallel Execution Examples

- **Foundational**: run T002, T003, T004, T006, T007 test-authoring tasks in parallel
  (different test files); later run T009/T010/T011/T012/T013/T014 across separate production files.
- **US1**: run T018 (repository tests), T019 (ViewModel tests) in parallel; then
  T021 (state/UI) and T022 (repository) can proceed once tests exist, touching separate files.
- **US3**: run T027 (repository tests), T028 (ViewModel tests) in parallel; T030
  and T031 touch largely separate concerns; T032 after T031.
- **US4**: run T034, T035 in parallel; T037 (domain/repo), T038 (ViewModel), T039 (UI) can
  be split after test files exist.

## Implementation Strategy

- **MVP first**: complete Phase 1 + Phase 2 + Phase 3 (US1) to deliver automatic context compression
  for long conversations with streaming intact and original history preserved. Stop and validate
  T023 before proceeding.
- **Incremental delivery**: add US2 (persistence/incremental/isolation) → US3 (failure/cancel/
  switch/too-long) → US4 (visibility/manual compaction) → Polish. Each phase has its own failing
  tests-first block and checkpoint; commit artifacts and code together per constitution I/V.
- **Testing first**: per constitution II, do not implement production code before its failing test
  is observed; keep all existing tests green as regression gates.
- **Compatibility**: Room migration v1→v2 additive only; model protocol extension backward
  compatible; no dependency changes; no hand-edited generated files.

---

## Phase 8: Convergence

**Converged**: 2026-12-20（输入："现在每次 发送对话后 app 都会崩溃"）

### Findings

| ID | Gap Type | Severity | Source | Evidence |
|----|----------|----------|--------|----------|
| F1 | contradicts | CRITICAL | FR-025, US1/AC1, Constitution VII | 实机 ANR 轨迹（`anr_2026-12-20-16-21-02-117`）显示主线程阻塞在 `OpenAiCompatModelStreamClient.onResponse` 的 `source.readUtf8Line()`（`ModelStreamClient.kt:94`）；`di/AppContainer.kt` 构建 Retrofit 时未设置后台 `callbackExecutor`，Android 上 `Call.enqueue` 回调默认在 `MainThreadExecutor` 执行，发送消息后读取 SSE 阻塞主线程导致 ANR/无响应 |
| F2 | contradicts | CRITICAL | FR-006, US1/AC4, Constitution VII | `OpenAiCompatModelCompletionClient` 同样使用 Retrofit `Call.enqueue`，在 `onResponse` 中调用 `parseResponse` → `body.use { it.string() }` 读取并解析摘要响应；Android 上该回调运行在主线程，压缩/手动整理触发时可能阻塞主线程造成 ANR |
| F3 | missing | HIGH | SC-009, Constitution II | 现有测试均使用 `ScriptedModelStreamClient`/`FakeModelStreamClient` 或 JVM Retrofit（无 Android 主线程 `callbackExecutor`），缺少能捕获真实网络 I/O 在主线程执行的回归测试，导致该 ANR 未被自动化测试发现 |

### Convergence Tasks

- [ ] T046 CRITICAL Keep streaming model I/O off the Android main thread: in `app/src/main/kotlin/com/specktest/chat/data/remote/ModelStreamClient.kt`, `app/src/main/kotlin/com/specktest/chat/di/AppContainer.kt`, and/or `ModelApiService` wiring, ensure SSE request execution and `source.readUtf8Line()` parsing never run on the main thread (e.g., background Retrofit `callbackExecutor` or coroutine `Dispatchers.IO`), preserving incremental `Delta`/`Completed`/`Failed` events, cancellation of OkHttp calls, and resource cleanup; re-verify send/stop/retry on emulator with no ANR per FR-025 / US1/AC1 / Constitution VII (contradicts)
- [ ] T047 CRITICAL Keep non-streaming summary completion I/O off the Android main thread: in `app/src/main/kotlin/com/specktest/chat/data/remote/ModelCompletionClient.kt` and/or `AppContainer.kt` Retrofit wiring, ensure `complete()` response body read (`body.string()`), JSON parsing, and error mapping run on a background thread/dispatcher, while preserving cancellation propagation (`Call.cancel()`), timeout mapping, and `CompletionResult` semantics per FR-006 / US1/AC4 / Constitution VII (contradicts)
- [ ] T048 HIGH Add JVM regression coverage proving streaming model request/SSE reads and summary completion response reads/parsing execute on the injected background dispatcher rather than the caller/main thread (use `OpenAiCompatModelStreamClient`/`OpenAiCompatModelCompletionClient` with a recorded `CoroutineDispatcher` or fake `ModelApiService`/`ModelCompletionClient`), plus keep existing JVM tests green; ensure tests fail before the T046/T047 fix per SC-009 / Constitution II (missing)
