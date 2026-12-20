package com.specktest.chat.domain.models

data class ContextSummary(
    val conversationId: Long,
    val content: String,
    val coveredThroughMessageId: Long,
    val updatedAt: Long,
)

data class ContextUsage(
    val usagePercent: Int,
    val isCompacted: Boolean,
    val canCompact: Boolean,
)
