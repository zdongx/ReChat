package com.specktest.chat.data.remote

import com.specktest.chat.config.ModelConfig
import com.specktest.chat.domain.StreamEvent
import com.specktest.chat.domain.StreamFailure
import com.specktest.chat.domain.tools.ToolCallAccumulator
import com.specktest.chat.logging.AndroidAppLogger
import com.specktest.chat.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException

interface ModelStreamClient {
    fun stream(config: ModelConfig, messages: List<ChatMessageDto>): Flow<StreamEvent>

    fun stream(
        config: ModelConfig,
        messages: List<ChatMessageDto>,
        tools: List<ToolDefinitionDto>?,
        toolChoice: kotlinx.serialization.json.JsonElement? = JsonPrimitive("auto"),
    ): Flow<StreamEvent> = stream(config, messages)
}

class OpenAiCompatModelStreamClient(
    private val api: ModelApiService,
    private val logger: AppLogger = AndroidAppLogger,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ModelStreamClient {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        explicitNulls = false
    }

    override fun stream(config: ModelConfig, messages: List<ChatMessageDto>): Flow<StreamEvent> =
        stream(config, messages, tools = null, toolChoice = null)

    override fun stream(
        config: ModelConfig,
        messages: List<ChatMessageDto>,
        tools: List<ToolDefinitionDto>?,
        toolChoice: kotlinx.serialization.json.JsonElement?,
    ): Flow<StreamEvent> = callbackFlow {
        if (!config.isComplete) {
            trySend(StreamEvent.Failed(StreamFailure.MissingConfig))
            close()
            return@callbackFlow
        }

        val activeTools = tools?.takeIf { it.isNotEmpty() }
        val requestJson = json.encodeToString(
            ChatCompletionRequest.serializer(),
            ChatCompletionRequest(
                model = config.modelName,
                messages = messages,
                stream = true,
                tools = activeTools,
                toolChoice = if (activeTools != null) toolChoice ?: JsonPrimitive("auto") else null,
            ),
        )
        val requestBody = requestJson.toRequestBody("application/json; charset=utf-8".toMediaType())
        val call = api.streamChat(
            authorization = "Bearer ${config.apiKey}",
            body = requestBody,
        )

        val requestJob = launch(ioDispatcher) {
            var response: Response<ResponseBody>? = null
            var body: ResponseBody? = null
            try {
                response = call.execute()
                if (call.isCanceled() || !isActive) {
                    close()
                    return@launch
                }
                if (!response.isSuccessful) {
                    val code = response.code()
                    runCatching { response.errorBody()?.close() }
                    logger.error("model_stream_http_error", fields = mapOf("code" to code))
                    val failure = if (activeTools != null && code in setOf(400, 404, 422)) {
                        StreamFailure.ToolUnsupported
                    } else {
                        StreamFailure.HttpError(code)
                    }
                    trySend(StreamEvent.Failed(failure))
                    close()
                    return@launch
                }
                body = response.body()
                if (body == null) {
                    runCatching { response.errorBody()?.close() }
                    trySend(StreamEvent.Failed(StreamFailure.StreamError))
                    close()
                    return@launch
                }

                val source = body.source()
                val parser = SseParser()
                val toolAccumulator = ToolCallAccumulator()
                var completed = false
                var protocolError = false
                var finishReason: String? = null

                while (isActive && !call.isCanceled()) {
                    val line = source.readUtf8Line() ?: break
                    val payloads = parser.onLine(line)
                    for (payload in payloads) {
                        when (payload) {
                            is SsePayload.Content -> {
                                if (isActive && !call.isCanceled()) {
                                    trySend(StreamEvent.Delta(payload.text))
                                }
                            }

                            is SsePayload.ToolCallDelta -> {
                                toolAccumulator.onDelta(
                                    index = payload.index,
                                    id = payload.id,
                                    name = payload.name,
                                    argumentsDelta = payload.argumentsDelta,
                                )
                                if (isActive && !call.isCanceled()) {
                                    trySend(
                                        StreamEvent.ToolCallDelta(
                                            index = payload.index,
                                            id = payload.id,
                                            name = payload.name,
                                            argumentsDelta = payload.argumentsDelta,
                                        ),
                                    )
                                }
                            }

                            is SsePayload.Finish -> finishReason = payload.finishReason
                            SsePayload.Done -> completed = true
                            SsePayload.Error -> {
                                protocolError = true
                                trySend(StreamEvent.Failed(StreamFailure.StreamError))
                            }

                            SsePayload.Ignore -> Unit
                        }
                    }
                    if (completed || protocolError) break
                }

                if (call.isCanceled() || !isActive) {
                    close()
                    return@launch
                }
                when {
                    protocolError -> Unit
                    completed -> {
                        val toolCalls = toolAccumulator.finish()
                        when {
                            finishReason == "tool_calls" && toolCalls.isEmpty() -> {
                                trySend(StreamEvent.Failed(StreamFailure.StreamError))
                            }

                            finishReason == "tool_calls" || toolCalls.isNotEmpty() -> {
                                trySend(StreamEvent.ToolCallsReady(toolCalls))
                            }

                            else -> trySend(StreamEvent.Completed)
                        }
                    }

                    else -> {
                        logger.error("model_stream_unexpected_eof", fields = emptyMap())
                        trySend(StreamEvent.Failed(StreamFailure.StreamError))
                    }
                }
                close()
            } catch (e: CancellationException) {
                close()
                throw e
            } catch (e: SseParseException) {
                if (isActive && !call.isCanceled()) {
                    logger.error(
                        "model_stream_parse_error",
                        fields = mapOf("errorType" to e::class.simpleName),
                    )
                    trySend(StreamEvent.Failed(StreamFailure.StreamError))
                }
                close()
            } catch (e: IOException) {
                if (isActive && !call.isCanceled()) {
                    val failure = when (e) {
                        is SocketTimeoutException, is InterruptedIOException -> StreamFailure.Timeout
                        else -> StreamFailure.NetworkUnavailable
                    }
                    logger.error(
                        "model_stream_io_error",
                        fields = mapOf("errorType" to e::class.simpleName),
                    )
                    trySend(StreamEvent.Failed(failure))
                }
                close()
            } catch (e: Exception) {
                if (isActive && !call.isCanceled()) {
                    logger.error(
                        "model_stream_error",
                        fields = mapOf("errorType" to e::class.simpleName),
                    )
                    trySend(StreamEvent.Failed(StreamFailure.StreamError))
                }
                close()
            } finally {
                runCatching { body?.close() }
                runCatching { response?.raw()?.close() }
            }
        }

        awaitClose {
            call.cancel()
            requestJob.cancel()
        }
    }.buffer(Channel.UNLIMITED)
}
