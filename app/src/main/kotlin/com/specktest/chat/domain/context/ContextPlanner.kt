package com.specktest.chat.domain.context

import com.specktest.chat.domain.models.ContextSummary
import com.specktest.chat.domain.models.Message
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.domain.models.ToolInvocationStatus
import com.specktest.chat.domain.tools.ToolCall
import com.specktest.chat.domain.tools.ToolResultFormatter

data class ContextRequestMessage(
    val role: String,
    val content: String,
    val toolCalls: List<ToolCall>? = null,
    val toolCallId: String? = null,
)

sealed interface ContextPlan {
    data class NoCompaction(
        val requestMessages: List<ContextRequestMessage>,
        val estimatedTokens: Int,
        val trimsApplied: Int,
    ) : ContextPlan

    data class Compact(
        val existingSummary: ContextSummary?,
        val eligibleMessages: List<Message>,
        val retainedMessages: List<Message>,
    ) : ContextPlan

    data class ManualCompact(
        val existingSummary: ContextSummary?,
        val eligibleMessages: List<Message>,
        val retainedMessages: List<Message>,
    ) : ContextPlan

    data object TooLongForWindow : ContextPlan
}

data class AssembledRequest(
    val messages: List<ContextRequestMessage>,
    val estimatedTokens: Int,
    val trimsApplied: Int,
)

object ContextPlanner {
    const val SUMMARY_PREFIX = "本会话较早对话摘要：\n"

    fun effectiveSummary(summary: ContextSummary?): ContextSummary? =
        summary?.takeIf { it.content.isNotBlank() }

    fun usableMessages(messages: List<Message>): List<Message> =
        messages.filter {
            it.content.isNotBlank() ||
                it.toolInvocations.isNotEmpty() ||
                it.taskPlan?.steps?.isNotEmpty() == true
        }.sortedBy { it.id }

    fun afterCoverageMessages(
        messages: List<Message>,
        summary: ContextSummary?,
    ): List<Message> {
        val usable = usableMessages(messages)
        val effective = effectiveSummary(summary) ?: return usable
        return usable.filter { it.id > effective.coveredThroughMessageId }
    }

    fun requestMessages(
        summaryContent: String?,
        messages: List<Message>,
    ): List<ContextRequestMessage> = buildList {
        if (!summaryContent.isNullOrBlank()) {
            add(ContextRequestMessage(role = "system", content = "$SUMMARY_PREFIX$summaryContent"))
        }
        messages.forEach { message ->
            val toolInvocations = message.toolInvocations
                .sortedWith(compareBy({ it.stepIndex }, { it.callOrder }, { it.id }))
            val isCompletedAssistant =
                message.role == com.specktest.chat.domain.models.MessageRole.ASSISTANT &&
                    message.status == MessageStatus.COMPLETED
            val expandTools = isCompletedAssistant &&
                toolInvocations.isNotEmpty() &&
                toolInvocations.all {
                    it.status == ToolInvocationStatus.SUCCESS || it.status == ToolInvocationStatus.FAILED
                }
            if (expandTools) {
                add(
                    ContextRequestMessage(
                        role = "assistant",
                        content = "",
                        toolCalls = toolInvocations.map { invocation ->
                            ToolCall(
                                id = invocation.callId,
                                name = invocation.toolName,
                                argumentsJson = invocation.argumentsJson,
                            )
                        },
                    ),
                )
                toolInvocations.forEach { invocation ->
                    val resultText = when (invocation.status) {
                        ToolInvocationStatus.SUCCESS -> invocation.resultContent.orEmpty()
                        ToolInvocationStatus.FAILED -> "工具执行失败：${invocation.errorMessage ?: invocation.resultContent.orEmpty()}"
                        else -> ""
                    }
                    add(
                        ContextRequestMessage(
                            role = "tool",
                            content = ToolResultFormatter.wrapForModel(resultText),
                            toolCallId = invocation.callId,
                        ),
                    )
                }
                val linkedIds = toolInvocations.map { it.id }.toSet()
                addUnlinkedTaskSteps(taskPlan = message.taskPlan, linkedInvocationIds = linkedIds, add = ::add)
                if (message.content.isNotBlank()) {
                    add(ContextRequestMessage(role = message.role.wireValue, content = message.content))
                }
            } else {
                val hasTaskSteps = message.taskPlan?.steps?.isNotEmpty() == true
                if (isCompletedAssistant) {
                    val linkedIds = toolInvocations.map { it.id }.toSet()
                    addUnlinkedTaskSteps(taskPlan = message.taskPlan, linkedInvocationIds = linkedIds, add = ::add)
                }
                if (message.content.isNotBlank() || !(isCompletedAssistant && hasTaskSteps)) {
                    add(ContextRequestMessage(role = message.role.wireValue, content = message.content))
                }
            }
        }
    }

