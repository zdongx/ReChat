package com.specktest.chat.ui.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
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
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = tokens.listContentPadding)
            .testTag("context_status_bar"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val statusText = when (context.status) {
                ContextStatus.NORMAL -> "上下文占用 ${context.usagePercent}%"
                ContextStatus.COMPACTED -> "上下文已压缩 · 占用 ${context.usagePercent}%"
                ContextStatus.COMPACTING -> "正在整理上下文…"
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelMedium,
                color = tokens.statusContent,
                modifier = Modifier
                    .weight(1f)
                    .testTag("context_status_text"),
            )
            TextButton(
                onClick = onCompact,
                enabled = canTrigger,
                modifier = Modifier
                    .testTag("context_compact_button")
                    .sizeIn(
                        minWidth = tokens.minTouchTarget,
                        minHeight = tokens.minTouchTarget,
                    ),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = tokens.statusContent,
                ),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    horizontal = 8.dp,
                    vertical = 4.dp,
                ),
            ) {
                Text(text = "整理上下文")
            }
        }
        if (contextNotice != null) {
            Text(
                text = contextNotice,
                style = MaterialTheme.typography.labelMedium,
                color = tokens.errorContent,
                modifier = Modifier
                    .padding(bottom = 4.dp)
                    .testTag("context_notice"),
            )
        }
    }
}
