package dev.barrosw5.rise

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import uniffi.rise_core.Exercise
import uniffi.rise_core.LogType
import uniffi.rise_core.Muscle
import uniffi.rise_core.StoreException

sealed interface ExercisesUiState {
    data object Loading : ExercisesUiState
    data class Ready(val exercises: List<Exercise>) : ExercisesUiState
    data class Error(val message: String) : ExercisesUiState
}

class ExercisesViewModel(private val repository: RiseRepository) : ViewModel() {

    private val _filters = MutableStateFlow(ExerciseFilters())
    val filters: StateFlow<ExerciseFilters> = _filters.asStateFlow()

    private val _state = MutableStateFlow<ExercisesUiState>(ExercisesUiState.Loading)
    val state: StateFlow<ExercisesUiState> = _state.asStateFlow()

    // Feedback for the user ("Exercise created", or why it failed). Null means nothing to show.
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    // The search that is running now, so a newer one can cancel it
    private var searchJob: Job? = null

    init {
        search()
    }

    fun setFilters(newFilters: ExerciseFilters) {
        _filters.value = newFilters
        search()
    }

    fun createExercise(name: String, logType: LogType, muscles: List<Muscle>) {
        viewModelScope.launch {
            _message.value = try {
                repository.createCustomExercise(name, logType, muscles)
                // Search again so the new exercise shows up in the list
                search()
                "Exercise created"
            } catch (e: StoreException) {
                e.message ?: "Could not create the exercise"
            }
        }
    }

    fun dismissMessage() {
        _message.value = null
    }

    private fun search() {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _state.value = try {
                ExercisesUiState.Ready(repository.searchExercises(_filters.value))
            } catch (e: StoreException) {
                ExercisesUiState.Error(e.message ?: "Could not load the exercises")
            }
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { ExercisesViewModel(riseApplication().repository) }
        }
    }
}
