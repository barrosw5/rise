package dev.barrosw5.rise

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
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

// The exercise catalogue. Tapping a row always opens the details (`onOpen`).
// With `onPick` set (adding exercises to a workout), each row also gets a + that picks it.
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

    Column(
        modifier = modifier.padding(horizontal = ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = filters.query,
                // copy() builds a new filters object with only this field changed
                onValueChange = { viewModel.setFilters(filters.copy(query = it)) },
                placeholder = { Text(appString(R.string.search_hint)) },
                leadingIcon = {
                    Icon(RiseIcons.Search, contentDescription = null, modifier = Modifier.size(20.dp))
                },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            // New custom exercise
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable { showDialog = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    RiseIcons.Plus,
                    contentDescription = appString(R.string.new_exercise),
                    tint = MaterialTheme.colorScheme.onPrimary
                )
            }
        }

        if (message != null) {
            // Tapping the message hides it
            Text(
                message.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { viewModel.dismissMessage() }
            )
        }

        // Filters move to the next line when they do not fit
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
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
            ExercisesUiState.Loading -> LoadingSkeleton(rows = 6, rowHeight = 72.dp)
            is ExercisesUiState.Error -> EmptyNote(appString(R.string.error_prefix, current.message))
            is ExercisesUiState.Ready -> {
                Text(
                    appString(R.string.number_of_exercises, current.exercises.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                ExercisesList(
                    exercises = current.exercises,
                    onClick = onOpen,
                    onAdd = onPick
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
    modifier: Modifier = Modifier,
    onAdd: ((Exercise) -> Unit)? = null
) {
    LazyColumn(modifier = modifier) {
        // Called only for the rows that need to be on screen
        items(exercises, key = { it.id }) { exercise ->
            ExerciseRow(
                exercise,
                onClick = { onClick(exercise) },
                onAdd = onAdd?.let { add -> { add(exercise) } },
                // Rows slide to their new place (and fade in or out) when a search or a filter
                // changes the list. It needs the stable `key` given to items() above.
                modifier = Modifier.animateItem()
            )
        }
    }
}

// One row of the catalogue: small picture, name and the facts you scan for
@Composable
private fun ExerciseRow(
    exercise: Exercise,
    onClick: () -> Unit,
    onAdd: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    // The exercise page shows this name and picture at once, and they fly there
                    SharedHints.put("exercise-name-${exercise.id}", exercise.name)
                    SharedHints.put("exercise-image-${exercise.id}", exercise.images.firstOrNull())
                    // The line under the name too: if it only appeared when the data arrives, it
                    // would push the picture down in the last moment of the animation
                    SharedHints.put(
                        "exercise-muscles-${exercise.id}",
                        exercise.primaryMuscles.joinToString { it.pretty() }
                    )
                    onClick()
                }
                .padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ExerciseThumb(
                exercise.images.firstOrNull(),
                size = 56.dp,
                modifier = Modifier.sharedElementOf("exercise-image-${exercise.id}")
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    exercise.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.sharedBoundsOf("exercise-name-${exercise.id}")
                )
                Text(
                    exercise.primaryMuscles.joinToString { it.pretty() }.ifEmpty { appString(R.string.no_muscle) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    listOfNotNull(exercise.equipment?.pretty(), exercise.level.pretty())
                        .joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            // When choosing, only this + adds the exercise; otherwise an arrow says "this opens it"
            if (onAdd != null) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onAdd),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        RiseIcons.Plus,
                        contentDescription = appString(R.string.add_exercise),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            } else {
                Icon(
                    RiseIcons.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Hairline()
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
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(appString(R.string.name)) },
                    singleLine = true
                )

                // What is logged for each set
                Text(appString(R.string.log_label), style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Pill(appString(R.string.log_weight_reps), logType == LogType.WEIGHT_REPS, { logType = LogType.WEIGHT_REPS })
                    Pill(appString(R.string.log_reps_only), logType == LogType.REPS_ONLY, { logType = LogType.REPS_ONLY })
                    Pill(appString(R.string.log_time), logType == LogType.TIME, { logType = LogType.TIME })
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

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    EnumFilter(appString(R.string.primary_muscles), Muscle.entries, primaryMuscles) {
                        primaryMuscles = it
                    }
                    EnumFilter(appString(R.string.secondary_muscles), Muscle.entries, secondaryMuscles) {
                        secondaryMuscles = it
                    }
                }

                OutlinedTextField(
                    value = instructions,
                    onValueChange = { instructions = it },
                    label = { Text(appString(R.string.instructions_hint)) },
                    minLines = 3
                )

                Text(appString(R.string.images_title), style = MaterialTheme.typography.titleSmall)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GhostButton(
                        appString(R.string.choose_images, imageUris.size),
                        onClick = {
                            imagePicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    )
                    if (imageUris.isNotEmpty()) {
                        TextAction(appString(R.string.clear), onClick = { imageUris = emptyList() })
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

// The button that opens a dropdown: "Label: value  v"
@Composable
private fun DropdownButton(text: String, active: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(if (active) colors.primary else Color.Transparent)
            .border(1.dp, if (active) colors.primary else colors.outline, shape)
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = if (active) colors.onPrimary else colors.onSurface
        )
        Icon(
            RiseIcons.ChevronDown,
            contentDescription = null,
            tint = if (active) colors.onPrimary else colors.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
    }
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
        DropdownButton(
            text = "$label: ${selected?.pretty() ?: appString(R.string.none)}",
            active = false,
            onClick = { expanded = true }
        )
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

// Multi-choice dropdown that works with any enum (T). It turns accent when something is chosen.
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
        DropdownButton(
            text = if (selected.isEmpty()) label else "$label · ${selected.size}",
            active = selected.isNotEmpty(),
            onClick = { expanded = true }
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                val checked = option in selected

                DropdownMenuItem(
                    text = { Text(option.pretty()) },
                    leadingIcon = {
                        // Our own tick in a small box, instead of the Material checkbox
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (checked) MaterialTheme.colorScheme.primary else Color.Transparent)
                                .border(
                                    1.5.dp,
                                    if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    RoundedCornerShape(5.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (checked) {
                                Icon(
                                    RiseIcons.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    },
                    // Builds a new list, so Compose notices the change
                    onClick = { onChange(if (checked) selected - option else selected + option) }
                )
            }
        }
    }
}
