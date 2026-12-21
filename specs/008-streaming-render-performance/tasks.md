---
description: "Task list for streaming render performance optimization"
---

# Tasks: 流式渲染性能优化

**Input**: Design documents from `/specs/008-streaming-render-performance/`

**Prerequisites**: plan.md (required), spec.md (required for user stories), research.md, data-model.md, contracts/streaming-render-contract.md, quickstart.md

**Tests**: 包含测试任务（宪法 II“测试优先（不可协商）”要求每条功能需求映射到自动化测试）。所有测试均为 **JVM 单元测试**（JUnit 4 + kotlinx-coroutines-test 虚拟时间）；不新增/运行仪器化测试，界面流畅度与滚动/后台行为由 `quickstart.md` 在模拟器人工验收。

**Organization**: 任务按用户故事分组，每个故事可独立实现与测试。

## Format: `[ID] [P?] [Story] Description`

- **[P]**: 可并行（不同文件，无未完成依赖）
- **[Story]**: 所属用户故事（US1–US4）
- 所有任务包含精确文件路径

## Path Conventions

- 单模块 Android 项目：主源码 `app/src/main/kotlin/com/specktest/chat/`，JVM 测试 `app/src/test/kotlin/com/specktest/chat/`
- 特性文档：`specs/008-streaming-render-performance/`

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: 确认基线环境；本特性不新增依赖、不需要项目初始化。

- [X] T001 确认无依赖/构建变更并记录基线：检查 `gradle/libs.versions.toml` 与 `app/build.gradle.kts` 无需修改，运行 `./gradlew :app:testDebugUnitTest` 确认既有 JVM 测试通过，作为后续红-绿测试的基线。

**Checkpoint**: 基线明确，无新增依赖需求。

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: 所有故事共享的日志白名单与测试辅助。必须在任何用户故事之前完成。

**⚠️ CRITICAL**: Phase 2 完成前不得开始用户故事实现。

- [X] T002 [P] 在 `app/src/test/kotlin/com/specktest/chat/logging/AppLoggerTest.kt` 中先添加失败用例：`updateCount` 被 `RedactingLogger` 格式化输出，未知/敏感字段仍被过滤（对应 `data-model.md` §6 `stream_render_summary.updateCount`）。
- [X] T003 [P] 在 `app/src/test/kotlin/com/specktest/chat/TestFixtures.kt` 中新增 `RecordingLogger` 测试辅助（记录 `event`/`error` 名称与字段，便于断言不含对话内容），供 US1/US4 测试使用（对应 `data-model.md` §6）。
- [X] T004 [P] 在 `app/src/main/kotlin/com/specktest/chat/logging/AppLogger.kt` 的 `RedactingLogger.allowedKeys` 中新增 `updateCount`，使 T002 通过（对应 `data-model.md` §6 `stream_render_summary.updateCount`）。

**Checkpoint**: 日志白名单与测试辅助就绪，用户故事可开始。

---

## Phase 3: User Story 1 - 长回复流式生成时界面保持流畅 (Priority: P1) 🎯 MVP

**Goal**: 流式发布节流（前缘立即 + 50ms 合并 + 终态立即）、仅流式消息更新、增量 Markdown 块缓存与块级渲染隔离；长回复生成时滚动、输入、停止均保持响应，内容逐字符一致。

**Independent Test**: 让模型返回约 5000 字含多种 Markdown 结构的回复，生成中滚动、输入、点击停止，观察流畅度与内容完整性；运行本故事 JVM 测试验证发布语义、实例复用与增量渲染等价性。

### Tests for User Story 1 ⚠️（先写测试并确认失败）

