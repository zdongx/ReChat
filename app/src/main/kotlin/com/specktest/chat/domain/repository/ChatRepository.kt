package com.specktest.chat.domain.repository

import com.specktest.chat.domain.StreamEvent
import com.specktest.chat.domain.models.ContextUsage
import com.specktest.chat.domain.models.Conversation
import com.specktest.chat.domain.models.Message
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

data class SendMessageResult(
    val userMessage: Message,
    val assistantMessage: Message,
)

sealed interface SendMessageOutcome {
    data class Sent(val result: SendMessageResult) : SendMessageOutcome
    data object TooLong : SendMessageOutcome
    data object Ignored : SendMessageOutcome
}

sealed interface ManualCompactionOutcome {
    data object Completed : ManualCompactionOutcome
    data object NothingToCompact : ManualCompactionOutcome
    data object Failed : ManualCompactionOutcome
}

interface ChatRepository {
    fun observeConversations(): Flow<List<Conversation>>

    fun observeConversation(conversationId: Long): Flow<Conversation?>

    fun observeMessages(conversationId: Long): Flow<List<Message>>

    fun observeLastActiveConversationId(): Flow<Long?>

    suspend fun getLastActiveConversationId(): Long?

    suspend fun setLastActiveConversationId(conversationId: Long)

    suspend fun getConversation(conversationId: Long): Conversation?

    suspend fun createConversation(): Long

    suspend fun markGeneratingAsInterrupted(): Int

    suspend fun sendMessage(conversationId: Long, text: String): SendMessageOutcome

    fun streamAssistantReply(conversationId: Long, assistantMessageId: Long): Flow<StreamEvent>

    suspend fun stopGeneration(
        conversationId: Long,
        assistantMessageId: Long,
        partialContent: String,
    )

    suspend fun retryMessage(conversationId: Long, assistantMessageId: Long): Boolean

    fun observeContextUsage(conversationId: Long): Flow<ContextUsage>

    suspend fun compactContext(conversationId: Long): ManualCompactionOutcome

    fun observeWebSearchEnabled(): Flow<Boolean> = flowOf(false)

    suspend fun setWebSearchEnabled(enabled: Boolean) = Unit
}
