package com.saulo.sift.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

val KeepEmerald = Color(0xFF2EC4B6)
val KeepEmeraldContainer = Color(0xFF133A36)
val TrashCoral = Color(0xFFFF5A5F)
val TrashCoralContainer = Color(0xFF44181B)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9ECAFF),
    onPrimary = Color(0xFF003258),
    primaryContainer = Color(0xFF00497D),
    onPrimaryContainer = Color(0xFFD1E4FF),
    secondary = Color(0xFFBBC7DB),
    onSecondary = Color(0xFF253140),
    secondaryContainer = Color(0xFF3B4858),
    onSecondaryContainer = Color(0xFFD7E3F7),
    tertiary = Color(0xFF5BC0BE),
    onTertiary = Color(0xFF003736),
    background = Color(0xFF0F1419),
    onBackground = Color(0xFFE2E8F0),
    surface = Color(0xFF0F1419),
    onSurface = Color(0xFFE2E8F0),
    surfaceVariant = Color(0xFF1C242E),
    onSurfaceVariant = Color(0xFFA8B6C8),
    surfaceContainerLow = Color(0xFF141B22),
    surfaceContainer = Color(0xFF19212A),
    surfaceContainerHigh = Color(0xFF222C38),
    outline = Color(0xFF384657),
    outlineVariant = Color(0xFF26313E),
    error = TrashCoral
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0061A4),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD1E4FF),
    onPrimaryContainer = Color(0xFF001D36),
    secondary = Color(0xFF535F70),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD7E3F7),
    onSecondaryContainer = Color(0xFF101C2B),
    tertiary = Color(0xFF006A68),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF6F8FA),
    onBackground = Color(0xFF181C20),
    surface = Color(0xFFF6F8FA),
    onSurface = Color(0xFF181C20),
    surfaceVariant = Color(0xFFE3E9F0),
    onSurfaceVariant = Color(0xFF434E5B),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFEEF2F6),
    surfaceContainerHigh = Color(0xFFE5EBF1),
    outline = Color(0xFF737D89),
    outlineVariant = Color(0xFFC9D2DC),
    error = Color(0xFFBA1A1A)
)

@Composable
fun SiftTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = remember(darkTheme, dynamicColor, context) {
        when {
            dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }
            darkTheme -> DarkColors
            else -> LightColors
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
