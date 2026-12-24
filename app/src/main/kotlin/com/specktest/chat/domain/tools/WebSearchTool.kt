package com.specktest.chat.domain.tools

import com.specktest.chat.data.remote.SearchClient
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

class WebSearchTool(
    private val searchClient: SearchClient,
    private val defaultMaxResults: Int = ToolLimits.MAX_SEARCH_RESULTS,
) : Tool {
    override val definition: ToolDefinition = ToolDefinition(
        name = NAME,
        description = "联网搜索公开网页信息，返回相关网页的标题、链接和摘要。当问题需要实时信息、最新新闻或外部事实核查时使用。",
        parameters = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("query") {
                    put("type", "string")
                    put("description", "搜索关键词")
                    put("maxLength", ToolLimits.MAX_QUERY_LENGTH)
                }
                putJsonObject("max_results") {
                    put("type", "integer")
                    put("description", "返回结果数量，默认 5")
                    put("minimum", 1)
                    put("maximum", ToolLimits.MAX_SEARCH_RESULTS)
                }
            }
            put("required", kotlinx.serialization.json.JsonArray(listOf(JsonPrimitive("query"))))
            put("additionalProperties", false)
        },
        risk = ToolRiskLevel.NETWORK,
    )

    override suspend fun execute(args: JsonObject): ToolExecutionResult {
        val query = (args["query"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (query.isBlank()) return ToolExecutionResult.Failure("搜索关键词不能为空")
        val requested = (args["max_results"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
            ?.coerceIn(1, ToolLimits.MAX_SEARCH_RESULTS)
            ?: defaultMaxResults.coerceIn(1, ToolLimits.MAX_SEARCH_RESULTS)
        val results = try {
            searchClient.search(query, requested)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ToolExecutionResult.Failure(
                ToolResultFormatter.sanitizeErrorMessage(e.message ?: "搜索失败"),
            )
        }
        if (results.isEmpty()) {
            return ToolExecutionResult.Success(
                content = "未找到相关搜索结果。",
                summary = "未找到相关结果",
            )
        }
        val limited = ToolResultFormatter.limitSources(results, requested)
        val rawContent = limited.mapIndexed { index, source ->
            val title = source.title.ifBlank { "无标题" }
            "[${index + 1}] $title\n链接: ${source.url}\n摘要: ${source.snippet}"
        }.joinToString("\n\n")
        val truncated = ToolResultFormatter.truncateContent(rawContent)
        val summary = ToolResultFormatter.summarize(
            "找到 ${limited.size} 条结果：" + limited.joinToString("；") { it.title.ifBlank { it.url } },
        )
        return ToolExecutionResult.Success(
            content = truncated.content,
            summary = summary,
            sources = limited,
            truncated = truncated.truncated,
        )
    }

    companion object {
        const val NAME = "web_search"
    }
}
