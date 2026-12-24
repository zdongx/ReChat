package com.specktest.chat.ui.chat

import com.specktest.chat.FakeChatRepository
import com.specktest.chat.MainDispatcherRule
import com.specktest.chat.NoopLogger
import com.specktest.chat.RecordingLogger
import com.specktest.chat.domain.StreamEvent
import com.specktest.chat.domain.StreamFailure
import com.specktest.chat.domain.models.Conversation
import com.specktest.chat.domain.models.Message
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.ContextUsage
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.domain.models.ToolInvocation
import com.specktest.chat.domain.models.ToolInvocationStatus
import com.specktest.chat.domain.repository.ManualCompactionOutcome
import com.specktest.chat.domain.repository.SendMessageOutcome
import com.specktest.chat.domain.tasks.TaskPlan
import com.specktest.chat.domain.tasks.TaskPlanStatus
import com.specktest.chat.domain.tasks.TaskStatus
import com.specktest.chat.domain.tools.SearchSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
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
    fun `load creates conversation when id is null and input enables send`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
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
    fun `blank input is never sent and input is preserved`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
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
    fun `send clears input shows user message immediately and appends deltas in order`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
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
        assertEquals("你", vm.uiState.value.messages[1].content)
        channel.trySend(StreamEvent.Delta("好"))
        assertEquals("你", vm.uiState.value.messages[1].content)
        advanceTimeBy(ChatViewModel.DEFAULT_STREAM_FLUSH_INTERVAL_MS)
        runCurrent()
        assertEquals("你好", vm.uiState.value.messages[1].content)

        channel.trySend(StreamEvent.Completed)
        val finished = vm.uiState.value
        assertEquals(MessageStatus.COMPLETED, finished.messages[1].status)
        assertEquals("你好", finished.messages[1].content)
        assertFalse(finished.isGenerating)
        assertTrue(finished.canSend)
    }

    @Test
    fun `twenty streaming chunks are appended exactly once in order`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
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
    fun `stop generation keeps partial content as STOPPED and allows sending again`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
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
    fun `stop before any content deletes the empty assistant placeholder`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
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
    fun `failure shows FAILED state with retry and retry replaces same message`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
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
    fun `retry ignores non-last or non-retryable messages and duplicate retries`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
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
    fun `interrupted message is retryable and retry streams into the same bubble`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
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
    fun `leaving during generation stops original reply as STOPPED`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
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

    @Test
    fun `compacting event sets compacting state and clears on first delta`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        val vm = loadedViewModel(repo)
        val channel = Channel<StreamEvent>(Channel.UNLIMITED)
        repo.enqueueStream(terminalChannelFlow(channel))
        vm.onIntent(ChatIntent.InputChanged("长对话"))
        vm.onIntent(ChatIntent.Send)

        channel.trySend(StreamEvent.Compacting)
        val compacting = vm.uiState.value
        assertTrue(compacting.isCompacting)
        assertTrue(compacting.isGenerating)
        assertEquals(ContextStatus.COMPACTING, compacting.context.status)
        assertFalse(compacting.canSend)

        channel.trySend(StreamEvent.Delta("第一段"))
        val streaming = vm.uiState.value
        assertFalse(streaming.isCompacting)
        assertTrue(streaming.isGenerating)
        assertEquals("第一段", streaming.messages.last().content)
        channel.trySend(StreamEvent.Completed)
        assertFalse(vm.uiState.value.isCompacting)
    }

    @Test
    fun `stop during auto compaction cancels and removes empty placeholder`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        val vm = loadedViewModel(repo)
        val channel = Channel<StreamEvent>(Channel.UNLIMITED)
        repo.enqueueStream(terminalChannelFlow(channel))
        vm.onIntent(ChatIntent.InputChanged("长对话"))
        vm.onIntent(ChatIntent.Send)
        channel.trySend(StreamEvent.Compacting)

        vm.onIntent(ChatIntent.StopGeneration)

        val state = vm.uiState.value
        assertFalse(state.isGenerating)
        assertFalse(state.isCompacting)
        assertEquals(1, state.messages.size)
        assertEquals(MessageRole.USER, state.messages[0].role)
        assertEquals(1, repo.stopCalls.size)
        assertEquals("", repo.stopCalls.first().third)
    }

    @Test
    fun `too long send restores input shows error and input change clears error`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        repo.sendHandler = { _, _ -> SendMessageOutcome.TooLong }
        val vm = loadedViewModel(repo)

        vm.onIntent(ChatIntent.InputChanged("超长消息"))
        vm.onIntent(ChatIntent.Send)

        val state = vm.uiState.value
        assertEquals("超长消息", state.inputText)
        assertEquals(ChatViewModel.INPUT_ERROR_MESSAGE_TOO_LONG, state.inputError)
        assertEquals("消息过长，超出模型上下文容量", state.inputError)
        assertFalse(state.isGenerating)
        assertTrue(state.messages.isEmpty())
        assertEquals(1, repo.sendCalls)

        vm.onIntent(ChatIntent.InputChanged("短消息"))
        assertNull(vm.uiState.value.inputError)
        assertEquals("短消息", vm.uiState.value.inputText)
    }

    @Test
    fun `context too long stream failure shows explicit message and remains retryable`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        repo.enqueueStream(flowOf(StreamEvent.Failed(StreamFailure.ContextTooLong)))
        val vm = loadedViewModel(repo)
        vm.onIntent(ChatIntent.InputChanged("问题"))
        vm.onIntent(ChatIntent.Send)

        val assistant = vm.uiState.value.messages.last()
        assertEquals(MessageStatus.FAILED, assistant.status)
        assertEquals("消息过长，超出模型上下文容量", assistant.errorMessage)
        assertTrue(assistant.canRetry)
    }

    @Test
    fun `context usage maps to ui state normal and compacted`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        repo.setContextUsage(1L, ContextUsage(usagePercent = 42, isCompacted = false, canCompact = true))
        val vm = loadedViewModel(repo)
        runCurrent()

        assertEquals(ContextStatus.NORMAL, vm.uiState.value.context.status)
        assertEquals(42, vm.uiState.value.context.usagePercent)
        assertTrue(vm.uiState.value.context.canCompact)

        repo.setContextUsage(1L, ContextUsage(usagePercent = 18, isCompacted = true, canCompact = false))
        runCurrent()

        assertEquals(ContextStatus.COMPACTED, vm.uiState.value.context.status)
        assertEquals(18, vm.uiState.value.context.usagePercent)
        assertFalse(vm.uiState.value.context.canCompact)
    }

    @Test
    fun `compact context guards and completed and failed outcomes update state`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        repo.setContextUsage(1L, ContextUsage(usagePercent = 50, isCompacted = false, canCompact = true))
        val vm = loadedViewModel(repo)
        runCurrent()

        val gate = CompletableDeferred<ManualCompactionOutcome>()
        repo.compactHandler = { gate.await() }
        vm.onIntent(ChatIntent.InputChanged("草稿"))
        assertTrue(vm.uiState.value.canSend)

        vm.onIntent(ChatIntent.CompactContext)
        assertTrue(vm.uiState.value.isCompacting)
        assertEquals(ContextStatus.COMPACTING, vm.uiState.value.context.status)
        assertFalse(vm.uiState.value.canSend)
        assertEquals(listOf(1L), repo.compactCalls)

        // Duplicate manual compaction is ignored while in progress.
        vm.onIntent(ChatIntent.CompactContext)
        assertEquals(1, repo.compactCalls.size)

        gate.complete(ManualCompactionOutcome.Completed)
        runCurrent()
        assertFalse(vm.uiState.value.isCompacting)
        assertNull(vm.uiState.value.contextNotice)

        val failGate = CompletableDeferred<ManualCompactionOutcome>()
        repo.compactHandler = { failGate.await() }
        vm.onIntent(ChatIntent.CompactContext)
        failGate.complete(ManualCompactionOutcome.Failed)
        runCurrent()
        assertFalse(vm.uiState.value.isCompacting)
        assertEquals(ChatViewModel.CONTEXT_NOTICE_MANUAL_FAILED, vm.uiState.value.contextNotice)
        assertEquals("上下文整理失败，请稍后重试", vm.uiState.value.contextNotice)
    }

    @Test
    fun `compact context ignored when no eligible history or while generating`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        repo.setContextUsage(1L, ContextUsage(usagePercent = 10, isCompacted = false, canCompact = false))
        val vm = loadedViewModel(repo)
        runCurrent()

        vm.onIntent(ChatIntent.CompactContext)
        assertTrue(repo.compactCalls.isEmpty())
        assertFalse(vm.uiState.value.isCompacting)

        repo.setContextUsage(1L, ContextUsage(usagePercent = 50, isCompacted = false, canCompact = true))
        runCurrent()
        val channel = Channel<StreamEvent>(Channel.UNLIMITED)
        repo.enqueueStream(terminalChannelFlow(channel))
        vm.onIntent(ChatIntent.InputChanged("问题"))
        vm.onIntent(ChatIntent.Send)
        channel.trySend(StreamEvent.Delta("生成中"))
        vm.onIntent(ChatIntent.CompactContext)
        assertTrue(repo.compactCalls.isEmpty())
    }

    @Test
    fun `stop during manual compaction cancels job without creating messages`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        repo.setContextUsage(1L, ContextUsage(usagePercent = 50, isCompacted = false, canCompact = true))
        val vm = loadedViewModel(repo)
        runCurrent()
        val gate = CompletableDeferred<ManualCompactionOutcome>()
        repo.compactHandler = { gate.await() }

        vm.onIntent(ChatIntent.CompactContext)
        assertTrue(vm.uiState.value.isCompacting)
        vm.onIntent(ChatIntent.StopGeneration)

        val state = vm.uiState.value
        assertFalse(state.isCompacting)
        assertFalse(state.isGenerating)
        assertTrue(state.messages.isEmpty())
        assertTrue(repo.stopCalls.isEmpty())
        assertEquals(listOf(1L), repo.compactCalls)
    }

    @Test
    fun `switching conversation cancels manual compaction and resets transient context state`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        repo.addConversation(Conversation(1L, "会话A", 100L, 100L))
        repo.addConversation(Conversation(2L, "会话B", 200L, 200L))
        repo.setContextUsage(1L, ContextUsage(usagePercent = 50, isCompacted = false, canCompact = true))
        repo.setContextUsage(2L, ContextUsage(usagePercent = 5, isCompacted = false, canCompact = false))
        val vm = ChatViewModel(repo, NoopLogger)
        vm.onIntent(ChatIntent.Load(1L))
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
        assertNull(state.contextNotice)
        assertEquals(ContextStatus.NORMAL, state.context.status)
        assertEquals(5, state.context.usagePercent)
    }

    @Test
    fun `too long outcome leaves input error through new conversation reset`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        repo.sendHandler = { _, _ -> SendMessageOutcome.TooLong }
        val vm = loadedViewModel(repo)
        vm.onIntent(ChatIntent.InputChanged("超长"))
        vm.onIntent(ChatIntent.Send)
        assertEquals("消息过长，超出模型上下文容量", vm.uiState.value.inputError)

        vm.onIntent(ChatIntent.NewConversation)
        runCurrent()
        assertNull(vm.uiState.value.inputError)
        assertEquals("", vm.uiState.value.inputText)
    }

    @Test
    fun `other intents flush immediately with latest buffered content`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        val repo = FakeChatRepository()
        val vm = loadedViewModel(repo)
        val channel = startStreaming(vm, repo)

        channel.trySend(StreamEvent.Delta("A"))
        channel.trySend(StreamEvent.Delta("B"))
        assertEquals("A", vm.uiState.value.messages[1].content)

        vm.onIntent(ChatIntent.InputChanged("草稿"))
        assertEquals("AB", vm.uiState.value.messages[1].content)
        assertEquals("草稿", vm.uiState.value.inputText)
    }

    @Test
    fun `stop preserves all received content including buffered deltas and stops publishing`() =
        runTest(mainDispatcherRule.dispatcher.scheduler) {
            val repo = FakeChatRepository()
            val vm = loadedViewModel(repo)
            val channel = startStreaming(vm, repo)

            channel.trySend(StreamEvent.Delta("A"))
            channel.trySend(StreamEvent.Delta("B"))
            vm.onIntent(ChatIntent.StopGeneration)

            val stopped = vm.uiState.value
            assertFalse(stopped.isGenerating)
            assertEquals(MessageStatus.STOPPED, stopped.messages[1].status)
            assertEquals("AB", stopped.messages[1].content)
            assertEquals("AB", repo.stopCalls.first().third)

            advanceTimeBy(1_000)
            runCurrent()
            assertSame(stopped, vm.uiState.value)
        }

    @Test
    fun `terminal flush shows all chunks and no further updates happen afterwards`() =
        runTest(mainDispatcherRule.dispatcher.scheduler) {
            val repo = FakeChatRepository()
            val vm = loadedViewModel(repo)
            val channel = startStreaming(vm, repo)

            channel.trySend(StreamEvent.Delta("A"))
            channel.trySend(StreamEvent.Delta("B"))
            channel.trySend(StreamEvent.Delta("C"))
            channel.trySend(StreamEvent.Completed)

            val completed = vm.uiState.value
            assertEquals("ABC", completed.messages[1].content)
            assertEquals(MessageStatus.COMPLETED, completed.messages[1].status)
            assertFalse(completed.isGenerating)

            advanceTimeBy(1_000)
            runCurrent()
            assertSame(completed, vm.uiState.value)
        }

    @Test
    fun `only streaming message model changes while completed messages reuse instances`() =
        runTest(mainDispatcherRule.dispatcher.scheduler) {
            val repo = FakeChatRepository()
            repo.addConversation(Conversation(1L, "会话", 1L, 1L))
            repo.setMessages(
                1L,
                listOf(
                    Message(1L, 1L, MessageRole.USER, "旧问题", null, 1L, 1L),
                    Message(2L, 1L, MessageRole.ASSISTANT, "旧回复", MessageStatus.COMPLETED, 1L, 1L),
                ),
            )
            val vm = ChatViewModel(repo, NoopLogger)
            vm.onIntent(ChatIntent.Load(1L))
            runCurrent()
            val before = vm.uiState.value.messages
            val channel = startStreaming(vm, repo)

            val afterSend = vm.uiState.value.messages
            assertSame(before[0], afterSend[0])
            assertSame(before[1], afterSend[1])
            val firstStreamingModel = afterSend.last()

            channel.trySend(StreamEvent.Delta("A"))
            val afterFirstDelta = vm.uiState.value.messages
            assertSame(before[0], afterFirstDelta[0])
            assertSame(before[1], afterFirstDelta[1])
            assertNotSame(firstStreamingModel, afterFirstDelta.last())

            val streamModelA = afterFirstDelta.last()
            channel.trySend(StreamEvent.Delta("B"))
            advanceTimeBy(ChatViewModel.DEFAULT_STREAM_FLUSH_INTERVAL_MS)
            runCurrent()
            val afterBuffered = vm.uiState.value.messages
            assertSame(before[0], afterBuffered[0])
            assertSame(before[1], afterBuffered[1])
            assertNotSame(streamModelA, afterBuffered.last())
            assertEquals("AB", afterBuffered.last().content)
        }

    @Test
    fun `completed stream logs one summary without conversation content`() =
        runTest(mainDispatcherRule.dispatcher.scheduler) {
            val repo = FakeChatRepository()
            val logger = RecordingLogger()
            val vm = ChatViewModel(repo, logger)
            vm.onIntent(ChatIntent.Load(null))
            val channel = Channel<StreamEvent>(Channel.UNLIMITED)
            repo.enqueueStream(terminalChannelFlow(channel))
            vm.onIntent(ChatIntent.InputChanged("秘密问题"))
            vm.onIntent(ChatIntent.Send)
            channel.trySend(StreamEvent.Delta("秘密A"))
            channel.trySend(StreamEvent.Delta("秘密B"))
            channel.trySend(StreamEvent.Completed)

            val summaries = logger.events.filter { it.name == "stream_render_summary" }
            assertEquals(1, summaries.size)
            val fields = summaries.single().fields
            assertEquals("completed", fields["phase"])
            assertEquals(2, fields["chunkCount"])
            assertTrue((fields["updateCount"] as Int) >= 1)
            assertTrue((fields["durationMs"] as Long) >= 0L)
            assertTrue(fields.values.none { it?.toString()?.contains("秘密") == true })

            advanceTimeBy(500)
            runCurrent()
            assertEquals(1, logger.events.count { it.name == "stream_render_summary" })
        }

    @Test
    fun `failed and retried streams each log one summary with correct phase and counters`() =
        runTest(mainDispatcherRule.dispatcher.scheduler) {
            val repo = FakeChatRepository()
            val logger = RecordingLogger()
            val vm = ChatViewModel(repo, logger)
            vm.onIntent(ChatIntent.Load(null))
            repo.enqueueStream(
                flowOf(
                    StreamEvent.Delta("旧"),
                    StreamEvent.Failed(StreamFailure.NetworkUnavailable),
                ),
            )
            vm.onIntent(ChatIntent.InputChanged("问题"))
            vm.onIntent(ChatIntent.Send)
            val failedId = vm.uiState.value.messages[1].id

            val failedSummary = logger.events.filter { it.name == "stream_render_summary" }.single()
            assertEquals("failed", failedSummary.fields["phase"])
            assertEquals("NetworkUnavailable", failedSummary.fields["errorType"])
            assertEquals(1, failedSummary.fields["chunkCount"])

            val channel = Channel<StreamEvent>(Channel.UNLIMITED)
            repo.enqueueStream(terminalChannelFlow(channel))
            vm.onIntent(ChatIntent.Retry(failedId))
            channel.trySend(StreamEvent.Delta("新1"))
            channel.trySend(StreamEvent.Delta("新2"))
            channel.trySend(StreamEvent.Completed)

            val summaries = logger.events.filter { it.name == "stream_render_summary" }
            assertEquals(2, summaries.size)
            val retried = summaries.last().fields
            assertEquals("completed", retried["phase"])
            assertEquals(2, retried["chunkCount"])
            assertTrue(retried.values.none { it?.toString()?.contains("旧") == true })
        }

    @Test
    fun `stopped stream logs one summary with stopped phase`() =
        runTest(mainDispatcherRule.dispatcher.scheduler) {
            val repo = FakeChatRepository()
            val logger = RecordingLogger()
            val vm = ChatViewModel(repo, logger)
            vm.onIntent(ChatIntent.Load(null))
            val channel = Channel<StreamEvent>(Channel.UNLIMITED)
            repo.enqueueStream(terminalChannelFlow(channel))
            vm.onIntent(ChatIntent.InputChanged("秘密"))
            vm.onIntent(ChatIntent.Send)
            channel.trySend(StreamEvent.Delta("秘密A"))
            channel.trySend(StreamEvent.Delta("秘密B"))

            vm.onIntent(ChatIntent.StopGeneration)

            val summaries = logger.events.filter { it.name == "stream_render_summary" }
            assertEquals(1, summaries.size)
            val fields = summaries.single().fields
            assertEquals("stopped", fields["phase"])
            assertEquals(2, fields["chunkCount"])
            assertTrue(fields.values.none { it?.toString()?.contains("秘密") == true })

            advanceTimeBy(500)
            runCurrent()
            assertEquals(1, logger.events.count { it.name == "stream_render_summary" })
        }

    @Test
    fun `web search toggle defaults off persists and observes repository changes`() =
        runTest(mainDispatcherRule.dispatcher.scheduler) {
            val repo = FakeChatRepository()
            val vm = loadedViewModel(repo)
            assertFalse(vm.uiState.value.webSearchEnabled)

            vm.onIntent(ChatIntent.SetWebSearchEnabled(true))
            assertTrue(vm.uiState.value.webSearchEnabled)
            assertTrue(repo.webSearchEnabledFlow.value)

            repo.webSearchEnabledFlow.value = false
            runCurrent()
            assertFalse(vm.uiState.value.webSearchEnabled)
            vm.onIntent(ChatIntent.SetWebSearchEnabled(false))
            assertFalse(repo.webSearchEnabledFlow.value)
        }

    @Test
    fun `tool invocations map to ui models with display names statuses and sources`() =
        runTest(mainDispatcherRule.dispatcher.scheduler) {
            val repo = FakeChatRepository()
            repo.addConversation(Conversation(1L, "工具会话", 1L, 1L))
            repo.setMessages(
                1L,
                listOf(
                    Message(1L, 1L, MessageRole.USER, "查天气", null, 1L, 1L),
                    Message(
                        id = 2L,
                        conversationId = 1L,
                        role = MessageRole.ASSISTANT,
                        content = "今天晴",
                        status = MessageStatus.COMPLETED,
                        createdAt = 1L,
                        updatedAt = 1L,
                        toolInvocations = listOf(
                            ToolInvocation(
                                id = 5L,
                                conversationId = 1L,
                                messageId = 2L,
                                callId = "call_1",
                                toolName = "web_search",
                                argumentsJson = "{\"query\":\"南京天气\"}",
                                status = ToolInvocationStatus.SUCCESS,
                                resultContent = "结果",
                                resultSummary = "找到 1 条结果",
                                sources = listOf(SearchSource("天气", "https://e.com", "晴")),
                                stepIndex = 0,
                                callOrder = 0,
                                createdAt = 1L,
                                updatedAt = 1L,
                            ),
                        ),
                    ),
                ),
            )
            val vm = ChatViewModel(repo, NoopLogger)
            vm.onIntent(ChatIntent.Load(1L))
            runCurrent()

            val invocations = vm.uiState.value.messages.last().toolInvocations
            assertEquals(1, invocations.size)
            val ui = invocations.single()
            assertEquals("web_search", ui.toolName)
            assertEquals("网页搜索", ui.displayName)
            assertEquals(ToolInvocationStatus.SUCCESS, ui.status)
            assertEquals("搜索：南京天气", ui.argumentsSummary)
            assertEquals("找到 1 条结果", ui.resultSummary)
            assertEquals("https://e.com", ui.sources.single().url)
        }


    @Test
    fun `task plan step maps toolInvocationId for tool merge`() =
        runTest(mainDispatcherRule.dispatcher.scheduler) {
            val repo = FakeChatRepository()
            repo.addConversation(Conversation(1L, "任务会话", 1L, 1L))
            val plan = TaskPlan(
                id = 7L,
                conversationId = 1L,
                messageId = 2L,
                goal = "目标",
                status = TaskPlanStatus.COMPLETED,
                replanCount = 0,
                createdAt = 1L,
                updatedAt = 1L,
                steps = listOf(
                    com.specktest.chat.domain.tasks.TaskStep(
                        id = 1L,
                        planId = 7L,
                        conversationId = 1L,
                        messageId = 2L,
                        taskKey = "t1",
                        title = "任务标题",
                        toolName = "web_search",
                        argumentsTemplateJson = "{}",
                        dependsOn = emptyList(),
                        status = TaskStatus.SUCCESS,
                        resultSummary = "找到 1 条结果",
                        toolInvocationId = 5L,
                        stepOrder = 0,
                    ),
                ),
            )
            repo.setMessages(
                1L,
                listOf(
                    Message(1L, 1L, MessageRole.USER, "问题", null, 1L, 1L),
                    Message(2L, 1L, MessageRole.ASSISTANT, "回答", MessageStatus.COMPLETED, 1L, 1L, taskPlan = plan),
                ),
            )
            val vm = ChatViewModel(repo, NoopLogger)
            vm.onIntent(ChatIntent.Load(1L))
            runCurrent()

            val step = vm.uiState.value.messages.last().taskPlan!!.steps.single()
            assertEquals(5L, step.toolInvocationId)
        }
}
