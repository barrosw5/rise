package dev.barrosw5.rise

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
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
import uniffi.rise_core.BrokenRecord
import uniffi.rise_core.StoreException
import uniffi.rise_core.Workout

// ---------------------------------------------------------------------------
// The page shown right after "Finish workout": what you just did, in four numbers, and the
// records you broke. It only SHOWS numbers that already exist (the sets, the times and the
// records Rust reported when each set was confirmed). It does not calculate any rule.
// ---------------------------------------------------------------------------

// The records broken while you train. They are kept here, and not in the workout's ViewModel,
// because that ViewModel is gone by the time the summary opens, and is also rebuilt if you
// leave the workout and come back with "Continue". The summary takes them and empties this.
// The list is lost if Android kills the app in the middle of a workout (then the summary just
// has no records). Records of an abandoned workout are harmless: the summary only shows the
// ones whose set is in the workout it is about.
object WorkoutSummaryHandoff {
    var records: List<SessionRecord> = emptyList()
}

// A record, with the name of the exercise it belongs to
data class SummaryRecord(val exerciseName: String, val record: BrokenRecord)

data class WorkoutSummary(
    val name: String,
    // Null when the finish time is unknown
    val durationSeconds: Long?,
    val exerciseCount: Int,
    val setCount: Int,
    val records: List<SummaryRecord>,
    // The exercises that have at least one confirmed set, in workout order (to list what was done)
    val exercises: List<WorkoutExerciseItem>
)

sealed interface WorkoutSummaryUiState {
    data object Loading : WorkoutSummaryUiState
    // `summary` is null when the workout does not exist (anymore)
    data class Ready(val summary: WorkoutSummary?) : WorkoutSummaryUiState
    data class Error(val message: String) : WorkoutSummaryUiState
}

class WorkoutSummaryViewModel(
    private val repository: RiseRepository,
    private val workoutId: Long
) : ViewModel() {

    private val _state = MutableStateFlow<WorkoutSummaryUiState>(WorkoutSummaryUiState.Loading)
    val state: StateFlow<WorkoutSummaryUiState> = _state.asStateFlow()

    init {
        // Taken once, here, so opening the page again later does not show old records
        val handedOver = WorkoutSummaryHandoff.records.toList()
        WorkoutSummaryHandoff.records = emptyList()
        viewModelScope.launch {
            _state.value = try {
                val detail = repository.loadWorkout(workoutId)
                val row = repository.loadFinishedWorkout(workoutId)
                WorkoutSummaryUiState.Ready(detail?.let { buildSummary(it, row, handedOver) })
            } catch (e: StoreException) {
                WorkoutSummaryUiState.Error(storeMessage(e, R.string.load_workout_failed))
            }
        }
    }

    private fun buildSummary(
        detail: WorkoutDetail,
        row: Workout?,
        handedOver: List<SessionRecord>
    ): WorkoutSummary {
        val finishedAt = row?.finishedAt
        val duration = if (row != null && finishedAt != null) {
            (finishedAt - row.startedAt).coerceAtLeast(0)
        } else {
            null
        }

        // A record only counts if its set is still in the workout (it may have been deleted
        // afterwards). When one kind of record was broken twice for the same exercise, only
        // the last one, the final number, is shown.
        val confirmedSets = detail.exercises.flatMap { it.sets }.filter { it.confirmed }.map { it.id }.toSet()
        val names = detail.exercises.associate { it.id to it.name }
        val records = handedOver
            .filter { it.setId in confirmedSets }
            .groupBy { it.workoutExerciseId to it.record.kind }
            .map { it.value.last() }
            .mapNotNull { found -> names[found.workoutExerciseId]?.let { SummaryRecord(it, found.record) } }

        return WorkoutSummary(
            name = detail.name,
            durationSeconds = duration,
            // The same meaning as the rest of the app: warm-ups and unconfirmed sets do not count
            exerciseCount = detail.exercises.count { it.doneCount() > 0 },
            setCount = detail.exercises.sumOf { it.doneCount() },
            records = records,
            exercises = detail.exercises.filter { item -> item.sets.any { it.confirmed } }
        )
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                // The route argument "id" arrives in a SavedStateHandle
                val id = createSavedStateHandle().get<Long>("id") ?: 0L
                WorkoutSummaryViewModel(riseApplication().repository, id)
            }
        }
    }
}

