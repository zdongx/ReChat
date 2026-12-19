package com.specktest.chat.data.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

sealed interface SsePayload {
    data class Content(val text: String) : SsePayload
    data object Done : SsePayload
    data object Ignore : SsePayload
    data object Error : SsePayload
}

class SseParseException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Incremental SSE (Server-Sent Events) parser for OpenAI-compatible chat completion streams.
 * Feed lines with [onLine]; payloads are emitted when an SSE event terminates (blank line).
 */
class SseParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }
    private val dataLines = mutableListOf<String>()

    fun onLine(rawLine: String): List<SsePayload> {
        val line = rawLine.trimEnd('\r')
        if (line.isEmpty()) return flushEvent()
        if (line.startsWith(":")) return emptyList()

        val colonIndex = line.indexOf(':')
        val field: String
        val value: String
        if (colonIndex < 0) {
            field = line
            value = ""
        } else {
            field = line.substring(0, colonIndex)
            val rawValue = line.substring(colonIndex + 1)
            value = if (rawValue.startsWith(" ")) rawValue.substring(1) else rawValue
        }
        if (field == "data") {
            dataLines.add(value)
        }
        return emptyList()
    }

    fun finish(): List<SsePayload> = flushEvent()

    private fun flushEvent(): List<SsePayload> {
        if (dataLines.isEmpty()) return emptyList()
        val payload = dataLines.joinToString("\n")
        dataLines.clear()
        return listOf(decode(payload))
    }

    internal fun decode(payload: String): SsePayload {
        if (payload.trim() == "[DONE]") return SsePayload.Done

        val element = try {
            json.parseToJsonElement(payload)
        } catch (e: Exception) {
            throw SseParseException("Malformed SSE payload", e)
        }
        val obj = element as? JsonObject
            ?: throw SseParseException("SSE payload is not a JSON object")
        val errorElement = obj["error"]
        if (errorElement != null && errorElement !is JsonNull) {
            return SsePayload.Error
        }

        val chunk = try {
            json.decodeFromJsonElement(ChatCompletionChunk.serializer(), obj)
        } catch (e: Exception) {
            throw SseParseException("Invalid chat completion chunk", e)
        }
        val text = chunk.choices.firstOrNull()?.delta?.content
        return if (text.isNullOrEmpty()) SsePayload.Ignore else SsePayload.Content(text)
    }
}
