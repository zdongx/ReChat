package com.specktest.chat.repository

import com.specktest.chat.FakeModelCompletionClient
import com.specktest.chat.config.ModelConfig
import com.specktest.chat.data.remote.CompletionResult
import com.specktest.chat.data.repository.ContextSummaryGenerator
import com.specktest.chat.data.repository.SummaryGenerationResult
import com.specktest.chat.domain.StreamFailure
import com.specktest.chat.domain.context.ContextWindowPolicy
import com.specktest.chat.domain.context.TokenEstimator
import com.specktest.chat.domain.models.Message
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextSummaryGeneratorTest {

    private val config = ModelConfig("https://example.com/", "demo-model", "test-key")
    private val policy = ContextWindowPolicy(
        capacity = 1_000,
        summaryTimeoutMs = 500,
    )

    private fun message(id: Long, content: String, role: MessageRole = if (id % 2 == 1L) MessageRole.USER else MessageRole.ASSISTANT) =
        Message(
            id = id,
            conversationId = 1L,
            role = role,
            content = content,
            status = if (role == MessageRole.USER) null else MessageStatus.COMPLETED,
            createdAt = id,
            updatedAt = id,
        )

    @Test
    fun `prompt contains instructions and role labeled transcript`() = runTest {
        val client = FakeModelCompletionClient { _, _ -> CompletionResult.Success("摘要") }
        val result = ContextSummaryGenerator(client).generate(
            config = config,
            existingSummary = null,
            eligibleMessages = listOf(message(1L, "用户问题"), message(2L, "AI回答")),
            policy = policy,
        )

        assertTrue(result is SummaryGenerationResult.Success)
        assertEquals("摘要", (result as SummaryGenerationResult.Success).content)
        assertEquals(1, result.chunkCount)
        assertEquals(1, client.callCount)
        val messages = client.lastMessages!!
        assertEquals("system", messages[0].role)
        assertTrue(messages[0].content.contains("摘要"))
        val userContent = messages[1].content
        assertTrue(userContent.contains("用户: 用户问题"))
        assertTrue(userContent.contains("AI: AI回答"))
    }

    @Test
    fun `existing summary is included for incremental merge`() = runTest {
        val client = FakeModelCompletionClient { _, _ -> CompletionResult.Success("更新摘要") }
        val result = ContextSummaryGenerator(client).generate(
            config = config,
            existingSummary = "旧摘要",
            eligibleMessages = listOf(message(3L, "新消息")),
            policy = policy,
        )
        assertTrue(result is SummaryGenerationResult.Success)
        val userContent = client.lastMessages!![1].content
        assertTrue(userContent.contains("已有摘要"))
        assertTrue(userContent.contains("旧摘要"))
        assertTrue(userContent.contains("新消息"))
        assertTrue(TokenEstimator.estimateText(userContent) <= policy.summaryInputBudget - policy.messageOverheadTokens)
    }

    @Test
    fun `long eligible history is chunked and folded sequentially within input budget`() = runTest {
        var callIndex = 0
        val client = FakeModelCompletionClient { _, _ ->
            callIndex++
            CompletionResult.Success("摘要-$callIndex")
        }
        val messages = listOf(
            message(1L, "a".repeat(300)),
            message(2L, "b".repeat(300)),
            message(3L, "c".repeat(300)),
        )
        val result = ContextSummaryGenerator(client).generate(
            config = config,
            existingSummary = null,
            eligibleMessages = messages,
            policy = policy,
        )
        assertTrue(result is SummaryGenerationResult.Success)
        val success = result as SummaryGenerationResult.Success
        assertTrue(client.callCount >= 2)
        assertEquals(client.callCount, success.chunkCount)
        assertTrue(success.content.startsWith("摘要-"))
        // Every call respects the summary input budget (excluding request framing overhead).
        client.calls.forEach { (_, callMessages) ->
            val total = callMessages.sumOf {
                TokenEstimator.estimateText(it.content) + policy.messageOverheadTokens
            }
            assertTrue("call estimate=$total budget=${policy.summaryInputBudget}", total <= policy.summaryInputBudget)
        }
        // Later chunk calls include the previously accumulated summary.
        assertTrue(client.calls.last().second[1].content.contains("已有摘要"))
        assertTrue(client.calls.last().second[1].content.contains("摘要-1"))
    }

    @Test
    fun `oversized single message is prefix truncated to fit summary input budget`() = runTest {
        val client = FakeModelCompletionClient { _, _ -> CompletionResult.Success("摘要") }
        val result = ContextSummaryGenerator(client).generate(
            config = config,
            existingSummary = null,
            eligibleMessages = listOf(message(1L, "x".repeat(5_000))),
            policy = policy,
        )
        assertTrue(result is SummaryGenerationResult.Success)
        val userContent = client.lastMessages!![1].content
        assertTrue(userContent.contains("…"))
        val total = client.lastMessages!!.sumOf { TokenEstimator.estimateText(it.content) + policy.messageOverheadTokens }
        assertTrue(total <= policy.summaryInputBudget)
    }

    @Test
    fun `failure from any chunk fails whole generation with no partial summary`() = runTest {
        val client = FakeModelCompletionClient { _, _ ->
            CompletionResult.Failed(StreamFailure.NetworkUnavailable)
        }
        val result = ContextSummaryGenerator(client).generate(
            config = config,
            existingSummary = "旧摘要",
            eligibleMessages = listOf(message(3L, "新消息")),
            policy = policy,
        )
        assertEquals(SummaryGenerationResult.Failure(StreamFailure.NetworkUnavailable), result)
    }

    @Test
    fun `empty summary output is treated as failure`() = runTest {
        val client = FakeModelCompletionClient { _, _ -> CompletionResult.Success("   ") }
        val result = ContextSummaryGenerator(client).generate(
            config = config,
            existingSummary = null,
            eligibleMessages = listOf(message(1L, "内容")),
            policy = policy,
        )
        assertEquals(SummaryGenerationResult.Failure(StreamFailure.StreamError), result)
    }

    @Test
    fun `slow completion times out per policy`() = runTest {
        val client = FakeModelCompletionClient { _, _ ->
            delay(10_000)
            CompletionResult.Success("迟到")
        }
        val result = ContextSummaryGenerator(client).generate(
            config = config,
            existingSummary = null,
            eligibleMessages = listOf(message(1L, "内容")),
            policy = policy.copy(summaryTimeoutMs = 100),
        )
        assertEquals(SummaryGenerationResult.Failure(StreamFailure.Timeout), result)
    }
}
