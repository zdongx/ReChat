package com.specktest.chat.ui.conversations

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.specktest.chat.domain.repository.ChatRepository
import com.specktest.chat.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class ConversationListViewModel(
    private val repository: ChatRepository,
    private val logger: AppLogger,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ConversationListUiState())
    val uiState: StateFlow<ConversationListUiState> = _uiState.asStateFlow()
    private var loadStarted = false

    fun onIntent(intent: ConversationListIntent) {
        when (intent) {
            ConversationListIntent.Load -> load()
            ConversationListIntent.NewConversation -> newConversation()
            is ConversationListIntent.OpenConversation -> openConversation(intent.id)
            ConversationListIntent.NavigationHandled -> {
                _uiState.value = _uiState.value.copy(pendingNavigationId = null)
            }
        }
    }

    private fun load() {
        if (loadStarted) return
        loadStarted = true
        viewModelScope.launch {
            combine(
                repository.observeConversations(),
                repository.observeLastActiveConversationId(),
            ) { conversations, activeId ->
                ConversationListUiState(
                    conversations = conversations.map { conversation ->
                        ConversationUiModel(
                            id = conversation.id,
                            title = conversation.title,
                            updatedAt = conversation.updatedAt,
                        )
                    },
                    activeConversationId = activeId,
                    isLoaded = true,
                    pendingNavigationId = _uiState.value.pendingNavigationId,
                )
            }.collect { state ->
                _uiState.value = state
            }
        }
    }

    private fun newConversation() {
        viewModelScope.launch {
            try {
                val id = repository.createConversation()
                repository.setLastActiveConversationId(id)
                logger.event("conversation_created_ui", mapOf("conversationId" to id))
                _uiState.value = _uiState.value.copy(
                    activeConversationId = id,
                    pendingNavigationId = id,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error("new_conversation_failed", e, mapOf("errorType" to e::class.simpleName))
            }
        }
    }

    private fun openConversation(id: Long) {
        viewModelScope.launch {
            try {
                repository.setLastActiveConversationId(id)
                _uiState.value = _uiState.value.copy(
                    activeConversationId = id,
                    pendingNavigationId = id,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error("open_conversation_failed", e, mapOf("conversationId" to id))
            }
        }
    }

    companion object {
        fun factory(repository: ChatRepository, logger: AppLogger): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { ConversationListViewModel(repository, logger) }
            }
    }
}
