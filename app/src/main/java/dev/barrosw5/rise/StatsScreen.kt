package dev.barrosw5.rise

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import uniffi.rise_core.BodyWeightEntry
import uniffi.rise_core.LogType
import uniffi.rise_core.StatsOverview
import uniffi.rise_core.StoreException
import uniffi.rise_core.TopLift
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone

// ---------------------------------------------------------------------------
// State
// ---------------------------------------------------------------------------

// The periods the user can look at. `days` = null means "since the first workout".
enum class StatsPeriod(val days: Int?, @param:StringRes val label: Int) {
    WEEKS_4(28, R.string.stats_period_4w),
    MONTHS_3(91, R.string.stats_period_3m),
    YEAR(365, R.string.stats_period_year),
    ALL(null, R.string.stats_period_all)
}

// What Rust computed, plus the body weights and "today" to place things in time
data class StatsData(
    val overview: StatsOverview,
    val weights: List<BodyWeightEntry>,
    val todayDay: Long,
    val since: Long
)

sealed interface StatsUiState {
    data object Loading : StatsUiState
    data class Ready(val period: StatsPeriod, val data: StatsData) : StatsUiState
    data class Error(val message: String) : StatsUiState
}

class StatsViewModel(private val repository: RiseRepository) : ViewModel() {

    private val _period = MutableStateFlow(StatsPeriod.MONTHS_3)

    private val _state = MutableStateFlow<StatsUiState>(StatsUiState.Loading)
    val state: StateFlow<StatsUiState> = _state.asStateFlow()

    fun setPeriod(period: StatsPeriod) {
        _period.value = period
        refresh()
    }

    fun refresh() {
        val period = _period.value
        viewModelScope.launch {
            _state.value = try {
                StatsUiState.Ready(period, repository.loadStats(period.days))
            } catch (e: StoreException) {
                StatsUiState.Error(storeMessage(e, R.string.stats_load_failed))
            }
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { StatsViewModel(riseApplication().repository) }
        }
    }
}

// ---------------------------------------------------------------------------
// UI
// ---------------------------------------------------------------------------

@Composable
fun StatsScreen(
    onOpenExercise: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: StatsViewModel = viewModel(factory = StatsViewModel.Factory)
) {
    val state by viewModel.state.collectAsState()
    RefreshOnResume(viewModel::refresh)

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ScreenPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenTitle(appString(R.string.stats_title))

        val period = (state as? StatsUiState.Ready)?.period ?: StatsPeriod.MONTHS_3
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatsPeriod.entries.forEach { option ->
                Pill(appString(option.label), option == period, { viewModel.setPeriod(option) })
            }
        }

        when (val current = state) {
            StatsUiState.Loading -> EmptyNote(appString(R.string.loading))
            is StatsUiState.Error -> EmptyNote(appString(R.string.error_prefix, current.message))
            is StatsUiState.Ready -> StatsContent(current.data, onOpenExercise)
        }
    }
}

