# Quickstart: 流式回复逐字显示

**Feature**: `specs/009-streaming-typewriter-reveal/spec.md` | **Date**: 2026-12-21

验证逐字显示、完成/停止/后台一致性、动画关闭、性能与既有功能回归。设计见 [plan.md](./plan.md)、[data-model.md](./data-model.md)、[contracts/typewriter-reveal-contract.md](./contracts/typewriter-reveal-contract.md)。

## 1. 前置条件

1. JDK 17，`JAVA_HOME` 指向 JDK 根目录；已配置 `local.properties`（密钥不入库）。
2. 已连接模拟器/真机（`adb devices`）。
3. 自动化仅运行 JVM 单元测试；逐字观感与手势在模拟器人工验收（项目约定不新增/运行仪器化测试）。

## 2. 自动化验证

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
./gradlew :app:installDebug
```

通过标准：
- 全部 JVM 单元测试 0 失败、无新增警告；
- 新增 `TypewriterRevealTest`（基础速率与小数累加、积压加速、速率上限、收尾 ≤600ms+一帧、非法输入、重置）与 `GraphemeTextTest`（中文/英文/emoji/组合字符/空串/截取钳制）通过；
- 008 既有测试（`MarkdownStreamCacheTest`、`StreamingPublishTest`、`AutoFollowPolicyTest`、`ChatViewModelTest`、`ChatHistoryViewModelTest`、`AppLoggerTest` 等）全部保持通过。

## 3. 模拟器人工验证场景

### 3.1 逐字显示与积压追赶（US1 / FR-001~005 / SC-001、SC-002、SC-006）
1. 新建会话，发送要求输出较长 Markdown 回复的提示（如“请用 Markdown 写一篇约 1000 字的南京两日游攻略，包含标题、列表、加粗和代码块”）。
2. 观察：文字连续逐字出现，不是整句/整段跳出；首字立即出现；模型一次返回大段时自动加速追赶且不长时间滞后。
3. 回复包含 emoji（如 😀、👨‍👩‍👧）或字母组合音标时无乱码/半字符。
4. Markdown 标题、列表、加粗、行内代码、代码块最终排版与打开同内容历史消息一致；生成中半截标记不崩溃、不明显整段闪跳。

### 3.2 完成 / 停止 / 失败 / 重试 / 切换（US2 / FR-006~009 / SC-003）
1. 正常生成完成：末尾剩余文字快速（≤600ms 体感）播完，随后排版与历史一致。
2. 逐字显示中点击停止：已接收内容立即完整显示并标注“已停止”，不再继续逐字刷新。
3. 触发失败（如临时断网）或中断消息：已接收内容立即完整显示并出现重试入口；点击重试后新回复从首字重新逐字显示。
4. 生成中切换其他会话、新建会话：旧会话停止并保留完整已接收内容，新会话不受旧动画影响。

### 3.3 后台返回（FR-008 / SC-004）
1. 生成中按 Home 切后台，等待数秒后返回：立即显示最新完整已接收内容（或快速完成），不从头/从旧位置缓慢重播积压文字。

### 3.4 动画关闭与资源空闲（US3 / FR-010、011 / SC-005）
1. 系统“动画时长缩放”设为关闭：流式生成时内容直接显示（无逐字揭示），停止/重试/上下文等行为正常。
2. 正常动画下生成完成或停止后静置：界面不刷新（可用 Android Studio Profiler 确认无持续帧/CPU 活动）。
3. 生成 1 万字左右长回复，逐字过程中滚动、点击停止、切换会话保持可响应；完成后帧活动停止。
4. 生成中切换浅色/深色主题与系统字体 150%/200%：显示进度与内容不丢失，排版正确。

### 3.5 自动跟随与既有功能回归（FR-013、014、SC-007）
1. 逐字显示期间保持在底部时列表跟随平滑；向上滑动阅读时不被拉回，回到底部后恢复跟随。
2. 上下文胶囊、历史抽屉、发送/停止/重试、失败/中断状态、欢迎页与 `testTag` 行为与优化前一致。
3. `adb logcat -s SpeckTest`：仍仅出现既有脱敏日志与一次 `stream_render_summary`，不包含对话原文。
