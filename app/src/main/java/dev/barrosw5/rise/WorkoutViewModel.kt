package dev.barrosw5.rise

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import uniffi.rise_core.StoreException

// The three states of the workout screens. `workout` is null when nothing is in progress.
sealed interface WorkoutUiState {
    data object Loading : WorkoutUiState
    data class Ready(val workout: WorkoutDetail?) : WorkoutUiState
    data class Error(val message: String) : WorkoutUiState
}

// Holds the active workout for the Home and Workout screens
class WorkoutViewModel(private val repository: RiseRepository) : ViewModel() {

    private val _state = MutableStateFlow<WorkoutUiState>(WorkoutUiState.Loading)
    val state: StateFlow<WorkoutUiState> = _state.asStateFlow()

    // Reads the workout again from Rust. Screens call it every time they come back into view.
    fun refresh() {
        viewModelScope.launch { load() }
    }

    // `onStarted` runs after the workout exists, so the screen can navigate to it
    fun startWorkout(onStarted: () -> Unit) {
        write(onSuccess = onStarted) { repository.startWorkout("Workout") }
    }

    fun addExercise(exerciseId: String) {
        val workout = (_state.value as? WorkoutUiState.Ready)?.workout ?: return
        write { repository.addExerciseToWorkout(workout.id, exerciseId) }
    }

    fun finishWorkout(onFinished: () -> Unit) {
        val workout = (_state.value as? WorkoutUiState.Ready)?.workout ?: return
        write(onSuccess = onFinished) { repository.finishWorkout(workout.id) }
    }

    // Runs a write, reads everything again, and only then tells the screen it worked
    private fun write(onSuccess: () -> Unit = {}, action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (e: StoreException) {
                _state.value = WorkoutUiState.Error(e.message ?: "Database error")
                return@launch
            }
            load()
            onSuccess()
        }
    }

    private suspend fun load() {
        _state.value = try {
            WorkoutUiState.Ready(repository.loadActiveWorkout())
        } catch (e: StoreException) {
            WorkoutUiState.Error(e.message ?: "Could not load the workout")
        }
    }

    companion object {
        // Tells Android how to build this ViewModel (it needs the repository)
        val Factory = viewModelFactory {
            initializer { WorkoutViewModel(riseApplication().repository) }
        }
    }
}
