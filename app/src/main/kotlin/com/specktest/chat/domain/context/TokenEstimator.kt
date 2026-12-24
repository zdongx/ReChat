package com.specktest.chat.domain.context

object TokenEstimator {
    fun estimateText(text: String): Int {
        if (text.isEmpty()) return 0
        val bytes = text.toByteArray(Charsets.UTF_8).size
        return (bytes + 1) / 2
    }

    fun estimateMessageTokens(content: String, policy: ContextWindowPolicy): Int =
        estimateText(content) + policy.messageOverheadTokens

    fun estimateRequestTokens(
        messages: List<ContextRequestMessage>,
        policy: ContextWindowPolicy,
        extraOverheadTokens: Int = 0,
    ): Int = policy.requestOverheadTokens + extraOverheadTokens + messages.sumOf { message ->
        estimateMessageTokens(message.content, policy) +
            message.toolCalls.orEmpty().sumOf { call ->
                estimateText(call.name) + estimateText(call.argumentsJson)
            }
    }
}
