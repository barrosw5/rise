package dev.barrosw5.rise

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import uniffi.rise_core.NewExercise

// The exercise catalogue. With `onPick` set, tapping a row chooses that exercise
// (used when adding exercises to a workout); without it, tapping opens the details (`onOpen`).
@Composable
fun ExerciseScreen(
    modifier: Modifier = Modifier,
    onPick: ((Exercise) -> Unit)? = null,
    onOpen: (Exercise) -> Unit = {},
    viewModel: ExercisesViewModel = viewModel(factory = ExercisesViewModel.Factory)
) {
    val filters by viewModel.filters.collectAsState()
    val state by viewModel.state.collectAsState()
    val message by viewModel.message.collectAsState()

    // Only this screen cares whether the "new exercise" dialog is open
    var showDialog by remember { mutableStateOf(false) }

    Column(modifier = modifier.padding(horizontal = 16.dp)) {
        Button(onClick = { showDialog = true }) { Text(appString(R.string.new_exercise)) }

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
            label = { Text(appString(R.string.search_hint)) },
            singleLine = true
        )
        // Buttons move to the next line when they do not fit
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EnumFilter(appString(R.string.filter_muscles), Muscle.entries, filters.muscles) {
                viewModel.setFilters(filters.copy(muscles = it))
            }
            EnumFilter(appString(R.string.filter_equipment), Equipment.entries, filters.equipment) {
                viewModel.setFilters(filters.copy(equipment = it))
            }
            EnumFilter(appString(R.string.filter_force), Force.entries, filters.forces) {
                viewModel.setFilters(filters.copy(forces = it))
            }
            EnumFilter(appString(R.string.filter_level), Level.entries, filters.levels) {
                viewModel.setFilters(filters.copy(levels = it))
            }
            EnumFilter(appString(R.string.filter_mechanic), Mechanic.entries, filters.mechanics) {
                viewModel.setFilters(filters.copy(mechanics = it))
            }
            EnumFilter(appString(R.string.filter_category), Category.entries, filters.categories) {
                viewModel.setFilters(filters.copy(categories = it))
            }
        }
        when (val current = state) {
            ExercisesUiState.Loading -> Text(appString(R.string.loading))
            is ExercisesUiState.Error -> Text(appString(R.string.error_prefix, current.message))
            is ExercisesUiState.Ready -> {
                Text(appString(R.string.number_of_exercises, current.exercises.size))
                ExercisesList(
                    exercises = current.exercises,
                    // A pick wins over opening the details
                    onClick = { exercise -> if (onPick != null) onPick(exercise) else onOpen(exercise) }
                )
            }
        }
    }

    if (showDialog) {
        NewExerciseDialog(
            onDismiss = { showDialog = false },
            onCreate = { exercise, imageUris ->
                viewModel.createExercise(exercise, imageUris)
                showDialog = false
            }
        )
    }
}

@Composable
fun ExercisesList(
    exercises: List<Exercise>,
    onClick: (Exercise) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(modifier = modifier) {
        // Called only for the rows that need to be on screen
        items(exercises, key = { it.id }) { exercise ->
            ExerciseRow(exercise, onClick = { onClick(exercise) })
        }
    }
}

