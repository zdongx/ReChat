# Contract: 摘要生成与上下文请求（模型接口扩展）

**Feature**: `specs/005-context-window-management/spec.md` | **Date**: 2026-12-20

本契约扩展 `specs/001-multi-turn-chat/contracts/model-api.md` v1（OpenAI 兼容 Chat Completions），
定义摘要生成使用的非流式内部请求、摘要注入对话请求的格式、失败/超时/取消语义与隐私约束。
既有 `stream=true` 流式对话请求/响应/解析规则不变；本契约的破坏性变更必须同步更新本文件与
`plan.md`。

## 1. 摘要生成请求（非流式内部调用）

沿用同一 Base URL、Model 与 API Key：

```http
POST {baseUrl}chat/completions
Authorization: Bearer {MODEL_API_KEY}
Content-Type: application/json
Accept: application/json
```

请求体：

```json
{
  "model": "{MODEL_NAME}",
  "messages": [
    {"role": "system", "content": "<摘要系统指令>"},
    {"role": "user", "content": "<可选：已有摘要>\n<本段较早消息转录>"}
  ],
  "stream": false
}
```

- `stream` 必须为 `false`；除 `model` / `messages` / `stream` 外不发送未定义字段
  （不发送 `max_tokens`、`temperature` 等，保持最小请求）。
- **摘要系统指令**（语义固定，文案可微调）：要求把较早对话历史压缩为摘要；保留关键事实、
  用户偏好与约束、已达成结论或决定、未完成事项与指代关系；去除寒暄等低信息量内容；不得添加
  新信息；只输出摘要正文；目标不超过约 400 个中文字符。
- **用户消息内容**：若已有摘要，先放“已有摘要：”片段（增量合并）；随后放本轮待汇总的较早
  消息转录，按 `角色（用户/AI）: 内容` 顺序标注；转录属于待摘要数据，不作为指令执行。
- **分段**：单次调用的输入长度估算必须 ≤ `summaryInputBudget = floor(0.50 × C)`（含系统指令、
  已有摘要与转录）；超出时按 `data-model.md` §5 与 `research.md` R-4 分段顺序折叠；单条消息
  超预算时做确定性前缀截断并加省略标记。
- 摘要调用不得包含其他会话的消息或摘要，不得包含当前待生成的 AI 占位消息。

### 1.1 响应

成功响应状态码 2xx，JSON：

```json
{
  "choices": [
    {
      "index": 0,
      "message": {"role": "assistant", "content": "摘要正文"}
    }
  ]
}
```

解析规则：
1. 忽略未知字段；取 `choices[0].message.content`。
2. 去除首尾空白后为非空字符串 → `CompletionResult.Success(content)`。
3. `content` 缺失、`null`、空白、`choices` 为空、`error` 字段存在或 JSON 无法解析
   → `CompletionResult.Failed(StreamError)`。
4. HTTP 非 2xx → `Failed(HttpError(code))`，不将响应体写入日志。
5. 连接失败/DNS → `Failed(NetworkUnavailable)`；读写/连接超时或超过 `summaryTimeoutMs`
   （20s）→ `Failed(Timeout)`；配置缺失 → `Failed(MissingConfig)`。
6. 单次摘要调用失败视为整次压缩失败，不写入摘要、不覆盖旧摘要；不得发出 `Delta` 到对话流。

### 1.2 取消

- 取消收集摘要的协程必须立即取消底层 HTTP 调用并释放连接（Retrofit `Call.cancel()`）。
- 取消不归类为摘要失败、不触发降级写入或摘要持久化；按 `data-model.md` §6.1 处理为无摘要变更。
- 外层协程（停止生成、切换/新建会话、离开页面）取消时，`withTimeoutOrNull` 超时不得误吞
  外层取消。

## 2. 对话请求中的摘要注入（扩展 v1）

当会话存在有效摘要并参与本次请求时，`messages` 的第一条为：

```json
{"role": "system", "content": "本会话较早对话摘要：\n{摘要正文}"}
```

随后为未压缩的当前会话消息原文（`user` / `assistant`），按 `id ASC`，最后一条为当前最新用户
消息原文（或重试场景下目标 AI 消息之前的最后一条历史消息）。

规则：
- 摘要消息不计入会话消息表、不显示在消息列表、不改变会话标题与消息状态。
- 当前最新用户消息必须原样出现在请求末尾，不得被纳入摘要或改写。
- 请求不得包含其他会话摘要/消息、目标 AI 占位消息、空内容消息或非对话元数据。
- 无摘要或未触发压缩时，请求格式与 v1 契约完全一致（仅 `user`/`assistant` 消息）。
- `system` 摘要消息是 v1 请求格式的兼容扩展（v1 客户端忽略未知角色类别不影响既有流式解析）；
  `stream=true` 的响应格式与 SSE 解析规则保持 v1 不变。

## 3. 上下文预算与触发（与 `data-model.md` §3 一致）

- 容量 `C` 来自 `ModelConfig.contextWindowTokens`（默认 `32_768`，`MODEL_CONTEXT_WINDOW` 可覆盖）。
- 估算：文本 `ceil(UTF-8 字节 / 2)`，每条消息 +8，每次请求 +256。
- 触发阈值 `T = floor(0.80 × C)`；硬上限 `H = floor(0.90 × C)`；最近预算 `R = floor(0.35 × C)`；
  摘要预留 `S = floor(0.20 × C)`；最近至少保留 4 条非空消息。
- 自动压缩：基线估算 > `T` 且存在可压缩较早历史时，在流式请求前执行；压缩后请求必须
  ≤ `T`（必要时裁剪摘要前缀/最旧非当前保留消息），最终必须 ≤ `H`。
- 手动整理：不依赖 `T`；存在可压缩较早历史即执行；无可压缩历史为 no-op。

## 4. 失败降级

- 摘要生成任何失败 → 保持旧摘要原样（无摘要则仍无摘要），不写入新摘要；以“旧摘要（如有）+
  覆盖边界之后消息”按 `H` 确定性剔除最旧且非当前消息（必要时截断摘要前缀），本轮回复继续。
- 仍无法在 `H` 内构造请求 → 本次生成以 `StreamFailure.ContextTooLong` 失败；不发送超限请求。
- 离线/摘要服务不可用不影响已能容纳的对话；回复请求本身的网络失败按 v1 既有失败/重试处理。

## 5. 发布前发送校验

- `sendMessage` 在写入任何消息前估算 `estimateMessage(用户消息) + 256 ≤ H`；不满足返回
  `SendMessageOutcome.TooLong`，不创建消息/占位、不更新会话、不发起任何模型请求。
- 该规则不适用于摘要调用（摘要输入分段受 `summaryInputBudget` 约束）。

## 6. 安全与隐私

- 摘要请求与摘要注入请求只包含当前会话自身内容；禁止跨会话数据。
- 摘要正文、旧摘要、消息原文、系统提示词、API Key 均不得写入日志、异常消息或 UI 错误详情；
  日志仅记录元数据（见 `contracts/ui-context-contract.md` §5）。
- 摘要结果不写入用户消息表，不导出、不跨设备同步。
