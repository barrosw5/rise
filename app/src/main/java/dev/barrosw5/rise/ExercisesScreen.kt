package dev.barrosw5.rise

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import uniffi.rise_core.Category
import uniffi.rise_core.Equipment
import uniffi.rise_core.Exercise
import uniffi.rise_core.Force
import uniffi.rise_core.Level
import uniffi.rise_core.LogType
import uniffi.rise_core.Mechanic
import uniffi.rise_core.Muscle

// The exercise catalogue. With `onPick` set, tapping a row chooses that exercise
// (used when adding exercises to a workout); without it the list is just for browsing.
@Composable
fun ExerciseScreen(
    modifier: Modifier = Modifier,
    onPick: ((Exercise) -> Unit)? = null,
    viewModel: ExercisesViewModel = viewModel(factory = ExercisesViewModel.Factory)
) {
    val filters by viewModel.filters.collectAsState()
    val state by viewModel.state.collectAsState()
    val message by viewModel.message.collectAsState()

    // Only this screen cares whether the "new exercise" dialog is open
    var showDialog by remember { mutableStateOf(false) }

    Column(modifier = modifier.padding(horizontal = 16.dp)) {
        Button(onClick = { showDialog = true }) { Text("New exercise") }

        if (message != null) {
            // Tapping the message hides it
            Text(
                message.orEmpty(),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { viewModel.dismissMessage() }
            )
        }

        OutlinedTextField(
            value = filters.query,
            // copy() builds a new filters object with only this field changed
            onValueChange = { viewModel.setFilters(filters.copy(query = it)) },
            label = { Text("Search by exercise name...") },
            singleLine = true
        )
        // Buttons move to the next line when they do not fit
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EnumFilter("Muscles", Muscle.entries, filters.muscles) {
                viewModel.setFilters(filters.copy(muscles = it))
            }
            EnumFilter("Equipment", Equipment.entries, filters.equipment) {
                viewModel.setFilters(filters.copy(equipment = it))
            }
            EnumFilter("Force", Force.entries, filters.forces) {
                viewModel.setFilters(filters.copy(forces = it))
            }
            EnumFilter("Level", Level.entries, filters.levels) {
                viewModel.setFilters(filters.copy(levels = it))
            }
            EnumFilter("Mechanic", Mechanic.entries, filters.mechanics) {
                viewModel.setFilters(filters.copy(mechanics = it))
            }
            EnumFilter("Category", Category.entries, filters.categories) {
                viewModel.setFilters(filters.copy(categories = it))
            }
        }
        when (val current = state) {
            ExercisesUiState.Loading -> Text("Loading...")
            is ExercisesUiState.Error -> Text("Error: ${current.message}")
            is ExercisesUiState.Ready -> {
                Text("Number of Exercises: ${current.exercises.size}")
                ExercisesList(exercises = current.exercises, onPick = onPick)
            }
        }
    }

    if (showDialog) {
        NewExerciseDialog(
            onDismiss = { showDialog = false },
            onCreate = { name, logType, muscles ->
                viewModel.createExercise(name, logType, muscles)
                showDialog = false
            }
        )
    }
}

@Composable
fun ExercisesList(
    exercises: List<Exercise>,
    modifier: Modifier = Modifier,
    onPick: ((Exercise) -> Unit)? = null
) {
    LazyColumn(modifier = modifier) {
        // Called only for the rows that need to be on screen
        items(exercises) { exercise ->
            // Rows are only clickable when someone is waiting for a choice
            val rowModifier = if (onPick != null) {
                Modifier.clickable { onPick(exercise) }
            } else {
                Modifier
            }
            Text(
                "Name: ${exercise.name} \nLevel: ${exercise.level} \nEquipment: ${exercise.equipment ?: "NONE"} \nPrimary Muscle Group: ${exercise.primaryMuscles}\n",
                modifier = rowModifier
            )
        }
    }
}

// Pop-up form to create a custom exercise
@Composable
private fun NewExerciseDialog(
    onDismiss: () -> Unit,
    onCreate: (String, LogType, List<Muscle>) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var logType by remember { mutableStateOf(LogType.WEIGHT_REPS) }
    var muscles by remember { mutableStateOf(emptyList<Muscle>()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New exercise") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true
                )

                // What is logged for each set
                Text("Log", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = logType == LogType.WEIGHT_REPS,
                        onClick = { logType = LogType.WEIGHT_REPS },
                        label = { Text("Weight + reps") }
                    )
                    FilterChip(
                        selected = logType == LogType.REPS_ONLY,
                        onClick = { logType = LogType.REPS_ONLY },
                        label = { Text("Reps only") }
                    )
                    FilterChip(
                        selected = logType == LogType.TIME,
                        onClick = { logType = LogType.TIME },
                        label = { Text("Time") }
                    )
                }

                EnumFilter("Primary muscles", Muscle.entries, muscles) { muscles = it }
            }
        },
        confirmButton = {
            // Rust rejects an empty name too; this only avoids a useless round trip
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onCreate(name, logType, muscles) }
            ) { Text("Create") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

// Multi-choice dropdown that works with any enum (T)
@Composable
fun <T : Enum<T>> EnumFilter(
    label: String,
    options: List<T>,
    selected: List<T>,
    onChange: (List<T>) -> Unit
) {
    // Only this composable cares whether the menu is open
    var expanded by remember { mutableStateOf(false) }

    Box {
        Button(onClick = { expanded = true }) {
            Text("$label (${selected.size})")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                val checked = option in selected

                DropdownMenuItem(
                    text = { Text(option.name) },
                    leadingIcon = { Checkbox(checked = checked, onCheckedChange = null) },
                    // Builds a new list, so Compose notices the change
                    onClick = { onChange(if (checked) selected - option else selected + option) }
                )
            }
        }
    }
}
