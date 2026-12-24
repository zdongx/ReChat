package com.specktest.chat.ui.chat

sealed interface ChatIntent {
    data class Load(val conversationId: Long?) : ChatIntent
    data class InputChanged(val text: String) : ChatIntent
    data object Send : ChatIntent
    data object StopGeneration : ChatIntent
    data class Retry(val messageId: Long) : ChatIntent
    data object LeaveConversation : ChatIntent
    data object ToggleHistory : ChatIntent
    data object CloseHistory : ChatIntent
    data class SelectConversation(val conversationId: Long) : ChatIntent
    data object NewConversation : ChatIntent
    data object CompactContext : ChatIntent
    data class SetWebSearchEnabled(val enabled: Boolean) : ChatIntent
}
