package com.example.solarshadecontroller.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val ShadeDark = darkColorScheme(
    primary = Color(0xFF56E0CF), onPrimary = Color(0xFF00382F),
    primaryContainer = Color(0xFF123D3D), onPrimaryContainer = Color(0xFFADF4E9),
    secondary = Color(0xFF9DB5CE), secondaryContainer = Color(0xFF283A50),
    tertiary = Color(0xFFFFC26C), onTertiary = Color(0xFF422A00),
    background = Color(0xFF09131F), onBackground = Color(0xFFE6EDF5),
    surface = Color(0xFF111F2E), onSurface = Color(0xFFE6EDF5),
    surfaceVariant = Color(0xFF1C2D3D), onSurfaceVariant = Color(0xFFABBDCF),
    outline = Color(0xFF405567), outlineVariant = Color(0xFF25394B),
    error = Color(0xFFFF9295), errorContainer = Color(0xFF4C222C),
    onErrorContainer = Color(0xFFFFDADD)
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
    MaterialTheme(colorScheme = if (darkTheme) ShadeDark else ShadeLight, typography = Typography, content = content)
}
