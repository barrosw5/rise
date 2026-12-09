package dev.barrosw5.rise

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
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
import uniffi.rise_core.StoreException
import java.text.DateFormat
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// ---------------------------------------------------------------------------
// Days
//
// A "day" in this file is a number: the days since 1970-01-01 on the USER's clock (the same
// idea Rust uses for the stats). Turning a workout's start time into a day is done in one
// place, `localDay`, so the squares that are filled and the workouts listed under a day can
// never disagree.
// ---------------------------------------------------------------------------

private const val MILLIS_PER_DAY = 86_400_000L

private val UTC: TimeZone = TimeZone.getTimeZone("UTC")

// The day a moment (epoch seconds) falls on, in the phone's time zone
fun localDay(epochSeconds: Long): Long {
    val offsetSeconds = TimeZone.getDefault().getOffset(epochSeconds * 1000) / 1000
    return Math.floorDiv(epochSeconds + offsetSeconds, 86_400L)
}

// Today, as a day number
fun todayDay(): Long = localDay(System.currentTimeMillis() / 1000)

// A day number is already in the user's time zone, so a UTC calendar reads it right
private fun calendarOf(day: Long): Calendar =
    Calendar.getInstance(UTC).apply { timeInMillis = day * MILLIS_PER_DAY }

// "Tuesday, December 2" / "Terça-feira, 2 de dezembro", as the language writes it
fun formatDayFull(day: Long, locale: Locale): String {
    val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM")
    return SimpleDateFormat(pattern, locale).apply { timeZone = UTC }
        .format(Date(day * MILLIS_PER_DAY))
        .replaceFirstChar { it.uppercase(locale) }
}

// What a screen reader says for a day: the date, and that there was a workout (the filled
// colour alone would tell nothing to someone who cannot see it)
fun dayDescription(day: Long, trained: Boolean, locale: Locale): String {
    val date = formatDayFull(day, locale)
    return if (trained) date + ", " + appString(R.string.calendar_day_trained) else date
}

// The first letter of a weekday's name, for the headings of a calendar
fun weekdayInitial(dayOfWeek: Int): String =
    DateFormatSymbols.getInstance().shortWeekdays[dayOfWeek].removeSuffix(".").take(1).uppercase()

private fun firstOfMonth(day: Long): Long {
    val calendar = calendarOf(day).apply { set(Calendar.DAY_OF_MONTH, 1) }
    return Math.floorDiv(calendar.timeInMillis, MILLIS_PER_DAY)
}

// `firstDay` is the first day of a month; the result is the first day of the month `by` away
private fun shiftMonth(firstDay: Long, by: Int): Long {
    val calendar = calendarOf(firstDay).apply { add(Calendar.MONTH, by) }
    return Math.floorDiv(calendar.timeInMillis, MILLIS_PER_DAY)
}

private fun daysInMonth(firstDay: Long): Int =
    calendarOf(firstDay).getActualMaximum(Calendar.DAY_OF_MONTH)

// "December 2026" / "dezembro de 2026"
private fun monthTitle(firstDay: Long, locale: Locale): String {
    val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "yMMMM")
    return SimpleDateFormat(pattern, locale).apply { timeZone = UTC }
        .format(Date(firstDay * MILLIS_PER_DAY))
        .replaceFirstChar { it.uppercase(locale) }
}

// ---------------------------------------------------------------------------
// State: which days had a workout, which day is selected, and what was done on it
// ---------------------------------------------------------------------------

data class WorkoutDays(
    val today: Long,
    // Every day with at least one finished workout
    val trainedDays: Set<Long>,
    // The first day with a workout, so the month arrows do not go back into emptiness
    val firstDay: Long?,
    val selectedDay: Long,
    // What was done on `selectedDay`, oldest first
    val briefs: List<WorkoutBrief>
)

// Used by the week on Home and by the month calendar: each screen has its own copy, so they
// can show different days
class WorkoutDaysViewModel(private val repository: RiseRepository) : ViewModel() {