@Composable
private fun StatsContent(data: StatsData, onOpenExercise: (String) -> Unit) {
    val overview = data.overview

    // ---- The period in four numbers
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatTile(appString(R.string.stat_workouts), overview.workouts.toString(), Modifier.weight(1f), accent = true)
        StatTile(appString(R.string.stat_sets), overview.sets.toString(), Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatTile(appString(R.string.stat_volume), formatVolume(overview.volumeKg.toLong()), Modifier.weight(1f))
        StatTile(appString(R.string.stat_time), formatTotalTime(overview.totalSeconds.toInt()), Modifier.weight(1f))
    }

    if (overview.workouts == 0u) {
        EmptyNote(appString(R.string.stats_empty))
    } else {
        // ---- Frequency: workouts per week
        SectionHeader(appString(R.string.stats_per_week))
        Panel {
            val weeks = overview.weeks.takeLast(16)
            BarChart(weeks.map { it.workouts.toFloat() })
            Row {
                Text(
                    shortDate(weeks.first().weekStartDay),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    appString(R.string.stats_this_week),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            val average = overview.workouts.toDouble() / overview.weeks.size.coerceAtLeast(1)
            Text(
                appString(R.string.stats_avg_week, formatNumber(Math.round(average * 10) / 10.0)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // ---- The days you trained
        SectionHeader(appString(R.string.stats_calendar))
        Panel {
            val weeks = overview.weeks.takeLast(16)
            CalendarGrid(
                activeDays = overview.activeDays.toSet(),
                firstWeekStart = weeks.first().weekStartDay,
                weeks = weeks.size,
                today = data.todayDay
            )
            Text(
                appString(R.string.stats_days_trained, overview.activeDays.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // ---- Your main exercises and their records
        if (overview.topLifts.isNotEmpty()) {
            SectionHeader(appString(R.string.stats_records))
            Panel(padding = 6.dp) {
                overview.topLifts.forEachIndexed { index, lift ->
                    if (index > 0) Hairline()
                    TopLiftRow(lift, onClick = { onOpenExercise(lift.exerciseId) })
                }
            }
            EmptyNote(appString(R.string.stats_records_hint))
        }

        // ---- What you trained
        if (overview.muscles.isNotEmpty()) {
            SectionHeader(appString(R.string.sets_by_muscle))
            Panel {
                val most = overview.muscles.maxOf { it.sets }.coerceAtLeast(1u)
                overview.muscles.take(8).forEach { entry ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row {
                            Text(entry.muscle.pretty(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Text(entry.sets.toString(), style = MaterialTheme.typography.titleSmall)
                        }
                        MeterBar(entry.sets.toFloat() / most.toFloat())
                    }
                }
            }
        }

        if (overview.routines.isNotEmpty()) {
            SectionHeader(appString(R.string.stats_by_routine))
            Panel {
                overview.routines.forEachIndexed { index, routine ->
                    if (index > 0) Hairline()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            routine.name,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            appString(R.string.stats_routine_line, routine.workouts.toInt(), routine.sets.toInt()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    // ---- Body weight, from the Profile
    BodyWeightSection(data)
}

// One main exercise: its name, how often you did it, and its best number
@Composable
private fun TopLiftRow(lift: TopLift, onClick: () -> Unit) {
    Panel(onClick = onClick, padding = 10.dp, modifier = Modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                RiseIcons.Trophy,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    lift.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    appString(R.string.stats_sessions, lift.sessions.toInt()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                val (main, detail) = mainRecord(lift)
                Text(main, style = MaterialTheme.typography.titleMedium)
                if (detail != null) {
                    Text(
                        detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

// The number that best describes an exercise, and a second line to explain it
private fun mainRecord(lift: TopLift): Pair<String, String?> {
    val r = lift.records
    return when (lift.logType) {
        LogType.WEIGHT_REPS -> {
            val heaviest = r.heaviest
            val estimate = r.bestEstimated1rm
            when {
                estimate != null -> formatKgGrams(estimate.value) to appString(R.string.record_1rm)
                heaviest != null -> formatKgGrams(heaviest.value) to appString(R.string.record_heaviest)
                else -> "-" to null
            }
        }
        LogType.REPS_ONLY -> (r.mostReps?.value?.toString() ?: "-") to appString(R.string.record_reps)
        LogType.TIME -> (r.longest?.value?.let { formatDuration(it.toInt()) } ?: "-") to appString(R.string.record_longest)
    }
}

@Composable
private fun BodyWeightSection(data: StatsData) {
    // Rust gives the newest first; a chart reads left to right, so oldest first
    val inPeriod = data.weights.filter { it.measuredAt >= data.since }.reversed()
    SectionHeader(appString(R.string.body_weight))
    Panel {
        if (inPeriod.isEmpty()) {
            EmptyNote(appString(R.string.stats_no_weight))
        } else {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    formatKgGrams(inPeriod.last().weightGrams),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.weight(1f)
                )
                if (inPeriod.size >= 2) {
                    val change = (inPeriod.last().weightGrams.toLong() - inPeriod.first().weightGrams.toLong()) / 1000.0
                    val sign = if (change > 0) "+" else ""
                    Text(
                        appString(R.string.stats_weight_change, sign + formatNumber(change) + " kg"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (inPeriod.size >= 2) {
                LineChart(inPeriod.map { it.weightGrams.toFloat() / 1000f })
            }
        }
    }
}

// 72500 grams -> "72,5 kg"
fun formatKgGrams(grams: UInt): String = formatNumber(Math.round(grams.toDouble() / 100) / 10.0) + " kg"

// 850 -> "850 kg"; 12340 -> "12,3 t"
fun formatVolume(kg: Long): String =
    if (kg < 10_000) "$kg kg" else formatNumber(Math.round(kg / 100.0) / 10.0) + " t"

// A day number (days since 1970 in the user's zone) -> "2 Dec"
fun shortDate(day: Long): String {
    val format = DateFormat.getDateInstance(DateFormat.SHORT)
    // The day number is already local, so it is read as UTC
    format.timeZone = TimeZone.getTimeZone("UTC")
    return format.format(Date(day * 86_400_000L))
}
