package com.specktest.chat.domain.tools

import com.specktest.chat.data.remote.SearchClient
import com.specktest.chat.data.remote.SearchClientException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSearchToolTest {

    private class FakeSearchClient(
        var results: List<SearchSource> = emptyList(),
        var error: Throwable? = null,
    ) : SearchClient {
        var lastQuery: String? = null
        var lastMax: Int? = null
        override suspend fun search(query: String, maxResults: Int): List<SearchSource> {
            lastQuery = query
            lastMax = maxResults
            error?.let { throw it }
            return results
        }
    }

    private fun args(query: String, max: Int? = null) = buildJsonObject {
        put("query", query)
        if (max != null) put("max_results", max)
    }

    @Test
    fun `search success returns formatted content summary and sources`() = runTest {
        val client = FakeSearchClient(
            results = listOf(
                SearchSource("南京天气", "https://weather.example/1", "今天晴 18 度"),
                SearchSource("南京旅游", "https://travel.example/2", "中山陵"),
            ),
        )
        val tool = WebSearchTool(client)
        val result = tool.execute(args("南京天气", 2)) as ToolExecutionResult.Success
        assertEquals("南京天气", client.lastQuery)
        assertEquals(2, client.lastMax)
        assertTrue(result.content.contains("南京天气"))
        assertTrue(result.content.contains("https://weather.example/1"))
        assertEquals(2, result.sources.size)
        assertTrue(result.summary.contains("2 条"))
        assertFalse(result.truncated)
    }

    @Test
    fun `empty results are handled as readable success`() = runTest {
        val tool = WebSearchTool(FakeSearchClient(results = emptyList()))
        val result = tool.execute(args("不存在")) as ToolExecutionResult.Success
        assertTrue(result.content.contains("未找到"))
        assertTrue(result.sources.isEmpty())
    }

    @Test
    fun `unconfigured or failed search maps to sanitized failure`() = runTest {
        val tool = WebSearchTool(
            FakeSearchClient(error = SearchClientException("搜索服务未配置 tvly-secret")),
        )
        val result = tool.execute(args("天气")) as ToolExecutionResult.Failure
        assertTrue(result.message.contains("搜索服务未配置"))
        assertFalse(result.message.contains("tvly-secret"))
    }

    @Test
    fun `long search content and too many sources are truncated`() = runTest {
        val sources = (1..8).map { i ->
            SearchSource("t".repeat(120) + i, "https://example.com/" + "a".repeat(200) + "/$i", "字".repeat(400))
        }
        val tool = WebSearchTool(FakeSearchClient(results = sources))
        val result = tool.execute(args("query", 8)) as ToolExecutionResult.Success
        assertEquals(ToolLimits.MAX_SEARCH_RESULTS, result.sources.size)
        assertTrue(result.truncated)
        assertTrue(result.content.length <= ToolLimits.MAX_TOOL_RESULT_CHARS + 30)
        assertTrue(result.content.endsWith(ToolResultFormatter.TRUNCATED_SUFFIX))
    }
}
