package com.freepodcast.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Immutable
data class StudioPalette(
    val oledBlack: Color,
    val navBarSurface: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val border: Color,
    val divider: Color,
    val amber: Color,
    val onAmber: Color,
    val amberTint: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val errorBg: Color,
    val errorText: Color,
)

private val DarkStudioPalette = StudioPalette(
    oledBlack = Color(0xFF000000),
    navBarSurface = Color(0xFF0A0A0C),
    surface = Color(0xFF121215),
    surfaceElevated = Color(0xFF1A1A1F),
    border = Color(0xFF242428),
    divider = Color(0xFF1C1C20),
    amber = Color(0xFFF2A65A),
    onAmber = Color(0xFF140D05),
    amberTint = Color(0x24F2A65A),
    textPrimary = Color(0xFFF4F4F5),
    textSecondary = Color(0xFF8E8E93),
    textTertiary = Color(0xFF5A5A60),
    errorBg = Color(0xFF2A1416),
    errorText = Color(0xFFFFB4AB),
)

private val LightStudioPalette = StudioPalette(
    oledBlack = Color(0xFFF4F1EA),
    navBarSurface = Color(0xFFFBF9F5),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFEAE5DC),
    border = Color(0xFFDDD6C9),
    divider = Color(0xFFE7E1D6),
    amber = Color(0xFFB86016),
    onAmber = Color(0xFFFFFFFF),
    amberTint = Color(0x1FB86016),
    textPrimary = Color(0xFF181614),
    textSecondary = Color(0xFF5E5952),
    textTertiary = Color(0xFF8E887F),
    errorBg = Color(0xFFFDECEE),
    errorText = Color(0xFFA61D2B),
)

private val LocalStudioPalette = staticCompositionLocalOf { DarkStudioPalette }

/**
 * Dynamic "OLED Amber Studio" / "Warm Studio Light" design tokens.
 * Every screen, modal sheet, dialog, and control reads from these theme-aware tokens so
 * switching between OLED Black, Light, and System updates the entire app coherently.
 */
object StudioColors {
    val OledBlack: Color
        @Composable @ReadOnlyComposable get() = LocalStudioPalette.current.oledBlack
    val NavBarSurface: Color
        @Composable @ReadOnlyComposable get() = LocalStudioPalette.current.navBarSurface
    val Surface: Color
        @Composable @ReadOnlyComposable get() = LocalStudioPalette.current.surface
    val SurfaceElevated: Color
        @Composable @ReadOnlyComposable get() = LocalStudioPalette.current.surfaceElevated
    val Border: Color
        @Composable @ReadOnlyComposable get() = LocalStudioPalette.current.border
    val Divider: Color
        @Composable @ReadOnlyComposable get() = LocalStudioPalette.current.divider
    val Amber: Color
        @Composable @ReadOnlyComposable get() = LocalStudioPalette.current.amber
    val OnAmber: Color
        @Composable @ReadOnlyComposable get() = LocalStudioPalette.current.onAmber
    val AmberTint: Color
        @Composable @ReadOnlyComposable get() = LocalStudioPalette.current.amberTint
    val TextPrimary: Color
        @Composable @ReadOnlyComposable get() = LocalStudioPalette.current.textPrimary
    val TextSecondary: Color
        @Composable @ReadOnlyComposable get() = LocalStudioPalette.current.textSecondary
    val TextTertiary: Color
        @Composable @ReadOnlyComposable get() = LocalStudioPalette.current.textTertiary
    val ErrorBg: Color
        @Composable @ReadOnlyComposable get() = LocalStudioPalette.current.errorBg
    val ErrorText: Color
        @Composable @ReadOnlyComposable get() = LocalStudioPalette.current.errorText
}

private val StudioDarkColorScheme = darkColorScheme(
    primary = DarkStudioPalette.amber,
    onPrimary = DarkStudioPalette.onAmber,
    primaryContainer = DarkStudioPalette.amberTint,
    onPrimaryContainer = DarkStudioPalette.amber,
    secondary = DarkStudioPalette.amber,
    onSecondary = DarkStudioPalette.onAmber,
    secondaryContainer = DarkStudioPalette.surfaceElevated,
    onSecondaryContainer = DarkStudioPalette.textPrimary,
    background = DarkStudioPalette.oledBlack,
    onBackground = DarkStudioPalette.textPrimary,
    surface = DarkStudioPalette.oledBlack,
    onSurface = DarkStudioPalette.textPrimary,
    surfaceVariant = DarkStudioPalette.surface,
    onSurfaceVariant = DarkStudioPalette.textSecondary,
    surfaceContainerLowest = DarkStudioPalette.oledBlack,
    surfaceContainerLow = DarkStudioPalette.navBarSurface,
    surfaceContainer = DarkStudioPalette.surface,
    surfaceContainerHigh = DarkStudioPalette.surfaceElevated,
    surfaceContainerHighest = Color(0xFF222228),
    outline = DarkStudioPalette.border,
    outlineVariant = DarkStudioPalette.divider,
    errorContainer = DarkStudioPalette.errorBg,
    onErrorContainer = DarkStudioPalette.errorText,
)

private val StudioLightColorScheme = lightColorScheme(
    primary = LightStudioPalette.amber,
    onPrimary = LightStudioPalette.onAmber,
    primaryContainer = LightStudioPalette.amberTint,
    onPrimaryContainer = LightStudioPalette.amber,
    secondary = LightStudioPalette.amber,
    onSecondary = LightStudioPalette.onAmber,
    secondaryContainer = LightStudioPalette.surfaceElevated,
    onSecondaryContainer = LightStudioPalette.textPrimary,
    background = LightStudioPalette.oledBlack,
    onBackground = LightStudioPalette.textPrimary,
    surface = LightStudioPalette.surface,
    onSurface = LightStudioPalette.textPrimary,
    surfaceVariant = LightStudioPalette.surfaceElevated,
    onSurfaceVariant = LightStudioPalette.textSecondary,
    surfaceContainerLowest = LightStudioPalette.oledBlack,
    surfaceContainerLow = LightStudioPalette.navBarSurface,
    surfaceContainer = LightStudioPalette.surface,
    surfaceContainerHigh = LightStudioPalette.surfaceElevated,
    surfaceContainerHighest = Color(0xFFE6E3DC),
    outline = LightStudioPalette.border,
    outlineVariant = LightStudioPalette.divider,
    errorContainer = LightStudioPalette.errorBg,
    onErrorContainer = LightStudioPalette.errorText,
)

private val StudioTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.4).sp,
    ),
    titleMedium = TextStyle(
        fontSize = 17.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp,
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Medium,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodySmall = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal,
    ),
    labelLarge = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.1.sp,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.2.sp,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.25.sp,
    ),
)

@Composable
fun FreePodcastTheme(
    darkTheme: Boolean = true,
    followSystemTheme: Boolean = false,
    content: @Composable () -> Unit,
) {
    val useDark = if (followSystemTheme) isSystemInDarkTheme() else darkTheme
    val palette = if (useDark) DarkStudioPalette else LightStudioPalette
    val colorScheme = if (useDark) StudioDarkColorScheme else StudioLightColorScheme

    CompositionLocalProvider(LocalStudioPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = StudioTypography,
            content = content,
        )
    }
}
