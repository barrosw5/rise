package dev.barrosw5.rise

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import uniffi.rise_core.LogType

// The heart icon: filled in the accent colour for a favourite, grey otherwise
@Composable
private fun FavoriteIcon(favorite: Boolean) {
    Icon(
        Icons.Filled.Favorite,
        contentDescription = if (favorite) appString(R.string.fav_remove) else appString(R.string.fav_add),
        tint = if (favorite) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outlineVariant
    )
}

// The "Workouts" tab: your routines, to start, create and edit
@Composable
fun WorkoutsScreen(
    onOpenTemplate: (Long) -> Unit,
    onOpenCatalogue: () -> Unit,
    onWorkoutStarted: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TemplatesViewModel = viewModel(factory = TemplatesViewModel.Factory)
) {
    val state by viewModel.state.collectAsState()
    RefreshOnResume(viewModel::refresh)

    var showNewDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(appString(R.string.workouts_title), style = MaterialTheme.typography.headlineMedium)

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { showNewDialog = true }) { Text(appString(R.string.new_workout)) }
            OutlinedButton(onClick = { viewModel.copyLastWorkout(onWorkoutStarted) }) {
                Text(appString(R.string.home_repeat_last))
            }
            OutlinedButton(onClick = onOpenCatalogue) { Text(appString(R.string.exercise_catalogue)) }
        }

        when (val current = state) {
            TemplatesUiState.Loading -> Text(appString(R.string.loading))
            is TemplatesUiState.Error -> Text(appString(R.string.error_prefix, current.message))
            is TemplatesUiState.Ready -> {
                if (current.message != null) {
                    Text(current.message, color = MaterialTheme.colorScheme.error)
                }
                if (current.templates.isEmpty()) {
                    Text(appString(R.string.workouts_empty))
                }
                current.templates.forEach { summary ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenTemplate(summary.template.id) }
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(summary.template.name, style = MaterialTheme.typography.titleMedium)
                                Text(exerciseCountText(summary.exerciseCount))
                                // The short description, when the routine has one
                                summary.template.notes?.let {
                                    Text(
                                        it,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            IconButton(onClick = { viewModel.toggleFavorite(summary) }) {
                                FavoriteIcon(summary.template.isFavorite)
                            }
                            Button(onClick = {
                                viewModel.startFromTemplate(summary.template.id, onWorkoutStarted)
                            }) { Text(appString(R.string.start)) }
                        }
                    }
                }
            }
        }
    }

    if (showNewDialog) {
        NewTemplateDialog(
            onDismiss = { showNewDialog = false },
            onCreate = { name ->
                showNewDialog = false
                // Opens the editor right away, to add the exercises
                viewModel.createTemplate(name, onCreated = onOpenTemplate)
            }
        )
    }
}

@Composable
private fun NewTemplateDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.new_workout)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(appString(R.string.new_workout_hint)) },
                singleLine = true
            )
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { onCreate(name) }) {
                Text(appString(R.string.create))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(appString(R.string.cancel)) } }
    )
}

// Edit ONE routine: name, exercises, their order, sets and rest
@Composable
fun TemplateEditorScreen(
    onAddExercise: () -> Unit,
    onDeleted: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TemplateEditorViewModel = viewModel(factory = TemplateEditorViewModel.Factory)
) {
    val state by viewModel.state.collectAsState()
    RefreshOnResume(viewModel::refresh)

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when (val current = state) {
            TemplateEditorUiState.Loading -> Text(appString(R.string.loading))
            is TemplateEditorUiState.Error -> Text(appString(R.string.error_prefix, current.message))
            is TemplateEditorUiState.Ready -> {
                val detail = current.detail
                if (detail == null) {
                    Text(appString(R.string.template_missing))
                } else {
                    TemplateEditorContent(
                        detail = detail,
                        message = current.message,
                        viewModel = viewModel,
                        onAddExercise = onAddExercise,
                        onDeleted = onDeleted
                    )
                }
            }
        }
    }
}

@Composable
private fun TemplateEditorContent(
    detail: TemplateDetail,
    message: String?,
    viewModel: TemplateEditorViewModel,
    onAddExercise: () -> Unit,
    onDeleted: () -> Unit
) {
    // The text being typed; it resets when the saved name changes
    var name by remember(detail.template.name) { mutableStateOf(detail.template.name) }
    var confirmDelete by remember { mutableStateOf(false) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(appString(R.string.name)) },
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = viewModel::toggleFavorite) {
            FavoriteIcon(detail.template.isFavorite)
        }
    }
    if (name.trim() != detail.template.name) {
        Button(onClick = { viewModel.rename(name) }, enabled = name.isNotBlank()) {
            Text(appString(R.string.save_name))
        }
    }

    if (message != null) {
        Text(message, color = MaterialTheme.colorScheme.error)
    }

    if (detail.items.isEmpty()) {
        Text(appString(R.string.workout_no_exercises))
    }
    detail.items.forEachIndexed { index, item ->
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ExerciseThumb(item.imagePath, size = 56.dp)
                    Text(item.name, style = MaterialTheme.typography.titleMedium)
                }

                // The buttons at the ends of the list do nothing, so they are disabled
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        enabled = index > 0,
                        onClick = { viewModel.move(item.id, up = true) }
                    ) { Text(appString(R.string.up)) }
                    TextButton(
                        enabled = index < detail.items.size - 1,
                        onClick = { viewModel.move(item.id, up = false) }
                    ) { Text(appString(R.string.down)) }
                    TextButton(onClick = { viewModel.removeExercise(item.id) }) {
                        Text(appString(R.string.remove), color = MaterialTheme.colorScheme.error)
                    }
                }

                // Timed exercises (stretches, plank) have a target in seconds, not in reps
                val timed = item.logType == LogType.TIME
                val sets = item.targetSets ?: 3
                val value = item.targetValue ?: if (timed) 30 else 10
                val rest = item.restSeconds ?: 90
                val valueStep = if (timed) 5 else 1
                Stepper(appString(R.string.sets), "$sets",
                    onMinus = { viewModel.updateTargets(item, sets - 1, value, rest) },
                    onPlus = { viewModel.updateTargets(item, sets + 1, value, rest) })
                if (timed) {
                    // Minutes and seconds on two wheels
                    Text(appString(R.string.time))
                    DurationPicker(value, { viewModel.updateTargets(item, sets, it, rest) })
                } else {
                    Stepper(appString(R.string.reps), "$value",
                        onMinus = { viewModel.updateTargets(item, sets, value - valueStep, rest) },
                        onPlus = { viewModel.updateTargets(item, sets, value + valueStep, rest) })
                }
                Stepper(appString(R.string.rest), formatDuration(rest),
                    onMinus = { viewModel.updateTargets(item, sets, value, rest - 15) },
                    onPlus = { viewModel.updateTargets(item, sets, value, rest + 15) })
            }
        }
    }

    Button(onClick = onAddExercise) { Text(appString(R.string.add_exercise)) }
    TextButton(onClick = { confirmDelete = true }) {
        Text(appString(R.string.delete_this_workout), color = MaterialTheme.colorScheme.error)
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(appString(R.string.delete_workout_title)) },
            text = { Text(appString(R.string.delete_workout_text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    viewModel.delete(onDeleted)
                }) { Text(appString(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(appString(R.string.cancel)) } }
        )
    }
}

// "Label  [-] value [+]" with small buttons
@Composable
private fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = onMinus) { Text("-") }
        Text(value, style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = onPlus) { Text("+") }
    }
}