- [X] T005 [P] [US1] 新建 `app/src/test/kotlin/com/specktest/chat/ui/chat/StreamingPublishTest.kt`：使用虚拟时间断言流式发布决策——首个增量立即发布、窗口内高频增量合并、窗口到期尾部发布（最迟一个窗口）、终态/停止立即发布并取消失败任务、内容精确无丢失/重复/乱序（对应契约 §1 与 `data-model.md` §2 `流式发布缓冲.flushIntervalMs`、`流式发布缓冲.dirty`、`流式发布缓冲.flushJob`）。
- [X] T006 [P] [US1] 更新 `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatViewModelTest.kt` 与 `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatHistoryViewModelTest.kt`：既有增量断言改为推进虚拟时间（`advanceTimeBy`/`runCurrent`）后断言；新增失败断言——流式完成/失败/停止时内容与完整接收内容逐字符一致、停止立即生效且内容完整、其他意图触发即时刷新并带最新内容、终态后无进一步发布、仅流式消息的 `MessageUiModel` 为新实例而其余复用同一实例（对应 `data-model.md` §2 与 §3 `MessageUiModel`）。
- [X] T007 [P] [US1] 新建 `app/src/test/kotlin/com/specktest/chat/ui/chat/markdown/MarkdownStreamCacheTest.kt`：对含标题/列表/引用/行内代码/围栏代码块的样例取多个前缀，断言增量缓存输出与 `MarkdownRenderModelBuilder.build(MarkdownParser.parse(content), tokens)` 完全一致；断言内容追加时稳定前缀块/视图实例引用复用；断言 token 变化后重建且与新构建一致（对应契约 §3 与 `data-model.md` §4 `MarkdownStreamCache.stablePrefix`、`stableBlocks`、`cachedBlocks`、`cachedViews`、`tokensKey`）。

### Implementation for User Story 1

- [X] T008 [US1] 新建 `app/src/main/kotlin/com/specktest/chat/ui/chat/StreamingPublish.kt`：实现可注入间隔（默认 50ms）的流式发布决策纯逻辑（前缘即发、窗口合并、尾部最迟一个窗口、终态取消），满足 T005（对应 `data-model.md` §2 `流式发布缓冲.flushIntervalMs`、`流式发布缓冲.dirty`、`流式发布缓冲.flushJob`）。
- [X] T009 [US1] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatViewModel.kt`：接入发布节流——`ChatViewModel`/工厂新增默认 50ms 发布间隔参数；`Delta` 立即精确追加、按 T008 决策发布；完成/失败/中断/停止/重试立即发布终态并取消窗口任务；停止先以完整累积内容发布再取消；其他意图的 `sync()` 保持即时；维护 `chunkCount`、`updateCount` 与起始时间（对应 `data-model.md` §2 `流式发布缓冲.streamingContent`、`流式发布缓冲.chunkCount`、`流式发布缓冲.updateCount`、`流式发布缓冲.streamStartedAt`；契约 §1）。
- [X] T010 [US1] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatViewModel.kt` 的 `sync()`：缓存上一次 `MessageUiModel`，对内容/状态/派生字段未变化的非流式消息复用同一实例，仅流式消息创建新实例，调整 `ChatUiState.messages` 组装（对应 `data-model.md` §3 `MessageUiModel` 复用规则；契约 §2）。
- [X] T011 [US1] 新建 `app/src/main/kotlin/com/specktest/chat/ui/chat/markdown/MarkdownStreamCache.kt`：实现增量渲染会话——按“非未闭合围栏内空行后的顶层块边界”维护稳定前缀，缓存稳定块与视图包装，仅重新解析新增稳定段与待定尾部，token 变化全量失效；输出与完整解析一致，满足 T007（对应 `data-model.md` §4 `MarkdownStreamCache.tokensKey`、`stablePrefix`、`stableBlocks`、`cachedBlocks`、`cachedViews`；契约 §3）。
- [X] T012 [US1] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/markdown/MarkdownContent.kt` 与 `app/src/main/kotlin/com/specktest/chat/ui/chat/MessageItems.kt`：`STREAMING` 状态使用按消息持有的 `MarkdownStreamCache` 与引用稳定的块视图包装，未变化块跳过组合/测量；离开 `STREAMING` 走一次性完整构建（与历史渲染一致）；保留异常降级为纯文本并记录 `markdown_render_failed`；保持 006/007 排版样式与既有 `testTag`（对应 `data-model.md` §4.2、契约 §3）。
- [X] T013 [US1] 调整 `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt`、`ChatComposer.kt`、`ChatTopBar.kt`、`ContextStatusBar.kt`：将顶栏/上下文胶囊/输入栏所需字段收敛为稳定参数或由 `ChatUiState` 派生的不可变子状态，使流式内容更新不触发输入栏、顶栏与胶囊重组；不改变 `ChatUiState` 字段语义与 `ChatIntent`（契约 §2）。
- [X] T014 [US1] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt`：移除按内容长度 key 的 `animateScrollToItem` 强制滚动逻辑，确保生成中滚动不被反复拉回（完整的自动跟随策略在 US2 实现；契约 §4 前置）。

