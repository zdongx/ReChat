package com.specktest.chat.data.remote

import com.specktest.chat.config.ModelConfig
import com.specktest.chat.domain.StreamFailure
import com.specktest.chat.logging.AndroidAppLogger
import com.specktest.chat.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import kotlin.coroutines.resume

sealed interface CompletionResult {
    data class Success(
        val content: String,
        val toolCalls: List<ToolCallDto> = emptyList(),
    ) : CompletionResult

    data class Failed(val failure: StreamFailure) : CompletionResult
}

interface ModelCompletionClient {
    suspend fun complete(config: ModelConfig, messages: List<ChatMessageDto>): CompletionResult

    suspend fun completeWithTools(
        config: ModelConfig,
        messages: List<ChatMessageDto>,
        tools: List<ToolDefinitionDto>,
        toolChoice: kotlinx.serialization.json.JsonElement?,
    ): CompletionResult = complete(config, messages)
}

class OpenAiCompatModelCompletionClient(
    private val api: ModelApiService,
    private val logger: AppLogger = AndroidAppLogger,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ModelCompletionClient {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        explicitNulls = false
    }

    private sealed interface CallOutcome {
        data class ResponseOutcome(val response: Response<ResponseBody>) : CallOutcome
        data class Failure(val error: Throwable) : CallOutcome
    }

    override suspend fun complete(
        config: ModelConfig,
        messages: List<ChatMessageDto>,
    ): CompletionResult = executeCompletion(config, messages, tools = null, toolChoice = null)

    override suspend fun completeWithTools(
        config: ModelConfig,
        messages: List<ChatMessageDto>,
        tools: List<ToolDefinitionDto>,
        toolChoice: kotlinx.serialization.json.JsonElement?,
    ): CompletionResult = executeCompletion(config, messages, tools = tools, toolChoice = toolChoice)

    private suspend fun executeCompletion(
        config: ModelConfig,
        messages: List<ChatMessageDto>,
        tools: List<ToolDefinitionDto>?,
        toolChoice: kotlinx.serialization.json.JsonElement?,
    ): CompletionResult {
        if (!config.isComplete) return CompletionResult.Failed(StreamFailure.MissingConfig)
        val requestJson = json.encodeToString(
            ChatCompletionRequest.serializer(),
            ChatCompletionRequest(
                model = config.modelName,
                messages = messages,
                stream = false,
                tools = tools,
                toolChoice = toolChoice,
            ),
        )
        val requestBody = requestJson.toRequestBody("application/json; charset=utf-8".toMediaType())
        val call = api.completeChat(
            authorization = "Bearer ${config.apiKey}",
            body = requestBody,
        )
        val outcome = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { continuation ->
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(
                    object : Callback<ResponseBody> {
                        override fun onFailure(call: Call<ResponseBody>, t: Throwable) {
                            if (call.isCanceled() || !continuation.isActive) return
                            continuation.resume(CallOutcome.Failure(t))
                        }

                        override fun onResponse(
                            call: Call<ResponseBody>,
                            response: Response<ResponseBody>,
                        ) {
                            if (!continuation.isActive) {
                                runCatching { response.body()?.close() }
                                runCatching { response.errorBody()?.close() }
                                return
                            }
                            continuation.resume(CallOutcome.ResponseOutcome(response))
                        }
                    },
                )
            }
        }
        if (outcome == null) return CompletionResult.Failed(StreamFailure.Timeout)
        return try {
            withContext(ioDispatcher) {
                when (outcome) {
                    is CallOutcome.Failure -> mapFailure(outcome.error)
                    is CallOutcome.ResponseOutcome -> parseResponse(
                        outcome.response,
                        toolsRequested = !tools.isNullOrEmpty(),
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        }
    }

    private fun mapFailure(error: Throwable): CompletionResult {
        val failure = when (error) {
            is SocketTimeoutException, is InterruptedIOException -> StreamFailure.Timeout
            else -> StreamFailure.NetworkUnavailable
        }
        logger.error(
            "model_completion_failed",
            fields = mapOf("errorType" to error::class.simpleName),
        )
        return CompletionResult.Failed(failure)
    }

    private fun parseResponse(
        response: Response<ResponseBody>,
        toolsRequested: Boolean = false,
    ): CompletionResult {
        if (!response.isSuccessful) {
            val code = response.code()
            runCatching { response.errorBody()?.close() }
            logger.error("model_completion_failed", fields = mapOf("code" to code))
            if (toolsRequested && code in setOf(400, 404, 422)) {
                return CompletionResult.Failed(StreamFailure.ToolUnsupported)
            }
            return CompletionResult.Failed(StreamFailure.HttpError(code))
        }
        val body = response.body()
        if (body == null) {
            runCatching { response.errorBody()?.close() }
            return CompletionResult.Failed(StreamFailure.StreamError)
        }
        val raw = try {
            body.use { it.string() }
        } catch (e: IOException) {
            logger.error(
                "model_completion_failed",
                fields = mapOf("errorType" to e::class.simpleName),
            )
            return CompletionResult.Failed(StreamFailure.NetworkUnavailable)
        }
        return parseBody(raw)
    }

    internal fun parseBody(raw: String): CompletionResult {
        val element = try {
            json.parseToJsonElement(raw)
        } catch (e: Exception) {
            return CompletionResult.Failed(StreamFailure.StreamError)
        }
        val obj = element as? JsonObject
            ?: return CompletionResult.Failed(StreamFailure.StreamError)
        val errorElement = obj["error"]
        if (errorElement != null && errorElement !is JsonNull) {
            return CompletionResult.Failed(StreamFailure.StreamError)
        }
        val parsed = try {
            json.decodeFromJsonElement(ChatCompletionResponse.serializer(), obj)
        } catch (e: Exception) {
            return CompletionResult.Failed(StreamFailure.StreamError)
        }
        val message = parsed.choices.firstOrNull()?.message
        val toolCalls = message?.toolCalls.orEmpty()
        val content = message?.content?.trim().orEmpty()
        if (content.isEmpty() && toolCalls.isEmpty()) {
            return CompletionResult.Failed(StreamFailure.StreamError)
        }
        return CompletionResult.Success(content, toolCalls)
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 20_000L
    }
}
