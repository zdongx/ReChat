package com.specktest.chat.ui.chat.markdown

data class MarkdownDocument(
    val blocks: List<MarkdownBlock> = emptyList(),
)

sealed interface MarkdownBlock {
    data class Heading(
        val level: Int,
        val content: List<MarkdownInline>,
    ) : MarkdownBlock

    data class Paragraph(
        val content: List<MarkdownInline>,
    ) : MarkdownBlock

    data class ListBlock(
        val items: List<ListItem>,
    ) : MarkdownBlock

    data class BlockQuote(
        val blocks: List<MarkdownBlock>,
    ) : MarkdownBlock

    data class CodeBlock(
        val language: String?,
        val code: String,
    ) : MarkdownBlock

    data object HorizontalRule : MarkdownBlock
}

data class ListItem(
    val level: Int,
    val ordered: Boolean,
    val number: Int?,
    val content: List<MarkdownInline>,
)

sealed interface MarkdownInline {
    data class Text(
        val text: String,
    ) : MarkdownInline

    data class Emphasis(
        val children: List<MarkdownInline>,
        val bold: Boolean = false,
        val italic: Boolean = false,
        val strikethrough: Boolean = false,
    ) : MarkdownInline

    data class InlineCode(
        val code: String,
    ) : MarkdownInline

    data class Link(
        val label: List<MarkdownInline>,
        val destination: String,
    ) : MarkdownInline

    data object LineBreak : MarkdownInline
}
