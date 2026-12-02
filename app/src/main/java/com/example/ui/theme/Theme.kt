package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val AriaDarkColorScheme = darkColorScheme(
    primary = EmeraldPrimary,
    onPrimary = Color(0xFF04261E),
    primaryContainer = EmeraldContainer,
    onPrimaryContainer = EmeraldOnContainer,
    secondary = ChampagneGold,
    onSecondary = Color(0xFF281C06),
    secondaryContainer = ChampagneGoldContainer,
    onSecondaryContainer = ChampagneGoldOnContainer,
    tertiary = Color(0xFF67E8F9),
    onTertiary = Color(0xFF04262C),
    background = MidnightDeep,
    onBackground = TextOnDark,
    surface = MidnightSurface,
    onSurface = TextOnDark,
    surfaceVariant = MidnightSurfaceHigh,
    onSurfaceVariant = TextMutedDark,
    surfaceContainerLow = MidnightSurface,
    surfaceContainer = MidnightSurfaceHigh,
    surfaceContainerHigh = MidnightSurfaceElevated,
    outline = Color(0xFF2B525D),
    outlineVariant = Color(0xFF1B3942),
    error = SoftCoralError,
    onError = Color(0xFF3F0A0A)
)

private val AriaLightColorScheme = lightColorScheme(
    primary = DeepTealPrimary,
    onPrimary = Color.White,
    primaryContainer = DeepTealContainer,
    onPrimaryContainer = DeepTealOnContainer,
    secondary = WarmAmberSecondary,
    onSecondary = Color.White,
    secondaryContainer = WarmAmberContainer,
    onSecondaryContainer = Color(0xFF2E1E00),
    tertiary = Color(0xFF0D7490),
    onTertiary = Color.White,
    background = MistLightBg,
    onBackground = TextOnLight,
    surface = MistLightSurface,
    onSurface = TextOnLight,
    surfaceVariant = MistLightSurfaceHigh,
    onSurfaceVariant = TextMutedLight,
    surfaceContainerLow = MistLightBg,
    surfaceContainer = MistLightSurface,
    surfaceContainerHigh = MistLightSurfaceHigh,
    outline = Color(0xFFB5CEC8),
    outlineVariant = Color(0xFFD5E5E1),
    error = LightError,
    onError = Color.White
)

private val AriaShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp)
)

@Composable
fun AriaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) AriaDarkColorScheme else AriaLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = AriaShapes,
        content = content
    )
}
