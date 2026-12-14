package dev.barrosw5.rise

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import uniffi.rise_core.BrokenRecord
import uniffi.rise_core.RecordKind
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import uniffi.rise_core.LogType
import uniffi.rise_core.SetEntry
import uniffi.rise_core.SetType
import uniffi.rise_core.repsForMode

// The workout in progress, ONE exercise at a time. `viewModel` is a parameter so the exercise
// picker can share it.
@Composable
fun WorkoutScreen(
    onBack: () -> Unit,
    onAddExercise: () -> Unit,
    // Opens the picker to swap the exercise of the entry with this id
    onReplaceExercise: (Long) -> Unit,
    onOpenExercise: (String) -> Unit,
    // Called with the id of the workout that was just finished
    onFinished: (Long) -> Unit,
    viewModel: WorkoutViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    val weightStep by viewModel.weightStep.collectAsState()
    val restEndsAt by viewModel.restEndsAtMs.collectAsState()
    val restTotal by viewModel.restTotalMs.collectAsState()
    val setRun by viewModel.setRun.collectAsState()
    RefreshOnResume(viewModel::refresh)

    // Android 13+ asks before showing notifications. We ask when the first rest or the first
    // countdown of a timed set starts.
    val context = LocalContext.current
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* if denied, the countdown still shows on screen, only the alert is missing */ }
    val counting = restEndsAt != 0L || setRun != null
    LaunchedEffect(counting) {
        if (counting &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Keeps the screen on while a workout is open, and lets it sleep again afterwards
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    // True when the page opened before its data arrived: then the workout fades in
    val openedLoading = remember { state is WorkoutUiState.Loading }

    // The overview of the whole workout, opened from the three-dot menu at the top right
    var showOverview by rememberSaveable { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val hasExercises = (state as? WorkoutUiState.Ready)?.workout?.exercises?.isNotEmpty() == true
    // The exercise that is open (reported by ActiveWorkout), for "Replace exercise" in the menu
    var currentExerciseId by remember { mutableLongStateOf(0L) }

    Column(modifier = modifier.fillMaxSize().imePadding()) {
        // An X, not an arrow: the arrow below it changes exercise, and this one leaves the page
        // (the workout keeps running)
        TopBar(onBack = onBack, backIcon = RiseIcons.Close, backLabel = appString(R.string.leave_workout_screen), actions = {
            if (hasExercises) {
                Box {
                    IconAction(RiseIcons.MoreVertical, appString(R.string.more_options), { menuOpen = true })
                    WorkoutMenu(
                        expanded = menuOpen,
                        onDismiss = { menuOpen = false },
                        onOverview = { showOverview = true },
                        onAddExercise = onAddExercise,
                        onReplaceExercise = { if (currentExerciseId != 0L) onReplaceExercise(currentExerciseId) },
                        onFinish = { viewModel.finishWorkout(onFinished) }
                    )
                }
            }
        })
        when (val current = state) {
            // Nothing to show: the data arrives in a blink and then fades in
            WorkoutUiState.Loading -> Unit
            is WorkoutUiState.Error ->
                EmptyNote(appString(R.string.error_prefix, current.message), Modifier.padding(horizontal = ScreenPadding))
            is WorkoutUiState.Ready -> {
                val workout = current.workout
                if (workout == null) {
                    EmptyNote(appString(R.string.workout_none), Modifier.padding(horizontal = ScreenPadding))
                } else {
                    Box(Modifier.fillMaxSize().fadeInIf(openedLoading)) {
                        ActiveWorkout(
                            workout = workout,
                            message = current.message,
                            deletedSet = current.deletedSet,
                            restEndsAt = restEndsAt,
                            restTotal = restTotal,
                            setRun = setRun,
                            weightStep = weightStep,
                            viewModel = viewModel,
                            onAddExercise = onAddExercise,
                            onCurrentExerciseChange = { currentExerciseId = it },
                            onOpenExercise = onOpenExercise,
                            onFinished = onFinished,
                            showOverview = showOverview,
                            onOverviewChange = { showOverview = it }
                        )
                    }
                }
            }
        }
    }
}

// The three-dot menu of the workout: everything that is about the whole workout and not about
// the set in front of you. Kept out of the page so the page has one main action.
@Composable
private fun WorkoutMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onOverview: () -> Unit,
    onAddExercise: () -> Unit,
    onReplaceExercise: () -> Unit,
    onFinish: () -> Unit
) {
    // Closes the menu first, then does what was chosen
    @Composable
    fun Item(label: Int, icon: ImageVector, tint: Color, action: () -> Unit) {
        DropdownMenuItem(
            text = { Text(appString(label)) },
            leadingIcon = { Icon(icon, contentDescription = null, tint = tint) },
            onClick = {
                onDismiss()
                action()
            }
        )
    }
    val neutral = MaterialTheme.colorScheme.onSurfaceVariant
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        Item(R.string.workout_overview, RiseIcons.List, neutral, onOverview)
        Item(R.string.add_exercise, RiseIcons.Plus, neutral, onAddExercise)
        // Wrong machine, or it is taken: another exercise takes its place and keeps the sets
        Item(R.string.replace_exercise, RiseIcons.Repeat, neutral, onReplaceExercise)
        Item(R.string.finish_workout, RiseIcons.Check, MaterialTheme.colorScheme.primary, onFinish)
    }
}

