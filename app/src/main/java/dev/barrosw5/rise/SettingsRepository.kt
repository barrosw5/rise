package dev.barrosw5.rise

import android.content.Context
import dev.barrosw5.rise.ui.theme.Accent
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

    private val _weightStepKg = MutableStateFlow(prefs.getFloat(KEY_WEIGHT_STEP, 2.5f).toDouble())
    // How much the + and - buttons change the weight of a set, in kg
    val weightStepKg: StateFlow<Double> = _weightStepKg.asStateFlow()

    fun setWeightStepKg(step: Double) {
        prefs.edit().putFloat(KEY_WEIGHT_STEP, step.toFloat()).apply()
        _weightStepKg.value = step
    }

    private val _defaultRestSeconds = MutableStateFlow(prefs.getInt(KEY_REST, 90))
    // Rest after a set when the workout does not say otherwise
    val defaultRestSeconds: StateFlow<Int> = _defaultRestSeconds.asStateFlow()

    fun setDefaultRestSeconds(seconds: Int) {
        prefs.edit().putInt(KEY_REST, seconds).apply()
        _defaultRestSeconds.value = seconds
    }

    private val _weeklyGoalDays = MutableStateFlow(prefs.getInt(KEY_WEEKLY_GOAL, 3))
    // How many days a week the user wants to train (0 = no goal), for the streak on Home
    val weeklyGoalDays: StateFlow<Int> = _weeklyGoalDays.asStateFlow()

    fun setWeeklyGoalDays(days: Int) {
        val clamped = days.coerceIn(0, 7)
        prefs.edit().putInt(KEY_WEEKLY_GOAL, clamped).apply()
        _weeklyGoalDays.value = clamped
    }

    private val _language = MutableStateFlow(AppLanguage.fromCode(prefs.getString(KEY_LANGUAGE, null)))
    // The language of the whole app (see LocaleHelper)
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    fun setLanguage(language: AppLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, language.code).apply()
        _language.value = language
    }

    private val _accent = MutableStateFlow(Accent.fromName(prefs.getString(KEY_ACCENT, null)))
    // The one colour of the app (green, red, blue or yellow); the rest is grey
    val accent: StateFlow<Accent> = _accent.asStateFlow()

    fun setAccent(accent: Accent) {
        prefs.edit().putString(KEY_ACCENT, accent.name).apply()
        _accent.value = accent
    }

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
        const val KEY_ACCENT = "accent"
        const val KEY_LANGUAGE = "language"
        const val KEY_WEIGHT_STEP = "weight_step_kg"
        const val KEY_REST = "default_rest_seconds"
        const val KEY_WEEKLY_GOAL = "weekly_goal_days"
    }
}
