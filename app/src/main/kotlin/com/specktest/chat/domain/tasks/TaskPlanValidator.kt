package com.specktest.chat.domain.tasks

import com.specktest.chat.domain.tools.ToolDefinition
import com.specktest.chat.domain.tools.ToolLimits
import com.specktest.chat.domain.tools.ToolRiskLevel
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

data class TaskPlanValidationError(
    val taskId: String? = null,
    val field: String? = null,
    val message: String,
)

sealed interface TaskPlanValidationResult {
    data object Valid : TaskPlanValidationResult
    data class Invalid(val errors: List<TaskPlanValidationError>) : TaskPlanValidationResult
}

object TaskPlanValidator {
    fun isParallelSafe(risk: ToolRiskLevel): Boolean = when (risk) {
        ToolRiskLevel.READ_ONLY, ToolRiskLevel.LOCAL_COMPUTE, ToolRiskLevel.NETWORK -> true
    }

    fun validate(
        draft: TaskPlanDraft,
        definitions: List<ToolDefinition>,
        maxTasks: Int = TaskLimits.MAX_PLAN_TASKS,
        existingTaskIds: Set<String> = emptySet(),
    ): TaskPlanValidationResult {
        val errors = mutableListOf<TaskPlanValidationError>()
        if (draft.goal != null && draft.goal.length > TaskLimits.MAX_GOAL_CHARS) {
            errors += TaskPlanValidationError(field = "goal", message = "计划目标过长")
        }
        if (draft.tasks.size > maxTasks) {
            errors += TaskPlanValidationError(field = "tasks", message = "任务数量超过上限")
        }
        val definitionsByName = definitions.associateBy { it.name }
        val ids = draft.tasks.map { it.id }
        val idSet = ids.toSet()
        val knownIds = idSet + existingTaskIds
        if (idSet.size != ids.size) {
            errors += TaskPlanValidationError(field = "tasks", message = "任务 ID 不能重复")
        }
        val byId = mutableMapOf<String, TaskDraft>()
        draft.tasks.forEachIndexed { index, task ->
            if (!TaskLimits.TASK_ID_REGEX.matches(task.id)) {
                errors += TaskPlanValidationError(task.id, "id", "任务 ID 不合法")
            }
            if (task.title.isBlank() || task.title.length > TaskLimits.MAX_TITLE_CHARS) {
                errors += TaskPlanValidationError(task.id, "title", "任务名称不合法")
            }
            val definition = definitionsByName[task.tool]
            if (definition == null) {
                errors += TaskPlanValidationError(task.id, "tool", "未知工具")
            }
            if (task.arguments.toString().length > ToolLimits.MAX_TOOL_ARGUMENT_CHARS) {
                errors += TaskPlanValidationError(task.id, "arguments", "任务参数过长")
            }
            val depends = task.dependsOn
            if (depends.contains(task.id)) {
                errors += TaskPlanValidationError(task.id, "dependsOn", "任务不能依赖自身")
            }
            depends.forEach { dep ->
                if (dep !in knownIds) {
                    errors += TaskPlanValidationError(task.id, "dependsOn", "依赖任务不存在：$dep")
                }
            }
            if (task.parallelizable && definition != null && !isParallelSafe(definition.risk)) {
                errors += TaskPlanValidationError(task.id, "parallelizable", "该工具不支持并行")
            }
            val referenceErrors = validateOutputReferences(task, knownIds, depends)
            errors += referenceErrors
            if (byId.put(task.id, task) != null) {
                // duplicate already reported
            }
        }
        if (detectCycle(draft.tasks)) {
            errors += TaskPlanValidationError(field = "dependsOn", message = "任务依赖存在循环")
        }
        return if (errors.isEmpty()) TaskPlanValidationResult.Valid else TaskPlanValidationResult.Invalid(errors)
    }

    private fun validateOutputReferences(
        task: TaskDraft,
        idSet: Set<String>,
        dependsOn: List<String>,
    ): List<TaskPlanValidationError> {
        val errors = mutableListOf<TaskPlanValidationError>()
        fun scan(element: JsonElement) {
            when (element) {
                is JsonObject -> element.values.forEach(::scan)
                is JsonArray -> element.forEach(::scan)
                is JsonPrimitive -> if (element.isString) {
                    val text = element.content
                    TaskLimits.ANY_REFERENCE_REGEX.findAll(text).forEach { match ->
                        val inner = match.groupValues[1]
                        val refTaskId = TaskLimits.OUTPUT_REFERENCE_REGEX.matchEntire(match.value)
                            ?.groupValues?.getOrNull(1)
                        if (refTaskId == null) {
                            errors += TaskPlanValidationError(
                                task.id,
                                "arguments",
                                "输出引用格式不合法：$inner",
                            )
                        } else {
                            if (refTaskId !in idSet) {
                                errors += TaskPlanValidationError(
                                    task.id,
                                    "arguments",
                                    "引用的任务不存在：$refTaskId",
                                )
                            } else if (refTaskId !in dependsOn) {
                                errors += TaskPlanValidationError(
                                    task.id,
                                    "arguments",
                                    "只能引用直接依赖任务的输出：$refTaskId",
                                )
                            }
                        }
                    }
                }
            }
        }
        scan(task.arguments)
        return errors
    }

    private fun detectCycle(tasks: List<TaskDraft>): Boolean {
        val byId = tasks.associateBy { it.id }
        val state = mutableMapOf<String, Int>()
        fun dfs(id: String): Boolean {
            when (state[id]) {
                1 -> return true
                2 -> return false
            }
            state[id] = 1
            val deps = byId[id]?.dependsOn.orEmpty()
            for (dep in deps) {
                if (dep in byId && dfs(dep)) return true
            }
            state[id] = 2
            return false
        }
        return tasks.any { dfs(it.id) }
    }
}
