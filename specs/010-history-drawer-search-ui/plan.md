# Implementation Plan: 历史会话抽屉对齐与搜索完善

**Branch**: `010-history-drawer-search-ui` | **Date**: 2026-12-21 | **Spec**: [spec.md](./spec.md)

## Summary

针对历史会话抽屉“顶部未对齐/高度不对、缺少搜索、视觉未完整还原设计稿”的问题做三项调整：

1. **整屏对齐与 edge-to-edge 安全区**：`MainActivity` 启用 edge-to-edge；`ChatTopBar` 自行处理状态栏安全区；`ChatScreen` 根布局改为 `Box`，把 `HistoryDrawer` 从 `Scaffold` 内容区内移出为顶层覆盖层，使遮罩与面板覆盖整个窗口（含状态栏/顶栏/导航栏区域）；抽屉内部按 WindowInsets 躲避安全区与软键盘，实现“背景贴屏幕顶/底、内容在安全区内”。
2. **搜索会话**：新增纯逻辑 `HistorySearch`（规范化查询、标题/摘要忽略大小写匹配、筛选后复用 `HistoryFormatter.sections`）；在 `HistoryDrawer` 头部下方增加设计稿样式的胶囊搜索框（搜索图标、占位“搜索会话”、清除按钮）与无匹配空态；查询作为抽屉内部临时状态，关闭/重开自动清空。
3. **完整还原设计稿并兼容主题/字号/无障碍/性能**：按 mockup 调整头部、搜索框、分组标题、底部新建按钮的度量；全部沿用现有 `ChatVisualTokens`（无新增颜色字面量），补充对比度测试；保持既有 testTag、交互与全部回归。

不修改 ViewModel、`ChatUiState`/`ChatIntent`、Room schema、仓库接口或依赖；搜索仅为本地标题/摘要筛选。

## Technical Context

**Language/Version**: Kotlin 2.0.21（JVM 17）

**Primary Dependencies**: 沿用现有锁定版本，不新增依赖：Compose BOM 2024.12.01（foundation/material3 的 `WindowInsets`/`statusBarsPadding`/`navigationBarsPadding`/`imePadding`）、activity 1.9.3（`enableEdgeToEdge`）、lifecycle 2.8.7、kotlinx-coroutines 1.9.0 等。

**Storage**: 不涉及变更（Room schema v2、DataStore、会话/消息存储不变；搜索不持久化）。

**Testing**:
- 新增 `HistorySearchTest`（JVM：查询规范化、标题/摘要匹配、大小写、首尾空白、中间空格整体子串、无匹配、分组保留/跳过空分组、顺序与当前会话保持）。
- 更新 `ThemeTokensTest`：搜索前景/背景对比度断言、保持无硬编码颜色检查通过。
- 既有全量 JVM 测试回归（`HistoryFormatterTest`、`ChatViewModelTest`、`ChatHistoryViewModelTest` 等）；`compileDebugAndroidTestKotlin` 编译通过（不运行仪器化测试）。
- 测试优先：先写失败测试再实现；布局对齐、键盘、手势、主题/字号与 TalkBack 通过 `quickstart.md` 模拟器人工验收。

**Target Platform**: Android 手机应用；`minSdk 26`、`targetSdk 35`、`compileSdk 35`；Android 12+ 模拟器验收；浅色/深色主题、100%–200% 动态字号、软键盘、状态栏/导航栏/刘海安全区。

**Project Type**: Android 单模块移动应用（`app/`）；改动集中在 `MainActivity`、`ui/chat/ChatScreen.kt`、`ChatTopBar.kt`、`HistoryDrawer.kt`、`ui/chat/history/HistorySearch.kt`、`ui/components/ChatIcons.kt` 与测试。

**Performance Goals**:
- 20–100+ 会话下搜索筛选即时（输入到结果更新 < 100ms，纯内存 O(n×m)）；
- 分组列表继续使用 `LazyColumn` 与稳定 key，仅渲染可见项；
- 抽屉打开/关闭与主题切换无卡顿。

**Constraints**:
- 抽屉布局必须真正覆盖窗口顶/底（含状态栏/导航栏背景），内容位于安全区；软键盘弹出时列表可滚动、底部按钮可达；
- 搜索仅本地标题+`preview`（已清理摘要）匹配；空历史优先显示既有空态；查询不写入日志；
- `ChatUiState`/`ChatIntent`/`ChatViewModel`/仓库/数据库/依赖不变；`HistoryDrawer` 既有参数签名与 testTag 保持；
- 全部颜色来自 `ChatVisualTokens`/语义色；无新增颜色字面量；对比度 ≥4.5:1；可点击区域 ≥48dp；无固定高度导致 200% 字号截断；
- 既有功能与 007/008/009 行为（流式、逐字揭示、自动跟随、上下文胶囊、Markdown、历史切换/新建/生成中停止规则）不变。

**Scale/Scope**: 单用户本地应用；新增 1 个纯 Kotlin 文件、修改约 5 个主源码文件 + 1–2 个测试文件；无数据/协议变更。

