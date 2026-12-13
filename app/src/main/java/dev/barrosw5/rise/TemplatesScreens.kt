package dev.barrosw5.rise

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import uniffi.rise_core.LogParts
import uniffi.rise_core.LogType
import uniffi.rise_core.logTypeParts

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

// Six dots (two columns of three): "press here and drag". `modifier` carries the drag gesture.
@Composable
private fun DragHandle(modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(
        modifier = modifier
            .width(32.dp)
            .height(44.dp)
    ) {
        val radius = 2.dp.toPx()
        val gapX = 8.dp.toPx()
        val gapY = 8.dp.toPx()
        val left = (size.width - gapX) / 2
        val top = (size.height - 2 * gapY) / 2
        for (column in 0..1) {
            for (row in 0..2) {
                drawCircle(color, radius, Offset(left + column * gapX, top + row * gapY))
            }
        }
    }
}

// The routines as a column of cards that can be dragged into another order. `card` draws one
// routine; the modifier it receives must go on the handle (the six dots), which starts the drag.
// Favourites stay above the others, so a card only trades places with cards of its own group.
// While dragging, the order is kept here; it is handed to `onReorder` when the finger lifts.
@Composable
private fun RoutineList(
    templates: List<TemplateSummary>,
    onReorder: (List<TemplateSummary>) -> Unit,
    card: @Composable (summary: TemplateSummary, handle: Modifier) -> Unit
) {
    // The drag gesture below is set up once and keeps running while the list changes, so it
    // must read the newest list and callback, not the ones from when it started
    val savedList by rememberUpdatedState(templates)
    val saveOrder by rememberUpdatedState(onReorder)
    // Starts again from the saved list every time a new one arrives
    var order by remember(templates) { mutableStateOf(templates) }
    var draggedId by remember { mutableStateOf<Long?>(null) }
    // How far the dragged card is from the place it has in the list, in pixels
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val heights = remember { mutableStateMapOf<Long, Int>() }
    val gap = with(LocalDensity.current) { 10.dp.toPx() }
    val haptic = LocalHapticFeedback.current

    fun id(summary: TemplateSummary) = summary.template.id

    fun finishDrag(save: Boolean) {
        draggedId = null
        dragOffset = 0f
        if (!save) {
            // Cancelled: back to the order that is saved
            order = savedList
        } else if (order.map(::id) != savedList.map(::id)) {
            saveOrder(order)
        }
    }

    // Trades places with the neighbours the dragged card has passed the middle of
    fun moveDragged(movedId: Long) {
        var index = order.indexOfFirst { id(it) == movedId }
        if (index < 0) return
        val favorite = order[index].template.isFavorite
        val mine = (heights[movedId] ?: 0).toFloat()

        fun swap(a: Int, b: Int) {
            order = order.toMutableList().also { list ->
                val tmp = list[a]; list[a] = list[b]; list[b] = tmp
            }
        }

        while (true) {
            val next = order.getOrNull(index + 1) ?: break
            if (next.template.isFavorite != favorite) break
            val shift = (heights[id(next)] ?: 0) + gap
            if (dragOffset > (mine + (shift - gap)) / 2 + gap) {
                swap(index, index + 1)
                dragOffset -= shift
                index++
            } else break
        }
        while (true) {
            val previous = order.getOrNull(index - 1) ?: break
            if (previous.template.isFavorite != favorite) break
            val shift = (heights[id(previous)] ?: 0) + gap
            if (dragOffset < -((mine + (shift - gap)) / 2 + gap)) {
                swap(index, index - 1)
                dragOffset += shift
                index--
            } else break
        }

        // The card cannot be pulled out of its group (above the favourites, or below the end)
        if (order.getOrNull(index + 1)?.template?.isFavorite != favorite) dragOffset = dragOffset.coerceAtMost(0f)
        if (order.getOrNull(index - 1)?.template?.isFavorite != favorite) dragOffset = dragOffset.coerceAtLeast(0f)
    }

    order.forEach { summary ->
        // `key` keeps each card's identity when the order changes
        key(id(summary)) {
            val cardId = id(summary)
            val dragging = draggedId == cardId
            Box(
                modifier = Modifier
                    .onSizeChanged { heights[cardId] = it.height }
                    .zIndex(if (dragging) 1f else 0f)
                    .graphicsLayer {
                        translationY = if (dragging) dragOffset else 0f
                        // A small lift, so you see which card you are holding
                        scaleX = if (dragging) 1.03f else 1f
                        scaleY = if (dragging) 1.03f else 1f
                    }
            ) {
                card(
                    summary,
                    Modifier.pointerInput(cardId) {
                        detectDragGestures(
                            onDragStart = {
                                draggedId = cardId
                                dragOffset = 0f
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                dragOffset += amount.y
                                moveDragged(cardId)
                            },
                            onDragEnd = { finishDrag(save = true) },
                            onDragCancel = { finishDrag(save = false) }
                        )
                    }
                )
            }
        }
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
    // True only the first time this tab opens in this run of the app
    val firstVisit = rememberFirstVisit("workouts")
    RefreshOnResume(viewModel::refresh)

    // Any type is accepted: other apps often give the file a generic type
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportFile(uri)
    }

    var showNewDialog by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ScreenPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // The routine cards below are NOT staggered: they are dragged to reorder them, and the
        // drag code measures them, so they stay as they are
        StaggerIn(firstVisit, 0) {
            // The rare action (importing a file) lives in a menu next to the title, so the
            // screen keeps one main button and the routines come up higher
            Row(verticalAlignment = Alignment.CenterVertically) {
                ScreenTitle(appString(R.string.workouts_title), modifier = Modifier.weight(1f))
                Box {
                    IconAction(RiseIcons.MoreVertical, appString(R.string.more_options), { menuOpen = true })
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(appString(R.string.import_routine)) },
                            onClick = {
                                menuOpen = false
                                filePicker.launch(arrayOf("*/*"))
                            }
                        )
                    }
                }
            }
        }

        StaggerIn(firstVisit, 1) {
            AccentButton(
                appString(R.string.new_workout),
                onClick = { showNewDialog = true },
                icon = RiseIcons.Plus,
                modifier = Modifier.fillMaxWidth()
            )
        }
        // Two small, quiet links to other pages (they are places to go, not the main action)
        StaggerIn(firstVisit, 2) {
            // Two equal halves, text centred: a row that lines up with the button above it
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextAction(
                    appString(R.string.see_history), onClick = onOpenHistory,
                    modifier = Modifier.weight(1f), centered = true
                )
                TextAction(
                    appString(R.string.catalogue_short), onClick = onOpenCatalogue,
                    modifier = Modifier.weight(1f), centered = true
                )
            }
        }

        when (val current = state) {
            // Title and buttons are already there; only the routine cards are missing, so the
            // blocks have the size of a routine card
            TemplatesUiState.Loading -> LoadingSkeleton(rows = 3, rowHeight = 76.dp)
            is TemplatesUiState.Error -> EmptyNote(appString(R.string.error_prefix, current.message))
            is TemplatesUiState.Ready -> {
                if (current.message != null) {
                    Text(current.message, color = MaterialTheme.colorScheme.error)
                }
                SectionHeader(appString(R.string.your_routines))
                if (current.templates.isEmpty()) {
                    EmptyState(
                        appString(R.string.workouts_empty),
                        actionText = appString(R.string.new_workout),
                        onAction = { showNewDialog = true }
                    )
                }
                RoutineList(current.templates, onReorder = viewModel::reorder) { summary, handle ->
                    Panel(onClick = { onOpenTemplate(summary.template.id) }, padding = 14.dp) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            // Press and drag to move the routine
                            DragHandle(handle)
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
    // True when the page opened before its data arrived: then the editor fades in
    val openedLoading = remember { state is TemplateEditorUiState.Loading }

    Column(
        modifier = modifier
            .fadeInIf(openedLoading)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ScreenPadding, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        when (val current = state) {
            // Nothing to show: the data arrives in a blink and the page fades in
            TemplateEditorUiState.Loading -> Unit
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
    // The rest of the Profile, and the one of this routine (null: it follows the Profile)
    val profileRest by viewModel.defaultRestSeconds.collectAsState()
    val routineRest = detail.template.restSeconds?.toInt()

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

    // One rest for the whole routine. Until it is changed it is the one of the Profile, and
    // says so; a change starts from that value.
    Panel(padding = 12.dp) {
        RestStepper(
            label = appString(R.string.routine_rest),
            own = routineRest,
            fallback = profileRest,
            onChange = viewModel::setRoutineRest
        )
        Text(
            appString(R.string.routine_rest_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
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
                    Column {
                        Text(
                            item.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        val previous = detail.items.getOrNull(index - 1)?.primaryMuscle
                        item.primaryMuscle?.let {
                            MuscleLine(it, sameAsPrevious = it == previous)
                        }
                    }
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

            // How this exercise is logged in this routine: any mix of weight, reps and time
            // (with reps or time). Starts as the exercise's own kind.
            LogPartsPicker(item.logType) { parts -> viewModel.setLogParts(item, parts) }

            // Exercises logged by time only (stretches, plank) have a target in seconds
            val timed = item.logType.targetIsSeconds
            val sets = item.targetSets ?: 3
            val value = item.targetValue ?: if (timed) 30 else 10
            // Null: the routine's rest (or the Profile's)
            val rest = item.restSeconds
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
            RestStepper(
                label = appString(R.string.rest),
                own = rest,
                fallback = routineRest ?: profileRest,
                onChange = { viewModel.updateTargets(item, sets, value, it) }
            )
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

// A rest that can follow a default. While `own` is null it shows "Default (1:30)" with the
// value it falls back to; - and + start from that value and make it the item's own. "Use the
// default" gives it back (null).
@Composable
private fun RestStepper(label: String, own: Int?, fallback: Int, onChange: (Int?) -> Unit) {
    val shown = own ?: fallback
    Stepper(
        label,
        if (own == null) appString(R.string.rest_default, formatDuration(fallback)) else formatDuration(own),
        onMinus = { onChange(maxOf(0, shown - 15)) },
        onPlus = { onChange(shown + 15) }
    )
    if (own != null) {
        TextAction(appString(R.string.rest_use_default), onClick = { onChange(null) })
    }
}

// Three switches, weight, reps and time: what a set of this exercise records. The user picks
// the mix they train with (a weighted plank, reps against the clock...). Which mixes are
// allowed is Rust's call; a refused one shows a message and changes nothing.
@Composable
private fun LogPartsPicker(logType: LogType, onChange: (LogParts) -> Unit) {
    val parts = logTypeParts(logType)
    Text(
        appString(R.string.log_what),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill(appString(R.string.log_part_weight), parts.weight, { onChange(parts.copy(weight = !parts.weight)) })
        Pill(appString(R.string.reps), parts.reps, { onChange(parts.copy(reps = !parts.reps)) })
        Pill(appString(R.string.time), parts.time, { onChange(parts.copy(time = !parts.time)) })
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
