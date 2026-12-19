# Quickstart: 基础多轮文本对话 — 本地运行与验证指南

**Feature**: `specs/001-multi-turn-chat/spec.md` | **Date**: 2026-12-19

本指南用于在本地构建可运行 Demo 并按规格验收。实现细节见 `plan.md`、`data-model.md`、
`contracts/model-api.md` 与 `contracts/ui-contract.md`；本文件不包含实现代码。

## 1. 前置条件

- JDK 17；Android SDK（Platform 35、Build-Tools 匹配 AGP 8.7.3）；
- Android Studio（或命令行 Gradle 8.9 wrapper）；模拟器或真机 Android 8.0（API 26）及以上；
- 可访问所选模型服务的网络；一个可用的模型 API Key 与模型/接入点 ID；
- 本版本不需要后端服务、不需要账号系统。

## 2. 配置模型接口（不提交到 Git）

1. 在仓库根目录创建 `local.properties`（已被 `.gitignore` 忽略），配置 OpenRouter（OpenAI
   兼容）接口与模型：

```properties
MODEL_BASE_URL=https://openrouter.ai/api/v1
MODEL_NAME=deepseek/deepseek-v4.1-flash-1214
# 方式 A（推荐）：MODEL_API_KEY 留空，构建时从环境变量读取：
MODEL_API_KEY=
# 方式 B（仅本地文件）：直接写入你的 OpenRouter API Key
# MODEL_API_KEY=<你的 OpenRouter API Key>
```

   使用方式 A 时，在构建环境中设置 `export OPENROUTER_API_KEY=<你的 OpenRouter API Key>`；
   `MODEL_API_KEY` 非空时优先使用 `local.properties` 的值，否则回退读取环境变量。

2. 可参考仓库根目录的 `local.properties.example`（仅占位值，不含真实密钥）；
3. 确认 `git status` 不包含 `local.properties`；禁止把真实 API Key 提交到 Git。
4. 若配置缺失或为空白，应用不会崩溃：发起对话时会在消息处提示配置缺失并允许重试。

## 3. 构建与测试命令

命令均在仓库根目录执行（由实现阶段创建 Gradle 工程后）：

```bash
# 编译 Debug APK
./gradlew :app:assembleDebug

# JVM 单元测试（SSE 解析、流客户端、Repository、ViewModel）
./gradlew :app:testDebugUnitTest

# Android 仪器化测试（Room 持久化/恢复、Compose UI；需模拟器或真机）
./gradlew :app:connectedDebugAndroidTest

# 安装到已连接设备/模拟器
./gradlew :app:installDebug
```

通过标准：上述命令全部成功；单元测试覆盖 `research.md` 中 FR-001~FR-021 的映射项。

## 4. 端到端手工验收场景

前提：已完成第 2 节配置并安装运行应用。每完成一项，与对应规格场景/成功标准核对。

### S1. 创建会话与流式回复（US1 / FR-001~FR-006 / SC-001、SC-002、SC-010）

1. 打开应用，创建新会话，输入一条消息并发送；
2. 期望：用户消息立即出现在对话中，输入框清空；AI 回复在 2 秒内开始逐段出现（非整段一次性出现），
   内容连续追加、无重复/回退；完成后状态为“已完成”；
3. 尝试发送空消息或仅空格消息：不产生请求与消息记录。

### S2. 多轮上下文与隔离（US2 / FR-008 / SC-007）

1. 在同一会话中连续发送 3 条以上消息；
2. 期望：每次请求携带该会话此前全部消息（可用测试或抓包/日志事件验证，不记录消息文本）；
3. 新建另一会话并发送消息：仅包含新会话历史，不包含旧会话内容；切回旧会话历史完好。

### S3. 停止生成（US3 / FR-007、FR-009、FR-010 / SC-003）

1. 发送消息，在 AI 流式输出过程中点击“停止”；
2. 期望：1 秒内不再追加内容；已显示部分保留并标记“已停止”；可立即发送下一条消息；
3. 在极快点击停止（尚未收到任何内容）时：不产生空的 AI 消息，用户可重新发送。

### S4. 失败提示与重试（US4 / FR-011~FR-014、FR-015 / SC-004、SC-005）

1. 断开网络或配置错误 Key 后发送消息；
2. 期望：用户消息保留，AI 位置显示失败提示与重试入口；
3. 恢复网络/配置后点击重试（可连续多次点击）；
4. 期望：只发起一次重试；回复流式展示并替换原失败内容；会话中只有一条用户消息与一条 AI 回复，
   无重复消息。

### S5. 本地保存与重启恢复（US5 / FR-016、FR-017 / SC-006）

1. 产生包含“已完成”“已停止”“失败”状态的若干消息后，杀掉应用进程并重新打开；
2. 期望：会话与消息的内容、顺序和状态完整恢复；应用启动时恢复上次打开的活跃会话；
3. 在 AI 生成中途杀掉进程并重启：该 AI 消息标记为“已中断”并提供重试；已完成消息不丢失。

### S6. 多会话列表与切换（US6 / FR-018~FR-020）

1. 创建多个会话并各自发送消息；打开会话列表；
2. 期望：按最近更新时间从新到旧排序，标题可区分，多条消息后标题自动摘要；
3. 在会话 A 生成中切换到会话 B：A 的生成停止并保留为“已停止”，B 正常显示与对话；
4. 返回列表再进入会话：上下文隔离，无跨会话串扰。

### S7. 范围与隐私检查（FR-021 / SC-010）

- 界面无登录/注册/账号入口，无需账号即可完成以上全部流程；
- 无语音、图片入口；
- 日志输出不包含消息文本、模型回复文本或 API Key。

## 5. 相关文档

- 规格与验收：[spec.md](./spec.md)
- 技术计划与宪法检查：[plan.md](./plan.md)
- 技术决策与 FR→测试映射：[research.md](./research.md)
- 数据模型与状态转换：[data-model.md](./data-model.md)
- SSE 接口契约：[contracts/model-api.md](./contracts/model-api.md)
- MVI 界面契约：[contracts/ui-contract.md](./contracts/ui-contract.md)
