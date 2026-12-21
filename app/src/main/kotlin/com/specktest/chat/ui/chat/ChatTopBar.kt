package com.specktest.chat.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import com.specktest.chat.ui.components.ChatIcons
import com.specktest.chat.ui.theme.ChatVisualTokens

@Composable
fun ChatTopBar(
    title: String,
    tokens: ChatVisualTokens,
    onHistory: () -> Unit,
    onNewConversation: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(tokens.topBarContainer)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .sizeIn(minHeight = tokens.minTouchTarget),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .testTag("history_button")
                    .sizeIn(minWidth = tokens.minTouchTarget, minHeight = tokens.minTouchTarget)
                    .clip(CircleShape)
                    .clickable(onClick = onHistory),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(tokens.surface)
                        .border(BorderStroke(1.dp, tokens.outline), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = ChatIcons.Menu,
                        contentDescription = "历史会话",
                        tint = tokens.topBarContent,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "ReChat",
                    color = tokens.brand,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    maxLines = 1,
                )
                Text(
                    text = title,
                    color = tokens.topBarContent,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            NewConversationPill(tokens = tokens, onClick = onNewConversation)
        }
        HorizontalDivider(color = tokens.topBarDivider, modifier = Modifier.height(1.dp))
    }
}

@Composable
private fun NewConversationPill(
    tokens: ChatVisualTokens,
    onClick: () -> Unit,
) {
    val brush = remember(tokens.userBubbleStart, tokens.userBubbleEnd) {
        Brush.linearGradient(listOf(tokens.userBubbleStart, tokens.userBubbleEnd))
    }
    Box(
        modifier = Modifier
            .testTag("new_conversation_button")
            .sizeIn(minHeight = tokens.minTouchTarget),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(brush)
                .clickable(onClick = onClick)
                .sizeIn(minHeight = 36.dp)
                .padding(start = 11.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = ChatIcons.Plus,
                contentDescription = null,
                tint = tokens.userBubbleContent,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = "新建",
                color = tokens.userBubbleContent,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}
