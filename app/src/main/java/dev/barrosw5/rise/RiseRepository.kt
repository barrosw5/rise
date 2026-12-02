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
import uniffi.rise_core.RiseStore
import uniffi.rise_core.SetType
import uniffi.rise_core.SetValue
import uniffi.rise_core.Sex
import uniffi.rise_core.UserProfile

// What the screen needs to know about the active workout
data class ActiveWorkoutSummary(val workoutId: Long, val setCount: Int)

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

    // Returns the id of the new exercise
    suspend fun createCustomExercise(
        name: String,
        logType: LogType,
        primaryMuscles: List<Muscle>
    ): String = withContext(Dispatchers.IO) {
        store.createCustomExercise(name, logType, primaryMuscles)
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
    suspend fun loadActiveWorkout(): ActiveWorkoutSummary? = withContext(Dispatchers.IO) {
        val workout = store.getActiveWorkout() ?: return@withContext null
        val setCount = store.listWorkoutExercises(workout.id)
            .sumOf { store.listSets(it.id).size }
        ActiveWorkoutSummary(workout.id, setCount)
    }

    // Resumes the active workout (or starts one) and saves one set right away
    suspend fun logTestSet() = withContext(Dispatchers.IO) {
        val workoutId = store.getActiveWorkout()?.id
            ?: store.startWorkout("Test workout", null, nowSeconds())

        val existing = store.listWorkoutExercises(workoutId)
        val workoutExerciseId = if (existing.isEmpty()) {
            // First exercise of the catalogue, only for this test
            val first = store.searchExercises(
                "", emptyList(), emptyList(), emptyList(),
                emptyList(), emptyList(), emptyList()
            ).first()
            store.addWorkoutExercise(workoutId, first.id)
        } else {
            existing[0].id
        }

        store.addSet(
            workoutExerciseId,
            SetType.NORMAL,
            SetValue.WeightReps(20000u, 10u),
            nowSeconds()
        )
    }

    suspend fun finishWorkout() = withContext(Dispatchers.IO) {
        store.getActiveWorkout()?.let { store.finishWorkout(it.id, nowSeconds()) }
    }

    // Current time as UTC epoch seconds, the unit Rust expects
    private fun nowSeconds(): Long = System.currentTimeMillis() / 1000
}
