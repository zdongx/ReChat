package com.specktest.chat.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class ChatCompletionRequest(
    val model: String,
    val messages: List<ChatMessageDto>,
    val stream: Boolean = true,
)

@Serializable
data class ChatMessageDto(
    val role: String,
    val content: String,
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
)
