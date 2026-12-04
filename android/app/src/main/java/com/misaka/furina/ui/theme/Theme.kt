package com.misaka.furina.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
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

@Composable
fun FurinaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        typography = Typography(),
        content = content
    )
}