**Checkpoint**: US1 可独立验证——JVM 测试通过；模拟器生成长回复时界面流畅、内容完整且最终排版与历史一致。

---

## Phase 4: User Story 2 - 生成过程中自动跟随与用户阅读互不干扰 (Priority: P1)

**Goal**: 用户位于底部时自动跟随最新内容；上滑阅读不被拉回；回到底部或发送新消息后恢复跟随；底部对齐兼容超高条目与关闭动画设置。

**Independent Test**: 生成中底部跟随可见；上滑一屏后后续 50 次增量位置不偏移；回底后下一次更新恢复跟随；发送新消息回到新消息位置；关闭系统动画仍正常。

### Tests for User Story 2 ⚠️（先写测试并确认失败）

- [X] T015 [P] [US2] 新建 `app/src/test/kotlin/com/specktest/chat/ui/chat/AutoFollowPolicyTest.kt`：断言状态转换——`SessionLoaded`/`NewMessageSent` 重置跟随、`UserScrolled(false)` 暂停、`UserScrolled(true)` 恢复、`ProgrammaticScroll` 与 `ContentGrew` 不改变状态、底部阈值判定边界（对应契约 §4 与 `data-model.md` §5 `AutoFollowPolicy.following`）。

### Implementation for User Story 2

- [X] T016 [US2] 新建 `app/src/main/kotlin/com/specktest/chat/ui/chat/AutoFollowPolicy.kt`：实现自动跟随纯状态机与底部距离阈值判定，满足 T015（对应 `data-model.md` §5 `AutoFollowPolicy.following` 事件转换表；契约 §4）。
- [X] T017 [US2] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt`：通过 `snapshotFlow` 观察 `LazyListState` 布局/滚动信息驱动 `AutoFollowPolicy`；仅在 `following == true` 且内容发布后执行到底部的非动画测量式滚动（先定位末条目、按 `layoutInfo` 补齐末条目超出视口的高度，兼容超高条目与系统关闭动画）；短列表不滚动；发送新消息与加载/切换/新建会话后定位底部并恢复跟随（对应 `data-model.md` §5；契约 §4）。

**Checkpoint**: US2 可独立验证——生成中滚动不被打断，跟随行为符合契约 §4（人工验收 quickstart 3.2）。

---

## Phase 5: User Story 3 - 长会话中生成和滚动互不影响 (Priority: P2)

**Goal**: 200 条消息长会话与 1 万字超长回复下滚动/生成稳定，早期消息不重排；部分 Markdown 标记平滑稳定；切换/新建会话及时终止旧会话流式工作。

**Independent Test**: 在长会话中滚动浏览生成中的新回复；构造 1 万字长消息流式生成并查看最终排版；切换/新建会话时旧内容保留、新会话隔离。

### Tests for User Story 3 ⚠️（先写测试并确认失败）

- [X] T018 [P] [US3] 扩展 `app/src/test/kotlin/com/specktest/chat/ui/chat/markdown/MarkdownStreamCacheTest.kt`：新增失败用例——未闭合围栏归入待定尾部且闭合后输出与完整解析一致、部分标记（未闭合 `**`/`` ` ``/列表/引用）在每个前缀下与完整解析一致、约 1 万字长文档多前缀下等价且稳定块复用、异常/边界不崩溃（对应 `data-model.md` §4 `MarkdownStreamCache.stablePrefix`、`MarkdownStreamCache.stableBlocks`；契约 §3）。
- [X] T019 [P] [US3] 扩展 `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatHistoryViewModelTest.kt` 与 `ChatViewModelTest.kt`：断言生成中切换会话/新建会话/离开对话页立即停止旧会话生成与流式发布任务，旧会话保留完整已接收内容（`STOPPED`），新会话不受旧任务影响、无跨会话状态泄漏（对应契约 §1、§5；`data-model.md` §2）。

