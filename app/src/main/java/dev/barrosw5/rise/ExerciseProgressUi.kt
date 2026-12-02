package dev.barrosw5.rise

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import java.text.DateFormat
import java.util.Date

// The rep range used by the double progression until each exercise can have its own
const val DEFAULT_REP_MIN = 8
const val DEFAULT_REP_MAX = 12

// "Your progress" on the exercise page: the suggestion, the records, a chart and the history.
// Every number comes from Rust; this file only lays them out.
@Composable
fun ExerciseProgressSection(
    progress: ExerciseProgress,
    suggestion: ProgressionSuggestion?,
    logType: LogType
) {
    SectionHeader(appString(R.string.progress_title))
    if (progress.sessions.isEmpty()) {
        EmptyNote(appString(R.string.progress_empty))
        return
    }

    suggestion?.let { SuggestionPanel(it) }

    RecordTiles(progress, logType)

    // The trend needs at least two workouts. Sessions come newest first; a chart reads oldest first.
    val trend = progress.sessions.reversed().mapNotNull { trendValue(it, logType) }
    if (trend.size >= 2) {
        Panel {
            Text(
                appString(trendLabel(logType)),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LineChart(trend.takeLast(20))
        }
    }

    SectionHeader(appString(R.string.progress_history))
    Panel {
        progress.sessions.take(6).forEachIndexed { index, session ->
            if (index > 0) Hairline()
            SessionRow(session)
        }
    }
}

@Composable
private fun SuggestionPanel(s: ProgressionSuggestion) {
    val next = appString(R.string.suggestion_next, formatKgGrams(s.weightGrams), s.targetReps.toInt())
    val why = when (s.kind) {
        SuggestionKind.ADD_WEIGHT -> appString(
            R.string.suggestion_why_add_weight,
            s.lastSets.toInt(), formatKgGrams(s.lastWeightGrams), s.repMax.toInt()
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
    val tiles: List<Pair<String, String>> = when (logType) {
        LogType.WEIGHT_REPS -> listOf(
            appString(R.string.record_heaviest) to (r.heaviest?.let { formatKgGrams(it.value) } ?: "-"),
            appString(R.string.record_1rm) to (r.bestEstimated1rm?.let { formatKgGrams(it.value) } ?: "-")
        )
        LogType.REPS_ONLY -> listOf(
            appString(R.string.record_reps) to (r.mostReps?.value?.toString() ?: "-"),
            appString(R.string.progress_workouts) to progress.sessions.size.toString()
        )
        LogType.TIME -> listOf(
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
    if (logType == LogType.WEIGHT_REPS && r.repsAtWeight.isNotEmpty()) {
        Panel {
            Text(
                appString(R.string.record_reps_at_weight),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            r.repsAtWeight.take(6).forEach { entry ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(formatKgGrams(entry.weightGrams), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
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
        weight != null && reps != null -> formatNumber(weight.toDouble() / 1000) + "×" + reps
        reps != null -> reps.toString()
        seconds != null -> formatDuration(seconds.toInt())
        else -> "-"
    }
}

// The number the chart follows for each workout
private fun trendValue(session: SessionSummary, logType: LogType): Float? = when (logType) {
    LogType.WEIGHT_REPS ->
        (session.bestEstimated1rmGrams ?: session.topWeightGrams)?.let { it.toFloat() / 1000f }
    LogType.REPS_ONLY -> session.totalReps.toFloat().takeIf { it > 0f }
    LogType.TIME -> session.bestSeconds?.toFloat()
}

private fun trendLabel(logType: LogType): Int = when (logType) {
    LogType.WEIGHT_REPS -> R.string.trend_1rm
    LogType.REPS_ONLY -> R.string.trend_reps
    LogType.TIME -> R.string.trend_time
}

// Unix seconds -> a short date in the phone's language and time zone
fun shortDateOf(epochSeconds: Long): String =
    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(epochSeconds * 1000))
