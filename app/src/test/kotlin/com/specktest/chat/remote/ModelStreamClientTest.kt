package com.specktest.chat.remote

import com.specktest.chat.NoopLogger
import com.specktest.chat.config.ModelConfig
import com.specktest.chat.data.remote.ChatMessageDto
import com.specktest.chat.data.remote.ModelApiService
import com.specktest.chat.data.remote.OpenAiCompatModelStreamClient
import com.specktest.chat.domain.StreamEvent
import com.specktest.chat.domain.StreamFailure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit

class ModelStreamClientTest {

    private fun createClient(server: MockWebServer, readTimeoutMs: Long = 2_000): OpenAiCompatModelStreamClient {
        val okHttp = OkHttpClient.Builder()
            .connectTimeout(100, TimeUnit.MILLISECONDS)
            .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(100, TimeUnit.MILLISECONDS)
            .build()
        val retrofit = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(okHttp)
            .build()
        return OpenAiCompatModelStreamClient(
            api = retrofit.create(ModelApiService::class.java),
            logger = NoopLogger,
        )
    }

    private fun config(server: MockWebServer) = ModelConfig(
        baseUrl = server.url("/").toString(),
        modelName = "demo-model",
        apiKey = "test-key",
    )

    private fun sseBody(vararg payloads: String): String = buildString {
        for (payload in payloads) {
            append("data: ").append(payload).append("\n\n")
        }
    }

    @Test
    fun `streams deltas in order and sends configured request`() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody(
                    sseBody(
                        "{\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\"},\"finish_reason\":null}]}",
                        "{\"choices\":[{\"index\":0,\"delta\":{\"content\":\"你\"},\"finish_reason\":null}]}",
                        "{\"choices\":[{\"index\":0,\"delta\":{\"content\":\"好\"},\"finish_reason\":null}]}",
                        "{\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"stop\"}]}",
                        "[DONE]",
                    ),
                ),
        )
        server.start()
        try {
            val events = createClient(server)
                .stream(config(server), listOf(ChatMessageDto("user", "你好")))
                .toList()
            assertEquals(
                listOf(StreamEvent.Delta("你"), StreamEvent.Delta("好"), StreamEvent.Completed),
                events,
            )

            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/chat/completions", request.path)
            assertEquals("Bearer test-key", request.getHeader("Authorization"))
            assertEquals("text/event-stream", request.getHeader("Accept"))
            val body = request.body.readUtf8()
            assertTrue(body.contains("\"model\":\"demo-model\""))
            assertTrue(body.contains("\"stream\":true"))
            assertTrue(body.contains("\"role\":\"user\""))
            assertTrue(body.contains("\"content\":\"你好\""))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `non 2xx response maps to HttpError without reading body as content`() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(401)
                .setBody("{\"error\":{\"message\":\"unauthorized\"}}"),
        )
        server.start()
        try {
            val events = createClient(server)
                .stream(config(server), listOf(ChatMessageDto("user", "hi")))
                .toList()
            assertEquals(listOf(StreamEvent.Failed(StreamFailure.HttpError(401))), events)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `error payload in stream maps to StreamError`() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sseBody("{\"error\":{\"message\":\"overloaded\"}}")),
        )
        server.start()
        try {
            val events = createClient(server)
                .stream(config(server), listOf(ChatMessageDto("user", "hi")))
                .toList()
            assertEquals(listOf(StreamEvent.Failed(StreamFailure.StreamError)), events)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `malformed json maps to StreamError`() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sseBody("{not-json")),
        )
        server.start()
        try {
            val events = createClient(server)
                .stream(config(server), listOf(ChatMessageDto("user", "hi")))
                .toList()
            assertEquals(listOf(StreamEvent.Failed(StreamFailure.StreamError)), events)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `unexpected eof without done marker emits delta then StreamError`() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sseBody("{\"choices\":[{\"delta\":{\"content\":\"半\"}}]}")),
        )
        server.start()
        try {
            val events = createClient(server)
                .stream(config(server), listOf(ChatMessageDto("user", "hi")))
                .toList()
            assertEquals(
                listOf(StreamEvent.Delta("半"), StreamEvent.Failed(StreamFailure.StreamError)),
                events,
            )
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `missing config fails before any network request`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val events = createClient(server)
                .stream(ModelConfig("", "", ""), listOf(ChatMessageDto("user", "hi")))
                .toList()
            assertEquals(listOf(StreamEvent.Failed(StreamFailure.MissingConfig)), events)
            assertEquals(0, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `read timeout maps to Timeout`() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        server.start()
        try {
            val events = createClient(server, readTimeoutMs = 150)
                .stream(config(server), listOf(ChatMessageDto("user", "hi")))
                .toList()
            assertEquals(listOf(StreamEvent.Failed(StreamFailure.Timeout)), events)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `cancelling collector cancels pending request promptly`() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        server.start()
        try {
            val client = createClient(server, readTimeoutMs = 10_000)
            val job = launch {
                client.stream(config(server), listOf(ChatMessageDto("user", "hi"))).collect { }
            }
            val request = withContext(Dispatchers.IO) {
                server.takeRequest(2, TimeUnit.SECONDS)
            }
            assertNotNull(request)
            job.cancelAndJoin()
            assertTrue(job.isCancelled)
        } finally {
            server.shutdown()
        }
    }
}
