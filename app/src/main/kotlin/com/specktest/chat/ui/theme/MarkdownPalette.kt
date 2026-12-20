package com.specktest.chat.ui.theme

import androidx.compose.ui.graphics.Color

object MarkdownPalette {
    private val headingBlueLight = Color(0xFF0B57D0)
    private val headingBlueDark = Color(0xFF8AB4F8)
    private val linkBlueLight = headingBlueLight
    private val linkBlueDark = headingBlueDark

    fun headingBlue(isDark: Boolean): Color = if (isDark) headingBlueDark else headingBlueLight

    fun linkBlue(isDark: Boolean): Color = if (isDark) linkBlueDark else linkBlueLight
}
