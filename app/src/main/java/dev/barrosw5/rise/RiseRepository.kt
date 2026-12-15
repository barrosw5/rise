package dev.barrosw5.rise

import uniffi.rise_core.ExerciseProgress
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Calendar
import java.util.TimeZone
import uniffi.rise_core.BodyWeightEntry
import uniffi.rise_core.Category
import uniffi.rise_core.DumbbellWeightMode
import uniffi.rise_core.Equipment
import uniffi.rise_core.Exercise
import uniffi.rise_core.Force
import uniffi.rise_core.Level
import uniffi.rise_core.LogType
import uniffi.rise_core.Mechanic
import uniffi.rise_core.Muscle
import uniffi.rise_core.NewExercise
import uniffi.rise_core.RiseStore
import uniffi.rise_core.SetEntry
import uniffi.rise_core.SetRecord
import uniffi.rise_core.SetType
import uniffi.rise_core.SetValue
import uniffi.rise_core.Template
import uniffi.rise_core.Sex
import uniffi.rise_core.StrengthLift
import uniffi.rise_core.UserProfile
import uniffi.rise_core.strengthExerciseIds
import uniffi.rise_core.strengthLevel

// A routine in the list, with how many exercises it has
data class TemplateSummary(val template: Template, val exerciseCount: Int)

// One exercise inside a routine, with its name already looked up
data class TemplateItem(
    val id: Long,
    val exerciseId: String,
    val name: String,
    // First picture of the exercise, to recognise it at a glance
    val imagePath: String?,
    // How the sets are logged in this routine (chosen by the user, or the exercise's own kind)
    val logType: LogType,
    // True when the reps are counted for each side (left and right)
    val perSide: Boolean,
    // The main muscle, to see at a glance whether two exercises in a row hit the same one
    val primaryMuscle: Muscle?,
    val targetSets: Int?,
    // Reps, or seconds when the exercise is logged by time only
    val targetValue: Int?,
    // The exercise's own rest. Null: the routine's rest, or the one in the settings.
    val restSeconds: Int?,
    // Heaviest weight of the last finished workout with this exercise, in grams (null: none)
    val lastWeightGrams: Int?
)

data class TemplateDetail(val template: Template, val items: List<TemplateItem>)

// One exercise inside a workout, with its name already looked up
data class WorkoutExerciseItem(
    val id: Long,
    val exerciseId: String,
    val name: String,
    val imagePath: String?,
    val logType: LogType,
    // True when the reps are counted for each side (left and right): two fields instead of one
    val perSide: Boolean,
    val primaryMuscle: Muscle?,
    val sets: List<SetEntry>,
    // The sets of the last time this exercise was really done, in any workout, the same way
    // (per side or together) when it ever was (empty: first time)
    val lastTime: List<SetEntry>,
    // Whether `lastTime` was done per side. It differs from `perSide` only when the exercise
    // was never done this way before; then its reps must be read with `repsForMode`.
    val lastTimePerSide: Boolean,
    // The best this exercise was ever done this way (of any workout), already chosen for how it
    // is logged. Null the first time.
    val record: SetRecord?,
    // What the routine this workout came from asks for (null for a free workout)
    val targetSets: Int?,
    val targetValue: Int?,
    // The rest the routine asks for (the exercise's own, or the routine's). Null: the settings.
    val restSeconds: Int?
)

// Sets that really happened (a planned set and a warm-up do not count)
fun WorkoutExerciseItem.doneCount(): Int =
    sets.count { it.confirmed && it.setType == SetType.NORMAL }

// How many sets this exercise has in total: what the routine asks for, or more if the
// workout already has more planned. Null for a free exercise with no plan.
fun WorkoutExerciseItem.totalSets(): Int? {
    val planned = doneCount() + sets.count { !it.confirmed }
    return maxOf(targetSets ?: 0, planned).takeIf { it > 0 }
}

fun WorkoutExerciseItem.isDone(): Boolean = totalSets()?.let { doneCount() >= it } ?: false

// A finished workout in the list of past workouts
data class FinishedWorkoutSummary(val workout: uniffi.rise_core.Workout, val exerciseCount: Int)

