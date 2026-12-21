package com.specktest.chat.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

private fun brandColorScheme(isDark: Boolean): ColorScheme {
    val c = BrandPalette.colors(isDark)
    return if (isDark) {
        darkColorScheme(
            primary = c.brand,
            onPrimary = c.onBrand,
            background = c.pageBackground,
            onBackground = c.text,
            surface = c.surface,
            onSurface = c.text,
            onSurfaceVariant = c.subText,
            outline = c.outline,
            error = c.error,
        )
    } else {
        lightColorScheme(
            primary = c.brand,
            onPrimary = c.onBrand,
            background = c.pageBackground,
            onBackground = c.text,
            surface = c.surface,
            onSurface = c.text,
            onSurfaceVariant = c.subText,
            outline = c.outline,
            error = c.error,
        )
    }
}

@Composable
fun SpeckTestTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val visualTokens = buildChatVisualTokens(darkTheme)
    MaterialTheme(
        colorScheme = brandColorScheme(darkTheme),
    ) {
        CompositionLocalProvider(
            LocalChatVisualTokens provides visualTokens,
            content = content,
        )
    }
}
