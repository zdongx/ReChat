package com.specktest.chat.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.specktest.chat.ui.chat.history.HistoryFormatter
import com.specktest.chat.ui.components.ChatIcons
import com.specktest.chat.ui.theme.ChatVisualTokens
import java.time.ZoneId

const val HISTORY_PANEL_WIDTH_FRACTION = 0.82f

@Composable
fun HistoryDrawer(
    conversations: List<HistoryConversationUiModel>,
    currentConversationId: Long?,
    tokens: ChatVisualTokens,
    onSelectConversation: (Long) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onNewConversation: () -> Unit = {},
) {
    val zone = remember { ZoneId.systemDefault() }
    val now = remember(conversations) { System.currentTimeMillis() }
    val sections = remember(conversations, now) { HistoryFormatter.sections(conversations, now, zone) }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(tokens.drawerScrim)
                .testTag("history_scrim")
                .clickable(onClick = onClose),
        )
        Surface(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .fillMaxWidth(HISTORY_PANEL_WIDTH_FRACTION)
                .testTag("history_panel"),
            shape = tokens.drawerShape,
            color = tokens.surface,
            shadowElevation = 12.dp,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                DrawerHeader(tokens = tokens, onClose = onClose)
                HorizontalDivider(color = tokens.outline)

                if (conversations.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("history_empty_state"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "还没有历史会话",
                            color = tokens.emptyStateContent,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("history_list"),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp),
                    ) {
                        sections.forEach { section ->
                            item(key = "group_${section.group.name}") {
                                Text(
                                    text = section.group.title,
                                    color = tokens.statusContent,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 0.8.sp,
                                    ),
                                    modifier = Modifier.padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                                )
                            }
                            items(section.items, key = { it.id }) { conversation ->
                                ConversationRow(
                                    conversation = conversation,
                                    isCurrent = conversation.id == currentConversationId,
                                    timeLabel = HistoryFormatter.timeLabel(conversation.updatedAt, now, zone),
                                    tokens = tokens,
                                    onClick = { onSelectConversation(conversation.id) },
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = tokens.outline)
                NewConversationButton(tokens = tokens, onClick = onNewConversation)
            }
        }
    }
}

@Composable
private fun DrawerHeader(
    tokens: ChatVisualTokens,
    onClose: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 10.dp, top = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "历史会话",
            color = tokens.aiBubbleContent,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .testTag("history_panel_close")
                .sizeIn(minWidth = tokens.minTouchTarget, minHeight = tokens.minTouchTarget)
                .clip(CircleShape)
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(tokens.surface)
                    .border(BorderStroke(1.dp, tokens.outline), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = ChatIcons.Close,
                    contentDescription = "关闭",
                    tint = tokens.aiBubbleContent,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun ConversationRow(
    conversation: HistoryConversationUiModel,
    isCurrent: Boolean,
    timeLabel: String,
    tokens: ChatVisualTokens,
    onClick: () -> Unit,
) {
    val rowShape = RoundedCornerShape(14.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 2.dp)
            .testTag("history_item_${conversation.id}")
            .clip(rowShape)
            .then(if (isCurrent) Modifier.background(tokens.brandContainer) else Modifier)
            .clickable(onClick = onClick)
            .sizeIn(minHeight = tokens.minTouchTarget),
    ) {
        if (isCurrent) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(tokens.brand)
                        .testTag("history_current_badge"),
                )
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = conversation.title,
                    color = if (isCurrent) tokens.onBrandContainer else tokens.aiBubbleContent,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = timeLabel,
                    color = tokens.statusContent,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                )
            }
            Text(
                text = conversation.preview,
                color = tokens.statusContent,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun NewConversationButton(
    tokens: ChatVisualTokens,
    onClick: () -> Unit,
) {
    val brush = remember(tokens.userBubbleStart, tokens.userBubbleEnd) {
        Brush.linearGradient(listOf(tokens.userBubbleStart, tokens.userBubbleEnd))
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .testTag("history_new_conversation")
                .fillMaxWidth()
                .height(tokens.minTouchTarget)
                .clip(RoundedCornerShape(24.dp))
                .background(brush)
                .clickable(onClick = onClick),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = ChatIcons.Plus,
                contentDescription = null,
                tint = tokens.userBubbleContent,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "新建会话",
                color = tokens.userBubbleContent,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.padding(start = 6.dp),
            )
        }
    }
}
