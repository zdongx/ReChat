package com.specktest.chat.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.ui.chat.markdown.MarkdownContent
import com.specktest.chat.ui.components.EmptyState
import com.specktest.chat.ui.theme.ChatVisualTokens
import com.specktest.chat.ui.theme.LocalChatVisualTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    conversationId: Long?,
) {
    val state by viewModel.uiState.collectAsState()
    val tokens = LocalChatVisualTokens.current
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
            TopAppBar(
                title = {
                    Text(
                        text = state.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    TextButton(
                        onClick = { viewModel.onIntent(ChatIntent.ToggleHistory) },
                        modifier = Modifier
                            .testTag("history_button")
                            .sizeIn(
                                minWidth = tokens.minTouchTarget,
                                minHeight = tokens.minTouchTarget,
                            ),
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = tokens.topBarContent,
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(text = "历史会话", maxLines = 1)
                    }
                },
                actions = {
                    TextButton(
                        onClick = { viewModel.onIntent(ChatIntent.NewConversation) },
                        modifier = Modifier
                            .testTag("new_conversation_button")
                            .sizeIn(
                                minWidth = tokens.minTouchTarget,
                                minHeight = tokens.minTouchTarget,
                            ),
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = tokens.topBarContent,
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(text = "新建会话", maxLines = 1)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = tokens.topBarContainer,
                    titleContentColor = tokens.topBarContent,
                    navigationIconContentColor = tokens.topBarContent,
                    actionIconContentColor = tokens.topBarContent,
                ),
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

                    state.messages.isEmpty() -> EmptyState(
                        text = "还没有消息，输入内容开始对话",
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        testTag = "chat_empty_state",
                    )

                    else -> LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("message_list"),
                        state = listState,
                        contentPadding = PaddingValues(tokens.listContentPadding),
                        verticalArrangement = Arrangement.spacedBy(tokens.messageVerticalSpacing),
                    ) {
                        items(state.messages, key = { it.id }) { message ->
                            MessageBubble(
                                message = message,
                                tokens = tokens,
                                onRetry = { viewModel.onIntent(ChatIntent.Retry(message.id)) },
                            )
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

                ChatInputBar(
                    state = state,
                    tokens = tokens,
                    onInputChanged = { viewModel.onIntent(ChatIntent.InputChanged(it)) },
                    onSend = { viewModel.onIntent(ChatIntent.Send) },
                    onStop = { viewModel.onIntent(ChatIntent.StopGeneration) },
                )
            }

            if (state.isHistoryOpen) {
                HistoryDrawer(
                    conversations = state.historyConversations,
                    currentConversationId = state.conversationId,
                    tokens = tokens,
                    onSelectConversation = { viewModel.onIntent(ChatIntent.SelectConversation(it)) },
                    onClose = { viewModel.onIntent(ChatIntent.CloseHistory) },
                )
            }
        }
    }
}

@Composable
private fun MessageBubble(
    message: MessageUiModel,
    tokens: ChatVisualTokens,
    onRetry: () -> Unit,
) {
    val isUser = message.role == MessageRole.USER
    val visualState = message.visualState()
    val bubbleContainerColor = if (isUser) tokens.userBubbleContainer else tokens.aiBubbleContainer
    val bubbleContentColor = if (isUser) tokens.userBubbleContent else tokens.aiBubbleContent

    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (isUser) Alignment.TopEnd else Alignment.TopStart,
    ) {
        val maxBubbleWidth = maxWidth * tokens.bubbleMaxWidthFraction
        Column(
            modifier = Modifier
                .widthIn(max = maxBubbleWidth)
                .testTag("message_bubble_${message.id}"),
            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(tokens.statusRowSpacing),
        ) {
            val showBubble = if (isUser) {
                true
            } else {
                when (visualState) {
                    MessageVisualState.SENDING -> false
                    else -> message.content.isNotEmpty()
                }
            }
            if (showBubble) {
                Surface(
                    color = bubbleContainerColor,
                    shape = tokens.bubbleShape,
                ) {
                    if (isUser) {
                        Text(
                            text = message.content,
                            color = bubbleContentColor,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    } else {
                        MarkdownContent(
                            content = message.content,
                            tokens = tokens,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            if (!isUser) {
                when (visualState) {
                    MessageVisualState.SENDING -> SendingIndicator(tokens)
                    MessageVisualState.STREAMING -> Text(
                        text = "生成中…",
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.statusContent,
                        modifier = Modifier.testTag("send_indicator"),
                    )

                    MessageVisualState.COMPLETED -> Unit
                    MessageVisualState.STOPPED -> Text(
                        text = "已停止",
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.statusContent,
                    )

                    MessageVisualState.FAILED -> ErrorRow(
                        text = message.errorMessage ?: "生成失败，点击重试",
                        canRetry = message.canRetry,
                        tokens = tokens,
                        onRetry = onRetry,
                    )

                    MessageVisualState.INTERRUPTED -> ErrorRow(
                        text = "生成已中断，点击重试",
                        canRetry = message.canRetry,
                        tokens = tokens,
                        onRetry = onRetry,
                    )

                    null -> Unit
                }
            }
        }
    }
}

@Composable
private fun SendingIndicator(tokens: ChatVisualTokens) {
    Row(
        modifier = Modifier.testTag("send_indicator"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
            color = tokens.loadingIndicator,
        )
        Text(
            text = "发送中…",
            style = MaterialTheme.typography.labelMedium,
            color = tokens.statusContent,
        )
    }
}

@Composable
private fun ErrorRow(
    text: String,
    canRetry: Boolean,
    tokens: ChatVisualTokens,
    onRetry: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = tokens.errorContent,
            modifier = Modifier.weight(1f),
        )
        if (canRetry) {
            TextButton(
                onClick = onRetry,
                modifier = Modifier.sizeIn(
                    minWidth = tokens.minTouchTarget,
                    minHeight = tokens.minTouchTarget,
                ),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = tokens.errorActionContent,
                ),
            ) {
                Text("重试")
            }
        }
    }
}

@Composable
private fun ChatInputBar(
    state: ChatUiState,
    tokens: ChatVisualTokens,
    onInputChanged: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(tokens.listContentPadding),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = state.inputText,
                onValueChange = onInputChanged,
                modifier = Modifier
                    .weight(1f)
                    .testTag("chat_input"),
                placeholder = { Text("输入消息") },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = tokens.inputContent),
                maxLines = 4,
                shape = tokens.inputShape,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = tokens.inputContainer,
                    unfocusedContainerColor = tokens.inputContainer,
                    disabledContainerColor = tokens.inputContainer,
                    focusedTextColor = tokens.inputContent,
                    unfocusedTextColor = tokens.inputContent,
                    disabledTextColor = tokens.inputContent,
                    focusedBorderColor = tokens.inputOutline,
                    unfocusedBorderColor = tokens.inputOutline,
                    disabledBorderColor = tokens.inputOutline,
                    cursorColor = tokens.loadingIndicator,
                    focusedPlaceholderColor = tokens.inputPlaceholder,
                    unfocusedPlaceholderColor = tokens.inputPlaceholder,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            )
            if (state.isGenerating || state.isCompacting) {
                Button(
                    onClick = onStop,
                    modifier = Modifier
                        .testTag("stop_button")
                        .sizeIn(
                            minWidth = tokens.minTouchTarget,
                            minHeight = tokens.minTouchTarget,
                        ),
                ) {
                    Text("停止")
                }
            } else {
                Button(
                    onClick = onSend,
                    enabled = state.canSend,
                    modifier = Modifier
                        .testTag("send_button")
                        .sizeIn(
                            minWidth = tokens.minTouchTarget,
                            minHeight = tokens.minTouchTarget,
                        ),
                ) {
                    Text("发送")
                }
            }
        }
        if (state.inputError != null) {
            Text(
                text = state.inputError,
                style = MaterialTheme.typography.labelMedium,
                color = tokens.errorContent,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .testTag("input_error"),
            )
        }
    }
}
