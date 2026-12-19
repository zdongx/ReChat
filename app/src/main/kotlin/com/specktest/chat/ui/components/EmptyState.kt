package com.specktest.chat.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.specktest.chat.ui.theme.LocalChatVisualTokens

@Composable
fun EmptyState(
    text: String,
    modifier: Modifier = Modifier,
    testTag: String? = null,
) {
    val tokens = LocalChatVisualTokens.current
    val taggedModifier = if (testTag != null) {
        modifier
            .fillMaxWidth()
            .testTag(testTag)
    } else {
        modifier.fillMaxWidth()
    }
    Box(
        modifier = taggedModifier,
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = tokens.emptyStateContent,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
        )
    }
}