### Implementation for User Story 3

- [X] T020 [US3] 完善 `app/src/main/kotlin/com/specktest/chat/ui/chat/markdown/MarkdownStreamCache.kt`：按 T018 补齐围栏感知稳定边界、部分标记尾部重解析与长文档块复用，保证任意前缀输出与完整解析等价（对应 `data-model.md` §4 `MarkdownStreamCache.stablePrefix`、`stableBlocks`、`cachedBlocks`）。
- [X] T021 [US3] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatViewModel.kt`：在 `selectConversation`、`newConversation`、`LeaveConversation` 以及流式终态路径中取消发布窗口任务/清理计数与缓冲并重置会话状态，确保 T019 通过且跨会话隔离（对应 `data-model.md` §2 `流式发布缓冲.flushJob`、`streamingContent`；契约 §1、§5）。

**Checkpoint**: US3 可独立验证——长会话与超长消息渲染正确、切换隔离；人工验收 quickstart 3.3。

---

## Phase 6: User Story 4 - 流式渲染的开销与资源占用可控 (Priority: P3)

**Goal**: 终态/停止后完全空闲无悬挂任务；前台感知收集（后台不渲染、返回前台即显示最新内容）；多轮生成本流式缓存及时释放、内存稳定；终态记录一次不含内容的聚合诊断摘要。

**Independent Test**: 生成完成/停止/切换后推进虚拟时间无新增发布；后台切换后内容完整恢复；日志仅出现一次 `stream_render_summary` 且字段不含对话原文；连续多轮生成内存不增长（人工 Profiler）。

### Tests for User Story 4 ⚠️（先写测试并确认失败）

- [X] T022 [P] [US4] 扩展 `app/src/test/kotlin/com/specktest/chat/ui/chat/ChatViewModelTest.kt` 与 `app/src/test/kotlin/com/specktest/chat/logging/AppLoggerTest.kt`：新增失败用例——完成/失败/停止/异常路径各恰好记录一次 `stream_render_summary`（字段 `chunkCount`、`updateCount`、`durationMs`、`phase`，失败附 `errorType`，不含对话文本/标题）、终态后推进虚拟时间无更多状态发布、重试重置计数与窗口、停止后无悬挂任务（对应 `data-model.md` §2 `flushJob`/计数、§6 `stream_render_summary`；契约 §5、§6）。

### Implementation for User Story 4

- [X] T023 [US4] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatViewModel.kt`：在完成/失败/中断/停止/异常终态各记录一次 `stream_render_summary`（使用 T009 计数与耗时，失败附 `errorType`），确保异常路径不静默、日志不含对话内容并满足 T022（对应 `data-model.md` §6 `stream_render_summary` 字段；契约 §6）。
- [X] T024 [US4] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt`：将 `uiState` 收集改为生命周期感知（使用现有 `lifecycle-runtime-ktx` 的 `repeatOnLifecycle(STARTED)` 与 `LocalLifecycleOwner` 组合状态收集，不新增依赖），后台停止界面渲染/组合，返回前台立即展示最新已发布内容与正确状态（契约 §5）。
- [X] T025 [US4] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatViewModel.kt`、`app/src/main/kotlin/com/specktest/chat/ui/chat/markdown/MarkdownContent.kt`、`MessageItems.kt` 与 `ChatScreen.kt`：确保终态/停止/重试/离开时取消窗口任务、清空缓冲与计数、重置跟随状态、在消息离开 `STREAMING` 后释放流式 Markdown 缓存；空闲无定时任务、无周期性滚动（对应 `data-model.md` §2 `flushJob`、§4 `MarkdownStreamCache` 生命周期、§5 `AutoFollowPolicy.following`；契约 §5）。

