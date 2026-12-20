# Tasks: AI 回复 Markdown 富文本渲染

**Input**: Design documents from `/specs/006-chat-markdown-rendering/`

**Prerequisites**: plan.md (required), spec.md (required for user stories), research.md, data-model.md, contracts/

**Tests**: 必须包含。项目宪法 v2.0.0（测试优先，不可协商）要求先编写失败的 JVM 单元测试、观察
失败后再实现生产代码；既有全部 JVM 单元测试作为回归门禁（`spec.md` FR-021、SC-009）。本清单
仅包含 JVM 单元测试任务与模拟器人工验收，不包含设备侧自动化测试。

**Organization**: Tasks are grouped by user story to enable independent implementation and testing of each story.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: Can run in parallel (different files, no dependencies)
- **[Story]**: Which user story this task belongs to (e.g., US1, US2, US3, US4)
- Include exact file paths in descriptions

## Path Conventions

- Android 单模块应用：生产代码 `app/src/main/kotlin/com/specktest/chat/`；JVM 单元测试
  `app/src/test/kotlin/com/specktest/chat/`。
- 字段与约束以 `specs/006-chat-markdown-rendering/data-model.md` 为准，任务通过 `Entity.field`
  显式引用（如 `MarkdownBlock.Heading.level`、`ChatVisualTokens.markdownHeadingColor`）。
- 模块接口、语法/样式/流式契约以 `specs/006-chat-markdown-rendering/contracts/markdown-rendering-contract.md`
  为准。
- 不新增依赖；不修改 Room schema、`Message.content` 存储、DataStore、网络层或 `local.properties`；
  不新增或运行设备侧自动化测试。

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: 变更前基线确认与现有实现范围对齐

- [X] T001 Run baseline verification before changes: execute `./gradlew :app:testDebugUnitTest`
  to confirm all existing JVM unit tests pass; review
  `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt` (`MessageBubble`),
  `app/src/main/kotlin/com/specktest/chat/ui/theme/ChatVisualTokens.kt`, `Theme.kt`,
  `app/src/test/kotlin/com/specktest/chat/ui/theme/ThemeTokensTest.kt` against
  `specs/006-chat-markdown-rendering/plan.md` and `research.md`

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: Markdown 主题色板/Token、AST 模型与基础解析/渲染框架 — 所有用户故事共享的阻塞前提

**⚠️ CRITICAL**: No user story work can begin until this phase is complete

- [X] T002 [P] Write failing JVM tests in
  `app/src/test/kotlin/com/specktest/chat/ui/theme/ThemeTokensTest.kt` for `data-model.md` §4:
  `ChatVisualTokens.markdownHeadingColor`、`ChatVisualTokens.markdownLinkColor`、
  `ChatVisualTokens.markdownInlineCodeBackground`、`ChatVisualTokens.markdownCodeBlockBackground`、
  `ChatVisualTokens.markdownQuoteBarColor`、`ChatVisualTokens.markdownDividerColor`、
  `ChatVisualTokens.markdownListMarkerColor` 角色映射；`MarkdownPalette.headingBlue` /
  `MarkdownPalette.linkBlue` 在浅/深主题为蓝色（蓝通道 > 红通道且 > 绿通道）、浅深不同、
  与 `aiBubbleContainer` 对比度 ≥ 4.5:1；`uiSourcesContainNoHardcodedColorValues` 仅将
  `ui/theme/MarkdownPalette.kt` 加入白名单并继续扫描其余 UI 源码零颜色字面量
- [X] T003 [P] Write failing JVM tests in
  `app/src/test/kotlin/com/specktest/chat/ui/chat/markdown/MarkdownParserTest.kt` and
  `app/src/test/kotlin/com/specktest/chat/ui/chat/markdown/MarkdownRenderModelTest.kt` for
  `data-model.md` §2/§3 base behavior: empty string → `MarkdownDocument.blocks` 为空；普通文本
  解析为 `MarkdownBlock.Paragraph`（`Paragraph.content` 为 `MarkdownInline.Text`，`Text.text`
  保留原文含空白）；段落内换行产生 `MarkdownInline.LineBreak`；未知/表格/原始 HTML 文本不丢失；
  `MarkdownRenderBlock.Paragraph`（`Paragraph.text`）保留全部文字且 `MarkdownSemanticStyle.BODY`
  存在；重复解析/构建结果确定一致；超长文本（≥ 10,000 字符）解析/构建线性完成不抛异常
