package com.specktest.chat.data.remote

import com.specktest.chat.config.SearchConfig
import com.specktest.chat.domain.tools.SearchSource
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class SearchClientException(message: String) : Exception(message)

interface SearchClient {
    suspend fun search(query: String, maxResults: Int): List<SearchSource>
}

class TavilySearchClient(
    private val config: SearchConfig,
    baseClient: OkHttpClient,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    },
) : SearchClient {
    private val client: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    override suspend fun search(query: String, maxResults: Int): List<SearchSource> {
        if (!config.isConfigured) {
            throw SearchClientException("搜索服务未配置")
        }
        val endpoint = config.baseUrl.trimEnd('/').let { base ->
            if (base.endsWith("/search")) base else "$base/search"
        }
        val payload = buildJsonObject {
            put("query", query)
            put("max_results", maxResults)
            put("search_depth", "basic")
        }.toString()
        val request = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer ${config.apiKey}")
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        val raw = execute(request)
        return parseResults(raw)
    }

    internal fun parseResults(raw: String): List<SearchSource> {
        val root = try {
            json.parseToJsonElement(raw) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: throw SearchClientException("搜索服务响应异常")
        val results = root["results"] as? JsonArray ?: return emptyList()
        return results.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val title = obj.string("title")
            val url = obj.string("url")
            val snippet = obj.string("content").ifBlank { obj.string("snippet") }
            if (title.isBlank() && url.isBlank() && snippet.isBlank()) {
                null
            } else {
                SearchSource(title = title, url = url, snippet = snippet)
            }
        }
    }

    private fun JsonObject.string(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    private suspend fun execute(request: Request): String = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) {
                        val message = if (call.isCanceled()) "搜索请求已取消" else "搜索网络异常"
                        continuation.resumeWithException(SearchClientException(message))
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        response.use { resp ->
                            if (!resp.isSuccessful) {
                                if (continuation.isActive) {
                                    continuation.resumeWithException(
                                        SearchClientException("搜索服务错误 (${resp.code})"),
                                    )
                                }
                                return
                            }
                            val body = resp.body?.string().orEmpty()
                            if (continuation.isActive) continuation.resume(body)
                        }
                    } catch (e: IOException) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(SearchClientException("搜索响应读取失败"))
                        }
                    }
                }
            },
        )
    }
}
