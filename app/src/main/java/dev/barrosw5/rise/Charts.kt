package dev.barrosw5.rise

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Small charts drawn by hand on a Canvas: no chart library, so they look like the rest of
// Rise (greys and one accent) and we know exactly what each line means.

// 0 -> 1 every time `values` change (and when the chart first appears), for charts that draw
// themselves in. It is an Animatable, and each chart reads `.value` only inside its Canvas, so
// every frame redraws the chart without composing anything again.
@Composable
private fun rememberDrawIn(values: List<Float>): Animatable<Float, *> {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(values) {
        progress.snapTo(0f)
        progress.animateTo(1f, Motion.long())
    }
    return progress
}

// Vertical bars, one per value, oldest on the left. The last bar (this week) is in the full
// accent; the others are softer. A zero is a small grey tick, so an empty week is still seen.
@Composable
fun BarChart(values: List<Float>, modifier: Modifier = Modifier, height: Dp = 120.dp) {
    val accent = MaterialTheme.colorScheme.primary
    val empty = MaterialTheme.colorScheme.outline
    // The bars grow up from the bottom
    val progress = rememberDrawIn(values)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        if (values.isEmpty()) return@Canvas
        val max = values.max().coerceAtLeast(1f)
        val slot = size.width / values.size
        val barWidth = (slot * 0.62f).coerceAtMost(28.dp.toPx())
        val radius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        values.forEachIndexed { index, value ->
            val left = index * slot + (slot - barWidth) / 2
            if (value <= 0f) {
                val tick = 3.dp.toPx()
                drawRoundRect(
                    color = empty,
                    topLeft = Offset(left, size.height - tick),
                    size = Size(barWidth, tick),
                    cornerRadius = radius
                )
            } else {
                val barHeight = (value / max) * size.height * progress.value
                drawRoundRect(
                    color = if (index == values.lastIndex) accent else accent.copy(alpha = 0.45f),
                    topLeft = Offset(left, size.height - barHeight),
                    size = Size(barWidth, barHeight),
                    cornerRadius = radius
                )
            }
        }
    }
}

// A line through the values, oldest on the left, with a faint area under it and a dot on the
// last value. The scale starts a bit under the smallest value, so small changes are visible.
@Composable
fun LineChart(values: List<Float>, modifier: Modifier = Modifier, height: Dp = 130.dp) {
    val accent = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outline
    // The line is drawn from left to right
    val progress = rememberDrawIn(values)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        if (values.size < 2) return@Canvas
        val padding = 6.dp.toPx()
        val min = values.min()
        val max = values.max()
        // With all values equal, draw a flat line in the middle
        val span = (max - min).takeIf { it > 0f } ?: 1f
        val low = if (max > min) min - span * 0.1f else min - 0.5f
        val high = if (max > min) max + span * 0.1f else max + 0.5f
        val stepX = (size.width - 2 * padding) / (values.size - 1)
        fun x(i: Int) = padding + i * stepX
        fun y(v: Float) = padding + (1f - (v - low) / (high - low)) * (size.height - 2 * padding)

        // Three faint guide lines
        for (k in 0..2) {
            val gy = padding + k * (size.height - 2 * padding) / 2
            drawLine(grid, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1.dp.toPx())
        }

        val line = Path().apply {
            moveTo(x(0), y(values[0]))
            values.indices.drop(1).forEach { lineTo(x(it), y(values[it])) }
        }
        val area = Path().apply {
            addPath(line)
            lineTo(x(values.lastIndex), size.height)
            lineTo(x(0), size.height)
            close()
        }
        // Only the part of the chart to the left of `progress` is shown
        clipRect(right = size.width * progress.value) {
            drawPath(area, color = accent.copy(alpha = 0.12f))
            drawPath(
                line,
                color = accent,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawCircle(accent, radius = 4.5.dp.toPx(), center = Offset(x(values.lastIndex), y(values.last())))
        }
    }
}

