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

// Android calls this when the rest alarm goes off, even if the app is closed
class RestAlarmReceiver : BroadcastReceiver() {

    @SuppressLint("MissingPermission") // areNotificationsEnabled() below covers it
    override fun onReceive(context: Context, intent: Intent) {
        // The rest may have been skipped or replaced after this alarm was set
        val prefs = context.getSharedPreferences(RestTimer.PREFS, Context.MODE_PRIVATE)
        val endsAt = prefs.getLong(RestTimer.KEY_END, 0L)
        if (endsAt == 0L || endsAt > System.currentTimeMillis() + 2_000) return

        // The texts in the language chosen in the Profile
        val localized = LocaleHelper.wrap(context)
        createChannel(context, localized)
        val manager = NotificationManagerCompat.from(context)
        // False when the user did not allow notifications
        if (!manager.areNotificationsEnabled()) return

        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(localized.getString(R.string.rest_finished_title))
            .setContentText(localized.getString(R.string.rest_finished_text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    // Since Android 8 every notification needs a channel (the user can mute it by channel)
    private fun createChannel(context: Context, localized: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            localized.getString(R.string.rest_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply { description = localized.getString(R.string.rest_channel_description) }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private companion object {
        const val CHANNEL_ID = "rest_timer"
        const val NOTIFICATION_ID = 1
    }
}
