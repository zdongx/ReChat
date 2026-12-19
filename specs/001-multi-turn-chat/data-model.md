# Data Model: 基础多轮文本对话

**Feature**: `specs/001-multi-turn-chat/spec.md` | **Date**: 2026-12-19

本文件描述本地持久化模型、领域模型、校验规则与消息状态转换。数据仅保存在设备本地：
Room 保存会话与消息，DataStore 保存上次活跃会话 ID；模型配置不落库，来自 `BuildConfig`。

## 1. 实体与关系

```text
Conversation (1) ──────< (N) Message
```

- 一个会话包含多条消息；一条消息只属于一个会话。
- 删除会话时消息级联删除（schema 支持；本版本 UI 不提供删除入口）。

## 2. Conversation（会话）

**领域模型** `com.specktest.chat.domain.models.Conversation`
**Room 表** `conversations`（`ConversationEntity`）

| 字段 | 类型（领域/Kotlin） | Room 列 | 约束 | 说明 |
|---|---|---|---|---|
| id | `Long` | `id INTEGER PRIMARY KEY AUTOINCREMENT` | 唯一 | 自增主键 |
| title | `String` | `title TEXT NOT NULL` | 非空 | 展示标题；默认 `新对话` |
| createdAt | `Long` | `created_at INTEGER NOT NULL` | epoch millis | 创建时间 |
| updatedAt | `Long` | `updated_at INTEGER NOT NULL` | `updatedAt >= createdAt` | 最后更新时间；列表排序依据 |

**校验与派生规则**:
- 新建会话时 `title = "新对话"`，`createdAt = updatedAt = 当前时间`。
- 写入该会话首条用户消息时自动生成标题（若标题仍为默认值）：对消息文本去除首尾空白、把连续空白
  折叠为单个空格，截取前 20 个字符，若被截断则追加 `…`；结果为空则保持 `新对话`。
- 每次消息追加（发送用户消息、重试开始）与终态写入（完成/停止/失败/中断）时更新 `updatedAt`。
- 会话列表按 `updatedAt DESC`（同值时按 `id DESC`）返回。

## 3. Message（消息）

**领域模型** `com.specktest.chat.domain.models.Message`
**Room 表** `messages`（`MessageEntity`）

| 字段 | 类型（领域/Kotlin） | Room 列 | 约束 | 说明 |
|---|---|---|---|---|
| id | `Long` | `id INTEGER PRIMARY KEY AUTOINCREMENT` | 唯一 | 自增主键，天然表达会话内顺序 |
| conversationId | `Long` | `conversation_id INTEGER NOT NULL` FK → `conversations.id` ON DELETE CASCADE，建索引 | 非空 | 所属会话 |
| role | `MessageRole` (`USER` / `ASSISTANT`) | `role TEXT NOT NULL` | 枚举字符串 | 发送方角色 |
| content | `String` | `content TEXT NOT NULL DEFAULT ''` | 用户消息创建时非空且非空白；AI 消息生成中可为空 | 文本内容；生成中为已接收内容（内存） |
| status | `MessageStatus?` | `status TEXT` | 用户消息为 `null`；AI 消息必填 | AI 回复生命周期状态 |
| createdAt | `Long` | `created_at INTEGER NOT NULL` | epoch millis | 创建时间 |
| updatedAt | `Long` | `updated_at INTEGER NOT NULL` | epoch millis | 最后更新时间 |

**枚举 `MessageStatus`**（Room 中经 `TypeConverter` 存为枚举名文本；未知值按 `FAILED` 处理）：

| 枚举值 | 中文展示 | 含义 | 终态 | 可重试 |
|---|---|---|---|---|
| `GENERATING` | 生成中 | 正在接收流式回复 | 否 | 否 |
| `COMPLETED` | 已完成 | 正常结束 | 是 | 否 |
| `STOPPED` | 已停止 | 用户主动停止，保留已展示部分 | 是 | 否（可发送新消息） |
| `FAILED` | 生成失败 | 网络/超时/HTTP/协议错误 | 是 | 是 |
| `INTERRUPTED` | 生成已中断 | 应用进程在生成中被终止，重启后标记 | 是 | 是 |

**重试资格**: 仅当一条会话的**最后一条消息**为 AI 消息且状态为 `FAILED` 或 `INTERRUPTED` 时可重试；
其他情况的重试请求被忽略。

**校验规则**:
- 用户消息：创建前 `content.isNotBlank()` 必须成立；发送时保留用户原始输入文本作为 `content`
  （仅用于判定空白时检查 `isNotBlank()`，存储与展示不改变文本）；`status` 必须为 `null`。
- AI 消息：插入时 `content = ""`、`status = GENERATING`；`status` 不得为 `null`。
- 消息 `content` 不写入日志。

**查询**:
- `observeMessages(conversationId)`：`WHERE conversation_id = :id ORDER BY id ASC` 返回 `Flow`。
- 发送/重试时读取的上下文历史同样按 `id ASC` 排序。

