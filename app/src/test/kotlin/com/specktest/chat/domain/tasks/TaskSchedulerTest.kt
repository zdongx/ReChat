package com.specktest.chat.domain.tasks

import com.specktest.chat.domain.tools.Tool
import com.specktest.chat.domain.tools.ToolDefinition
import com.specktest.chat.domain.tools.ToolExecutionResult
import com.specktest.chat.domain.tools.ToolRegistry
import com.specktest.chat.domain.tools.ToolRiskLevel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

class TaskSchedulerTest {
    private fun tool(
        name: String,
        risk: ToolRiskLevel = ToolRiskLevel.READ_ONLY,
        execute: suspend (JsonObject) -> ToolExecutionResult,
    ): Tool = object : Tool {
        override val definition = ToolDefinition(
            name = name,
            description = name,
            parameters = buildJsonObject { put("type", "object") },
            risk = risk,
        )

        override suspend fun execute(args: JsonObject): ToolExecutionResult = execute(args)
    }

    private fun step(
        key: String,
        tool: String = "echo",
        dependsOn: List<String> = emptyList(),
        args: JsonObject = JsonObject(emptyMap()),
        parallelizable: Boolean = false,
        order: Int = 0,
    ) = TaskStep(
        id = 0L,
        planId = 1L,
        conversationId = 1L,
        messageId = 1L,
        taskKey = key,
        title = "任务$key",
        toolName = tool,
        argumentsTemplateJson = args.toString(),
        dependsOn = dependsOn,
        status = TaskStatus.PENDING,
        stepOrder = order,
        parallelizable = parallelizable,
    )

    private fun plan(steps: List<TaskStep>) = TaskPlan(
        id = 1L,
        conversationId = 1L,
        messageId = 1L,
        goal = "g",
        status = TaskPlanStatus.EXECUTING,
        createdAt = 1L,
        updatedAt = 1L,
        steps = steps,
    )

    @Test
    fun `executes dependencies in topological order and binds outputs`() = runTest {
        val order = mutableListOf<String>()
        val registry = ToolRegistry(
            listOf(
                tool("first") {
                    order += "first"
                    ToolExecutionResult.Success("3", "3")
                },
                tool("second") { args ->
                    order += "second"
                    ToolExecutionResult.Success("got:${args["expression"]?.toString()?.trim('"')}", "ok")
                },
            ),
        )
        val steps = listOf(
            step("t1", "first", order = 0),
            step(
                "t2",
                "second",
                dependsOn = listOf("t1"),
                args = buildJsonObject { put("expression", "{{t1.output}}") },
                order = 1,
            ),
        )
        val result = TaskScheduler(toolRegistry = registry).execute(plan(steps))
        assertEquals(listOf("first", "second"), order)
        assertEquals(TaskPlanStatus.COMPLETED, result.plan.status)
        assertEquals(TaskStatus.SUCCESS, result.steps.first { it.taskKey == "t2" }.status)
        assertEquals("got:3", result.steps.first { it.taskKey == "t2" }.resultContent)
        assertEquals("{\"expression\":\"3\"}", result.steps.first { it.taskKey == "t2" }.resolvedArgumentsJson)
    }

    @Test
    fun `parallel independent read-only tasks run concurrently while sequential ones wait`() = runTest {
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)
        val started = CompletableDeferred<Unit>()
        val registry = ToolRegistry(
            listOf(
                tool("parallel_tool") {
                    val now = active.incrementAndGet()
                    maxActive.updateAndGet { maxOf(it, now) }
                    started.complete(Unit)
                    delay(50)
                    active.decrementAndGet()
                    ToolExecutionResult.Success("ok", "ok")
                },
            ),
        )
        val steps = listOf(
            step("a", "parallel_tool", parallelizable = true, order = 0),
            step("b", "parallel_tool", parallelizable = true, order = 1),
            step("c", "parallel_tool", parallelizable = true, order = 2),
            step("d", "parallel_tool", parallelizable = true, order = 3),
            step("e", "parallel_tool", parallelizable = true, order = 4),
            step("f", "parallel_tool", parallelizable = false, order = 5),
        )
        val result = TaskScheduler(
            toolRegistry = registry,
            budget = TaskExecutionBudget(maxParallelTasks = 2),
        ).execute(plan(steps))
        assertTrue(started.isCompleted)
        assertEquals(2, maxActive.get())
        assertEquals(6, result.steps.count { it.status == TaskStatus.SUCCESS })
    }

