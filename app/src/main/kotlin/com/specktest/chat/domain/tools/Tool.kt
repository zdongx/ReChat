package com.specktest.chat.domain.tools

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

enum class ToolRiskLevel {
    READ_ONLY,
    LOCAL_COMPUTE,
    NETWORK,
}

data class ToolDefinition(
    val name: String,
    val description: String,
    val parameters: JsonObject,
    val risk: ToolRiskLevel,
)

data class ToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String,
)

@Serializable
data class SearchSource(
    val title: String,
    val url: String,
    val snippet: String,
)

sealed interface ToolExecutionResult {
    data class Success(
        val content: String,
        val summary: String,
        val sources: List<SearchSource> = emptyList(),
        val truncated: Boolean = false,
    ) : ToolExecutionResult

    data class Failure(val message: String) : ToolExecutionResult
}

interface Tool {
    val definition: ToolDefinition
    suspend fun execute(args: JsonObject): ToolExecutionResult
}

object ToolLimits {
    const val MAX_TOOL_RESULT_CHARS = 2000
    const val MAX_TOOL_SUMMARY_CHARS = 200
    const val MAX_TOOL_ARGUMENT_CHARS = 4000
    const val MAX_SEARCH_RESULTS = 5
    const val MAX_TOOL_STEPS = 5
    const val MAX_TOOL_CALLS_PER_ROUND = 8
    const val WEB_SEARCH_TIMEOUT_MS = 15_000L
    const val LOCAL_TOOL_TIMEOUT_MS = 5_000L
    const val MAX_EXPRESSION_LENGTH = 256
    const val MAX_QUERY_LENGTH = 512
    const val MAX_ERROR_MESSAGE_CHARS = 300
}
