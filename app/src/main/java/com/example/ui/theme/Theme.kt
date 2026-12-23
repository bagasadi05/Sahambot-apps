package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import android.provider.Settings
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.local.AppThemeMode

val LocalReducedMotion = staticCompositionLocalOf { false }

private val TerminalDarkColorScheme = darkColorScheme(
    primary = DarkTerminalColors.electricCyan,
    onPrimary = DarkTerminalColors.obsidianBg,
    primaryContainer = DarkTerminalColors.cyanMuted,
    onPrimaryContainer = DarkTerminalColors.textPrimary,
    secondary = DarkTerminalColors.emeraldBullish,
    onSecondary = DarkTerminalColors.obsidianBg,
    secondaryContainer = DarkTerminalColors.emeraldSurface,
    onSecondaryContainer = DarkTerminalColors.textPrimary,
    tertiary = DarkTerminalColors.warmAmber,
    onTertiary = DarkTerminalColors.obsidianBg,
    tertiaryContainer = DarkTerminalColors.amberSurface,
    onTertiaryContainer = DarkTerminalColors.textPrimary,
    error = DarkTerminalColors.coralBearish,
    onError = DarkTerminalColors.obsidianBg,
    errorContainer = DarkTerminalColors.coralSurface,
    onErrorContainer = DarkTerminalColors.textPrimary,
    background = DarkTerminalColors.obsidianBg,
    onBackground = DarkTerminalColors.textPrimary,
    surface = DarkTerminalColors.obsidianBg,
    onSurface = DarkTerminalColors.textPrimary,
    surfaceVariant = DarkTerminalColors.elevatedNavy,
    onSurfaceVariant = DarkTerminalColors.textSecondary,
    surfaceDim = DarkTerminalColors.obsidianBg,
    surfaceBright = DarkTerminalColors.surfaceHighest,
    surfaceContainerLowest = DarkTerminalColors.obsidianBg,
    surfaceContainerLow = DarkTerminalColors.subtleSurface,
    surfaceContainer = DarkTerminalColors.slateSurface,
    surfaceContainerHigh = DarkTerminalColors.elevatedNavy,
    surfaceContainerHighest = DarkTerminalColors.surfaceHighest,
    outline = DarkTerminalColors.textMuted.copy(alpha = 0.50f),
    outlineVariant = DarkTerminalColors.hairlineBorder
)

private val TerminalLightColorScheme = lightColorScheme(
    primary = LightTerminalColors.electricCyan,
    onPrimary = Color.White,
    primaryContainer = LightTerminalColors.cyanMuted,
    onPrimaryContainer = LightTerminalColors.textPrimary,
    secondary = LightTerminalColors.emeraldBullish,
    onSecondary = Color.White,
    secondaryContainer = LightTerminalColors.emeraldSurface,
    onSecondaryContainer = LightTerminalColors.textPrimary,
    tertiary = LightTerminalColors.warmAmber,
    onTertiary = Color.White,
    tertiaryContainer = LightTerminalColors.amberSurface,
    onTertiaryContainer = LightTerminalColors.textPrimary,
    error = LightTerminalColors.coralBearish,
    onError = Color.White,
    errorContainer = LightTerminalColors.coralSurface,
    onErrorContainer = LightTerminalColors.textPrimary,
    background = LightTerminalColors.obsidianBg,
    onBackground = LightTerminalColors.textPrimary,
    surface = LightTerminalColors.obsidianBg,
    onSurface = LightTerminalColors.textPrimary,
    surfaceVariant = LightTerminalColors.elevatedNavy,
    onSurfaceVariant = LightTerminalColors.textSecondary,
    surfaceDim = LightTerminalColors.elevatedNavy,
    surfaceBright = LightTerminalColors.slateSurface,
    surfaceContainerLowest = LightTerminalColors.slateSurface,
    surfaceContainerLow = LightTerminalColors.subtleSurface,
    surfaceContainer = LightTerminalColors.slateSurface,
    surfaceContainerHigh = LightTerminalColors.elevatedNavy,
    surfaceContainerHighest = LightTerminalColors.surfaceHighest,
    outline = LightTerminalColors.textMuted.copy(alpha = 0.45f),
    outlineVariant = LightTerminalColors.hairlineBorder
)

val TerminalShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun resolveDarkTheme(themeMode: AppThemeMode): Boolean {
    return when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
    }
}

@Composable
fun SahamBotTheme(
    themeMode: AppThemeMode = AppThemeMode.LIGHT,
    content: @Composable () -> Unit
) {
    val useDark = resolveDarkTheme(themeMode)
    val terminalColors = if (useDark) DarkTerminalColors else LightTerminalColors
    val colorScheme = if (useDark) TerminalDarkColorScheme else TerminalLightColorScheme

    // Dynamic color intentionally disabled so market semantics (Bullish/Bearish/Warning) remain unambiguous.
    val context = LocalContext.current
    val reducedMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        }.getOrDefault(false)
    }
    CompositionLocalProvider(
        LocalTerminalColors provides terminalColors,
        LocalReducedMotion provides reducedMotion
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = TerminalShapes,
            content = content
        )
    }
}
