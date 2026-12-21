package com.specktest.chat.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
data class ChatVisualTokens(
    val pageBackground: Color,
    val topBarContainer: Color,
    val topBarContent: Color,
    val topBarDivider: Color,
    val surface: Color,
    val outline: Color,
    val userBubbleStart: Color,
    val userBubbleEnd: Color,
    val userBubbleContent: Color,
    val aiBubbleContainer: Color,
    val aiBubbleContent: Color,
    val aiCardBorder: Color,
    val brand: Color,
    val brandContainer: Color,
    val onBrandContainer: Color,
    val statusContent: Color,
    val errorContent: Color,
    val errorActionContent: Color,
    val emptyStateContent: Color,
    val stop: Color,
    val inputContainer: Color,
    val inputContent: Color,
    val inputPlaceholder: Color,
    val inputOutline: Color,
    val loadingIndicator: Color,
    val markdownHeadingColor: Color,
    val markdownLinkColor: Color,
    val markdownInlineCodeBackground: Color,
    val codeCardBackground: Color,
    val codeCardText: Color,
    val codeCardLabel: Color,
    val quoteBackground: Color,
    val markdownQuoteBarColor: Color,
    val markdownDividerColor: Color,
    val markdownListMarkerColor: Color,
    val drawerScrim: Color,
    val userBubbleShape: Shape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp),
    val aiCardShape: Shape = RoundedCornerShape(6.dp, 20.dp, 20.dp, 20.dp),
    val composerShape: Shape = RoundedCornerShape(26.dp),
    val capsuleShape: Shape = RoundedCornerShape(22.dp),
    val drawerShape: Shape = RoundedCornerShape(0.dp, 28.dp, 28.dp, 0.dp),
    val messageVerticalSpacing: Dp = 14.dp,
    val messageLineHeightMultiplier: Float = 1.55f,
    val bubbleMaxWidthFraction: Float = 0.78f,
    val aiRowMaxWidthFraction: Float = 0.92f,
    val avatarSize: Dp = 28.dp,
    val listContentPadding: Dp = 12.dp,
    val statusRowSpacing: Dp = 2.dp,
    val minTouchTarget: Dp = 48.dp,
)

fun buildChatVisualTokens(isDark: Boolean = false): ChatVisualTokens {
    val c = BrandPalette.colors(isDark)
    return ChatVisualTokens(
        pageBackground = c.pageBackground,
        topBarContainer = c.pageBackground,
        topBarContent = c.text,
        topBarDivider = c.outline,
        surface = c.surface,
        outline = c.outline,
        userBubbleStart = c.brandStart,
        userBubbleEnd = c.brandEnd,
        userBubbleContent = c.onBrand,
        aiBubbleContainer = c.surface,
        aiBubbleContent = c.text,
        aiCardBorder = c.outline,
        brand = c.brand,
        brandContainer = c.brandContainer,
        onBrandContainer = c.onBrandContainer,
        statusContent = c.subText,
        errorContent = c.error,
        errorActionContent = c.error,
        emptyStateContent = c.subText,
        stop = c.stop,
        inputContainer = c.surface,
        inputContent = c.text,
        inputPlaceholder = c.subText,
        inputOutline = c.outline,
        loadingIndicator = c.brand,
        markdownHeadingColor = MarkdownPalette.headingBlue(isDark),
        markdownLinkColor = MarkdownPalette.linkBlue(isDark),
        markdownInlineCodeBackground = c.inlineCodeBackground,
        codeCardBackground = c.codeBackground,
        codeCardText = c.codeText,
        codeCardLabel = c.codeLabel,
        quoteBackground = c.quoteBackground,
        markdownQuoteBarColor = c.brand,
        markdownDividerColor = c.outline,
        markdownListMarkerColor = c.brand,
        drawerScrim = c.scrim,
    )
}

val LocalChatVisualTokens = staticCompositionLocalOf { buildChatVisualTokens(isDark = false) }
