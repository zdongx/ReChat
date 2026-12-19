# Contract: 模型流式接口（OpenAI 兼容 Chat Completions SSE）

**Feature**: `specs/001-multi-turn-chat/spec.md` | **Version**: v1（2026-12-19）

应用在开发阶段直连可配置的模型服务，不经过自建后端。接口遵循 OpenAI 兼容的
Chat Completions 流式协议；实现见 `ModelApiService`、`ModelStreamClient`、`SseParser`。
本契约的破坏性变更必须更新本文件、在 `plan.md` 记录迁移说明，并递增应用主版本。

## 1. 配置来源

| 配置项 | 来源 | 说明 |
|---|---|---|
| Base URL | `BuildConfig.MODEL_BASE_URL`（`local.properties`） | 示例：`https://ark.cn-beijing.volces.com/api/v3`；可替换为任意兼容服务；实现时规范化为以 `/` 结尾 |
| Model | `BuildConfig.MODEL_NAME` | 模型名或推理接入点 ID |
| API Key | `BuildConfig.MODEL_API_KEY` | 仅用于请求头；禁止日志、UI、持久化、提交 Git |

缺失或空白配置：不发起网络请求，返回 `MissingConfig` 失败（UI 展示配置缺失提示，可重试）。

## 2. 请求

```http
POST {baseUrl}chat/completions
Authorization: Bearer {MODEL_API_KEY}
Content-Type: application/json
Accept: text/event-stream
```

请求体（`application/json`）：

```json
{
  "model": "{MODEL_NAME}",
  "messages": [
    {"role": "user", "content": "你好"},
    {"role": "assistant", "content": "你好！有什么可以帮你？"},
    {"role": "user", "content": "继续刚才的话题"}
  ],
  "stream": true
}
```

字段规则：
- `model`：`MODEL_NAME` 原样（去首尾空白）。
- `messages`：按会话内 `id ASC` 排列；`role` 仅取 `user` / `assistant`；`content` 为对应消息文本。
  发送新消息时包含当前会话除新 AI 占位消息外的全部消息；重试时仅包含目标失败消息之前的全部消息。
  禁止包含其他会话的消息、API Key 或非对话元数据。
- `stream`：必须为 `true`。
- 不发送规格未定义的字段（例如温度、最大 tokens 等），保持最小请求。

## 3. 响应（`text/event-stream`）

成功响应状态码 2xx，`Content-Type` 为 `text/event-stream`。服务端以 SSE 事件返回增量内容，
最后一个事件为 `data: [DONE]`。

示例：

```text
data: {"id":"chatcmpl-1","choices":[{"index":0,"delta":{"role":"assistant"},"finish_reason":null}]}

data: {"id":"chatcmpl-1","choices":[{"index":0,"delta":{"content":"你"},"finish_reason":null}]}

data: {"id":"chatcmpl-1","choices":[{"index":0,"delta":{"content":"好"},"finish_reason":null}]}

data: {"id":"chatcmpl-1","choices":[{"index":0,"delta":{},"finish_reason":"stop"}]}

data: [DONE]

```

### 3.1 解析规则（`SseParser`）

1. 按 SSE 规范以行读取；以单个空行分隔事件；行尾兼容 `\n`、`\r\n`、`\r`。
2. 仅处理 `data:` 字段；多行 `data:` 用 `\n` 拼接为一个事件载荷；忽略 `event:`、`id:`、`retry:` 与
   以 `:` 开头的注释/心跳行（保持连接存活）。
3. 事件载荷为 `[DONE]`（去除首尾空白后精确匹配）→ 正常结束流。
4. 其余载荷按 JSON 解析（忽略未知字段）；取 `choices[0].delta.content`（可为 `null` 或缺失）。
   仅当其为非空字符串时产出增量文本片段。
5. `choices` 为空、`delta` 为空对象、`content: null`、`finish_reason` 事件等不产出文本，但不得
   报错。
6. 若载荷为 `{"error": {...}}` → 作为流错误（`StreamError`）终止。
7. JSON 无法解析 → `StreamError` 终止。
8. 在收到 `[DONE]` 之前连接关闭（意外 EOF）→ `StreamError`（即使已收到部分内容）。
9. 内容片段必须按到达顺序产出，不得重排、去重合并或回退；解析层不缓存、不延迟首个片段。

### 3.2 非流式错误

- HTTP 非 2xx → `HttpError(statusCode)`；不解析响应体作为对话内容，不将响应体写入日志。
- 连接失败/DNS 失败 → `NetworkUnavailable`。
- 读取/连接/写入超时 → `Timeout`（OkHttp：connect 15s、read 60s、write 15s；不设整体 callTimeout）。

## 4. 取消与停止

- 停止生成 = 取消收集流的协程 → 关闭 `ResponseBody` 源并调用 `Call.cancel()`；必须立即停止继续
  读取与产出增量。
- 取消不归类为错误；调用方按“已停止”处理（有内容则保留为 `STOPPED`，无内容则删除占位消息）。
- 重试/切换会话/离开界面时同样走取消路径，保证资源释放。

## 5. 内部流事件契约（`StreamEvent`）

`ModelStreamClient.stream(config, messages): Flow<StreamEvent>` 产出：

| 事件 | 载荷 | 触发条件 |
|---|---|---|
| `Delta` | `text: String`（非空） | 解析到非空 `delta.content` |
| `Completed` | 无 | 收到 `[DONE]` |
| `Failed` | `error: StreamFailure` | 配置缺失/网络/超时/HTTP/协议错误 |

- 正常结束只产出一次 `Completed`；失败只产出一次 `Failed` 后终止；`Delta` 之后也可跟随 `Failed`
  （部分内容 + 失败）。
- `StreamFailure` 枚举：`MissingConfig`、`NetworkUnavailable`、`Timeout`、`HttpError(code)`、
  `StreamError`。
- 流被协程取消时不再发出任何事件。

## 6. 安全与隐私

- `Authorization` 头只包含 `MODEL_API_KEY`；禁止在任何日志、异常消息、UI 中出现该值。
- 请求只发送当前会话的对话历史；不发送其他会话、设备标识、用户身份或其他个人数据。
- 该直连方案仅用于开发 Demo；正式发布前必须改为后端代理（不在本版本范围）。
