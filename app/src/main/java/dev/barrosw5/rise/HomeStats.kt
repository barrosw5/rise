package dev.barrosw5.rise

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import uniffi.rise_core.HomeSummary
import uniffi.rise_core.StreakInfo
import uniffi.rise_core.StoreException
import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.TimeZone

// ---------------------------------------------------------------------------
// State
// ---------------------------------------------------------------------------

// The summary plus what the screen needs to place it on the calendar
data class HomeStats(
    val summary: HomeSummary,
    val todayDay: Long,
    val streak: StreakInfo,
    val strength: StrengthSummary
)

sealed interface HomeStatsUiState {
    data object Loading : HomeStatsUiState
    data class Ready(val stats: HomeStats) : HomeStatsUiState
    data class Error(val message: String) : HomeStatsUiState
}

class HomeStatsViewModel(
    private val repository: RiseRepository,
    private val settings: SettingsRepository
) : ViewModel() {

    private val _state = MutableStateFlow<HomeStatsUiState>(HomeStatsUiState.Loading)
    val state: StateFlow<HomeStatsUiState> = _state.asStateFlow()

    fun refresh() {
        viewModelScope.launch {
            _state.value = try {
                HomeStatsUiState.Ready(repository.loadHomeStats(settings.weeklyGoalDays.value))
            } catch (e: StoreException) {
                HomeStatsUiState.Error(storeMessage(e, R.string.load_summary_failed))
            }
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = riseApplication()
                HomeStatsViewModel(app.repository, app.settings)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// UI
// ---------------------------------------------------------------------------

@Composable
fun HomeStatsSection(stats: HomeStats, onOpenStats: () -> Unit, modifier: Modifier = Modifier) {
    val summary = stats.summary

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            appString(R.string.home_this_week),
            action = appString(R.string.home_see_stats),
            onAction = onOpenStats
        )
        Panel {
            WeekStrip(activeDays = summary.activeDays.toSet(), today = stats.todayDay)
            val trained = summary.activeDays.count { it in stats.todayDay - 6..stats.todayDay }
            Text(
                appString(R.string.home_days_trained, trained),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        GoalPanel(stats.streak)

        StrengthHomeCard(stats.strength, onOpenStats)

        SectionHeader(appString(R.string.last_30_days))
        if (summary.workouts == 0u) {
            EmptyNote(appString(R.string.home_quiet_month))
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(
                    appString(R.string.stat_workouts), summary.workouts.toString(), Modifier.weight(1f),
                    accent = true, countTo = summary.workouts.toInt()
                )
                StatTile(
                    appString(R.string.stat_sets), summary.sets.toString(), Modifier.weight(1f),
                    countTo = summary.sets.toInt()
                )
                StatTile(appString(R.string.stat_time), formatTotalTime(summary.totalSeconds.toInt()), Modifier.weight(1f))
            }
        }

        if (summary.muscles.isNotEmpty()) {
            SectionHeader(appString(R.string.sets_by_muscle))
            Panel {
                val most = summary.muscles.maxOf { it.sets }.coerceAtLeast(1u)
                summary.muscles.take(6).forEach { entry ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row {
                            Text(
                                entry.muscle.pretty(),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Text(entry.sets.toString(), style = MaterialTheme.typography.titleSmall)
                        }
                        MeterBar(entry.sets.toFloat() / most.toFloat())
                    }
                }
            }
        }
    }
}

// The weekly goal: days trained this week against the goal, and the streak of weeks that met it.
// Hidden when the user turned the goal off.
@Composable
private fun GoalPanel(streak: StreakInfo) {
    if (streak.goalDays == 0u) return
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                appString(R.string.goal_title),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Text(
                appString(R.string.goal_progress, streak.daysThisWeek.toInt(), streak.goalDays.toInt()),
                style = MaterialTheme.typography.titleSmall,
                color = if (streak.thisWeekMet) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface
            )
        }
        MeterBar(
            (streak.daysThisWeek.toFloat() / streak.goalDays.toFloat()).coerceAtMost(1f)
        )
        Text(
            if (streak.currentWeeks == 0u) {
                appString(R.string.streak_none, streak.bestWeeks.toInt())
            } else {
                appString(R.string.streak_line, streak.currentWeeks.toInt(), streak.bestWeeks.toInt())
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// Seven squares, one per day, today on the right. A filled square is a day you trained.
@Composable
private fun WeekStrip(activeDays: Set<Long>, today: Long) {
    val colors = MaterialTheme.colorScheme
    // False for the first frame, then true: the trained days start grey and fill with the
    // accent one after the other (see `delayMillis` below)
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        for ((index, day) in (today - 6..today).withIndex()) {
            // The day number is already in the user's time zone, so a UTC calendar reads it right
            val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                timeInMillis = day * 86_400_000L
            }
            val weekdayName = DateFormatSymbols.getInstance().shortWeekdays[
                calendar.get(Calendar.DAY_OF_WEEK)
            ].removeSuffix(".").take(1).uppercase()
            val trained = day in activeDays
            val isToday = day == today
            val fillSpec = tween<Color>(Motion.MEDIUM, delayMillis = index * 50)
            val fill by animateColorAsState(
                if (trained && appeared) colors.primary else colors.surfaceVariant, fillSpec, label = "dayFill"
            )
            val numberColor by animateColorAsState(
                if (trained && appeared) colors.onPrimary else colors.onSurfaceVariant, fillSpec, label = "dayNumber"
            )

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    weekdayName,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isToday) colors.onSurface else colors.onSurfaceVariant
                )
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(fill)
                        // Today gets a frame, so you know where the week ends
                        .let { if (isToday) it.border(2.dp, colors.onSurface, RoundedCornerShape(8.dp)) else it },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        calendar.get(Calendar.DAY_OF_MONTH).toString(),
                        style = MaterialTheme.typography.labelMedium,
                        color = numberColor
                    )
                }
            }
        }
    }
}

// 3600 -> "1h", 5400 -> "1h 30m", 1500 -> "25m"
fun formatTotalTime(totalSeconds: Int): String {
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    return when {
        hours == 0 -> "${minutes}m"
        minutes == 0 -> "${hours}h"
        else -> "${hours}h ${minutes}m"
    }
}
