# Tasks: 项目名称调整为 ReChat

**Input**: Design documents from `/specs/004-rechat-project-rename/`

**Prerequisites**: plan.md (required), spec.md (required for user stories), research.md, data-model.md, contracts/

**Tests**: 本次不包含自动化测试任务。依据用户 2026-12-19 明确指示（plan.md Complexity Tracking
记录）：代码实现完成后不运行自动化用例，也不新增/修改测试文件；验证通过静态检查、
`./gradlew :app:assembleDebug` 构建、覆盖安装到模拟器与人工验收完成。既有测试文件保持原样，
后续可按需运行。

**Organization**: Tasks are grouped by user story to enable independent implementation and testing of each story.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: Can run in parallel (different files, no dependencies)
- **[Story]**: Which user story this task belongs to (e.g., US1, US2, US3)
- Include exact file paths in descriptions

## Path Conventions

- Android 单模块应用：资源位于 `app/src/main/res/`，源码位于
  `app/src/main/kotlin/com/specktest/chat/`；构建与项目元数据位于仓库根目录
  `settings.gradle.kts`、`app/build.gradle.kts` 等。
- 身份字段与不变量以 `specs/004-rechat-project-rename/data-model.md` 为准，任务中通过
  `AppIdentity.<field>` / `ProjectIdentity.<field>` 显式引用。
- 名称与身份契约以 `specs/004-rechat-project-rename/contracts/branding-contract.md` 为准；
  验证步骤以 `specs/004-rechat-project-rename/quickstart.md` 为准。
- **重要约束**：不运行 `:app:testDebugUnitTest` / `:app:connectedDebugAndroidTest`；
  不新增或修改测试文件；不修改包名/`applicationId`/namespace/数据库/DataStore 标识；
  不修改生产 Kotlin 业务代码、图标、依赖版本或模型配置。

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: 变更前基线确认与覆盖安装环境准备

- [X] T001 Record pre-change baseline and prepare emulator: confirm current values in `app/src/main/res/values/strings.xml`, `settings.gradle.kts`, `.specify/memory/constitution.md`, and `app/build.gradle.kts`; confirm the emulator/device is connected and has the existing `com.specktest.chat` app installed (optionally with at least one saved conversation/message) before覆盖安装; note this feature will not run any automated tests per `specs/004-rechat-project-rename/plan.md` Complexity Tracking

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: 确认必须保持不变的应用技术身份与本地数据标识

**⚠️ CRITICAL**: No user story work can begin until this phase is complete

- [X] T002 Verify and preserve internal identity invariants without modifying them: confirm per `data-model.md` that `AppIdentity.applicationId` is `com.specktest.chat` and `AppIdentity.namespace` is `com.specktest.chat` in `app/build.gradle.kts`; `AppIdentity.databaseName` is `specktest.db` in `app/src/main/kotlin/com/specktest/chat/di/AppContainer.kt`; `AppIdentity.preferencesStoreName` is `app_preferences` and `AppIdentity.activeConversationPreferenceKey` is `last_active_conversation_id` in `app/src/main/kotlin/com/specktest/chat/data/prefs/AppPreferencesDataStore.kt`; record any unexpected deviation before proceeding

**Checkpoint**: Identity invariants confirmed — rename work can proceed

---

## Phase 3: User Story 1 - 应用对外显示名称为 ReChat (Priority: P1) 🎯 MVP

**Goal**: 用户可见应用名称在启动器、应用信息、最近任务等所有位置显示为 “ReChat”，不残留
“SpeckTest”；图标、布局与行为不变。

**Independent Test**: 更新资源并构建安装到模拟器后，在启动器、系统应用信息与最近任务查看应用
标签显示 ReChat 且无 SpeckTest，应用可正常启动。

### Implementation for User Story 1