// The best result so far, workout by workout, oldest on the left. It is a stepped line because
// the best never goes down: it stays flat until a workout beats it. A dot marks each workout
// that broke the record (`isRecord`); the first workout and the latest one are always marked.
@Composable
fun RecordChart(
    values: List<Float>,
    isRecord: List<Boolean>,
    modifier: Modifier = Modifier,
    height: Dp = 130.dp
) {
    val accent = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outline
    val surface = MaterialTheme.colorScheme.surface
    val progress = rememberDrawIn(values)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        if (values.size < 2) return@Canvas
        val padding = 8.dp.toPx()
        val min = values.min()
        val max = values.max()
        val span = (max - min).takeIf { it > 0f } ?: 1f
        val low = if (max > min) min - span * 0.1f else min - 0.5f
        val high = if (max > min) max + span * 0.1f else max + 0.5f
        val stepX = (size.width - 2 * padding) / (values.size - 1)
        fun x(i: Int) = padding + i * stepX
        fun y(v: Float) = padding + (1f - (v - low) / (high - low)) * (size.height - 2 * padding)

        for (k in 0..2) {
            val gy = padding + k * (size.height - 2 * padding) / 2
            drawLine(grid, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1.dp.toPx())
        }

        // Flat to the next workout, then straight up or down to its value
        val line = Path().apply {
            moveTo(x(0), y(values[0]))
            for (i in 1 until values.size) {
                lineTo(x(i), y(values[i - 1]))
                lineTo(x(i), y(values[i]))
            }
        }
        clipRect(right = size.width * progress.value) {
            drawPath(
                line,
                color = accent,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            values.indices.forEach { i ->
                val center = Offset(x(i), y(values[i]))
                when {
                    // The latest workout: a bigger dot, so you see where you are now
                    i == values.lastIndex -> drawCircle(accent, radius = 5.5.dp.toPx(), center = center)
                    isRecord[i] -> drawCircle(accent, radius = 4.dp.toPx(), center = center)
                    // The first workout is only a starting point: an empty dot
                    i == 0 -> {
                        drawCircle(accent, radius = 4.dp.toPx(), center = center)
                        drawCircle(surface, radius = 2.2.dp.toPx(), center = center)
                    }
                }
            }
        }
    }
}

// The lowest and the highest value of a chart, written under it ("Low 70 kg   High 75 kg")
@Composable
fun ChartRange(values: List<Float>, unit: String, modifier: Modifier = Modifier) {
    if (values.size < 2) return
    val style = MaterialTheme.typography.labelSmall
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier = modifier.fillMaxWidth()) {
        Text(
            appString(R.string.chart_low, formatNumber(values.min().toDouble()) + unit),
            style = style,
            color = color,
            modifier = Modifier.weight(1f)
        )
        Text(
            appString(R.string.chart_high, formatNumber(values.max().toDouble()) + unit),
            style = style,
            color = color
        )
    }
}

// The training calendar: one column per week (Monday on top), one square per day.
// A trained day is filled with the accent; today has a frame; future days are not drawn.
@Composable
fun CalendarGrid(
    activeDays: Set<Long>,
    firstWeekStart: Long,
    weeks: Int,
    today: Long,
    modifier: Modifier = Modifier
) {
    val accent = MaterialTheme.colorScheme.primary
    val emptyCell = MaterialTheme.colorScheme.surfaceVariant
    val frame = MaterialTheme.colorScheme.onSurface
    val gapDp = 4.dp
    val maxCellDp = 22.dp
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(maxCellDp * 7 + gapDp * 6)
    ) {
        if (weeks <= 0) return@Canvas
        val gap = gapDp.toPx()
        val cell = ((size.width - gap * (weeks - 1)) / weeks)
            .coerceAtMost(maxCellDp.toPx())
            .coerceAtMost((size.height - gap * 6) / 7)
        // Right-aligned, so this week is always at the right edge
        val left = size.width - (weeks * cell + (weeks - 1) * gap)
        val radius = CornerRadius(cell * 0.22f, cell * 0.22f)
        for (w in 0 until weeks) {
            for (d in 0 until 7) {
                val day = firstWeekStart + w * 7 + d
                if (day > today) continue
                val topLeft = Offset(left + w * (cell + gap), d * (cell + gap))
                drawRoundRect(
                    color = if (day in activeDays) accent else emptyCell,
                    topLeft = topLeft,
                    size = Size(cell, cell),
                    cornerRadius = radius
                )
                if (day == today) {
                    drawRoundRect(
                        color = frame,
                        topLeft = topLeft,
                        size = Size(cell, cell),
                        cornerRadius = radius,
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }
            }
        }
    }
}
