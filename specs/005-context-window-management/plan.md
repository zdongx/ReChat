# Implementation Plan: 会话上下文窗口管理与压缩摘要

**Branch**: `005-context-window-management` | **Date**: 2026-12-20 | **Spec**: [spec.md](./spec.md)

## Summary

为会话上下文增加上下文窗口管理与压缩/摘要能力：依据模型上下文容量估算当前请求上下文长度，
在接近上限时自动将较早历史压缩为可持久化、可增量更新的摘要，并用“较早历史摘要 + 最近消息
原文 + 当前用户消息”构造不超限的请求；摘要失败时确定性降级裁剪；压缩可取消、可观测；用户可
查看上下文状态并手动整理。原始消息本地存储与界面展示保持完整不变。

技术方案：
- 在 `ModelConfig` 增加 `contextWindowTokens`（默认 `32_768`，`MODEL_CONTEXT_WINDOW` 可覆盖），
  `domain/context/` 新增纯函数 `TokenEstimator` / `ContextWindowPolicy` / `ContextPlanner`
  （保守 UTF-8 字节估算、80% 触发、90% 硬上限、保留最近 ≥2 轮、摘要前缀截断等预算规划）。
- 新增非流式 `ModelCompletionClient`（OpenAI 兼容 `stream=false`）由同一已配置模型生成摘要，
  `ContextSummaryGenerator` 负责提示词、按 50% 容量分段折叠与增量合并、超时/失败处理；摘要
  以 `system` 消息前置注入对话请求（对 001 模型契约的兼容扩展）。
- Room schema v1→v2 新增 `context_summaries`（每会话 1:1，外键级联删除，迁移保留既有数据）；
  `ChatRepositoryImpl` 在流式回复前执行规划/压缩/持久化，失败降级、取消与互斥由协程 +
  `Mutex` + 可取消 Retrofit 调用保证；新增 `observeContextUsage` 与 `compactContext`。
- MVI 扩展：`ChatUiState` 增加 `context`、`isCompacting`、`inputError`、`contextNotice`；
  `ChatIntent` 增加 `CompactContext`；`StreamEvent` 增加 `Compacting`；对话页新增紧凑的
  `ContextStatusBar`（状态/占用百分比/“整理上下文”按钮/错误提示）与输入超长提示；沿用既有
  Material3/`ChatVisualTokens`，不新增依赖、不新增用户设置页。

## Technical Context

**Language/Version**: Kotlin 2.0.21（JVM 17）；只新增/修改 Kotlin 代码，不引入 Java 业务代码

**Primary Dependencies**: 沿用现有锁定版本，不新增任何依赖：
Jetpack Compose（Compose BOM 2024.12.01 / Material3）、activity-compose 1.9.3、
navigation-compose 2.8.5、lifecycle-viewmodel-compose 2.8.7、kotlinx-coroutines 1.9.0、
Room 2.6.1（runtime/ktx/compiler，KSP）、Retrofit 2.11.0、OkHttp 4.12.0、
kotlinx-serialization-json 1.7.3、DataStore Preferences 1.1.1；
Gradle 8.9、AGP 8.7.3、KSP 2.0.21-1.0.28。不引入 tokenizer、Hilt、第三方 MVI 或摘要 SDK。

**Storage**:
- Room（SQLite）schema v1 → v2：新增 `context_summaries` 表，新增 `MIGRATION_1_2`（仅建表，
  不破坏既有 `conversations`/`messages` 数据）；数据库文件仍为既有 `specktest.db`，通过
  `.addMigrations(...)` 升级，不使用破坏性迁移；导出 schema `2.json` 由 KSP 生成、不手改。
- DataStore 不变（仅 `last_active_conversation_id`）；模型配置仍来自 `BuildConfig`，新增可选
  `MODEL_CONTEXT_WINDOW`（`local.properties` / 环境变量），不入库、不写入日志。

**Testing**:
- 既有 JUnit 4.13.2、kotlinx-coroutines-test 1.9.0、MockWebServer 4.12.0；
- 遵循测试优先：每个 FR 先写失败 JVM 单元测试（纯函数/仓库/ViewModel 单测），再实现生产代码；
  既有全部 JVM 单元测试作为回归门禁。

**Target Platform**: Android 手机应用；`minSdk 26`、`targetSdk 35`、`compileSdk 35`；支持系统
浅色/深色与动态字号；仅竖屏手机形态

**Project Type**: Android 单模块移动应用（`app/`）；本特性跨 `domain/context`、`config`、
`data/remote`、`data/local`、`data/repository`、`di`、`ui/chat` 分层实现

