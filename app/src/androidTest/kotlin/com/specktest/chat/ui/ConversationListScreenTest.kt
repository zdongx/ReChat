package com.specktest.chat.ui

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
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
class ConversationListScreenTest {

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
    fun showsConversationsOpensSelectedAndHasNoLoginVoiceOrImageEntries() {
        runBlocking {
            val first = repository.createConversation()
            db.conversationDao().updateTitleAndUpdatedAt(first, "旧会话", 1_000L)
            val second = repository.createConversation()
            db.conversationDao().updateTitleAndUpdatedAt(second, "新会话", 2_000L)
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
            composeRule.onAllNodesWithText("新会话").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("旧会话").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("旧会话").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) { openedId != null }
        assertEquals(1L, openedId)

        composeRule.onNodeWithText("登录").assertDoesNotExist()
        composeRule.onNodeWithText("语音").assertDoesNotExist()
        composeRule.onNodeWithText("图片").assertDoesNotExist()
    }

    @Test
    fun emptyStateOffersNewConversationAndCreatesOne() {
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

        composeRule.onNodeWithText("新建会话").assertExists()
        composeRule.onNodeWithText("新建会话").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) { openedId != null }
        assertEquals(1L, openedId)
    }
}