    // Null until the first load
    private val _state = MutableStateFlow<WorkoutDays?>(null)
    val state: StateFlow<WorkoutDays?> = _state.asStateFlow()

    private var workoutsByDay: Map<Long, List<uniffi.rise_core.Workout>> = emptyMap()

    // The day the user tapped, or null for "today"
    private var selected: Long? = null

    // `notBefore`: the oldest day this screen can show. A selection older than that (for
    // example, one made last week on the week strip) goes back to today.
    fun refresh(notBefore: Long? = null) {
        viewModelScope.launch {
            try {
                if (notBefore != null && selected?.let { it < notBefore } == true) selected = null
                workoutsByDay = repository.loadAllFinishedWorkouts().groupBy { localDay(it.startedAt) }
                publish()
            } catch (e: StoreException) {
                // The calendar is an addition to its screen: if it cannot be read, the rest of
                // the screen still works, so no error is shown
            }
        }
    }

    fun select(day: Long) {
        selected = day
        viewModelScope.launch {
            try {
                publish()
            } catch (e: StoreException) {
                // Same as above
            }
        }
    }

    private suspend fun publish() {
        val today = todayDay()
        val day = selected ?: today
        val briefs = workoutsByDay[day].orEmpty()
            .sortedBy { it.startedAt }
            .map { repository.loadWorkoutBrief(it) }
        // Another tap may have come in while the briefs were loading: the newest one wins
        if (day != (selected ?: today)) return
        _state.value = WorkoutDays(
            today = today,
            trainedDays = workoutsByDay.keys,
            firstDay = workoutsByDay.keys.minOrNull(),
            selectedDay = day,
            briefs = briefs
        )
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { WorkoutDaysViewModel(riseApplication().repository) }
        }
    }
}

// ---------------------------------------------------------------------------
// What was done on one day: a card per workout. Tap one for the details (and "Repeat").
// ---------------------------------------------------------------------------

