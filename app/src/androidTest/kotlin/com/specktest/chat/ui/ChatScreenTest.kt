package com.specktest.chat.ui

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import com.specktest.chat.data.repository.ChatRepositoryImpl
import com.specktest.chat.data.repository.ContextSummaryGenerator
import com.specktest.chat.domain.StreamEvent
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.domain.repository.SendMessageOutcome
import com.specktest.chat.ui.chat.ChatScreen
import com.specktest.chat.ui.chat.ChatViewModel
import com.specktest.chat.ui.theme.SpeckTestTheme
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: AppDatabase
    private lateinit var streamClient: ScriptedModelStreamClient
    private lateinit var repository: ChatRepositoryImpl
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        streamClient = ScriptedModelStreamClient()
        repository = ChatRepositoryImpl(
            conversationDao = db.conversationDao(),
            messageDao = db.messageDao(),
            preferences = InMemoryPreferences(),
            modelConfig = ModelConfig("http://localhost/", "demo-model", "test-key"),
            streamClient = streamClient,
            transactionRunner = RoomTransactionRunner(db),
            logger = TestLogger,
            summaryDao = db.contextSummaryDao(),
            summaryGenerator = ContextSummaryGenerator(ScriptedModelCompletionClient()),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun terminalFlow(channel: Channel<StreamEvent>) = flow {
        for (event in channel) {
            emit(event)
            if (event is StreamEvent.Completed || event is StreamEvent.Failed) break
        }
    }

    private suspend fun send(conversationId: Long, text: String) =
        (repository.sendMessage(conversationId, text) as SendMessageOutcome.Sent).result

    private fun waitForText(text: String, timeoutMs: Long = 5_000) {
        composeRule.waitUntil(timeoutMillis = timeoutMs) {
            composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun sendShowsUserMessageIncrementalAssistantTextAndControls() {
        val channel = Channel<StreamEvent>(Channel.UNLIMITED)
        streamClient.enqueue(terminalFlow(channel))
        val viewModel = ChatViewModel(repository, TestLogger)

        composeRule.setContent {
            SpeckTestTheme {
                ChatScreen(viewModel = viewModel, conversationId = null)
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("发送").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("chat_input").performTextInput("问题一")
        composeRule.onNodeWithText("发送").performClick()

        waitForText("问题一")
        waitForText("停止")
        composeRule.onNodeWithText("发送").assertDoesNotExist()

        composeRule.runOnIdle { channel.trySend(StreamEvent.Delta("回复A")) }
        waitForText("回复A")
        composeRule.runOnIdle { channel.trySend(StreamEvent.Delta("回复B")) }
        waitForText("回复A回复B")

        composeRule.runOnIdle { channel.trySend(StreamEvent.Completed) }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("发送").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("停止").assertDoesNotExist()

        composeRule.onNodeWithText("登录").assertDoesNotExist()
        composeRule.onNodeWithText("语音").assertDoesNotExist()
        composeRule.onNodeWithText("图片").assertDoesNotExist()
    }

    @Test
    fun failedReplyShowsInlineErrorAndRetryReplacesSameBubble() {
        val conversationId = runBlocking {
            val id = repository.createConversation()
            db.messageDao().insert(
                MessageEntity(
                    conversationId = id,
                    role = MessageRole.USER,
                    content = "旧问题",
                    status = null,
                    createdAt = 1L,
                    updatedAt = 1L,
                ),
            )
            db.messageDao().insert(
                MessageEntity(
                    conversationId = id,
                    role = MessageRole.ASSISTANT,
                    content = "旧回复",
                    status = MessageStatus.FAILED,
                    createdAt = 2L,
                    updatedAt = 2L,
                ),
            )
            id
        }
        streamClient.enqueue(flowOf(StreamEvent.Delta("成功回复"), StreamEvent.Completed))
        val viewModel = ChatViewModel(repository, TestLogger)

        composeRule.setContent {
            SpeckTestTheme {
                ChatScreen(viewModel = viewModel, conversationId = conversationId)
            }
        }

        waitForText("生成失败，点击重试")
        composeRule.onNodeWithText("重试").performClick()

        waitForText("成功回复")
        composeRule.onNodeWithText("旧回复").assertDoesNotExist()
        composeRule.onNodeWithText("生成失败，点击重试").assertDoesNotExist()
    }

    @Test
    fun stoppedAndInterruptedLabelsDifferAndOnlyInterruptedCanRetry() {
        val conversationId = runBlocking {
            val id = repository.createConversation()
            db.messageDao().insert(
                MessageEntity(
                    conversationId = id,
                    role = MessageRole.USER,
                    content = "问题",
                    status = null,
                    createdAt = 1L,
                    updatedAt = 1L,
                ),
            )
            db.messageDao().insert(
                MessageEntity(
                    conversationId = id,
                    role = MessageRole.ASSISTANT,
                    content = "已保留内容",
                    status = MessageStatus.INTERRUPTED,
                    createdAt = 2L,
                    updatedAt = 2L,
                ),
            )
            id
        }
        val viewModel = ChatViewModel(repository, TestLogger)

        composeRule.setContent {
            SpeckTestTheme {
                ChatScreen(viewModel = viewModel, conversationId = conversationId)
            }
        }

        waitForText("生成已中断，点击重试")
        composeRule.onNodeWithText("重试").assertExists()
        composeRule.onNodeWithText("已停止").assertDoesNotExist()
    }

    @Test
    fun stoppedReplyShowsStoppedLabelWithoutRetry() {
        val conversationId = runBlocking {
            val id = repository.createConversation()
            db.messageDao().insert(
                MessageEntity(
                    conversationId = id,
                    role = MessageRole.USER,
                    content = "问题",
                    status = null,
                    createdAt = 1L,
                    updatedAt = 1L,
                ),
            )
            db.messageDao().insert(
                MessageEntity(
                    conversationId = id,
                    role = MessageRole.ASSISTANT,
                    content = "部分内容",
                    status = MessageStatus.STOPPED,
                    createdAt = 2L,
                    updatedAt = 2L,
                ),
            )
            id
        }
        val viewModel = ChatViewModel(repository, TestLogger)

        composeRule.setContent {
            SpeckTestTheme {
                ChatScreen(viewModel = viewModel, conversationId = conversationId)
            }
        }

        waitForText("已停止")
        composeRule.onNodeWithText("部分内容").assertExists()
        composeRule.onNodeWithText("重试").assertDoesNotExist()
    }
}
