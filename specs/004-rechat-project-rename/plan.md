# Implementation Plan: 项目名称调整为 ReChat

**Branch**: `004-rechat-project-rename` | **Date**: 2026-12-19 | **Spec**: [spec.md](./spec.md)

## Summary

将应用与项目的对外名称从 “SpeckTest” 调整为 “ReChat”，同时保持现有应用技术身份、数据与
全部功能行为不变：

- 用户可见应用名称：将 Android 字符串资源 `app_name` 的值改为 `ReChat`；Manifest 已引用
  `@string/app_name`，启动器、系统应用信息、最近任务均自动使用新名称；不改图标、界面文案或
  交互。
- 项目元数据与文档名称：将 Gradle 根项目名改为 `ReChat`；将当前项目宪法标题改为
  `ReChat 项目宪法`（按治理规则做 PATCH 措辞修订），保留历史功能规格与内部技术类名引用。
- 严格保持内部技术身份不变：`applicationId`/`namespace` 保持 `com.specktest.chat`，数据库
  文件名、DataStore key、包名、`SpeckTestApplication`/`SpeckTestTheme`/`Theme.SpeckTest`
  等内部标识不变，保证覆盖安装可保留本地会话/消息/历史/配置。
- 按用户 2026-12-19 最新指示：代码实现完成后**不运行自动化测试用例**（JVM 单元测试、仪器化测试
  均不执行），也不新增/修改测试文件；改为静态名称检查、`assembleDebug` 构建与模拟器覆盖安装
  人工验收。
- 不新增功能、依赖或架构变化。

## Technical Context

**Language/Version**: Kotlin 2.0.21 / JVM 17（现有工程）；本次不修改生产 Kotlin 业务代码，
仅调整资源、Gradle 配置、项目文档与名称验证测试

**Primary Dependencies**: 不新增、不修改依赖与版本（沿用 Compose BOM 2024.12.01、Material3、
Room 2.6.1、Retrofit 2.11.0、OkHttp 4.12.0、DataStore 1.1.1、navigation-compose 2.8.5 等）

**Storage**: 不涉及数据迁移或 schema 变更；保持 Room 数据库文件名（`specktest.db`）与
DataStore 名称/key（`app_preferences`/`last_active_conversation_id`）不变，确保既有本地数据
可直接读取

**Testing**: 按用户最新指示，本次**不运行自动化测试用例**（不执行 `:app:testDebugUnitTest`
与 `:app:connectedDebugAndroidTest`），也不新增/修改测试文件；既有测试文件保持原样，可在后续
按需运行。验证改为：静态 grep 检查（资源/清单/根项目名/宪法标题/身份标识）+ 
`./gradlew :app:assembleDebug` 构建 + 模拟器覆盖安装与人工界面/系统标签验收（见 `quickstart.md`）

**Target Platform**: Android 手机应用（沿用 `minSdk 26`、`targetSdk 35`、`compileSdk 35`）

**Project Type**: Android 单模块应用（`app`）；本次为项目/应用名称配置与文档更名

**Performance Goals**: 无新增性能要求；不引入运行时开销或启动额外处理

**Constraints**:
- 用户可见应用名称为精确 “ReChat”；所有用户可见名称位置不得残留 “SpeckTest”（FR-001~FR-003）；
- 项目根名称与当前宪法标题为 “ReChat”（FR-004、FR-005）；
- `applicationId`、namespace/包名、数据库/偏好存储标识与内部类/资源标识保持不变（FR-006、SC-006）；
- 覆盖安装旧版本必须成功且保留本地会话/消息/历史/活跃会话/模型配置（FR-007、SC-003）；
- 现有全部对话、历史面板、新建/切换、主题与动态字号行为不变（FR-008、SC-004）；
- 不新增/修改测试文件，不运行自动化测试用例（用户明确要求节省耗时）；既有测试保留不变并可在
  后续按需运行；按 2026-12-19 澄清不新增 TalkBack/无障碍测试（FR-009）；
- 验证方式为静态检查 + Debug 构建 + 模拟器安装与人工验收，见 `quickstart.md`；
- 不新增产品功能、视觉重设计、图标替换、账号/云端或模型接口配置变更（FR-010）。

