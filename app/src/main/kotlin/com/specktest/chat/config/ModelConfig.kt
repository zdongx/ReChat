package com.specktest.chat.config

data class ModelConfig(
    val baseUrl: String,
    val modelName: String,
    val apiKey: String,
) {
    val isComplete: Boolean
        get() = baseUrl.isNotBlank() &&
            modelName.isNotBlank() &&
            apiKey.isNotBlank() &&
            (baseUrl.startsWith("http://") || baseUrl.startsWith("https://"))

    companion object {
        fun fromBuildConfig(baseUrl: String, modelName: String, apiKey: String): ModelConfig =
            ModelConfig(
                baseUrl = normalizeBaseUrl(baseUrl),
                modelName = modelName.trim(),
                apiKey = apiKey.trim(),
            )

        fun normalizeBaseUrl(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""
            return if (trimmed.endsWith("/")) trimmed else "$trimmed/"
        }
    }
}
