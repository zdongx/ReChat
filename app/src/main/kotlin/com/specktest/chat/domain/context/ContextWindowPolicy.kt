package com.specktest.chat.domain.context

import com.specktest.chat.config.ModelConfig

data class ContextWindowPolicy(
    val capacity: Int = ModelConfig.DEFAULT_CONTEXT_WINDOW_TOKENS,
    val messageOverheadTokens: Int = MESSAGE_OVERHEAD_TOKENS,
    val requestOverheadTokens: Int = REQUEST_OVERHEAD_TOKENS,
    val minRetainedMessages: Int = MIN_RETAINED_MESSAGES,
    val summaryTimeoutMs: Long = SUMMARY_TIMEOUT_MS,
) {
    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    val trigger: Int
        get() = capacity * TRIGGER_PERCENT / 100

    val hardLimit: Int
        get() = capacity * HARD_LIMIT_PERCENT / 100

    val recentBudget: Int
        get() = capacity * RECENT_BUDGET_PERCENT / 100

    val summaryReserve: Int
        get() = capacity * SUMMARY_RESERVE_PERCENT / 100

    val summaryInputBudget: Int
        get() = capacity * SUMMARY_INPUT_BUDGET_PERCENT / 100

    companion object {
        const val TRIGGER_PERCENT = 80
        const val HARD_LIMIT_PERCENT = 90
        const val RECENT_BUDGET_PERCENT = 35
        const val SUMMARY_RESERVE_PERCENT = 20
        const val SUMMARY_INPUT_BUDGET_PERCENT = 50
        const val MESSAGE_OVERHEAD_TOKENS = 8
        const val REQUEST_OVERHEAD_TOKENS = 256
        const val MIN_RETAINED_MESSAGES = 4
        const val SUMMARY_TIMEOUT_MS = 20_000L

        fun fromModelConfig(config: ModelConfig): ContextWindowPolicy =
            ContextWindowPolicy(capacity = config.contextWindowTokens)
    }
}
