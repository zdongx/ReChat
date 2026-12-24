# Data Model: 通用任务规划与调度（Agent Task Planning & Orchestration）

**Feature**: `specs/013-agent-task-orchestration/spec.md` | **Date**: 2026-12-23

本特性在 012 的工具调用基础上新增任务计划/步骤持久化与运行期模型；**不修改既有 conversations/messages/context_summaries/tool_invocations 表字段与语义**；Room schema 从 **v3 升级到 v4**（新增 `task_plans`、`task_steps` 表及索引），旧数据保留。不新增依赖。

## 1. 既有模型（保留兼容）

- `Message` / `MessageUiModel`：保留既有字段与 `toolInvocations` 默认空列表；新增 `taskPlan: TaskPlan? = null` / `taskPlan: TaskPlanUiModel? = null`（放在末尾默认值，既有构造与持久化不变）。
- `ToolDefinition` / `ToolCall` / `ToolInvocation` / `ToolInvocationStatus` / `ToolRegistry` / 工具偏好（`tools_enabled`、`web_search_enabled`）与 012 语义保持。
- 工具执行结果格式（`ToolExecutionResult.Success/Failure`）、不可信资料包装、日志白名单 `toolName`/`stepCount`/`status`/`durationMs`/`errorType` 保持；新增任务字段见 §6。

## 2. 计划 Schema（模型输出/运行期）

`TaskPlanDraft`：模型返回的结构化计划（由内部规划工具 `submit_task_plan` 或兼容 JSON 解析得到）：

```json
{
  "goal": "string，可选/可为空",
  "tasks": [
    {
      "id": "t1",
      "title": "任务名称（非空，<=120）",
      "tool": "已注册工具名",
      "arguments": { "param": "value 或 {{t1.output}}" },
      "dependsOn": ["t0"],
      "parallelizable": true
    }
  ]
}
```

字段约束：
- `tasks` 可为空数组（表示不需要工具，直接普通回答）；非空时最多 `MAX_PLAN_TASKS = 10`；
- `id` 唯一，匹配 `[A-Za-z0-9_-]{1,32}`；
- `title` 非空且 trim 后非空，长度上限 120；
- `tool` 必须存在于当前可用工具目录；
- `arguments` 必须是 JSON 对象（可空 `{}`），大小受参数长度上限约束，由工具自身 `ToolArgumentValidator` 校验；
- `dependsOn` 必须引用同计划内、未形成环的任务 ID；
- `arguments` 字符串中可含输出引用 `{{taskId.output}}`；`taskId` 必须存在于 `dependsOn`（直接依赖）中；计划校验阶段解析引用集合，执行前再次校验目标已成功且输出存在；
- `parallelizable` 仅在工具风险允许只读/查询/本地计算时生效；有副作用/高风险工具强制串行（本阶段工具均为低风险）。

## 3. 任务与步骤运行期模型

