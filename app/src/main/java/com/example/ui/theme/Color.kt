package com.example.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class TerminalColors(
    val isDark: Boolean,
    val obsidianBg: Color,
    val subtleSurface: Color,
    val slateSurface: Color,
    val elevatedNavy: Color,
    val surfaceHighest: Color,
    val hairlineBorder: Color,
    val electricCyan: Color,
    val cyanMuted: Color,
    val emeraldBullish: Color,
    val emeraldSurface: Color,
    val coralBearish: Color,
    val coralSurface: Color,
    val warmAmber: Color,
    val amberSurface: Color,
    val violetPoc: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val headerGradientStart: Color,
    val headerGradientMid: Color,
    val headerGradientEnd: Color,
    val headerOnSurface: Color,
    val headerLiveDot: Color,
    val regimeRiskOnStart: Color,
    val regimeRiskOnEnd: Color,
    val regimeDefensiveStart: Color,
    val regimeDefensiveEnd: Color,
    val portfolioHeroStart: Color,
    val portfolioHeroMid: Color,
    val portfolioHeroEnd: Color,
    val heroScrimStart: Color = Color(0xE60B1520),
    val heroScrimMid: Color = Color(0xBD0B1520),
    val heroScrimEnd: Color = Color(0x730B1520),
    val heroOnDarkPrimary: Color = Color(0xFFF8FAFC),
    val heroOnDarkSecondary: Color = Color(0xFFE2E8F0),
    val heroOnDarkMuted: Color = Color(0xFFCBD5E1)
)

// Editorial Deep Pine-Slate Dark Mode (calm contrast, zero harsh neon-AI glow, >= 4.5:1 WCAG AA)
val DarkTerminalColors = TerminalColors(
    isDark = true,
    obsidianBg = Color(0xFF090B0E),        // Pure sleek Robinhood/Stockbit obsidian canvas
    subtleSurface = Color(0xFF101319),     // Subtle nested container
    slateSurface = Color(0xFF14181F),      // Borderless charcoal card surface (Dribbble ref)
    elevatedNavy = Color(0xFF1E242E),      // Elevated pill/chip surface
    surfaceHighest = Color(0xFF28303D),    // Hover/active pill surface
    hairlineBorder = Color(0xFF232A36),    // Whisper-thin divider
    electricCyan = Color(0xFF38BDF8),      // Crisp Electric Sky Blue primary interactive accent (distinct from bullish green)
    cyanMuted = Color(0xFF0C2638),         // Deep ocean tonal container
    emeraldBullish = Color(0xFF00E676),    // Crisp bullish green
    emeraldSurface = Color(0xFF0D2E1E),    // Subtle green pill bg
    coralBearish = Color(0xFFFF4D6A),      // Crisp bearish coral red
    coralSurface = Color(0xFF33151D),      // Subtle red pill bg
    warmAmber = Color(0xFFFFB547),         // Clean amber warning
    amberSurface = Color(0xFF332510),      // Subtle amber pill bg
    violetPoc = Color(0xFF9E86FF),         // Modern lavender/violet accent
    textPrimary = Color(0xFFF8FAFC),       // Pure crisp white hero text
    textSecondary = Color(0xFF94A3B8),     // Cool slate secondary
    textMuted = Color(0xFF8B9BB4),         // Clean muted caption (>=4.5:1 WCAG AA on dark surfaces)
    headerGradientStart = Color(0xFF090B0E),
    headerGradientMid = Color(0xFF090B0E),
    headerGradientEnd = Color(0xFF090B0E),
    headerOnSurface = Color(0xFFF8FAFC),
    headerLiveDot = Color(0xFF00E676),
    regimeRiskOnStart = Color(0xFF0D261C),
    regimeRiskOnEnd = Color(0xFF14181F),
    regimeDefensiveStart = Color(0xFF261E11),
    regimeDefensiveEnd = Color(0xFF14181F),
    portfolioHeroStart = Color(0xFF121C1A),
    portfolioHeroMid = Color(0xFF14181F),
    portfolioHeroEnd = Color(0xFF14181F),
    heroScrimStart = Color(0xE60B1520),
    heroScrimMid = Color(0xBD0B1520),
    heroScrimEnd = Color(0x730B1520),
    heroOnDarkPrimary = Color(0xFFF8FAFC),
    heroOnDarkSecondary = Color(0xFFE2E8F0),
    heroOnDarkMuted = Color(0xFFCBD5E1)
)

