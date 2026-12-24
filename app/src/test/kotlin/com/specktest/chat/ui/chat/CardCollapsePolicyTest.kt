package com.specktest.chat.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardCollapsePolicyTest {

    @Test
    fun `cards default to collapsed`() {
        assertFalse(CardCollapsePolicy.DEFAULT_EXPANDED)
    }

    @Test
    fun `toggle flips collapsed and expanded states both ways`() {
        assertTrue(CardCollapsePolicy.toggled(false))
        assertFalse(CardCollapsePolicy.toggled(true))
    }

    @Test
    fun `content updates preserve current collapsed or expanded state`() {
        assertFalse(CardCollapsePolicy.afterContentUpdate(false))
        assertTrue(CardCollapsePolicy.afterContentUpdate(true))
        assertEquals(false, CardCollapsePolicy.afterContentUpdate(CardCollapsePolicy.DEFAULT_EXPANDED))
    }
}