// What a calendar day shows about one workout: its name and time, the exercises that really
// had sets, and how many working sets were done
data class WorkoutBrief(
    val workout: uniffi.rise_core.Workout,
    val exerciseNames: List<String>,
    val setCount: Int
)

// What the workout screen needs: the unfinished workout and its exercises
data class WorkoutDetail(
    val id: Long,
    val name: String,
    val startedAt: Long,
    val exercises: List<WorkoutExerciseItem>
)

// Everything the user can type or tick to narrow down the exercise list
data class ExerciseFilters(
    val query: String = "",
    val muscles: List<Muscle> = emptyList(),
    val equipment: List<Equipment> = emptyList(),
    val forces: List<Force> = emptyList(),
    val levels: List<Level> = emptyList(),
    val mechanics: List<Mechanic> = emptyList(),
    val categories: List<Category> = emptyList()
)

// The only class that talks to Rust. Every call runs on Dispatchers.IO,
// so the UI thread is never blocked by the database.
class RiseRepository(private val dbPath: String) {

    // "pt" or "en": names and instructions of the exercises come in this language
    private fun language(): String = LocaleHelper.effectiveCode(RiseApplication.instance)

    // Opened on first use (always inside withContext(IO) below). `lazy` is thread-safe.
    private val store: RiseStore by lazy { timed("open database") { RiseStore.open(dbPath) } }

    suspend fun searchExercises(filters: ExerciseFilters): List<Exercise> =
        withContext(Dispatchers.IO) {
            timed("search exercises") {
                store.searchExercises(
                    query = filters.query,
                    muscles = filters.muscles,
                    equipment = filters.equipment,
                    forces = filters.forces,
                    levels = filters.levels,
                    mechanics = filters.mechanics,
                    categories = filters.categories,
                    language = language()
                )
            }
        }

    // Writes the backup (JSON made by Rust) to a file the user chose. The Uri comes from the
    // system file picker (Storage Access Framework), so no storage permission is needed.
    suspend fun exportBackupTo(uri: Uri) = withContext(Dispatchers.IO) {
        val json = store.exportBackup(nowSeconds())
        val stream = RiseApplication.instance.contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException("cannot open $uri")
        // "wt" truncates: an old, longer file does not leave garbage at the end
        stream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
    }

    // Reads a backup file and REPLACES all user data with it (Rust validates first)
    suspend fun importBackupFrom(uri: Uri) = withContext(Dispatchers.IO) {
        val json = RiseApplication.instance.contentResolver.openInputStream(uri)
            ?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw IOException("cannot open $uri")
        store.importBackup(json)
    }

    // Deletes all user data; only the catalogue and the starter routines are left
    suspend fun resetAllData() = withContext(Dispatchers.IO) {
        store.resetAllData()
    }

    suspend fun getExercise(id: String): Exercise = withContext(Dispatchers.IO) {
        store.getExercise(id, language())
    }

    suspend fun exerciseLogType(id: String): LogType = withContext(Dispatchers.IO) {
        store.exerciseLogType(id)
    }

    // ---------- Templates (routines) ----------

    suspend fun loadTemplates(): List<TemplateSummary> = withContext(Dispatchers.IO) {
        timed("load templates") {
            // The example routines are shown in the app's language (edited ones are left alone)
            store.localizeStarterTemplates(LocaleHelper.effectiveCode(RiseApplication.instance))
            store.listTemplates().map { template ->
                TemplateSummary(template, store.listTemplateExercises(template.id).size)
            }
        }
    }

    // Null when the template does not exist (anymore)
    suspend fun loadTemplate(id: Long): TemplateDetail? = withContext(Dispatchers.IO) {
        val template = store.getTemplate(id) ?: return@withContext null
        val items = store.listTemplateExercises(id).map { item ->
            val exercise = store.getExercise(item.exerciseId, language())
            TemplateItem(
                id = item.id,
                exerciseId = item.exerciseId,
                name = exercise.name,
                imagePath = exercise.images.firstOrNull(),
                logType = item.logType,
                perSide = item.perSide,
                primaryMuscle = exercise.primaryMuscles.firstOrNull(),
                targetSets = item.targetSets?.toInt(),
                targetValue = item.targetValue?.toInt(),
                restSeconds = item.restSeconds?.toInt(),
                lastWeightGrams = store.lastPerformance(item.exerciseId, item.perSide).sets
                    .filter { it.setType == SetType.NORMAL }
                    .maxWeightGrams()
            )
        }
        TemplateDetail(template, items)
    }

