# Implementation Plan: 聊天界面视觉升级

**Branch**: `007-chat-ui-redesign` | **Date**: 2026-12-20 | **Spec**: [spec.md](./spec.md)

## Summary

对聊天界面做一次整体视觉升级：建立统一的品牌蓝与冷灰中性色体系（浅色/深色）；重做顶栏、消息呈现（AI 卡片带头像、用户渐变气泡）、悬浮输入栏与圆形发送/停止键、上下文状态胶囊；升级 Markdown 排版样式；新增空状态欢迎页与建议问题；把历史会话面板改为带分组、摘要与时间的圆角抽屉。既有功能行为、流式、停止、重试、上下文压缩（005）、Markdown 渲染规则（006）、主题与动态字号保持不变。

技术方案：
- **Token 与色板**：新增 `ui/theme/BrandPalette.kt`（浅/深全套颜色字面量，唯一与 `MarkdownPalette.kt` 一起允许出现字面量），扩展 `ChatVisualTokens`（渐变两端、描边、浅蓝底、停止色、代码卡、引用底、遮罩，及圆角/间距/行高 token），`buildChatVisualTokens(colorScheme, isDark)` 按主题选色；所有颜色对比度由 `ThemeTokensTest` 断言。
- **图标与品牌标识**：无新增依赖，`ui/components/ChatIcons.kt` 用 `ImageVector.Builder` 手绘图标，`BrandMark.kt` 绘制渐变头像/品牌标识。
- **组件重做**（仅视图层）：`ChatTopBar`、`UserMessageBubble`/`AssistantMessageCard`、`ChatComposer`（`composerAction` 三态）、重写 `ContextStatusBar`（进度胶囊）、`WelcomePanel`+`SuggestedPrompts`、重写 `HistoryDrawer`；`MarkdownContent` 仅调整样式。
- **数据（只读派生，无 schema 变更）**：`ConversationDao` 新增带“最近非空消息摘要”的子查询，`Conversation` 增加可空 `lastMessagePreview`，`HistoryConversationUiModel` 增加 `preview`；`HistoryFormatter` 纯函数负责日期分组、时间标签与摘要清理。
- **验证**：仅 JVM 单元测试（token 对比度、分组/摘要/时间、输入栏三态、胶囊逻辑、仓库摘要、既有回归）+ 模拟器人工对照 `/tmp/rechat-ui-mockup.html`；不新增设备侧自动化测试。

## Technical Context

**Language/Version**: Kotlin 2.0.21（JVM 17）；全部为 Kotlin + Jetpack Compose 代码

**Primary Dependencies**: 沿用现有锁定版本，不新增任何依赖：Compose BOM 2024.12.01（含 Material3）、Room 2.6.1、kotlinx-coroutines 1.9.0、Retrofit/OkHttp 等；不引入 `material-icons-extended`、图片加载库、动画库或字体依赖（使用系统字体，行高通过 token 控制）。

**Storage**: 不涉及变更：Room schema 保持版本 2，无迁移；仅新增只读 DAO 查询（子查询）与领域层可空字段；不修改 DataStore 与消息/摘要表。

**Testing**:
- JUnit 4.13.2 + kotlinx-coroutines-test 1.9.0（JVM 单元测试）；
- 新增：`HistoryFormatterTest`、`SuggestedPromptsTest`、`ComposerActionTest`、`ContextCapsuleLogicTest`；更新：`ThemeTokensTest`、`ChatRepositoryImplTest`、`ChatHistoryViewModelTest`（及随 token/字段变化的既有测试）；
- 遵循测试优先：先写失败的 JVM 测试并观察失败，再实现；界面外观通过模拟器人工验收（`quickstart.md`）。

**Target Platform**: Android 手机应用；`minSdk 26`、`targetSdk 35`、`compileSdk 35`；浅色/深色主题与 100%–200% 动态字号；`java.time` 在 minSdk 26 上直接可用。

**Project Type**: Android 单模块移动应用（`app/`）；本特性集中在 `ui/theme`、`ui/components`、`ui/chat`、`ui/chat/markdown` 与少量数据层只读查询。

