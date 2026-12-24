# Research: 移除工具开关并由模型自主决定工具调用

**Feature**: `specs/017-model-driven-tools/spec.md` | **Date**: 2026-12-23

## R-1 当前工具开关链路

**现状**：
- UI：`ToolToggleBar` 有“工具”和“联网搜索”两个 chip；`ChatScreen` 调用 `SetToolsEnabled`/`SetWebSearchEnabled`。
- 状态/回调：`ChatUiState.toolsEnabled`、`ChatViewModel` 收集 `observeToolsEnabled` 并在 sync 中输出。
- 偏好：`AppPreferences.toolsEnabled`（默认 false）持久化在 DataStore `tools_enabled`。
- 仓库/工具：`ChatRepositoryImpl` 读取 `toolsEnabled`；`ToolRegistry.definitionsFor(toolsEnabled, webSearchEnabled)` 中 `web_search` 由 `webSearchEnabled` 控制，其余工具由 `toolsEnabled` 控制；`planningPotential = toolsEnabled && ...`；`observeContextUsage` 也依赖 `toolsEnabled`。
- 结果：用户不打开“工具”时不会进入任务规划，也不能调用 `current_time`/`calculator`；旧偏好 false 会持续阻止本地工具，与模型自主判断矛盾。

## R-2 工具目录与自主规划策略

**决策**：
- `ToolRegistry.definitionsFor(webSearchEnabled: Boolean)`：本地工具（`current_time`、`calculator` 及未来本地工具）始终包含；`web_search` 仅 `webSearchEnabled=true` 时包含。
- `ChatRepositoryImpl` 不再读取 `toolsEnabled`：
  - `planningPotential = activeToolDefinitions.isNotEmpty() && taskPlanner != null`；
  - 有规划器与工具目录时每次请求先规划：空计划 → 普通流式回答；合法非空计划 → 既有调度/最终回答；Unsupported/Failed/Invalid → 既有 012 工具循环/失败降级；
  - 规划器缺失或工具目录为空的测试/边界场景保持既有路径（无规划器时直接走原工具循环/纯文本逻辑）。
- `observeContextUsage` 按当前 `webSearchEnabled` 过滤工具目录，并始终把工具定义与规划开销计入预算（`activeDefinitions.isNotEmpty() && taskPlanner != null`）。
- 旧 `tools_enabled` DataStore 值不再读取，保留物理键不迁移。

**理由**：满足“模型自主判断”与“旧偏好不阻止工具”，改动限定在分支条件与工具目录过滤；空计划已有 `PlainAnswer` 路径可直接复用。

**备选方案**：保留内部 tools 开关默认 true 但仍保留 UI 状态——用户要求删除按钮且清理死代码；按问题关键词判断是否规划——违反通用性要求（禁止场景硬编码）。

## R-3 联网搜索开关保留与行为

**决策**：
- 保留 `webSearchEnabled` 偏好（默认 false）、`ToolToggleBar` 中“联网搜索”chip、`web_search_toggle` testTag、Check 选中态、48dp/主题/字号样式与 ViewModel/Repository Flow。
- `webSearchEnabled=false`：`definitionsFor(false)` 不含 `web_search`；规划器/模型工具目录无该定义；旧 012 工具循环同样不暴露；不请求外部搜索。
- `webSearchEnabled=true`：加入 `web_search`；未配置搜索 Key 时 `TavilySearchClient.search` 继续抛可读 `SearchClientException("搜索服务未配置")`，经 `WebSearchTool`/`ToolRegistry`/调度层转为脱敏失败；不影响 `current_time`/`calculator` 与普通回答。
- 未配置搜索服务时仍按规格在开启后暴露工具并返回可读调用失败（与当前行为一致，不额外隐藏/新增配置检查）。

**理由**：外部网络/额度授权与本地工具自主决策分离；保留既有 testTag/DOM 语义与搜索链路，最小风险。