- [X] T004 Implement Markdown 主题色板与 token per `data-model.md` §4 and `research.md` R-4:
  create `app/src/main/kotlin/com/specktest/chat/ui/theme/MarkdownPalette.kt` (`headingBlue`/
  `linkBlue`, `#0B57D0` light, `#8AB4F8` dark); extend
  `app/src/main/kotlin/com/specktest/chat/ui/theme/ChatVisualTokens.kt` with the seven
  `markdown*` color fields (`data-model.md` §4); update
  `app/src/main/kotlin/com/specktest/chat/ui/theme/Theme.kt` / `buildChatVisualTokens` to inject
  light/dark palette and colorScheme-derived backgrounds/quote/divider/marker colors;
  update `ThemeTokensTest.kt` assertions + whitelist; make T002 pass
- [X] T005 Implement base Markdown AST/parser/render model per `data-model.md` §2/§3 and
  `contracts/markdown-rendering-contract.md` §1: create
  `app/src/main/kotlin/com/specktest/chat/ui/chat/markdown/MarkdownModels.kt` defining
  `MarkdownDocument` (`blocks`), `MarkdownBlock` sealed variants, `MarkdownInline` sealed variants
  with exact field names (`Heading.level`/`Heading.content`, `Paragraph.content`,
  `MarkdownInline.Text.text`, `Emphasis.children`/`bold`/`italic`/`strikethrough`,
  `InlineCode.code`, `Link.label`/`destination`, `LineBreak`); create
  `MarkdownParser.kt` base line normalization + paragraph/plain text/escape skeleton; create
  `MarkdownRenderModel.kt` with `MarkdownSemanticStyle` (`HEADING`/`BODY`/`LIST_MARKER`/`QUOTE`/
  `CODE_BLOCK`/`DIVIDER`), `MarkdownRenderBlock` variants and `MarkdownRenderModelBuilder.build`
  handling paragraphs/plain text/`LineBreak`; make T003 pass

**Checkpoint**: 色板/Token、AST 字段与基础解析/渲染框架就绪

---

## Phase 3: User Story 1 - 标题与加粗行内文本正确显示为富文本 (Priority: P1) 🎯 MVP

**Goal**: AI 回复中的 `#`/`##` 段落标题隐藏 `#` 并以加粗蓝色显示（层级可辨），`**文本**`、
`*斜体*` 等强调显示为对应文本效果并隐藏定界符；用户消息保持纯文本。

**Independent Test**: 运行 JVM 解析/渲染模型测试覆盖标题各层级、标题内格式、加粗/斜体/组合、
删除线、转义与未配对标记、AI/用户角色策略；模拟器中发送含 `## 一、整体特点` 与 `**偏咸鲜**`
的回复，验证标题加粗蓝色、强调生效且无原始标记。

### Tests for User Story 1 ⚠️

> **NOTE: Write these tests FIRST, ensure they FAIL before implementation**

- [X] T006 [P] [US1] Add failing JVM tests in
  `app/src/test/kotlin/com/specktest/chat/ui/chat/markdown/MarkdownParserTest.kt` and
  `MarkdownRenderModelTest.kt` for US1 (FR-001、FR-005~FR-010、SC-001~SC-002):
  `MarkdownBlock.Heading` for `# 标题`..`###### 标题` with `Heading.level` 1..6 and
  `Heading.content`; `##标题`/行中 `C#` 不识别为标题；行尾闭合 `#` 移除；标题内 `**重点**`
  保留行内 `Emphasis`；`**偏咸鲜**`/`__粗__` → `Emphasis(bold=true)`，`*斜体*`/`_斜体_` →
  `Emphasis(italic=true)`，`***组合***` → bold+italic，`~~删除~~` → strikethrough，`_` 在
  `snake_case` 单词内不生效；`\*` 转义为字面字符；未配对 `**`/`*`/`~~` 原文保留不丢字；
  `MarkdownRenderBlock.Heading` 的 `Heading.text` 应用 `FontWeight.Bold` +
  `ChatVisualTokens.markdownHeadingColor`、定界符不进入文本、不同 `Heading.level` 语义层级可区分；
  行内 `SpanStyle` 含对应加粗/斜体/删除线；`shouldRenderAsMarkdown(MessageRole)`（`MarkdownContent.kt`
  顶层纯函数）仅对 `MessageRole.ASSISTANT` 返回 true
