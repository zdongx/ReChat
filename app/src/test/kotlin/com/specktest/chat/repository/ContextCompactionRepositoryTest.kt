package com.specktest.chat.repository

import com.specktest.chat.FakeAppPreferences
import com.specktest.chat.FakeContextSummaryDao
import com.specktest.chat.FakeConversationDao
import com.specktest.chat.FakeMessageDao
import com.specktest.chat.FakeModelCompletionClient
import com.specktest.chat.FakeModelStreamClient
import com.specktest.chat.ImmediateTransactionRunner
import com.specktest.chat.config.ModelConfig
import com.specktest.chat.data.local.entities.ContextSummaryEntity
import com.specktest.chat.data.local.entities.MessageEntity
import com.specktest.chat.data.remote.ChatMessageDto
import com.specktest.chat.data.remote.CompletionResult
import com.specktest.chat.data.repository.ChatRepositoryImpl
import com.specktest.chat.data.repository.ContextSummaryGenerator
import com.specktest.chat.domain.StreamEvent
import com.specktest.chat.domain.StreamFailure
import com.specktest.chat.domain.context.ContextPlanner
import com.specktest.chat.domain.context.ContextRequestMessage
import com.specktest.chat.domain.context.ContextWindowPolicy
import com.specktest.chat.domain.context.TokenEstimator
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.domain.repository.ManualCompactionOutcome
import com.specktest.chat.domain.repository.SendMessageOutcome
import com.specktest.chat.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ContextCompactionRepositoryTest {

    private class RecordingLogger : AppLogger {
        val events = mutableListOf<Pair<String, Map<String, Any?>>>()
        val errors = mutableListOf<Pair<String, Map<String, Any?>>>()

        override fun event(name: String, fields: Map<String, Any?>) {
            events += name to fields
        }

        override fun error(name: String, throwable: Throwable?, fields: Map<String, Any?>) {
            errors += name to fields
        }

        fun allFieldValues(): List<Any?> = events.flatMap { it.second.values } + errors.flatMap { it.second.values }
    }

    private class Env(capacity: Int = 1_000) {
        val conversationDao = FakeConversationDao()
        val messageDao = FakeMessageDao()
        val preferences = FakeAppPreferences()
        val streamClient = FakeModelStreamClient()
        val summaryDao = FakeContextSummaryDao()
        val completionClient = FakeModelCompletionClient()
        val logger = RecordingLogger()
        private var currentTime = 1_000L
        val config = ModelConfig(
            baseUrl = "https://example.com/api/",
            modelName = "demo-model",
            apiKey = "test-key",
            contextWindowTokens = capacity,
        )
        val repo = ChatRepositoryImpl(
            conversationDao = conversationDao,
            messageDao = messageDao,
            preferences = preferences,
            modelConfig = config,
            streamClient = streamClient,
            transactionRunner = ImmediateTransactionRunner(),
            logger = logger,
            summaryDao = summaryDao,
            summaryGenerator = ContextSummaryGenerator(completionClient),
            clock = { currentTime.also { currentTime += 10 } },
        )

        fun newRepo(capacity: Int = 1_000): ChatRepositoryImpl = ChatRepositoryImpl(
            conversationDao = conversationDao,
            messageDao = messageDao,
            preferences = preferences,
            modelConfig = config.copy(contextWindowTokens = capacity),
            streamClient = streamClient,
            transactionRunner = ImmediateTransactionRunner(),
            logger = logger,
            summaryDao = summaryDao,
            summaryGenerator = ContextSummaryGenerator(completionClient),
            clock = { currentTime.also { currentTime += 10 } },
        )

        suspend fun createConversationId(): Long = repo.createConversation()

        suspend fun seedHistory(
            conversationId: Long,
            count: Int,
            startId: Long = 1L,
            asciiLength: Int = 200,
        ): List<Long> {
            val ids = mutableListOf<Long>()
            for (index in 0 until count) {
                val id = startId + index
                val role = if (id % 2 == 1L) MessageRole.USER else MessageRole.ASSISTANT
                messageDao.insert(
                    MessageEntity(
                        id = id,
                        conversationId = conversationId,
                        role = role,
                        content = "M$id" + "a".repeat(asciiLength - 2),
                        status = if (role == MessageRole.USER) null else MessageStatus.COMPLETED,
                        createdAt = id,
                        updatedAt = id,
                    ),
                )
                ids += id
            }
            return ids
        }

        suspend fun insertPlaceholder(conversationId: Long, id: Long): Long {
            messageDao.insert(
                MessageEntity(
                    id = id,
                    conversationId = conversationId,
                    role = MessageRole.ASSISTANT,
                    content = "",
                    status = MessageStatus.GENERATING,
                    createdAt = id,
                    updatedAt = id,
                ),
            )
            return id
        }

        suspend fun insertSummary(
            conversationId: Long,
            coveredThrough: Long,
            content: String = "旧摘要",
            updatedAt: Long = 500L,
        ) {
            summaryDao.upsert(
                ContextSummaryEntity(
                    conversationId = conversationId,
                    content = content,
                    coveredThroughMessageId = coveredThrough,
                    updatedAt = updatedAt,
                ),
            )
        }

        suspend fun sent(conversationId: Long, text: String) =
            (repo.sendMessage(conversationId, text) as SendMessageOutcome.Sent).result
    }

    private fun policy(capacity: Int = 1_000) = ContextWindowPolicy(capacity = capacity)

    private fun buildMessage(id: Long, conversationId: Long, content: String = "M$id" + "a".repeat(198)) =
        MessageEntity(
            id = id,
            conversationId = conversationId,
            role = if (id % 2 == 1L) MessageRole.USER else MessageRole.ASSISTANT,
            content = content,
            status = if (id % 2 == 1L) null else MessageStatus.COMPLETED,
            createdAt = id,
            updatedAt = id,
        )

    @Test
    fun `US1 auto compaction emits Compacting persists summary and sends summary recent and current`() = runTest {
        val env = Env(capacity = 1_000)
        val conv = env.createConversationId()
        env.seedHistory(conv, count = 5)
        val newText = "NEW" + "a".repeat(197)
        val started = env.sent(conv, newText)
        val assistantId = started.assistantMessage.id
        env.streamClient.streamHandler = { _, _ ->
            flowOf(
                StreamEvent.Delta("回复"),
                StreamEvent.Completed,
            )
        }

        val events = env.repo.streamAssistantReply(conv, assistantId).toList()

        assertEquals(StreamEvent.Compacting, events.first())
        assertEquals(StreamEvent.Delta("回复"), events[1])
        assertEquals(StreamEvent.Completed, events.last())

        val summary = env.summaryDao.snapshot().single()
        assertEquals(conv, summary.conversationId)
        assertEquals("较早对话摘要", summary.content)
        assertEquals(2L, summary.coveredThroughMessageId)
        assertTrue(summary.updatedAt > 0)

        val request = env.streamClient.lastMessages!!
        assertEquals("system", request.first().role)
        assertTrue(request.first().content.startsWith(ContextPlanner.SUMMARY_PREFIX))
        assertEquals(listOf("user", "assistant", "user", "user"), request.drop(1).map { it.role })
        assertEquals("M3" + "a".repeat(198), request[1].content)
        assertEquals("M5" + "a".repeat(198), request[3].content)
        assertEquals(newText, request.last().content)

        val estimate = TokenEstimator.estimateRequestTokens(
            request.map { ContextRequestMessage(it.role, it.content) },
            policy(),
        )
        assertTrue(estimate <= policy().trigger)

        // Summary generation only sees older eligible history, not current/newer messages.
        val completionMessages = env.completionClient.calls.single().second
        val transcript = completionMessages.last().content
        assertTrue(transcript.contains("M1"))
        assertTrue(transcript.contains("M2"))
        assertFalse(transcript.contains("M3"))
        assertFalse(transcript.contains(newText))

        // Original stored messages remain intact; only the assistant turn stores the new reply.
        val stored = env.messageDao.snapshot().sortedBy { it.id }
        for (index in 0 until 5) {
            val original = stored[index]
            assertEquals(index + 1L, original.id)
            assertEquals("M${index + 1}" + "a".repeat(198), original.content)
        }
        assertEquals(newText, stored[5].content)
        assertEquals("回复", stored[6].content)
        assertEquals(MessageStatus.COMPLETED, stored[6].status)

        val logNames = env.logger.events.map { it.first }
        assertTrue(logNames.contains("compaction_started"))
        assertTrue(logNames.contains("summary_generated"))
        assertTrue(logNames.contains("compaction_completed"))
        val loggedValues = env.logger.allFieldValues()
        assertFalse(loggedValues.any { it.toString().contains("M1") || it.toString().contains("较早对话摘要") || it.toString().contains(newText) })
    }

    @Test
    fun `US1 under threshold does not compact and keeps v1 request sequence`() = runTest {
        val env = Env(capacity = 32_768)
        val conv = env.createConversationId()
        env.seedHistory(conv, count = 2)
        val started = env.sent(conv, "你好")
        env.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Delta("ok"), StreamEvent.Completed) }

        val events = env.repo.streamAssistantReply(conv, started.assistantMessage.id).toList()

        assertEquals(listOf(StreamEvent.Delta("ok"), StreamEvent.Completed), events)
        assertEquals(0, env.completionClient.callCount)
        assertTrue(env.summaryDao.snapshot().isEmpty())
        val request = env.streamClient.lastMessages!!
        assertEquals(3, request.size)
        assertTrue(request.all { it.role == "user" || it.role == "assistant" })
        assertEquals("你好", request.last().content)
    }

    @Test
    fun `US2 summary persists across repository restart and is reused without regeneration`() = runTest {
        val env = Env(capacity = 1_000)
        val conv = env.createConversationId()
        env.seedHistory(conv, count = 5)
        val first = env.sent(conv, "NEW1" + "a".repeat(196))
        env.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Delta("回复"), StreamEvent.Completed) }
        env.repo.streamAssistantReply(conv, first.assistantMessage.id).toList()
        assertEquals(1, env.completionClient.callCount)

        val restarted = env.newRepo(capacity = 4_000)
        val second = (restarted.sendMessage(conv, "NEW2" + "a".repeat(196)) as SendMessageOutcome.Sent).result
        env.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Delta("reply2"), StreamEvent.Completed) }
        val events = restarted.streamAssistantReply(conv, second.assistantMessage.id).toList()

        assertTrue(events.none { it == StreamEvent.Compacting })
        assertEquals(1, env.completionClient.callCount)
        val request = env.streamClient.lastMessages!!
        assertEquals("system", request.first().role)
        assertTrue(request.first().content.contains("较早对话摘要"))
        assertEquals("M3" + "a".repeat(198), request[1].content)
        assertEquals("NEW2" + "a".repeat(196), request.last().content)
        assertEquals(1, env.summaryDao.snapshot().size)
    }

    @Test
    fun `US2 second compaction folds existing summary with only newly eligible messages`() = runTest {
        val env = Env(capacity = 1_000)
        val conv = env.createConversationId()
        env.seedHistory(conv, count = 5)
        val first = env.sent(conv, "NEW1" + "a".repeat(196))
        env.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Delta("回复"), StreamEvent.Completed) }
        env.repo.streamAssistantReply(conv, first.assistantMessage.id).toList()
        val firstSummary = env.summaryDao.snapshot().single()
        assertEquals(2L, firstSummary.coveredThroughMessageId)
        assertEquals(1, env.completionClient.callCount)

        env.completionClient.handler = { _, _ -> CompletionResult.Success("合并摘要") }
        val second = env.sent(conv, "NEW2" + "a".repeat(196))
        env.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Delta("reply2"), StreamEvent.Completed) }
        val events = env.repo.streamAssistantReply(conv, second.assistantMessage.id).toList()

        assertEquals(StreamEvent.Compacting, events.first())
        assertEquals(2, env.completionClient.callCount)
        val foldInput = env.completionClient.calls.last().second.last().content
        assertTrue(foldInput.contains("已有摘要"))
        assertTrue(foldInput.contains("较早对话摘要"))
        assertTrue(foldInput.contains("M3"))
        assertTrue(foldInput.contains("M4"))
        assertFalse(foldInput.contains("M1"))
        assertFalse(foldInput.contains("M2"))
        assertFalse(foldInput.contains("NEW2"))

        val updated = env.summaryDao.snapshot().single()
        assertEquals("合并摘要", updated.content)
        assertEquals(4L, updated.coveredThroughMessageId)
        assertTrue(updated.updatedAt > firstSummary.updatedAt)
    }

    @Test
    fun `US2 conversations are isolated for summaries and request context`() = runTest {
        val env = Env(capacity = 1_000)
        val convA = env.createConversationId()
        env.seedHistory(convA, count = 5)
        val firstA = env.sent(convA, "A-NEW" + "a".repeat(195))
        env.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Delta("replyA"), StreamEvent.Completed) }
        env.repo.streamAssistantReply(convA, firstA.assistantMessage.id).toList()
        assertEquals(1, env.summaryDao.snapshot().size)

        val convB = env.createConversationId()
        env.seedHistory(convB, count = 1, startId = 50L)
        val firstB = env.sent(convB, "B-NEW" + "b".repeat(195))
        env.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Delta("replyB"), StreamEvent.Completed) }
        env.repo.streamAssistantReply(convB, firstB.assistantMessage.id).toList()

        val requestB = env.streamClient.lastMessages!!
        assertTrue(requestB.none { it.role == "system" })
        assertTrue(requestB.none { it.content.contains("较早对话摘要") || it.content.contains("A-NEW") })
        assertEquals(listOf("B-NEW" + "b".repeat(195)), requestB.filter { it.role == "user" }.map { it.content }.takeLast(1))
        val usageB = env.repo.observeContextUsage(convB).first()
        assertFalse(usageB.isCompacted)
        val usageA = env.repo.observeContextUsage(convA).first()
        assertTrue(usageA.isCompacted)
    }

    @Test
    fun `US2 retry reuses summary without duplicate summary or duplicate context`() = runTest {
        val env = Env(capacity = 1_000)
        val conv = env.createConversationId()
        env.seedHistory(conv, count = 5)
        val first = env.sent(conv, "NEW1" + "a".repeat(196))
        env.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Delta("回复"), StreamEvent.Completed) }
        env.repo.streamAssistantReply(conv, first.assistantMessage.id).toList()
        val summaryBefore = env.summaryDao.snapshot().single()
        val callsBefore = env.completionClient.callCount

        val assistantId = first.assistantMessage.id
        env.messageDao.updateContentAndStatus(assistantId, "partial", MessageStatus.FAILED, 9_000L)
        assertTrue(env.repo.retryMessage(conv, assistantId))
        env.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Delta("重试回复"), StreamEvent.Completed) }
        val events = env.repo.streamAssistantReply(conv, assistantId).toList()

        assertTrue(events.none { it == StreamEvent.Compacting })
        assertEquals(callsBefore, env.completionClient.callCount)
        val summaryAfter = env.summaryDao.snapshot().single()
        assertEquals(summaryBefore, summaryAfter)
        val request = env.streamClient.lastMessages!!
        val summaryMessages = request.filter { it.role == "system" }
        assertEquals(1, summaryMessages.size)
        assertEquals(5, request.size) // system summary + M3, M4, M5, NEW1; excludes retried assistant id 7
        assertEquals("M3" + "a".repeat(198), request[1].content)
        val stored = env.messageDao.snapshot().sortedBy { it.id }
        assertEquals(7, stored.size)
        assertEquals(MessageStatus.COMPLETED, stored.last().status)
    }

    @Test
    fun `US3 summary failure falls back to deterministic hard limit trimming and preserves old summary`() = runTest {
        val env = Env(capacity = 1_000)
        val conv = env.createConversationId()
        env.seedHistory(conv, count = 5)
        env.insertSummary(conv, coveredThrough = 2L, content = "旧摘要", updatedAt = 500L)
        env.seedHistory(conv, count = 3, startId = 6L) // ids 6..8 after coverage
        env.insertPlaceholder(conv, 9L)
        env.completionClient.handler = { _, _ -> CompletionResult.Failed(StreamFailure.NetworkUnavailable) }
        env.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Delta("继续回复"), StreamEvent.Completed) }

        val events = env.repo.streamAssistantReply(conv, 9L).toList()

        assertEquals(StreamEvent.Compacting, events.first())
        assertTrue(events.any { it is StreamEvent.Delta })
        assertTrue(events.last() is StreamEvent.Completed)

        val summary = env.summaryDao.snapshot().single()
        assertEquals("旧摘要", summary.content)
        assertEquals(2L, summary.coveredThroughMessageId)
        assertEquals(500L, summary.updatedAt)

        val request = env.streamClient.lastMessages!!
        assertEquals("system", request.first().role)
        assertTrue(request.first().content.contains("旧摘要"))
        assertEquals("M8" + "a".repeat(198), request.last().content)
        assertFalse(request.any { it.content.startsWith("M3") })
        val estimate = TokenEstimator.estimateRequestTokens(
            request.map { ContextRequestMessage(it.role, it.content) },
            policy(),
        )
        assertTrue(estimate <= policy().hardLimit)
        assertTrue(env.logger.errors.any { it.first == "compaction_failed" })
        assertTrue(env.logger.events.any { it.first == "compaction_fallback_trimmed" })
        assertEquals(MessageStatus.COMPLETED, env.messageDao.getById(9L)!!.status)
    }

    @Test
    fun `US3 summary failure without old summary falls back and later compaction retries successfully`() = runTest {
        val env = Env(capacity = 1_000)
        val conv = env.createConversationId()
        env.seedHistory(conv, count = 5)
        val started = env.sent(conv, "NEW" + "a".repeat(197))
        env.completionClient.handler = { _, _ -> CompletionResult.Failed(StreamFailure.StreamError) }
        env.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Delta("reply"), StreamEvent.Completed) }
        env.repo.streamAssistantReply(conv, started.assistantMessage.id).toList()
        assertTrue(env.summaryDao.snapshot().isEmpty())
        val fallbackRequest = env.streamClient.lastMessages!!
        assertEquals(5, fallbackRequest.size) // baseline trimmed oldest message to fit hard limit
        assertFalse(fallbackRequest.any { it.content.startsWith("M1") })
        assertEquals("NEW" + "a".repeat(197), fallbackRequest.last().content)
        assertTrue(
            TokenEstimator.estimateRequestTokens(
                fallbackRequest.map { ContextRequestMessage(it.role, it.content) },
                policy(),
            ) <= policy().hardLimit,
        )

        env.completionClient.handler = { _, _ -> CompletionResult.Success("重试摘要") }
        val second = env.sent(conv, "NEXT" + "a".repeat(196))
        env.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Delta("reply2"), StreamEvent.Completed) }
        val events = env.repo.streamAssistantReply(conv, second.assistantMessage.id).toList()

        assertEquals(StreamEvent.Compacting, events.first())
        val summary = env.summaryDao.snapshot().single()
        assertEquals("重试摘要", summary.content)
        assertTrue(summary.coveredThroughMessageId >= 1L)
    }

    @Test
    fun `US3 summary failure with no eligible and over hard limit yields ContextTooLong`() = runTest {
        val env = Env(capacity = 1_000)
        val conv = env.createConversationId()
        // Legacy oversized user message inserted directly (bypasses send pre-check).
        env.messageDao.insert(buildMessage(1L, conv, content = "x".repeat(1_400)))
        env.insertPlaceholder(conv, 2L)

        val events = env.repo.streamAssistantReply(conv, 2L).toList()

        assertEquals(listOf(StreamEvent.Failed(StreamFailure.ContextTooLong)), events)
        assertEquals(0, env.streamClient.callCount)
        assertEquals(0, env.completionClient.callCount)
        val failed = env.messageDao.getById(2L)!!
        assertEquals(MessageStatus.FAILED, failed.status)
    }

    @Test
    fun `US3 cancellation during summary generation writes no summary and removes placeholder`() = runTest {
        val env = Env(capacity = 1_000)
        val conv = env.createConversationId()
        env.seedHistory(conv, count = 5)
        val started = env.sent(conv, "NEW" + "a".repeat(197))
        env.completionClient.handler = { _, _ -> awaitCancellation() }
        val assistantId = started.assistantMessage.id
        val seenEvents = mutableListOf<StreamEvent>()

        val job = launch {
            try {
                env.repo.streamAssistantReply(conv, assistantId).collect { seenEvents += it }
            } catch (e: CancellationException) {
                throw e
            }
        }
        runCurrent()
        assertEquals(StreamEvent.Compacting, seenEvents.firstOrNull())
        job.cancelAndJoin()

        assertTrue(env.summaryDao.snapshot().isEmpty())
        assertNull(env.messageDao.getById(assistantId))
        assertEquals(0, env.streamClient.callCount)
        assertTrue(env.logger.events.any { it.first == "compaction_cancelled" })
    }

    @Test
    fun `US3 concurrent manual compaction calls produce a single summary request`() = runTest {
        val env = Env(capacity = 1_000)
        val conv = env.createConversationId()
        env.seedHistory(conv, count = 6)
        env.completionClient.handler = { _, _ ->
            delay(100)
            CompletionResult.Success("并发摘要")
        }
        val outcomes = mutableListOf<ManualCompactionOutcome>()
        val first = launch { outcomes += env.repo.compactContext(conv) }
        val second = launch { outcomes += env.repo.compactContext(conv) }
        advanceUntilIdle()
        first.join()
        second.join()

        assertEquals(1, env.completionClient.callCount)
        assertEquals(1, env.summaryDao.snapshot().size)
        assertTrue(outcomes.contains(ManualCompactionOutcome.Completed))
        assertTrue(outcomes.contains(ManualCompactionOutcome.NothingToCompact))
    }

    @Test
    fun `US3 sendMessage rejects oversized input before any write`() = runTest {
        val env = Env(capacity = 1_000)
        val conv = env.createConversationId()
        val before = env.repo.getConversation(conv)!!
        val tooLong = "x".repeat(1_400)

        val outcome = env.repo.sendMessage(conv, tooLong)

        assertTrue(outcome is SendMessageOutcome.TooLong)
        assertTrue(env.messageDao.snapshot().isEmpty())
        val after = env.repo.getConversation(conv)!!
        assertEquals(before, after)
        assertEquals(0, env.streamClient.callCount)
        assertTrue(env.logger.events.any { it.first == "context_too_long_rejected" })
        assertTrue(env.repo.sendMessage(conv, "   ") is SendMessageOutcome.Ignored)
        assertTrue(env.repo.sendMessage(999L, "hi") is SendMessageOutcome.Ignored)
        assertTrue(env.repo.sendMessage(conv, "ok") is SendMessageOutcome.Sent)
    }

    @Test
    fun `blank stored summary is treated as no summary by callers`() = runTest {
        val env = Env(capacity = 1_000)
        val conv = env.createConversationId()
        env.seedHistory(conv, count = 5)
        env.insertSummary(conv, coveredThrough = 2L, content = "   ", updatedAt = 500L)
        val started = env.sent(conv, "NEW" + "a".repeat(197))
        env.completionClient.handler = { _, _ -> CompletionResult.Success("有效摘要") }
        env.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Delta("回复"), StreamEvent.Completed) }

        env.repo.streamAssistantReply(conv, started.assistantMessage.id).toList()

        assertEquals("有效摘要", env.summaryDao.snapshot().single().content)
        val request = env.streamClient.lastMessages!!
        assertEquals(1, request.count { it.role == "system" })
        assertTrue(request.first().content.contains("有效摘要"))
        val usageBefore = env.repo.observeContextUsage(conv).first()
        assertTrue(usageBefore.isCompacted)
    }

    @Test
    fun `US4 observeContextUsage reports usage compacted state and manual eligibility`() = runTest {
        val env = Env(capacity = 1_000)
        val conv = env.createConversationId()
        env.seedHistory(conv, count = 6)

        val before = env.repo.observeContextUsage(conv).first()
        assertFalse(before.isCompacted)
        assertTrue(before.canCompact)
        val baselineEstimate = policy().requestOverheadTokens + 6 * 108
        assertEquals((baselineEstimate * 100 / policy().capacity).coerceIn(0, 100), before.usagePercent)

        env.insertSummary(conv, coveredThrough = 2L, content = "较早对话摘要")
        val after = env.repo.observeContextUsage(conv).first()
        assertTrue(after.isCompacted)
        assertFalse(after.canCompact) // only 4 messages remain after coverage, all retained
        assertTrue(after.usagePercent in 0..100)
        assertTrue(after.usagePercent < before.usagePercent)

        val emptyConv = env.createConversationId()
        val empty = env.repo.observeContextUsage(emptyConv).first()
        assertEquals(policy().requestOverheadTokens * 100 / policy().capacity, empty.usagePercent)
        assertFalse(empty.isCompacted)
        assertFalse(empty.canCompact)
    }

    @Test
    fun `US4 manual compaction compacts eligible history incrementally and returns NothingToCompact when done`() = runTest {
        val env = Env(capacity = 1_000)
        val conv = env.createConversationId()
        env.seedHistory(conv, count = 6)
        env.completionClient.handler = { _, _ -> CompletionResult.Success("手动摘要") }

        val first = env.repo.compactContext(conv)
        assertEquals(ManualCompactionOutcome.Completed, first)
        assertEquals(1, env.completionClient.callCount)
        val firstSummary = env.summaryDao.snapshot().single()
        assertEquals("手动摘要", firstSummary.content)
        assertEquals(2L, firstSummary.coveredThroughMessageId)
        assertEquals(6, env.messageDao.snapshot().size)

        val second = env.repo.compactContext(conv)
        assertEquals(ManualCompactionOutcome.NothingToCompact, second)
        assertEquals(1, env.completionClient.callCount)

        env.seedHistory(conv, count = 2, startId = 7L)
        env.completionClient.handler = { _, _ -> CompletionResult.Success("手动摘要二") }
        val third = env.repo.compactContext(conv)
        assertEquals(ManualCompactionOutcome.Completed, third)
        assertEquals(2, env.completionClient.callCount)
        val foldInput = env.completionClient.calls.last().second.last().content
        assertTrue(foldInput.contains("手动摘要"))
        assertTrue(foldInput.contains("M3"))
        assertTrue(foldInput.contains("M4"))
        assertFalse(foldInput.contains("M1"))
        assertEquals(4L, env.summaryDao.snapshot().single().coveredThroughMessageId)
        assertEquals("手动摘要二", env.summaryDao.snapshot().single().content)
    }

    @Test
    fun `US4 manual compaction failure leaves summary and messages unchanged`() = runTest {
        val env = Env(capacity = 1_000)
        val conv = env.createConversationId()
        env.seedHistory(conv, count = 8)
        env.insertSummary(conv, coveredThrough = 2L, content = "旧摘要", updatedAt = 500L)
        env.completionClient.handler = { _, _ -> CompletionResult.Failed(StreamFailure.Timeout) }

        val outcome = env.repo.compactContext(conv)

        assertEquals(ManualCompactionOutcome.Failed, outcome)
        val summary = env.summaryDao.snapshot().single()
        assertEquals("旧摘要", summary.content)
        assertEquals(2L, summary.coveredThroughMessageId)
        assertEquals(500L, summary.updatedAt)
        assertEquals(8, env.messageDao.snapshot().size)
        assertTrue(env.logger.errors.any { it.first == "compaction_failed" })
    }

    @Test
    fun `US4 manual compaction cancellation writes nothing and is isolated from other conversations`() = runTest {
        val env = Env(capacity = 1_000)
        val convA = env.createConversationId()
        env.seedHistory(convA, count = 6, startId = 1L)
        val convB = env.createConversationId()
        env.seedHistory(convB, count = 6, startId = 20L)
        env.completionClient.handler = { _, _ -> awaitCancellation() }

        var cancelled = false
        val job = launch {
            try {
                env.repo.compactContext(convA)
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            }
        }
        runCurrent()
        job.cancelAndJoin()

        assertTrue(cancelled)
        assertTrue(env.summaryDao.snapshot().isEmpty())
        assertEquals(6, env.messageDao.snapshot().count { it.conversationId == convA })

        env.completionClient.handler = { _, _ -> CompletionResult.Success("B摘要") }
        val outcomeB = env.repo.compactContext(convB)
        assertEquals(ManualCompactionOutcome.Completed, outcomeB)
        val summaryB = env.summaryDao.snapshot().single()
        assertEquals(convB, summaryB.conversationId)
        assertEquals("B摘要", summaryB.content)
    }

}
