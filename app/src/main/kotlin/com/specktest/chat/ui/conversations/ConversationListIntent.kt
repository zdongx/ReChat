package com.specktest.chat.ui.conversations

sealed interface ConversationListIntent {
    data object Load : ConversationListIntent
    data object NewConversation : ConversationListIntent
    data class OpenConversation(val id: Long) : ConversationListIntent
    data object NavigationHandled : ConversationListIntent
}
