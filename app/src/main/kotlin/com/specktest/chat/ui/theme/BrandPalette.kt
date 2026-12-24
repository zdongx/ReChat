package com.specktest.chat.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

@Immutable
data class BrandColors(
    val pageBackground: Color,
    val surface: Color,
    val outline: Color,
    val text: Color,
    val subText: Color,
    val brand: Color,
    val brandStart: Color,
    val brandEnd: Color,
    val onBrand: Color,
    val brandContainer: Color,
    val onBrandContainer: Color,
    val headingBlue: Color,
    val linkBlue: Color,
    val quoteBackground: Color,
    val inlineCodeBackground: Color,
    val codeBackground: Color,
    val codeText: Color,
    val codeLabel: Color,
    val stop: Color,
    val error: Color,
    val success: Color,
    val successContainer: Color,
    val scrim: Color,
)

object BrandPalette {
    val light = BrandColors(
        pageBackground = Color(0xFFF6F8FC),
        surface = Color(0xFFFFFFFF),
        outline = Color(0xFFE6EAF2),
        text = Color(0xFF1B2233),
        subText = Color(0xFF667085),
        brand = Color(0xFF2A64F2),
        brandStart = Color(0xFF2A64F2),
        brandEnd = Color(0xFF2556DB),
        onBrand = Color(0xFFFFFFFF),
        brandContainer = Color(0xFFEDF2FF),
        onBrandContainer = Color(0xFF0B57D0),
        headingBlue = Color(0xFF0B57D0),
        linkBlue = Color(0xFF0B57D0),
        quoteBackground = Color(0xFFEEF4FF),
        inlineCodeBackground = Color(0xFFEBF0F8),
        codeBackground = Color(0xFF1D2330),
        codeText = Color(0xFFE4E9F2),
        codeLabel = Color(0xFF8B97AD),
        stop = Color(0xFFE5484D),
        error = Color(0xFFB3261E),
        success = Color(0xFF177A4C),
        successContainer = Color(0xFFE9F8F0),
        scrim = Color(0x610F172A),
    )

    val dark = BrandColors(
        pageBackground = Color(0xFF0E1118),
        surface = Color(0xFF171C27),
        outline = Color(0xFF272F3E),
        text = Color(0xFFE8ECF4),
        subText = Color(0xFF98A2B3),
        brand = Color(0xFF3A6BF0),
        brandStart = Color(0xFF3A6BF0),
        brandEnd = Color(0xFF2E58D6),
        onBrand = Color(0xFFFFFFFF),
        brandContainer = Color(0xFF1B2542),
        onBrandContainer = Color(0xFF8AB4F8),
        headingBlue = Color(0xFF8AB4F8),
        linkBlue = Color(0xFF8AB4F8),
        quoteBackground = Color(0xFF162036),
        inlineCodeBackground = Color(0xFF252D3D),
        codeBackground = Color(0xFF090C12),
        codeText = Color(0xFFE4E9F2),
        codeLabel = Color(0xFF8B97AD),
        stop = Color(0xFFE5484D),
        error = Color(0xFFFF8A8E),
        success = Color(0xFF7AD6A7),
        successContainer = Color(0xFF153326),
        scrim = Color(0x8C000000),
    )

    fun colors(isDark: Boolean): BrandColors = if (isDark) dark else light
}
