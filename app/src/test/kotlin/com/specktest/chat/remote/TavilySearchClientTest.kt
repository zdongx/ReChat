package com.specktest.chat.remote

import com.specktest.chat.config.SearchConfig
import com.specktest.chat.data.remote.SearchClientException
import com.specktest.chat.data.remote.TavilySearchClient
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TavilySearchClientTest {

    private val client = TavilySearchClient(
        config = SearchConfig("https://api.tavily.com/", "tvly-test"),
        baseClient = OkHttpClient(),
    )

    @Test
    fun `parses tavily results with title url content and snippet fallback`() {
        val results = client.parseResults(
            """
            {"results":[
              {"title":"T1","url":"https://a.com","content":"S1"},
              {"title":"T2","url":"https://b.com","snippet":"S2"},
              {"title":"","url":"","content":""}
            ]}
            """.trimIndent(),
        )
        assertEquals(2, results.size)
        assertEquals("T1", results[0].title)
        assertEquals("https://a.com", results[0].url)
        assertEquals("S1", results[0].snippet)
        assertEquals("S2", results[1].snippet)
    }

    @Test
    fun `malformed response throws safe search error`() {
        val error = runCatching { client.parseResults("not-json") }.exceptionOrNull()
        assertTrue(error is SearchClientException)
        assertFalse(error!!.message!!.contains("tvly"))
    }

    @Test
    fun `unconfigured search throws readable error without key`() = runTest {
        val unconfigured = TavilySearchClient(
            config = SearchConfig("https://api.tavily.com/", ""),
            baseClient = OkHttpClient(),
        )
        val error = runCatching { unconfigured.search("q", 5) }.exceptionOrNull()
        assertTrue(error is SearchClientException)
        assertEquals("搜索服务未配置", error!!.message)
    }

    @Test
    fun `config normalization provides default endpoint`() {
        val config = SearchConfig.fromBuildConfig("", " key ")
        assertEquals(SearchConfig.DEFAULT_BASE_URL, config.baseUrl)
        assertTrue(config.isConfigured)
        assertFalse(SearchConfig.fromBuildConfig("", "").isConfigured)
    }
}
