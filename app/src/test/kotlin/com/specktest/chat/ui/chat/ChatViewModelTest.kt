package com.specktest.chat.ui.chat

import com.specktest.chat.FakeChatRepository
import com.specktest.chat.MainDispatcherRule
import com.specktest.chat.NoopLogger
import com.specktest.chat.domain.StreamEvent
import com.specktest.chat.domain.StreamFailure
import com.specktest.chat.domain.models.Conversation
import com.specktest.chat.domain.models.Message
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ChatViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun loadedViewModel(repo: FakeChatRepository): ChatViewModel {
        val vm = ChatViewModel(repo, NoopLogger)
        vm.onIntent(ChatIntent.Load(null))
        return vm
    }

    private fun terminalChannelFlow(channel: Channel<StreamEvent>) = kotlinx.coroutines.flow.flow {
        for (event in channel) {
            emit(event)
            if (event is StreamEvent.Completed || event is StreamEvent.Failed) break
        }
    }

    private fun startStreaming(vm: ChatViewModel, repo: FakeChatRepository): Channel<StreamEvent> {
        val channel = Channel<StreamEvent>(Channel.UNLIMITED)
        repo.enqueueStream(terminalChannelFlow(channel))
        vm.onIntent(ChatIntent.InputChanged("你好"))
        vm.onIntent(ChatIntent.Send)
        return channel
    }

    @Test
    fun `load creates conversation when id is null and input enables send`() = runTest {
        val repo = FakeChatRepository()
        val vm = loadedViewModel(repo)

        assertTrue(vm.uiState.value.isLoaded)
        assertEquals(1L, vm.uiState.value.conversationId)
        assertEquals(1L, repo.activeIdFlow.value)
        assertEquals(1, repo.createConversationCalls)
        assertFalse(vm.uiState.value.canSend)

        vm.onIntent(ChatIntent.InputChanged("hello"))
        assertTrue(vm.uiState.value.canSend)
    }

    @Test
    fun `blank input is never sent and input is preserved`() = runTest {
        val repo = FakeChatRepository()
        val vm = loadedViewModel(repo)

        vm.onIntent(ChatIntent.InputChanged("   "))
        vm.onIntent(ChatIntent.Send)

        assertEquals(0, repo.sendCalls)
        assertTrue(vm.uiState.value.messages.isEmpty())
        assertEquals("   ", vm.uiState.value.inputText)
        assertFalse(vm.uiState.value.canSend)
    }

    @Test
    fun `send clears input shows user message immediately and appends deltas in order`() = runTest {
        val repo = FakeChatRepository()
        val vm = loadedViewModel(repo)
        val channel = startStreaming(vm, repo)

        val generatingState = vm.uiState.value
        assertEquals("", generatingState.inputText)
        assertEquals(2, generatingState.messages.size)
        assertEquals(MessageRole.USER, generatingState.messages[0].role)
        assertEquals("你好", generatingState.messages[0].content)
        assertEquals(MessageRole.ASSISTANT, generatingState.messages[1].role)
        assertEquals(MessageStatus.GENERATING, generatingState.messages[1].status)
        assertTrue(generatingState.isGenerating)
        assertFalse(generatingState.canSend)
        assertEquals(listOf(1L to "你好"), repo.sentMessages)

        vm.onIntent(ChatIntent.InputChanged("下一条"))
        assertEquals("下一条", vm.uiState.value.inputText)
        assertFalse(vm.uiState.value.canSend)

        channel.trySend(StreamEvent.Delta("你"))
        channel.trySend(StreamEvent.Delta("好"))
        assertEquals("你好", vm.uiState.value.messages[1].content)

        channel.trySend(StreamEvent.Completed)
        val finished = vm.uiState.value
        assertEquals(MessageStatus.COMPLETED, finished.messages[1].status)
        assertEquals("你好", finished.messages[1].content)
        assertFalse(finished.isGenerating)
        assertTrue(finished.canSend)
    }

    @Test
    fun `twenty streaming chunks are appended exactly once in order`() = runTest {
        val repo = FakeChatRepository()
        val vm = loadedViewModel(repo)
        val channel = startStreaming(vm, repo)

        val expected = buildString {
            for (i in 1..20) {
                append("chunk-$i ")
            }
        }
        for (i in 1..20) {
            channel.trySend(StreamEvent.Delta("chunk-$i "))
        }
        channel.trySend(StreamEvent.Completed)

        val assistant = vm.uiState.value.messages.last()
        assertEquals(expected, assistant.content)
        assertEquals(MessageStatus.COMPLETED, assistant.status)
        assertFalse(vm.uiState.value.isGenerating)
    }

    @Test
    fun `stop generation keeps partial content as STOPPED and allows sending again`() = runTest {
        val repo = FakeChatRepository()
        val vm = loadedViewModel(repo)
        val channel = startStreaming(vm, repo)
        channel.trySend(StreamEvent.Delta("部分"))
        assertEquals("部分", vm.uiState.value.messages[1].content)

        vm.onIntent(ChatIntent.StopGeneration)

        val stoppedState = vm.uiState.value
        assertFalse(stoppedState.isGenerating)
        assertEquals(MessageStatus.STOPPED, stoppedState.messages[1].status)
        assertEquals("部分", stoppedState.messages[1].content)
        assertFalse(stoppedState.messages[1].canRetry)
        assertEquals(1, repo.stopCalls.size)
        assertEquals("部分", repo.stopCalls.first().third)

        vm.onIntent(ChatIntent.InputChanged("next"))
        assertTrue(vm.uiState.value.canSend)
        vm.onIntent(ChatIntent.Send)
        assertEquals(2, repo.sendCalls)
        assertEquals("next", repo.sentMessages.last().second)
    }

    @Test
    fun `stop before any content deletes the empty assistant placeholder`() = runTest {
        val repo = FakeChatRepository()
        val vm = loadedViewModel(repo)
        startStreaming(vm, repo)

        vm.onIntent(ChatIntent.StopGeneration)

        val state = vm.uiState.value
        assertFalse(state.isGenerating)
        assertEquals(1, state.messages.size)
        assertEquals(MessageRole.USER, state.messages[0].role)
        assertEquals("", repo.stopCalls.first().third)
    }

    @Test
    fun `failure shows FAILED state with retry and retry replaces same message`() = runTest {
        val repo = FakeChatRepository()
        repo.enqueueStream(
            flowOf(
                StreamEvent.Delta("旧"),
                StreamEvent.Failed(StreamFailure.NetworkUnavailable),
            ),
        )
        val vm = loadedViewModel(repo)
        vm.onIntent(ChatIntent.InputChanged("问题"))
        vm.onIntent(ChatIntent.Send)

        val failed = vm.uiState.value
        val assistantId = failed.messages[1].id
        assertEquals(MessageStatus.FAILED, failed.messages[1].status)
        assertEquals("旧", failed.messages[1].content)
        assertTrue(failed.messages[1].canRetry)
        assertFalse(failed.isGenerating)

        repo.enqueueStream(
            flowOf(
                StreamEvent.Delta("新"),
                StreamEvent.Completed,
            ),
        )
        vm.onIntent(ChatIntent.Retry(assistantId))

        val recovered = vm.uiState.value
        assertEquals(2, recovered.messages.size)
        assertEquals(assistantId, recovered.messages[1].id)
        assertEquals("新", recovered.messages[1].content)
        assertEquals(MessageStatus.COMPLETED, recovered.messages[1].status)
        assertFalse(recovered.messages[1].canRetry)
        assertEquals(listOf(1L to assistantId), repo.retryCalls)
    }

    @Test
    fun `retry ignores non-last or non-retryable messages and duplicate retries`() = runTest {
        val repo = FakeChatRepository()
        val channel = Channel<StreamEvent>(Channel.UNLIMITED)
        repo.enqueueStream(flowOf(StreamEvent.Failed(StreamFailure.StreamError)))
        val vm = loadedViewModel(repo)
        vm.onIntent(ChatIntent.InputChanged("问题"))
        vm.onIntent(ChatIntent.Send)
        val failedId = vm.uiState.value.messages[1].id
        assertEquals(MessageStatus.FAILED, vm.uiState.value.messages[1].status)

        // Non-existent / wrong id is ignored.
        vm.onIntent(ChatIntent.Retry(failedId + 99))
        assertTrue(repo.retryCalls.isEmpty())

        // Start a retry whose stream stays open; a second retry must be ignored.
        repo.enqueueStream(terminalChannelFlow(channel))
        vm.onIntent(ChatIntent.Retry(failedId))
        vm.onIntent(ChatIntent.Retry(failedId))
        assertEquals(1, repo.retryCalls.size)

        // Sending while retrying is ignored and keeps the typed input.
        vm.onIntent(ChatIntent.InputChanged("更多"))
        vm.onIntent(ChatIntent.Send)
        assertEquals(1, repo.sendCalls)
        assertEquals("更多", vm.uiState.value.inputText)
        assertTrue(vm.uiState.value.isGenerating)

        channel.trySend(StreamEvent.Completed)
        assertFalse(vm.uiState.value.isGenerating)

        // Completed messages are not retryable.
        vm.onIntent(ChatIntent.Retry(failedId))
        assertEquals(1, repo.retryCalls.size)
    }

    @Test
    fun `interrupted message is retryable and retry streams into the same bubble`() = runTest {
        val repo = FakeChatRepository()
        repo.addConversation(Conversation(5L, "旧会话", 1_000L, 1_000L))
        repo.setMessages(
            5L,
            listOf(
                Message(1L, 5L, MessageRole.USER, "旧问题", null, 1_000L, 1_000L),
                Message(2L, 5L, MessageRole.ASSISTANT, "旧回复", MessageStatus.INTERRUPTED, 1_000L, 1_000L),
            ),
        )
        val vm = ChatViewModel(repo, NoopLogger)
        vm.onIntent(ChatIntent.Load(5L))

        val loaded = vm.uiState.value
        assertEquals(5L, loaded.conversationId)
        assertEquals("旧会话", loaded.title)
        assertTrue(loaded.messages[1].canRetry)

        repo.enqueueStream(flowOf(StreamEvent.Delta("恢复"), StreamEvent.Completed))
        vm.onIntent(ChatIntent.Retry(2L))

        val result = vm.uiState.value
        assertEquals(2, result.messages.size)
        assertEquals(2L, result.messages[1].id)
        assertEquals("恢复", result.messages[1].content)
        assertEquals(MessageStatus.COMPLETED, result.messages[1].status)
    }

    @Test
    fun `leaving during generation stops original reply as STOPPED`() = runTest {
        val repo = FakeChatRepository()
        val vm = loadedViewModel(repo)
        val channel = startStreaming(vm, repo)
        channel.trySend(StreamEvent.Delta("半句"))

        vm.onIntent(ChatIntent.LeaveConversation)

        val state = vm.uiState.value
        assertFalse(state.isGenerating)
        assertEquals(MessageStatus.STOPPED, state.messages[1].status)
        assertEquals("半句", state.messages[1].content)
        assertEquals(1, repo.stopCalls.size)
        assertEquals("半句", repo.stopCalls.first().third)
    }
}
