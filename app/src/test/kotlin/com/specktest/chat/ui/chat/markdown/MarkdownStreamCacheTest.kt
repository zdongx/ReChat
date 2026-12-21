package com.specktest.chat.ui.chat.markdown

import com.specktest.chat.ui.theme.ChatVisualTokens
import com.specktest.chat.ui.theme.buildChatVisualTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownStreamCacheTest {

    private val lightTokens: ChatVisualTokens = buildChatVisualTokens(isDark = false)
    private val darkTokens: ChatVisualTokens = buildChatVisualTokens(isDark = true)

    private fun fullBlocks(source: String, tokens: ChatVisualTokens = lightTokens): List<MarkdownRenderBlock> =
        MarkdownRenderModelBuilder.build(MarkdownParser.parse(source), tokens)

    private fun MarkdownStreamCache.blocksFor(
        source: String,
        tokens: ChatVisualTokens = lightTokens,
    ): List<MarkdownRenderBlock> =
        update(source, tokens).map { it.block }

    private fun assertMatchesFull(source: String, tokens: ChatVisualTokens = lightTokens, cache: MarkdownStreamCache) {
        val actual = cache.blocksFor(source, tokens)
        val expected = fullBlocks(source, tokens)
        assertEquals(
            "blocks mismatch for content='$source'",
            expected.map { it.describe() },
            actual.map { it.describe() },
        )
        assertEquals(
            "span styles mismatch for content='$source'",
            expected.map { it.describeSpans() },
            actual.map { it.describeSpans() },
        )
    }

    @Test
    fun `every prefix renders identically to a full parse and build`() {
        val full = "## 一、整体特点\n\n**偏咸鲜** 与 *清爽* 以及 `code`\n\n- 项目一\n  - 项目二\n\n> 引用 **重点**\n\n```kotlin\n## literal\nval x = 1\n```\n\n---\n\n结尾段落"
        val cache = MarkdownStreamCache()
        for (end in 1..full.length) {
            assertMatchesFull(full.substring(0, end), cache = cache)
        }
    }

    @Test
    fun `stable prefix block and view instances are reused across updates`() {
        val cache = MarkdownStreamCache()
        val v1 = cache.update("## 标题\n\n第一段", lightTokens)
        val v2 = cache.update("## 标题\n\n第一段继续", lightTokens)
        assertSame(v1[0], v2[0])
        assertNotSame(v1[1], v2[1])

        val v3 = cache.update("## 标题\n\n第一段继续\n\n- 项一", lightTokens)
        assertSame(v2[0], v3[0])
        val v4 = cache.update("## 标题\n\n第一段继续\n\n- 项一\n- 项二", lightTokens)
        assertSame(v3[0], v4[0])
        assertSame(v3[1], v4[1])
        assertNotSame(v3[2], v4[2])

        val v5 = cache.update("## 标题\n\n第一段继续\n\n- 项一\n- 项二\n\n尾段", lightTokens)
        val v6 = cache.update("## 标题\n\n第一段继续\n\n- 项一\n- 项二\n\n尾段续写", lightTokens)
        assertSame(v5[0], v6[0])
        assertSame(v5[1], v6[1])
        assertSame(v5[2], v6[2])
        assertSame(v5[2].block, v6[2].block)
        assertNotSame(v5[3], v6[3])
    }

    @Test
    fun `token change rebuilds cache with new colors`() {
        val source = "## 标题\n\n正文 **重点**\n\n- 列表"
        val cache = MarkdownStreamCache()
        val lightViews = cache.update(source, lightTokens)
        val darkViews = cache.update(source, darkTokens)

        assertNotSame(lightViews[0], darkViews[0])
        assertMatchesFull(source, darkTokens, cache)

        val lightHeading = lightViews[0].block as MarkdownRenderBlock.Heading
        val darkHeading = darkViews[0].block as MarkdownRenderBlock.Heading
        assertEquals(lightTokens.markdownHeadingColor, lightHeading.text.spanStyles.first().item.color)
        assertEquals(darkTokens.markdownHeadingColor, darkHeading.text.spanStyles.first().item.color)
        assertTrue(lightHeading.text.spanStyles.first().item.color != darkHeading.text.spanStyles.first().item.color)
    }

    @Test
    fun `open code fence is never a stable boundary and matches full parse while streaming`() {
        val cache = MarkdownStreamCache()
        val partial = "段落\n\n```kotlin\nline one\n\nline two"
        assertMatchesFull(partial, cache = cache)

        val closed = "段落\n\n```kotlin\nline one\n\nline two\n```"
        assertMatchesFull(closed, cache = cache)

        val after = "$closed\n\n下一段"
        assertMatchesFull(after, cache = cache)
    }

    @Test
    fun `stable boundary helper ignores blank lines inside fenced code`() {
        assertEquals(0, findStableBlockBoundary("```\nline1\n\nline2"))
        val closed = "```\nline1\n\nline2\n```\n\n"
        assertEquals(closed.length, findStableBlockBoundary(closed))
        assertEquals("段落\n\n".length, findStableBlockBoundary("段落\n\n```\ncode\n```"))
    }

    @Test
    fun `partial markers produce same output as full parse at every prefix`() {
        val full = "**尚未闭合的加粗\n\n> 引用 `未闭合行内代码\n\n- 列表项 **混合\n\n```\ncode line"
        val cache = MarkdownStreamCache()
        for (end in 1..full.length) {
            assertMatchesFull(full.substring(0, end), cache = cache)
        }
    }

    @Test
    fun `content replacement that removes previous text rebuilds correctly`() {
        val cache = MarkdownStreamCache()
        cache.update("第一段\n\n第二段", lightTokens)
        assertMatchesFull("替换段落", cache = cache)
    }

    @Test
    fun `ten thousand character document matches full parse while streaming`() {
        val full = buildString {
            repeat(220) { index ->
                append("## 标题").append(index).append("\n\n")
                append("**加粗** 与 `code` 以及普通文字内容。\n\n")
                append("- 列表项\n  - 嵌套项\n\n")
                append("```\n# literal\nval v = ").append(index).append("\n```\n\n")
            }
        }
        assertTrue(full.length >= 10_000)
        val cache = MarkdownStreamCache()
        val step = 97
        var end = minOf(step, full.length)
        while (true) {
            assertMatchesFull(full.substring(0, end), cache = cache)
            if (end == full.length) break
            end = minOf(end + step, full.length)
        }
    }

    @Test
    fun `reset clears cache and next update matches full parse`() {
        val cache = MarkdownStreamCache()
        cache.update("## 标题\n\n正文", lightTokens)
        cache.reset()
        assertMatchesFull("## 新标题\n\n新正文", cache = cache)
    }

    private fun MarkdownRenderBlock.describe(): String = when (this) {
        is MarkdownRenderBlock.Heading -> "H$level:${text.text}"
        is MarkdownRenderBlock.Paragraph -> "P:${text.text}"
        is MarkdownRenderBlock.ListBlock -> items.joinToString("|") { "${it.marker}@${it.level}:${it.text.text}" }
        is MarkdownRenderBlock.BlockQuote -> "Q:${blocks.joinToString(";") { it.describe() }}"
        is MarkdownRenderBlock.CodeBlock -> "C:${language}:$code"
        MarkdownRenderBlock.HorizontalRule -> "HR"
    }

    private fun MarkdownRenderBlock.describeSpans(): String = when (this) {
        is MarkdownRenderBlock.Heading -> text.spanStyles.joinToString(";") {
            "${it.start}-${it.end}:${it.item.fontWeight}:${it.item.color}"
        }

        is MarkdownRenderBlock.Paragraph -> text.spanStyles.joinToString(";") {
            "${it.start}-${it.end}:${it.item.fontWeight}:${it.item.fontStyle}:${it.item.textDecoration}:${it.item.color}:${it.item.background}:${it.item.fontFamily}"
        }

        is MarkdownRenderBlock.ListBlock -> items.joinToString(";") { item ->
            item.text.spanStyles.joinToString(",") {
                "${it.start}-${it.end}:${it.item.fontWeight}:${it.item.color}"
            }
        }

        is MarkdownRenderBlock.BlockQuote -> blocks.joinToString(";") { it.describeSpans() }
        is MarkdownRenderBlock.CodeBlock -> "code"
        MarkdownRenderBlock.HorizontalRule -> "hr"
    }
}
