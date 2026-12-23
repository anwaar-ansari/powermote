@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package com.powermote.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---------------------------------------------------------------------------
// Theme modes and palettes — see android/DESIGN.md.
// Dark tokens + light tokens from Made Good Designs' palette generator, all
// contrast-checked against WCAG AA.
// ---------------------------------------------------------------------------
enum class ThemeMode(val label: String, val storage: String) {
    System("System", "system"),
    Light("Light", "light"),
    Dark("Dark", "dark"),
    Black("Pure black", "black");

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        System -> systemDark
        Light -> false
        Dark, Black -> true
    }
}

internal data class Palette(
    val isDark: Boolean,
    val bg: Color,
    val surface: Color,
    val raised: Color,
    val stroke: Color,
    val strokeStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val accentOn: Color,
    val accentWarm: Color,
    val success: Color,
    val danger: Color,
)

private val DarkPalette = Palette(
    isDark = true,
    bg = Color(0xFF0A0C10),
    surface = Color(0xFF161920),
    raised = Color(0xFF1E232C),
    stroke = Color(0xFF2B2F36),
    strokeStrong = Color(0xFF3A4150),
    textPrimary = Color(0xFFEEEFF1),
    textSecondary = Color(0xFFADB1BA),
    accent = Color(0xFF5B8CFF),
    accentOn = Color(0xFF111111),
    accentWarm = Color(0xFFFF9763),
    success = Color(0xFF2DD4BF),
    danger = Color(0xFFFFA5A1),
)

private val BlackPalette = DarkPalette.copy(
    bg = Color(0xFF000000),
    surface = Color(0xFF0A0A0C),
    raised = Color(0xFF121216),
    stroke = Color(0xFF232329),
    strokeStrong = Color(0xFF34343C),
)

private val LightPalette = Palette(
    isDark = false,
    bg = Color(0xFFFAFAFB),
    surface = Color(0xFFFFFFFF),
    raised = Color(0xFFF1F3F7),
    stroke = Color(0xFFD5D9E1),
    strokeStrong = Color(0xFFB8BECB),
    textPrimary = Color(0xFF21242B),
    textSecondary = Color(0xFF5F636D),
    accent = Color(0xFF3256BD),
    accentOn = Color(0xFFFFFFFF),
    accentWarm = Color(0xFFA9570B),
    success = Color(0xFF106F65),
    danger = Color(0xFFB30E21),
)

// Snapshot state: composables that read the token getters below recompose when the theme changes.
private var activePaletteState by mutableStateOf(DarkPalette)

internal val currentPaletteIsDark: Boolean
    get() = activePaletteState.isDark

// Theme-aware tokens
val Bg: Color get() = activePaletteState.bg
val SurfaceCard: Color get() = activePaletteState.surface
val SurfaceRaised: Color get() = activePaletteState.raised
val Stroke: Color get() = activePaletteState.stroke
val StrokeStrong: Color get() = activePaletteState.strokeStrong
val TextPrimary: Color get() = activePaletteState.textPrimary
val TextSecondary: Color get() = activePaletteState.textSecondary
val Accent: Color get() = activePaletteState.accent
val AccentOn: Color get() = activePaletteState.accentOn
val AccentWarm: Color get() = activePaletteState.accentWarm
val Success: Color get() = activePaletteState.success
val Danger: Color get() = activePaletteState.danger

// Semantic action tones stay dark "cards" in every theme (generated scale 950 -> 900 + 300 icons)
val SleepContainer = Color(0xFF182651)
val SleepContainerEnd = Color(0xFF273D7D)
val SleepIcon = Color(0xFFA1C1FE)

val ShutdownContainer = Color(0xFF500B0B)
val ShutdownContainerEnd = Color(0xFF7B1416)
val ShutdownIcon = Color(0xFFFFA5A1)

val RestartContainer = Color(0xFF461B00)
val RestartContainerEnd = Color(0xFF692F00)
val RestartIcon = Color(0xFFF7AE76)

val LockContainer = Color(0xFF01312D)
val LockContainerEnd = Color(0xFF004D47)
val LockIcon = Color(0xFF2DD4BF)

/** Fixed dark label for text/icons placed on the pastel semantic action tones. */
val OnSemantic = Color(0xFF111111)

/** Colours for one of the command buttons. */
data class ActionStyle(
    val container: Color,
    val containerEnd: Color,
    val icon: Color,
    val label: Color = Color(0xFFEEEFF1),
)

