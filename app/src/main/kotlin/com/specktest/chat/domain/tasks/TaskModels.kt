package com.specktest.chat.domain.tasks

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

enum class TaskPlanStatus {
    PLANNING,
    EXECUTING,
    COMPLETED,
    FAILED,
    CANCELLED,
}

enum class TaskStatus {
    PENDING,
    RUNNING,
    SUCCESS,
    FAILED,
    CANCELLED,
    SKIPPED,
}

@Serializable
data class TaskDraft(
    val id: String,
    val title: String,
    val tool: String,
    val arguments: JsonObject = JsonObject(emptyMap()),
    val dependsOn: List<String> = emptyList(),
    val parallelizable: Boolean = false,
)

@Serializable
data class TaskPlanDraft(
    val goal: String? = null,
    val tasks: List<TaskDraft> = emptyList(),
)

data class TaskPlan(
    val id: Long,
    val conversationId: Long,
    val messageId: Long,
    val goal: String?,
    val status: TaskPlanStatus,
    val replanCount: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
    val steps: List<TaskStep> = emptyList(),
)

data class TaskStep(
    val id: Long,
    val planId: Long,
    val conversationId: Long,
    val messageId: Long,
    val taskKey: String,
    val title: String,
    val toolName: String,
    val argumentsTemplateJson: String,
    val resolvedArgumentsJson: String? = null,
    val dependsOn: List<String> = emptyList(),
    val status: TaskStatus = TaskStatus.PENDING,
    val resultContent: String? = null,
    val resultSummary: String? = null,
    val errorMessage: String? = null,
    val toolInvocationId: Long? = null,
    val stepOrder: Int = 0,
    val parallelizable: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
) {
    val dependsOnJson: String
        get() = TaskJson.encodeDependsOn(dependsOn)
}

internal object TaskJson {
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        explicitNulls = false
    }

    fun encodeDependsOn(dependsOn: List<String>): String =
        json.encodeToString(ListSerializer(String.serializer()), dependsOn)

    fun decodeDependsOn(raw: String): List<String> =
        runCatching { json.decodeFromString(ListSerializer(String.serializer()), raw) }
            .getOrDefault(emptyList())

    fun encodeArguments(arguments: JsonObject): String = arguments.toString()
}
