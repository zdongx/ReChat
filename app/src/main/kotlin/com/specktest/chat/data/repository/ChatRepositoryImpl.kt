package com.specktest.chat.data.repository

import com.specktest.chat.config.ModelConfig
import com.specktest.chat.data.local.ContextSummaryDao
import com.specktest.chat.data.local.ConversationDao
import com.specktest.chat.data.local.MessageDao
import com.specktest.chat.data.local.TransactionRunner
import com.specktest.chat.data.local.entities.ContextSummaryEntity
import com.specktest.chat.data.local.entities.ConversationEntity
import com.specktest.chat.data.local.entities.ConversationWithPreview
import com.specktest.chat.data.local.entities.MessageEntity
import com.specktest.chat.data.prefs.AppPreferences
import com.specktest.chat.data.remote.ChatMessageDto
import com.specktest.chat.data.remote.ModelStreamClient
import com.specktest.chat.domain.StreamEvent
import com.specktest.chat.domain.StreamFailure
import com.specktest.chat.domain.context.ContextPlan
import com.specktest.chat.domain.context.ContextPlanner
import com.specktest.chat.domain.context.ContextRequestMessage
import com.specktest.chat.domain.context.ContextWindowPolicy
import com.specktest.chat.domain.models.ContextSummary
import com.specktest.chat.domain.models.ContextUsage
import com.specktest.chat.domain.models.Conversation
import com.specktest.chat.domain.models.DEFAULT_CONVERSATION_TITLE
import com.specktest.chat.domain.models.Message
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.domain.repository.ChatRepository
import com.specktest.chat.domain.repository.ManualCompactionOutcome
import com.specktest.chat.domain.repository.SendMessageOutcome
import com.specktest.chat.domain.repository.SendMessageResult
import com.specktest.chat.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal fun deriveConversationTitle(text: String): String {
    val normalized = text.trim().replace(Regex("\\s+"), " ")
    if (normalized.isEmpty()) return DEFAULT_CONVERSATION_TITLE
    return if (normalized.length <= 20) normalized else normalized.take(20) + "…"
}

