package com.specktest.chat.ui

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import com.specktest.chat.data.repository.ChatRepositoryImpl
import com.specktest.chat.data.repository.ContextSummaryGenerator
import com.specktest.chat.ui.conversations.ConversationListScreen
import com.specktest.chat.ui.conversations.ConversationListViewModel
import com.specktest.chat.ui.theme.SpeckTestTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ConversationListVisualTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: AppDatabase
    private lateinit var repository: ChatRepositoryImpl
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ChatRepositoryImpl(
            conversationDao = db.conversationDao(),
            messageDao = db.messageDao(),
            preferences = InMemoryPreferences(),
            modelConfig = ModelConfig("http://localhost/", "demo-model", "test-key"),
            streamClient = ScriptedModelStreamClient(),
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

    @Test
    fun emptyListShowsSharedEmptyStateAndNewConversationAction() {
        val viewModel = ConversationListViewModel(repository, TestLogger)
        var openedId: Long? = null
        composeRule.setContent {
            SpeckTestTheme {
                ConversationListScreen(
                    viewModel = viewModel,
                    onOpenConversation = { openedId = it },
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("还没有会话，点击“新建会话”开始对话").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("conversation_empty_state").assertExists()
        composeRule.onNodeWithText("还没有会话，点击“新建会话”开始对话").assertExists()
        composeRule.onNodeWithTag("new_conversation_button").assertExists()
        composeRule.onNodeWithText("登录").assertDoesNotExist()
        composeRule.onNodeWithText("语音").assertDoesNotExist()
        composeRule.onNodeWithText("图片").assertDoesNotExist()

        composeRule.onNodeWithTag("new_conversation_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) { openedId != null }
        assertEquals(1L, openedId)
    }

    @Test
    fun populatedListOpensSelectedConversationAndKeepsExistingCopy() {
        runBlocking {
            val first = repository.createConversation()
            db.conversationDao().updateTitleAndUpdatedAt(first, "旧会话", 1_000L)
            val second = repository.createConversation()
            db.conversationDao().updateTitleAndUpdatedAt(second, "这是一个很长的会话标题用来验证单行显示效果", 2_000L)
        }
        val viewModel = ConversationListViewModel(repository, TestLogger)
        var openedId: Long? = null
        composeRule.setContent {
            SpeckTestTheme {
                ConversationListScreen(
                    viewModel = viewModel,
                    onOpenConversation = { openedId = it },
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("旧会话").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("这是一个很长的会话标题用来验证单行显示效果")
                    .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("new_conversation_button").assertExists()
        composeRule.onNodeWithText("旧会话").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) { openedId != null }
        assertEquals(1L, openedId)

        composeRule.onNodeWithText("登录").assertDoesNotExist()
        composeRule.onNodeWithText("语音").assertDoesNotExist()
        composeRule.onNodeWithText("图片").assertDoesNotExist()
    }
}
