package dev.barrosw5.rise

import android.net.Uri
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.roundToInt

// An invented but believable training history, for the screenshots and the UI tests: three
// routines (push, pull, legs), 24 finished workouts over the last 8 weeks (three a week, the
// weights going up a little each time) and a few weigh-ins.
//
// It is made as a BACKUP FILE, the same format Rust writes when you export a backup, and
// imported through the same code the Profile uses. So it needs no special door into the app,
// and importing it again simply replaces everything (every test starts from the same data).
// The dates are counted back from "now", so the Home and Stats always look recent.
object DemoData {

    private const val DAY = 86_400L

    // One exercise of a routine: the weight and the repetitions it starts around
    private class Lift(
        val id: String,
        val kg: Double,
        val reps: Int,
        val sets: Int,
        // Only for an exercise logged by time (a plank): the seconds of each set
        val seconds: Int? = null
    )

    // The names of the routines come from the caller, so the screenshots in Portuguese show
    // Portuguese routine names
    fun import(pushName: String, pullName: String, legsName: String) {
        val app = RiseApplication.instance
        val json = backupJson(System.currentTimeMillis() / 1000, pushName, pullName, legsName)
        val file = File(app.cacheDir, "demo-backup.json").apply { writeText(json) }
        runBlocking { app.repository.importBackupFrom(Uri.fromFile(file)) }
    }

    private fun obj(vararg pairs: Pair<String, Any?>) = JSONObject().apply {
        pairs.forEach { (key, value) -> put(key, value ?: JSONObject.NULL) }
    }

    fun backupJson(now: Long, pushName: String, pullName: String, legsName: String): String {
        val routines = listOf(
            pushName to listOf(
                Lift("Barbell_Bench_Press_-_Medium_Grip", 80.0, 8, 4),
                Lift("Incline_Dumbbell_Press", 28.0, 10, 3),
                Lift("Standing_Military_Press", 45.0, 8, 3),
                Lift("Side_Lateral_Raise", 10.0, 12, 3),
                Lift("Triceps_Pushdown", 30.0, 12, 3)
            ),
            pullName to listOf(
                Lift("Bent_Over_Barbell_Row", 70.0, 8, 4),
                Lift("Wide-Grip_Lat_Pulldown", 60.0, 10, 3),
                Lift("Barbell_Curl", 35.0, 10, 3),
                Lift("Dumbbell_Bicep_Curl", 14.0, 12, 3)
            ),
            legsName to listOf(
                Lift("Barbell_Squat", 100.0, 6, 4),
                Lift("Romanian_Deadlift", 90.0, 8, 3),
                Lift("Leg_Press", 180.0, 10, 3),
                Lift("Plank", 0.0, 0, 3, seconds = 60)
            )
        )

        val templates = JSONArray()
        val templateExercises = JSONArray()
        routines.forEachIndexed { index, (name, lifts) ->
            val templateId = index + 1
            templates.put(
                obj(
                    "id" to templateId, "name" to name, "notes" to null,
                    "created_at" to now - 60 * DAY, "is_favorite" to (index == 0)
                )
            )
            lifts.forEachIndexed { position, lift ->
                templateExercises.put(
                    obj(
                        "template_id" to templateId, "exercise_id" to lift.id, "position" to position,
                        "target_sets" to lift.sets, "rest_seconds" to 120,
                        "target_value" to (lift.seconds ?: lift.reps)
                    )
                )
            }
        }

        val workouts = JSONArray()
        val workoutExercises = JSONArray()
        val sets = JSONArray()
        var workoutExerciseId = 0
        val total = 24
        for (i in 0 until total) {
            val routineIndex = i % 3
            val (name, lifts) = routines[routineIndex]
            // Three workouts a week, the newest one yesterday
            val week = i / 3
            val slot = i % 3
            val daysAgo = (7 - week) * 7 + (5 - 2 * slot)
            val started = now - daysAgo * DAY - 7_200
            val finished = started + 3_300 + (i % 5) * 240
            val workoutId = i + 1
            workouts.put(
                obj(
                    "id" to workoutId, "template_id" to routineIndex + 1, "name" to name,
                    "started_at" to started, "finished_at" to finished, "notes" to null
                )
            )

            // The weights creep up over the weeks, in steps of 2.5 kg
            val progress = i / (total - 1.0)
            lifts.forEachIndexed { position, lift ->
                workoutExerciseId += 1
                workoutExercises.put(
                    obj(
                        "id" to workoutExerciseId, "workout_id" to workoutId,
                        "exercise_id" to lift.id, "position" to position, "notes" to null
                    )
                )
                val kg = (lift.kg * (0.88 + 0.12 * progress) / 2.5).roundToInt() * 2.5
                val reps = (lift.reps + (i % 3) - 1).coerceAtLeast(5)
                var setPosition = 0
                var loggedAt = started + 300 + position * 600L

                fun addSet(type: String, weightKg: Double?, setReps: Int?, seconds: Int?) {
                    sets.put(
                        obj(
                            "workout_exercise_id" to workoutExerciseId, "position" to setPosition,
                            "set_type" to type,
                            "weight_grams" to weightKg?.let { (it * 1000).roundToInt() },
                            "reps" to setReps, "duration_seconds" to seconds,
                            "logged_at" to loggedAt, "confirmed" to true
                        )
                    )
                    setPosition += 1
                    loggedAt += 150
                }

                if (lift.seconds != null) {
                    repeat(lift.sets) { addSet("Normal", null, null, lift.seconds) }
                } else {
                    // The first lift of the day gets a lighter warm-up set
                    if (position == 0) addSet("WarmUp", (kg / 2 / 2.5).roundToInt() * 2.5, 10, null)
                    repeat(lift.sets) { addSet("Normal", kg, reps, null) }
                }
            }
        }

        val bodyWeights = JSONArray()
        for (k in 0 until 8) {
            bodyWeights.put(obj("weight_grams" to 78_600 - k * 180, "measured_at" to now - (7 - k) * 7 * DAY))
        }

        return obj(
            "schema_version" to 1,
            "exported_at" to now,
            "profile" to obj(
                "sex" to "Male", "birth_year" to 1996, "height_cm" to 180,
                "dumbbell_weight_mode" to "PerDumbbell", "updated_at" to now
            ),
            "body_weights" to bodyWeights,
            "custom_exercises" to JSONArray(),
            "templates" to templates,
            "template_exercises" to templateExercises,
            "workouts" to workouts,
            "workout_exercises" to workoutExercises,
            "sets" to sets,
            "progressions" to JSONArray()
        ).toString()
    }
}
