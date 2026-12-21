package com.specktest.chat.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextCapsuleLogicTest {

    @Test
    fun `progress is clamped between zero and one`() {
        assertEquals(0f, contextProgress(0), 0.0001f)
        assertEquals(0.04f, contextProgress(4), 0.0001f)
        assertEquals(1f, contextProgress(100), 0.0001f)
        assertEquals(1f, contextProgress(130), 0.0001f)
        assertEquals(0f, contextProgress(-5), 0.0001f)
    }

    @Test
    fun `near limit starts at eighty percent`() {
        assertFalse(isContextNearLimit(0))
        assertFalse(isContextNearLimit(79))
        assertTrue(isContextNearLimit(80))
        assertTrue(isContextNearLimit(100))
    }

    @Test
    fun `labels follow context status`() {
        assertEquals("上下文 4%", contextCapsuleLabel(ContextStatus.NORMAL, 4))
        assertEquals("正在整理上下文…", contextCapsuleLabel(ContextStatus.COMPACTING, 40))
        assertEquals("上下文已压缩 · 18%", contextCapsuleLabel(ContextStatus.COMPACTED, 18))
    }
}
