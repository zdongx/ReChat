package com.specktest.chat.domain.tasks

sealed interface TaskPlanParseResult {
    data class Success(val draft: TaskPlanDraft) : TaskPlanParseResult
    data class Failure(val message: String) : TaskPlanParseResult
}

object TaskPlanParser {
    fun parse(raw: String): TaskPlanParseResult {
        val cleaned = extractJsonObject(raw)
            ?: return TaskPlanParseResult.Failure("计划不是合法 JSON 对象")
        val draft = try {
            TaskJson.json.decodeFromString(TaskPlanDraft.serializer(), cleaned)
        } catch (_: Exception) {
            return TaskPlanParseResult.Failure("计划格式不符合约定")
        }
        return TaskPlanParseResult.Success(draft)
    }

    internal fun extractJsonObject(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val withoutFence = if (trimmed.startsWith("```")) {
            trimmed.removePrefix("```json").removePrefix("```JSON")
                .removePrefix("```").removeSuffix("```").trim()
        } else {
            trimmed
        }
        val start = withoutFence.indexOf('{')
        val end = withoutFence.lastIndexOf('}')
        if (start < 0 || end < start) return null
        return withoutFence.substring(start, end + 1)
    }
}
