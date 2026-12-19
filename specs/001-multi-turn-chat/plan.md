# Implementation Plan: 基础多轮文本对话

**Branch**: `001-multi-turn-chat` | **Date**: 2026-12-19 | **Spec**: [spec.md](./spec.md)

**Input**: 使用 Kotlin + Jetpack Compose + MVVM/MVI + Coroutines/Flow + Room +
Retrofit/OkHttp（SSE 流式）+ DataStore；开发阶段模型接口可配置，API Key 从 local.properties
注入，不提交到 Git；先实现本地可运行 Demo，不引入后端服务。

## Summary

在 Android 端实现基础多轮文本对话 MVP：会话创建与切换、消息发送、AI 回复经 SSE 流式增量展示、
停止生成、失败重试，以及会话与消息的本地持久化与恢复。

技术方案：单 `app` 模块 Android 应用，Kotlin + Jetpack Compose；界面层采用 MVI 单向数据流
（不可变 UiState + sealed UiIntent + ViewModel）；Room 持久化会话与消息，DataStore 保存上次打开的
会话；Retrofit + OkHttp 调用可配置的 OpenAI 兼容 Chat Completions 接口并以 SSE 增量读取；
Kotlin 协程与 Flow 驱动流式更新、取消与结构化并发；开发阶段 API Key 等模型配置由
`local.properties` 注入 `BuildConfig`，不入库；应用直连模型服务，不引入后端服务。

## Technical Context

**Language/Version**: Kotlin 2.0.21（JVM 17）；不使用 Java 业务代码

**Primary Dependencies**: Jetpack Compose（Compose BOM 2024.12.01、Material3）、
activity-compose 1.9.3、navigation-compose 2.8.5、lifecycle-viewmodel-compose 2.8.7、
kotlinx-coroutines 1.9.0、Room 2.6.1（room-runtime / room-ktx / room-compiler，KSP）、Retrofit 2.11.0、OkHttp 4.12.0、
kotlinx-serialization-json 1.7.3、DataStore Preferences 1.1.1；
Gradle 8.9、AGP 8.7.3、KSP 2.0.21-1.0.28。不引入 Hilt、第三方 MVI 框架、Paging 或后端服务。

**Storage**: Room（SQLite，本地数据库，schema v1）；DataStore Preferences（非敏感偏好：
上次打开的会话 ID）；模型配置读取自 `BuildConfig`（由 `local.properties` 注入）。

**Testing**: JUnit 4.13.2、kotlinx-coroutines-test 1.9.0、OkHttp MockWebServer 4.12.0（JVM
单元测试）；Room 内存数据库 + Android 仪器化测试；Compose UI Test（`compose-ui-test-junit4`、
androidx.test.ext:junit 1.2.1）。遵循测试优先：先写测试并观察失败，再实现生产代码。

**Target Platform**: Android 手机应用；`minSdk 26`（Android 8.0）、`targetSdk 35`、
`compileSdk 35`；仅支持竖屏手机形态。调试用本地模型接口（OpenAI 兼容 SSE），无需账号。

**Project Type**: Android 单模块移动应用（`app` 模块）

**Performance Goals**:
- 正常网络下，发送消息后 2 秒内开始逐段显示 AI 回复（SC-001）；
- 触发停止生成后 1 秒内停止内容追加（SC-003）；
- 流式追加不阻塞主线程：生成期间界面可滚动、可编辑输入框、无明显卡顿（SC-009）；
- 流式片段按到达顺序 100% 增量展示，无重复、乱序、回退（SC-002）。

**Constraints**:
- 单机单用户、本地数据，不引入后端服务、不做云同步；不含语音、图片、账号系统；
- 模型接口在开发阶段可配置：`MODEL_BASE_URL`、`MODEL_NAME`、`MODEL_API_KEY` 经
  `local.properties` 注入 `BuildConfig`（`MODEL_API_KEY` 为空时回退读取环境变量
  `OPENROUTER_API_KEY`）；API Key 不得提交到 Git、不得写入日志或对话内容；
- 应用直连模型服务，采用 OpenAI 兼容 Chat Completions SSE 协议（见
  `contracts/model-api.md`）；
- 同一时刻全局仅允许一个进行中的生成；生成期间禁用发送与重复重试；
- 密钥安全提示：把 API Key 打进 APK 仅适用于本地开发 Demo，正式发布须改为后端代理
  （本版本明确不实现后端）。

