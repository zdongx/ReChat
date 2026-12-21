package com.specktest.chat.ui.chat

import com.specktest.chat.domain.models.DEFAULT_CONVERSATION_TITLE
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus

data class HistoryConversationUiModel(
    val id: Long,
    val title: String,
    val updatedAt: Long,
    val preview: String = "",
)

data class MessageUiModel(
    val id: Long,
    val role: MessageRole,
    val content: String,
    val status: MessageStatus?,
    val canRetry: Boolean,
    val errorMessage: String? = null,
)

enum class ContextStatus {
    NORMAL,
    COMPACTING,
    COMPACTED,
}

data class ContextUsageUi(
    val status: ContextStatus = ContextStatus.NORMAL,
    val usagePercent: Int = 0,
    val canCompact: Boolean = false,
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
    val context: ContextUsageUi = ContextUsageUi(),
    val isCompacting: Boolean = false,
    val inputError: String? = null,
    val contextNotice: String? = null,
) {
    val canSend: Boolean
        get() = inputText.isNotBlank() && !isGenerating && !isCompacting && conversationId != null
}
