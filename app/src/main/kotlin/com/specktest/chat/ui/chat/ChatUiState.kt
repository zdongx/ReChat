package com.specktest.chat.ui.chat

import com.specktest.chat.domain.models.DEFAULT_CONVERSATION_TITLE
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.domain.models.ToolInvocationStatus
import com.specktest.chat.domain.tasks.TaskPlanStatus
import com.specktest.chat.domain.tasks.TaskStatus
import com.specktest.chat.domain.tools.SearchSource

data class HistoryConversationUiModel(
    val id: Long,
    val title: String,
    val updatedAt: Long,
    val preview: String = "",
)

data class ToolInvocationUiModel(
    val id: Long,
    val callId: String,
    val toolName: String,
    val displayName: String,
    val status: ToolInvocationStatus,
    val argumentsSummary: String,
    val resultSummary: String? = null,
    val sources: List<SearchSource> = emptyList(),
    val errorMessage: String? = null,
    val truncated: Boolean = false,
    val stepIndex: Int = 0,
    val callOrder: Int = 0,
)

data class TaskStepUiModel(
    val taskKey: String,
    val title: String,
    val toolName: String,
    val displayToolName: String,
    val status: TaskStatus,
    val dependsOn: List<String> = emptyList(),
    val resultSummary: String? = null,
    val errorMessage: String? = null,
    val parallelizable: Boolean = false,
    val stepOrder: Int = 0,
    val toolInvocationId: Long? = null,
)

data class TaskPlanUiModel(
    val planId: Long,
    val goal: String? = null,
    val status: TaskPlanStatus,
    val replanCount: Int = 0,
    val steps: List<TaskStepUiModel> = emptyList(),
)

fun toolDisplayName(toolName: String): String = when (toolName) {
    "web_search" -> "网页搜索"
    "calculator" -> "计算器"
    "current_time" -> "当前时间"
    else -> toolName
}

data class MessageUiModel(
    val id: Long,
    val role: MessageRole,
    val content: String,
    val status: MessageStatus?,
    val canRetry: Boolean,
    val errorMessage: String? = null,
    val toolInvocations: List<ToolInvocationUiModel> = emptyList(),
    val taskPlan: TaskPlanUiModel? = null,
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
    val webSearchEnabled: Boolean = false,
) {
    val canSend: Boolean
        get() = inputText.isNotBlank() && !isGenerating && !isCompacting && conversationId != null
}
