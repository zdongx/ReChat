package com.specktest.chat.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SuggestedPromptsTest {

    @Test
    fun `defaults provide at least three distinct non blank short prompts`() {
        val prompts = SuggestedPrompts.defaults
        assertTrue(prompts.size >= 3)
        assertEquals(prompts.size, prompts.toSet().size)
        assertTrue(prompts.all { it.isNotBlank() && it.length <= 30 })
    }

    @Test
    fun `welcome only shows when loaded and no messages`() {
        assertTrue(shouldShowWelcome(isLoaded = true, messageCount = 0))
        assertFalse(shouldShowWelcome(isLoaded = false, messageCount = 0))
        assertFalse(shouldShowWelcome(isLoaded = true, messageCount = 1))
        assertFalse(shouldShowWelcome(isLoaded = false, messageCount = 3))
    }
}
