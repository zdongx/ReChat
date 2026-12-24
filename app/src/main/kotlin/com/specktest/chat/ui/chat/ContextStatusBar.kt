package com.specktest.chat.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.specktest.chat.ui.theme.ChatVisualTokens

@Composable
fun ContextStatusBar(
    context: ContextUsageUi,
    contextNotice: String?,
    canTrigger: Boolean,
    tokens: ChatVisualTokens,
    onCompact: () -> Unit,
) {
    val nearLimit = isContextNearLimit(context.usagePercent)
    val fillBrush = remember(tokens.userBubbleStart, tokens.userBubbleEnd, tokens.stop, nearLimit) {
        if (nearLimit) {
            Brush.linearGradient(listOf(tokens.stop, tokens.stop))
        } else {
            Brush.linearGradient(listOf(tokens.userBubbleStart, tokens.userBubbleEnd))
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .testTag("context_status_bar"),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Surface(
            color = tokens.surface,
            shape = tokens.capsuleShape,
            border = BorderStroke(1.dp, tokens.outline),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(64.dp)
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(tokens.brandContainer),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(contextProgress(context.usagePercent))
                            .clip(RoundedCornerShape(3.dp))
                            .background(fillBrush),
                    )
                }
                Text(
                    text = contextCapsuleLabel(context.status, context.usagePercent),
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.statusContent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("context_status_text"),
                )
                Box(
                    modifier = Modifier
                        .testTag("context_compact_button")
                        .sizeIn(minWidth = tokens.minTouchTarget, minHeight = tokens.minTouchTarget)
                        .clip(RoundedCornerShape(24.dp))
                        .clickable(enabled = canTrigger, onClick = onCompact)
                        .alpha(if (canTrigger) 1f else 0.5f),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(tokens.brandContainer)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = "整理上下文",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = tokens.onBrandContainer,
                        )
                    }
                }
            }
        }
        if (contextNotice != null) {
            Text(
                text = contextNotice,
                style = MaterialTheme.typography.labelMedium,
                color = tokens.errorContent,
                modifier = Modifier
                    .padding(start = 14.dp, bottom = 2.dp)
                    .testTag("context_notice"),
            )
        }
    }
}
