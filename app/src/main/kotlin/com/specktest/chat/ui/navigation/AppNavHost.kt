package com.specktest.chat.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.specktest.chat.di.AppContainer
import com.specktest.chat.ui.chat.ChatScreen
import com.specktest.chat.ui.chat.ChatViewModel

@Composable
fun AppNavHost(container: AppContainer) {
    var resolvedReady by rememberSaveable { mutableStateOf(false) }
    var initialConversationId by rememberSaveable { mutableStateOf(-1L) }

    LaunchedEffect(Unit) {
        val repository = container.chatRepository
        val activeId = runCatching { repository.getLastActiveConversationId() }.getOrNull()
        val isValid = activeId != null &&
            runCatching { repository.getConversation(activeId) }.getOrNull() != null
        initialConversationId = if (isValid) activeId!! else -1L
        resolvedReady = true
    }

    if (!resolvedReady) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }
        return
    }

    val chatViewModel: ChatViewModel = viewModel(
        factory = ChatViewModel.factory(container.chatRepository, container.logger),
    )
    ChatScreen(
        viewModel = chatViewModel,
        conversationId = initialConversationId.takeIf { it > 0L },
    )
}
