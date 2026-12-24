package com.specktest.chat.config

data class SearchConfig(
    val baseUrl: String,
    val apiKey: String,
) {
    val isConfigured: Boolean
        get() = apiKey.isNotBlank() &&
            (baseUrl.startsWith("http://") || baseUrl.startsWith("https://"))

    companion object {
        const val DEFAULT_BASE_URL = "https://api.tavily.com/"

        fun fromBuildConfig(baseUrlRaw: String, apiKeyRaw: String): SearchConfig {
            val url = baseUrlRaw.trim().ifBlank { DEFAULT_BASE_URL }.let {
                if (it.endsWith("/")) it else "$it/"
            }
            return SearchConfig(baseUrl = url, apiKey = apiKeyRaw.trim())
        }
    }
}
