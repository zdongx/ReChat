package com.specktest.chat.ui.chat

import com.specktest.chat.domain.models.ToolInvocationStatus
import com.specktest.chat.domain.tasks.TaskPlanStatus
import com.specktest.chat.domain.tasks.TaskStatus
import com.specktest.chat.domain.tools.SearchSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskStepToolPresentationTest {

    @Test
    fun `task label uses one-based chinese numbering`() {
        assertEquals("任务1", taskLabel(0))
        assertEquals("任务2", taskLabel(1))
        assertEquals("任务10", taskLabel(9))
    }

    @Test
    fun `steps are numbered by step order and dependencies map to task labels`() {
        val plan = plan(
            steps = listOf(
                step(
                    key = "t2",
                    order = 1,
                    status = TaskStatus.SUCCESS,
                    tool = "web_search",
                    toolDisplayName = "网页搜索",
                    dependsOn = listOf("t1", "t1", "missing"),
                    toolInvocationId = 20L,
                ),
                step(
                    key = "t1",
                    order = 0,
                    status = TaskStatus.SUCCESS,
                    tool = "current_time",
                    toolDisplayName = "当前时间",
                    parallelizable = true,
                    toolInvocationId = 10L,
                ),
            ),
        )
        val invocations = listOf(
            invocation(
                id = 10L,
                toolName = "current_time",
                displayName = "当前时间",
                resultSummary = "2026-12-23 22:21:43 周三",
            ),
            invocation(
                id = 20L,
                toolName = "web_search",
                displayName = "网页搜索",
                resultSummary = "找到 5 条结果：标题1；标题2",
                sources = (1..5).map { SearchSource("标题$it", "https://www.site$it.com", "摘要$it") },
                truncated = true,
            ),
        )

        val models = buildTaskStepToolUiModels(plan, invocations)

        assertEquals(listOf("t1", "t2"), models.map { it.step.taskKey })
        assertEquals(1, models[0].taskNumber)
        assertEquals("任务1", models[0].taskLabel)
        assertEquals(10L, models[0].step.toolInvocationId)
        assertEquals("当前时间", models[0].toolDisplayName)
        assertEquals("2026-12-23 22:21:43 周三", models[0].resultText)
        assertFalse(models[0].isFailure)
        assertFalse(models[0].truncated)
        assertTrue(models[0].sources.isEmpty())
        assertFalse(models[0].showSourcesAction)
        assertEquals(0, models[0].sourceCount)
        assertTrue(models[0].parallelizable)
        assertTrue(models[0].dependencyLabels.isEmpty())

        assertEquals(2, models[1].taskNumber)
        assertEquals("任务2", models[1].taskLabel)
        assertEquals(listOf("依赖 任务1"), models[1].dependencyLabels)
        assertEquals("网页搜索", models[1].toolDisplayName)
        assertEquals("找到 5 条结果", models[1].resultText)
        assertFalse(models[1].isFailure)
        assertTrue(models[1].truncated)
        assertEquals(5, models[1].sources.size)
        assertEquals(5, models[1].sourceCount)
        assertTrue(models[1].showSourcesAction)
    }

    @Test
    fun `successful step without invocation falls back to step fields and safe display name`() {
        val plan = plan(
            steps = listOf(
                step(
                    key = "t1",
                    order = 0,
                    status = TaskStatus.SUCCESS,
                    tool = "calculator",
                    toolDisplayName = "计算器",
                    toolInvocationId = null,
                    resultSummary = "2+3 = 5",
                ),
                step(
                    key = "t2",
                    order = 1,
                    status = TaskStatus.SUCCESS,
                    tool = "custom_tool",
                    toolDisplayName = " ",
                    toolInvocationId = 999L,
                    resultSummary = null,
                ),
            ),
        )
        val models = buildTaskStepToolUiModels(plan, invocations = emptyList())
        assertEquals("计算器", models[0].toolDisplayName)
        assertEquals("2+3 = 5", models[0].resultText)
        assertFalse(models[0].showSourcesAction)
        assertEquals("custom_tool", models[1].toolDisplayName)
        assertEquals("已完成", models[1].resultText)
        assertFalse(models[1].showSourcesAction)
    }

    @Test
    fun `failed step prefers step error hides sources and truncation`() {
        val plan = plan(
            steps = listOf(
                step(
                    key = "t1",
                    order = 0,
                    status = TaskStatus.FAILED,
                    errorMessage = "步骤失败",
                    toolInvocationId = 10L,
                ),
            ),
        )
        val linked = invocation(
            id = 10L,
            status = ToolInvocationStatus.FAILED,
            errorMessage = "工具失败",
            sources = listOf(SearchSource("标题", "https://e.com", "摘要")),
            truncated = true,
        )
        val model = buildTaskStepToolUiModels(plan, listOf(linked)).single()
        assertTrue(model.isFailure)
        assertEquals("步骤失败", model.resultText)
        assertTrue(model.sources.isEmpty())
        assertFalse(model.showSourcesAction)
        assertFalse(model.truncated)

        val invocationErrorOnly = buildTaskStepToolUiModels(
            plan(TaskPlanStatus.FAILED, listOf(step("t2", 0, TaskStatus.SUCCESS, toolInvocationId = 10L))),
            listOf(linked),
        ).single()
        assertTrue(invocationErrorOnly.isFailure)
        assertEquals("工具失败", invocationErrorOnly.resultText)
        assertEquals(0, invocationErrorOnly.sourceCount)

        val failedNoMessage = buildTaskStepToolUiModels(
            plan(TaskPlanStatus.FAILED, listOf(step("t3", 0, TaskStatus.FAILED))),
            emptyList(),
        ).single()
        assertTrue(failedNoMessage.isFailure)
        assertEquals("任务失败", failedNoMessage.resultText)
    }

    @Test
    fun `cancelled skipped and running steps show appropriate result without sources`() {
        val plan = plan(
            steps = listOf(
                step("t1", 0, TaskStatus.CANCELLED, toolInvocationId = 10L),
                step("t2", 1, TaskStatus.SKIPPED),
                step("t3", 2, TaskStatus.RUNNING, toolInvocationId = 30L),
                step("t4", 3, TaskStatus.PENDING),
            ),
        )
        val invocations = listOf(
            invocation(
                id = 10L,
                status = ToolInvocationStatus.CANCELLED,
                sources = listOf(SearchSource("标题", "https://e.com", "摘要")),
            ),
            invocation(id = 30L, status = ToolInvocationStatus.RUNNING, resultSummary = null),
        )
        val models = buildTaskStepToolUiModels(plan, invocations)
        assertEquals("已取消", models[0].resultText)
        assertFalse(models[0].isFailure)
        assertTrue(models[0].sources.isEmpty())
        assertFalse(models[0].showSourcesAction)
        assertEquals("已跳过", models[1].resultText)
        assertFalse(models[1].showSourcesAction)
        assertEquals("", models[2].resultText)
        assertFalse(models[2].showSourcesAction)
        assertEquals("", models[3].resultText)
    }

    @Test
    fun `success with linked invocation error is treated as failure`() {
        val plan = plan(
            steps = listOf(
                step("t1", 0, TaskStatus.SUCCESS, toolInvocationId = 10L),
            ),
        )
        val linked = invocation(
            id = 10L,
            status = ToolInvocationStatus.FAILED,
            errorMessage = "工具执行失败",
            sources = listOf(SearchSource("标题", "https://e.com", "摘要")),
        )
        val model = buildTaskStepToolUiModels(plan, listOf(linked)).single()
        assertTrue(model.isFailure)
        assertEquals("工具执行失败", model.resultText)
        assertFalse(model.showSourcesAction)
        assertTrue(model.sources.isEmpty())
    }

    @Test
    fun `successful invocation display name and sources drive result presentation`() {
        val plan = plan(
            steps = listOf(
                step(
                    key = "t1",
                    order = 0,
                    status = TaskStatus.SUCCESS,
                    toolDisplayName = "旧名称",
                    toolInvocationId = 10L,
                ),
            ),
        )
        val linked = invocation(
            id = 10L,
            toolName = "web_search",
            displayName = "网页搜索",
            resultSummary = "摘要",
            sources = listOf(SearchSource("标题", "https://e.com", "摘要")),
        )
        val model = buildTaskStepToolUiModels(plan, listOf(linked)).single()
        assertEquals("网页搜索", model.toolDisplayName)
        assertEquals("找到 1 条结果", model.resultText)
        assertEquals(1, model.sourceCount)
        assertTrue(model.showSourcesAction)
    }

    private fun plan(
        status: TaskPlanStatus = TaskPlanStatus.COMPLETED,
        steps: List<TaskStepUiModel>,
    ) = TaskPlanUiModel(
        planId = 1L,
        goal = "目标",
        status = status,
        steps = steps,
    )

    private fun step(
        key: String,
        order: Int,
        status: TaskStatus,
        tool: String = "web_search",
        toolDisplayName: String = "网页搜索",
        dependsOn: List<String> = emptyList(),
        toolInvocationId: Long? = null,
        resultSummary: String? = null,
        errorMessage: String? = null,
        parallelizable: Boolean = false,
    ) = TaskStepUiModel(
        taskKey = key,
        title = "步骤$key",
        toolName = tool,
        displayToolName = toolDisplayName,
        status = status,
        dependsOn = dependsOn,
        resultSummary = resultSummary,
        errorMessage = errorMessage,
        parallelizable = parallelizable,
        stepOrder = order,
        toolInvocationId = toolInvocationId,
    )

    private fun invocation(
        id: Long,
        toolName: String = "web_search",
        displayName: String = "网页搜索",
        status: ToolInvocationStatus = ToolInvocationStatus.SUCCESS,
        resultSummary: String? = null,
        sources: List<SearchSource> = emptyList(),
        errorMessage: String? = null,
        truncated: Boolean = false,
    ) = ToolInvocationUiModel(
        id = id,
        callId = "call_$id",
        toolName = toolName,
        displayName = displayName,
        status = status,
        argumentsSummary = "",
        resultSummary = resultSummary,
        sources = sources,
        errorMessage = errorMessage,
        truncated = truncated,
    )
}
