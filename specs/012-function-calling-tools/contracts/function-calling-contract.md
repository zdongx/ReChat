# Contract: Function Calling 工具调用能力

**Feature**: `specs/012-function-calling-tools/spec.md` | **Date**: 2026-12-23

## 1. 模型协议契约（OpenAI 兼容 Chat Completions）

1. **请求**：工具开关开启时，`ChatCompletionRequest` 携带 `tools`（数组，元素 `type: "function"` + `function.{name, description, parameters}`）与 `tool_choice: "auto"`；关闭对应开关时不得携带该工具定义；全部关闭时请求 JSON 不包含 `tools`/`tool_choice`（与既有纯文本请求等价）。
2. **响应**：解析 `delta.content`（文本流）与 `delta.tool_calls[]`（`index`、`id`、`type`、`function.name`、`function.arguments` 分片）；`finish_reason = "tool_calls"` 表示本轮含工具调用；`finish_reason = "stop"`/普通结束表示最终文本。`[DONE]`、error payload、注释、多行 data 等既有 SSE 规则保持。
3. **工具消息回传**：每个 `tool_call` 必须有对应 `role=tool`、`tool_call_id=<id>` 的消息回传结果（成功内容或可读错误）；不得遗漏、重复或错配 ID；助手 `tool_calls` 消息需保留 id/name/arguments。
4. **工具调用累积**：`ToolCallAccumulator` 按 `index` 累积流式片段；`finish()` 返回按 index 排序的完整调用；缺少 id/name、未知工具、参数非法时按工具失败处理（不崩溃）。
5. **不支持的模型**：工具开启且接口返回 400/404/422 或无法解析 tools 响应时映射为可读失败（`ToolUnsupported`/等价），UI 提示关闭工具或切换模型，不静默重试。

## 2. 工具抽象与首批工具契约

### 2.1 通用契约

- `ToolDefinition(name, description, parametersJsonSchema, risk)`；名称唯一、符合 OpenAI function 名称约束。
- `Tool.execute(args: JsonObject): ToolExecutionResult`；执行前必须通过参数校验（JSON object、必填、类型、长度/范围）；参数非法不执行。
- 结果 `Success(content, summary, sources, truncated)` 或 `Failure(message)`；`content` 给模型前按 2000 字符截断；`summary` ≤200 字符；来源最多 5 条；失败消息可读且不含密钥。
- 执行超时（web_search 15s、本地工具 5s）与协程取消；超时/取消不得留下 RUNNING 记录。
- 风险等级：首批三工具均为低风险；高风险工具（若有）无用户确认不得执行；不提供任意代码执行/系统设置/文件写入工具。
- 日志只允许非敏感字段：工具名、状态、耗时、步数、错误类型；禁止记录参数原文、结果正文、网页摘要/标题正文、用户对话、API Key。

### 2.2 首批工具

| 工具 | 参数 | 行为/返回 | 失败场景 |
|---|---|---|---|
| `calculator` | `expression: string`（1..256 字符） | 本地安全求值 `+ - * /`、括号、小数、正负号；返回数值文本；无网络 | 空/非法字符/语法错误/除零/溢出 → 可读 Failure |
| `current_time` | 无必填参数（可忽略未知可选参数） | 返回当前日期时间（含时区，注入 Clock/ZoneId 便于测试）；无网络 | 极少失败 |
| `web_search` | `query: string`（1..512 字符）；可选 `max_results: int`（1..5，默认 5） | 调用可配置搜索服务 API（默认 Tavily 兼容 REST），返回标题/链接/摘要列表，`content` 为格式化结果（含“不可信资料”边界提示），`sources` 为来源列表 | 未配置 Key → Failure("搜索服务未配置")；HTTP 非 2xx/超时/解析异常/空结果 → 可读 Failure/空结果 |

配置：搜索服务地址与 Key 仅来自本地配置/构建配置（`SEARCH_API_BASE_URL`、`SEARCH_API_KEY`，环境变量 `TAVILY_API_KEY` 可选回退），不提交仓库、不写日志、不出现在错误详情。

## 3. 工具循环编排契约

1. **最大步数**：单条用户消息最多 `MAX_TOOL_STEPS = 5` 轮工具调用循环；单轮最多 `MAX_TOOL_CALLS_PER_ROUND = 8` 个调用；达到上限停止继续调用、持久化明确状态/错误并提示，不无限循环。
2. **多调用顺序**：同一模型响应返回多个 tool_calls 时按顺序逐个执行并回传结果（每个都有对应 tool_call_id）；单次失败不阻止其他调用结果回传。
3. **多步**：工具结果回传后再次向模型请求（携带工具定义与当前轮完整 transcript）；下一轮可以是最终文本或更多工具调用；最终文本按既有 Delta/Completed 流式输出。
4. **停止/取消**：取消流时停止进行中的工具/网络请求，消息按既有规则持久化 STOPPED（保留已生成内容）；当前消息所有 RUNNING 工具调用置 CANCELLED，停止后无迟到结果/卡片/内容更新。
5. **重试**：`retryMessage` 删除该助手消息旧 `tool_invocations` 并清空内容，重新进入生成；不重复旧卡片/结果，步数计数重置。
6. **切换/新建/离开**：沿用既有停止规则；工具调用/结果按 conversationId + messageId 隔离，不泄漏到其他会话；切回原会话从持久化恢复已完成/已取消卡片。
7. **启动恢复**：`markGeneratingAsInterrupted` 同时将残留 RUNNING 工具调用置 CANCELLED/中断状态，不留下永久“调用中”。
8. **工具失败**：单次工具失败/超时/参数非法将可读错误作为 tool 结果回传模型（并持久化 FAILED 卡片），模型可继续回答/尝试其他工具；不吞错、不崩溃。

