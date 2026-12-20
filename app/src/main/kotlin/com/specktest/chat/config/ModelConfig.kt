package com.specktest.chat.config

data class ModelConfig(
    val baseUrl: String,
    val modelName: String,
    val apiKey: String,
    val contextWindowTokens: Int = DEFAULT_CONTEXT_WINDOW_TOKENS,
) {
    val isComplete: Boolean
        get() = baseUrl.isNotBlank() &&
            modelName.isNotBlank() &&
            apiKey.isNotBlank() &&
            (baseUrl.startsWith("http://") || baseUrl.startsWith("https://"))

    companion object {
        const val DEFAULT_CONTEXT_WINDOW_TOKENS = 32_768

        fun fromBuildConfig(
            baseUrl: String,
            modelName: String,
            apiKey: String,
            contextWindowRaw: String = "",
        ): ModelConfig =
            ModelConfig(
                baseUrl = normalizeBaseUrl(baseUrl),
                modelName = modelName.trim(),
                apiKey = apiKey.trim(),
                contextWindowTokens = parseContextWindow(contextWindowRaw),
            )

        fun parseContextWindow(raw: String): Int =
            raw.trim().toIntOrNull()?.takeIf { it > 0 } ?: DEFAULT_CONTEXT_WINDOW_TOKENS

        fun normalizeBaseUrl(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""
            return if (trimmed.endsWith("/")) trimmed else "$trimmed/"
        }
    }
}
