package com.specktest.chat.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
data class ChatCompletionRequest(
    val model: String,
    val messages: List<ChatMessageDto>,
    val stream: Boolean = true,
    val tools: List<ToolDefinitionDto>? = null,
    @SerialName("tool_choice")
    val toolChoice: JsonElement? = null,
)

@Serializable
data class ChatMessageDto(
    val role: String,
    val content: String = "",
    @SerialName("tool_calls")
    val toolCalls: List<ToolCallDto>? = null,
    @SerialName("tool_call_id")
    val toolCallId: String? = null,
)

@Serializable
data class ToolDefinitionDto(
    val type: String = "function",
    val function: FunctionDefinitionDto,
)

@Serializable
data class FunctionDefinitionDto(
    val name: String,
    val description: String,
    val parameters: JsonObject,
)

@Serializable
data class ToolCallDto(
    val id: String,
    val type: String = "function",
    val function: FunctionCallDto,
)

@Serializable
data class FunctionCallDto(
    val name: String,
    val arguments: String,
)

@Serializable
data class ChatCompletionChunk(
    val choices: List<ChoiceDto> = emptyList(),
    val error: JsonElement? = null,
)

@Serializable
data class ChoiceDto(
    val index: Int = 0,
    val delta: DeltaDto? = null,
    @SerialName("finish_reason")
    val finishReason: String? = null,
)

@Serializable
data class DeltaDto(
    val role: String? = null,
    val content: String? = null,
    @SerialName("tool_calls")
    val toolCalls: List<ToolCallDeltaDto>? = null,
)

@Serializable
data class ToolCallDeltaDto(
    val index: Int = 0,
    val id: String? = null,
    val type: String? = null,
    val function: FunctionCallDeltaDto? = null,
)

@Serializable
data class FunctionCallDeltaDto(
    val name: String? = null,
    val arguments: String? = null,
)

@Serializable
data class ChatCompletionResponse(
    val choices: List<ResponseChoiceDto> = emptyList(),
    val error: JsonElement? = null,
)

@Serializable
data class ResponseChoiceDto(
    val index: Int = 0,
    val message: ResponseMessageDto? = null,
)

@Serializable
data class ResponseMessageDto(
    val role: String? = null,
    val content: String? = null,
    @SerialName("tool_calls")
    val toolCalls: List<ToolCallDto>? = null,
)