**Checkpoint**: US4 可独立验证——JVM 测试通过；人工验收后台/空闲/内存与日志（quickstart 3.4、3.5）。

---

## Phase 7: Polish & Cross-Cutting Concerns

**Purpose**: 全量回归、清理与人工验收。

- [X] T026 [P] 运行完整 JVM 测试 `./gradlew :app:testDebugUnitTest` 与 `./gradlew :app:assembleDebug`，确认 0 失败且无新增警告/错误；修复回归（涉及 `app/src/test/kotlin/com/specktest/chat/` 与相关主源码）。
- [X] T027 [P] 代码清理与文档同步：移除被替换的旧滚动/发布代码与无用导入（`app/src/main/kotlin/com/specktest/chat/ui/chat/`），核对无对话内容写入日志；若实现与设计有差异，同步更新 `specs/008-streaming-render-performance/spec.md`、`plan.md`、`tasks.md`（宪法 I、III、IV）。
- [ ] T028 按 `specs/008-streaming-render-performance/quickstart.md` §3.1–3.5 在模拟器/真机完成人工验收：长回复流畅度（含 `gfxinfo` 帧耗时观察）、自动跟随与上滑阅读、长会话/超万字回复、后台与停止/切换、连续多轮内存观察、日志检查、主题与字体回归及既有功能回归；记录偏离项并修复（性能帧率/内存指标按 SC-001~SC-008）。

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: 无依赖，可立即开始。
- **Foundational (Phase 2)**: 依赖 Setup 完成；阻塞所有用户故事（T004 依赖 T002 测试先失败）。
- **US1 (Phase 3)**: 依赖 Foundational；测试 T005–T007 先于实现 T008–T014 且必须先失败。
- **US2 (Phase 4)**: 依赖 Foundational；可与 US1 并行设计，但 T017 依赖 T014（`ChatScreen` 移除旧滚动）与 T016；T015 测试先于 T016。
- **US3 (Phase 5)**: 依赖 US1（T011/T012 缓存与 T009 发布窗口）；T018 测试先于 T020，T019 测试先于 T021。
- **US4 (Phase 6)**: 依赖 US1（T009 计数/窗口）、US2（跟随状态重置）与 US3（T021 清理路径）；T022 测试先于 T023–T025。
- **Polish (Phase 7)**: 依赖所有目标用户故事完成。

### User Story Dependencies

- **US1 (P1)**: Foundational 后开始；无其他故事依赖，是最小可交付 MVP。
- **US2 (P1)**: 依赖 US1 的 `ChatScreen` 改动（T014），其余独立（`AutoFollowPolicy` 可独立测试）。
- **US3 (P2)**: 依赖 US1 的发布与缓存实现；在 US1 基础上补齐长文档边界与切换取消。
- **US4 (P3)**: 依赖前三个故事的实现与清理路径；可独立测试日志/空闲语义。

### Within Each User Story

- 测试先写并观察失败，再实现；
- 纯逻辑（发布决策、Markdown 缓存、跟随策略）先于界面/ViewModel 集成；
- 修改同一文件的任务不并行（`ChatViewModel.kt`、`ChatScreen.kt`、`MarkdownStreamCache.kt`、`ChatViewModelTest.kt`、`MarkdownStreamCacheTest.kt` 均串行）。

