# ReChat

ReChat 是一个 Android 端多轮文本对话应用：支持创建会话、流式接收 AI 回复、停止生成、失败重试、
本地保存会话与消息，以及当前页面内嵌的历史会话侧边面板。

项目采用 Kotlin + Jetpack Compose + MVI + Coroutines/Flow + Room + Retrofit/OkHttp（SSE 流式）
+ DataStore；开发阶段直连可配置的 OpenAI 兼容模型接口，不依赖自建后端服务。

> 当前为本地可运行 Demo，密钥直接注入 Debug APK 仅用于开发验证；正式发布应改为后端代理持钥。

## 功能

- 多轮文本对话：会话上下文按顺序完整保留并随每轮请求发送
- 流式回复：通过 SSE 增量接收并逐段展示 AI 回复
- 停止与重试：生成中可停止并保留已生成内容；失败/中断可重试并替换同一消息
- 历史会话：左上角“历史会话”按钮在当前页左侧展开历史面板，支持页内切换会话
- 新建会话：右上角“新建会话”按钮可随时创建并切换到新会话
- 本地持久化：Room 保存会话与消息，DataStore 记录最近活跃会话，重启后自动恢复
- 视觉与主题：Material 3 风格，支持浅色/深色主题与系统动态字号

## 界面截图

| 对话页 | 历史会话面板 |
|---|---|
| ![对话页](screenshot/home_page.png) | ![历史会话面板](screenshot/recent_history.png) |

## 技术栈

- 语言：Kotlin 2.0.21（JVM 17）
- UI：Jetpack Compose（Compose BOM 2024.12.01、Material3）
- 架构：MVI（不可变 `UiState` + sealed `UiIntent` + `ViewModel`）
- 异步与流式：Kotlin Coroutines / Flow
- 本地存储：Room 2.6.1、DataStore Preferences 1.1.1
- 网络：Retrofit 2.11.0、OkHttp 4.12.0（SSE 流式读取）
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

# Android 仪器化测试（需要连接模拟器或真机）
./gradlew :app:connectedDebugAndroidTest
```

## 项目结构

```text
app/src/main/kotlin/com/specktest/chat/
├── config/          # 模型配置读取与校验
├── data/            # Room、DataStore、Retrofit/OkHttp SSE、Repository
├── domain/          # 领域模型与仓库接口
├── di/              # 手动依赖注入 AppContainer
├── logging/         # 脱敏日志
└── ui/              # Compose 主题、MVI 对话页、历史会话面板等
specs/               # Spec Kit 规格、计划、任务与契约文档
```

## 安全与隐私提示

- 请勿提交 `local.properties`、APK 或 `app/build/` 等包含本地配置/编译密钥的文件。
- Debug 构建会将 API Key 写入 `BuildConfig` 并打包进 APK；公开分发或正式发布前应改为由后端
  代理持有密钥。
- 对话内容仅保存在设备本地 Room 数据库中，不进行云端同步。

## License

[MIT](LICENSE)
