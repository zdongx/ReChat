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
    data class Success(val content: String) : CompletionResult
    data class Failed(val failure: StreamFailure) : CompletionResult
}

interface ModelCompletionClient {
    suspend fun complete(config: ModelConfig, messages: List<ChatMessageDto>): CompletionResult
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
    }

    private sealed interface CallOutcome {
        data class ResponseOutcome(val response: Response<ResponseBody>) : CallOutcome
        data class Failure(val error: Throwable) : CallOutcome
    }

    override suspend fun complete(
        config: ModelConfig,
        messages: List<ChatMessageDto>,
    ): CompletionResult {
        if (!config.isComplete) return CompletionResult.Failed(StreamFailure.MissingConfig)
        val requestJson = json.encodeToString(
            ChatCompletionRequest.serializer(),
            ChatCompletionRequest(model = config.modelName, messages = messages, stream = false),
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
                    is CallOutcome.ResponseOutcome -> parseResponse(outcome.response)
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

    private fun parseResponse(response: Response<ResponseBody>): CompletionResult {
        if (!response.isSuccessful) {
            val code = response.code()
            runCatching { response.errorBody()?.close() }
            logger.error("model_completion_failed", fields = mapOf("code" to code))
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
        val content = parsed.choices.firstOrNull()?.message?.content?.trim()
        if (content.isNullOrEmpty()) {
            return CompletionResult.Failed(StreamFailure.StreamError)
        }
        return CompletionResult.Success(content)
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 20_000L
    }
}
