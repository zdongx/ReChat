# Data Model: 项目名称调整为 ReChat

**Feature**: `specs/004-rechat-project-rename/spec.md` | **Date**: 2026-12-19

本特性**不新增、不修改任何持久化实体、字段、表结构或数据存储标识**：

- Room 数据库文件 `specktest.db`、表结构/字段/状态机、DataStore 名称 `app_preferences` 与 key
  `last_active_conversation_id` 全部保持不变；
- 现有本地会话/消息/历史数据无需迁移，应用身份保持相同以支持覆盖安装；
- 下述“应用身份/项目身份”为配置、资源与文档层面的身份模型，用于约束改名范围与不变量。

## 1. 应用对外身份（`AppIdentity`）

| 字段 | 类型/来源位置 | 目标值 | 约束 |
|---|---|---|---|
| `AppIdentity.displayName` | 用户可见应用名称（由字符串资源渲染） | `ReChat` | 精确大小写；所有用户可见系统位置一致；不得残留 `SpeckTest` |
| `AppIdentity.launcherLabelResource` | `AndroidManifest.xml` 的 `android:label` | `@string/app_name` | 保持引用该资源，不硬编码名称 |
| `AppIdentity.appNameResource` | `app/src/main/res/values/strings.xml` 的 `app_name` | `ReChat` | 修改自 `SpeckTest`；默认资源唯一来源，所有语言一致 |
| `AppIdentity.applicationId` | `app/build.gradle.kts` 的 `applicationId` | `com.specktest.chat` | **保持不变**；应用身份、覆盖安装与本地数据兼容的关键 |
| `AppIdentity.namespace` | `app/build.gradle.kts` 的 `namespace` | `com.specktest.chat` | **保持不变** |
| `AppIdentity.databaseName` | 应用 Room 数据库文件名 | `specktest.db` | **保持不变**；不新增迁移/清理 |
| `AppIdentity.preferencesStoreName` | DataStore Preferences 名称 | `app_preferences` | **保持不变** |
| `AppIdentity.activeConversationPreferenceKey` | DataStore key | `last_active_conversation_id` | **保持不变** |

### 内部技术标识（保留，不作为用户可见名称）

以下标识允许包含原技术命名并**不变更**：
- 源码包名/命名空间：`com.specktest.chat.*`
- 内部类型/主题资源标识：`SpeckTestApplication`、`SpeckTestTheme`、`Theme.SpeckTest`、
  `MainActivity` 等类名与资源 id
- 测试包与测试文件名中的 `specktest` 路径
- 历史功能规格（`specs/001~003`）中引用的上述内部标识
- `local.properties`、`BuildConfig` 字段与模型配置（不涉及名称）

## 2. 项目对外身份（`ProjectIdentity`）

| 字段 | 来源位置 | 目标值 | 约束 |
|---|---|---|---|
| `ProjectIdentity.rootProjectName` | `settings.gradle.kts` 的 `rootProject.name` | `ReChat` | 修改自 `SpeckTest`；Gradle/IDE 项目显示名 |
| `ProjectIdentity.constitutionTitle` | `.specify/memory/constitution.md` 一级标题 | `ReChat 项目宪法` | 修改自 `SpeckTest 项目宪法`；不修改原则与治理正文 |
| `ProjectIdentity.constitutionVersion` | 宪法版本行 | `1.1.1` | 由 `1.1.0` 按 PATCH 措辞修订递增；`Ratified` 保持 `2026-12-19`，`Last Amended` 为 `2026-12-19` |

## 3. 名称映射（旧 → 新）

| 上下文 | 旧值 | 新值 | 是否修改 |
|---|---|---|---|
| 应用启动器/系统标签/应用内对外名称 | `SpeckTest` | `ReChat` | 是（`app_name` 资源） |
| Gradle 根项目名 | `SpeckTest` | `ReChat` | 是（`settings.gradle.kts`） |
| 当前项目宪法标题 | `SpeckTest 项目宪法` | `ReChat 项目宪法` | 是 |
| applicationId/namespace/包名 | `com.specktest.chat` | `com.specktest.chat` | 否（保持） |
| 数据库/DataStore 名称与 key | `specktest.db` / `app_preferences` / `last_active_conversation_id` | 不变 | 否（保持） |
| 内部类/主题资源标识 | `SpeckTestApplication` / `SpeckTestTheme` / `Theme.SpeckTest` | 不变 | 否（保持） |
| 历史规格 001~003 中历史引用 | 原值 | 原值 | 否（历史保留） |

## 4. 改名后的数据与兼容不变量

- 覆盖安装后的应用 `applicationId` 与旧版本一致，因此系统视为同一应用升级；本地 Room/DataStore
  文件继续被读取，**无需数据迁移**。
- 已保存的会话、消息、历史列表、活跃会话 ID、模型配置保留率为 100%。
- 应用名称变更不影响领域模型、状态机、消息状态、历史面板与新建/切换会话行为。
- 任何用户可见名称资源/字符串不得包含旧名称 `SpeckTest`；内部技术标识中的 `specktest`
  不视为用户可见名称。