**Performance Goals**:
- 压缩开始时 1 秒内界面显示“正在整理上下文…”；95% 摘要生成在 15 秒内完成（SC-004）；
- 未触发压缩的请求与既有行为一致，不引入额外模型调用、不增加首个流式片段延迟；
- 压缩后请求估算 ≤ 容量 80%（必要时裁剪），且任何正常请求 ≤ 容量 90% 硬上限（SC-001/SC-002）；
- 状态栏/状态更新不阻塞主线程、不干扰流式追加与列表滚动；摘要调用超时 20s 后自动降级。

**Constraints**:
- 原始消息与界面展示在任何压缩/降级/取消/失败后 100% 不变（FR-009、SC-003）；
- 会话严格隔离：摘要与请求上下文不得跨会话（FR-012）；每会话最多一份摘要；
- 摘要失败不得阻塞可容纳的回复：以确定性裁剪降级，保持旧摘要不变，后续可重试摘要（FR-015）；
- 用户停止/切换/新建/离开必须可取消压缩，不写半成品摘要、不残留空 AI 消息（FR-018/FR-019）；
- 同一会话/时刻最多一个压缩过程，重复操作不产生重复请求/摘要（FR-020）；
- 发送前超长消息必须在写库/发请求前拒绝并提示，保留输入内容（FR-017）；
- 隐私：日志/异常/UI 不记录消息原文、摘要正文、提示词、API Key；日志仅元数据白名单字段；
- 无新增依赖、无新增设置界面、无后端服务与云同步；模型容量默认 `32_768`，可由环境/本地配置
  覆盖；内部常量（80%/90%/35%/20%/50%、最近 4 条、20s 超时）按 `data-model.md` 固化。

**Scale/Scope**: 单用户本地应用；本地数据量级数十会话、每会话数十至数百条消息；上下文容量
默认 32k tokens、`MODEL_CONTEXT_WINDOW` 可调小用于验证；主要影响 `app/src/main` 约 20 个
文件（新增约 10 个）与对应测试；不改变对外发布形态与既有用户数据兼容性。

**Key Dependency Versions**: 无新增或升级依赖，全部沿用 `gradle/libs.versions.toml` 既有
锁定版本（见 `specs/001-multi-turn-chat/plan.md` 依赖版本表）；本计划不引入任何新库。
**Compatibility**:
- Room schema v1→v2 为纯增量迁移，既有会话/消息/偏好完整保留；无破坏性变更。
- 模型接口为 001 契约的兼容扩展（新增可选 `system` 摘要前缀消息与内部非流式 `stream=false`
  摘要调用）；既有 `stream=true` 请求/SSE 响应格式与解析规则不变，不要求服务端变更。
- 应用版本遵循 SemVer；本特性不涉及对外 API 破坏性变更，无需主版本递增。

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| 原则/约束 | 结论 | 计划中的落实方式 |
|---|---|---|
| I. 规格驱动开发 | PASS | 设计严格映射 `spec.md` FR-001~FR-025、SC-001~SC-010；不引入删除会话、设置页、云同步等范围外行为；`spec.md`/`plan.md`/`tasks.md` 与代码同变更同步。 |
| II. 测试优先（不可协商） | PASS | `plan.md` §FR→测试映射按“先写失败测试→实现→重构”排序；新增纯函数/客户端/仓库/ViewModel/迁移/Compose 测试覆盖全部 FR；既有测试作为回归门禁。 |
| III. 简洁性 | PASS | 不新增依赖、不新增设置 UI、不新建第二套 ViewModel；纯规划函数 + 一个摘要客户端 + 一张摘要表满足规格；失败降级采用确定性裁剪而非额外兜底机制；无投机扩展点。 |
| IV. 可观测性 | PASS | 新增压缩阶段/失败/降级/取消/超长拒绝等元数据日志事件；沿用 `RedactingLogger` 白名单并仅新增数值/枚举键；错误在 UI 显式展示（`inputError`/`contextNotice`/`ContextTooLong`），不静默吞错，不记录原文/摘要/密钥。 |
| V. 版本与兼容性 | PASS | 依赖锁定不变；应用遵循 SemVer；Room v1→v2 增量迁移保留用户数据；模型接口为兼容扩展，不改既有流式协议；无破坏性对外变更。 |
| VI. Kotlin 与 MVI 架构 | PASS | 全部 Kotlin；`ChatUiState` 不可变 + sealed `ChatIntent` + `ChatViewModel` 单向数据流；摘要/规划与界面分离；协程结构化并发（`viewModelScope`、取消 Job、可取消 Retrofit Call、互斥锁）。 |
| VII. 流式响应与多轮对话 | PASS | 压缩发生在流式请求前，不改变 `Delta` 增量展示；流式生命周期状态显式（新增 `Compacting` 阶段/`ContextTooLong` 失败）；停止/切换取消压缩与请求并保持消息一致；失败降级/重试不丢不重历史；消息状态机与顺序不回退。 |
| 附加约束：Android + Kotlin/MVI/流式 | PASS | 保持 Android 单模块、Kotlin、MVI 与流式响应；无偏离。 |
| 附加约束：密钥不入库/不泄露 | PASS | 仅复用现有 `BuildConfig` 注入；`MODEL_CONTEXT_WINDOW` 非敏感；摘要提示词/响应不写日志；不改 `local.properties` 提交策略。 |
| 附加约束：对话数据隐私 | PASS | 消息/摘要仅本地 Room 与当前会话模型请求；日志白名单脱敏；无新增 Android 权限；测试仅用合成数据。 |
| 附加约束：生成文件不手改 | PASS | Room schema `2.json` 由 KSP 重新生成；Gradle wrapper 等生成物不手改。 |
| 附加约束：偏离需记录 | PASS | 无 MUST 类规则偏离，Complexity Tracking 无需记录。 |

