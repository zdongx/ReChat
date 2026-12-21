package com.specktest.chat.ui.chat.markdown

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.specktest.chat.ui.theme.ChatVisualTokens

enum class MarkdownSemanticStyle {
    HEADING,
    BODY,
    LIST_MARKER,
    QUOTE,
    CODE_BLOCK,
    DIVIDER,
}

data class RenderListItem(
    val level: Int,
    val marker: String,
    val text: AnnotatedString,
)

sealed interface MarkdownRenderBlock {
    data class Heading(
        val level: Int,
        val text: AnnotatedString,
        val semanticStyle: MarkdownSemanticStyle = MarkdownSemanticStyle.HEADING,
    ) : MarkdownRenderBlock

    data class Paragraph(
        val text: AnnotatedString,
    ) : MarkdownRenderBlock

    data class ListBlock(
        val items: List<RenderListItem>,
    ) : MarkdownRenderBlock

    data class BlockQuote(
        val blocks: List<MarkdownRenderBlock>,
    ) : MarkdownRenderBlock

    data class CodeBlock(
        val language: String?,
        val code: String,
    ) : MarkdownRenderBlock

    data object HorizontalRule : MarkdownRenderBlock
}

object MarkdownRenderModelBuilder {
    fun build(
        document: MarkdownDocument,
        tokens: ChatVisualTokens,
    ): List<MarkdownRenderBlock> = buildBlocks(document.blocks, tokens)

    fun buildBlocks(
        blocks: List<MarkdownBlock>,
        tokens: ChatVisualTokens,
    ): List<MarkdownRenderBlock> = blocks.map { block -> buildBlock(block, tokens) }

    private fun buildBlock(
        block: MarkdownBlock,
        tokens: ChatVisualTokens,
    ): MarkdownRenderBlock = when (block) {
        is MarkdownBlock.Heading -> MarkdownRenderBlock.Heading(
            level = block.level,
            text = buildInlineText(
                inlines = block.content,
                tokens = tokens,
                baseStyle = SpanStyle(
                    color = tokens.markdownHeadingColor,
                    fontWeight = FontWeight.Bold,
                ),
            ),
            semanticStyle = MarkdownSemanticStyle.HEADING,
        )

        is MarkdownBlock.Paragraph -> MarkdownRenderBlock.Paragraph(
            text = buildInlineText(
                inlines = block.content,
                tokens = tokens,
                baseStyle = SpanStyle(color = tokens.aiBubbleContent),
            ),
        )

        is MarkdownBlock.ListBlock -> MarkdownRenderBlock.ListBlock(
            items = block.items.map { item ->
                RenderListItem(
                    level = item.level,
                    marker = if (item.ordered) "${item.number ?: 1}." else "•",
                    text = buildInlineText(
                        inlines = item.content,
                        tokens = tokens,
                        baseStyle = SpanStyle(color = tokens.aiBubbleContent),
                    ),
                )
            },
        )

        is MarkdownBlock.BlockQuote -> MarkdownRenderBlock.BlockQuote(
            blocks = block.blocks.map { child -> buildBlock(child, tokens) },
        )

        is MarkdownBlock.CodeBlock -> MarkdownRenderBlock.CodeBlock(
            language = block.language,
            code = block.code,
        )

        MarkdownBlock.HorizontalRule -> MarkdownRenderBlock.HorizontalRule
    }

    private fun buildInlineText(
        inlines: List<MarkdownInline>,
        tokens: ChatVisualTokens,
        baseStyle: SpanStyle,
    ): AnnotatedString {
        val builder = InlineSpanBuilder(tokens)
        builder.append(inlines)
        return builder.build(baseStyle)
    }

    private class InlineSpanBuilder(
        private val tokens: ChatVisualTokens,
    ) {
        private val text = StringBuilder()
        private val spans = mutableListOf<AnnotatedString.Range<SpanStyle>>()

        fun append(inlines: List<MarkdownInline>) {
            for (inline in inlines) {
                when (inline) {
                    is MarkdownInline.Text -> text.append(inline.text)
                    MarkdownInline.LineBreak -> text.append('\n')
                    is MarkdownInline.Emphasis -> appendStyled(
                        nodes = inline.children,
                        style = SpanStyle(
                            fontWeight = if (inline.bold) FontWeight.Bold else null,
                            fontStyle = if (inline.italic) FontStyle.Italic else null,
                            textDecoration = if (inline.strikethrough) {
                                TextDecoration.LineThrough
                            } else {
                                null
                            },
                        ),
                    )

                    is MarkdownInline.InlineCode -> {
                        val start = text.length
                        text.append(inline.code)
                        if (inline.code.isNotEmpty()) {
                            spans.add(
                                AnnotatedString.Range(
                                    SpanStyle(
                                        fontFamily = FontFamily.Monospace,
                                        background = tokens.markdownInlineCodeBackground,
                                    ),
                                    start,
                                    text.length,
                                ),
                            )
                        }
                    }

                    is MarkdownInline.Link -> appendStyled(
                        nodes = inline.label,
                        style = SpanStyle(
                            color = tokens.markdownLinkColor,
                            textDecoration = TextDecoration.Underline,
                        ),
                    )
                }
            }
        }

        private fun appendStyled(
            nodes: List<MarkdownInline>,
            style: SpanStyle,
        ) {
            val start = text.length
            val rangeIndex = spans.size
            spans.add(AnnotatedString.Range(style, start, start))
            append(nodes)
            spans[rangeIndex] = AnnotatedString.Range(style, start, text.length)
        }

        fun build(baseStyle: SpanStyle): AnnotatedString {
            val length = text.length
            val allSpans = ArrayList<AnnotatedString.Range<SpanStyle>>(spans.size + 1)
            if (length > 0) {
                allSpans.add(AnnotatedString.Range(baseStyle, 0, length))
            }
            allSpans.addAll(spans)
            return AnnotatedString(text.toString(), allSpans)
        }
    }
}
