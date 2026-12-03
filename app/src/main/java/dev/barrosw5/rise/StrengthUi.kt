package dev.barrosw5.rise

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import uniffi.rise_core.StrengthLevel
import uniffi.rise_core.StrengthLift
import uniffi.rise_core.StrengthStep

// ---------------------------------------------------------------------------
// State
// ---------------------------------------------------------------------------

// A level plus the 1RM it came from (the screen shows both)
data class LiftStrength(val level: StrengthLevel, val oneRmGrams: UInt)

// What the strength level can show right now. Rust works out the levels; this only says
// WHY there may be none, so the screen can tell the user what to do.
sealed interface StrengthSummary {
    // Sex, year of birth or body weight is missing in the Profile
    data object NeedProfile : StrengthSummary

    // The reference data starts at a minimum age
    data object NeedAge : StrengthSummary

    // No squat, bench press or deadlift with a usable estimated 1RM yet
    data object NoLifts : StrengthSummary

    data class Ready(val lifts: List<LiftStrength>) : StrengthSummary
}

// ---------------------------------------------------------------------------
// Words
// ---------------------------------------------------------------------------

@StringRes
private fun liftLabel(lift: StrengthLift): Int = when (lift) {
    StrengthLift.SQUAT -> R.string.strength_squat
    StrengthLift.BENCH_PRESS -> R.string.strength_bench
    StrengthLift.DEADLIFT -> R.string.strength_deadlift
}

@StringRes
private fun stepLabel(step: StrengthStep): Int = when (step) {
    StrengthStep.BEGINNER -> R.string.strength_step_beginner
    StrengthStep.NOVICE -> R.string.strength_step_novice
    StrengthStep.INTERMEDIATE -> R.string.strength_step_intermediate
    StrengthStep.ADVANCED -> R.string.strength_step_advanced
    StrengthStep.EXPERT -> R.string.strength_step_expert
    StrengthStep.ELITE -> R.string.strength_step_elite
}

// The sentence for the cases without levels
private fun StrengthSummary.emptyMessage(): String? = when (this) {
    StrengthSummary.NeedProfile -> appString(R.string.strength_need_profile)
    StrengthSummary.NeedAge -> appString(R.string.strength_need_age)
    StrengthSummary.NoLifts -> appString(R.string.strength_need_lifts)
    is StrengthSummary.Ready -> null
}

// ---------------------------------------------------------------------------
// UI
// ---------------------------------------------------------------------------

// Small card for the Home: one line per lift, and a tap opens the Stats tab
@Composable
fun StrengthHomeCard(summary: StrengthSummary, onOpenStats: () -> Unit) {
    // Without any lift yet the card would only be noise on the Home
    if (summary == StrengthSummary.NoLifts) return

    SectionHeader(
        appString(R.string.strength_title),
        action = appString(R.string.home_see_stats),
        onAction = onOpenStats
    )
    Panel(onClick = onOpenStats) {
        if (summary !is StrengthSummary.Ready) {
            Text(
                summary.emptyMessage().orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            return@Panel
        }
        summary.lifts.forEach { entry ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        appString(liftLabel(entry.level.lift)),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        appString(stepLabel(entry.level.step)),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                MeterBar(entry.level.progressToNext.toFloat())
            }
        }
    }
}

// The full version for the Stats tab: the 1RM, the ratio, the percentile and the next step
@Composable
fun StrengthSection(summary: StrengthSummary) {
    SectionHeader(appString(R.string.strength_title))
    if (summary !is StrengthSummary.Ready) {
        EmptyNote(summary.emptyMessage().orEmpty())
        return
    }
    summary.lifts.forEach { entry -> StrengthLiftPanel(entry) }
    // The most important line: who the numbers are compared with, and where they come from
    EmptyNote(appString(R.string.strength_source))
}

@Composable
private fun StrengthLiftPanel(entry: LiftStrength) {
    val level = entry.level
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                appString(liftLabel(level.lift)),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            Text(
                appString(stepLabel(level.step)),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        MeterBar(level.progressToNext.toFloat())

        val next = level.nextStep
        val target = level.nextTargetGrams
        Text(
            if (next != null && target != null) {
                appString(R.string.strength_next, appString(stepLabel(next)), formatKgGrams(target))
            } else {
                appString(R.string.strength_top)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            appString(
                R.string.strength_estimate,
                formatKgGrams(entry.oneRmGrams),
                formatNumber(Math.round(level.ratio * 100) / 100.0)
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            appString(R.string.strength_percentile, level.percentile.toInt()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
