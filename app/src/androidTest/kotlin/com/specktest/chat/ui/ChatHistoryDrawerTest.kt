package com.specktest.chat.ui

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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
import com.specktest.chat.domain.models.Conversation
import com.specktest.chat.domain.models.DEFAULT_CONVERSATION_TITLE
import com.specktest.chat.domain.models.Message
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.ui.chat.ChatIntent
import com.specktest.chat.ui.chat.ChatScreen
import com.specktest.chat.ui.chat.ChatViewModel
import com.specktest.chat.ui.chat.HistoryConversationUiModel
import com.specktest.chat.ui.chat.HistoryDrawer
import com.specktest.chat.ui.theme.BrandPalette
import com.specktest.chat.ui.theme.ChatVisualTokens
import com.specktest.chat.ui.theme.LocalChatVisualTokens
import com.specktest.chat.ui.theme.SpeckTestTheme
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class ChatHistoryDrawerTest {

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

    private fun waitForText(text: String, timeoutMs: Long = 5_000) {
        composeRule.waitUntil(timeoutMillis = timeoutMs) {
            composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForTag(tag: String, timeoutMs: Long = 5_000) {
        composeRule.waitUntil(timeoutMillis = timeoutMs) {
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForTagGone(tag: String, timeoutMs: Long = 5_000) {
        composeRule.waitUntil(timeoutMillis = timeoutMs) {
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty()
        }
    }

    private fun seedConversation(
        title: String,
        updatedAt: Long,
        userMessage: String? = null,
        assistantMessage: String? = null,
    ): Pair<Long, List<Message>> = runBlocking {
        val id = repository.createConversation()
        db.conversationDao().updateTitleAndUpdatedAt(id, title, updatedAt)
        var order = 0
        if (userMessage != null) {
            order++
            db.messageDao().insert(
                MessageEntity(
                    conversationId = id,
                    role = MessageRole.USER,
                    content = userMessage,
                    status = null,
                    createdAt = order.toLong(),
                    updatedAt = order.toLong(),
                ),
            )
        }
        if (assistantMessage != null) {
            order++
            db.messageDao().insert(
                MessageEntity(
                    conversationId = id,
                    role = MessageRole.ASSISTANT,
                    content = assistantMessage,
                    status = MessageStatus.COMPLETED,
                    createdAt = order.toLong(),
                    updatedAt = order.toLong(),
                ),
            )
        }
        id to repository.observeMessages(id).first()
    }

    private fun seedTwoConversations(): Pair<Long, Long> = runBlocking {
        val (a, _) = seedConversation("会话A", 100L, "A 的问题", "A 的回复")
        val (b, _) = seedConversation("会话B", 200L, "B 的问题", "B 的回复")
        a to b
    }

    @Test
    fun historyButtonOpensPanelShowsOrderedListCurrentBadgeAndClosesPreservingState() {
        val (convA, convB) = seedTwoConversations()
        val viewModel = ChatViewModel(repository, TestLogger)
        composeRule.setContent {
            SpeckTestTheme {
                ChatScreen(viewModel = viewModel, conversationId = convA)
            }
        }

        waitForText("A 的问题")
        waitForTag("chat_input")
        composeRule.onNodeWithTag("chat_input").performTextInput("草稿")
        composeRule.onNodeWithTag("history_button").assert(
            hasText("历史会话"),
        )
        composeRule.onNodeWithTag("history_button").performClick()

        waitForTag("history_panel")
        waitForTag("history_item_$convB")
        waitForTag("history_item_$convA")
        composeRule.onNodeWithTag("history_item_$convA", useUnmergedTree = true).assert(
            hasAnyDescendant(hasTestTag("history_current_badge")),
        )
        composeRule.onNodeWithText("返回").assertDoesNotExist()

        val bBounds = composeRule.onNodeWithTag("history_item_$convB").fetchSemanticsNode().boundsInRoot
        val aBounds = composeRule.onNodeWithTag("history_item_$convA").fetchSemanticsNode().boundsInRoot
        assertTrue("Newer conversation should be listed above older", bBounds.top < aBounds.top)

        composeRule.onNodeWithTag("history_button").performClick()
        waitForTagGone("history_panel")
        composeRule.onNodeWithText("A 的回复").assertExists()
        val draft = composeRule.onNodeWithTag("chat_input")
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsProperties.EditableText)
            ?.text
            ?: ""
        assertEquals("草稿", draft)
    }

    @Test
    fun historyPanelClosesViaCloseButtonAndScrim() {
        val (convA, _) = seedTwoConversations()
        val viewModel = ChatViewModel(repository, TestLogger)
        composeRule.setContent {
            SpeckTestTheme {
                ChatScreen(viewModel = viewModel, conversationId = convA)
            }
        }

        waitForText("A 的回复")
        composeRule.onNodeWithTag("chat_input").performTextInput("输入保留")
        composeRule.onNodeWithTag("history_button").performClick()
        waitForTag("history_panel")
        composeRule.onNodeWithTag("history_panel_close").performClick()
        waitForTagGone("history_panel")
        composeRule.onNodeWithText("A 的回复").assertExists()

        composeRule.onNodeWithTag("history_button").performClick()
        waitForTag("history_panel")
        composeRule.onNodeWithTag("history_scrim").performTouchInput {
            click(Offset(width * 0.95f, height * 0.5f))
        }
        waitForTagGone("history_panel")
        composeRule.onNodeWithText("A 的回复").assertExists()
        val draft = composeRule.onNodeWithTag("chat_input")
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsProperties.EditableText)
            ?.text
            ?: ""
        assertEquals("输入保留", draft)
    }

    @Test
    fun emptyHistoryDrawerShowsEmptyStateAndCloseCallback() {
        var closed = false
        composeRule.setContent {
            SpeckTestTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    HistoryDrawer(
                        conversations = emptyList(),
                        currentConversationId = null,
                        tokens = LocalChatVisualTokens.current,
                        onSelectConversation = {},
                        onClose = { closed = true },
                    )
                }
            }
        }

        waitForTag("history_empty_state")
        composeRule.onNodeWithText("还没有历史会话").assertExists()
        composeRule.onNodeWithTag("history_panel_close").performClick()
        assertTrue(closed)
    }

    @Test
    fun selectingOtherConversationSwitchesInPageAndClosesPanel() {
        val (convA, convB) = seedTwoConversations()
        val viewModel = ChatViewModel(repository, TestLogger)
        composeRule.setContent {
            SpeckTestTheme {
                ChatScreen(viewModel = viewModel, conversationId = convA)
            }
        }

        waitForText("A 的回复")
        composeRule.onNodeWithTag("chat_input").performTextInput("A 草稿")
        composeRule.onNodeWithTag("history_button").performClick()
        waitForTag("history_item_$convB")
        composeRule.onNodeWithTag("history_item_$convB").performClick()

        waitForTagGone("history_panel")
        waitForText("B 的问题")
        waitForText("B 的回复")
        composeRule.onNodeWithText("A 的回复").assertDoesNotExist()
        composeRule.onNodeWithTag("history_button").assertExists()
        assertEquals(convB, viewModel.uiState.value.conversationId)
        assertEquals("", viewModel.uiState.value.inputText)
    }

    @Test
    fun selectingCurrentConversationClosesPanelWithoutResettingMessages() {
        val (convA, _) = seedTwoConversations()
        val viewModel = ChatViewModel(repository, TestLogger)
        composeRule.setContent {
            SpeckTestTheme {
                ChatScreen(viewModel = viewModel, conversationId = convA)
            }
        }

        waitForText("A 的回复")
        composeRule.onNodeWithTag("history_button").performClick()
        waitForTag("history_item_$convA")
        composeRule.onNodeWithTag("history_item_$convA").performClick()

        waitForTagGone("history_panel")
        composeRule.onNodeWithText("A 的回复").assertExists()
        assertEquals(convA, viewModel.uiState.value.conversationId)
    }

    @Test
    fun openingAndClosingPanelDuringStreamingKeepsGenerationRunning() {
        val (convA, _) = seedTwoConversations()
        val channel = Channel<StreamEvent>(Channel.UNLIMITED)
        streamClient.enqueue(channel.receiveAsFlow())
        val viewModel = ChatViewModel(repository, TestLogger)
        composeRule.setContent {
            SpeckTestTheme {
                ChatScreen(viewModel = viewModel, conversationId = convA)
            }
        }

        waitForTag("chat_input")
        composeRule.onNodeWithTag("chat_input").performTextInput("新问题")
        composeRule.onNodeWithText("发送").performClick()
        waitForText("发送中…")
        composeRule.runOnIdle { channel.trySend(StreamEvent.Delta("半句")) }
        waitForText("半句")

        composeRule.onNodeWithTag("history_button").performClick()
        waitForTag("history_panel")
        composeRule.runOnIdle { channel.trySend(StreamEvent.Delta("继续")) }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            viewModel.uiState.value.messages.lastOrNull()?.content == "半句继续"
        }
        assertTrue(viewModel.uiState.value.isGenerating)

        composeRule.onNodeWithTag("history_panel_close").performClick()
        waitForTagGone("history_panel")
        composeRule.runOnIdle { channel.trySend(StreamEvent.Completed) }
        waitForText("发送")
        composeRule.onNodeWithText("半句继续").assertExists()
    }

    @Test
    fun switchingDuringStreamingStopsOriginalWithPartialStoppedAndLoadsTarget() {
        val (convA, convB) = seedTwoConversations()
        val channel = Channel<StreamEvent>(Channel.UNLIMITED)
        streamClient.enqueue(channel.receiveAsFlow())
        val viewModel = ChatViewModel(repository, TestLogger)
        composeRule.setContent {
            SpeckTestTheme {
                ChatScreen(viewModel = viewModel, conversationId = convA)
            }
        }

        waitForTag("chat_input")
        composeRule.onNodeWithTag("chat_input").performTextInput("新问题")
        composeRule.onNodeWithText("发送").performClick()
        waitForText("发送中…")
        composeRule.runOnIdle { channel.trySend(StreamEvent.Delta("半句")) }
        waitForText("半句")

        composeRule.onNodeWithTag("history_button").performClick()
        waitForTag("history_item_$convB")
        composeRule.onNodeWithTag("history_item_$convB").performClick()

        waitForTagGone("history_panel")
        waitForText("B 的回复")
        assertEquals(convB, viewModel.uiState.value.conversationId)

        composeRule.onNodeWithTag("history_button").performClick()
        waitForTag("history_item_$convA")
        composeRule.onNodeWithTag("history_item_$convA").performClick()
        waitForTagGone("history_panel")
        waitForText("半句", timeoutMs = 10_000)
        waitForText("已停止", timeoutMs = 10_000)
    }

    @Test
    fun newConversationButtonCreatesAndSwitchesToEmptyChatAndUpdatesHistory() {
        val (convA, convB) = seedTwoConversations()
        val viewModel = ChatViewModel(repository, TestLogger)
        composeRule.setContent {
            SpeckTestTheme {
                ChatScreen(viewModel = viewModel, conversationId = convA)
            }
        }

        waitForText("A 的回复")
        composeRule.onNodeWithTag("new_conversation_button").assertExists()
        composeRule.onNodeWithTag("new_conversation_button").performClick()
        waitForTag("chat_empty_state")
        waitForText("还没有消息，输入内容开始对话")

        val firstNewId = viewModel.uiState.value.conversationId
        assertTrue(firstNewId != null && firstNewId != convA && firstNewId != convB)
        assertTrue(viewModel.uiState.value.messages.isEmpty())

        composeRule.onNodeWithTag("history_button").performClick()
        waitForTag("history_item_$firstNewId")
        waitForTag("history_item_$convA")
        composeRule.onNodeWithTag("history_item_$firstNewId", useUnmergedTree = true).assert(
            hasAnyDescendant(hasTestTag("history_current_badge")),
        )

        composeRule.onNodeWithTag("new_conversation_button").performClick()
        waitForTagGone("history_panel")
        waitForTag("chat_empty_state")
        val secondNewId = viewModel.uiState.value.conversationId
        assertTrue(secondNewId != null && secondNewId != firstNewId)

        composeRule.onNodeWithTag("new_conversation_button").performClick()
        waitForTag("chat_empty_state")
        val thirdNewId = viewModel.uiState.value.conversationId
        assertEquals(3, setOf(convA, convB, firstNewId, secondNewId, thirdNewId).size)
    }

    @Test
    fun twentyConversationsLongTitlesScrollAndStayWithinScreen() {
        val created = runBlocking {
            val ids = mutableListOf<Long>()
            repeat(21) { index ->
                val id = repository.createConversation()
                val title = if (index == 0) {
                    "这是一个非常非常长的会话标题用于验证单行省略和滚动列表的边界展示效果"
                } else {
                    "历史会话 ${index + 1}"
                }
                db.conversationDao().updateTitleAndUpdatedAt(id, title, 1_000L + index)
                ids += id
            }
            ids
        }
        val currentId = created.last()
        val viewModel = ChatViewModel(repository, TestLogger)
        composeRule.setContent {
            SpeckTestTheme {
                ChatScreen(viewModel = viewModel, conversationId = currentId)
            }
        }

        waitForTag("history_button")
        composeRule.onNodeWithTag("history_button").performClick()
        waitForTag("history_list")
        composeRule.onNodeWithTag("history_list").performScrollToIndex(20)
        waitForTag("history_item_${created.first()}")

        val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val itemBounds = composeRule.onNodeWithTag("history_item_${created.first()}")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(itemBounds.left >= rootBounds.left - 1f)
        assertTrue(itemBounds.right <= rootBounds.right + 1f)
    }

    @Test
    fun switchingThemeUpdatesTokensWhileHistoryPanelRemainsOpen() {
        val (convA, _) = seedTwoConversations()
        val isDark = mutableStateOf(false)
        val captured = AtomicReference<ChatVisualTokens?>(null)
        val viewModel = ChatViewModel(repository, TestLogger)
        composeRule.setContent {
            SpeckTestTheme(darkTheme = isDark.value) {
                val current = LocalChatVisualTokens.current
                SideEffect { captured.set(current) }
                ChatScreen(viewModel = viewModel, conversationId = convA)
            }
        }

        waitForTag("history_button")
        composeRule.onNodeWithTag("history_button").performClick()
        waitForTag("history_panel")
        composeRule.waitUntil(5_000) { captured.get() != null }
        assertEquals(BrandPalette.light.brandStart, captured.get()!!.userBubbleStart)

        composeRule.runOnIdle { isDark.value = true }
        composeRule.waitUntil(5_000) {
            captured.get()?.userBubbleStart == BrandPalette.dark.brandStart
        }
        composeRule.onNodeWithTag("history_panel").assertExists()
        composeRule.onNodeWithTag("history_item_$convA").assertExists()
        composeRule.onNodeWithText("A 的回复").assertExists()
    }

    @Test
    fun dynamicFontScaleTwoHundredPercentKeepsButtonsAndPanelUsable() {
        val (convA, _) = seedTwoConversations()
        val viewModel = ChatViewModel(repository, TestLogger)
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 2f),
            ) {
                SpeckTestTheme {
                    ChatScreen(viewModel = viewModel, conversationId = convA)
                }
            }
        }

        waitForTag("history_button")
        val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val historyButtonBounds = composeRule.onNodeWithTag("history_button").fetchSemanticsNode().boundsInRoot
        val newButtonBounds = composeRule.onNodeWithTag("new_conversation_button").fetchSemanticsNode().boundsInRoot
        assertTrue(historyButtonBounds.left >= rootBounds.left - 1f)
        assertTrue(newButtonBounds.right <= rootBounds.right + 1f)

        composeRule.onNodeWithTag("history_button").performClick()
        waitForTag("history_panel")
        waitForTag("history_item_$convA")
        composeRule.onNodeWithTag("history_panel_close").assertExists()
        composeRule.onNodeWithTag("history_panel_close").performClick()
        waitForTagGone("history_panel")
        composeRule.onNodeWithTag("history_button").assertExists()
    }

    @Test
    fun historyPanelUpdatesLiveWhenTitleChangesWhileOpen() {
        val (convA, _) = seedTwoConversations()
        runBlocking {
            db.conversationDao().updateTitleAndUpdatedAt(convA, DEFAULT_CONVERSATION_TITLE, 100L)
        }
        val viewModel = ChatViewModel(repository, TestLogger)
        composeRule.setContent {
            SpeckTestTheme {
                ChatScreen(viewModel = viewModel, conversationId = convA)
            }
        }

        waitForTag("history_button")
        composeRule.onNodeWithTag("history_button").performClick()
        waitForTag("history_panel")

        composeRule.runOnIdle {
            viewModel.onIntent(ChatIntent.InputChanged("更新标题的测试消息"))
            viewModel.onIntent(ChatIntent.Send)
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("history_item_$convA")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag("history_item_$convA", useUnmergedTree = true).assert(
            hasAnyDescendant(hasText("更新标题的测试消息")),
        )
    }
}
