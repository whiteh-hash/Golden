package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val CapitainDarkColorScheme = darkColorScheme(
    primary = CyanPresence,
    onPrimary = ObsidianVoid,
    primaryContainer = CyanDeepContainer,
    onPrimaryContainer = CyanMuted,
    secondary = TitaniumSecondary,
    onSecondary = ObsidianVoid,
    secondaryContainer = ObsidianElevated,
    onSecondaryContainer = TitaniumPrimary,
    tertiary = AmberAttention,
    onTertiary = ObsidianVoid,
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = AmberAttention,
    background = ObsidianVoid,
    onBackground = TitaniumPrimary,
    surface = ObsidianSurface,
    onSurface = TitaniumPrimary,
    surfaceVariant = ObsidianElevated,
    onSurfaceVariant = TitaniumSecondary,
    surfaceContainerLowest = ObsidianVoid,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianElevated,
    surfaceContainerHigh = ObsidianHighest,
    surfaceContainerHighest = ObsidianOutlineStrong,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineStrong,
    error = CrimsonRisk,
    onError = ObsidianVoid,
    errorContainer = CrimsonContainer,
    onErrorContainer = CrimsonRisk
)

private val CapitainShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun CapitainTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CapitainDarkColorScheme,
        typography = CapitainTypography,
        shapes = CapitainShapes,
        content = content
    )
}
