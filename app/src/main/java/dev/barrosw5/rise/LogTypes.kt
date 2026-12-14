package dev.barrosw5.rise

import uniffi.rise_core.ExerciseRecords
import uniffi.rise_core.LogType
import uniffi.rise_core.SetEntry
import uniffi.rise_core.SetRecord
import uniffi.rise_core.SetValue
import uniffi.rise_core.logTypeParts

// Small helpers so the screens can ask "does this kind have a weight?" without a `when` over
// every kind. Which kind has which values is decided in Rust (logTypeParts).

val LogType.hasWeight: Boolean get() = logTypeParts(this).weight
val LogType.hasReps: Boolean get() = logTypeParts(this).reps
val LogType.hasTime: Boolean get() = logTypeParts(this).time

// Which records and charts fit this kind: weight with reps (1RM, heaviest), reps without a
// weight (most reps), or the time (longest). The same rule Rust uses for the records chart.
val LogType.recordKind: LogType
    get() = when {
        hasWeight && hasReps -> LogType.WEIGHT_REPS
        hasReps -> LogType.REPS_ONLY
        else -> LogType.TIME
    }

// The target of a routine is a time (in seconds) only when there are no reps to count
val LogType.targetIsSeconds: Boolean get() = hasTime && !hasReps

// The three values of a set, whatever its kind (null: the set does not have it)
val SetValue.weightGrams: UInt?
    get() = when (this) {
        is SetValue.WeightReps -> weightGrams
        is SetValue.WeightTime -> weightGrams
        is SetValue.WeightRepsTime -> weightGrams
        else -> null
    }

val SetValue.repsOrNull: UInt?
    get() = when (this) {
        is SetValue.WeightReps -> reps
        is SetValue.RepsOnly -> reps
        is SetValue.RepsTime -> reps
        is SetValue.WeightRepsTime -> reps
        else -> null
    }

val SetValue.secondsOrNull: UInt?
    get() = when (this) {
        is SetValue.Time -> durationSeconds
        is SetValue.WeightTime -> durationSeconds
        is SetValue.RepsTime -> durationSeconds
        is SetValue.WeightRepsTime -> durationSeconds
        else -> null
    }

// The set value of a kind, from numbers already read. Null when a value the kind needs is missing.
fun setValueOf(logType: LogType, weightGrams: UInt?, reps: UInt?, seconds: UInt?): SetValue? {
    val w = if (logType.hasWeight) weightGrams ?: return null else null
    val r = if (logType.hasReps) reps ?: return null else null
    val s = if (logType.hasTime) seconds ?: return null else null
    return when (logType) {
        LogType.WEIGHT_REPS -> SetValue.WeightReps(w!!, r!!)
        LogType.REPS_ONLY -> SetValue.RepsOnly(r!!)
        LogType.TIME -> SetValue.Time(s!!)
        LogType.WEIGHT_TIME -> SetValue.WeightTime(w!!, s!!)
        LogType.REPS_TIME -> SetValue.RepsTime(r!!, s!!)
        LogType.WEIGHT_REPS_TIME -> SetValue.WeightRepsTime(w!!, r!!, s!!)
    }
}

// The record that matters for this kind: the heaviest set with weight and reps, the most reps
// without a weight, the longest time otherwise (the same choice as `recordKind`)
fun ExerciseRecords.bestFor(logType: LogType): SetRecord? = when (logType.recordKind) {
    LogType.WEIGHT_REPS -> heaviest
    LogType.REPS_ONLY -> mostReps
    else -> longest
}

// The heaviest weight among these sets (the caller leaves the warm-ups out if they must not count)
fun List<SetEntry>.maxWeightGrams(): Int? = mapNotNull { it.value.weightGrams?.toInt() }.maxOrNull()
