package com.specktest.chat.domain.tasks

import com.specktest.chat.FakeModelCompletionClient
import com.specktest.chat.config.ModelConfig
import com.specktest.chat.data.remote.CompletionResult
import com.specktest.chat.data.remote.FunctionCallDto
import com.specktest.chat.data.remote.ToolCallDto
import com.specktest.chat.domain.StreamFailure
import com.specktest.chat.domain.tools.ToolDefinition
import com.specktest.chat.domain.tools.ToolRiskLevel
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskPlannerTest {
    private val config = ModelConfig("https://example.com/api/", "demo-model", "test-key")
    private val tools = listOf(
        ToolDefinition(
            name = "sample_tool",
            description = "performs a generic action",
            parameters = buildJsonObject { put("type", "object") },
            risk = ToolRiskLevel.READ_ONLY,
        ),
    )
    private val env = RuntimeEnvironmentInfo(0L, "UTC", "en-US")
    private val request = TaskPlanningRequest(
        userRequest = "do the thing",
        history = emptyList(),
        tools = tools,
        environment = env,
    )

    private fun toolCallResponse(arguments: String): CompletionResult.Success =
        CompletionResult.Success(
            content = "",
            toolCalls = listOf(
                ToolCallDto(
                    id = "call_plan",
                    function = FunctionCallDto(TaskLimits.PLANNER_TOOL_NAME, arguments),
                ),
            ),
        )

    @Test
    fun `planner sends generic tools and environment and parses submit_task_plan`() = runTest {
        val client = FakeModelCompletionClient()
        client.toolsHandler = { _, _, _, _ ->
            toolCallResponse(
                """{"goal":"g","tasks":[{"id":"t1","title":"step","tool":"sample_tool","arguments":{},"dependsOn":[],"parallelizable":false}]}""",
            )
        }
        val planner = OpenAiTaskPlanner(config, client)
        val result = planner.plan(request) as TaskPlanningResult.Success
        assertEquals("t1", result.draft.tasks.single().id)
        val sent = client.toolCalls.single()
        assertEquals(TaskLimits.PLANNER_TOOL_NAME, sent.third.single().function.name)
        val text = sent.second.joinToString("\n") { it.content }
        assertTrue(text.contains("sample_tool"))
        assertTrue(text.contains("runtime_context:"))
        assertTrue(text.contains("do the thing"))
        assertFalse(text.contains("天气"))
        assertFalse(text.contains("新闻"))
        assertFalse(text.contains("weather", ignoreCase = true))
        assertFalse(text.contains("news", ignoreCase = true))
        @Suppress("UNUSED_VARIABLE")
        val choice = client.lastToolChoice
        assertTrue(choice.toString().contains(TaskLimits.PLANNER_TOOL_NAME))
    }

    @Test
    fun `empty tasks plan is valid`() = runTest {
        val client = FakeModelCompletionClient()
        client.toolsHandler = { _, _, _, _ -> CompletionResult.Success("{\"tasks\":[]}") }
        val result = OpenAiTaskPlanner(config, client).plan(request) as TaskPlanningResult.Success
        assertTrue(result.draft.tasks.isEmpty())
    }

    @Test
    fun `falls back to json content and reports parse failure`() = runTest {
        val client = FakeModelCompletionClient()
        client.toolsHandler = { _, _, _, _ ->
            CompletionResult.Success("```json\n{\"tasks\":[{\"id\":\"t1\",\"title\":\"a\",\"tool\":\"sample_tool\"}]}\n```")
        }
        val planner = OpenAiTaskPlanner(config, client)
        assertTrue(planner.plan(request) is TaskPlanningResult.Success)
        client.toolsHandler = { _, _, _, _ -> CompletionResult.Success("not a plan") }
        assertTrue(OpenAiTaskPlanner(config, client).plan(request) is TaskPlanningResult.Failed)
    }

    @Test
    fun `unsupported provider maps to unsupported fallback`() = runTest {
        val client = FakeModelCompletionClient()
        client.toolsHandler = { _, _, _, _ -> CompletionResult.Failed(StreamFailure.ToolUnsupported) }
        val result = OpenAiTaskPlanner(config, client).plan(request)
        assertEquals(TaskPlanningResult.Unsupported, result)
    }

    @Test
    fun `replan prompt includes completed failed and pending context`() = runTest {
        val client = FakeModelCompletionClient()
        client.toolsHandler = { _, _, _, _ -> CompletionResult.Success("{\"tasks\":[]}") }
        val step = TaskStep(
            id = 1,
            planId = 1,
            conversationId = 1,
            messageId = 1,
            taskKey = "t1",
            title = "done",
            toolName = "sample_tool",
            argumentsTemplateJson = "{}",
            status = TaskStatus.SUCCESS,
            resultSummary = "summary-value",
        )
        val failed = step.copy(taskKey = "t2", status = TaskStatus.FAILED, errorMessage = "error-value")
        val context = TaskReplanContext(
            plan = TaskPlan(1, 1, 1, "g", TaskPlanStatus.EXECUTING, 0, 1, 1),
            originalRequest = "do the thing",
            completedSteps = listOf(step),
            failedSteps = listOf(failed),
            pendingSteps = emptyList(),
            replanCount = 0,
        )
        OpenAiTaskPlanner(config, client).replan(request, context)
        val text = client.toolCalls.single().second.last().content
        assertTrue(text.contains("summary-value"))
        assertTrue(text.contains("error-value"))
        assertTrue(text.contains("do the thing"))
    }
}