- [X] T007 [US1] Extend parser & render model for US1 per `data-model.md` §2/§3 and
  `contracts/markdown-rendering-contract.md` §2/§3: implement ATX heading rules in
  `MarkdownParser.kt` and inline escape/emphasis/`***`/strikethrough parsing into
  `MarkdownInline.Emphasis`/`Text`; implement heading rendering semantics in
  `MarkdownRenderModel.kt` (`MarkdownRenderBlock.Heading.text`/`level`/`semanticStyle`,
  bold + `ChatVisualTokens.markdownHeadingColor`, inline spans preserved under heading);
  make T006 pass
- [X] T008 [US1] Create `app/src/main/kotlin/com/specktest/chat/ui/chat/markdown/MarkdownContent.kt`
  Composable with `shouldRenderAsMarkdown(role: MessageRole)` and
  `MarkdownContent(content, tokens, modifier)` rendering Heading (level→MaterialTheme typography:
  H1 headlineSmall / H2 titleLarge / H3 titleMedium / H4 titleSmall / H5 titleSmall / H6 bodyLarge,
  all bold + `ChatVisualTokens.markdownHeadingColor`, wrapping) and Paragraph (bodyLarge,
  `ChatVisualTokens.aiBubbleContent`, inline SpanStyle); update `app/src/main/kotlin/com/specktest/chat/ui/chat/ChatScreen.kt`
  `MessageBubble` so only `!isUser && showBubble` uses `MarkdownContent` while user messages keep
  `Text(message.content)`; preserve bubble `Surface` container, 80% width, alignment, padding,
  status rows, retry behavior, auto-scroll and `message_bubble_{id}` testTag per
  `contracts/markdown-rendering-contract.md` §1.3
- [X] T009 [US1] Run `./gradlew :app:testDebugUnitTest` focusing
  `app/src/test/kotlin/com/specktest/chat/ui/chat/markdown/` and `ThemeTokensTest.kt` plus all
  existing JVM tests; fix US1 implementation until green

**Checkpoint**: 标题加粗蓝色、行内强调与用户纯文本策略独立可用

---

## Phase 4: User Story 2 - 常见 Markdown 结构完整保留并清晰排版 (Priority: P2)

**Goal**: 无序/有序及嵌套列表、引用、行内代码、围栏代码块与分隔线按对应排版显示，代码块内
符号保持字面；链接呈链接样式且不自动访问；HTML/图片语法保留文字不执行。

**Independent Test**: JVM 解析/渲染模型测试覆盖列表/嵌套/续行、引用、行内代码、围栏代码块
（含未闭合/语言标识/内部 Markdown 符号）、分隔线优先级、链接样式、HTML/图片字面保留；模拟器
查看混合 Markdown 回复的排版与代码块字面内容。

### Tests for User Story 2 ⚠️

> **NOTE: Write these tests FIRST, ensure they FAIL before implementation**

