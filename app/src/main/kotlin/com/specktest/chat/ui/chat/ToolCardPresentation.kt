package com.specktest.chat.ui.chat

import com.specktest.chat.domain.tasks.TaskPlanStatus
import com.specktest.chat.domain.tasks.TaskStatus
import com.specktest.chat.domain.tools.SearchSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

const val DEFAULT_VISIBLE_SOURCE_COUNT = 3
private const val MAX_ARGUMENT_SUMMARY_CHARS = 120

data class SourceUiModel(
    val index: Int,
    val title: String,
    val url: String,
    val domain: String,
)

data class PlanSummaryUi(
    val successCount: Int,
    val totalCount: Int,
    val metaText: String,
    val isActive: Boolean,
    val isFailure: Boolean,
)

sealed interface ToolResultPresentation {
    data class Failure(val message: String) : ToolResultPresentation

    data class SuccessSummary(
        val text: String,
        val sourceCount: Int? = null,
        val showSourceCount: Boolean = false,
    ) : ToolResultPresentation
}

fun toolArgumentSummary(toolName: String, argumentsJson: String): String {
    val trimmed = argumentsJson.trim()
    if (trimmed.isEmpty()) return ""
    val args = runCatching {
        Json.parseToJsonElement(trimmed) as? JsonObject
    }.getOrNull() ?: return ""
    return when (toolName) {
        "web_search" -> stringValue(args, "query")?.let { "搜索：$it" }.orEmpty()
        "calculator" -> stringValue(args, "expression")?.let { "计算：$it" }.orEmpty()
        "current_time" -> ""
        else -> genericArgumentSummary(args)
    }
}

private fun stringValue(args: JsonObject, key: String): String? =
    (args[key] as? JsonPrimitive)
        ?.takeIf { it.isString }
        ?.content
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

private fun genericArgumentSummary(args: JsonObject): String {
    val parts = buildList {
        args.forEach { (key, value) ->
            when (value) {
                is JsonPrimitive -> {
                    if (value !is JsonNull) {
                        val text = value.content.trim()
                        if (text.isNotEmpty()) add("$key=$text")
                    }
                }
                is JsonObject, is JsonArray -> Unit
            }
        }
    }
    if (parts.isEmpty()) return ""
    val joined = parts.joinToString(" · ")
    return if (joined.length <= MAX_ARGUMENT_SUMMARY_CHARS) {
        joined
    } else {
        joined.take(MAX_ARGUMENT_SUMMARY_CHARS - 1).trimEnd() + "…"
    }
}

fun sourceDomain(url: String): String =
    runCatching { java.net.URI(url.trim()) }
        .getOrNull()
        ?.host
        ?.removePrefix("www.")
        ?.lowercase()
        ?.takeIf { it.isNotBlank() }
        .orEmpty()

fun sourceDisplayTitle(title: String, url: String): String =
    title.trim().ifEmpty { url.trim() }.ifEmpty { "来源" }

fun visibleSources(
    sources: List<SearchSource>,
    expanded: Boolean,
    previewCount: Int = DEFAULT_VISIBLE_SOURCE_COUNT,
): List<SourceUiModel> {
    val limit = if (expanded) sources.size else previewCount.coerceAtLeast(0)
    return sources.take(limit).mapIndexed { zeroBased, source ->
        SourceUiModel(
            index = zeroBased + 1,
            title = sourceDisplayTitle(source.title, source.url),
            url = source.url.trim(),
            domain = sourceDomain(source.url),
        )
    }
}

fun planSummary(plan: TaskPlanUiModel): PlanSummaryUi {
    val successCount = plan.steps.count { it.status == TaskStatus.SUCCESS }
    val totalCount = plan.steps.size
    val statusText = when (plan.status) {
        TaskPlanStatus.PLANNING -> "规划中"
        TaskPlanStatus.EXECUTING -> "执行中"
        TaskPlanStatus.COMPLETED -> "已完成"
        TaskPlanStatus.FAILED -> "失败"
        TaskPlanStatus.CANCELLED -> "已取消"
    }
    val meta = buildString {
        append("$successCount/$totalCount 步骤成功 · $statusText")
        if (plan.replanCount > 0) {
            append(" · 重规划 ${plan.replanCount}")
        }
    }
    return PlanSummaryUi(
        successCount = successCount,
        totalCount = totalCount,
        metaText = meta,
        isActive = plan.status == TaskPlanStatus.PLANNING || plan.status == TaskPlanStatus.EXECUTING,
        isFailure = plan.status == TaskPlanStatus.FAILED,
    )
}

fun resultPresentation(invocation: ToolInvocationUiModel): ToolResultPresentation {
    val error = invocation.errorMessage?.trim().orEmpty()
    if (error.isNotEmpty()) {
        return ToolResultPresentation.Failure(error)
    }
    if (invocation.sources.isNotEmpty()) {
        return ToolResultPresentation.SuccessSummary(
            text = "找到 ${invocation.sources.size} 条结果",
            sourceCount = invocation.sources.size,
            showSourceCount = true,
        )
    }
    val summary = invocation.resultSummary?.trim().orEmpty()
    return ToolResultPresentation.SuccessSummary(
        text = summary.ifEmpty { "已完成" },
        sourceCount = null,
        showSourceCount = false,
    )
}