**Scale/Scope**: 单用户本地应用；2 个主要界面（会话列表、对话页）；本地数据量级为数十个会话、
每个会话数十至数百条消息；一次仅一个活跃流式生成；无多进程/多设备场景。

**Key Dependency Versions（必须锁定并保持一致）**

| 依赖 | 版本 | 用途与引入理由 |
|---|---|---|
| Kotlin / KSP | 2.0.21 / 2.0.21-1.0.28 | 主语言；KSP 用于 Room 注解处理 |
| AGP / Gradle | 8.7.3 / 8.9 | Android 构建，wrapper 锁定 Gradle |
| Compose BOM | 2024.12.01 | Compose UI 与 Material3，统一版本 |
| activity-compose / navigation-compose | 1.9.3 / 2.8.5 | 单 Activity + 两页面路由 |
| lifecycle-viewmodel-compose | 2.8.7 | ViewModel 与 Compose 集成 |
| kotlinx-coroutines | 1.9.0 | 异步、Flow、结构化并发、测试 |
| Room | 2.6.1 | 会话/消息本地数据库，Flow 查询 |
| Retrofit / OkHttp | 2.11.0 / 4.12.0 | SSE 流式 HTTP 调用与取消 |
| kotlinx-serialization-json | 1.7.3 | 解析 SSE JSON 载荷，编译期安全 |
| DataStore Preferences | 1.1.1 | 上次活跃会话等非敏感偏好 |
| 测试库 | JUnit 4.13.2、coroutines-test 1.9.0、MockWebServer 4.12.0、compose-ui-test-junit4、androidx.test.ext:junit 1.2.1 | 单元/集成/UI 测试 |

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| 原则/约束 | 结论 | 计划中的落实方式 |
|---|---|---|
| I. 规格驱动开发 | PASS | 所有设计与后续任务均映射到 `spec.md` 的 FR-001~FR-021 与 US1~US6；不引入语音、图片、账号等范围外行为；规格、计划、任务随代码同变更更新。 |
| II. 测试优先（不可协商） | PASS | `research.md` 给出 FR→测试映射；`tasks.md` 按“先写失败测试→实现→重构”排序；覆盖 SSE 解析、ViewModel 流式/停止/重试、Room 恢复、Compose UI。 |
| III. 简洁性 | PASS | 单 `app` 模块；手动依赖注入（`AppContainer`），不引入 Hilt/第三方 MVI/Paging；依赖限定在用户指定栈加必要的 Compose 导航与 JSON 序列化，均已说明理由；不做投机性抽象。 |
| IV. 可观测性 | PASS | 统一日志标签与事件名（请求开始/失败、流式开始/结束、停止、重试），只记录状态、耗时、错误类型；绝不记录消息文本、API Key 或用户身份；错误在 UI 中显式展示。 |
| V. 版本与兼容性 | PASS | 依赖版本锁定于 `gradle/libs.versions.toml`；应用版本遵循 SemVer；SSE 接口按 OpenAI 兼容契约实现，接口不兼容变更需在计划中附迁移说明。 |
| VI. Kotlin 与 MVI 架构 | PASS | 仅 Kotlin；Compose 界面只依据不可变 `UiState` 渲染，用户操作以 sealed `UiIntent` 上报；Room 为单一数据源，ViewModel 通过 StateFlow 派生界面状态；协程结构化并发（`viewModelScope`、取消即关闭流）。 |
| VII. 流式响应与多轮对话 | PASS | 基于 OkHttp 响应体增量解析 SSE 并以 `Flow` 发送增量；消息状态显式建模（生成中/已完成/已停止/失败/已中断）；按会话取完整有序历史构建上下文；停止=取消协程并关闭 OkHttp 调用；失败/中断可重试且替换原回复不重复；流式追加单调不回退。 |
| 附加约束：Android + Kotlin/MVI/流式 | PASS | 上述技术栈与架构完全符合；`minSdk`/`targetSdk`、Kotlin 与关键依赖版本已在本计划明确。 |
| 附加约束：密钥不入库 | PASS | `local.properties` 加入 `.gitignore`，提供无密钥的 `local.properties.example`；`BuildConfig` 字段不打印；日志与测试夹具均不含真实密钥。 |
| 附加约束：对话数据隐私 | PASS | 消息仅存本地 Room、不上传除模型请求外的任何服务；日志脱敏（不输出消息内容）；无 Android 敏感权限需求。 |
| 附加约束：生成文件不手改 | PASS | Gradle wrapper 与 Room schema 导出等生成物不手工修改。 |
| 附加约束：偏离需记录 | PASS | 无 MUST 类规则偏离，Complexity Tracking 无需记录。 |

