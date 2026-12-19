# Implementation Plan: 对话页内嵌历史会话侧边面板

**Branch**: `003-chat-history-drawer` | **Date**: 2026-12-19 | **Spec**: [spec.md](./spec.md)

## Summary

把历史会话从独立列表页面改为对话页内嵌交互：对话页左上角提供“历史会话”按钮，点击后在当前页面
内容区左侧展开历史会话侧边面板，右上角提供“新建会话”按钮；移除以独立会话列表页面/路由为主流程的
启动与导航方式，应用启动直接进入对话页。

技术方案：

- 仍以单一 `ChatScreen` + `ChatViewModel` 作为对话页单一 MVI 视图模型，扩展 `ChatUiState` /
  `ChatIntent` 承载历史会话列表与面板开合状态；切换会话、新建会话在同一个 ViewModel 内完成，
  不进行页面/路由跳转。
- 通过现有 `ChatRepository.observeConversations()` 驱动历史列表（沿用既有本地持久化与排序），
  通过既有 `setLastActiveConversationId()` 保持活跃会话恢复；不修改数据层、数据库 schema、
  SSE 客户端或模型配置。
- 在对话页内容区（顶部栏下方）叠加左侧历史面板与遮罩，保留顶部栏历史/新建按钮可操作；
  `BackHandler` 优先收起面板；切换/新建时复用既有停止生成逻辑（部分内容保留为 `STOPPED`）。
- 删除独立会话列表页面与路由（`ui/conversations/*` 与相关测试），`AppNavHost` 简化为单屏宿主；
  同步清理因移除返回按钮/前次澄清冲突的过时测试与 TalkBack 专用语义（保留动态字号与对比度）。

## Technical Context

**Language/Version**: Kotlin 2.0.21（JVM 17）；只修改/新增 Kotlin + Jetpack Compose UI 与 ViewModel 代码

**Primary Dependencies**: 沿用现有依赖与锁定版本：Compose BOM 2024.12.01 / Material3、
activity-compose 1.9.3（提供 `BackHandler`）、lifecycle-viewmodel-compose 2.8.7、
kotlinx-coroutines 1.9.0、Room 2.6.1、DataStore 1.1.1、navigation-compose 2.8.5
（不再用于历史/会话列表路由；不新增依赖，不调整版本）

**Storage**: 不修改现有 Room（`conversations` / `messages`）、DataStore
（`last_active_conversation_id`）或任何持久化契约；历史面板展示并复用已有会话数据；
面板开合状态为界面临时状态，不持久化

**Testing**: 现有 JUnit 4 + kotlinx-coroutines-test + MockWebServer + Compose UI Test
（`compose-ui-test-junit4`、androidx.test.ext:junit、androidx.test:core-ktx）；
新增 `ChatHistoryViewModelTest`（JVM）与 `ChatHistoryDrawerTest`（仪器化），并调整/删除因移除
独立会话列表页与返回入口而过时的测试；遵循测试优先，测试先写并观察失败再实现

**Target Platform**: Android 手机应用（`minSdk 26`、`targetSdk 35`、`compileSdk 35`）；
支持系统浅色/深色与动态字号

**Project Type**: Android 单模块应用（`app`）；本特性为对话页 UI/ViewModel/导航流程改造

**Performance Goals**:
- 历史面板展开/收起、会话切换与新建在当前页即时响应（SC-002、SC-004、SC-005 的 1 秒内完成）；
- 打开/关闭面板不阻塞流式生成或造成消息丢失/重复；
- 20+ 会话与会话切换列表滚动流畅，不出现布局抖动。

**Constraints**:
- 不进行独立历史页面跳转：历史会话只通过当前对话页左侧面板访问；应用启动直接进入对话页
  （恢复上次活跃会话或进入新会话空白页）（FR-002、FR-017、FR-018、FR-019）；
- 历史列表展示本地全部会话（含当前会话），按最近更新时间倒序，当前会话标识；不新增/修改
  持久化字段（FR-003~FR-005、FR-016）；