**Performance Goals**:
- 长会话（≥ 50 条）流式生成期间滚动、输入、停止在 1 秒内响应；主题切换 1 秒内完成（SC-008）；
- 渐变 `Brush` 缓存、阴影 elevation ≤ 6dp、AI 卡片以描边为主，避免长列表重阴影；
- 历史列表摘要由单条 SQL 子查询取得，不为每个会话单独订阅消息流。

**Constraints**:
- 既有功能行为 100% 不变（FR-024）：`ChatUiState`/`ChatIntent`/`ChatViewModel` 逻辑、仓库接口、流式与停止/重试、上下文压缩、Markdown 渲染文本结果、历史交互均保持；
- 全部界面颜色来自 token，字面量仅在 `BrandPalette.kt`/`MarkdownPalette.kt`（FR-001）；对比度文字 ≥ 4.5:1、非文本 ≥ 3:1（FR-003），用户气泡白字对渐变两端均满足；
- 触控目标 ≥ 48dp（FR-005、FR-025）；无固定高度截断文本，字号 100%–200% 无重叠/遮挡；
- 会话摘要/时间只来自本地已有数据，不新增持久化、不触发网络、不写日志（FR-022、宪法 IV）；
- 不新增依赖、权限；不改模型协议与密钥处理。

**Scale/Scope**: 单用户本地应用；约 8–10 个新增/重写的 Compose 文件、4 个纯函数文件、1 个 DAO 查询、约 6 个测试文件新增/更新；不涉及数据迁移与协议变更。

**Key Dependency Versions**: 无新增或升级依赖，全部沿用 `gradle/libs.versions.toml` 锁定版本。
**Compatibility**: 无 schema/接口不兼容变更；`Conversation` 新字段带默认值；应用版本遵循 SemVer，本特性无需主版本递增。

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| 原则/约束 | 结论 | 计划中的落实方式 |
|---|---|---|
| I. 规格驱动开发 | PASS | 设计映射 `spec.md` FR-001~FR-026 与 SC-001~SC-009；搜索框、复制/重新生成等参考稿额外元素明确不在范围；`spec.md`/`plan.md`/`tasks.md` 与代码同变更同步。 |
| II. 测试优先（不可协商） | PASS | 按宪法 v2.0.0 仅用 JVM 单元测试：先写失败的 token 对比度、`HistoryFormatter`、`composerAction`、`ContextCapsuleLogic`、`SuggestedPrompts`、仓库摘要等测试，观察失败后实现；既有 JVM 测试作为回归门禁；外观通过模拟器人工验收。 |
| III. 简洁性 | PASS | 不新增依赖（手绘矢量图标、系统字体）；复用 `InputChanged` 实现建议问题填入，不新增 Intent/状态；摘要用只读 SQL 子查询而非新表/新列；渲染层改样式而不改 Markdown 渲染模型。 |
| IV. 可观测性 | PASS | 不改变现有日志与错误展示；摘要/时间/消息内容不写日志；错误（`input_error`、`context_notice`、失败状态）在新样式下仍清晰可见。 |
| V. 版本与兼容性 | PASS | 依赖版本不变；Room schema v2 不变、无迁移；领域层新增字段带默认值；既有 testTag 与行为契约保持。 |
| VI. Kotlin 与 MVI 架构 | PASS | 全部 Kotlin；界面仍由不可变 `ChatUiState` 渲染并以 `ChatIntent` 上报，新增组件为无状态展示组件；展示逻辑（三态、分组、摘要、进度）抽成纯函数，不引入第二状态源。 |
| VII. 流式响应与多轮对话 | PASS | 流式追加、停止、重试、取消语义不变；STOP 键仅映射到既有 `StopGeneration`；流式光标仅为展示；新样式不改变消息顺序与持久化。 |
| 附加约束：Android + Kotlin/MVI/流式 | PASS | 保持 Android 单模块、Kotlin、MVI 与流式；无偏离。 |
| 附加约束：密钥不入库/不泄露 | PASS | 不触碰 `local.properties`/`BuildConfig`/网络层。 |
| 附加约束：对话数据隐私 | PASS | 摘要仅本地展示，不上传、不写日志。 |
| 附加约束：生成文件不手改 | PASS | 不修改生成文件；Room schema JSON 不变（无版本升级）。 |
| 附加约束：偏离需记录 | PASS | 无 MUST 类规则偏离，Complexity Tracking 无需记录。 |

