package com.specktest.chat.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.ui.theme.LocalChatVisualTokens
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private const val BOTTOM_FOLLOW_THRESHOLD_DP = 24

@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    conversationId: Long?,
) {
    val uiState = viewModel.uiState.collectAsStateWithLifecycle()
    val state by uiState
    val tokens = LocalChatVisualTokens.current
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(conversationId) {
        viewModel.onIntent(ChatIntent.Load(conversationId))
    }
    var isDrawerMounted by remember { mutableStateOf(state.isHistoryOpen) }
    LaunchedEffect(state.isHistoryOpen) {
        if (state.isHistoryOpen) isDrawerMounted = true
    }
    BackHandler(enabled = isDrawerMounted) {
        if (state.isHistoryOpen) {
            viewModel.onIntent(ChatIntent.CloseHistory)
        }
    }

    val listState = rememberLazyListState()
    val followPolicy = remember { AutoFollowPolicy() }
    val density = LocalDensity.current
    val bottomThresholdPx = with(density) { BOTTOM_FOLLOW_THRESHOLD_DP.dp.toPx() }

    LaunchedEffect(state.conversationId, state.isLoaded) {
        if (state.isLoaded && state.conversationId != null) {
            followPolicy.onSessionLoaded()
            val lastIndex = state.messages.lastIndex
            if (lastIndex >= 0) {
                listState.scrollToItem(lastIndex)
            }
        }
    }

    LaunchedEffect(listState) {
        var previousCount = -1
        snapshotFlow { uiState.value.messages.size }.collect { count ->
            if (previousCount >= 0 && count > previousCount) {
                followPolicy.onNewMessageSent()
            }
            previousCount = count
        }
    }

    LaunchedEffect(listState, bottomThresholdPx) {
        var userInitiated = false
        launch {
            listState.interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is DragInteraction.Start -> userInitiated = true
                    is DragInteraction.Stop, is DragInteraction.Cancel -> {
                        if (!listState.isScrollInProgress) userInitiated = false
                    }
                }
            }
        }
        snapshotFlow {
            ScrollObservation(
                inProgress = listState.isScrollInProgress,
                atBottom = isListAtBottom(listState, listState.layoutInfo, bottomThresholdPx),
            )
        }.collect { observation ->
            if (observation.inProgress && userInitiated) {
                followPolicy.onUserScrolled(atBottom = observation.atBottom)
            } else if (!observation.inProgress) {
                userInitiated = false
            }
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()
            FollowLayoutObservation(
                inProgress = listState.isScrollInProgress,
                totalItems = info.totalItemsCount,
                lastVisibleIndex = lastVisible?.index ?: -1,
                visibleContentEnd = lastVisible?.let { it.offset + it.size } ?: 0,
                viewportContentEnd = info.viewportEndOffset - info.afterContentPadding,
            )
        }.distinctUntilChanged().collect { observation ->
            if (observation.inProgress || !followPolicy.following || observation.totalItems == 0) {
                return@collect
            }
            val lastIndex = observation.totalItems - 1
            if (observation.lastVisibleIndex < lastIndex) {
                listState.scrollToItem(lastIndex)
            } else {
                val overflow = observation.visibleContentEnd - observation.viewportContentEnd
                if (overflow > 0) {
                    listState.scrollBy(overflow.toFloat())
                }
            }
        }
    }

    val onHistory = remember(viewModel) { { viewModel.onIntent(ChatIntent.ToggleHistory) } }
    val onNewConversation = remember(viewModel) { { viewModel.onIntent(ChatIntent.NewConversation) } }
    val onCompact = remember(viewModel) { { viewModel.onIntent(ChatIntent.CompactContext) } }
    val onInputChanged = remember(viewModel) {
        { text: String -> viewModel.onIntent(ChatIntent.InputChanged(text)) }
    }
    val onSend = remember(viewModel) { { viewModel.onIntent(ChatIntent.Send) } }
    val onStop = remember(viewModel) { { viewModel.onIntent(ChatIntent.StopGeneration) } }
    val onWebSearchEnabledChange = remember(viewModel) {
        { enabled: Boolean -> viewModel.onIntent(ChatIntent.SetWebSearchEnabled(enabled)) }
    }
    val composerState = ComposerUiState(
        inputText = state.inputText,
        inputError = state.inputError,
        action = composerAction(state),
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.pageBackground),
    ) {
        Scaffold(
            containerColor = tokens.pageBackground,
            topBar = {
                ChatTopBar(
                    title = state.title,
                    tokens = tokens,
                    onHistory = onHistory,
                    onNewConversation = onNewConversation,
                )
            },
        ) { padding ->
            Box(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .imePadding(),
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
                            start = tokens.listContentPadding + 2.dp,
                            end = tokens.listContentPadding + 2.dp,
                            top = tokens.listContentPadding + 4.dp,
                            bottom = tokens.listContentPadding + 8.dp,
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
                        onCompact = onCompact,
                    )
                }

                    if (state.isLoaded && state.conversationId != null) {
                        ToolToggleBar(
                            webSearchEnabled = state.webSearchEnabled,
                            tokens = tokens,
                            onWebSearchEnabledChange = onWebSearchEnabledChange,
                        )
                    }

                    ChatComposer(
                        state = composerState,
                        tokens = tokens,
                        onInputChanged = onInputChanged,
                        onSend = onSend,
                        onStop = onStop,
                        focusRequester = focusRequester,
                    )
                }
            }
        }

        if (isDrawerMounted) {
            HistoryDrawer(
                conversations = state.historyConversations,
                currentConversationId = state.conversationId,
                tokens = tokens,
                onSelectConversation = { viewModel.onIntent(ChatIntent.SelectConversation(it)) },
                onClose = { viewModel.onIntent(ChatIntent.CloseHistory) },
                onNewConversation = onNewConversation,
                isOpen = state.isHistoryOpen,
                onExitFinished = { isDrawerMounted = false },
            )
        }
    }
}

private data class ScrollObservation(
    val inProgress: Boolean,
    val atBottom: Boolean,
)

private data class FollowLayoutObservation(
    val inProgress: Boolean,
    val totalItems: Int,
    val lastVisibleIndex: Int,
    val visibleContentEnd: Int,
    val viewportContentEnd: Int,
)

private fun isListAtBottom(
    listState: LazyListState,
    info: LazyListLayoutInfo,
    thresholdPx: Float,
): Boolean {
    if (info.totalItemsCount == 0) return true
    if (!listState.canScrollForward) return true
    val lastVisible = info.visibleItemsInfo.lastOrNull() ?: return true
    if (lastVisible.index != info.totalItemsCount - 1) return false
    val distance = (
        lastVisible.offset + lastVisible.size - (info.viewportEndOffset - info.afterContentPadding)
    ).toFloat()
    return isNearBottom(distance, thresholdPx)
}
