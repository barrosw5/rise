package dev.barrosw5.rise

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import uniffi.rise_core.Muscle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// The whole workout on one sheet, used to jump between exercises and to change their order:
// every exercise with how many sets are done and what was logged, the one you are on
// highlighted. Tap a card to go to it; drag it by its six dots to move it (like the routines).
// It only reads the workout (the same state the exercise pages use), so the numbers are always
// the live ones.
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun WorkoutOverviewSheet(
    workoutName: String,
    exercises: List<WorkoutExerciseItem>,
    // Position of the exercise that is open
    current: Int,
    // The exercises in their new order, after one was dropped in another place
    onReorder: (List<WorkoutExerciseItem>) -> Unit,
    // Called with the position of the exercise that was tapped
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    // While a card is held, the sheet must not follow the finger down and close
    var dragging by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // Open all the way at once: this is a list to scan, not a peek
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetGesturesEnabled = !dragging,
        containerColor = colors.background,
        contentColor = colors.onBackground
    ) {
        Column(modifier = Modifier.padding(horizontal = ScreenPadding)) {
            Text(
                workoutName,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                appString(R.string.overview_done_count, exercises.count { it.isDone() }, exercises.size),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(12.dp))

        // A plain scrolling column (not a lazy list): the drag measures every card, and a
        // workout has few exercises. It opens with the one you are on in view (one above it,
        // so you see where you are).
        val inView = remember { BringIntoViewRequester() }
        val firstShown = exercises.getOrNull((current - 1).coerceAtLeast(0))?.id
        LaunchedEffect(Unit) { inView.bringIntoView() }
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(start = ScreenPadding, end = ScreenPadding, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ReorderableColumn(
                items = exercises,
                key = { it.id },
                onReorder = onReorder,
                gap = 8.dp,
                label = { it.name },
                onDragging = { dragging = it }
            ) { item, handle ->
                val position = exercises.indexOfFirst { it.id == item.id }
                // The main muscle, marked when it is the same as the exercise just before it
                val previousMuscle = exercises.getOrNull(position - 1)?.primaryMuscle
                OverviewRow(
                    item,
                    handle = handle,
                    isCurrent = position == current,
                    sameMuscleAsPrevious = item.primaryMuscle != null && item.primaryMuscle == previousMuscle,
                    onClick = { onPick(position) },
                    modifier = if (item.id == firstShown) Modifier.bringIntoViewRequester(inView) else Modifier
                )
            }
        }
    }
}

// One exercise: the handle to drag it, picture, name, main muscle, "2 of 3 sets" and the sets
// that were logged
@Composable
private fun OverviewRow(
    item: WorkoutExerciseItem,
    handle: Modifier,
    isCurrent: Boolean,
    sameMuscleAsPrevious: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val done = item.isDone()
    val logged = item.sets.filter { it.confirmed }
    Panel(modifier = modifier, onClick = onClick, highlighted = isCurrent, padding = 12.dp) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DragHandle(handle)
            ExerciseThumb(item.imagePath, size = 48.dp)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    item.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                item.primaryMuscle?.let { MuscleLine(it, sameMuscleAsPrevious) }
                Text(
                    overviewProgress(item),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (done) colors.primary else colors.onSurfaceVariant
                )
                if (logged.isNotEmpty()) {
                    Text(
                        logged.joinToString("  ·  ") { describeSet(it) },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            // The text already says "3 of 3 sets", so the check is only a second signal
            if (done) {
                Icon(
                    RiseIcons.Check,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

// The main muscle of an exercise. When it is the same as the one of the exercise before, it
// says so in words (not only in colour) and takes the warning colour: two in a row tire the
// same muscle, which the user may want to avoid by changing the order.
@Composable
fun MuscleLine(muscle: Muscle, sameAsPrevious: Boolean) {
    val colors = MaterialTheme.colorScheme
    Text(
        if (sameAsPrevious) appString(R.string.same_muscle_as_before, muscle.pretty()) else muscle.pretty(),
        style = MaterialTheme.typography.labelMedium,
        color = if (sameAsPrevious) colors.error else colors.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

// "2 of 3 sets" when the exercise has a plan, "2 sets" when it is free, "Not started" otherwise
private fun overviewProgress(item: WorkoutExerciseItem): String {
    val total = item.totalSets()
    val doneCount = item.doneCount()
    return when {
        total != null -> appPlural(R.plurals.overview_sets_of, total, doneCount, total)
        doneCount > 0 -> setCountText(doneCount)
        else -> appString(R.string.overview_not_started)
    }
}
