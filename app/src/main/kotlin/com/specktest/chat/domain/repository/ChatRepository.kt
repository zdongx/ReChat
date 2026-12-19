package com.specktest.chat.domain.repository

import com.specktest.chat.domain.StreamEvent
import com.specktest.chat.domain.models.Conversation
import com.specktest.chat.domain.models.Message
import kotlinx.coroutines.flow.Flow

data class SendMessageResult(
    val userMessage: Message,
    val assistantMessage: Message,
)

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

    suspend fun sendMessage(conversationId: Long, text: String): SendMessageResult?

    fun streamAssistantReply(conversationId: Long, assistantMessageId: Long): Flow<StreamEvent>

    suspend fun stopGeneration(
        conversationId: Long,
        assistantMessageId: Long,
        partialContent: String,
    )

    suspend fun retryMessage(conversationId: Long, assistantMessageId: Long): Boolean
}
