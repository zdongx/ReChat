package com.specktest.chat.domain.tools

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CalculatorEvaluatorTest {

    @Test
    fun `evaluates precedence parentheses decimals and unary signs`() {
        assertEquals(7.0, CalculatorEvaluator.evaluate("1 + 2 * 3"), 0.0001)
        assertEquals(9.0, CalculatorEvaluator.evaluate("(1 + 2) * 3"), 0.0001)
        assertEquals(0.5, CalculatorEvaluator.evaluate("1 / 2"), 0.0001)
        assertEquals(-5.0, CalculatorEvaluator.evaluate("-5"), 0.0001)
        assertEquals(4.0, CalculatorEvaluator.evaluate("--4"), 0.0001)
        assertEquals(2.5, CalculatorEvaluator.evaluate("(2.5)"), 0.0001)
    }

    @Test
    fun `rejects malformed expressions and division by zero`() {
        listOf("", "   ", "1 +", "(1+2", "1+2)", "2 ** 3", "abc", "1/0", "1//2", "系统命令", "1".repeat(300))
            .forEach { expression ->
                val error = runCatching { CalculatorEvaluator.evaluate(expression) }.exceptionOrNull()
                assertTrue("expected error for $expression, got $error", error is CalculatorEvaluationException)
            }
    }

    @Test
    fun `tool returns formatted result and summary`() = runTest {
        val tool = CalculatorTool()
        val result = tool.execute(buildJsonObject { put("expression", "128 * 37") })
        assertTrue(result is ToolExecutionResult.Success)
        result as ToolExecutionResult.Success
        assertEquals("4736", result.content)
        assertTrue(result.summary.contains("128 * 37"))
    }

    @Test
    fun `tool handles zero result and invalid expression as failure`() = runTest {
        val tool = CalculatorTool()
        val zero = tool.execute(buildJsonObject { put("expression", "5-5") })
        assertEquals("0", (zero as ToolExecutionResult.Success).content)
        val invalid = tool.execute(buildJsonObject { put("expression", "1/0") })
        assertTrue(invalid is ToolExecutionResult.Failure)
    }
}
