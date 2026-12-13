package dev.barrosw5.rise

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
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
import uniffi.rise_core.StoreException
import java.text.DateFormat
import java.util.Date

// ---------------------------------------------------------------------------
// The list of past workouts
// ---------------------------------------------------------------------------

sealed interface HistoryUiState {
    data object Loading : HistoryUiState
    data class Ready(val workouts: List<FinishedWorkoutSummary>) : HistoryUiState
    data class Error(val message: String) : HistoryUiState
}

class HistoryViewModel(private val repository: RiseRepository) : ViewModel() {

    private val _state = MutableStateFlow<HistoryUiState>(HistoryUiState.Loading)
    val state: StateFlow<HistoryUiState> = _state.asStateFlow()

    fun refresh() {
        viewModelScope.launch {
            _state.value = try {
                HistoryUiState.Ready(repository.loadFinishedWorkouts())
            } catch (e: StoreException) {
                HistoryUiState.Error(storeMessage(e, R.string.load_workouts_failed))
            }
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { HistoryViewModel(riseApplication().repository) }
        }
    }
}

// Your last finished workouts, newest first. Tap one to see what you did in it.
@Composable
fun HistoryScreen(
    onBack: () -> Unit,
    onOpenWorkout: (Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HistoryViewModel = viewModel(factory = HistoryViewModel.Factory)
) {
    val state by viewModel.state.collectAsState()
    RefreshOnResume(viewModel::refresh)

    Column(modifier = modifier.fillMaxSize()) {
        TopBar(onBack = onBack, title = appString(R.string.history_title))
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ScreenPadding, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (val current = state) {
                // The title is already there; the blocks have the height of a workout card
                HistoryUiState.Loading -> LoadingSkeleton(rows = 4, rowHeight = 88.dp)
                is HistoryUiState.Error -> EmptyNote(appString(R.string.error_prefix, current.message))
                is HistoryUiState.Ready -> {
                    if (current.workouts.isEmpty()) {
                        EmptyState(appString(R.string.history_empty))
                    }
                    current.workouts.forEach { summary ->
                        Panel(onClick = { onOpenWorkout(summary.workout.id) }, padding = 14.dp) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(summary.workout.name, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        formatWorkoutDate(summary.workout.startedAt),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        exerciseCountText(summary.exerciseCount),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Icon(
                                    RiseIcons.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// ONE past workout: what was done, and a button to repeat it
// ---------------------------------------------------------------------------

sealed interface PastWorkoutUiState {
    data object Loading : PastWorkoutUiState
    // `workout` is null when it does not exist (anymore)
    data class Ready(val workout: WorkoutDetail?, val message: String? = null) : PastWorkoutUiState
    data class Error(val message: String) : PastWorkoutUiState
}

class PastWorkoutViewModel(
    private val repository: RiseRepository,
    private val workoutId: Long
) : ViewModel() {

    private val _state = MutableStateFlow<PastWorkoutUiState>(PastWorkoutUiState.Loading)
    val state: StateFlow<PastWorkoutUiState> = _state.asStateFlow()

    // When THIS workout ended, if it can still be continued (it is the last one, and it ended
    // less than an hour ago: Rust decides). Null otherwise.
    private val _resumableSince = MutableStateFlow<Long?>(null)
    val resumableSince: StateFlow<Long?> = _resumableSince.asStateFlow()

    fun refresh() {
        viewModelScope.launch {
            _state.value = try {
                PastWorkoutUiState.Ready(repository.loadWorkout(workoutId))
            } catch (e: StoreException) {
                PastWorkoutUiState.Error(storeMessage(e, R.string.load_workout_failed))
            }
            // Not being able to read it only hides "Continue", so the error is not shown
            _resumableSince.value = try {
                repository.resumableWorkout()?.takeIf { it.id == workoutId }?.finishedAt
            } catch (e: StoreException) {
                null
            }
        }
    }

    // Opens this workout again (finished by mistake); `onResumed` opens the workout page
    fun resume(onResumed: () -> Unit) {
        viewModelScope.launch {
            try {
                repository.resumeWorkout(workoutId)
            } catch (e: StoreException.Validation) {
                // For example, the hour is over, or another workout was started meanwhile
                val workout = (_state.value as? PastWorkoutUiState.Ready)?.workout
                _state.value = PastWorkoutUiState.Ready(workout, storeMessage(e, R.string.invalid_action))
                _resumableSince.value = null
                return@launch
            } catch (e: StoreException) {
                _state.value = PastWorkoutUiState.Error(storeMessage(e, R.string.db_error))
                return@launch
            }
            onResumed()
        }
    }

    // Starts a new workout with the same exercises and sets, then `onStarted` opens it
    fun repeat(onStarted: () -> Unit) {
        viewModelScope.launch {
            try {
                repository.copyWorkout(workoutId)
            } catch (e: StoreException.Validation) {
                // For example "there is already an active workout": tell, do not crash
                val workout = (_state.value as? PastWorkoutUiState.Ready)?.workout
                _state.value = PastWorkoutUiState.Ready(workout, storeMessage(e, R.string.invalid_action))
                return@launch
            } catch (e: StoreException) {
                _state.value = PastWorkoutUiState.Error(storeMessage(e, R.string.db_error))
                return@launch
            }
            onStarted()
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                // The route argument "id" arrives in a SavedStateHandle
                val id = createSavedStateHandle().get<Long>("id") ?: 0L
                PastWorkoutViewModel(riseApplication().repository, id)
            }
        }
    }
}

// Like the overview of a routine, but with the numbers that were really done
@Composable
fun PastWorkoutScreen(
    onBack: () -> Unit,
    onOpenExercise: (String) -> Unit,
    onStarted: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PastWorkoutViewModel = viewModel(factory = PastWorkoutViewModel.Factory)
) {
    val state by viewModel.state.collectAsState()
    val resumableSince by viewModel.resumableSince.collectAsState()
    RefreshOnResume(viewModel::refresh)

    val workout = (state as? PastWorkoutUiState.Ready)?.workout
    // True when the page opened before its data arrived: then the list fades in
    val openedLoading = remember { state is PastWorkoutUiState.Loading }

    Column(modifier = modifier.fillMaxSize()) {
        TopBar(onBack = onBack, title = workout?.name)

        when (val current = state) {
            // Nothing to show: the data arrives in a blink and then fades in
            PastWorkoutUiState.Loading -> Unit
            is PastWorkoutUiState.Error ->
                EmptyNote(appString(R.string.error_prefix, current.message), Modifier.padding(ScreenPadding))
            is PastWorkoutUiState.Ready -> {
                if (workout == null) {
                    EmptyNote(appString(R.string.template_missing), Modifier.padding(ScreenPadding))
                } else {
                    // The list scrolls; the Repeat button stays below it
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fadeInIf(openedLoading)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = ScreenPadding, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            formatWorkoutDate(workout.startedAt),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        workout.exercises.forEach { item ->
                            PastExercise(item, onClick = { onOpenExercise(item.exerciseId) })
                        }
                    }
                    if (current.message != null) {
                        Text(
                            current.message,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = ScreenPadding)
                        )
                    }
                    // Finished by mistake? For an hour, this workout can be opened again. It is
                    // the smaller action, under the explanation; "Repeat" stays the main one.
                    resumableSince?.let { finishedAt ->
                        val minutesAgo = ((System.currentTimeMillis() / 1000 - finishedAt) / 60)
                            .toInt().coerceAtLeast(0)
                        Column(
                            modifier = Modifier.padding(horizontal = ScreenPadding).padding(top = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                appString(R.string.home_finished_title),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                appString(R.string.home_finished_text, workout.name, minutesAgo),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    AccentButton(
                        appString(R.string.repeat_workout),
                        onClick = { viewModel.repeat(onStarted) },
                        icon = RiseIcons.Repeat,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = ScreenPadding)
                            .padding(top = 12.dp, bottom = if (resumableSince != null) 0.dp else 12.dp)
                    )
                    if (resumableSince != null) {
                        TextAction(
                            appString(R.string.home_resume_finished),
                            onClick = { viewModel.resume(onStarted) },
                            centered = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = ScreenPadding, vertical = 4.dp)
                                .heightIn(min = 44.dp)
                        )
                    }
                }
            }
        }
    }
}

// One exercise: its name, then every set that was done, one per line
@Composable
private fun PastExercise(item: WorkoutExerciseItem, onClick: () -> Unit) {
    // A planned set that was never done is not part of what happened
    val done = item.sets.filter { it.confirmed }
    Panel(onClick = onClick, padding = 12.dp) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ExerciseThumb(item.imagePath, size = 48.dp)
            Text(item.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        }
        if (done.isNotEmpty()) {
            Hairline()
        }
        done.forEachIndexed { index, set ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "${index + 1}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(20.dp)
                )
                Text(describeSet(set), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

// Epoch seconds (UTC) -> date and time in the phone's language and time zone
private fun formatWorkoutDate(epochSeconds: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochSeconds * 1000))
