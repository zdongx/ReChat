package com.specktest.chat.repository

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
import com.specktest.chat.data.local.entities.MessageEntity
import com.specktest.chat.data.local.entities.ToolInvocationEntity
import com.specktest.chat.data.repository.ChatRepositoryImpl
import com.specktest.chat.data.repository.ContextSummaryGenerator
import com.specktest.chat.data.repository.encodeSourcesJson
import com.specktest.chat.domain.StreamEvent
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.domain.models.ToolInvocationStatus
import com.specktest.chat.domain.repository.SendMessageOutcome
import com.specktest.chat.domain.tools.SearchSource
import com.specktest.chat.domain.tools.Tool
import com.specktest.chat.domain.tools.ToolCall
import com.specktest.chat.domain.tools.ToolDefinition
import com.specktest.chat.domain.tools.ToolExecutionResult
import com.specktest.chat.domain.tools.ToolRegistry
import com.specktest.chat.domain.tools.ToolRiskLevel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ToolRepositoryTest {

    private class BlockingTool(private val started: CompletableDeferred<Unit>) : Tool {
        override val definition = ToolDefinition(
            name = "blocking",
            description = "block",
            parameters = buildJsonObject { put("type", "object") },
            risk = ToolRiskLevel.READ_ONLY,
        )

        override suspend fun execute(args: JsonObject): ToolExecutionResult {
            started.complete(Unit)
            awaitCancellation()
        }
    }

    private class Env(tool: Tool? = null) {
        val messageDao = FakeMessageDao()
        val conversationDao = FakeConversationDao(messageDao)
        val preferences = FakeAppPreferences()
        val streamClient = FakeModelStreamClient()
        val summaryDao = FakeContextSummaryDao()
        val toolDao = FakeToolInvocationDao()
        var currentTime = 1_000L
        val registry = ToolRegistry(listOfNotNull(tool))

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
    }

    @Test
    fun `observed messages include persisted tool invocations with sources`() = runTest {
        val env = Env()
        val conversationId = env.repo.createConversation()
        val outcome = env.repo.sendMessage(conversationId, "hi") as SendMessageOutcome.Sent
        val messageId = outcome.result.assistantMessage.id
        val sources = listOf(SearchSource("标题", "https://e.com", "摘要"))
        env.toolDao.insert(
            ToolInvocationEntity(
                conversationId = conversationId,
                messageId = messageId,
                callId = "call_1",
                toolName = "web_search",
                argumentsJson = "{\"query\":\"x\"}",
                status = ToolInvocationStatus.SUCCESS,
                resultContent = "结果",
                resultSummary = "摘要",
                sourcesJson = encodeSourcesJson(sources),
                stepIndex = 0,
                callOrder = 0,
                createdAt = 1L,
                updatedAt = 2L,
            ),
        )

        val messages = env.repo.observeMessages(conversationId).first()
        val assistant = messages.first { it.id == messageId }
        val invocation = assistant.toolInvocations.single()
        assertEquals("call_1", invocation.callId)
        assertEquals("web_search", invocation.toolName)
        assertEquals(ToolInvocationStatus.SUCCESS, invocation.status)
        assertEquals(sources, invocation.sources)
    }

    @Test
    fun `cancelling stream during tool execution cancels running invocation and keeps partial content`() = runTest {
        val started = CompletableDeferred<Unit>()
        val env = Env(BlockingTool(started))
        env.streamClient.streamHandler = { _, _ ->
            flowOf(
                StreamEvent.Delta("半句"),
                StreamEvent.ToolCallsReady(listOf(ToolCall("block_1", "blocking", "{}"))),
            )
        }
        val conversationId = env.repo.createConversation()
        val outcome = env.repo.sendMessage(conversationId, "go") as SendMessageOutcome.Sent
        val assistantId = outcome.result.assistantMessage.id
        val job = launch {
            env.repo.streamAssistantReply(conversationId, assistantId).toList()
        }
        started.await()
        runCurrent()
        assertEquals(ToolInvocationStatus.RUNNING, env.toolDao.snapshot().single().status)
        job.cancel()
        runCurrent()
        job.join()

        val invocation = env.toolDao.snapshot().single()
        assertEquals(ToolInvocationStatus.CANCELLED, invocation.status)
        val message = env.messageDao.getById(assistantId)
        assertNotNull(message)
        assertEquals(MessageStatus.STOPPED, message?.status)
        assertEquals("半句", message?.content)
    }

    @Test
    fun `retry deletes previous tool invocations and resets message`() = runTest {
        val env = Env()
        val conversationId = env.repo.createConversation()
        env.messageDao.insert(
            MessageEntity(
                conversationId = conversationId,
                role = MessageRole.USER,
                content = "问题",
                status = null,
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )
        val assistantId = env.messageDao.insert(
            MessageEntity(
                conversationId = conversationId,
                role = MessageRole.ASSISTANT,
                content = "旧回答",
                status = MessageStatus.FAILED,
                createdAt = 2L,
                updatedAt = 2L,
            ),
        )
        env.toolDao.insert(
            ToolInvocationEntity(
                conversationId = conversationId,
                messageId = assistantId,
                callId = "old",
                toolName = "calculator",
                argumentsJson = "{}",
                status = ToolInvocationStatus.FAILED,
                errorMessage = "bad",
                stepIndex = 0,
                callOrder = 0,
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )
        assertTrue(env.repo.retryMessage(conversationId, assistantId))
        assertTrue(env.toolDao.snapshot().none { it.messageId == assistantId })
        val message = env.messageDao.getById(assistantId)
        assertEquals("", message?.content)
        assertEquals(MessageStatus.GENERATING, message?.status)
    }

    @Test
    fun `markGeneratingAsInterrupted clears running tool invocations`() = runTest {
        val env = Env()
        val conversationId = env.repo.createConversation()
        val assistantId = env.messageDao.insert(
            MessageEntity(
                conversationId = conversationId,
                role = MessageRole.ASSISTANT,
                content = "",
                status = MessageStatus.GENERATING,
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )
        env.toolDao.insert(
            ToolInvocationEntity(
                conversationId = conversationId,
                messageId = assistantId,
                callId = "c",
                toolName = "calculator",
                argumentsJson = "{}",
                status = ToolInvocationStatus.RUNNING,
                stepIndex = 0,
                callOrder = 0,
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )
        env.repo.markGeneratingAsInterrupted()
        assertEquals(ToolInvocationStatus.CANCELLED, env.toolDao.snapshot().single().status)
        assertEquals(MessageStatus.INTERRUPTED, env.messageDao.getById(assistantId)?.status)
    }
}
