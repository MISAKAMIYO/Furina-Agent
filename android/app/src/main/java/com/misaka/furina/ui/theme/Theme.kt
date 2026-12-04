package com.misaka.furina.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// 沿用桌面端的水蓝玻璃色板
val DeepSea = Color(0xFF0A1628)
val Fountain = Color(0xFF1E6FBF)
val Shallow = Color(0xFF7EC8E3)
val Hilight = Color(0xFFB8E0F0)
val Gold = Color(0xFFD4A853)
val Paper = Color(0xFFF2F6FB)

private val LightColors = lightColorScheme(
    primary = Fountain,
    onPrimary = Color.White,
    primaryContainer = Hilight,
    onPrimaryContainer = DeepSea,
    secondary = Shallow,
    onSecondary = DeepSea,
    tertiary = Gold,
    background = Paper,
    onBackground = DeepSea,
    surface = Color.White,
    onSurface = DeepSea,
    surfaceVariant = Color(0xFFE6EEF7),
    onSurfaceVariant = Color(0xFF44546A),
)

private val DarkColors = darkColorScheme(
    primary = Shallow,
    onPrimary = DeepSea,
    primaryContainer = Fountain,
    onPrimaryContainer = Color.White,
    secondary = Hilight,
    onSecondary = DeepSea,
    tertiary = Gold,
    background = Color(0xFF0B1220),
    onBackground = Color(0xFFE6EEF7),
    surface = Color(0xFF141C2B),
    onSurface = Color(0xFFE6EEF7),
    surfaceVariant = Color(0xFF1E2A3D),
    onSurfaceVariant = Color(0xFFA9B8CC),
)

@Composable
fun FurinaTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = Typography(),
        content = content
    )
}
