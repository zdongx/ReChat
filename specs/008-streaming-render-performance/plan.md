# Implementation Plan: 流式渲染性能优化

**Branch**: `008-streaming-render-performance` | **Date**: 2026-12-21 | **Spec**: [spec.md](./spec.md)

## Summary

流式回复卡顿的根因有三层：每个增量都触发 ViewModel 全量状态重建、每次内容变化都对整段 Markdown 重新解析并重建全部渲染块、每个增量都重启强制滚动动画并拉回用户。本计划以最小改动解决这三层问题，同时保持单一 `ChatUiState` 数据源、既有交互与排版完全不变：

1. **发布节流**：流式文本继续逐增量精确累积，但界面发布改为“首个增量立即 + 连续增量最多每 50ms 合并发布一次 + 终态/停止立即发布”，终止后无悬挂任务。
2. **重组与渲染隔离**：非流式消息 UI 模型实例复用；顶栏/胶囊/输入栏收敛为稳定参数跳过重组；流式 Markdown 采用“稳定前缀缓存 + 仅重解析尾部”的增量会话，块视图引用稳定以跳过已完成块；前台生命周期感知收集状态。
3. **滚动跟随与用户意图分离**：引入 `AutoFollowPolicy`；用户上滑阅读时不被拉回，回到底部或发送新消息后恢复跟随；以真实列表底部对齐，兼容高于视口的条目与关闭动画设置。
4. **可观测与清理**：终态记录不含内容的聚合摘要日志；取消/切换/停止时释放节流任务与流式渲染缓存。

不新增依赖，不修改 Room schema、模型协议、`ChatIntent`/`ChatUiState` 字段语义或 Markdown 排版规则。

## Technical Context

**Language/Version**: Kotlin 2.0.21（JVM 17）；全部为 Kotlin + Jetpack Compose 代码，不新增 Java

**Primary Dependencies**: 沿用现有锁定版本，不新增/升级依赖：Compose BOM 2024.12.01（Material3）、lifecycle 2.8.7（使用已随现有依赖传递引入的 `lifecycle-runtime-compose` 的 `collectAsStateWithLifecycle`，不新增显式依赖）、kotlinx-coroutines 1.9.0、Room 2.6.1、Retrofit/OkHttp 等。

**Storage**: 不涉及变更：Room schema 保持版本 2，无迁移；仅修改内存中的展示与发布逻辑；不修改 DataStore、消息/摘要表与仓库接口。

**Testing**:
- JUnit 4.13.2 + kotlinx-coroutines-test 1.9.0（`runTest` 虚拟时间）；
- 新增：流式发布节流纯逻辑测试、`MarkdownStreamCacheTest`、`AutoFollowPolicyTest`；更新：`ChatViewModelTest`/`ChatHistoryViewModelTest`（虚拟时间与新增契约断言）、`AppLoggerTest`（`updateCount` 白名单）；
- 测试优先（红-绿-重构）：先写失败的 JVM 测试再实现；不新增/运行仪器化测试，界面流畅度与滚动/后台行为通过 `quickstart.md` 在模拟器人工验收。

**Target Platform**: Android 手机应用；`minSdk 26`、`targetSdk 35`、`compileSdk 35`；浅色/深色主题与 100%–200% 动态字号；系统动画关闭设置。

**Project Type**: Android 单模块移动应用（`app/`）；本特性集中在 `ui/chat`、`ui/chat/markdown` 与 `logging`。

**Performance Goals**:
- 流式发布窗口 50ms（约 20Hz），最坏可见延迟 ≤ 50ms + 一帧（≤ 100ms，SC-002）；首增量立即发布；
- 中端基准设备流式 5000 字 Markdown 回复时 ≥95% 帧在 16ms 内，无可感知掉帧、无 >100ms 主线程卡顿；滚动/输入/停止可感知响应 ≤ 100ms（SC-001）；
- 1 万字单条回复生成中与静态查看可操作、滚动/停止响应 ≤ 200ms（SC-003）；200 条消息会话生成中滚动流畅（SC-004）；
- 停止 ≤ 200ms 生效且内容 100% 保留（SC-006）；上滑后 50 次增量偏移为 0（SC-005）；
- 10 轮长回复生成后空闲无持续刷新、内存无持续增长（SC-007）。