    private fun addUnlinkedTaskSteps(
        taskPlan: com.specktest.chat.domain.tasks.TaskPlan?,
        linkedInvocationIds: Set<Long>,
        add: (ContextRequestMessage) -> Unit,
    ) {
        val plan = taskPlan ?: return
        val steps = plan.steps
            .sortedBy { it.stepOrder }
            .filter { step ->
                (step.status == com.specktest.chat.domain.tasks.TaskStatus.SUCCESS ||
                    step.status == com.specktest.chat.domain.tasks.TaskStatus.FAILED) &&
                    (step.toolInvocationId == null || step.toolInvocationId !in linkedInvocationIds)
            }
        if (steps.isEmpty()) return
        add(
            ContextRequestMessage(
                role = "assistant",
                content = "",
                toolCalls = steps.map { step ->
                    ToolCall(
                        id = "task_${plan.id}_${step.taskKey}",
                        name = step.toolName,
                        argumentsJson = step.resolvedArgumentsJson ?: step.argumentsTemplateJson,
                    )
                },
            ),
        )
        steps.forEach { step ->
            val text = if (step.status == com.specktest.chat.domain.tasks.TaskStatus.SUCCESS) {
                step.resultContent.orEmpty()
            } else {
                "任务执行失败：${step.errorMessage ?: step.resultContent.orEmpty()}"
            }
            add(
                ContextRequestMessage(
                    role = "tool",
                    content = ToolResultFormatter.wrapForModel(text),
                    toolCallId = "task_${plan.id}_${step.taskKey}",
                ),
            )
        }
    }

    fun estimateRequestTokens(
        messages: List<ContextRequestMessage>,
        policy: ContextWindowPolicy,
        extraOverheadTokens: Int = 0,
    ): Int = TokenEstimator.estimateRequestTokens(messages, policy, extraOverheadTokens)

    fun estimateBaselineTokens(
        messages: List<Message>,
        summary: ContextSummary?,
        policy: ContextWindowPolicy,
        extraOverheadTokens: Int = 0,
    ): Int {
        val effective = effectiveSummary(summary)
        val source = afterCoverageMessages(messages, effective)
        return estimateRequestTokens(
            requestMessages(effective?.content, source),
            policy,
            extraOverheadTokens,
        )
    }

    fun isMessageTooLong(text: String, policy: ContextWindowPolicy): Boolean =
        TokenEstimator.estimateText(text) +
            policy.messageOverheadTokens +
            policy.requestOverheadTokens > policy.hardLimit

    fun planAuto(
        messages: List<Message>,
        summary: ContextSummary?,
        policy: ContextWindowPolicy,
        extraOverheadTokens: Int = 0,
    ): ContextPlan {
        val effective = effectiveSummary(summary)
        val source = afterCoverageMessages(messages, effective)
        if (source.isNotEmpty() && isMessageTooLong(source.last().content, policy)) {
            return ContextPlan.TooLongForWindow
        }
        val baselineMessages = requestMessages(effective?.content, source)
        val baselineEstimate = estimateRequestTokens(baselineMessages, policy, extraOverheadTokens)
        if (baselineEstimate <= policy.trigger) {
            return if (baselineEstimate <= policy.hardLimit) {
                ContextPlan.NoCompaction(baselineMessages, baselineEstimate, 0)
            } else {
                ContextPlan.TooLongForWindow
            }
        }

        val retained = selectRetainedTail(source, effective, policy, extraOverheadTokens)
        val retainedIds = retained.map { it.id }.toSet()
        val eligible = source.filter { message ->
            message.id !in retainedIds && (retained.isEmpty() || message.id < retained.first().id)
        }
        if (eligible.isNotEmpty()) {
            return ContextPlan.Compact(effective, eligible, retained)
        }

        val fallback = assembleRequest(
            summaryContent = effective?.content,
            retainedMessages = source,
            policy = policy,
            targetLimit = policy.hardLimit,
            extraOverheadTokens = extraOverheadTokens,
        ) ?: return ContextPlan.TooLongForWindow
        return ContextPlan.NoCompaction(
            requestMessages = fallback.messages,
            estimatedTokens = fallback.estimatedTokens,
            trimsApplied = fallback.trimsApplied,
        )
    }

    fun planManual(
        messages: List<Message>,
        summary: ContextSummary?,
        policy: ContextWindowPolicy,
    ): ContextPlan.ManualCompact {
        val effective = effectiveSummary(summary)
        val source = afterCoverageMessages(messages, effective)
        val retainedCount = minOf(policy.minRetainedMessages, source.size)
        val retainedStartIndex = source.size - retainedCount
        val eligible = if (retainedStartIndex > 0) source.subList(0, retainedStartIndex) else emptyList()
        val retained = if (retainedStartIndex > 0) source.subList(retainedStartIndex, source.size) else source
        return ContextPlan.ManualCompact(
            existingSummary = effective,
            eligibleMessages = eligible.toList(),
            retainedMessages = retained.toList(),
        )
    }

