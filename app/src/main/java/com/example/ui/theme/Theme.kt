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

private val GembaLightColorScheme = lightColorScheme(
    primary = KenGenSteel,
    onPrimary = Color.White,
    primaryContainer = KenGenSteelLight,
    onPrimaryContainer = KenGenSteelDeep,
    secondary = SafetyAmber,
    onSecondary = Color.White,
    secondaryContainer = SafetyAmberSoft,
    onSecondaryContainer = SafetyAmberOnSoft,
    tertiary = EnergyTeal,
    onTertiary = Color.White,
    tertiaryContainer = EnergyTealSoft,
    onTertiaryContainer = EnergyTealOnSoft,
    error = SafetyCrimson,
    onError = Color.White,
    errorContainer = SafetyCrimsonSoft,
    onErrorContainer = SafetyCrimsonOnSoft,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceMuted,
    outline = LightOutline,
    outlineVariant = LightOutlineSubtle,
)

private val GembaDarkColorScheme = darkColorScheme(
    primary = Color(0xFFD8A6E8),
    onPrimary = KenGenSteelDeep,
    primaryContainer = KenGenSteelMid,
    onPrimaryContainer = Color.White,
    secondary = SafetyAmberBright,
    onSecondary = Color(0xFF331400),
    secondaryContainer = Color(0xFF5C2600),
    onSecondaryContainer = SafetyAmberSoft,
    tertiary = Color(0xFF5EEAD4),
    onTertiary = Color(0xFF003731),
    tertiaryContainer = Color(0xFF115E59),
    onTertiaryContainer = EnergyTealSoft,
    error = Color(0xFFFCA5A5),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = SafetyCrimsonSoft,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceMuted,
    outline = DarkOutline,
    outlineVariant = Color(0xFF2E2336),
)

val GembaShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun GembaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) GembaDarkColorScheme else GembaLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = GembaTypography,
        shapes = GembaShapes,
        content = content,
    )
}
