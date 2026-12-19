# Quickstart: 项目名称调整为 ReChat — 验证指南

**Feature**: `specs/004-rechat-project-rename/spec.md` | **Date**: 2026-12-19

本指南用于构建、覆盖安装与验收名称调整。规则见 `plan.md`、`data-model.md` 与
`contracts/branding-contract.md`；本文件不包含实现代码。

## 1. 前置条件

- 现有工程可构建（JDK 17、Android SDK、模拟器/设备 API 26+）。
- 如需验证覆盖安装数据保留，先确保设备上已安装旧版应用并创建至少一个会话/消息（以及已配置
  模型接口）；不要卸载旧版本。

## 2. 名称来源检查（静态）

在仓库根目录执行并核对：

```bash
grep -n 'app_name' app/src/main/res/values/strings.xml
# 期望：<string name="app_name">ReChat</string>

grep -n 'android:label' app/src/main/AndroidManifest.xml
# 期望：android:label="@string/app_name"

grep -n 'rootProject.name' settings.gradle.kts
# 期望：rootProject.name = "ReChat"

head -1 .specify/memory/constitution.md
# 期望：# ReChat 项目宪法

grep -n 'Version\|Ratified\|Last Amended' .specify/memory/constitution.md | tail -2
# 期望：Version 1.1.1，Ratified 2026-12-19，Last Amended 2026-12-19

grep -nE 'applicationId|namespace' app/build.gradle.kts
# 期望：仍为 com.specktest.chat（不因改名变化）

grep -n 'specktest.db\|app_preferences\|last_active_conversation_id' \
  app/src/main/kotlin/com/specktest/chat/di/AppContainer.kt \
  app/src/main/kotlin/com/specktest/chat/data/prefs/AppPreferencesDataStore.kt
# 期望：数据库/偏好标识保持不变
```

用户可见名称资源中不应残留 `SpeckTest`；历史规格（`specs/001~003`）和内部技术标识中的
`specktest`/`SpeckTestTheme` 属于保留内容，不在清理范围。

## 3. 构建与安装命令（不运行自动化用例）

按用户 2026-12-19 指示：代码实现完成后**不运行自动化测试用例**（`testDebugUnitTest` /
`connectedDebugAndroidTest` 均不执行，耗时过长），直接构建安装到模拟器验收；既有测试文件
保持不变，后续有需要时再单独运行。

```bash
# 构建 Debug APK
./gradlew :app:assembleDebug

# 安装到已连接的模拟器/设备（对已安装旧版本使用覆盖安装，勿卸载旧版本）
./gradlew :app:installDebug
# 或：
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

通过标准：
- Debug APK 构建成功；
- 覆盖安装成功（无需卸载），应用可正常启动；
- 静态检查通过 + 模拟器人工验收项全部通过（见下文）。

## 4. 模拟器/设备验收

### 4.1 覆盖安装与数据保留（SC-003、SC-006）

1. 先在旧版本应用创建/保留一个会话并发送消息（或使用已有本地会话），确认历史面板可看到该会话；
2. 使用相同包身份覆盖安装新版本，不卸载旧应用：

```bash
./gradlew :app:installDebug
# 或：
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

3. 验证：
   - 安装成功（无需卸载/清空数据）；
   - 包名仍为 `com.specktest.chat`（例如 `adb shell pm list packages | grep com.specktest.chat`）；
   - 打开应用后既有会话、消息、历史列表、活跃会话与模型配置全部保留；
   - 对话/流式/停止/重试/历史面板/新建与切换会话/主题与动态字号行为与改名前一致。

### 4.2 系统显示名称（SC-001、SC-005）

1. 返回系统桌面查看启动器应用标签：期望显示 **ReChat**；
2. 打开系统“设置 → 应用 → ReChat（应用信息）”：期望应用名称为 **ReChat**；
3. 打开最近任务/应用切换界面：期望应用标签显示 **ReChat**；
4. 确认上述位置均不出现 **SpeckTest**；
5. 若启动器缓存旧标签：重新打开启动器、强制停止启动器应用或重启设备后确认显示 **ReChat**。

### 4.3 项目名称与文档（SC-002）

1. 检查 IDE/Gradle 根项目显示名称为 **ReChat**；
2. 查看 `.specify/memory/constitution.md` 标题为 **# ReChat 项目宪法**；
3. 执行 `./gradlew :app:assembleDebug` 确认构建成功。

### 4.4 行为回归（SC-004，人工验收替代自动化）

- 发送消息、流式追加、停止生成、失败重试、历史面板开合/切换、新建会话、重启恢复、
  浅色/深色主题与 100%–200% 系统字体下行为不变；
- 本次不改动图标、配色、布局或依赖版本；不新增 TalkBack/无障碍测试；
- 既有自动化测试文件未修改、未运行（按用户指示节省耗时），后续可按需再执行。

## 5. 相关文档

- 规格与验收标准：[spec.md](./spec.md)
- 实现计划与宪法检查：[plan.md](./plan.md)
- 技术决策：[research.md](./research.md)
- 应用/项目身份模型：[data-model.md](./data-model.md)
- 名称与身份不变量契约：[contracts/branding-contract.md](./contracts/branding-contract.md)
