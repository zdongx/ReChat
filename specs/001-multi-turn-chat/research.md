# Research: 基础多轮文本对话

**Feature**: `specs/001-multi-turn-chat/spec.md` | **Date**: 2026-12-19

本文件记录 Phase 0 的技术决策、备选方案评估，以及需求到测试的映射。`plan.md` 的
Technical Context 中无未决项（无 NEEDS CLARIFICATION）。

## D1. 模型接口协议与配置方式

**Decision**:
- 采用 **OpenAI 兼容的 Chat Completions 流式接口**：`POST {MODEL_BASE_URL}/chat/completions`，
  请求体含 `model`、`messages`（`role` + `content`）与 `stream: true`，响应为 SSE。
- 开发阶段通过 `local.properties` 提供三项配置：`MODEL_BASE_URL`、`MODEL_NAME`、
  `MODEL_API_KEY`；Gradle 在 `build.gradle.kts` 中读取并写入 `BuildConfig` 字段
  （`MODEL_BASE_URL`、`MODEL_NAME`、`MODEL_API_KEY`）。
- `local.properties` 列入 `.gitignore`；仓库仅提交 `local.properties.example`（占位值，无真实密钥）。
- 若配置缺失或为空白，不崩溃；发起请求时按“配置错误”失败并展示可读提示，支持补全配置后重试。
- 兼容性说明：这是本地 Demo 的直连方案，APK 中会包含 API Key，仅用于开发验证；正式发布必须改
  由后端代理持钥（本版本不引入后端，属于已知且接受的开发阶段折中）。

**Rationale**: 类豆包/Ark 及多数主流模型服务都兼容 OpenAI Chat Completions 协议；把 Base URL
与模型名可配置即可在不同模型服务间切换，无需改代码。`BuildConfig` 注入避免密钥进入源码与 Git。

**Alternatives considered**:
- 在代码中硬编码服务地址/模型名：无法满足“接口可配置”，排除。
- 运行时在应用内提供设置页面修改 Base URL/模型名：规格未要求设置 UI，且会增加范围与 UI 复杂度，
  排除（仅预留 `ModelConfig` 数据对象，读取处可替换来源）。
- 引入后端代理：用户明确要求“不引入后端服务”，排除。

## D2. SSE 流式实现与取消

**Decision**:
- Retrofit 声明 `@Streaming @POST("chat/completions")`，返回
  `Response<ResponseBody>`；OkHttp 提供连接/读取超时配置（connect 15s、read 60s、write 15s），
  不设置整体 callTimeout（长流式响应需要持续读取）。
- 自研 `SseParser`（纯 Kotlin，可 JVM 单测）按行解析 SSE：识别 `data:` 字段（支持多行 data
  拼接）、忽略空行/注释行/`event:`/`id:`/`retry:`；将 `data` 载荷按 SSE 事件边界转出，遇到
  `data: [DONE]` 结束；JSON 使用 `kotlinx.serialization`（`ignoreUnknownKeys = true`）解析
  `choices[0].delta.content`，空 delta 或 `content == null` 忽略。
- `ModelStreamClient` 用 `flow {}` 在 `Dispatchers.IO` 读取 Okio `BufferedSource`，逐片段
  `emit(StreamEvent.Delta(text))`；使用 `awaitClose`/`finally` 关闭响应并取消 OkHttp `Call`，
  保证协程取消（停止生成）能立即断开网络读取。
- 结束规则：收到 `data: [DONE]` 视为本次流正常结束；若在收到 `[DONE]` 之前连接关闭（意外 EOF），
  无论是否已收到部分内容，均按协议失败处理（`StreamError`），交由 UI 显示失败并可重试；非 2xx
  HTTP 响应按 `HttpError(code)`；流内 `error` 载荷按 `StreamError`。
- SSE 具体字段与解析规则见 `contracts/model-api.md`。

**Rationale**: Retrofit 接口声明简单，OkHttp 原生支持取消；手写薄解析层便于用 MockWebServer
精确测试半包/粘包、多事件、空 delta、错误与取消等边界，同时避免再引入 SSE 专用依赖。

**Alternatives considered**:
- OkHttp `okhttp-sse` `EventSource`：需额外依赖且回调模型转为 Flow 较繁琐，取消/测试控制力不如
  直接读流，排除。
- 直接使用第三方模型 SDK：厂商绑定、可配置性差，排除。
- 在 JVM/非主线程读取（必须）：主线程解析/网络会破坏 SC-009，排除。

## D3. MVI + Compose 架构与依赖注入

