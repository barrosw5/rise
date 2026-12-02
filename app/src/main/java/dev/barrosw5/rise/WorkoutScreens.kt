package dev.barrosw5.rise

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import uniffi.rise_core.LogType
import uniffi.rise_core.SetEntry
import uniffi.rise_core.SetType
import uniffi.rise_core.SetValue
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.text.DecimalFormat
import java.util.Date

// Runs `onResume` every time this screen becomes visible again (for example after
// coming back from another screen), so it never shows old data.
@Composable
fun RefreshOnResume(onResume: () -> Unit) {
    // Inside a NavHost, this owner is the screen itself, not the whole activity
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) onResume()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        // Called when the screen leaves the composition: stop listening
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

// Dashboard: quick data and shortcuts
@Composable
fun HomeScreen(
    onOpenWorkout: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WorkoutViewModel = viewModel(factory = WorkoutViewModel.Factory),
    templatesViewModel: TemplatesViewModel = viewModel(factory = TemplatesViewModel.Factory),
    statsViewModel: HomeStatsViewModel = viewModel(factory = HomeStatsViewModel.Factory)
) {
    val state by viewModel.state.collectAsState()
    val templatesState by templatesViewModel.state.collectAsState()
    val statsState by statsViewModel.state.collectAsState()
    RefreshOnResume(viewModel::refresh)
    RefreshOnResume(templatesViewModel::refresh)
    RefreshOnResume(statsViewModel::refresh)

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Rise", style = MaterialTheme.typography.headlineMedium)

        when (val current = state) {
            WorkoutUiState.Loading -> Text(appString(R.string.loading))
            is WorkoutUiState.Error -> Text(appString(R.string.error_prefix, current.message))
            is WorkoutUiState.Ready -> {
                val workout = current.workout
                if (workout == null) {
                    // Navigates only after Rust has created the workout
                    Button(onClick = { viewModel.startWorkout(onStarted = onOpenWorkout) }) {
                        Text(appString(R.string.home_start_empty))
                    }
                    OutlinedButton(onClick = { templatesViewModel.copyLastWorkout(onOpenWorkout) }) {
                        Text(appString(R.string.home_repeat_last))
                    }

                    // Favourite routines: one tap to start
                    val favorites = (templatesState as? TemplatesUiState.Ready)
                        ?.templates?.filter { it.template.isFavorite } ?: emptyList()
                    if (favorites.isNotEmpty()) {
                        Text(appString(R.string.home_favourites), style = MaterialTheme.typography.titleMedium)
                        favorites.forEach { summary ->
                            Button(
                                onClick = {
                                    templatesViewModel.startFromTemplate(
                                        summary.template.id, onOpenWorkout
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(appString(R.string.name_with_count, summary.template.name, exerciseCountText(summary.exerciseCount))) }
                        }
                    }
                    val message = (templatesState as? TemplatesUiState.Ready)?.message
                    if (message != null) {
                        Text(message, color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    Text(appString(R.string.home_in_progress, exerciseCountText(workout.exercises.size)))
                    Button(onClick = onOpenWorkout) { Text(appString(R.string.home_resume)) }
                }
            }
        }

        // The short version of the Stats tab: your last days and what you trained
        if (statsState is HomeStatsUiState.Ready) {
            HomeStatsSection(
                stats = (statsState as HomeStatsUiState.Ready).stats,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

// The workout in progress. `viewModel` is a parameter so the exercise picker can share it.
@Composable
fun WorkoutScreen(
    onAddExercise: () -> Unit,
    onOpenExercise: (String) -> Unit,
    onFinished: () -> Unit,
    viewModel: WorkoutViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    val weightStep by viewModel.weightStepKg.collectAsState()
    val restEndsAt by viewModel.restEndsAtMs.collectAsState()
    RefreshOnResume(viewModel::refresh)

    // Android 13+ asks before showing notifications. We ask when the first rest starts.
    val context = LocalContext.current
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* if denied, the rest still shows on screen, only the alert is missing */ }
    LaunchedEffect(restEndsAt != 0L) {
        if (restEndsAt != 0L &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Keeps the screen on while a workout is open, and lets it sleep again afterwards
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    // A workout is taller than the screen, so it scrolls. imePadding keeps the
    // fields visible above the keyboard.
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when (val current = state) {
            WorkoutUiState.Loading -> Text(appString(R.string.loading))
            is WorkoutUiState.Error -> Text(appString(R.string.error_prefix, current.message))
            is WorkoutUiState.Ready -> {
                val workout = current.workout
                if (workout == null) {
                    Text(appString(R.string.workout_none))
                } else {
                    RestTimerBar(
                        endsAtMs = restEndsAt,
                        onAddSeconds = viewModel::addRestSeconds,
                        onSkip = viewModel::skipRest
                    )

                    Text(workout.name, style = MaterialTheme.typography.headlineMedium)
                    Text(appString(R.string.workout_started, formatTime(workout.startedAt)))

                    if (current.message != null) {
                        Text(current.message, color = MaterialTheme.colorScheme.error)
                    }

                    if (current.deletedSet != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(appString(R.string.set_deleted))
                            TextButton(onClick = viewModel::undoDelete) { Text(appString(R.string.undo)) }
                        }
                    }

                    if (workout.exercises.isEmpty()) {
                        Text(appString(R.string.workout_no_exercises))
                    }
                    workout.exercises.forEach { item ->
                        ExerciseCard(
                            item = item,
                            onOpenExercise = { onOpenExercise(item.exerciseId) },
                            weightStep = weightStep,
                            onAddSet = { weight, reps, seconds, warmUp ->
                                viewModel.addSet(
                                    item.id, item.logType, weight, reps, seconds, warmUp
                                )
                            },
                            onUpdateSet = { setId, weight, reps, seconds, warmUp, onSaved ->
                                viewModel.updateSet(
                                    setId, item.logType, weight, reps, seconds, warmUp, onSaved
                                )
                            },
                            onDeleteSet = viewModel::deleteSet,
                            onConfirmSet = viewModel::confirmSet
                        )
                    }

                    Button(onClick = onAddExercise) { Text(appString(R.string.add_exercise)) }
                    OutlinedButton(onClick = { viewModel.finishWorkout(onFinished) }) {
                        Text(appString(R.string.finish_workout))
                    }
                }
            }
        }
    }
}

// Shows the time left of the rest. It only reads the end time and subtracts "now" a few
// times per second, so it is always right, even after the app was closed and reopened.
@Composable
private fun RestTimerBar(endsAtMs: Long, onAddSeconds: (Int) -> Unit, onSkip: () -> Unit) {
    if (endsAtMs == 0L) return

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // Restarts when a new end time arrives, and stops by itself when the rest is over
    LaunchedEffect(endsAtMs) {
        while (true) {
            now = System.currentTimeMillis()
            if (now >= endsAtMs) break
            delay(250)
        }
    }
    val remaining = ((endsAtMs - now + 999) / 1000).coerceAtLeast(0)

    Card {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (remaining > 0) appString(R.string.rest_remaining, remaining / 60, remaining % 60)
                else appString(R.string.rest_over),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { onAddSeconds(30) }) { Text("+30 s") }
            TextButton(onClick = onSkip) { Text(if (remaining > 0) appString(R.string.skip) else appString(R.string.close)) }
        }
    }
}

// One exercise of the workout: its sets so far, and the fields for the next one
@Composable
private fun ExerciseCard(
    item: WorkoutExerciseItem,
    onOpenExercise: () -> Unit,
    weightStep: Double,
    onAddSet: (weight: String, reps: String, seconds: String, warmUp: Boolean) -> Unit,
    onUpdateSet: (
        setId: Long, weight: String, reps: String, seconds: String,
        warmUp: Boolean, onSaved: () -> Unit
    ) -> Unit,
    onDeleteSet: (SetEntry) -> Unit,
    onConfirmSet: (Long) -> Unit
) {
    // The set being edited, or null when no editor is open
    var editing by remember { mutableStateOf<SetEntry?>(null) }

    // The fields start with the values of the last confirmed set of this workout, so
    // repeating it is one tap. With no set yet, they start with what you did last time.
    // `remember(key)` resets them whenever that set changes (a new set was saved).
    val last = item.sets.lastOrNull { it.confirmed } ?: item.lastTime.lastOrNull()
    // With no history at all, the routine's target is the starting point
    val target = item.targetValue?.toString() ?: ""
    var weight by remember(last?.id) { mutableStateOf(initialWeight(last)) }
    var reps by remember(last?.id) {
        mutableStateOf(if (last == null) target else initialReps(last))
    }
    var seconds by remember(last?.id) {
        mutableStateOf(if (last == null) target else initialSeconds(last))
    }
    var warmUp by remember(last?.id) { mutableStateOf(false) }

    Card {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Tap the picture or the name to see the instructions and more images
            Row(
                modifier = Modifier.clickable(onClick = onOpenExercise),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ExerciseThumb(item.imagePath, size = 56.dp)
                Text(
                    item.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            // What the routine asks for, for example "Target: 3 x 10" or "Target: 3 x 30 s"
            if (item.targetSets != null && item.targetValue != null) {
                val target = if (item.logType == LogType.TIME) {
                    formatDuration(item.targetValue)
                } else {
                    item.targetValue.toString()
                }
                Text(
                    appString(R.string.target_line, item.targetSets, target),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (item.lastTime.isNotEmpty()) {
                Text(
                    appString(R.string.last_time, item.lastTime.joinToString(" | ") { describeSet(it) }),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            item.sets.forEachIndexed { index, set ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Tap a set to edit or delete it
                    Text(
                        "${index + 1}. ${describeSet(set)}" + if (set.confirmed) "" else "  " + appString(R.string.planned),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { editing = set }
                    )
                    // A copied set only counts once you confirm you really did it
                    if (!set.confirmed) {
                        TextButton(onClick = { onConfirmSet(set.id) }) { Text(appString(R.string.done)) }
                    }
                }
            }

            // Only the fields this exercise needs
            when (item.logType) {
                LogType.WEIGHT_REPS -> {
                    NumberField(appString(R.string.weight_kg), weight, step = weightStep, decimal = true) {
                        weight = it
                    }
                    NumberField(appString(R.string.reps), reps, step = 1.0, decimal = false) { reps = it }
                }
                LogType.REPS_ONLY ->
                    NumberField(appString(R.string.reps), reps, step = 1.0, decimal = false) { reps = it }
                // Time is picked with two wheels (minutes and seconds), not typed
                LogType.TIME ->
                    DurationPicker(seconds.toIntOrNull() ?: 0, { seconds = it.toString() })
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = warmUp,
                    onClick = { warmUp = !warmUp },
                    label = { Text(appString(R.string.warm_up)) }
                )
                Button(onClick = { onAddSet(weight, reps, seconds, warmUp) }) {
                    Text(appString(R.string.add_set))
                }
            }
        }
    }

    editing?.let { set ->
        EditSetDialog(
            set = set,
            logType = item.logType,
            weightStep = weightStep,
            onSave = { w, r, sec, warm ->
                // The editor closes only after the change was saved
                onUpdateSet(set.id, w, r, sec, warm) { editing = null }
            },
            onDelete = {
                onDeleteSet(set)
                editing = null
            },
            onDismiss = { editing = null }
        )
    }
}

// Pop-up to correct a saved set, or delete it
@Composable
private fun EditSetDialog(
    set: SetEntry,
    logType: LogType,
    weightStep: Double,
    onSave: (weight: String, reps: String, seconds: String, warmUp: Boolean) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    // The fields start with the values saved in this set
    var weight by remember(set.id) { mutableStateOf(initialWeight(set)) }
    var reps by remember(set.id) { mutableStateOf(initialReps(set)) }
    var seconds by remember(set.id) { mutableStateOf(initialSeconds(set)) }
    var warmUp by remember(set.id) { mutableStateOf(set.setType == SetType.WARM_UP) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.edit_set)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (logType) {
                    LogType.WEIGHT_REPS -> {
                        NumberField(appString(R.string.weight_kg), weight, step = weightStep, decimal = true) {
                            weight = it
                        }
                        NumberField(appString(R.string.reps), reps, step = 1.0, decimal = false) { reps = it }
                    }
                    LogType.REPS_ONLY ->
                        NumberField(appString(R.string.reps), reps, step = 1.0, decimal = false) { reps = it }
                    LogType.TIME ->
                        DurationPicker(seconds.toIntOrNull() ?: 0, { seconds = it.toString() })
                }
                FilterChip(
                    selected = warmUp,
                    onClick = { warmUp = !warmUp },
                    label = { Text(appString(R.string.warm_up)) }
                )
                TextButton(onClick = onDelete) {
                    Text(appString(R.string.delete_set), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(weight, reps, seconds, warmUp) }) { Text(appString(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(appString(R.string.cancel)) } }
    )
}

// A big number field with - and + buttons. The text is kept as text while typing.
@Composable
private fun NumberField(
    label: String,
    value: String,
    step: Double,
    decimal: Boolean,
    onChange: (String) -> Unit
) {
    // An empty or unreadable field counts as 0 for the buttons
    val current = value.trim().replace(',', '.').toDoubleOrNull() ?: 0.0

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(
            onClick = { onChange(formatNumber(maxOf(0.0, current - step))) },
            modifier = Modifier.size(56.dp),
            contentPadding = PaddingValues(0.dp)
        ) { Text("-", style = MaterialTheme.typography.headlineSmall) }

        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            label = { Text(label) },
            textStyle = MaterialTheme.typography.headlineSmall.copy(textAlign = TextAlign.Center),
            keyboardOptions = KeyboardOptions(
                keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number
            ),
            singleLine = true,
            modifier = Modifier.weight(1f)
        )

        OutlinedButton(
            onClick = { onChange(formatNumber(current + step)) },
            modifier = Modifier.size(56.dp),
            contentPadding = PaddingValues(0.dp)
        ) { Text("+", style = MaterialTheme.typography.headlineSmall) }
    }
}

// Starting values for the fields, taken from the previous set (if any)
private fun initialWeight(last: SetEntry?): String =
    when (val v = last?.value) {
        is SetValue.WeightReps -> formatNumber(v.weightGrams.toDouble() / 1000)
        else -> ""
    }

private fun initialReps(last: SetEntry?): String =
    when (val v = last?.value) {
        is SetValue.WeightReps -> v.reps.toString()
        is SetValue.RepsOnly -> v.reps.toString()
        else -> ""
    }

private fun initialSeconds(last: SetEntry?): String =
    when (val v = last?.value) {
        is SetValue.Time -> v.durationSeconds.toString()
        else -> ""
    }

// One line of text for a saved set, for example "W  20 kg x 10"
private fun describeSet(set: SetEntry): String {
    val warm = if (set.setType == SetType.WARM_UP) appString(R.string.warm_up_paren) + " " else ""
    val text = when (val v = set.value) {
        is SetValue.WeightReps -> "${formatNumber(v.weightGrams.toDouble() / 1000)} kg x ${v.reps}"
        is SetValue.RepsOnly -> appString(R.string.reps_count, v.reps.toInt())
        is SetValue.Time -> formatDuration(v.durationSeconds.toInt())
    }
    return warm + text
}

// 22.5 -> "22,5" (or "22.5", following the phone's language); 20.0 -> "20"
private fun formatNumber(number: Double): String = DecimalFormat("#.##").format(number)

// Epoch seconds (UTC) -> time of day in the phone's time zone
private fun formatTime(epochSeconds: Long): String =
    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(epochSeconds * 1000))
