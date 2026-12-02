package dev.barrosw5.rise

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.rise_core.RiseStore
import uniffi.rise_core.SetType
import uniffi.rise_core.SetValue

// What the screen needs to know about the active workout
data class ActiveWorkoutSummary(val workoutId: Long, val setCount: Int)

// The only class that talks to Rust. Every call runs on Dispatchers.IO,
// so the UI thread is never blocked by the database.
class RiseRepository private constructor(private val store: RiseStore) {

    companion object {
        suspend fun open(path: String): RiseRepository = withContext(Dispatchers.IO) {
            RiseRepository(RiseStore.open(path))
        }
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