**Decision**:
- 单 Activity（`MainActivity`）+ Compose + `navigation-compose` 两条路由：会话列表页、对话页。
- 每个界面：
  - `UiState` 为不可变 `data class`（`ChatUiState` / `ConversationListUiState`）；
  - `UiIntent` 为 sealed interface（用户操作：发送、停止、重试、输入变化、创建/切换会话等）；
  - ViewModel 暴露 `StateFlow<UiState>`（`stateIn(viewModelScope, WhileSubscribed(5s), initial)`），
    收集 Room Flow 派生状态；流式增量在 ViewModel/状态层合并为对当前生成消息的内容追加。
- 界面层只做两件事：渲染 `UiState`、把用户操作转成 `UiIntent`；不持有可变业务状态。
- 手动依赖注入：`SpeckTestApplication` 持有 `AppContainer`，构造 Database、DataStore、
  OkHttp/Retrofit、Repository 与 `ModelConfig`；ViewModel 通过 `ViewModelProvider.Factory` 获取依赖。
- 不引入 Hilt、第三方 MVI 框架或事件总线。

**Rationale**: 完全满足宪法 VI（单向数据流、不可变状态、Kotlin、结构化并发）；手动 DI 对 2 个
界面、~5 个依赖足够，减少注解处理器与构建复杂度，符合宪法 III（简洁）。

**Alternatives considered**:
- Hilt：增加依赖与 KAPT/KSP 配置，当前规模无收益，排除。
- 第三方 MVI 框架（Orbit/Mavericks 等）：约束与依赖不必要，排除。
- 多个 Activity/Fragment：与 Compose 单向数据流最佳实践不一致，排除。

## D4. 本地持久化：Room 与 DataStore

**Decision**:
- Room schema v1，两张表：`conversations` 与 `messages`（详见 `data-model.md`）。
  - `messages` 外键关联 `conversations.id`，`onDelete = CASCADE`；`conversation_id` 建索引。
  - 查询：会话列表 `Flow<List<ConversationEntity>>` 按 `updated_at DESC`；消息列表
    `Flow<List<MessageEntity>>` 按 `id ASC`（自增主键即发送/生成顺序）。
  - DAO 与数据库在 Repository 中封装；使用 `room-ktx` 的 `withTransaction` 保证“插入用户消息 +
    插入 AI 占位消息 + 更新会话标题/updated_at”原子性。
  - 导出 Room schema（`room.schemaLocation`）供未来迁移；v1 不写迁移，后续版本按递增 schema 提供。
- 流式内容持久化策略：生成开始时插入 `GENERATING` 占位消息（内容为空）；流式增量仅更新内存
  `UiState`；在**终态**（完成/停止/失败）一次性写入最终内容与状态。若进程在生成中被杀，下次启动
  将遗留 `GENERATING` 统一标记为 `INTERRUPTED` 并保留重试入口（符合 FR-017，且避免高频写库）。
- 应用启动初始化时执行一次 `markGeneratingAsInterrupted()` 修复遗留状态。
- DataStore Preferences：仅保存 `last_active_conversation_id`（`Long`）。启动时若该会话仍存在则
  恢复打开，否则回落到会话列表/新建会话。不把对话内容、API Key 放入 DataStore。
- 消息文本与密钥禁止写入日志；日志只含事件、耗时、错误类别与 HTTP 状态码。

**Rationale**: Room 是 Android 本地关系数据的事实标准，Flow 查询天然支撑单一数据源与 UI 自动恢复；
DataStore 适合保存单个轻量偏好且比 SharedPreferences 更现代；终态落库在保证恢复语义的同时保持
实现简单、写入可控。

**Alternatives considered**:
- 每收到一个流式片段就写 Room：写放大严重且无规格收益，排除。
- 用 DataStore/JSON 文件保存会话：难做关系查询与排序，排除。
- SQLDelight：跨平台收益在当前纯 Android 项目不成立，排除。

## D5. 会话标题、排序与多轮上下文

**Decision**:
- 新会话初始标题为 `新对话`；当会话中写入首条用户消息时，自动用该消息文本的摘要生成标题
  （去除首尾空白、折叠空白、截取前 20 个字符，超出加省略号）；用户不能手动改名（本版本不要求）。
- 会话列表按 `updated_at DESC` 排序；每次追加消息、重试开始/结束都更新所属会话 `updated_at`。
- 上下文组装规则：
  - 发送新消息：先将用户消息入库并创建 AI 占位消息，然后取该会话**除当前占位消息外的全部消息**
    （按 `id ASC`），映射为 `{role: "user"|"assistant", content}` 作为请求 `messages`。
  - 重试：仅允许会话**最后一条消息**为 `FAILED` 或 `INTERRUPTED` 的 AI 消息；重试时把该消息内容
    清空、状态置为 `GENERATING`，请求上下文取该消息之前（`id < 目标 id`）的该会话全部消息，确保
    不把失败/不完整回复内容再次发给模型，也不重复添加用户消息。
  - 会话隔离：所有查询与上下文组装都以 `conversation_id` 过滤，绝不跨会话拼接。
  - `STOPPED` 的 AI 回复保留为历史消息并计入后续轮次上下文；`STOPPED` 不提供重试入口（用户可发送
    新消息），`FAILED`/`INTERRUPTED` 提供重试入口。

