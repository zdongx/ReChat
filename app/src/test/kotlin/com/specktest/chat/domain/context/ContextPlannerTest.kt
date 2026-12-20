package com.specktest.chat.domain.context

import com.specktest.chat.domain.models.ContextSummary
import com.specktest.chat.domain.models.Message
import com.specktest.chat.domain.models.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextPlannerTest {

    private val policy = ContextWindowPolicy(capacity = 1_000)

    private fun message(
        id: Long,
        role: MessageRole = if (id % 2 == 1L) MessageRole.USER else MessageRole.ASSISTANT,
        asciiLength: Int = 200,
        content: String = "m$id".padEnd(asciiLength, 'a'),
    ) = Message(
        id = id,
        conversationId = 1L,
        role = role,
        content = content,
        status = if (role == MessageRole.USER) null else com.specktest.chat.domain.models.MessageStatus.COMPLETED,
        createdAt = id,
        updatedAt = id,
    )

    private fun summary(
        coveredThrough: Long,
        content: String = "较早历史摘要",
    ) = ContextSummary(
        conversationId = 1L,
        content = content,
        coveredThroughMessageId = coveredThrough,
        updatedAt = 1L,
    )

    @Test
    fun `no compaction under trigger sends all messages in order`() {
        val messages = (1L..5L).map { message(it) }
        val plan = ContextPlanner.planAuto(messages, null, policy)

        assertTrue(plan is ContextPlan.NoCompaction)
        val noCompaction = plan as ContextPlan.NoCompaction
        assertEquals(0, noCompaction.trimsApplied)
        assertTrue(noCompaction.estimatedTokens <= policy.trigger)
        assertEquals(listOf("user", "assistant", "user", "assistant", "user"), noCompaction.requestMessages.map { it.role })
        assertEquals(messages.map { it.content }, noCompaction.requestMessages.map { it.content })
    }

    @Test
    fun `compaction above trigger keeps recent messages and excludes current from eligible`() {
        val messages = (1L..6L).map { message(it) }
        val plan = ContextPlanner.planAuto(messages, null, policy)

        assertTrue(plan is ContextPlan.Compact)
        val compact = plan as ContextPlan.Compact
        assertEquals(listOf(1L, 2L), compact.eligibleMessages.map { it.id })
        assertEquals(listOf(3L, 4L, 5L, 6L), compact.retainedMessages.map { it.id })
        assertTrue(compact.retainedMessages.any { it.id == 6L })
        assertFalse(compact.eligibleMessages.any { it.id == 6L })
        // eligible and retained are disjoint and ordered oldest-to-newest.
        assertTrue(compact.eligibleMessages.maxOf { it.id } < compact.retainedMessages.minOf { it.id })
        assertEquals(compact.retainedMessages.sortedBy { it.id }, compact.retainedMessages)
        assertTrue(compact.eligibleMessages.zipWithNext().all { (a, b) -> a.id < b.id })
    }

    @Test
    fun `existing summary is reused and covered messages are filtered from baseline`() {
        val messages = (1L..6L).map { message(it) }
        val plan = ContextPlanner.planAuto(messages, summary(coveredThrough = 2L), policy)

        assertTrue(plan is ContextPlan.NoCompaction)
        val request = (plan as ContextPlan.NoCompaction).requestMessages
        assertEquals(5, request.size)
        assertEquals("system", request.first().role)
        assertTrue(request.first().content.startsWith(ContextPlanner.SUMMARY_PREFIX))
        assertEquals(listOf(3L, 4L, 5L, 6L), messages.filter { m -> request.any { it.content == m.content } }.map { it.id })
    }

    @Test
    fun `incremental compaction only summarizes messages after summary coverage boundary`() {
        val messages = (1L..8L).map { message(it) }
        val plan = ContextPlanner.planAuto(messages, summary(coveredThrough = 2L), policy)

        assertTrue(plan is ContextPlan.Compact)
        val compact = plan as ContextPlan.Compact
        assertEquals(2L, compact.existingSummary?.coveredThroughMessageId)
        assertEquals(listOf(3L, 4L), compact.eligibleMessages.map { it.id })
        assertEquals(listOf(5L, 6L, 7L, 8L), compact.retainedMessages.map { it.id })
        assertTrue(compact.eligibleMessages.none { it.id <= 2L })
    }

    @Test
    fun `empty content messages never enter eligible or retained sets or requests`() {
        val messages = listOf(
            message(1L),
            message(2L, content = ""),
            message(3L, content = "   "),
            message(4L),
            message(5L),
            message(6L),
            message(7L),
            message(8L),
        )
        val plan = ContextPlanner.planAuto(messages, null, policy)
        assertTrue(plan is ContextPlan.Compact)
        val compact = plan as ContextPlan.Compact
        assertFalse(compact.eligibleMessages.any { it.id == 2L || it.id == 3L })
        assertFalse(compact.retainedMessages.any { it.id == 2L || it.id == 3L })
        assertTrue(compact.eligibleMessages.all { it.content.isNotBlank() })
        assertTrue(compact.retainedMessages.all { it.content.isNotBlank() })
    }

    @Test
    fun `no eligible history falls back to hard limit trimming with summary prefix truncation`() {
        val hugeSummary = "s".repeat(1_400)
        val messages = listOf(message(1L, asciiLength = 200))
        val plan = ContextPlanner.planAuto(messages, summary(coveredThrough = 0L, content = hugeSummary), policy)

        assertTrue(plan is ContextPlan.NoCompaction)
        val noCompaction = plan as ContextPlan.NoCompaction
        assertTrue(noCompaction.trimsApplied > 0)
        assertTrue(noCompaction.estimatedTokens <= policy.hardLimit)
        assertTrue(noCompaction.requestMessages.first().content.contains("…"))
        assertEquals(messages.single().content, noCompaction.requestMessages.last().content)
    }

    @Test
    fun `current message alone over hard limit is TooLongForWindow`() {
        val messages = listOf(message(1L, asciiLength = 1_400))
        assertEquals(ContextPlan.TooLongForWindow, ContextPlanner.planAuto(messages, null, policy))
        assertTrue(ContextPlanner.isMessageTooLong("a".repeat(1_400), policy))
        assertFalse(ContextPlanner.isMessageTooLong("a".repeat(1_200), policy))
    }

    @Test
    fun `assemble request trims oldest non-current messages before summary and respects target`() {
        val retained = (1L..5L).map { message(it) }
        val summaryContent = "s".repeat(1_000)
        val assembled = ContextPlanner.assembleRequest(
            summaryContent = summaryContent,
            retainedMessages = retained,
            policy = policy,
            targetLimit = policy.trigger,
        )
        assertNotNull(assembled)
        val result = assembled!!
        assertTrue(result.estimatedTokens <= policy.trigger)
        assertTrue(result.trimsApplied > 0)
        assertEquals(retained.last().content, result.messages.last().content)
        assertTrue(result.messages.all { it.role != "system" || it.content.startsWith(ContextPlanner.SUMMARY_PREFIX) })
    }

    @Test
    fun `assemble request truncates summary prefix deterministically and keeps current message`() {
        val retained = listOf(message(9L, asciiLength = 200))
        val summaryContent = "s".repeat(1_000)
        val assembled = ContextPlanner.assembleRequest(
            summaryContent = summaryContent,
            retainedMessages = retained,
            policy = policy,
            targetLimit = policy.trigger,
        )
        assertNotNull(assembled)
        val result = assembled!!
        assertTrue(result.estimatedTokens <= policy.trigger)
        assertTrue(result.trimsApplied > 0)
        assertEquals(2, result.messages.size)
        assertEquals("system", result.messages[0].role)
        assertTrue(result.messages[0].content.endsWith("…"))
        assertEquals(retained.single().content, result.messages[1].content)
    }

    @Test
    fun `assemble request returns null when current message exceeds hard limit`() {
        val retained = listOf(message(1L, asciiLength = 1_400))
        assertNull(
            ContextPlanner.assembleRequest(
                summaryContent = null,
                retainedMessages = retained,
                policy = policy,
                targetLimit = policy.hardLimit,
            ),
        )
    }

    @Test
    fun `manual plan keeps last four messages and summarizes older messages`() {
        val messages = (1L..6L).map { message(it) }
        val plan = ContextPlanner.planManual(messages, null, policy)
        assertEquals(listOf(1L, 2L), plan.eligibleMessages.map { it.id })
        assertEquals(listOf(3L, 4L, 5L, 6L), plan.retainedMessages.map { it.id })
        assertTrue(ContextPlanner.canCompactManually(messages, null, policy))

        val tooShort = (1L..4L).map { message(it) }
        val noEligible = ContextPlanner.planManual(tooShort, null, policy)
        assertTrue(noEligible.eligibleMessages.isEmpty())
        assertEquals(tooShort.map { it.id }, noEligible.retainedMessages.map { it.id })
        assertFalse(ContextPlanner.canCompactManually(tooShort, null, policy))
    }

    @Test
    fun `manual plan respects existing summary coverage boundary`() {
        val messages = (1L..8L).map { message(it) }
        val plan = ContextPlanner.planManual(messages, summary(coveredThrough = 2L), policy)
        assertEquals(listOf(3L, 4L), plan.eligibleMessages.map { it.id })
        assertEquals(listOf(5L, 6L, 7L, 8L), plan.retainedMessages.map { it.id })
    }

    @Test
    fun `truncate text to tokens never exceeds budget`() {
        val text = "你好世界".repeat(20)
        val truncated = ContextPlanner.truncateTextToTokens(text, 10)
        assertTrue(TokenEstimator.estimateText(truncated) <= 10)
        assertTrue(truncated.endsWith("…"))
        assertEquals("", ContextPlanner.truncateTextToTokens(text, 0))
        assertEquals("short", ContextPlanner.truncateTextToTokens("short", 100))
    }
}
