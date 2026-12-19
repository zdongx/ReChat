# Research: 项目名称调整为 ReChat

**Feature**: `specs/004-rechat-project-rename/spec.md` | **Date**: 2026-12-19

本文件记录 Phase 0 技术决策与备选方案。`plan.md` 的 Technical Context 无未决项
（无 NEEDS CLARIFICATION）。

## D1. 改名范围边界：仅外部名称，不改内部技术身份

**Decision**:
- 本次只调整**对外名称**：
  - 用户可见应用名称（`app_name` 资源值 → `ReChat`）；
  - 项目/构建元数据名称（`settings.gradle.kts` 的 `rootProject.name` → `ReChat`）；
  - 当前项目宪法标题（`# ReChat 项目宪法`）。
- **保持不变**的内部技术标识：
  - `applicationId` 与 `namespace`：`com.specktest.chat`；
  - 源码包名与内部类/主题标识：`com.specktest.chat.*`、`SpeckTestApplication`、
    `SpeckTestTheme`、`Theme.SpeckTest`、测试类包路径等；
  - Room 数据库文件名 `specktest.db`、DataStore 名称 `app_preferences` 与 key
    `last_active_conversation_id`；
  - 应用图标、主题、布局、依赖版本、应用版本号；
  - 历史功能规格 `specs/001~003` 中的历史记录与内部类名引用。

**Rationale**: 规格 FR-006/FR-007 与 SC-006 要求保持应用身份并支持覆盖安装保留本地数据；
Android 的应用身份由 `applicationId` 决定，数据库/偏好文件名也参与本地数据定位。仅改包名会
产生新应用身份并导致本地数据不可见/需迁移，同时带来大量无关的代码与测试改动，不符合宪法 III
（简洁性）。

**Alternatives considered**:
- 连同包名、`applicationId`、类名全部改为 `com.rechat.*`：会改变应用身份，旧版本本地会话/配置
  无法直接保留，需卸载重装或数据迁移，且改动面覆盖全部源码与测试，超出用户请求，排除。
- 仅改字符串资源不改根项目名/宪法标题：不满足“项目名称”一致性（FR-004/FR-005），排除。

## D2. 用户可见应用名称的单一来源与展示

**Decision**:
- Android 应用对外名称的唯一用户可见来源继续是字符串资源 `@string/app_name`
  （`app/src/main/res/values/strings.xml`），将其值从 `SpeckTest` 改为 `ReChat`；
  `AndroidManifest.xml` 已有 `android:label="@string/app_name"`，不修改 Manifest。
- 启动器应用标签、系统“应用信息”、最近任务/应用切换等系统位置均读取应用 label，因此统一变为
  `ReChat`；无需在应用内新增名称文案或界面。
- 当前仓库仅有一个默认 `values/strings.xml`，无其他语言覆盖；不新增多语言名称差异，保证所有
  系统语言下统一为精确 `ReChat`。
- 不修改 `Theme.SpeckTest` 等资源标识（内部 id 非用户可见）。

**Rationale**: 最少改动且符合 Android 应用标签机制；保证大小写统一、系统展示位置一致，避免
在多个地方硬编码名称。

**Alternatives considered**:
- 在 `AndroidManifest.xml` 直接写 `android:label="ReChat"`：绕过资源体系，不利于本地化与后续
  维护，排除。
- 应用内新增品牌/关于页面展示名称：规格不要求新增界面，违反范围与简洁性，排除。

## D3. 项目元数据与文档名称更新

**Decision**:
- `settings.gradle.kts`：`rootProject.name = "ReChat"`（原 `"SpeckTest"`）。
- `.specify/memory/constitution.md`：标题 `# SpeckTest 项目宪法` 改为 `# ReChat 项目宪法`；
  按宪法治理版本策略，标题/名称措辞属于非语义 PATCH 修订，版本从 `1.1.0` 递增为 `1.1.1`，
  `Last Amended` 记录 2026-12-19；不修改任何原则、章节与治理规则。
- 历史功能规格（`specs/001~003`）及其中的内部类名（`SpeckTestTheme` 等）作为历史工件保留；
  `specs/004` 的文档使用新项目名 `ReChat`。
- 不修改 `app/build.gradle.kts` 的 `applicationId`/`namespace` 与版本号；不修改磁盘目录名。

**Rationale**: 满足 FR-004/FR-005 且符合宪法 V 的版本与文档治理要求；仅更新当前项目身份文档，
不对历史规格做无意义回溯改写（其中内部类名本身也是保留的技术标识）。

**Alternatives considered**:
- 全局替换所有文件中的 `SpeckTest`（含包名/类名/历史规格）：破坏技术身份/data 兼容性且改动
  巨大，排除。
- 仅改 Gradle 根项目名而不改宪法标题：FR-005 不满足，排除。
- 宪法标题修改不递增版本：违反宪法治理规则（每次修订递增版本），排除。

## D4. 应用身份与本地数据兼容性

