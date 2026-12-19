package com.specktest.chat.domain.models

enum class MessageStatus {
    GENERATING,
    COMPLETED,
    STOPPED,
    FAILED,
    INTERRUPTED;

    val isTerminal: Boolean
        get() = this != GENERATING

    val isRetryable: Boolean
        get() = this == FAILED || this == INTERRUPTED
}

enum class MessageRole(val wireValue: String) {
    USER("user"),
    ASSISTANT("assistant"),
}
