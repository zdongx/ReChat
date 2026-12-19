# Contract: 应用与项目名称（ReChat）契约

**Feature**: `specs/004-rechat-project-rename/spec.md` | **Version**: v1（2026-12-19）

本契约定义应用对外名称、项目元数据/文档名称以及必须保持不变的内部技术身份。
所有约束与 `data-model.md` 的 `AppIdentity.*` / `ProjectIdentity.*` 字段对应。

## 1. 用户可见应用名称契约

- 应用对外名称 MUST 精确为 `ReChat`（`R`、`C` 大写，其余小写）。
- 所有由系统或应用展示应用名称的位置（启动器标签、系统“应用信息”、最近任务/应用切换、
  应用内用户可见名称文案）MUST 显示 `ReChat`。
- 用户可见应用名称/字符串资源中 MUST NOT 出现旧名称 `SpeckTest`。
- 不要求新增任何应用内品牌展示界面；若现有界面不显示项目名称，不新增该界面。
- 应用名称在现有唯一默认资源下对所有系统语言一致为 `ReChat`（不引入语言差异）。
- 应用图标、配色、界面布局与动态字号表现保持不变。

## 2. 资源与清单契约

| 项目 | 值/要求 |
|---|---|
| `app/src/main/res/values/strings.xml` 的 `app_name` | MUST 为 `ReChat` |
| `app/src/main/AndroidManifest.xml` 的 `android:label` | MUST 保持 `@string/app_name`（不硬编码名称） |
| 其他语言 `values-*` 资源 | 当前不存在；不新增不同名称的资源覆盖 |
| 应用内硬编码用户可见名称文案 | 本契约不新增；如已有显示名称位置，统一为 `ReChat` |

## 3. 项目元数据与文档名称契约

| 位置 | 要求 |
|---|---|
| `settings.gradle.kts` 的 `rootProject.name` | MUST 为 `ReChat` |
| `.specify/memory/constitution.md` 一级标题 | MUST 为 `# ReChat 项目宪法` |
| `.specify/memory/constitution.md` 版本行 | 由 `1.1.0` PATCH 递增为 `1.1.1`；`Ratified` 保持 `2026-12-19`，`Last Amended` 为 `2026-12-19`；原则/治理正文不变 |
| 历史功能规格（`specs/001~003`） | 作为历史工件保留，不回改旧项目名/内部类名引用 |
| 本次功能规格/计划/任务/快速验证（`specs/004-*`） | 使用项目显示名称 `ReChat` |

## 4. 内部技术身份与数据兼容契约（必须不变）

以下内部标识 MUST 与变更前完全一致，不得因改名而修改：

| 标识 | 期望值 |
|---|---|
| `AppIdentity.applicationId` | `com.specktest.chat` |
| `AppIdentity.namespace` | `com.specktest.chat` |
| `AppIdentity.databaseName` | `specktest.db` |
| `AppIdentity.preferencesStoreName` | `app_preferences` |
| `AppIdentity.activeConversationPreferenceKey` | `last_active_conversation_id` |
| 源码包名与测试包路径 | `com.specktest.chat.*` 保持不变 |
| 内部类/主题资源标识 | `SpeckTestApplication`、`SpeckTestTheme`、`Theme.SpeckTest` 等保持不变 |
| 模型配置与 `local.properties` | 不修改 |
| 依赖版本与应用版本号 | 不修改 |

**覆盖安装与数据保留契约**：
- 使用同一 `applicationId` 的新 APK MUST 可通过覆盖安装（`adb install -r`/系统升级）成功安装，
  无需卸载旧版本。
- 覆盖安装 MUST 保留既有 Room 会话/消息/历史数据、活跃会话 ID 与模型配置。
- 不得新增数据迁移、清空数据或改变存储文件/key 的逻辑。

## 5. 行为不变量契约

- 既有全部功能行为保持不变：发送消息、流式接收、停止生成、失败重试、历史侧边面板、
  页内切换、新建会话、启动恢复、返回键、浅色/深色主题、动态字号。
- 不新增产品或视觉功能、不替换应用图标、不修改模型接口配置或网络逻辑。
- 现有自动化测试中所有行为、数据、历史、主题与动态字号断言保持不变；仅允许更新与旧名称
  直接相关的断言/配置（当前仓库测试无旧显示名断言）。
- 不新增 TalkBack/无障碍测试或能力要求（依据 2026-12-19 澄清）。

## 6. 验证锚点契约（按用户指示不运行自动化用例）

按用户 2026-12-19 明确指示：代码实现完成后不运行自动化测试用例（JVM/仪器化均不执行），直接
构建并安装到模拟器验收。因此本契约的验证锚点为静态检查 + 构建 + 模拟器人工验收，不新增或
修改测试文件：

- 静态检查：`app_name` 值 `ReChat`；Manifest `android:label="@string/app_name"`；
  `settings.gradle.kts` 的 `rootProject.name = "ReChat"`；宪法标题 `# ReChat 项目宪法`
  与 PATCH 版本 `1.1.1`；`AppIdentity.applicationId`/`namespace` 仍为 `com.specktest.chat`；
  `AppIdentity.databaseName`/`AppIdentity.preferencesStoreName` 未变；用户可见名称资源无
  `SpeckTest` 残留。
- 构建验证：`./gradlew :app:assembleDebug` 成功。
- 安装验证：`adb install -r` 覆盖安装到已有模拟器/设备成功，无需卸载旧版本。
- 人工验收（quickstart）：启动器、应用信息、最近任务标签显示 `ReChat`；既有本地会话/消息/
  历史/活跃会话/模型配置保留；既有对话与历史面板行为不变；无旧名称残留。
- 既有自动化测试文件保持不变，可在后续按需运行；本次不作为实施完成前置条件（偏离记录见
  `plan.md` Complexity Tracking）。

## 7. 明确不在范围

- 重命名 Android 包名、`applicationId`、`namespace`、内部类/主题/资源标识、数据库/DataStore
  文件名或 key；
- 修改应用图标、视觉设计、功能、依赖版本、应用版本号或模型配置；
- 回改历史规格/历史记录中的旧名称或内部符号；
- 应用商店/后端/账号/云端名称同步；磁盘目录名称重命名。