## 4. 消息状态转换

```text
发送新消息 / 重试
      │
      ▼
  GENERATING
   │   │   │   │
   │   │   │   └── 网络/超时/HTTP/协议错误 ──▶ FAILED ──(重试)──┐
   │   │   │                                                  │
   │   │   └── 收到 [DONE]/正常结束 ──────────▶ COMPLETED（终态）
   │   │                                                      │
   │   └── 用户停止（已有内容）──────────────▶ STOPPED（终态）
   │                                                          │
   └── 用户停止（尚无内容）──▶ 删除该占位消息                     │
                                                              │
  应用重启发现遗留 GENERATING ──▶ INTERRUPTED ──(重试)──────────┘
                                                              │
                                                              ▼
                                                         GENERATING（内容清空，同一条记录）
```

**转换规则**:
1. **发送**：在事务中插入用户消息（`role = USER`, `status = null`）与 AI 占位消息
   （`role = ASSISTANT`, `status = GENERATING`, `content = ""`），同时更新会话标题与 `updatedAt`。
2. **流式进行中**：内容只保存在内存 `UiState` 中，不逐片段写库。
3. **正常完成**：写入完整内容，状态 `GENERATING → COMPLETED`，更新 `updatedAt`。
4. **用户停止（已有内容）**：取消生成协程并关闭网络调用，写入已接收内容，状态 `→ STOPPED`。
5. **用户停止（尚无内容）**：删除该 AI 占位消息，不保存空回复。
6. **失败**：写入已接收内容（可能为空），状态 `→ FAILED`；错误原因展示在 UI，但不持久化敏感细节。
7. **进程终止恢复**：应用启动时对数据库执行 `UPDATE messages SET status = 'INTERRUPTED',
   updated_at = now WHERE status = 'GENERATING'`（保留已落库内容，通常为空）；这些消息可重试。
8. **重试**：目标消息（会话最后一条且 `FAILED`/`INTERRUPTED`）的内容清空、状态置
   `GENERATING`、更新 `updatedAt`；请求上下文取 `id < 目标 id` 的当前会话全部消息；流式结果
   写回**同一条消息**，不新增消息行；终态规则同上（包括重试过程中再次停止/失败）。
9. **全局约束**：正常运行时同一时刻全局最多一条 `GENERATING` 消息（单生成任务）；生成过程中切换
   会话先停止原生成（转为 `STOPPED` 或删除空占位）再切换。

## 5. 多轮上下文组装规则

- 发送新消息时，请求 `messages` = 当前会话中除新插入的 AI 占位消息外的全部消息（按 `id ASC`），
  每项映射为 `{role: "user" | "assistant", content: 消息内容}`。
- 重试时，请求 `messages` = 当前会话中 `id < 目标消息 id` 的全部消息（按 `id ASC`）。
- 所有消息查询必须带 `conversation_id` 过滤；禁止跨会话拼接上下文。
- `STOPPED` 的部分回复保留在历史中，并作为后续请求的 `assistant` 消息参与上下文。
- 失败/中断目标消息本身不进入重试请求（避免把不完整内容发给模型）。

## 6. AppPreferences（DataStore）

**存储**：DataStore Preferences
**键**：`last_active_conversation_id`（`Long`，可选，无默认值）

| 场景 | 行为 |
|---|---|
| 创建或切换到某会话 | 写入该会话 `id` |
| 应用启动 | 读取该 `id`；若对应会话仍存在则直接恢复进入该会话；否则忽略并进入会话列表 |
| 数据安全 | 仅存非敏感 ID，不存消息内容、API Key 或个人信息 |

## 7. ModelConfig（非持久化）

**来源**：`BuildConfig.MODEL_BASE_URL`、`BuildConfig.MODEL_NAME`、`BuildConfig.MODEL_API_KEY`
（由 `local.properties` 注入；`MODEL_API_KEY` 为空时回退读取环境变量 `OPENROUTER_API_KEY`；默认空字符串）。

| 字段 | 规则 |
|---|---|
| baseUrl | 去除首尾空白；为空则配置缺失；规范化确保以 `/` 结尾后交给 Retrofit |
| modelName | 去除首尾空白；为空则配置缺失 |
| apiKey | 仅用于 `Authorization: Bearer <key>` 请求头；不得输出到日志/UI/对话/仓库 |

**校验**：任一字段为空白 → 发起请求时返回 `MissingConfig` 失败，UI 提示“模型配置缺失，请检查
local.properties”，不发起网络请求。API Key 不得被写入 Room、DataStore 或日志。

## 8. 持久化与恢复保证

- 已 `COMPLETED` / `STOPPED` / `FAILED` 的消息在应用重启后内容、顺序、状态完整恢复（FR-016）。
- 遗留 `GENERATING` 在启动时转为 `INTERRUPTED` 并允许重试（FR-017）。
- Room schema v1 导出到版本控制；后续 schema 变更必须提供迁移并记录兼容性说明。
