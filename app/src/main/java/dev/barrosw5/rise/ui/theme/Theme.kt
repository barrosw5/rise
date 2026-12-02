package dev.barrosw5.rise.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp

// Material components read their colours from a ColorScheme. We fill EVERY slot with our greys
// and the accent, so no default purple or "dynamic colour" from the wallpaper leaks in.
private fun riseColors(dark: Boolean, accent: Accent) = if (dark) {
    val primary = accent.dark
    darkColorScheme(
        primary = primary,
        onPrimary = accent.onDark,
        // A faint wash of the accent, for selected rows and highlighted panels
        primaryContainer = lerp(Ink.darkSurface, primary, 0.18f),
        onPrimaryContainer = Ink.darkText,
        secondary = Ink.darkText,
        onSecondary = Ink.darkBackground,
        secondaryContainer = Ink.darkRaised,
        onSecondaryContainer = Ink.darkText,
        tertiary = primary,
        onTertiary = accent.onDark,
        background = Ink.darkBackground,
        onBackground = Ink.darkText,
        surface = Ink.darkBackground,
        onSurface = Ink.darkText,
        surfaceVariant = Ink.darkRaised,
        onSurfaceVariant = Ink.darkMuted,
        surfaceContainerLowest = Ink.darkBackground,
        surfaceContainerLow = Ink.darkSurface,
        surfaceContainer = Ink.darkSurface,
        surfaceContainerHigh = Ink.darkRaised,
        surfaceContainerHighest = Ink.darkRaised,
        surfaceTint = Color.Transparent,
        outline = Ink.darkLine,
        outlineVariant = Ink.darkLine,
        error = Ink.darkError,
        onError = Ink.darkBackground,
        inverseSurface = Ink.darkText,
        inverseOnSurface = Ink.darkBackground,
        inversePrimary = accent.light,
        scrim = Color.Black
    )
} else {
    val primary = accent.light
    lightColorScheme(
        primary = primary,
        onPrimary = accent.onLight,
        primaryContainer = lerp(Ink.lightSurface, primary, 0.12f),
        onPrimaryContainer = Ink.lightText,
        secondary = Ink.lightText,
        onSecondary = Ink.lightSurface,
        secondaryContainer = Ink.lightRaised,
        onSecondaryContainer = Ink.lightText,
        tertiary = primary,
        onTertiary = accent.onLight,
        background = Ink.lightBackground,
        onBackground = Ink.lightText,
        surface = Ink.lightBackground,
        onSurface = Ink.lightText,
        surfaceVariant = Ink.lightRaised,
        onSurfaceVariant = Ink.lightMuted,
        surfaceContainerLowest = Ink.lightSurface,
        surfaceContainerLow = Ink.lightSurface,
        surfaceContainer = Ink.lightSurface,
        surfaceContainerHigh = Ink.lightSurface,
        surfaceContainerHighest = Ink.lightRaised,
        surfaceTint = Color.Transparent,
        outline = Ink.lightLine,
        outlineVariant = Ink.lightLine,
        error = Ink.lightError,
        onError = Color.White,
        inverseSurface = Ink.lightText,
        inverseOnSurface = Ink.lightSurface,
        inversePrimary = accent.dark,
        scrim = Color.Black
    )
}

// Small, firm corners: closer to gym equipment than to soft bubbles
private val RiseShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(16.dp)
)

@Composable
fun RiseTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    accent: Accent = Accent.DEFAULT,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = riseColors(darkTheme, accent),
        typography = RiseTypography,
        shapes = RiseShapes,
        content = content
    )
}
