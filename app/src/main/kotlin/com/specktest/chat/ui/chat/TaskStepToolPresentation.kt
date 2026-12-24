package com.specktest.chat.ui.chat

import com.specktest.chat.domain.models.ToolInvocationStatus
import com.specktest.chat.domain.tasks.TaskStatus
import com.specktest.chat.domain.tools.SearchSource

data class TaskStepToolUiModel(
    val step: TaskStepUiModel,
    val taskNumber: Int,
    val taskLabel: String,
    val dependencyLabels: List<String>,
    val toolDisplayName: String,
    val resultText: String,
    val isFailure: Boolean,
    val truncated: Boolean,
    val sources: List<SearchSource>,
    val showSourcesAction: Boolean,
    val parallelizable: Boolean,
) {
    val sourceCount: Int get() = sources.size
}

fun taskLabel(index: Int): String = "任务${index + 1}"

fun buildTaskStepToolUiModels(
    plan: TaskPlanUiModel,
    invocations: List<ToolInvocationUiModel>,
): List<TaskStepToolUiModel> {
    val ordered = plan.steps.sortedBy { it.stepOrder }
    val labelsByKey = ordered.mapIndexed { index, step -> step.taskKey to taskLabel(index) }.toMap()
    val invocationsById = invocations.associateBy { it.id }

    return ordered.mapIndexed { index, step ->
        val linked = step.toolInvocationId?.let { invocationsById[it] }
        val dependencyLabels = step.dependsOn
            .distinct()
            .mapNotNull { key -> labelsByKey[key]?.let { "依赖 $it" } }
        val toolDisplayName = linked?.displayName?.trim()?.takeIf { it.isNotEmpty() }
            ?: step.displayToolName.trim().takeIf { it.isNotEmpty() }
            ?: step.toolName

        val stepError = step.errorMessage?.trim().orEmpty()
        val linkedError = linked?.errorMessage?.trim().orEmpty()
        val linkedFailed = linked != null &&
            (linked.status == ToolInvocationStatus.FAILED || linkedError.isNotEmpty())

        var isFailure = false
        var resultText = ""
        var sources = emptyList<SearchSource>()
        var truncated = false

        when (step.status) {
            TaskStatus.FAILED -> {
                isFailure = true
                resultText = stepError.ifEmpty { linkedError.ifEmpty { "任务失败" } }
            }

            TaskStatus.CANCELLED -> {
                resultText = stepError.ifEmpty { "已取消" }
            }

            TaskStatus.SKIPPED -> {
                resultText = stepError.ifEmpty { "已跳过" }
            }

            TaskStatus.PENDING, TaskStatus.RUNNING -> {
                if (linkedFailed) {
                    isFailure = true
                    resultText = linkedError.ifEmpty { "任务失败" }
                } else {
                    resultText = linked?.resultSummary?.trim().orEmpty()
                }
            }

            TaskStatus.SUCCESS -> {
                when {
                    stepError.isNotEmpty() -> {
                        isFailure = true
                        resultText = stepError
                    }

                    linkedFailed -> {
                        isFailure = true
                        resultText = linkedError.ifEmpty { "任务失败" }
                    }

                    linked != null && linked.sources.isNotEmpty() -> {
                        resultText = "找到 ${linked.sources.size} 条结果"
                        sources = linked.sources
                        truncated = linked.truncated
                    }

                    else -> {
                        resultText = linked?.resultSummary?.trim()?.takeIf { it.isNotEmpty() }
                            ?: step.resultSummary?.trim()?.takeIf { it.isNotEmpty() }
                            ?: "已完成"
                        truncated = linked?.truncated == true
                    }
                }
            }
        }

        TaskStepToolUiModel(
            step = step,
            taskNumber = index + 1,
            taskLabel = taskLabel(index),
            dependencyLabels = dependencyLabels,
            toolDisplayName = toolDisplayName,
            resultText = resultText,
            isFailure = isFailure,
            truncated = truncated,
            sources = sources,
            showSourcesAction = !isFailure && sources.isNotEmpty(),
            parallelizable = step.parallelizable,
        )
    }
}