**Phase 0 gate**: PASS（无 NEEDS CLARIFICATION；决策见 `research.md`）。
**Post-Phase 1 re-check**: PASS（`data-model.md`、`contracts/ui-redesign-contract.md`、`quickstart.md` 与上述原则一致，无新增偏离）。

## Project Structure

### Documentation (this feature)

```text
specs/007-chat-ui-redesign/
├── plan.md                              # This file (/speckit-plan command output)
├── research.md                          # Phase 0 output
├── data-model.md                        # Phase 1 output
├── quickstart.md                        # Phase 1 output
├── contracts/
│   └── ui-redesign-contract.md          # 组件结构、testTag、纯函数与对比度契约
├── checklists/
│   └── requirements.md                  # 规格质量检查清单
└── tasks.md                             # Phase 2 output (/speckit-tasks command - NOT created here)
```

### Source Code (repository root)

```text
app/src/
├── main/kotlin/com/specktest/chat/
│   ├── data/
│   │   ├── local/
│   │   │   ├── ConversationDao.kt            # 更新：observeConversationsWithPreview() 子查询
│   │   │   └── entities/ConversationWithPreview.kt # 新增：@Embedded 会话 + last_preview
│   │   └── repository/ChatRepositoryImpl.kt  # 更新：observeConversations() 带出摘要
│   ├── domain/models/Conversation.kt         # 更新：lastMessagePreview（可空默认值）
│   └── ui/
│       ├── theme/
│       │   ├── BrandPalette.kt               # 新增：浅/深品牌色板（字面量白名单）
│       │   ├── MarkdownPalette.kt            # 更新：标题/链接蓝委托 BrandPalette
│       │   ├── ChatVisualTokens.kt           # 更新：新增颜色/形状/间距/行高 token
│       │   └── Theme.kt                      # 更新：按主题注入 token
│       ├── components/
│       │   ├── ChatIcons.kt                  # 新增：手绘矢量图标
│       │   └── BrandMark.kt                  # 新增：品牌标识/AI 头像
│       └── chat/
│           ├── ChatScreen.kt                 # 更新：组装新组件、欢迎页分支
│           ├── ChatTopBar.kt                 # 新增：顶栏
│           ├── MessageItems.kt               # 新增：UserMessageBubble / AssistantMessageCard
│           ├── ChatComposer.kt               # 新增：悬浮输入栏 + 圆形三态按钮
│           ├── ComposerAction.kt             # 新增：composerAction 纯函数
│           ├── ContextStatusBar.kt           # 更新：进度胶囊
│           ├── ContextCapsuleLogic.kt        # 新增：进度/接近上限纯函数
│           ├── WelcomePanel.kt               # 新增：欢迎页
│           ├── SuggestedPrompts.kt           # 新增：内置建议问题
│           ├── HistoryDrawer.kt              # 更新：圆角抽屉、分组、摘要、时间
│           ├── ChatUiState.kt                # 更新：HistoryConversationUiModel.preview
│           ├── ChatViewModel.kt              # 更新：映射 preview（仅历史列表映射）
│           ├── history/HistoryFormatter.kt   # 新增：分组/时间标签/摘要清理纯函数
│           └── markdown/
│               ├── MarkdownContent.kt        # 更新：列表圆点/徽章、代码卡标签、引用底、间距
│               └── MarkdownRenderModel.kt    # 更新：仅替换使用的颜色 token（文本结果不变）
└── test/kotlin/com/specktest/chat/
    ├── TestFixtures.kt                       # 更新：FakeConversationDao 新增查询
    ├── ui/theme/ThemeTokensTest.kt           # 更新：新 token 角色、对比度、白名单
    ├── repository/ChatRepositoryImplTest.kt  # 更新：摘要映射
    ├── ui/chat/
    │   ├── ChatHistoryViewModelTest.kt       # 更新：preview 映射
    │   ├── ComposerActionTest.kt             # 新增
    │   ├── ContextCapsuleLogicTest.kt        # 新增
    │   ├── SuggestedPromptsTest.kt           # 新增
    │   └── history/HistoryFormatterTest.kt   # 新增
    └── ui/chat/markdown/MarkdownRenderModelTest.kt # 更新：token 重命名后的颜色断言
```

