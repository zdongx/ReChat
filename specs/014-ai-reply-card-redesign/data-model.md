# Data Model: AI 回复任务与工具卡片视觉改版

**Feature**: `specs/014-ai-reply-card-redesign/spec.md` | **Date**: 2026-12-23

本特性为**纯展示层改版**：不修改 Room schema、领域模型、仓库接口、网络协议或持久化数据。以下定义展示数据映射、派生展示模型、界面临时状态与主题 token。

## 1. 输入展示模型（现有字段，保持兼容）

| 模型 | 字段 | 说明 |
|---|---|---|
| `MessageUiModel` | `id`、`content`、`status`、`canRetry`、`errorMessage` | 保持现有消息状态/重试/正文流式渲染；`toolInvocations`、`taskPlan` 默认空/null |
| `ToolInvocationUiModel` | `id`、`callId`、`toolName`、`displayName`、`status`、`argumentsSummary`、`resultSummary`、`sources`、`errorMessage`、`truncated`、`stepIndex`、`callOrder` | `argumentsSummary` 由 ViewModel 映射改为人类可读摘要（见 §2），其余字段不变 |
| `TaskPlanUiModel` | `planId`、`goal`、`status`、`replanCount`、`steps` | 保持现有字段；展示摘要由纯函数派生 |
| `TaskStepUiModel` | `taskKey`、`title`、`toolName`、`displayToolName`、`status`、`dependsOn`、`resultSummary`、`errorMessage`、`parallelizable`、`stepOrder` | 保持现有字段；展开区展示 |
| `SearchSource` | `title`、`url`、`snippet` | 现有来源模型；域名/标题兜底由展示纯函数派生 |

**兼容规则**：
- `ToolInvocationUiModel.argumentsSummary` 类型保持 `String`；无参数工具/非法参数时为空字符串，UI 不渲染参数行；
- 旧历史消息 `taskPlan=null`、`toolInvocations=[]` 或仅其一存在时仍正常渲染；`MessageUiModel` 构造默认值不变；
- 现有 testTag 与状态语义保持可用（契约 §3）。

## 2. 派生展示模型（纯逻辑，不持久化）

新增 `ui/chat/ToolCardPresentation.kt` 提供不可变展示结果：

### 2.1 工具参数摘要

`toolArgumentSummary(toolName: String, argumentsJson: String): String`

| 输入 | 输出规则 |
|---|---|
| `web_search` 且含字符串 `query` | `"搜索：${query.trim()}"`（空白则空） |
| `calculator` 且含字符串 `expression` | `"计算：${expression.trim()}"`（空白则空） |
| `current_time` | `""` |
| 其他工具/未知工具 | 解析 JSON 对象，将标量键值按 `key=value` 以 ` · ` 连接并限制长度（建议 ≤120 字符）；字符串值直接展示，不显示外层 `{}`/引号；无可用键值或非法 JSON 返回 `""` |

约束：永远不返回原始 JSON 字符串；单行展示由 UI 负责省略。

### 2.2 来源展示项

`data class SourceUiModel(val index: Int, val title: String, val url: String, val domain: String)`

`fun sourceDisplayTitle(title: String, url: String): String`
- `title.trim()` 非空 → 使用标题；否则使用 `url.trim()`；仍为空 → `"来源"`。

`fun sourceDomain(url: String): String`
- 解析合法 URL 的 host，去除前缀 `www.`；解析失败/无 host 返回空字符串。

`fun visibleSources(sources: List<SearchSource>, expanded: Boolean, previewCount: Int = 3): List<SourceUiModel>`
- 默认 `expanded=false` 返回前 `previewCount`（3）条，且不超过来源总数；
- `expanded=true` 返回全部来源；
- `index` 从 1 开始连续编号（基于原始顺序，不重复/不跳号）；
- `domain` 使用 `sourceDomain(url)`；`title` 使用 `sourceDisplayTitle`。

**状态**：
- `showAllSources` 默认 `false`；仅当 `sources.size > previewCount` 时显示切换入口；展开后文案为“收起来源”，再次点击恢复前 3 条。

### 2.3 工具结果标题

`sealed interface ToolResultPresentation`：
- `Failure(message: String)`：`errorMessage` 非空（脱敏文本）；
- `SuccessSummary(text: String, count: Int?, showSourceCount: Boolean)`：
  - `errorMessage` 为空且 `sources.isNotEmpty()` → `text = "找到 ${sources.size} 条结果"`，`count = sources.size`，`showSourceCount = true`；
  - `errorMessage` 为空且 `sources.isEmpty()` → `text = resultSummary`（非空时），否则 `"已完成"`；`count = null`，`showSourceCount = false`；
