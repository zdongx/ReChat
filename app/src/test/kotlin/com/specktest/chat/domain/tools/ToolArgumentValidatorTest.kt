package com.specktest.chat.domain.tools

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolArgumentValidatorTest {

    private val schema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("query") {
                put("type", "string")
                put("maxLength", 20)
            }
            putJsonObject("limit") {
                put("type", "integer")
            }
            putJsonObject("strict") {
                put("type", "boolean")
            }
        }
        putJsonArray("required") {
            add(JsonPrimitive("query"))
        }
        put("additionalProperties", false)
    }

    @Test
    fun `valid object arguments pass`() {
        val args = ToolArgumentValidator.parseAndValidate(
            """{"query":"南京","limit":3,"strict":true}""",
            schema,
        )
        assertEquals("南京", args["query"]?.toString()?.trim('"'))
    }

    @Test
    fun `empty raw arguments are treated as empty object`() {
        val noArgSchema = buildJsonObject { put("type", "object") }
        val args = ToolArgumentValidator.parseAndValidate("", noArgSchema)
        assertTrue(args.isEmpty())
    }

    @Test
    fun `missing required field is rejected`() {
        val error = runCatching {
            ToolArgumentValidator.parseAndValidate("""{"limit":3}""", schema)
        }.exceptionOrNull()
        assertTrue(error is ToolArgumentValidationException)
        assertTrue(error!!.message!!.contains("query"))
    }

    @Test
    fun `wrong field type is rejected`() {
        val error = runCatching {
            ToolArgumentValidator.parseAndValidate("""{"query":"x","limit":"3"}""", schema)
        }.exceptionOrNull()
        assertTrue(error is ToolArgumentValidationException)
    }

    @Test
    fun `string max length is enforced`() {
        val tooLong = "a".repeat(21)
        val error = runCatching {
            ToolArgumentValidator.parseAndValidate("""{"query":"$tooLong"}""", schema)
        }.exceptionOrNull()
        assertTrue(error is ToolArgumentValidationException)
    }

    @Test
    fun `unknown fields are rejected when additional properties false`() {
        val error = runCatching {
            ToolArgumentValidator.parseAndValidate("""{"query":"x","other":1}""", schema)
        }.exceptionOrNull()
        assertTrue(error is ToolArgumentValidationException)
    }

    @Test
    fun `malformed json and oversized arguments are rejected`() {
        val malformed = runCatching {
            ToolArgumentValidator.parseAndValidate("{not-json", schema)
        }.exceptionOrNull()
        assertTrue(malformed is ToolArgumentValidationException)

        val huge = "{\"query\":\"" + "a".repeat(ToolLimits.MAX_TOOL_ARGUMENT_CHARS + 1) + "\"}"
        val oversized = runCatching {
            ToolArgumentValidator.parseAndValidate(huge, schema)
        }.exceptionOrNull()
        assertTrue(oversized is ToolArgumentValidationException)
    }

    @Test
    fun `non object json is rejected`() {
        val error = runCatching {
            ToolArgumentValidator.parseAndValidate("[1,2]", schema)
        }.exceptionOrNull()
        assertTrue(error is ToolArgumentValidationException)
    }
}
