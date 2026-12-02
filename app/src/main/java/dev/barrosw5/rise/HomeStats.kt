package dev.barrosw5.rise

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import uniffi.rise_core.StoreException
import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.TimeZone

// ---------------------------------------------------------------------------
// State
// ---------------------------------------------------------------------------

// The summary plus what the screen needs to place it on the calendar
data class HomeStats(val summary: HomeSummary, val todayDay: Long)

sealed interface HomeStatsUiState {
    data object Loading : HomeStatsUiState
    data class Ready(val stats: HomeStats) : HomeStatsUiState
    data class Error(val message: String) : HomeStatsUiState
}

class HomeStatsViewModel(private val repository: RiseRepository) : ViewModel() {

    private val _state = MutableStateFlow<HomeStatsUiState>(HomeStatsUiState.Loading)
    val state: StateFlow<HomeStatsUiState> = _state.asStateFlow()

    fun refresh() {
        viewModelScope.launch {
            _state.value = try {
                HomeStatsUiState.Ready(repository.loadHomeStats())
            } catch (e: StoreException) {
                HomeStatsUiState.Error(storeMessage(e, R.string.load_summary_failed))
            }
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { HomeStatsViewModel(riseApplication().repository) }
        }
    }
}

// ---------------------------------------------------------------------------
// UI
// ---------------------------------------------------------------------------

@Composable
fun HomeStatsSection(stats: HomeStats, modifier: Modifier = Modifier) {
    val summary = stats.summary

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(appString(R.string.last_7_days), style = MaterialTheme.typography.titleMedium)
        WeekStrip(activeDays = summary.activeDays.toSet(), today = stats.todayDay)

        Text(appString(R.string.last_30_days), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(appString(R.string.stat_workouts), summary.workouts.toString(), Modifier.weight(1f))
            StatTile(appString(R.string.stat_sets), summary.sets.toString(), Modifier.weight(1f))
            StatTile(appString(R.string.stat_time), formatTotalTime(summary.totalSeconds.toInt()), Modifier.weight(1f))
        }

        if (summary.muscles.isNotEmpty()) {
            Text(appString(R.string.sets_by_muscle), style = MaterialTheme.typography.titleMedium)
            val most = summary.muscles.maxOf { it.sets }.coerceAtLeast(1u)
            summary.muscles.take(6).forEach { entry ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(entry.muscle.pretty(), modifier = Modifier.weight(0.38f))
                    LinearProgressIndicator(
                        progress = { entry.sets.toFloat() / most.toFloat() },
                        modifier = Modifier.weight(0.5f)
                    )
                    Text(entry.sets.toString(), modifier = Modifier.weight(0.12f))
                }
            }
        }
    }
}

// Seven circles, one per day, today on the right. A filled circle is a day you trained.
@Composable
private fun WeekStrip(activeDays: Set<Long>, today: Long) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        for (day in today - 6..today) {
            // The day number is already in the user's time zone, so a UTC calendar reads it right
            val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                timeInMillis = day * 86_400_000L
            }
            val weekdayName = DateFormatSymbols.getInstance().shortWeekdays[
                calendar.get(Calendar.DAY_OF_WEEK)
            ].removeSuffix(".").take(3).replaceFirstChar { it.uppercase() }
            val trained = day in activeDays
            val circle = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(
                    if (trained) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surfaceVariant
                )
                .let {
                    // Today gets a ring, so you know where the week ends
                    if (day == today) it.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                    else it
                }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(weekdayName, style = MaterialTheme.typography.labelSmall)
                Box(modifier = circle, contentAlignment = Alignment.Center) {
                    Text(
                        calendar.get(Calendar.DAY_OF_MONTH).toString(),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (trained) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall)
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

// 3600 -> "1h", 5400 -> "1h 30m", 1500 -> "25m"
private fun formatTotalTime(totalSeconds: Int): String {
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    return when {
        hours == 0 -> "${minutes}m"
        minutes == 0 -> "${hours}h"
        else -> "${hours}h ${minutes}m"
    }
}