@Composable
fun DayWorkouts(
    day: Long,
    briefs: List<WorkoutBrief>,
    onOpenWorkout: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val locale = LocalConfiguration.current.locales[0]
    // The block glides to its new height when another day is picked
    Column(
        modifier = modifier.animateContentSize(Motion.medium()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            formatDayFull(day, locale),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (briefs.isEmpty()) {
            EmptyNote(appString(R.string.calendar_no_workout))
        }
        briefs.forEach { brief ->
            WorkoutBriefCard(brief, onClick = { onOpenWorkout(brief.workout.id) })
        }
    }
}

@Composable
private fun WorkoutBriefCard(brief: WorkoutBrief, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(brief.workout.startedAt * 1000))
    Panel(onClick = onClick, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(brief.workout.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    time + "  ·  " + exerciseCountText(brief.exerciseNames.size) + "  ·  " +
                        setCountText(brief.setCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                if (brief.exerciseNames.isNotEmpty()) {
                    Text(
                        brief.exerciseNames.joinToString(", "),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Icon(
                RiseIcons.ChevronRight,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

// ---------------------------------------------------------------------------
// The whole month: arrows to change month, a square per day, and below it what was done on the
// day you tap
// ---------------------------------------------------------------------------

@Composable
fun CalendarScreen(
    onBack: () -> Unit,
    onOpenWorkout: (Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WorkoutDaysViewModel = viewModel(factory = WorkoutDaysViewModel.Factory)
) {
    val days by viewModel.state.collectAsState()
    RefreshOnResume { viewModel.refresh() }

    val locale = LocalConfiguration.current.locales[0]
    val today = days?.today ?: todayDay()
    // The month on screen, as the day number of its first day (it survives rotating the phone)
    var monthStart by rememberSaveable { mutableStateOf(firstOfMonth(today)) }
    val earliestMonth = days?.firstDay?.let(::firstOfMonth) ?: firstOfMonth(today)
    val latestMonth = firstOfMonth(today)

    Column(modifier = modifier.fillMaxSize()) {
        TopBar(onBack = onBack, title = appString(R.string.calendar_title))
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ScreenPadding, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconAction(
                    RiseIcons.Back,
                    appString(R.string.calendar_previous_month),
                    onClick = { monthStart = shiftMonth(monthStart, -1) },
                    enabled = monthStart > earliestMonth
                )
                Text(
                    monthTitle(monthStart, locale),
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                IconAction(
                    RiseIcons.ChevronRight,
                    appString(R.string.calendar_next_month),
                    onClick = { monthStart = shiftMonth(monthStart, 1) },
                    enabled = monthStart < latestMonth
                )
            }

            Panel(padding = 12.dp) {
                MonthGrid(
                    monthStart = monthStart,
                    today = today,
                    selected = days?.selectedDay ?: today,
                    trainedDays = days?.trainedDays ?: emptySet(),
                    locale = locale,
                    onSelect = viewModel::select
                )
            }

            days?.let {
                DayWorkouts(day = it.selectedDay, briefs = it.briefs, onOpenWorkout = onOpenWorkout)
            }
        }
    }
}

// Monday first, like the rest of the app (the weeks of the stats start on Monday too)
@Composable
private fun MonthGrid(
    monthStart: Long,
    today: Long,
    selected: Long,
    trainedDays: Set<Long>,
    locale: Locale,
    onSelect: (Long) -> Unit
) {
    // 1970-01-01 was a Thursday, so day 0 is column 3 when Monday is column 0
    val offset = Math.floorMod(monthStart + 3, 7L).toInt()
    val count = daysInMonth(monthStart)
    val rows = (offset + count + 6) / 7

    Row {
        for (column in 0 until 7) {
            // Calendar.MONDAY is 2 ... Calendar.SATURDAY is 7, Calendar.SUNDAY is 1
            Text(
                weekdayInitial((column + 1) % 7 + 1),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                // Every square already says its own date, so the letters are only for the eyes
                modifier = Modifier
                    .weight(1f)
                    .padding(bottom = 4.dp)
                    .clearAndSetSemantics {}
            )
        }
    }
    for (row in 0 until rows) {
        Row {
            for (column in 0 until 7) {
                val number = row * 7 + column - offset + 1
                if (number in 1..count) {
                    val day = monthStart + number - 1
                    MonthDay(
                        number = number,
                        trained = day in trainedDays,
                        isToday = day == today,
                        isSelected = day == selected,
                        isFuture = day > today,
                        description = dayDescription(day, day in trainedDays, locale),
                        onClick = { onSelect(day) },
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    Spacer(Modifier.weight(1f).aspectRatio(1f))
                }
            }
        }
    }
}

@Composable
private fun MonthDay(
    number: Int,
    trained: Boolean,
    isToday: Boolean,
    isSelected: Boolean,
    isFuture: Boolean,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .padding(2.dp)
            .clip(shape)
            // A trained day is filled with the accent; a day that has not happened has no fill
            .background(
                when {
                    trained -> colors.primary
                    isFuture -> Color.Transparent
                    else -> colors.surfaceVariant
                }
            )
            // The chosen day has the strong frame; today has a thin one
            .let {
                when {
                    isSelected -> it.border(2.dp, colors.onSurface, shape)
                    isToday -> it.border(1.dp, colors.outline, shape)
                    else -> it
                }
            }
            .selectable(
                selected = isSelected,
                enabled = !isFuture,
                role = Role.RadioButton,
                onClick = onClick
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Text(
            number.toString(),
            style = MaterialTheme.typography.labelLarge,
            color = when {
                trained -> colors.onPrimary
                isFuture -> colors.onSurfaceVariant.copy(alpha = 0.4f)
                else -> colors.onSurfaceVariant
            },
            // The square already announces the date
            modifier = Modifier.clearAndSetSemantics {}
        )
    }
}
