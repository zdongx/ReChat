package com.specktest.chat.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.ui.theme.LocalChatVisualTokens

@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    conversationId: Long?,
) {
    val state by viewModel.uiState.collectAsState()
    val tokens = LocalChatVisualTokens.current
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(conversationId) {
        viewModel.onIntent(ChatIntent.Load(conversationId))
    }
    BackHandler(enabled = state.isHistoryOpen) {
        viewModel.onIntent(ChatIntent.CloseHistory)
    }

    val listState = rememberLazyListState()
    val lastMessage = state.messages.lastOrNull()
    LaunchedEffect(state.messages.size, lastMessage?.content?.length) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

    Scaffold(
        containerColor = tokens.pageBackground,
        topBar = {
            ChatTopBar(
                title = state.title,
                tokens = tokens,
                onHistory = { viewModel.onIntent(ChatIntent.ToggleHistory) },
                onNewConversation = { viewModel.onIntent(ChatIntent.NewConversation) },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                when {
                    !state.isLoaded -> Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("chat_loading"),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = tokens.loadingIndicator)
                    }

                    shouldShowWelcome(state.isLoaded, state.messages.size) -> WelcomePanel(
                        tokens = tokens,
                        onPromptClick = { prompt ->
                            viewModel.onIntent(ChatIntent.InputChanged(prompt))
                            runCatching { focusRequester.requestFocus() }
                        },
                        modifier = Modifier.weight(1f),
                    )

                    else -> LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("message_list"),
                        state = listState,
                        contentPadding = PaddingValues(
                            horizontal = tokens.listContentPadding + 2.dp,
                            vertical = tokens.listContentPadding + 4.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(tokens.messageVerticalSpacing),
                    ) {
                        items(state.messages, key = { it.id }) { message ->
                            if (message.role == MessageRole.USER) {
                                UserMessageBubble(message = message, tokens = tokens)
                            } else {
                                AssistantMessageCard(
                                    message = message,
                                    tokens = tokens,
                                    onRetry = { viewModel.onIntent(ChatIntent.Retry(message.id)) },
                                )
                            }
                        }
                    }
                }

                if (state.isLoaded && state.conversationId != null) {
                    ContextStatusBar(
                        context = state.context,
                        contextNotice = state.contextNotice,
                        canTrigger = state.context.canCompact && !state.isGenerating && !state.isCompacting,
                        tokens = tokens,
                        onCompact = { viewModel.onIntent(ChatIntent.CompactContext) },
                    )
                }

                ChatComposer(
                    state = state,
                    tokens = tokens,
                    onInputChanged = { viewModel.onIntent(ChatIntent.InputChanged(it)) },
                    onSend = { viewModel.onIntent(ChatIntent.Send) },
                    onStop = { viewModel.onIntent(ChatIntent.StopGeneration) },
                    focusRequester = focusRequester,
                )
            }

            if (state.isHistoryOpen) {
                HistoryDrawer(
                    conversations = state.historyConversations,
                    currentConversationId = state.conversationId,
                    tokens = tokens,
                    onSelectConversation = { viewModel.onIntent(ChatIntent.SelectConversation(it)) },
                    onClose = { viewModel.onIntent(ChatIntent.CloseHistory) },
                    onNewConversation = { viewModel.onIntent(ChatIntent.NewConversation) },
                )
            }
        }
    }
}
