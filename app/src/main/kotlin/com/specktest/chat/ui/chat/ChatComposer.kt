package com.specktest.chat.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.specktest.chat.ui.components.ChatIcons
import com.specktest.chat.ui.theme.ChatVisualTokens

@Immutable
data class ComposerUiState(
    val inputText: String,
    val inputError: String?,
    val action: ComposerAction,
)

@Composable
fun ChatComposer(
    state: ComposerUiState,
    tokens: ChatVisualTokens,
    onInputChanged: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester = remember { FocusRequester() },
) {
    val action = state.action
    val bodyStyle = MaterialTheme.typography.bodyLarge
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Surface(
            color = tokens.inputContainer,
            shape = tokens.composerShape,
            shadowElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .shadow(6.dp, tokens.composerShape, clip = false),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
                    .sizeIn(minHeight = 46.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (state.inputText.isEmpty()) {
                        Text(
                            text = "输入消息",
                            color = tokens.inputPlaceholder,
                            style = bodyStyle,
                        )
                    }
                    BasicTextField(
                        value = state.inputText,
                        onValueChange = onInputChanged,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .testTag("chat_input"),
                        textStyle = bodyStyle.copy(color = tokens.inputContent),
                        cursorBrush = SolidColor(tokens.brand),
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                    )
                }
                MainActionButton(
                    action = action,
                    tokens = tokens,
                    onSend = onSend,
                    onStop = onStop,
                )
            }
        }
        if (state.inputError != null) {
            Text(
                text = state.inputError,
                style = MaterialTheme.typography.labelMedium,
                color = tokens.errorContent,
                modifier = Modifier
                    .padding(start = 18.dp)
                    .testTag("input_error"),
            )
        }
    }
}

@Composable
private fun MainActionButton(
    action: ComposerAction,
    tokens: ChatVisualTokens,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    val brush = remember(tokens.userBubbleStart, tokens.userBubbleEnd) {
        Brush.linearGradient(listOf(tokens.userBubbleStart, tokens.userBubbleEnd))
    }
    val tag = if (action == ComposerAction.STOP) "stop_button" else "send_button"
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .testTag(tag)
            .sizeIn(minWidth = tokens.minTouchTarget, minHeight = tokens.minTouchTarget)
            .clip(CircleShape)
            .clickable(
                enabled = action != ComposerAction.SEND_DISABLED,
                interactionSource = interaction,
                indication = null,
                onClick = if (action == ComposerAction.STOP) onStop else onSend,
            ),
        contentAlignment = Alignment.Center,
    ) {
        val circle = Modifier
            .size(44.dp)
            .clip(CircleShape)
        when (action) {
            ComposerAction.SEND_DISABLED -> Box(
                modifier = circle
                    .background(tokens.brandContainer)
                    .alpha(0.8f),
                contentAlignment = Alignment.Center,
            ) {
                Icon(ChatIcons.Send, "发送", tint = tokens.onBrandContainer, modifier = Modifier.size(19.dp))
            }

            ComposerAction.SEND -> Box(
                modifier = circle.background(brush),
                contentAlignment = Alignment.Center,
            ) {
                Icon(ChatIcons.Send, "发送", tint = tokens.userBubbleContent, modifier = Modifier.size(19.dp))
            }

            ComposerAction.STOP -> Box(
                modifier = circle.background(tokens.stop),
                contentAlignment = Alignment.Center,
            ) {
                Icon(ChatIcons.Stop, "停止", tint = tokens.userBubbleContent, modifier = Modifier.size(21.dp))
            }
        }
    }
}
