package com.specktest.chat.ui.theme

import androidx.compose.ui.graphics.Color

object MarkdownPalette {
    fun headingBlue(isDark: Boolean): Color = BrandPalette.colors(isDark).headingBlue

    fun linkBlue(isDark: Boolean): Color = BrandPalette.colors(isDark).linkBlue
}
