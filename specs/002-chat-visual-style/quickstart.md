# Quickstart: 聊天页面视觉样式升级 — 运行与验收指南

**Feature**: `specs/002-chat-visual-style/spec.md` | **Date**: 2026-12-19

本指南用于本地构建、自动化验证与人工截图对比。实现细节见 `plan.md`、`data-model.md` 与
`contracts/visual-contract.md`；本文件不包含实现代码或完整测试代码。

## 1. 前置条件

- 已完成 `specs/001-multi-turn-chat/` 功能的实现与本地环境配置（JDK 17、Android SDK、
  模拟器/设备 API 26+）。
- 现有 `local.properties` 与模型配置无需修改；模型调用行为不在本特性改动范围内。
- 截图验证仅使用合成测试文本，禁止在截图中出现真实 API Key、账号或隐私对话内容。

## 2. 自动化验证命令

在仓库根目录执行：

```bash
# JVM 单元测试（含既有 48 个 + 新增 token/对比度/视觉状态映射测试）
./gradlew :app:testDebugUnitTest

# Android 仪器化测试（含既有 10 个 + 新增视觉样式/无障碍/会话列表测试；需模拟器或真机）
./gradlew :app:connectedDebugAndroidTest

# 构建 Debug APK
./gradlew :app:assembleDebug

# 安装到已连接设备/模拟器
./gradlew :app:installDebug
```

通过标准：
- 全部 JVM 单元测试与仪器化测试通过，既有 48 个单元测试与 10 个仪器化测试零失败；
- `app/build/outputs/apk/debug/app-debug.apk` 构建成功；
- `ui/` 源文件中无硬编码颜色字面量；对比度测试满足 `data-model.md` §1 与
  `contracts/visual-contract.md` §6 的阈值。

## 3. 模拟器/设备人工验收

### 3.1 准备

1. 启动模拟器并安装最新 Debug APK（`./gradlew :app:installDebug`）；
2. 打开应用，进入会话列表页并创建会话进入对话页。

### 3.2 浅色/深色主题对比与截图

1. 设置系统浅色模式：

```bash
adb shell cmd uimode night no
```

2. 设置系统深色模式：

```bash
adb shell cmd uimode night yes
```

3. 分别对以下状态截图（同一状态在浅色与深色下各一张，成对比较）：

```bash
# 示例：捕获当前屏幕
adb exec-out screencap -p > /tmp/chat-state-light-or-dark.png
```

需覆盖的状态（`contracts/visual-contract.md` §4）：
- 空态：新建会话后无消息的对话页；会话列表为空状态；
- 加载态：数据加载期间（可放慢/观察首次进入时）；
- 发送中：发送消息后、首个 AI 文本到达前；
- 流式中：AI 回复逐段追加期间（含底部“停止”按钮与“生成中…”标识）；
- 失败态：断网/无效配置下发送消息后的失败提示与“重试”；
- 已停止/已中断态：生成中点击“停止”，以及重启后遗留生成显示“生成已中断”；
- 长消息：输入/展示数千字符或无空格长串文本；
- 多轮对话：不少于 10 轮用户与 AI 消息的会话。

4. 对比检查清单（SC-001、SC-002、SC-003、SC-007、SC-008、SC-009）：
   - 用户气泡靠右、主色背景、16dp 圆角；AI 气泡靠左、表面色背景、16dp 圆角；
   - 相邻气泡垂直间距 8dp，多轮对话保持一致；
   - 输入栏为圆角输入框且支持多行；发送/停止按钮样式统一；
   - 页面背景、顶部栏、空态、加载态、流式中、失败态在浅/深色下同一套 token 风格；
   - 长消息/无空格长串在气泡内换行，无横向溢出或截断；
   - 浅色与深色下文本与关键控件对比度满足 WCAG AA（实现由 `ThemeTokensTest` 自动断言）。

### 3.3 系统动态字号与键盘

1. 将系统字体缩放调至最大（至少 200%）：

```bash
adb shell settings put system font_scale 2.0
# 如应用未自动更新，可杀掉后重新打开：
adb shell am force-stop com.specktest.chat
adb shell am start -n com.specktest.chat/.MainActivity
```

2. 在 100%、150%、200% 三档下依次检查空态、多轮对话、长消息、流式中与失败态：
   - 文本随系统字号缩放；
   - 无文字重叠、关键文本截断或控件遮挡；
   - 键盘弹出并输入多行内容时，输入框与发送/停止按钮可见且可操作；
   - 顶部栏标题过长时单行省略，不挤压返回按钮。
3. 验证后恢复正常字号：

```bash
adb shell settings put system font_scale 1.0
```

### 3.4 TalkBack 验收

1. 在系统“设置 → 无障碍”中开启 TalkBack（或在测试设备/模拟器上启用读屏服务）；
2. 遍历对话页与会话列表页：
   - 发送、停止、重试、返回、新建会话、输入框等控件可聚焦，朗读明确名称与角色；
   - 消息按视觉顺序朗读，区分用户/AI，AI 消息状态可读出；失败提示与重试可聚焦操作；
   - 控件触控目标不小于 48dp，无仅靠颜色传达的状态；
   - 流式更新期间焦点不频繁丢失。
3. 验收后关闭 TalkBack 并恢复系统设置。

### 3.5 行为回归人工检查（FR-019、SC-006）

- 发送消息、输入框清空、流式逐段追加、停止保留已生成内容、失败重试替换同一消息、
  重启后会话与消息恢复等现有行为与视觉升级前一致；
- 会话列表排序、切换、新建会话、返回导航行为不变；
- 输入校验（空消息不可发送）、生成中禁止重复发送等既有行为不变。

## 4. 相关文档

- 规格与验收标准：[spec.md](./spec.md)
- 技术计划与宪法检查：[plan.md](./plan.md)
- 技术决策与备选方案：[research.md](./research.md)
- Token 与视觉状态模型：[data-model.md](./data-model.md)
- 视觉呈现契约：[contracts/visual-contract.md](./contracts/visual-contract.md)
- 现有行为契约（不变）：`../001-multi-turn-chat/contracts/ui-contract.md`
