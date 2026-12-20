package com.specktest.chat.ui.chat.markdown

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.ui.theme.ChatVisualTokens
import com.specktest.chat.ui.theme.buildChatVisualTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownRenderModelTest {

    private val lightTokens: ChatVisualTokens = buildChatVisualTokens(lightColorScheme(), isDark = false)
    private val darkTokens: ChatVisualTokens = buildChatVisualTokens(darkColorScheme(), isDark = true)

    private fun render(
        source: String,
        tokens: ChatVisualTokens = lightTokens,
    ): List<MarkdownRenderBlock> =
        MarkdownRenderModelBuilder.build(MarkdownParser.parse(source), tokens)

    private fun spansOverText(annotated: AnnotatedString, text: String): List<SpanStyle> {
        val start = annotated.text.indexOf(text)
        if (start < 0) return emptyList()
        val end = start + text.length
        return annotated.spanStyles
            .filter { it.start < it.end && it.start <= start && it.end >= end }
            .map { it.item }
    }

    private fun AnnotatedString.styleFor(text: String): SpanStyle? =
        spansOverText(this, text).lastOrNull()

    // Foundational

    @Test
    fun `plain text renders to paragraph preserving all characters`() {
        val blocks = render("plain history 消息")
        val paragraph = blocks.single() as MarkdownRenderBlock.Paragraph
        assertEquals("plain history 消息", paragraph.text.text)
        assertTrue(spansOverText(paragraph.text, "plain history 消息").any { it.color == lightTokens.aiBubbleContent })
        assertTrue(MarkdownSemanticStyle.BODY in MarkdownSemanticStyle.entries)
    }

    @Test
    fun `plain text with line break preserves newline`() {
        val paragraph = render("line1\nline2").single() as MarkdownRenderBlock.Paragraph
        assertEquals("line1\nline2", paragraph.text.text)
    }

    @Test
    fun `render model is deterministic for same input and tokens`() {
        val source = "## 标题\n\n**加粗** 与 *斜体*\n\n- 项一\n  - 项二\n\n> 引用\n\n```\ncode\n```"
        val first = render(source)
        val second = render(source)
        assertEquals(first.map { it.textDescription() }, second.map { it.textDescription() })
        assertEquals(first.map { it.spanDescription() }, second.map { it.spanDescription() })
    }

    // US1: headings and inline emphasis

    @Test
    fun `heading renders bold with blue heading color and no hash markers`() {
        val heading = render("## 一、整体特点").single() as MarkdownRenderBlock.Heading
        assertEquals(2, heading.level)
        assertEquals("一、整体特点", heading.text.text)
        assertFalse(heading.text.text.contains("#"))
        assertEquals(MarkdownSemanticStyle.HEADING, heading.semanticStyle)
        val style = heading.text.spanStyles.first { it.start == 0 && it.end == heading.text.length }.item
        assertEquals(FontWeight.Bold, style.fontWeight)
        assertEquals(lightTokens.markdownHeadingColor, style.color)
    }

    @Test
    fun `all six heading levels are preserved and styled`() {
        val source = (1..6).joinToString("\n") { "${"#".repeat(it)} H$it" }
        val blocks = render(source).filterIsInstance<MarkdownRenderBlock.Heading>()
        assertEquals((1..6).toList(), blocks.map { it.level })
        blocks.forEach { heading ->
            assertEquals(FontWeight.Bold, heading.text.spanStyles.first().item.fontWeight)
            assertEquals(lightTokens.markdownHeadingColor, heading.text.spanStyles.first().item.color)
        }
    }

    @Test
    fun `heading inline emphasis keeps heading blue and bold with italic span`() {
        val heading = render("## **重点**说明").single() as MarkdownRenderBlock.Heading
        assertEquals("重点说明", heading.text.text)
        assertFalse(heading.text.text.contains("**"))
        val base = heading.text.spanStyles.first { it.start == 0 && it.end == heading.text.length }.item
        assertEquals(lightTokens.markdownHeadingColor, base.color)
        assertEquals(FontWeight.Bold, base.fontWeight)
        val emphasis = heading.text.styleFor("重点")
        assertEquals(FontWeight.Bold, emphasis?.fontWeight)
    }

    @Test
    fun `inline emphasis produces bold italic and strikethrough spans without markers`() {
        val paragraph = render("**偏咸鲜** *斜体* ***组合*** ~~删除~~").single() as MarkdownRenderBlock.Paragraph
        assertEquals("偏咸鲜 斜体 组合 删除", paragraph.text.text)
        assertFalse(paragraph.text.text.contains("*"))
        assertFalse(paragraph.text.text.contains("~"))
        assertEquals(FontWeight.Bold, paragraph.text.styleFor("偏咸鲜")?.fontWeight)
        assertEquals(FontStyle.Italic, paragraph.text.styleFor("斜体")?.fontStyle)
        val combined = paragraph.text.styleFor("组合")
        assertEquals(FontWeight.Bold, combined?.fontWeight)
        assertEquals(FontStyle.Italic, combined?.fontStyle)
        assertEquals(TextDecoration.LineThrough, paragraph.text.styleFor("删除")?.textDecoration)
    }

    @Test
    fun `escaped and unpaired markers stay literal in rendered text`() {
        val escaped = render("\\*literal\\*").single() as MarkdownRenderBlock.Paragraph
        assertEquals("*literal*", escaped.text.text)
        assertTrue(escaped.text.styleFor("literal")?.fontWeight != FontWeight.Bold)
        val unclosed = render("**未闭合").single() as MarkdownRenderBlock.Paragraph
        assertEquals("**未闭合", unclosed.text.text)
    }

    @Test
    fun `assistant messages render as markdown while user messages do not`() {
        assertTrue(shouldRenderAsMarkdown(MessageRole.ASSISTANT))
        assertFalse(shouldRenderAsMarkdown(MessageRole.USER))
    }

    // US2: blocks

    @Test
    fun `lists render bullets numbers levels and remove original markers`() {
        val list = render("- 一\n- 二\n  - 嵌套\n1. 甲\n2. 乙")
            .single() as MarkdownRenderBlock.ListBlock
        assertEquals(listOf("•", "•", "•", "1.", "2."), list.items.map { it.marker })
        assertEquals(listOf(1, 1, 2, 1, 1), list.items.map { it.level })
        assertEquals(listOf("一", "二", "嵌套", "甲", "乙"), list.items.map { it.text.text })
        assertTrue(list.items.none { it.text.text.startsWith("- ") || it.text.text.startsWith("1. ") })
        assertTrue(MarkdownSemanticStyle.LIST_MARKER in MarkdownSemanticStyle.entries)
    }

    @Test
    fun `list item inline formatting is preserved`() {
        val list = render("- **重点** 与 `code`").single() as MarkdownRenderBlock.ListBlock
        val item = list.items.single()
        assertEquals("重点 与 code", item.text.text)
        assertEquals(FontWeight.Bold, item.text.styleFor("重点")?.fontWeight)
        assertEquals(FontFamily.Monospace, item.text.styleFor("code")?.fontFamily)
    }

    @Test
    fun `blockquote hides markers and renders child blocks`() {
        val quote = render("> 引用 **重点**").single() as MarkdownRenderBlock.BlockQuote
        val paragraph = quote.blocks.single() as MarkdownRenderBlock.Paragraph
        assertEquals("引用 重点", paragraph.text.text)
        assertFalse(paragraph.text.text.contains(">"))
        assertEquals(FontWeight.Bold, paragraph.text.styleFor("重点")?.fontWeight)
        assertTrue(MarkdownSemanticStyle.QUOTE in MarkdownSemanticStyle.entries)
    }

    @Test
    fun `code block preserves literal content and language`() {
        val code = render("```kotlin\n## x **y**\n- item\n```").single() as MarkdownRenderBlock.CodeBlock
        assertEquals("kotlin", code.language)
        assertEquals("## x **y**\n- item", code.code)
        assertTrue(MarkdownSemanticStyle.CODE_BLOCK in MarkdownSemanticStyle.entries)
    }

    @Test
    fun `inline code renders monospace with background and hides backticks`() {
        val paragraph = render("use `code` now").single() as MarkdownRenderBlock.Paragraph
        assertEquals("use code now", paragraph.text.text)
        assertFalse(paragraph.text.text.contains("`"))
        val style = paragraph.text.styleFor("code")
        assertEquals(FontFamily.Monospace, style?.fontFamily)
        assertEquals(lightTokens.markdownInlineCodeBackground, style?.background)
    }

    @Test
    fun `horizontal rule renders as divider without raw characters`() {
        val block = render("---").single()
        assertEquals(MarkdownRenderBlock.HorizontalRule, block)
        assertTrue(MarkdownSemanticStyle.DIVIDER in MarkdownSemanticStyle.entries)
    }

    @Test
    fun `link renders blue underlined label and hides destination syntax`() {
        val paragraph = render("访问 [文字](https://example.com) 完成").single() as MarkdownRenderBlock.Paragraph
        assertEquals("访问 文字 完成", paragraph.text.text)
        assertFalse(paragraph.text.text.contains("https://example.com"))
        assertFalse(paragraph.text.text.contains("["))
        val style = paragraph.text.styleFor("文字")
        assertEquals(lightTokens.markdownLinkColor, style?.color)
        assertEquals(TextDecoration.Underline, style?.textDecoration)
    }

    @Test
    fun `image and html syntax stay plain text with no link styling`() {
        val paragraph = render("<b>raw</b> ![alt](https://example.com/x.png)")
            .single() as MarkdownRenderBlock.Paragraph
        assertTrue(paragraph.text.text.contains("<b>raw</b>"))
        assertTrue(paragraph.text.text.contains("![alt](https://example.com/x.png)"))
        assertTrue(paragraph.text.spanStyles.none { it.item.color == lightTokens.markdownLinkColor })
    }

    @Test
    fun `mixed markdown message renders heading paragraph list code quote divider`() {
        val source = "## 一、整体特点\n\n**偏咸鲜** 与 *清爽*\n\n- 项目一\n- 项目二\n\n> 引用内容\n\n```\n# code\n```\n\n---"
        val blocks = render(source)
        assertTrue(blocks.first() is MarkdownRenderBlock.Heading)
        assertTrue(blocks.any { it is MarkdownRenderBlock.Paragraph })
        assertTrue(blocks.any { it is MarkdownRenderBlock.ListBlock })
        assertTrue(blocks.any { it is MarkdownRenderBlock.BlockQuote })
        assertTrue(blocks.any { it is MarkdownRenderBlock.CodeBlock })
        assertTrue(blocks.last() is MarkdownRenderBlock.HorizontalRule)
    }

    // US3: streaming and long input

    @Test
    fun `streaming prefixes render without exception and final model is stable`() {
        val full = "## 标题\n\n**加粗** 与 `code`\n\n```\n# 原样\n```\n\n- 列表"
        for (end in 1..full.length) {
            val blocks = render(full.substring(0, end))
            assertTrue(blocks.isNotEmpty())
        }
        val finalBlocks = render(full)
        assertEquals(finalBlocks.map { it.textDescription() }, render(full).map { it.textDescription() })
    }

    @Test
    fun `large markdown renders all major blocks without exception`() {
        val source = buildString {
            repeat(100) { index ->
                append("## 标题").append(index).append("\n\n")
                append("**加粗** 与 `code`\n\n")
                append("- 列表项\n  - 嵌套项\n\n")
                append("```\n# literal\n```\n\n")
            }
        }
        val blocks = render(source)
        assertTrue(blocks.isNotEmpty())
        assertEquals(100, blocks.filterIsInstance<MarkdownRenderBlock.Heading>().size)
    }

    // US4: theme and history consistency

    @Test
    fun `light and dark themes change heading color but keep text content identical`() {
        val source = "## 标题\n\n**加粗** 正文"
        val light = render(source, lightTokens)
        val dark = render(source, darkTokens)
        val lightHeading = light.first() as MarkdownRenderBlock.Heading
        val darkHeading = dark.first() as MarkdownRenderBlock.Heading

        assertEquals(lightHeading.text.text, darkHeading.text.text)
        val lightStyle = lightHeading.text.spanStyles.first().item
        val darkStyle = darkHeading.text.spanStyles.first().item
        assertEquals(lightTokens.markdownHeadingColor, lightStyle.color)
        assertEquals(darkTokens.markdownHeadingColor, darkStyle.color)
        assertNotEquals(lightStyle.color, darkStyle.color)
        assertTrue(darkStyle.color!!.blue > darkStyle.color!!.red)

        val lightParagraph = light[1] as MarkdownRenderBlock.Paragraph
        val darkParagraph = dark[1] as MarkdownRenderBlock.Paragraph
        assertEquals(lightParagraph.text.text, darkParagraph.text.text)
        assertEquals(FontWeight.Bold, darkParagraph.text.styleFor("加粗")?.fontWeight)
    }

    @Test
    fun `plain historical message renders identically across repeated calls`() {
        val source = "历史消息内容"
        val first = render(source)
        val second = render(source)
        assertEquals(first.map { it.textDescription() }, second.map { it.textDescription() })
    }

    private fun MarkdownRenderBlock.textDescription(): String = when (this) {
        is MarkdownRenderBlock.Heading -> "H$level:${text.text}"
        is MarkdownRenderBlock.Paragraph -> "P:${text.text}"
        is MarkdownRenderBlock.ListBlock -> items.joinToString("|") { "${it.marker}@${it.level}:${it.text.text}" }
        is MarkdownRenderBlock.BlockQuote -> "Q:${blocks.joinToString(";") { it.textDescription() }}"
        is MarkdownRenderBlock.CodeBlock -> "C:${language}:${code}"
        MarkdownRenderBlock.HorizontalRule -> "HR"
    }

    private fun MarkdownRenderBlock.spanDescription(): String = when (this) {
        is MarkdownRenderBlock.Heading -> text.spanStyles.joinToString(";") {
            "${it.start}-${it.end}:${it.item.fontWeight}:${it.item.color}"
        }

        is MarkdownRenderBlock.Paragraph -> text.spanStyles.joinToString(";") {
            "${it.start}-${it.end}:${it.item.fontWeight}:${it.item.fontStyle}:${it.item.textDecoration}"
        }

        is MarkdownRenderBlock.ListBlock -> items.joinToString(";") { item ->
            item.text.spanStyles.joinToString(",") {
                "${it.start}-${it.end}:${it.item.fontWeight}:${it.item.color}"
            }
        }

        is MarkdownRenderBlock.BlockQuote -> blocks.joinToString(";") { it.spanDescription() }
        is MarkdownRenderBlock.CodeBlock -> "code"
        MarkdownRenderBlock.HorizontalRule -> "hr"
    }
}
