package dev.barrosw5.rise

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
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
import java.text.SimpleDateFormat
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

// Dashboard: what to do now (start or continue), then a short look at the last days.
// The full numbers live in the Stats tab.
@Composable
fun HomeScreen(
    onOpenWorkout: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenHistory: () -> Unit,
    // The month calendar, and a finished workout seen from a day of the week
    onOpenCalendar: () -> Unit,
    onOpenPastWorkout: (Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WorkoutViewModel = viewModel(factory = WorkoutViewModel.Factory),
    templatesViewModel: TemplatesViewModel = viewModel(factory = TemplatesViewModel.Factory),
    statsViewModel: HomeStatsViewModel = viewModel(factory = HomeStatsViewModel.Factory),
    daysViewModel: WorkoutDaysViewModel = viewModel(factory = WorkoutDaysViewModel.Factory)
) {
    val state by viewModel.state.collectAsState()
    val templatesState by templatesViewModel.state.collectAsState()
    val statsState by statsViewModel.state.collectAsState()
    val days by daysViewModel.state.collectAsState()
    // True only the first time Home opens in this run of the app: then its items enter one by one
    val firstVisit = rememberFirstVisit("home")
    RefreshOnResume(viewModel::refresh)
    RefreshOnResume(templatesViewModel::refresh)
    RefreshOnResume(statsViewModel::refresh)
    // The week only shows the last 7 days: a day picked before that window goes back to today
    RefreshOnResume { daysViewModel.refresh(notBefore = todayDay() - 6) }

    // With no workout open, "start a workout" is the one main action, so it is pinned at the
    // bottom, just above the bar, where the thumb reaches. With a workout open, the card
    // "Continue" in the page is the main action and nothing is pinned.
    val canStart = (state as? WorkoutUiState.Ready)?.workout == null && state is WorkoutUiState.Ready

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ScreenPadding, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            StaggerIn(firstVisit, 0) { HomeHeader() }

            when (val current = state) {
                // The header is already there. The rest enters by itself (see StaggerIn) as soon
                // as the data arrives, so there is nothing to show in between.
                WorkoutUiState.Loading -> Unit
                is WorkoutUiState.Error -> EmptyNote(appString(R.string.error_prefix, current.message))
                is WorkoutUiState.Ready -> {
                    val workout = current.workout
                    if (workout != null) {
                        // A workout is open: continuing it is the only thing that matters
                        StaggerIn(firstVisit, 1) {
                            Panel(highlighted = true, onClick = onOpenWorkout) {
                                Text(
                                    appString(R.string.home_in_progress_title),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(workout.name, style = MaterialTheme.typography.headlineSmall)
                                Text(
                                    exerciseCountText(workout.exercises.size) + "  ·  " +
                                        appString(R.string.workout_started, formatTime(workout.startedAt)),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                AccentButton(
                                    appString(R.string.home_continue),
                                    onClick = onOpenWorkout,
                                    icon = RiseIcons.Play,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }

            // The week comes first: what you did today (and the days before) is the first thing
            // to see. A workout that ended by mistake is continued from its page, opened here.
            val stats = (statsState as? HomeStatsUiState.Ready)?.stats
            if (stats != null) {
                StaggerIn(firstVisit, 2) {
                    HomeWeekSection(
                        stats = stats,
                        days = days,
                        onSelectDay = daysViewModel::select,
                        onOpenWorkout = onOpenPastWorkout,
                        onOpenCalendar = onOpenCalendar
                    )
                }
            }

            // With no workout open: the favourite routines (one tap to start) and the history
            if (canStart) {
                val favorites = (templatesState as? TemplatesUiState.Ready)
                    ?.templates?.filter { it.template.isFavorite } ?: emptyList()
                if (favorites.isNotEmpty()) {
                    StaggerIn(firstVisit, 3) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            SectionHeader(appString(R.string.home_favourites))
                            favorites.forEach { summary ->
                                FavouriteRow(
                                    name = summary.template.name,
                                    detail = exerciseCountText(summary.exerciseCount),
                                    onStart = {
                                        templatesViewModel.startFromTemplate(summary.template.id, onOpenWorkout)
                                    }
                                )
                            }
                        }
                    }
                }
                val message = (templatesState as? TemplatesUiState.Ready)?.message
                if (message != null) {
                    Text(message, color = MaterialTheme.colorScheme.error)
                }
                StaggerIn(firstVisit, 3) {
                    GhostButton(
                        appString(R.string.see_history),
                        onClick = onOpenHistory,
                        icon = RiseIcons.Calendar,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // The rest of the short version of the Stats tab
            if (stats != null) {
                StaggerIn(firstVisit, 4) {
                    HomeStatsSection(stats = stats, onOpenStats = onOpenStats)
                }
            }
        }

        // The pinned main action. It appears with a short rise and leaves quickly when a
        // workout starts. Navigates only after Rust has created the workout.
        AnimatedVisibility(
            visible = canStart,
            enter = fadeIn(Motion.short()) + slideInVertically(Motion.medium()) { it / 2 },
            exit = fadeOut(Motion.short())
        ) {
            AccentButton(
                appString(R.string.home_start_empty),
                onClick = { viewModel.startWorkout(onStarted = onOpenWorkout) },
                icon = RiseIcons.Play,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScreenPadding)
                    .padding(top = 6.dp, bottom = 12.dp)
            )
        }
    }
}

// Name and today's date
@Composable
private fun HomeHeader() {
    val locale = LocalConfiguration.current.locales[0]
    // "terça-feira, 2 de dezembro" / "Tuesday, December 2", as the language writes it
    val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM")
    val today = SimpleDateFormat(pattern, locale).format(Date())
        .replaceFirstChar { it.uppercase(locale) }
    Row(
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // The drawing of the app, in the colour that fits the theme
        RiseLogo(size = 48.dp)
        Column {
            Text("Rise", style = MaterialTheme.typography.headlineLarge)
            Text(
                today,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// A favourite routine: its name, how many exercises, and a start button
@Composable
private fun FavouriteRow(name: String, detail: String, onStart: () -> Unit) {
    Panel(onClick = onStart, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                RiseIcons.Play,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

// One saved set: its number in a small square, what was done, and "Done" for a planned set.
// A warm-up shows "W" instead of a number, and does not count for records.
@Composable
fun SetRow(number: Int, set: SetEntry, onEdit: () -> Unit, onConfirm: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val warm = set.setType == SetType.WARM_UP
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onEdit)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(if (set.confirmed && !warm) colors.primary else colors.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Text(
                if (warm) appString(R.string.warm_up_letter) else number.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = if (set.confirmed && !warm) colors.onPrimary else colors.onSurfaceVariant
            )
        }
        Text(
            describeValue(set),
            style = MaterialTheme.typography.titleMedium,
            // A copied set is only a plan until confirmed, so it is drawn faded
            color = if (set.confirmed) colors.onSurface else colors.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        if (!set.confirmed) {
            TextAction(appString(R.string.done), onConfirm)
        }
    }
}

// Pop-up to correct a saved set, or delete it
@Composable
fun EditSetDialog(
    set: SetEntry,
    logType: LogType,
    // True when the reps of this exercise are counted for each side
    perSide: Boolean,
    weightStep: Double,
    onSave: (weight: String, reps: String, repsRight: String, seconds: String, warmUp: Boolean) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    // The fields start with the values saved in this set
    var weight by remember(set.id) { mutableStateOf(initialWeight(set)) }
    var reps by remember(set.id) { mutableStateOf(initialReps(set)) }
    var repsRight by remember(set.id) { mutableStateOf(initialRepsRight(set)) }
    var seconds by remember(set.id) { mutableStateOf(initialSeconds(set)) }
    var warmUp by remember(set.id) { mutableStateOf(set.setType == SetType.WARM_UP) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.edit_set)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Only the values this kind of set has, always in the same order
                if (logType.hasWeight) {
                    NumberField(appString(R.string.weight_unit_label, Units.weight.code), weight, step = weightStep, decimal = true) {
                        weight = it
                    }
                }
                if (logType.hasReps) {
                    RepsFields(perSide, reps, repsRight, { reps = it }, { repsRight = it })
                }
                if (logType.hasTime) {
                    DurationPicker(seconds.toIntOrNull() ?: 0, { seconds = it.toString() })
                }
                Pill(appString(R.string.warm_up), warmUp, { warmUp = !warmUp })
                GhostButton(
                    appString(R.string.delete_set),
                    onClick = onDelete,
                    icon = RiseIcons.Trash,
                    danger = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(weight, reps, repsRight, seconds, warmUp) }) { Text(appString(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(appString(R.string.cancel)) } }
    )
}

// The reps of a set: one field, or one for each side (left, then right) when the exercise is
// counted per side. The right side follows the left one until it is changed on its own, so a
// set done the same on both sides is still one field to touch.
@Composable
fun RepsFields(
    perSide: Boolean,
    left: String,
    right: String,
    onLeft: (String) -> Unit,
    onRight: (String) -> Unit
) {
    if (!perSide) {
        NumberField(appString(R.string.reps), left, step = 1.0, decimal = false, onChange = onLeft)
        return
    }
    NumberField(appString(R.string.reps_left), left, step = 1.0, decimal = false) { value ->
        // While both sides are the same, the right one moves with the left one
        if (right == left) onRight(value)
        onLeft(value)
    }
    NumberField(appString(R.string.reps_right), right, step = 1.0, decimal = false, onChange = onRight)
}

// A big number field with - and + buttons. The text is kept as text while typing.
@Composable
fun NumberField(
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
        StepSquare(RiseIcons.Minus) { onChange(formatNumber(maxOf(0.0, current - step))) }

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

        StepSquare(RiseIcons.Plus) { onChange(formatNumber(current + step)) }
    }
}

// The square - and + buttons next to a number
@Composable
private fun StepSquare(icon: ImageVector, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .padding(top = 8.dp)
            .size(56.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
    }
}

// Starting values for the fields, taken from the previous set (if any)
fun initialWeight(last: SetEntry?): String =
    last?.value?.weightGrams?.let { weightFieldText(it) } ?: ""

fun initialReps(last: SetEntry?): String = last?.value?.repsOrNull?.toString() ?: ""

fun initialSeconds(last: SetEntry?): String = last?.value?.secondsOrNull?.toString() ?: ""

// The right side of a set counted per side. A set counted together gives its reps to both sides.
fun initialRepsRight(last: SetEntry?): String = last?.repsRight?.toString() ?: initialReps(last)

// Just the numbers of a set: "20 kg × 10", "12 reps", "45 s", "20 kg · 45 s"
private fun describeValue(set: SetEntry): String = describeNumbers(set.value, set.repsRight, times = "×")

// The numbers of a set in one short text. Weight and reps read "20 kg x 10" as always; a time
// is added after a dot. Reps without a weight read "12 reps". Reps per side read
// "15 left + 14 right".
private fun describeNumbers(value: SetValue, repsRight: UInt?, times: String): String {
    val weight = value.weightGrams
    val reps = value.repsOrNull
    val seconds = value.secondsOrNull
    val sides = if (reps != null && repsRight != null) {
        appString(R.string.reps_sides, reps.toInt(), repsRight.toInt())
    } else {
        null
    }
    val main = when {
        weight != null && reps != null -> "${weightFieldText(weight)} ${Units.weight.code} $times ${sides ?: reps}"
        weight != null -> "${weightFieldText(weight)} ${Units.weight.code}"
        sides != null -> sides
        reps != null -> appString(R.string.reps_count, reps.toInt())
        else -> null
    }
    val time = seconds?.let { formatDuration(it.toInt()) }
    return listOfNotNull(main, time).joinToString(" · ")
}

// One line of text for a saved set, for example "W  20 kg x 10"
fun describeSet(set: SetEntry): String {
    val warm = if (set.setType == SetType.WARM_UP) appString(R.string.warm_up_paren) + " " else ""
    return warm + describeNumbers(set.value, set.repsRight, times = "x")
}


// Epoch seconds (UTC) -> time of day in the phone's time zone
private fun formatTime(epochSeconds: Long): String =
    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(epochSeconds * 1000))
