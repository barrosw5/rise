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

// The three states the workout screen can be in
sealed interface WorkoutUiState {
    data object Loading : WorkoutUiState
    data class Ready(val active: ActiveWorkoutSummary?) : WorkoutUiState
    data class Error(val message: String) : WorkoutUiState
}

// Holds the screen state. It survives screen rotation, unlike a plain composable.
class WorkoutViewModel(private val repository: RiseRepository) : ViewModel() {

    private val _state = MutableStateFlow<WorkoutUiState>(WorkoutUiState.Loading)
    val state: StateFlow<WorkoutUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch { refresh() }
    }

    fun logTestSet() = run { repository.logTestSet() }

    fun finishWorkout() = run { repository.finishWorkout() }

    // Runs a write, then reads the data again so the screen shows what is really saved
    private fun run(action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (e: StoreException) {
                _state.value = WorkoutUiState.Error(e.message ?: "Database error")
                return@launch
            }
            refresh()
        }
    }

    private suspend fun refresh() {
        _state.value = try {
            WorkoutUiState.Ready(repository.loadActiveWorkout())
        } catch (e: StoreException) {
            WorkoutUiState.Error(e.message ?: "Could not open the database")
        }
    }

    companion object {
        // Tells Android how to build this ViewModel (it needs the repository)
        val Factory = viewModelFactory {
            initializer { WorkoutViewModel(riseApplication().repository) }
        }
    }
}
