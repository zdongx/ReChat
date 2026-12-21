package com.specktest.chat.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawerExitTransitionTest {

    @Test
    fun `duration stays inside the required 200 to 300 millisecond range`() {
        assertTrue(DrawerExitTransition.DURATION_MILLIS in 200..300)
        assertEquals(220, DrawerExitTransition.DURATION_MILLIS)
    }

    @Test
    fun `panel starts in place when open and exits fully to the left when closed`() {
        assertEquals(0f, DrawerExitTransition.panelTranslationFraction(1f), 0.0001f)
        assertEquals(-1f, DrawerExitTransition.panelTranslationFraction(0f), 0.0001f)
        assertEquals(-0.5f, DrawerExitTransition.panelTranslationFraction(0.5f), 0.0001f)
    }

    @Test
    fun `panel translation is always non-positive and monotonic with progress`() {
        var previous = Float.NEGATIVE_INFINITY
        for (step in 0..100) {
            val progress = step / 100f
            val fraction = DrawerExitTransition.panelTranslationFraction(progress)
            assertTrue("fraction must only move left", fraction <= 0f)
            assertTrue("fraction must increase with progress", fraction >= previous)
            previous = fraction
        }
    }

    @Test
    fun `scrim alpha follows progress from transparent at closed to opaque at open`() {
        assertEquals(0f, DrawerExitTransition.scrimAlpha(0f), 0.0001f)
        assertEquals(1f, DrawerExitTransition.scrimAlpha(1f), 0.0001f)
        assertEquals(0.25f, DrawerExitTransition.scrimAlpha(0.25f), 0.0001f)

        var previous = Float.NEGATIVE_INFINITY
        for (step in 0..100) {
            val alpha = DrawerExitTransition.scrimAlpha(step / 100f)
            assertTrue(alpha in 0f..1f)
            assertTrue(alpha >= previous)
            previous = alpha
        }
    }

    @Test
    fun `out of range progress values are clamped`() {
        assertEquals(0f, DrawerExitTransition.panelTranslationFraction(2f), 0.0001f)
        assertEquals(-1f, DrawerExitTransition.panelTranslationFraction(-2f), 0.0001f)
        assertEquals(1f, DrawerExitTransition.scrimAlpha(5f), 0.0001f)
        assertEquals(0f, DrawerExitTransition.scrimAlpha(-5f), 0.0001f)
    }

    @Test
    fun `not a number progress is treated as fully closed`() {
        assertEquals(-1f, DrawerExitTransition.panelTranslationFraction(Float.NaN), 0.0001f)
        assertEquals(0f, DrawerExitTransition.scrimAlpha(Float.NaN), 0.0001f)
    }

    @Test
    fun `should animate mirrors the system animation setting`() {
        assertTrue(DrawerExitTransition.shouldAnimate(animationsEnabled = true))
        assertFalse(DrawerExitTransition.shouldAnimate(animationsEnabled = false))
    }

    @Test
    fun `repeated calls are deterministic and side effect free`() {
        repeat(5) {
            assertEquals(-0.75f, DrawerExitTransition.panelTranslationFraction(0.25f), 0.0001f)
            assertEquals(0.6f, DrawerExitTransition.scrimAlpha(0.6f), 0.0001f)
            assertTrue(DrawerExitTransition.shouldAnimate(true))
        }
    }
}
