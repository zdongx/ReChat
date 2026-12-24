# ReChat

ReChat 是一个 Android 端多轮文本对话应用：支持创建会话、流式接收 AI 回复、Markdown 富文本
渲染、上下文窗口管理与压缩摘要、停止生成、失败重试、通用任务规划与调度、
Function Calling 工具调用（内置当前时间/计算器，外部联网能力目前仅支持联网搜索 Tavily）、
本地保存会话与消息，以及当前页面内嵌的历史会话侧边面板。

项目采用 Kotlin + Jetpack Compose + MVI + Coroutines/Flow + Room + Retrofit/OkHttp（SSE 流式）
+ DataStore；开发阶段直连可配置的 OpenAI 兼容模型接口，不依赖自建后端服务。

> 当前为本地可运行 Demo，密钥直接注入 Debug APK 仅用于开发验证；正式发布应改为后端代理持钥。

## 功能

- 多轮文本对话：会话上下文按顺序完整保留并随每轮请求发送
- Markdown 富文本渲染：AI 回复中的 1–6 级标题显示为加粗蓝色（隐藏 `#` 标记），支持加粗、
  斜体、加粗斜体、删除线、行内代码、围栏代码块、无序/有序及嵌套列表、引用、分隔线与链接；
  代码块内容原样保留，不支持 HTML/图片执行与加载；用户消息保持纯文本；流式与历史消息展示一致
- 上下文窗口管理与压缩摘要：根据模型上下文容量保守估算请求长度，接近上限时自动将较早历史压缩
  为摘要并持久化，再次压缩时增量合并；支持手动“整理上下文”、上下文状态与占用比例展示、摘要
  失败时的降级裁剪、压缩中取消与超长消息提示
- 流式回复：通过 SSE 增量接收，并以逐字打字机效果平滑展示 AI 回复（字符安全、积压自适应追赶、完成/停止与后台恢复保持一致）
- Function Calling 工具调用（2026-12-24 更新）：支持 OpenAI 兼容 `tools / tool_choice / tool_calls / tool` 协议与流式参数分片累积；内置本地工具 `current_time`、`calculator` 与联网搜索 `web_search`，其中**外部联网工具目前仅支持联网搜索（Tavily）**；是否调用工具由模型自主判断，无需手动打开“工具”开关；对话页底部仅保留“联网搜索”开关（默认关闭并持久化），关闭时不向模型提供 `web_search` 且不发起外部搜索/不消耗额度；工具调用卡片默认收起，展示工具图标/名称、状态徽章、可读参数摘要、结果摘要与来源入口，随消息持久化
- 通用任务规划与调度（2026-12-24 更新）：模型结合当前可用工具目录（`current_time`、`calculator` 始终可用，`web_search` 仅在“联网搜索”开启时可用）与中性运行时环境信息（日期/时间/时区/语言环境）自动生成结构化任务计划（目标、任务、工具/参数、依赖、输出引用 `{{taskId.output}}`、并行标记），无需用户确认；校验计划（ID/标题/工具存在/参数对象/DAG 无环/输出引用仅限直接依赖/最多 10 个任务）后由调度器按依赖执行，无依赖的只读/查询/计算任务可并行（并发上限 4），支持输出绑定到后续参数、失败跳过下游、超时、最多 2 次重规划与最多 12 次总执行限制；模型判断无需工具时返回空计划直接流式回答，规划/工具不支持时沿用既有降级路径；任务计划与无计划工具卡默认收起，展开后任务按“任务1/任务2”编号并合并工具名称、依赖、状态、结果摘要，网页搜索等来源从任务结果按需展开（不再重复渲染独立工具卡），最终回答优先可见；任务计划/步骤/工具/来源随消息持久化并支持历史还原、停止/失败/重试/切换/新建/启动恢复无悬空状态；不包含场景硬编码规则
- 停止与重试：生成中可停止并保留已生成内容；失败/中断可重试并替换同一消息
- 历史会话：左上角“历史会话”按钮展开整屏对齐的左侧抽屉，支持按标题/摘要搜索会话、分组展示摘要与时间，并在页内切换会话，关闭时带向左滑出退场动画
- 新建会话：右上角“新建会话”按钮可随时创建并切换到新会话
- 本地持久化：Room 保存会话与消息，DataStore 记录最近活跃会话，重启后自动恢复
- 新版界面：统一的品牌蓝与冷灰配色，圆形历史按钮 + 品牌小标 + 胶囊“新建”顶栏；AI 回复为带头像的白色圆角卡片，用户消息为蓝色渐变气泡；悬浮圆角输入栏与圆形发送/停止键；带进度条的上下文胶囊；空会话欢迎页与建议问题；历史抽屉按“今天/昨天/更早”分组并显示摘要与时间
- 视觉与主题：Material 3 基础，支持浅色/深色主题与系统动态字号