// The "New PR!" panel: which record, the new number and the old one
@Composable
private fun RecordNotice(record: BrokenRecord, celebrate: Boolean, onDismiss: () -> Unit) {
    val (label, now, before) = recordParts(record)
    // A rare, happy moment, so it gets the bouncy spring and a stronger haptic. The stickman
    // of the logo lifts: it starts lower and smaller and springs up into place.
    val haptic = LocalHapticFeedback.current
    // When this notice was already celebrated (the page was rebuilt after a rest, or you came
    // back to this exercise), it just sits there: no buzz and no bounce the second time.
    val lift = remember { Animatable(if (celebrate) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (celebrate) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            lift.animateTo(1f, Motion.celebrate())
        }
    }
    Panel(highlighted = true, onClick = onDismiss, padding = 12.dp) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            RiseLogo(
                size = 40.dp,
                // Reading `lift.value` inside graphicsLayer redraws only this layer, it does not
                // compose the panel again on every frame
                modifier = Modifier.graphicsLayer {
                    val progress = lift.value
                    translationY = (1f - progress) * Motion.RISE_DISTANCE_DP.dp.toPx()
                    scaleX = 0.7f + 0.3f * progress
                    scaleY = 0.7f + 0.3f * progress
                }
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    appString(R.string.pr_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(appString(label, now), style = MaterialTheme.typography.titleMedium)
                Text(
                    appString(R.string.pr_before, before),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// The pieces of a record, ready to show: the name of the kind of record (a string resource),
// the new number and the old one, both already written with their unit
private fun recordParts(record: BrokenRecord): Triple<Int, String, String> = when (record.kind) {
    RecordKind.WEIGHT -> Triple(
        R.string.pr_weight, formatWeight(record.value), formatWeight(record.previous)
    )
    RecordKind.ONE_REP_MAX -> Triple(
        R.string.pr_1rm, formatWeight(record.value), formatWeight(record.previous)
    )
    RecordKind.REPS -> Triple(
        R.string.pr_reps, record.value.toString(), record.previous.toString()
    )
    RecordKind.TIME -> Triple(
        R.string.pr_time,
        formatDuration(record.value.toInt()),
        formatDuration(record.previous.toInt())
    )
}

// The numbers of the best set of an exercise: "80 kg × 5", "20 reps", "1 min 30 s"
private fun describeRecord(record: uniffi.rise_core.SetRecord, logType: LogType): String {
    val weight = record.weightGrams
    val reps = record.reps
    return when (logType.recordKind) {
        LogType.WEIGHT_REPS ->
            if (weight != null && reps != null) "${weightFieldText(weight)} ${Units.weight.code} × $reps"
            else formatWeight(record.value)
        LogType.REPS_ONLY -> appString(R.string.reps_count, record.value.toInt())
        else -> formatDuration(record.value.toInt())
    }
}

// One line for a record, for example "Heaviest weight: 80 kg" (used by the workout summary)
fun recordText(record: BrokenRecord): String =
    recordParts(record).let { (label, now) -> appString(label, now) }

// Decides what to show: the countdown while resting, otherwise the current exercise
@Composable
private fun ActiveWorkout(
    workout: WorkoutDetail,
    message: String?,
    deletedSet: SetEntry?,
    restEndsAt: Long,
    restTotal: Long,
    // The countdown of a timed set that is being done, if any
    setRun: SetRun?,
    weightStep: Double,
    viewModel: WorkoutViewModel,
    onAddExercise: () -> Unit,
    // Tells the screen which exercise is open, for the actions of the menu at the top
    onCurrentExerciseChange: (Long) -> Unit,
    onOpenExercise: (String) -> Unit,
    onFinished: (Long) -> Unit,
    showOverview: Boolean,
    onOverviewChange: (Boolean) -> Unit
) {
    val exercises = workout.exercises
    if (exercises.isEmpty()) {
        Column(
            modifier = Modifier.padding(horizontal = ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ScreenTitle(workout.name)
            EmptyNote(appString(R.string.workout_no_exercises))
            AccentButton(
                appString(R.string.add_exercise),
                onClick = onAddExercise,
                icon = RiseIcons.Plus,
                modifier = Modifier.fillMaxWidth()
            )
            GhostButton(
                appString(R.string.finish_workout),
                onClick = { viewModel.finishWorkout(onFinished) },
                icon = RiseIcons.Check,
                modifier = Modifier.fillMaxWidth()
            )
        }
        return
    }

    // Which exercise is open, by the id of its entry (not by its place, which changes when the
    // exercises are reordered). It is saved outside this page, so leaving the workout (the X,
    // the Home screen, the notification of the rest) and coming back opens the same exercise,
    // not the first one that is not finished.
    var openId by rememberSaveable(workout.id) { mutableLongStateOf(viewModel.openExercise(workout)) }
    val position = exercises.indexOfFirst { it.id == openId }.takeIf { it >= 0 }
        // Nothing saved (or that exercise is gone): the first one that is not finished yet
        ?: exercises.indexOfFirst { !it.isDone() }.let { if (it < 0) exercises.lastIndex else it }
    val currentId = exercises[position].id
    LaunchedEffect(currentId) {
        onCurrentExerciseChange(currentId)
        viewModel.rememberOpenExercise(workout, currentId)
    }

    // "One more set": the entry that was already complete and is getting an extra set (-1: none)
    var extraFor by rememberSaveable(workout.id) { mutableStateOf(-1L) }
    // Every way of changing the exercise goes through here, so an open "extra set" never
    // follows you to another exercise
    val goTo: (Int) -> Unit = { target ->
        openId = exercises[target.coerceIn(0, exercises.lastIndex)].id
        extraFor = -1L
    }
    // After the last set of an exercise: the next one that still has sets to do. The ones
    // after it first; then, if those are all done, one that was skipped earlier. Null when
    // every exercise is complete.
    val nextToDo: (Int) -> Int? = { from ->
        ((from + 1)..exercises.lastIndex).firstOrNull { !exercises[it].isDone() }
            ?: (0 until from).firstOrNull { !exercises[it].isDone() }
    }

    // The last rest times that were running. When the rest ends, the rest screen is still on
    // screen for a moment while it fades out; it must not flash "0:00, rest over" meanwhile.
    val lastRest = remember { LongArray(2) }
    if (restEndsAt != 0L) {
        lastRest[0] = restEndsAt
        lastRest[1] = restTotal
    }

    // The same for the countdown of a timed set. Saving the set clears it at the same moment the
    // rest starts, and the exercise page that is fading out must not flash its wheels meanwhile.
    val lastRun = remember { arrayOfNulls<SetRun>(1) }
    if (setRun != null) {
        lastRun[0] = setRun
    } else if (restEndsAt == 0L) {
        lastRun[0] = null
    }

    // One screen at a time: the rest, or the page of one exercise. AnimatedContent keeps the
    // old screen drawn while it leaves, so what each screen shows must come from the state it
    // was given (`screen`), not from the current `position`, or the leaving page would
    // already show the new exercise.
    AnimatedContent(
        targetState = ActiveScreen(currentId, resting = restEndsAt != 0L),
        transitionSpec = {
            if (!initialState.resting && !targetState.resting) {
                // Another exercise: slide in the direction you are going
                val from = exercises.indexOfFirst { it.id == initialState.exerciseId }
                val to = exercises.indexOfFirst { it.id == targetState.exerciseId }
                val direction = if (to > from) 1 else -1
                (slideInHorizontally(Motion.medium()) { it * direction / 4 } + fadeIn(Motion.medium())) togetherWith
                    (slideOutHorizontally(Motion.medium()) { -it * direction / 4 } + fadeOut(Motion.short()))
            } else {
                // Rest <-> exercise: a plain fade
                fadeIn(Motion.medium()) togetherWith fadeOut(Motion.short())
            }
        },
        label = "workoutScreen"
    ) { screen ->
        // The page that is leaving keeps showing its own exercise (found by id); an exercise
        // that no longer exists falls back to the one that is open
        val shownPosition = exercises.indexOfFirst { it.id == screen.exerciseId }
            .takeIf { it >= 0 } ?: position
        val item = exercises[shownPosition]
        val isLast = shownPosition == exercises.lastIndex

        if (screen.resting) {
            // After the last set of an exercise, the next one to do is what comes up; before
            // that, the next set of this same exercise (the page stays on it)
            val upNext = if (item.isDone()) {
                nextToDo(shownPosition)?.let { appString(R.string.up_next, exercises[it].name) }
            } else {
                appString(R.string.up_next, setLabel(item))
            }
            RestView(
                endsAtMs = if (restEndsAt != 0L) restEndsAt else lastRest[0],
                totalMs = if (restEndsAt != 0L) restTotal else lastRest[1],
                upNext = upNext,
                onAddSeconds = viewModel::addRestSeconds,
                onContinue = {
                    viewModel.skipRest()
                    if (item.isDone()) nextToDo(shownPosition)?.let(goTo)
                },
                // Only when the exercise is complete: the rest is over for now and the page
                // opens with the fields ready for one more set
                onMoreSets = if (item.isDone()) {
                    {
                        extraFor = item.id
                        viewModel.skipRest()
                    }
                } else {
                    null
                }
            )
        } else {
            ExercisePage(
                item = item,
                position = shownPosition,
                count = exercises.size,
                isLast = isLast,
                message = message,
                deletedSet = deletedSet,
                weightStep = weightStep,
                setRun = setRun ?: lastRun[0]?.takeIf { restEndsAt != 0L },
                addingSet = extraFor == item.id,
                onAddingSetChange = { extraFor = if (it) item.id else -1L },
                onPrevious = if (shownPosition > 0) ({ goTo(shownPosition - 1) }) else null,
                onNext = if (!isLast) ({ goTo(shownPosition + 1) }) else null,
                viewModel = viewModel,
                onOpenExercise = { onOpenExercise(item.exerciseId) },
                onFinish = { viewModel.finishWorkout(onFinished) }
            )
        }
    }

    if (showOverview) {
        WorkoutOverviewSheet(
            workoutName = workout.name,
            exercises = exercises,
            current = position,
            // The open exercise is kept by id, so it stays open wherever it moves to
            onReorder = viewModel::reorderExercises,
            onPick = { target ->
                onOverviewChange(false)
                if (target != position) {
                    // Going to another exercise ends the rest on purpose: the rest screen
                    // belongs to the exercise you were on
                    if (restEndsAt != 0L) viewModel.skipRest()
                    goTo(target)
                }
            },
            onDismiss = { onOverviewChange(false) }
        )
    }
}

// What the workout screen is showing: the rest, or the page of one exercise (the id of its
// entry). Two equal values mean "nothing to animate", so a new set does not replay the
// transition, and neither does moving the open exercise to another place in the list.
private data class ActiveScreen(val exerciseId: Long, val resting: Boolean)

// One of the small text actions under the big button of an exercise page
private class SmallAction(val label: String, val onClick: () -> Unit, val danger: Boolean = false)

// "Set 2/3", or "Set 2" when the exercise has no planned number of sets (or when you are
// past the plan, on an extra set: "Set 4" after a plan of 3)
@Composable
private fun setLabel(item: WorkoutExerciseItem): String {
    val number = item.doneCount() + 1
    val total = item.totalSets()
    return if (total != null && number <= total) {
        appString(R.string.set_progress, minOf(number, total), total)
    } else {
        appString(R.string.set_progress_free, number)
    }
}

// The page of ONE exercise: where you are, the numbers of this set, and one big button
@Composable
private fun ExercisePage(
    item: WorkoutExerciseItem,
    position: Int,
    count: Int,
    isLast: Boolean,
    message: String?,
    deletedSet: SetEntry?,
    weightStep: Double,
    // The countdown of a timed set that is being done (it may belong to another exercise)
    setRun: SetRun?,
    // True while the exercise is complete and the user asked for one more set
    addingSet: Boolean,
    onAddingSetChange: (Boolean) -> Unit,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
    viewModel: WorkoutViewModel,
    onOpenExercise: () -> Unit,
    onFinish: () -> Unit
) {
    // The set being edited, or null when no editor is open
    var editing by remember { mutableStateOf<SetEntry?>(null) }
    val newRecord by viewModel.newRecord.collectAsState()
    val haptic = LocalHapticFeedback.current

    val done = item.isDone()
    // The fields are shown while sets are missing, or when asked for an extra one
    val showFields = !done || addingSet
    // A set copied from an old workout and not done yet: it is the one in front of you
    val planned = item.sets.firstOrNull { !it.confirmed }

    // The fields start with the planned set, or the set you just did (repeating it is one tap),
    // or, for the first set, the first working set of the last time this exercise was done, in
    // any workout. `remember(key)` resets the fields when that set changes.
    val last = planned
        ?: item.sets.lastOrNull { it.confirmed && it.setType == SetType.NORMAL }
        ?: item.lastTime.firstOrNull { it.setType == SetType.NORMAL }
        ?: item.sets.lastOrNull { it.confirmed }
        ?: item.lastTime.lastOrNull()
    // With no history at all, the routine's target is the starting point: reps, or a time when
    // only the time counts. A time next to reps starts at 30 s.
    val logType = item.logType
    val target = item.targetValue?.toString() ?: ""
    val firstReps = if (logType.targetIsSeconds) "" else target
    val firstSeconds = if (logType.targetIsSeconds) target else if (logType.hasTime) "30" else ""
    // A set of last time that was done the other way (together, and now per side, or the
    // reverse) is read for this way first: Rust turns 30 together into 15 per side
    val lastReps = last?.value?.repsOrNull
    val otherWay = last != null && lastReps != null && item.lastTime.any { it.id == last.id } &&
        item.lastTimePerSide != item.perSide
    val converted = if (otherWay) repsForMode(lastReps, last.repsRight, item.perSide) else null
    var weight by remember(last?.id) { mutableStateOf(initialWeight(last)) }
    var reps by remember(last?.id) {
        mutableStateOf((converted?.left?.toString() ?: initialReps(last)).ifEmpty { firstReps })
    }
    // The right side, for an exercise counted per side (it starts like the left one)
    var repsRight by remember(last?.id) {
        mutableStateOf(
            (converted?.let { (it.right ?: it.left).toString() } ?: initialRepsRight(last)).ifEmpty { firstReps }
        )
    }
    var seconds by remember(last?.id) {
        mutableStateOf(initialSeconds(last).ifEmpty { firstSeconds })
    }
    var warmUp by remember(last?.id) { mutableStateOf(false) }

    // An exercise with a time is counted down: the wheels set the time, "Start" runs it, and the
    // set is saved with the time that was really done (plus its weight and reps, if it has them).
    // `run` is that countdown, if it is this exercise's.
    val timed = logType.hasTime
    val run = if (timed) setRun?.takeIf { it.workoutExerciseId == item.id } else null
    val extraSeconds by viewModel.timedExtraSeconds.collectAsState()

    // Saves the set in front of you: the planned one when there is one, otherwise a new set.
    // The weight and reps come from the fields; only the time changes with a countdown.
    val saveSet: (String) -> Unit = { s ->
        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        if (planned != null && !warmUp) {
            viewModel.completePlannedSet(planned.id, item.id, item.logType, item.perSide, weight, reps, repsRight, s)
        } else {
            // `done` here means it is a set on top of a complete exercise
            viewModel.addSet(item.id, item.logType, item.perSide, weight, reps, repsRight, s, warmUp, extra = done)
        }
        // Back to the complete state: another extra set is one more tap
        if (addingSet) onAddingSetChange(false)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Previous and next exercise, with "Exercise 2 of 4" between them
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconAction(
                RiseIcons.Back, appString(R.string.previous_exercise),
                onClick = { onPrevious?.invoke() }, enabled = onPrevious != null
            )
            Text(
                appString(R.string.exercise_progress, position + 1, count),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f)
            )
            IconAction(
                RiseIcons.ChevronRight, appString(R.string.next_exercise),
                onClick = { onNext?.invoke() }, enabled = onNext != null
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // The big counter: which set you are on
            Text(
                if (showFields) setLabel(item) else appString(R.string.sets_done),
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.primary
            )

            // Tap the picture or the name to see the instructions and more images
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenExercise),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ExerciseThumb(item.imagePath, size = 56.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.name, style = MaterialTheme.typography.titleLarge)
                    item.primaryMuscle?.let {
                        Text(
                            it.pretty(),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    // What the routine asks for, for example "Target: 3 x 10"
                    if (item.targetSets != null && item.targetValue != null) {
                        val goal = if (logType.targetIsSeconds) {
                            formatDuration(item.targetValue)
                        } else if (item.perSide && logType.hasReps) {
                            appString(R.string.target_per_side, item.targetValue.toString())
                        } else {
                            item.targetValue.toString()
                        }
                        Text(
                            appString(R.string.target_line, item.targetSets, goal),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Icon(
                    RiseIcons.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }

            // What this exercise was last time and its best ever, from any workout: the numbers
            // belong to the exercise, not to the routine. Two quiet lines, no panel.
            if (item.lastTime.isNotEmpty()) {
                val sets = item.lastTime.joinToString(" | ") { describeSet(it) }
                Text(
                    // Says how it was done when that was the other way (never done this way yet)
                    when {
                        item.lastTimePerSide == item.perSide -> appString(R.string.last_time, sets)
                        item.lastTimePerSide -> appString(R.string.last_time_per_side, sets)
                        else -> appString(R.string.last_time_together, sets)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            item.record?.let { record ->
                Text(
                    appString(R.string.record_line, describeRecord(record, logType)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // The sets already done: tap one to correct or delete it
            val finished = item.sets.filter { it.confirmed }
            if (finished.isNotEmpty()) {
                // animateContentSize makes the block glide to its new height when a set is
                // deleted, instead of the rows below jumping up. (The sets are a plain Column,
                // not a lazy list, so a deleted row cannot play its own exit animation.)
                Column(
                    modifier = Modifier.animateContentSize(Motion.medium()),
                    // The same gap the outer column puts between its children
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Hairline()
                    // The sets that were already there when the page opened just show; a set you
                    // confirm now rises into place
                    val shownAtOpen = remember(item.id) { finished.size }
                    finished.forEachIndexed { number, set ->
                        RiseIn(animate = number >= shownAtOpen) {
                            SetRow(number = number + 1, set = set, onEdit = { editing = set }, onConfirm = {})
                        }
                    }
                    Hairline()
                }
            }

            if (message != null) {
                Text(message, color = MaterialTheme.colorScheme.error)
            }
            // "New PR!", only on the exercise where it happened. Tap it to dismiss.
            newRecord?.takeIf { it.workoutExerciseId == item.id }?.let { notice ->
                // Asked once per notice. The ViewModel remembers which notice already played,
                // because this page is built again after every rest.
                val celebrate = remember(notice) { !viewModel.hasCelebrated(notice) }
                LaunchedEffect(notice) { viewModel.markCelebrated(notice) }
                // `key` makes a second record on the same exercise play the entrance again
                key(notice) {
                    RiseIn(animate = celebrate) {
                        RecordNotice(notice.record, celebrate, onDismiss = viewModel::dismissNewRecord)
                    }
                }
            }
            if (deletedSet != null) {
                // The "Undo" notice rises into place
                RiseIn {
                    Panel(padding = 8.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                appString(R.string.set_deleted),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 8.dp)
                            )
                            TextAction(appString(R.string.undo), viewModel::undoDelete)
                        }
                    }
                }
            }

            // The numbers of the set in front of you. Only the fields this exercise needs.
            if (showFields) {
                // Only the values this exercise is logged with (chosen in the routine), always
                // in the same order: weight, reps, time
                if (logType.hasWeight) {
                    NumberField(appString(R.string.weight_unit_label, Units.weight.code), weight, step = weightStep, decimal = true) {
                        weight = it
                    }
                }
                if (logType.hasReps) {
                    RepsFields(item.perSide, reps, repsRight, { reps = it }, { repsRight = it })
                }
                // Time is picked with two wheels (minutes and seconds) inside a ring. Once it
                // starts, the wheels give way to the countdown and the ring empties.
                if (logType.hasTime) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        SetTimerRing(
                            run = run,
                            seconds = seconds.toIntOrNull() ?: 0,
                            onSecondsChange = { seconds = it.toString() }
                        )
                    }
                }
                // While the countdown runs, nothing else asks for attention
                if (run == null) {
                    Row {
                        Pill(appString(R.string.warm_up), warmUp, { warmUp = !warmUp })
                    }
                }
            }
        }

        // The one big button, always in the same place. Under it only what is about THIS set;
        // what is about the whole workout (add, replace, finish) is in the menu at the top.
        Column(
            modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            when {
                // A timed set that was not started yet: the big button starts the countdown
                showFields && timed && run == null -> AccentButton(
                    appString(R.string.set_timer_start),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                        viewModel.startSetTimer(item.id, seconds.toIntOrNull() ?: 0)
                    },
                    icon = RiseIcons.Play,
                    // 0:00 is not a set
                    enabled = (seconds.toIntOrNull() ?: 0) > 0,
                    modifier = Modifier.fillMaxWidth()
                )
                showFields -> AccentButton(
                    appString(R.string.finished_set),
                    onClick = {
                        // With a countdown, the time to save is what was done on it (the weight
                        // and reps, if the exercise has them, are the ones in the fields)
                        if (run != null) {
                            saveSet(viewModel.setTimerSecondsDone().toString())
                        } else {
                            saveSet(seconds)
                        }
                    },
                    icon = RiseIcons.Check,
                    modifier = Modifier.fillMaxWidth()
                )
                isLast -> AccentButton(
                    appString(R.string.finish_workout),
                    onClick = onFinish,
                    icon = RiseIcons.Check,
                    modifier = Modifier.fillMaxWidth()
                )
                else -> AccentButton(
                    appString(R.string.next_exercise),
                    onClick = { onNext?.invoke() },
                    icon = RiseIcons.ChevronRight,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // The smaller actions of this set, at most two. "One more set" is only offered when
            // the exercise is complete (and its fields are not already open).
            val actions = buildList<SmallAction> {
                if (run != null) {
                    // While counting, only what belongs to the countdown: more time, or give up
                    add(SmallAction(appString(R.string.set_timer_add, extraSeconds), viewModel::addSetTimerSeconds))
                    // Throws the countdown away with nothing saved, so it is drawn as a destructive action
                    add(SmallAction(appString(R.string.cancel), viewModel::cancelSetTimer, danger = true))
                    return@buildList
                }
                if (done && !addingSet) {
                    add(SmallAction(appString(R.string.one_more_set), { onAddingSetChange(true) }))
                }
                // The old way, for when the phone is not at hand: type in the time that was done
                if (showFields && timed) {
                    add(SmallAction(appString(R.string.set_timer_log_manual), { saveSet(seconds) }))
                }
            }
            // The row keeps its height even when it is empty, so the big button does not jump
            // up and down between states
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                actions.forEach { action ->
                    TextAction(
                        action.label,
                        onClick = action.onClick,
                        modifier = Modifier.weight(1f),
                        danger = action.danger,
                        centered = true
                    )
                }
            }
        }
    }

    editing?.let { set ->
        EditSetDialog(
            set = set,
            logType = item.logType,
            perSide = item.perSide,
            weightStep = weightStep,
            onSave = { w, r, rr, sec, warm ->
                // The editor closes only after the change was saved
                viewModel.updateSet(set.id, item.logType, item.perSide, w, r, rr, sec, warm) { editing = null }
            },
            onDelete = {
                viewModel.deleteSet(set)
                editing = null
            },
            onDismiss = { editing = null }
        )
    }
}

// A ring that empties: `fraction` 1 is a full ring and 0 an empty one. Whatever goes inside
// (the time, or the wheels that pick it) is drawn in the middle. Shared by the rest and by the
// countdown of a timed set, so both look and move the same.
@Composable
private fun CountdownRing(
    fraction: Float,
    size: Dp,
    stroke: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val fill = MaterialTheme.colorScheme.primary
    Box(contentAlignment = Alignment.Center, modifier = modifier.size(size)) {
        Canvas(Modifier.fillMaxSize()) {
            val width = stroke.toPx()
            val inset = width / 2
            val arcSize = Size(this.size.width - width, this.size.height - width)
            val topLeft = Offset(inset, inset)
            drawArc(
                color = track, startAngle = 0f, sweepAngle = 360f, useCenter = false,
                topLeft = topLeft, size = arcSize, style = Stroke(width)
            )
            // Starts at the top and shrinks clockwise, like the timer of a clock
            drawArc(
                color = fill, startAngle = -90f, sweepAngle = 360f * fraction, useCenter = false,
                topLeft = topLeft, size = arcSize, style = Stroke(width, cap = StrokeCap.Round)
            )
        }
        content()
    }
}

// The ring of a timed set. Before it starts, the ring is full and the two wheels sit inside it
// (they set the time). When `run` is not null, the wheels give way to the countdown and the
// ring empties, like on the rest screen. When it reaches zero it stays at 0:00 until the set
// is saved, or more time is added.
@Composable
private fun SetTimerRing(
    run: SetRun?,
    seconds: Int,
    onSecondsChange: (Int) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // Restarts when a new end time arrives ("+30 s"), and stops by itself at the end
    LaunchedEffect(run?.endsAtMs) {
        val endsAt = run?.endsAtMs ?: return@LaunchedEffect
        // Only buzz if the countdown was still running when we started watching, so coming
        // back to a countdown that already ended does not vibrate
        val wasRunning = System.currentTimeMillis() < endsAt
        while (true) {
            now = System.currentTimeMillis()
            if (now >= endsAt) break
            delay(50)
        }
        if (wasRunning) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    val remainingMs = if (run == null) 0L else (run.endsAtMs - now).coerceAtLeast(0L)
    val shown = ((remainingMs + 999) / 1000).toInt()
    // Full while choosing the time, so the ring starts emptying from where it already was
    val fraction = if (run == null) 1f else (remainingMs.toFloat() / run.ringMs).coerceIn(0f, 1f)

    CountdownRing(
        fraction = fraction,
        size = 256.dp,
        stroke = 14.dp,
        // A screen reader says the time left, not the ring. It changes once per second.
        modifier = if (run != null) {
            val spoken = appString(R.string.set_timer_remaining, formatDuration(shown))
            Modifier.semantics(mergeDescendants = true) { contentDescription = spoken }
        } else {
            Modifier
        }
    ) {
        AnimatedContent(
            targetState = run != null,
            transitionSpec = { fadeIn(Motion.medium()) togetherWith fadeOut(Motion.short()) },
            label = "setTimerFace"
        ) { counting ->
            if (counting) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "%d:%02d".format(shown / 60, shown % 60),
                        style = MaterialTheme.typography.displayMedium
                    )
                    if (remainingMs == 0L) {
                        Text(
                            appString(R.string.set_timer_done),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            } else {
                // Narrower than usual so the wheels and their labels fit inside the ring
                DurationPicker(seconds, onSecondsChange, wheelWidth = 72.dp)
            }
        }
    }
}

// The rest between sets: a ring that empties in real time, the time in the middle, "+30 s" and
// a button to go on. It only reads the end time and subtracts "now" many times per second, so
// it is always right, even after the app was closed and reopened.
@Composable
private fun RestView(
    endsAtMs: Long,
    totalMs: Long,
    upNext: String?,
    onAddSeconds: (Int) -> Unit,
    onContinue: () -> Unit,
    // Null unless the exercise is complete: then "One more set" is offered
    onMoreSets: (() -> Unit)? = null
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val haptic = LocalHapticFeedback.current
    // Restarts when a new end time arrives, and stops by itself when the rest is over
    LaunchedEffect(endsAtMs) {
        // Only buzz if the rest was still running when we started watching, so reopening an
        // old finished rest does not vibrate
        val wasRunning = System.currentTimeMillis() < endsAtMs
        while (true) {
            now = System.currentTimeMillis()
            if (now >= endsAtMs) break
            delay(50)
        }
        if (wasRunning) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }
    val remainingMs = (endsAtMs - now).coerceAtLeast(0)
    val seconds = (remainingMs + 999) / 1000
    val running = remainingMs > 0
    // Never more than full, even if the total was not known
    val fraction = if (totalMs > 0) (remainingMs.toFloat() / totalMs).coerceIn(0f, 1f) else 0f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = ScreenPadding),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            appString(R.string.rest),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 24.dp)
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            CountdownRing(fraction = fraction, size = 280.dp, stroke = 16.dp) {
                Text(
                    "%d:%02d".format(seconds / 60, seconds % 60),
                    style = MaterialTheme.typography.displayLarge
                )
            }
        }

        if (!running) {
            Text(
                appString(R.string.rest_over),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
        }
        if (upNext != null) {
            Text(
                upNext,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (onMoreSets != null) {
                GhostButton(
                    appString(R.string.one_more_set),
                    onClick = onMoreSets,
                    icon = RiseIcons.Plus,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostButton("+30 s", onClick = { onAddSeconds(30) }, modifier = Modifier.weight(1f))
                AccentButton(
                    if (running) appString(R.string.skip) else appString(R.string.rest_continue),
                    onClick = onContinue,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
