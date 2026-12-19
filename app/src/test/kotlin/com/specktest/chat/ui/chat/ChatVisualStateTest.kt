package com.specktest.chat.ui.chat

import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatVisualStateTest {

    private fun assistantMessage(
        content: String,
        status: MessageStatus?,
        canRetry: Boolean = status?.isRetryable == true,
    ) = MessageUiModel(
        id = 10L,
        role = MessageRole.ASSISTANT,
        content = content,
        status = status,
        canRetry = canRetry,
    )

    @Test
    fun `generating assistant message with empty content is SENDING`() {
        assertEquals(
            MessageVisualState.SENDING,
            assistantMessage("", MessageStatus.GENERATING).visualState(),
        )
    }

    @Test
    fun `generating assistant message with content is STREAMING`() {
        assertEquals(
            MessageVisualState.STREAMING,
            assistantMessage("部分回复", MessageStatus.GENERATING).visualState(),
        )
    }

    @Test
    fun `completed assistant message maps to COMPLETED`() {
        assertEquals(
            MessageVisualState.COMPLETED,
            assistantMessage("完整回复", MessageStatus.COMPLETED).visualState(),
        )
    }

    @Test
    fun `stopped assistant message maps to STOPPED`() {
        assertEquals(
            MessageVisualState.STOPPED,
            assistantMessage("已保留", MessageStatus.STOPPED).visualState(),
        )
    }

    @Test
    fun `failed assistant message maps to FAILED`() {
        assertEquals(
            MessageVisualState.FAILED,
            assistantMessage("失败前内容", MessageStatus.FAILED).visualState(),
        )
    }

    @Test
    fun `interrupted assistant message maps to INTERRUPTED`() {
        assertEquals(
            MessageVisualState.INTERRUPTED,
            assistantMessage("中断前内容", MessageStatus.INTERRUPTED).visualState(),
        )
    }

    @Test
    fun `user messages and status-less messages have no assistant visual state`() {
        val userMessage = MessageUiModel(
            id = 1L,
            role = MessageRole.USER,
            content = "你好",
            status = null,
            canRetry = false,
        )
        assertNull(userMessage.visualState())
        assertNull(assistantMessage("", null).visualState())
    }
}
