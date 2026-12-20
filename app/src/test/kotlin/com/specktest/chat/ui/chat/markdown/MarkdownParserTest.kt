package com.specktest.chat.ui.chat.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {

    private fun blocks(source: String): List<MarkdownBlock> = MarkdownParser.parse(source).blocks

    private fun textOf(inlines: List<MarkdownInline>): String = buildString {
        fun append(nodes: List<MarkdownInline>) {
            for (node in nodes) {
                when (node) {
                    is MarkdownInline.Text -> append(node.text)
                    MarkdownInline.LineBreak -> append('\n')
                    is MarkdownInline.Emphasis -> append(node.children)
                    is MarkdownInline.InlineCode -> append(node.code)
                    is MarkdownInline.Link -> append(node.label)
                }
            }
        }
        append(inlines)
    }

    private fun inlineText(source: String): String {
        val paragraphs = blocks(source).filterIsInstance<MarkdownBlock.Paragraph>()
        return paragraphs.joinToString("\n") { textOf(it.content) }
    }

    // Foundational

    @Test
    fun `empty input parses to empty document`() {
        assertTrue(MarkdownParser.parse("").blocks.isEmpty())
    }

    @Test
    fun `plain text parses into paragraph and preserves characters`() {
        val result = blocks("hello world")
        assertEquals(1, result.size)
        val paragraph = result.single() as MarkdownBlock.Paragraph
        assertEquals(listOf<MarkdownInline>(MarkdownInline.Text("hello world")), paragraph.content)
    }

    @Test
    fun `paragraph line breaks produce line break nodes`() {
        val paragraph = blocks("line1\nline2").single() as MarkdownBlock.Paragraph
        assertEquals(
            listOf(
                MarkdownInline.Text("line1"),
                MarkdownInline.LineBreak,
                MarkdownInline.Text("line2"),
            ),
            paragraph.content,
        )
    }

    @Test
    fun `blank lines separate paragraphs`() {
        val result = blocks("first\n\nsecond")
        assertEquals(2, result.size)
        assertEquals("first", textOf((result[0] as MarkdownBlock.Paragraph).content))
        assertEquals("second", textOf((result[1] as MarkdownBlock.Paragraph).content))
    }

    @Test
    fun `unknown html and image syntax stay plain text without link nodes`() {
        val inline = inlineText("<b>raw</b> and ![alt](https://example.com/x.png)")
        assertTrue(inline.contains("<b>raw</b>"))
        assertTrue(inline.contains("![alt](https://example.com/x.png)"))
        val paragraph = blocks("<b>raw</b> and ![alt](https://example.com/x.png)").single() as MarkdownBlock.Paragraph
        assertTrue(paragraph.content.none { it is MarkdownInline.Link })
    }

    @Test
    fun `long input parses and builds deterministically`() {
        val longPlain = "a".repeat(10_000)
        val document = MarkdownParser.parse(longPlain)
        val paragraph = document.blocks.single() as MarkdownBlock.Paragraph
        assertEquals(longPlain, textOf(paragraph.content))

        val markdown = buildString {
            repeat(200) { index ->
                append("## 标题").append(index).append("\n\n")
                append("**加粗").append(index).append("** 与 *斜体* 和 `code`\n\n")
                append("- 列表项").append(index).append("\n")
                append("  - 嵌套项\n\n")
                append("```\n# 代码 **原样**\n```\n\n")
            }
        }
        val parsed = MarkdownParser.parse(markdown)
        assertTrue(parsed.blocks.isNotEmpty())
        assertFalse(parsed.blocks.any { it is MarkdownBlock.Paragraph && textOf(it.content).isEmpty() })
    }

    // US1: headings and inline emphasis

    @Test
    fun `heading levels one through six are parsed`() {
        val source = (1..6).joinToString("\n") { "${"#".repeat(it)} 标题$it" }
        val result = blocks(source)
        assertEquals(6, result.size)
        result.forEachIndexed { index, block ->
            val heading = block as MarkdownBlock.Heading
            assertEquals(index + 1, heading.level)
            assertEquals("标题${index + 1}", textOf(heading.content))
        }
    }

    @Test
    fun `heading with chinese title hides markers and supports inline emphasis`() {
        val heading = blocks("## 一、整体特点").single() as MarkdownBlock.Heading
        assertEquals(2, heading.level)
        assertEquals("一、整体特点", textOf(heading.content))

        val withInline = blocks("## **重点**说明").single() as MarkdownBlock.Heading
        assertEquals(2, withInline.level)
        assertEquals(
            listOf(
                MarkdownInline.Emphasis(children = listOf(MarkdownInline.Text("重点")), bold = true),
                MarkdownInline.Text("说明"),
            ),
            withInline.content,
        )
    }

    @Test
    fun `heading closing hashes are removed and non-heading hashes stay text`() {
        assertEquals("Title", textOf((blocks("## Title ##").single() as MarkdownBlock.Heading).content))
        assertEquals("C#", textOf((blocks("# C#").single() as MarkdownBlock.Heading).content))
        val nonHeading = blocks("##标题").single() as MarkdownBlock.Paragraph
        assertEquals("##标题", textOf(nonHeading.content))
        val csharp = blocks("C# 语言").single() as MarkdownBlock.Paragraph
        assertEquals("C# 语言", textOf(csharp.content))
    }

    @Test
    fun `bold italic bold italic and strikethrough emphasis parse`() {
        val paragraph = blocks("**偏咸鲜** *斜体* ***组合*** ~~删除~~").single() as MarkdownBlock.Paragraph
        val inlines = paragraph.content
        val bold = inlines[0] as MarkdownInline.Emphasis
        assertTrue(bold.bold)
        assertFalse(bold.italic)
        assertEquals("偏咸鲜", textOf(bold.children))
        assertEquals(MarkdownInline.Text(" "), inlines[1])
        val italic = inlines[2] as MarkdownInline.Emphasis
        assertTrue(italic.italic)
        assertFalse(italic.bold)
        assertEquals("斜体", textOf(italic.children))
        val both = inlines[4] as MarkdownInline.Emphasis
        assertTrue(both.bold)
        assertTrue(both.italic)
        assertEquals("组合", textOf(both.children))
        val strike = inlines[6] as MarkdownInline.Emphasis
        assertTrue(strike.strikethrough)
        assertEquals("删除", textOf(strike.children))
        assertEquals("偏咸鲜 斜体 组合 删除", textOf(inlines))
    }

    @Test
    fun `underscore emphasis ignores intraword underscores and supports alt delimiters`() {
        assertEquals("snake_case", textOf((blocks("snake_case").single() as MarkdownBlock.Paragraph).content))
        val bold = blocks("__粗体__").single() as MarkdownBlock.Paragraph
        val emphasis = bold.content.single() as MarkdownInline.Emphasis
        assertTrue(emphasis.bold)
        assertEquals("粗体", textOf(emphasis.children))

        val italic = blocks("_斜体_").single() as MarkdownBlock.Paragraph
        assertTrue((italic.content.single() as MarkdownInline.Emphasis).italic)
    }

    @Test
    fun `escaped markers become literal and unmatched markers preserve text`() {
        assertEquals("*literal*", inlineText("\\*literal\\*"))
        assertEquals("**未闭合", inlineText("**未闭合"))
        assertEquals("*斜体未闭合", inlineText("*斜体未闭合"))
        assertEquals("~~删除未闭合", inlineText("~~删除未闭合"))
        assertEquals("a_b_c", inlineText("a_b_c"))
    }

    @Test
    fun `nested mixed emphasis keeps all characters`() {
        val parsed = blocks("**加粗 *斜体***").single() as MarkdownBlock.Paragraph
        val visible = textOf(parsed.content)
        assertTrue(visible.contains("加粗"))
        assertTrue(visible.contains("斜体"))
        assertTrue(visible.contains("斜"))
    }

    @Test
    fun `stream prefix unclosed bold displays literal then closes`() {
        val partial = blocks("**偏").single() as MarkdownBlock.Paragraph
        assertEquals("**偏", textOf(partial.content))
        val complete = blocks("**偏咸鲜**").single() as MarkdownBlock.Paragraph
        val emphasis = complete.content.single() as MarkdownInline.Emphasis
        assertTrue(emphasis.bold)
        assertEquals("偏咸鲜", textOf(emphasis.children))
    }

    // US2: block structures and inline code/link

    @Test
    fun `unordered ordered and nested list markers parse with levels`() {
        val source = "- 一\n- 二\n  - 嵌套\n1. 甲\n2. 乙"
        val list = blocks(source).single() as MarkdownBlock.ListBlock
        assertEquals(5, list.items.size)
        assertEquals(listOf(false, false, false, true, true), list.items.map { it.ordered })
        assertEquals(listOf(1, 1, 2, 1, 1), list.items.map { it.level })
        assertEquals(listOf(null, null, null, 1, 2), list.items.map { it.number })
        assertEquals(listOf("一", "二", "嵌套", "甲", "乙"), list.items.map { textOf(it.content) })
        assertEquals("${list.items[3].number}. ${textOf(list.items[3].content)}", "1. 甲")
    }

    @Test
    fun `list continuation lines are preserved`() {
        val source = "- 第一行\n  续行内容\n- 第二项"
        val list = blocks(source).single() as MarkdownBlock.ListBlock
        assertEquals(2, list.items.size)
        assertEquals("第一行\n续行内容", textOf(list.items[0].content))
        assertEquals("第二项", textOf(list.items[1].content))
    }

    @Test
    fun `blank line ends list and following paragraph is parsed`() {
        val result = blocks("- 项\n\n普通段落")
        assertEquals(2, result.size)
        assertTrue(result[0] is MarkdownBlock.ListBlock)
        val paragraph = result[1] as MarkdownBlock.Paragraph
        assertEquals("普通段落", textOf(paragraph.content))
    }

    @Test
    fun `blockquote strips markers and parses inline formatting`() {
        val quote = blocks("> 引用 **重点**\n> 第二行").single() as MarkdownBlock.BlockQuote
        val paragraph = quote.blocks.single() as MarkdownBlock.Paragraph
        assertEquals("引用 重点\n第二行", textOf(paragraph.content))
        val emphasis = paragraph.content.filterIsInstance<MarkdownInline.Emphasis>().single()
        assertTrue(emphasis.bold)
        assertEquals("重点", textOf(emphasis.children))
    }

    @Test
    fun `nested blockquote is parsed recursively`() {
        val outer = blocks("> > 内层").single() as MarkdownBlock.BlockQuote
        val inner = outer.blocks.single() as MarkdownBlock.BlockQuote
        val paragraph = inner.blocks.single() as MarkdownBlock.Paragraph
        assertEquals("内层", textOf(paragraph.content))
    }

    @Test
    fun `fenced code block preserves literal markdown and language`() {
        val source = "```kotlin\n## x **y**\n- item\n```"
        val code = blocks(source).single() as MarkdownBlock.CodeBlock
        assertEquals("kotlin", code.language)
        assertEquals("## x **y**\n- item", code.code)
    }

    @Test
    fun `unclosed fenced code block extends to end of input`() {
        val code = blocks("```\n# 标题\n**未闭合").single() as MarkdownBlock.CodeBlock
        assertEquals(null, code.language)
        assertEquals("# 标题\n**未闭合", code.code)
    }

    @Test
    fun `inline code keeps literal content and hides backticks`() {
        val paragraph = blocks("use `code` now").single() as MarkdownBlock.Paragraph
        assertEquals(
            listOf(
                MarkdownInline.Text("use "),
                MarkdownInline.InlineCode("code"),
                MarkdownInline.Text(" now"),
            ),
            paragraph.content,
        )
        assertEquals("`co", inlineText("`co"))
    }

    @Test
    fun `horizontal rule takes precedence over list marker`() {
        assertEquals(listOf(MarkdownBlock.HorizontalRule), blocks("---"))
        assertEquals(listOf(MarkdownBlock.HorizontalRule), blocks("* * *"))
        assertEquals(listOf(MarkdownBlock.HorizontalRule), blocks("___"))
    }

    @Test
    fun `links parse label and destination`() {
        val paragraph = blocks("[文字](https://example.com)").single() as MarkdownBlock.Paragraph
        val link = paragraph.content.single() as MarkdownInline.Link
        assertEquals("https://example.com", link.destination)
        assertEquals(listOf(MarkdownInline.Text("文字")), link.label)
        assertEquals("文字", textOf(paragraph.content))
    }

    @Test
    fun `invalid links remain literal text`() {
        assertEquals("[文字] (url)", inlineText("[文字] (url)"))
        assertEquals("[文字]()", inlineText("[文字]()"))
        assertEquals("[文字]", inlineText("[文字]"))
    }

    // US3: streaming and determinism

    @Test
    fun `streaming prefixes never throw and final parse matches complete input`() {
        val full = "## 标题\n\n**加粗** 与 `code` 和 ~~删除~~\n\n- 项一\n  - 子项\n\n> 引用 **重点**\n\n```kotlin\n## 代码 **原样**\n```\n\n[链接](https://example.com)"
        for (end in 1..full.length) {
            val prefix = full.substring(0, end)
            val document = MarkdownParser.parse(prefix)
            assertNotNull(document)
        }
        val expected = MarkdownParser.parse(full)
        assertEquals(expected, MarkdownParser.parse(full))
        assertEquals(
            expected,
            MarkdownParser.parse(full.substring(0, full.length)),
        )
    }

    @Test
    fun `streaming content prefixes preserve arriving text`() {
        val prefixes = listOf("##", "## ", "## 一", "## 一、整体", "**", "**偏", "**偏咸鲜", "**偏咸鲜**")
        val visibleTexts = prefixes.map { prefix ->
            blocks(prefix).sumOf { block ->
                when (block) {
                    is MarkdownBlock.Heading -> textOf(block.content).length
                    is MarkdownBlock.Paragraph -> textOf(block.content).length
                    else -> 0
                }
            }
        }
        assertEquals(3, visibleTexts.last())
        assertTrue(visibleTexts[5] >= 2) // "**偏" keeps the arriving text
        val renderedFinal = blocks("**偏咸鲜**").single() as MarkdownBlock.Paragraph
        assertEquals("偏咸鲜", textOf(renderedFinal.content))
    }

    @Test
    fun `repeated parsing of same content is deterministic`() {
        val source = "# 标题\n\n**加粗** 与 *斜体*\n\n- 列表\n\n> 引用\n\n```\ncode\n```"
        val first = MarkdownParser.parse(source)
        val second = MarkdownParser.parse(source)
        assertEquals(first, second)
    }
}
