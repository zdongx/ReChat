package com.specktest.chat.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingPublishTest {

    @Test
    fun `first chunk publishes immediately and opens window`() {
        val window = StreamingPublishWindow(50)

        assertTrue(window.onChunk())
        assertTrue(window.isWindowActive)
        assertFalse(window.hasPendingContent)
    }

    @Test
    fun `chunks inside window coalesce until trailing deadline`() {
        val window = StreamingPublishWindow(50)

        assertTrue(window.onChunk())
        assertFalse(window.onChunk())
        assertFalse(window.onChunk())
        assertTrue(window.hasPendingContent)

        assertEquals(StreamingDeadlineDecision.PUBLISH_TRAILING, window.onWindowDeadline())
        assertFalse(window.hasPendingContent)
        assertTrue(window.isWindowActive)
    }

    @Test
    fun `idle deadline closes window without publishing`() {
        val window = StreamingPublishWindow(50)
        assertTrue(window.onChunk())

        assertEquals(StreamingDeadlineDecision.CLOSE_WINDOW, window.onWindowDeadline())
        assertFalse(window.isWindowActive)
        assertFalse(window.hasPendingContent)
    }

    @Test
    fun `continuous stream publishes once per window without dropping window state`() {
        val window = StreamingPublishWindow(50)
        assertTrue(window.onChunk())

        assertFalse(window.onChunk())
        assertEquals(StreamingDeadlineDecision.PUBLISH_TRAILING, window.onWindowDeadline())
        assertFalse(window.onChunk())
        assertEquals(StreamingDeadlineDecision.PUBLISH_TRAILING, window.onWindowDeadline())
        // No chunk in this window -> close after the idle deadline.
        assertEquals(StreamingDeadlineDecision.CLOSE_WINDOW, window.onWindowDeadline())
        // Next chunk after close publishes immediately again.
        assertTrue(window.onChunk())
    }

    @Test
    fun `reset clears pending state and next chunk leads again`() {
        val window = StreamingPublishWindow(50)
        assertTrue(window.onChunk())
        assertFalse(window.onChunk())

        window.reset()

        assertFalse(window.isWindowActive)
        assertFalse(window.hasPendingContent)
        assertTrue(window.onChunk())
    }
}
