package com.specktest.chat.domain.tools

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.math.BigDecimal

class CalculatorTool : Tool {
    override val definition: ToolDefinition = ToolDefinition(
        name = NAME,
        description = "计算算术表达式，支持加、减、乘、除、括号和小数。适合需要精确计算的数学问题。",
        parameters = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("expression") {
                    put("type", "string")
                    put("description", "只包含数字、+ - * / 和括号的算术表达式")
                    put("maxLength", ToolLimits.MAX_EXPRESSION_LENGTH)
                }
            }
            put("required", kotlinx.serialization.json.JsonArray(listOf(JsonPrimitive("expression"))))
            put("additionalProperties", false)
        },
        risk = ToolRiskLevel.LOCAL_COMPUTE,
    )

    override suspend fun execute(args: JsonObject): ToolExecutionResult {
        val expression = (args["expression"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (expression.isBlank()) return ToolExecutionResult.Failure("表达式为空")
        val value = try {
            CalculatorEvaluator.evaluate(expression)
        } catch (e: CalculatorEvaluationException) {
            return ToolExecutionResult.Failure("计算失败：${e.message}")
        }
        val formatted = formatNumber(value)
        return ToolExecutionResult.Success(
            content = formatted,
            summary = "$expression = $formatted",
        )
    }

    private fun formatNumber(value: Double): String {
        if (value == 0.0) return "0"
        val whole = value.toLong()
        if (value == whole.toDouble() && kotlin.math.abs(value) < 1e15) return whole.toString()
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
    }

    companion object {
        const val NAME = "calculator"
    }
}