### Parallel Opportunities

- Phase 2: T002、T003、T004 可并行（不同文件）。
- Phase 3 测试: T005、T006、T007 可并行；实现阶段 T008 与 T011 可并行（不同文件），T009/T010 与 T012/T013 在不同文件可并行（注意 T010 依赖 T009，T012 依赖 T011）。
- Phase 4: T015 独立编写；T016 可与 US1 部分并行。
- Phase 5: T018、T019 可并行。
- Phase 6: T022 与 T024 设计上独立（实际测试文件与实现文件不同可并行编写，但 T024 依赖 T023 之外无冲突）。
- Phase 7: T026、T027 可并行，T028 人工验收最后执行。

---

## Parallel Example: User Story 1

```bash
# 先并行编写失败测试：
Task: "T005 新建 StreamingPublishTest.kt"
Task: "T006 更新 ChatViewModelTest.kt / ChatHistoryViewModelTest.kt（虚拟时间与实例复用断言）"
Task: "T007 新建 MarkdownStreamCacheTest.kt"

# 测试失败后并行实现纯逻辑（不同文件）：
Task: "T008 新建 StreamingPublish.kt"
Task: "T011 新建 MarkdownStreamCache.kt"

# 随后实现集成：
Task: "T009 修改 ChatViewModel.kt（发布节流）" → "T010 修改 ChatViewModel.kt（UI 模型复用）"
Task: "T012 修改 MarkdownContent.kt / MessageItems.kt" 
Task: "T013 修改 ChatScreen.kt / ChatComposer.kt / ChatTopBar.kt / ContextStatusBar.kt（参数收敛）" → "T014 修改 ChatScreen.kt（移除强制滚动）"
```

## Parallel Example: User Story 2

```bash
Task: "T015 新建 AutoFollowPolicyTest.kt"
# 观察失败后：
Task: "T016 新建 AutoFollowPolicy.kt"
Task: "T017 修改 ChatScreen.kt（接入自动跟随与底部对齐）"
```

## Parallel Example: User Story 3

```bash
Task: "T018 扩展 MarkdownStreamCacheTest.kt（围栏/部分标记/长文档）"
Task: "T019 扩展 ChatHistoryViewModelTest.kt / ChatViewModelTest.kt（切换/新建/离开取消）"
# 观察失败后：
Task: "T020 完善 MarkdownStreamCache.kt"
Task: "T021 修改 ChatViewModel.kt（切换/新建/离开取消与清理）"
```

---

## Implementation Strategy

### MVP First (User Story 1 Only)

1. 完成 Phase 1 Setup 与 Phase 2 Foundational；
2. 完成 Phase 3 US1（T005–T014），JVM 测试全绿；
3. **STOP and VALIDATE**：在模拟器验证长回复流式流畅、内容完整与排版一致（quickstart 3.1 部分场景）；
4. 此时已解决核心卡顿，可作为最小交付。

### Incremental Delivery

1. Foundational → 基础就绪；
2. US1 → 流畅发布 + 增量渲染 + 重组隔离 → 验证；
3. US2 → 自动跟随与用户阅读分离 → 验证；
4. US3 → 长会话/超长消息/部分标记与切换隔离 → 验证；
5. US4 → 生命周期/空闲/清理/诊断摘要 → 验证；
6. Polish → 全量回归、清理、文档同步与模拟器人工验收。

### Notes

- `[P]` 任务为不同文件且无未完成依赖；同一文件的任务必须串行。
- 测试先于实现并确认失败；"红-绿-重构" 每步保持测试绿。
- 日志禁止写入对话原文/标题/密钥；仅白名单数字字段。
- 不新增依赖，不修改 Room schema、模型协议、`ChatIntent`/`ChatUiState` 字段语义与既有排版规则。
- 每个检查点可停下来独立验证对应故事；提交时同步包含 `spec.md`/`plan.md`/`tasks.md` 与代码（宪法附加约束）。
