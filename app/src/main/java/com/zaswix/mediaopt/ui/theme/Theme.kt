package com.zaswix.mediaopt.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class TactileSurfaceTokens(
    val bevelHighlight: Color,
    val bevelShadow: Color,
    val recessedFill: Color,
    val glassTint: Color,
    val canvasGradientTop: Color,
    val canvasGradientBottom: Color
)

private val DarkTactileTokens = TactileSurfaceTokens(
    bevelHighlight = DarkBevelHighlight,
    bevelShadow = DarkBevelShadow,
    recessedFill = DarkRecessedFill,
    glassTint = DarkGlassTint,
    canvasGradientTop = Color(0xFF13171D),
    canvasGradientBottom = Color(0xFF0B0D10)
)

private val LightTactileTokens = TactileSurfaceTokens(
    bevelHighlight = LightBevelHighlight,
    bevelShadow = LightBevelShadow,
    recessedFill = LightRecessedFill,
    glassTint = LightGlassTint,
    canvasGradientTop = Color(0xFFF6F8FB),
    canvasGradientBottom = Color(0xFFEAEFF5)
)

val LocalTactileTokens = staticCompositionLocalOf { DarkTactileTokens }

private val MediaOptDarkColorScheme = darkColorScheme(
    primary = SteelBluePrimary,
    onPrimary = SteelBlueOnPrimary,
    primaryContainer = SteelBlueContainer,
    onPrimaryContainer = SteelBlueOnContainer,
    secondary = SageMossSecondary,
    onSecondary = SageMossOnSecondary,
    secondaryContainer = SageMossContainer,
    onSecondaryContainer = SageMossOnContainer,
    tertiary = WarmSandTertiary,
    onTertiary = WarmSandOnTertiary,
    tertiaryContainer = WarmSandContainer,
    onTertiaryContainer = WarmSandOnContainer,
    error = MutedRoseError,
    onError = MutedRoseOnError,
    errorContainer = MutedRoseContainer,
    onErrorContainer = MutedRoseOnContainer,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceContainerHigh,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainerLowest = DarkSurfaceContainerLowest,
    surfaceContainerLow = DarkSurfaceContainerLow,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    surfaceContainerHighest = DarkSurfaceContainerHighest,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant
)

private val MediaOptLightColorScheme = lightColorScheme(
    primary = LightSteelPrimary,
    onPrimary = LightSteelOnPrimary,
    primaryContainer = LightSteelContainer,
    onPrimaryContainer = LightSteelOnContainer,
    secondary = LightSageSecondary,
    onSecondary = LightSageOnSecondary,
    secondaryContainer = LightSageContainer,
    onSecondaryContainer = LightSageOnContainer,
    tertiary = LightSandTertiary,
    onTertiary = LightSandOnTertiary,
    tertiaryContainer = LightSandContainer,
    onTertiaryContainer = LightSandOnContainer,
    error = LightError,
    onError = LightOnError,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightOnErrorContainer,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceContainerHigh,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainerLowest = LightSurfaceContainerLowest,
    surfaceContainerLow = LightSurfaceContainerLow,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    surfaceContainerHighest = LightSurfaceContainerHighest,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant
)

private val MediaOptShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MediaOptTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) MediaOptDarkColorScheme else MediaOptLightColorScheme
    val tactileTokens = if (darkTheme) DarkTactileTokens else LightTactileTokens

    CompositionLocalProvider(LocalTactileTokens provides tactileTokens) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MediaOptTypography,
            shapes = MediaOptShapes,
            content = content
        )
    }
}