    @Test
    fun `dependency failure skips downstream while independent branch continues`() = runTest {
        val registry = ToolRegistry(
            listOf(
                tool("fail") { ToolExecutionResult.Failure("坏了") },
                tool("ok") { ToolExecutionResult.Success("fine", "fine") },
            ),
        )
        val steps = listOf(
            step("t1", "fail", order = 0),
            step("t2", "ok", dependsOn = listOf("t1"), order = 1),
            step("t3", "ok", order = 2),
        )
        val result = TaskScheduler(toolRegistry = registry).execute(plan(steps))
        assertEquals(TaskStatus.FAILED, result.steps.first { it.taskKey == "t1" }.status)
        assertEquals(TaskStatus.SKIPPED, result.steps.first { it.taskKey == "t2" }.status)
        assertEquals(TaskStatus.SUCCESS, result.steps.first { it.taskKey == "t3" }.status)
        assertEquals(TaskPlanStatus.FAILED, result.plan.status)
        assertTrue(result.steps.none { it.status == TaskStatus.RUNNING })
    }

    @Test
    fun `step timeout marks task failed without leaving running state`() = runTest {
        val registry = ToolRegistry(
            listOf(tool("slow") {
                delay(10_000)
                ToolExecutionResult.Success("late", "late")
            }),
        )
        val result = TaskScheduler(
            toolRegistry = registry,
            budget = TaskExecutionBudget(stepTimeoutMs = 50),
        ).execute(plan(listOf(step("t1", "slow"))))
        val failed = result.steps.single()
        assertEquals(TaskStatus.FAILED, failed.status)
        assertTrue(failed.errorMessage?.contains("超时") == true)
        assertEquals(TaskPlanStatus.FAILED, result.plan.status)
    }

    @Test
    fun `cancellation marks running cancelled and pending skipped`() = runTest {
        val started = CompletableDeferred<Unit>()
        val registry = ToolRegistry(
            listOf(tool("block") {
                started.complete(Unit)
                awaitCancellation()
            }),
        )
        val steps = listOf(
            step("t1", "block", order = 0),
            step("t2", "block", dependsOn = listOf("t1"), order = 1),
        )
        val updates = Collections.synchronizedList(mutableListOf<TaskStep>())
        var cancelledJob: kotlinx.coroutines.Job? = null
        val scheduler = TaskScheduler(toolRegistry = registry)
        coroutineScope {
            cancelledJob = launch {
                scheduler.execute(
                    plan = plan(steps),
                    onStepChanged = { updates += it },
                )
            }
            started.await()
            cancelledJob?.cancel()
            cancelledJob?.join()
        }
        assertTrue(updates.any { it.taskKey == "t1" && it.status == TaskStatus.CANCELLED })
        assertTrue(updates.any { it.taskKey == "t2" && it.status == TaskStatus.SKIPPED })
    }

    @Test
    fun `max total executions stops extra tasks as skipped`() = runTest {
        val registry = ToolRegistry(listOf(tool("ok") { ToolExecutionResult.Success("x", "x") }))
        val steps = listOf(
            step("t1", "ok", order = 0),
            step("t2", "ok", order = 1),
            step("t3", "ok", order = 2),
        )
        val result = TaskScheduler(
            toolRegistry = registry,
            budget = TaskExecutionBudget(maxTotalExecutions = 2),
        ).execute(plan(steps))
        assertEquals(2, result.steps.count { it.status == TaskStatus.SUCCESS })
        assertEquals(1, result.steps.count { it.status == TaskStatus.SKIPPED })
        assertTrue(result.stoppedByLimit)
        assertEquals(TaskPlanStatus.FAILED, result.plan.status)
    }

