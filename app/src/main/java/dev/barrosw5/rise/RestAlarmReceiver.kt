package dev.barrosw5.rise

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

// Android calls this when an alarm goes off, even if the app is closed. There are two alarms:
// the end of the rest between sets, and the end of the countdown of a timed set (the intent
// of that one carries EXTRA_SET).
class RestAlarmReceiver : BroadcastReceiver() {

    @SuppressLint("MissingPermission") // areNotificationsEnabled() below covers it
    override fun onReceive(context: Context, intent: Intent) {
        val forSet = intent.getBooleanExtra(EXTRA_SET, false)

        // The countdown may have been skipped or replaced after this alarm was set
        val prefs = context.getSharedPreferences(
            if (forSet) SetTimer.PREFS else RestTimer.PREFS,
            Context.MODE_PRIVATE
        )
        val endsAt = prefs.getLong(if (forSet) SetTimer.KEY_END else RestTimer.KEY_END, 0L)
        if (endsAt == 0L || endsAt > System.currentTimeMillis() + 2_000) return

        // The texts in the language chosen in the Profile
        val localized = LocaleHelper.wrap(context)
        val channelId = if (forSet) SET_CHANNEL_ID else REST_CHANNEL_ID
        createChannel(context, localized, forSet)
        val manager = NotificationManagerCompat.from(context)
        // False when the user did not allow notifications
        if (!manager.areNotificationsEnabled()) return

        // Opens the workout itself (the "rest is over" screen), not Home. CLEAR_TOP + SINGLE_TOP
        // reuse the app that is already open (it gets the intent in onNewIntent) instead of
        // starting a second copy of it on top.
        val openWorkout = Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_OPEN_WORKOUT, true)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        val openApp = PendingIntent.getActivity(
            context,
            0,
            openWorkout,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(
                localized.getString(if (forSet) R.string.set_finished_title else R.string.rest_finished_title)
            )
            .setContentText(
                localized.getString(if (forSet) R.string.set_finished_text else R.string.rest_finished_text)
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        manager.notify(if (forSet) SET_NOTIFICATION_ID else REST_NOTIFICATION_ID, notification)
    }

    // Since Android 8 every notification needs a channel (the user can mute it by channel)
    private fun createChannel(context: Context, localized: Context, forSet: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            if (forSet) SET_CHANNEL_ID else REST_CHANNEL_ID,
            localized.getString(if (forSet) R.string.set_channel_name else R.string.rest_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = localized.getString(
                if (forSet) R.string.set_channel_description else R.string.rest_channel_description
            )
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        // Set on the intent of the alarm of a timed set
        const val EXTRA_SET = "for_set"
        // Set on the intent that opens the app from a notification: go straight to the workout
        const val EXTRA_OPEN_WORKOUT = "open_workout"
        private const val REST_CHANNEL_ID = "rest_timer"
        private const val SET_CHANNEL_ID = "set_timer"
        // Public so the timers can take their notification away when it is no longer true
        const val REST_NOTIFICATION_ID = 1
        const val SET_NOTIFICATION_ID = 2
    }
}
