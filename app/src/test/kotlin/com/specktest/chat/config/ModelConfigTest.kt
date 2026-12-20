package com.specktest.chat.config

import org.junit.Assert.assertEquals
import org.junit.Test

class ModelConfigTest {

    @Test
    fun `default context window tokens is 32768`() {
        val config = ModelConfig("https://example.com/", "demo", "key")
        assertEquals(32_768, config.contextWindowTokens)
        assertEquals(32_768, ModelConfig.DEFAULT_CONTEXT_WINDOW_TOKENS)
    }

    @Test
    fun `valid positive context window raw value overrides default`() {
        val config = ModelConfig.fromBuildConfig(
            baseUrl = "https://example.com/",
            modelName = " demo ",
            apiKey = " key ",
            contextWindowRaw = "1024",
        )
        assertEquals(1_024, config.contextWindowTokens)
        assertEquals("demo", config.modelName)
        assertEquals("key", config.apiKey)
    }

    @Test
    fun `empty zero negative or non numeric context window falls back to default`() {
        assertEquals(32_768, ModelConfig.parseContextWindow(""))
        assertEquals(32_768, ModelConfig.parseContextWindow("   "))
        assertEquals(32_768, ModelConfig.parseContextWindow("0"))
        assertEquals(32_768, ModelConfig.parseContextWindow("-10"))
        assertEquals(32_768, ModelConfig.parseContextWindow("abc"))
    }

    @Test
    fun `three argument fromBuildConfig remains compatible`() {
        val config = ModelConfig.fromBuildConfig("example.com", "m", "k")
        assertEquals("example.com/", config.baseUrl)
        assertEquals(32_768, config.contextWindowTokens)
    }
}