| 实体/字段 | 类型 | 约束/说明 |
|---|---|---|
| `TaskPlan.id` | Long | 持久化主键；新建重试生成新 plan |
| `TaskPlan.conversationId` / `messageId` | Long | 绑定会话与助手消息；消息/会话删除级联 |
| `TaskPlan.goal` | String? | 计划目标摘要（展示用） |
| `TaskPlan.status` | TaskPlanStatus | `PLANNING`/`EXECUTING`/`COMPLETED`/`FAILED`/`CANCELLED` |
| `TaskPlan.replanCount` | Int | 已执行重规划次数，默认 0，上限 `MAX_REPLANS=2` |
| `TaskPlan.createdAt` / `updatedAt` | Long | 时间戳 |
| `TaskStep.id` | Long | 持久化主键 |
| `TaskStep.planId` | Long | FK task_plans CASCADE |
| `TaskStep.conversationId` / `messageId` | Long | 归组/观察用（冗余便于查询） |
| `TaskStep.taskKey` | String | 计划内任务 ID（如 `t1`），同一 plan 内唯一 |
| `TaskStep.title` | String | 展示任务名称/目标 |
| `TaskStep.toolName` | String | 执行工具名 |
| `TaskStep.argumentsTemplateJson` | String | 原始参数模板（含引用占位符） |
| `TaskStep.resolvedArgumentsJson` | String? | 绑定前序输出后的实际参数（执行时确定） |
| `TaskStep.dependsOnJson` | String | 依赖任务 key 的 JSON 数组 |
| `TaskStep.status` | TaskStatus | `PENDING`/`RUNNING`/`SUCCESS`/`FAILED`/`CANCELLED`/`SKIPPED` |
| `TaskStep.resultContent` / `resultSummary` | String? | 任务结果内容（已截断）与卡片摘要 |
| `TaskStep.errorMessage` | String? | 可读错误（脱敏） |
| `TaskStep.toolInvocationId` | Long? | 关联的 `tool_invocations.id`（可空，便于与工具卡片关联） |
| `TaskStep.stepOrder` | Int | 计划内顺序（展示/并行调度基准） |
| `TaskStep.parallelizable` | Boolean | 模型建议并行标记（经工具风险校验） |
| `TaskStep.createdAt` / `updatedAt` | Long | 时间戳 |

### 3.1 状态转换

**TaskPlanStatus**：`PLANNING → EXECUTING → COMPLETED | FAILED | CANCELLED`；执行中触发重规划仍为 `EXECUTING`，重规划失败/非法进入 `FAILED`。

**TaskStatus**：
- `PENDING → RUNNING`（依赖满足、开始执行）
- `RUNNING → SUCCESS | FAILED | CANCELLED`
- `PENDING → SKIPPED`（依赖失败/取消/计划取消，未执行）
- `FAILED` 后若该任务被重规划替换，旧任务标记保留历史或删除（实现约定：保留已完成记录，替换/新增未完成任务；任务 key 在同 plan 内唯一，替换可由新 plan 版本/更新 row 实现；重试则删除整个旧 plan）。

**不变量**：
- 依赖任务开始的必要条件是全部 `dependsOn` 为 `SUCCESS`；
- 同一任务不会同时处于两个状态；任务完成后不再变更（重试除外）；
- 计划结束/停止/失败/完成后不存在 `RUNNING` 步骤或 `RUNNING` 工具记录；
- 任务输出引用必须指向成功的前置任务，且引用值来自该任务 `resultContent`；
- 任务/工具记录严格绑定 `conversationId + messageId`，不跨会话。

## 4. 持久化表（Room v4）

### 4.1 `task_plans`（新增）

| 列 | 类型 | 约束 |
|---|---|---|
| `id` | INTEGER PK AUTOINCREMENT | 主键 |
| `conversation_id` | INTEGER NOT NULL | FK conversations ON DELETE CASCADE |
| `message_id` | INTEGER NOT NULL | FK messages ON DELETE CASCADE |
| `goal` | TEXT | 可空 |
| `status` | TEXT NOT NULL | TaskPlanStatus 枚举转换 |
| `replan_count` | INTEGER NOT NULL DEFAULT 0 | 重规划计数 |
| `created_at` / `updated_at` | INTEGER NOT NULL | 时间戳 |

索引：`(conversation_id)`、`(message_id)`；同一消息可以拥有一个当前 plan（重试删除旧 plan；重规划更新当前 plan）。

### 4.2 `task_steps`（新增）

