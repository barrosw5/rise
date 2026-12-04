package dev.barrosw5.rise

import uniffi.rise_core.ExerciseProgress
import uniffi.rise_core.ProgressionSettings
import uniffi.rise_core.ProgressionSuggestion
import uniffi.rise_core.suggestProgression
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
    data class Ready(
        val exercise: Exercise,
        val logType: LogType,
        val progress: ExerciseProgress,
        val suggestion: ProgressionSuggestion?,
        val range: RepRange
    ) : ExerciseDetailUiState
    data class Error(val message: String) : ExerciseDetailUiState
}

// Loads ONE exercise. The id arrives through the navigation route (see RiseApp).
class ExerciseDetailViewModel(
    private val repository: RiseRepository,
    private val settings: SettingsRepository,
    private val exerciseId: String
) : ViewModel() {

    private val _state = MutableStateFlow<ExerciseDetailUiState>(ExerciseDetailUiState.Loading)
    val state: StateFlow<ExerciseDetailUiState> = _state.asStateFlow()

    // Called every time the page shows, so the records follow any edited or deleted set
    fun refresh() {
        viewModelScope.launch {
            _state.value = try {
                val logType = repository.exerciseLogType(exerciseId)
                val progress = repository.exerciseProgress(exerciseId)
                // The exercise's own rep range and step, or the defaults (8-12, the Profile step)
                val saved = repository.progressionSettings(exerciseId)
                val range = RepRange(
                    repMin = saved?.repMin?.toInt() ?: DEFAULT_REP_MIN,
                    repMax = saved?.repMax?.toInt() ?: DEFAULT_REP_MAX,
                    step = saved?.let { gramsToUnit(it.stepGrams.toDouble()) } ?: settings.weightStep.value,
                    custom = saved != null
                )
                // Only weighted exercises get a weight suggestion, based on the last workout
                val stepGrams = unitToGrams(range.step).toUInt()
                val suggestion = progress.sessions.firstOrNull()
                    ?.takeIf { logType == LogType.WEIGHT_REPS }
                    ?.let { suggestProgression(it, range.repMin.toUInt(), range.repMax.toUInt(), stepGrams) }
                ExerciseDetailUiState.Ready(
                    repository.getExercise(exerciseId),
                    logType,
                    progress,
                    suggestion,
                    range
                )
            } catch (e: StoreException) {
                ExerciseDetailUiState.Error(storeMessage(e, R.string.load_exercise_failed))
            }
        }
    }

    // Saves this exercise's rep range and step, then shows the new suggestion
    fun saveRange(repMin: Int, repMax: Int, step: Double) {
        viewModelScope.launch {
            try {
                repository.saveProgressionSettings(
                    exerciseId,
                    ProgressionSettings(
                        repMin.toUInt(), repMax.toUInt(), unitToGrams(step).toUInt()
                    )
                )
            } catch (e: StoreException) {
                _state.value = ExerciseDetailUiState.Error(storeMessage(e, R.string.load_exercise_failed))
                return@launch
            }
            refresh()
        }
    }

    // Back to the defaults
    fun resetRange() {
        viewModelScope.launch {
            try {
                repository.clearProgressionSettings(exerciseId)
            } catch (e: StoreException) {
                _state.value = ExerciseDetailUiState.Error(storeMessage(e, R.string.load_exercise_failed))
                return@launch
            }
            refresh()
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                // The route argument "id" is handed over in a SavedStateHandle
                val id = createSavedStateHandle().get<String>("id").orEmpty()
                val app = riseApplication()
                ExerciseDetailViewModel(app.repository, app.settings, id)
            }
        }
    }
}

@Composable
fun ExerciseDetailScreen(
    // The exercise shown: its name and picture are shared with the row you came from
    // (see SharedElements.kt)
    exerciseId: String,
    modifier: Modifier = Modifier,
    viewModel: ExerciseDetailViewModel = viewModel(factory = ExerciseDetailViewModel.Factory)
) {
    val state by viewModel.state.collectAsState()
    RefreshOnResume(viewModel::refresh)
    // True when the page opened before its data arrived: then the content fades in, unless
    // the name and picture were already on screen from the row that was tapped (they stay)
    val hinted = remember { SharedHints.get("exercise-name-$exerciseId") != null }
    val openedLoading = remember { state is ExerciseDetailUiState.Loading }

    when (val current = state) {
        // Only the name and the picture of the row that was tapped, if there was one: they are
        // what flies in, and the rest of the page fills in under them
        ExerciseDetailUiState.Loading -> ExerciseDetailHeader(exerciseId, modifier)
        is ExerciseDetailUiState.Error ->
            Text(appString(R.string.error_prefix, current.message), modifier = modifier.padding(16.dp))
        is ExerciseDetailUiState.Ready ->
            ExerciseDetailContent(current, viewModel, modifier.fadeInIf(openedLoading && !hinted))
    }
}

