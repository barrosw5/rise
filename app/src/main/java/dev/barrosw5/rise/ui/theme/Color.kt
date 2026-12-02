package dev.barrosw5.rise.ui.theme

import androidx.compose.ui.graphics.Color

// Rise is monochrome: greys for everything, and ONE accent colour that the user picks.
// The accent marks what matters (the main button, a trained day, a record), so it stays rare.

// The accents the user can choose. Each one has a tone for dark mode (brighter, so it glows on
// black) and a tone for light mode (deeper, so it reads on white). `onDark`/`onLight` is the
// text colour on top of the accent.
enum class Accent(
    val dark: Color,
    val light: Color,
    val onDark: Color,
    val onLight: Color
) {
    GREEN(Color(0xFF5FD97E), Color(0xFF1B8A3E), Color(0xFF07160B), Color.White),
    RED(Color(0xFFFF5E52), Color(0xFFCF2A1F), Color(0xFF1C0503), Color.White),
    BLUE(Color(0xFF62A2FF), Color(0xFF1D5BD3), Color(0xFF030F22), Color.White),
    // Yellow on white is hard to read, so its light tone is closer to ochre
    YELLOW(Color(0xFFF7C948), Color(0xFF9A6B00), Color(0xFF1D1500), Color.White),
    // No colour at all: white on black, black on white
    MONO(Color(0xFFF2F2F0), Color(0xFF131314), Color(0xFF0D0D0E), Color.White);

    companion object {
        val DEFAULT = GREEN

        // Unknown or missing text falls back to the default
        fun fromName(name: String?): Accent = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

// Neutral greys. No blue or purple tint: real grey, like chalk and iron.
internal object Ink {
    // Dark mode
    val darkBackground = Color(0xFF0D0D0E)
    val darkSurface = Color(0xFF161617)
    val darkRaised = Color(0xFF1E1E20)
    val darkLine = Color(0xFF2C2C2F)
    val darkText = Color(0xFFEDEDEC)
    val darkMuted = Color(0xFF97979C)

    // Light mode
    val lightBackground = Color(0xFFF4F4F2)
    val lightSurface = Color(0xFFFFFFFF)
    val lightRaised = Color(0xFFEAEAE7)
    val lightLine = Color(0xFFD8D8D4)
    val lightText = Color(0xFF131314)
    val lightMuted = Color(0xFF616165)

    // Errors keep their own colour: they must be seen even with a red accent
    val darkError = Color(0xFFFF7A70)
    val lightError = Color(0xFFB3261E)
}