**Phase 0 gate**: PASS（无 NEEDS CLARIFICATION，关键决策见 `research.md`）。
**Post-Phase 1 re-check**: PASS（数据模型、SSE 契约、UI 契约与快速验证指南均与上述原则一致，
无新增偏离）。

## Project Structure

### Documentation (this feature)

```text
specs/001-multi-turn-chat/
├── plan.md              # This file (/speckit-plan command output)
├── research.md          # Phase 0 output (/speckit-plan command)
├── data-model.md        # Phase 1 output (/speckit-plan command)
├── quickstart.md        # Phase 1 output (/speckit-plan command)
├── contracts/
│   ├── model-api.md     # SSE 模型接口契约
│   └── ui-contract.md   # MVI 界面状态/意图契约
├── checklists/
│   └── requirements.md  # 规格质量检查清单
└── tasks.md             # Phase 2 output (/speckit-tasks command - NOT created by /speckit-plan)
```

### Source Code (repository root)

```text
app/
├── build.gradle.kts
└── src/
    ├── main/
    │   ├── AndroidManifest.xml
    │   └── kotlin/com/specktest/chat/
    │       ├── SpeckTestApplication.kt
    │       ├── MainActivity.kt
    │       ├── di/AppContainer.kt
    │       ├── config/ModelConfig.kt
    │       ├── data/
    │       │   ├── local/
    │       │   │   ├── AppDatabase.kt
    │       │   │   ├── ConversationDao.kt
    │       │   │   ├── MessageDao.kt
    │       │   │   ├── entities/ConversationEntity.kt
    │       │   │   ├── entities/MessageEntity.kt
    │       │   │   └── Converters.kt
    │       │   ├── prefs/AppPreferencesDataStore.kt
    │       │   ├── remote/
    │       │   │   ├── ModelApiService.kt
    │       │   │   ├── SseParser.kt
    │       │   │   ├── ChatCompletionDtos.kt
    │       │   │   └── ModelStreamClient.kt
    │       │   └── repository/ChatRepositoryImpl.kt
    │       ├── domain/
    │       │   ├── models/Conversation.kt, Message.kt, MessageStatus.kt
    │       │   ├── repository/ChatRepository.kt
    │       │   └── StreamEvent.kt
    │       └── ui/
    │           ├── conversations/ConversationListScreen.kt,
    │           │                 ConversationListViewModel.kt,
    │           │                 ConversationListUiState.kt
    │           ├── chat/ChatScreen.kt, ChatViewModel.kt,
    │           │        ChatUiState.kt, ChatIntent.kt
    │           ├── navigation/AppNavHost.kt
    │           └── theme/Theme.kt
    ├── test/kotlin/com/specktest/chat/
    │   ├── remote/SseParserTest.kt, ModelStreamClientTest.kt
    │   ├── repository/ChatRepositoryImplTest.kt
    │   ├── ui/chat/ChatViewModelTest.kt
    │   └── ui/conversations/ConversationListViewModelTest.kt
    └── androidTest/kotlin/com/specktest/chat/
        ├── data/ChatPersistenceAndRecoveryTest.kt
        ├── ui/ChatScreenTest.kt
        └── ui/ConversationListScreenTest.kt
build.gradle.kts
settings.gradle.kts
gradle.properties
gradle/libs.versions.toml
gradle/wrapper/...
gradlew, gradlew.bat
.gitignore
local.properties.example
```

**Structure Decision**: 采用单模块 Android 应用（`app/`），按 `data / domain / ui / di / config`
分层；文档工件位于 `specs/001-multi-turn-chat/`。Room 为唯一本地数据源，DataStore 仅保存上次活跃
会话 ID，模型配置经 `local.properties` → `BuildConfig` 注入。

## Complexity Tracking

> **Fill ONLY if Constitution Check has violations that must be justified**

无宪法违规项，无需记录。
