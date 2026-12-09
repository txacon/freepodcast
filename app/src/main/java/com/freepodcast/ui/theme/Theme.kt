package com.freepodcast.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// True OLED black palette to turn off AMOLED subpixels and maximize battery savings.
private val OledBlack = Color(0xFF000000)
private val OledSurfaceContainer = Color(0xFF0D0D0D)
private val OledSurfaceVariant = Color(0xFF161616)

private val OledDarkColorScheme = darkColorScheme(
    primary = Color(0xFF80CBC4),
    onPrimary = Color(0xFF00201E),
    background = OledBlack,
    onBackground = Color(0xFFECECEC),
    surface = OledBlack,
    onSurface = Color(0xFFECECEC),
    surfaceVariant = OledSurfaceVariant,
    onSurfaceVariant = Color(0xFFB8B8B8),
    surfaceContainer = OledSurfaceContainer,
    surfaceContainerLow = OledBlack,
    surfaceContainerHigh = OledSurfaceVariant,
)

private val MinimalLightColorScheme = lightColorScheme()

@Composable
fun FreePodcastTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) OledDarkColorScheme else MinimalLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}