    suspend fun createTemplate(name: String): Long = withContext(Dispatchers.IO) {
        store.createTemplate(name, null, nowSeconds())
    }

    suspend fun renameTemplate(id: Long, name: String) = withContext(Dispatchers.IO) {
        // Notes are not edited on screen yet, so keep the ones that exist
        val notes = store.getTemplate(id)?.notes
        store.updateTemplate(id, name, notes)
    }

    suspend fun setTemplateFavorite(id: Long, favorite: Boolean) = withContext(Dispatchers.IO) {
        store.setTemplateFavorite(id, favorite)
    }

    // `ids` is the list of routines in the order the user arranged them
    suspend fun reorderTemplates(ids: List<Long>) = withContext(Dispatchers.IO) {
        store.reorderTemplates(ids)
    }

    suspend fun deleteTemplate(id: Long) = withContext(Dispatchers.IO) {
        store.deleteTemplate(id)
    }

    suspend fun addTemplateExercise(templateId: Long, exerciseId: String) =
        withContext(Dispatchers.IO) {
            store.addTemplateExercise(templateId, exerciseId)
        }

    suspend fun removeTemplateExercise(itemId: Long) = withContext(Dispatchers.IO) {
        store.removeTemplateExercise(itemId)
    }

    // `ids` are the exercises of the routine in the order the user arranged them
    suspend fun reorderTemplateExercises(templateId: Long, ids: List<Long>) =
        withContext(Dispatchers.IO) { store.reorderTemplateExercises(templateId, ids) }

    // Counts the reps of this exercise of the routine for each side, or together
    suspend fun setTemplateExercisePerSide(itemId: Long, perSide: Boolean) =
        withContext(Dispatchers.IO) { store.setTemplateExercisePerSide(itemId, perSide) }

    // `restSeconds` null: the exercise follows the routine's rest (or the settings')
    suspend fun updateTemplateExercise(
        itemId: Long,
        targetSets: Int,
        targetValue: Int,
        restSeconds: Int?
    ) = withContext(Dispatchers.IO) {
        store.updateTemplateExercise(
            itemId, targetSets.toUInt(), targetValue.toUInt(), restSeconds?.toUInt()
        )
    }

    // How this exercise of the routine is logged (Rust resets the target if it changes meaning)
    suspend fun setTemplateExerciseLogType(itemId: Long, logType: LogType) =
        withContext(Dispatchers.IO) { store.setTemplateExerciseLogType(itemId, logType) }

    // The rest of the whole routine; null goes back to the one in the settings
    suspend fun setTemplateRest(templateId: Long, restSeconds: Int?) =
        withContext(Dispatchers.IO) { store.setTemplateRest(templateId, restSeconds?.toUInt()) }

    // Returns the id of the new workout
    suspend fun startWorkoutFromTemplate(templateId: Long): Long = withContext(Dispatchers.IO) {
        store.startWorkoutFromTemplate(templateId, nowSeconds())
    }

    // Returns the id of the new exercise
    suspend fun createCustomExercise(exercise: NewExercise): String =
        withContext(Dispatchers.IO) {
            store.createCustomExercise(exercise)
        }

    // Last 30 days, with "today" in the phone's time zone
    suspend fun loadHomeStats(goalDays: Int): HomeStats = withContext(Dispatchers.IO) {
        val nowMs = System.currentTimeMillis()
        // Rust counts in UTC, so it needs to know how far the user's clock is from it
        val offsetSeconds = TimeZone.getDefault().getOffset(nowMs) / 1000
        val since = nowMs / 1000 - 30L * 86_400
        HomeStats(
            summary = store.homeSummary(since, offsetSeconds),
            todayDay = Math.floorDiv(nowMs / 1000 + offsetSeconds, 86_400L),
            streak = store.streak(goalDays.toUInt(), nowMs / 1000, offsetSeconds),
            strength = strengthSummary()
        )
    }

