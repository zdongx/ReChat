package com.specktest.chat.ui.conversations

data class ConversationUiModel(
    val id: Long,
    val title: String,
    val updatedAt: Long,
)

data class ConversationListUiState(
    val conversations: List<ConversationUiModel> = emptyList(),
    val activeConversationId: Long? = null,
    val isLoaded: Boolean = false,
    val pendingNavigationId: Long? = null,
)
