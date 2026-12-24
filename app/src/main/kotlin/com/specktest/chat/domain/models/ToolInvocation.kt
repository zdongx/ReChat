package com.specktest.chat.domain.models

import com.specktest.chat.domain.tools.SearchSource

enum class ToolInvocationStatus {
    RUNNING,
    SUCCESS,
    FAILED,
    CANCELLED,
}

data class ToolInvocation(
    val id: Long,
    val conversationId: Long,
    val messageId: Long,
    val callId: String,
    val toolName: String,
    val argumentsJson: String,
    val status: ToolInvocationStatus,
    val resultContent: String? = null,
    val resultSummary: String? = null,
    val sources: List<SearchSource> = emptyList(),
    val errorMessage: String? = null,
    val stepIndex: Int,
    val callOrder: Int,
    val createdAt: Long,
    val updatedAt: Long,
)
