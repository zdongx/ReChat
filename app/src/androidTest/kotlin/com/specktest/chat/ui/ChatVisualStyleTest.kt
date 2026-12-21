package com.specktest.chat.ui

import android.content.Context
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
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
import com.specktest.chat.domain.repository.SendMessageOutcome
import com.specktest.chat.domain.repository.ManualCompactionOutcome
import com.specktest.chat.domain.models.ContextUsage
import com.specktest.chat.domain.models.Conversation
import com.specktest.chat.domain.models.Message
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.domain.repository.ChatRepository
import com.specktest.chat.ui.chat.ChatScreen
import com.specktest.chat.ui.chat.ChatViewModel
import com.specktest.chat.ui.theme.BrandPalette
import com.specktest.chat.ui.theme.ChatVisualTokens
import com.specktest.chat.ui.theme.LocalChatVisualTokens
import com.specktest.chat.ui.theme.SpeckTestTheme
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class ChatVisualStyleTest {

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

    private fun terminalFlow(channel: Channel<StreamEvent>) = flow {
        for (event in channel) {
            emit(event)
            if (event is StreamEvent.Completed || event is StreamEvent.Failed) break
        }
    }

    private fun seedConversation(
        title: String = "测试会话",
        messages: List<MessageEntity>,
    ): Pair<Long, List<Message>> = runBlocking {
        val id = repository.createConversation()
        db.conversationDao().updateTitleAndUpdatedAt(id, title, 1_000L)
        messages.forEach { db.messageDao().insert(it) }
        val stored = repository.observeMessages(id).first()
        id to stored
    }

    private fun messageEntity(
        conversationId: Long,
        role: MessageRole,
        content: String,
        status: MessageStatus?,
        order: Int,
    ) = MessageEntity(
        conversationId = conversationId,
        role = role,
        content = content,
        status = status,
        createdAt = order.toLong(),
        updatedAt = order.toLong(),
    )

    @Test
    fun userBubbleIsRightAlignedAndAiBubbleIsLeftAlignedWithinMaxWidth() {
        val conversationId = runBlocking {
            repository.createConversation().also {
                db.conversationDao().updateTitleAndUpdatedAt(it, "对齐测试", 1_000L)
            }
        }
        runBlocking {
            db.messageDao().insert(messageEntity(conversationId, MessageRole.USER, "用户消息内容", null, 1))
            db.messageDao().insert(
                messageEntity(conversationId, MessageRole.ASSISTANT, "AI 回复内容", MessageStatus.COMPLETED, 2),
            )
        }
        val messages = runBlocking { repository.observeMessages(conversationId).first() }
        val userId = messages.first { it.role == MessageRole.USER }.id
        val assistantId = messages.first { it.role == MessageRole.ASSISTANT }.id

        val viewModel = ChatViewModel(repository, TestLogger)
        composeRule.setContent {
            SpeckTestTheme {
                ChatScreen(viewModel = viewModel, conversationId = conversationId)
            }
        }

        waitForText("用户消息内容")
        waitForText("AI 回复内容")

        val listBounds = composeRule.onNodeWithTag("message_list").fetchSemanticsNode().boundsInRoot
        val userBounds = composeRule.onNodeWithTag("message_bubble_$userId").fetchSemanticsNode().boundsInRoot
        val assistantBounds = composeRule.onNodeWithTag("message_bubble_$assistantId").fetchSemanticsNode().boundsInRoot

        assertTrue("User bubble should be on the right half", userBounds.center.x > listBounds.center.x)
        assertTrue("AI bubble should be on the left half", assistantBounds.center.x < listBounds.center.x)
        assertTrue("User bubble must not overflow list right", userBounds.right <= listBounds.right + 1f)
        assertTrue("AI bubble must not overflow list left", assistantBounds.left >= listBounds.left - 1f)
        assertTrue(
            "User bubble must respect max width fraction",
            userBounds.width <= listBounds.width * 0.8f + 4f,
        )
        assertTrue(
            "AI bubble must respect max width fraction",
            assistantBounds.width <= listBounds.width * 0.8f + 4f,
        )
    }

    @Test
    fun multilineInputPreservesAllLinesAndKeepsSendEnabled() {
        val viewModel = ChatViewModel(repository, TestLogger)
        composeRule.setContent {
            SpeckTestTheme {
                ChatScreen(viewModel = viewModel, conversationId = null)
            }
        }

        waitForTag("chat_input")
        composeRule.onNodeWithTag("chat_input").performTextInput("第一行\n第二行")

        val editable = composeRule.onNodeWithTag("chat_input")
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsProperties.EditableText)
            ?.text
            ?: ""
        assertTrue("Input should preserve first line", editable.contains("第一行"))
        assertTrue("Input should preserve second line", editable.contains("第二行"))
        composeRule.onNodeWithText("发送").assertIsEnabled()
        composeRule.onNodeWithTag("chat_input").assertExists()
    }

    @Test
    fun emptyConversationShowsUnifiedEmptyState() {
        val viewModel = ChatViewModel(repository, TestLogger)
        composeRule.setContent {
            SpeckTestTheme {
                ChatScreen(viewModel = viewModel, conversationId = null)
            }
        }

        waitForTag("chat_empty_state")
        composeRule.onNodeWithText("还没有消息，输入内容开始对话").assertExists()
        composeRule.onNodeWithTag("chat_input").assertExists()
    }

    @Test
    fun loadingStateShowsProgressIndicatorAndLoadingSemantics() {
        val viewModel = ChatViewModel(NeverReadyChatRepository(), TestLogger)
        composeRule.setContent {
            SpeckTestTheme {
                ChatScreen(viewModel = viewModel, conversationId = null)
            }
        }

        waitForTag("chat_loading")
        composeRule.onNodeWithTag("chat_loading").assertExists()
    }

    @Test
    fun sendingAndStreamingStatesShowUnifiedIndicatorsAndControls() {
        val channel = Channel<StreamEvent>(Channel.UNLIMITED)
        streamClient.enqueue(terminalFlow(channel))
        val viewModel = ChatViewModel(repository, TestLogger)
        composeRule.setContent {
            SpeckTestTheme {
                ChatScreen(viewModel = viewModel, conversationId = null)
            }
        }

        waitForTag("chat_input")
        composeRule.onNodeWithTag("chat_input").performTextInput("问题一")
        composeRule.onNodeWithText("发送").performClick()

        waitForText("问题一")
        waitForText("发送中…")
        waitForTag("send_indicator")
        composeRule.onNodeWithText("停止").assertExists()

        composeRule.runOnIdle { channel.trySend(StreamEvent.Delta("回复A")) }
        waitForText("回复A")
        waitForText("生成中…")
        composeRule.onNodeWithTag("send_indicator").assertExists()
        composeRule.onNodeWithText("停止").assertExists()

        composeRule.runOnIdle { channel.trySend(StreamEvent.Delta("回复B")) }
        waitForText("回复A回复B")
        composeRule.runOnIdle { channel.trySend(StreamEvent.Completed) }
        waitForText("发送")
        composeRule.onNodeWithText("停止").assertDoesNotExist()
    }

    @Test
    fun failedStoppedInterruptedStatesShowExpectedLabelsAndOnlyLastRetryable() {
        val conversationId = runBlocking {
            repository.createConversation().also {
                db.conversationDao().updateTitleAndUpdatedAt(it, "状态测试", 1_000L)
            }
        }
        runBlocking {
            db.messageDao().insert(messageEntity(conversationId, MessageRole.USER, "问题1", null, 1))
            db.messageDao().insert(
                messageEntity(conversationId, MessageRole.ASSISTANT, "失败内容", MessageStatus.FAILED, 2),
            )
            db.messageDao().insert(messageEntity(conversationId, MessageRole.USER, "问题2", null, 3))
            db.messageDao().insert(
                messageEntity(conversationId, MessageRole.ASSISTANT, "停止内容", MessageStatus.STOPPED, 4),
            )
            db.messageDao().insert(messageEntity(conversationId, MessageRole.USER, "问题3", null, 5))
            db.messageDao().insert(
                messageEntity(conversationId, MessageRole.ASSISTANT, "中断内容", MessageStatus.INTERRUPTED, 6),
            )
        }
        val viewModel = ChatViewModel(repository, TestLogger)
        composeRule.setContent {
            SpeckTestTheme {
                ChatScreen(viewModel = viewModel, conversationId = conversationId)
            }
        }

        waitForText("失败内容")
        waitForText("停止内容")
        waitForText("中断内容")
        waitForText("生成失败，点击重试")
        waitForText("已停止")
        waitForText("生成已中断，点击重试")
        assertEquals(1, composeRule.onAllNodesWithText("重试").fetchSemanticsNodes().size)
    }

    @Test
    fun longMessagesWrapAndStayWithinListBounds() {
        val longUserText = "https://example.com/" + "a".repeat(220)
        val longAssistantText = "长回复" + "中".repeat(120)
        val conversationId = runBlocking {
            repository.createConversation().also {
                db.conversationDao().updateTitleAndUpdatedAt(it, "长消息测试", 1_000L)
            }
        }
        runBlocking {
            db.messageDao().insert(messageEntity(conversationId, MessageRole.USER, longUserText, null, 1))
            db.messageDao().insert(
                messageEntity(conversationId, MessageRole.ASSISTANT, longAssistantText, MessageStatus.COMPLETED, 2),
            )
        }
        val messages = runBlocking { repository.observeMessages(conversationId).first() }
        val userId = messages.first { it.role == MessageRole.USER }.id
        val assistantId = messages.first { it.role == MessageRole.ASSISTANT }.id

        val viewModel = ChatViewModel(repository, TestLogger)
        composeRule.setContent {
            SpeckTestTheme {
                ChatScreen(viewModel = viewModel, conversationId = conversationId)
            }
        }

        waitForText("长消息测试")
        waitForTag("message_bubble_$userId")
        val listBounds = composeRule.onNodeWithTag("message_list").fetchSemanticsNode().boundsInRoot
        val userBounds = composeRule.onNodeWithTag("message_bubble_$userId").fetchSemanticsNode().boundsInRoot
        val assistantBounds = composeRule.onNodeWithTag("message_bubble_$assistantId").fetchSemanticsNode().boundsInRoot
        assertTrue(userBounds.left >= listBounds.left - 1f)
        assertTrue(userBounds.right <= listBounds.right + 1f)
        assertTrue(assistantBounds.left >= listBounds.left - 1f)
        assertTrue(assistantBounds.right <= listBounds.right + 1f)
        assertTrue(userBounds.width <= listBounds.width * 0.8f + 4f)
        assertTrue(assistantBounds.width <= listBounds.width * 0.8f + 4f)
    }

    @Test
    fun multiTurnConversationMaintainsAlignmentAndEightDpSpacing() {
        val conversationId = runBlocking {
            repository.createConversation().also {
                db.conversationDao().updateTitleAndUpdatedAt(it, "多轮测试", 1_000L)
            }
        }
        runBlocking {
            var order = 0
            repeat(10) { turn ->
                db.messageDao().insert(
                    messageEntity(conversationId, MessageRole.USER, "用户第${turn + 1}轮", null, ++order),
                )
                db.messageDao().insert(
                    messageEntity(
                        conversationId,
                        MessageRole.ASSISTANT,
                        "AI 第${turn + 1}轮",
                        MessageStatus.COMPLETED,
                        ++order,
                    ),
                )
            }
        }
        val messages = runBlocking { repository.observeMessages(conversationId).first() }
        val viewModel = ChatViewModel(repository, TestLogger)
        composeRule.setContent {
            SpeckTestTheme {
                ChatScreen(viewModel = viewModel, conversationId = conversationId)
            }
        }

        waitForTag("message_list")
        composeRule.onNodeWithTag("message_list").performScrollToIndex(messages.lastIndex)
        waitForText("AI 第10轮")

        val density = InstrumentationRegistry.getInstrumentation()
            .targetContext.resources.displayMetrics.density
        val expectedGap = 8f * density
        val secondLastId = messages[messages.size - 2].id
        val lastId = messages.last().id
        val prevBounds = composeRule.onNodeWithTag("message_bubble_$secondLastId").fetchSemanticsNode().boundsInRoot
        val lastBounds = composeRule.onNodeWithTag("message_bubble_$lastId").fetchSemanticsNode().boundsInRoot
        val gap = lastBounds.top - prevBounds.bottom
        assertTrue(
            "Expected ~8dp ($expectedGap px) vertical gap but was $gap px",
            abs(gap - expectedGap) <= density * 1.5f,
        )
        val listBounds = composeRule.onNodeWithTag("message_list").fetchSemanticsNode().boundsInRoot
        assertTrue("User bubble in multi-turn should be right-aligned", prevBounds.center.x > listBounds.center.x)
        assertTrue("AI bubble in multi-turn should be left-aligned", lastBounds.center.x < listBounds.center.x)
    }

    @Test
    fun switchingThemeUpdatesTokensAndPreservesConversationContent() {
        val conversationId = runBlocking {
            repository.createConversation().also {
                db.conversationDao().updateTitleAndUpdatedAt(it, "主题测试", 1_000L)
            }
        }
        runBlocking {
            db.messageDao().insert(messageEntity(conversationId, MessageRole.USER, "主题消息", null, 1))
            db.messageDao().insert(
                messageEntity(conversationId, MessageRole.ASSISTANT, "主题回复", MessageStatus.COMPLETED, 2),
            )
        }
        val isDark = mutableStateOf(false)
        val captured = AtomicReference<ChatVisualTokens?>(null)
        val viewModel = ChatViewModel(repository, TestLogger)
        composeRule.setContent {
            SpeckTestTheme(darkTheme = isDark.value) {
                val currentTokens = LocalChatVisualTokens.current
                SideEffect { captured.set(currentTokens) }
                ChatScreen(viewModel = viewModel, conversationId = conversationId)
            }
        }

        waitForText("主题消息")
        composeRule.waitUntil(timeoutMillis = 5_000) { captured.get() != null }
        val lightTokens = captured.get()!!
        assertEquals(BrandPalette.light.brandStart, lightTokens.userBubbleStart)
        assertEquals(BrandPalette.light.pageBackground, lightTokens.pageBackground)
        assertEquals(BrandPalette.light.surface, lightTokens.aiBubbleContainer)

        composeRule.runOnIdle { isDark.value = true }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            captured.get()?.userBubbleStart == BrandPalette.dark.brandStart
        }
        val darkTokens = captured.get()!!
        assertEquals(BrandPalette.dark.pageBackground, darkTokens.pageBackground)
        assertEquals(BrandPalette.dark.surface, darkTokens.aiBubbleContainer)
        assertEquals(darkColorScheme().primary, darkTokens.loadingIndicator)
        assertEquals(lightColorScheme().primary.toArgb() != darkColorScheme().primary.toArgb(), true)

        composeRule.onNodeWithText("主题消息").assertExists()
        composeRule.onNodeWithText("主题回复").assertExists()
    }

    private class NeverReadyChatRepository : ChatRepository {
        override fun observeConversations(): Flow<List<Conversation>> = emptyFlow()
        override fun observeConversation(conversationId: Long): Flow<Conversation?> = flowOf(null)
        override fun observeMessages(conversationId: Long): Flow<List<Message>> = emptyFlow()
        override fun observeLastActiveConversationId(): Flow<Long?> = flowOf(null)
        override suspend fun getLastActiveConversationId(): Long? = null
        override suspend fun setLastActiveConversationId(conversationId: Long) = Unit
        override suspend fun getConversation(conversationId: Long): Conversation? = null
        override suspend fun createConversation(): Long = awaitCancellation()
        override suspend fun markGeneratingAsInterrupted(): Int = 0
        override suspend fun sendMessage(conversationId: Long, text: String): SendMessageOutcome = SendMessageOutcome.Ignored
        override fun streamAssistantReply(conversationId: Long, assistantMessageId: Long): Flow<StreamEvent> = emptyFlow()
        override suspend fun stopGeneration(
            conversationId: Long,
            assistantMessageId: Long,
            partialContent: String,
        ) = Unit
        override suspend fun retryMessage(conversationId: Long, assistantMessageId: Long): Boolean = false
        override fun observeContextUsage(conversationId: Long): Flow<ContextUsage> =
            flowOf(ContextUsage(0, false, false))
        override suspend fun compactContext(conversationId: Long): ManualCompactionOutcome =
            ManualCompactionOutcome.NothingToCompact
    }
}
