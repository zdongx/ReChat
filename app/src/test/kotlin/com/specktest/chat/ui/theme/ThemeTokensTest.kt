package com.specktest.chat.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class ThemeTokensTest {

    @Test
    fun lightTokenRolesMatchMaterialColorScheme() {
        val scheme = lightColorScheme()
        assertTokenRoles(buildChatVisualTokens(scheme), scheme, isDark = false)
    }

    @Test
    fun darkTokenRolesMatchMaterialColorScheme() {
        val scheme = darkColorScheme()
        assertTokenRoles(buildChatVisualTokens(scheme), scheme, isDark = true)
    }

    @Test
    fun geometryTokensHaveRequiredValues() {
        val tokens = buildChatVisualTokens(lightColorScheme())
        assertEquals(RoundedCornerShape(16.dp), tokens.bubbleShape)
        assertEquals(RoundedCornerShape(24.dp), tokens.inputShape)
        assertEquals(8.dp, tokens.messageVerticalSpacing)
        assertEquals(0.8f, tokens.bubbleMaxWidthFraction, 0.0001f)
        assertEquals(12.dp, tokens.listContentPadding)
        assertEquals(2.dp, tokens.statusRowSpacing)
        assertEquals(48.dp, tokens.minTouchTarget)
    }

    @Test
    fun lightThemeMeetsWcagContrastThresholds() {
        assertContrast(buildChatVisualTokens(lightColorScheme()), "light")
    }

    @Test
    fun darkThemeMeetsWcagContrastThresholds() {
        assertContrast(buildChatVisualTokens(darkColorScheme()), "dark")
    }

    @Test
    fun lightAndDarkThemesProduceDistinctPrimarySurfaceTokens() {
        val light = buildChatVisualTokens(lightColorScheme())
        val dark = buildChatVisualTokens(darkColorScheme())
        assertNotEquals(light.pageBackground, dark.pageBackground)
        assertNotEquals(light.userBubbleContainer, dark.userBubbleContainer)
        assertNotEquals(light.aiBubbleContainer, dark.aiBubbleContainer)
    }

    @Test
    fun markdownHeadingAndLinkColorsAreBlueAndThemeSpecific() {
        val light = buildChatVisualTokens(lightColorScheme(), isDark = false)
        val dark = buildChatVisualTokens(darkColorScheme(), isDark = true)
        listOf(
            "light heading" to light.markdownHeadingColor,
            "light link" to light.markdownLinkColor,
            "dark heading" to dark.markdownHeadingColor,
            "dark link" to dark.markdownLinkColor,
        ).forEach { (name, color) ->
            assertTrue("$name must be blue-dominant", color.blue > color.red && color.blue > color.green)
        }
        assertNotEquals(light.markdownHeadingColor, dark.markdownHeadingColor)
        assertNotEquals(light.markdownLinkColor, dark.markdownLinkColor)
        assertEquals(light.markdownHeadingColor, light.markdownLinkColor)
        assertEquals(dark.markdownHeadingColor, dark.markdownLinkColor)
    }

    @Test
    fun uiSourcesContainNoHardcodedColorValues() {
        val root = listOf(
            File("src/main/kotlin/com/specktest/chat/ui"),
            File("app/src/main/kotlin/com/specktest/chat/ui"),
        ).firstOrNull { it.exists() }
        requireNotNull(root) {
            "UI source directory not found from ${File(".").absolutePath}"
        }

        val patterns = listOf(
            Regex("""Color\(\s*0x[0-9A-Fa-f]+"""),
            Regex("""Color\.(Red|Blue|Green|White|Black|Gray|LightGray|DarkGray|Yellow|Cyan|Magenta|Transparent)"""),
            Regex("""#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?\b"""),
        )

        val offenders = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name != "MarkdownPalette.kt" }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { index, line ->
                    if (patterns.any { it.containsMatchIn(line) }) {
                        "${file.relativeTo(root)}:${index + 1}: ${line.trim()}"
                    } else {
                        null
                    }
                }
            }
            .toList()

        assertTrue(
            "Hardcoded color literals found in UI sources:\n${offenders.joinToString("\n")}",
            offenders.isEmpty(),
        )
    }

    private fun assertTokenRoles(tokens: ChatVisualTokens, scheme: ColorScheme, isDark: Boolean) {
        assertEquals(scheme.background, tokens.pageBackground)
        assertEquals(scheme.surface, tokens.topBarContainer)
        assertEquals(scheme.onSurface, tokens.topBarContent)
        assertEquals(scheme.primary, tokens.userBubbleContainer)
        assertEquals(scheme.onPrimary, tokens.userBubbleContent)
        assertEquals(scheme.surfaceContainerHigh, tokens.aiBubbleContainer)
        assertEquals(scheme.onSurface, tokens.aiBubbleContent)
        assertEquals(scheme.onSurfaceVariant, tokens.statusContent)
        assertEquals(scheme.error, tokens.errorContent)
        assertEquals(scheme.error, tokens.errorActionContent)
        assertEquals(scheme.onSurfaceVariant, tokens.emptyStateContent)
        assertEquals(scheme.surfaceContainerLow, tokens.inputContainer)
        assertEquals(scheme.onSurface, tokens.inputContent)
        assertEquals(scheme.onSurfaceVariant, tokens.inputPlaceholder)
        assertEquals(scheme.outline, tokens.inputOutline)
        assertEquals(scheme.primary, tokens.loadingIndicator)
        assertEquals(MarkdownPalette.headingBlue(isDark), tokens.markdownHeadingColor)
        assertEquals(MarkdownPalette.linkBlue(isDark), tokens.markdownLinkColor)
        assertEquals(scheme.surfaceContainerHighest, tokens.markdownInlineCodeBackground)
        assertEquals(scheme.surfaceContainerHighest, tokens.markdownCodeBlockBackground)
        assertEquals(scheme.outlineVariant, tokens.markdownQuoteBarColor)
        assertEquals(scheme.outlineVariant, tokens.markdownDividerColor)
        assertEquals(scheme.onSurfaceVariant, tokens.markdownListMarkerColor)
    }

    private fun assertContrast(tokens: ChatVisualTokens, theme: String) {
        assertTextContrast(theme, "topBarContent/topBarContainer", tokens.topBarContent, tokens.topBarContainer)
        assertTextContrast(theme, "userBubbleContent/userBubbleContainer", tokens.userBubbleContent, tokens.userBubbleContainer)
        assertTextContrast(theme, "aiBubbleContent/aiBubbleContainer", tokens.aiBubbleContent, tokens.aiBubbleContainer)
        assertTextContrast(theme, "statusContent/pageBackground", tokens.statusContent, tokens.pageBackground)
        assertTextContrast(theme, "errorContent/pageBackground", tokens.errorContent, tokens.pageBackground)
        assertTextContrast(theme, "errorActionContent/pageBackground", tokens.errorActionContent, tokens.pageBackground)
        assertTextContrast(theme, "emptyStateContent/pageBackground", tokens.emptyStateContent, tokens.pageBackground)
        assertTextContrast(theme, "inputContent/inputContainer", tokens.inputContent, tokens.inputContainer)
        assertTextContrast(theme, "inputPlaceholder/inputContainer", tokens.inputPlaceholder, tokens.inputContainer)
        assertTextContrast(theme, "markdownHeadingColor/aiBubbleContainer", tokens.markdownHeadingColor, tokens.aiBubbleContainer)
        assertTextContrast(theme, "markdownLinkColor/aiBubbleContainer", tokens.markdownLinkColor, tokens.aiBubbleContainer)

        assertNonTextContrast(theme, "inputOutline/pageBackground", tokens.inputOutline, tokens.pageBackground)
        assertNonTextContrast(theme, "inputOutline/inputContainer", tokens.inputOutline, tokens.inputContainer)
        assertNonTextContrast(theme, "loadingIndicator/pageBackground", tokens.loadingIndicator, tokens.pageBackground)

        assertNotEquals("$theme aiBubbleContainer must differ from pageBackground", tokens.pageBackground, tokens.aiBubbleContainer)
    }

    private fun assertTextContrast(theme: String, pair: String, foreground: Color, background: Color) {
        val ratio = contrastRatio(foreground, background)
        assertTrue(
            "$theme $pair contrast $ratio is below 4.5:1",
            ratio >= 4.5,
        )
    }

    private fun assertNonTextContrast(theme: String, pair: String, foreground: Color, background: Color) {
        val ratio = contrastRatio(foreground, background)
        assertTrue(
            "$theme $pair contrast $ratio is below 3.0:1",
            ratio >= 3.0,
        )
    }

    private fun contrastRatio(first: Color, second: Color): Double {
        val l1 = luminance(first)
        val l2 = luminance(second)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun luminance(color: Color): Double {
        val argb = color.toArgb()
        val red = ((argb shr 16) and 0xFF) / 255.0
        val green = ((argb shr 8) and 0xFF) / 255.0
        val blue = (argb and 0xFF) / 255.0
        return 0.2126 * linearize(red) + 0.7152 * linearize(green) + 0.0722 * linearize(blue)
    }

    private fun linearize(channel: Double): Double =
        if (channel <= 0.03928) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)
}