    @Test
    fun `replanning preserves completed steps and merges new tasks up to limit`() = runTest {
        var calls = 0
        val registry = ToolRegistry(
            listOf(tool("maybe") {
                calls++
                if (calls == 1) ToolExecutionResult.Failure("临时失败")
                else ToolExecutionResult.Success("recovered", "recovered")
            }),
        )
        val steps = listOf(
            step("t1", "maybe", order = 0),
            step("t2", "maybe", dependsOn = listOf("t1"), order = 1),
        )
        var replans = 0
        val result = TaskScheduler(
            toolRegistry = registry,
            budget = TaskExecutionBudget(maxReplans = 2),
        ).execute(
            plan = plan(steps),
            replan = {
                replans++
                TaskPlanDraft(tasks = listOf(TaskDraft("t1", "重试", "maybe")))
            },
        )
        assertEquals(1, replans)
        assertEquals(1, result.plan.replanCount)
        assertEquals(TaskStatus.SUCCESS, result.steps.single { it.taskKey == "t1" }.status)
        // t2 was non-success so it is dropped; only t1 remains after replan
        assertEquals(listOf("t1"), result.steps.map { it.taskKey })
        assertEquals(TaskPlanStatus.COMPLETED, result.plan.status)
    }

    @Test
    fun `replanning stops when limit is reached`() = runTest {
        val registry = ToolRegistry(listOf(tool("fail") { ToolExecutionResult.Failure("bad") }))
        var replans = 0
        val result = TaskScheduler(
            toolRegistry = registry,
            budget = TaskExecutionBudget(maxReplans = 2),
        ).execute(
            plan = plan(listOf(step("t1", "fail"))),
            replan = {
                replans++
                TaskPlanDraft(tasks = listOf(TaskDraft("t${replans + 1}", "重试", "fail")))
            },
        )
        assertEquals(3, result.plan.replanCount + 1)
        assertEquals(TaskPlanStatus.FAILED, result.plan.status)
    }


    @Test
    fun `replan new steps start after highest preserved step order`() = runTest {
        val calls = AtomicInteger(0)
        val registry = ToolRegistry(
            listOf(tool("flaky") {
                val call = calls.incrementAndGet()
                if (call == 1) ToolExecutionResult.Failure("first fail")
                else ToolExecutionResult.Success("ok", "ok")
            }),
        )
        val steps = listOf(
            step("t1", "flaky", order = 0),
            step("t2", "flaky", order = 1),
        )
        val result = TaskScheduler(toolRegistry = registry).execute(
            plan = plan(steps),
            replan = { TaskPlanDraft(tasks = listOf(TaskDraft("t3", "重试", "flaky"))) },
        )
        assertEquals(setOf("t2", "t3"), result.steps.map { it.taskKey }.toSet())
        assertEquals(listOf(1, 2), result.steps.map { it.stepOrder })
        assertEquals(result.steps.size, result.steps.map { it.stepOrder }.toSet().size)
        assertEquals(TaskPlanStatus.COMPLETED, result.plan.status)
    }

    @Test
    fun `replan exceeding maxTasks stops and marks plan failed`() = runTest {
        val registry = ToolRegistry(
            listOf(
                tool("ok") { ToolExecutionResult.Success("x", "x") },
                tool("bad") { ToolExecutionResult.Failure("bad") },
            ),
        )
        val steps = listOf(
            step("t1", "ok", order = 0),
            step("t2", "bad", order = 1),
        )
        var replans = 0
        val result = TaskScheduler(
            toolRegistry = registry,
            budget = TaskExecutionBudget(maxTasks = 2),
        ).execute(
            plan = plan(steps),
            replan = {
                replans++
                TaskPlanDraft(
                    tasks = listOf(
                        TaskDraft("t3", "新增一", "ok"),
                        TaskDraft("t4", "新增二", "ok"),
                    ),
                )
            },
        )
        assertEquals(1, replans)
        assertTrue(result.stoppedByLimit)
        assertEquals(TaskPlanStatus.FAILED, result.plan.status)
        assertEquals(0, result.plan.replanCount)
        assertEquals(listOf("t1", "t2"), result.steps.map { it.taskKey })
        assertEquals(TaskStatus.SUCCESS, result.steps[0].status)
        assertEquals(TaskStatus.FAILED, result.steps[1].status)
    }

