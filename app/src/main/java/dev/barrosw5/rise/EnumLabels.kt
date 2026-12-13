package dev.barrosw5.rise

import uniffi.rise_core.Category
import uniffi.rise_core.Equipment
import uniffi.rise_core.Force
import uniffi.rise_core.Level
import uniffi.rise_core.LogType
import uniffi.rise_core.Mechanic
import uniffi.rise_core.Muscle

// The text resource of every catalogue value (muscles, equipment, levels...).
// A `when` with real R.string references (not names built at run time) keeps
// the resources safe when unused resources are stripped from a release build.
fun Enum<*>.pretty(): String {
    val id: Int? = when (this) {
        Muscle.ABDOMINALS -> R.string.muscle_abdominals
        Muscle.ABDUCTORS -> R.string.muscle_abductors
        Muscle.ADDUCTORS -> R.string.muscle_adductors
        Muscle.BICEPS -> R.string.muscle_biceps
        Muscle.CALVES -> R.string.muscle_calves
        Muscle.CHEST -> R.string.muscle_chest
        Muscle.FOREARMS -> R.string.muscle_forearms
        Muscle.GLUTES -> R.string.muscle_glutes
        Muscle.HAMSTRINGS -> R.string.muscle_hamstrings
        Muscle.LATS -> R.string.muscle_lats
        Muscle.LOWER_BACK -> R.string.muscle_lower_back
        Muscle.MIDDLE_BACK -> R.string.muscle_middle_back
        Muscle.NECK -> R.string.muscle_neck
        Muscle.QUADRICEPS -> R.string.muscle_quadriceps
        Muscle.SHOULDERS -> R.string.muscle_shoulders
        Muscle.TRAPS -> R.string.muscle_traps
        Muscle.TRICEPS -> R.string.muscle_triceps
        Equipment.BARBELL -> R.string.equipment_barbell
        Equipment.DUMBBELL -> R.string.equipment_dumbbell
        Equipment.BODY_ONLY -> R.string.equipment_body_only
        Equipment.KETTLEBELLS -> R.string.equipment_kettlebells
        Equipment.EXERCISE_BALL -> R.string.equipment_exercise_ball
        Equipment.CABLE -> R.string.equipment_cable
        Equipment.BANDS -> R.string.equipment_bands
        Equipment.FOAM_ROLL -> R.string.equipment_foam_roll
        Equipment.MACHINE -> R.string.equipment_machine
        Equipment.MEDICINE_BALL -> R.string.equipment_medicine_ball
        Equipment.EZ_CURL_BAR -> R.string.equipment_ez_curl_bar
        Equipment.OTHER -> R.string.equipment_other
        Level.BEGINNER -> R.string.level_beginner
        Level.INTERMEDIATE -> R.string.level_intermediate
        Level.EXPERT -> R.string.level_expert
        Force.PULL -> R.string.force_pull
        Force.PUSH -> R.string.force_push
        Force.STATIC -> R.string.force_static
        Mechanic.COMPOUND -> R.string.mechanic_compound
        Mechanic.ISOLATION -> R.string.mechanic_isolation
        Category.STRENGTH -> R.string.category_strength
        Category.STRETCHING -> R.string.category_stretching
        Category.PLYOMETRICS -> R.string.category_plyometrics
        Category.POWERLIFTING -> R.string.category_powerlifting
        Category.OLYMPIC_WEIGHTLIFTING -> R.string.category_olympic_weightlifting
        Category.STRONGMAN -> R.string.category_strongman
        Category.CARDIO -> R.string.category_cardio
        LogType.WEIGHT_REPS -> R.string.log_weight_reps
        LogType.REPS_ONLY -> R.string.log_reps_only
        LogType.TIME -> R.string.log_time
        LogType.WEIGHT_TIME -> R.string.log_weight_time
        LogType.REPS_TIME -> R.string.log_reps_time
        LogType.WEIGHT_REPS_TIME -> R.string.log_weight_reps_time
        ThemeMode.SYSTEM -> R.string.theme_system
        ThemeMode.LIGHT -> R.string.theme_light
        ThemeMode.DARK -> R.string.theme_dark
        AppLanguage.SYSTEM -> R.string.language_system
        AppLanguage.ENGLISH -> R.string.language_english
        AppLanguage.PORTUGUESE -> R.string.language_portuguese
        else -> null
    }
    // An enum without a translation shows its constant name, readably
    return if (id != null) appString(id)
    else name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
}