- [X] T010 [P] [US2] Add failing JVM tests in
  `app/src/test/kotlin/com/specktest/chat/ui/chat/markdown/MarkdownParserTest.kt` and
  `MarkdownRenderModelTest.kt` for US2 (FR-011~FR-017、SC-003~SC-004): `ListBlock.items` with
  `ListItem.level`/`ordered`/`number`/`content` for `-`/`*`/`+` and `1.`/`1)` markers, nested
  indentation levels, continuation lines, blank line termination; `BlockQuote.blocks` for `>` lines
  including nested quote and inline emphasis, `>` hidden; `InlineCode.code` literal content with
  no inner parsing and unclosed backtick fallback; fenced `` ``` ``/`~~~` → `CodeBlock` with
  `CodeBlock.language` and `CodeBlock.code` preserving `#`/`**`/`- `/newlines literally and
  unclosed fence to EOF; `HorizontalRule` for `---`/`* * *`/`___` precedence over list markers;
  `Link.label`/`Link.destination` parsing, styled with `ChatVisualTokens.markdownLinkColor` +
  underline and `[]()` hidden, no click/Intent; raw `<b>x</b>` and `![alt](url)` remain plain
  `Text` without execution/loading; `MarkdownRenderBlock.ListBlock` with `RenderListItem.level`/
  `marker`/`text` (`•`/`N.` markers, original markers removed), `MarkdownRenderBlock.BlockQuote`
  (`BlockQuote.blocks`), `MarkdownRenderBlock.CodeBlock` (`CodeBlock.language`/`CodeBlock.code`),
  `MarkdownRenderBlock.HorizontalRule`, and `MarkdownSemanticStyle.LIST_MARKER`/`QUOTE`/`CODE_BLOCK`/
  `DIVIDER`
- [X] T011 [US2] Extend parser & render model for US2 per `data-model.md` §2/§3,
  `contracts/markdown-rendering-contract.md` §2, and `research.md` R-2: implement fenced code
  blocks, blockquotes (recursive), horizontal rules, ordered/unordered/nested lists with
  continuations in `MarkdownParser.kt`; implement inline code and links in inline scanner;
  extend `MarkdownRenderModel.kt` for list markers/levels, quote child blocks, code block literal,
  divider, inline code span (Monospace + `ChatVisualTokens.markdownInlineCodeBackground`), link
  span (`markdownLinkColor` + underline), list marker color
  (`ChatVisualTokens.markdownListMarkerColor`); `CodeBlock`/`BlockQuote`/`HorizontalRule` styles
  use `ChatVisualTokens.markdownCodeBlockBackground`/`markdownQuoteBarColor`/`markdownDividerColor`;
  make T010 pass
- [X] T012 [US2] Extend `app/src/main/kotlin/com/specktest/chat/ui/chat/markdown/MarkdownContent.kt`
  renderer per `data-model.md` §5 and `contracts/markdown-rendering-contract.md` §3: render
  `MarkdownRenderBlock.ListBlock` (indent 16dp per level beyond first, marker column, wrapping
  content), `BlockQuote` (3dp bar `markdownQuoteBarColor`, 8dp padding, recursive child blocks),
  `CodeBlock` (Surface `markdownCodeBlockBackground`, rounded 8dp, 8dp padding, Monospace
  `bodyMedium`, no auto-wrap inside `horizontalScroll`), `HorizontalRule`
  (`markdownDividerColor`), inline code/link spans; preserve wrapping and dynamic font; no click
  handler/network for links
- [X] T013 [US2] Run `./gradlew :app:testDebugUnitTest` focusing Markdown JVM tests plus all
  existing JVM tests; fix US2 implementation until green

**Checkpoint**: 列表、引用、代码、分隔线与链接结构完整呈现且代码内容字面保留

---

## Phase 5: User Story 3 - 流式回复过程中富文本增量稳定显示 (Priority: P2)

**Goal**: 流式增量内容在任意中间状态完整显示不丢失/不重复/不回退，未闭合标记安全回退并在闭合
后生效，最终排版与完整内容一致；生成中界面保持可操作。

**Independent Test**: JVM 测试以多种分片序列（逐字符、按标记切开、未闭合强调/围栏/标题）断言
中间态不丢字、不抛异常且最终模型一致；模拟器流式生成期间观察文本追加、停止与操作可用性。

### Tests for User Story 3 ⚠️

> **NOTE: Write these tests FIRST, ensure they FAIL before implementation**

