package dev.barrosw5.rise

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

// The yellow of the "edit" action. Fixed, so it is the same whatever accent was chosen.
private val EditYellow = Color(0xFFF7C948)
private val ShareBlue = Color(0xFF4DA3FF)

// What a routine contains, at a glance: each exercise with its sets, reps and weight.
// A big Start button at the bottom; edit and delete live in the three-dot menu.
@Composable
fun TemplateOverviewScreen(
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onOpenExercise: (String) -> Unit,
    onStarted: () -> Unit,
    onDeleted: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TemplateEditorViewModel = viewModel(factory = TemplateEditorViewModel.Factory)
) {
    val state by viewModel.state.collectAsState()
    // Also refreshes when coming back from the editor, so the overview is never old
    RefreshOnResume(viewModel::refresh)

    var menuOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val context = LocalContext.current

    val detail = (state as? TemplateEditorUiState.Ready)?.detail
    // True when the page opened before its data arrived: then the list fades in
    val openedLoading = remember { state is TemplateEditorUiState.Loading }

    Column(modifier = modifier.fillMaxSize()) {
        TopBar(onBack = onBack, title = detail?.template?.name) {
            if (detail != null) {
                Box {
                    IconAction(RiseIcons.MoreVertical, appString(R.string.more_options), { menuOpen = true })
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(appString(R.string.edit_workout)) },
                            leadingIcon = {
                                Icon(RiseIcons.Edit, contentDescription = null, tint = EditYellow)
                            },
                            onClick = {
                                menuOpen = false
                                onEdit()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(appString(R.string.share_routine)) },
                            leadingIcon = {
                                Icon(RiseIcons.Share, contentDescription = null, tint = ShareBlue)
                            },
                            onClick = {
                                menuOpen = false
                                viewModel.share { file -> shareRoutineFile(context, file) }
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(appString(R.string.delete), color = MaterialTheme.colorScheme.error) },
                            leadingIcon = {
                                Icon(RiseIcons.Trash, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            },
                            onClick = {
                                menuOpen = false
                                confirmDelete = true
                            }
                        )
                    }
                }
            }
        }

        when (val current = state) {
            // Nothing to show: the data arrives in a blink and then fades in
            TemplateEditorUiState.Loading -> Unit
            is TemplateEditorUiState.Error ->
                EmptyNote(appString(R.string.error_prefix, current.message), Modifier.padding(ScreenPadding))
            is TemplateEditorUiState.Ready -> {
                if (detail == null) {
                    EmptyNote(appString(R.string.template_missing), Modifier.padding(ScreenPadding))
                } else {
                    // The list scrolls; the Start button stays below it
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fadeInIf(openedLoading)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = ScreenPadding, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            exerciseCountText(detail.items.size),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (detail.items.isEmpty()) {
                            EmptyNote(appString(R.string.workout_no_exercises))
                        }
                        detail.items.forEachIndexed { index, item ->
                            val previous = detail.items.getOrNull(index - 1)?.primaryMuscle
                            OverviewRow(
                                item,
                                sameMuscleAsPrevious = item.primaryMuscle != null && item.primaryMuscle == previous,
                                onClick = { onOpenExercise(item.exerciseId) }
                            )
                        }
                    }
                    if (current.message != null) {
                        Text(
                            current.message,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = ScreenPadding)
                        )
                    }
                    AccentButton(
                        appString(R.string.workout_start_here),
                        onClick = { viewModel.start(onStarted) },
                        icon = RiseIcons.Play,
                        enabled = detail.items.isNotEmpty(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = ScreenPadding, vertical = 12.dp)
                    )
                }
            }
        }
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

// One exercise: the name on top, and ONE line with sets, reps (or time) and the last weight
@Composable
private fun OverviewRow(item: TemplateItem, sameMuscleAsPrevious: Boolean, onClick: () -> Unit) {
    val sets = item.targetSets ?: 3
    val timed = item.logType.targetIsSeconds
    val value = item.targetValue ?: if (timed) 30 else 10

    val parts = buildList {
        add(appString(R.string.overview_sets, sets))
        val target = if (timed) formatDuration(value) else appString(R.string.reps_count, value)
        // "15 reps per side" for an exercise counted for each side
        add(if (!timed && item.perSide) appString(R.string.target_per_side, target) else target)
        // Only weighted exercises have a weight, and only once it was done before
        item.lastWeightGrams?.takeIf { item.logType.hasWeight }?.let {
            add(appString(R.string.overview_weight, weightFieldText(it.toUInt()), Units.weight.code))
        }
    }

    Panel(onClick = onClick, padding = 12.dp) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ExerciseThumb(item.imagePath, size = 48.dp)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    item.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                item.primaryMuscle?.let { MuscleLine(it, sameMuscleAsPrevious) }
                Text(
                    parts.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                RiseIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
