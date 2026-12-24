package com.specktest.chat.domain.tools

import com.specktest.chat.FakeAppPreferences
import com.specktest.chat.FakeContextSummaryDao
import com.specktest.chat.FakeConversationDao
import com.specktest.chat.FakeMessageDao
import com.specktest.chat.FakeModelCompletionClient
import com.specktest.chat.FakeModelStreamClient
import com.specktest.chat.FakeToolInvocationDao
import com.specktest.chat.ImmediateTransactionRunner
import com.specktest.chat.NoopLogger
import com.specktest.chat.config.ModelConfig
import com.specktest.chat.data.remote.ChatMessageDto
import com.specktest.chat.data.repository.ChatRepositoryImpl
import com.specktest.chat.data.repository.ContextSummaryGenerator
import com.specktest.chat.domain.StreamEvent
import com.specktest.chat.domain.StreamFailure
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.domain.models.ToolInvocationStatus
import com.specktest.chat.domain.repository.SendMessageOutcome
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolLoopTest {

    private class Env(
        webSearchEnabled: Boolean = false,
        includeLocalTools: Boolean = true,
        extraTools: List<Tool> = emptyList(),
    ) {
        val messageDao = FakeMessageDao()
        val conversationDao = FakeConversationDao(messageDao)
        val preferences = FakeAppPreferences(initialWebSearchEnabled = webSearchEnabled)
        val streamClient = FakeModelStreamClient()
        val summaryDao = FakeContextSummaryDao()
        val toolDao = FakeToolInvocationDao()
        var currentTime = 1_000L
        var capturedRequests = mutableListOf<List<ChatMessageDto>>()
        val registry = ToolRegistry(
            buildList {
                if (includeLocalTools) {
                    add(CalculatorTool())
                    add(CurrentTimeTool())
                }
                addAll(extraTools)
            },
        )

        val repo = ChatRepositoryImpl(
            conversationDao = conversationDao,
            messageDao = messageDao,
            preferences = preferences,
            modelConfig = ModelConfig("https://example.com/api/", "demo-model", "test-key"),
            streamClient = streamClient,
            transactionRunner = ImmediateTransactionRunner(),
            logger = NoopLogger,
            summaryDao = summaryDao,
            summaryGenerator = ContextSummaryGenerator(FakeModelCompletionClient()),
            toolInvocationDao = toolDao,
            toolRegistry = registry,
            clock = { currentTime.also { currentTime += 10 } },
        )

        suspend fun start(): Pair<Long, Long> {
            val conversationId = repo.createConversation()
            val outcome = repo.sendMessage(conversationId, "请计算") as SendMessageOutcome.Sent
            return conversationId to outcome.result.assistantMessage.id
        }
    }

    @Test
    fun `local tools are available by default without a planner and complete plain text`() = runTest {
        val env = Env()
        env.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Delta("普通回答"), StreamEvent.Completed) }
        val (conversationId, assistantId) = env.start()

        val events = env.repo.streamAssistantReply(conversationId, assistantId).toList()

        assertEquals(listOf(StreamEvent.Delta("普通回答"), StreamEvent.Completed), events)
        assertEquals(
            setOf("calculator", "current_time"),
            env.streamClient.lastTools?.map { it.function.name }?.toSet(),
        )
        assertTrue(env.toolDao.snapshot().isEmpty())
        assertEquals(MessageStatus.COMPLETED, env.messageDao.getById(assistantId)?.status)
    }

    @Test
    fun `single tool call completes loop and persists invocation`() = runTest {
        val env = Env()
        var round = 0
        env.streamClient.streamHandler = { _, messages ->
            env.capturedRequests += messages
            round++
            if (round == 1) {
                flowOf(
                    StreamEvent.ToolCallsReady(
                        listOf(ToolCall("call_1", "calculator", """{"expression":"2+3"}""")),
                    ),
                )
            } else {
                flowOf(StreamEvent.Delta("结果是 5"), StreamEvent.Completed)
            }
        }
        val (conversationId, assistantId) = env.start()

        val events = env.repo.streamAssistantReply(conversationId, assistantId).toList()

        assertEquals(listOf(StreamEvent.Delta("结果是 5"), StreamEvent.Completed), events)
        assertEquals(2, env.streamClient.callCount)
        assertEquals(
            setOf("calculator", "current_time"),
            env.streamClient.lastTools?.map { it.function.name }?.toSet(),
        )
        val invocation = env.toolDao.snapshot().single()
        assertEquals("call_1", invocation.callId)
        assertEquals("calculator", invocation.toolName)
        assertEquals(ToolInvocationStatus.SUCCESS, invocation.status)
        assertEquals("5", invocation.resultContent)
        assertEquals(0, invocation.stepIndex)
        assertEquals(0, invocation.callOrder)
        // Second request must include assistant tool_calls + corresponding tool message.
        val second = env.capturedRequests[1]
        assertTrue(second.any { it.role == "assistant" && it.toolCalls?.firstOrNull()?.id == "call_1" })
        val toolMessage = second.last { it.role == "tool" }
        assertEquals("call_1", toolMessage.toolCallId)
        assertTrue(toolMessage.content.contains("5"))
        assertEquals(MessageStatus.COMPLETED, env.messageDao.getById(assistantId)?.status)
    }

    @Test
    fun `multiple tool calls in one response execute in order and all results are returned`() = runTest {
        val env = Env()
        var round = 0
        env.streamClient.streamHandler = { _, messages ->
            env.capturedRequests += messages
            round++
            if (round == 1) {
                flowOf(
                    StreamEvent.ToolCallsReady(
                        listOf(
                            ToolCall("a", "calculator", """{"expression":"1+1"}"""),
                            ToolCall("b", "calculator", """{"expression":"2*3"}"""),
                        ),
                    ),
                )
            } else {
                flowOf(StreamEvent.Delta("完成"), StreamEvent.Completed)
            }
        }
        val (conversationId, assistantId) = env.start()

        env.repo.streamAssistantReply(conversationId, assistantId).toList()

        val invocations = env.toolDao.snapshot().sortedBy { it.callOrder }
        assertEquals(listOf("a", "b"), invocations.map { it.callId })
        assertEquals(listOf(0, 1), invocations.map { it.callOrder })
        assertEquals(listOf("2", "6"), invocations.map { it.resultContent })
        val toolMessages = env.capturedRequests[1].filter { it.role == "tool" }
        assertEquals(listOf("a", "b"), toolMessages.map { it.toolCallId })
    }

    @Test
    fun `multi step tool loop works across rounds`() = runTest {
        val env = Env()
        var round = 0
        env.streamClient.streamHandler = { _, messages ->
            env.capturedRequests += messages
            round++
            when (round) {
                1 -> flowOf(StreamEvent.ToolCallsReady(listOf(ToolCall("c1", "calculator", """{"expression":"6/2"}"""))))
                2 -> flowOf(StreamEvent.ToolCallsReady(listOf(ToolCall("c2", "current_time", "{}"))))
                else -> flowOf(StreamEvent.Delta("两步完成"), StreamEvent.Completed)
            }
        }
        val (conversationId, assistantId) = env.start()

        val events = env.repo.streamAssistantReply(conversationId, assistantId).toList()

        assertEquals(3, env.streamClient.callCount)
        assertEquals(2, env.toolDao.snapshot().size)
        assertEquals(listOf(0, 1), env.toolDao.snapshot().sortedBy { it.callOrder }.map { it.stepIndex })
        assertTrue(events.last() == StreamEvent.Completed)
        assertEquals(MessageStatus.COMPLETED, env.messageDao.getById(assistantId)?.status)
    }

    @Test
    fun `tool failure is returned to model and loop continues`() = runTest {
        val env = Env()
        var round = 0
        env.streamClient.streamHandler = { _, messages ->
            env.capturedRequests += messages
            round++
            if (round == 1) {
                flowOf(StreamEvent.ToolCallsReady(listOf(ToolCall("bad", "calculator", """{"expression":"1/0"}"""))))
            } else {
                flowOf(StreamEvent.Delta("无法计算"), StreamEvent.Completed)
            }
        }
        val (conversationId, assistantId) = env.start()

        val events = env.repo.streamAssistantReply(conversationId, assistantId).toList()

        assertEquals(2, env.streamClient.callCount)
        val invocation = env.toolDao.snapshot().single()
        assertEquals(ToolInvocationStatus.FAILED, invocation.status)
        assertTrue(invocation.errorMessage?.contains("除数") == true)
        val toolMessage = env.capturedRequests[1].last { it.role == "tool" }
        assertTrue(toolMessage.content.contains("工具执行失败"))
        assertTrue(events.last() == StreamEvent.Completed)
    }

    @Test
    fun `unknown tool and invalid arguments fail gracefully`() = runTest {
        val env = Env()
        var round = 0
        env.streamClient.streamHandler = { _, _ ->
            round++
            if (round == 1) {
                flowOf(
                    StreamEvent.ToolCallsReady(
                        listOf(
                            ToolCall("u", "no_such_tool", "{}"),
                            ToolCall("j", "calculator", "{broken"),
                        ),
                    ),
                )
            } else {
                flowOf(StreamEvent.Delta("已处理失败"), StreamEvent.Completed)
            }
        }
        val (conversationId, assistantId) = env.start()

        env.repo.streamAssistantReply(conversationId, assistantId).toList()

        assertEquals(2, env.toolDao.snapshot().size)
        assertTrue(env.toolDao.snapshot().all { it.status == ToolInvocationStatus.FAILED })
        assertEquals(2, env.streamClient.callCount)
        assertEquals(MessageStatus.COMPLETED, env.messageDao.getById(assistantId)?.status)
    }

    @Test
    fun `max tool steps stops loop with clear failure and no running invocations`() = runTest {
        val env = Env()
        var counter = 0
        env.streamClient.streamHandler = { _, _ ->
            counter++
            flowOf(
                StreamEvent.ToolCallsReady(
                    listOf(ToolCall("call_$counter", "calculator", """{"expression":"1+1"}""")),
                ),
            )
        }
        val (conversationId, assistantId) = env.start()

        val events = env.repo.streamAssistantReply(conversationId, assistantId).toList()

        assertEquals(StreamEvent.Failed(StreamFailure.ToolStepLimit), events.last())
        assertEquals(ToolLimits.MAX_TOOL_STEPS, env.toolDao.snapshot().size)
        assertTrue(env.toolDao.snapshot().none { it.status == ToolInvocationStatus.RUNNING })
        assertEquals(MessageStatus.FAILED, env.messageDao.getById(assistantId)?.status)
    }

    @Test
    fun `tool call returned when no tools are available maps to tool unsupported`() = runTest {
        val env = Env(includeLocalTools = false, webSearchEnabled = false)
        env.streamClient.streamHandler = { _, _ ->
            flowOf(StreamEvent.ToolCallsReady(listOf(ToolCall("c1", "calculator", "{}"))))
        }
        val (conversationId, assistantId) = env.start()

        val events = env.repo.streamAssistantReply(conversationId, assistantId).toList()

        assertEquals(StreamEvent.Failed(StreamFailure.ToolUnsupported), events.last())
        assertTrue(env.toolDao.snapshot().isEmpty())
    }

    @Test
    fun `disabled web search call is rejected without executing external search`() = runTest {
        var searchCalls = 0
        val searchTool = object : Tool {
            override val definition = ToolDefinition(
                name = WebSearchTool.NAME,
                description = "search",
                parameters = buildJsonObject { put("type", "object") },
                risk = ToolRiskLevel.NETWORK,
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                searchCalls++
                return ToolExecutionResult.Success("should not run", "should not run")
            }
        }
        val env = Env(webSearchEnabled = false, extraTools = listOf(searchTool))
        var round = 0
        env.streamClient.streamHandler = { _, _ ->
            round++
            if (round == 1) {
                flowOf(StreamEvent.ToolCallsReady(listOf(ToolCall("s1", WebSearchTool.NAME, """{"query":"天气"}"""))))
            } else {
                flowOf(StreamEvent.Delta("已处理"), StreamEvent.Completed)
            }
        }
        val (conversationId, assistantId) = env.start()

        env.repo.streamAssistantReply(conversationId, assistantId).toList()

        assertEquals(0, searchCalls)
        assertEquals(1, env.toolDao.snapshot().size)
        assertEquals(ToolInvocationStatus.FAILED, env.toolDao.snapshot().single().status)
        assertTrue(env.streamClient.lastTools?.none { it.function.name == WebSearchTool.NAME } == true)
    }
}
