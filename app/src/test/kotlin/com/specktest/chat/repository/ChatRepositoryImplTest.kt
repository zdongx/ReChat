package com.specktest.chat.repository

import com.specktest.chat.FakeAppPreferences
import com.specktest.chat.FakeContextSummaryDao
import com.specktest.chat.FakeConversationDao
import com.specktest.chat.FakeMessageDao
import com.specktest.chat.FakeModelCompletionClient
import com.specktest.chat.FakeModelStreamClient
import com.specktest.chat.ImmediateTransactionRunner
import com.specktest.chat.NoopLogger
import com.specktest.chat.config.ModelConfig
import com.specktest.chat.data.local.entities.MessageEntity
import com.specktest.chat.data.remote.ChatMessageDto
import com.specktest.chat.data.repository.ChatRepositoryImpl
import com.specktest.chat.data.repository.ContextSummaryGenerator
import com.specktest.chat.data.repository.deriveConversationTitle
import com.specktest.chat.domain.StreamEvent
import com.specktest.chat.domain.StreamFailure
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.domain.repository.SendMessageOutcome
import com.specktest.chat.domain.repository.SendMessageResult
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatRepositoryImplTest {

    private class Env {
        val messageDao = FakeMessageDao()
        val conversationDao = FakeConversationDao(messageDao)
        val preferences = FakeAppPreferences()
        val streamClient = FakeModelStreamClient()
        val summaryDao = FakeContextSummaryDao()
        val completionClient = FakeModelCompletionClient()
        private var currentTime = 1_000L
        val repo = ChatRepositoryImpl(
            conversationDao = conversationDao,
            messageDao = messageDao,
            preferences = preferences,
            modelConfig = ModelConfig("https://example.com/api/", "demo-model", "test-key"),
            streamClient = streamClient,
            transactionRunner = ImmediateTransactionRunner(),
            logger = NoopLogger,
            summaryDao = summaryDao,
            summaryGenerator = ContextSummaryGenerator(completionClient),
            clock = { currentTime.also { currentTime += 10 } },
        )

        fun tick() {
            currentTime += 100
        }

        suspend fun sent(conversationId: Long, text: String): SendMessageResult? =
            when (val outcome = repo.sendMessage(conversationId, text)) {
                is SendMessageOutcome.Sent -> outcome.result
                else -> null
            }
    }

    @Test
    fun `createConversation inserts default conversation and is observable`() = runTest {
        val env = Env()
        val id = env.repo.createConversation()

        val conversations = env.repo.observeConversations().first()
        assertEquals(1, conversations.size)
        assertEquals(id, conversations.first().id)
        assertEquals("新对话", conversations.first().title)
        assertEquals(conversations.first(), env.repo.getConversation(id))
        assertEquals(conversations.first(), env.repo.observeConversation(id).first())
    }

    @Test
    fun `sendMessage rejects blank text without inserting anything`() = runTest {
        val env = Env()
        val id = env.repo.createConversation()

        assertTrue(env.repo.sendMessage(id, "") is SendMessageOutcome.Ignored)
        assertTrue(env.repo.sendMessage(id, "   ") is SendMessageOutcome.Ignored)

        assertTrue(env.messageDao.snapshot().isEmpty())
        assertEquals(0, env.streamClient.callCount)
    }

    @Test
    fun `sendMessage inserts user and generating assistant placeholder and updates conversation`() = runTest {
        val env = Env()
        val id = env.repo.createConversation()
        val before = env.repo.getConversation(id)!!

        val result = env.sent(id, "你好")
        assertNotNull(result)
        assertEquals(MessageRole.USER, result!!.userMessage.role)
        assertEquals("你好", result.userMessage.content)
        assertNull(result.userMessage.status)
        assertEquals(MessageRole.ASSISTANT, result.assistantMessage.role)
        assertEquals("", result.assistantMessage.content)
        assertEquals(MessageStatus.GENERATING, result.assistantMessage.status)

        val stored = env.messageDao.snapshot().sortedBy { it.id }
        assertEquals(2, stored.size)
        assertEquals(result.userMessage.id, stored[0].id)
        assertEquals(result.assistantMessage.id, stored[1].id)

        val after = env.repo.getConversation(id)!!
        assertEquals("你好", after.title)
        assertTrue(after.updatedAt > before.updatedAt)
    }

    @Test
    fun `first message auto title is truncated to twenty characters plus ellipsis`() = runTest {
        val env = Env()
        val id = env.repo.createConversation()
        val longText = "这是一个非常非常长的用户消息，用来验证标题截断规则是否正确生效"
        env.sent(id, longText)

        val title = env.repo.getConversation(id)!!.title
        assertEquals(longText.take(20) + "…", title)
        assertEquals(21, title.length)

        assertEquals("short", deriveConversationTitle("  short  "))
        assertEquals("新对话", deriveConversationTitle("   "))
    }

    @Test
    fun `streamAssistantReply sends history without placeholder and persists completed content`() = runTest {
        val env = Env()
        val id = env.repo.createConversation()
        val started = env.sent(id, "你好")!!
        env.streamClient.streamHandler = { _, _ ->
            flowOf(
                StreamEvent.Delta("你"),
                StreamEvent.Delta("好"),
                StreamEvent.Completed,
            )
        }

        val events = env.repo.streamAssistantReply(id, started.assistantMessage.id).toList()
        assertEquals(
            listOf(StreamEvent.Delta("你"), StreamEvent.Delta("好"), StreamEvent.Completed),
            events,
        )
        assertEquals(
            listOf(ChatMessageDto(role = "user", content = "你好")),
            env.streamClient.lastMessages,
        )

        val assistant = env.messageDao.getById(started.assistantMessage.id)!!
        assertEquals("你好", assistant.content)
        assertEquals(MessageStatus.COMPLETED, assistant.status)
    }

    @Test
    fun `streamAssistantReply maps failure to FAILED while retaining partial content`() = runTest {
        val env = Env()
        val id = env.repo.createConversation()
        val started = env.sent(id, "hi")!!
        env.streamClient.streamHandler = { _, _ ->
            flowOf(
                StreamEvent.Delta("半"),
                StreamEvent.Failed(StreamFailure.NetworkUnavailable),
            )
        }

        val events = env.repo.streamAssistantReply(id, started.assistantMessage.id).toList()
        assertEquals(StreamEvent.Delta("半"), events.first())
        assertTrue(events.last() is StreamEvent.Failed)

        val assistant = env.messageDao.getById(started.assistantMessage.id)!!
        assertEquals("半", assistant.content)
        assertEquals(MessageStatus.FAILED, assistant.status)
    }

    @Test
    fun `streamAssistantReply without terminal event emits Failed and persists FAILED`() = runTest {
        val env = Env()
        val id = env.repo.createConversation()
        val started = env.sent(id, "hi")!!
        env.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Delta("x")) }

        val events = env.repo.streamAssistantReply(id, started.assistantMessage.id).toList()
        assertEquals(
            listOf(StreamEvent.Delta("x"), StreamEvent.Failed(StreamFailure.StreamError)),
            events,
        )
        val assistant = env.messageDao.getById(started.assistantMessage.id)!!
        assertEquals("x", assistant.content)
        assertEquals(MessageStatus.FAILED, assistant.status)
    }

    @Test
    fun `multi turn context includes all prior messages in order and isolates conversations`() = runTest {
        val env = Env()
        val convA = env.repo.createConversation()
        val first = env.sent(convA, "第一轮")!!
        env.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Delta("回复一"), StreamEvent.Completed) }
        env.repo.streamAssistantReply(convA, first.assistantMessage.id).toList()

        val second = env.sent(convA, "第二轮")!!
        env.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Completed) }
        env.repo.streamAssistantReply(convA, second.assistantMessage.id).toList()

        assertEquals(
            listOf(
                ChatMessageDto("user", "第一轮"),
                ChatMessageDto("assistant", "回复一"),
                ChatMessageDto("user", "第二轮"),
            ),
            env.streamClient.lastMessages,
        )

        val convB = env.repo.createConversation()
        val other = env.sent(convB, "另一个会话")!!
        env.repo.streamAssistantReply(convB, other.assistantMessage.id).toList()
        assertEquals(
            listOf(ChatMessageDto("user", "另一个会话")),
            env.streamClient.lastMessages,
        )
    }

    @Test
    fun `cancelling streamAssistantReply persists partial content as STOPPED`() = runTest {
        val env = Env()
        val id = env.repo.createConversation()
        val started = env.sent(id, "hi")!!
        env.streamClient.streamHandler = { _, _ ->
            flow {
                emit(StreamEvent.Delta("部分"))
                awaitCancellation()
            }
        }

        val job = launch {
            env.repo.streamAssistantReply(id, started.assistantMessage.id).collect { }
        }
        runCurrent()
        job.cancelAndJoin()

        val assistant = env.messageDao.getById(started.assistantMessage.id)!!
        assertEquals("部分", assistant.content)
        assertEquals(MessageStatus.STOPPED, assistant.status)
    }

    @Test
    fun `stopGeneration persists partial content and deletes placeholder when empty`() = runTest {
        val env = Env()
        val id = env.repo.createConversation()
        val started1 = env.sent(id, "one")!!
        env.repo.stopGeneration(id, started1.assistantMessage.id, "保留")
        val stopped = env.messageDao.getById(started1.assistantMessage.id)!!
        assertEquals("保留", stopped.content)
        assertEquals(MessageStatus.STOPPED, stopped.status)

        val started2 = env.sent(id, "two")!!
        env.repo.stopGeneration(id, started2.assistantMessage.id, "")
        assertNull(env.messageDao.getById(started2.assistantMessage.id))
    }

    @Test
    fun `retryMessage only accepts the last FAILED or INTERRUPTED assistant message`() = runTest {
        val env = Env()
        val id = env.repo.createConversation()
        val started = env.sent(id, "hi")!!
        val assistantId = started.assistantMessage.id

        // GENERATING is not retryable.
        assertTrue(!env.repo.retryMessage(id, assistantId))

        env.messageDao.updateContentAndStatus(assistantId, "partial", MessageStatus.FAILED, 5_000L)
        // Not retryable once a newer message exists.
        env.messageDao.insert(
            MessageEntity(
                conversationId = id,
                role = MessageRole.USER,
                content = "later",
                status = null,
                createdAt = 5_100L,
                updatedAt = 5_100L,
            ),
        )
        assertTrue(!env.repo.retryMessage(id, assistantId))

        val id2 = env.repo.createConversation()
        val started2 = env.sent(id2, "hi2")!!
        env.messageDao.updateContentAndStatus(
            started2.assistantMessage.id,
            "partial2",
            MessageStatus.INTERRUPTED,
            6_000L,
        )
        assertTrue(env.repo.retryMessage(id2, started2.assistantMessage.id))
        val reset = env.messageDao.getById(started2.assistantMessage.id)!!
        assertEquals("", reset.content)
        assertEquals(MessageStatus.GENERATING, reset.status)
    }

    @Test
    fun `retry requires retryable status and keeps destination message id`() = runTest {
        val env = Env()
        val id = env.repo.createConversation()
        val started = env.sent(id, "问题")!!
        val assistantId = started.assistantMessage.id
        env.messageDao.updateContentAndStatus(assistantId, "旧内容", MessageStatus.FAILED, 5_000L)

        assertTrue(env.repo.retryMessage(id, assistantId))
        env.streamClient.streamHandler = { _, _ ->
            flowOf(StreamEvent.Delta("新回复"), StreamEvent.Completed)
        }
        val events = env.repo.streamAssistantReply(id, assistantId).toList()
        assertEquals(StreamEvent.Completed, events.last())

        // Context excludes the retried assistant message and contains the user message once.
        assertEquals(listOf(ChatMessageDto("user", "问题")), env.streamClient.lastMessages)

        val stored = env.messageDao.snapshot().sortedBy { it.id }
        assertEquals(2, stored.size)
        val assistant = stored.first { it.id == assistantId }
        assertEquals("新回复", assistant.content)
        assertEquals(MessageStatus.COMPLETED, assistant.status)
    }

    @Test
    fun `markGeneratingAsInterrupted only updates generating messages`() = runTest {
        val env = Env()
        val id = env.repo.createConversation()
        val started = env.sent(id, "hi")!!
        env.messageDao.updateContentAndStatus(started.assistantMessage.id, "done", MessageStatus.COMPLETED, 2_000L)
        val second = env.sent(id, "again")!!

        val count = env.repo.markGeneratingAsInterrupted()
        assertEquals(1, count)
        assertEquals(MessageStatus.COMPLETED, env.messageDao.getById(started.assistantMessage.id)!!.status)
        assertEquals(MessageStatus.INTERRUPTED, env.messageDao.getById(second.assistantMessage.id)!!.status)
    }

    @Test
    fun `last active conversation preference is read and written`() = runTest {
        val env = Env()
        val id = env.repo.createConversation()
        env.repo.setLastActiveConversationId(id)
        assertEquals(id, env.repo.getLastActiveConversationId())
        assertEquals(id, env.repo.observeLastActiveConversationId().first())
    }

    @Test
    fun `conversation list is ordered by updatedAt descending`() = runTest {
        val env = Env()
        val first = env.repo.createConversation()
        env.tick()
        val second = env.repo.createConversation()

        var list = env.repo.observeConversations().first()
        assertEquals(listOf(second, first), list.map { it.id })

        env.tick()
        env.sent(first, "更新第一个会话")
        list = env.repo.observeConversations().first()
        assertEquals(listOf(first, second), list.map { it.id })
    }

    @Test
    fun `observeConversations exposes latest non-empty message preview`() = runTest {
        val env = Env()
        val id = env.repo.createConversation()
        assertNull(env.repo.observeConversations().first().single().lastMessagePreview)

        val started = env.sent(id, "你好，帮我总结一下")!!
        assertEquals("你好，帮我总结一下", env.repo.observeConversations().first().single().lastMessagePreview)

        // The empty assistant placeholder never replaces the preview.
        assertEquals(MessageStatus.GENERATING, env.messageDao.getById(started.assistantMessage.id)!!.status)
        env.messageDao.updateContentAndStatus(started.assistantMessage.id, "这是回复内容", MessageStatus.COMPLETED, 9_000L)
        assertEquals("这是回复内容", env.repo.observeConversations().first().single().lastMessagePreview)
    }

    @Test
    fun `preview is truncated to two hundred characters and per conversation`() = runTest {
        val env = Env()
        val first = env.repo.createConversation()
        val second = env.repo.createConversation()
        env.sent(first, "长".repeat(300))
        env.sent(second, "另一个会话")

        val previews = env.repo.observeConversations().first().associate { it.id to it.lastMessagePreview }
        assertEquals(200, previews.getValue(first)!!.length)
        assertEquals("另一个会话", previews.getValue(second))
    }

    @Test
    fun `conversation without messages has null preview and single lookups are unchanged`() = runTest {
        val env = Env()
        val id = env.repo.createConversation()
        val listed = env.repo.observeConversations().first().single()
        assertNull(listed.lastMessagePreview)
        assertNull(env.repo.getConversation(id)!!.lastMessagePreview)
        assertNull(env.repo.observeConversation(id).first()!!.lastMessagePreview)
        assertEquals(id, listed.id)
        assertEquals("新对话", listed.title)
    }
}
