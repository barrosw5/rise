package dev.barrosw5.rise

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// The rest between sets. It stores WHEN the rest ends (a clock time), not a counter that
// counts down in memory. So it stays right if the app is closed or the phone sleeps:
// the screen just does "end time - now". An alarm wakes the phone to notify at the end.
class RestTimer(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _endsAtMs = MutableStateFlow(prefs.getLong(KEY_END, 0L))
    // 0 means "no rest running"
    val endsAtMs: StateFlow<Long> = _endsAtMs.asStateFlow()

    private val _totalMs = MutableStateFlow(prefs.getLong(KEY_TOTAL, 0L))
    // How long this rest is in total (grows with "+30 s"). The countdown ring needs it.
    val totalMs: StateFlow<Long> = _totalMs.asStateFlow()

    fun start(seconds: Int) {
        setTotal(seconds * 1000L)
        setEnd(System.currentTimeMillis() + seconds * 1000L)
    }

    // The "+30 s" button: extends a running rest, or starts one
    fun addSeconds(seconds: Int) {
        val current = _endsAtMs.value
        val now = System.currentTimeMillis()
        val running = current > now
        setTotal(if (running) _totalMs.value + seconds * 1000L else seconds * 1000L)
        setEnd((if (running) current else now) + seconds * 1000L)
    }

    fun cancel() {
        prefs.edit().putLong(KEY_END, 0L).putLong(KEY_TOTAL, 0L).apply()
        _endsAtMs.value = 0L
        _totalMs.value = 0L
        alarmManager().cancel(pendingIntent())
        // The rest was ended in the app (Continue, Skip, another exercise): a "rest is over"
        // left in the notification shade would only point at a moment that is gone
        cancelNotification(context, RestAlarmReceiver.REST_NOTIFICATION_ID)
    }

    private fun setTotal(totalMs: Long) {
        prefs.edit().putLong(KEY_TOTAL, totalMs).apply()
        _totalMs.value = totalMs
    }

    private fun setEnd(endMs: Long) {
        prefs.edit().putLong(KEY_END, endMs).apply()
        _endsAtMs.value = endMs
        // A new rest (or more time on this one): the notice of the previous rest is old
        cancelNotification(context, RestAlarmReceiver.REST_NOTIFICATION_ID)
        schedule(endMs)
    }

    private fun schedule(endMs: Long) = scheduleWakeAlarm(context, pendingIntent(), endMs)

    private fun alarmManager(): AlarmManager = context.getSystemService(AlarmManager::class.java)

    // The same PendingIntent every time, so scheduling again replaces the old alarm
    private fun pendingIntent(): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, RestAlarmReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    companion object {
        const val PREFS = "rest_timer"
        const val KEY_END = "ends_at_ms"
        const val KEY_TOTAL = "total_ms"
        private const val REQUEST_CODE = 1
    }
}

// Removes one of the app's notifications, if it is showing
fun cancelNotification(context: Context, id: Int) {
    NotificationManagerCompat.from(context).cancel(id)
}

// Wakes the phone at `endMs` to run `pending` (used by the rest timer and the set timer).
// An exact alarm needs the user's permission on recent Android versions. Without it, the
// system still delivers the alarm, but it may be a little late.
fun scheduleWakeAlarm(context: Context, pending: PendingIntent, endMs: Long) {
    val alarms = context.getSystemService(AlarmManager::class.java)
    val canBeExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
    try {
        if (canBeExact) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endMs, pending)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endMs, pending)
        }
    } catch (_: SecurityException) {
        // The permission was taken away meanwhile: use the inexact alarm
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endMs, pending)
    }
}
