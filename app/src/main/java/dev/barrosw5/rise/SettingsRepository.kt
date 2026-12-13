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

    private val _weightUnit = MutableStateFlow(WeightUnit.fromCode(prefs.getString(KEY_WEIGHT_UNIT, null)))
    // The unit weights are shown and typed in (saved weights are always grams, see WeightUnit.kt)
    val weightUnit: StateFlow<WeightUnit> = _weightUnit.asStateFlow()

    init {
        // The screens read the unit from here, so it must be set before the first one is drawn
        Units.weight = _weightUnit.value
    }

    // Each unit remembers its own step: 2.5 kg and 2.5 lb are not the same kind of plate
    private fun readWeightStep(unit: WeightUnit): Double =
        prefs.getFloat(weightStepKey(unit), if (unit == WeightUnit.KG) 2.5f else 5f).toDouble()

    private fun weightStepKey(unit: WeightUnit) =
        if (unit == WeightUnit.KG) KEY_WEIGHT_STEP else KEY_WEIGHT_STEP_LB

    private val _weightStep = MutableStateFlow(readWeightStep(_weightUnit.value))
    // How much the + and - buttons change the weight of a set, in the unit in use
    val weightStep: StateFlow<Double> = _weightStep.asStateFlow()

    fun setWeightStep(step: Double) {
        prefs.edit().putFloat(weightStepKey(_weightUnit.value), step.toFloat()).apply()
        _weightStep.value = step
    }

    fun setWeightUnit(unit: WeightUnit) {
        prefs.edit().putString(KEY_WEIGHT_UNIT, unit.code).apply()
        _weightUnit.value = unit
        Units.weight = unit
        _weightStep.value = readWeightStep(unit)
    }

    private val _defaultRestSeconds = MutableStateFlow(prefs.getInt(KEY_REST, 90))
    // Rest after a set when the workout does not say otherwise
    val defaultRestSeconds: StateFlow<Int> = _defaultRestSeconds.asStateFlow()

    fun setDefaultRestSeconds(seconds: Int) {
        prefs.edit().putInt(KEY_REST, seconds).apply()
        _defaultRestSeconds.value = seconds
    }

    private val _timedExtraSeconds = MutableStateFlow(prefs.getInt(KEY_TIMED_EXTRA, 30))
    // What the "+N s" button adds to the countdown of a timed set
    val timedExtraSeconds: StateFlow<Int> = _timedExtraSeconds.asStateFlow()

    fun setTimedExtraSeconds(seconds: Int) {
        prefs.edit().putInt(KEY_TIMED_EXTRA, seconds).apply()
        _timedExtraSeconds.value = seconds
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

    // The exercise that was open in the running workout (the id of its entry), so leaving the
    // workout page (or the app, or tapping the notification) and coming back opens the same
    // exercise. 0 when nothing is saved for this workout.
    // The workout is recognised by its id AND the time it started: after restoring a backup
    // (or erasing the data) ids are given again from the same numbers, and a new workout must
    // not open on the exercise of an old one that had the same ids.
    fun openExercise(workoutId: Long, startedAt: Long): Long =
        if (prefs.getLong(KEY_OPEN_WORKOUT, 0L) == workoutId &&
            prefs.getLong(KEY_OPEN_STARTED, 0L) == startedAt
        ) {
            prefs.getLong(KEY_OPEN_EXERCISE, 0L)
        } else {
            0L
        }

    fun setOpenExercise(workoutId: Long, startedAt: Long, workoutExerciseId: Long) {
        prefs.edit()
            .putLong(KEY_OPEN_WORKOUT, workoutId)
            .putLong(KEY_OPEN_STARTED, startedAt)
            .putLong(KEY_OPEN_EXERCISE, workoutExerciseId)
            .apply()
    }

    // The workout ended: nothing to come back to
    fun clearOpenExercise() {
        prefs.edit()
            .remove(KEY_OPEN_WORKOUT)
            .remove(KEY_OPEN_STARTED)
            .remove(KEY_OPEN_EXERCISE)
            .apply()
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
        const val KEY_WEIGHT_STEP_LB = "weight_step_lb"
        const val KEY_WEIGHT_UNIT = "weight_unit"
        const val KEY_REST = "default_rest_seconds"
        const val KEY_TIMED_EXTRA = "timed_extra_seconds"
        const val KEY_WEEKLY_GOAL = "weekly_goal_days"
        const val KEY_OPEN_WORKOUT = "open_workout_id"
        const val KEY_OPEN_EXERCISE = "open_workout_exercise_id"
        const val KEY_OPEN_STARTED = "open_workout_started_at"
    }
}
