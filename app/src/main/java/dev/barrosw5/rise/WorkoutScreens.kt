package dev.barrosw5.rise

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import java.text.DateFormat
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

    Column(
        modifier = modifier.padding(horizontal = 16.dp),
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

                    if (workout.exercises.isEmpty()) {
                        Text("No exercises yet. Add the first one.")
                    }
                    workout.exercises.forEach { item ->
                        Text("${item.name}  -  ${item.setCount} sets")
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

// Epoch seconds (UTC) -> time of day in the phone's time zone
private fun formatTime(epochSeconds: Long): String =
    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(epochSeconds * 1000))
