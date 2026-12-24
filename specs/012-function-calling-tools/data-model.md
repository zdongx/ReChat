# Data Model: Function Calling 工具调用能力

**Feature**: `specs/012-function-calling-tools/spec.md` | **Date**: 2026-12-23

本特性不修改既有 Conversation/Message/ContextSummary 表字段与数据含义；Room schema 从 **v2 升级到 v3**，新增 `tool_invocations` 表持久化工具调用记录；新增本地偏好键。不引入新依赖。

## 1. 既有模型与持久化（兼容不变）

- `MessageEntity` / `Message`：`id`、`conversationId`、`role`（`USER`/`ASSISTANT`）、`content`、`status`、时间戳保持；`Message` 领域模型末尾新增 `toolInvocations: List<ToolInvocation> = emptyList()`（默认值，不改变既有构造/存储）。
- `MessageStatus`：`GENERATING/COMPLETED/STOPPED/FAILED/INTERRUPTED` 语义不变；工具调用状态独立建模（不复用消息状态为细粒度）。
- `ContextSummaryEntity`、`ConversationEntity` 业务字段不变；既有数据库数据 migration 保留。
- 历史列表摘要查询不变（仅 messages.content 非空最后一条；工具结果不写入 messages 表）。

## 2. ToolDefinition（运行期工具元数据）

| 字段 | 类型 | 约束/说明 |
|---|---|---|
| `name` | `String` | 唯一工具名，符合 OpenAI function name（`[a-zA-Z0-9_-]`，≤64） |
| `description` | `String` | 清晰说明何时使用/做什么/返回什么 |
| `parameters` | `JsonObject` | JSON Schema 风格参数结构（`type: object`、properties、required 等） |
| `risk` | `ToolRiskLevel` | `READ_ONLY` / `LOCAL_COMPUTE` / `NETWORK`；首批仅低风险，无设备写入/任意代码执行 |

首批工具：`current_time`（`READ_ONLY`/本地时间）、`calculator`（`LOCAL_COMPUTE`/本地算术）、`web_search`（`NETWORK`/可配置搜索 API）。

## 3. ToolCall / ToolResult（运行期 + 协议）

| 模型 | 字段 | 说明 |
|---|---|---|
| `ToolCall` | `id: String`、`name: String`、`argumentsJson: String` | 模型返回的调用标识、工具名、原始参数 JSON 字符串（流式分片累积后完整值） |
| `SearchSource` / `ToolSource` | `title: String`、`url: String`、`snippet: String` | web_search 来源（snippet 截断展示） |
| `ToolExecutionResult` | `Success(content: String, summary: String, sources: List<ToolSource>, truncated: Boolean)` 或 `Failure(message: String)` | 工具执行输出；content 给模型/持久化，summary 给卡片展示，失败消息可读且不含密钥 |

**约束**：
- `argumentsJson` 必须可解析为 JSON object 且通过工具自身参数校验；不合法不执行；
- 工具结果回传模型前默认最大 `MAX_TOOL_RESULT_CHARS = 2000` 字符（超长截断并加“已截断”标记）；UI 摘要默认 `MAX_TOOL_SUMMARY_CHARS = 200`；来源最多 5 条；参数最大 4000 字符；
- 工具执行超时：web_search 15s、本地工具 5s；默认最大工具调用轮次 `MAX_TOOL_STEPS = 5`，单轮最大调用数 `MAX_TOOL_CALLS_PER_ROUND = 8`。

## 4. ToolInvocation（持久化实体，新表 `tool_invocations`）

| 列 | 类型 | 约束/说明 |
|---|---|---|
| `id` | `Long` PK auto | 记录 ID |
| `conversation_id` | `Long` FK conversations | 级联删除 |
| `message_id` | `Long` FK messages | 关联助手消息；级联删除（停止空占位删除时清理） |
| `call_id` | `String` | 模型 tool_call id；同消息内不可重复（唯一索引/校验） |
| `tool_name` | `String` | 工具名 |
| `arguments_json` | `String` | 完整参数 JSON（用于上下文重建/展开与展示摘要来源） |
| `status` | `ToolInvocationStatus` | `RUNNING` / `SUCCESS` / `FAILED` / `CANCELLED` |
| `result_content` | `String?` | 截断后结果内容（用于回传模型/上下文展开；失败时可空） |
| `result_summary` | `String?` | 展示摘要（≤200 字符） |
| `sources_json` | `String?` | 来源列表 JSON（title/url/snippet） |
| `error_message` | `String?` | 可读失败原因（不含密钥/敏感详情） |
| `step_index` | `Int` | 工具调用循环轮次（从 0 递增） |
| `call_order` | `Int` | 同一轮内调用顺序 |
| `created_at` / `updated_at` | `Long` | 时间戳 |

