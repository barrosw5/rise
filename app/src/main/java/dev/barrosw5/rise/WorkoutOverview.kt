package dev.barrosw5.rise

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import uniffi.rise_core.Muscle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// The whole workout on one sheet, used to jump between exercises: every exercise with how
// many sets are done and what was logged, the one you are on highlighted. It only reads the
// workout (the same state the exercise pages use), so the numbers are always the live ones.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutOverviewSheet(
    workoutName: String,
    exercises: List<WorkoutExerciseItem>,
    // Position of the exercise that is open
    current: Int,
    // Moves the exercise with this entry id one place up (true) or down
    onMove: (Long, Boolean) -> Unit,
    // Called with the position of the exercise that was tapped
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    // While reordering, each row has up and down arrows and a tap no longer jumps to it. A mode
    // with buttons instead of dragging: a drag inside a bottom sheet fights the sheet's own
    // drag-to-close, and arrows are also easier with a screen reader.
    var reordering by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // Open all the way at once: this is a list to scan, not a peek
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.background,
        contentColor = colors.onBackground
    ) {
        Row(
            modifier = Modifier.padding(horizontal = ScreenPadding),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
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
            if (exercises.size > 1) {
                TextAction(
                    appString(if (reordering) R.string.reorder_done else R.string.reorder),
                    onClick = { reordering = !reordering }
                )
            }
        }
        Spacer(Modifier.height(12.dp))

        // Opens with the exercise you are on in view (one above it, so you see where you are)
        val listState = rememberLazyListState(
            initialFirstVisibleItemIndex = (current - 1).coerceAtLeast(0)
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f, fill = false),
            contentPadding = PaddingValues(
                start = ScreenPadding, end = ScreenPadding, bottom = 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(exercises, key = { _, item -> item.id }) { position, item ->
                // The main muscle, marked when it is the same as the exercise just before it
                val previousMuscle = exercises.getOrNull(position - 1)?.primaryMuscle
                Row(
                    // Rows slide to their new place instead of jumping
                    modifier = Modifier.animateItem(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.weight(1f)) {
                        OverviewRow(
                            item,
                            isCurrent = position == current,
                            sameMuscleAsPrevious = item.primaryMuscle != null && item.primaryMuscle == previousMuscle,
                            onClick = if (reordering) null else ({ onPick(position) })
                        )
                    }
                    if (reordering) {
                        Column {
                            IconAction(
                                RiseIcons.ChevronUp, appString(R.string.move_up_named, item.name),
                                onClick = { onMove(item.id, true) },
                                enabled = position > 0
                            )
                            IconAction(
                                RiseIcons.ChevronDown, appString(R.string.move_down_named, item.name),
                                onClick = { onMove(item.id, false) },
                                enabled = position < exercises.lastIndex
                            )
                        }
                    }
                }
            }
        }
    }
}

// One exercise: picture, name, main muscle, "2 of 3 sets" and the sets that were logged.
// `onClick` is null while reordering.
@Composable
private fun OverviewRow(
    item: WorkoutExerciseItem,
    isCurrent: Boolean,
    sameMuscleAsPrevious: Boolean,
    onClick: (() -> Unit)?
) {
    val colors = MaterialTheme.colorScheme
    val done = item.isDone()
    val logged = item.sets.filter { it.confirmed }
    Panel(onClick = onClick, highlighted = isCurrent, padding = 12.dp) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ExerciseThumb(item.imagePath, size = 48.dp)
            Column(
                modifier = Modifier.weight(1f),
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
