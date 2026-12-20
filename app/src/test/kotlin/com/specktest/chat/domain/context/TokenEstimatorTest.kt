package com.specktest.chat.domain.context

import org.junit.Assert.assertEquals
import org.junit.Test

class TokenEstimatorTest {

    private val policy = ContextWindowPolicy(capacity = 1_000)

    @Test
    fun `empty text estimates zero tokens`() {
        assertEquals(0, TokenEstimator.estimateText(""))
        assertEquals(8, TokenEstimator.estimateMessageTokens("", policy))
    }

    @Test
    fun `ascii text uses ceil utf8 bytes over two`() {
        assertEquals(1, TokenEstimator.estimateText("a"))
        assertEquals(1, TokenEstimator.estimateText("ab"))
        assertEquals(2, TokenEstimator.estimateText("abc"))
        assertEquals(2, TokenEstimator.estimateText("abcd"))
    }

    @Test
    fun `cjk and emoji use conservative utf8 byte estimate`() {
        // 你好 = 6 UTF-8 bytes -> 3 tokens
        assertEquals(3, TokenEstimator.estimateText("你好"))
        // … = 3 UTF-8 bytes -> 2 tokens
        assertEquals(2, TokenEstimator.estimateText("…"))
        // emoji = 4 UTF-8 bytes -> 2 tokens
        assertEquals(2, TokenEstimator.estimateText("😀"))
    }

    @Test
    fun `message and request estimates include fixed overheads`() {
        assertEquals(8 + 3, TokenEstimator.estimateMessageTokens("hello", policy))
        val messages = listOf(
            ContextRequestMessage("user", "hello"),
            ContextRequestMessage("assistant", "world"),
        )
        // 256 + (8 + ceil(5/2)=3) * 2 = 278
        assertEquals(278, TokenEstimator.estimateRequestTokens(messages, policy))
        assertEquals(256, TokenEstimator.estimateRequestTokens(emptyList(), policy))
        assertEquals(256, policy.requestOverheadTokens)
        assertEquals(8, policy.messageOverheadTokens)
    }

    @Test
    fun `policy derived budgets use integer floor percentages`() {
        assertEquals(800, policy.trigger)
        assertEquals(900, policy.hardLimit)
        assertEquals(350, policy.recentBudget)
        assertEquals(200, policy.summaryReserve)
        assertEquals(500, policy.summaryInputBudget)
        assertEquals(4, policy.minRetainedMessages)
        assertEquals(20_000L, policy.summaryTimeoutMs)
    }
}