**Constraints**:
- 既有行为 100% 不变（FR-014）：发送/停止/重试/失败、上下文压缩与胶囊、历史抽屉、会话隔离、主题与动态字号、Markdown 排版与文本结果、全部既有 `testTag`；
- MVI 单一数据源：不拆分第二个 UI 状态流，不新增 Intent；`ChatUiState` 与 `MessageUiModel` 字段不变；
- 日志仅记录白名单数字字段，不含对话文本/标题（宪法 IV）；`RedactingLogger` 仅新增 `updateCount`；
- 不记录每次 flush 的日志；后台不进行组合/解析；
- 不改搜索结果/消息操作等规格外功能；不新增第三方库。

**Scale/Scope**: 单用户本地应用；修改约 5 个主源码文件、新增 2–3 个纯 Kotlin 辅助文件、约 5 个测试文件新增/更新；无数据迁移与协议变更。

**Key Dependency Versions**: 无新增或升级依赖，全部沿用 `gradle/libs.versions.toml` 锁定版本。
**Compatibility**: 无 schema/接口不兼容变更；`ChatViewModel` 新增带默认值的发布间隔构造参数（工厂默认沿用），既有调用方不受影响；应用版本遵循 SemVer，本特性无需主版本递增。

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| 原则/约束 | 结论 | 计划中的落实方式 |
|---|---|---|
| I. 规格驱动开发 | PASS | 设计映射 `spec.md` FR-001~FR-016、SC-001~SC-008；`spec.md`/`plan.md`/`tasks.md`/`data-model.md`/`contracts/`/`quickstart.md` 与代码同变更提交；不引入规格外功能。 |
| II. 测试优先（不可协商） | PASS | 先写失败的发布节流、`MarkdownStreamCache`、`AutoFollowPolicy`、ViewModel 实例复用/停止/清理、日志白名单测试，再实现；既有 JVM 测试作为回归门禁；每条 FR 有对应 JVM 测试或人工验收（见 FR→测试映射）。不新增仪器化测试（项目约定）。 |
| III. 简洁性 | PASS | 不新增依赖；发布节流用默认参数的最小实现；Markdown 增量缓存限定在现有解析规则内；不新增 Intent/持久化字段；仅保留 FR-012/FR-003/FR-006 所需的最小新抽象（`MarkdownStreamCache`、`AutoFollowPolicy`、发布节流），其余用既有结构完成。 |
| IV. 可观测性 | PASS | 终态记录一次 `stream_render_summary`（`chunkCount`/`updateCount`/`durationMs`/`phase`，失败附 `errorType`）；错误路径同样记录；异常沿用 `markdown_render_failed`；日志经 `RedactingLogger` 过滤，不含对话原文、标题或密钥。 |
| V. 版本与兼容性 | PASS | 依赖版本不变；Room schema v2 不变；`ChatUiState`/`MessageUiModel`/`ChatIntent` 字段与语义不变；`ChatViewModel` 新增带默认值的可选参数；testTag 与既有行为契约保持；无需主版本递增。 |
| VI. Kotlin 与 MVI 架构 | PASS | 全部 Kotlin；`ChatUiState` 仍为唯一不可变状态源，用户意图仍经 `ChatIntent`；节流、缓存、跟随策略均为 ViewModel/纯逻辑，界面仅按不可变状态渲染；协程均绑定 `viewModelScope`/组合作用域，终止、切换、离开时取消未完成工作（结构化并发）。 |
| VII. 流式响应与多轮对话 | PASS | 流式增量仍即时接收、内容不丢失/不重复/不回退；生命周期状态（发送中/生成中/已停止/已中断/失败）显式保留；停止仍释放资源并保持展示与历史一致；错误可重试；多轮上下文与取消语义不变。 |
| 附加约束：Android + Kotlin/MVI/流式 | PASS | 保持 Android 单模块、Kotlin、MVI 与流式；无偏离。 |
| 附加约束：密钥/隐私 | PASS | 不触碰 `local.properties`/`BuildConfig`/网络层；日志白名单仅数字字段，不记录对话内容。 |
| 附加约束：生成文件不手改 | PASS | 不修改生成文件；无数据库 schema 变化。 |
| 附加约束：偏离需记录 | PASS | 无 MUST 类规则偏离，Complexity Tracking 无需记录。 |

**Phase 0 gate**: PASS（无 NEEDS CLARIFICATION；技术决策见 `research.md` R-1~R-9）。
**Post-Phase 1 re-check**: PASS（`data-model.md`、`contracts/streaming-render-contract.md`、`quickstart.md` 与上述原则一致，无新增偏离）。

