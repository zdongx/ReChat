# Data Model: 移除工具开关并由模型自主决定工具调用

**Feature**: `specs/017-model-driven-tools/spec.md` | **Date**: 2026-12-23

本特性为工具开关/偏好清理与默认工具策略调整：**不修改 Room schema、实体、DAO、迁移、任务/工具/消息持久化结构或依赖**。以下定义移除/保留的偏好与 UI 状态、工具目录推导与仓库规划分支。

## 1. UI 状态 / Intent / 偏好变更

| 成员 | 变更 | 约束/说明 |
|---|---|---|
| `ToolToggleBar` 参数 | 移除 `toolsEnabled`、`onToolsEnabledChange`；保留 `webSearchEnabled`、`onWebSearchEnabledChange`、`tokens`、`modifier` | 只渲染“联网搜索”chip；保留 `web_search_toggle` testTag、Check 选中态、`minTouchTarget` ≥48dp、主题/字号样式；删除 `tools_toggle` 与“工具”文案 |
| `ChatUiState.toolsEnabled` | 删除 | 不再有 `toolsEnabled` 默认/状态输出；其余字段不变（尤其 `webSearchEnabled` 默认 false） |
| `ChatIntent.SetToolsEnabled` | 删除 | `ChatIntent.SetWebSearchEnabled` 保留；无用户工具模式 Intent |
| `ChatViewModel.toolsEnabled` / `observeToolsEnabled` 收集 / `setToolsEnabled` / `sync` 输出 | 删除 | 仅保留 `webSearchEnabled` 观察、`setWebSearchEnabled` 与 sync 输出；其余消息/任务/工具/上下文逻辑不变 |
| `ChatScreen` | 移除 `onToolsEnabledChange` 与 `ToolToggleBar(toolsEnabled=...)` | 保留 `onWebSearchEnabledChange` 与布局；`ToolToggleBar` 仅接收搜索开关参数 |
| `AppPreferences.toolsEnabled` / `setToolsEnabled` | 删除（接口与 DataStore 实现） | 不再读取/写入 `tools_enabled`；旧 DataStore 键保留物理数据但不读取、不删除、不迁移；`webSearchEnabled`/`setWebSearchEnabled` 保留默认 false 持久化 |
| `ChatRepository.observeToolsEnabled` / `setToolsEnabled` | 删除接口默认方法 | 更新 `ChatRepositoryImpl`、Fakes、测试；`observeWebSearchEnabled`/`setWebSearchEnabled` 保留 |
| `FakeAppPreferences` / `FakeChatRepository` / 测试 Env | 清理 `initialToolsEnabled`/`toolsEnabledFlow`/相关方法/参数 | 不保留死代码；测试改以默认偏好/`webSearchEnabled` 验证新策略 |

## 2. 可用工具目录推导

| 输入 | 输出 |
|---|---|
| `ToolRegistry.definitionsFor(webSearchEnabled: Boolean)` | 始终包含所有已注册非 `web_search` 工具（如 `current_time`、`calculator`）；当且仅当 `webSearchEnabled == true` 时包含 `web_search` |
| `webSearchEnabled = false`（默认/旧偏好缺失） | 目录仅含本地工具；规划器/模型请求工具均无 `web_search`；不发起外部搜索 |
| `webSearchEnabled = true` | 目录包含本地工具 + `web_search`（即使搜索服务未配置也提供；调用时由现有 `TavilySearchClient` 返回“搜索服务未配置”可读失败） |
| 工具注册表为空 | 目录为空；仓库不进入规划（`planningPotential=false`），普通请求保持既有纯文本/空工具路径 |

- 删除旧 `definitionsFor(toolsEnabled, webSearchEnabled)` 签名；所有调用点更新为 `definitionsFor(webSearchEnabled)`。
- 旧版本 `tools_enabled=false` 不再参与任何目录过滤/规划判断。

## 3. 仓库规划与上下文规则

