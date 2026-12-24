package com.specktest.chat.domain.tasks

data class TaskExecutionBudget(
    val maxTasks: Int = TaskLimits.MAX_PLAN_TASKS,
    val maxTotalExecutions: Int = TaskLimits.MAX_TOTAL_EXECUTIONS,
    val maxReplans: Int = TaskLimits.MAX_REPLANS,
    val maxParallelTasks: Int = TaskLimits.MAX_PARALLEL_TASKS,
    val stepTimeoutMs: Long? = null,
)

object TaskLimits {
    const val MAX_PLAN_TASKS = 10
    const val MAX_TOTAL_EXECUTIONS = 12
    const val MAX_REPLANS = 2
    const val MAX_PARALLEL_TASKS = 4
    const val MAX_TITLE_CHARS = 120
    const val MAX_TASK_ID_LENGTH = 32
    const val MAX_GOAL_CHARS = 500
    const val PLANNER_TOOL_NAME = "submit_task_plan"
    val TASK_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,32}$")
    val OUTPUT_REFERENCE_REGEX = Regex("\\{\\{([A-Za-z0-9_-]+)\\.output\\}\\}")
    val ANY_REFERENCE_REGEX = Regex("\\{\\{([^}]*)\\}\\}")
}
