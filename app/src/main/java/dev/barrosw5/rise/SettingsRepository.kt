package dev.barrosw5.rise

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// Which look the user wants. SYSTEM follows the phone's light/dark setting.
enum class ThemeMode { SYSTEM, LIGHT, DARK }

// App preferences that are about the screen, not about training (so they do not go to Rust).
// SharedPreferences is a small key-value file that Android keeps for the app.
class SettingsRepository(context: Context) {

    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _themeMode = MutableStateFlow(readThemeMode())
    // Observers (the theme in MainActivity, the Profile screen) are told when it changes
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        // apply() writes to disk in the background
        prefs.edit().putString(KEY_THEME, mode.name).apply()
        _themeMode.value = mode
    }

    private fun readThemeMode(): ThemeMode {
        val saved = prefs.getString(KEY_THEME, null)
        // Unknown or missing text falls back to following the system
        return ThemeMode.entries.firstOrNull { it.name == saved } ?: ThemeMode.SYSTEM
    }

    private companion object {
        const val KEY_THEME = "theme_mode"
    }
}
