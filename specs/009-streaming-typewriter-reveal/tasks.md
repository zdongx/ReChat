---
description: "Task list for streaming typewriter reveal"
---

# Tasks: 流式回复逐字显示

**Input**: Design documents from `/specs/009-streaming-typewriter-reveal/`

**Prerequisites**: plan.md, spec.md, research.md, data-model.md, contracts/typewriter-reveal-contract.md, quickstart.md

**Tests**: 包含 JVM 单元测试任务（宪法 II 测试优先）；不新增/运行仪器化测试，界面行为通过 quickstart 模拟器人工验收。

## Format: `[ID] [P?] [Story] Description`

- **[P]**: 可并行（不同文件，无未完成依赖）
- **[Story]**: US1–US3
- 所有任务含文件路径

## Phase 1: Setup

- [X] T001 确认无依赖变更并记录基线：检查 `gradle/libs.versions.toml`/`app/build.gradle.kts` 无需修改，运行 `./gradlew :app:testDebugUnitTest` 确认 008 基线通过。

## Phase 2: Foundational

> 无跨故事共享实现；US1 的纯逻辑组件按其测试先行实现。本阶段仅确认测试辅助可复用（既有 `MainDispatcherRule` 等）。

- [X] T002 [P] 确认 `app/src/test/kotlin/com/specktest/chat/TestFixtures.kt` 无需新增测试辅助即可支撑新测试（仅在需要时补充纯测试工具）。

## Phase 3: User Story 1 - 流式回复按字符平滑逐字显示 (Priority: P1) 🎯 MVP

**Goal**：帧驱动逐字揭示、积压自适应加速、字素安全、首字符及时、最终内容一致。

### Tests for User Story 1 ⚠️（先写测试并确认失败）

- [X] T003 [P] [US1] 新建 `app/src/test/kotlin/com/specktest/chat/ui/chat/TypewriterRevealTest.kt`：断言默认速率与小数累加（60fps 下平均速率符合）、积压自适应加速、速率上限、无效 dt/target、`reset()`（对应契约 §1.1 与 `data-model.md` §2 `TypewriterReveal.baseUnitsPerSecond`/`maxUnitsPerSecond`/`accelerationPerUnit`/`accumulatedUnits`）。
- [X] T004 [P] [US1] 新建 `app/src/test/kotlin/com/specktest/chat/ui/chat/GraphemeTextTest.kt`：断言中英文计数、emoji 代理对完整、组合字符不拆、空串、截取前缀与越界钳制（对应契约 §1.2 与 `data-model.md` §3 `GraphemeText.boundaries`/`unitCount`）。

### Implementation for User Story 1

- [X] T005 [US1] 新建 `app/src/main/kotlin/com/specktest/chat/ui/chat/TypewriterReveal.kt`：按契约实现速率模型、小数累加器、积压加速与 `reset()`（对应 `data-model.md` §2 字段约束）。
- [X] T006 [US1] 新建 `app/src/main/kotlin/com/specktest/chat/ui/chat/GraphemeText.kt`：按契约实现字素边界与前缀截取（对应 `data-model.md` §3）。
- [X] T007 [US1] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/MessageItems.kt`：新增助手消息内容展示组件，使用 `remember(message.id)` 保存 `revealedUnits` 与 `TypewriterReveal`，`LaunchedEffect` + `withFrameNanos` 逐帧推进并首帧至少显示 1 单位；将 `substringForUnits` 前缀传给 `MarkdownContent(streaming = true)`；保持既有光标、状态行与 `testTag`（对应 `data-model.md` §4 `StreamingAssistantContent.revealedUnits`/`reveal`/`lastFrameNanos`；契约 §2.1、§2.2、§2.9）。

**Checkpoint**：US1 可独立验证——JVM 新测试通过；模拟器生成回复时逐字平滑、无整段跳出。

## Phase 4: User Story 2 - 完成、停止、后台与切换下的显示一致性 (Priority: P1)

**Goal**：完成收尾 ≤150ms 后静态一致；停止/失败/中断立即完整；后台返回直接显示最新内容；重试/切换重置进度。

### Tests for User Story 2 ⚠️（先写测试并确认失败）

- [X] T008 [P] [US2] 扩展 `app/src/test/kotlin/com/specktest/chat/ui/chat/TypewriterRevealTest.kt`：新增收尾模式 `draining=true` 断言——任意积压量在 `drainWindowSeconds + 一帧` 内达到目标，且不越过目标（对应契约 §1.1/§2.3；`data-model.md` §2 `drainWindowSeconds`）。

### Implementation for User Story 2

- [X] T009 [US2] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/MessageItems.kt`：实现状态切换——`COMPLETED` 且未显示完时以收尾模式继续并播完后切静态完整渲染；`STOPPED`/`FAILED`/`INTERRUPTED` 立即设为完整长度并退出循环；帧间隔 >0.5s（后台返回）直接追平；新消息/重试重新从 0 开始；历史已完成消息直接静态显示；非流式后切换 `MarkdownContent(streaming = false)`（对应 `data-model.md` §4.1 状态转换表；契约 §2.3~§2.6）。