**备选方案**：移除联网搜索开关——会在用户不知情时消耗外部额度/发起网络请求，不符合当前产品授权边界；把未配置搜索自动隐藏——用户无法得知开关为何无效，规格明确要求返回可读失败。

## R-4 死代码清理与兼容

**决策**：
- 删除 `AppPreferences.toolsEnabled`/`setToolsEnabled`、`ChatRepository.observeToolsEnabled`/`setToolsEnabled`、`ChatUiState.toolsEnabled`、`ChatIntent.SetToolsEnabled`、`ChatViewModel` 字段/Flow/处理/set 方法、`ToolToggleBar` 的“工具”chip/参数、`ChatScreen` 对应回调；`ToolRegistry.definitionsFor` 签名简化为 `(Boolean)`。
- 同步清理 `TestFixtures`/`FakeAppPreferences`/`FakeChatRepository` 中的 `toolsEnabled` 状态与初始参数，更新 `ChatViewModelTest`、`ToolLoopTest`、`TaskRepositoryTest`、AndroidTest 编译；不保留无调用接口/死代码。
- 数据层旧 `tools_enabled` 键保留但不再被读取（无需迁移/删除）；Room schema/实体/DAO/迁移完全不变；历史任务/工具/消息数据格式不变。
- 保留 `ToolCardPresentation`、`CardCollapsePolicy`、`TaskStepToolPresentation`、卡片展示与所有业务日志。

**理由**：规格 FR-015 要求清理无效 UI/状态/死代码；删除内部接口调用点可控且测试会同步暴露遗漏；旧键不读即可保证升级兼容。

**备选方案**：保留 `toolsEnabled` API 仅从 UI 隐藏——留下永远 true/false 的歧义死码且测试/Fakes 仍复杂；删除旧 DataStore key——需要迁移/清理逻辑，超出“不要求数据库迁移”的范围。

## R-5 上下文、日志与降级

**决策**：
- `observeContextUsage` 与 `streamAssistantReply` 使用同一 `definitionsFor(webSearchEnabled)` + `planningPotential` 公式计算工具/规划开销；搜索关闭时不计 `web_search`，本地工具/规划开销始终计入。
- 日志事件/字段保持既有脱敏白名单（`toolName`/`stepCount`/`status`/`durationMs`/`errorType`/`planId`/`taskId` 等）；不新增/不记录用户内容、参数、结果、网页或 Key。
- 降级链保持：规划 Unsupported/Failed/Invalid → 现有 012 工具循环（工具目录按搜索开关过滤）；规划返回空 tasks → PlainAnswer 普通流式；工具不支持/步数限制等现有失败事件保留；不新增用户确认/循环。

**理由**：保证上下文估算与实际请求工具目录一致；不改既有错误/日志契约。

## R-6 测试与验证

**决策**：
- 新增/扩展 JVM：`ToolRegistryTest`（本地工具始终在目录、`web_search` 开关过滤）；`TaskRepositoryTest`（默认偏好自动规划、空计划直答、搜索关闭不含 web_search/开启包含、规划降级、上下文开销、默认/旧偏好场景无需 tools 参数）；`ToolLoopTest`（更新原 tools disabled 用例为默认本地工具/空工具目录 ToolUnsupported/步数限制回归）；`ChatViewModelTest`（仅 web_search 开关默认关闭/持久化/观察、无 tools toggle）。
- 全量回归（`ContextCompactionRepositoryTest`、`ToolContextTest`、`ToolCardPresentationTest`、`CardCollapsePolicyTest`、`ThemeTokensTest`、流式/逐字/自动跟随/Markdown/历史）；`./gradlew :app:testDebugUnitTest :app:assembleDebug :app:compileDebugAndroidTestKotlin`。
- 模拟器人工验收 quickstart 3.1~3.4；不新增/运行仪器化测试。

**理由**：核心变更集中在工具目录与规划分支，纯逻辑/仓库测试可完整覆盖；UI/网络/配置失败与旧偏好升级通过人工验收。