**Key Dependency Versions**: 无新增或升级依赖。
**Compatibility**: 无 schema/接口不兼容变更；`HistoryDrawer` 对外参数保持（搜索为内部状态）；应用版本遵循 SemVer，无需主版本递增。

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| 原则/约束 | 结论 | 计划中的落实方式 |
|---|---|---|
| I. 规格驱动开发 | PASS | 映射 FR-001~FR-020、SC-001~SC-007；`spec.md`/`plan.md`/`tasks.md` 与代码同变更提交；010 显式取代 007 中抽屉无搜索/遮罩不覆盖顶栏的旧约束。 |
| II. 测试优先（不可协商） | PASS | 先写失败的 `HistorySearchTest` 与对比度断言，再实现；既有 JVM 测试全量回归；仪器化测试只编译不运行；布局/键盘/视觉由 `quickstart.md` 模拟器人工验收。 |
| III. 简洁性 | PASS | 不新增依赖；搜索复用 `HistoryFormatter` 分组/摘要规则；只新增一个纯逻辑对象 + 一个手绘搜索图标；不扩大 ViewModel/Intent/数据层。 |
| IV. 可观测性 | PASS | 沿用既有错误日志；不新增日志、不记录搜索关键词或会话标题/摘要；无静默吞错（搜索纯函数不抛异常）。 |
| V. 版本与兼容性 | PASS | 依赖、schema、仓库与 `ChatUiState`/`ChatIntent` 字段不变；既有 `HistoryDrawer` 参数与 testTag 保持；无主版本递增。 |
| VI. Kotlin 与 MVI 架构 | PASS | 全部 Kotlin；`ChatUiState` 仍为业务唯一状态源；搜索查询仅为抽屉打开期间的临时界面状态（不参与业务数据与排序），筛选规则抽成纯函数可测（Complexity Tracking 记录说明）；不引入第二业务状态流。 |
| VII. 流式响应与多轮对话 | PASS | 不触碰流式/发布/停止/重试/上下文压缩逻辑；抽屉打开期间对话继续按既有规则运行，切换/新建的停止规则不变。 |
| 附加约束：Android + Kotlin/MVI/流式 | PASS | 保持单模块 Android 应用与既有架构。 |
| 附加约束：密钥/隐私 | PASS | 不触碰配置/网络层；搜索纯本地；不写会话/搜索内容到日志。 |
| 附加约束：生成文件不手改 | PASS | 无生成文件或 schema 变更。 |
| 附加约束：偏离需记录 | PASS | 无 MUST 类规则偏离；Complexity Tracking 说明临时的查询界面状态。 |

**Phase 0 gate**: PASS（无 NEEDS CLARIFICATION；决策见 `research.md` R-1~R-7）。
**Post-Phase 1 re-check**: PASS（`data-model.md`、`contracts/history-drawer-contract.md`、`quickstart.md` 与上述原则一致）。

## Project Structure

### Documentation (this feature)

```text
specs/010-history-drawer-search-ui/
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/history-drawer-contract.md
├── checklists/requirements.md
└── tasks.md
```

### Source Code (repository root)

```text
app/src/
├── main/kotlin/com/specktest/chat/
│   ├── MainActivity.kt                              # 更新：enableEdgeToEdge()
│   ├── ui/components/ChatIcons.kt                   # 更新：新增手绘 Search 图标
│   └── ui/chat/
│       ├── ChatScreen.kt                            # 更新：根 Box + Scaffold 内保留原布局，HistoryDrawer 移至顶层覆盖层
│       ├── ChatTopBar.kt                            # 更新：背景延伸状态栏后 + 内容 statusBarsPadding
│       ├── HistoryDrawer.kt                         # 更新：整屏对齐/insets/IME、搜索框/清除/空结果、视觉度量、语义
│       └── history/HistorySearch.kt                 # 新增：查询规范化、匹配、筛选、分组
└── test/kotlin/com/specktest/chat/
    ├── ui/chat/history/HistorySearchTest.kt         # 新增
    └── ui/theme/ThemeTokensTest.kt                  # 更新：搜索前景/背景对比度断言
```

**Structure Decision**: 延续单模块 `ui/chat` 展示层改动；搜索逻辑放 `ui/chat/history` 与既有 `HistoryFormatter`/`HistorySection` 同包；不修改 `data/domain/di`。`HistoryDrawer` 保持对外参数签名，查询与筛选在抽屉内部完成，`ChatScreen` 仅调整覆盖层级与 insets。

## 实现要点

1. **Edge-to-edge 与覆盖层（FR-001~FR-005；契约 §1.1、§1.6）**
   - `MainActivity`: `enableEdgeToEdge()`。
   - `ChatTopBar`: 背景先铺满含状态栏的顶部区域，内容行使用 `statusBarsPadding()`，确保启用 edge-to-edge 后顶栏内容不被系统栏遮挡、视觉与既有保持一致。
   - `ChatScreen`: 最外层 `Box(fillMaxSize)` 包裹原有 `Scaffold`；`HistoryDrawer` 作为其后同级覆盖层（仅 `state.isHistoryOpen` 时组合），不再放在 `Scaffold` 内容 `padding` 内；核实 Scaffold 内容上下 insets 在 edge-to-edge 下仍正确（输入栏/胶囊避开导航栏）。
   - 打开抽屉时遮罩覆盖全屏并拦截点击，顶栏/消息/输入栏不可交互；关闭恢复。