**Rationale**: 规则确定、可测试，满足 FR-008、FR-012、FR-013、FR-019、FR-020 及宪法的多轮上下文与
“不重复/不残缺”要求。

**Alternatives considered**:
- 重试时保留失败的部分内容继续接着生成：会造成上下文污染与协议不明确，排除。
- 上下文自动裁剪/摘要：规格未要求，且会引入复杂度，排除（假设由服务端处理窗口限制）。

## D6. 生成生命周期、停止、切换与进程终止

**Decision**:
- 状态机（AI 消息）：`GENERATING → COMPLETED | STOPPED | FAILED | INTERRUPTED`。
  - 正常结束：`COMPLETED`。
  - 用户点停止：取消正在收集的协程 Job 并关闭 OkHttp 调用；若有已接收内容则写入内容并置
    `STOPPED`；若尚未收到任何内容则删除该 AI 占位消息（不留空消息，FR-010）。
  - 网络/超时/HTTP/协议错误：写入已接收的部分内容（可能为空）并置 `FAILED`，UI 展示失败与重试。
  - 进程终止后重启：启动清理把遗留 `GENERATING` 置为 `INTERRUPTED`，UI 展示中断与重试。
  - 重试：`FAILED`/`INTERRUPTED` → `GENERATING` → 终态之一。
- 同一时刻全局仅允许一个生成任务：`ChatViewModel` 持有生成 Job（或由 `AppContainer` 级协调器
  保证）；生成中忽略 `Send`/`Retry` Intent，发送按钮禁用但输入框保持可编辑且输入文本不丢（FR-007、
  FR-014）。
- 生成中切换会话或返回会话列表：先执行“停止生成”逻辑（取消并保留部分内容为 `STOPPED`），
  再切换（FR-020）。
- 生命周期：协程绑定 `viewModelScope`；ViewModel 销毁（如离开对话页且不保留）前取消生成并保存
  已接收内容为 `STOPPED`。流式读取在 `Dispatchers.IO`，UI 更新在主线程。
- 停止响应时延：取消协程立即中断 Okio 读取；终态落库在 IO 线程完成，UI 状态先行更新（≤1s）。

**Rationale**: 显式状态枚举覆盖规格中全部状态，规则确定且每个转换对应可测场景；取消协程 + 关闭
OkHttp 调用是释放资源的可靠方式，符合宪法 VI、VII。

**Alternatives considered**:
- 使用全局 `GlobalScope`：违反结构化并发，排除。
- 停止时丢弃全部已显示内容：规格要求保留已展示部分（FR-010），排除。

## D7. 错误处理、提示与日志

**Decision**:
- 错误分类：`MissingConfig`、`NetworkUnavailable`（无网络/连接失败）、`Timeout`、`HttpError(code)`、
  `StreamError`（协议/解析/错误载荷/意外 EOF）。映射为面向用户的中文提示（如“网络不可用，请检查
  网络后重试”“模型服务响应异常，请重试”），并在对应 AI 消息内联展示“失败 + 重试”。
- 日志（`android.util.Log` 封装或 `AppLogger` 接口）：记录事件名、会话 ID、消息 ID、HTTP 状态码、
  耗时、错误类别与堆栈（堆栈不包含请求体）；**禁止**记录消息文本、模型回复文本、API Key、请求头。
- 不新增 Android 权限（联网权限 `INTERNET` 除外）；不申请存储/麦克风等权限。

**Rationale**: 满足宪法 IV 的可观测性与隐私边界、FR-011；用户可理解错误且无需暴露内部细节。

**Alternatives considered**:
- 直接把异常/HTTP 响应体展示给用户：泄露细节且体验差，排除。
- 用 Timber：增加依赖但收益有限，使用薄日志封装即可，排除。

## D8. 测试策略与需求映射（测试优先）

**Decision**: 先写测试并观察失败，再实现。JVM 单元测试使用 JUnit 4 + coroutines-test +
MockWebServer + 内存假仓库；数据库与 Compose UI 使用 androidTest（模拟器/真机，API 26+）。

