package com.specktest.chat.remote

import com.specktest.chat.NoopLogger
import com.specktest.chat.config.ModelConfig
import com.specktest.chat.data.remote.ChatMessageDto
import com.specktest.chat.data.remote.CompletionResult
import com.specktest.chat.data.remote.ModelApiService
import com.specktest.chat.data.remote.FunctionDefinitionDto
import com.specktest.chat.data.remote.OpenAiCompatModelCompletionClient
import com.specktest.chat.data.remote.ToolDefinitionDto
import com.specktest.chat.domain.StreamFailure
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.TimeUnit

class ModelCompletionClientTest {

    private fun createClient(
        server: MockWebServer,
        readTimeoutMs: Long = 2_000,
        timeoutMs: Long = 2_000,
    ): OpenAiCompatModelCompletionClient {
        val okHttp = OkHttpClient.Builder()
            .connectTimeout(100, TimeUnit.MILLISECONDS)
            .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(100, TimeUnit.MILLISECONDS)
            .build()
        val retrofit = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(okHttp)
            .build()
        return OpenAiCompatModelCompletionClient(
            api = retrofit.create(ModelApiService::class.java),
            logger = NoopLogger,
            timeoutMs = timeoutMs,
        )
    }

    private fun config(server: MockWebServer) = ModelConfig(
        baseUrl = server.url("/").toString(),
        modelName = "demo-model",
        apiKey = "test-key",
    )

    private fun successBody(content: String = "摘要正文") =
        """{"choices":[{"index":0,"message":{"role":"assistant","content":"$content"}}]}"""

    @Test
    fun `sends non streaming minimal request and parses trimmed content`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(successBody("  摘要正文  ")),
        )
        server.start()
        try {
            val client = createClient(server)
            val result = client.complete(
                config(server),
                listOf(
                    ChatMessageDto("system", "系统提示"),
                    ChatMessageDto("user", "历史内容"),
                ),
            )
            assertEquals(CompletionResult.Success("摘要正文"), result)

            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/chat/completions", request.path)
            assertEquals("Bearer test-key", request.getHeader("Authorization"))
            assertEquals("application/json", request.getHeader("Accept"))
            val body = request.body.readUtf8()
            assertTrue(body.contains("\"model\":\"demo-model\""))
            assertTrue(body.contains("\"stream\":false"))
            assertTrue(body.contains("\"content\":\"系统提示\""))
            assertTrue(body.contains("\"content\":\"历史内容\""))
            assertFalse(body.contains("max_tokens"))
            assertFalse(body.contains("temperature"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `blank content missing choices error field and malformed json fail with StreamError`() {
        val server = MockWebServer()
        server.start()
        try {
            val client = createClient(server)
            assertEquals(
                CompletionResult.Failed(StreamFailure.StreamError),
                client.parseBody(successBody("   ")),
            )
            assertEquals(
                CompletionResult.Failed(StreamFailure.StreamError),
                client.parseBody("""{"choices":[]}"""),
            )
            assertEquals(
                CompletionResult.Failed(StreamFailure.StreamError),
                client.parseBody("""{"choices":[{"message":{"content":"x"}}],"error":{"message":"bad"}}"""),
            )
            assertEquals(
                CompletionResult.Failed(StreamFailure.StreamError),
                client.parseBody("not json"),
            )
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `http error maps to HttpError`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":"rate"}"""))
        server.start()
        try {
            val result = createClient(server).complete(
                config(server),
                listOf(ChatMessageDto("user", "hi")),
            )
            assertEquals(CompletionResult.Failed(StreamFailure.HttpError(429)), result)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `network failure and missing config map to expected failures`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        server.start()
        try {
            val result = createClient(server).complete(
                config(server),
                listOf(ChatMessageDto("user", "hi")),
            )
            assertTrue(result is CompletionResult.Failed)

            val missing = createClient(server).complete(
                ModelConfig("", "", ""),
                listOf(ChatMessageDto("user", "hi")),
            )
            assertEquals(CompletionResult.Failed(StreamFailure.MissingConfig), missing)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `slow response maps to Timeout`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(successBody())
                .setHeadersDelay(1, TimeUnit.SECONDS),
        )
        server.start()
        try {
            val result = createClient(server, timeoutMs = 100).complete(
                config(server),
                listOf(ChatMessageDto("user", "hi")),
            )
            assertEquals(CompletionResult.Failed(StreamFailure.Timeout), result)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `cancellation cancels call and propagates`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(successBody())
                .setHeadersDelay(5, TimeUnit.SECONDS),
        )
        server.start()
        try {
            val client = createClient(server, timeoutMs = 5_000)
            var cancelled = false
            var result: CompletionResult? = null
            val job = launch(Dispatchers.IO) {
                try {
                    result = client.complete(config(server), listOf(ChatMessageDto("user", "hi")))
                } catch (e: kotlinx.coroutines.CancellationException) {
                    cancelled = true
                    throw e
                }
            }
            assertTrue(server.takeRequest(2, TimeUnit.SECONDS) != null)
            job.cancelAndJoin()
            assertTrue(cancelled)
            assertTrue(result == null)
        } finally {
            server.shutdown()
        }
    }


    @Test
    fun `completeWithTools sends tools and parses tool call response`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(
                    """{"choices":[{"index":0,"message":{"role":"assistant","content":"","tool_calls":[{"id":"call_1","type":"function","function":{"name":"submit_task_plan","arguments":"{\"tasks\":[]}"}}]}}]}""",
                ),
        )
        server.start()
        try {
            val client = createClient(server)
            val tools = listOf(
                ToolDefinitionDto(
                    function = FunctionDefinitionDto(
                        name = "submit_task_plan",
                        description = "plan",
                        parameters = buildJsonObject { put("type", "object") },
                    ),
                ),
            )
            val toolChoice = buildJsonObject {
                put("type", "function")
                put("function", buildJsonObject { put("name", "submit_task_plan") })
            }
            val result = client.completeWithTools(
                config(server),
                listOf(ChatMessageDto("user", "hi")),
                tools,
                toolChoice,
            ) as CompletionResult.Success
            assertEquals("submit_task_plan", result.toolCalls.single().function.name)
            assertEquals("{\"tasks\":[]}", result.toolCalls.single().function.arguments)
            val body = server.takeRequest().body.readUtf8()
            assertTrue(body.contains("\"tool_choice\""))
            assertTrue(body.contains("\"submit_task_plan\""))
            assertTrue(body.contains("\"tools\""))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `http 400 with tools maps to ToolUnsupported`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":"tools not supported"}"""))
        server.start()
        try {
            val tools = listOf(
                ToolDefinitionDto(
                    function = FunctionDefinitionDto(
                        name = "submit_task_plan",
                        description = "plan",
                        parameters = buildJsonObject { put("type", "object") },
                    ),
                ),
            )
            val result = createClient(server).completeWithTools(
                config(server),
                listOf(ChatMessageDto("user", "hi")),
                tools,
                null,
            )
            assertEquals(CompletionResult.Failed(StreamFailure.ToolUnsupported), result)
        } finally {
            server.shutdown()
        }
    }
}
