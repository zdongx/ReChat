package com.specktest.chat.ui.chat

import com.specktest.chat.domain.models.DEFAULT_CONVERSATION_TITLE
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus

data class HistoryConversationUiModel(
    val id: Long,
    val title: String,
    val updatedAt: Long,
)

data class MessageUiModel(
    val id: Long,
    val role: MessageRole,
    val content: String,
    val status: MessageStatus?,
    val canRetry: Boolean,
)

data class ChatUiState(
    val conversationId: Long? = null,
    val title: String = DEFAULT_CONVERSATION_TITLE,
    val messages: List<MessageUiModel> = emptyList(),
    val inputText: String = "",
    val isGenerating: Boolean = false,
    val isLoaded: Boolean = false,
    val isHistoryOpen: Boolean = false,
    val historyConversations: List<HistoryConversationUiModel> = emptyList(),
) {
    val canSend: Boolean
        get() = inputText.isNotBlank() && !isGenerating && conversationId != null
}
