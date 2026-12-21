# Implementation Plan: 流式回复逐字显示

**Branch**: `009-streaming-typewriter-reveal` | **Date**: 2026-12-21 | **Spec**: [spec.md](./spec.md)

## Summary

针对流式回答整句/整段跳出造成的闪烁，在网络接收与界面展示之间增加一层帧驱动的逐字揭示：

1. **纯逻辑揭示控制器** `TypewriterReveal`：基础速率 15 字素簇/秒，积压超过 12 字死区后按 `base + (backlog - 12) × 1.5` 温和加速（上限 30），小数累加器保证 60fps 下平滑；完成收尾按约 600ms 播完剩余字符。
2. **字素文本** `GraphemeText`：基于平台字符迭代器计算字素簇边界，按字素簇截取前缀，避免拆坏 emoji/组合字符。
3. **界面展示层** `StreamingAssistantContent`（`MessageItems`）：以 `remember(message.id)` 持有展示进度，仅在 `STREAMING`（及 `COMPLETED` 收尾）期间用 `withFrameNanos` 推进，将可见前缀交给既有 `MarkdownContent(streaming = true)` 增量缓存；完成/停止/失败/后台返回/动画关闭/重试按契约切换，空闲退出帧循环。
4. **零变更既有后端**：`ChatViewModel`、`ChatUiState`、`MessageUiModel`、008 发布窗口、增量缓存、自动跟随与持久化保持不变；仅调整助手消息内容渲染与测试/文档。

## Technical Context

**Language/Version**: Kotlin 2.0.21（JVM 17）

**Primary Dependencies**: 沿用现有锁定版本，不新增依赖；使用平台 `java.text.BreakIterator`、Compose `withFrameNanos` 与既有 `MarkdownContent`/`MarkdownStreamCache`、`Settings.Global` 动画检测。

**Storage**: 无变更（Room schema v2、DataStore、消息存储不变）。

**Testing**:
- 新增 JVM 单元测试：`TypewriterRevealTest`、`GraphemeTextTest`；既有全部 JVM 测试作为回归；
- 测试优先：先写失败测试再实现；不新增/运行仪器化测试；逐字观感、后台、动画关闭、停止/切换在模拟器按 `quickstart.md` 人工验收。

**Target Platform**: Android 手机应用；`minSdk 26`、`targetSdk 35`、`compileSdk 35`；浅色/深色主题、100%–200% 动态字号、系统动画关闭设置。

**Project Type**: Android 单模块移动应用（`app/`）；改动集中在 `ui/chat` 与 `ui/chat/markdown` 复用。

**Performance Goals**:
- 60fps 下每帧仅推进 1–2 个新字符（积压时加速），每帧重组只涉及当前消息尾部块；
- 首字符 ≤100ms 可见；100 字积压 5s 内追平；完成收尾 ≤600ms；
- 生成完成/停止后无逐字帧回调，空闲无持续刷新；
- 1 万字回复与 200 条消息会话保持 008 已建立的渲染性能。

**Constraints**:
- 展示进度仅存在于界面层临时状态；`ChatUiState`/`MessageUiModel` 内容与状态语义、`ChatIntent`、Room schema、日志字段、Markdown 排版、testTag 全部不变；
- MVI 单一数据源：完整已接收内容仍由 ViewModel 状态持有，展示进度是视图派生的瞬时状态（不构成业务第二状态源，见 Complexity Tracking 说明）；
- 不新增依赖；不写对话内容到日志；系统动画关闭时不做揭示动画。

**Scale/Scope**: 单用户本地应用；新增 2 个纯 Kotlin 文件、修改 1 个 Compose 文件（`MessageItems.kt`）+ README；新增 2 个测试文件；无数据/协议变更。

**Key Dependency Versions**: 无新增或升级依赖。
**Compatibility**: 无 schema/接口不兼容变更；应用版本遵循 SemVer，无需主版本递增。

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| 原则/约束 | 结论 | 计划中的落实方式 |
|---|---|---|
| I. 规格驱动开发 | PASS | 映射 FR-001~015、SC-001~007；`spec.md`/`plan.md`/`tasks.md` 与代码同变更提交。 |
| II. 测试优先（不可协商） | PASS | 先写 `TypewriterRevealTest`、`GraphemeTextTest` 失败测试再实现；既有 JVM 测试回归；界面行为人工验收（项目约定不新增仪器化测试）。 |
| III. 简洁性 | PASS | 不新增依赖；展示层用一个控制器 + 字素边界工具 + 一个 Composable 包装实现；不改 ViewModel/数据层/协议。 |
| IV. 可观测性 | PASS | 沿用既有日志与降级（`markdown_render_failed`）；不新增含对话内容的日志；动画异常降级为直接显示完整内容。 |
| V. 版本与兼容性 | PASS | 依赖不变、schema 不变、状态/接口字段不变；无兼容性破坏。 |
| VI. Kotlin 与 MVI 架构 | PASS | 全部 Kotlin；`ChatUiState` 仍为业务唯一状态源，展示进度为界面临时动画状态（仅派生展示文本，不回写状态、不引入第二业务流），见 Complexity Tracking 说明；帧循环绑定组合作用域并在不需要时退出（结构化并发）。 |
| VII. 流式响应与多轮对话 | PASS | 流式状态与停止/重试/会话隔离语义不变；展示文本始终为已接收内容前缀，最终与完整内容一致；停止后释放动画并保留内容；后台恢复/切换隔离符合要求。 |
| 附加约束：Android + Kotlin/MVI/流式 | PASS | 保持 Android 单模块、Kotlin、MVI、流式。 |
| 附加约束：密钥/隐私 | PASS | 不触碰配置/网络层；不写对话原文日志。 |
| 附加约束：生成文件不手改 | PASS | 无生成文件或 schema 变更。 |
| 附加约束：偏离需记录 | PASS | 无 MUST 类规则偏离；Complexity Tracking 记录界面临时动画状态的合理性说明。 |

