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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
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
    val showCard = message.content.isNotEmpty() ||
        message.toolInvocations.isNotEmpty() ||
        message.taskPlan != null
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
                        Column(
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 11.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val taskPlan = message.taskPlan
                            if (taskPlan != null) {
                                TaskPlanCard(
                                    messageId = message.id,
                                    plan = taskPlan,
                                    toolInvocations = message.toolInvocations,
                                    tokens = tokens,
                                )
                            }
                            if (taskPlan == null && message.toolInvocations.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    message.toolInvocations.forEach { invocation ->
                                        ToolInvocationCard(
                                            invocation = invocation,
                                            tokens = tokens,
                                        )
                                    }
                                }
                            }
                            if (message.content.isNotEmpty()) {
                                Row(
                                    verticalAlignment = Alignment.Bottom,
                                ) {
                                    StreamingAssistantContent(
                                        message = message,
                                        visualState = visualState,
                                        tokens = tokens,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (visualState == MessageVisualState.STREAMING) {
                                        StreamingCursor(tokens = tokens)
                                    }
                                }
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

private const val MAX_FRAME_GAP_SECONDS = 0.3
private const val FALLBACK_FRAME_SECONDS = 1.0 / 60.0

@Composable
private fun StreamingAssistantContent(
    message: MessageUiModel,
    visualState: MessageVisualState?,
    tokens: ChatVisualTokens,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val animationsEnabled = remember { systemAnimationsEnabled(context) }
    val graphemeText = remember(message.content) { GraphemeText.of(message.content) }
    val targetUnits = graphemeText.unitCount
    val isStreaming = visualState == MessageVisualState.STREAMING
    var revealedUnits by remember(message.id) {
        mutableIntStateOf(if (isStreaming && animationsEnabled) 0 else targetUnits)
    }
    val reveal = remember(message.id) { TypewriterReveal() }
    val latestTargetUnits by rememberUpdatedState(targetUnits)
    val latestVisualState by rememberUpdatedState(visualState)

    LaunchedEffect(message.id, isStreaming, animationsEnabled) {
        if (!animationsEnabled) {
            revealedUnits = latestTargetUnits
            return@LaunchedEffect
        }
        if (isStreaming) {
            var lastFrameNanos = 0L
            while (true) {
                withFrameNanos { now ->
                    val target = latestTargetUnits
                    val visual = latestVisualState
                    if (visual != MessageVisualState.STREAMING) {
                        if (visual == MessageVisualState.COMPLETED) {
                            if (revealedUnits < target) {
                                val dt = if (lastFrameNanos == 0L) {
                                    FALLBACK_FRAME_SECONDS
                                } else {
                                    (now - lastFrameNanos) / 1_000_000_000.0
                                }
                                revealedUnits = if (dt > MAX_FRAME_GAP_SECONDS) {
                                    target
                                } else {
                                    reveal.advance(revealedUnits, target, dt, draining = true)
                                }
                            }
                        } else {
                            revealedUnits = target
                        }
                    } else if (revealedUnits > target) {
                        revealedUnits = target
                    } else if (lastFrameNanos == 0L) {
                        if (revealedUnits < target) revealedUnits = 1
                    } else {
                        val dt = (now - lastFrameNanos) / 1_000_000_000.0
                        revealedUnits = if (dt > MAX_FRAME_GAP_SECONDS) {
                            target
                        } else {
                            reveal.advance(revealedUnits, target, dt)
                        }
                    }
                    lastFrameNanos = now
                }
                if (latestVisualState != MessageVisualState.STREAMING) break
            }
            return@LaunchedEffect
        }

        when (latestVisualState) {
            MessageVisualState.COMPLETED -> {
                val target = latestTargetUnits
                if (revealedUnits < target) {
                    drainCompleted(reveal, revealedUnits, target) { revealedUnits = it }
                    revealedUnits = target
                } else if (revealedUnits > target) {
                    revealedUnits = target
                }
            }

            else -> revealedUnits = latestTargetUnits
        }
    }

    val effectiveUnits = if (!animationsEnabled) {
        targetUnits
    } else {
        revealedUnits.coerceIn(0, targetUnits)
    }
    val visibleText = remember(message.content, effectiveUnits) {
        if (effectiveUnits >= graphemeText.unitCount) {
            message.content
        } else {
            graphemeText.substringForUnits(effectiveUnits)
        }
    }
    val useStreamingMarkdown = visualState == MessageVisualState.STREAMING ||
        effectiveUnits < targetUnits
    MarkdownContent(
        content = visibleText,
        tokens = tokens,
        modifier = modifier,
        streaming = useStreamingMarkdown,
    )
}

private suspend fun drainCompleted(
    reveal: TypewriterReveal,
    startUnits: Int,
    targetUnits: Int,
    onProgress: (Int) -> Unit,
) {
    var displayed = startUnits
    var lastFrameNanos = 0L
    while (displayed < targetUnits) {
        withFrameNanos { now ->
            val dt = if (lastFrameNanos == 0L) {
                FALLBACK_FRAME_SECONDS
            } else {
                (now - lastFrameNanos) / 1_000_000_000.0
            }
            displayed = if (dt > MAX_FRAME_GAP_SECONDS) {
                targetUnits
            } else {
                reveal.advance(displayed, targetUnits, dt, draining = true)
            }
            lastFrameNanos = now
            onProgress(displayed)
        }
    }
}

private fun systemAnimationsEnabled(context: android.content.Context): Boolean =
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) != 0f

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
    val animationsEnabled = remember { systemAnimationsEnabled(context) }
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
