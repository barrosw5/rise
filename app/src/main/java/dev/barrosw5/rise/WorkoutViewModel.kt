package dev.barrosw5.rise

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import uniffi.rise_core.BrokenRecord
import uniffi.rise_core.LogType
import uniffi.rise_core.SetEntry
import uniffi.rise_core.SetType
import uniffi.rise_core.SetValue
import uniffi.rise_core.StoreException

// The three states of the workout screens. `workout` is null when nothing is in progress.
sealed interface WorkoutUiState {
    data object Loading : WorkoutUiState
    // `message` is feedback for the user, such as what was wrong with a set
    // `deletedSet` is the set that can still be brought back with "Undo"
    data class Ready(
        val workout: WorkoutDetail?,
        val message: String? = null,
        val deletedSet: SetEntry? = null
    ) : WorkoutUiState
    data class Error(val message: String) : WorkoutUiState
}

// A right side no real set can have (Rust refuses 0), used to say "the field is unreadable"
private val INVALID: UInt = 0u

// "New PR!": the record a set just broke, and the exercise of the workout it belongs to
data class NewRecordNotice(val workoutExerciseId: Long, val record: BrokenRecord)

// A record broken during this workout, with the set that broke it. The workout summary
// shows these; it checks the set still exists, so a deleted set does not keep its record.
data class SessionRecord(val setId: Long, val workoutExerciseId: Long, val record: BrokenRecord)

