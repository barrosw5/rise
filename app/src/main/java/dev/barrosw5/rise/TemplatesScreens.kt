package dev.barrosw5.rise

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import uniffi.rise_core.LogType

// The star: filled in the accent colour for a favourite, an outline otherwise
@Composable
private fun FavoriteToggle(favorite: Boolean, onToggle: () -> Unit) {
    IconAction(
        icon = if (favorite) RiseIcons.StarFilled else RiseIcons.Star,
        contentDescription = if (favorite) appString(R.string.fav_remove) else appString(R.string.fav_add),
        onClick = onToggle,
        tint = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    )
}

// A round accent button with a play triangle: "start this routine now"
@Composable
private fun StartButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            RiseIcons.Play,
            contentDescription = appString(R.string.start),
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(18.dp)
        )
    }
}

// The "Workouts" tab: your routines, to start, create and edit
@Composable
fun WorkoutsScreen(
    onOpenTemplate: (Long) -> Unit,
    onEditTemplate: (Long) -> Unit,
    onOpenCatalogue: () -> Unit,
    onOpenHistory: () -> Unit,
    // A routine file picked from the phone (see "Import routine")
    onImportFile: (Uri) -> Unit,
    onWorkoutStarted: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TemplatesViewModel = viewModel(factory = TemplatesViewModel.Factory)
) {
    val state by viewModel.state.collectAsState()
    RefreshOnResume(viewModel::refresh)

    // Any type is accepted: other apps often give the file a generic type
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportFile(uri)
    }

    var showNewDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ScreenPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ScreenTitle(appString(R.string.workouts_title))

        AccentButton(
            appString(R.string.new_workout),
            onClick = { showNewDialog = true },
            icon = RiseIcons.Plus,
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton(
                appString(R.string.see_history),
                onClick = onOpenHistory,
                icon = RiseIcons.Calendar,
                modifier = Modifier.weight(1f)
            )
            GhostButton(
                appString(R.string.catalogue_short),
                onClick = onOpenCatalogue,
                icon = RiseIcons.List,
                modifier = Modifier.weight(1f)
            )
        }
        GhostButton(
            appString(R.string.import_routine),
            onClick = { filePicker.launch(arrayOf("*/*")) },
            modifier = Modifier.fillMaxWidth()
        )

        when (val current = state) {
            TemplatesUiState.Loading -> EmptyNote(appString(R.string.loading))
            is TemplatesUiState.Error -> EmptyNote(appString(R.string.error_prefix, current.message))
            is TemplatesUiState.Ready -> {
                if (current.message != null) {
                    Text(current.message, color = MaterialTheme.colorScheme.error)
                }
                SectionHeader(appString(R.string.your_routines))
                if (current.templates.isEmpty()) {
                    EmptyNote(appString(R.string.workouts_empty))
                }
                current.templates.forEach { summary ->
                    Panel(onClick = { onOpenTemplate(summary.template.id) }, padding = 14.dp) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(summary.template.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    exerciseCountText(summary.exerciseCount),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                // The short description, when the routine has one
                                summary.template.notes?.let {
                                    Text(
                                        it,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            FavoriteToggle(summary.template.isFavorite) { viewModel.toggleFavorite(summary) }
                            StartButton { viewModel.startFromTemplate(summary.template.id, onWorkoutStarted) }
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
                viewModel.createTemplate(name, onCreated = onEditTemplate)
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
    onOpenExercise: (String) -> Unit,
    onDeleted: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TemplateEditorViewModel = viewModel(factory = TemplateEditorViewModel.Factory)
) {
    val state by viewModel.state.collectAsState()
    RefreshOnResume(viewModel::refresh)

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ScreenPadding, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        when (val current = state) {
            TemplateEditorUiState.Loading -> EmptyNote(appString(R.string.loading))
            is TemplateEditorUiState.Error -> EmptyNote(appString(R.string.error_prefix, current.message))
            is TemplateEditorUiState.Ready -> {
                val detail = current.detail
                if (detail == null) {
                    EmptyNote(appString(R.string.template_missing))
                } else {
                    TemplateEditorContent(
                        detail = detail,
                        message = current.message,
                        viewModel = viewModel,
                        onAddExercise = onAddExercise,
                        onOpenExercise = onOpenExercise,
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
    onOpenExercise: (String) -> Unit,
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
            textStyle = MaterialTheme.typography.titleLarge,
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
        FavoriteToggle(detail.template.isFavorite, viewModel::toggleFavorite)
    }
    if (name.trim() != detail.template.name) {
        AccentButton(
            appString(R.string.save_name),
            onClick = { viewModel.rename(name) },
            enabled = name.isNotBlank(),
            icon = RiseIcons.Check
        )
    }

    if (message != null) {
        Text(message, color = MaterialTheme.colorScheme.error)
    }

    SectionHeader(exerciseCountText(detail.items.size))
    if (detail.items.isEmpty()) {
        EmptyNote(appString(R.string.workout_no_exercises))
    }
    detail.items.forEachIndexed { index, item ->
        Panel(padding = 12.dp) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Tapping the picture or the name opens the exercise details
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onOpenExercise(item.exerciseId) },
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ExerciseThumb(item.imagePath, size = 48.dp)
                    Text(
                        item.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // The arrows at the ends of the list do nothing, so they are disabled
                IconAction(
                    RiseIcons.ChevronUp, appString(R.string.up),
                    onClick = { viewModel.move(item.id, up = true) },
                    enabled = index > 0
                )
                IconAction(
                    RiseIcons.ChevronDown, appString(R.string.down),
                    onClick = { viewModel.move(item.id, up = false) },
                    enabled = index < detail.items.size - 1
                )
                IconAction(
                    RiseIcons.Trash, appString(R.string.remove),
                    onClick = { viewModel.removeExercise(item.id) },
                    tint = MaterialTheme.colorScheme.error
                )
            }

            Hairline()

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
                Text(
                    appString(R.string.time),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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

    AccentButton(
        appString(R.string.add_exercise),
        onClick = onAddExercise,
        icon = RiseIcons.Plus,
        modifier = Modifier.fillMaxWidth()
    )
    GhostButton(
        appString(R.string.delete_this_workout),
        onClick = { confirmDelete = true },
        icon = RiseIcons.Trash,
        danger = true,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
    )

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

// "Label        [ - ]  value  [ + ]"
@Composable
fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Row(
            modifier = Modifier.border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconAction(RiseIcons.Minus, "-", onMinus)
            Text(
                value,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 64.dp)
            )
            IconAction(RiseIcons.Plus, "+", onPlus)
        }
    }
}
