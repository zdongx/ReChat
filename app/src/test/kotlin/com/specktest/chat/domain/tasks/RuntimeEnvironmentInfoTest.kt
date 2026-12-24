package com.specktest.chat.domain.tasks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeEnvironmentInfoTest {
    @Test
    fun `renders deterministic neutral environment line`() {
        val info = RuntimeEnvironmentInfo(
            nowMillis = 1_766_490_000_000L,
            zoneId = "Asia/Shanghai",
            localeTag = "zh-CN",
        )
        val rendered = info.render()
        assertTrue(rendered.startsWith("runtime_context: date="))
        assertTrue(rendered.contains("zone=Asia/Shanghai"))
        assertTrue(rendered.contains("locale=zh-CN"))
        assertTrue(rendered.contains("time="))
        assertEquals(rendered, info.render())
    }

    @Test
    fun `default uses injected clock`() {
        val info = RuntimeEnvironmentInfo.default(
            clock = { 0L },
            zoneId = "UTC",
            localeTag = "en-US",
        )
        assertEquals(0L, info.nowMillis)
        assertEquals("runtime_context: date=1970-01-01, time=00:00, zone=UTC, locale=en-US", info.render())
    }
}