| 列 | 类型 | 约束 |
|---|---|---|
| `id` | INTEGER PK AUTOINCREMENT | 主键 |
| `plan_id` | INTEGER NOT NULL | FK task_plans ON DELETE CASCADE |
| `conversation_id` | INTEGER NOT NULL | 查询/隔离 |
| `message_id` | INTEGER NOT NULL | 查询/隔离 |
| `task_key` | TEXT NOT NULL | 计划内任务 ID，唯一索引 `(plan_id, task_key)` |
| `title` | TEXT NOT NULL | 任务名称/目标 |
| `tool_name` | TEXT NOT NULL | 工具名 |
| `arguments_template_json` | TEXT NOT NULL | 含输出引用模板 |
| `resolved_arguments_json` | TEXT | 绑定后的参数 |
| `depends_on_json` | TEXT NOT NULL | 依赖 key 的 JSON 数组 |
| `status` | TEXT NOT NULL | TaskStatus 枚举 |
| `result_content` | TEXT | 截断结果 |
| `result_summary` | TEXT | UI 摘要 |
| `error_message` | TEXT | 脱敏错误 |
| `tool_invocation_id` | INTEGER | 关联工具调用 ID（可空） |
| `step_order` | INTEGER NOT NULL | 顺序 |
| `parallelizable` | INTEGER NOT NULL | 0/1 |
| `created_at` / `updated_at` | INTEGER NOT NULL | 时间戳 |

索引：`(plan_id)`、`(conversation_id)`、`(message_id)`。迁移 `MIGRATION_3_4` 仅 `CREATE TABLE`/`CREATE INDEX`，不改旧表；旧数据升级保留。

## 5. 运行期任务执行上下文

| 实体/字段 | 约束/说明 |
|---|---|
| `RuntimeEnvironmentInfo.nowMillis` | 来源：注入的 `clock()`；默认系统当前时间 |
| `RuntimeEnvironmentInfo.zoneId` | 系统/注入时区 |
| `RuntimeEnvironmentInfo.localeTag` | 系统/注入语言环境 |
| `TaskExecutionBudget` | `maxTasks=10`、`maxTotalExecutions=12`、`maxReplans=2`、`maxParallelTasks=4`，单任务超时复用工具超时（或配置常量） |
| `TaskPlan.status` / `replanCount` | 随执行/重规划持久化更新 |

运行时环境信息仅作为与问题无关的环境元数据提供给 planner/synthesizer；不包含业务场景判定规则。

## 6. 日志白名单字段（脱敏）

在 012 白名单（`conversationId`、`messageId`、`status`、`durationMs`、`errorType`、`toolName`、`stepCount` 等）基础上新增非敏感字段：
- `planId`（数字/字符串 ID）
- `taskId`（任务 key/ID）
- 复用 `status`、`durationMs`、`stepCount`、`errorType` 记录任务执行；事件如 `task_plan_generated`、`task_started`、`task_finished`、`task_plan_cancelled`。

禁止字段：用户输入、计划 goal 若含用户原文则不记录、任务参数原文、解析后参数、任务结果/摘要正文、工具结果、网页内容、API Key。（`goal` 可视为用户/模型生成内容，不写日志。）

## 7. 界面展示模型

`TaskPlanUiModel`：`planId`、`goal`（展示计划目标/摘要）、`status`、`replanCount`、`steps: List<TaskStepUiModel>`。
`TaskStepUiModel`：`taskKey`、`title`、`toolName`、`displayToolName`（沿用/扩展 `toolDisplayName`）、`status`、`dependsOn: List<String>`、`resultSummary`、`errorMessage`、`parallelizable`、`stepOrder`（UI 顺序）。

`MessageUiModel.taskPlan: TaskPlanUiModel? = null`；`Message.taskPlan: TaskPlan? = null`（由 repository `observeMessages` 合并 `task_plans`/`task_steps` Flow 映射）。

## 8. 关系

```text
Conversation 1 ── * Message（assistant）
                        │ 1 ── 0..1 TaskPlan（task_plans）
                        │            │ 1 ── * TaskStep（task_steps）
                        │            │            └─ tool_invocation_id ── ToolInvocation（tool_invocations）
                        │ 1 ── * ToolInvocation（012 既有）
RuntimeEnvironmentInfo ──▶ Planner / Scheduler 请求上下文（非持久化）
```
