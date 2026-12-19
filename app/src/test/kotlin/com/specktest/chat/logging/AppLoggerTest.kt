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
}