// The top of the page while the data is still loading: what the tapped row already told us
// (the name, the muscle and the first picture), laid out exactly like the finished page, so
// the shared elements have something to fly to in the very first frame, and nothing moves
// when the real data replaces this.
@Composable
private fun ExerciseDetailHeader(exerciseId: String, modifier: Modifier = Modifier) {
    val name = SharedHints.get("exercise-name-$exerciseId") ?: return
    val muscles = SharedHints.get("exercise-muscles-$exerciseId") ?: ""
    val image = SharedHints.get("exercise-image-$exerciseId")
    Column(
        modifier = modifier.padding(horizontal = ScreenPadding, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                name,
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.sharedBoundsOf("exercise-name-$exerciseId")
            )
            Text(
                muscles,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            if (exerciseId.startsWith("custom_")) {
                Text(
                    appString(R.string.tag_custom),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (image != null) {
            ExerciseImage(
                path = image,
                modifier = Modifier
                    .sharedElementOf("exercise-image-$exerciseId")
                    .fillMaxWidth()
                    .height(220.dp)
                    .clip(PanelShape)
            )
        }
    }
}

@Composable
private fun ExerciseDetailContent(
    ready: ExerciseDetailUiState.Ready,
    viewModel: ExerciseDetailViewModel,
    modifier: Modifier = Modifier
) {
    val exercise = ready.exercise
    val logType = ready.logType
    // Index of the image shown full screen, or null when none is open
    var fullScreenIndex by remember { mutableStateOf<Int?>(null) }

    fullScreenIndex?.let { index ->
        FullScreenImages(
            paths = exercise.images,
            startIndex = index,
            onBack = { fullScreenIndex = null }
        )
    }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ScreenPadding, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                exercise.name,
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.sharedBoundsOf("exercise-name-${exercise.id}")
            )
            Text(
                exercise.primaryMuscles.joinToString { it.pretty() },
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            if (exercise.id.startsWith("custom_")) {
                Text(
                    appString(R.string.tag_custom),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // One image per page: swipe sideways for the next one, tap to see it big
        if (exercise.images.isNotEmpty()) {
            val pagerState = rememberPagerState { exercise.images.size }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HorizontalPager(
                    state = pagerState,
                    pageSpacing = 10.dp,
                    modifier = Modifier.fillMaxWidth()
                ) { page ->
                    // Only the first picture is the one that came from the list
                    val shared = if (page == 0) Modifier.sharedElementOf("exercise-image-${exercise.id}") else Modifier
                    ExerciseImage(
                        path = exercise.images[page],
                        modifier = shared
                            .fillMaxWidth()
                            .height(220.dp)
                            .clip(PanelShape)
                            .clickable { fullScreenIndex = page }
                    )
                }
                PageDots(count = exercise.images.size, current = pagerState.currentPage)
            }
        }

        // What you did with it: suggestion, records, trend and history
        ExerciseProgressSection(
            ready.progress, ready.suggestion, logType,
            range = ready.range,
            onSaveRange = viewModel::saveRange,
            onResetRange = viewModel::resetRange
        )

        SectionHeader(appString(R.string.about_exercise))
        // The facts as a small spec sheet. Optional ones only appear when the exercise has them.
        Panel(padding = 14.dp) {
            Fact(appString(R.string.filter_level), exercise.level.pretty())
            Fact(appString(R.string.filter_category), exercise.category.pretty())
            exercise.equipment?.let { Fact(appString(R.string.filter_equipment), it.pretty()) }
            exercise.force?.let { Fact(appString(R.string.filter_force), it.pretty()) }
            exercise.mechanic?.let { Fact(appString(R.string.filter_mechanic), it.pretty()) }
            Fact(appString(R.string.log_label), logType.pretty())
            if (exercise.secondaryMuscles.isNotEmpty()) {
                Fact(appString(R.string.secondary_muscles), exercise.secondaryMuscles.joinToString { it.pretty() })
            }
        }

        if (exercise.instructions.isNotEmpty()) {
            SectionHeader(appString(R.string.instructions))
            exercise.instructions.forEachIndexed { index, step ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    // The step number in the accent, in its own column so the text lines up
                    Text(
                        "${index + 1}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.width(22.dp)
                    )
                    Text(
                        step,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        Box(Modifier.height(16.dp))
    }
}

// A row of small dots, the current one in the accent. Only shown with more than one page.
@Composable
private fun PageDots(count: Int, current: Int, onDark: Boolean = false) {
    if (count < 2) return
    val colors = MaterialTheme.colorScheme
    val idle = if (onDark) Color.White.copy(alpha = 0.35f) else colors.outline
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
    ) {
        repeat(count) { index ->
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (index == current) (if (onDark) Color.White else colors.primary) else idle)
            )
        }
    }
}

// A dialog that fills the whole screen, with the same swiping. The system back gesture closes it too.
@Composable
private fun FullScreenImages(paths: List<String>, startIndex: Int, onBack: () -> Unit) {
    val pagerState = rememberPagerState(initialPage = startIndex) { paths.size }
    Dialog(
        onDismissRequest = onBack,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
            Column(modifier = Modifier.safeDrawingPadding()) {
                IconAction(RiseIcons.Close, appString(R.string.back_label), onBack, tint = Color.White)
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) { page ->
                    // Fit shows the whole image, without cropping
                    ExerciseImage(
                        path = paths[page],
                        contentScale = ContentScale.Fit,
                        background = Color.Black,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                PageDots(count = paths.size, current = pagerState.currentPage, onDark = true)
                Box(Modifier.height(16.dp))
            }
        }
    }
}

// One line of the spec sheet: the name on the left, the value on the right
@Composable
private fun Fact(label: String, value: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.42f)
        )
        Text(
            value,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(0.58f)
        )
    }
}
