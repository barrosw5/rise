package dev.barrosw5.rise

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import uniffi.rise_core.ExerciseProgress
import uniffi.rise_core.LogType
import uniffi.rise_core.PerformedSet
import uniffi.rise_core.ProgressionSuggestion
import uniffi.rise_core.SessionSummary
import uniffi.rise_core.SuggestionKind
import uniffi.rise_core.recordTimeline
import java.text.DateFormat
import java.util.Date

// The rep range of the double progression for an exercise that has no range of its own
const val DEFAULT_REP_MIN = 8
const val DEFAULT_REP_MAX = 12

// The rep range and weight step in use for one exercise. `custom` = chosen by the user.
// `step` is in the unit in use (kg or lb)
data class RepRange(val repMin: Int, val repMax: Int, val step: Double, val custom: Boolean)

// "Your progress" on the exercise page: the suggestion, the records, a chart and the history.
// Every number comes from Rust; this file only lays them out.
@Composable
fun ExerciseProgressSection(
    progress: ExerciseProgress,
    suggestion: ProgressionSuggestion?,
    logType: LogType,
    range: RepRange,
    onSaveRange: (Int, Int, Double) -> Unit,
    onResetRange: () -> Unit,
    exerciseName: String,
    perSide: Boolean,
    bothWays: Boolean,
    onDeleteHistory: () -> Unit
) {
    SectionHeader(appString(R.string.progress_title))
    if (progress.sessions.isEmpty()) {
        EmptyNote(appString(R.string.progress_empty))
        // The range can be chosen before the first workout
        if (logType == LogType.WEIGHT_REPS) RepRangePanel(range, onSaveRange, onResetRange)
        return
    }

    suggestion?.let { SuggestionPanel(it) }
    if (logType == LogType.WEIGHT_REPS) RepRangePanel(range, onSaveRange, onResetRange)

    RecordTiles(progress, logType)

    // The trend needs at least two workouts. Sessions come newest first; a chart reads oldest first.
    val trend = progress.sessions.reversed().mapNotNull { trendValue(it, logType) }
    if (trend.size >= 2) {
        Panel {
            Text(
                appString(trendLabel(logType), Units.weight.code),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LineChart(trend.takeLast(20))
            ChartRange(trend.takeLast(20), trendUnit(logType))
        }
    }

    // The best result so far, workout by workout (the rule is in Rust: `record_timeline`)
    val timeline = remember(progress, logType) { recordTimeline(progress.sessions, logType) }
    if (timeline.size >= 2) {
        val values = timeline.map {
            if (logType == LogType.WEIGHT_REPS) gramsToUnit(it.bestSoFar.toDouble()).toFloat()
            else it.bestSoFar.toFloat()
        }
        Panel {
            Text(
                appString(R.string.record_chart_title),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            RecordChart(values, timeline.map { it.isNewRecord })
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    appString(R.string.record_chart_count, timeline.count { it.isNewRecord }),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    appString(R.string.record_chart_best, formatNumber(values.last().toDouble()) + trendUnit(logType)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    SectionHeader(appString(R.string.progress_history))
    Panel {
        progress.sessions.take(6).forEachIndexed { index, session ->
            if (index > 0) Hairline()
            SessionRow(session)
        }
    }

    // For numbers logged wrong: asks first, because it cannot be undone
    var confirmDelete by remember { mutableStateOf(false) }
    TextAction(appString(R.string.delete_history), onClick = { confirmDelete = true }, danger = true)
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(appString(R.string.delete_history_title, exerciseName)) },
            text = {
                Text(
                    appString(
                        // Only talk about a way when the exercise was done in both
                        when {
                            !bothWays -> R.string.delete_history_text
                            perSide -> R.string.delete_history_per_side
                            else -> R.string.delete_history_together
                        },
                        exerciseName
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDeleteHistory()
                }) { Text(appString(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(appString(R.string.cancel)) } }
        )
    }
}

// "8 to 12 reps, step 2.5 kg" (or lb) with a small editor behind "Edit"
@Composable
private fun RepRangePanel(
    range: RepRange,
    onSave: (Int, Int, Double) -> Unit,
    onReset: () -> Unit
) {
    var open by remember { mutableStateOf(false) }
    // The fields are texts, so half-typed numbers are allowed; they restart when the range changes
    var min by remember(range) { mutableStateOf(range.repMin.toString()) }
    var max by remember(range) { mutableStateOf(range.repMax.toString()) }
    var step by remember(range) { mutableStateOf(formatNumber(range.step)) }

    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    appString(R.string.range_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    appString(
                        R.string.range_summary,
                        range.repMin, range.repMax, formatNumber(range.step), Units.weight.code
                    ),
                    style = MaterialTheme.typography.titleSmall
                )
            }
            TextAction(
                appString(if (open) R.string.range_close else R.string.range_edit),
                onClick = { open = !open }
            )
        }
        if (open) {
            NumberField(appString(R.string.range_min), min, step = 1.0, decimal = false) { min = it }
            NumberField(appString(R.string.range_max), max, step = 1.0, decimal = false) { max = it }
            NumberField(appString(R.string.range_step, Units.weight.code), step, step = 0.5, decimal = true) { step = it }

            val minValue = min.trim().toIntOrNull()
            val maxValue = max.trim().toIntOrNull()
            val stepValue = step.trim().replace(',', '.').toDoubleOrNull()
            // The same limits Rust checks: 1 to 100 reps, minimum not above the maximum
            val valid = minValue != null && maxValue != null && stepValue != null &&
                minValue >= 1 && minValue <= maxValue && maxValue <= 100 &&
                stepValue > 0 && stepValue <= 100
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AccentButton(
                    appString(R.string.range_save),
                    onClick = {
                        if (minValue != null && maxValue != null && stepValue != null) {
                            onSave(minValue, maxValue, stepValue)
                            open = false
                        }
                    },
                    enabled = valid,
                    modifier = Modifier.weight(1f)
                )
                if (range.custom) {
                    TextAction(appString(R.string.range_reset), onClick = {
                        onReset()
                        open = false
                    })
                }
            }
        }
    }
}

