package com.misaka.furina.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// 芙宁娜配色：深海蓝 + 水光青 + 珍珠白 + 金饰
val DeepSea = Color(0xFF12294A)
val Fountain = Color(0xFF2E7FC2)
val Aqua = Color(0xFF4A9BE8)
val Shallow = Color(0xFF7FE3F0)
val Hilight = Color(0xFFD6F0FF)
val Gold = Color(0xFFE8C97A)
val Paper = Color(0xFFF2F8FF)
val CardWhite = Color(0xFFFFFFFF)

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
    surface = CardWhite,
    onSurface = DeepSea,
    surfaceVariant = Color(0xFFE3F1FB),
    onSurfaceVariant = Color(0xFF4A6482),
)

private val DarkColors = darkColorScheme(
    primary = Shallow,
    onPrimary = DeepSea,
    primaryContainer = Fountain,
    onPrimaryContainer = Color.White,
    secondary = Aqua,
    onSecondary = DeepSea,
    tertiary = Gold,
    background = Color(0xFF0A1526),
    onBackground = Color(0xFFE6F3FF),
    surface = Color(0xFF13233B),
    onSurface = Color(0xFFE6F3FF),
    surfaceVariant = Color(0xFF1C3050),
    onSurfaceVariant = Color(0xFFA8C3DE),
)

private val FurinaShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

@Composable
fun FurinaTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = Typography(),
        shapes = FurinaShapes,
        content = content
    )
}