**Decision**:
- 保持 `applicationId = "com.specktest.chat"`、`namespace = "com.specktest.chat"`、数据库名
  `specktest.db`、DataStore 名 `app_preferences` 与 key 不变。
- 旧版本安装在新 APK 上通过 `adb install -r`/系统覆盖安装应成功，保留已有 Room 会话/消息/
  历史数据、活跃会话与模型配置（`local.properties` 构建配置不变）。
- 不执行任何数据迁移或清理逻辑；应用启动逻辑/数据访问代码保持不变。
- 应用版本名/版本号不变（本次非版本发布，仅品牌更名）。

**Rationale**: 直接满足 FR-006/FR-007/SC-003/SC-006，避免数据丢失风险且无需修改持久化层。
应用身份不变是覆盖安装保留数据的必要条件。

**Alternatives considered**:
- 新包名 + 数据导出导入迁移：工作量大、超出简单改名需求且有丢失数据风险，排除。
- 卸载重装：会清空本地数据，明确违反规格，排除。

## D5. 验证策略（按用户最新指示：不跑自动化用例，直接装模拟器验收）

**Decision**:
- 按用户 2026-12-19 指示：“代码实现完成后不用跑自动化用例，太耗时了，直接装到模拟器就行”：
  - **不运行** `:app:testDebugUnitTest` 与 `:app:connectedDebugAndroidTest`；
  - **不新增、不修改**任何测试文件（既有测试原样保留，后续按需可再运行）；
  - 不执行测试优先的红-绿循环；该偏离按 `plan.md` Complexity Tracking 记录为经用户明确指示的
    宪法 II 例外。
- 验证改为轻量静态与人工路径（`quickstart.md`）：
  1. 静态名称检查：`app/src/main/res/values/strings.xml` 的 `app_name` 值为 `ReChat`；
     `AndroidManifest.xml` 仍引用 `@string/app_name`；`settings.gradle.kts` 的
     `rootProject.name` 为 `ReChat`；`.specify/memory/constitution.md` 标题为
     `# ReChat 项目宪法` 且版本 PATCH 为 `1.1.1`；`app/build.gradle.kts` 的
     `applicationId`/`namespace` 仍为 `com.specktest.chat`；数据库/DataStore 名称未变；
     用户可见名称资源无 `SpeckTest` 残留。
  2. 构建：`./gradlew :app:assembleDebug` 成功生成 Debug APK。
  3. 安装：`./gradlew :app:installDebug` 或 `adb install -r` 覆盖安装到现有模拟器/设备
     （不卸载旧版），检查安装成功；
  4. 人工验收：启动器、应用信息、最近任务标签显示 `ReChat`；旧本地会话/消息/历史/活跃会话/
     模型配置保留；发送/流式/停止/重试/历史面板/新建切换/主题/动态字号行为不变；系统返回键
     与抽屉交互正常；若启动器缓存旧名称，重新打开启动器或重启设备确认。
- 名称/身份不变量如需回归保护，可在后续用一次静态 grep 或按需运行既有/新增测试；本次不阻塞
  安装验收。

**Rationale**: 用户明确表示自动化测试耗时过长并要求直接装模拟器；本次改动仅涉及应用显示名、
Gradle 根项目名、宪法标题等低风险配置/资源/文档，核心逻辑零修改。静态检查 + 构建 + 模拟器
覆盖安装人工验收足以确认验收目标，同时不浪费自动化套件运行时间。

**Alternatives considered**:
- 运行完整 JVM + 仪器化测试套件：被用户明确拒绝（耗时过长），排除。
- 新增并执行名称测试：同样耗时且本次无生产逻辑变化，不符合用户“不用跑自动化用例”的指示，排除。
- 仅改文件不构建/不安装验证：无法确认资源与覆盖安装实际效果，排除。

## D6. 风险、边界与明确不做事项

**Decision**:
- 边界与风险处理：
  - 系统启动器可能缓存应用标签：覆盖安装后通过桌面刷新/重启 launcher/设备确认新标签；
  - 旧版本本地数据依赖同一 `applicationId`：保持不变；验证覆盖安装后的数据保留；
  - 仅有 `values/strings.xml` 一处资源，无需多语言修改；名称大小写固定为 `ReChat`；
  - 历史规格中的旧内部符号/引用保留，不参与用户可见名称检查。
- 明确不做：包名/命名空间/应用 ID 重命名、内部类/主题/数据库/DataStore 标识重命名、
  应用图标与视觉 redesign、依赖/版本升级、数据迁移、历史规格回改、TalkBack/无障碍测试、
  后端/账号/发布商店配置修改。

**Rationale**: 与规格 Assumptions 和范围边界完全一致，控制改动风险并保持后续可回溯。

**Alternatives considered**:
- 顺带清理历史规格中的旧名称：产生大量无关 diff 且丢失历史上下文，排除。
- 顺带重命名内部类/主题资源：无用户可见收益且破坏测试/代码 import，排除。