// Clean Modern Stockbit/Bibit Light Mode (Pure flat white header + crisp borderless cards)
val LightTerminalColors = TerminalColors(
    isDark = false,
    obsidianBg = Color(0xFFF5F7FA),        // Clean cool fintech canvas
    subtleSurface = Color(0xFFF9FAFC),
    slateSurface = Color(0xFFFFFFFF),      // Pure white borderless card
    elevatedNavy = Color(0xFFEDF1F5),      // Crisp neutral pill surface
    surfaceHighest = Color(0xFFE2E8F0),
    hairlineBorder = Color(0xFFE5EAF0),    // Whisper-thin divider
    electricCyan = Color(0xFF0369A1),      // Institutional Ocean Blue primary interactive accent (>=4.5:1 WCAG AA)
    cyanMuted = Color(0xFFE0F2FE),         // Fresh sky tonal container
    emeraldBullish = Color(0xFF047857),
    emeraldSurface = Color(0xFFE6F7F0),
    coralBearish = Color(0xFFBE123C),
    coralSurface = Color(0xFFFFE8EE),
    warmAmber = Color(0xFFB45309),
    amberSurface = Color(0xFFFEF3C7),
    violetPoc = Color(0xFF6D28D9),
    textPrimary = Color(0xFF0F172A),       // Crisp dark slate ink
    textSecondary = Color(0xFF475569),
    textMuted = Color(0xFF4B5563),
    headerGradientStart = Color(0xFFFFFFFF),
    headerGradientMid = Color(0xFFFFFFFF),
    headerGradientEnd = Color(0xFFFFFFFF),
    headerOnSurface = Color(0xFF0F172A),   // Dark crisp text on pure white header!
    headerLiveDot = Color(0xFF047857),
    regimeRiskOnStart = Color(0xFFEAF9F2),
    regimeRiskOnEnd = Color(0xFFFFFFFF),
    regimeDefensiveStart = Color(0xFFFFF8E6),
    regimeDefensiveEnd = Color(0xFFFFFFFF),
    portfolioHeroStart = Color(0xFFECFDF5),
    portfolioHeroMid = Color(0xFFF5F7FA),
    portfolioHeroEnd = Color(0xFFFFFFFF),
    heroScrimStart = Color(0xE60B1520),
    heroScrimMid = Color(0xBD0B1520),
    heroScrimEnd = Color(0x730B1520),
    heroOnDarkPrimary = Color(0xFFF8FAFC),
    heroOnDarkSecondary = Color(0xFFE2E8F0),
    heroOnDarkMuted = Color(0xFFCBD5E1)
)

val LocalTerminalColors = staticCompositionLocalOf { LightTerminalColors }

// Theme-reactive semantic color tokens for all Compose screens and components
val ObsidianBg: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.obsidianBg

val SubtleSurface: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.subtleSurface

val SlateSurface: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.slateSurface

val ElevatedNavy: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.elevatedNavy

val SurfaceHighest: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.surfaceHighest

val HairlineBorder: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.hairlineBorder

val ElectricCyan: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.electricCyan

val CyanMuted: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.cyanMuted

val EmeraldBullish: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.emeraldBullish

val EmeraldSurface: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.emeraldSurface

val CoralBearish: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.coralBearish

val CoralSurface: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.coralSurface

val WarmAmber: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.warmAmber

val AmberSurface: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.amberSurface

val VioletPoc: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.violetPoc

val TextPrimary: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.textPrimary

val TextSecondary: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.textSecondary

val TextMuted: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.textMuted

val HeroScrimStart: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.heroScrimStart

val HeroScrimMid: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.heroScrimMid

val HeroScrimEnd: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.heroScrimEnd

val HeroOnDarkPrimary: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.heroOnDarkPrimary

val HeroOnDarkSecondary: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.heroOnDarkSecondary

val HeroOnDarkMuted: Color
    @Composable @ReadOnlyComposable get() = LocalTerminalColors.current.heroOnDarkMuted

// Centralized dark-image scrim & overlay tokens (M3 scrim surface guidance — never scattered outside theme/)
internal object EditorialHeroTokens {
    val SurfaceBase = Color(0xFF0E1C1E)
    val ScrimHorizontalStart = Color(0xE8091719)
    val ScrimHorizontalMid = Color(0xB80B1D20)
    val ScrimHorizontalEnd = Color(0x380B1D20)
    val ScrimVerticalStart = Color(0x1A091719)
    val ScrimVerticalMid = Color(0x52091719)
    val ScrimVerticalEnd = Color(0xCC071214)
    val BadgeSurface = Color(0xCC0E2225)
    val EyebrowOnDark = Color(0xFFD0ECE8)
    val BadgeOnDark = Color(0xFFF3F8F7)
    val SubtitleOnDark = Color(0xFFDDE9E8)
}

internal object MarketHeroTokens {
    val ScrimHorizontalStart = Color(0xE60B1520)
    val ScrimHorizontalMid = Color(0xBD0B1520)
    val ScrimHorizontalEnd = Color(0x730B1520)
    val ScrimVerticalStart = Color(0x330B1520)
    val ScrimVerticalMid = Color(0x660B1520)
    val ScrimVerticalEnd = Color(0xCC0B1520)
    val PillSurface = Color(0xB30F172A)
    val OnDarkPrimary = Color(0xFFF8FAFC)
    val OnDarkSecondary = Color(0xFFE2E8F0)
    val OnDarkMuted = Color(0xFFCBD5E1)
    val DotClosed = Color(0xFF94A3B8)
    val AccentBullish = Color(0xFF34D399)
    val AccentDefensive = Color(0xFFFBBF24)
    val AccentBearish = Color(0xFFF87171)
}

internal object ResearchHeroTokens {
    val ScrimStart = Color(0xE00B141E)
    val ScrimMid = Color(0xB80E1E2B)
    val ScrimEnd = Color(0x520E1E2B)
    val LabPillSurface = Color(0xFF0F2922)
    val LabPillBorder = Color(0xFF34D399)
    val LabPillText = Color(0xFF6EE7B7)
    val StatusPillSurface = Color(0xFF0F172A)
    val OnDarkPrimary = Color(0xFFF8FAFC)
    val OnDarkSecondary = Color(0xFFE2E8F0)
}

internal val OnboardingHeroScrim = Color(0x8A0B141E)
