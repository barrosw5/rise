package dev.barrosw5.rise

import android.net.Uri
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
import uniffi.rise_core.NewExercise
import uniffi.rise_core.StoreException
import java.io.IOException

sealed interface ExercisesUiState {
    data object Loading : ExercisesUiState
    data class Ready(val exercises: List<Exercise>) : ExercisesUiState
    data class Error(val message: String) : ExercisesUiState
}

class ExercisesViewModel(
    private val repository: RiseRepository,
    private val imageStore: ImageStore
) : ViewModel() {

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

    // `imageUris` are the pictures the user picked; they are copied into the app first
    fun createExercise(exercise: NewExercise, imageUris: List<Uri>) {
        viewModelScope.launch {
            val savedImages = mutableListOf<String>()
            _message.value = try {
                imageUris.forEach { savedImages += imageStore.import(it) }
                repository.createCustomExercise(exercise.copy(images = savedImages))
                // Search again so the new exercise shows up in the list
                search()
                appString(R.string.exercise_created)
            } catch (e: StoreException) {
                // Nothing was saved, so the copied images would be orphans
                savedImages.forEach { imageStore.delete(it) }
                storeMessage(e, R.string.create_exercise_failed)
            } catch (e: IOException) {
                savedImages.forEach { imageStore.delete(it) }
                appString(R.string.save_images_failed)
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
                ExercisesUiState.Error(storeMessage(e, R.string.load_exercises_failed))
            }
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = riseApplication()
                ExercisesViewModel(app.repository, app.imageStore)
            }
        }
    }
}