- [X] T014 [P] [US3] Add failing JVM tests in
  `app/src/test/kotlin/com/specktest/chat/ui/chat/markdown/MarkdownParserTest.kt` and
  `MarkdownRenderModelTest.kt` for US3 (FR-018~FR-021、SC-005、SC-007、SC-010): 对同一完整 Markdown
  内容按步长/按字符/按标记边界切成流式前缀序列，断言每一步解析不抛异常且可见文字不丢失/不重复；
  未闭合 `**偏`/`*斜`/`` `code ``/`~~删` 回退为字面文本，闭合后转为格式且原始定界符从
  `MarkdownRenderBlock` 文本消失；未闭合围栏代码块到 EOF 保持 `CodeBlock.code`；未闭合 `##`
  不误识别；最终前缀的解析/渲染模型与一次性解析完整内容完全相同；重复构建结果一致；长 Markdown
  （≥ 10,000 字符、多列表/代码块）解析与构建完整且无异常
- [X] T015 [US3] Harden stream-safe parsing/rendering per `research.md` R-3/R-6 and
  `contracts/markdown-rendering-contract.md` §4: ensure `MarkdownParser.parse`/`MarkdownRenderModelBuilder.build`
  handle every intermediate prefix deterministically without dropping content (unclosed emphasis
  literal, unclosed fence code to EOF, unclosed link literal); add `remember(content)` cache and
  try/catch fallback to plain `Text(content)` in `MarkdownContent.kt` (never log content); ensure
  no new threads/I/O and no changes to streaming/stop/retry semantics; make T014 pass
- [X] T016 [US3] Run `./gradlew :app:testDebugUnitTest` focusing Markdown streaming tests and
  existing `ChatViewModelTest`/`ChatHistoryViewModelTest` regressions; fix until green

**Checkpoint**: 流式任意中间态稳定、最终一致且无性能/行为回归

---

## Phase 6: User Story 4 - 历史消息、主题与字号下保持一致 (Priority: P3)

**Goal**: 历史恢复/会话切换、浅色/深色主题与 100%–200% 动态字号下富文本保持一致的排版与可读
对比度，长文本不溢出、不截断；渲染确定可重复。

**Independent Test**: JVM 测试验证浅/深主题 token 切换影响渲染颜色且内容不变、相同内容重复
渲染一致；模拟器重启、切换会话、切换主题与字体缩放人工验证。

### Tests for User Story 4 ⚠️

> **NOTE: Write these tests FIRST, ensure they FAIL before implementation**

- [X] T017 [P] [US4] Add failing JVM tests in
  `ThemeTokensTest.kt` and `MarkdownRenderModelTest.kt` for US4 (FR-022~FR-024、SC-006、
  SC-008、SC-010): 浅/深主题 `buildChatVisualTokens` 产生不同 `markdownHeadingColor`/
  `markdownLinkColor` 且均为蓝色、与 `aiBubbleContainer` 对比度 ≥ 4.5:1；同一 `MarkdownDocument`
  以浅色/深色 token 构建时 Heading/Paragraph 文本内容完全相同仅颜色样式随 token 变化（历史与
  主题切换一致）；相同 input + tokens 多次 `build` 结果相等（确定性，SC-010）；纯文本历史消息
  渲染为单段落且字符不丢失；`shouldRenderAsMarkdown` 对 USER/ASSISTANT 的行为
- [X] T018 [US4] Refine theme/typography integration per `data-model.md` §4/§5 and
  `research.md` R-7: ensure `MarkdownContent.kt` uses `MaterialTheme.typography` roles for
  headings/body/lists/code with no fixed heights/clipping `maxLines`, text wraps within bubble
  width, code blocks scroll horizontally instead of overflowing; colors exclusively from
  `ChatVisualTokens`/`MaterialTheme.colorScheme`; historical/streaming messages share identical
  render path; verify no changes to persistence or `Message.content`; make T017 pass
- [X] T019 [US4] Run `./gradlew :app:testDebugUnitTest` plus manual emulator checks from
  `specs/006-chat-markdown-rendering/quickstart.md` §3.4 (restart/history switch, light/dark
  theme, 150%/200% font scale, long title/code line); fix theme/font/layout defects until green

**Checkpoint**: 历史、主题切换与动态字号一致可读，长内容不溢出

---

## Phase 7: Polish & Cross-Cutting Concerns

**Purpose**: 隐私/依赖审计、全量 JVM 回归、quickstart 验收与代码清理

