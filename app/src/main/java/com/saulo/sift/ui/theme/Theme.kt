package com.saulo.sift.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle

val TabularStyle = TextStyle(fontFeatureSettings = "tnum")

val KeepEmerald = Color(0xFF2EC4B6)
val KeepEmeraldContainer = Color(0xFF0A2A27)
val TrashCoral = Color(0xFFFB7185)
val TrashCoralContainer = Color(0xFF2D0F16)

@Immutable
data class SiftColors(
    val isDark: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceCard: Color,
    val surfaceHigh: Color,
    val floatingPillBg: Color,
    val navIndicator: Color,
    val navIcon: Color,
    val divider: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val accentSolid: Color,
    val onAccentSolid: Color,
    val accentSoft: Color,
    val accentOnSoft: Color,
    val coral: Color,
    val coralSoft: Color
)

private val AmoledPalette = SiftColors(
    isDark = true,
    bg = Color(0xFF000000),
    surface = Color(0xFF000000),
    surfaceCard = Color(0xFF0F1215),
    surfaceHigh = Color(0xFF171B20),
    floatingPillBg = Color(0xFF1A1D21).copy(alpha = 0.96f),
    navIndicator = Color.White.copy(alpha = 0.14f),
    navIcon = Color.White,
    divider = Color.White.copy(alpha = 0.08f),
    textPrimary = Color(0xFFF5F5F7),
    textSecondary = Color(0xFF949BA3),
    textTertiary = Color(0xFF6E7680),
    accent = KeepEmerald,
    accentSolid = Color(0xFF14B8A6),
    onAccentSolid = Color(0xFF00201D),
    accentSoft = Color(0xFF0A2A27),
    accentOnSoft = Color(0xFFCCFBF1),
    coral = TrashCoral,
    coralSoft = TrashCoralContainer
)

private val LightPalette = SiftColors(
    isDark = false,
    bg = Color(0xFFF5F5F7),
    surface = Color(0xFFFFFFFF),
    surfaceCard = Color(0xFFFFFFFF),
    surfaceHigh = Color(0xFFEFEFF3),
    floatingPillBg = Color(0xFFFFFFFF).copy(alpha = 0.96f),
    navIndicator = Color.Black.copy(alpha = 0.08f),
    navIcon = Color(0xFF111113),
    divider = Color.Black.copy(alpha = 0.08f),
    textPrimary = Color(0xFF111113),
    textSecondary = Color(0xFF63636A),
    textTertiary = Color(0xFF76767D),
    accent = Color(0xFF0D9488),
    accentSolid = Color(0xFF0D9488),
    onAccentSolid = Color(0xFFFFFFFF),
    accentSoft = Color(0xFFE6F7F5),
    accentOnSoft = Color(0xFF115E59),
    coral = Color(0xFFE11D48),
    coralSoft = Color(0xFFFFE4E6)
)

private val DarkScheme = darkColorScheme(
    primary = KeepEmerald,
    onPrimary = Color(0xFF00201D),
    primaryContainer = Color(0xFF0A2A27),
    onPrimaryContainer = Color(0xFFCCFBF1),
    secondary = Color(0xFF949BA3),
    onSecondary = Color(0xFF111318),
    background = Color(0xFF000000),
    onBackground = Color(0xFFF5F5F7),
    surface = Color(0xFF000000),
    onSurface = Color(0xFFF5F5F7),
    surfaceVariant = Color(0xFF171B20),
    onSurfaceVariant = Color(0xFF949BA3),
    surfaceContainerLow = Color(0xFF0F1215),
    surfaceContainer = Color(0xFF0F1215),
    surfaceContainerHigh = Color(0xFF171B20),
    outline = Color(0x29FFFFFF),
    outlineVariant = Color(0x14FFFFFF),
    error = TrashCoral
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF0D9488),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE6F7F5),
    onPrimaryContainer = Color(0xFF115E59),
    secondary = Color(0xFF63636A),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF5F5F7),
    onBackground = Color(0xFF111113),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111113),
    surfaceVariant = Color(0xFFEFEFF3),
    onSurfaceVariant = Color(0xFF63636A),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFF5F5F7),
    surfaceContainerHigh = Color(0xFFEFEFF3),
    outline = Color(0x29000000),
    outlineVariant = Color(0x14000000),
    error = Color(0xFFE11D48)
)

val LocalSiftColors = staticCompositionLocalOf { AmoledPalette }

object SiftTheme {
    val colors: SiftColors
        @Composable
        @ReadOnlyComposable
        get() = LocalSiftColors.current
}

@Composable
fun SiftTheme(
    darkAmoled: Boolean = true,
    content: @Composable () -> Unit
) {
    val palette = if (darkAmoled) AmoledPalette else LightPalette
    val scheme = if (darkAmoled) DarkScheme else LightScheme

    CompositionLocalProvider(LocalSiftColors provides palette) {
        MaterialTheme(
            colorScheme = scheme,
            content = content
        )
    }
}
