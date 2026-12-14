package dev.barrosw5.rise

import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import uniffi.rise_core.LogParts
import uniffi.rise_core.StoreException
import uniffi.rise_core.logTypeFromParts
import java.io.File
import java.io.IOException

// ---------------------------------------------------------------------------
// The list of routines (used by the Workouts tab and by the Home shortcuts)
// ---------------------------------------------------------------------------

sealed interface TemplatesUiState {
    data object Loading : TemplatesUiState
    data class Ready(val templates: List<TemplateSummary>, val message: String? = null) :
        TemplatesUiState
    data class Error(val message: String) : TemplatesUiState
}

class TemplatesViewModel(private val repository: RiseRepository) : ViewModel() {

    private val _state = MutableStateFlow<TemplatesUiState>(TemplatesUiState.Loading)
    val state: StateFlow<TemplatesUiState> = _state.asStateFlow()

    fun refresh() {
        viewModelScope.launch { load() }
    }

    fun createTemplate(name: String, onCreated: (Long) -> Unit) {
        var newId = 0L
        write(onSuccess = { onCreated(newId) }) { newId = repository.createTemplate(name) }
    }

    fun toggleFavorite(summary: TemplateSummary) {
        write { repository.setTemplateFavorite(summary.template.id, !summary.template.isFavorite) }
    }

    // The list in the new order, after the user dropped a routine in another place
    fun reorder(newOrder: List<TemplateSummary>) {
        // The new order is shown at once; Rust saves it and the list is read again after
        (_state.value as? TemplatesUiState.Ready)?.let { _state.value = it.copy(templates = newOrder) }
        write { repository.reorderTemplates(newOrder.map { it.template.id }) }
    }

    fun deleteTemplate(id: Long) {
        write { repository.deleteTemplate(id) }
    }

    // Both start a workout and then call `onStarted`, so the screen can open it
    fun startFromTemplate(templateId: Long, onStarted: () -> Unit) {
        write(onSuccess = onStarted) { repository.startWorkoutFromTemplate(templateId) }
    }

    private fun write(onSuccess: () -> Unit = {}, action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (e: StoreException.Validation) {
                // For example "there is already an active workout": tell, do not crash
                showMessage(storeMessage(e, R.string.invalid_action))
                return@launch
            } catch (e: StoreException) {
                _state.value = TemplatesUiState.Error(storeMessage(e, R.string.db_error))
                return@launch
            }
            load()
            onSuccess()
        }
    }

    private fun showMessage(message: String) {
        val templates = (_state.value as? TemplatesUiState.Ready)?.templates ?: emptyList()
        _state.value = TemplatesUiState.Ready(templates, message)
    }

    private suspend fun load() {
        _state.value = try {
            TemplatesUiState.Ready(repository.loadTemplates())
        } catch (e: StoreException) {
            TemplatesUiState.Error(storeMessage(e, R.string.load_workouts_failed))
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { TemplatesViewModel(riseApplication().repository) }
        }
    }
}

// ---------------------------------------------------------------------------
// ONE routine being edited (its exercises, order, sets and rest)
// ---------------------------------------------------------------------------

sealed interface TemplateEditorUiState {
    data object Loading : TemplateEditorUiState
    // `detail` is null when the routine was deleted
    data class Ready(val detail: TemplateDetail?, val message: String? = null) :
        TemplateEditorUiState
    data class Error(val message: String) : TemplateEditorUiState
}

