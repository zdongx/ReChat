package com.specktest.chat.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.specktest.chat.ui.theme.LocalChatVisualTokens

@Composable
fun BrandMark(
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalChatVisualTokens.current
    val brush = remember(tokens.userBubbleStart, tokens.userBubbleEnd) {
        Brush.linearGradient(listOf(tokens.userBubbleStart, tokens.userBubbleEnd))
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.32f))
            .background(brush),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = ChatIcons.Spark,
            contentDescription = null,
            tint = tokens.userBubbleContent,
            modifier = Modifier.size(size * 0.54f),
        )
    }
}
