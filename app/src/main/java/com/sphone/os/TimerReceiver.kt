package com.sphone.os

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager

/** Saat tətbiqinin taymeri bitəndə zəng səsi ilə xəbər verir. */
class TimerReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        Prefs.store(context).edit().remove("timerEnd").remove("timerTotal").apply()
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel("timer", "Taymer", NotificationManager.IMPORTANCE_HIGH)
        channel.setSound(
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
        )
        channel.enableVibration(true)
        channel.vibrationPattern = longArrayOf(0, 500, 400, 500)
        manager.createNotificationChannel(channel)

        val open = PendingIntent.getActivity(
            context, 41, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = Notification.Builder(context, "timer")
            .setSmallIcon(R.drawable.ic_bolt)
            .setColor(context.getColor(R.color.accent))
            .setContentTitle("Taymer bitdi")
            .setContentText("Səsi dayandırmaq üçün bildirişi silin")
            .setCategory(Notification.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setTimeoutAfter(60_000)
            .setContentIntent(open)
            .build()
        // Bildiriş silinənə qədər səs təkrarlanır
        notification.flags = notification.flags or Notification.FLAG_INSISTENT
        manager.notify(ID, notification)
    }

    private companion object {
        const val ID = 40
    }
}
