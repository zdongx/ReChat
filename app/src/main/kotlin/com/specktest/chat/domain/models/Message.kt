package com.specktest.chat.domain.models

data class Message(
    val id: Long,
    val conversationId: Long,
    val role: MessageRole,
    val content: String,
    val status: MessageStatus?,
    val createdAt: Long,
    val updatedAt: Long,
    val toolInvocations: List<ToolInvocation> = emptyList(),
    val taskPlan: com.specktest.chat.domain.tasks.TaskPlan? = null,
)