**Phase 0 gate**: PASS（无 NEEDS CLARIFICATION；决策与替代方案见 `research.md`）。
**Post-Phase 1 re-check**: PASS（`data-model.md`、`contracts/model-completion-contract.md`、
`contracts/ui-context-contract.md`、`quickstart.md` 均与上述原则一致，无新增偏离）。

## Project Structure

### Documentation (this feature)

```text
specs/005-context-window-management/
├── plan.md                                   # This file (/speckit-plan command output)
├── research.md                               # Phase 0 output
├── data-model.md                             # Phase 1 output
├── quickstart.md                             # Phase 1 output
├── contracts/
│   ├── model-completion-contract.md          # 摘要生成/上下文请求契约（扩展 001 model-api）
│   └── ui-context-contract.md                # 仓库/MVI/UI/日志契约
├── checklists/
│   └── requirements.md                       # 规格质量检查清单
└── tasks.md                                  # Phase 2 output (/speckit-tasks command - NOT created here)
```

### Source Code (repository root)

```text
app/
├── build.gradle.kts                          # 更新：BuildConfig.MODEL_CONTEXT_WINDOW
├── schemas/com.specktest.chat.data.local.AppDatabase/
│   ├── 1.json                                # 既有（不修改）
│   └── 2.json                                # 新增（KSP 生成，不手改）
└── src/
    ├── main/kotlin/com/specktest/chat/
    │   ├── config/
    │   │   └── ModelConfig.kt                # 更新：contextWindowTokens + fromBuildConfig 解析
    │   ├── di/
    │   │   └── AppContainer.kt               # 更新：注册摘要 DAO、迁移、CompletionClient、
    │   │                                     #       ContextSummaryGenerator、仓库新依赖
    │   ├── domain/
    │   │   ├── models/
    │   │   │   ├── ContextSummary.kt         # 新增：会话摘要领域模型
    │   │   │   └── ContextUsage.kt           # 新增：上下文占用/可压缩状态
    │   │   ├── context/
    │   │   │   ├── TokenEstimator.kt         # 新增：保守估算纯函数
    │   │   │   ├── ContextWindowPolicy.kt    # 新增：容量派生预算与常量
    │   │   │   └── ContextPlanner.kt         # 新增：自动/手动规划与请求装配纯函数
    │   │   ├── repository/
    │   │   │   └── ChatRepository.kt         # 更新：SendMessageOutcome、ManualCompactionOutcome、
    │   │   │                                 #       observeContextUsage、compactContext
    │   │   └── StreamEvent.kt                # 更新：Compacting、StreamFailure.ContextTooLong
    │   ├── data/
    │   │   ├── local/
    │   │   │   ├── AppDatabase.kt            # 更新：version=2、新增实体/DAO
    │   │   │   ├── Migrations.kt             # 新增：MIGRATION_1_2
    │   │   │   ├── ContextSummaryDao.kt      # 新增：observe/get/upsert
    │   │   │   └── entities/
    │   │   │       └── ContextSummaryEntity.kt # 新增：context_summaries 表
    │   │   ├── remote/
    │   │   │   ├── ChatCompletionDtos.kt     # 更新：非流式响应 DTO
    │   │   │   ├── ModelApiService.kt        # 更新：非流式 completeChat 调用
    │   │   │   └── ModelCompletionClient.kt  # 新增：接口 + OpenAI 兼容实现（可取消、解析）
    │   │   └── repository/
    │   │       ├── ContextSummaryGenerator.kt # 新增：提示词/分段折叠/增量摘要（调用 CompletionClient）
    │   │       └── ChatRepositoryImpl.kt     # 更新：规划、压缩、持久化、降级、互斥、观察/手动整理
    │   ├── logging/
    │   │   └── AppLogger.kt                  # 更新：白名单键与日志事件（仅元数据）
    │   └── ui/chat/
    │       ├── ChatUiState.kt                # 更新：context/isCompacting/inputError/contextNotice
    │       ├── ChatIntent.kt                 # 更新：CompactContext
    │       ├── ChatViewModel.kt              # 更新：上下文观察、压缩状态、停止/取消、超长错误
    │       ├── ChatScreen.kt                 # 更新：状态栏、按钮、输入错误、ContextTooLong 文案
    │       └── ContextStatusBar.kt           # 新增：紧凑上下文状态栏 Composable
    ├── test/kotlin/com/specktest/chat/
    │   ├── TestFixtures.kt                   # 更新：FakeContextSummaryDao/FakeModelCompletionClient 等
    │   ├── config/ModelConfigTest.kt         # 新增：容量默认/覆盖/非法值
    │   ├── domain/context/TokenEstimatorTest.kt      # 新增
    │   ├── domain/context/ContextPlannerTest.kt      # 新增
    │   ├── remote/ModelCompletionClientTest.kt       # 新增
    │   ├── repository/ContextCompactionRepositoryTest.kt # 新增
    │   ├── repository/ContextSummaryGeneratorTest.kt   # 新增：提示词/分段/折叠/失败
    │   ├── repository/ChatRepositoryImplTest.kt      # 更新：sendMessage 结果类型等
    │   ├── ui/chat/ChatViewModelTest.kt              # 更新/扩展：上下文状态、压缩中、手动整理、超长输入
    │   ├── ui/chat/ChatHistoryViewModelTest.kt       # 更新：切换取消压缩、重置上下文状态
    │   └── logging/AppLoggerTest.kt                  # 更新：新白名单键/严禁内容
```

