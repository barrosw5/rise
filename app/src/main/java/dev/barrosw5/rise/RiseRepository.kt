package dev.barrosw5.rise

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
import uniffi.rise_core.Sex
import uniffi.rise_core.UserProfile

// One exercise inside a workout, with its name already looked up
data class WorkoutExerciseItem(
    val id: Long,
    val exerciseId: String,
    val name: String,
    val logType: LogType,
    val sets: List<SetEntry>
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
                categories = filters.categories
            )
        }

    suspend fun getExercise(id: String): Exercise = withContext(Dispatchers.IO) {
        store.getExercise(id)
    }

    suspend fun exerciseLogType(id: String): LogType = withContext(Dispatchers.IO) {
        store.exerciseLogType(id)
    }

    // Returns the id of the new exercise
    suspend fun createCustomExercise(exercise: NewExercise): String =
        withContext(Dispatchers.IO) {
            store.createCustomExercise(exercise)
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
        val exercises = store.listWorkoutExercises(workout.id).map { entry ->
            WorkoutExerciseItem(
                id = entry.id,
                exerciseId = entry.exerciseId,
                name = store.getExercise(entry.exerciseId).name,
                logType = store.exerciseLogType(entry.exerciseId),
                sets = store.listSets(entry.id)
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
