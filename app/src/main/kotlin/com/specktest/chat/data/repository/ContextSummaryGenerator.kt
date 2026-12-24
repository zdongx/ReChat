package com.specktest.chat.data.repository

import com.specktest.chat.config.ModelConfig
import com.specktest.chat.data.remote.ChatMessageDto
import com.specktest.chat.data.remote.CompletionResult
import com.specktest.chat.data.remote.ModelCompletionClient
import com.specktest.chat.domain.StreamFailure
import com.specktest.chat.domain.context.ContextPlanner
import com.specktest.chat.domain.context.ContextWindowPolicy
import com.specktest.chat.domain.context.TokenEstimator
import com.specktest.chat.domain.models.Message
import com.specktest.chat.domain.models.MessageRole
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

sealed interface SummaryGenerationResult {
    data class Success(val content: String, val chunkCount: Int) : SummaryGenerationResult
    data class Failure(val failure: StreamFailure) : SummaryGenerationResult
}

class ContextSummaryGenerator(
    private val completionClient: ModelCompletionClient,
) {
    suspend fun generate(
        config: ModelConfig,
        existingSummary: String?,
        eligibleMessages: List<Message>,
        policy: ContextWindowPolicy,
    ): SummaryGenerationResult {
        val messages = eligibleMessages
            .filter { it.content.isNotBlank() }
            .sortedBy { it.id }
        if (messages.isEmpty()) return SummaryGenerationResult.Failure(StreamFailure.StreamError)

        val systemPrompt = SUMMARY_SYSTEM_PROMPT
        val systemTokens = TokenEstimator.estimateText(systemPrompt) + policy.messageOverheadTokens
        val availableContentTokens =
            policy.summaryInputBudget - systemTokens - policy.messageOverheadTokens
        if (availableContentTokens <= 0) {
            return SummaryGenerationResult.Failure(StreamFailure.StreamError)
        }

        var accumulated: String? = existingSummary?.trim()?.takeIf { it.isNotEmpty() }
        var index = 0
        var chunkCount = 0
        while (index < messages.size) {
            val priorSummary = accumulated
            val priorBudget = if (priorSummary != null) {
                maxOf(1, availableContentTokens / 3)
            } else {
                0
            }
            val priorForPrompt = priorSummary?.let {
                ContextPlanner.truncateTextToTokens(it, priorBudget)
            }
            val prefix = if (priorForPrompt.isNullOrBlank()) {
                "待汇总对话：\n"
            } else {
                "已有摘要：\n$priorForPrompt\n\n新增对话：\n"
            }
            val prefixTokens = TokenEstimator.estimateText(prefix)
            if (prefixTokens >= availableContentTokens) {
                return SummaryGenerationResult.Failure(StreamFailure.StreamError)
            }

            val lines = mutableListOf<String>()
            while (index < messages.size) {
                val message = messages[index]
                val line = formatTranscriptLine(message)
                val candidateContent = buildUserContent(prefix, lines + line)
                if (TokenEstimator.estimateText(candidateContent) <= availableContentTokens) {
                    lines.add(line)
                    index++
                } else if (lines.isNotEmpty()) {
                    break
                } else {
                    val truncatedLine = truncateTranscriptLine(
                        message = message,
                        prefix = prefix,
                        availableContentTokens = availableContentTokens,
                    ) ?: return SummaryGenerationResult.Failure(StreamFailure.StreamError)
                    lines.add(truncatedLine)
                    index++
                    break
                }
            }
            if (lines.isEmpty()) {
                return SummaryGenerationResult.Failure(StreamFailure.StreamError)
            }
            val userContent = buildUserContent(prefix, lines)
            if (TokenEstimator.estimateText(userContent) > availableContentTokens) {
                return SummaryGenerationResult.Failure(StreamFailure.StreamError)
            }

            val requestMessages = listOf(
                ChatMessageDto(role = "system", content = systemPrompt),
                ChatMessageDto(role = "user", content = userContent),
            )
            val outcome = try {
                withTimeoutOrNull(policy.summaryTimeoutMs) {
                    completionClient.complete(config, requestMessages)
                }
            } catch (e: CancellationException) {
                throw e
            }
            when (outcome) {
                null -> return SummaryGenerationResult.Failure(StreamFailure.Timeout)
                is CompletionResult.Failed -> return SummaryGenerationResult.Failure(outcome.failure)
                is CompletionResult.Success -> {
                    val trimmed = outcome.content.trim()
                    if (trimmed.isEmpty()) {
                        return SummaryGenerationResult.Failure(StreamFailure.StreamError)
                    }
                    accumulated = trimmed
                    chunkCount++
                }
            }
        }
        val finalContent = accumulated?.trim().orEmpty()
        if (finalContent.isEmpty()) {
            return SummaryGenerationResult.Failure(StreamFailure.StreamError)
        }
        return SummaryGenerationResult.Success(finalContent, chunkCount)
    }

    private fun formatTranscriptLine(message: Message): String {
        val label = if (message.role == MessageRole.USER) "用户" else "AI"
        val toolNote = if (message.toolInvocations.isNotEmpty()) {
            " [工具: " + message.toolInvocations
                .sortedWith(compareBy({ it.stepIndex }, { it.callOrder }, { it.id }))
                .joinToString("; ") { invocation ->
                    val summary = invocation.resultSummary ?: invocation.errorMessage ?: ""
                    "${invocation.toolName}(${invocation.status.name}${if (summary.isNotBlank()) ": $summary" else ""})"
                } + "]"
        } else {
            ""
        }
        val taskNote = message.taskPlan?.steps?.takeIf { it.isNotEmpty() }?.let { steps ->
            " [任务: " + steps.sortedBy { it.stepOrder }.joinToString("; ") { step ->
                val summary = step.resultSummary ?: step.errorMessage ?: ""
                "${step.title}(${step.status.name}${if (summary.isNotBlank()) ": $summary" else ""})"
            } + "]"
        }.orEmpty()
        return "$label$toolNote$taskNote: ${message.content}"
    }

    private fun buildUserContent(prefix: String, lines: List<String>): String =
        prefix + lines.joinToString("\n")

    private fun truncateTranscriptLine(
        message: Message,
        prefix: String,
        availableContentTokens: Int,
    ): String? {
        val label = if (message.role == MessageRole.USER) "用户" else "AI"
        val labelPrefix = "$label: "
        val fixedTokens = TokenEstimator.estimateText(prefix) + TokenEstimator.estimateText(labelPrefix)
        val contentBudget = availableContentTokens - fixedTokens
        if (contentBudget <= 0) return null
        val truncated = ContextPlanner.truncateTextToTokens(message.content, contentBudget)
        if (truncated.isBlank()) return null
        return "$labelPrefix$truncated"
    }

    companion object {
        const val SUMMARY_SYSTEM_PROMPT =
            "你是对话摘要助手。请把给定的较早对话历史压缩为一段简洁摘要，保留关键事实、用户偏好与约束、已达成结论或决定、未完成事项与指代关系，去除寒暄，不添加新信息，只输出摘要正文，不超过400个中文字符。"
    }
}
