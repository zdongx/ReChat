package com.specktest.chat.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.specktest.chat.domain.StreamEvent
import com.specktest.chat.domain.StreamFailure
import com.specktest.chat.domain.models.ContextUsage
import com.specktest.chat.domain.models.Conversation
import com.specktest.chat.domain.models.DEFAULT_CONVERSATION_TITLE
import com.specktest.chat.domain.models.Message
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.domain.repository.ChatRepository
import com.specktest.chat.domain.repository.ManualCompactionOutcome
import com.specktest.chat.domain.repository.SendMessageOutcome
import com.specktest.chat.logging.AppLogger
import com.specktest.chat.ui.chat.history.HistoryFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class ChatViewModel(
    private val repository: ChatRepository,
    private val logger: AppLogger,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    private var historyCollectJob: Job? = null
    private var conversationCollectJob: Job? = null
    private var messageCollectJob: Job? = null
    private var contextUsageJob: Job? = null
    private var generationJob: Job? = null
    private var manualCompactionJob: Job? = null

    private var currentConversationId: Long? = null
    private var handledConversationId: Long? = null
    private var currentTitle: String = DEFAULT_CONVERSATION_TITLE
    private var messagesSnapshot: List<Message> = emptyList()
    private var streamingMessageId: Long? = null
    private val streamingContent = StringBuilder()
    private var generating: Boolean = false
    private var loaded: Boolean = false
    private var historyOpen: Boolean = false
    private var historyList: List<HistoryConversationUiModel> = emptyList()
    private var contextUsage: ContextUsage = ContextUsage(0, false, false)
    private var compacting: Boolean = false
    private var inputError: String? = null
    private var contextNotice: String? = null
    private var contextTooLongMessageId: Long? = null
    private val conversationMutex = Mutex()

    init {
        historyCollectJob = viewModelScope.launch {
            repository.observeConversations().collect { conversations ->
                historyList = conversations.map { conversation ->
                    HistoryConversationUiModel(
                        id = conversation.id,
                        title = conversation.title,
                        updatedAt = conversation.updatedAt,
                        preview = HistoryFormatter.previewText(conversation.lastMessagePreview),
                    )
                }
                sync()
            }
        }
    }

    fun onIntent(intent: ChatIntent) {
        when (intent) {
            is ChatIntent.Load -> load(intent.conversationId)
            is ChatIntent.InputChanged -> inputChanged(intent.text)
            ChatIntent.Send -> send()
            ChatIntent.StopGeneration -> stopGeneration()
            is ChatIntent.Retry -> retry(intent.messageId)
            ChatIntent.LeaveConversation -> stopGeneration()
            ChatIntent.ToggleHistory -> toggleHistory()
            ChatIntent.CloseHistory -> closeHistory()
            is ChatIntent.SelectConversation -> selectConversation(intent.conversationId)
            ChatIntent.NewConversation -> newConversation()
            ChatIntent.CompactContext -> compactContext()
        }
    }

    private fun inputChanged(text: String) {
        inputError = null
        _uiState.value = _uiState.value.copy(inputText = text, inputError = null)
    }

    private fun toggleHistory() {
        historyOpen = !historyOpen
        sync()
    }

    private fun closeHistory() {
        historyOpen = false
        sync()
    }

    private fun load(conversationId: Long?) {
        if (loaded && conversationId != null && conversationId == handledConversationId) return
        if (loaded && conversationId == null && handledConversationId != null) return

        historyOpen = false
        sync()

        viewModelScope.launch {
            conversationMutex.withLock {
                if (generating) stopGeneration()
                resetConversationState(closeHistory = true)
                _uiState.value = _uiState.value.copy(inputText = _uiState.value.inputText)
                sync()

                val id = try {
                    when {
                        conversationId == null -> repository.createConversation()
                        repository.getConversation(conversationId) != null -> conversationId
                        else -> null
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.error(
                        "load_conversation_failed",
                        e,
                        mapOf("errorType" to e::class.simpleName),
                    )
                    null
                }

                if (id == null) {
                    loaded = true
                    sync()
                    return@withLock
                }
                val title = try {
                    repository.getConversation(id)?.title ?: DEFAULT_CONVERSATION_TITLE
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    DEFAULT_CONVERSATION_TITLE
                }
                currentConversationId = id
                handledConversationId = id
                currentTitle = title
                persistActiveConversation(id)
                startObserving(id)
                loaded = true
                sync()
            }
        }
    }

    private fun selectConversation(conversationId: Long) {
        if (conversationId == currentConversationId) {
            closeHistory()
            return
        }
        historyOpen = false
        sync()

        viewModelScope.launch {
            conversationMutex.withLock {
                if (conversationId == currentConversationId) {
                    historyOpen = false
                    sync()
                    return@withLock
                }
                val target: Conversation? = try {
                    repository.getConversation(conversationId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.error(
                        "select_conversation_failed",
                        e,
                        mapOf("conversationId" to conversationId, "errorType" to e::class.simpleName),
                    )
                    null
                }
                if (target == null) {
                    logger.error("select_conversation_missing", fields = mapOf("conversationId" to conversationId))
                    historyOpen = false
                    sync()
                    return@withLock
                }
                if (generating) stopGeneration()
                resetConversationState(closeHistory = true)
                _uiState.value = _uiState.value.copy(inputText = "")
                sync()
                activateConversation(target)
            }
        }
    }

    private fun newConversation() {
        historyOpen = false
        sync()

        viewModelScope.launch {
            conversationMutex.withLock {
                if (generating) stopGeneration()
                val newId = try {
                    repository.createConversation()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.error(
                        "new_conversation_failed",
                        e,
                        mapOf("errorType" to e::class.simpleName),
                    )
                    null
                }
                if (newId == null) {
                    historyOpen = false
                    sync()
                    return@withLock
                }
                resetConversationState(closeHistory = true)
                _uiState.value = _uiState.value.copy(inputText = "")
                sync()
                activateConversation(
                    Conversation(
                        id = newId,
                        title = DEFAULT_CONVERSATION_TITLE,
                        createdAt = 0L,
                        updatedAt = 0L,
                    ),
                )
            }
        }
    }

    private suspend fun activateConversation(conversation: Conversation) {
        currentConversationId = conversation.id
        handledConversationId = conversation.id
        currentTitle = conversation.title
        loaded = false
        sync()
        persistActiveConversation(conversation.id)
        startObserving(conversation.id)
        loaded = true
        sync()
    }

    private fun resetConversationState(closeHistory: Boolean) {
        conversationCollectJob?.cancel()
        messageCollectJob?.cancel()
        contextUsageJob?.cancel()
        manualCompactionJob?.cancel()
        conversationCollectJob = null
        messageCollectJob = null
        contextUsageJob = null
        manualCompactionJob = null
        messagesSnapshot = emptyList()
        currentConversationId = null
        handledConversationId = null
        currentTitle = DEFAULT_CONVERSATION_TITLE
        streamingMessageId = null
        streamingContent.setLength(0)
        generating = false
        compacting = false
        contextUsage = ContextUsage(0, false, false)
        inputError = null
        contextNotice = null
        contextTooLongMessageId = null
        loaded = false
        if (closeHistory) historyOpen = false
    }

    private suspend fun persistActiveConversation(conversationId: Long) {
        try {
            repository.setLastActiveConversationId(conversationId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error(
                "active_conversation_save_failed",
                e,
                mapOf("conversationId" to conversationId),
            )
        }
    }

    private fun startObserving(conversationId: Long) {
        conversationCollectJob?.cancel()
        messageCollectJob?.cancel()
        contextUsageJob?.cancel()
        conversationCollectJob = viewModelScope.launch {
            repository.observeConversation(conversationId).collect { conversation ->
                if (conversation != null && currentConversationId == conversationId) {
                    currentTitle = conversation.title
                    sync()
                }
            }
        }
        messageCollectJob = viewModelScope.launch {
            repository.observeMessages(conversationId).collect { messages ->
                if (currentConversationId != conversationId) return@collect
                messagesSnapshot = messages
                if (streamingMessageId != null && messages.none { it.id == streamingMessageId }) {
                    streamingMessageId = null
                    streamingContent.setLength(0)
                }
                sync()
            }
        }
        contextUsageJob = viewModelScope.launch {
            try {
                repository.observeContextUsage(conversationId).collect { usage ->
                    if (currentConversationId != conversationId) return@collect
                    contextUsage = usage
                    sync()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error(
                    "context_usage_observe_failed",
                    e,
                    mapOf("conversationId" to conversationId, "errorType" to e::class.simpleName),
                )
            }
        }
    }

    private fun sync() {
        val list = messagesSnapshot.map { message ->
            val content = if (message.id == streamingMessageId && message.status == MessageStatus.GENERATING) {
                streamingContent.toString()
            } else {
                message.content
            }
            val isLast = messagesSnapshot.lastOrNull()?.id == message.id
            MessageUiModel(
                id = message.id,
                role = message.role,
                content = content,
                status = message.status,
                canRetry = message.role == MessageRole.ASSISTANT &&
                    message.status?.isRetryable == true &&
                    isLast &&
                    !generating,
                errorMessage = if (message.id == contextTooLongMessageId) {
                    INPUT_ERROR_MESSAGE_TOO_LONG
                } else {
                    null
                },
            )
        }
        val contextStatus = when {
            compacting -> ContextStatus.COMPACTING
            contextUsage.isCompacted -> ContextStatus.COMPACTED
            else -> ContextStatus.NORMAL
        }
        _uiState.value = _uiState.value.copy(
            conversationId = currentConversationId,
            title = currentTitle,
            messages = list,
            isGenerating = generating,
            isCompacting = compacting,
            isLoaded = loaded,
            isHistoryOpen = historyOpen,
            historyConversations = historyList,
            context = ContextUsageUi(
                status = contextStatus,
                usagePercent = contextUsage.usagePercent,
                canCompact = contextUsage.canCompact,
            ),
            inputError = inputError,
            contextNotice = contextNotice,
        )
    }

    private fun send() {
        if (generating || compacting) return
        val conversationId = currentConversationId ?: return
        val text = _uiState.value.inputText
        if (text.isBlank()) return

        inputError = null
        _uiState.value = _uiState.value.copy(inputText = "", inputError = null)
        generating = true
        sync()

        viewModelScope.launch {
            val outcome = try {
                repository.sendMessage(conversationId, text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error(
                    "send_message_failed",
                    e,
                    mapOf("conversationId" to conversationId, "errorType" to e::class.simpleName),
                )
                null
            }
            when (outcome) {
                null -> {
                    generating = false
                    sync()
                }

                is SendMessageOutcome.Sent -> {
                    val result = outcome.result
                    messagesSnapshot = (messagesSnapshot + result.userMessage + result.assistantMessage)
                        .distinctBy { it.id }
                    beginStream(conversationId, result.assistantMessage.id)
                }

                SendMessageOutcome.TooLong -> {
                    generating = false
                    inputError = INPUT_ERROR_MESSAGE_TOO_LONG
                    if (_uiState.value.inputText.isBlank()) {
                        _uiState.value = _uiState.value.copy(inputText = text)
                    }
                    sync()
                }

                SendMessageOutcome.Ignored -> {
                    generating = false
                    sync()
                }
            }
        }
    }

    private fun beginStream(conversationId: Long, assistantMessageId: Long) {
        streamingMessageId = assistantMessageId
        streamingContent.setLength(0)
        contextTooLongMessageId = null
        sync()

        generationJob = viewModelScope.launch {
            var gotTerminal = false
            try {
                repository.streamAssistantReply(conversationId, assistantMessageId).collect { event ->
                    when (event) {
                        StreamEvent.Compacting -> {
                            compacting = true
                            sync()
                        }

                        is StreamEvent.Delta -> {
                            compacting = false
                            streamingContent.append(event.text)
                            sync()
                        }

                        StreamEvent.Completed -> {
                            compacting = false
                            applyTerminal(assistantMessageId, MessageStatus.COMPLETED)
                            gotTerminal = true
                            logger.event(
                                "stream_completed",
                                mapOf("conversationId" to conversationId, "messageId" to assistantMessageId),
                            )
                        }

                        is StreamEvent.Failed -> {
                            compacting = false
                            if (event.error == StreamFailure.ContextTooLong) {
                                contextTooLongMessageId = assistantMessageId
                            }
                            applyTerminal(assistantMessageId, MessageStatus.FAILED)
                            gotTerminal = true
                            logger.error(
                                "stream_failed",
                                fields = mapOf(
                                    "conversationId" to conversationId,
                                    "messageId" to assistantMessageId,
                                    "errorType" to event.error.typeName(),
                                ),
                            )
                        }
                    }
                }
                if (!gotTerminal) {
                    compacting = false
                    applyTerminal(assistantMessageId, MessageStatus.FAILED)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                compacting = false
                logger.error(
                    "stream_exception",
                    e,
                    mapOf(
                        "conversationId" to conversationId,
                        "messageId" to assistantMessageId,
                        "errorType" to e::class.simpleName,
                    ),
                )
                applyTerminal(assistantMessageId, MessageStatus.FAILED)
            } finally {
                if (streamingMessageId == assistantMessageId) {
                    streamingMessageId = null
                    streamingContent.setLength(0)
                    generating = false
                    compacting = false
                    sync()
                }
            }
        }
    }

    private fun applyTerminal(assistantMessageId: Long, status: MessageStatus) {
        val content = streamingContent.toString()
        messagesSnapshot = messagesSnapshot.map { message ->
            if (message.id == assistantMessageId) {
                message.copy(content = content, status = status)
            } else {
                message
            }
        }
        sync()
    }

    private fun stopGeneration() {
        if (compacting && !generating) {
            manualCompactionJob?.cancel()
            manualCompactionJob = null
            compacting = false
            sync()
            return
        }
        if (!generating) return
        val conversationId = currentConversationId
        val assistantMessageId = streamingMessageId
        val partialContent = streamingContent.toString()

        val job = generationJob
        generationJob = null
        job?.cancel()

        if (assistantMessageId != null && contextTooLongMessageId == assistantMessageId) {
            contextTooLongMessageId = null
        }
        if (assistantMessageId != null) {
            messagesSnapshot = if (partialContent.isEmpty()) {
                messagesSnapshot.filterNot { it.id == assistantMessageId }
            } else {
                messagesSnapshot.map { message ->
                    if (message.id == assistantMessageId) {
                        message.copy(content = partialContent, status = MessageStatus.STOPPED)
                    } else {
                        message
                    }
                }
            }
        }
        streamingMessageId = null
        streamingContent.setLength(0)
        generating = false
        compacting = false
        sync()

        if (conversationId != null && assistantMessageId != null) {
            viewModelScope.launch {
                try {
                    repository.stopGeneration(conversationId, assistantMessageId, partialContent)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.error(
                        "stop_persist_failed",
                        e,
                        mapOf("conversationId" to conversationId, "messageId" to assistantMessageId),
                    )
                }
            }
        }
    }

    private fun retry(messageId: Long) {
        if (generating || compacting) return
        val conversationId = currentConversationId ?: return
        val last = messagesSnapshot.lastOrNull() ?: return
        if (last.id != messageId) return
        if (last.role != MessageRole.ASSISTANT) return
        if (last.status?.isRetryable != true) return

        val original = last
        generating = true
        streamingMessageId = messageId
        streamingContent.setLength(0)
        contextTooLongMessageId = null
        messagesSnapshot = messagesSnapshot.map { message ->
            if (message.id == messageId) {
                message.copy(content = "", status = MessageStatus.GENERATING)
            } else {
                message
            }
        }
        sync()

        viewModelScope.launch {
            val accepted = try {
                repository.retryMessage(conversationId, messageId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error(
                    "retry_failed",
                    e,
                    mapOf("conversationId" to conversationId, "messageId" to messageId, "errorType" to e::class.simpleName),
                )
                false
            }
            if (!accepted) {
                generating = false
                streamingMessageId = null
                streamingContent.setLength(0)
                messagesSnapshot = messagesSnapshot.map { message ->
                    if (message.id == messageId) original else message
                }
                sync()
                return@launch
            }
            beginStream(conversationId, messageId)
        }
    }

    private fun compactContext() {
        if (generating || compacting) return
        val conversationId = currentConversationId ?: return
        if (!contextUsage.canCompact) return

        compacting = true
        contextNotice = null
        sync()
        manualCompactionJob = viewModelScope.launch {
            val outcome = try {
                repository.compactContext(conversationId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error(
                    "context_compaction_failed",
                    e,
                    mapOf("conversationId" to conversationId, "errorType" to e::class.simpleName),
                )
                null
            }
            if (currentConversationId == conversationId) {
                compacting = false
                contextNotice = when (outcome) {
                    ManualCompactionOutcome.Completed,
                    ManualCompactionOutcome.NothingToCompact,
                    -> null

                    ManualCompactionOutcome.Failed, null -> CONTEXT_NOTICE_MANUAL_FAILED
                }
                sync()
            }
        }
    }

    private fun StreamFailure.typeName(): String = when (this) {
        StreamFailure.MissingConfig -> "MissingConfig"
        StreamFailure.NetworkUnavailable -> "NetworkUnavailable"
        StreamFailure.Timeout -> "Timeout"
        StreamFailure.StreamError -> "StreamError"
        StreamFailure.ContextTooLong -> "ContextTooLong"
        is StreamFailure.HttpError -> "HttpError"
    }

    companion object {
        const val INPUT_ERROR_MESSAGE_TOO_LONG = "消息过长，超出模型上下文容量"
        const val CONTEXT_NOTICE_MANUAL_FAILED = "上下文整理失败，请稍后重试"

        fun factory(repository: ChatRepository, logger: AppLogger): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { ChatViewModel(repository, logger) }
            }
    }
}
