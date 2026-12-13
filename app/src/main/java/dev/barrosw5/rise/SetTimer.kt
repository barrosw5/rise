package dev.barrosw5.rise

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// One timed set that is being counted down (a plank, a stretch...).
data class SetRun(
    // The exercise of the workout this countdown belongs to
    val workoutExerciseId: Long,
    // When the countdown ends (clock time in ms)
    val endsAtMs: Long,
    // What the user committed to: the planned time plus every "+N s". This is what gets logged
    // when the countdown is allowed to finish.
    val totalMs: Long,
    // Length of the countdown that is running now. The ring needs it: after the end, "+30 s"
    // starts a new 30 s countdown, and the ring has to be full again.
    val ringMs: Long
)

// The countdown of a timed set. Like RestTimer, it stores WHEN it ends (a clock time) and not a
// counter in memory, so it stays right if the app is closed or the phone sleeps. It is a
// separate class (and a separate alarm) because the rest screen opens whenever RestTimer has an
// end time, and a set that is being done must not look like a rest.
class SetTimer(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _run = MutableStateFlow(read())
    // Null when no timed set is being counted
    val run: StateFlow<SetRun?> = _run.asStateFlow()

    private fun read(): SetRun? {
        val exerciseId = prefs.getLong(KEY_EXERCISE, 0L)
        if (exerciseId == 0L) return null
        return SetRun(
            workoutExerciseId = exerciseId,
            endsAtMs = prefs.getLong(KEY_END, 0L),
            totalMs = prefs.getLong(KEY_TOTAL, 0L),
            ringMs = prefs.getLong(KEY_RING, 0L)
        )
    }

    private fun save(run: SetRun) {
        prefs.edit()
            .putLong(KEY_EXERCISE, run.workoutExerciseId)
            .putLong(KEY_END, run.endsAtMs)
            .putLong(KEY_TOTAL, run.totalMs)
            .putLong(KEY_RING, run.ringMs)
            .apply()
        _run.value = run
        // A "time is up" from an earlier countdown is old news now
        cancelNotification(context, RestAlarmReceiver.SET_NOTIFICATION_ID)
        scheduleWakeAlarm(context, pendingIntent(), run.endsAtMs)
    }

    fun start(workoutExerciseId: Long, seconds: Int) {
        val ms = seconds * 1000L
        save(SetRun(workoutExerciseId, System.currentTimeMillis() + ms, ms, ms))
    }

    // "+30 s": extends a running countdown, or starts a new one when it already ended
    fun addSeconds(seconds: Int) {
        val current = _run.value ?: return
        val now = System.currentTimeMillis()
        val ms = seconds * 1000L
        val running = current.endsAtMs > now
        save(
            SetRun(
                workoutExerciseId = current.workoutExerciseId,
                endsAtMs = (if (running) current.endsAtMs else now) + ms,
                totalMs = current.totalMs + ms,
                ringMs = if (running) current.ringMs + ms else ms
            )
        )
    }

    // How many seconds of the set were done: the whole committed time when the countdown ran
    // out, or what was done so far when it is stopped early. Never less than 1, because a set
    // of 0 seconds is not valid.
    fun doneSeconds(): Int {
        val current = _run.value ?: return 1
        val remaining = (current.endsAtMs - System.currentTimeMillis()).coerceAtLeast(0L)
        return ((current.totalMs - remaining + 500L) / 1000L).toInt().coerceAtLeast(1)
    }

    fun cancel() {
        if (_run.value == null) return
        prefs.edit().clear().apply()
        _run.value = null
        context.getSystemService(AlarmManager::class.java).cancel(pendingIntent())
        // The set was saved or given up in the app: its notification no longer says anything
        cancelNotification(context, RestAlarmReceiver.SET_NOTIFICATION_ID)
    }

    // Cancels only if the countdown belongs to this exercise (logging a set of another exercise
    // must not kill it)
    fun cancelFor(workoutExerciseId: Long) {
        if (_run.value?.workoutExerciseId == workoutExerciseId) cancel()
    }

    // Another request code than the rest timer's, so the two alarms never replace each other
    private fun pendingIntent(): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, RestAlarmReceiver::class.java).putExtra(RestAlarmReceiver.EXTRA_SET, true),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    companion object {
        const val PREFS = "set_timer"
        const val KEY_END = "ends_at_ms"
        private const val KEY_EXERCISE = "workout_exercise_id"
        private const val KEY_TOTAL = "total_ms"
        private const val KEY_RING = "ring_ms"
        private const val REQUEST_CODE = 2
    }
}