| 需求 | 对应自动化测试 |
|---|---|
| FR-001 创建会话 | `ConversationListViewModelTest`（创建/选中新会话）；`ChatPersistenceAndRecoveryTest`（会话隔离） |
| FR-002 输入并发送 | `ChatViewModelTest`（发送清空输入并显示用户消息）；`ChatScreenTest`（输入发送交互） |
| FR-003 拒绝空/空白消息 | `ChatViewModelTest`（空/空白不发送）；`ChatRepositoryImplTest`（不发请求不落库） |
| FR-004 用户消息立即显示 | `ChatViewModelTest`（发送后未收到回复前用户消息已在 State 中） |
| FR-005 增量流式展示 | `ModelStreamClientTest`（MockWebServer SSE 多事件逐条产出 Delta）；`ChatViewModelTest`（逐条追加） |
| FR-006 内容有序无重复回退 | `SseParserTest`（多行/空 delta/半包粘包）；`ModelStreamClientTest`；`ChatViewModelTest` |
| FR-007 单生成/禁发送/保留输入 | `ChatViewModelTest`（生成中 Send 被忽略、输入保留、isGenerating） |
| FR-008 多轮上下文与隔离 | `ChatRepositoryImplTest`（上下文按序含全部历史、过滤其他会话）；`ConversationListViewModelTest` |
| FR-009 停止生成 | `ChatViewModelTest`（Stop 取消 Job）；`ModelStreamClientTest`（取消关闭 Call/流） |
| FR-010 停止保留部分/无空消息 | `ChatViewModelTest` + `ChatPersistenceAndRecoveryTest`（有内容→STOPPED，无内容→删除占位） |
| FR-011 失败提示与重试入口 | `ModelStreamClientTest`（非 2xx、错误载荷、意外 EOF）；`ChatViewModelTest`（FAILED 状态可重试） |
| FR-012 重试不重复用户消息 | `ChatRepositoryImplTest`（重试后仅一条用户消息） |
| FR-013 重试替换 AI 回复 | `ChatRepositoryImplTest` + `ChatViewModelTest`（替换同一条消息、不追加第二条） |
| FR-014 忽略重复操作 | `ChatViewModelTest`（连续 Send/Retry 只产生一次请求） |
| FR-015 状态可区分展示 | `ChatViewModelTest`（状态映射）；`ChatScreenTest`（各状态 UI 标识） |
| FR-016 本地保存与恢复 | `ChatPersistenceAndRecoveryTest`（Room 重启恢复内容/顺序/状态）；DataStore 恢复活跃会话 |
| FR-017 进程中断恢复 | `ChatPersistenceAndRecoveryTest`（启动时 GENERATING→INTERRUPTED 且可重试） |
| FR-018 会话列表与切换 | `ConversationListViewModelTest`；`ConversationListScreenTest` |
| FR-019 排序与标题 | `ConversationListViewModelTest` / DAO 测试（updatedAt 降序）；仓库测试（自动标题） |
| FR-020 切换时停止原生成 | `ChatViewModelTest`（生成中切换会话→原会话 STOPPED） |
| FR-021 无需账号登录 | `ChatScreenTest` / `ConversationListScreenTest`（无登录入口，直接可用） |

**Rationale**: 逐条 FR 有可执行的自动化验证，满足宪法 II 与规格验收标准。

**Alternatives considered**: 仅做手工验证：违反宪法 II，排除。

## D9. 构建与配置细节

**Decision**:
- Gradle Kotlin DSL + Version Catalog（`gradle/libs.versions.toml`）锁定全部依赖版本；
  `gradle/wrapper/gradle-wrapper.properties` 锁定 Gradle 8.9。
- `app/build.gradle.kts` 读取根目录 `local.properties`（标准 `java.util.Properties`）：
  `MODEL_BASE_URL`（默认空）、`MODEL_NAME`（默认空）、`MODEL_API_KEY`（默认空），写入
  `buildConfigField("String", ...)`；启用 `buildFeatures { compose = true; buildConfig = true }`。
- Compose 编译器使用 Kotlin 2.0 Compose 插件（`org.jetbrains.kotlin.plugin.compose`）。
- 根目录 `.gitignore` 至少包含：`local.properties`、`/.gradle`、`/build`、`app/build`、
  `.idea/`、`*.iml`、`captures/`。
- 提交 `local.properties.example`：
  `MODEL_BASE_URL=https://ark.cn-beijing.volces.com/api/v3`（示例，可替换）、
  `MODEL_NAME=<模型或推理接入点 ID>`、`MODEL_API_KEY=<你的 API Key>`。
- Retrofit Base URL 规范化：确保以 `/` 结尾后再构造；请求路径为 `chat/completions`。

**Rationale**: 版本锁定满足宪法 V；`.gitignore` + 示例文件满足密钥约束；无后端即可本地运行。

**Alternatives considered**:
- 把配置写入 `BuildConfig` 之外的资源文件：仍可能被打进版本库或 APK 明文，排除。
- 缺少 `local.properties` 时构建直接失败：会阻断单元测试/CI，排除，改为运行时清晰报错。