## 4. 持久化与上下文契约

1. 新表 `tool_invocations`（字段见 `data-model.md` §4）随助手消息持久化；Room 迁移 v2→v3 仅新增表和索引，既有会话/消息/摘要数据保留且可正常读取。
2. 工具调用记录按 `step_index`/`call_order` 顺序保存；同一 `(message_id, call_id, step_index, call_order)` 不重复；消息删除级联清理。
3. 上下文请求对 `COMPLETED` 助手消息展开为原子组：assistant(tool_calls) + 每条 tool(tool_call_id, result_content) + 最终 assistant 文本；调用与结果必须成对；`STOPPED/FAILED/INTERRUPTED` 不展开未完成组；工具定义 JSON 与工具消息计入上下文预算估算/压缩/裁剪；裁剪/压缩以消息组为单位不拆散配对。
4. 上下文压缩摘要生成时只使用工具调用/结果的摘要/截断内容，不引入超长原文；历史列表摘要只来自正常消息内容，不含工具 JSON。

## 5. 界面与偏好契约

1. **偏好**：`tools_enabled`、`web_search_enabled` 本地持久化，默认均为 `false`；重启保留；对话页提供两个开关（testTag `tools_toggle`、`web_search_toggle`），触控 ≥48dp；关闭对应工具后请求不携带其定义且不执行。
2. **工具卡片**：助手消息可包含多个按顺序展示的工具卡片；字段：工具名（友好显示名）、状态（调用中/成功/失败/已取消/已停止）、参数摘要、结果摘要、失败原因、来源链接（web_search 成功结果，可点击打开系统浏览器/链接）；`testTag`：`tool_card_{id}`、`tool_status_{id}`、`tool_source_{id}_{index}`。
3. **消息展示**：工具执行中即使最终正文为空也显示助手卡片容器/工具卡片（`showCard` 条件包含工具记录）；工具 JSON 不作为正文 Markdown 渲染；最终文本继续走现有流式、逐字显示、Markdown 渲染与自动跟随；历史重开后工具卡片/状态/来源一致。
4. **主题/字号**：工具开关与卡片使用现有 `ChatVisualTokens`/`MaterialTheme.typography`，浅/深色与 100%–200% 动态字号无重叠遮挡。
5. **日志**：`RedactingLogger` 白名单新增 `toolName`、`stepCount`（复用 `status`/`durationMs`/`errorType`）；不得记录工具参数/结果/网页内容/API Key；更新 `AppLoggerTest` 验证。

## 6. 测试映射

| 需求/契约 | 自动化（JVM） | 人工验收（模拟器） |
|---|---|---|
| 协议序列化/流式 tool_calls 累积（FR-001~003、006） | `ToolDefinitionSerializationTest`、`ToolCallAccumulatorTest`、`SseParserTest` | quickstart 3.1 |
| 统一工具/参数校验/截断/失败（FR-007~011） | `ToolArgumentValidatorTest`、`CalculatorEvaluatorTest`、`CurrentTimeToolTest`、`WebSearchToolTest` | quickstart 3.2、3.4 |
| 首批工具与开关（FR-012~015、020） | `WebSearchToolTest`、`ChatViewModelTest`/`TestFixtures` 偏好、`ToolDefinitionSerializationTest` | quickstart 3.1、3.2、3.4 |
| 多步/多调用/最大步数/取消/重试/切换（FR-004、005、023~026） | `ToolLoopTest`（FakeModelStreamClient/FakeTool/FakeChatRepository）、`ChatRepositoryImplTest`、`ChatHistoryViewModelTest` | quickstart 3.3 |
| 卡片/持久化/历史/摘要（FR-016~019、021） | `ChatRepositoryImplTest`、DAOMapper 单测、`ChatViewModelTest` 映射、`AppLoggerTest` | quickstart 3.3、3.5 |
| 上下文预算/配对（FR-022） | `ContextPlannerTest` 扩展、`ContextSummaryGeneratorTest` 扩展 | quickstart 3.5 |
| 安全/脱敏/既有回归（FR-027~030） | `AppLoggerTest`、全量既有 JVM 测试 | quickstart 3.4、3.5 |
| 主题/字号/可点击（FR-018） | —（视觉） | quickstart 3.5 |
