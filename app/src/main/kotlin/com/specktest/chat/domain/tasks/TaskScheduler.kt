package com.specktest.chat.domain.tasks

import com.specktest.chat.domain.tools.ToolCall
import com.specktest.chat.domain.tools.ToolExecutionResult
import com.specktest.chat.domain.tools.ToolRegistry
import com.specktest.chat.domain.tools.ToolResultFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

data class TaskToolExecution(
    val result: ToolExecutionResult,
    val invocationId: Long? = null,
)

fun interface TaskToolExecutor {
    suspend fun execute(step: TaskStep, call: ToolCall): TaskToolExecution
}

data class TaskReplanContext(
    val plan: TaskPlan,
    val originalRequest: String,
    val completedSteps: List<TaskStep>,
    val failedSteps: List<TaskStep>,
    val pendingSteps: List<TaskStep>,
    val replanCount: Int,
)

data class TaskScheduleResult(
    val plan: TaskPlan,
    val steps: List<TaskStep>,
    val stoppedByLimit: Boolean = false,
)

class TaskScheduler(
    private val toolRegistry: ToolRegistry? = null,
    private val toolExecutor: TaskToolExecutor? = null,
    private val budget: TaskExecutionBudget = TaskExecutionBudget(),
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val executor: TaskToolExecutor = toolExecutor ?: TaskToolExecutor { _, call ->
        val registry = toolRegistry ?: error("ToolRegistry or TaskToolExecutor required")
        TaskToolExecution(registry.execute(call))
    }

    suspend fun execute(
        plan: TaskPlan,
        steps: List<TaskStep> = plan.steps,
        originalRequest: String = "",
        replan: (suspend (TaskReplanContext) -> TaskPlanDraft?)? = null,
        onStepChanged: suspend (TaskStep) -> Unit = {},
        onPlanChanged: suspend (TaskPlan) -> Unit = {},
        onStepsReplaced: suspend (List<TaskStep>) -> List<TaskStep> = { it },
    ): TaskScheduleResult {
        val stateLock = Mutex()
        val callbackLock = Mutex()
        val initialSteps = steps.sortedBy { it.stepOrder }
        val stepMap = LinkedHashMap<String, TaskStep>()
        initialSteps.forEach { stepMap[it.taskKey] = it }
        val outputs = mutableMapOf<String, String>()
        var totalExecutions = 0
        var replanCount = plan.replanCount
        var stoppedByLimit = false
        var currentPlan = plan.copy(steps = initialSteps)
        val parallelSemaphore = Semaphore(budget.maxParallelTasks.coerceAtLeast(1))

        suspend fun notifyStep(step: TaskStep) {
            callbackLock.withLock { onStepChanged(step) }
        }

        suspend fun notifyPlan(updated: TaskPlan) {
            callbackLock.withLock { onPlanChanged(updated) }
        }

        suspend fun updateStep(
            key: String,
            transform: (TaskStep) -> TaskStep,
        ): TaskStep? = stateLock.withLock {
            val existing = stepMap[key] ?: return@withLock null
            val updated = transform(existing)
            stepMap[key] = updated
            updated
        }

        suspend fun markSkipped(key: String, reason: String? = null) {
            val changed = updateStep(key) { step ->
                if (step.status == TaskStatus.PENDING) {
                    step.copy(
                        status = TaskStatus.SKIPPED,
                        errorMessage = reason ?: step.errorMessage,
                        updatedAt = clock(),
                    )
                } else {
                    step
                }
            }
            if (changed != null && changed.status == TaskStatus.SKIPPED) notifyStep(changed)
        }

        suspend fun failStep(key: String, message: String, invocationId: Long? = null) {
            val safe = ToolResultFormatter.sanitizeErrorMessage(message)
            val changed = updateStep(key) { step ->
                step.copy(
                    status = TaskStatus.FAILED,
                    resultContent = safe,
                    resultSummary = ToolResultFormatter.summarize("失败：$safe"),
                    errorMessage = safe,
                    toolInvocationId = invocationId ?: step.toolInvocationId,
                    updatedAt = clock(),
                )
            }
            if (changed != null) notifyStep(changed)
        }

        suspend fun executeStep(step: TaskStep) {
            val template = try {
                TaskJson.json.parseToJsonElement(step.argumentsTemplateJson).jsonObject
            } catch (_: Exception) {
                failStep(step.taskKey, "任务参数不合法")
                return
            }
            val currentOutputs = stateLock.withLock { outputs.toMap() }
            val bound = when (val result = TaskOutputBinder.bind(template, currentOutputs)) {
                is TaskOutputBindResult.Success -> result.arguments
                is TaskOutputBindResult.Failure -> {
                    failStep(step.taskKey, result.message)
                    return
                }
            }
            val resolvedJson = bound.toString()
            val running = updateStep(step.taskKey) { existing ->
                existing.copy(
                    status = TaskStatus.RUNNING,
                    resolvedArgumentsJson = resolvedJson,
                    errorMessage = null,
                    updatedAt = clock(),
                )
            } ?: return
            notifyStep(running)

            val call = ToolCall(
                id = "task_${plan.id}_${running.taskKey}",
                name = running.toolName,
                argumentsJson = resolvedJson,
            )
            val execution = try {
                val stepTimeout = budget.stepTimeoutMs
                if (stepTimeout != null) {
                    withTimeout(stepTimeout) { executor.execute(running, call) }
                } else {
                    executor.execute(running, call)
                }
            } catch (_: TimeoutCancellationException) {
                TaskToolExecution(ToolExecutionResult.Failure("工具执行超时"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TaskToolExecution(
                    ToolExecutionResult.Failure(
                        ToolResultFormatter.sanitizeErrorMessage(e.message ?: "工具执行失败"),
                    ),
                )
            }
            when (val result = execution.result) {
                is ToolExecutionResult.Success -> {
                    stateLock.withLock { outputs[running.taskKey] = result.content }
                    val finished = updateStep(running.taskKey) { existing ->
                        existing.copy(
                            status = TaskStatus.SUCCESS,
                            resultContent = result.content,
                            resultSummary = result.summary,
                            errorMessage = null,
                            toolInvocationId = execution.invocationId ?: existing.toolInvocationId,
                            updatedAt = clock(),
                        )
                    }
                    if (finished != null) notifyStep(finished)
                }

                is ToolExecutionResult.Failure -> {
                    failStep(running.taskKey, result.message, execution.invocationId)
                }
            }
        }

        fun isParallelSafe(step: TaskStep): Boolean {
            if (!step.parallelizable) return false
            val risk = toolRegistry?.definition(step.toolName)?.risk ?: return false
            return TaskPlanValidator.isParallelSafe(risk)
        }

        suspend fun executeDag(): Boolean {
            while (true) {
                val allSteps = stateLock.withLock { stepMap.values.toList() }
                val pending = allSteps.filter { it.status == TaskStatus.PENDING }
                if (pending.isEmpty()) return true
                val pendingKeys = pending.map { it.taskKey }.toSet()
                val skippable = pending.filter { step ->
                    step.dependsOn.any { dep ->
                        val depStep = stateLock.withLock { stepMap[dep] }
                        depStep != null && depStep.status in setOf(
                            TaskStatus.FAILED,
                            TaskStatus.CANCELLED,
                            TaskStatus.SKIPPED,
                        )
                    }
                }
                if (skippable.isNotEmpty()) {
                    skippable.forEach { markSkipped(it.taskKey, "依赖任务未成功") }
                    continue
                }
                val ready = pending.filter { step ->
                    step.dependsOn.all { dep ->
                        stateLock.withLock { stepMap[dep]?.status == TaskStatus.SUCCESS }
                    }
                }.filter { it.taskKey in pendingKeys }.sortedBy { it.stepOrder }
                if (ready.isEmpty()) {
                    pending.forEach { markSkipped(it.taskKey, "任务依赖无法满足") }
                    return false
                }
                val remainingBudget = stateLock.withLock { budget.maxTotalExecutions - totalExecutions }
                if (remainingBudget <= 0) {
                    stoppedByLimit = true
                    pending.forEach { markSkipped(it.taskKey, "超过最大执行次数限制") }
                    return false
                }
                // When the remaining execution budget cannot cover every ready step, honor
                // stepOrder first so later parallel tasks cannot starve an earlier task.
                val budgetedReady = if (remainingBudget < ready.size) {
                    stoppedByLimit = true
                    ready.take(remainingBudget)
                } else {
                    ready
                }
                val parallelReady = budgetedReady.filter { isParallelSafe(it) }
                if (parallelReady.isNotEmpty()) {
                    stateLock.withLock { totalExecutions += parallelReady.size }
                    coroutineScope {
                        parallelReady.map { step ->
                            async {
                                parallelSemaphore.withPermit { executeStep(step) }
                            }
                        }.awaitAll()
                    }
                    continue
                }
                val next = budgetedReady.first()
                stateLock.withLock { totalExecutions += 1 }
                executeStep(next)
            }
        }

        suspend fun cleanup(cancelled: Boolean, errorMessage: String?) {
            val now = clock()
            val updates = mutableListOf<TaskStep>()
            stateLock.withLock {
                stepMap.keys.toList().forEach { key ->
                    val step = stepMap[key] ?: return@forEach
                    val updated = when (step.status) {
                        TaskStatus.RUNNING -> if (cancelled) {
                            step.copy(
                                status = TaskStatus.CANCELLED,
                                errorMessage = "已取消",
                                updatedAt = now,
                            )
                        } else {
                            val safe = ToolResultFormatter.sanitizeErrorMessage(errorMessage ?: "任务执行失败")
                            step.copy(
                                status = TaskStatus.FAILED,
                                resultContent = safe,
                                resultSummary = ToolResultFormatter.summarize("失败：$safe"),
                                errorMessage = safe,
                                updatedAt = now,
                            )
                        }

                        TaskStatus.PENDING -> step.copy(
                            status = TaskStatus.SKIPPED,
                            updatedAt = now,
                        )

                        else -> null
                    }
                    if (updated != null) {
                        stepMap[key] = updated
                        updates += updated
                    }
                }
            }
            updates.forEach { step ->
                runCatching { notifyStep(step) }
            }
            val cleanupSteps = stateLock.withLock { stepMap.values.sortedBy { it.stepOrder } }
            currentPlan = currentPlan.copy(
                status = if (cancelled) TaskPlanStatus.CANCELLED else TaskPlanStatus.FAILED,
                updatedAt = now,
                steps = cleanupSteps,
            )
            runCatching { notifyPlan(currentPlan) }
        }

        try {
            val initialMaxTasks = budget.maxTasks.coerceAtLeast(0)
            if (stepMap.size > initialMaxTasks) {
                stoppedByLimit = true
                val now = clock()
                val skipped = mutableListOf<TaskStep>()
                stateLock.withLock {
                    stepMap.values.sortedBy { it.stepOrder }.forEachIndexed { index, step ->
                        if (index >= initialMaxTasks) {
                            val updated = step.copy(
                                status = TaskStatus.SKIPPED,
                                errorMessage = "超过最大任务数限制",
                                updatedAt = now,
                            )
                            stepMap[step.taskKey] = updated
                            skipped += updated
                        }
                    }
                }
                skipped.forEach { notifyStep(it) }
            }
            while (true) {
                val dagOk = executeDag()
                val allSteps = stateLock.withLock { stepMap.values.toList() }
                val failedSteps = allSteps.filter {
                    it.status == TaskStatus.FAILED || it.status == TaskStatus.SKIPPED
                }
                val pendingSteps = allSteps.filter { it.status == TaskStatus.PENDING }
                val hasFailed = failedSteps.isNotEmpty() || !dagOk
                if (!hasFailed || replan == null || stoppedByLimit ||
                    replanCount >= budget.maxReplans ||
                    totalExecutions >= budget.maxTotalExecutions
                ) {
                    if (totalExecutions >= budget.maxTotalExecutions && pendingSteps.isNotEmpty()) {
                        stoppedByLimit = true
                    }
                    break
                }
                val completed = allSteps.filter { it.status == TaskStatus.SUCCESS }
                val draft = replan(
                    TaskReplanContext(
                        plan = currentPlan.copy(steps = allSteps),
                        originalRequest = originalRequest,
                        completedSteps = completed,
                        failedSteps = failedSteps,
                        pendingSteps = pendingSteps,
                        replanCount = replanCount,
                    ),
                )
                if (draft == null) break
                val preserved = completed.sortedBy { it.stepOrder }
                val preservedKeys = preserved.map { it.taskKey }.toSet()
                val newTasks = draft.tasks.filterNot { it.id in preservedKeys }
                if (newTasks.isEmpty()) break
                if (preserved.size + newTasks.size > budget.maxTasks) {
                    stoppedByLimit = true
                    break
                }
                val now = clock()
                val nextOrder = (preserved.maxOfOrNull { it.stepOrder } ?: -1) + 1
                val newSteps = newTasks.mapIndexed { index, task ->
                    TaskStep(
                        id = 0L,
                        planId = plan.id,
                        conversationId = plan.conversationId,
                        messageId = plan.messageId,
                        taskKey = task.id,
                        title = task.title,
                        toolName = task.tool,
                        argumentsTemplateJson = TaskJson.encodeArguments(task.arguments),
                        dependsOn = task.dependsOn,
                        status = TaskStatus.PENDING,
                        stepOrder = nextOrder + index,
                        parallelizable = task.parallelizable,
                        createdAt = now,
                        updatedAt = now,
                    )
                }
                val replaced = onStepsReplaced(preserved + newSteps)
                stateLock.withLock {
                    stepMap.clear()
                    replaced.forEach { stepMap[it.taskKey] = it }
                }
                replanCount += 1
                currentPlan = currentPlan.copy(
                    status = TaskPlanStatus.EXECUTING,
                    replanCount = replanCount,
                    updatedAt = now,
                    steps = replaced.sortedBy { it.stepOrder },
                )
                notifyPlan(currentPlan)
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                cleanup(cancelled = true, errorMessage = null)
            }
            throw e
        } catch (e: Exception) {
            withContext(NonCancellable) {
                cleanup(
                    cancelled = false,
                    errorMessage = ToolResultFormatter.sanitizeErrorMessage(e.message ?: "任务调度失败"),
                )
            }
            throw e
        }

        val finalSteps = stateLock.withLock { stepMap.values.sortedBy { it.stepOrder } }
        val hasFailure = stoppedByLimit || finalSteps.any {
            it.status == TaskStatus.FAILED || it.status == TaskStatus.SKIPPED || it.status == TaskStatus.CANCELLED
        }
        val finalPlan = currentPlan.copy(
            status = if (hasFailure) TaskPlanStatus.FAILED else TaskPlanStatus.COMPLETED,
            replanCount = replanCount,
            updatedAt = clock(),
            steps = finalSteps,
        )
        notifyPlan(finalPlan)
        return TaskScheduleResult(finalPlan, finalSteps, stoppedByLimit)
    }
}
