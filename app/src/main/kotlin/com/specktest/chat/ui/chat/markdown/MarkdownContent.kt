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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.logging.AndroidAppLogger
import com.specktest.chat.ui.theme.ChatVisualTokens

fun shouldRenderAsMarkdown(role: MessageRole): Boolean = role == MessageRole.ASSISTANT

private sealed interface MarkdownContentState {
    data class Blocks(val blocks: List<MarkdownRenderedBlock>) : MarkdownContentState
    data object Fallback : MarkdownContentState
}

@Composable
private fun bodyStyle(tokens: ChatVisualTokens): TextStyle {
    val base = MaterialTheme.typography.bodyLarge
    return base.copy(lineHeight = base.fontSize * tokens.messageLineHeightMultiplier)
}

@Composable
fun MarkdownContent(
    content: String,
    tokens: ChatVisualTokens,
    modifier: Modifier = Modifier,
    streaming: Boolean = false,
) {
    val cache = remember(streaming) { if (streaming) MarkdownStreamCache() else null }
    val state = remember(content, tokens, streaming) {
        try {
            val blocks = if (cache != null) {
                cache.update(content, tokens)
            } else {
                MarkdownStreamCache.buildStatic(content, tokens)
            }
            MarkdownContentState.Blocks(blocks)
        } catch (e: Exception) {
            cache?.reset()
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
            style = bodyStyle(tokens),
            modifier = modifier,
        )

        is MarkdownContentState.Blocks -> Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            state.blocks.forEachIndexed { index, block ->
                MarkdownBlockView(view = block, tokens = tokens, isFirst = index == 0)
            }
        }
    }
}

@Composable
private fun MarkdownBlockView(
    view: MarkdownRenderedBlock,
    tokens: ChatVisualTokens,
    isFirst: Boolean,
) {
    MarkdownBlockContentView(block = view.block, tokens = tokens, isFirst = isFirst)
}

@Composable
private fun MarkdownBlockContentView(
    block: MarkdownRenderBlock,
    tokens: ChatVisualTokens,
    isFirst: Boolean,
) {
    when (block) {
        is MarkdownRenderBlock.Heading -> {
            val style = when (block.level) {
                1 -> MaterialTheme.typography.headlineSmall
                2 -> MaterialTheme.typography.titleLarge
                3 -> MaterialTheme.typography.titleMedium
                4, 5 -> MaterialTheme.typography.titleSmall
                else -> MaterialTheme.typography.bodyLarge
            }
            Text(
                text = block.text,
                style = style.copy(fontWeight = FontWeight.Bold),
                color = tokens.markdownHeadingColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = if (isFirst) 0.dp else 12.dp, bottom = 2.dp),
            )
        }

        is MarkdownRenderBlock.Paragraph -> Text(
            text = block.text,
            style = bodyStyle(tokens),
            color = tokens.aiBubbleContent,
            modifier = Modifier.fillMaxWidth(),
        )

        is MarkdownRenderBlock.ListBlock -> Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            block.items.forEach { item ->
                val startPadding = ((item.level - 1).coerceAtLeast(0)) * 16
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = startPadding.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    ListMarker(marker = item.marker, tokens = tokens)
                    Text(
                        text = item.text,
                        color = tokens.aiBubbleContent,
                        style = bodyStyle(tokens),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        is MarkdownRenderBlock.BlockQuote -> Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .clip(RoundedCornerShape(topEnd = 10.dp, bottomEnd = 10.dp))
                .background(tokens.quoteBackground),
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(tokens.markdownQuoteBarColor),
            )
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                block.blocks.forEachIndexed { index, child ->
                    MarkdownBlockContentView(block = child, tokens = tokens, isFirst = index == 0)
                }
            }
        }

        is MarkdownRenderBlock.CodeBlock -> Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(tokens.codeCardBackground),
        ) {
            if (!block.language.isNullOrBlank()) {
                Text(
                    text = block.language,
                    color = tokens.codeCardLabel,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp),
                )
            }
            Box(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text(
                    text = block.code,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.codeCardText,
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

@Composable
private fun ListMarker(marker: String, tokens: ChatVisualTokens) {
    if (marker == "•") {
        Box(
            modifier = Modifier
                .width(18.dp)
                .height(24.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                modifier = Modifier
                    .padding(start = 4.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(tokens.markdownListMarkerColor),
            )
        }
    } else {
        Box(
            modifier = Modifier
                .padding(end = 8.dp, top = 2.dp)
                .widthIn(min = 20.dp)
                .height(20.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(tokens.brandContainer)
                .padding(horizontal = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = marker.trimEnd('.', ')'),
                color = tokens.onBrandContainer,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
