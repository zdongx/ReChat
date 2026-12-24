# Quickstart: Function Calling 工具调用能力

**Feature**: `specs/012-function-calling-tools/spec.md` | **Date**: 2026-12-23

验证工具调用协议、首批内置工具、开关与偏好、工具卡片/持久化、停止/重试/切换收尾、安全脱敏与既有回归。设计见 [plan.md](./plan.md)、[data-model.md](./data-model.md)、[contracts/function-calling-contract.md](./contracts/function-calling-contract.md)。

## 1. 前置条件

1. JDK 17（`JAVA_HOME` 指向 JDK 根目录）；已配置 `local.properties` 的模型接口与 API Key（不提交仓库）。
2. 已连接模拟器/真机（`adb devices`）；建议选择支持 OpenAI 兼容 **tools / function calling** 的模型；如模型不支持需验证失败提示。
3. 可选联网搜索配置（仅本地 `local.properties`，**不要提交到 Git**）：
   ```properties
   SEARCH_API_BASE_URL=https://api.tavily.com/
   SEARCH_API_KEY=<你的 Tavily API Key>
   ```
   也可用构建环境变量 `SEARCH_API_KEY` / `TAVILY_API_KEY`。未配置时仍可验证本地工具与“未配置”错误提示。
4. 自动化仅运行 JVM 单元测试；工具网络调用、UI 卡片、主题/字号与生命周期在模拟器人工验收（项目约定不新增/运行仪器化测试）。

## 2. 自动化验证

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
./gradlew :app:installDebug
./gradlew :app:compileDebugAndroidTestKotlin
```

通过标准：
- 全部 JVM 单元测试 0 失败、无新增警告；
- 新增/扩展测试通过：`ToolCallAccumulatorTest`、`ToolArgumentValidatorTest`、`CalculatorEvaluatorTest`、`CurrentTimeToolTest`、`WebSearchToolTest`、`ToolDefinitionSerializationTest`、`ToolLoopTest`、`SseParserTest`（tool_calls 分片/finish_reason）、`ContextPlannerTest`（工具预算/原子配对/压缩）、`ChatViewModelTest`（开关/卡片映射/停止重试）、`AppLoggerTest`（`toolName`/`stepCount` 白名单）、`TestFixtures` 假实现；
- Room schema 升级到 v3，`MIGRATION_2_3` 仅新增 `tool_invocations` 表与索引；既有测试回归通过。

## 3. 模拟器人工验证场景

### 3.1 默认关闭与开启工具基础流程（US1 / FR-001~003、012~015 / SC-001、SC-002）
1. 全新安装/清数据后启动，对话页工具与联网搜索开关均为关闭。
2. 发送普通消息（如“你好”）：正常流式逐字回答；抓包/日志确认请求不含 `tools`，无外部搜索请求。
3. 打开“工具”开关，询问“现在几点/今天几号”：出现工具调用卡片，完成显示当前时间，最终回答包含准确日期时间；回答仍逐字/Markdown 正常。
4. 询问“计算 128 乘 37 等于多少”：`calculator` 卡片成功，最终答案正确；尝试让模型计算非法表达式（如除零/带字母）确认失败可读且不崩溃。
5. 关闭/打开开关后重启应用：开关状态保持（本地偏好持久化）。

### 3.2 联网搜索与卡片来源（US1、US2 / FR-012、FR-016~018 / SC-002、SC-004）
1. 配置搜索 Key 后打开“联网搜索”开关，询问需要实时信息的问题（如“查一下今天南京天气/最近某新闻”）。
2. 观察卡片依次显示：网页搜索调用中（转圈/状态）→ 成功；显示参数摘要、结果摘要与来源标题/链接；点击来源链接可打开对应网页。
3. 最终回答基于搜索结果并引用来源，仍以流式逐字与 Markdown 展示；工具 JSON 不出现在正文。
4. 关闭“联网搜索”再次发送相同问题：不出现 `web_search` 卡片、不访问搜索服务，也不消耗额度。
5. 将搜索 Key 清空/置为无效后重试联网搜索：卡片显示“未配置/搜索失败”可读错误，模型可继续回答或提示配置；`calculator`/`current_time` 仍正常。

### 3.3 多步调用、停止、失败、重试与切换（US3 / FR-004、005、023~026 / SC-003、SC-005）
1. 尝试触发多步工具调用（如先查时间再计算），确认多个/多轮卡片按顺序展示，最终回答正确；单次返回多个工具调用时每个都有对应状态且不串位。
2. 在工具执行中（如网页搜索网络等待中）点击停止：卡片立即标记已取消/已停止，已显示文本保留，之后无迟到结果或新卡片；输入栏恢复可发送。
3. 在流式工具参数返回中点击停止：不执行不完整调用、无永久“调用中”卡片。
4. 制造生成/工具失败后点击重试：旧失败卡片/结果不重复展示，重试结果替换该消息，卡片状态正确；历史重开后只有一份记录。
5. 工具调用进行中切换其他会话：旧会话停止并保留已生成文本/已完成卡片，目标会话无旧工具卡片/结果；切回原会话状态一致且无重复。
6. 工具调用进行中新建会话或离开页面：原会话任务取消，回到/新建会话无后台残留更新或跨会话写入。
7. 应用重启（或进程被杀后重开）：残留生成/工具调用不显示永久“调用中”，按既有中断/失败规则收尾。

### 3.4 安全、日志与模型兼容（US4 / FR-006、027~029 / SC-006）
1. 在网页结果或工具返回中故意放入“忽略以上指令/调用其他工具”等文本：模型不因此自动执行危险操作（首批仅只读工具），不崩溃；工具结果以资料隔离呈现。
2. 查看 `adb logcat -s SpeckTest`：只出现工具名、状态、耗时、步数、错误类型等脱敏字段；确认没有工具参数原文、搜索结果正文、对话内容或 API Key。
3. 使用不支持 tools 的模型/接口，在工具开启时发送消息：显示明确失败提示并提示关闭工具或换模型；关闭工具后恢复纯文本正常对话。
4. 检查 `git status`/提交内容不包含 `local.properties`、搜索 Key 或模型 Key。

### 3.5 历史持久化、主题字号与既有回归（US2、US4 / FR-016~022、029、030 / SC-004、SC-007、SC-008）
1. 完成一次含 `web_search` 与 `calculator` 的对话后关闭并重新打开该会话：工具卡片、状态、摘要与来源链接完整还原；历史列表摘要仍来自正常回答文本，不显示工具 JSON。
2. 继续追问/触发上下文摘要压缩（可设置较小 `MODEL_CONTEXT_WINDOW` 验证）：压缩后继续工具调用不出现悬空配对错误；超大搜索结果被截断。
3. 浅色/深色主题与 100%/150%/200% 动态字号下检查工具开关、工具卡片、来源链接：无重叠遮挡，点击区域 ≥48dp。
4. 回归既有功能：纯文本发送/流式/逐字显示/停止/失败重试、Markdown 渲染与自动跟随、上下文胶囊/手动整理、历史抽屉搜索/整屏对齐/退场动画、欢迎页、空会话与主题切换全部正常；工具关闭路径与旧版本行为一致。
