package com.specktest.chat.ui.chat

import com.specktest.chat.FakeChatRepository
import com.specktest.chat.MainDispatcherRule
import com.specktest.chat.NoopLogger
import com.specktest.chat.domain.StreamEvent
import com.specktest.chat.domain.models.Conversation
import com.specktest.chat.domain.models.Message
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.domain.tasks.TaskPlan
import com.specktest.chat.domain.tasks.TaskPlanStatus
import com.specktest.chat.domain.tasks.TaskStatus
import com.specktest.chat.domain.tasks.TaskStep
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TaskUiMappingTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun plan(status: TaskPlanStatus = TaskPlanStatus.COMPLETED) = TaskPlan(
        id = 9L,
        conversationId = 1L,
        messageId = 2L,
        goal = "通用目标",
        status = status,
        replanCount = 1,
        createdAt = 1L,
        updatedAt = 2L,
        steps = listOf(
            TaskStep(
                id = 11L,
                planId = 9L,
                conversationId = 1L,
                messageId = 2L,
                taskKey = "t1",
                title = "计算步骤",
                toolName = "calculator",
                argumentsTemplateJson = "{}",
                dependsOn = listOf("t0"),
                status = TaskStatus.SUCCESS,
                resultSummary = "摘要",
                stepOrder = 1,
                parallelizable = true,
            ),
            TaskStep(
                id = 10L,
                planId = 9L,
                conversationId = 1L,
                messageId = 2L,
                taskKey = "t0",
                title = "前置步骤",
                toolName = "current_time",
                argumentsTemplateJson = "{}",
                status = TaskStatus.SUCCESS,
                resultSummary = "前置摘要",
                stepOrder = 0,
            ),
        ),
    )

    private fun seed(repo: FakeChatRepository, plan: TaskPlan?) {
        repo.addConversation(Conversation(1L, "会话", 100L, 100L))
        repo.setMessages(
            1L,
            listOf(
                Message(1L, 1L, MessageRole.USER, "问题", null, 1L, 1L),
                Message(
                    id = 2L,
                    conversationId = 1L,
                    role = MessageRole.ASSISTANT,
                    content = "回答",
                    status = MessageStatus.COMPLETED,
                    createdAt = 2L,
                    updatedAt = 2L,
                    taskPlan = plan,
                ),
            ),
        )
    }

    @Test
    fun `message task plan maps to ordered UI model with display names and dependencies`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        seed(repo, plan())
        val vm = ChatViewModel(repo, NoopLogger)
        vm.onIntent(ChatIntent.Load(1L))

        val uiPlan = vm.uiState.value.messages[1].taskPlan!!
        assertEquals(9L, uiPlan.planId)
        assertEquals("通用目标", uiPlan.goal)
        assertEquals(TaskPlanStatus.COMPLETED, uiPlan.status)
        assertEquals(1, uiPlan.replanCount)
        assertEquals(listOf("t0", "t1"), uiPlan.steps.map { it.taskKey })
        assertEquals("当前时间", uiPlan.steps[0].displayToolName)
        assertEquals(listOf("t0"), uiPlan.steps[1].dependsOn)
        assertEquals(true, uiPlan.steps[1].parallelizable)
        assertEquals("摘要", uiPlan.steps[1].resultSummary)
    }

    @Test
    fun `task plan updates are reflected and history without plan stays null`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        seed(repo, plan(TaskPlanStatus.EXECUTING))
        val vm = ChatViewModel(repo, NoopLogger)
        vm.onIntent(ChatIntent.Load(1L))
        assertEquals(TaskPlanStatus.EXECUTING, vm.uiState.value.messages[1].taskPlan!!.status)

        val updated = plan(TaskPlanStatus.CANCELLED).let { p ->
            p.copy(steps = p.steps.map { it.copy(status = TaskStatus.CANCELLED) })
        }
        repo.setMessages(
            1L,
            listOf(
                Message(1L, 1L, MessageRole.USER, "问题", null, 1L, 1L),
                Message(2L, 1L, MessageRole.ASSISTANT, "回答", MessageStatus.STOPPED, 2L, 2L, taskPlan = updated),
            ),
        )
        assertEquals(TaskPlanStatus.CANCELLED, vm.uiState.value.messages[1].taskPlan!!.status)
        assertEquals(true, vm.uiState.value.messages[1].taskPlan!!.steps.all { it.status == TaskStatus.CANCELLED })

        repo.setMessages(
            1L,
            listOf(
                Message(1L, 1L, MessageRole.USER, "问题", null, 1L, 1L),
                Message(2L, 1L, MessageRole.ASSISTANT, "旧历史", MessageStatus.COMPLETED, 2L, 2L, taskPlan = null),
            ),
        )
        assertNull(vm.uiState.value.messages[1].taskPlan)
    }

    @Test
    fun `retry clears task plan optimistically and in repository state`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        seed(repo, plan(TaskPlanStatus.FAILED).let { p ->
            p.copy(steps = p.steps.map { it.copy(status = TaskStatus.FAILED, errorMessage = "bad") })
        })
        repo.setMessages(
            1L,
            listOf(
                Message(1L, 1L, MessageRole.USER, "问题", null, 1L, 1L),
                Message(
                    id = 2L,
                    conversationId = 1L,
                    role = MessageRole.ASSISTANT,
                    content = "失败",
                    status = MessageStatus.FAILED,
                    createdAt = 2L,
                    updatedAt = 2L,
                    taskPlan = plan(TaskPlanStatus.FAILED),
                ),
            ),
        )
        repo.defaultStream = flowOf(StreamEvent.Delta("新回答"), StreamEvent.Completed)
        val vm = ChatViewModel(repo, NoopLogger)
        vm.onIntent(ChatIntent.Load(1L))
        vm.onIntent(ChatIntent.Retry(2L))
        assertNull(vm.uiState.value.messages[1].taskPlan)
    }
}
