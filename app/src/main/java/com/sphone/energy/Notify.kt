package com.sphone.energy

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator

object Notify {
    const val SERVICE_ID = 1
    const val SCREEN_ID = 2
    const val TARGET_ID = 3
    const val HEAT_ID = 4
    const val LOW_ID = 5

    private const val SERVICE = "service"
    private const val ALERTS = "alerts"
    private const val SCREEN = "screen"

    private fun manager(c: Context) = c.getSystemService(NotificationManager::class.java)

    fun channels(c: Context) {
        val service = NotificationChannel(SERVICE, "Arxa fon xidməti", NotificationManager.IMPORTANCE_LOW)
        service.setShowBadge(false)
        val alerts = NotificationChannel(ALERTS, "Batareya xəbərdarlıqları", NotificationManager.IMPORTANCE_HIGH)
        alerts.enableVibration(true)
        val screen = NotificationChannel(SCREEN, "Şarj ekranı", NotificationManager.IMPORTANCE_HIGH)
        screen.setSound(null, null)
        manager(c).createNotificationChannels(listOf(service, alerts, screen))
    }

    private fun open(c: Context, intent: Intent, request: Int): PendingIntent = PendingIntent.getActivity(
        c, request, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun base(c: Context, channel: String, title: String, text: String) = Notification.Builder(c, channel)
        .setSmallIcon(R.drawable.ic_bolt)
        .setColor(c.getColor(R.color.accent))
        .setContentTitle(title)
        .setContentText(text)

    fun service(c: Context, info: BatteryInfo): Notification {
        val text = when (info.status) {
            "charging" -> "Doldurulur · ${info.level}%"
            "full" -> "Tam doldu · ${info.level}%"
            else -> "Batareya ${info.level}%"
        }
        return base(c, SERVICE, "S Phone Enerji", text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open(c, Intent(c, MainActivity::class.java), 10))
            .build()
    }

    fun update(c: Context, info: BatteryInfo) = manager(c).notify(SERVICE_ID, service(c, info))

    fun alert(c: Context, id: Int, title: String, text: String) {
        val n = base(c, ALERTS, title, text)
            .setAutoCancel(true)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open(c, Intent(c, MainActivity::class.java), 10 + id))
            .build()
        manager(c).notify(id, n)
    }

    /** Üst-üstə göstərmə icazəsi yoxdursa, ekranı bildirişlə təklif edirik. */
    fun screen(c: Context, intent: Intent) {
        val n = base(c, SCREEN, "Şarj qoşuldu", "Şarj ekranını açmaq üçün toxunun")
            .setAutoCancel(true)
            .setTimeoutAfter(60_000)
            .setContentIntent(open(c, intent, 20))
            .build()
        manager(c).notify(SCREEN_ID, n)
    }

    fun cancel(c: Context, vararg ids: Int) = ids.forEach { manager(c).cancel(it) }

    @Suppress("DEPRECATION")
    fun plugFeedback(c: Context) {
        val ringer = c.getSystemService(AudioManager::class.java).ringerMode
        if (Prefs.bool(c, "sound") && ringer == AudioManager.RINGER_MODE_NORMAL) {
            runCatching {
                val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70)
                tone.startTone(ToneGenerator.TONE_PROP_ACK, 300)
                Handler(Looper.getMainLooper()).postDelayed({ tone.release() }, 600)
            }
        }
        if (Prefs.bool(c, "vibrate") && ringer != AudioManager.RINGER_MODE_SILENT) {
            val vibrator = c.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build()
            runCatching {
                vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 40, 80, 70), -1), attributes)
            }
        }
    }
}
