package com.specktest.chat.domain.tools

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

class ToolRegistry(
    tools: List<Tool>,
) {
    private val byName: Map<String, Tool> = tools.associateBy { it.definition.name }

    fun allDefinitions(): List<ToolDefinition> = byName.values.map { it.definition }

    fun definitionsFor(webSearchEnabled: Boolean): List<ToolDefinition> =
        byName.values.map { it.definition }.filter { definition ->
            when (definition.name) {
                WebSearchTool.NAME -> webSearchEnabled
                else -> true
            }
        }

    fun definition(name: String): ToolDefinition? = byName[name]?.definition

    fun tool(name: String): Tool? = byName[name]

    suspend fun execute(call: ToolCall): ToolExecutionResult {
        val tool = byName[call.name]
            ?: return ToolExecutionResult.Failure("未知工具：${call.name}")
        val args = try {
            ToolArgumentValidator.parseAndValidate(call.argumentsJson, tool.definition)
        } catch (e: ToolArgumentValidationException) {
            return ToolExecutionResult.Failure(e.message ?: "参数不合法")
        } catch (_: Exception) {
            return ToolExecutionResult.Failure("参数不合法")
        }
        val timeoutMs = when (tool.definition.risk) {
            ToolRiskLevel.NETWORK -> ToolLimits.WEB_SEARCH_TIMEOUT_MS
            else -> ToolLimits.LOCAL_TOOL_TIMEOUT_MS
        }
        val raw: ToolExecutionResult = try {
            withTimeout(timeoutMs) { tool.execute(args) }
        } catch (e: TimeoutCancellationException) {
            return ToolExecutionResult.Failure("工具执行超时")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ToolExecutionResult.Failure(
                ToolResultFormatter.sanitizeErrorMessage(e.message ?: "工具执行失败"),
            )
        }
        return when (raw) {
            is ToolExecutionResult.Success -> {
                val truncated = ToolResultFormatter.truncateContent(raw.content)
                val summary = ToolResultFormatter.summarize(
                    raw.summary.ifBlank { raw.content },
                )
                ToolExecutionResult.Success(
                    content = truncated.content,
                    summary = summary,
                    sources = ToolResultFormatter.limitSources(raw.sources),
                    truncated = raw.truncated || truncated.truncated,
                )
            }

            is ToolExecutionResult.Failure -> ToolExecutionResult.Failure(
                ToolResultFormatter.sanitizeErrorMessage(raw.message),
            )
        }
    }
}