- 切换会话/新建会话期间的行为沿用既有规则：停止当前生成并保留已生成部分为 `STOPPED`；
  打开/关闭面板不打断生成；点击当前会话仅关闭面板（FR-008、FR-009、FR-010、FR-013、FR-015）；
- 视觉沿用 Material 3 主题 token（浅/深色、动态字号），`ui/` 中无硬编码颜色（FR-022）；
  按 2026-12-19 澄清不新增 TalkBack/无障碍语义要求与测试；
- 既有发送、流式、停止、重试、本地持久化、模型接口配置行为不变（FR-023）；
  面板内不重复放置新建会话按钮，新建仅位于右上角（FR-024）。

**Scale/Scope**: 主要影响 `ui/chat/`（`ChatScreen.kt`、`ChatViewModel.kt`、`ChatIntent.kt`、
`ChatUiState.kt`、`ChatVisualState.kt`）、新增 `ui/chat/HistoryDrawer.kt`，以及
`ui/navigation/AppNavHost.kt`；删除 `ui/conversations/` 四个文件与旧会话列表测试；不修改
`data/`、`domain/`、`di/` 与模型网络层。

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| 原则/约束 | 结论 | 计划中的落实方式 |
|---|---|---|
| I. 规格驱动开发 | PASS | 计划严格映射 `spec.md` 的 FR-001~FR-024、SC-001~SC-011；不引入规格外功能（删除/重命名/搜索会话、账号等）；规格/计划/任务/代码同变更同步。 |
| II. 测试优先（不可协商） | PASS | 先写失败的 `ChatHistoryViewModelTest` 与 `ChatHistoryDrawerTest`（覆盖面板开合、排序、切换、新建、生成交互、返回键），再实现 ViewModel/UI；既有消息行为与动态字号/对比度测试作为回归门禁。 |
| III. 简洁性 | PASS | 复用现有单 `ChatViewModel` + `ChatUiState` MVI 与 `ChatRepository`，不新建第二套 ViewModel/状态源；历史面板为轻量 Compose overlay，不引入新依赖或新架构；删除被取代的独立列表页代码保持仓库精简。 |
| IV. 可观测性 | PASS | 不改变现有日志脱敏与错误展示；切换/新建/停止沿用现有仓库事件；新增 UI 不记录消息内容或密钥；测试仅使用合成数据。 |
| V. 版本与兼容性 | PASS | 不修改依赖版本、数据库 schema、DataStore key、模型接口或流式协议；保留现有行为契约与状态语义；移除的独立会话列表页面仅影响界面流程，按规格 FR-023 仅调整流程相关测试。 |
| VI. Kotlin 与 MVI 架构 | PASS | 全部 Kotlin；对话页仍由不可变 `ChatUiState` + sealed `ChatIntent` + `ChatViewModel` 单向驱动；切换/新建为 ViewModel Intent，界面只渲染状态并上报 Intent；会话切换互斥串行，结构化协程取消旧收集任务。 |
| VII. 流式响应与多轮对话 | PASS | 复用既有 `streamAssistantReply`、`stopGeneration`、`retryMessage` 与上下文组装逻辑；切换/新建时取消生成并保留 `STOPPED` 部分；上下文按会话隔离；不改变流式状态机与持久化语义。 |
| 附加约束：Android + Kotlin/MVI/流式 | PASS | 保持 Android/Kotlin/MVI 单向数据流与流式状态模型；无偏离。 |
| 附加约束：密钥不入库/不泄露 | PASS | 不触碰 `local.properties`、BuildConfig 或网络层；截图/测试仅使用合成数据。 |
| 附加约束：对话数据隐私 | PASS | 历史面板只读取本地已有会话标题，不新增网络传输或日志输出；不泄露对话内容。 |
| 附加约束：生成文件不手改 | PASS | 不涉及生成文件；Room schema 不变。 |
| 附加约束：偏离需记录 | PASS | 无 MUST 类规则偏离，Complexity Tracking 无需记录。 |

**Phase 0 gate**: PASS（无 NEEDS CLARIFICATION，决策见 `research.md`）。
**Post-Phase 1 re-check**: PASS（`data-model.md`、`contracts/ui-history-contract.md` 与
`quickstart.md` 与宪法原则一致，无新增偏离）。

