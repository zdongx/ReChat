package com.specktest.chat.ui.chat.markdown

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.logging.AndroidAppLogger
import com.specktest.chat.ui.theme.ChatVisualTokens

fun shouldRenderAsMarkdown(role: MessageRole): Boolean = role == MessageRole.ASSISTANT

private sealed interface MarkdownContentState {
    data class Blocks(val blocks: List<MarkdownRenderBlock>) : MarkdownContentState
    data object Fallback : MarkdownContentState
}

@Composable
fun MarkdownContent(
    content: String,
    tokens: ChatVisualTokens,
    modifier: Modifier = Modifier,
) {
    val state = remember(content, tokens) {
        try {
            MarkdownContentState.Blocks(
                MarkdownRenderModelBuilder.build(MarkdownParser.parse(content), tokens),
            )
        } catch (e: Exception) {
            AndroidAppLogger.error(
                "markdown_render_failed",
                e,
                mapOf("errorType" to e::class.simpleName),
            )
            MarkdownContentState.Fallback
        }
    }
    when (state) {
        MarkdownContentState.Fallback -> Text(
            text = content,
            color = tokens.aiBubbleContent,
            style = MaterialTheme.typography.bodyLarge,
            modifier = modifier,
        )

        is MarkdownContentState.Blocks -> Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            state.blocks.forEach { block ->
                MarkdownBlockView(block = block, tokens = tokens)
            }
        }
    }
}

@Composable
private fun MarkdownBlockView(
    block: MarkdownRenderBlock,
    tokens: ChatVisualTokens,
) {
    when (block) {
        is MarkdownRenderBlock.Heading -> {
            val baseStyle = when (block.level) {
                1 -> MaterialTheme.typography.headlineSmall
                2 -> MaterialTheme.typography.titleLarge
                3 -> MaterialTheme.typography.titleMedium
                4 -> MaterialTheme.typography.titleSmall
                5 -> MaterialTheme.typography.titleSmall
                else -> MaterialTheme.typography.bodyLarge
            }
            Text(
                text = block.text,
                style = baseStyle.copy(fontWeight = FontWeight.Bold),
                color = tokens.markdownHeadingColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 2.dp),
            )
        }

        is MarkdownRenderBlock.Paragraph -> Text(
            text = block.text,
            style = MaterialTheme.typography.bodyLarge,
            color = tokens.aiBubbleContent,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
        )

        is MarkdownRenderBlock.ListBlock -> Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            block.items.forEach { item ->
                val startPadding = ((item.level - 1).coerceAtLeast(0)) * 16
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = startPadding.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        text = item.marker,
                        color = tokens.markdownListMarkerColor,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .widthIn(min = 16.dp)
                            .padding(end = 4.dp),
                    )
                    Text(
                        text = item.text,
                        color = tokens.aiBubbleContent,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        is MarkdownRenderBlock.BlockQuote -> Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(start = 4.dp, top = 2.dp, bottom = 2.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(tokens.markdownQuoteBarColor),
            )
            Column(
                modifier = Modifier.padding(start = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                block.blocks.forEach { child ->
                    MarkdownBlockView(block = child, tokens = tokens)
                }
            }
        }

        is MarkdownRenderBlock.CodeBlock -> Surface(
            color = tokens.markdownCodeBlockBackground,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
        ) {
            Box(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(8.dp),
            ) {
                Text(
                    text = block.code,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.aiBubbleContent,
                    softWrap = false,
                )
            }
        }

        MarkdownRenderBlock.HorizontalRule -> HorizontalDivider(
            color = tokens.markdownDividerColor,
            modifier = Modifier.padding(vertical = 4.dp),
        )
    }
}