| 场景/字段 | 规则 |
|---|---|
| `streamAssistantReply` 偏好读取 | 仅读取 `preferences.webSearchEnabled.first()`；不读取/不再存在 `toolsEnabled` |
| `activeToolDefinitions` | `toolRegistry?.definitionsFor(webSearchEnabled).orEmpty()`；本地工具默认始终存在 |
| `planningPotential` | `activeToolDefinitions.isNotEmpty() && taskPlanner != null`（移除 `toolsEnabled &&`） |
| 规划结果 `tasks: []` | `OrchestrationOutcome.PlainAnswer`：不提供工具、不渲染任务/工具卡，直接普通流式回答（现有行为不变） |
| 规划合法非空计划 | 既有 `TaskScheduler` 执行、任务步骤合并展示、最终回答流式生成（不变） |
| 规划 Unsupported / Failed / Invalid | 既有降级：012 工具循环（`loopToolDtos = activeToolDtos` 按 `webSearchEnabled` 过滤）或现有可读失败；不静默丢消息/不无限循环 |
| 工具不支持/限制/失败 | 既有 `StreamFailure.ToolUnsupported`/`ToolStepLimit`/工具失败/任务失败语义与日志保持 |
| `observeContextUsage` | combine 仅 `messages` + `summary` + `webSearchEnabled`；`activeDefinitions = toolRegistry?.definitionsFor(webSearchEnabled).orEmpty()`；`toolTokens = estimateToolDefinitionsTokens(activeDefinitions) + if (activeDefinitions.isNotEmpty() && taskPlanner != null) estimatePlannerOverheadTokens(runtimeEnvironmentProvider()) else 0`；不依赖 `toolsEnabled` |
| `streamAssistantReply` 上下文 extra overhead | 同上：`estimateToolDefinitionsTokens(activeToolDefinitions) + if (planningPotential) estimatePlannerOverheadTokens(runtimeEnvironmentProvider()) else 0` |
| 日志/隐私 | 既有脱敏事件/白名单字段不变；不记录用户输入、任务目标/参数/结果、网页内容、API Key |

**额外请求代价**：存在规划器与本地工具时（默认）普通请求也将执行一次规划请求；空计划后直接流式回答；这是模型自主判断工具调用的预期成本，已记录于规格假设与计划 Complexity Tracking。

## 4. 保留不变的数据与契约

- Room schema/entities/DAOs/migrations：完全不变；`TaskPlan`/`TaskStep`/`ToolInvocation`/`Message`/`Conversation`/`ContextSummary` 数据不变。
- DataStore 仅保留 `web_search_enabled` 与 `last_active_conversation_id` 的有效读写；旧 `tools_enabled` 键不读取、不修改。
- `ToolRegistry.execute`/`ToolArgumentValidator`/`ToolResultFormatter`/Tool 实现不变；`WebSearchTool` 配置失败路径不变。
- `ToolCardPresentation`、`CardCollapsePolicy`、`TaskStepToolPresentation`、`TaskPlanCard`、`ToolInvocationCard`、`MessageItems`、`ToolToggleBar` 的“联网搜索”视觉/交互不变（除删除“工具”chip）。
- 最终回答流式/逐字/Markdown/自动跟随、停止/重试/切换/历史恢复、主题/字号、上下文压缩/摘要、日志白名单与既有 testTag（`web_search_toggle` 等）不变；`tools_toggle` 移除。

## 5. 关系

```text
AppPreferences
├── webSearchEnabled (默认 false，持久化) ──▶ ChatUiState/ViewModel/ToolToggleBar（仅保留开关）
└── toolsEnabled (删除；旧 tools_enabled 键不读取/不迁移)

ToolRegistry.definitionsFor(webSearchEnabled)
├── false → [current_time, calculator, ...本地工具]
└── true  → [current_time, calculator, ..., web_search]

ChatRepositoryImpl.streamAssistantReply
├── activeToolDefinitions = definitionsFor(webSearchEnabled)
├── planningPotential = activeToolDefinitions.isNotEmpty() && taskPlanner != null
├── 空计划 → PlainAnswer；合法计划 → 既有调度/回答；失败/不支持 → 既有降级
└── observeContextUsage 使用相同目录/规划开销公式
```