    fun canCompactManually(
        messages: List<Message>,
        summary: ContextSummary?,
        policy: ContextWindowPolicy,
    ): Boolean = planManual(messages, summary, policy).eligibleMessages.isNotEmpty()

    /**
     * Assembles a request from the summary and retained messages, trimming oldest non-current
     * retained messages and then deterministically truncating the summary prefix until the
     * estimate fits [targetLimit]. Returns null when the hard limit cannot be satisfied.
     */
    fun assembleRequest(
        summaryContent: String?,
        retainedMessages: List<Message>,
        policy: ContextWindowPolicy,
        targetLimit: Int,
        extraOverheadTokens: Int = 0,
    ): AssembledRequest? {
        var retained = retainedMessages
            .filter {
                it.content.isNotBlank() ||
                    it.toolInvocations.isNotEmpty() ||
                    it.taskPlan?.steps?.isNotEmpty() == true
            }
            .sortedBy { it.id }
        var summary = summaryContent?.takeIf { it.isNotBlank() }
        var trims = 0

        while (true) {
            val messages = requestMessages(summary, retained)
            val estimate = estimateRequestTokens(messages, policy, extraOverheadTokens)
            if (estimate <= targetLimit) {
                return if (estimate <= policy.hardLimit) {
                    AssembledRequest(messages, estimate, trims)
                } else {
                    null
                }
            }
            if (retained.size > 1) {
                retained = retained.drop(1)
                trims++
                continue
            }
            if (summary != null) {
                val retainedOnlyEstimate = estimateRequestTokens(
                    requestMessages(null, retained),
                    policy,
                    extraOverheadTokens,
                )
                val allowedSummaryTokens = targetLimit - retainedOnlyEstimate -
                    policy.messageOverheadTokens - TokenEstimator.estimateText(SUMMARY_PREFIX)
                if (allowedSummaryTokens <= 0) {
                    summary = null
                    trims++
                    continue
                }
                val truncated = truncateTextToTokens(summary, allowedSummaryTokens)
                if (truncated.isBlank()) {
                    summary = null
                    trims++
                    continue
                }
                if (truncated == summary) {
                    // Cannot shave further under this deterministic truncation.
                    summary = null
                    trims++
                    continue
                }
                summary = truncated
                trims++
                continue
            }
            return null
        }
    }

    fun truncateTextToTokens(text: String, maxTokens: Int): String {
        if (text.isEmpty() || maxTokens <= 0) return ""
        if (TokenEstimator.estimateText(text) <= maxTokens) return text
        val ellipsis = "…"
        val ellipsisTokens = TokenEstimator.estimateText(ellipsis)
        if (maxTokens <= ellipsisTokens) return ellipsis
        val ellipsisBytes = ellipsis.toByteArray(Charsets.UTF_8).size
        val budgetBytes = maxTokens * 2 - ellipsisBytes
        val builder = StringBuilder()
        var usedBytes = 0
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            val character = String(Character.toChars(codePoint))
            val characterBytes = character.toByteArray(Charsets.UTF_8).size
            if (usedBytes + characterBytes > budgetBytes) break
            builder.append(character)
            usedBytes += characterBytes
            index += Character.charCount(codePoint)
        }
        val candidate = builder.toString().trimEnd() + ellipsis
        if (TokenEstimator.estimateText(candidate) <= maxTokens) return candidate
        var end = text.length
        while (end > 0) {
            val shorter = text.substring(0, end).trimEnd() + ellipsis
            if (TokenEstimator.estimateText(shorter) <= maxTokens) return shorter
            end--
        }
        return ellipsis
    }

    private fun selectRetainedTail(
        source: List<Message>,
        summary: ContextSummary?,
        policy: ContextWindowPolicy,
        extraOverheadTokens: Int,
    ): List<Message> {
        if (source.isEmpty()) return emptyList()
        val selectedNewestFirst = mutableListOf(source.last())
        for (index in source.lastIndex - 1 downTo 0) {
            val candidate = source[index]
            val trialChronological = (selectedNewestFirst + candidate).reversed()
            val trialWithSummaryEstimate = estimateRequestTokens(
                requestMessages(summary?.content, trialChronological),
                policy,
                extraOverheadTokens,
            )
            if (selectedNewestFirst.size < policy.minRetainedMessages) {
                if (trialWithSummaryEstimate <= policy.hardLimit) {
                    selectedNewestFirst.add(candidate)
                } else {
                    break
                }
            } else {
                val messagesOnlyEstimate = estimateRequestTokens(
                    requestMessages(null, trialChronological),
                    policy,
                    0,
                ) - policy.requestOverheadTokens
                if (messagesOnlyEstimate <= policy.recentBudget &&
                    trialWithSummaryEstimate <= policy.trigger
                ) {
                    selectedNewestFirst.add(candidate)
                } else {
                    break
                }
            }
        }
        return selectedNewestFirst.reversed()
    }
}