class TemplateEditorViewModel(
    private val repository: RiseRepository,
    private val routineShare: RoutineShare,
    settings: SettingsRepository,
    private val templateId: Long
) : ViewModel() {

    // The rest chosen in the Profile: what "Default" means for a routine without its own rest
    val defaultRestSeconds: StateFlow<Int> = settings.defaultRestSeconds

    private val _state = MutableStateFlow<TemplateEditorUiState>(TemplateEditorUiState.Loading)
    val state: StateFlow<TemplateEditorUiState> = _state.asStateFlow()

    fun refresh() {
        viewModelScope.launch { load() }
    }

    fun rename(name: String) = write { repository.renameTemplate(templateId, name) }

    fun toggleFavorite() {
        val template = (_state.value as? TemplateEditorUiState.Ready)?.detail?.template ?: return
        write { repository.setTemplateFavorite(templateId, !template.isFavorite) }
    }

    fun addExercise(exerciseId: String) =
        write { repository.addTemplateExercise(templateId, exerciseId) }

    fun removeExercise(itemId: Long) = write { repository.removeTemplateExercise(itemId) }

    // The exercises in the new order, after the user dropped one in another place
    fun reorder(newOrder: List<TemplateItem>) {
        // The new order is shown at once; Rust saves it and the routine is read again after
        (_state.value as? TemplateEditorUiState.Ready)?.let { ready ->
            ready.detail?.let { _state.value = ready.copy(detail = it.copy(items = newOrder)) }
        }
        write { repository.reorderTemplateExercises(templateId, newOrder.map { it.id }) }
    }

    // Counts the reps of this exercise for each side (left and right), or together
    fun setPerSide(item: TemplateItem, perSide: Boolean) {
        if (perSide != item.perSide) write { repository.setTemplateExercisePerSide(item.id, perSide) }
    }

    // `restSeconds` null: the exercise follows the rest of the routine
    fun updateTargets(item: TemplateItem, targetSets: Int, targetValue: Int, restSeconds: Int?) {
        // Never below 1 set, 1 rep (or second), or 0 seconds of rest
        write {
            repository.updateTemplateExercise(
                item.id, maxOf(1, targetSets), maxOf(1, targetValue), restSeconds?.let { maxOf(0, it) }
            )
        }
    }

    // Turns weight, reps or time on or off for this exercise of the routine. Rust says which
    // mixes exist: one without reps and without time is refused with a message.
    fun setLogParts(item: TemplateItem, parts: LogParts) {
        val logType = logTypeFromParts(parts)
        if (logType == null) {
            val detail = (_state.value as? TemplateEditorUiState.Ready)?.detail
            _state.value = TemplateEditorUiState.Ready(detail, appString(R.string.log_needs_reps_or_time))
            return
        }
        if (logType != item.logType) write { repository.setTemplateExerciseLogType(item.id, logType) }
    }

    // The rest of the whole routine; null goes back to the one in the Profile
    fun setRoutineRest(seconds: Int?) {
        write { repository.setTemplateRest(templateId, seconds?.let { maxOf(0, it) }) }
    }

    fun delete(onDeleted: () -> Unit) {
        write(onSuccess = onDeleted) { repository.deleteTemplate(templateId) }
    }

    // Builds the `.workout` file of this routine; `onFile` opens the share sheet with it
    fun share(onFile: (File) -> Unit) {
        val detail = (_state.value as? TemplateEditorUiState.Ready)?.detail ?: return
        viewModelScope.launch {
            try {
                onFile(routineShare.createFile(templateId, detail.template.name))
            } catch (e: StoreException) {
                _state.value = TemplateEditorUiState.Ready(detail, storeMessage(e, R.string.share_failed))
            } catch (e: IOException) {
                _state.value = TemplateEditorUiState.Ready(detail, appString(R.string.share_failed))
            }
        }
    }

    // Starts a workout from this routine, then `onStarted` opens it
    fun start(onStarted: () -> Unit) {
        write(onSuccess = onStarted) { repository.startWorkoutFromTemplate(templateId) }
    }

    private fun write(onSuccess: () -> Unit = {}, action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (e: StoreException.Validation) {
                val detail = (_state.value as? TemplateEditorUiState.Ready)?.detail
                _state.value = TemplateEditorUiState.Ready(detail, storeMessage(e, R.string.invalid_value))
                return@launch
            } catch (e: StoreException) {
                _state.value = TemplateEditorUiState.Error(storeMessage(e, R.string.db_error))
                return@launch
            }
            load()
            onSuccess()
        }
    }

    private suspend fun load() {
        _state.value = try {
            TemplateEditorUiState.Ready(repository.loadTemplate(templateId))
        } catch (e: StoreException) {
            TemplateEditorUiState.Error(storeMessage(e, R.string.load_workout_failed))
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                // The route argument "id" arrives in a SavedStateHandle
                val id = createSavedStateHandle().get<Long>("id") ?: 0L
                val app = riseApplication()
                TemplateEditorViewModel(app.repository, app.routineShare, app.settings, id)
            }
        }
    }
}