**Structure Decision**: 延续既有单模块 `app/` 与 `data / domain / ui / di / config / logging`
分层。上下文预算与规划为无 IO 的纯 Kotlin 领域组件（易单测、无 Android 依赖）；模型摘要调用
封装在 `data/remote`；压缩编排与事务边界在 `ChatRepositoryImpl` + `ContextSummaryGenerator`；
界面沿用单一 `ChatViewModel` 与 `ChatScreen`，新增独立 `ContextStatusBar` 组件保持可读性。

## 实现要点

1. **模型配置与容量**（FR-001）
   - `ModelConfig` 增加 `contextWindowTokens: Int = DEFAULT_CONTEXT_WINDOW_TOKENS`（32_768）；
     `fromBuildConfig` 增加可选 `contextWindowRaw`，合法正整数覆盖否则回退默认；`BuildConfig`
     新增 `MODEL_CONTEXT_WINDOW` 字符串字段；`local.properties.example` 增加注释示例。
2. **估算与规划**（FR-002~FR-005、FR-008、FR-015）
   - `TokenEstimator`：`ceil(UTF-8 字节/2)` + 消息/请求固定开销；
   - `ContextWindowPolicy`：T=80% C、H=90% C、R=35% C、S=20% C、摘要输入 50% C、最近 4 条、
     超时 20s；
   - `ContextPlanner`：基线（摘要 + 覆盖边界之后，或全部消息）→ 阈值不超直接用；超阈值时
     划分保留尾部/可压缩较早历史；无 eligible 走硬上限裁剪；协商最终请求 ≤ T/H；当前消息超 H
     判 `TooLongForWindow`；提供自动与手动规划入口及纯函数测试。
3. **摘要生成与增量合并**（FR-006、FR-007、FR-010、FR-012）
   - `ModelCompletionClient.complete(config, messages)` 返回 `Success/Failed`；使用既有 Retrofit
     实例新增非流式 `completeChat`（`Call<ResponseBody>`），`suspendCancellableCoroutine` +
     `invokeOnCancellation { call.cancel() }`；解析 `choices[0].message.content`，空/畸形/错误/
     超时按 `StreamFailure` 映射；`withTimeoutOrNull(20_000)` 只吞自身超时，不吞外层取消；
   - `ContextSummaryGenerator`：构造系统指令与用户转录（含旧摘要）；按摘要输入预算分段，
     单条超预算前缀截断；逐段折叠更新累计摘要；任一段失败整体失败；只返回最终正文，不写库；
   - 仓库在互斥锁内重新读取最新消息与摘要后规划；仅在生成成功且协程仍活跃时原子 upsert
     摘要（新边界 = 最后 eligible 消息 ID，单调递增）。
