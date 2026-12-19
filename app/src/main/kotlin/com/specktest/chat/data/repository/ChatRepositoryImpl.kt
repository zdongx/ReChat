package com.specktest.chat.data.repository

import com.specktest.chat.config.ModelConfig
import com.specktest.chat.data.local.ConversationDao
import com.specktest.chat.data.local.MessageDao
import com.specktest.chat.data.local.TransactionRunner
import com.specktest.chat.data.local.entities.ConversationEntity
import com.specktest.chat.data.local.entities.MessageEntity
import com.specktest.chat.data.prefs.AppPreferences
import com.specktest.chat.data.remote.ChatMessageDto
import com.specktest.chat.data.remote.ModelStreamClient
import com.specktest.chat.domain.StreamEvent
import com.specktest.chat.domain.StreamFailure
import com.specktest.chat.domain.models.Conversation
import com.specktest.chat.domain.models.DEFAULT_CONVERSATION_TITLE
import com.specktest.chat.domain.models.Message
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.domain.repository.ChatRepository
import com.specktest.chat.domain.repository.SendMessageResult
import com.specktest.chat.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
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

private fun MessageEntity.toDomain(): Message = Message(
    id = id,
    conversationId = conversationId,
    role = role,
    content = content,
    status = status,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

class ChatRepositoryImpl(
    private val conversationDao: ConversationDao,
    private val messageDao: MessageDao,
    private val preferences: AppPreferences,
    private val modelConfig: ModelConfig,
    private val streamClient: ModelStreamClient,
    private val transactionRunner: TransactionRunner,
    private val logger: AppLogger,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : ChatRepository {

    override fun observeConversations(): Flow<List<Conversation>> =
        conversationDao.observeConversations().map { entities -> entities.map { it.toDomain() } }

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

    override suspend fun sendMessage(conversationId: Long, text: String): SendMessageResult? {
        if (text.isBlank()) return null
        val conversation = conversationDao.getById(conversationId) ?: return null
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

            SendMessageResult(
                userMessage = userEntity.copy(id = userId).toDomain(),
                assistantMessage = assistantEntity.copy(id = assistantId).toDomain(),
            )
        }
    }

    override fun streamAssistantReply(conversationId: Long, assistantMessageId: Long): Flow<StreamEvent> = flow {
        val history = messageDao.getMessages(conversationId)
            .filter { it.id != assistantMessageId }
            .map { ChatMessageDto(role = it.role.wireValue, content = it.content) }

        logger.event(
            "stream_requested",
            mapOf("conversationId" to conversationId, "messageId" to assistantMessageId),
        )

        val accumulated = StringBuilder()
        var terminal = false
        try {
            streamClient.stream(modelConfig, history).collect { event ->
                when (event) {
                    is StreamEvent.Delta -> {
                        accumulated.append(event.text)
                        emit(event)
                    }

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
                    }
                }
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
                emit(StreamEvent.Failed(StreamFailure.StreamError))
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                persistStopped(conversationId, assistantMessageId, accumulated.toString())
            }
            throw e
        }
    }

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