**Structure Decision**: 延续单 `app` 模块与 `data / domain / ui` 分层。视觉改造集中在 `ui/theme`、`ui/components`、`ui/chat`，ViewModel 与仓库只做最小的只读摘要扩展；展示逻辑抽成纯函数以便 JVM 测试，Compose 文件保持无状态、由 `ChatUiState` 驱动。

## 实现要点

1. **Token 与色板**（FR-001~FR-003）：`BrandPalette` 提供浅/深全套颜色；`ChatVisualTokens` 扩展字段并保持旧字段名的稳定部分；`ThemeTokensTest` 逐对断言对比度、角色映射与白名单扫描。
2. **图标与品牌标识**：`ChatIcons.kt`（菜单、加号、上箭头、方块、关闭、星芒、斜箭头）与 `BrandMark.kt`（渐变圆角方块 + 星芒）。
3. **顶栏与消息**（FR-004~FR-009）：自定义 `ChatTopBar` 取代 `TopAppBar`；`MessageItems.kt` 实现用户渐变气泡与 AI 卡片行（头像 + `MarkdownContent`），状态行与重试沿用；流式光标仅 `STREAMING` 显示。
4. **输入栏与三态按钮**（FR-010~FR-012）：`ChatComposer` + `composerAction`；`input_error` 显示在容器下方；保持 `chat_input`/`send_button`/`stop_button` tag。
5. **上下文胶囊**（FR-013~FR-014）：`ContextStatusBar` 重写，进度/警示由 `ContextCapsuleLogic` 决定，文案与可用性沿用 005。
6. **Markdown 样式**（FR-015~FR-018）：仅在 `MarkdownContent.kt` 调整渲染层样式（蓝点、编号徽章、语言标签、代码卡、引用底、标题留白），渲染模型文本结果不变。
7. **欢迎页**（FR-019~FR-020）：`WelcomePanel` + `SuggestedPrompts`，点击走 `InputChanged` 并请求焦点，不发送；`ChatScreen` 在 `isLoaded && messages.isEmpty()` 时显示。
8. **历史抽屉与数据**（FR-021~FR-023）：DAO 子查询 + `ConversationWithPreview` + 领域字段；`HistoryFormatter` 分组/时间/摘要；`HistoryDrawer` 重做并保持既有交互与 tag；`ChatViewModel` 仅在历史列表映射处生成 `preview`。
9. **FR → 测试映射（测试优先，JVM）**

| 需求 | 测试工件 |
|---|---|
| FR-001~FR-003、FR-007（token） | `ThemeTokensTest`（角色映射、对比度、间距/行高、白名单、浅深差异） |
| FR-011 | `ComposerActionTest` |
| FR-013~FR-014 | `ContextCapsuleLogicTest` + 既有 `ChatViewModelTest`（005 状态映射） |
| FR-015~FR-018 | 既有 `MarkdownParserTest`/`MarkdownRenderModelTest` 回归（更新 token 断言） |
| FR-019~FR-020 | `SuggestedPromptsTest`、既有 `ChatViewModelTest`（`InputChanged` 不发送） |
| FR-021~FR-022 | `HistoryFormatterTest`、`ChatRepositoryImplTest`（摘要）、`ChatHistoryViewModelTest`（preview） |
| FR-004~FR-006、FR-008~FR-010、FR-012、FR-023、FR-025~FR-026 | 既有 `ChatViewModelTest`/`ChatHistoryViewModelTest` 行为回归 + `quickstart.md` 模拟器人工验收 |
| FR-024 | 全量 JVM 回归测试 |

## Complexity Tracking

> **Fill ONLY if Constitution Check has violations that must be justified**

无宪法违规项，无需记录。新增的纯展示函数、两个色板文件与只读摘要子查询均为满足 FR-001、FR-011、FR-021~FR-022 的最小设计；不引入新依赖或持久化结构。