4. **仓库编排与流式集成**（FR-003、FR-005、FR-009、FR-014~FR-021）
   - `sendMessage`: 写入前校验用户消息本身估算（含开销）≤ H，否则 `TooLong` 不写库；成功事务
     逻辑不变；`Ignored` 对应空白/会话不存在；
   - `streamAssistantReply`: 取 `id < assistantMessageId` 非空消息 + 摘要 → 规划：
     - 无需压缩：直接以基线消息（已有摘要前置）调用 `streamClient.stream`；
     - 需压缩且有 eligible：`emit(Compacting)` → 摘要生成 → 活跃则持久化 → 组装请求（必要时
       裁剪最旧非当前保留消息、最后截断摘要前缀）→ 流式；摘要失败：记录日志、不写摘要、按 H
       裁剪旧基线后流式（仍超 H → `Failed(ContextTooLong)`）；
     - 无 eligible：按 H 裁剪后流式或 `ContextTooLong`；
     - 取消：捕获 `CancellationException` 沿用既有 `persistStopped`（空占位删除/部分保留
       `STOPPED`），摘要生成/持久化均不留下半成品；
   - `compactContext`: 互斥锁内重读、手动规划；无 eligible → `NothingToCompact`；有则生成/持久化
     → `Completed`；失败 → `Failed`（不写、不裁剪）；取消传播不写库；
   - `observeContextUsage`: `combine(observeMessages, observeSummary)` 计算基线估算、百分比
     （floor，0..100）、isCompacted、canCompact；所有查询带 `conversationId`。
5. **持久化与迁移**（FR-011、FR-013、FR-021）
   - 新增 `ContextSummaryEntity`/`ContextSummaryDao`；`AppDatabase` v2 注册；`MIGRATION_1_2`
     建表（含外键级联），`AppContainer` `.addMigrations`；构建生成 `2.json` 提交；
   - 摘要失败/取消/进程终止不写库；重启复用已存摘要；会话删除级联清理。
6. **MVI 与界面**（FR-017、FR-022、FR-023）
   - `ChatUiState`/`ChatIntent` 按 `contracts/ui-context-contract.md` 扩展；ViewModel 新收集
     `observeContextUsage` Job（切换/重置时取消）；生成与手动整理 Job 管理取消；`StopGeneration`
     同时支持取消纯手动压缩；`Send` 处理 `TooLong` 恢复输入并设 `inputError`；输入变化清错；
     切换/新建清临时状态；失败 `ContextTooLong` 在消息错误栏展示超长文案；
   - `ContextStatusBar`：紧凑行显示状态/占用/手动按钮/失败提示；只使用既有 token；新 testTag；
     `ChatInputBar` 在 `isGenerating || isCompacting` 时展示停止并允许取消；`canSend` 排除压缩中。
7. **日志与隐私**（FR-024）
   - 新增事件与白名单键见 `contracts/ui-context-contract.md` §5；不记录任何原文/摘要/提示词/
     密钥；`AppLoggerTest` 覆盖未知字段丢弃与敏感内容不输出。
8. **FR → 测试映射（测试优先）**

| 需求 | 测试工件 |
|---|---|
| FR-001、FR-002、FR-005 | `ModelConfigTest`、`TokenEstimatorTest`、`ContextPlannerTest` |
| FR-003、FR-004、FR-008、FR-009、FR-015 | `ContextPlannerTest`、`ContextCompactionRepositoryTest` |
| FR-006、FR-007、FR-010、FR-012 | `ModelCompletionClientTest`、`ContextCompactionRepositoryTest` |
| FR-011、FR-013、FR-021 | `ContextCompactionRepositoryTest` |
| FR-014、FR-016、FR-017、FR-018、FR-019、FR-020 | `ContextCompactionRepositoryTest`、`ChatViewModelTest`、`ChatHistoryViewModelTest` |
| FR-022、FR-023 | `ChatViewModelTest` |
| FR-024、FR-025 | `AppLoggerTest`、全量 JVM 回归测试（含既有 SSE/流式/持久化测试） |

## Complexity Tracking

> **Fill ONLY if Constitution Check has violations that must be justified**

无宪法违规项，无需记录。新增的纯规划组件、摘要客户端、摘要表与状态栏均为规格 FR-001~FR-025
直接要求的最小设计，无投机性扩展。
