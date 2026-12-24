package com.specktest.chat.domain.tools

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolRegistryTest {

    private fun tool(name: String, risk: ToolRiskLevel = ToolRiskLevel.READ_ONLY): Tool =
        object : Tool {
            override val definition = ToolDefinition(
                name = name,
                description = "test tool",
                parameters = buildJsonObject { put("type", "object") },
                risk = risk,
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult =
                ToolExecutionResult.Success("ok", "ok")
        }

    @Test
    fun `local tools are always available regardless of web search toggle`() {
        val registry = ToolRegistry(
            listOf(
                tool(CalculatorTool.NAME, ToolRiskLevel.LOCAL_COMPUTE),
                tool(CurrentTimeTool.NAME),
                tool(WebSearchTool.NAME, ToolRiskLevel.NETWORK),
                tool("custom_local", ToolRiskLevel.LOCAL_COMPUTE),
            ),
        )
        val off = registry.definitionsFor(webSearchEnabled = false).map { it.name }
        assertEquals(
            setOf(CalculatorTool.NAME, CurrentTimeTool.NAME, "custom_local"),
            off.toSet(),
        )
        assertTrue(WebSearchTool.NAME !in off)
    }

    @Test
    fun `web search joins the catalog only when enabled`() {
        val registry = ToolRegistry(
            listOf(
                tool(CalculatorTool.NAME, ToolRiskLevel.LOCAL_COMPUTE),
                tool(CurrentTimeTool.NAME),
                tool(WebSearchTool.NAME, ToolRiskLevel.NETWORK),
            ),
        )
        val on = registry.definitionsFor(webSearchEnabled = true).map { it.name }
        assertEquals(
            setOf(CalculatorTool.NAME, CurrentTimeTool.NAME, WebSearchTool.NAME),
            on.toSet(),
        )
    }

    @Test
    fun `empty registry returns empty catalog for both toggle states`() {
        val registry = ToolRegistry(emptyList())
        assertTrue(registry.definitionsFor(webSearchEnabled = false).isEmpty())
        assertTrue(registry.definitionsFor(webSearchEnabled = true).isEmpty())
    }
}
