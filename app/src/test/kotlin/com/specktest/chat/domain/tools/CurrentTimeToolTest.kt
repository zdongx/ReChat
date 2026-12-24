package com.specktest.chat.domain.tools

import kotlinx.serialization.json.JsonObject
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class CurrentTimeToolTest {

    @Test
    fun `returns injected date time and timezone`() = runTest {
        val instant = Instant.parse("2026-12-23T08:30:00Z")
        val tool = CurrentTimeTool(
            clock = { instant.toEpochMilli() },
            zone = { ZoneId.of("Asia/Shanghai") },
        )
        val result = tool.execute(JsonObject(emptyMap())) as ToolExecutionResult.Success
        assertTrue(result.content.contains("2026-12-23"))
        assertTrue(result.content.contains("16:30:00"))
        assertTrue(result.content.contains("Asia/Shanghai"))
    }
}