    // The strength level of the squat, bench press and deadlift, from the best estimated 1RM ever.
    // Blocking: call it from inside withContext(Dispatchers.IO).
    private fun strengthSummary(): StrengthSummary {
        val profile = store.getProfile()
        val sex = profile?.sex
        val birthYear = profile?.birthYear
        // listBodyWeights is newest first, so the first one is the current body weight
        val bodyWeight = store.listBodyWeights().firstOrNull()?.weightGrams
        if (sex == null || birthYear == null || bodyWeight == null) return StrengthSummary.NeedProfile

        val age = (Calendar.getInstance().get(Calendar.YEAR) - birthYear.toInt()).coerceAtLeast(0)

        // For each lift, the best 1RM among the exercises that count for it
        val oneRms = StrengthLift.entries.mapNotNull { lift ->
            val best = strengthExerciseIds(lift)
                // The reference tables are for the lift with both sides together
                .mapNotNull { id -> store.exerciseProgress(id, false).records.bestEstimated1rm?.value }
                .maxOrNull()
            if (best == null) null else lift to best
        }
        if (oneRms.isEmpty()) return StrengthSummary.NoLifts

        val lifts = oneRms.mapNotNull { (lift, oneRm) ->
            // Rust says null when there is no data for this age
            strengthLevel(lift, sex, age.toUInt(), bodyWeight, oneRm)?.let { LiftStrength(it, oneRm) }
        }
        return if (lifts.isEmpty()) StrengthSummary.NeedAge else StrengthSummary.Ready(lifts)
    }

    // The Stats tab for the last `days` days (null = everything)
    suspend fun loadStats(days: Int?): StatsData = withContext(Dispatchers.IO) {
        val nowMs = System.currentTimeMillis()
        val offsetSeconds = TimeZone.getDefault().getOffset(nowMs) / 1000
        val now = nowMs / 1000
        val since = if (days == null) 0L else now - days * 86_400L
        StatsData(
            overview = store.statsOverview(since, now, offsetSeconds, language()),
            weights = store.listBodyWeights(),
            todayDay = Math.floorDiv(now + offsetSeconds, 86_400L),
            since = since,
            strength = strengthSummary()
        )
    }

    // The rep range and weight step the user chose for this exercise (null: the defaults)
    suspend fun progressionSettings(exerciseId: String): uniffi.rise_core.ProgressionSettings? =
        withContext(Dispatchers.IO) { store.getProgressionSettings(exerciseId) }

    suspend fun saveProgressionSettings(
        exerciseId: String,
        settings: uniffi.rise_core.ProgressionSettings
    ) = withContext(Dispatchers.IO) { store.setProgressionSettings(exerciseId, settings) }

    suspend fun clearProgressionSettings(exerciseId: String) = withContext(Dispatchers.IO) {
        store.clearProgressionSettings(exerciseId)
    }

    // Records and history of one exercise
    // done one way (per side, or reps together): each way has its own numbers
    suspend fun exerciseProgress(exerciseId: String, perSide: Boolean): ExerciseProgress =
        withContext(Dispatchers.IO) { store.exerciseProgress(exerciseId, perSide) }

    // The ways this exercise was done (together, per side, or both)
    suspend fun exerciseModes(exerciseId: String): uniffi.rise_core.ExerciseModes =
        withContext(Dispatchers.IO) { store.exerciseModes(exerciseId) }

    // Null when the profile was never saved
    suspend fun loadProfile(): UserProfile? = withContext(Dispatchers.IO) {
        store.getProfile()
    }

    suspend fun saveProfile(
        sex: Sex?,
        birthYear: UShort?,
        heightCm: UShort?,
        dumbbellMode: DumbbellWeightMode
    ) = withContext(Dispatchers.IO) {
        store.saveProfile(sex, birthYear, heightCm, dumbbellMode, nowSeconds())
    }

    // Newest first
    suspend fun listBodyWeights(): List<BodyWeightEntry> = withContext(Dispatchers.IO) {
        store.listBodyWeights()
    }

