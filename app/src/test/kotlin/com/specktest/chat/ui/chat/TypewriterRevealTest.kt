package com.specktest.chat.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TypewriterRevealTest {

    @Test
    fun `default configuration exposes expected rates`() {
        val reveal = TypewriterReveal()
        assertEquals(15.0, reveal.baseUnitsPerSecond, 0.0001)
        assertEquals(30.0, reveal.maxUnitsPerSecond, 0.0001)
        assertEquals(1.5, reveal.accelerationPerUnit, 0.0001)
        assertEquals(0.5, reveal.drainWindowSeconds, 0.0001)
        assertEquals(12.0, reveal.backlogDeadZoneUnits, 0.0001)
    }

    @Test
    fun `base rate advances smoothly with fractional accumulation at sixty fps`() {
        val reveal = TypewriterReveal(accelerationPerUnit = 0.0)
        var displayed = 0
        repeat(60) {
            displayed = reveal.advance(displayed, 1000, 1.0 / 60.0)
        }
        // Around one second at 15 units/s; allow rounding tolerance.
        assertTrue("displayed=$displayed", displayed in 14..16)

        val fresh = TypewriterReveal(accelerationPerUnit = 0.0)
        var small = 0
        // Half a second at 15/s should reveal about 7 units, not 30 at 1/frame.
        repeat(30) {
            small = fresh.advance(small, 1000, 1.0 / 60.0)
        }
        assertTrue("small=$small", small in 7..8)
    }

    @Test
    fun `backlog accelerates reveal speed`() {
        val reveal = TypewriterReveal()
        val withBacklog = reveal.advance(0, 100, 0.1)
        // backlog 100, dead zone 12 -> effective 88 * 1.5 + 15 = 147 -> capped 30
        // -> 3 units in 0.1s
        assertEquals(3, withBacklog)

        val low = TypewriterReveal()
        // backlog 20 -> effective 8 * 1.5 + 15 = 27 -> 2.7 units in 0.1s -> 2
        assertEquals(12, low.advance(10, 30, 0.1))

        val insideDeadZone = TypewriterReveal()
        // backlog 10 is inside the dead zone (12) -> base rate 15 -> 1.5 units in 0.1s -> 1
        assertEquals(81, insideDeadZone.advance(80, 90, 0.1))
    }

    @Test
    fun `rate is capped at max units per second`() {
        val reveal = TypewriterReveal()
        val target = 10_000
        val displayed = reveal.advance(0, target, 1.0)
        assertEquals(30, displayed)
    }

    @Test
    fun `large backlog catches up within five seconds at sixty fps`() {
        val reveal = TypewriterReveal()
        var displayed = 0
        var frames = 0
        while (displayed < 100 && frames < 300) {
            displayed = reveal.advance(displayed, 100, 1.0 / 60.0)
            frames++
        }
        assertEquals(100, displayed)
        assertTrue("frames=$frames", frames <= 300)
    }

    @Test
    fun `draining finishes remaining units within drain window plus one frame`() {
        val backlogCases = listOf(1, 10, 70, 100, 1000)
        for (target in backlogCases) {
            val reveal = TypewriterReveal()
            var displayed = 0
            var frames = 0
            val frame = 1.0 / 60.0
            while (displayed < target && frames < 60) {
                displayed = reveal.advance(displayed, target, frame, draining = true)
                frames++
            }
            assertEquals("target=$target", target, displayed)
            assertTrue("target=$target frames=$frames", frames <= 31)
        }
    }

    @Test
    fun `draining never overshoots target`() {
        val reveal = TypewriterReveal()
        var displayed = 0
        repeat(31) {
            displayed = reveal.advance(displayed, 15, 1.0 / 60.0, draining = true)
            assertTrue(displayed <= 15)
        }
        assertEquals(15, displayed)
    }

    @Test
    fun `zero or negative dt and reached target do not advance or accumulate`() {
        val reveal = TypewriterReveal()
        val first = reveal.advance(0, 10, 0.0)
        assertEquals(0, first)
        assertEquals(0, reveal.advance(0, 10, -0.5))
        assertEquals(10, reveal.advance(10, 10, 0.1))
        assertEquals(5, reveal.advance(10, 5, 0.1))
    }

    @Test
    fun `reset clears fractional accumulator for deterministic replay`() {
        val reveal = TypewriterReveal()
        var displayed = 0
        repeat(3) {
            displayed = reveal.advance(displayed, 1000, 1.0 / 60.0)
        }
        val beforeReset = revealedAfterThreeFrames(TypewriterReveal())

        reveal.reset()
        var again = 0
        repeat(3) {
            again = reveal.advance(again, 1000, 1.0 / 60.0)
        }
        assertEquals(beforeReset, again)
        assertEquals(displayed, again)
    }

    @Test
    fun `huge dt with small backlog is clamped to target`() {
        val reveal = TypewriterReveal()
        assertEquals(5, reveal.advance(0, 5, 10.0))
        assertEquals(0, reveal.advance(0, 0, 1.0 / 60.0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `non positive base rate is rejected`() {
        TypewriterReveal(baseUnitsPerSecond = 0.0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `non positive drain window is rejected`() {
        TypewriterReveal(drainWindowSeconds = 0.0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `max rate below base rate is rejected`() {
        TypewriterReveal(baseUnitsPerSecond = 100.0, maxUnitsPerSecond = 50.0)
    }

    private fun revealedAfterThreeFrames(reveal: TypewriterReveal): Int {
        var displayed = 0
        repeat(3) {
            displayed = reveal.advance(displayed, 1000, 1.0 / 60.0)
        }
        return displayed
    }
}