## 界面截图

| 空会话欢迎页（品牌小标与建议问题） | 发送中（流式等待与停止按钮） |
|---|---|
| ![空会话欢迎页](screenshot/empty_page.png) | ![发送中](screenshot/send_message.png) |

| 对话页（品牌蓝卡片、Markdown 排版与上下文胶囊） | 历史会话抽屉（整屏对齐、搜索、分组与时间） |
|---|---|
| ![对话页](screenshot/home_page.png) | ![历史会话面板](screenshot/recent_history.png) |

| 任务编排与工具步骤（任务1/任务2、工具信息合并、来源按需展开） |
|---|
| ![任务编排与工具步骤](screenshot/support_task.png) |

## 技术栈

- 语言：Kotlin 2.0.21（JVM 17）
- UI：Jetpack Compose（Compose BOM 2024.12.01、Material3）
- 架构：MVI（不可变 `UiState` + sealed `UiIntent` + `ViewModel`）
- 异步与流式：Kotlin Coroutines / Flow
- 本地存储：Room 2.6.1、DataStore Preferences 1.1.1
- 网络：Retrofit 2.11.0、OkHttp 4.12.0（SSE 流式读取）
- Markdown 渲染：内置轻量纯 Kotlin 解析器与 Compose 渲染组件（无第三方 Markdown 依赖）
- 上下文管理：容量估算/规划纯函数组件 + 非流式摘要生成 + Room 摘要持久化（schema v4）
- 任务编排：`domain/tasks` 纯 Kotlin 计划解析/校验/输出绑定/运行时环境/调度器 + 内部 `submit_task_plan` 规划请求（复用现有 Chat Completions 端点，无新增依赖）
- 构建：AGP 8.7.3、Gradle 8.9、`minSdk 26`、`targetSdk 35`、`compileSdk 35`

## 环境要求

- JDK 17
- Android SDK Platform 35
- Android Studio（或命令行 Gradle）
- Android 8.0（API 26）及以上模拟器或真机
- 可访问所选模型服务的网络与可用的 API Key

## 配置模型接口

1. 复制配置示例：

```bash
cp local.properties.example local.properties
```

2. 编辑 `local.properties`（该文件已被 `.gitignore` 忽略，**不要提交真实密钥**）：

```properties
MODEL_BASE_URL=https://openrouter.ai/api/v1
MODEL_NAME=deepseek/deepseek-v4.1-flash-1214
MODEL_API_KEY=<你的接口 API Key>
```

也可以将 `MODEL_API_KEY` 留空，通过构建环境变量提供：

```bash
export OPENROUTER_API_KEY=<你的接口 API Key>
```

`MODEL_API_KEY` 非空时优先使用 `local.properties` 的值，否则回退读取 `OPENROUTER_API_KEY`。
`MODEL_BASE_URL` 支持任意兼容 OpenAI Chat Completions SSE 协议的服务地址。

可选配置上下文窗口大小（单位 token，默认 `32768`；非法值回退默认值）：

```properties
# 验证上下文压缩时可设置较小值，例如 1024
MODEL_CONTEXT_WINDOW=32768
```

### 配置联网搜索（Tavily，2026-12-24 更新）