// One row of the catalogue: small picture, name and the facts you scan for
@Composable
private fun ExerciseRow(exercise: Exercise, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ExerciseThumb(exercise.images.firstOrNull(), size = 64.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(exercise.name, style = MaterialTheme.typography.titleMedium)
            Text(
                exercise.primaryMuscles.joinToString { it.pretty() }.ifEmpty { appString(R.string.no_muscle) },
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                listOfNotNull(exercise.equipment?.pretty(), exercise.level.pretty())
                    .joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// Pop-up form to create a custom exercise, with the same fields as a catalogue exercise
@Composable
private fun NewExerciseDialog(
    onDismiss: () -> Unit,
    onCreate: (NewExercise, List<Uri>) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var logType by remember { mutableStateOf(LogType.WEIGHT_REPS) }
    var category by remember { mutableStateOf(Category.STRENGTH) }
    var level by remember { mutableStateOf(Level.BEGINNER) }
    // These three are optional, so null means "not set"
    var equipment by remember { mutableStateOf<Equipment?>(null) }
    var force by remember { mutableStateOf<Force?>(null) }
    var mechanic by remember { mutableStateOf<Mechanic?>(null) }
    var primaryMuscles by remember { mutableStateOf(emptyList<Muscle>()) }
    var secondaryMuscles by remember { mutableStateOf(emptyList<Muscle>()) }
    var instructions by remember { mutableStateOf("") }
    var imageUris by remember { mutableStateOf(emptyList<Uri>()) }

    // The system photo picker: no storage permission needed
    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5)
    ) { picked -> imageUris = picked }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.new_exercise)) },
        text = {
            // The form is taller than a dialog, so it scrolls
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(appString(R.string.name)) },
                    singleLine = true
                )

                // What is logged for each set
                Text(appString(R.string.log_label), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = logType == LogType.WEIGHT_REPS,
                        onClick = { logType = LogType.WEIGHT_REPS },
                        label = { Text(appString(R.string.log_weight_reps)) }
                    )
                    FilterChip(
                        selected = logType == LogType.REPS_ONLY,
                        onClick = { logType = LogType.REPS_ONLY },
                        label = { Text(appString(R.string.log_reps_only)) }
                    )
                    FilterChip(
                        selected = logType == LogType.TIME,
                        onClick = { logType = LogType.TIME },
                        label = { Text(appString(R.string.log_time)) }
                    )
                }

                EnumPicker(appString(R.string.filter_category), Category.entries, category, allowNone = false) {
                    category = it ?: category
                }
                EnumPicker(appString(R.string.filter_level), Level.entries, level, allowNone = false) {
                    level = it ?: level
                }
                EnumPicker(appString(R.string.filter_equipment), Equipment.entries, equipment, allowNone = true) {
                    equipment = it
                }
                EnumPicker(appString(R.string.filter_force), Force.entries, force, allowNone = true) { force = it }
                EnumPicker(appString(R.string.filter_mechanic), Mechanic.entries, mechanic, allowNone = true) {
                    mechanic = it
                }

                EnumFilter(appString(R.string.primary_muscles), Muscle.entries, primaryMuscles) {
                    primaryMuscles = it
                }
                EnumFilter(appString(R.string.secondary_muscles), Muscle.entries, secondaryMuscles) {
                    secondaryMuscles = it
                }

                OutlinedTextField(
                    value = instructions,
                    onValueChange = { instructions = it },
                    label = { Text(appString(R.string.instructions_hint)) },
                    minLines = 3
                )

                Text(appString(R.string.images_title), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        imagePicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    }) { Text(appString(R.string.choose_images, imageUris.size)) }
                    if (imageUris.isNotEmpty()) {
                        TextButton(onClick = { imageUris = emptyList() }) { Text(appString(R.string.clear)) }
                    }
                }
            }
        },
        confirmButton = {
            // Rust rejects an empty name too; this only avoids a useless round trip
            TextButton(
                enabled = name.isNotBlank(),
                onClick = {
                    val exercise = NewExercise(
                        name = name,
                        category = category,
                        equipment = equipment,
                        force = force,
                        level = level,
                        mechanic = mechanic,
                        primaryMuscles = primaryMuscles,
                        secondaryMuscles = secondaryMuscles,
                        // Each line of the text field is one step
                        instructions = instructions.lines(),
                        // The image files are copied later, by the ViewModel
                        images = emptyList(),
                        logType = logType
                    )
                    onCreate(exercise, imageUris)
                }
            ) { Text(appString(R.string.create)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(appString(R.string.cancel)) }
        }
    )
}

// Dropdown to choose ONE value of any enum (T). With allowNone the choice can be cleared.
@Composable
fun <T : Enum<T>> EnumPicker(
    label: String,
    options: List<T>,
    selected: T?,
    allowNone: Boolean,
    onSelect: (T?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        OutlinedButton(onClick = { expanded = true }) {
            Text("$label: ${selected?.pretty() ?: appString(R.string.none)}")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (allowNone) {
                DropdownMenuItem(
                    text = { Text(appString(R.string.none)) },
                    onClick = {
                        onSelect(null)
                        expanded = false
                    }
                )
            }
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.pretty()) },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    }
                )
            }
        }
    }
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
                    text = { Text(option.pretty()) },
                    leadingIcon = { Checkbox(checked = checked, onCheckedChange = null) },
                    // Builds a new list, so Compose notices the change
                    onClick = { onChange(if (checked) selected - option else selected + option) }
                )
            }
        }
    }
}
