package com.specktest.chat.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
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

    private val light = buildChatVisualTokens(isDark = false)
    private val dark = buildChatVisualTokens(isDark = true)

    @Test
    fun lightTokenRolesMatchBrandPalette() {
        assertTokenRoles(light, BrandPalette.light, isDark = false)
    }

    @Test
    fun darkTokenRolesMatchBrandPalette() {
        assertTokenRoles(dark, BrandPalette.dark, isDark = true)
    }

    @Test
    fun geometryAndTypographyTokensHaveRequiredValues() {
        assertEquals(RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp), light.userBubbleShape)
        assertEquals(RoundedCornerShape(6.dp, 20.dp, 20.dp, 20.dp), light.aiCardShape)
        assertEquals(RoundedCornerShape(26.dp), light.composerShape)
        assertEquals(RoundedCornerShape(22.dp), light.capsuleShape)
        assertEquals(RoundedCornerShape(0.dp, 28.dp, 28.dp, 0.dp), light.drawerShape)
        assertEquals(14.dp, light.messageVerticalSpacing)
        assertTrue(light.messageVerticalSpacing >= 12.dp)
        assertEquals(1.55f, light.messageLineHeightMultiplier, 0.0001f)
        assertTrue(light.messageLineHeightMultiplier >= 1.5f)
        assertEquals(0.78f, light.bubbleMaxWidthFraction, 0.0001f)
        assertEquals(0.92f, light.aiRowMaxWidthFraction, 0.0001f)
        assertEquals(28.dp, light.avatarSize)
        assertEquals(12.dp, light.listContentPadding)
        assertEquals(2.dp, light.statusRowSpacing)
        assertEquals(48.dp, light.minTouchTarget)
        assertEquals(light.messageVerticalSpacing, dark.messageVerticalSpacing)
        assertEquals(light.messageLineHeightMultiplier, dark.messageLineHeightMultiplier, 0.0001f)
    }

    @Test
    fun lightThemeMeetsContrastThresholds() {
        assertContrast(light, "light")
    }

    @Test
    fun darkThemeMeetsContrastThresholds() {
        assertContrast(dark, "dark")
    }

    @Test
    fun lightAndDarkThemesDifferForEveryThemeSpecificRole() {
        assertNotEquals(light.pageBackground, dark.pageBackground)
        assertNotEquals(light.surface, dark.surface)
        assertNotEquals(light.outline, dark.outline)
        assertNotEquals(light.aiBubbleContainer, dark.aiBubbleContainer)
        assertNotEquals(light.brand, dark.brand)
        assertNotEquals(light.brandContainer, dark.brandContainer)
        assertNotEquals(light.quoteBackground, dark.quoteBackground)
        assertNotEquals(light.markdownInlineCodeBackground, dark.markdownInlineCodeBackground)
        assertNotEquals(light.codeCardBackground, dark.codeCardBackground)
        assertNotEquals(light.markdownHeadingColor, dark.markdownHeadingColor)
        assertNotEquals(light.markdownLinkColor, dark.markdownLinkColor)
        assertNotEquals(light.drawerScrim, dark.drawerScrim)
        assertNotEquals(light.successContent, dark.successContent)
        assertNotEquals(light.successContainer, dark.successContainer)
    }

    @Test
    fun brandAndMarkdownBluesAreBlueDominantInBothThemes() {
        listOf(
            "light brand" to light.brand,
            "dark brand" to dark.brand,
            "light heading" to light.markdownHeadingColor,
            "dark heading" to dark.markdownHeadingColor,
            "light link" to light.markdownLinkColor,
            "dark link" to dark.markdownLinkColor,
            "light gradient start" to light.userBubbleStart,
            "light gradient end" to light.userBubbleEnd,
            "dark gradient start" to dark.userBubbleStart,
            "dark gradient end" to dark.userBubbleEnd,
        ).forEach { (name, color) ->
            assertTrue("$name must be blue-dominant", color.blue > color.red && color.blue > color.green)
        }
    }

    @Test
    fun successStatusTokensMeetContrastAndDifferBetweenThemes() {
        assertTrue(contrastRatio(light.successContent, light.successContainer) >= 4.5)
        assertTrue(contrastRatio(dark.successContent, dark.successContainer) >= 4.5)
        assertNotEquals(light.successContent, light.successContainer)
        assertNotEquals(dark.successContent, dark.successContainer)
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

        // ChatIcons.kt only uses an opaque placeholder fill that every call site re-tints from tokens.
        val allowed = setOf("BrandPalette.kt", "MarkdownPalette.kt", "ChatIcons.kt")
        val patterns = listOf(
            Regex("""Color\(\s*0x[0-9A-Fa-f]+"""),
            Regex("""Color\.(Red|Blue|Green|White|Black|Gray|LightGray|DarkGray|Yellow|Cyan|Magenta|Transparent)"""),
            Regex("""#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?\b"""),
        )

        val offenders = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name !in allowed }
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

    private fun assertTokenRoles(tokens: ChatVisualTokens, colors: BrandColors, isDark: Boolean) {
        assertEquals(colors.pageBackground, tokens.pageBackground)
        assertEquals(colors.pageBackground, tokens.topBarContainer)
        assertEquals(colors.text, tokens.topBarContent)
        assertEquals(colors.outline, tokens.topBarDivider)
        assertEquals(colors.surface, tokens.surface)
        assertEquals(colors.outline, tokens.outline)
        assertEquals(colors.brandStart, tokens.userBubbleStart)
        assertEquals(colors.brandEnd, tokens.userBubbleEnd)
        assertEquals(colors.onBrand, tokens.userBubbleContent)
        assertEquals(colors.surface, tokens.aiBubbleContainer)
        assertEquals(colors.text, tokens.aiBubbleContent)
        assertEquals(colors.outline, tokens.aiCardBorder)
        assertEquals(colors.brand, tokens.brand)
        assertEquals(colors.brandContainer, tokens.brandContainer)
        assertEquals(colors.onBrandContainer, tokens.onBrandContainer)
        assertEquals(colors.subText, tokens.statusContent)
        assertEquals(colors.error, tokens.errorContent)
        assertEquals(colors.error, tokens.errorActionContent)
        assertEquals(colors.success, tokens.successContent)
        assertEquals(colors.successContainer, tokens.successContainer)
        assertEquals(colors.subText, tokens.emptyStateContent)
        assertEquals(colors.stop, tokens.stop)
        assertEquals(colors.surface, tokens.inputContainer)
        assertEquals(colors.text, tokens.inputContent)
        assertEquals(colors.subText, tokens.inputPlaceholder)
        assertEquals(colors.outline, tokens.inputOutline)
        assertEquals(colors.brand, tokens.loadingIndicator)
        assertEquals(MarkdownPalette.headingBlue(isDark), tokens.markdownHeadingColor)
        assertEquals(MarkdownPalette.linkBlue(isDark), tokens.markdownLinkColor)
        assertEquals(colors.headingBlue, tokens.markdownHeadingColor)
        assertEquals(colors.inlineCodeBackground, tokens.markdownInlineCodeBackground)
        assertEquals(colors.codeBackground, tokens.codeCardBackground)
        assertEquals(colors.codeText, tokens.codeCardText)
        assertEquals(colors.codeLabel, tokens.codeCardLabel)
        assertEquals(colors.quoteBackground, tokens.quoteBackground)
        assertEquals(colors.brand, tokens.markdownQuoteBarColor)
        assertEquals(colors.outline, tokens.markdownDividerColor)
        assertEquals(colors.brand, tokens.markdownListMarkerColor)
        assertEquals(colors.scrim, tokens.drawerScrim)
    }

    private fun assertContrast(tokens: ChatVisualTokens, theme: String) {
        // Text >= 4.5:1
        text(theme, "userBubbleContent/userBubbleStart", tokens.userBubbleContent, tokens.userBubbleStart)
        text(theme, "userBubbleContent/userBubbleEnd", tokens.userBubbleContent, tokens.userBubbleEnd)
        text(theme, "aiBubbleContent/aiBubbleContainer", tokens.aiBubbleContent, tokens.aiBubbleContainer)
        text(theme, "topBarContent/topBarContainer", tokens.topBarContent, tokens.topBarContainer)
        text(theme, "statusContent/pageBackground", tokens.statusContent, tokens.pageBackground)
        text(theme, "statusContent/surface", tokens.statusContent, tokens.surface)
        text(theme, "errorContent/pageBackground", tokens.errorContent, tokens.pageBackground)
        text(theme, "errorContent/surface", tokens.errorContent, tokens.surface)
        text(theme, "successContent/successContainer", tokens.successContent, tokens.successContainer)
        text(theme, "emptyStateContent/pageBackground", tokens.emptyStateContent, tokens.pageBackground)
        text(theme, "onBrandContainer/brandContainer", tokens.onBrandContainer, tokens.brandContainer)
        text(theme, "markdownHeadingColor/aiBubbleContainer", tokens.markdownHeadingColor, tokens.aiBubbleContainer)
        text(theme, "markdownHeadingColor/quoteBackground", tokens.markdownHeadingColor, tokens.quoteBackground)
        text(theme, "markdownLinkColor/aiBubbleContainer", tokens.markdownLinkColor, tokens.aiBubbleContainer)
        text(theme, "markdownLinkColor/quoteBackground", tokens.markdownLinkColor, tokens.quoteBackground)
        text(theme, "aiBubbleContent/quoteBackground", tokens.aiBubbleContent, tokens.quoteBackground)
        text(theme, "aiBubbleContent/inlineCodeBackground", tokens.aiBubbleContent, tokens.markdownInlineCodeBackground)
        text(theme, "codeCardText/codeCardBackground", tokens.codeCardText, tokens.codeCardBackground)
        text(theme, "codeCardLabel/codeCardBackground", tokens.codeCardLabel, tokens.codeCardBackground)
        text(theme, "inputContent/inputContainer", tokens.inputContent, tokens.inputContainer)
        text(theme, "inputPlaceholder/inputContainer", tokens.inputPlaceholder, tokens.inputContainer)
        text(theme, "drawerSearchContent/brandContainer", tokens.onBrandContainer, tokens.brandContainer)

        // Non-text >= 3:1
        nonText(theme, "white/stop", Color.White, tokens.stop)
        nonText(theme, "brand/pageBackground", tokens.brand, tokens.pageBackground)
        nonText(theme, "brand/surface", tokens.brand, tokens.surface)
        nonText(theme, "loadingIndicator/pageBackground", tokens.loadingIndicator, tokens.pageBackground)

        assertNotEquals("$theme aiBubbleContainer must differ from pageBackground", tokens.pageBackground, tokens.aiBubbleContainer)
    }

    private fun text(theme: String, pair: String, foreground: Color, background: Color) {
        val ratio = contrastRatio(foreground, background)
        assertTrue("$theme $pair contrast $ratio is below 4.5:1", ratio >= 4.5)
    }

    private fun nonText(theme: String, pair: String, foreground: Color, background: Color) {
        val ratio = contrastRatio(foreground, background)
        assertTrue("$theme $pair contrast $ratio is below 3.0:1", ratio >= 3.0)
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