## Project Structure

### Documentation (this feature)

```text
specs/008-streaming-render-performance/
├── plan.md                                  # This file (/speckit-plan command output)
├── research.md                              # Phase 0 output
├── data-model.md                            # Phase 1 output
├── quickstart.md                            # Phase 1 output
├── contracts/
│   └── streaming-render-contract.md         # 发布/渲染/跟随/清理/观测契约与测试映射
├── checklists/
│   └── requirements.md                      # 规格质量检查清单
└── tasks.md                                 # Phase 2 output (/speckit-tasks command - NOT created here)
```

### Source Code (repository root)

```text
app/src/
├── main/kotlin/com/specktest/chat/
│   ├── logging/AppLogger.kt                     # 更新：allowedKeys 新增 updateCount
│   └── ui/chat/
│       ├── ChatViewModel.kt                     # 更新：前缘+尾部合并发布、窗口任务、终态立即发布、非流式 MessageUiModel 复用、清理、终态摘要日志
│       ├── StreamingPublish.kt                  # 新增：流式发布节流纯逻辑/窗口决策（可注入间隔）
│       ├── AutoFollowPolicy.kt                  # 新增：自动跟随状态转换纯函数
│       ├── ChatScreen.kt                        # 更新：生命周期感知收集、移除按内容长度强制滚动、接入 AutoFollowPolicy 与底部对齐滚动、收敛子组件参数
│       ├── ChatComposer.kt                      # 更新：接收最小稳定参数（或派生子状态），流式更新时不重组
│       ├── ChatTopBar.kt                        # 更新（如需要）：参数稳定化
│       ├── ContextStatusBar.kt                  # 更新（如需要）：参数稳定化
│       ├── MessageItems.kt                      # 更新：流式/非流式 Markdown 渲染路径与块视图稳定参数
│       └── markdown/
│           ├── MarkdownStreamCache.kt           # 新增：稳定边界切分、增量解析/渲染、稳定块复用、token 失效
│           └── MarkdownContent.kt               # 更新：接入流式缓存与引用稳定块视图、保留降级路径
└── test/kotlin/com/specktest/chat/
    ├── TestFixtures.kt                          # 更新（如需要）：日志/仓库测试辅助
    ├── logging/AppLoggerTest.kt                 # 更新：updateCount 白名单与脱敏
    └── ui/chat/
        ├── StreamingPublishTest.kt              # 新增：发布节流/合并/终态/停止语义（虚拟时间）
        ├── AutoFollowPolicyTest.kt              # 新增：跟随状态转换
        ├── ChatViewModelTest.kt                 # 更新：虚拟时间、实例复用、停止/清理/日志断言
        ├── ChatHistoryViewModelTest.kt          # 更新：切换/新建取消节流任务与内容保留
        └── markdown/
            └── MarkdownStreamCacheTest.kt       # 新增：所有前缀等价、稳定块复用、未闭合围栏、token 失效、异常降级
```

**Structure Decision**: 延续单 `app` 模块与 `data / domain / ui` 分层。本特性只改动 `ui/chat`（含 `markdown` 子包）与 `logging`；纯逻辑（发布节流、增量 Markdown 缓存、自动跟随策略）抽成不依赖 Compose 的 Kotlin 代码以保证 JVM 可测；Compose 文件保持由 `ChatUiState` 驱动的无状态展示，不引入第二个 UI 状态源。数据层、领域层、仓库与协议零改动。

## 实现要点

1. **流式发布节流（FR-001、FR-002、FR-004、FR-010；契约 §1）**
   - `beginStream`：重置计数与缓冲，沿用现有立即发布。
   - `Delta`：立即追加完整累积内容；通过可注入的发布窗口（默认 50ms）做前缘即发、窗口内合并、尾部最迟一个窗口发布；其他 `sync()` 路径保持即时并自然包含最新累积内容。
   - 终态（完成/失败/中断/停止/重试开始）：先发布终态完整内容，再取消窗口任务并清理；停止沿用 005 空内容移除占位规则；停止/切换/新建后无后续发布。
   - 终态记录 `stream_render_summary`（`phase`、`chunkCount`、`updateCount`、`durationMs`，失败附 `errorType`）。

