package com.specktest.chat.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class ComposerActionTest {

    private fun state(
        input: String = "",
        generating: Boolean = false,
        compacting: Boolean = false,
        conversationId: Long? = 1L,
    ) = ChatUiState(
        conversationId = conversationId,
        inputText = input,
        isGenerating = generating,
        isCompacting = compacting,
        isLoaded = true,
    )

    @Test
    fun `empty or blank input is disabled send`() {
        assertEquals(ComposerAction.SEND_DISABLED, composerAction(state()))
        assertEquals(ComposerAction.SEND_DISABLED, composerAction(state(input = "   ")))
    }

    @Test
    fun `valid input enables send`() {
        assertEquals(ComposerAction.SEND, composerAction(state(input = "你好")))
    }

    @Test
    fun `generating shows stop even with draft text`() {
        assertEquals(ComposerAction.STOP, composerAction(state(generating = true)))
        assertEquals(ComposerAction.STOP, composerAction(state(input = "草稿", generating = true)))
    }

    @Test
    fun `compacting shows stop`() {
        assertEquals(ComposerAction.STOP, composerAction(state(compacting = true)))
        assertEquals(ComposerAction.STOP, composerAction(state(input = "x", generating = true, compacting = true)))
    }

    @Test
    fun `no conversation keeps send disabled`() {
        assertEquals(ComposerAction.SEND_DISABLED, composerAction(state(input = "你好", conversationId = null)))
    }

    @Test
    fun `lifecycle returns to disabled after finish when input cleared`() {
        assertEquals(ComposerAction.SEND_DISABLED, composerAction(state()))
        assertEquals(ComposerAction.SEND, composerAction(state(input = "问题")))
        assertEquals(ComposerAction.STOP, composerAction(state(generating = true)))
        assertEquals(ComposerAction.SEND_DISABLED, composerAction(state()))
    }
}
