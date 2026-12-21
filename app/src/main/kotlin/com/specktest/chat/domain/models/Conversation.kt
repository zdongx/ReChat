package com.specktest.chat.domain.models

const val DEFAULT_CONVERSATION_TITLE = "新对话"

data class Conversation(
    val id: Long,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val lastMessagePreview: String? = null,
)
