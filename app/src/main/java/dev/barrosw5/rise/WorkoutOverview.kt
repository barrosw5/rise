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
import androidx.compose.runtime.Composable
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
    // Called with the position of the exercise that was tapped
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // Open all the way at once: this is a list to scan, not a peek
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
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
                OverviewRow(item, isCurrent = position == current, onClick = { onPick(position) })
            }
        }
    }
}

// One exercise: picture, name, "2 of 3 sets" and the sets that were logged
@Composable
private fun OverviewRow(item: WorkoutExerciseItem, isCurrent: Boolean, onClick: () -> Unit) {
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
