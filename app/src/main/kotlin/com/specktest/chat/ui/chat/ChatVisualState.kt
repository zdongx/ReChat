package com.specktest.chat.ui.chat

import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus

enum class MessageVisualState {
    SENDING,
    STREAMING,
    COMPLETED,
    STOPPED,
    FAILED,
    INTERRUPTED,
}

fun MessageUiModel.visualState(): MessageVisualState? {
    if (role != MessageRole.ASSISTANT) return null
    return when (status) {
        MessageStatus.GENERATING -> if (content.isEmpty()) {
            MessageVisualState.SENDING
        } else {
            MessageVisualState.STREAMING
        }

        MessageStatus.COMPLETED -> MessageVisualState.COMPLETED
        MessageStatus.STOPPED -> MessageVisualState.STOPPED
        MessageStatus.FAILED -> MessageVisualState.FAILED
        MessageStatus.INTERRUPTED -> MessageVisualState.INTERRUPTED
        null -> null
    }
}