private val HeadingFamily = FontFamily(
    Font(
        resId = R.font.space_grotesk,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(400)),
    ),
    Font(
        resId = R.font.space_grotesk,
        weight = FontWeight.Medium,
        variationSettings = FontVariation.Settings(FontVariation.weight(500)),
    ),
    Font(
        resId = R.font.space_grotesk,
        weight = FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(600)),
    ),
    Font(
        resId = R.font.space_grotesk,
        weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(700)),
    ),
)

private val BodyFamily = FontFamily(
    Font(
        resId = R.font.inter,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(400)),
    ),
    Font(
        resId = R.font.inter,
        weight = FontWeight.Medium,
        variationSettings = FontVariation.Settings(FontVariation.weight(500)),
    ),
    Font(
        resId = R.font.inter,
        weight = FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(600)),
    ),
    Font(
        resId = R.font.inter,
        weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(700)),
    ),
)

// Type scale: minor-third (1.2) from Made Good Designs' type scale tool, tuned for mobile.
// Headings: Space Grotesk. Body and labels: Inter. ("Reliable tech" pairing)
private val AppTypography = Typography(
    displayLarge = TextStyle(fontFamily = HeadingFamily, fontWeight = FontWeight.Bold, fontSize = 44.sp, lineHeight = 48.sp, letterSpacing = (-1.0).sp),
    displayMedium = TextStyle(fontFamily = HeadingFamily, fontWeight = FontWeight.Bold, fontSize = 36.sp, lineHeight = 40.sp, letterSpacing = (-0.8).sp),
    displaySmall = TextStyle(fontFamily = HeadingFamily, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, lineHeight = 35.sp, letterSpacing = (-0.6).sp),
    headlineLarge = TextStyle(fontFamily = HeadingFamily, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 36.sp, letterSpacing = (-0.64).sp),
    headlineMedium = TextStyle(fontFamily = HeadingFamily, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 34.sp, letterSpacing = (-0.6).sp),
    headlineSmall = TextStyle(fontFamily = HeadingFamily, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 29.sp, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontFamily = HeadingFamily, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 25.sp, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontFamily = HeadingFamily, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = HeadingFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = BodyFamily, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = BodyFamily, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = BodyFamily, fontWeight = FontWeight.Normal, fontSize = 12.5.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = BodyFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = BodyFamily, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
    labelSmall = TextStyle(fontFamily = BodyFamily, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.4.sp),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

private fun schemeFor(palette: Palette): ColorScheme =
    if (palette.isDark) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = palette.accentOn,
            primaryContainer = SleepContainer,
            onPrimaryContainer = SleepIcon,
            secondary = palette.accentWarm,
            onSecondary = OnSemantic,
            secondaryContainer = RestartContainer,
            onSecondaryContainer = RestartIcon,
            tertiary = palette.success,
            onTertiary = OnSemantic,
            background = palette.bg,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.raised,
            onSurfaceVariant = palette.textSecondary,
            surfaceContainerLowest = palette.bg,
            surfaceContainerLow = palette.surface,
            surfaceContainer = palette.surface,
            surfaceContainerHigh = palette.raised,
            surfaceContainerHighest = palette.raised,
            outline = palette.stroke,
            outlineVariant = palette.stroke,
            error = palette.danger,
            onError = Color(0xFF2B0A0A),
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = palette.accentOn,
            primaryContainer = Color(0xFFDDE5FF),
            onPrimaryContainer = Color(0xFF0B1B3A),
            secondary = palette.accentWarm,
            onSecondary = Color(0xFFFFFFFF),
            secondaryContainer = Color(0xFFFFE0CC),
            onSecondaryContainer = Color(0xFF3A1B00),
            tertiary = palette.success,
            onTertiary = Color(0xFFFFFFFF),
            background = palette.bg,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.raised,
            onSurfaceVariant = palette.textSecondary,
            surfaceContainerLowest = palette.surface,
            surfaceContainerLow = palette.surface,
            surfaceContainer = palette.surface,
            surfaceContainerHigh = palette.raised,
            surfaceContainerHighest = palette.raised,
            outline = palette.stroke,
            outlineVariant = palette.stroke,
            error = palette.danger,
            onError = Color(0xFFFFFFFF),
        )
    }

@Composable
fun PowerMoteTheme(mode: ThemeMode = ThemeMode.Dark, content: @Composable () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    val palette = when (mode) {
        ThemeMode.System -> if (systemDark) DarkPalette else LightPalette
        ThemeMode.Light -> LightPalette
        ThemeMode.Dark -> DarkPalette
        ThemeMode.Black -> BlackPalette
    }
    activePaletteState = palette
    MaterialTheme(
        colorScheme = schemeFor(palette),
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