- [X] T003 [US1] Update `app/src/main/res/values/strings.xml` so `app_name` is exactly `ReChat` per `data-model.md` `AppIdentity.displayName` and `AppIdentity.appNameResource`; keep `AndroidManifest.xml` `android:label` referencing `@string/app_name` (`AppIdentity.launcherLabelResource`) and do not change internal identifiers `AppIdentity.applicationId`, `AppIdentity.namespace`, `AppIdentity.databaseName`, `AppIdentity.preferencesStoreName`, `AppIdentity.activeConversationPreferenceKey` per `data-model.md`; modify no other user-facing strings, UI code, icons or behavior
- [X] T004 [US1] Build the Debug APK with `./gradlew :app:assembleDebug` and install it to the connected emulator with `adb install -r app/build/outputs/apk/debug/app-debug.apk` (or `./gradlew :app:installDebug`); do not run any automated tests; launch `com.specktest.chat/.MainActivity` and verify `app/src/main/res/values/strings.xml`/APK installation succeeds
- [X] T005 [US1] Verify user-visible application name per `specs/004-rechat-project-rename/quickstart.md` §4.2: check the launcher app label, system app info and recent tasks/app switcher all show `ReChat` and never `SpeckTest`; confirm `app/src/main/res/values/strings.xml` has no old user-visible name; if the launcher caches the old label, restart the launcher or device and re-check; leave the app running on the emulator

**Checkpoint**: User Story 1 app display name is ReChat on device

---

## Phase 4: User Story 2 - 项目与构建对外名称为 ReChat (Priority: P2)

**Goal**: Gradle 根项目名称与当前项目宪法标题/版本反映 ReChat，工程可正常构建；历史规格与
内部技术标识保持不变。

**Independent Test**: 检查 `settings.gradle.kts` 根项目名为 ReChat、宪法标题为
`# ReChat 项目宪法` 且版本为 `1.1.1`，执行 Debug 构建成功。

### Implementation for User Story 2

- [X] T006 [P] [US2] Update `settings.gradle.kts` so `rootProject.name = "ReChat"` per `data-model.md` `ProjectIdentity.rootProjectName`; do not modify `app/build.gradle.kts` `applicationId`/`namespace`, dependencies, version numbers or other settings
- [X] T007 [P] [US2] Update `.specify/memory/constitution.md` title to `# ReChat 项目宪法` and bump the version line from `1.1.0` to `1.1.1` (PATCH wording/title amendment, `Ratified: 2026-12-19 | Last Amended: 2026-12-19`) per `data-model.md` `ProjectIdentity.constitutionTitle` and `ProjectIdentity.constitutionVersion`; preserve all principle and governance body text unchanged; do not modify historical specs `specs/001-multi-turn-chat/`, `specs/002-chat-visual-style/`, `specs/003-chat-history-drawer/`
- [X] T008 [US2] Verify project metadata and docs statically per `specs/004-rechat-project-rename/quickstart.md` §2/§4.3: confirm `settings.gradle.kts` root name is `ReChat` (`ProjectIdentity.rootProjectName`), `.specify/memory/constitution.md` title is `# ReChat 项目宪法` and version is `1.1.1` (`ProjectIdentity.constitutionTitle`, `ProjectIdentity.constitutionVersion`); run `./gradlew :app:assembleDebug` to confirm the project still builds after the Gradle root-name change (no automated tests); confirm historical specs remain unchanged

**Checkpoint**: Project/build/document names are ReChat and build succeeds

---

## Phase 5: User Story 3 - 改名保持应用身份与现有功能不变 (Priority: P2)

**Goal**: 覆盖安装保留本地会话/消息/历史/活跃会话/模型配置；所有对话、历史面板、主题与动态字号
行为不变；不因改名引入数据迁移或功能回归。

**Independent Test**: 在已有旧版本与本地数据的模拟器上覆盖安装新 APK（不卸载），验证数据保留、
应用包身份不变、核心对话与历史面板行为不变且无用户可见旧名称残留。

### Implementation for User Story 3

- [X] T009 [US3] Validate覆盖安装与本地数据保留 on the emulator using `specs/004-rechat-project-rename/quickstart.md` §4.1: ensure the previously installed `com.specktest.chat` app has at least one conversation/message (or use existing local data), install the latest Debug APK over it with `adb install -r app/build/outputs/apk/debug/app-debug.apk` without uninstalling, confirm package ID remains `com.specktest.chat` (`AppIdentity.applicationId`), database/DataStore identifiers remain `specktest.db`/`app_preferences`/`last_active_conversation_id` (`AppIdentity.databaseName`, `AppIdentity.preferencesStoreName`, `AppIdentity.activeConversationPreferenceKey`), and local conversations, messages, history panel data, active conversation and model config are preserved without migration
- [X] T010 [US3] Manually verify behavior and name invariants per `specs/004-rechat-project-rename/quickstart.md` §4.2/§4.4: on the updated app confirm send/stream/stop/retry, history panel open/close/switch, new conversation, startup restore, theme/dynamic font behavior are unchanged; confirm no user-visible `SpeckTest` remains in `app/src/main/res/values/strings.xml` or system labels; do not run any automated tests; leave the app installed and running for user inspection

