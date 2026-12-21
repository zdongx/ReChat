package com.specktest.chat.ui.chat.markdown

import androidx.compose.runtime.Immutable
import com.specktest.chat.ui.theme.ChatVisualTokens

@Immutable
class MarkdownRenderedBlock(val block: MarkdownRenderBlock)

/**
 * Incremental render session for a streaming Markdown message.
 *
 * Keeps the parsed/rendered blocks of the stable prefix (everything before the last blank-line
 * boundary outside an unclosed code fence) and only reparses the stable growth plus the pending
 * tail on each update. Unchanged blocks keep object identity so Compose can skip them.
 */
class MarkdownStreamCache {
    private var tokensKey: ChatVisualTokens? = null
    private var lastContent: String = ""
    private var stablePrefixLength: Int = 0
    private var stableBlocks: List<MarkdownRenderBlock> = emptyList()
    private var stableViews: List<MarkdownRenderedBlock> = emptyList()
    private var lastViews: List<MarkdownRenderedBlock> = emptyList()

    fun update(content: String, tokens: ChatVisualTokens): List<MarkdownRenderedBlock> {
        if (tokens != tokensKey) {
            resetInternal(tokens)
        }
        if (content == lastContent) {
            return lastViews
        }
        if (!content.startsWith(lastContent)) {
            stablePrefixLength = 0
            stableBlocks = emptyList()
            stableViews = emptyList()
        }
        val boundary = findStableBlockBoundary(content)
        if (boundary < stablePrefixLength) {
            stablePrefixLength = 0
            stableBlocks = emptyList()
            stableViews = emptyList()
        }
        if (boundary > stablePrefixLength) {
            val segment = content.substring(stablePrefixLength, boundary)
            val newBlocks = renderBlocks(segment, tokens)
            stableBlocks = stableBlocks + newBlocks
            stableViews = stableViews + newBlocks.map { MarkdownRenderedBlock(it) }
            stablePrefixLength = boundary
        }
        val tail = content.substring(stablePrefixLength)
        val tailBlocks = renderBlocks(tail, tokens)
        val views = stableViews + tailBlocks.map { MarkdownRenderedBlock(it) }
        lastContent = content
        lastViews = views
        return views
    }

    fun reset() {
        tokensKey = null
        lastContent = ""
        stablePrefixLength = 0
        stableBlocks = emptyList()
        stableViews = emptyList()
        lastViews = emptyList()
    }

    private fun resetInternal(tokens: ChatVisualTokens) {
        reset()
        tokensKey = tokens
    }

    companion object {
        fun buildStatic(
            content: String,
            tokens: ChatVisualTokens,
        ): List<MarkdownRenderedBlock> =
            renderBlocks(content, tokens).map { MarkdownRenderedBlock(it) }
    }
}

private fun renderBlocks(
    content: String,
    tokens: ChatVisualTokens,
): List<MarkdownRenderBlock> =
    MarkdownRenderModelBuilder.build(MarkdownParser.parse(content), tokens)
