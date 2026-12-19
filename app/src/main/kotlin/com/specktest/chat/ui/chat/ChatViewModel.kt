package com.specktest.chat.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.specktest.chat.domain.StreamEvent
import com.specktest.chat.domain.StreamFailure
import com.specktest.chat.domain.models.Conversation
import com.specktest.chat.domain.models.DEFAULT_CONVERSATION_TITLE
import com.specktest.chat.domain.models.Message
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.domain.repository.ChatRepository
import com.specktest.chat.logging.AppLogger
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
    private var generationJob: Job? = null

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
    private val conversationMutex = Mutex()

    init {
        historyCollectJob = viewModelScope.launch {
            repository.observeConversations().collect { conversations ->
                historyList = conversations.map { conversation ->
                    HistoryConversationUiModel(
                        id = conversation.id,
                        title = conversation.title,
                        updatedAt = conversation.updatedAt,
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
        }
    }

    private fun inputChanged(text: String) {
        _uiState.value = _uiState.value.copy(inputText = text)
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
        conversationCollectJob = null
        messageCollectJob = null
        messagesSnapshot = emptyList()
        currentConversationId = null
        handledConversationId = null
        currentTitle = DEFAULT_CONVERSATION_TITLE
        streamingMessageId = null
        streamingContent.setLength(0)
        generating = false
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
            )
        }
        _uiState.value = _uiState.value.copy(
            conversationId = currentConversationId,
            title = currentTitle,
            messages = list,
            isGenerating = generating,
            isLoaded = loaded,
            isHistoryOpen = historyOpen,
            historyConversations = historyList,
        )
    }

    private fun send() {
        if (generating) return
        val conversationId = currentConversationId ?: return
        val text = _uiState.value.inputText
        if (text.isBlank()) return

        _uiState.value = _uiState.value.copy(inputText = "")
        generating = true
        sync()

        viewModelScope.launch {
            val result = try {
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
            if (result == null) {
                generating = false
                sync()
                return@launch
            }
            messagesSnapshot = (messagesSnapshot + result.userMessage + result.assistantMessage)
                .distinctBy { it.id }
            beginStream(conversationId, result.assistantMessage.id)
        }
    }

    private fun beginStream(conversationId: Long, assistantMessageId: Long) {
        streamingMessageId = assistantMessageId
        streamingContent.setLength(0)
        sync()

        generationJob = viewModelScope.launch {
            var gotTerminal = false
            try {
                repository.streamAssistantReply(conversationId, assistantMessageId).collect { event ->
                    when (event) {
                        is StreamEvent.Delta -> {
                            streamingContent.append(event.text)
                            sync()
                        }

                        StreamEvent.Completed -> {
                            applyTerminal(assistantMessageId, MessageStatus.COMPLETED)
                            gotTerminal = true
                            logger.event(
                                "stream_completed",
                                mapOf("conversationId" to conversationId, "messageId" to assistantMessageId),
                            )
                        }

                        is StreamEvent.Failed -> {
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
                    applyTerminal(assistantMessageId, MessageStatus.FAILED)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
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
        if (!generating) return
        val conversationId = currentConversationId
        val assistantMessageId = streamingMessageId
        val partialContent = streamingContent.toString()

        val job = generationJob
        generationJob = null
        job?.cancel()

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
        if (generating) return
        val conversationId = currentConversationId ?: return
        val last = messagesSnapshot.lastOrNull() ?: return
        if (last.id != messageId) return
        if (last.role != MessageRole.ASSISTANT) return
        if (last.status?.isRetryable != true) return

        val original = last
        generating = true
        streamingMessageId = messageId
        streamingContent.setLength(0)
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

    private fun StreamFailure.typeName(): String = when (this) {
        StreamFailure.MissingConfig -> "MissingConfig"
        StreamFailure.NetworkUnavailable -> "NetworkUnavailable"
        StreamFailure.Timeout -> "Timeout"
        StreamFailure.StreamError -> "StreamError"
        is StreamFailure.HttpError -> "HttpError"
    }

    companion object {
        fun factory(repository: ChatRepository, logger: AppLogger): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { ChatViewModel(repository, logger) }
            }
    }
}
