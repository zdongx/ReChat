package com.specktest.chat.domain.context

import com.specktest.chat.domain.models.Message
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.domain.models.ToolInvocation
import com.specktest.chat.domain.models.ToolInvocationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class ToolContextTest {

    private val policy = ContextWindowPolicy(capacity = 10_000)

    private fun completedToolMessage(
        id: Long = 2L,
        content: String = "最终回答",
        status: MessageStatus = MessageStatus.COMPLETED,
    ): Message = Message(
        id = id,
        conversationId = 1L,
        role = MessageRole.ASSISTANT,
        content = content,
        status = status,
        createdAt = 1L,
        updatedAt = 1L,
        toolInvocations = listOf(
            ToolInvocation(
                id = 10L,
                conversationId = 1L,
                messageId = id,
                callId = "call_1",
                toolName = "calculator",
                argumentsJson = "{\"expression\":\"1+1\"}",
                status = ToolInvocationStatus.SUCCESS,
                resultContent = "2",
                resultSummary = "1+1=2",
                stepIndex = 0,
                callOrder = 0,
                createdAt = 1L,
                updatedAt = 1L,
            ),
        ),
    )

    @Test
    fun `completed assistant message expands tool calls and results atomically`() {
        val messages = listOf(
            Message(1L, 1L, MessageRole.USER, "1+1", null, 1L, 1L),
            completedToolMessage(),
        )
        val request = ContextPlanner.requestMessages(null, messages)
        assertEquals(listOf("user", "assistant", "tool", "assistant"), request.map { it.role })
        assertEquals("call_1", request[1].toolCalls?.single()?.id)
        assertEquals("call_1", request[2].toolCallId)
        assertTrue(request[2].content.contains("2"))
        assertTrue(request[2].content.contains("不可信资料"))
        assertEquals("最终回答", request[3].content)
        assertTrue(request.none { it.role == "tool" && it.toolCallId == null })
    }

    @Test
    fun `stopped or failed messages are not expanded into dangling tool pairs`() {
        listOf(MessageStatus.STOPPED, MessageStatus.FAILED, MessageStatus.INTERRUPTED).forEach { status ->
            val request = ContextPlanner.requestMessages(
                null,
                listOf(completedToolMessage(status = status, content = "部分回答")),
            )
            assertEquals(listOf("assistant"), request.map { it.role })
            assertTrue(request.single().toolCalls == null)
            assertEquals("部分回答", request.single().content)
        }
    }

    @Test
    fun `tool definitions and tool messages count toward token budget`() {
        val messages = listOf(completedToolMessage())
        val withoutExtra = ContextPlanner.estimateBaselineTokens(messages, null, policy)
        val withExtra = ContextPlanner.estimateBaselineTokens(messages, null, policy, extraOverheadTokens = 500)
        assertEquals(withoutExtra + 500, withExtra)
        val plain = ContextPlanner.estimateRequestTokens(
            ContextPlanner.requestMessages(null, listOf(Message(1L, 1L, MessageRole.ASSISTANT, "最终回答", MessageStatus.COMPLETED, 1L, 1L))),
            policy,
        )
        assertTrue(withoutExtra > plain)
        val plan = ContextPlanner.planAuto(messages, null, policy, extraOverheadTokens = 500)
        assertTrue(plan is ContextPlan.NoCompaction)
        assertEquals(withExtra, (plan as ContextPlan.NoCompaction).estimatedTokens)
    }

    @Test
    fun `extra overhead triggers compaction while keeping tool group paired`() {
        val smallPolicy = ContextWindowPolicy(capacity = 1_000)
        val messages = listOf(
            Message(1L, 1L, MessageRole.USER, "旧问题".repeat(50), null, 1L, 1L),
            completedToolMessage(id = 2L),
        )
        val plan = ContextPlanner.planAuto(
            messages = messages,
            summary = null,
            policy = smallPolicy,
            extraOverheadTokens = 600,
        )
        assertTrue(plan is ContextPlan.Compact)
        plan as ContextPlan.Compact
        val expandedRetained = ContextPlanner.requestMessages(null, plan.retainedMessages)
        val assistantCalls = expandedRetained.filter { it.toolCalls != null }
        val toolMsgs = expandedRetained.filter { it.role == "tool" }
        assertEquals(assistantCalls.size, toolMsgs.size)
        assertTrue(assistantCalls.isEmpty() || toolMsgs.any { it.toolCallId == "call_1" })
    }

    @Test
    fun `assembleRequest trimming drops whole tool groups not individual tool messages`() {
        val messages = listOf(
            Message(1L, 1L, MessageRole.USER, "old", null, 1L, 1L),
            completedToolMessage(id = 2L),
        )
        val assembled = ContextPlanner.assembleRequest(
            summaryContent = null,
            retainedMessages = messages,
            policy = ContextWindowPolicy(capacity = 200),
            targetLimit = 200,
        )
        assertTrue(assembled == null || assembled.messages.count { it.role == "tool" } ==
            assembled.messages.count { it.toolCalls != null })
        if (assembled != null) {
            assembled.messages.filter { it.role == "tool" }.forEach { tool ->
                assertTrue(assembled.messages.any { it.toolCalls?.any { call -> call.id == tool.toolCallId } == true })
            }
        }
    }
}