@Composable
private fun SuggestionPanel(s: ProgressionSuggestion) {
    val next = appString(R.string.suggestion_next, formatWeight(s.weightGrams), s.targetReps.toInt())
    val why = when (s.kind) {
        SuggestionKind.ADD_WEIGHT -> appString(
            R.string.suggestion_why_add_weight,
            s.lastSets.toInt(), formatWeight(s.lastWeightGrams), s.repMax.toInt()
        )
        SuggestionKind.ADD_REPS -> appString(
            R.string.suggestion_why_add_reps,
            s.lastMinReps.toInt(), s.repMax.toInt()
        )
        SuggestionKind.REPEAT -> appString(
            R.string.suggestion_why_repeat,
            s.lastMinReps.toInt(), s.repMin.toInt()
        )
    }
    Panel(highlighted = true) {
        Text(
            appString(R.string.suggestion_title),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
        )
        Text(next, style = MaterialTheme.typography.titleLarge)
        Text(why, style = MaterialTheme.typography.bodyMedium)
        Text(
            appString(R.string.suggestion_note, s.repMin.toInt(), s.repMax.toInt()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// Two tiles with the records that make sense for how the exercise is logged
@Composable
private fun RecordTiles(progress: ExerciseProgress, logType: LogType) {
    val r = progress.records
    val tiles: List<Pair<String, String>> = when (logType.recordKind) {
        LogType.WEIGHT_REPS -> listOf(
            appString(R.string.record_heaviest) to (r.heaviest?.let { formatWeight(it.value) } ?: "-"),
            appString(R.string.record_1rm) to (r.bestEstimated1rm?.let { formatWeight(it.value) } ?: "-")
        )
        LogType.REPS_ONLY -> listOf(
            appString(R.string.record_reps) to (r.mostReps?.value?.toString() ?: "-"),
            appString(R.string.progress_workouts) to progress.sessions.size.toString()
        )
        else -> listOf(
            appString(R.string.record_longest) to (r.longest?.let { formatDuration(it.value.toInt()) } ?: "-"),
            appString(R.string.progress_workouts) to progress.sessions.size.toString()
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.forEachIndexed { index, (label, value) ->
            StatTile(label, value, Modifier.weight(1f), accent = index == 0)
        }
    }

    // "Best reps at each weight", the rep PRs
    if (logType.recordKind == LogType.WEIGHT_REPS && r.repsAtWeight.isNotEmpty()) {
        Panel {
            Text(
                appString(R.string.record_reps_at_weight),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            r.repsAtWeight.take(6).forEach { entry ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(formatWeight(entry.weightGrams), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Text(
                        appString(R.string.record_reps_value, entry.reps.toInt()),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "  " + shortDateOf(entry.achievedAt),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

// One workout: the date, then the sets ("60×12 · 60×10"). Warm-ups are faded.
@Composable
private fun SessionRow(session: SessionSummary) {
    val faded = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            shortDateOf(session.performedAt),
            style = MaterialTheme.typography.labelMedium,
            color = faded
        )
        Text(
            buildAnnotatedString {
                session.sets.forEachIndexed { index, set ->
                    if (index > 0) append("  ·  ")
                    if (set.warmUp) {
                        withStyle(SpanStyle(color = faded)) { append(setText(set)) }
                    } else {
                        append(setText(set))
                    }
                }
            },
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

private fun setText(set: PerformedSet): String {
    val weight = set.weightGrams?.takeIf { it > 0u }
    val reps = set.reps
    val seconds = set.durationSeconds
    return when {
        weight != null && reps != null -> weightFieldText(weight) + "×" + reps
        reps != null -> reps.toString()
        seconds != null -> formatDuration(seconds.toInt())
        else -> "-"
    }
}

// The number the chart follows for each workout
private fun trendValue(session: SessionSummary, logType: LogType): Float? = when (logType.recordKind) {
    LogType.WEIGHT_REPS ->
        (session.bestEstimated1rmGrams ?: session.topWeightGrams)?.let { gramsToUnit(it.toDouble()).toFloat() }
    LogType.REPS_ONLY -> session.totalReps.toFloat().takeIf { it > 0f }
    else -> session.bestSeconds?.toFloat()
}

// The unit written after the numbers under the chart
private fun trendUnit(logType: LogType): String = when (logType.recordKind) {
    LogType.WEIGHT_REPS -> " " + Units.weight.code
    LogType.REPS_ONLY -> ""
    else -> " s"
}

private fun trendLabel(logType: LogType): Int = when (logType.recordKind) {
    LogType.WEIGHT_REPS -> R.string.trend_1rm
    LogType.REPS_ONLY -> R.string.trend_reps
    else -> R.string.trend_time
}

// Unix seconds -> a short date in the phone's language and time zone
fun shortDateOf(epochSeconds: Long): String =
    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(epochSeconds * 1000))
