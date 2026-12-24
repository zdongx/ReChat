package com.specktest.chat.domain.tasks

import com.specktest.chat.data.remote.ChatMessageDto
import com.specktest.chat.domain.tools.ToolDefinition

data class TaskPlanningRequest(
    val userRequest: String,
    val history: List<ChatMessageDto>,
    val tools: List<ToolDefinition>,
    val environment: RuntimeEnvironmentInfo,
)

sealed interface TaskPlanningResult {
    data class Success(val draft: TaskPlanDraft) : TaskPlanningResult
    data object Unsupported : TaskPlanningResult
    data class Failed(val reason: String? = null) : TaskPlanningResult
}

interface TaskPlanner {
    suspend fun plan(request: TaskPlanningRequest): TaskPlanningResult

    suspend fun replan(
        request: TaskPlanningRequest,
        context: TaskReplanContext,
    ): TaskPlanningResult
}
