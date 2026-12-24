package com.specktest.chat.remote

import com.specktest.chat.data.remote.ChatCompletionRequest
import com.specktest.chat.data.remote.ChatMessageDto
import com.specktest.chat.data.remote.FunctionCallDto
import com.specktest.chat.data.remote.FunctionDefinitionDto
import com.specktest.chat.data.remote.ToolCallDto
import com.specktest.chat.data.remote.ToolDefinitionDto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolDefinitionSerializationTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        explicitNulls = false
    }

    private val tool = ToolDefinitionDto(
        function = FunctionDefinitionDto(
            name = "calculator",
            description = "calc",
            parameters = buildJsonObject { put("type", "object") },
        ),
    )

    @Test
    fun `tools enabled request includes tools and tool choice`() {
        val request = ChatCompletionRequest(
            model = "m",
            messages = listOf(ChatMessageDto(role = "user", content = "hi")),
            stream = true,
            tools = listOf(tool),
            toolChoice = JsonPrimitive("auto"),
        )
        val encoded = json.parseToJsonElement(json.encodeToString(ChatCompletionRequest.serializer(), request)).jsonObject
        assertEquals(1, (encoded["tools"] as kotlinx.serialization.json.JsonArray).size)
        assertEquals("auto", encoded["tool_choice"]?.toString()?.trim('"'))
        val toolObj = (encoded["tools"] as kotlinx.serialization.json.JsonArray).first().jsonObject
        assertEquals("function", toolObj["type"]?.toString()?.trim('"'))
        assertEquals("calculator", toolObj["function"]?.jsonObject?.get("name")?.toString()?.trim('"'))
    }

    @Test
    fun `tools disabled request omits tools and tool choice`() {
        val request = ChatCompletionRequest(
            model = "m",
            messages = listOf(ChatMessageDto(role = "user", content = "hi")),
            stream = true,
            tools = null,
            toolChoice = null,
        )
        val encoded = json.parseToJsonElement(json.encodeToString(ChatCompletionRequest.serializer(), request)).jsonObject
        assertFalse(encoded.containsKey("tools"))
        assertFalse(encoded.containsKey("tool_choice"))
        assertFalse(encoded["messages"].toString().contains("tool_calls"))
    }

    @Test
    fun `assistant tool call and tool result messages serialize correctly`() {
        val assistant = ChatMessageDto(
            role = "assistant",
            content = "",
            toolCalls = listOf(
                ToolCallDto(
                    id = "call_1",
                    function = FunctionCallDto(name = "web_search", arguments = "{\"query\":\"x\"}"),
                ),
            ),
        )
        val toolMessage = ChatMessageDto(
            role = "tool",
            content = "result",
            toolCallId = "call_1",
        )
        val assistantObj = json.parseToJsonElement(
            json.encodeToString(ChatMessageDto.serializer(), assistant),
        ).jsonObject
        val calls = assistantObj["tool_calls"] as kotlinx.serialization.json.JsonArray
        val callObj = calls.first().jsonObject
        assertEquals("call_1", callObj["id"]?.toString()?.trim('"'))
        assertEquals("web_search", callObj["function"]?.jsonObject?.get("name")?.toString()?.trim('"'))
        assertEquals("", assistantObj["content"]?.toString()?.trim('"'))

        val toolObj = json.parseToJsonElement(
            json.encodeToString(ChatMessageDto.serializer(), toolMessage),
        ).jsonObject
        assertEquals("tool", toolObj["role"]?.toString()?.trim('"'))
        assertEquals("call_1", toolObj["tool_call_id"]?.toString()?.trim('"'))
        assertEquals("result", toolObj["content"]?.toString()?.trim('"'))
        assertTrue(toolObj["tool_calls"] == null)
    }
}
