package dev.barrosw5.rise.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// The phone's own font, but used with a firm hand: heavy, tight titles and calm body text.
// "tnum" (tabular numbers) gives every digit the same width, so 18 and 11 line up in a
// column and a number does not jump while it changes (rest timer, weights).
private const val TABULAR = "tnum"

private fun style(
    size: Int,
    line: Int,
    weight: FontWeight,
    spacing: Double = 0.0
) = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = spacing.sp,
    fontFeatureSettings = TABULAR
)

val RiseTypography = Typography(
    // Big numbers: the rest timer, a stat, a record
    displayLarge = style(56, 60, FontWeight.Black, -1.5),
    displayMedium = style(44, 48, FontWeight.Black, -1.0),
    displaySmall = style(34, 38, FontWeight.Black, -0.75),
    // Screen titles
    headlineLarge = style(30, 36, FontWeight.Black, -0.75),
    headlineMedium = style(26, 32, FontWeight.ExtraBold, -0.5),
    headlineSmall = style(22, 28, FontWeight.ExtraBold, -0.25),
    // Card titles, exercise names
    titleLarge = style(20, 26, FontWeight.Bold, -0.2),
    titleMedium = style(16, 22, FontWeight.Bold),
    titleSmall = style(14, 20, FontWeight.Bold),
    bodyLarge = style(16, 24, FontWeight.Normal),
    bodyMedium = style(14, 20, FontWeight.Normal),
    bodySmall = style(12, 16, FontWeight.Normal),
    // Buttons and small labels
    labelLarge = style(15, 20, FontWeight.Bold),
    labelMedium = style(12, 16, FontWeight.SemiBold),
    labelSmall = style(11, 14, FontWeight.SemiBold)
)
