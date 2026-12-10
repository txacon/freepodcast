package com.freepodcast.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Shared "OLED Amber Studio" design tokens.
 * Every screen, modal sheet, dialog, and control reads from these tokens to preserve
 * strict visual consistency across the entire application.
 */
object StudioColors {
    val OledBlack = Color(0xFF000000)
    val NavBarSurface = Color(0xFF0A0A0C)
    val Surface = Color(0xFF121215)
    val SurfaceElevated = Color(0xFF1A1A1F)
    val Border = Color(0xFF242428)
    val Divider = Color(0xFF1C1C20)
    val Amber = Color(0xFFF2A65A)
    val OnAmber = Color(0xFF140D05)
    val AmberTint = Color(0x24F2A65A)
    val TextPrimary = Color(0xFFF4F4F5)
    val TextSecondary = Color(0xFF8E8E93)
    val TextTertiary = Color(0xFF5A5A60)
    val ErrorBg = Color(0xFF2A1416)
    val ErrorText = Color(0xFFFFB4AB)
}

private val StudioDarkColorScheme = darkColorScheme(
    primary = StudioColors.Amber,
    onPrimary = StudioColors.OnAmber,
    primaryContainer = StudioColors.AmberTint,
    onPrimaryContainer = StudioColors.Amber,
    secondary = StudioColors.Amber,
    onSecondary = StudioColors.OnAmber,
    secondaryContainer = StudioColors.SurfaceElevated,
    onSecondaryContainer = StudioColors.TextPrimary,
    background = StudioColors.OledBlack,
    onBackground = StudioColors.TextPrimary,
    surface = StudioColors.OledBlack,
    onSurface = StudioColors.TextPrimary,
    surfaceVariant = StudioColors.Surface,
    onSurfaceVariant = StudioColors.TextSecondary,
    surfaceContainerLowest = StudioColors.OledBlack,
    surfaceContainerLow = StudioColors.NavBarSurface,
    surfaceContainer = StudioColors.Surface,
    surfaceContainerHigh = StudioColors.SurfaceElevated,
    surfaceContainerHighest = Color(0xFF222228),
    outline = StudioColors.Border,
    outlineVariant = StudioColors.Divider,
    errorContainer = StudioColors.ErrorBg,
    onErrorContainer = StudioColors.ErrorText,
)

private val StudioLightColorScheme = lightColorScheme(
    primary = Color(0xFFC57428),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE5CC),
    onPrimaryContainer = Color(0xFF3E1F00),
    background = Color(0xFFFAFAFA),
    onBackground = Color(0xFF141416),
    surface = Color(0xFFFAFAFA),
    onSurface = Color(0xFF141416),
    surfaceVariant = Color(0xFFF0F0F3),
    onSurfaceVariant = Color(0xFF636369),
    outline = Color(0xFFDDDDE2),
    outlineVariant = Color(0xFFE9E9EE),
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
    val colorScheme = if (useDark) StudioDarkColorScheme else StudioLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = StudioTypography,
        content = content,
    )
}
