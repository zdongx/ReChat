package com.specktest.chat.repository

import com.specktest.chat.FakeAppPreferences
import com.specktest.chat.FakeContextSummaryDao
import com.specktest.chat.FakeConversationDao
import com.specktest.chat.FakeMessageDao
import com.specktest.chat.FakeModelCompletionClient
import com.specktest.chat.FakeModelStreamClient
import com.specktest.chat.FakeTaskPlanDao
import com.specktest.chat.FakeTaskPlanner
import com.specktest.chat.FakeTaskStepDao
import com.specktest.chat.FakeToolInvocationDao
import com.specktest.chat.ImmediateTransactionRunner
import com.specktest.chat.RecordingLogger
import com.specktest.chat.config.ModelConfig
import com.specktest.chat.data.local.entities.MessageEntity
import com.specktest.chat.data.local.entities.TaskPlanEntity
import com.specktest.chat.data.local.entities.TaskStepEntity
import com.specktest.chat.data.local.entities.ToolInvocationEntity
import com.specktest.chat.data.repository.ChatRepositoryImpl
import com.specktest.chat.data.repository.ContextSummaryGenerator
import com.specktest.chat.domain.StreamEvent
import com.specktest.chat.domain.StreamFailure
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.domain.models.ToolInvocationStatus
import com.specktest.chat.domain.repository.SendMessageOutcome
import com.specktest.chat.domain.tasks.RuntimeEnvironmentInfo
import com.specktest.chat.domain.tasks.TaskDraft
import com.specktest.chat.domain.tasks.TaskPlanDraft
import com.specktest.chat.domain.tasks.TaskPlanStatus
import com.specktest.chat.domain.tasks.TaskPlanningResult
import com.specktest.chat.domain.tasks.TaskStatus
import com.specktest.chat.domain.tools.CalculatorTool
import com.specktest.chat.domain.tools.Tool
import com.specktest.chat.domain.tools.ToolCall
import com.specktest.chat.domain.tools.ToolDefinition
import com.specktest.chat.domain.tools.ToolExecutionResult
import com.specktest.chat.domain.tools.ToolRegistry
import com.specktest.chat.domain.tools.ToolRiskLevel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TaskRepositoryTest {
    private class BlockingTool(private val started: CompletableDeferred<Unit>) : Tool {
        override val definition = ToolDefinition(
            name = "blocking",
            description = "block",
            parameters = buildJsonObject { put("type", "object") },
            risk = ToolRiskLevel.READ_ONLY,
        )

        override suspend fun execute(args: JsonObject): ToolExecutionResult {
            started.complete(Unit)
            awaitCancellation()
        }
    }

    private class Env(
        planner: FakeTaskPlanner? = null,
        extraTool: Tool? = null,
        webSearchEnabled: Boolean = false,
        capacity: Int = ModelConfig.DEFAULT_CONTEXT_WINDOW_TOKENS,
    ) {
        val messageDao = FakeMessageDao()
        val conversationDao = FakeConversationDao(messageDao)
        val preferences = FakeAppPreferences(initialWebSearchEnabled = webSearchEnabled)
        val streamClient = FakeModelStreamClient()
        val summaryDao = FakeContextSummaryDao()
        val toolDao = FakeToolInvocationDao()
        val planDao = FakeTaskPlanDao()
        val stepDao = FakeTaskStepDao()
        val logger = RecordingLogger()
        var currentTime = 1_000L
        val registry = ToolRegistry(listOfNotNull(CalculatorTool(), extraTool))
        val fakePlanner = planner

        val repo = ChatRepositoryImpl(
            conversationDao = conversationDao,
            messageDao = messageDao,
            preferences = preferences,
            modelConfig = ModelConfig(
                baseUrl = "https://example.com/api/",
                modelName = "demo-model",
                apiKey = "test-key",
                contextWindowTokens = capacity,
            ),
            streamClient = streamClient,
            transactionRunner = ImmediateTransactionRunner(),
            logger = logger,
            summaryDao = summaryDao,
            summaryGenerator = ContextSummaryGenerator(FakeModelCompletionClient()),
            toolInvocationDao = toolDao,
            toolRegistry = registry,
            taskPlanDao = planDao,
            taskStepDao = stepDao,
            taskPlanner = planner,
            clock = { currentTime.also { currentTime += 10 } },
            runtimeEnvironmentProvider = {
                RuntimeEnvironmentInfo(0L, "UTC", "en-US")
            },
        )

        suspend fun start(text: String = "请执行"): Pair<Long, Long> {
            val conversationId = repo.createConversation()
            val outcome = repo.sendMessage(conversationId, text) as SendMessageOutcome.Sent
            return conversationId to outcome.result.assistantMessage.id
        }
    }

    private fun searchLikeTool(name: String = "web_search", calls: () -> Unit = {}): Tool =
        object : Tool {
            override val definition = ToolDefinition(
                name = name,
                description = "search mock",
                parameters = buildJsonObject { put("type", "object") },
                risk = ToolRiskLevel.NETWORK,
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                calls()
                return ToolExecutionResult.Success("search result", "search result")
            }
        }

    @Test
    fun `default preferences automatically plan local tools and empty plan streams plain answer`() = runTest {
        val planner = FakeTaskPlanner(planHandler = {
            TaskPlanningResult.Success(TaskPlanDraft(tasks = emptyList()))
        })
        val env = Env(planner = planner)
        env.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Delta("普通"), StreamEvent.Completed) }
        val (conversationId, assistantId) = env.start()
        val events = env.repo.streamAssistantReply(conversationId, assistantId).toList()
        assertEquals(listOf(StreamEvent.Delta("普通"), StreamEvent.Completed), events)
        assertEquals(1, planner.planRequests.size)
        assertEquals(setOf("calculator"), planner.planRequests.single().tools.map { it.name }.toSet())
        assertNull(env.streamClient.lastTools)
        assertTrue(env.planDao.snapshot().isEmpty())
    }

    @Test
    fun `web search toggle filters planner tool catalog`() = runTest {
        val searchTool = searchLikeTool()
        val offPlanner = FakeTaskPlanner(planHandler = {
            TaskPlanningResult.Success(TaskPlanDraft(tasks = emptyList()))
        })
        val offEnv = Env(planner = offPlanner, extraTool = searchTool, webSearchEnabled = false)
        offEnv.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Delta("普通"), StreamEvent.Completed) }
        val (offConv, offAssistant) = offEnv.start()
        offEnv.repo.streamAssistantReply(offConv, offAssistant).toList()
        val offTools = offPlanner.planRequests.single().tools.map { it.name }
        assertTrue("calculator" in offTools)
        assertFalse("web_search" in offTools)

        val onPlanner = FakeTaskPlanner(planHandler = {
            TaskPlanningResult.Success(TaskPlanDraft(tasks = emptyList()))
        })
        val onEnv = Env(planner = onPlanner, extraTool = searchTool, webSearchEnabled = true)
        onEnv.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Delta("普通"), StreamEvent.Completed) }
        val (onConv, onAssistant) = onEnv.start()
        onEnv.repo.streamAssistantReply(onConv, onAssistant).toList()
        val onTools = onPlanner.planRequests.single().tools.map { it.name }
        assertTrue("calculator" in onTools)
        assertTrue("web_search" in onTools)
    }

    @Test
    fun `local tool and planner overhead are included in context usage and search toggle changes it`() = runTest {
        val env = Env(
            planner = FakeTaskPlanner(planHandler = { TaskPlanningResult.Success(TaskPlanDraft(tasks = emptyList())) }),
            extraTool = searchLikeTool(),
            webSearchEnabled = false,
            capacity = 2_000,
        )
        val conversationId = env.repo.createConversation()
        val off = env.repo.observeContextUsage(conversationId).first()
        assertTrue(off.usagePercent > 0)
        env.repo.setWebSearchEnabled(true)
        val on = env.repo.observeContextUsage(conversationId).first()
        assertTrue("off=${off.usagePercent} on=${on.usagePercent}", on.usagePercent > off.usagePercent)
    }

    @Test
    fun `legacy default preference with no tools toggle still auto plans and uses local tools`() = runTest {
        val planner = FakeTaskPlanner(planHandler = {
            TaskPlanningResult.Success(
                TaskPlanDraft(tasks = listOf(TaskDraft("t1", "计算", "calculator", buildJsonObject { put("expression", "2+3") }))),
            )
        })
        val env = Env(planner = planner)
        env.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Delta("5"), StreamEvent.Completed) }
        val (conversationId, assistantId) = env.start()
        val events = env.repo.streamAssistantReply(conversationId, assistantId).toList()
        assertEquals(StreamEvent.Completed, events.last())
        assertTrue(planner.planRequests.isNotEmpty())
        assertEquals(TaskPlanStatus.COMPLETED, env.planDao.snapshot().single().status)
    }

    @Test
    fun `valid plan executes dependencies persists plan steps tools and final answer`() = runTest {
        val planner = FakeTaskPlanner(planHandler = {
            TaskPlanningResult.Success(
                TaskPlanDraft(
                    goal = "通用目标",
                    tasks = listOf(
                        TaskDraft("t1", "计算一", "calculator", buildJsonObject { put("expression", "2+3") }),
                        TaskDraft(
                            "t2",
                            "计算二",
                            "calculator",
                            buildJsonObject { put("expression", "{{t1.output}}*2") },
                            dependsOn = listOf("t1"),
                        ),
                    ),
                ),
            )
        })
        val env = Env(planner = planner)
        env.streamClient.streamHandler = { _, _ ->
            flowOf(StreamEvent.Delta("最终答案"), StreamEvent.Completed)
        }
        val (conversationId, assistantId) = env.start()

        val events = env.repo.streamAssistantReply(conversationId, assistantId).toList()

        assertEquals(listOf(StreamEvent.Delta("最终答案"), StreamEvent.Completed), events)
        val plan = env.planDao.snapshot().single()
        assertEquals(TaskPlanStatus.COMPLETED, plan.status)
        val steps = env.stepDao.snapshot().sortedBy { it.stepOrder }
        assertEquals(listOf("t1", "t2"), steps.map { it.taskKey })
        assertTrue(steps.all { it.status == TaskStatus.SUCCESS })
        assertEquals("5", steps[0].resultContent)
        assertEquals("10", steps[1].resultContent)
        assertTrue(steps[1].resolvedArgumentsJson!!.contains("5*2"))
        val invocations = env.toolDao.snapshot()
        assertEquals(2, invocations.size)
        assertTrue(invocations.all { it.status == ToolInvocationStatus.SUCCESS })
        assertEquals(2, invocations.mapNotNull { it.id }.toSet().size)
        assertTrue(steps.all { it.toolInvocationId != null })

        val messages = env.repo.observeMessages(conversationId).first()
        val assistant = messages.first { it.id == assistantId }
        assertEquals(MessageStatus.COMPLETED, assistant.status)
        assertEquals("最终答案", assistant.content)
        val restoredPlan = assistant.taskPlan
        assertNotNull(restoredPlan)
        assertEquals("通用目标", restoredPlan!!.goal)
        assertEquals(TaskPlanStatus.COMPLETED, restoredPlan.status)
        assertEquals(listOf("t1", "t2"), restoredPlan.steps.map { it.taskKey })
        assertEquals("10", restoredPlan.steps[1].resultContent)
        // Synthesis request contains tool call + tool result pairs.
        val sent = env.streamClient.lastMessages.orEmpty()
        assertEquals(2, sent.filter { it.toolCalls?.isNotEmpty() == true }.sumOf { it.toolCalls!!.size })
        assertEquals(2, sent.count { it.role == "tool" })
        // One final synthesis call (planner is fake and not counted here).
        assertEquals(1, env.streamClient.callCount)
        assertTrue(sent.any { it.role == "tool" && it.content.contains("10") })
        // Logging metadata only: planId/taskId are present, plan/result content is never logged.
        val forbiddenKeys = setOf(
            "goal",
            "arguments",
            "argumentsJson",
            "resolvedArgumentsJson",
            "resultContent",
            "resultSummary",
            "content",
            "sources",
        )
        assertTrue(env.logger.events.flatMap { it.fields.keys }.none { it in forbiddenKeys })
        assertTrue(env.logger.events.any { it.fields.containsKey("planId") })
        assertTrue(env.logger.events.any { it.fields.containsKey("taskId") })
    }

    @Test
    fun `empty plan streams plain answer without tools or plan rows`() = runTest {
        val planner = FakeTaskPlanner(planHandler = {
            TaskPlanningResult.Success(TaskPlanDraft(tasks = emptyList()))
        })
        val env = Env(planner = planner)
        env.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Delta("直接回答"), StreamEvent.Completed) }
        val (conversationId, assistantId) = env.start()
        val events = env.repo.streamAssistantReply(conversationId, assistantId).toList()
        assertEquals(listOf(StreamEvent.Delta("直接回答"), StreamEvent.Completed), events)
        assertEquals(1, planner.planRequests.size)
        assertNull(env.streamClient.lastTools)
        assertTrue(env.planDao.snapshot().isEmpty())
        assertTrue(env.toolDao.snapshot().isEmpty())
    }

    @Test
    fun `planner unsupported falls back to existing tool loop`() = runTest {
        val planner = FakeTaskPlanner(planHandler = { TaskPlanningResult.Unsupported })
        val env = Env(planner = planner)
        var round = 0
        env.streamClient.streamHandler = { _, _ ->
            round++
            if (round == 1) {
                flowOf(StreamEvent.ToolCallsReady(listOf(ToolCall("c1", "calculator", """{"expression":"2+2"}"""))))
            } else {
                flowOf(StreamEvent.Delta("回退结果 4"), StreamEvent.Completed)
            }
        }
        val (conversationId, assistantId) = env.start()
        val events = env.repo.streamAssistantReply(conversationId, assistantId).toList()
        assertEquals(StreamEvent.Completed, events.last())
        assertEquals(2, env.streamClient.callCount)
        assertEquals(1, env.toolDao.snapshot().size)
        assertTrue(env.planDao.snapshot().isEmpty())
        assertTrue(env.logger.events.any { it.name == "task_plan_fallback" })
    }

    @Test
    fun `invalid plan falls back and does not execute illegal tasks`() = runTest {
        val planner = FakeTaskPlanner(planHandler = {
            TaskPlanningResult.Success(
                TaskPlanDraft(tasks = listOf(TaskDraft("t1", "未知", "missing_tool"))),
            )
        })
        val env = Env(planner = planner)
        env.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Delta("普通"), StreamEvent.Completed) }
        val (conversationId, assistantId) = env.start()
        val events = env.repo.streamAssistantReply(conversationId, assistantId).toList()
        assertEquals(StreamEvent.Completed, events.last())
        assertTrue(env.planDao.snapshot().isEmpty())
        assertTrue(env.toolDao.snapshot().isEmpty())
    }

    @Test
    fun `failed task triggers replan and preserves completed results`() = runTest {
        val planner = FakeTaskPlanner(
            planHandler = {
                TaskPlanningResult.Success(
                    TaskPlanDraft(
                        tasks = listOf(
                            TaskDraft("t1", "前置任务", "calculator", buildJsonObject { put("expression", "2+2") }),
                            TaskDraft(
                                "t2",
                                "失败任务",
                                "calculator",
                                buildJsonObject { put("expression", "1/0") },
                                dependsOn = listOf("t1"),
                            ),
                        ),
                    ),
                )
            },
            replanHandler = { _, context ->
                assertEquals(listOf("t1"), context.completedSteps.map { it.taskKey })
                TaskPlanningResult.Success(
                    TaskPlanDraft(
                        tasks = listOf(
                            TaskDraft(
                                "t3",
                                "修复任务",
                                "calculator",
                                buildJsonObject { put("expression", "{{t1.output}}*3") },
                                dependsOn = listOf("t1"),
                            ),
                        ),
                    ),
                )
            },
        )
        val env = Env(planner = planner)
        env.streamClient.streamHandler = { _, _ -> flowOf(StreamEvent.Delta("重规划后 4"), StreamEvent.Completed) }
        val (conversationId, assistantId) = env.start()
        env.repo.streamAssistantReply(conversationId, assistantId).toList()

        assertEquals(1, planner.replanRequests.size)
        val plan = env.planDao.snapshot().single()
        assertEquals(1, plan.replanCount)
        assertEquals(TaskPlanStatus.COMPLETED, plan.status)
        val steps = env.stepDao.snapshot().sortedBy { it.stepOrder }
        assertEquals(listOf("t1", "t3"), steps.map { it.taskKey })
        assertTrue(steps.all { it.status == TaskStatus.SUCCESS })
        assertEquals("4", steps[0].resultContent)
        assertEquals("12", steps[1].resultContent)
        val invocations = env.toolDao.snapshot()
        assertEquals(2, invocations.size)
        assertTrue(invocations.all { it.status == ToolInvocationStatus.SUCCESS })
        assertEquals(listOf("4", "12"), invocations.map { it.resultContent })
    }

    @Test
    fun `cancellation during task execution cancels plan steps and tools retaining message`() = runTest {
        val started = CompletableDeferred<Unit>()
        val planner = FakeTaskPlanner(planHandler = {
            TaskPlanningResult.Success(
                TaskPlanDraft(tasks = listOf(TaskDraft("t1", "阻塞", "blocking"))),
            )
        })
        val env = Env(planner = planner, extraTool = BlockingTool(started))
        val (conversationId, assistantId) = env.start()
        val job = launch {
            env.repo.streamAssistantReply(conversationId, assistantId).toList()
        }
        started.await()
        runCurrent()
        job.cancel()
        runCurrent()
        job.join()

        val plan = env.planDao.snapshot().single()
        assertEquals(TaskPlanStatus.CANCELLED, plan.status)
        assertEquals(TaskStatus.CANCELLED, env.stepDao.snapshot().single().status)
        assertEquals(ToolInvocationStatus.CANCELLED, env.toolDao.snapshot().single().status)
        val message = env.messageDao.getById(assistantId)
        assertNotNull(message)
        assertEquals(MessageStatus.STOPPED, message?.status)
        assertTrue(env.toolDao.snapshot().none { it.status == ToolInvocationStatus.RUNNING })
    }

    @Test
    fun `retry removes old plan steps and tool invocations`() = runTest {
        val env = Env()
        val conversationId = env.repo.createConversation()
        env.messageDao.insert(
            MessageEntity(
                conversationId = conversationId,
                role = MessageRole.USER,
                content = "问题",
                status = null,
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )
        val assistantId = env.messageDao.insert(
            MessageEntity(
                conversationId = conversationId,
                role = MessageRole.ASSISTANT,
                content = "旧回答",
                status = MessageStatus.FAILED,
                createdAt = 2L,
                updatedAt = 2L,
            ),
        )
        val planId = env.planDao.insert(
            TaskPlanEntity(
                conversationId = conversationId,
                messageId = assistantId,
                goal = "g",
                status = TaskPlanStatus.FAILED,
                replanCount = 0,
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )
        env.stepDao.insert(
            TaskStepEntity(
                planId = planId,
                conversationId = conversationId,
                messageId = assistantId,
                taskKey = "t1",
                title = "任务",
                toolName = "calculator",
                argumentsTemplateJson = "{}",
                dependsOnJson = "[]",
                status = TaskStatus.SUCCESS,
                stepOrder = 0,
                parallelizable = false,
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )
        env.toolDao.insert(
            ToolInvocationEntity(
                conversationId = conversationId,
                messageId = assistantId,
                callId = "old",
                toolName = "calculator",
                argumentsJson = "{}",
                status = ToolInvocationStatus.SUCCESS,
                stepIndex = 0,
                callOrder = 0,
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )
        assertTrue(env.repo.retryMessage(conversationId, assistantId))
        assertTrue(env.planDao.snapshot().isEmpty())
        assertTrue(env.stepDao.snapshot().isEmpty())
        assertTrue(env.toolDao.snapshot().isEmpty())
        assertEquals(MessageStatus.GENERATING, env.messageDao.getById(assistantId)?.status)
    }

    @Test
    fun `startup recovery cleans running plan steps and tools`() = runTest {
        val env = Env()
        val conversationId = env.repo.createConversation()
        val assistantId = env.messageDao.insert(
            MessageEntity(
                conversationId = conversationId,
                role = MessageRole.ASSISTANT,
                content = "",
                status = MessageStatus.GENERATING,
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )
        val planId = env.planDao.insert(
            TaskPlanEntity(
                conversationId = conversationId,
                messageId = assistantId,
                goal = "g",
                status = TaskPlanStatus.EXECUTING,
                replanCount = 0,
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )
        env.stepDao.insert(
            TaskStepEntity(
                planId = planId,
                conversationId = conversationId,
                messageId = assistantId,
                taskKey = "running",
                title = "运行中",
                toolName = "calculator",
                argumentsTemplateJson = "{}",
                dependsOnJson = "[]",
                status = TaskStatus.RUNNING,
                stepOrder = 0,
                parallelizable = false,
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )
        env.stepDao.insert(
            TaskStepEntity(
                planId = planId,
                conversationId = conversationId,
                messageId = assistantId,
                taskKey = "pending",
                title = "待执行",
                toolName = "calculator",
                argumentsTemplateJson = "{}",
                dependsOnJson = "[]",
                status = TaskStatus.PENDING,
                stepOrder = 1,
                parallelizable = false,
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )
        env.toolDao.insert(
            ToolInvocationEntity(
                conversationId = conversationId,
                messageId = assistantId,
                callId = "c",
                toolName = "calculator",
                argumentsJson = "{}",
                status = ToolInvocationStatus.RUNNING,
                stepIndex = 0,
                callOrder = 0,
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )

        env.repo.markGeneratingAsInterrupted()

        assertEquals(TaskPlanStatus.CANCELLED, env.planDao.snapshot().single().status)
        val steps = env.stepDao.snapshot().associateBy { it.taskKey }
        assertEquals(TaskStatus.CANCELLED, steps.getValue("running").status)
        assertEquals(TaskStatus.SKIPPED, steps.getValue("pending").status)
        assertEquals(ToolInvocationStatus.CANCELLED, env.toolDao.snapshot().single().status)
        assertEquals(MessageStatus.INTERRUPTED, env.messageDao.getById(assistantId)?.status)
    }

    @Test
    fun `plans and steps stay isolated per conversation`() = runTest {
        val env = Env()
        val first = env.repo.createConversation()
        val second = env.repo.createConversation()
        val m1 = env.messageDao.insert(
            MessageEntity(
                conversationId = first,
                role = MessageRole.ASSISTANT,
                content = "a",
                status = MessageStatus.COMPLETED,
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )
        val m2 = env.messageDao.insert(
            MessageEntity(
                conversationId = second,
                role = MessageRole.ASSISTANT,
                content = "b",
                status = MessageStatus.COMPLETED,
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )
        val p1 = env.planDao.insert(
            TaskPlanEntity(
                conversationId = first,
                messageId = m1,
                goal = "g1",
                status = TaskPlanStatus.COMPLETED,
                replanCount = 0,
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )
        val p2 = env.planDao.insert(
            TaskPlanEntity(
                conversationId = second,
                messageId = m2,
                goal = "g2",
                status = TaskPlanStatus.COMPLETED,
                replanCount = 0,
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )
        env.stepDao.insert(
            TaskStepEntity(
                planId = p1,
                conversationId = first,
                messageId = m1,
                taskKey = "a1",
                title = "A",
                toolName = "calculator",
                argumentsTemplateJson = "{}",
                dependsOnJson = "[]",
                status = TaskStatus.SUCCESS,
                stepOrder = 0,
                parallelizable = false,
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )
        env.stepDao.insert(
            TaskStepEntity(
                planId = p2,
                conversationId = second,
                messageId = m2,
                taskKey = "b1",
                title = "B",
                toolName = "calculator",
                argumentsTemplateJson = "{}",
                dependsOnJson = "[]",
                status = TaskStatus.SUCCESS,
                stepOrder = 0,
                parallelizable = false,
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )

        val firstMessages = env.repo.observeMessages(first).first()
        val secondMessages = env.repo.observeMessages(second).first()
        assertEquals("g1", firstMessages.single().taskPlan?.goal)
        assertEquals(listOf("a1"), firstMessages.single().taskPlan?.steps?.map { it.taskKey })
        assertEquals("g2", secondMessages.single().taskPlan?.goal)
        assertEquals(listOf("b1"), secondMessages.single().taskPlan?.steps?.map { it.taskKey })
    }
}