    suspend fun addBodyWeight(weightGrams: UInt) = withContext(Dispatchers.IO) {
        store.addBodyWeight(weightGrams, nowSeconds())
    }

    // Null when there is no unfinished workout
    suspend fun loadActiveWorkout(): WorkoutDetail? = withContext(Dispatchers.IO) {
        store.getActiveWorkout()?.let { buildWorkoutDetail(it) }
    }

    // The most recent finished workouts, newest first, each with its exercise count
    suspend fun loadFinishedWorkouts(limit: Int = 30): List<FinishedWorkoutSummary> =
        withContext(Dispatchers.IO) {
            store.listFinishedWorkouts(limit.toUInt()).map { workout ->
                FinishedWorkoutSummary(workout, store.listWorkoutExercises(workout.id).size)
            }
        }

    // Every finished workout with at least one confirmed set, newest first. These are the same
    // workouts that the stats count as trained days (Rust applies the same rule to both).
    suspend fun loadAllFinishedWorkouts(): List<uniffi.rise_core.Workout> =
        withContext(Dispatchers.IO) { store.listFinishedWorkouts(UInt.MAX_VALUE) }

    // The short description of one workout for a calendar day
    suspend fun loadWorkoutBrief(workout: uniffi.rise_core.Workout): WorkoutBrief =
        withContext(Dispatchers.IO) {
            val names = mutableListOf<String>()
            var workingSets = 0
            for (entry in store.listWorkoutExercises(workout.id)) {
                val done = store.listSets(entry.id).filter { it.confirmed }
                // An exercise that was added but never trained is not part of what happened
                if (done.isEmpty()) continue
                names += store.getExercise(entry.exerciseId, language()).name
                workingSets += done.count { it.setType == SetType.NORMAL }
            }
            WorkoutBrief(workout, names, workingSets)
        }

    // The workout row itself (name, start and finish time), without its exercises. Null if it
    // does not exist.
    suspend fun loadFinishedWorkout(id: Long): uniffi.rise_core.Workout? =
        withContext(Dispatchers.IO) { store.getWorkout(id) }

    // One finished workout with everything that was done in it. Null if it does not exist.
    suspend fun loadWorkout(id: Long): WorkoutDetail? = withContext(Dispatchers.IO) {
        store.getWorkout(id)?.let { buildWorkoutDetail(it) }
    }

    // Starts a new workout that repeats a finished one; returns the id of the new workout
    suspend fun copyWorkout(sourceId: Long): Long = withContext(Dispatchers.IO) {
        store.copyWorkout(sourceId, nowSeconds())
    }

    // Must run on the IO dispatcher (callers above do)
    private fun buildWorkoutDetail(workout: uniffi.rise_core.Workout): WorkoutDetail {
        // exercise id -> what the routine asks for, when the workout came from a routine
        val targets = workout.templateId
            ?.let { store.listTemplateExercises(it) }
            ?.associateBy { it.exerciseId }
            ?: emptyMap()
        // The rest of the whole routine, for the exercises without one of their own
        val routineRest = workout.templateId?.let { store.getTemplate(it) }?.restSeconds?.toInt()

        val exercises = store.listWorkoutExercises(workout.id).map { entry ->
            val exercise = store.getExercise(entry.exerciseId, language())
            val last = store.lastPerformance(entry.exerciseId, entry.perSide)
            WorkoutExerciseItem(
                id = entry.id,
                exerciseId = entry.exerciseId,
                name = exercise.name,
                imagePath = exercise.images.firstOrNull(),
                logType = entry.logType,
                perSide = entry.perSide,
                primaryMuscle = exercise.primaryMuscles.firstOrNull(),
                sets = store.listSets(entry.id),
                lastTime = last.sets,
                lastTimePerSide = last.perSide,
                record = store.exerciseProgress(entry.exerciseId, entry.perSide).records.bestFor(entry.logType),
                targetSets = targets[entry.exerciseId]?.targetSets?.toInt(),
                targetValue = targets[entry.exerciseId]?.targetValue?.toInt(),
                restSeconds = targets[entry.exerciseId]?.restSeconds?.toInt() ?: routineRest
            )
        }
        return WorkoutDetail(workout.id, workout.name, workout.startedAt, exercises)
    }

