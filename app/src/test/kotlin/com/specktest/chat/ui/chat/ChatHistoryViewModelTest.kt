package com.specktest.chat.ui.chat

import com.specktest.chat.FakeChatRepository
import com.specktest.chat.MainDispatcherRule
import com.specktest.chat.NoopLogger
import com.specktest.chat.domain.StreamEvent
import com.specktest.chat.domain.models.Conversation
import com.specktest.chat.domain.models.Message
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.ContextUsage
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.domain.repository.ManualCompactionOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ChatHistoryViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun seedTwoConversations(repo: FakeChatRepository) {
        repo.addConversation(Conversation(1L, "会话A", 100L, 100L))
        repo.addConversation(Conversation(2L, "会话B", 200L, 200L))
        repo.setMessages(
            1L,
            listOf(
                Message(1L, 1L, MessageRole.USER, "A 的问题", null, 101L, 101L),
                Message(2L, 1L, MessageRole.ASSISTANT, "A 的回复", MessageStatus.COMPLETED, 101L, 101L),
            ),
        )
        repo.setMessages(
            2L,
            listOf(
                Message(3L, 2L, MessageRole.USER, "B 的问题", null, 201L, 201L),
                Message(4L, 2L, MessageRole.ASSISTANT, "B 的回复", MessageStatus.COMPLETED, 201L, 201L),
            ),
        )
    }

    private fun loadedViewModel(repo: FakeChatRepository, conversationId: Long? = null): ChatViewModel {
        val vm = ChatViewModel(repo, NoopLogger)
        vm.onIntent(ChatIntent.Load(conversationId))
        return vm
    }

    @Test
    fun `initial state has history closed and empty`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        val vm = ChatViewModel(repo, NoopLogger)

        assertFalse(vm.uiState.value.isHistoryOpen)
        assertTrue(vm.uiState.value.historyConversations.isEmpty())
    }

    @Test
    fun `history list maps observed conversations in source order`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        repo.addConversation(Conversation(1L, "旧会话", 100L, 100L))
        repo.addConversation(Conversation(2L, "新会话", 200L, 200L))
        val vm = ChatViewModel(repo, NoopLogger)

        val history = vm.uiState.value.historyConversations
        assertEquals(listOf(2L, 1L), history.map { it.id })
        assertEquals(listOf("新会话", "旧会话"), history.map { it.title })
        assertEquals(listOf(200L, 100L), history.map { it.updatedAt })
    }

    @Test
    fun `toggle and close history only change panel visibility`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        seedTwoConversations(repo)
        val vm = loadedViewModel(repo, 1L)
        vm.onIntent(ChatIntent.InputChanged("草稿"))

        val before = vm.uiState.value
        vm.onIntent(ChatIntent.ToggleHistory)
        val opened = vm.uiState.value
        assertTrue(opened.isHistoryOpen)
        assertEquals(before.conversationId, opened.conversationId)
        assertEquals(before.messages, opened.messages)
        assertEquals(before.inputText, opened.inputText)
        assertEquals(before.isGenerating, opened.isGenerating)
        assertEquals(before.historyConversations, opened.historyConversations)
        assertTrue(repo.stopCalls.isEmpty())

        vm.onIntent(ChatIntent.ToggleHistory)
        assertFalse(vm.uiState.value.isHistoryOpen)
        assertEquals("草稿", vm.uiState.value.inputText)

        vm.onIntent(ChatIntent.ToggleHistory)
        assertTrue(vm.uiState.value.isHistoryOpen)
        vm.onIntent(ChatIntent.CloseHistory)
        assertFalse(vm.uiState.value.isHistoryOpen)
        assertEquals("草稿", vm.uiState.value.inputText)
        assertEquals(before.messages, vm.uiState.value.messages)
    }

    @Test
    fun `open and close history during generation keeps generation running`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        seedTwoConversations(repo)
        val channel = Channel<StreamEvent>(Channel.UNLIMITED)
        repo.enqueueStream(channel.receiveAsFlow())
        val vm = loadedViewModel(repo, 1L)
        val beforeStreamCalls = repo.streamCalls.size
        vm.onIntent(ChatIntent.InputChanged("新问题"))
        vm.onIntent(ChatIntent.Send)
        channel.trySend(StreamEvent.Delta("半句"))
        assertTrue(vm.uiState.value.isGenerating)
        assertEquals("半句", vm.uiState.value.messages.last().content)
        assertEquals(beforeStreamCalls + 1, repo.streamCalls.size)

        vm.onIntent(ChatIntent.ToggleHistory)
        vm.onIntent(ChatIntent.CloseHistory)

        assertTrue(vm.uiState.value.isGenerating)
        assertEquals("半句", vm.uiState.value.messages.last().content)
        assertTrue(repo.stopCalls.isEmpty())
        assertEquals(beforeStreamCalls + 1, repo.streamCalls.size)
    }

    @Test
    fun `select current conversation only closes history without stopping generation`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        seedTwoConversations(repo)
        val channel = Channel<StreamEvent>(Channel.UNLIMITED)
        repo.enqueueStream(channel.receiveAsFlow())
        val vm = loadedViewModel(repo, 1L)
        vm.onIntent(ChatIntent.InputChanged("新问题"))
        vm.onIntent(ChatIntent.Send)
        channel.trySend(StreamEvent.Delta("生成中"))
        vm.onIntent(ChatIntent.ToggleHistory)
        assertTrue(vm.uiState.value.isHistoryOpen)

        vm.onIntent(ChatIntent.SelectConversation(1L))

        val state = vm.uiState.value
        assertFalse(state.isHistoryOpen)
        assertEquals(1L, state.conversationId)
        assertTrue(state.isGenerating)
        assertEquals("生成中", state.messages.last().content)
        assertTrue(repo.stopCalls.isEmpty())
        assertEquals(1L, repo.activeIdFlow.value)
    }

    @Test
    fun `select other conversation switches context clears input and persists active`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        seedTwoConversations(repo)
        val vm = loadedViewModel(repo, 1L)
        assertEquals("A 的回复", vm.uiState.value.messages.last().content)
        vm.onIntent(ChatIntent.InputChanged("A 草稿"))
        vm.onIntent(ChatIntent.ToggleHistory)

        vm.onIntent(ChatIntent.SelectConversation(2L))

        val state = vm.uiState.value
        assertFalse(state.isHistoryOpen)
        assertEquals(2L, state.conversationId)
        assertEquals("会话B", state.title)
        assertEquals(listOf("B 的问题", "B 的回复"), state.messages.map { it.content })
        assertEquals("", state.inputText)
        assertTrue(state.isLoaded)
        assertEquals(2L, repo.activeIdFlow.value)
        assertEquals(2, vm.uiState.value.historyConversations.size)
    }

    @Test
    fun `switch during generation stops original preserving partial stopped and target unaffected`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        seedTwoConversations(repo)
        val channel = Channel<StreamEvent>(Channel.UNLIMITED)
        repo.enqueueStream(channel.receiveAsFlow())
        val vm = loadedViewModel(repo, 1L)
        vm.onIntent(ChatIntent.InputChanged("新问题"))
        vm.onIntent(ChatIntent.Send)
        channel.trySend(StreamEvent.Delta("半句"))
        val assistantId = vm.uiState.value.messages.last().id
        vm.onIntent(ChatIntent.InputChanged("A 草稿"))
        vm.onIntent(ChatIntent.ToggleHistory)

        vm.onIntent(ChatIntent.SelectConversation(2L))

        val state = vm.uiState.value
        assertFalse(state.isHistoryOpen)
        assertEquals(2L, state.conversationId)
        assertEquals(listOf("B 的问题", "B 的回复"), state.messages.map { it.content })
        assertFalse(state.isGenerating)
        assertEquals("", state.inputText)
        assertEquals(2L, repo.activeIdFlow.value)
        assertEquals(1, repo.stopCalls.size)
        assertEquals(1L, repo.stopCalls.first().first)
        assertEquals(assistantId, repo.stopCalls.first().second)
        assertEquals("半句", repo.stopCalls.first().third)
        val oldAssistant = repo.messagesByConversation.value[1L]?.first { it.id == assistantId }
        assertEquals("半句", oldAssistant?.content)
        assertEquals(MessageStatus.STOPPED, oldAssistant?.status)
    }

    @Test
    fun `new conversation stops generation creates switches to empty and keeps old in history`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        seedTwoConversations(repo)
        val channel = Channel<StreamEvent>(Channel.UNLIMITED)
        repo.enqueueStream(channel.receiveAsFlow())
        val vm = loadedViewModel(repo, 1L)
        vm.onIntent(ChatIntent.InputChanged("新问题"))
        vm.onIntent(ChatIntent.Send)
        channel.trySend(StreamEvent.Delta("半句"))
        val assistantId = vm.uiState.value.messages.last().id
        vm.onIntent(ChatIntent.ToggleHistory)
        val createBefore = repo.createConversationCalls

        vm.onIntent(ChatIntent.NewConversation)

        val state = vm.uiState.value
        val newId = state.conversationId
        assertFalse(state.isHistoryOpen)
        assertTrue(newId != null && newId != 1L && newId != 2L)
        assertTrue(state.messages.isEmpty())
        assertEquals("", state.inputText)
        assertTrue(state.isLoaded)
        assertEquals(newId, repo.activeIdFlow.value)
        assertEquals(createBefore + 1, repo.createConversationCalls)
        assertEquals(1, repo.stopCalls.size)
        assertEquals(1L, repo.stopCalls.first().first)
        assertEquals(assistantId, repo.stopCalls.first().second)
        assertEquals("半句", repo.stopCalls.first().third)
        val oldAssistant = repo.messagesByConversation.value[1L]?.first { it.id == assistantId }
        assertEquals(MessageStatus.STOPPED, oldAssistant?.status)
        val historyIds = state.historyConversations.map { it.id }
        assertEquals(newId, historyIds.first())
        assertTrue(historyIds.contains(1L))
        assertTrue(historyIds.contains(2L))
    }

    @Test
    fun `repeated new conversation creates distinct conversations sequentially`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        val vm = loadedViewModel(repo, null)
        val firstId = vm.uiState.value.conversationId
        assertEquals(1, repo.createConversationCalls)

        vm.onIntent(ChatIntent.NewConversation)
        val secondId = vm.uiState.value.conversationId
        vm.onIntent(ChatIntent.NewConversation)
        val thirdId = vm.uiState.value.conversationId

        assertEquals(3, repo.createConversationCalls)
        assertEquals(3, listOf(firstId, secondId, thirdId).distinct().size)
        assertEquals(thirdId, repo.activeIdFlow.value)
        assertEquals(thirdId, vm.uiState.value.historyConversations.first().id)
        assertEquals(3, vm.uiState.value.historyConversations.size)
        assertTrue(vm.uiState.value.messages.isEmpty())
    }

    @Test
    fun `select missing conversation keeps current conversation and closes history`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        seedTwoConversations(repo)
        val vm = loadedViewModel(repo, 1L)
        vm.onIntent(ChatIntent.ToggleHistory)

        vm.onIntent(ChatIntent.SelectConversation(999L))

        val state = vm.uiState.value
        assertFalse(state.isHistoryOpen)
        assertEquals(1L, state.conversationId)
        assertEquals("会话A", state.title)
        assertEquals(listOf("A 的问题", "A 的回复"), state.messages.map { it.content })
        assertEquals(1L, repo.activeIdFlow.value)
    }

    @Test
    fun `history updates title and order when conversation changes while panel open`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        repo.addConversation(Conversation(1L, "新对话", 100L, 100L))
        val vm = loadedViewModel(repo, 1L)
        vm.onIntent(ChatIntent.ToggleHistory)
        repo.enqueueStream(flowOf(StreamEvent.Delta("回复"), StreamEvent.Completed))

        vm.onIntent(ChatIntent.InputChanged("新的标题内容"))
        vm.onIntent(ChatIntent.Send)

        val state = vm.uiState.value
        assertTrue(state.isHistoryOpen)
        assertEquals("新的标题内容", state.historyConversations.first().title)
        assertEquals(1L, state.historyConversations.first().id)
    }

    @Test
    fun `new conversation failure keeps current conversation state`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        seedTwoConversations(repo)
        val vm = loadedViewModel(repo, 1L)
        vm.onIntent(ChatIntent.InputChanged("草稿"))
        vm.onIntent(ChatIntent.ToggleHistory)
        repo.createConversationError = IllegalStateException("boom")

        vm.onIntent(ChatIntent.NewConversation)

        val state = vm.uiState.value
        assertEquals(1L, state.conversationId)
        assertEquals("会话A", state.title)
        assertEquals(listOf("A 的问题", "A 的回复"), state.messages.map { it.content })
        assertEquals("草稿", state.inputText)
        assertFalse(state.isHistoryOpen)
        assertEquals(1L, repo.activeIdFlow.value)
    }

    @Test
    fun `switch during auto compaction stops generation resets compacting and preserves partial`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        seedTwoConversations(repo)
        val channel = Channel<StreamEvent>(Channel.UNLIMITED)
        repo.enqueueStream(channel.receiveAsFlow())
        val vm = loadedViewModel(repo, 1L)
        vm.onIntent(ChatIntent.InputChanged("新问题"))
        vm.onIntent(ChatIntent.Send)
        channel.trySend(StreamEvent.Compacting)
        assertTrue(vm.uiState.value.isCompacting)
        val assistantId = vm.uiState.value.messages.last().id

        vm.onIntent(ChatIntent.SelectConversation(2L))
        runCurrent()

        val state = vm.uiState.value
        assertEquals(2L, state.conversationId)
        assertFalse(state.isCompacting)
        assertFalse(state.isGenerating)
        assertEquals(ContextStatus.NORMAL, state.context.status)
        assertEquals(1, repo.stopCalls.size)
        assertEquals(assistantId, repo.stopCalls.first().second)
        assertEquals("", repo.stopCalls.first().third)
    }

    @Test
    fun `switch during manual compaction cancels job without stop call and loads target context`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        seedTwoConversations(repo)
        repo.setContextUsage(1L, ContextUsage(usagePercent = 50, isCompacted = false, canCompact = true))
        repo.setContextUsage(2L, ContextUsage(usagePercent = 8, isCompacted = true, canCompact = false))
        val vm = loadedViewModel(repo, 1L)
        runCurrent()
        val gate = CompletableDeferred<ManualCompactionOutcome>()
        repo.compactHandler = { gate.await() }
        vm.onIntent(ChatIntent.CompactContext)
        assertTrue(vm.uiState.value.isCompacting)

        vm.onIntent(ChatIntent.SelectConversation(2L))
        runCurrent()

        val state = vm.uiState.value
        assertEquals(2L, state.conversationId)
        assertFalse(state.isCompacting)
        assertFalse(state.isGenerating)
        assertTrue(repo.stopCalls.isEmpty())
        assertEquals(ContextStatus.COMPACTED, state.context.status)
        assertEquals(8, state.context.usagePercent)
        assertFalse(state.context.canCompact)
    }

    @Test
    fun `new conversation during manual compaction resets state and starts normal context`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        seedTwoConversations(repo)
        repo.setContextUsage(1L, ContextUsage(usagePercent = 50, isCompacted = false, canCompact = true))
        val vm = loadedViewModel(repo, 1L)
        runCurrent()
        val gate = CompletableDeferred<ManualCompactionOutcome>()
        repo.compactHandler = { gate.await() }
        vm.onIntent(ChatIntent.CompactContext)
        assertTrue(vm.uiState.value.isCompacting)

        vm.onIntent(ChatIntent.NewConversation)
        runCurrent()

        val state = vm.uiState.value
        assertTrue(state.conversationId != 1L)
        assertFalse(state.isCompacting)
        assertTrue(state.messages.isEmpty())
        assertEquals(ContextStatus.NORMAL, state.context.status)
        assertEquals(0, state.context.usagePercent)
        assertFalse(state.context.canCompact)
    }

    @Test
    fun `history model maps cleaned preview and placeholder`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        repo.addConversation(
            Conversation(1L, "有摘要", 100L, 100L, lastMessagePreview = "## 标题\n**加粗** 内容"),
        )
        repo.addConversation(Conversation(2L, "无消息", 200L, 200L, lastMessagePreview = null))
        val vm = ChatViewModel(repo, NoopLogger)

        val history = vm.uiState.value.historyConversations
        assertEquals(listOf(2L, 1L), history.map { it.id })
        assertEquals("暂无消息", history.first { it.id == 2L }.preview)
        assertEquals("标题 加粗 内容", history.first { it.id == 1L }.preview)
        assertEquals(listOf("无消息", "有摘要"), history.map { it.title })
        assertEquals(listOf(200L, 100L), history.map { it.updatedAt })
    }

    @Test
    fun `history preview updates when repository emits a changed preview`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        repo.addConversation(Conversation(1L, "会话", 100L, 100L, lastMessagePreview = "旧摘要"))
        val vm = ChatViewModel(repo, NoopLogger)
        assertEquals("旧摘要", vm.uiState.value.historyConversations.single().preview)

        repo.conversationsFlow.value = listOf(
            Conversation(1L, "会话", 150L, 100L, lastMessagePreview = "新的摘要"),
        )
        assertEquals("新的摘要", vm.uiState.value.historyConversations.single().preview)
    }

    @Test
    fun `switch during streaming preserves buffered content and cancels old publish window`() =
        runTest(mainDispatcherRule.dispatcher.scheduler) {
            val repo = FakeChatRepository()
            seedTwoConversations(repo)
            val channel = Channel<StreamEvent>(Channel.UNLIMITED)
            repo.enqueueStream(channel.receiveAsFlow())
            val vm = loadedViewModel(repo, 1L)
            vm.onIntent(ChatIntent.InputChanged("新问题"))
            vm.onIntent(ChatIntent.Send)
            channel.trySend(StreamEvent.Delta("半句"))
            channel.trySend(StreamEvent.Delta("继续"))

            vm.onIntent(ChatIntent.SelectConversation(2L))
            runCurrent()

            val state = vm.uiState.value
            assertEquals(2L, state.conversationId)
            assertEquals(listOf("B 的问题", "B 的回复"), state.messages.map { it.content })
            assertEquals(1, repo.stopCalls.size)
            assertEquals("半句继续", repo.stopCalls.first().third)

            val afterSwitch = vm.uiState.value
            advanceTimeBy(500)
            runCurrent()
            assertSame(afterSwitch, vm.uiState.value)
        }

    @Test
    fun `new conversation during streaming preserves buffered content and keeps target empty`() =
        runTest(mainDispatcherRule.dispatcher.scheduler) {
            val repo = FakeChatRepository()
            seedTwoConversations(repo)
            val channel = Channel<StreamEvent>(Channel.UNLIMITED)
            repo.enqueueStream(channel.receiveAsFlow())
            val vm = loadedViewModel(repo, 1L)
            vm.onIntent(ChatIntent.InputChanged("新问题"))
            vm.onIntent(ChatIntent.Send)
            channel.trySend(StreamEvent.Delta("A"))
            channel.trySend(StreamEvent.Delta("B"))

            vm.onIntent(ChatIntent.NewConversation)
            runCurrent()

            val state = vm.uiState.value
            assertTrue(state.conversationId != 1L && state.conversationId != 2L)
            assertTrue(state.messages.isEmpty())
            assertFalse(state.isGenerating)
            assertEquals(1, repo.stopCalls.size)
            assertEquals("AB", repo.stopCalls.first().third)

            val newState = vm.uiState.value
            advanceTimeBy(500)
            runCurrent()
            assertSame(newState, vm.uiState.value)
        }

    @Test
    fun `leaving conversation during streaming preserves buffered content as stopped`() =
        runTest(mainDispatcherRule.dispatcher.scheduler) {
            val repo = FakeChatRepository()
            val vm = loadedViewModel(repo)
            val channel = Channel<StreamEvent>(Channel.UNLIMITED)
            repo.enqueueStream(channel.receiveAsFlow())
            vm.onIntent(ChatIntent.InputChanged("问题"))
            vm.onIntent(ChatIntent.Send)
            channel.trySend(StreamEvent.Delta("A"))
            channel.trySend(StreamEvent.Delta("B"))

            vm.onIntent(ChatIntent.LeaveConversation)

            val state = vm.uiState.value
            assertFalse(state.isGenerating)
            assertEquals(MessageStatus.STOPPED, state.messages[1].status)
            assertEquals("AB", state.messages[1].content)
            assertEquals("AB", repo.stopCalls.first().third)

            val stoppedState = vm.uiState.value
            advanceTimeBy(500)
            runCurrent()
            assertSame(stoppedState, vm.uiState.value)
        }
}