## Project Structure

### Documentation (this feature)

```text
specs/003-chat-history-drawer/
├── plan.md                      # This file (/speckit-plan command output)
├── research.md                  # Phase 0 output (/speckit-plan command)
├── data-model.md                # Phase 1 output (/speckit-plan command)
├── quickstart.md                # Phase 1 output (/speckit-plan command)
├── contracts/
│   └── ui-history-contract.md   # 对话页历史面板与顶部按钮 MVI/交互契约
├── checklists/
│   └── requirements.md          # 规格质量检查清单
└── tasks.md                     # Phase 2 output (/speckit-tasks command - NOT created by /speckit-plan)
```

### Source Code (repository root)

```text
app/src/main/kotlin/com/specktest/chat/
└── ui/
    ├── navigation/
    │   └── AppNavHost.kt        # 更新：单屏宿主，解析活跃会话后直接渲染 ChatScreen；移除 conversation_list 路由
    ├── chat/
    │   ├── ChatUiState.kt       # 更新：新增历史列表模型与 isHistoryOpen
    │   ├── ChatIntent.kt        # 更新：新增 ToggleHistory/CloseHistory/SelectConversation/NewConversation
    │   ├── ChatViewModel.kt     # 更新：历史列表收集、面板状态、会话切换/新建、生成停止与互斥串行
    │   ├── ChatVisualState.kt   # 更新：按 2026-12-19 澄清移除 TalkBack 专用 accessibilityDescription
    │   ├── HistoryDrawer.kt     # 新增：左侧历史面板 overlay（遮罩、关闭、空态、列表、当前标识）
    │   └── ChatScreen.kt        # 更新：顶部历史/新建按钮、内容区侧边面板、BackHandler；移除返回按钮与 TalkBack 语义修饰
    ├── components/
    │   └── EmptyState.kt        # 复用（按需微调以支持历史空态 testTag）
    ├── conversations/           # 删除被历史面板取代的独立列表页面
    │   ├── ConversationListScreen.kt
    │   ├── ConversationListViewModel.kt
    │   ├── ConversationListIntent.kt
    │   └── ConversationListUiState.kt
    └── theme/                   # 复用 ChatVisualTokens/Theme 不变

app/src/test/kotlin/com/specktest/chat/
├── ui/chat/ChatViewModelTest.kt          # 保持并通过既有对话行为测试
├── ui/chat/ChatVisualStateTest.kt        # 更新：移除 accessibilityDescription 测试
├── ui/chat/ChatHistoryViewModelTest.kt   # 新增：历史面板/切换/新建/生成交互 JVM 测试
└── ui/conversations/ConversationListViewModelTest.kt  # 删除（被历史面板逻辑取代）

app/src/androidTest/kotlin/com/specktest/chat/ui/
├── ChatScreenTest.kt                     # 更新 ChatScreen 调用签名为新接口，行为断言不变
├── ChatVisualStyleTest.kt                # 更新调用签名并移除已删 TalkBack 语义断言；保留样式/动态字号断言
├── ChatHistoryDrawerTest.kt              # 新增：历史按钮/面板/切换/新建/返回/空态/长列表仪器化测试
├── ChatAccessibilityTest.kt              # 删除（依据 2026-12-19 澄清移除 TalkBack 测试）
├── ConversationListScreenTest.kt         # 删除（独立列表页已移除）
└── ConversationListVisualTest.kt         # 删除（独立列表页已移除）
```

**Structure Decision**: 保持现有单 `app` 模块与 `ui/` 分层。历史会话能力并入对话页
`ui/chat/`，不引入独立 `HistoryViewModel` 或多源状态；`HistoryDrawer.kt` 只做呈现与回调。
`data/`、`domain/`、`di/`、Room/DataStore/网络层完全不变。被取代的独立会话列表页面
（`ui/conversations/`）与其测试删除，避免保留不可达页面与双入口。

## Complexity Tracking

> **Fill ONLY if Constitution Check has violations that must be justified**

无宪法违规项，无需记录。
