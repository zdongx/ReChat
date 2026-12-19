package com.specktest.chat.ui.conversations

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import com.specktest.chat.ui.components.EmptyState
import com.specktest.chat.ui.theme.LocalChatVisualTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationListScreen(
    viewModel: ConversationListViewModel,
    onOpenConversation: (Long) -> Unit,
) {
    val state by viewModel.uiState.collectAsState()
    val tokens = LocalChatVisualTokens.current

    LaunchedEffect(Unit) {
        viewModel.onIntent(ConversationListIntent.Load)
    }
    LaunchedEffect(state.pendingNavigationId) {
        val id = state.pendingNavigationId
        if (id != null) {
            viewModel.onIntent(ConversationListIntent.NavigationHandled)
            onOpenConversation(id)
        }
    }

    Scaffold(
        containerColor = tokens.pageBackground,
        topBar = {
            TopAppBar(
                title = { Text("会话") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = tokens.topBarContainer,
                    titleContentColor = tokens.topBarContent,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            Button(
                onClick = { viewModel.onIntent(ConversationListIntent.NewConversation) },
                modifier = Modifier
                    .padding(tokens.listContentPadding)
                    .testTag("new_conversation_button")
                    .sizeIn(
                        minWidth = tokens.minTouchTarget,
                        minHeight = tokens.minTouchTarget,
                    ),
            ) {
                Text("新建会话")
            }

            if (state.isLoaded && state.conversations.isEmpty()) {
                EmptyState(
                    text = "还没有会话，点击“新建会话”开始对话",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    testTag = "conversation_empty_state",
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    items(state.conversations, key = { it.id }) { conversation ->
                        ListItem(
                            headlineContent = {
                                Text(
                                    text = conversation.title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = tokens.topBarContent,
                                )
                            },
                            supportingContent = {
                                if (conversation.id == state.activeConversationId) {
                                    Text("当前会话", color = tokens.statusContent)
                                }
                            },
                            colors = ListItemDefaults.colors(
                                containerColor = tokens.pageBackground,
                            ),
                            modifier = Modifier.clickable {
                                viewModel.onIntent(ConversationListIntent.OpenConversation(conversation.id))
                            },
                        )
                    }
                }
            }
        }
    }
}
