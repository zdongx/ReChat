package com.specktest.chat.data.remote

import com.specktest.chat.config.ModelConfig
import com.specktest.chat.domain.StreamEvent
import com.specktest.chat.domain.StreamFailure
import com.specktest.chat.logging.AndroidAppLogger
import com.specktest.chat.logging.AppLogger
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException

interface ModelStreamClient {
    fun stream(config: ModelConfig, messages: List<ChatMessageDto>): Flow<StreamEvent>
}

class OpenAiCompatModelStreamClient(
    private val api: ModelApiService,
    private val logger: AppLogger = AndroidAppLogger,
) : ModelStreamClient {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    override fun stream(config: ModelConfig, messages: List<ChatMessageDto>): Flow<StreamEvent> = callbackFlow {
        if (!config.isComplete) {
            trySend(StreamEvent.Failed(StreamFailure.MissingConfig))
            close()
            return@callbackFlow
        }

        val requestJson = json.encodeToString(
            ChatCompletionRequest.serializer(),
            ChatCompletionRequest(model = config.modelName, messages = messages, stream = true),
        )
        val requestBody = requestJson.toRequestBody("application/json; charset=utf-8".toMediaType())
        val call = api.streamChat(
            authorization = "Bearer ${config.apiKey}",
            body = requestBody,
        )

        val callback = object : Callback<ResponseBody> {
            override fun onFailure(call: Call<ResponseBody>, e: Throwable) {
                if (call.isCanceled()) {
                    close()
                    return
                }
                val failure = when (e) {
                    is SocketTimeoutException, is InterruptedIOException -> StreamFailure.Timeout
                    else -> StreamFailure.NetworkUnavailable
                }
                logger.error("model_stream_failed", fields = mapOf("errorType" to e::class.simpleName))
                trySend(StreamEvent.Failed(failure))
                close()
            }

            override fun onResponse(call: Call<ResponseBody>, response: Response<ResponseBody>) {
                if (!response.isSuccessful) {
                    val code = response.code()
                    runCatching { response.errorBody()?.close() }
                    logger.error("model_stream_http_error", fields = mapOf("code" to code))
                    trySend(StreamEvent.Failed(StreamFailure.HttpError(code)))
                    close()
                    return
                }
                val body = response.body()
                if (body == null) {
                    runCatching { response.errorBody()?.close() }
                    trySend(StreamEvent.Failed(StreamFailure.StreamError))
                    close()
                    return
                }

                try {
                    val source = body.source()
                    val parser = SseParser()
                    var completed = false
                    var protocolError = false

                    while (!call.isCanceled()) {
                        val line = source.readUtf8Line() ?: break
                        val payloads = parser.onLine(line)
                        for (payload in payloads) {
                            when (payload) {
                                is SsePayload.Content -> {
                                    if (!call.isCanceled()) {
                                        trySend(StreamEvent.Delta(payload.text))
                                    }
                                }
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

                    if (call.isCanceled()) {
                        close()
                        return
                    }
                    when {
                        protocolError -> Unit
                        completed -> trySend(StreamEvent.Completed)
                        else -> {
                            logger.error("model_stream_unexpected_eof", fields = emptyMap())
                            trySend(StreamEvent.Failed(StreamFailure.StreamError))
                        }
                    }
                    close()
                } catch (e: SseParseException) {
                    if (!call.isCanceled()) {
                        logger.error("model_stream_parse_error", fields = mapOf("errorType" to e::class.simpleName))
                        trySend(StreamEvent.Failed(StreamFailure.StreamError))
                    }
                    close()
                } catch (e: IOException) {
                    if (!call.isCanceled()) {
                        val failure = when (e) {
                            is SocketTimeoutException, is InterruptedIOException -> StreamFailure.Timeout
                            else -> StreamFailure.NetworkUnavailable
                        }
                        logger.error("model_stream_io_error", fields = mapOf("errorType" to e::class.simpleName))
                        trySend(StreamEvent.Failed(failure))
                    }
                    close()
                } catch (e: Exception) {
                    if (!call.isCanceled()) {
                        logger.error("model_stream_error", fields = mapOf("errorType" to e::class.simpleName))
                        trySend(StreamEvent.Failed(StreamFailure.StreamError))
                    }
                    close()
                } finally {
                    runCatching { body.close() }
                    runCatching { response.raw().close() }
                }
            }
        }

        call.enqueue(callback)
        awaitClose { call.cancel() }
    }.buffer(Channel.UNLIMITED)
}
