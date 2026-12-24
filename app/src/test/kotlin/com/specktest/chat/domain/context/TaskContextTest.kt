package com.specktest.chat.domain.context

import com.specktest.chat.domain.models.Message
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.domain.models.ToolInvocation
import com.specktest.chat.domain.models.ToolInvocationStatus
import com.specktest.chat.domain.tasks.TaskPlan
import com.specktest.chat.domain.tasks.TaskPlanStatus
import com.specktest.chat.domain.tasks.TaskStatus
import com.specktest.chat.domain.tasks.TaskStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskContextTest {
    private val policy = ContextWindowPolicy(capacity = 10_000)

    private fun step(
        key: String,
        status: TaskStatus = TaskStatus.SUCCESS,
        content: String = "结果-$key",
        invocationId: Long? = null,
        order: Int = 0,
    ) = TaskStep(
        id = order.toLong() + 1,
        planId = 5L,
        conversationId = 1L,
        messageId = 2L,
        taskKey = key,
        title = "任务$key",
        toolName = "calculator",
        argumentsTemplateJson = "{}",
        status = status,
        resultContent = content,
        resultSummary = content,
        toolInvocationId = invocationId,
        stepOrder = order,
    )

    private fun completedWithPlan(
        steps: List<TaskStep>,
        invocations: List<ToolInvocation> = emptyList(),
        content: String = "最终回答",
    ) = Message(
        id = 2L,
        conversationId = 1L,
        role = MessageRole.ASSISTANT,
        content = content,
        status = MessageStatus.COMPLETED,
        createdAt = 1L,
        updatedAt = 1L,
        toolInvocations = invocations,
        taskPlan = TaskPlan(
            id = 5L,
            conversationId = 1L,
            messageId = 2L,
            goal = "g",
            status = TaskPlanStatus.COMPLETED,
            createdAt = 1L,
            updatedAt = 1L,
            steps = steps,
        ),
    )

    @Test
    fun `completed task plan without tool invocations expands paired task tool messages`() {
        val request = ContextPlanner.requestMessages(
            null,
            listOf(completedWithPlan(listOf(step("t1")))),
        )
        assertEquals(listOf("assistant", "tool", "assistant"), request.map { it.role })
        assertEquals("task_5_t1", request[0].toolCalls?.single()?.id)
        assertEquals("task_5_t1", request[1].toolCallId)
        assertTrue(request[1].content.contains("结果-t1"))
        assertTrue(request[1].content.contains("不可信资料"))
        assertEquals("最终回答", request[2].content)
    }

    @Test
    fun `linked task steps are not duplicated because tool invocations already expand`() {
        val invocation = ToolInvocation(
            id = 11L,
            conversationId = 1L,
            messageId = 2L,
            callId = "call_1",
            toolName = "calculator",
            argumentsJson = "{}",
            status = ToolInvocationStatus.SUCCESS,
            resultContent = "结果-t1",
            resultSummary = "结果-t1",
            stepIndex = 0,
            callOrder = 0,
            createdAt = 1L,
            updatedAt = 1L,
        )
        val request = ContextPlanner.requestMessages(
            null,
            listOf(completedWithPlan(listOf(step("t1", invocationId = 11L)), listOf(invocation))),
        )
        assertEquals(listOf("assistant", "tool", "assistant"), request.map { it.role })
        assertEquals("call_1", request[1].toolCallId)
        assertEquals(1, request.count { it.role == "tool" })
    }

    @Test
    fun `task plan results count toward tokens and trimming keeps pairing atomic`() {
        val plain = Message(2L, 1L, MessageRole.ASSISTANT, "最终回答", MessageStatus.COMPLETED, 1L, 1L)
        val withPlan = completedWithPlan(
            listOf(step("t1"), step("t2", order = 1)),
        )
        val plainTokens = ContextPlanner.estimateBaselineTokens(listOf(plain), null, policy)
        val planTokens = ContextPlanner.estimateBaselineTokens(listOf(withPlan), null, policy)
        assertTrue(planTokens > plainTokens)

        val assembled = ContextPlanner.assembleRequest(
            summaryContent = null,
            retainedMessages = listOf(
                Message(1L, 1L, MessageRole.USER, "old", null, 1L, 1L),
                withPlan,
            ),
            policy = ContextWindowPolicy(capacity = 200),
            targetLimit = 200,
        )
        assertTrue(assembled == null || assembled.messages.count { it.role == "tool" } ==
            assembled.messages.count { it.toolCalls != null })
    }

    @Test
    fun `message containing only task plan is still usable context`() {
        val message = completedWithPlan(listOf(step("t1")), content = "")
        assertEquals(1, ContextPlanner.usableMessages(listOf(message)).size)
        val request = ContextPlanner.requestMessages(null, listOf(message))
        assertEquals(listOf("assistant", "tool"), request.map { it.role })
    }
}
