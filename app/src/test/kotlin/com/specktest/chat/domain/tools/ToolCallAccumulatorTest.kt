package com.specktest.chat.domain.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolCallAccumulatorTest {

    @Test
    fun `fragments accumulate by index in order`() {
        val acc = ToolCallAccumulator()
        acc.onDelta(0, id = "call_1", name = "web_search", argumentsDelta = "{\"query\":")
        acc.onDelta(0, argumentsDelta = "\"南京天气\"}")
        val calls = acc.finish()
        assertEquals(1, calls.size)
        assertEquals("call_1", calls[0].id)
        assertEquals("web_search", calls[0].name)
        assertEquals("{\"query\":\"南京天气\"}", calls[0].argumentsJson)
    }

    @Test
    fun `multiple calls are returned ordered by index even when out of order`() {
        val acc = ToolCallAccumulator()
        acc.onDelta(1, id = "b", name = "calculator", argumentsDelta = "{}")
        acc.onDelta(0, id = "a", name = "current_time", argumentsDelta = "{}")
        val calls = acc.finish()
        assertEquals(listOf("a", "b"), calls.map { it.id })
        assertEquals(listOf("current_time", "calculator"), calls.map { it.name })
    }

    @Test
    fun `incomplete call missing id or name is dropped`() {
        val acc = ToolCallAccumulator()
        acc.onDelta(0, name = "calculator", argumentsDelta = "{}")
        acc.onDelta(1, id = "ok", name = "current_time", argumentsDelta = "{}")
        acc.onDelta(2, id = "no-name", argumentsDelta = "{}")
        val calls = acc.finish()
        assertEquals(listOf("ok"), calls.map { it.id })
    }

    @Test
    fun `repeated id and name fragments update cleanly`() {
        val acc = ToolCallAccumulator()
        acc.onDelta(0, id = "call_1", name = "calc", argumentsDelta = "{")
        acc.onDelta(0, id = "call_1", name = "calculator", argumentsDelta = "\"expression\":\"1+1\"}")
        val call = acc.finish().single()
        assertEquals("calculator", call.name)
        assertEquals("{\"expression\":\"1+1\"}", call.argumentsJson)
    }

    @Test
    fun `empty accumulator has no fragments and finish empty`() {
        val acc = ToolCallAccumulator()
        assertFalse(acc.hasCallFragments())
        assertTrue(acc.finish().isEmpty())
        acc.onDelta(0, id = "x", name = "y", argumentsDelta = "")
        assertTrue(acc.hasCallFragments())
        assertEquals("", acc.finish().single().argumentsJson)
        acc.reset()
        assertFalse(acc.hasCallFragments())
    }
}