**Checkpoint**：US2 可独立验证——人工验收 quickstart 3.2、3.3；既有 `ChatViewModelTest`/`ChatHistoryViewModelTest` 行为不变。

## Phase 5: User Story 3 - 动画的资源开销与可访问性 (Priority: P2)

**Goal**：空闲无帧循环、动画关闭直接显示、长回复流畅、主题字号不丢状态。

### Tests for User Story 3 ⚠️（先写测试并确认失败）

- [X] T010 [P] [US3] 扩展 `app/src/test/kotlin/com/specktest/chat/ui/chat/TypewriterRevealTest.kt`：覆盖边界情况——无积压不推进、超大 dt 不越界、重置后行为确定，确保控制器自身无持续累积副作用（对应契约 §1.1、§2.8）。

### Implementation for User Story 3

- [X] T011 [US3] 修改 `app/src/main/kotlin/com/specktest/chat/ui/chat/MessageItems.kt`：接入既有系统动画关闭检测（`Settings.Global.ANIMATOR_DURATION_SCALE`），关闭时始终使用完整长度、不启动帧循环；确保 `LaunchedEffect` 在完成/停止/失败或历史消息时退出、不持续请求帧（对应 `data-model.md` §4.1；契约 §2.7、§2.8）。

**Checkpoint**：US3 可独立验证——人工验收 quickstart 3.4；生成结束后 Profiler 无持续帧活动。

## Phase 6: Polish & Cross-Cutting Concerns

- [X] T012 [P] 运行 `./gradlew :app:testDebugUnitTest` 与 `./gradlew :app:assembleDebug`，确认 0 失败、无新增警告/错误。
- [X] T013 [P] 清理代码与文档同步：移除无用调用（`app/src/main/kotlin/com/specktest/chat/ui/chat/`），更新 `README.md` 功能列表中的流式展示描述；如实现与设计有差异同步更新 `specs/009-streaming-typewriter-reveal/` 文档（宪法 I、III）。
- [ ] T014 按 `specs/009-streaming-typewriter-reveal/quickstart.md` §3.1–3.5 在模拟器完成人工验收：逐字显示/积压追赶/emoji/Markdown、完成/停止/失败/重试/切换、后台返回、动画关闭、空闲帧、1 万字长回复与回归；记录偏离并修复。

## Dependencies & Execution Order

- Setup → Foundational → US1（T003–T007）→ US2（T008–T009）→ US3（T010–T011）→ Polish（T012–T014）。
- US1 的测试 T003/T004 先写并确认失败；US2/US3 扩展测试先于对应实现修改。
- 同一文件 `MessageItems.kt`（T007→T009→T011）与 `TypewriterRevealTest.kt`（T003→T008→T010）任务串行；测试文件 T003 与 T004 可并行。
- T012 与 T013 可并行；T014 最后执行。

## Parallel Example

```bash
Task: "T003 新建 TypewriterRevealTest.kt"
Task: "T004 新建 GraphemeTextTest.kt"
# 失败后并行实现：
Task: "T005 新建 TypewriterReveal.kt"
Task: "T006 新建 GraphemeText.kt"
```

## Implementation Strategy

1. 完成 Phase 1/2；
2. 完成 US1（逐字核心）→ JVM 测试通过 → 模拟器冒烟逐字效果；
3. 完成 US2（终态/后台/切换一致性）；
4. 完成 US3（动画关闭/空闲）；
5. Polish：全量测试、构建、文档更新与人工验收。
