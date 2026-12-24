package com.specktest.chat.domain.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolResultFormatterTest {

    @Test
    fun `content within limit is unchanged`() {
        val result = ToolResultFormatter.truncateContent("short result")
        assertEquals("short result", result.content)
        assertFalse(result.truncated)
    }

    @Test
    fun `content beyond limit is truncated with marker`() {
        val long = "字".repeat(ToolLimits.MAX_TOOL_RESULT_CHARS + 50)
        val result = ToolResultFormatter.truncateContent(long)
        assertTrue(result.truncated)
        assertTrue(result.content.length <= ToolLimits.MAX_TOOL_RESULT_CHARS + 20)
        assertTrue(result.content.endsWith(ToolResultFormatter.TRUNCATED_SUFFIX))
    }

    @Test
    fun `summary collapses whitespace and truncates`() {
        val summary = ToolResultFormatter.summarize("line1\n\n  line2\tline3  ")
        assertEquals("line1 line2 line3", summary)

        val long = "字".repeat(ToolLimits.MAX_TOOL_SUMMARY_CHARS + 10)
        val truncated = ToolResultFormatter.summarize(long)
        assertTrue(truncated.length <= ToolLimits.MAX_TOOL_SUMMARY_CHARS + 1)
        assertTrue(truncated.endsWith("…"))
    }

    @Test
    fun `sources are limited and missing fields are safe`() {
        val sources = (1..8).map { SearchSource("t$it", "https://e.com/$it", "s$it") } +
            SearchSource(" ", " ", "")
        val limited = ToolResultFormatter.limitSources(sources)
        assertEquals(ToolLimits.MAX_SEARCH_RESULTS, limited.size)
        assertEquals("t1", limited.first().title)
    }

    @Test
    fun `model content is wrapped with untrusted data boundary`() {
        val wrapped = ToolResultFormatter.wrapForModel("网页内容")
        assertTrue(wrapped.contains(ToolResultFormatter.UNTRUSTED_PREFIX))
        assertTrue(wrapped.contains("网页内容"))
    }

    @Test
    fun `error message is sanitized and truncated`() {
        val message = ToolResultFormatter.sanitizeErrorMessage("  「错误」  " + "x".repeat(500))
        assertTrue(message.length <= ToolLimits.MAX_ERROR_MESSAGE_CHARS + 1)
        assertFalse(message.startsWith(" "))
    }
}