- [X] T020 [P] Audit scope & privacy: confirm no new dependencies in
  `gradle/libs.versions.toml`/`app/build.gradle.kts`; confirm no changes to Room schema/`Message`/
  `MessageEntity`/DataStore/network layer; confirm no UI color literals outside
  `ui/theme/MarkdownPalette.kt`; confirm no message content/link destination logged and no
  Intent/network/WebView/image loading added; verify user messages stay plain text
- [X] T021 [P] Run full verification `./gradlew :app:testDebugUnitTest :app:assembleDebug`;
  ensure zero test failures and no new compiler warnings in changed files; fix all affected files
- [X] T022 Execute the remaining manual validation scenarios in
  `specs/006-chat-markdown-rendering/quickstart.md` §3.1–§3.3 on the emulator (heading/bold/lists/
  code/quote/streaming/stop/history) and record/fix any visual defects; confirm SC-001~SC-010 coverage
- [X] T023 [P] Final cleanup/review: remove unused helpers/imports, confirm `ChatScreen.kt`
  `MessageBubble` layout/status/retry behavior unchanged and `MarkdownContent` stays focused;
  update `spec.md`/`plan.md`/`tasks.md` in the same change if behavior differs from approved design

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: T001 first; no code changes.
- **Foundational (Phase 2)**: T002~T005; blocks all user stories. T002/T003 tests can run in parallel;
  T003 depends on T002? no — T003 independent test files; T004 depends on T002; T005 depends on T003.
- **US1 (Phase 3)**: depends on Foundational complete; T006 test first; T007 depends on T006;
  T008 depends on T007 (and T004/T005); T009 depends on T007/T008.
- **US2 (Phase 4)**: depends on Foundational + US1 (extends parser/renderer); T010 test first;
  T011 depends on T010; T012 depends on T011; T013 depends on T011/T012.
- **US3 (Phase 5)**: depends on Foundational + US1 + US2 (parser supports all syntax); T014 test
  first; T015 depends on T014; T016 depends on T015.
- **US4 (Phase 6)**: depends on US1/T008 renderer; T017 test first; T018 depends on T017; T019
  depends on T018.
- **Polish (Phase 7)**: T020/T021/T023 can run after US4; T022 after T021 (manual validation).
- **Note**: T004/T005 (foundation) can be implemented in parallel after T002/T003 respectively.

### User Story Completion Order

```text
Foundational (T002–T005)
        │
        ▼
US1 P1 (T006–T009) ← MVP
        │
        ├──────────────► US2 P2 (T010–T013) ──┐
        │                                     │
        └──────────────► US3 P2 (T014–T016) ──┼──► US4 P3 (T017–T019) ──► Polish (T020–T023)
```

### Parallel Execution Examples

- **Foundational**: T002 (`ThemeTokensTest`) and T003 (`MarkdownParserTest`/`MarkdownRenderModelTest`
  base cases) author in parallel; T004 (theme files) and T005 (AST/parser/render model files) touch
  different files and can proceed in parallel.
- **US1/US2/US3/US4**: tests for each story touch shared test files, so edit tests sequentially or
  coordinate; implementation files `MarkdownParser.kt`/`MarkdownRenderModel.kt`/`MarkdownContent.kt`
  are shared across stories and should be updated sequentially by story order.
- **Polish**: T020/T021/T023 touch different concerns and can run in parallel; T022 after T021.

## Implementation Strategy

- **MVP first**: complete Setup + Foundational + US1 (T001–T009) to deliver Markdown headings
  (bold blue, no `#`) and inline `**bold**`/`*italic*`/`~~strike~~` rendering in AI messages with
  user plain text unchanged; stop and validate before US2.
- **Incremental delivery**: add US2 block structures → US3 streaming hardening → US4 theme/font/
  history consistency → Polish. Each story has failing JVM tests first and a validation checkpoint.
- **Testing first**: per constitution v2.0.0, write failing JVM unit tests before implementation;
  keep all existing JVM tests green as regression gates; verify UI visuals manually on emulator per
  `quickstart.md`. No device-side automated tests are added or run.
- **Compatibility**: no dependency/schema/network changes; raw message content untouched; no new
  background threads or network access.
