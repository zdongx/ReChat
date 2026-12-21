package com.specktest.chat.logging

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLoggerTest {

    @Test
    fun `formatted logs never include message content or api key`() {
        val formatted = RedactingLogger.format(
            name = "stream_failed",
            fields = mapOf(
                "conversationId" to 7L,
                "messageId" to 9L,
                "content" to "用户私密对话内容",
                "apiKey" to "sk-secret-key",
                "Authorization" to "Bearer sk-secret-key",
                "errorType" to "Timeout",
            ),
        )

        assertTrue(formatted.contains("conversationId=7"))
        assertTrue(formatted.contains("messageId=9"))
        assertTrue(formatted.contains("errorType=Timeout"))
        assertFalse(formatted.contains("用户私密对话内容"))
        assertFalse(formatted.contains("sk-secret-key"))
        assertFalse(formatted.contains("Authorization"))
    }

    @Test
    fun `unknown fields are dropped`() {
        val formatted = RedactingLogger.format(
            name = "event",
            fields = mapOf("anythingElse" to "sensitive"),
        )
        assertFalse(formatted.contains("sensitive"))
        assertTrue(formatted.contains("anythingElse").not())
    }

    @Test
    fun `stream render summary metadata is allowed without leaking content`() {
        val formatted = RedactingLogger.format(
            name = "stream_render_summary",
            fields = mapOf(
                "chunkCount" to 12,
                "updateCount" to 4,
                "durationMs" to 1500,
                "phase" to "completed",
                "errorType" to "Timeout",
                "content" to "用户原文",
            ),
        )
        assertTrue(formatted.contains("event=stream_render_summary"))
        assertTrue(formatted.contains("chunkCount=12"))
        assertTrue(formatted.contains("updateCount=4"))
        assertTrue(formatted.contains("durationMs=1500"))
        assertTrue(formatted.contains("phase=completed"))
        assertTrue(formatted.contains("errorType=Timeout"))
        assertFalse(formatted.contains("用户原文"))
    }

    @Test
    fun `context metadata keys are allowed but content-like keys are still dropped`() {
        val formatted = RedactingLogger.format(
            name = "compaction_completed",
            fields = mapOf(
                "conversationId" to 7L,
                "messageCount" to 12,
                "coveredCount" to 3,
                "chunkCount" to 2,
                "usagePercent" to 42,
                "fallback" to true,
                "phase" to "auto",
                "content" to "用户原文",
                "summary" to "摘要正文",
                "prompt" to "提示词",
                "apiKey" to "sk-secret",
            ),
        )
        assertTrue(formatted.contains("event=compaction_completed"))
        assertTrue(formatted.contains("messageCount=12"))
        assertTrue(formatted.contains("coveredCount=3"))
        assertTrue(formatted.contains("chunkCount=2"))
        assertTrue(formatted.contains("usagePercent=42"))
        assertTrue(formatted.contains("fallback=true"))
        assertTrue(formatted.contains("phase=auto"))
        assertFalse(formatted.contains("用户原文"))
        assertFalse(formatted.contains("摘要正文"))
        assertFalse(formatted.contains("提示词"))
        assertFalse(formatted.contains("sk-secret"))
    }
}
