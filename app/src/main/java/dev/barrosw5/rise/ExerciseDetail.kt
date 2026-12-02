package dev.barrosw5.rise

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import uniffi.rise_core.Exercise
import uniffi.rise_core.LogType
import uniffi.rise_core.StoreException

sealed interface ExerciseDetailUiState {
    data object Loading : ExerciseDetailUiState
    data class Ready(val exercise: Exercise, val logType: LogType) : ExerciseDetailUiState
    data class Error(val message: String) : ExerciseDetailUiState
}

// Loads ONE exercise. The id arrives through the navigation route (see RiseApp).
class ExerciseDetailViewModel(
    private val repository: RiseRepository,
    private val exerciseId: String
) : ViewModel() {

    private val _state = MutableStateFlow<ExerciseDetailUiState>(ExerciseDetailUiState.Loading)
    val state: StateFlow<ExerciseDetailUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.value = try {
                ExerciseDetailUiState.Ready(
                    repository.getExercise(exerciseId),
                    repository.exerciseLogType(exerciseId)
                )
            } catch (e: StoreException) {
                ExerciseDetailUiState.Error(storeMessage(e, R.string.load_exercise_failed))
            }
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                // The route argument "id" is handed over in a SavedStateHandle
                val id = createSavedStateHandle().get<String>("id").orEmpty()
                ExerciseDetailViewModel(riseApplication().repository, id)
            }
        }
    }
}

@Composable
fun ExerciseDetailScreen(
    modifier: Modifier = Modifier,
    viewModel: ExerciseDetailViewModel = viewModel(factory = ExerciseDetailViewModel.Factory)
) {
    val state by viewModel.state.collectAsState()

    when (val current = state) {
        ExerciseDetailUiState.Loading -> Text(appString(R.string.loading), modifier = modifier.padding(16.dp))
        is ExerciseDetailUiState.Error ->
            Text(appString(R.string.error_prefix, current.message), modifier = modifier.padding(16.dp))
        is ExerciseDetailUiState.Ready ->
            ExerciseDetailContent(current.exercise, current.logType, modifier)
    }
}

@Composable
private fun ExerciseDetailContent(
    exercise: Exercise,
    logType: LogType,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(exercise.name, style = MaterialTheme.typography.headlineMedium)

        // Images side by side, swipe to see the next one
        if (exercise.images.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(exercise.images) { path ->
                    ExerciseImage(
                        path = path,
                        modifier = Modifier
                            .width(280.dp)
                            .height(200.dp)
                    )
                }
            }
        }

        // Small facts as chips. Optional ones only appear when the exercise has them.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tag(appString(R.string.tag_level, exercise.level.pretty()))
            Tag(appString(R.string.tag_category, exercise.category.pretty()))
            exercise.equipment?.let { Tag(appString(R.string.tag_equipment, it.pretty())) }
            exercise.force?.let { Tag(appString(R.string.tag_force, it.pretty())) }
            exercise.mechanic?.let { Tag(appString(R.string.tag_mechanic, it.pretty())) }
            Tag(appString(R.string.tag_logged_as, logType.pretty()))
            if (exercise.id.startsWith("custom_")) Tag(appString(R.string.tag_custom))
        }

        Section(appString(R.string.primary_muscles), exercise.primaryMuscles.joinToString { it.pretty() })
        if (exercise.secondaryMuscles.isNotEmpty()) {
            Section(appString(R.string.secondary_muscles), exercise.secondaryMuscles.joinToString { it.pretty() })
        }

        if (exercise.instructions.isNotEmpty()) {
            Text(appString(R.string.instructions), style = MaterialTheme.typography.titleMedium)
            exercise.instructions.forEachIndexed { index, step ->
                Text("${index + 1}. $step", modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun Tag(text: String) {
    AssistChip(onClick = {}, label = { Text(text) })
}

@Composable
private fun Section(title: String, body: String) {
    Column {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(body)
    }
}