    suspend fun startWorkout(name: String): Long = withContext(Dispatchers.IO) {
        store.startWorkout(name, null, nowSeconds())
    }

    suspend fun addExerciseToWorkout(workoutId: Long, exerciseId: String) =
        withContext(Dispatchers.IO) {
            store.addWorkoutExercise(workoutId, exerciseId)
        }

    // The exercises of the running workout in the order the user arranged them (only this
    // workout changes)
    suspend fun reorderWorkoutExercises(workoutId: Long, ids: List<Long>) =
        withContext(Dispatchers.IO) { store.reorderWorkoutExercises(workoutId, ids) }

    // Swaps the exercise of one entry of the running workout; its sets stay (Rust checks the rules)
    suspend fun replaceWorkoutExercise(workoutExerciseId: Long, exerciseId: String) =
        withContext(Dispatchers.IO) {
            store.replaceWorkoutExercise(workoutExerciseId, exerciseId)
        }

    // Saves one set right away; returns the id of the new set. `repsRight`: the right side of a
    // set counted per side (the reps of `value` are the left side), null otherwise.
    suspend fun addSet(workoutExerciseId: Long, setType: SetType, value: SetValue, repsRight: UInt?): Long =
        withContext(Dispatchers.IO) {
            store.addSet(workoutExerciseId, setType, value, repsRight, nowSeconds())
        }

    // The records this set broke (empty for a warm-up or the first time you do the exercise)
    suspend fun newRecords(setId: Long): List<uniffi.rise_core.BrokenRecord> =
        withContext(Dispatchers.IO) {
            store.setNewRecords(setId)
        }

    // A suggested set (copied from an old workout) becomes a real one
    suspend fun confirmSet(setId: Long) = withContext(Dispatchers.IO) {
        store.confirmSet(setId, nowSeconds())
    }

    suspend fun updateSet(setId: Long, setType: SetType, value: SetValue, repsRight: UInt?) =
        withContext(Dispatchers.IO) {
            store.updateSet(setId, setType, value, repsRight)
        }

    suspend fun deleteSet(setId: Long) = withContext(Dispatchers.IO) {
        store.deleteSet(setId)
    }

    // Deletes everything logged for one exercise done one way (per side, or reps together).
    // Returns how many sets went. A workout that is running is not touched.
    suspend fun deleteExerciseHistory(exerciseId: String, perSide: Boolean): UInt =
        withContext(Dispatchers.IO) { store.deleteExerciseHistory(exerciseId, perSide) }

    // Undo of deleteSet: the set comes back in its old position
    suspend fun restoreSet(set: SetEntry) = withContext(Dispatchers.IO) {
        store.restoreSet(set)
    }

    suspend fun finishWorkout(workoutId: Long) = withContext(Dispatchers.IO) {
        store.finishWorkout(workoutId, nowSeconds())
    }

    // The workout finished less than an hour ago that can still be continued (null: none)
    suspend fun resumableWorkout(): uniffi.rise_core.Workout? = withContext(Dispatchers.IO) {
        store.resumableWorkout(nowSeconds())
    }

    suspend fun resumeWorkout(workoutId: Long) = withContext(Dispatchers.IO) {
        store.resumeWorkout(workoutId, nowSeconds())
    }

    // The routine as text for a `.workout` file, and the images it needs
    suspend fun exportRoutine(templateId: Long): uniffi.rise_core.RoutineExport =
        withContext(Dispatchers.IO) { store.exportRoutine(templateId) }

    // What importing a routine file would do (nothing is changed)
    suspend fun previewRoutine(json: String): uniffi.rise_core.RoutinePreview =
        withContext(Dispatchers.IO) { store.previewRoutine(json) }

    // `images` maps the image names of the file to the paths where they were saved here.
    // Returns the id of the new routine.
    suspend fun importRoutine(json: String, images: Map<String, String>): Long =
        withContext(Dispatchers.IO) { store.importRoutine(json, images, nowSeconds()) }

    // Current time as UTC epoch seconds, the unit Rust expects
    private fun nowSeconds(): Long = System.currentTimeMillis() / 1000
}
