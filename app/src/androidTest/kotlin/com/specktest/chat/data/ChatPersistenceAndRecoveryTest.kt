package com.specktest.chat.data

import android.content.Context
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
import com.specktest.chat.data.prefs.AppPreferencesDataStore
import com.specktest.chat.data.repository.ChatRepositoryImpl
import com.specktest.chat.data.repository.ContextSummaryGenerator
import com.specktest.chat.domain.StreamEvent
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.domain.repository.SendMessageOutcome
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatPersistenceAndRecoveryTest {

    private lateinit var db: AppDatabase
    private lateinit var preferences: InMemoryPreferences
    private lateinit var streamClient: ScriptedModelStreamClient
    private lateinit var repository: ChatRepositoryImpl
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        preferences = InMemoryPreferences()
        streamClient = ScriptedModelStreamClient()
        repository = createRepository()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun send(conversationId: Long, text: String) =
        (repository.sendMessage(conversationId, text) as SendMessageOutcome.Sent).result

    private fun createRepository(): ChatRepositoryImpl = ChatRepositoryImpl(
        conversationDao = db.conversationDao(),
        messageDao = db.messageDao(),
        preferences = preferences,
        modelConfig = ModelConfig("http://localhost/", "demo-model", "test-key"),
        streamClient = streamClient,
        transactionRunner = RoomTransactionRunner(db),
        logger = TestLogger,
        summaryDao = db.contextSummaryDao(),
        summaryGenerator = ContextSummaryGenerator(ScriptedModelCompletionClient()),
    )

    @Test
    fun messagesAndConversationsRestoreAfterRepositoryRecreation() = runBlocking {
        val id = repository.createConversation()
        streamClient.enqueue(flowOf(StreamEvent.Delta("回复"), StreamEvent.Completed))
        val first = send(id, "问题")
        repository.streamAssistantReply(id, first.assistantMessage.id).toList()

        val second = send(id, "再问")
        repository.stopGeneration(id, second.assistantMessage.id, "部分")

        val reloaded = createRepository()
        val messages = reloaded.observeMessages(id).first()
        assertEquals(4, messages.size)
        assertEquals("问题", messages[0].content)
        assertEquals(MessageRole.USER, messages[0].role)
        assertEquals("回复", messages[1].content)
        assertEquals(MessageStatus.COMPLETED, messages[1].status)
        assertEquals("再问", messages[2].content)
        assertEquals("部分", messages[3].content)
        assertEquals(MessageStatus.STOPPED, messages[3].status)
        assertEquals("问题", reloaded.observeConversations().first().first().title)
    }

    @Test
    fun startupRecoveryMarksGeneratingAsInterruptedAndAllowsRetry() = runBlocking {
        val id = repository.createConversation()
        val started = send(id, "你好")

        val reloaded = createRepository()
        assertEquals(1, reloaded.markGeneratingAsInterrupted())
        val afterRecovery = reloaded.observeMessages(id).first()
        assertEquals(MessageStatus.INTERRUPTED, afterRecovery[1].status)
        assertTrue(afterRecovery[1].status!!.isRetryable)

        streamClient.enqueue(flowOf(StreamEvent.Delta("新回复"), StreamEvent.Completed))
        assertTrue(reloaded.retryMessage(id, started.assistantMessage.id))
        reloaded.streamAssistantReply(id, started.assistantMessage.id).toList()

        val afterRetry = reloaded.observeMessages(id).first()
        assertEquals(2, afterRetry.size)
        assertEquals("新回复", afterRetry[1].content)
        assertEquals(MessageStatus.COMPLETED, afterRetry[1].status)
    }

    @Test
    fun dataStoreRestoresLastActiveConversationId() = runBlocking {
        val id = 4242L
        AppPreferencesDataStore(context).setLastActiveConversationId(id)
        val reloaded = AppPreferencesDataStore(ApplicationProvider.getApplicationContext())
        assertEquals(id, reloaded.lastActiveConversationId.first())
    }

    @Test
    fun allMessageRolesAndStatusesRoundTripThroughRoom() = runBlocking {
        val id = repository.createConversation()
        val statuses = listOf(
            null,
            MessageStatus.GENERATING,
            MessageStatus.COMPLETED,
            MessageStatus.STOPPED,
            MessageStatus.FAILED,
            MessageStatus.INTERRUPTED,
        )
        statuses.forEachIndexed { index, status ->
            db.messageDao().insert(
                MessageEntity(
                    conversationId = id,
                    role = if (index == 0) MessageRole.USER else MessageRole.ASSISTANT,
                    content = "content-$index",
                    status = status,
                    createdAt = 1_000L + index,
                    updatedAt = 1_000L + index,
                ),
            )
        }
        val reloaded = createRepository()
        val messages = reloaded.observeMessages(id).first()
        assertEquals(statuses.size, messages.size)
        assertEquals(MessageRole.USER, messages[0].role)
        assertEquals(statuses, messages.map { it.status })
        assertEquals((0 until statuses.size).map { "content-$it" }, messages.map { it.content })
        assertNotNull(messages.first().id)
    }
}