    @Test
    fun `initial tasks beyond maxTasks are skipped`() = runTest {
        val registry = ToolRegistry(listOf(tool("ok") { ToolExecutionResult.Success("x", "x") }))
        val steps = listOf(
            step("t1", "ok", order = 0),
            step("t2", "ok", order = 1),
        )
        val result = TaskScheduler(
            toolRegistry = registry,
            budget = TaskExecutionBudget(maxTasks = 1),
        ).execute(plan(steps))
        assertTrue(result.stoppedByLimit)
        assertEquals(TaskPlanStatus.FAILED, result.plan.status)
        assertEquals(TaskStatus.SUCCESS, result.steps.first { it.taskKey == "t1" }.status)
        assertEquals(TaskStatus.SKIPPED, result.steps.first { it.taskKey == "t2" }.status)
    }

    @Test
    fun `replan context carries original request and synced plan steps`() = runTest {
        val registry = ToolRegistry(
            listOf(
                tool("ok") { ToolExecutionResult.Success("x", "x") },
                tool("bad") { ToolExecutionResult.Failure("bad") },
            ),
        )
        val steps = listOf(
            step("t1", "ok", order = 0),
            step("t2", "bad", order = 1),
        )
        var captured: TaskReplanContext? = null
        TaskScheduler(toolRegistry = registry).execute(
            plan = plan(steps),
            originalRequest = "original-request",
            replan = {
                captured = it
                null
            },
        )
        assertEquals("original-request", captured!!.originalRequest)
        val capturedSteps = captured!!.plan.steps.associateBy { it.taskKey }
        assertEquals(TaskStatus.SUCCESS, capturedSteps["t1"]?.status)
        assertEquals(TaskStatus.FAILED, capturedSteps["t2"]?.status)
    }

    @Test
    fun `remaining execution budget honors earlier step order before parallel tasks`() = runTest {
        val seqCalls = AtomicInteger(0)
        val parCalls = AtomicInteger(0)
        val registry = ToolRegistry(
            listOf(
                tool("seq") {
                    seqCalls.incrementAndGet()
                    ToolExecutionResult.Success("x", "x")
                },
                tool("par") {
                    parCalls.incrementAndGet()
                    ToolExecutionResult.Success("y", "y")
                },
            ),
        )
        val steps = listOf(
            step("t1", "seq", parallelizable = false, order = 0),
            step("t2", "par", parallelizable = true, order = 1),
        )
        val result = TaskScheduler(
            toolRegistry = registry,
            budget = TaskExecutionBudget(maxTotalExecutions = 1),
        ).execute(plan(steps))
        assertTrue(result.stoppedByLimit)
        assertEquals(1, seqCalls.get())
        assertEquals(0, parCalls.get())
        assertEquals(TaskStatus.SUCCESS, result.steps.first { it.taskKey == "t1" }.status)
        assertEquals(TaskStatus.SKIPPED, result.steps.first { it.taskKey == "t2" }.status)
    }

    @Test
    fun `unexpected callback exception cleans running and pending steps`() = runTest {
        val registry = ToolRegistry(listOf(tool("ok") { ToolExecutionResult.Success("x", "x") }))
        val steps = listOf(
            step("t1", "ok", order = 0),
            step("t2", "ok", dependsOn = listOf("t1"), order = 1),
        )
        val updates = mutableListOf<TaskStep>()
        val planUpdates = mutableListOf<TaskPlan>()
        var thrown = false
        val outcome = runCatching {
            TaskScheduler(toolRegistry = registry).execute(
                plan = plan(steps),
                onStepChanged = { step ->
                    updates += step
                    if (step.status == TaskStatus.RUNNING && !thrown) {
                        thrown = true
                        error("callback boom")
                    }
                },
                onPlanChanged = { planUpdates += it },
            )
        }
        assertTrue(outcome.isFailure)
        val finalSteps = updates.associateBy { it.taskKey }
        assertEquals(TaskStatus.FAILED, finalSteps["t1"]?.status)
        assertEquals(TaskStatus.SKIPPED, finalSteps["t2"]?.status)
        assertEquals(TaskPlanStatus.FAILED, planUpdates.last().status)
        assertTrue(
            planUpdates.last().steps.all {
                it.status != TaskStatus.RUNNING && it.status != TaskStatus.PENDING
            },
        )
    }
}
