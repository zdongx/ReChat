package com.specktest.chat.ui.chat

import android.provider.Settings
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.specktest.chat.ui.chat.markdown.MarkdownContent
import com.specktest.chat.ui.components.BrandMark
import com.specktest.chat.ui.theme.ChatVisualTokens

@Composable
fun UserMessageBubble(
    message: MessageUiModel,
    tokens: ChatVisualTokens,
    modifier: Modifier = Modifier,
) {
    val brush = remember(tokens.userBubbleStart, tokens.userBubbleEnd) {
        Brush.linearGradient(listOf(tokens.userBubbleStart, tokens.userBubbleEnd))
    }
    val bodyStyle = MaterialTheme.typography.bodyLarge
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .testTag("message_bubble_${message.id}"),
        contentAlignment = Alignment.TopEnd,
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = maxWidth * tokens.bubbleMaxWidthFraction)
                .background(brush, tokens.userBubbleShape)
                .padding(horizontal = 15.dp, vertical = 10.dp),
        ) {
            Text(
                text = message.content,
                color = tokens.userBubbleContent,
                style = bodyStyle.copy(lineHeight = bodyStyle.fontSize * tokens.messageLineHeightMultiplier),
            )
        }
    }
}

@Composable
fun AssistantMessageCard(
    message: MessageUiModel,
    tokens: ChatVisualTokens,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val visualState = message.visualState()
    val showCard = visualState != MessageVisualState.SENDING && message.content.isNotEmpty()
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .testTag("message_bubble_${message.id}"),
        contentAlignment = Alignment.TopStart,
    ) {
        Row(
            modifier = Modifier.widthIn(max = maxWidth * tokens.aiRowMaxWidthFraction),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.Top,
        ) {
            BrandMark(size = tokens.avatarSize, modifier = Modifier.padding(top = 2.dp))
            Column(
                modifier = Modifier.weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(tokens.statusRowSpacing),
            ) {
                if (showCard) {
                    Surface(
                        color = tokens.aiBubbleContainer,
                        shape = tokens.aiCardShape,
                        border = BorderStroke(1.dp, tokens.aiCardBorder),
                        shadowElevation = 1.dp,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            MarkdownContent(
                                content = message.content,
                                tokens = tokens,
                                modifier = Modifier.weight(1f, fill = false),
                                streaming = visualState == MessageVisualState.STREAMING,
                            )
                            if (visualState == MessageVisualState.STREAMING) {
                                StreamingCursor(tokens = tokens)
                            }
                        }
                    }
                }
                StatusRow(
                    message = message,
                    visualState = visualState,
                    tokens = tokens,
                    onRetry = onRetry,
                )
            }
        }
    }
}

@Composable
private fun StatusRow(
    message: MessageUiModel,
    visualState: MessageVisualState?,
    tokens: ChatVisualTokens,
    onRetry: () -> Unit,
) {
    when (visualState) {
        MessageVisualState.SENDING -> SendingIndicator(tokens)
        MessageVisualState.STREAMING -> Text(
            text = "生成中…",
            style = MaterialTheme.typography.labelMedium,
            color = tokens.statusContent,
            modifier = Modifier
                .padding(start = 4.dp, top = 2.dp)
                .testTag("send_indicator"),
        )

        MessageVisualState.COMPLETED, null -> Unit
        MessageVisualState.STOPPED -> Text(
            text = "已停止",
            style = MaterialTheme.typography.labelMedium,
            color = tokens.statusContent,
            modifier = Modifier.padding(start = 4.dp, top = 2.dp),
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
    }
}

@Composable
private fun SendingIndicator(tokens: ChatVisualTokens) {
    Row(
        modifier = Modifier
            .padding(start = 4.dp, top = 6.dp)
            .testTag("send_indicator"),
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
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp),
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
                colors = ButtonDefaults.textButtonColors(contentColor = tokens.errorActionContent),
            ) {
                Text("重试")
            }
        }
    }
}

@Composable
private fun StreamingCursor(tokens: ChatVisualTokens) {
    val context = LocalContext.current
    val animationsEnabled = remember {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) != 0f
    }
    val alpha = if (animationsEnabled) {
        val transition = rememberInfiniteTransition(label = "cursor")
        val animated by transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.15f,
            animationSpec = infiniteRepeatable(tween(520), RepeatMode.Reverse),
            label = "cursorAlpha",
        )
        animated
    } else {
        1f
    }
    Box(
        modifier = Modifier
            .padding(start = 3.dp, bottom = 3.dp)
            .size(width = 6.dp, height = 15.dp)
            .alpha(alpha)
            .background(tokens.brand, androidx.compose.foundation.shape.RoundedCornerShape(2.dp)),
    )
}
