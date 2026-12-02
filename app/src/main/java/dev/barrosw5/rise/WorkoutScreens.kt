package dev.barrosw5.rise

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import uniffi.rise_core.LogType
import uniffi.rise_core.SetEntry
import uniffi.rise_core.SetType
import uniffi.rise_core.SetValue
import java.text.DateFormat
import java.text.DecimalFormat
import java.util.Date

// Runs `onResume` every time this screen becomes visible again (for example after
// coming back from another screen), so it never shows old data.
@Composable
private fun RefreshOnResume(onResume: () -> Unit) {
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
    viewModel: WorkoutViewModel = viewModel(factory = WorkoutViewModel.Factory)
) {
    val state by viewModel.state.collectAsState()
    RefreshOnResume(viewModel::refresh)

    Column(
        modifier = modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Rise", style = MaterialTheme.typography.headlineMedium)

        when (val current = state) {
            WorkoutUiState.Loading -> Text("Loading...")
            is WorkoutUiState.Error -> Text("Error: ${current.message}")
            is WorkoutUiState.Ready -> {
                val workout = current.workout
                if (workout == null) {
                    // Navigates only after Rust has created the workout
                    Button(onClick = { viewModel.startWorkout(onStarted = onOpenWorkout) }) {
                        Text("Start workout")
                    }
                } else {
                    Text("Workout in progress: ${workout.exercises.size} exercises")
                    Button(onClick = onOpenWorkout) { Text("Resume workout") }
                }
            }
        }
    }
}

// The workout in progress. `viewModel` is a parameter so the exercise picker can share it.
@Composable
fun WorkoutScreen(
    onAddExercise: () -> Unit,
    onFinished: () -> Unit,
    viewModel: WorkoutViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    RefreshOnResume(viewModel::refresh)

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
            WorkoutUiState.Loading -> Text("Loading...")
            is WorkoutUiState.Error -> Text("Error: ${current.message}")
            is WorkoutUiState.Ready -> {
                val workout = current.workout
                if (workout == null) {
                    Text("No workout in progress.")
                } else {
                    Text(workout.name, style = MaterialTheme.typography.headlineMedium)
                    Text("Started ${formatTime(workout.startedAt)}")

                    if (current.message != null) {
                        Text(current.message, color = MaterialTheme.colorScheme.error)
                    }

                    if (workout.exercises.isEmpty()) {
                        Text("No exercises yet. Add the first one.")
                    }
                    workout.exercises.forEach { item ->
                        ExerciseCard(
                            item = item,
                            onAddSet = { weight, reps, seconds, warmUp ->
                                viewModel.addSet(
                                    item.id, item.logType, weight, reps, seconds, warmUp
                                )
                            }
                        )
                    }

                    Button(onClick = onAddExercise) { Text("Add exercise") }
                    OutlinedButton(onClick = { viewModel.finishWorkout(onFinished) }) {
                        Text("Finish workout")
                    }
                }
            }
        }
    }
}

// One exercise of the workout: its sets so far, and the fields for the next one
@Composable
private fun ExerciseCard(
    item: WorkoutExerciseItem,
    onAddSet: (weight: String, reps: String, seconds: String, warmUp: Boolean) -> Unit
) {
    // The fields start with the values of the last set, so repeating it is one tap.
    // `remember(key)` resets them whenever the last set changes (a new set was saved).
    val last = item.sets.lastOrNull()
    var weight by remember(last?.id) { mutableStateOf(initialWeight(last)) }
    var reps by remember(last?.id) { mutableStateOf(initialReps(last)) }
    var seconds by remember(last?.id) { mutableStateOf(initialSeconds(last)) }
    var warmUp by remember(last?.id) { mutableStateOf(false) }

    Card {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(item.name, style = MaterialTheme.typography.titleMedium)

            item.sets.forEachIndexed { index, set ->
                Text("${index + 1}. ${describeSet(set)}")
            }

            // Only the fields this exercise needs
            when (item.logType) {
                LogType.WEIGHT_REPS -> {
                    NumberField("Weight (kg)", weight, step = 2.5, decimal = true) { weight = it }
                    NumberField("Reps", reps, step = 1.0, decimal = false) { reps = it }
                }
                LogType.REPS_ONLY ->
                    NumberField("Reps", reps, step = 1.0, decimal = false) { reps = it }
                LogType.TIME ->
                    NumberField("Seconds", seconds, step = 5.0, decimal = false) { seconds = it }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = warmUp,
                    onClick = { warmUp = !warmUp },
                    label = { Text("Warm-up") }
                )
                Button(onClick = { onAddSet(weight, reps, seconds, warmUp) }) {
                    Text("Add set")
                }
            }
        }
    }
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
    val warm = if (set.setType == SetType.WARM_UP) "(warm-up) " else ""
    val text = when (val v = set.value) {
        is SetValue.WeightReps -> "${formatNumber(v.weightGrams.toDouble() / 1000)} kg x ${v.reps}"
        is SetValue.RepsOnly -> "${v.reps} reps"
        is SetValue.Time -> "${v.durationSeconds} s"
    }
    return warm + text
}

// 22.5 -> "22,5" (or "22.5", following the phone's language); 20.0 -> "20"
private fun formatNumber(number: Double): String = DecimalFormat("#.##").format(number)

// Epoch seconds (UTC) -> time of day in the phone's time zone
private fun formatTime(epochSeconds: Long): String =
    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(epochSeconds * 1000))