2. **消息模型复用与重组隔离（FR-003、FR-004、FR-013；契约 §2）**
   - `sync()` 维护上一次 `MessageUiModel` 缓存：非流式、未变化消息复用实例，仅流式消息创建新实例。
   - `ChatScreen` 将顶栏、上下文胶囊、输入栏所需字段收敛为稳定参数/不可变子状态（字段不改 `ChatUiState` 契约），使流式更新不触发输入框、胶囊、顶栏重组。
   - 使用现有依赖传递提供的 `collectAsStateWithLifecycle()`（生命周期 `STARTED` 及以上收集）实现前台感知状态收集；后台停止界面渲染；终态仍即时发布，返回前台立即显示最新内容。

3. **增量 Markdown 渲染（FR-008、FR-009、FR-015；契约 §3）**
   - `MarkdownStreamCache`：按“非未闭合围栏内空行后的顶层块边界”维护稳定前缀；保留稳定块解析/渲染结果与视图包装实例；每次增量只重新解析新增稳定段与待定尾部并拼装；token 变化全量失效。
   - `MarkdownContent`/`MessageItems`：`STREAMING` 时使用按消息持有的流式会话，块列表用引用稳定的视图包装，未变化块跳过组合与测量；离开 `STREAMING` 后走一次性完整构建（最终渲染与历史一致）并释放缓存；异常降级沿用纯文本 + `markdown_render_failed`。
   - 保持 006/007 全部块样式与排版规则。

4. **自动跟随与底部对齐（FR-005、FR-006、FR-007；契约 §4）**
   - `AutoFollowPolicy` 纯状态机：`SessionLoaded`/`NewMessageSent` 重置为跟随；用户滚动离开底部暂停、回到底部恢复；程序化滚动与内容增长不改变状态。
   - `ChatScreen` 移除按内容长度 key 的 `animateScrollToItem`；通过 `snapshotFlow` 观察滚动/布局判定用户位于底部与否并驱动策略；跟随开启时在节流发布后基于布局差值滚到真实列表底部（非动画，兼容关闭动画与超高条目）；发送新消息、切换/新建会话后定位底部。
   - 候选实现：先定位到末条目、再按 `layoutInfo` 计算最后条目底部超出视口的高度补滚动；短列表不产生滚动。

5. **资源清理与空闲（FR-010~FR-013、FR-016；契约 §5）**
   - 流式窗口任务、流式 Markdown 缓存（组合释放/离开流式状态）、跟随协程均随终态、切换、新建、离开或组合销毁取消；已结束消息不保留流式缓存。
   - 空闲无定时任务、无滚动触发。

6. **FR → 测试映射（测试优先，JVM + 人工验收）**

| 需求 | 自动化 / 验收 |
|---|---|
| FR-001、FR-002、FR-004（发布节奏与内容一致） | `StreamingPublishTest`、`ChatViewModelTest`（虚拟时间） + quickstart 3.1 |
| FR-003（仅流式消息变化） | `ChatViewModelTest`（非流式 `MessageUiModel` 引用相等） + quickstart 3.1 |
| FR-005、FR-006（自动跟随） | `AutoFollowPolicyTest` + quickstart 3.2 |
| FR-007（长会话滚动稳定） | 既有测试回归 + quickstart 3.3 |
| FR-008、FR-009（超长回复与部分 Markdown） | `MarkdownStreamCacheTest` + quickstart 3.3 |
| FR-010（停止与终止后静止） | `ChatViewModelTest` + quickstart 3.1/3.4 |
| FR-011、FR-013（切换/后台与恢复） | `ChatHistoryViewModelTest`、`ChatViewModelTest` + quickstart 3.4 |
| FR-012、FR-016（空闲与资源稳定） | `ChatViewModelTest`（无悬挂任务/缓存释放） + quickstart 3.4 |
| FR-014（既有行为回归） | 全量既有 JVM 测试 + quickstart 3.5 |
| FR-015（降级与可观测） | `AppLoggerTest`、`ChatViewModelTest`（摘要字段不含内容）、`MarkdownStreamCacheTest`（异常降级） |
| SC-001、SC-004、SC-007（帧率/内存） | quickstart 3.3/3.4 人工 Profiler/gfxinfo 验收（无仪器化测试） |

## Complexity Tracking

> **Fill ONLY if Constitution Check has violations that must be justified**

无宪法违规项，无需记录。新增的发布节流逻辑、`MarkdownStreamCache`、`AutoFollowPolicy` 与日志白名单字段分别直接对应 FR-001~FR-004、FR-008~FR-009、FR-005~FR-006、FR-015 的最小设计；不引入依赖、持久化结构或第二个状态源。
