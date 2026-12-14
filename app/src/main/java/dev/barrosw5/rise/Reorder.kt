package dev.barrosw5.rise

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

// Every list the user can put in order works the same way in the app: press the six dots on
// the left of a card and drag it. There are no up and down arrows. A screen reader gets "Move
// up" and "Move down" as actions of the handle instead, because it cannot drag.

// Six dots (two columns of three): "press here and drag". `modifier` carries the drag gesture.
// 44 dp tall and 32 dp wide, plus the card's padding around it, so it is easy to hit.
@Composable
fun DragHandle(modifier: Modifier = Modifier) {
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

// A column of cards that can be dragged into another order. `item` draws one card; the
// modifier it receives must go on the handle (the six dots), which starts the drag and holds
// the "Move up" / "Move down" actions for screen readers.
// `sameGroup` says whether two items may trade places (the favourite routines stay above the
// others); by default every item can go anywhere.
// While dragging, the order is kept here; it is handed to `onReorder` when the finger lifts
// (or right away, for a move made by a screen reader).
@Composable
fun <T> ReorderableColumn(
    items: List<T>,
    key: (T) -> Any,
    onReorder: (List<T>) -> Unit,
    // The space the parent puts between the cards (it is part of how far a card must travel)
    gap: Dp = 10.dp,
    sameGroup: (T, T) -> Boolean = { _, _ -> true },
    // The name of the item, for the screen reader actions ("Move Squat up")
    label: (T) -> String,
    // Told when a drag starts (true) and ends (false), for a parent that must stay still
    // meanwhile (a bottom sheet that would otherwise follow the finger)
    onDragging: (Boolean) -> Unit = {},
    item: @Composable (value: T, handle: Modifier) -> Unit
) {
    // The drag gesture below is set up once and keeps running while the list changes, so it
    // must read the newest list and callback, not the ones from when it started
    val savedList by rememberUpdatedState(items)
    val saveOrder by rememberUpdatedState(onReorder)
    val tellDragging by rememberUpdatedState(onDragging)
    // Starts again from the saved list every time a new one arrives
    var order by remember(items) { mutableStateOf(items) }
    var draggedKey by remember { mutableStateOf<Any?>(null) }
    // How far the dragged card is from the place it has in the list, in pixels
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val heights = remember { mutableStateMapOf<Any, Int>() }
    val gapPx = with(LocalDensity.current) { gap.toPx() }
    val haptic = LocalHapticFeedback.current

    fun finishDrag(save: Boolean) {
        draggedKey = null
        dragOffset = 0f
        tellDragging(false)
        if (!save) {
            // Cancelled: back to the order that is saved
            order = savedList
        } else if (order.map(key) != savedList.map(key)) {
            saveOrder(order)
        }
    }

    fun swap(a: Int, b: Int) {
        order = order.toMutableList().also { list ->
            val tmp = list[a]; list[a] = list[b]; list[b] = tmp
        }
    }

    // Trades places with the neighbours the dragged card has passed the middle of
    fun moveDragged(movedKey: Any) {
        var index = order.indexOfFirst { key(it) == movedKey }
        if (index < 0) return
        val moving = order[index]
        val mine = (heights[movedKey] ?: 0).toFloat()

        while (true) {
            val next = order.getOrNull(index + 1) ?: break
            if (!sameGroup(moving, next)) break
            val shift = (heights[key(next)] ?: 0) + gapPx
            if (dragOffset > (mine + (shift - gapPx)) / 2 + gapPx) {
                swap(index, index + 1)
                dragOffset -= shift
                index++
            } else break
        }
        while (true) {
            val previous = order.getOrNull(index - 1) ?: break
            if (!sameGroup(moving, previous)) break
            val shift = (heights[key(previous)] ?: 0) + gapPx
            if (dragOffset < -((mine + (shift - gapPx)) / 2 + gapPx)) {
                swap(index, index - 1)
                dragOffset += shift
                index--
            } else break
        }

        // The card cannot be pulled out of its group (or past either end)
        val after = order.getOrNull(index + 1)
        val before = order.getOrNull(index - 1)
        if (after == null || !sameGroup(moving, after)) dragOffset = dragOffset.coerceAtMost(0f)
        if (before == null || !sameGroup(moving, before)) dragOffset = dragOffset.coerceAtLeast(0f)
    }

    // One step up or down, for a screen reader. False when there is no place to go.
    fun moveByOne(value: T, up: Boolean): Boolean {
        val index = order.indexOfFirst { key(it) == key(value) }
        val target = if (up) index - 1 else index + 1
        val other = order.getOrNull(target) ?: return false
        if (index < 0 || !sameGroup(value, other)) return false
        swap(index, target)
        saveOrder(order)
        return true
    }

    order.forEach { value ->
        // `key` keeps each card's identity when the order changes
        key(key(value)) {
            val itemKey = key(value)
            val dragging = draggedKey == itemKey
            // The handle has its own name, so a screen reader can stop on it even when the card
            // itself is not a button, and offer the two moves
            val handleLabel = appString(R.string.move_named, label(value))
            val moveUpLabel = appString(R.string.move_up_named, label(value))
            val moveDownLabel = appString(R.string.move_down_named, label(value))
            Box(
                modifier = Modifier
                    .onSizeChanged { heights[itemKey] = it.height }
                    .zIndex(if (dragging) 1f else 0f)
                    .graphicsLayer {
                        translationY = if (dragging) dragOffset else 0f
                        // A small lift, so you see which card you are holding
                        scaleX = if (dragging) 1.03f else 1f
                        scaleY = if (dragging) 1.03f else 1f
                    }
            ) {
                item(
                    value,
                    Modifier
                        .semantics {
                            contentDescription = handleLabel
                            customActions = listOf(
                                CustomAccessibilityAction(moveUpLabel) { moveByOne(value, up = true) },
                                CustomAccessibilityAction(moveDownLabel) { moveByOne(value, up = false) }
                            )
                        }
                        .pointerInput(itemKey) {
                            detectDragGestures(
                                onDragStart = {
                                    draggedKey = itemKey
                                    dragOffset = 0f
                                    tellDragging(true)
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragOffset += amount.y
                                    moveDragged(itemKey)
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
