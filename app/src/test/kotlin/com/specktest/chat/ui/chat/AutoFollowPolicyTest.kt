package com.specktest.chat.ui.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoFollowPolicyTest {

    @Test
    fun `starts following so content growth requests scroll`() {
        val policy = AutoFollowPolicy()

        assertTrue(policy.following)
        assertTrue(policy.onContentGrew())
    }

    @Test
    fun `user scrolling away pauses following and returning to bottom resumes`() {
        val policy = AutoFollowPolicy()

        policy.onUserScrolled(atBottom = false)
        assertFalse(policy.following)
        assertFalse(policy.onContentGrew())

        policy.onUserScrolled(atBottom = true)
        assertTrue(policy.following)
        assertTrue(policy.onContentGrew())
    }

    @Test
    fun `programmatic scroll and content growth do not change followed state`() {
        val policy = AutoFollowPolicy()
        policy.onUserScrolled(atBottom = false)

        policy.onProgrammaticScroll()
        assertFalse(policy.onContentGrew())
        assertFalse(policy.following)

        policy.onUserScrolled(atBottom = true)
        policy.onProgrammaticScroll()
        assertTrue(policy.onContentGrew())
    }

    @Test
    fun `sending new message or loading session resets following`() {
        val policy = AutoFollowPolicy()
        policy.onUserScrolled(atBottom = false)
        policy.onNewMessageSent()
        assertTrue(policy.following)

        policy.onUserScrolled(atBottom = false)
        policy.onSessionLoaded()
        assertTrue(policy.following)

        policy.onUserScrolled(atBottom = false)
        policy.reset()
        assertTrue(policy.following)
    }

    @Test
    fun `bottom threshold treats distance within threshold as at bottom`() {
        assertTrue(isNearBottom(0f, 24f))
        assertTrue(isNearBottom(24f, 24f))
        assertFalse(isNearBottom(24.5f, 24f))
        assertFalse(isNearBottom(100f, 24f))
    }
}
