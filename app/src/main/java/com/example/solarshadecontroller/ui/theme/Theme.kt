package com.example.solarshadecontroller.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val ShadeDark = darkColorScheme(
    primary = Color(0xFFA0EFD4), onPrimary = Color(0xFF0B352D),
    primaryContainer = Color(0xFF203D3A), onPrimaryContainer = Color(0xFFAFF1DF),
    secondary = Color(0xFFAAC0D4), secondaryContainer = Color(0xFF233B3C), onSecondaryContainer = Color(0xFFCEF8EB),
    tertiary = Color(0xFFF7C18B), onTertiary = Color(0xFF422A00),
    background = Color(0xFF0B101A), onBackground = Color(0xFFEAF1F8),
    surface = Color(0xFF141D2B), onSurface = Color(0xFFEAF1F8),
    surfaceVariant = Color(0xFF202C3D), onSurfaceVariant = Color(0xFFB9C6D3),
    outline = Color(0xFF55657C), outlineVariant = Color(0xFF2B394E),
    error = Color(0xFFFF9295), errorContainer = Color(0xFF4C222C),
    onErrorContainer = Color(0xFFFFDADD)
)

private val ShadeShapes = Shapes(
    extraSmall = RoundedCornerShape(9.dp), small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)
private val ShadeLight = lightColorScheme(
    primary = Color(0xFF006D62), onPrimary = Color.White,
    primaryContainer = Color(0xFFBCF4E9), onPrimaryContainer = Color(0xFF00382F),
    secondary = Color(0xFF4C637B), secondaryContainer = Color(0xFFD9E6F5),
    tertiary = Color(0xFF8A5700), background = Color(0xFFF2F6FA),
    surface = Color.White, surfaceVariant = Color(0xFFE4EDF3),
    onSurface = Color(0xFF142332), onSurfaceVariant = Color(0xFF4C6071),
    outlineVariant = Color(0xFFD1DFE8)
)

@Composable
fun SolarShadeControllerTheme(
    darkTheme: Boolean = true,
    @Suppress("UNUSED_PARAMETER") dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(colorScheme = if (darkTheme) ShadeDark else ShadeLight, typography = Typography,
        shapes = ShadeShapes, content = content)
}