索引：`conversation_id`、`message_id`；迁移 `MIGRATION_2_3` 仅 `CREATE TABLE` + `CREATE INDEX`，不动既有表数据。

### 4.1 状态转换

| 事件 | 状态 | 持久化动作 |
|---|---|---|
| 模型返回 tool_call，开始执行前 | `RUNNING` | 插入记录（step_index/call_order），触发 UI 卡片“调用中” |
| 工具执行成功 | `SUCCESS` | 写入 result_content/summary/sources/updated_at/truncated 标记 |
| 参数非法/工具失败/超时/未配置/非2xx | `FAILED` | 写入 error_message（可读、脱敏），result_content 可存错误文本供模型回传 |
| 用户停止/取消/切换/新建/离开 | `CANCELLED` | 对当前消息所有 RUNNING 记录置 CANCELLED；后续不追加结果 |
| 应用重启恢复（标记中断） | `CANCELLED`（或既有 `INTERRUPTED` 映射） | 启动恢复 `markRunningAsInterrupted` 更新残留 RUNNING |
| 重试同一助手消息 | 旧记录删除 | `deleteByMessageId` 后重新插入，避免重复卡片/结果 |

**不变量**：同一 `(message_id, call_id, step_index, call_order)` 唯一；同一时刻消息最多只有当前步骤的 RUNNING 记录；停止/失败/完成后不得有 RUNNING 记录；工具结果与调用一一对应。

## 5. 偏好（DataStore，新增键）

| 键 | 类型 | 默认 | 说明 |
|---|---|---|---|
| `tools_enabled` | Boolean | `false` | 工具总开关（控制本地工具 `calculator`、`current_time` 的定义提供/执行） |
| `web_search_enabled` | Boolean | `false` | 联网搜索开关（控制 `web_search` 工具定义提供/执行） |

- 通过 `AppPreferences` Flow 暴露、`setToolsEnabled`/`setWebSearchEnabled` 持久化；应用重启保留。
- 关闭时该工具定义不加入请求 `tools`，不执行；默认两者均 false。

## 6. 请求/响应协议模型（OpenAI 兼容）

### 6.1 请求扩展

- `ChatCompletionRequest` 新增可选 `tools: List<ToolDefinitionDto>?`、`tool_choice: JsonElement?`；
- `ChatMessageDto` 扩展可选 `tool_calls: List<ToolCallDto>?`、`tool_call_id: String?`，`content` 可为空/省略；
- 工具关闭时 `tools`/`tool_choice` 不序列化（请求 JSON 与旧行为等价）。

### 6.2 流式工具事件

- `SsePayload` 新增 `ToolCallDelta(index, id?, name?, argumentsDelta)`、`Finish(finishReason?)`；
- `StreamEvent` 新增内部事件：`ToolCallDelta`、`ToolCallsReady(calls)`、`ToolStepLimit`（或对应 `Failed` 错误类型）；Repository 对 ViewModel 仍只输出既有 `Delta`/`Compacting`/`Completed`/`Failed`（工具 UI 由持久化 Flow 驱动）。
- `StreamFailure` 新增 `ToolUnsupported`（工具请求被模型/接口拒绝或无法解析工具响应）。

## 7. 上下文展开与预算

- 对 `COMPLETED` 助手消息若含 `toolInvocations`，上下文请求按原子组展开：`assistant(tool_calls)` → 每条 `tool(tool_call_id, result_content)` → 最终 `assistant` 文本；组内调用与结果数量/ID 必须一一对应。
- `STOPPED/FAILED/INTERRUPTED` 消息不展开未完成工具组，仅按既有最终文本处理，避免悬空配对。
- `ContextRequestMessage` 扩展可选 toolCalls/toolCallId；`ContextPlanner` 估算与压缩/裁剪以消息组为原子单位；工具定义 JSON 的估算 token 计入请求预算；工具结果已截断后进入上下文/摘要。

## 8. 界面展示模型

`ToolInvocationUiModel`：`id`、`callId`、`toolName`、`displayName`、`status`、`argumentsSummary`、`resultSummary`、`sources`（title/url）、`errorMessage`、`truncated`、顺序 index；由 `Message.toolInvocations` 映射到 `MessageUiModel.toolInvocations`。卡片与测试标识见契约。

## 9. 关系

```text
Conversation 1 ── * Message（assistant 消息）
                           │ 1 ── * ToolInvocation（tool_invocations 表）
                           │             └─ call_id ↔ 模型 tool_call.id
                           ▼
                上下文展开：assistant(tool_calls) + tool(tool_call_id) + final assistant
Preferences (DataStore) ── tools_enabled / web_search_enabled ── 控制 tools 定义
```