private fun ConversationEntity.toDomain(): Conversation = Conversation(
    id = id,
    title = title,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

private fun ConversationWithPreview.toDomain(): Conversation = conversation.toDomain().copy(
    lastMessagePreview = lastPreview,
)

private fun MessageEntity.toDomain(): Message = Message(
    id = id,
    conversationId = conversationId,
    role = role,
    content = content,
    status = status,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

private fun ContextSummaryEntity.toDomain(): ContextSummary = ContextSummary(
    conversationId = conversationId,
    content = content,
    coveredThroughMessageId = coveredThroughMessageId,
    updatedAt = updatedAt,
)

private fun List<ContextRequestMessage>.toDtos(): List<ChatMessageDto> = map { message ->
    ChatMessageDto(role = message.role, content = message.content)
}

private fun StreamFailure.logName(): String = when (this) {
    StreamFailure.MissingConfig -> "MissingConfig"
    StreamFailure.NetworkUnavailable -> "NetworkUnavailable"
    StreamFailure.Timeout -> "Timeout"
    StreamFailure.StreamError -> "StreamError"
    StreamFailure.ContextTooLong -> "ContextTooLong"
    is StreamFailure.HttpError -> "HttpError"
}

private class StreamTerminatedException : Exception()

private sealed interface PreparedContext {
    data class Ready(val messages: List<ChatMessageDto>, val estimatedTokens: Int) : PreparedContext
    data object TooLong : PreparedContext
}

class ChatRepositoryImpl(
    private val conversationDao: ConversationDao,
    private val messageDao: MessageDao,
    private val preferences: AppPreferences,
    private val modelConfig: ModelConfig,
    private val streamClient: ModelStreamClient,
    private val transactionRunner: TransactionRunner,
    private val logger: AppLogger,
    private val summaryDao: ContextSummaryDao,
    private val summaryGenerator: ContextSummaryGenerator,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : ChatRepository {

    private val compactionMutex = Mutex()

    override fun observeConversations(): Flow<List<Conversation>> =
        conversationDao.observeConversationsWithPreview().map { rows -> rows.map { it.toDomain() } }

    override fun observeConversation(conversationId: Long): Flow<Conversation?> =
        conversationDao.observeById(conversationId).map { it?.toDomain() }

    override fun observeMessages(conversationId: Long): Flow<List<Message>> =
        messageDao.observeMessages(conversationId).map { entities -> entities.map { it.toDomain() } }

    override fun observeLastActiveConversationId(): Flow<Long?> =
        preferences.lastActiveConversationId

    override suspend fun getLastActiveConversationId(): Long? =
        preferences.lastActiveConversationId.first()

    override suspend fun setLastActiveConversationId(conversationId: Long) {
        preferences.setLastActiveConversationId(conversationId)
    }

    override suspend fun getConversation(conversationId: Long): Conversation? =
        conversationDao.getById(conversationId)?.toDomain()

    override suspend fun createConversation(): Long {
        val now = clock()
        val id = conversationDao.insert(
            ConversationEntity(
                title = DEFAULT_CONVERSATION_TITLE,
                createdAt = now,
                updatedAt = now,
            ),
        )
        logger.event("conversation_created", mapOf("conversationId" to id))
        return id
    }

    override suspend fun markGeneratingAsInterrupted(): Int {
        val now = clock()
        val count = messageDao.markGeneratingAsInterrupted(now)
        if (count > 0) {
            logger.event("messages_marked_interrupted", mapOf("source" to count))
        }
        return count
    }

    override suspend fun sendMessage(
        conversationId: Long,
        text: String,
    ): SendMessageOutcome {
        if (text.isBlank()) return SendMessageOutcome.Ignored
        val conversation = conversationDao.getById(conversationId)
            ?: return SendMessageOutcome.Ignored
        val policy = policy()
        if (ContextPlanner.isMessageTooLong(text, policy)) {
            logger.event("context_too_long_rejected", mapOf("conversationId" to conversationId))
            return SendMessageOutcome.TooLong
        }
        val now = clock()

        return transactionRunner.run {
            val userEntity = MessageEntity(
                conversationId = conversationId,
                role = MessageRole.USER,
                content = text,
                status = null,
                createdAt = now,
                updatedAt = now,
            )
            val userId = messageDao.insert(userEntity)

            val assistantEntity = MessageEntity(
                conversationId = conversationId,
                role = MessageRole.ASSISTANT,
                content = "",
                status = MessageStatus.GENERATING,
                createdAt = now,
                updatedAt = now,
            )
            val assistantId = messageDao.insert(assistantEntity)

            val title = if (conversation.title.isBlank() || conversation.title == DEFAULT_CONVERSATION_TITLE) {
                deriveConversationTitle(text)
            } else {
                conversation.title
            }
            conversationDao.updateTitleAndUpdatedAt(conversationId, title, now)

            SendMessageOutcome.Sent(
                SendMessageResult(
                    userMessage = userEntity.copy(id = userId).toDomain(),
                    assistantMessage = assistantEntity.copy(id = assistantId).toDomain(),
                ),
            )
        }
    }

    override fun streamAssistantReply(
        conversationId: Long,
        assistantMessageId: Long,
    ): Flow<StreamEvent> = flow {
        val policy = policy()
        val accumulated = StringBuilder()
        var terminal = false
        var streamingStarted = false
        var compactionInProgress = false

        logger.event(
            "stream_requested",
            mapOf("conversationId" to conversationId, "messageId" to assistantMessageId),
        )

        try {
            val prepared = prepareRequestForStream(
                conversationId = conversationId,
                assistantMessageId = assistantMessageId,
                policy = policy,
                emit = { event ->
                    if (event == StreamEvent.Compacting) compactionInProgress = true
                    emit(event)
                },
            )
            when (prepared) {
                is PreparedContext.TooLong -> {
                    val now = clock()
                    messageDao.updateContentAndStatus(
                        id = assistantMessageId,
                        content = accumulated.toString(),
                        status = MessageStatus.FAILED,
                        updatedAt = now,
                    )
                    conversationDao.updateUpdatedAt(conversationId, now)
                    terminal = true
                    logger.error(
                        "stream_failed",
                        fields = mapOf(
                            "conversationId" to conversationId,
                            "messageId" to assistantMessageId,
                            "errorType" to StreamFailure.ContextTooLong.logName(),
                        ),
                    )
                    emit(StreamEvent.Failed(StreamFailure.ContextTooLong))
                }

                is PreparedContext.Ready -> {
                    streamingStarted = true
                    try {
                        streamClient.stream(modelConfig, prepared.messages).collect { event ->
                            when (event) {
                                is StreamEvent.Delta -> {
                                    accumulated.append(event.text)
                                    emit(event)
                                }

                                StreamEvent.Compacting -> Unit

                                StreamEvent.Completed -> {
                                    val now = clock()
                                    messageDao.updateContentAndStatus(
                                        id = assistantMessageId,
                                        content = accumulated.toString(),
                                        status = MessageStatus.COMPLETED,
                                        updatedAt = now,
                                    )
                                    conversationDao.updateUpdatedAt(conversationId, now)
                                    terminal = true
                                    emit(event)
                                    throw StreamTerminatedException()
                                }

                                is StreamEvent.Failed -> {
                                    val now = clock()
                                    messageDao.updateContentAndStatus(
                                        id = assistantMessageId,
                                        content = accumulated.toString(),
                                        status = MessageStatus.FAILED,
                                        updatedAt = now,
                                    )
                                    conversationDao.updateUpdatedAt(conversationId, now)
                                    terminal = true
                                    emit(event)
                                    throw StreamTerminatedException()
                                }
                            }
                        }
                    } catch (_: StreamTerminatedException) {
                        // Terminal event already persisted and emitted; stop collecting upstream.
                    }

                    if (!terminal) {
                        val now = clock()
                        messageDao.updateContentAndStatus(
                            id = assistantMessageId,
                            content = accumulated.toString(),
                            status = MessageStatus.FAILED,
                            updatedAt = now,
                        )
                        conversationDao.updateUpdatedAt(conversationId, now)
                        terminal = true
                        emit(StreamEvent.Failed(StreamFailure.StreamError))
                    }
                }
            }
        } catch (e: CancellationException) {
            if (compactionInProgress && !streamingStarted) {
                logger.event(
                    "compaction_cancelled",
                    mapOf("conversationId" to conversationId, "phase" to "auto"),
                )
            }
            withContext(NonCancellable) {
                persistStopped(conversationId, assistantMessageId, accumulated.toString())
            }
            throw e
        }
    }

    private suspend fun prepareRequestForStream(
        conversationId: Long,
        assistantMessageId: Long,
        policy: ContextWindowPolicy,
        emit: suspend (StreamEvent) -> Unit,
    ): PreparedContext {
        suspend fun readMessages(): List<Message> = messageDao.getMessages(conversationId)
            .filter { it.id < assistantMessageId && it.content.isNotBlank() }
            .map { it.toDomain() }

        suspend fun readSummary(): ContextSummary? = summaryDao.getSummary(conversationId)
            ?.toDomain()
            ?.let { ContextPlanner.effectiveSummary(it) }

        val initialPlan = ContextPlanner.planAuto(readMessages(), readSummary(), policy)
        return when (initialPlan) {
            is ContextPlan.NoCompaction -> {
                if (initialPlan.trimsApplied > 0) {
                    logFallbackTrim(conversationId, initialPlan.trimsApplied)
                }
                PreparedContext.Ready(
                    messages = initialPlan.requestMessages.toDtos(),
                    estimatedTokens = initialPlan.estimatedTokens,
                )
            }

            ContextPlan.TooLongForWindow -> PreparedContext.TooLong

            is ContextPlan.ManualCompact -> PreparedContext.TooLong

            is ContextPlan.Compact -> compactionMutex.withLock {
                val messages = readMessages()
                val summary = readSummary()
                when (val plan = ContextPlanner.planAuto(messages, summary, policy)) {
                    is ContextPlan.NoCompaction -> {
                        if (plan.trimsApplied > 0) {
                            logFallbackTrim(conversationId, plan.trimsApplied)
                        }
                        PreparedContext.Ready(
                            messages = plan.requestMessages.toDtos(),
                            estimatedTokens = plan.estimatedTokens,
                        )
                    }

                    ContextPlan.TooLongForWindow -> PreparedContext.TooLong

                    is ContextPlan.ManualCompact -> PreparedContext.TooLong

                    is ContextPlan.Compact -> runAutoCompaction(
                        conversationId = conversationId,
                        plan = plan,
                        policy = policy,
                        emit = emit,
                    )
                }
            }
        }
    }

    private suspend fun runAutoCompaction(
        conversationId: Long,
        plan: ContextPlan.Compact,
        policy: ContextWindowPolicy,
        emit: suspend (StreamEvent) -> Unit,
    ): PreparedContext {
        val eligible = plan.eligibleMessages
        val existingSummary = plan.existingSummary
        val startedAt = clock()
        emit(StreamEvent.Compacting)
        logger.event(
            "compaction_started",
            mapOf(
                "conversationId" to conversationId,
                "phase" to "auto",
                "messageCount" to eligible.size,
            ),
        )
        val outcome = summaryGenerator.generate(
            config = modelConfig,
            existingSummary = existingSummary?.content,
            eligibleMessages = eligible,
            policy = policy,
        )
        return when (outcome) {
            is SummaryGenerationResult.Success -> {
                currentCoroutineContext().ensureActive()
                val now = clock()
                val coveredThrough = eligible.last().id
                summaryDao.upsert(
                    ContextSummaryEntity(
                        conversationId = conversationId,
                        content = outcome.content,
                        coveredThroughMessageId = coveredThrough,
                        updatedAt = now,
                    ),
                )
                logger.event(
                    "summary_generated",
                    mapOf(
                        "conversationId" to conversationId,
                        "coveredCount" to eligible.size,
                        "chunkCount" to outcome.chunkCount,
                        "durationMs" to (now - startedAt),
                    ),
                )
                val assembled = ContextPlanner.assembleRequest(
                    summaryContent = outcome.content,
                    retainedMessages = plan.retainedMessages,
                    policy = policy,
                    targetLimit = policy.trigger,
                )
                if (assembled == null) {
                    logger.error(
                        "compaction_failed",
                        fields = mapOf(
                            "conversationId" to conversationId,
                            "errorType" to "ContextTooLong",
                            "phase" to "auto",
                            "durationMs" to (clock() - startedAt),
                        ),
                    )
                    PreparedContext.TooLong
                } else {
                    val usagePercent =
                        (assembled.estimatedTokens * 100 / policy.capacity).coerceIn(0, 100)
                    logger.event(
                        "compaction_completed",
                        mapOf(
                            "conversationId" to conversationId,
                            "coveredCount" to eligible.size,
                            "durationMs" to (clock() - startedAt),
                            "usagePercent" to usagePercent,
                        ),
                    )
                    if (assembled.trimsApplied > 0) {
                        logFallbackTrim(conversationId, assembled.trimsApplied)
                    }
                    PreparedContext.Ready(
                        messages = assembled.messages.toDtos(),
                        estimatedTokens = assembled.estimatedTokens,
                    )
                }
            }

            is SummaryGenerationResult.Failure -> {
                val duration = clock() - startedAt
                logger.error(
                    "compaction_failed",
                    fields = mapOf(
                        "conversationId" to conversationId,
                        "errorType" to outcome.failure.logName(),
                        "phase" to "auto",
                        "durationMs" to duration,
                    ),
                )
                val allAfterCoverage = (plan.eligibleMessages + plan.retainedMessages).sortedBy { it.id }
                val fallback = ContextPlanner.assembleRequest(
                    summaryContent = existingSummary?.content,
                    retainedMessages = allAfterCoverage,
                    policy = policy,
                    targetLimit = policy.hardLimit,
                )
                if (fallback == null) {
                    PreparedContext.TooLong
                } else {
                    if (fallback.trimsApplied > 0) {
                        logFallbackTrim(conversationId, fallback.trimsApplied)
                    }
                    PreparedContext.Ready(
                        messages = fallback.messages.toDtos(),
                        estimatedTokens = fallback.estimatedTokens,
                    )
                }
            }
        }
    }

    override fun observeContextUsage(conversationId: Long): Flow<ContextUsage> =
        combine(
            messageDao.observeMessages(conversationId),
            summaryDao.observeSummary(conversationId),
        ) { entities, summaryEntity ->
            val policy = policy()
            val messages = entities.map { it.toDomain() }
            val effectiveSummary = summaryEntity
                ?.toDomain()
                ?.let { ContextPlanner.effectiveSummary(it) }
            val estimate = ContextPlanner.estimateBaselineTokens(messages, effectiveSummary, policy)
            val usagePercent = (estimate * 100 / policy.capacity).coerceIn(0, 100)
            ContextUsage(
                usagePercent = usagePercent,
                isCompacted = effectiveSummary != null,
                canCompact = ContextPlanner.canCompactManually(messages, effectiveSummary, policy),
            )
        }

    override suspend fun compactContext(conversationId: Long): ManualCompactionOutcome {
        val policy = policy()
        return compactionMutex.withLock {
            val messages = messageDao.getMessages(conversationId)
                .filter { it.content.isNotBlank() }
                .map { it.toDomain() }
            val summary = summaryDao.getSummary(conversationId)
                ?.toDomain()
                ?.let { ContextPlanner.effectiveSummary(it) }
            val plan = ContextPlanner.planManual(messages, summary, policy)
            if (plan.eligibleMessages.isEmpty()) {
                return@withLock ManualCompactionOutcome.NothingToCompact
            }
            val startedAt = clock()
            logger.event(
                "compaction_started",
                mapOf(
                    "conversationId" to conversationId,
                    "phase" to "manual",
                    "messageCount" to plan.eligibleMessages.size,
                ),
            )
            try {
                val outcome = summaryGenerator.generate(
                    config = modelConfig,
                    existingSummary = plan.existingSummary?.content,
                    eligibleMessages = plan.eligibleMessages,
                    policy = policy,
                )
                when (outcome) {
                    is SummaryGenerationResult.Success -> {
                        currentCoroutineContext().ensureActive()
                        val now = clock()
                        summaryDao.upsert(
                            ContextSummaryEntity(
                                conversationId = conversationId,
                                content = outcome.content,
                                coveredThroughMessageId = plan.eligibleMessages.last().id,
                                updatedAt = now,
                            ),
                        )
                        logger.event(
                            "summary_generated",
                            mapOf(
                                "conversationId" to conversationId,
                                "coveredCount" to plan.eligibleMessages.size,
                                "chunkCount" to outcome.chunkCount,
                                "durationMs" to (now - startedAt),
                            ),
                        )
                        logger.event(
                            "compaction_completed",
                            mapOf(
                                "conversationId" to conversationId,
                                "coveredCount" to plan.eligibleMessages.size,
                                "durationMs" to (clock() - startedAt),
                            ),
                        )
                        ManualCompactionOutcome.Completed
                    }

                    is SummaryGenerationResult.Failure -> {
                        logger.error(
                            "compaction_failed",
                            fields = mapOf(
                                "conversationId" to conversationId,
                                "errorType" to outcome.failure.logName(),
                                "phase" to "manual",
                                "durationMs" to (clock() - startedAt),
                            ),
                        )
                        ManualCompactionOutcome.Failed
                    }
                }
            } catch (e: CancellationException) {
                logger.event(
                    "compaction_cancelled",
                    mapOf("conversationId" to conversationId, "phase" to "manual"),
                )
                throw e
            }
        }
    }

    private fun logFallbackTrim(conversationId: Long, trimsApplied: Int) {
        logger.event(
            "compaction_fallback_trimmed",
            mapOf(
                "conversationId" to conversationId,
                "messageCount" to trimsApplied,
                "fallback" to true,
            ),
        )
    }

    private fun policy(): ContextWindowPolicy =
        ContextWindowPolicy.fromModelConfig(modelConfig)

    private suspend fun persistStopped(
        conversationId: Long,
        assistantMessageId: Long,
        partialContent: String,
    ) {
        if (partialContent.isEmpty()) {
            messageDao.deleteById(assistantMessageId)
        } else {
            messageDao.updateContentAndStatus(
                id = assistantMessageId,
                content = partialContent,
                status = MessageStatus.STOPPED,
                updatedAt = clock(),
            )
        }
        conversationDao.updateUpdatedAt(conversationId, clock())
    }

    override suspend fun stopGeneration(
        conversationId: Long,
        assistantMessageId: Long,
        partialContent: String,
    ) {
        val existing = messageDao.getById(assistantMessageId)
        if (existing == null) {
            conversationDao.updateUpdatedAt(conversationId, clock())
            return
        }
        if (existing.status != MessageStatus.STOPPED) {
            persistStopped(conversationId, assistantMessageId, partialContent)
        } else {
            conversationDao.updateUpdatedAt(conversationId, clock())
        }
    }

    override suspend fun retryMessage(conversationId: Long, assistantMessageId: Long): Boolean {
        val last = messageDao.getLastMessage(conversationId) ?: return false
        if (last.id != assistantMessageId) return false
        if (last.role != MessageRole.ASSISTANT) return false
        if (last.status?.isRetryable != true) return false

        val now = clock()
        transactionRunner.run {
            messageDao.updateContentAndStatus(
                id = assistantMessageId,
                content = "",
                status = MessageStatus.GENERATING,
                updatedAt = now,
            )
            conversationDao.updateUpdatedAt(conversationId, now)
        }
        return true
    }
}