**Phase 0 gate**: PASS（无 NEEDS CLARIFICATION；决策见 `research.md` R-1~R-7）。
**Post-Phase 1 re-check**: PASS（`data-model.md`、`contracts/typewriter-reveal-contract.md`、`quickstart.md` 与上述原则一致）。

## Project Structure

### Documentation (this feature)

```text
specs/009-streaming-typewriter-reveal/
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/typewriter-reveal-contract.md
├── checklists/requirements.md
└── tasks.md
```

### Source Code (repository root)

```text
app/src/
├── main/kotlin/com/specktest/chat/ui/chat/
│   ├── TypewriterReveal.kt          # 新增：速率模型、积压加速、收尾、小数累加
│   ├── GraphemeText.kt              # 新增：字素簇边界与前缀截取
│   └── MessageItems.kt              # 更新：StreamingAssistantContent 帧驱动揭示、状态切换、动画开关
└── test/kotlin/com/specktest/chat/ui/chat/
    ├── TypewriterRevealTest.kt      # 新增：速率/加速/上限/收尾/边界/重置
    └── GraphemeTextTest.kt          # 新增：中英文/emoji/组合字符/边界截取
README.md                            # 更新：功能列表“流式回复”描述逐字显示
```

**Structure Decision**: 延续单模块分层；改动仅限 `ui/chat` 展示层与测试。完整文本由 `ChatUiState` 提供，逐字进度只在 `MessageItems` 的助手消息内容 Composable 内以消息 ID 作用域持有，复用一个可测的纯逻辑控制器，不修改 ViewModel、仓库、数据层与已有增量渲染/滚动逻辑。

## 实现要点

1. **TypewriterReveal（FR-001~003、006、015）**：按契约 §1.1 实现纯逻辑；默认参数集中定义；收尾模式约 600ms 播完；`reset()`。测试覆盖基础速率小数累加、积压加速、上限、收尾时长、非法 dt/target、重置确定性。
2. **GraphemeText（FR-004）**：`BreakIterator` 字符边界；偏移/截取钳制；测试中英文/emoji/组合字符/空串/代理对安全。
3. **StreamingAssistantContent（FR-001、006~014）**：
   - `remember(message.id)` 保存 `revealedUnits` 与 `TypewriterReveal`；初始值根据视觉状态与系统动画开关确定；历史 `COMPLETED` 直接完整显示。
   - `LaunchedEffect(message.id, visualState == STREAMING, animationsEnabled)` + `withFrameNanos`：`STREAMING` 时逐帧 `advance`，首帧显示至少 1 单位，帧间隔 >0.5s（后台恢复）直接追平；`COMPLETED` 收尾后退出；`STOPPED`/`FAILED`/`INTERRUPTED` 立即完整并退出；动画关闭始终完整展示不启动循环。
   - 展示前缀 `substringForUnits` 交给 `MarkdownContent(streaming = 是否仍需流式缓存)`；收尾完成与历史路径静态构建。
   - 既有光标、状态行、重试、tag 保持不变；不改 `MarkdownContent` 接口（已有 `streaming` 参数）。
4. **回归与文档（FR-013、014、SC-007）**：全量 JVM 测试 + `assembleDebug`；README 功能描述更新；按 `quickstart.md` 在模拟器人工验收。

## Complexity Tracking

| Violation/说明 | Why Needed | Simpler Alternative Rejected Because |
|---|---|---|
| 界面层持有临时展示进度 `revealedUnits`（非 ChatUiState 字段） | 逐字动画需要 60Hz 更新；若写入 MVI 状态会触发全屏状态流发布、测试复杂且违背 008 性能目标；展示进度只派生当前消息展示文本，完整内容仍是唯一业务数据源，不构成第二业务状态流 | 将进度放入 ViewModel：60Hz StateFlow 导致全屏重组与性能回退，且丢失显示进度不影响任何业务语义 |

无宪法 MUST 规则违反；所有新增文件为满足 FR-001~006、015 的最小设计。
