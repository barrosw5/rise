package dev.barrosw5.rise

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
class WorkoutViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow<WorkoutUiState>(WorkoutUiState.Loading)
    val state: StateFlow<WorkoutUiState> = _state.asStateFlow()

    private var repository: RiseRepository? = null

    init {
        viewModelScope.launch {
            try {
                val dbFile = application.getDatabasePath("rise.db")
                dbFile.parentFile?.mkdirs()
                repository = RiseRepository.open(dbFile.absolutePath)
                refresh()
            } catch (e: StoreException) {
                _state.value = WorkoutUiState.Error(e.message ?: "Could not open the database")
            }
        }
    }

    fun logTestSet() = run { it.logTestSet() }

    fun finishWorkout() = run { it.finishWorkout() }

    // Runs a write, then reads the data again so the screen shows what is really saved
    private fun run(action: suspend (RiseRepository) -> Unit) {
        val repo = repository ?: return
        viewModelScope.launch {
            try {
                action(repo)
                refresh()
            } catch (e: StoreException) {
                _state.value = WorkoutUiState.Error(e.message ?: "Database error")
            }
        }
    }

    private suspend fun refresh() {
        val repo = repository ?: return
        _state.value = WorkoutUiState.Ready(repo.loadActiveWorkout())
    }
}
