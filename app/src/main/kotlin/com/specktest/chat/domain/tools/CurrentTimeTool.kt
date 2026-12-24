package com.specktest.chat.domain.tools

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class CurrentTimeTool(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) : Tool {
    override val definition: ToolDefinition = ToolDefinition(
        name = NAME,
        description = "获取当前日期、时间和时区。当用户询问现在几点、今天几号或星期几时使用。",
        parameters = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {})
            put("additionalProperties", false)
        },
        risk = ToolRiskLevel.READ_ONLY,
    )

    override suspend fun execute(args: JsonObject): ToolExecutionResult {
        val currentZone = zone()
        val formatted = Instant.ofEpochMilli(clock())
            .atZone(currentZone)
            .format(FORMATTER.withZone(currentZone))
        val content = "当前时间：$formatted（时区：${currentZone.id}）"
        return ToolExecutionResult.Success(
            content = content,
            summary = formatted,
        )
    }

    companion object {
        const val NAME = "current_time"
        private val FORMATTER = DateTimeFormatter.ofPattern(
            "yyyy-MM-dd HH:mm:ss EEE",
            Locale.SIMPLIFIED_CHINESE,
        )
    }
}
