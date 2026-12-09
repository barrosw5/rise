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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import uniffi.rise_core.LogType
import uniffi.rise_core.SetEntry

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
    RefreshOnResume(viewModel::refresh)

    // Android 13+ asks before showing notifications. We ask when the first rest starts.
    val context = LocalContext.current
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* if denied, the rest still shows on screen, only the alert is missing */ }
    LaunchedEffect(restEndsAt != 0L) {
        if (restEndsAt != 0L &&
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

    // The overview of the whole workout, opened by the three dots at the top right
    var showOverview by rememberSaveable { mutableStateOf(false) }
    val hasExercises = (state as? WorkoutUiState.Ready)?.workout?.exercises?.isNotEmpty() == true

    Column(modifier = modifier.fillMaxSize().imePadding()) {
        TopBar(onBack = onBack, actions = {
            if (hasExercises) {
                IconAction(
                    RiseIcons.MoreVertical,
                    appString(R.string.workout_overview),
                    onClick = { showOverview = true }
                )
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
                            weightStep = weightStep,
                            viewModel = viewModel,
                            onAddExercise = onAddExercise,
                            onReplaceExercise = onReplaceExercise,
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
    weightStep: Double,
    viewModel: WorkoutViewModel,
    onAddExercise: () -> Unit,
    onReplaceExercise: (Long) -> Unit,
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

    // Which exercise is open. It starts at the first one that is not finished yet, and
    // survives rotating the phone.
    var index by rememberSaveable(workout.id) {
        mutableIntStateOf(
            exercises.indexOfFirst { !it.isDone() }.let { if (it < 0) exercises.lastIndex else it }
        )
    }
    val position = index.coerceIn(0, exercises.lastIndex)

    // "One more set": the entry that was already complete and is getting an extra set (-1: none)
    var extraFor by rememberSaveable(workout.id) { mutableStateOf(-1L) }
    // Every way of changing the exercise goes through here, so an open "extra set" never
    // follows you to another exercise
    val goTo: (Int) -> Unit = { target ->
        index = target
        extraFor = -1L
    }

    // The last rest times that were running. When the rest ends, the rest screen is still on
    // screen for a moment while it fades out; it must not flash "0:00, rest over" meanwhile.
    val lastRest = remember { LongArray(2) }
    if (restEndsAt != 0L) {
        lastRest[0] = restEndsAt
        lastRest[1] = restTotal
    }

    // One screen at a time: the rest, or the page of one exercise. AnimatedContent keeps the
    // old screen drawn while it leaves, so what each screen shows must come from the state it
    // was given (`screen`), not from the current `position`, or the leaving page would
    // already show the new exercise.
    AnimatedContent(
        targetState = ActiveScreen(position, resting = restEndsAt != 0L),
        transitionSpec = {
            if (!initialState.resting && !targetState.resting) {
                // Another exercise: slide in the direction you are going
                val direction = if (targetState.position > initialState.position) 1 else -1
                (slideInHorizontally(Motion.medium()) { it * direction / 4 } + fadeIn(Motion.medium())) togetherWith
                    (slideOutHorizontally(Motion.medium()) { -it * direction / 4 } + fadeOut(Motion.short()))
            } else {
                // Rest <-> exercise: a plain fade
                fadeIn(Motion.medium()) togetherWith fadeOut(Motion.short())
            }
        },
        label = "workoutScreen"
    ) { screen ->
        val shownPosition = screen.position.coerceIn(0, exercises.lastIndex)
        val item = exercises[shownPosition]
        val isLast = shownPosition == exercises.lastIndex

        if (screen.resting) {
            // After the last set of an exercise, the next exercise is what comes up
            val upNext = if (item.isDone()) {
                exercises.getOrNull(shownPosition + 1)?.name?.let { appString(R.string.up_next, it) }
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
                    if (item.isDone() && !isLast) goTo(shownPosition + 1)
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
                addingSet = extraFor == item.id,
                onAddingSetChange = { extraFor = if (it) item.id else -1L },
                onPrevious = if (shownPosition > 0) ({ goTo(shownPosition - 1) }) else null,
                onNext = if (!isLast) ({ goTo(shownPosition + 1) }) else null,
                viewModel = viewModel,
                onOpenExercise = { onOpenExercise(item.exerciseId) },
                onAddExercise = onAddExercise,
                onReplaceExercise = { onReplaceExercise(item.id) },
                onFinish = { viewModel.finishWorkout(onFinished) }
            )
        }
    }

    if (showOverview) {
        WorkoutOverviewSheet(
            workoutName = workout.name,
            exercises = exercises,
            current = position,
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

// What the workout screen is showing: the rest, or the page of the exercise at `position`.
// Two equal values mean "nothing to animate", so a new set does not replay the transition.
private data class ActiveScreen(val position: Int, val resting: Boolean)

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
    // True while the exercise is complete and the user asked for one more set
    addingSet: Boolean,
    onAddingSetChange: (Boolean) -> Unit,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
    viewModel: WorkoutViewModel,
    onOpenExercise: () -> Unit,
    onAddExercise: () -> Unit,
    onReplaceExercise: () -> Unit,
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

    // The fields start with the planned set, or the last set of this workout, or what you did
    // last time, so repeating a set is one tap. `remember(key)` resets them when that set changes.
    val last = planned ?: item.sets.lastOrNull { it.confirmed } ?: item.lastTime.lastOrNull()
    // With no history at all, the routine's target is the starting point
    val target = item.targetValue?.toString() ?: ""
    var weight by remember(last?.id) { mutableStateOf(initialWeight(last)) }
    var reps by remember(last?.id) { mutableStateOf(if (last == null) target else initialReps(last)) }
    var seconds by remember(last?.id) { mutableStateOf(if (last == null) target else initialSeconds(last)) }
    var warmUp by remember(last?.id) { mutableStateOf(false) }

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
                    // What the routine asks for, for example "Target: 3 x 10"
                    if (item.targetSets != null && item.targetValue != null) {
                        val goal = if (item.logType == LogType.TIME) {
                            formatDuration(item.targetValue)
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

            if (item.lastTime.isNotEmpty()) {
                Text(
                    appString(R.string.last_time, item.lastTime.joinToString(" | ") { describeSet(it) }),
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
                when (item.logType) {
                    LogType.WEIGHT_REPS -> {
                        NumberField(appString(R.string.weight_unit_label, Units.weight.code), weight, step = weightStep, decimal = true) {
                            weight = it
                        }
                        NumberField(appString(R.string.reps), reps, step = 1.0, decimal = false) { reps = it }
                    }
                    LogType.REPS_ONLY ->
                        NumberField(appString(R.string.reps), reps, step = 1.0, decimal = false) { reps = it }
                    // Time is picked with two wheels (minutes and seconds), not typed
                    LogType.TIME ->
                        DurationPicker(seconds.toIntOrNull() ?: 0, { seconds = it.toString() })
                }
                Row {
                    Pill(appString(R.string.warm_up), warmUp, { warmUp = !warmUp })
                }
            }
        }

        // The one big button, always in the same place
        Column(
            modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            when {
                showFields -> AccentButton(
                    appString(R.string.finished_set),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                        if (planned != null && !warmUp) {
                            viewModel.completePlannedSet(planned.id, item.id, item.logType, weight, reps, seconds)
                        } else {
                            // `done` here means it is a set on top of a complete exercise
                            viewModel.addSet(item.id, item.logType, weight, reps, seconds, warmUp, extra = done)
                        }
                        // Back to the complete state: another extra set is one more tap
                        if (addingSet) onAddingSetChange(false)
                    },
                    icon = RiseIcons.Check,
                    modifier = Modifier.fillMaxWidth()
                )
                // The exercise is complete. More work is the first thing offered, and moving on
                // is right under it.
                else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AccentButton(
                        appString(R.string.one_more_set),
                        onClick = { onAddingSetChange(true) },
                        icon = RiseIcons.Plus,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (isLast) {
                        GhostButton(
                            appString(R.string.finish_workout),
                            onClick = onFinish,
                            icon = RiseIcons.Check,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        GhostButton(
                            appString(R.string.next_exercise),
                            onClick = { onNext?.invoke() },
                            icon = RiseIcons.ChevronRight,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextAction(appString(R.string.add_exercise), onClick = onAddExercise)
                // When the finish button is already shown under "One more set", this would only
                // repeat it. While the fields of an extra set are open it is the way out.
                if (showFields || !isLast) {
                    TextAction(appString(R.string.finish_workout), onClick = onFinish)
                }
            }
            // Wrong machine, or it is taken: another exercise takes its place and keeps the sets
            TextAction(appString(R.string.replace_exercise), onClick = onReplaceExercise)
        }
    }

    editing?.let { set ->
        EditSetDialog(
            set = set,
            logType = item.logType,
            weightStep = weightStep,
            onSave = { w, r, sec, warm ->
                // The editor closes only after the change was saved
                viewModel.updateSet(set.id, item.logType, w, r, sec, warm) { editing = null }
            },
            onDelete = {
                viewModel.deleteSet(set)
                editing = null
            },
            onDismiss = { editing = null }
        )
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

    val track = MaterialTheme.colorScheme.surfaceVariant
    val fill = MaterialTheme.colorScheme.primary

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
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(280.dp)) {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 16.dp.toPx()
                    val inset = stroke / 2
                    val arcSize = Size(size.width - stroke, size.height - stroke)
                    val topLeft = Offset(inset, inset)
                    drawArc(
                        color = track, startAngle = 0f, sweepAngle = 360f, useCenter = false,
                        topLeft = topLeft, size = arcSize, style = Stroke(stroke)
                    )
                    // Starts at the top and shrinks clockwise, like the timer of a clock
                    drawArc(
                        color = fill, startAngle = -90f, sweepAngle = 360f * fraction, useCenter = false,
                        topLeft = topLeft, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round)
                    )
                }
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
