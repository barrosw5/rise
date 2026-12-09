package dev.barrosw5.rise

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.filter

private val ItemHeight = 44.dp

// A vertical "carousel" that snaps to one number at a time. The number in the middle,
// inside the highlighted band, is the chosen one.
@Composable
fun WheelPicker(
    value: Int,
    range: IntRange,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    format: (Int) -> String = { it.toString() }
) {
    val count = range.last - range.first + 1
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = (value - range.first).coerceIn(0, count - 1)
    )

    // The chosen index is the row closest to the top: with the padding below,
    // that row is the one in the middle of the wheel.
    fun chosenIndex(): Int = listState.firstVisibleItemIndex +
        if (listState.firstVisibleItemScrollOffset > listState.layoutInfo.visibleItemsInfo
                .firstOrNull()?.size?.div(2) ?: Int.MAX_VALUE
        ) 1 else 0

    // Tell the caller only when the wheel has stopped, not on every pixel
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .filter { !it }
            .collect {
                val chosen = (range.first + chosenIndex()).coerceIn(range)
                if (chosen != value) onValueChange(chosen)
            }
    }

    // If the value changes from outside (for example a reset), move the wheel there
    LaunchedEffect(value) {
        val target = (value - range.first).coerceIn(0, count - 1)
        if (target != chosenIndex() && !listState.isScrollInProgress) {
            listState.scrollToItem(target)
        }
    }

    Box(modifier = modifier.height(ItemHeight * 3), contentAlignment = Alignment.Center) {
        // The band that marks the chosen row
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(ItemHeight)
                .background(
                    MaterialTheme.colorScheme.primaryContainer,
                    RoundedCornerShape(10.dp)
                )
        )
        LazyColumn(
            state = listState,
            flingBehavior = rememberSnapFlingBehavior(listState),
            // One empty row above and below, so the first and last numbers can reach the middle
            contentPadding = PaddingValues(vertical = ItemHeight),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth()
        ) {
            items(count) { index ->
                Box(
                    modifier = Modifier
                        .height(ItemHeight)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        format(range.first + index),
                        style = MaterialTheme.typography.headlineSmall
                    )
                }
            }
        }
    }
}

// Two wheels, minutes and seconds, for a duration kept as a number of seconds
@Composable
fun DurationPicker(
    totalSeconds: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    maxMinutes: Int = 59,
    // Narrower wheels fit inside the ring of the set timer
    wheelWidth: Dp = 88.dp
) {
    val minutes = (totalSeconds / 60).coerceIn(0, maxMinutes)
    val seconds = totalSeconds % 60

    // Centered in the card, whatever its width
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("min", style = MaterialTheme.typography.labelMedium)
            WheelPicker(
                value = minutes,
                range = 0..maxMinutes,
                onValueChange = { onChange(it * 60 + seconds) },
                modifier = Modifier.width(wheelWidth)
            )
        }
        Text(":", style = MaterialTheme.typography.headlineMedium)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("s", style = MaterialTheme.typography.labelMedium)
            WheelPicker(
                value = seconds,
                range = 0..59,
                onValueChange = { onChange(minutes * 60 + it) },
                modifier = Modifier.width(wheelWidth),
                // 05 instead of 5, like a clock
                format = { "%02d".format(it) }
            )
        }
    }
}
