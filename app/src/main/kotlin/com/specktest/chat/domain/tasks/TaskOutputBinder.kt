package com.specktest.chat.domain.tasks

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

sealed interface TaskOutputBindResult {
    data class Success(val arguments: JsonObject) : TaskOutputBindResult
    data class Failure(val message: String) : TaskOutputBindResult
}

object TaskOutputBinder {
    fun bind(
        template: JsonObject,
        outputs: Map<String, String>,
    ): TaskOutputBindResult {
        val failure = mutableListOf<String>()
        fun bindElement(element: JsonElement): JsonElement = when (element) {
            is JsonObject -> JsonObject(element.mapValues { (_, value) -> bindElement(value) })
            is JsonArray -> JsonArray(element.map { bindElement(it) })
            is JsonPrimitive -> if (element.isString) {
                val replaced = TaskLimits.OUTPUT_REFERENCE_REGEX.replace(element.content) { match ->
                    val taskId = match.groupValues[1]
                    val output = outputs[taskId]
                    if (output == null) {
                        failure += "引用的任务输出不存在：$taskId"
                        ""
                    } else {
                        output
                    }
                }
                JsonPrimitive(replaced)
            } else {
                element
            }
        }
        val bound = bindElement(template) as JsonObject
        return if (failure.isNotEmpty()) {
            TaskOutputBindResult.Failure(failure.first())
        } else {
            TaskOutputBindResult.Success(bound)
        }
    }
}
