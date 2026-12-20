package com.specktest.chat.remote

import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.specktest.chat.TestLogger
import com.specktest.chat.config.ModelConfig
import com.specktest.chat.data.remote.ChatMessageDto
import com.specktest.chat.data.remote.CompletionResult
import com.specktest.chat.data.remote.ModelApiService
import com.specktest.chat.data.remote.OpenAiCompatModelCompletionClient
import com.specktest.chat.data.remote.OpenAiCompatModelStreamClient
import com.specktest.chat.domain.StreamEvent
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.BufferedSource
import okio.Timeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Regression coverage for the ANR caused by Retrofit dispatching model callbacks on the Android
 * main thread and the clients reading/parsing response bodies inside those callbacks.
 */
@RunWith(AndroidJUnit4::class)
class NetworkOffMainThreadTest {

    private val config = ModelConfig(
        baseUrl = "http://localhost/",
        modelName = "demo-model",
        apiKey = "test-key",
    )

    private fun callbackExecutor(): Executor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "fake-retrofit-callback")
        }

    private fun sseBody(): String = buildString {
        append("data: {\"choices\":[{\"delta\":{\"content\":\"你\"}}]}\n\n")
        append("data: [DONE]\n\n")
    }

    @Test
    fun streamingModelIoRunsOffMainThreadAndOffRetrofitCallbackThread() = runBlocking {
        val api = RecordingApi(callbackExecutor())
        api.streamBody = RecordingResponseBody(
            sseBody().toResponseBody("text/event-stream".toMediaType()),
        )
        val client = OpenAiCompatModelStreamClient(api, TestLogger)
        val mainThread = Looper.getMainLooper().thread

        val events = client.stream(config, listOf(ChatMessageDto("user", "hi"))).toList()

        assertEquals(listOf(StreamEvent.Delta("你"), StreamEvent.Completed), events)
        val call = api.streamCall
        assertNotNull(call.executeThread)
        assertNotEquals(mainThread, call.executeThread)
        assertNull(call.callbackThread)
        val readThread = api.streamBody.readThread
        assertNotNull(readThread)
        assertNotEquals(mainThread, readThread)
        assertNotEquals("fake-retrofit-callback", readThread?.name)
    }

    @Test
    fun completionBodyReadAndParseRunOffMainThreadAndOffCallbackThread() = runBlocking {
        val api = RecordingApi(callbackExecutor())
        api.completeBody = RecordingResponseBody(
            """{"choices":[{"message":{"content":"摘要"}}]}"""
                .toResponseBody("application/json".toMediaType()),
        )
        val client = OpenAiCompatModelCompletionClient(
            api = api,
            logger = TestLogger,
            timeoutMs = 5_000,
        )
        val mainThread = Looper.getMainLooper().thread

        val result = client.complete(config, listOf(ChatMessageDto("user", "hi")))

        assertEquals(CompletionResult.Success("摘要"), result)
        val call = api.completeCall
        val callbackThread = call.callbackThread
        assertNotNull(callbackThread)
        assertNotEquals(mainThread, callbackThread)
        val readThread = api.completeBody.readThread
        assertNotNull(readThread)
        assertNotEquals(mainThread, readThread)
        assertNotEquals(callbackThread, readThread)
    }

    private class RecordingResponseBody(
        private val delegate: ResponseBody,
    ) : ResponseBody() {
        @Volatile
        var readThread: Thread? = null

        override fun contentType() = delegate.contentType()

        override fun contentLength(): Long = delegate.contentLength()

        override fun source(): BufferedSource {
            readThread = Thread.currentThread()
            return delegate.source()
        }

        override fun close() = delegate.close()
    }

    private class RecordingCall(
        private val responseBody: ResponseBody,
        private val callbackExecutor: Executor,
    ) : Call<ResponseBody> {
        @Volatile
        var executeThread: Thread? = null

        @Volatile
        var callbackThread: Thread? = null

        private val canceled = AtomicBoolean(false)

        override fun execute(): Response<ResponseBody> {
            executeThread = Thread.currentThread()
            if (canceled.get()) throw IOException("Canceled")
            return Response.success(responseBody)
        }

        override fun enqueue(callback: Callback<ResponseBody>) {
            callbackExecutor.execute {
                callbackThread = Thread.currentThread()
                if (canceled.get()) {
                    callback.onFailure(this, IOException("Canceled"))
                } else {
                    callback.onResponse(this, Response.success(responseBody))
                }
            }
        }

        override fun cancel() {
            canceled.set(true)
        }

        override fun isCanceled(): Boolean = canceled.get()

        override fun isExecuted(): Boolean = false

        override fun clone(): Call<ResponseBody> = RecordingCall(responseBody, callbackExecutor)

        override fun request(): Request = Request.Builder()
            .url("http://localhost/chat/completions")
            .build()

        override fun timeout(): Timeout = Timeout.NONE
    }

    private class RecordingApi(
        private val callbackExecutor: Executor,
    ) : ModelApiService {
        lateinit var streamBody: RecordingResponseBody
        lateinit var completeBody: RecordingResponseBody
        lateinit var streamCall: RecordingCall
        lateinit var completeCall: RecordingCall

        override fun streamChat(
            authorization: String,
            body: RequestBody,
        ): Call<ResponseBody> {
            streamCall = RecordingCall(streamBody, callbackExecutor)
            return streamCall
        }

        override fun completeChat(
            authorization: String,
            body: RequestBody,
        ): Call<ResponseBody> {
            completeCall = RecordingCall(completeBody, callbackExecutor)
            return completeCall
        }
    }
}
