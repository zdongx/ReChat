package com.specktest.chat.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
data class ChatVisualTokens(
    val pageBackground: Color,
    val topBarContainer: Color,
    val topBarContent: Color,
    val userBubbleContainer: Color,
    val userBubbleContent: Color,
    val aiBubbleContainer: Color,
    val aiBubbleContent: Color,
    val statusContent: Color,
    val errorContent: Color,
    val errorActionContent: Color,
    val emptyStateContent: Color,
    val inputContainer: Color,
    val inputContent: Color,
    val inputPlaceholder: Color,
    val inputOutline: Color,
    val loadingIndicator: Color,
    val markdownHeadingColor: Color,
    val markdownLinkColor: Color,
    val markdownInlineCodeBackground: Color,
    val markdownCodeBlockBackground: Color,
    val markdownQuoteBarColor: Color,
    val markdownDividerColor: Color,
    val markdownListMarkerColor: Color,
    val bubbleShape: Shape = RoundedCornerShape(16.dp),
    val inputShape: Shape = RoundedCornerShape(24.dp),
    val messageVerticalSpacing: Dp = 8.dp,
    val bubbleMaxWidthFraction: Float = 0.8f,
    val listContentPadding: Dp = 12.dp,
    val statusRowSpacing: Dp = 2.dp,
    val minTouchTarget: Dp = 48.dp,
)

fun buildChatVisualTokens(
    colorScheme: ColorScheme,
    isDark: Boolean = colorScheme.background.luminance() < 0.5f,
): ChatVisualTokens = ChatVisualTokens(
    pageBackground = colorScheme.background,
    topBarContainer = colorScheme.surface,
    topBarContent = colorScheme.onSurface,
    userBubbleContainer = colorScheme.primary,
    userBubbleContent = colorScheme.onPrimary,
    aiBubbleContainer = colorScheme.surfaceContainerHigh,
    aiBubbleContent = colorScheme.onSurface,
    statusContent = colorScheme.onSurfaceVariant,
    errorContent = colorScheme.error,
    errorActionContent = colorScheme.error,
    emptyStateContent = colorScheme.onSurfaceVariant,
    inputContainer = colorScheme.surfaceContainerLow,
    inputContent = colorScheme.onSurface,
    inputPlaceholder = colorScheme.onSurfaceVariant,
    inputOutline = colorScheme.outline,
    loadingIndicator = colorScheme.primary,
    markdownHeadingColor = MarkdownPalette.headingBlue(isDark),
    markdownLinkColor = MarkdownPalette.linkBlue(isDark),
    markdownInlineCodeBackground = colorScheme.surfaceContainerHighest,
    markdownCodeBlockBackground = colorScheme.surfaceContainerHighest,
    markdownQuoteBarColor = colorScheme.outlineVariant,
    markdownDividerColor = colorScheme.outlineVariant,
    markdownListMarkerColor = colorScheme.onSurfaceVariant,
)

val LocalChatVisualTokens = staticCompositionLocalOf { buildChatVisualTokens(lightColorScheme()) }