- `staleErrorAndSources` 异常组合（失败同时有来源）优先失败展示，不展示来源列表；
- `truncated` 由 UI 单独展示截断提示，不改变摘要语义。

### 2.4 任务计划摘要

`data class PlanSummaryUi(val successCount: Int, val totalCount: Int, val metaText: String, val isActive: Boolean, val isFailure: Boolean)`

`fun planSummary(plan: TaskPlanUiModel): PlanSummaryUi`
- `successCount = steps.count { it.status == TaskStatus.SUCCESS }`
- `totalCount = steps.size`
- `metaText = "$successCount/$totalCount 步骤成功 · ${planStatusLabel(status)}"`；`replanCount > 0` 时追加 `" · 重规划 ${replanCount}"`
- `isActive = status == PLANNING || status == EXECUTING`
- `isFailure = status == FAILED`

支持的任务计划状态与步骤状态文案保持与 013 一致：
- `TaskPlanStatus`：`PLANNING` 规划中、`EXECUTING` 执行中、`COMPLETED` 已完成、`FAILED` 失败、`CANCELLED` 已取消
- `TaskStatus`：`PENDING` 待执行、`RUNNING` 执行中、`SUCCESS` 成功、`FAILED` 失败、`CANCELLED` 已取消、`SKIPPED` 已跳过
- 工具状态：`RUNNING` 调用中、`SUCCESS` 成功、`FAILED` 失败、`CANCELLED` 已取消（沿用现有文案）

## 3. 界面临时状态（不持久化）

| 状态 | 归属 | 默认值 | 规则 |
|---|---|---|---|
| `planExpanded` | `TaskPlanCard`（按 messageId/planId） | 活跃计划 `PLANNING/EXECUTING` 默认 `true`；终态 `COMPLETED/FAILED/CANCELLED` 默认 `false` | 用户点击摘要行切换并记录 `userToggled=true`；未手动切换时随计划状态变化按默认规则自动调整 |
| `toolExpanded` | 每个 `ToolInvocationCard`（按 invocation.id） | `true`（显示紧凑正文：参数行 + 结果 + 前 3 来源） | 点击工具卡头部切换；各工具卡独立 |
| `showAllSources` | 每个 `ToolInvocationCard` | `false` | 仅 `sources.size > 3` 显示切换入口；点击切换前 3/全部 |
| `sourceLinkOpen` | 点击事件 | 无 | URL 非空时调用 `LocalUriHandler.openUri` 并 `runCatching` 捕获异常；不影响卡片展开状态 |

上述状态仅存在于 Compose 组件生命周期/页面会话内，不写入 `ChatUiState`、Room 或 DataStore；重新打开历史或重启应用后恢复默认状态。

## 4. 展示视觉 Token（主题）

在 `BrandColors` / `ChatVisualTokens` 新增：

| Token | 浅色 | 深色 | 用途 |
|---|---|---|---|
| `successContent` | `#177A4C` | `#7AD6A7` | 成功状态文字/图标/对勾 |
| `successContainer` | `#E9F8F0` | `#153326` | 成功徽章/计划完成图标底色 |

现有 token 复用：
- 工具卡/任务区子面板背景：`pageBackground`；边框：`outline`；主文字：`aiBubbleContent`；次级文字：`statusContent`；链接/强调：`markdownLinkColor` / `brandContainer` + `onBrandContainer`；
- 失败：`errorContent`（不新增颜色）；运行中：`brand` + `brandContainer`；中立/取消/跳过：`statusContent` + `surface`/`outline`；
- 所有图标颜色使用 tokens 或 `LocalContentColor`，不在 UI 源码写死颜色值。

**对比度要求**：`successContent` 在 `successContainer` 上 ≥ 4.5:1（浅/深）；文本 `aiBubbleContent` 在 `pageBackground` 上 ≥ 4.5:1（沿用现有并回归）；非文本图标/边框对比度 ≥ 3:1。

## 5. 关系与兼容

```text
MessageUiModel
├── taskPlan: TaskPlanUiModel? ──▶ planSummary()/TaskPlanCard（本地展开状态）
└── toolInvocations: List<ToolInvocationUiModel>
      ├── argumentSummary（由 toolArgumentSummary 从 argumentsJson 映射）
      ├── result presentation（resultSummary/sources/error/truncated）
      └── sources: List<SearchSource> ──▶ visibleSources()/SourceUiModel（默认 3 条）
```

- 不改变 `TaskPlanUiModel`/`ToolInvocationUiModel` 与仓库/数据库实体之间的现有映射；
- 不改变日志白名单与字段；不新增敏感日志；
- `ChatUiState` 如无必要不新增字段；展示派生值均从现有模型计算。
