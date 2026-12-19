# Implementation Plan: 聊天页面视觉样式升级

**Branch**: `002-chat-visual-style` | **Date**: 2026-12-19 | **Spec**: [spec.md](./spec.md)

## Summary

在保持发送消息、流式接收、停止、重试与本地持久化等全部功能行为不变的前提下，对现有
Jetpack Compose 对话页与会话列表页进行 Material 3 视觉升级：

- 通过主题语义 token（`ChatVisualTokens` + `MaterialTheme.colorScheme`）统一管理页面背景、
  顶部栏、用户/AI 气泡、输入栏、空态、加载态、发送中、流式中、失败/停止/中断状态和
  会话列表配色，界面组件不硬编码颜色。
- 气泡采用用户右对齐主色背景、AI 左对齐表面色背景、16dp 圆角与 8dp 消息间距；输入栏
  使用圆角多行输入框与统一样式的发送/停止按钮。
- 以现有 `ChatUiState` / `MessageUiModel` 为唯一数据来源派生视觉状态（发送中/流式中等），
  不修改 ViewModel、Repository、Room、DataStore、SSE 客户端或模型配置。
- 保留现有界面文案、测试标签与行为，补充主题 token、对比度、全状态样式、TalkBack 语义与
  动态字号自动化测试；通过模拟器浅色/深色截图对比完成视觉验收。

## Technical Context

**Language/Version**: Kotlin 2.0.21（JVM 17）；仅修改/新增 Kotlin/Compose UI 代码

**Primary Dependencies**: 仅使用现有依赖：Jetpack Compose（Compose BOM 2024.12.01、
Material3）、activity-compose 1.9.3、navigation-compose 2.8.5、lifecycle-viewmodel-compose
2.8.7；不新增任何第三方依赖

**Storage**: 不涉及变更；沿用现有 Room（会话/消息）与 DataStore（上次活跃会话），
本特性不新增、不修改数据表或持久化行为

**Testing**: 现有 JUnit 4.13.2 + kotlinx-coroutines-test + MockWebServer + Compose UI Test
（`compose-ui-test-junit4`、androidx.test.ext:junit、androidx.test:core-ktx）；
新增 JVM token/对比度/视觉状态映射测试与仪器化 Compose 视觉/无障碍测试；现有 48 个单元
测试与 10 个仪器化测试必须继续通过

**Target Platform**: Android 手机应用（沿用 `minSdk 26`、`targetSdk 35`、`compileSdk 35`）；
支持系统浅色/深色模式与系统动态字体

**Project Type**: Android 单模块应用（`app`）；本特性为既有 UI 层视觉呈现升级

**Performance Goals**:
- 不引入新的可感知性能退化：流式追加期间界面保持可响应，不出现可感知的样式抖动或闪烁
  （SC-001、SC-002）；
- 长消息（数千字符/无空格长串）与 10 轮以上多轮对话滚动保持流畅（SC-008、SC-009）；
- 主题切换无需重启，即时重新渲染且会话/生成状态不丢失（SC-010）。

**Constraints**:
- 严格视觉/可访问性/可测试性变更：不改变发送、流式、停止、重试、本地持久化、导航及
  模型接口配置行为（FR-019）；
- 所有可视颜色来自 Material 3 语义 token，界面组件硬编码颜色值为 0（FR-001、SC-007）；
- 气泡固定几何：用户右对齐主色背景、AI 左对齐表面色背景、16dp 圆角、8dp 垂直间距
  （FR-002~FR-005）；
- 浅色/深色主题跟随系统切换；对比度满足 WCAG AA（普通文本 ≥ 4.5:1，大号文本/非文本
  关键元素 ≥ 3:1）（FR-014、FR-015）；
- 动态字体至少覆盖 100%–200% 字体缩放且关键内容不截断/不重叠（FR-016）；
- 触控目标 ≥ 48dp，交互控件与消息具备可读屏语义标签（FR-017）；
- 现有界面文案、测试标识（`chat_input`、`message_list`、`new_conversation_button` 等）与
  现有测试保持兼容；不修改既有功能行为断言。