// Holds the active workout for the Home and Workout screens
class WorkoutViewModel(
    private val repository: RiseRepository,
    private val settings: SettingsRepository,
    private val restTimer: RestTimer,
    private val setTimer: SetTimer
) : ViewModel() {

    // When the current rest ends (clock time in ms), or 0 when no rest is running
    val restEndsAtMs: StateFlow<Long> = restTimer.endsAtMs

    // How long the current rest is in total, for the countdown ring
    val restTotalMs: StateFlow<Long> = restTimer.totalMs

    fun addRestSeconds(seconds: Int) = restTimer.addSeconds(seconds)

    fun skipRest() = restTimer.cancel()

    // The countdown of a timed set that is being done (null when none)
    val setRun: StateFlow<SetRun?> = setTimer.run

    // What "+N s" adds to that countdown (chosen in the Profile)
    val timedExtraSeconds: StateFlow<Int> = settings.timedExtraSeconds

    fun startSetTimer(workoutExerciseId: Long, seconds: Int) {
        if (seconds > 0) setTimer.start(workoutExerciseId, seconds)
    }

    fun addSetTimerSeconds() = setTimer.addSeconds(settings.timedExtraSeconds.value)

    fun cancelSetTimer() = setTimer.cancel()

    // The seconds to log for the countdown that is running: all of it if it ran out, or what
    // was done if it is stopped early. The countdown itself goes away when the set is saved.
    fun setTimerSecondsDone(): Int = setTimer.doneSeconds()


    // Step of the + and - buttons for the weight (chosen in the Profile)
    val weightStep: StateFlow<Double> = settings.weightStep

    private val _state = MutableStateFlow<WorkoutUiState>(WorkoutUiState.Loading)
    val state: StateFlow<WorkoutUiState> = _state.asStateFlow()

    // Kept apart from `state`, because every write reads the workout again and would erase it
    private val _newRecord = MutableStateFlow<NewRecordNotice?>(null)
    val newRecord: StateFlow<NewRecordNotice?> = _newRecord.asStateFlow()

    fun dismissNewRecord() {
        _newRecord.value = null
    }

    // The notice whose celebration (haptic and bounce) already played. It lives here, and not
    // in the screen, because the screen is built again after every rest. Compared by identity
    // (===), so two notices with the same numbers are still different notices.
    private var celebratedNotice: NewRecordNotice? = null

    fun hasCelebrated(notice: NewRecordNotice): Boolean = celebratedNotice === notice

    fun markCelebrated(notice: NewRecordNotice) {
        celebratedNotice = notice
    }

    // Asks Rust if this set broke a record; the most important one is shown
    private suspend fun announceRecords(setId: Long, workoutExerciseId: Long) {
        val records = repository.newRecords(setId)
        // All of them go to the summary shown when the workout ends; only the most important
        // one is announced right now
        WorkoutSummaryHandoff.records += records.map { SessionRecord(setId, workoutExerciseId, it) }
        _newRecord.value = records.firstOrNull()?.let { NewRecordNotice(workoutExerciseId, it) }
    }

    // Reads the workout again from Rust. Screens call it every time they come back into view.
    fun refresh() {
        viewModelScope.launch { load() }
    }

    // `onStarted` runs after the workout exists, so the screen can navigate to it
    fun startWorkout(onStarted: () -> Unit) {
        write(onSuccess = onStarted) { repository.startWorkout(appString(R.string.default_workout_name)) }
    }

    // The exercise that was open the last time this workout was on screen (0: none saved)
    fun openExercise(workout: WorkoutDetail): Long = settings.openExercise(workout.id, workout.startedAt)

    fun rememberOpenExercise(workout: WorkoutDetail, workoutExerciseId: Long) =
        settings.setOpenExercise(workout.id, workout.startedAt, workoutExerciseId)

    // The exercises of this workout in the new order, after one was dragged to another place
    // (the routine keeps its own order)
    fun reorderExercises(newOrder: List<WorkoutExerciseItem>) {
        val ready = _state.value as? WorkoutUiState.Ready ?: return
        val workout = ready.workout ?: return
        // The new order is shown at once; Rust saves it and the workout is read again after
        _state.value = ready.copy(workout = workout.copy(exercises = newOrder))
        write { repository.reorderWorkoutExercises(workout.id, newOrder.map { it.id }) }
    }

    fun addExercise(exerciseId: String) {
        val workout = (_state.value as? WorkoutUiState.Ready)?.workout ?: return
        write { repository.addExerciseToWorkout(workout.id, exerciseId) }
    }

    // Changes which exercise an entry of this workout is. The sets already done stay.
    // If Rust refuses (for example, a timed exercise for an entry that has weight sets),
    // the reason is shown on the workout screen.
    fun replaceExercise(workoutExerciseId: Long, exerciseId: String) {
        write { repository.replaceWorkoutExercise(workoutExerciseId, exerciseId) }
    }

    // The screen sends the raw texts of the fields; the ViewModel turns them into a set
    fun addSet(
        workoutExerciseId: Long,
        logType: LogType,
        perSide: Boolean,
        weightText: String,
        repsText: String,
        repsRightText: String,
        secondsText: String,
        warmUp: Boolean,
        // True for a set added after the exercise was already complete ("One more set"): it
        // rests even on the last exercise, because more work may follow
        extra: Boolean = false
    ) {
        val value = buildSetValue(logType, weightText, repsText, secondsText)
        val repsRight = buildRepsRight(logType, perSide, repsRightText)
        if (value == null || repsRight == INVALID) {
            showMessage(appString(R.string.set_fields_numbers))
            return
        }
        val setType = if (warmUp) SetType.WARM_UP else SetType.NORMAL
        // Rest after a real set (not after a warm-up), as long as the routine says
        _newRecord.value = null
        write(onSuccess = {
            // The set is saved: its countdown (if it had one) is over
            setTimer.cancelFor(workoutExerciseId)
            if (!warmUp) startRest(workoutExerciseId, force = extra)
        }) {
            val setId = repository.addSet(workoutExerciseId, setType, value, repsRight)
            if (!warmUp) announceRecords(setId, workoutExerciseId)
        }
    }

    private fun startRest(workoutExerciseId: Long, force: Boolean = false) {
        val workout = (_state.value as? WorkoutUiState.Ready)?.workout
        val exercise = workout?.exercises?.firstOrNull { it.id == workoutExerciseId }
        // Nothing to rest for after the very last set of the workout (unless it is an extra set)
        if (!force && exercise != null && exercise.id == workout.exercises.last().id && exercise.isDone()) return
        restTimer.start(exercise?.restSeconds ?: settings.defaultRestSeconds.value)
    }

    // The set in front of the user is a planned one (copied from an old workout): save the
    // numbers they see, then confirm it
    fun completePlannedSet(
        setId: Long,
        workoutExerciseId: Long,
        logType: LogType,
        perSide: Boolean,
        weightText: String,
        repsText: String,
        repsRightText: String,
        secondsText: String
    ) {
        val value = buildSetValue(logType, weightText, repsText, secondsText)
        val repsRight = buildRepsRight(logType, perSide, repsRightText)
        if (value == null || repsRight == INVALID) {
            showMessage(appString(R.string.set_fields_numbers))
            return
        }
        _newRecord.value = null
        write(onSuccess = {
            setTimer.cancelFor(workoutExerciseId)
            startRest(workoutExerciseId)
        }) {
            repository.updateSet(setId, SetType.NORMAL, value, repsRight)
            repository.confirmSet(setId)
            announceRecords(setId, workoutExerciseId)
        }
    }

    // Same fields as addSet, for a set that already exists. `onSaved` closes the editor.
    fun updateSet(
        setId: Long,
        logType: LogType,
        perSide: Boolean,
        weightText: String,
        repsText: String,
        repsRightText: String,
        secondsText: String,
        warmUp: Boolean,
        onSaved: () -> Unit
    ) {
        val value = buildSetValue(logType, weightText, repsText, secondsText)
        val repsRight = buildRepsRight(logType, perSide, repsRightText)
        if (value == null || repsRight == INVALID) {
            showMessage(appString(R.string.set_fields_numbers))
            return
        }
        val setType = if (warmUp) SetType.WARM_UP else SetType.NORMAL
        write(onSuccess = onSaved) { repository.updateSet(setId, setType, value, repsRight) }
    }

    fun confirmSet(setId: Long) {
        write(onSuccess = { restTimer.start(settings.defaultRestSeconds.value) }) {
            repository.confirmSet(setId)
        }
    }

    // Starts from a clean slate when a workout is finished
    private fun clearNotices() {
        _newRecord.value = null
    }

    // Deletes now, but remembers the set so "Undo" can bring it back
    fun deleteSet(set: SetEntry) {
        write(onSuccess = { rememberDeleted(set) }) { repository.deleteSet(set.id) }
    }

    fun undoDelete() {
        val set = (_state.value as? WorkoutUiState.Ready)?.deletedSet ?: return
        write { repository.restoreSet(set) }
    }

    // `onFinished` receives the id of the workout, so the screen can open its summary
    fun finishWorkout(onFinished: (Long) -> Unit) {
        val workout = (_state.value as? WorkoutUiState.Ready)?.workout ?: return
        write(onSuccess = {
            restTimer.cancel()
            setTimer.cancel()
            settings.clearOpenExercise()
            clearNotices()
            onFinished(workout.id)
        }) { repository.finishWorkout(workout.id) }
    }

    // Runs a write, reads everything again, and only then tells the screen it worked
    private fun write(onSuccess: () -> Unit = {}, action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (e: StoreException.Validation) {
                // A wrong value (for example 0 reps) is not a crash: keep the screen, say why
                showMessage(storeMessage(e, R.string.invalid_value))
                return@launch
            } catch (e: StoreException) {
                _state.value = WorkoutUiState.Error(storeMessage(e, R.string.db_error))
                return@launch
            }
            load()
            onSuccess()
        }
    }

    private fun rememberDeleted(set: SetEntry) {
        val workout = (_state.value as? WorkoutUiState.Ready)?.workout
        _state.value = WorkoutUiState.Ready(workout, deletedSet = set)
    }

    // Keeps the current workout on screen and adds a message on top of it
    private fun showMessage(message: String) {
        val workout = (_state.value as? WorkoutUiState.Ready)?.workout
        _state.value = WorkoutUiState.Ready(workout, message)
    }

    // Which fields are needed depends on how the exercise is logged. Null = unreadable text.
    private fun buildSetValue(
        logType: LogType,
        weightText: String,
        repsText: String,
        secondsText: String
    ): SetValue? {
        val reps = repsText.trim().toUIntOrNull()
        val seconds = secondsText.trim().toUIntOrNull()
        // Accepts 22.5 and 22,5. Rust stores whole grams, so 22.5 kg becomes 22500 (the unit
        // is the one in use). A negative weight is unreadable.
        val weightGrams = weightText.trim().replace(',', '.').toDoubleOrNull()
            ?.takeIf { it >= 0 }
            ?.let { unitToGrams(it).toUInt() }
        return setValueOf(logType, weightGrams, reps, seconds)
    }

    // The right side of a set counted per side. Null when the reps are counted together;
    // INVALID when the field cannot be read.
    private fun buildRepsRight(logType: LogType, perSide: Boolean, text: String): UInt? {
        if (!perSide || !logType.hasReps) return null
        return text.trim().toUIntOrNull() ?: INVALID
    }


    private suspend fun load() {
        _state.value = try {
            WorkoutUiState.Ready(repository.loadActiveWorkout())
        } catch (e: StoreException) {
            WorkoutUiState.Error(storeMessage(e, R.string.load_workout_failed))
        }
    }

    companion object {
        // Tells Android how to build this ViewModel (it needs the repository)
        val Factory = viewModelFactory {
            initializer {
                val app = riseApplication()
                WorkoutViewModel(app.repository, app.settings, app.restTimer, app.setTimer)
            }
        }
    }
}