@Composable
fun WorkoutSummaryScreen(
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WorkoutSummaryViewModel = viewModel(factory = WorkoutSummaryViewModel.Factory)
) {
    val state by viewModel.state.collectAsState()

    // A short, satisfying buzz when the page opens: the workout is over
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(Unit) { haptic.performHapticFeedback(HapticFeedbackType.Confirm) }

    // True when the page opened before its data arrived: then the summary fades in
    val openedLoading = remember { state is WorkoutSummaryUiState.Loading }

    Column(modifier = modifier.fillMaxSize()) {
        when (val current = state) {
            // Nothing to show: the data arrives in a blink and then fades in
            WorkoutSummaryUiState.Loading -> Unit
            is WorkoutSummaryUiState.Error ->
                EmptyNote(appString(R.string.error_prefix, current.message), Modifier.padding(ScreenPadding))
            is WorkoutSummaryUiState.Ready -> {
                val summary = current.summary
                if (summary == null) {
                    EmptyNote(appString(R.string.template_missing), Modifier.padding(ScreenPadding))
                } else {
                    SummaryContent(summary, onDone, openedLoading)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.SummaryContent(summary: WorkoutSummary, onDone: () -> Unit, fadeIn: Boolean) {
    // The stickman springs up into place, like on the "New PR!" notice
    val lift = remember { Animatable(0f) }
    LaunchedEffect(Unit) { lift.animateTo(1f, Motion.celebrate()) }

    Column(
        modifier = Modifier
            .weight(1f)
            .fadeInIf(fadeIn)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ScreenPadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            RiseLogo(
                size = 72.dp,
                modifier = Modifier.graphicsLayer {
                    val progress = lift.value
                    translationY = (1f - progress) * Motion.RISE_DISTANCE_DP.dp.toPx() * 2
                    scaleX = 0.7f + 0.3f * progress
                    scaleY = 0.7f + 0.3f * progress
                }
            )
            ScreenTitle(appString(R.string.summary_title), subtitle = summary.name)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(
                appString(R.string.stat_time),
                summary.durationSeconds?.let { formatTotalTime(it.toInt()) } ?: "–",
                Modifier.weight(1f)
            )
            StatTile(
                appString(R.string.summary_exercises), summary.exerciseCount.toString(), Modifier.weight(1f),
                countTo = summary.exerciseCount
            )
            StatTile(
                appString(R.string.stat_sets), summary.setCount.toString(), Modifier.weight(1f),
                accent = true, countTo = summary.setCount
            )
        }

        if (summary.records.isNotEmpty()) {
            SectionHeader(appString(R.string.summary_records))
            Panel(highlighted = true) {
                summary.records.forEachIndexed { index, found ->
                    // Each record arrives a moment after the one above it
                    StaggerIn(animate = true, index = index + 2) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                RiseIcons.Trophy,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(found.exerciseName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    recordText(found.record),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // What was done, exercise by exercise: the page is a short log of the workout, not just
        // a few numbers. Each exercise is one quiet card: its image, its name, and its sets.
        if (summary.exercises.isNotEmpty()) {
            SectionHeader(appString(R.string.summary_log))
            summary.exercises.forEachIndexed { index, item ->
                StaggerIn(animate = true, index = index + 3) {
                    SummaryExercise(item)
                }
            }
        }
    }

    AccentButton(
        appString(R.string.summary_done),
        onClick = onDone,
        icon = RiseIcons.Check,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ScreenPadding, vertical = 12.dp)
    )
}

// One exercise of the log: image and name on top, then the sets that were done on one line each
// (warm-ups are marked by describeSet). The numbers are the ones typed in the workout.
@Composable
private fun SummaryExercise(item: WorkoutExerciseItem) {
    val done = item.sets.filter { it.confirmed }
    Panel(padding = 12.dp) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ExerciseThumb(item.imagePath, size = 40.dp)
            Text(item.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        }
        done.forEach { set ->
            Text(
                describeSet(set),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
