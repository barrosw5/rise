package dev.barrosw5.rise

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import uniffi.rise_core.StoreException

// The text for a resource in the language chosen in the Profile. One function that works
// both inside composables and in ViewModels (where `stringResource` is not available).
fun appString(@StringRes id: Int, vararg args: Any): String =
    RiseApplication.instance.localized().getString(id, *args)

// A plural text ("1 set", "3 sets"): `quantity` picks the form, `args` fill the placeholders
fun appPlural(@PluralsRes id: Int, quantity: Int, vararg args: Any): String =
    RiseApplication.instance.localized().resources.getQuantityString(id, quantity, *args)

// "1 exercise", "3 exercises" (and the Portuguese forms)
fun exerciseCountText(count: Int): String =
    appPlural(R.plurals.exercise_count, count, count)

// "1 set", "3 sets" (and the Portuguese forms)
fun setCountText(count: Int): String = appPlural(R.plurals.set_count, count, count)

// Rust writes its validation errors in English. They are matched by their text and shown
// in the user's language; anything unknown is shown as it came.
private val rustMessages = mapOf(
    "template name cannot be empty" to R.string.err_template_name_empty,
    "template not found" to R.string.err_template_not_found,
    "template exercise not found" to R.string.err_template_exercise_not_found,
    "set not found" to R.string.err_set_not_found,
    "there is already an active workout" to R.string.err_active_workout,
    "there is no finished workout to copy" to R.string.err_no_finished_workout,
    "workout not found or already finished" to R.string.err_workout_finished,
    "this workout can no longer be continued" to R.string.err_cannot_resume,
    "invalid routine file" to R.string.err_invalid_routine_file,
    "this routine file needs a newer version of the app" to R.string.err_routine_too_new,
    "this routine file has no exercise that can be imported" to R.string.err_routine_empty,
    "invalid set values" to R.string.err_invalid_set,
    "invalid birth year" to R.string.err_birth_year,
    "invalid height" to R.string.err_height,
    "body weight must be greater than zero" to R.string.err_body_weight,
    "exercise name cannot be empty" to R.string.err_exercise_name_empty,
    "an exercise with this name already exists" to R.string.err_exercise_exists,
    "workout exercise not found" to R.string.err_workout_exercise_not_found,
    "exercise not found" to R.string.err_exercise_not_found,
    "the new exercise is logged differently and this one already has sets" to
        R.string.err_replace_log_type
)

// The message to show for a database error. `fallback` is used when there is no message.
fun storeMessage(error: StoreException, @StringRes fallback: Int): String {
    val text = error.message ?: return appString(fallback)
    val translated = rustMessages[text]
    return if (translated != null) appString(translated) else text
}
