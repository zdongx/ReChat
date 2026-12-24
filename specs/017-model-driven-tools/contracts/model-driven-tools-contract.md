# Contract: 模型自主工具调用与联网搜索开关契约

**Feature**: `specs/017-model-driven-tools/spec.md` | **Date**: 2026-12-23

本契约定义移除“工具”开关后的 UI/状态/偏好接口、工具目录过滤、规划触发/降级、上下文/日志与验证映射。字段与规则见 `data-model.md`。

## 1. UI 与偏好契约

### 1.1 底部工具栏

- `ToolToggleBar` 只接收 `webSearchEnabled`、`onWebSearchEnabledChange`、`tokens`、`modifier`；不接收/不渲染“工具”开关；
- 底部仅存在“联网搜索”chip：
  - `testTag("web_search_toggle")` 保留；
  - 未选中：`surface` 背景 + `outline` 边框 + `statusContent` 文案；选中：`brandContainer` 背景 + `onBrandContainer` 文案 + `Check` 图标（非仅颜色）；
  - 最小触控 `tokens.minTouchTarget`（48dp）；沿用主题/字号/无障碍。
- `tools_toggle` 不再存在；不允许隐藏但仍可点击/残留占位。

### 1.2 状态/意图/偏好清理

- 删除 `ChatUiState.toolsEnabled`；`ChatUiState.webSearchEnabled` 保留，默认 `false`；
- 删除 `ChatIntent.SetToolsEnabled`；保留 `ChatIntent.SetWebSearchEnabled`；
- `ChatViewModel` 不再收集 `observeToolsEnabled`、不提供 `setToolsEnabled`、不在 sync 输出 `toolsEnabled`；保留 web search 观察/设置；
- `ChatScreen` 移除 `onToolsEnabledChange` 与 `ToolToggleBar` 的 `toolsEnabled` 参数；
- `AppPreferences` 删除 `toolsEnabled`、`setToolsEnabled`；`AppPreferencesDataStore` 不再读写 `tools_enabled` 键（旧键值保留、不迁移、不删除）；保留 `webSearchEnabled`（默认 `false`）与 `setWebSearchEnabled`；
- `ChatRepository` 删除 `observeToolsEnabled`、`setToolsEnabled`；保留 `observeWebSearchEnabled`、`setWebSearchEnabled`；
- Fakes/TestFixtures/测试代码同步清理上述死代码。

## 2. 工具目录契约

`ToolRegistry.definitionsFor(webSearchEnabled: Boolean): List<ToolDefinition>`：

- 遍历已注册工具定义：
  - `web_search` → 仅 `webSearchEnabled == true` 时包含；
  - 其他工具（`current_time`、`calculator` 及未来本地工具）→ 始终包含；
- `webSearchEnabled == false` 时结果不含任何 `web_search`；
- 工具注册表为空时返回空列表；不因搜索未配置而抛出异常（未配置在调用 `web_search` 时由现有搜索客户端返回可读失败）。

## 3. 仓库规划/执行契约

文件：`app/src/main/kotlin/com/specktest/chat/data/repository/ChatRepositoryImpl.kt`

- `streamAssistantReply` 只读取 `preferences.webSearchEnabled.first()`；不读取已删除的 `toolsEnabled`；
- `activeToolDefinitions = toolRegistry?.definitionsFor(webSearchEnabled).orEmpty()`；
- `planningPotential = activeToolDefinitions.isNotEmpty() && taskPlanner != null`；
- 规划触发与结果（保持既有语义，不新增规则/确认）：
  - `taskPlanner == null` 或工具目录为空 → 保持既有普通流式/工具循环路径；
  - 有规划器与工具目录 → 先调用 `TaskPlanner.plan`：
    - 空计划 → 普通流式回答，不发送工具、不生成任务/工具卡；
    - 合法非空计划 → 既有 `TaskScheduler` 执行 + 最终回答流式；
    - Unsupported/Failed/Invalid → 既有降级（012 工具循环，`loopToolDtos = activeToolDtos` 按搜索开关过滤；或可读失败）；
  - 工具调用/规划失败/步数限制/取消/重试沿用现有 `StreamFailure`/任务/工具状态及持久化收尾，不静默丢消息/卡死/无限循环；
- 本地工具始终提供给规划/工具目录（`current_time`、`calculator`）；`web_search` 仅在开关开启时提供；
- 旧 `tools_enabled=false` 不参与任何分支/过滤。

## 4. 上下文、日志与兼容契约

- `observeContextUsage`：combine 参数仅消息、摘要、`webSearchEnabled`；使用 `activeDefinitions = toolRegistry?.definitionsFor(webSearchEnabled).orEmpty()`；`toolTokens` 始终包含本地工具定义与规划开销（`activeDefinitions.isNotEmpty() && taskPlanner != null` 时计入 `estimatePlannerOverheadTokens`），随 `webSearchEnabled` 增减 `web_search` 定义开销；不再依赖 `toolsEnabled`；
- `streamAssistantReply` 的 `extraOverheadTokens` 使用与 §3 相同 `activeToolDefinitions`/`planningPotential` 公式；
- 日志白名单/事件（`task_plan_generated`/`tool_call_started`/`tool_call_finished` 等）不变；不记录用户对话、任务目标/参数/结果、网页内容、API Key；
- Room schema/实体/DAO/迁移不变；DataStore 不迁移/不删除旧键；既有消息/任务/工具/来源/历史数据与展示（任务1/任务2、合并展示、默认收起、来源按需展开、无计划工具卡、流式/逐字/Markdown/自动跟随、停止/重试、主题/字号）不变；
- 既有 `web_search_toggle` testTag 保留；`tools_toggle` 移除。

## 5. 验证映射

| 需求 | JVM 自动化 | 模拟器人工（quickstart） |
|---|---|---|
| FR-001、FR-005、FR-015 UI/状态/偏好清理与旧偏好兼容 | `ChatViewModelTest`（仅 web search 开关）、`AppPreferences`/Fake 编译回归 | 3.1、3.3 |
| FR-002~004 工具目录/自动规划/空计划直答/规划降级 | `ToolRegistryTest`、`TaskRepositoryTest`、`ToolLoopTest` | 3.1、3.2 |
| FR-006~007 联网搜索关/开/未配置/失败 | `ToolRegistryTest`、`TaskRepositoryTest`、`WebSearchToolTest`/`TavilySearchClientTest` | 3.2 |
| FR-008~010 通用性/上下文/日志 | `TaskRepositoryTest`（上下文开销）、`AppLoggerTest`、`Context*` 回归 | 3.4 |
| FR-011~014 数据/历史/任务工具展示/流式/主题兼容 | 全量既有 JVM 测试、`ContextCompactionRepositoryTest`、`ToolCardPresentationTest`、`CardCollapsePolicyTest`、`ThemeTokensTest` | 3.3、3.4 |