2. **抽屉布局与视觉还原（FR-001~FR-005、FR-015~FR-017；契约 §1.2~§1.5）**
   - 面板 `Surface` 占满窗口高度、宽 `fillMaxWidth(HISTORY_PANEL_WIDTH_FRACTION)`，`tokens.drawerShape`；内部 `Column` 通过 `WindowInsets.safeDrawing`/`statusBarsPadding`/`navigationBarsPadding` + `imePadding` 处理安全区与键盘（注意 insets 消费避免导航栏与 IME 双重叠加）。
   - 结构固定：头部（标题 + 关闭；按 mockup 内边距与 32dp 视觉关闭按钮、≥48dp 触控）→ 搜索框 → `LazyColumn(weight(1f))` → 分隔线 + 底部新建按钮（视觉 42dp、触控 ≥48dp、底部导航安全区）。
   - 列表分组标题/会话项按 mockup 微调间距与字号；当前会话浅蓝底 + 蓝条、摘要、时间保持。
   - 颜色全部来自 `ChatVisualTokens`；搜索框背景 `brandContainer`，前景在 `ThemeTokensTest` 中验证对比度 ≥4.5:1（不够则选 `onBrandContainer` 等既有 token）。

3. **搜索实现（FR-006~FR-014、FR-018~FR-019；契约 §2、§3）**
   - 新增 `HistorySearch`：`normalizeQuery`、`matches`、`filter`、`sections`（复用 `HistoryFormatter.sections`），严格按契约 §2。
   - `HistoryDrawer` 内部 `remember { mutableStateOf("") }` 保存查询（关闭离开组合自动清空）；`remember(conversations, query, now, zone)` 计算 `sections`。
   - 搜索框：`BasicTextField` 单行、占位“搜索会话”、左侧 `ChatIcons.Search`（手绘圆+柄，风格同现有图标）、`history_search_input`；容器背景 `brandContainer`、圆角 19dp、`heightIn(min = 38.dp)`、外层触控 ≥48dp；查询非空显示 `history_search_clear`（`ChatIcons.Close`，contentDescription “清除搜索”），点击清空。
   - 空态：历史为空保持 `history_empty_state`；否则查询非空且筛选为空显示 `history_search_empty`（“未找到相关会话” + `history_search_clear_empty` 清空入口），不显示分组标题；底部新建按钮始终保留。
   - 键盘：抽屉内容应用 IME insets，列表可滚动，底部按钮可达；搜索框保持可见。
   - 语义：搜索框/清除/关闭/空结果清空/会话项/新建按钮补充或保持明确语义；触控 ≥48dp；200% 字号可增长/滚动。

4. **测试优先与验证（FR-019、FR-020、SC-001~SC-007）**
   - 先写 `HistorySearchTest`（覆盖契约 §2 全部规则）与 `ThemeTokensTest` 搜索前景对比度断言并确认失败；实现后全绿。
   - 全量 `./gradlew :app:testDebugUnitTest`、`assembleDebug`、`compileDebugAndroidTestKotlin`；既有 `HistoryFormatterTest`、`ChatViewModelTest`、`ChatHistoryViewModelTest`、`ThemeTokensTest` 回归。
   - 按 `quickstart.md` 在模拟器人工验收：整屏对齐、遮罩覆盖顶栏、搜索/清除/空结果/重置、键盘、主题/字号、TalkBack、20+ 会话性能与既有功能回归。

## Complexity Tracking

| Violation/说明 | Why Needed | Simpler Alternative Rejected Because |
|---|---|---|
| 搜索查询保存在 `HistoryDrawer` 内部 `remember` 状态，而非 `ChatUiState`/ViewModel | 查询是抽屉打开期间的临时界面状态，关闭即清空，不参与业务数据、排序或持久化；放入 ViewModel 会扩大 MVI 状态/Intent 面并影响所有既有 ViewModel 测试 | 在 ViewModel 中新增查询状态/Intent：所有 Controller/测试均需跟随变化，收益仅为跨配置保留（不在规格要求内），且关闭清空逻辑反而分散 |
| `enableEdgeToEdge()` 与 insets 调整触及 `MainActivity`/`ChatTopBar` 全局窗口行为 | 设计稿要求抽屉背景贴屏幕顶/底并覆盖状态栏/顶栏，非 edge-to-edge 无法实现“背景延伸到状态栏后”；同时必须保证既有页头/输入栏不被系统栏遮挡 | 不启用 edge-to-edge、仅将抽屉移出 Scaffold 内容区：抽屉顶部只能到状态栏下方，仍与设计稿不一致；或使用 Dialog 改变交互层级 |

无宪法 MUST 规则违反；新增 `HistorySearch` 与少量布局/insets 改动为满足 FR-001~FR-017 的最小设计。