**Scale/Scope**: 主要涉及 5 个 UI/主题源文件（`Theme.kt`、`ChatVisualTokens.kt`（新增）、
`ChatScreen.kt`、`ChatVisualState.kt`（新增）、`EmptyState.kt`（新增）、
`ConversationListScreen.kt`）及对应新增测试；不涉及数据层、网络层与状态层。

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| 原则/约束 | 结论 | 计划中的落实方式 |
|---|---|---|
| I. 规格驱动开发 | PASS | 计划仅覆盖 `spec.md` 的 FR-001~FR-020 与 SC-001~SC-010；不引入行为变更或范围外功能；规格、计划、任务与代码同变更同步。 |
| II. 测试优先（不可协商） | PASS | 先写失败的 token/对比度/视觉状态映射测试与 Compose 视觉/无障碍测试，再改 UI；现有单元测试与仪器化测试作为回归门禁必须全部通过（FR-020）。 |
| III. 简洁性 | PASS | 复用现有 Material 3 组件与基线 `lightColorScheme`/`darkColorScheme`；仅新增一个轻量 token 对象、一个纯视觉状态映射函数与共享空态组件；不新增依赖、不引入 Hilt/截图库/新架构。 |
| IV. 可观测性 | PASS | 不改动现有日志与错误展示语义；失败/停止/中断状态继续在界面明确展示；日志与截图中不出现密钥或真实用户数据（验证使用合成测试文本）。 |
| V. 版本与兼容性 | PASS | 不修改依赖版本（全部沿用 `gradle/libs.versions.toml` 锁定版本）；不改变对外接口/数据契约/数据库 schema；视觉改动不破坏现有测试标识与文案。 |
| VI. Kotlin 与 MVI 架构 | PASS | 仅 Kotlin 实现；界面仍只依据不可变 `ChatUiState`/`ConversationListUiState` 渲染，视觉状态由 UI 层纯函数派生；不修改 ViewModel 意图/状态流，不引入可变业务状态。 |
| VII. 流式响应与多轮对话 | PASS | 发送中/流式中/完成/停止/失败/中断状态由既有 `MessageStatus` 与内容推导，仅改变视觉呈现；不改动流式追加、停止、重试、多轮上下文、持久化逻辑；现有行为测试继续覆盖。 |
| 附加约束：Android + Kotlin/MVI/流式 | PASS | 保持现有技术栈与架构；本特性不偏离 MVI 单向数据流与流式状态建模。 |
| 附加约束：密钥不入库/不泄露 | PASS | 不修改模型配置、`local.properties` 或网络层；截图与测试使用合成数据。 |
| 附加约束：对话数据隐私 | PASS | 不新增数据采集或日志；界面与无障碍语义仅呈现当前用户可见消息。 |
| 附加约束：生成文件不手改 | PASS | 不涉及生成文件；Room schema 不变。 |
| 附加约束：偏离需记录 | PASS | 无 MUST 类规则偏离，Complexity Tracking 无需记录。 |

**Phase 0 gate**: PASS（无 NEEDS CLARIFICATION；视觉 token 映射、动态字号、无障碍与
验证方式决策见 `research.md`）。
**Post-Phase 1 re-check**: PASS（`data-model.md` 视觉状态/Token 模型、`contracts/visual-contract.md`
与 `quickstart.md` 均与宪法原则一致，无新增偏离或复杂化）。

## Project Structure

### Documentation (this feature)

```text
specs/002-chat-visual-style/
├── plan.md                  # This file (/speckit-plan command output)
├── research.md              # Phase 0 output (/speckit-plan command)
├── data-model.md            # Phase 1 output (/speckit-plan command)
├── quickstart.md            # Phase 1 output (/speckit-plan command)
├── contracts/
│   └── visual-contract.md   # 视觉 Token / 状态 / 无障碍呈现契约
├── checklists/
│   └── requirements.md      # 规格质量检查清单
└── tasks.md                 # Phase 2 output (/speckit-tasks command - NOT created by /speckit-plan)
```

### Source Code (repository root)

```text
app/src/main/kotlin/com/specktest/chat/
└── ui/
    ├── theme/
    │   ├── Theme.kt                 # 更新：提供浅/深色 MaterialTheme 与 ChatVisualTokens
    │   └── ChatVisualTokens.kt      # 新增：语义颜色/形状/尺寸/气泡宽度 token
    ├── components/
    │   └── EmptyState.kt            # 新增：对话页与会话列表共用的空态组件
    ├── chat/
    │   ├── ChatScreen.kt            # 更新：气泡、输入栏、顶部栏、空/加载/全部状态样式
    │   ├── ChatVisualState.kt        # 新增：由 MessageUiModel 推导发送中/流式中等视觉状态
    │   └── ChatUiState.kt           # 保持不变（仅作为视觉状态输入）
    └── conversations/
        └── ConversationListScreen.kt # 更新：页面背景/顶部栏/空态/按钮与对话页统一 token

app/src/test/kotlin/com/specktest/chat/ui/
├── theme/ThemeTokensTest.kt          # 新增：token 映射 + WCAG 对比度计算
└── chat/ChatVisualStateTest.kt       # 新增：视觉状态派生纯函数测试

app/src/androidTest/kotlin/com/specktest/chat/ui/
├── ChatVisualStyleTest.kt            # 新增：空/发送中/流式/失败/长消息/多轮样式与几何
├── ChatAccessibilityTest.kt          # 新增：TalkBack 语义标签/角色/触控目标/动态字号布局
└── ConversationListVisualTest.kt     # 新增：会话列表视觉一致性与无登录/语音/图片入口
```

**Structure Decision**: 保持现有单 `app` 模块与 `ui/theme`、`ui/chat`、`ui/conversations`
结构不变。视觉 token 集中在 `ui/theme/ChatVisualTokens.kt`，共享空态位于 `ui/components/`；
视觉状态映射作为 `ui/chat/ChatVisualState.kt` 中的纯函数存在以便单元测试。不修改
`domain/`、`data/`、`di/`、`ViewModel` 与既有 `specs/001-multi-turn-chat/` 行为契约。

## Complexity Tracking

> **Fill ONLY if Constitution Check has violations that must be justified**

无宪法违规项，无需记录。