`web_search` 需要配置 Tavily 搜索服务（**Key 仅放 `local.properties` 或环境变量，`local.properties` 已被 `.gitignore` 忽略，不要提交仓库**）：

```properties
# 默认使用 Tavily 兼容接口；可留空使用默认地址 https://api.tavily.com/
SEARCH_API_BASE_URL=https://api.tavily.com/
# 推荐在 local.properties 配置 TAVILY_API_KEY；也支持 SEARCH_API_KEY 或同名环境变量 TAVILY_API_KEY
TAVILY_API_KEY=<你的 Tavily API Key>
```

配置优先级：`SEARCH_API_KEY`（local.properties）优先，其次 `TAVILY_API_KEY`（local.properties），再回退环境变量 `SEARCH_API_KEY` / `TAVILY_API_KEY`。

- **本地工具与模型自主判断**：`current_time`、`calculator` 不需要用户开关，模型会自动判断是否调用；对话页不再提供“工具”按钮，旧版本保存的工具关闭偏好会被忽略且不要求数据迁移。
- **联网搜索开关**：底部“联网搜索”开关默认关闭并持久化。关闭时不向规划器/模型提供 `web_search`，不发起外部搜索请求、不消耗搜索额度；开启后网页搜索才参与模型自主规划与调用。
- **当前能力范围**：Function Calling 的外部联网工具目前仅支持联网搜索（Tavily）；拖拽/文件/其他垂类 API 不在当前范围内。
- 使用任务规划与工具调用需要所选模型/接口支持 OpenAI 兼容 `tools` 协议；模型/接口不支持或计划非法时自动降级为既有工具循环或给出可读失败，不会静默丢失消息或无限循环。
- 若开启“联网搜索”但未配置 Tavily Key 或调用失败，会返回可读错误（如“搜索服务未配置”），不影响当前时间/计算器等本地工具与普通对话。
- 任务计划结果与工具结果都按不可信资料回传模型；日志只记录脱敏的任务/工具元数据（如 `planId`、`taskId`、`toolName`、状态与耗时），不记录用户对话、任务目标/参数、结果、网页内容或 API Key。

## 构建与运行

```bash
# 编译 Debug APK
./gradlew :app:assembleDebug

# 安装到已连接的模拟器或真机
./gradlew :app:installDebug
```

也可以直接用 Android Studio 打开项目根目录并运行 `app` 配置。

## 测试（可选）

```bash
# JVM 单元测试
./gradlew :app:testDebugUnitTest
```

## 项目结构

```text
app/src/main/kotlin/com/specktest/chat/
├── config/          # 模型配置、联网搜索（Tavily）配置校验
├── data/            # Room（含任务/工具表）、DataStore、Retrofit/OkHttp SSE、Repository
├── domain/          # 领域模型、上下文规划/估算、任务规划/调度/工具抽象与仓库接口
├── di/              # 手动依赖注入 AppContainer
├── logging/         # 脱敏日志
└── ui/              # Compose 主题、MVI 对话页、历史面板、Markdown 渲染、上下文状态栏等
specs/               # Spec Kit 规格、计划、任务与契约文档
```

## 安全与隐私提示

- 请勿提交 `local.properties`、APK 或 `app/build/` 等包含本地配置/编译密钥的文件。
- Debug 构建会将 API Key 写入 `BuildConfig` 并打包进 APK；公开分发或正式发布前应改为由后端
  代理持有密钥。
- 对话内容仅保存在设备本地 Room 数据库中，不进行云端同步。
- 提交到 GitHub 前请确认 `local.properties`、真实 API Key、`design/` 本地设计稿、个人隐私截图/对话数据未被纳入版本控制；`.gitignore` 已忽略 `local.properties` 与 `design/`，日志只保留脱敏元数据。
- 开启“联网搜索”会将搜索关键词发送到所配置的 Tavily 服务；如请求涉及隐私内容，请保持该开关关闭或自行评估后使用。

## License

[MIT](LICENSE)