**Scale/Scope**: 直接修改 `settings.gradle.kts`、`app/src/main/res/values/strings.xml`、
`.specify/memory/constitution.md`（标题与 PATCH 版本行）并新增 2 个名称测试文件；不修改
`app/src/main/kotlin/**` 生产代码、`app/build.gradle.kts` 中的 `namespace`/`applicationId`、
Room/DataStore 名称、历史规格（001~003）与依赖版本。

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| 原则/约束 | 结论 | 计划中的落实方式 |
|---|---|---|
| I. 规格驱动开发 | PASS | 计划仅覆盖 `spec.md` 的 FR-001~FR-010 与 SC-001~SC-006；不改写历史规格、不引入范围外改名（包名/类名/图标/功能）；规格/计划/任务与代码同变更同步。 |
| II. 测试优先（不可协商） | **偏离（已记录并由用户明确指示）** | 用户最新指示：代码实现完成后不运行自动化用例、太耗时，直接安装到模拟器验收；因此本次不新增/运行自动化测试，改用静态名称检查 + Debug 构建 + 模拟器覆盖安装人工验收。偏离理由与替代方案见 `Complexity Tracking`；既有测试保留不变，未删除或放宽。 |
| III. 简洁性 | PASS | 仅做最小配置/资源/文档修改（字符串资源、根项目名、宪法标题）；保持内部标识不变，避免大范围包/类重命名；不新增依赖或抽象。 |
| IV. 可观测性 | PASS | 不修改日志与错误展示；名称变更不写入日志/对话内容；验证使用现有输出与测试。 |
| V. 版本与兼容性 | PASS | 保持应用 `applicationId`/版本号与依赖版本不变；Room schema/DataStore 不变；宪法标题改动按治理规则以 PATCH 版本（1.1.0 → 1.1.1）记录，不改变任何治理原则。 |
| VI. Kotlin 与 MVI 架构 | PASS | 不修改 ViewModel/MVI 状态与业务逻辑；仅资源与构建/项目元数据更名，架构与 Kotlin 业务代码保持原样。 |
| VII. 流式响应与多轮对话 | PASS | 不触碰流式、上下文、历史面板、新建/切换与持久化逻辑；全部现有行为测试继续验证。 |
| 附加约束：Android + Kotlin/MVI/流式 | PASS | 仍为现有 Android/Kotlin/MVI/流式应用；名称调整不改变技术栈或架构。 |
| 附加约束：密钥不入库/不泄露 | PASS | 不触碰 `local.properties`、`BuildConfig` 或模型配置；与应用名称无关。 |
| 附加约束：对话数据隐私 | PASS | 应用名称为非敏感产品名称；本地数据不迁移、不上传。 |
| 附加约束：生成文件不手改 | PASS | 不编辑生成文件；构建产物由构建过程生成。 |
| 附加约束：偏离需记录 | PASS | 无 MUST 类规则偏离；包名等内部标识保持不变属于规格明确假设，非偏离。 |

**Phase 0 gate**: PASS（无 NEEDS CLARIFICATION，决策见 `research.md`）。
**Post-Phase 1 re-check**: 设计产物与身份契约一致；宪法 II 的自动化测试执行偏离已按用户明确
指示记录在 `Complexity Tracking`，无其它新增偏离。

## Project Structure

### Documentation (this feature)

```text
specs/004-rechat-project-rename/
├── plan.md                     # This file (/speckit-plan command output)
├── research.md                 # Phase 0 output (/speckit-plan command)
├── data-model.md               # Phase 1 output (/speckit-plan command)
├── quickstart.md               # Phase 1 output (/speckit-plan command)
├── contracts/
│   └── branding-contract.md    # 应用/项目名称与身份不变量契约
├── checklists/
│   └── requirements.md         # 规格质量检查清单
└── tasks.md                    # Phase 2 output (/speckit-tasks command - NOT created by /speckit-plan)
```

### Source Code (repository root)

```text
settings.gradle.kts                                      # 更新：rootProject.name = "ReChat"
app/src/main/res/values/strings.xml                      # 更新：app_name 值改为 ReChat
.specify/memory/constitution.md                          # 更新：标题改为 "ReChat 项目宪法"，版本 PATCH 1.1.1
app/src/main/AndroidManifest.xml                         # 不修改（已引用 @string/app_name）
app/src/main/kotlin/com/specktest/chat/**                # 不修改（包名/类名/行为保持不变）
app/src/test/**                                          # 不修改/不新增（本次不运行自动化测试）
app/src/androidTest/**                                   # 不修改/不新增（本次不运行自动化测试）
```

**Structure Decision**: 沿用现有单 `app` 模块结构。仅修改最小名称来源（字符串资源、Gradle
根项目名、宪法标题），不重命名包、目录、类、主题资源或数据库文件；不新增或修改测试文件；
其余全部生产代码、测试与历史规格保持不变。验证通过静态检查 + 构建 + 模拟器安装人工验收完成。

## Complexity Tracking

> **Fill ONLY if Constitution Check has violations that must be justified**

| Violation | Why Needed | Simpler Alternative Rejected Because |
|---|---|---|
| 不执行宪法 II 要求的自动化测试运行（不运行 JVM 单元测试与仪器化测试，不新增测试任务） | 用户于 2026-12-19 明确指示：“代码实现完成后不用跑自动化用例，太耗时了，直接装到模拟器就行”。本次仅修改字符串资源、Gradle 根项目名与宪法标题等名称配置，功能行为未变。 | 完整自动化测试套件（JVM + 仪器化）运行耗时较长，用户明确拒绝；本次以静态 grep 检查 + `:app:assembleDebug` + 模拟器覆盖安装与系统标签/已有数据人工验收替代，并保留既有测试不动，后续需要时可随时运行。 |
