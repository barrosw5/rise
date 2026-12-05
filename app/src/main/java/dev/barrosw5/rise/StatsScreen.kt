package dev.barrosw5.rise

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import uniffi.rise_core.BalanceLine
import uniffi.rise_core.BalanceVerdict
import uniffi.rise_core.MuscleSets
import uniffi.rise_core.muscleBalance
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
    val since: Long,
    val strength: StrengthSummary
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
            // Title and period choices are already there. The blocks have the shape of what is
            // coming: the three tiles side by side, then two charts.
            StatsUiState.Loading -> Skeleton {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(3) { SkeletonBlock(Modifier.weight(1f), height = 80.dp) }
                }
                SkeletonBlock(Modifier.fillMaxWidth(), height = 180.dp)
                SkeletonBlock(Modifier.fillMaxWidth(), height = 180.dp)
            }
            is StatsUiState.Error -> EmptyNote(appString(R.string.error_prefix, current.message))
            is StatsUiState.Ready -> StatsContent(current.data, onOpenExercise)
        }
    }
}

@Composable
private fun StatsContent(data: StatsData, onOpenExercise: (String) -> Unit) {
    val overview = data.overview

    // ---- The period in three numbers, side by side (the same three as on Home)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatTile(
            appString(R.string.stat_workouts), overview.workouts.toString(), Modifier.weight(1f),
            accent = true, countTo = overview.workouts.toInt()
        )
        StatTile(
            appString(R.string.stat_sets), overview.sets.toString(), Modifier.weight(1f),
            countTo = overview.sets.toInt()
        )
        StatTile(appString(R.string.stat_time), formatTotalTime(overview.totalSeconds.toInt()), Modifier.weight(1f))
    }

    // Your level does not depend on the period: it uses your best lifts ever
    StrengthSection(data.strength)

    if (overview.workouts == 0u) {
        EmptyState(appString(R.string.stats_empty))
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

        // ---- Volume: weight x reps of the working sets, per week
        val volumes = overview.weeks.takeLast(16).map { it.volumeKg.toFloat() }
        if (volumes.any { it > 0f }) {
            SectionHeader(appString(R.string.stats_volume_week))
            Panel {
                BarChart(volumes)
                Row {
                    Text(
                        shortDate(overview.weeks.takeLast(16).first().weekStartDay),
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
                Text(
                    appString(R.string.stats_volume_best, formatVolume(volumes.max().toLong())),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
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

        if (overview.muscles.isNotEmpty()) {
            BalanceSection(overview.muscles)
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

// Push against pull, and upper body against lower body, from the sets of the period.
// Rust decides what is a big difference; this only writes it in words.
@Composable
private fun BalanceSection(muscles: List<MuscleSets>) {
    val balance = remember(muscles) { muscleBalance(muscles) }
    SectionHeader(appString(R.string.balance_title))
    Panel {
        BalanceRow(
            title = appString(R.string.balance_push_pull),
            firstName = appString(R.string.balance_push),
            secondName = appString(R.string.balance_pull),
            line = balance.pushPull,
            firstHigher = appString(R.string.balance_more_push),
            secondHigher = appString(R.string.balance_more_pull)
        )
        Hairline()
        BalanceRow(
            title = appString(R.string.balance_upper_lower),
            firstName = appString(R.string.balance_upper),
            secondName = appString(R.string.balance_lower),
            line = balance.upperLower,
            firstHigher = appString(R.string.balance_more_upper),
            secondHigher = appString(R.string.balance_more_lower)
        )
    }
    EmptyNote(appString(R.string.balance_hint))
}

@Composable
private fun BalanceRow(
    title: String,
    firstName: String,
    secondName: String,
    line: BalanceLine,
    firstHigher: String,
    secondHigher: String
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(
                "$firstName ${line.firstSets}",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                "$secondName ${line.secondSets}",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        // One bar split in two: how big each side is compared to the other
        val total = (line.firstSets + line.secondSets).toFloat()
        if (total > 0f) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
            ) {
                if (line.firstSets > 0u) {
                    Box(
                        Modifier
                            .weight(line.firstSets.toFloat())
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(4.dp))
                            .background(colors.primary)
                    )
                }
                if (line.secondSets > 0u) {
                    Box(
                        Modifier
                            .weight(line.secondSets.toFloat())
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(4.dp))
                            .background(colors.primary.copy(alpha = 0.45f))
                    )
                }
            }
        }
        val (text, color) = when (line.verdict) {
            BalanceVerdict.BALANCED -> appString(R.string.balance_ok) to colors.onSurfaceVariant
            BalanceVerdict.FIRST_HIGHER -> firstHigher to colors.primary
            BalanceVerdict.SECOND_HIGHER -> secondHigher to colors.primary
            BalanceVerdict.NOT_ENOUGH_DATA ->
                appString(R.string.balance_not_enough, MIN_BALANCE_SETS) to colors.onSurfaceVariant
        }
        Text(text, style = MaterialTheme.typography.bodySmall, color = color)
    }
}

// Same number as MIN_SETS in rust/src/balance.rs, only used to write the message
private const val MIN_BALANCE_SETS = 8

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
                estimate != null -> formatWeight(estimate.value) to appString(R.string.record_1rm)
                heaviest != null -> formatWeight(heaviest.value) to appString(R.string.record_heaviest)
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
                    formatWeight(inPeriod.last().weightGrams),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.weight(1f)
                )
                if (inPeriod.size >= 2) {
                    val change = inPeriod.last().weightGrams.toLong() - inPeriod.first().weightGrams.toLong()
                    Text(
                        appString(R.string.stats_weight_change, formatWeightChange(change)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (inPeriod.size >= 2) {
                val values = inPeriod.map { gramsToUnit(it.weightGrams.toDouble()).toFloat() }
                LineChart(values)
                ChartRange(values, " " + Units.weight.code)
            }
        }
    }
}

// A day number (days since 1970 in the user's zone) -> "2 Dec"
fun shortDate(day: Long): String {
    val format = DateFormat.getDateInstance(DateFormat.SHORT)
    // The day number is already local, so it is read as UTC
    format.timeZone = TimeZone.getTimeZone("UTC")
    return format.format(Date(day * 86_400_000L))
}