**Checkpoint**: Update install preserves data and all existing behaviors remain unchanged

---

## Phase 6: Polish & Cross-Cutting Concerns

**Purpose**: 最终静态/范围审计与模拟器验收收尾

- [X] T011 Final static scope audit: confirm no user-visible old name remains in `app/src/main/res/values/strings.xml`; confirm internal identifiers unchanged per `data-model.md` (`AppIdentity.applicationId` = `com.specktest.chat`, `AppIdentity.namespace` = `com.specktest.chat`, `AppIdentity.databaseName` = `specktest.db`, `AppIdentity.preferencesStoreName` = `app_preferences`, `AppIdentity.activeConversationPreferenceKey` = `last_active_conversation_id`); confirm `gradle/libs.versions.toml`, `app/build.gradle.kts`, `local.properties` model config, icons and production Kotlin behavior files are unchanged; confirm no test files were added/modified and historical specs 001~003 are untouched
- [X] T012 Final emulator build/install and visibility check: run `./gradlew :app:assembleDebug` (no automated tests), install/confirm latest APK with `adb install -r app/build/outputs/apk/debug/app-debug.apk`, launch `com.specktest.chat/.MainActivity`, confirm system labels show `ReChat` and the app opens normally with existing local history visible; report status to user

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: T001 no dependencies — run first; no automated tests
- **Foundational (Phase 2)**: T002 depends on T001 — confirms identity invariants before edits
- **User Story 1 (Phase 3)**: T003 → T004 → T005; depends on T001–T002
- **User Story 2 (Phase 4)**: T006/T007 (parallel, different files) → T008; depends on T001–T002
- **User Story 3 (Phase 5)**: T009 → T010; depends on T003–T008 (requires final APK with new strings/project config)
- **Polish (Phase 6)**: T011 and T012; depends on all desired stories

### User Story Dependencies

- **User Story 1 (P1)**: Starts after Foundational — core display-name change + build/install
- **User Story 2 (P2)**: Starts after Foundational — project metadata/docs rename; can run in parallel with US1 implementation (T003 vs T006/T007)
- **User Story 3 (P2)**: Starts after US1 + US2 —覆盖安装、数据保留与行为人工验证

### Within Each User Story

- No automated test tasks in this pass (per user instruction and plan Complexity Tracking)
- Implementation edits before build/install/manual verification
- US1/US2 edits touch different files and can proceed in parallel after T002
- Physical install/emulator verification tasks run sequentially to avoid competing Gradle/ADB usage

### Parallel Opportunities

- T006 and T007 touch different files and are `[P]`
- T011 static audit is read-only but runs after all edits complete
- T003 (`strings.xml`) and T006/T007 (`settings.gradle.kts`/constitution) can be performed by different
  workers in parallel after Foundational; build/install/emulator checks (T004/T005/T008/T009/T010/T012)
  must run sequentially

---

## Parallel Example: US2 project metadata

```bash
# Two different files can be edited in parallel:
Task: "T006 Update settings.gradle.kts rootProject.name to ReChat"
Task: "T007 Update constitution title/version to ReChat 项目宪法 1.1.1"
```

---

## Implementation Strategy

### MVP First (User Story 1 Only)

1. Complete Setup T001 + Foundational T002
2. Complete US1: T003 strings.xml → T004 build/install → T005 launcher/app info/recent tasks check
3. Confirm app name is ReChat on emulator before proceeding

### Incremental Delivery

1. Setup + identity invariant check
2. US1 app display name → build/install → verify system labels
3. US2 project metadata + constitution title/version → static check + build
4. US3 cover-install/data preservation + manual behavior regression
5. Polish static audit + final build/install/visibility check

**User instruction compliance**: 整个流程不执行自动化测试用例；既有测试文件不动；所有验证通过
静态检查、Debug 构建、模拟器覆盖安装与人工操作完成。

---

## Notes

- [P] tasks = different files, no dependencies on incomplete tasks
- [Story] label maps task to specific user story for traceability
- All tasks include exact file paths; constrained fields cite `data-model.md` with exact
  `AppIdentity.<field>` / `ProjectIdentity.<field>` names
- No automated test runs or test file changes in this feature; this deviation from constitution II
  is explicitly requested by the user and recorded in `plan.md` Complexity Tracking
- Commit after each task or logical group; Spec Kit artifacts stay in sync with code changes
- Stop at any checkpoint to validate story independently
