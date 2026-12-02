package dev.barrosw5.rise

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
import uniffi.rise_core.SetType
import uniffi.rise_core.SetValue
import uniffi.rise_core.Template
import uniffi.rise_core.Sex
import uniffi.rise_core.UserProfile

// A routine in the list, with how many exercises it has
data class TemplateSummary(val template: Template, val exerciseCount: Int)

// One exercise inside a routine, with its name already looked up
data class TemplateItem(
    val id: Long,
    val exerciseId: String,
    val name: String,
    // First picture of the exercise, to recognise it at a glance
    val imagePath: String?,
    val logType: LogType,
    val targetSets: Int?,
    // Reps, or seconds for timed exercises
    val targetValue: Int?,
    val restSeconds: Int?
)

data class TemplateDetail(val template: Template, val items: List<TemplateItem>)

// One exercise inside a workout, with its name already looked up
data class WorkoutExerciseItem(
    val id: Long,
    val exerciseId: String,
    val name: String,
    val imagePath: String?,
    val logType: LogType,
    val sets: List<SetEntry>,
    // The sets of the last finished workout that had this exercise (empty: first time)
    val lastTime: List<SetEntry>,
    // What the routine this workout came from asks for (null for a free workout)
    val targetSets: Int?,
    val targetValue: Int?,
    val restSeconds: Int?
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
    private val store: RiseStore by lazy { RiseStore.open(dbPath) }

    suspend fun searchExercises(filters: ExerciseFilters): List<Exercise> =
        withContext(Dispatchers.IO) {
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

    suspend fun getExercise(id: String): Exercise = withContext(Dispatchers.IO) {
        store.getExercise(id, language())
    }

    suspend fun exerciseLogType(id: String): LogType = withContext(Dispatchers.IO) {
        store.exerciseLogType(id)
    }

    // ---------- Templates (routines) ----------

    suspend fun loadTemplates(): List<TemplateSummary> = withContext(Dispatchers.IO) {
        // The example routines are shown in the app's language (edited ones are left alone)
        store.localizeStarterTemplates(LocaleHelper.effectiveCode(RiseApplication.instance))
        store.listTemplates().map { template ->
            TemplateSummary(template, store.listTemplateExercises(template.id).size)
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
                logType = store.exerciseLogType(item.exerciseId),
                targetSets = item.targetSets?.toInt(),
                targetValue = item.targetValue?.toInt(),
                restSeconds = item.restSeconds?.toInt()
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

    suspend fun moveTemplateExercise(itemId: Long, up: Boolean) = withContext(Dispatchers.IO) {
        store.moveTemplateExercise(itemId, up)
    }

    suspend fun updateTemplateExercise(
        itemId: Long,
        targetSets: Int,
        targetValue: Int,
        restSeconds: Int
    ) = withContext(Dispatchers.IO) {
        store.updateTemplateExercise(
            itemId, targetSets.toUInt(), targetValue.toUInt(), restSeconds.toUInt()
        )
    }

    // Both return the id of the new workout
    suspend fun startWorkoutFromTemplate(templateId: Long): Long = withContext(Dispatchers.IO) {
        store.startWorkoutFromTemplate(templateId, nowSeconds())
    }

    suspend fun copyLastWorkout(): Long = withContext(Dispatchers.IO) {
        store.copyLastWorkout(nowSeconds())
    }

    // Returns the id of the new exercise
    suspend fun createCustomExercise(exercise: NewExercise): String =
        withContext(Dispatchers.IO) {
            store.createCustomExercise(exercise)
        }

    // Last 30 days, with "today" in the phone's time zone
    suspend fun loadHomeStats(): HomeStats = withContext(Dispatchers.IO) {
        val nowMs = System.currentTimeMillis()
        // Rust counts in UTC, so it needs to know how far the user's clock is from it
        val offsetSeconds = TimeZone.getDefault().getOffset(nowMs) / 1000
        val since = nowMs / 1000 - 30L * 86_400
        HomeStats(
            summary = store.homeSummary(since, offsetSeconds),
            todayDay = Math.floorDiv(nowMs / 1000 + offsetSeconds, 86_400L)
        )
    }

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
        val workout = store.getActiveWorkout() ?: return@withContext null
        // exercise id -> what the routine asks for, when the workout came from a routine
        val targets = workout.templateId
            ?.let { store.listTemplateExercises(it) }
            ?.associateBy { it.exerciseId }
            ?: emptyMap()

        val exercises = store.listWorkoutExercises(workout.id).map { entry ->
            val exercise = store.getExercise(entry.exerciseId, language())
            WorkoutExerciseItem(
                id = entry.id,
                exerciseId = entry.exerciseId,
                name = exercise.name,
                imagePath = exercise.images.firstOrNull(),
                logType = store.exerciseLogType(entry.exerciseId),
                sets = store.listSets(entry.id),
                lastTime = store.lastPerformance(entry.exerciseId),
                targetSets = targets[entry.exerciseId]?.targetSets?.toInt(),
                targetValue = targets[entry.exerciseId]?.targetValue?.toInt(),
                restSeconds = targets[entry.exerciseId]?.restSeconds?.toInt()
            )
        }
        WorkoutDetail(workout.id, workout.name, workout.startedAt, exercises)
    }

    suspend fun startWorkout(name: String): Long = withContext(Dispatchers.IO) {
        store.startWorkout(name, null, nowSeconds())
    }

    suspend fun addExerciseToWorkout(workoutId: Long, exerciseId: String) =
        withContext(Dispatchers.IO) {
            store.addWorkoutExercise(workoutId, exerciseId)
        }

    // Saves one set right away
    suspend fun addSet(workoutExerciseId: Long, setType: SetType, value: SetValue) =
        withContext(Dispatchers.IO) {
            store.addSet(workoutExerciseId, setType, value, nowSeconds())
        }

    // A suggested set (copied from an old workout) becomes a real one
    suspend fun confirmSet(setId: Long) = withContext(Dispatchers.IO) {
        store.confirmSet(setId, nowSeconds())
    }

    suspend fun updateSet(setId: Long, setType: SetType, value: SetValue) =
        withContext(Dispatchers.IO) {
            store.updateSet(setId, setType, value)
        }

    suspend fun deleteSet(setId: Long) = withContext(Dispatchers.IO) {
        store.deleteSet(setId)
    }

    // Undo of deleteSet: the set comes back in its old position
    suspend fun restoreSet(set: SetEntry) = withContext(Dispatchers.IO) {
        store.restoreSet(set)
    }

    suspend fun finishWorkout(workoutId: Long) = withContext(Dispatchers.IO) {
        store.finishWorkout(workoutId, nowSeconds())
    }

    // Current time as UTC epoch seconds, the unit Rust expects
    private fun nowSeconds(): Long = System.currentTimeMillis() / 1000
}
