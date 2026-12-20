package com.specktest.chat.ui

import android.content.Context
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.specktest.chat.InMemoryPreferences
import com.specktest.chat.ScriptedModelCompletionClient
import com.specktest.chat.ScriptedModelStreamClient
import com.specktest.chat.TestLogger
import com.specktest.chat.config.ModelConfig
import com.specktest.chat.data.local.AppDatabase
import com.specktest.chat.data.local.RoomTransactionRunner
import com.specktest.chat.data.local.entities.MessageEntity
import com.specktest.chat.data.remote.CompletionResult
import com.specktest.chat.data.repository.ChatRepositoryImpl
import com.specktest.chat.data.repository.ContextSummaryGenerator
import com.specktest.chat.domain.StreamFailure
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.ui.chat.ChatScreen
import com.specktest.chat.ui.chat.ChatViewModel
import com.specktest.chat.ui.theme.SpeckTestTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatContextUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: AppDatabase
    private lateinit var streamClient: ScriptedModelStreamClient
    private lateinit var completionClient: ScriptedModelCompletionClient
    private lateinit var repository: ChatRepositoryImpl
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        streamClient = ScriptedModelStreamClient()
        completionClient = ScriptedModelCompletionClient()
        repository = ChatRepositoryImpl(
            conversationDao = db.conversationDao(),
            messageDao = db.messageDao(),
            preferences = InMemoryPreferences(),
            modelConfig = ModelConfig(
                baseUrl = "http://localhost/",
                modelName = "demo-model",
                apiKey = "test-key",
                contextWindowTokens = 1_000,
            ),
            streamClient = streamClient,
            transactionRunner = RoomTransactionRunner(db),
            logger = TestLogger,
            summaryDao = db.contextSummaryDao(),
            summaryGenerator = ContextSummaryGenerator(completionClient),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun seedConversation(messageCount: Int): Long = runBlocking {
        val conversationId = repository.createConversation()
        for (index in 0 until messageCount) {
            val id = index + 1L
            val role = if (index % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT
            db.messageDao().insert(
                MessageEntity(
                    id = id,
                    conversationId = conversationId,
                    role = role,
                    content = "M$id" + "a".repeat(198),
                    status = if (role == MessageRole.USER) null else MessageStatus.COMPLETED,
                    createdAt = id,
                    updatedAt = id,
                ),
            )
        }
        conversationId
    }

    private fun waitForText(text: String, substring: Boolean = false, timeoutMs: Long = 5_000) {
        composeRule.waitUntil(timeoutMillis = timeoutMs) {
            composeRule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForTag(tag: String, timeoutMs: Long = 5_000) {
        composeRule.waitUntil(timeoutMillis = timeoutMs) {
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun setContent(viewModel: ChatViewModel, conversationId: Long?) {
        composeRule.setContent {
            SpeckTestTheme {
                ChatScreen(viewModel = viewModel, conversationId = conversationId)
            }
        }
    }

    @Test
    fun manualCompactionShowsStatusUpdatesAndKeepsOriginalMessages() {
        val conversationId = seedConversation(6)
        completionClient.enqueue(CompletionResult.Success("手动摘要"))
        val viewModel = ChatViewModel(repository, TestLogger)

        setContent(viewModel, conversationId)

        waitForTag("context_status_bar")
        waitForTag("context_compact_button")
        composeRule.onNodeWithTag("context_status_text").assertTextContains("上下文占用", substring = true)
        composeRule.onNodeWithTag("context_compact_button").assertIsEnabled()

        composeRule.onNodeWithTag("context_compact_button").performClick()
        waitForText("上下文已压缩", substring = true)

        composeRule.onNodeWithTag("context_status_text").assertTextContains("上下文已压缩", substring = true)
        composeRule.onNodeWithTag("context_compact_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("message_list").performScrollToIndex(0)
        waitForText("M1" + "a".repeat(198))
        composeRule.onNodeWithTag("message_list").performScrollToIndex(5)
        waitForText("M6" + "a".repeat(198))

        val summary = runBlocking { db.contextSummaryDao().getSummary(conversationId) }
        assertEquals("手动摘要", summary?.content)
        assertEquals(2L, summary?.coveredThroughMessageId)
        assertEquals(6, runBlocking { db.messageDao().getMessages(conversationId).size })
    }

    @Test
    fun manualCompactionFailureShowsNotice() {
        val conversationId = seedConversation(6)
        completionClient.enqueue(CompletionResult.Failed(StreamFailure.NetworkUnavailable))
        val viewModel = ChatViewModel(repository, TestLogger)

        setContent(viewModel, conversationId)

        waitForTag("context_compact_button")
        composeRule.onNodeWithTag("context_compact_button").performClick()
        waitForTag("context_notice")
        composeRule.onNodeWithTag("context_notice")
            .assertTextContains("上下文整理失败，请稍后重试")
        assertNull(runBlocking { db.contextSummaryDao().getSummary(conversationId) })
    }

    @Test
    fun autoCompactionShowsCompactingStatusAndStopCancels() {
        val conversationId = seedConversation(5)
        val gate = CompletableDeferred<CompletionResult>()
        completionClient.handler = { _, _ -> gate.await() }
        val viewModel = ChatViewModel(repository, TestLogger)

        setContent(viewModel, conversationId)

        waitForTag("chat_input")
        composeRule.onNodeWithTag("chat_input").performTextInput("N" + "a".repeat(199))
        composeRule.onNodeWithText("发送").performClick()

        waitForText("正在整理上下文…")
        waitForTag("stop_button")
        composeRule.onNodeWithTag("context_compact_button").assertIsNotEnabled()
        assertEquals(1, completionClient.calls.size)

        composeRule.onNodeWithTag("stop_button").performClick()
        waitForTag("send_button")
        waitForText("上下文占用", substring = true)

        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking {
                db.messageDao().getMessages(conversationId).none { it.content.isEmpty() }
            }
        }
        assertNull(runBlocking { db.contextSummaryDao().getSummary(conversationId) })
        assertTrue(runBlocking { db.messageDao().getMessages(conversationId) }.any {
            it.role == MessageRole.USER && it.content.startsWith("N")
        })
    }

    @Test
    fun oversizedSendShowsInputErrorAndKeepsInput() {
        val conversationId = runBlocking { repository.createConversation() }
        val viewModel = ChatViewModel(repository, TestLogger)

        setContent(viewModel, conversationId)

        waitForTag("chat_input")
        val tooLong = "x".repeat(1_400)
        composeRule.onNodeWithTag("chat_input").performTextInput(tooLong)
        composeRule.onNodeWithText("发送").performClick()

        waitForTag("input_error")
        composeRule.onNodeWithTag("input_error")
            .assertTextContains("消息过长，超出模型上下文容量")
        composeRule.onNodeWithTag("chat_input").assertTextContains("x".repeat(50), substring = true)
        waitForTag("chat_empty_state")
        assertTrue(runBlocking { db.messageDao().getMessages(conversationId) }.isEmpty())
    }

    @Test
    fun contextTooLongFailureDisplaysExplicitMessageOnRetry() {
        val conversationId = runBlocking {
            val id = repository.createConversation()
            db.messageDao().insert(
                MessageEntity(
                    id = 1L,
                    conversationId = id,
                    role = MessageRole.USER,
                    content = "x".repeat(1_400),
                    status = null,
                    createdAt = 1L,
                    updatedAt = 1L,
                ),
            )
            db.messageDao().insert(
                MessageEntity(
                    id = 2L,
                    conversationId = id,
                    role = MessageRole.ASSISTANT,
                    content = "",
                    status = MessageStatus.FAILED,
                    createdAt = 2L,
                    updatedAt = 2L,
                ),
            )
            id
        }
        val viewModel = ChatViewModel(repository, TestLogger)

        setContent(viewModel, conversationId)

        waitForText("生成失败，点击重试")
        composeRule.onNodeWithText("重试").performClick()
        waitForText("消息过长，超出模型上下文容量")
        assertTrue(streamClient.calls.isEmpty())
    }
}
