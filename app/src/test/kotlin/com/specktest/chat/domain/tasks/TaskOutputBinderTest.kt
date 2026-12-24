package com.specktest.chat.domain.tasks

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskOutputBinderTest {
    @Test
    fun `replaces output references in nested strings`() {
        val template = buildJsonObject {
            put("expression", "{{t1.output}} * 2")
            put("nested", buildJsonObject { put("q", "prefix {{t1.output}}") })
            put("list", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("{{t2.output}}")) })
        }
        val result = TaskOutputBinder.bind(template, mapOf("t1" to "3", "t2" to "ok")) as TaskOutputBindResult.Success
        assertEquals("3 * 2", result.arguments["expression"]?.toString()?.trim('"'))
        assertEquals("prefix 3", (result.arguments["nested"] as JsonObject)["q"]?.toString()?.trim('"'))
        assertEquals("[\"ok\"]", result.arguments["list"].toString().replace(" ", ""))
    }

    @Test
    fun `missing output fails without partial success`() {
        val template = buildJsonObject { put("expression", "{{t1.output}}") }
        val result = TaskOutputBinder.bind(template, emptyMap())
        assertTrue(result is TaskOutputBindResult.Failure)
    }

    @Test
    fun `non string values remain unchanged`() {
        val template = buildJsonObject {
            put("count", 2)
            put("flag", true)
        }
        val result = TaskOutputBinder.bind(template, emptyMap()) as TaskOutputBindResult.Success
        assertEquals(JsonObject(mapOf("count" to template["count"]!!, "flag" to template["flag"]!!)), result.arguments)
    }
}
