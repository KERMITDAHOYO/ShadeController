package com.example.solarshadecontroller.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.solarshadecontroller.R

private val Barlow = FontFamily(
    Font(R.font.barlow_regular), Font(R.font.barlow_semibold, FontWeight.SemiBold),
    Font(R.font.barlow_bold, FontWeight.Bold),
)

private fun type(size: Int, height: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = Barlow, fontSize = size.sp, lineHeight = height.sp, fontWeight = weight)

val Typography = Typography(
    displayLarge = type(54, 56, FontWeight.Bold),
    displayMedium = type(45, 50, FontWeight.Bold),
    displaySmall = type(36, 40, FontWeight.Bold),
    headlineLarge = type(34, 40, FontWeight.Bold),
    headlineMedium = type(28, 34, FontWeight.Bold),
    headlineSmall = type(30, 35, FontWeight.Bold),
    titleLarge = type(22, 28, FontWeight.Bold),
    titleMedium = type(17, 22, FontWeight.SemiBold),
    titleSmall = type(14, 20, FontWeight.SemiBold),
    bodyLarge = type(16, 24),
    bodyMedium = type(15, 21),
    bodySmall = type(13, 18),
    labelLarge = type(15, 20, FontWeight.SemiBold),
    labelMedium = type(13, 17, FontWeight.SemiBold),
    labelSmall = type(11, 16, FontWeight.SemiBold),
)
