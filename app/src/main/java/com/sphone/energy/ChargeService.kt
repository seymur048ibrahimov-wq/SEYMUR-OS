package com.sphone.energy

import android.app.KeyguardManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings

/** Arxa fonda şarjın qoşulub-ayrılmasını izləyir. */
class ChargeService : Service() {

    private var shownState = ""

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> connected()
                Intent.ACTION_POWER_DISCONNECTED -> disconnected()
                Intent.ACTION_BATTERY_CHANGED -> changed(Battery.read(context, intent))
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Notify.channels(this)
        val now = Battery.read(this)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                Notify.SERVICE_ID, Notify.service(this, now),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(Notify.SERVICE_ID, Notify.service(this, now))
        }
        if (now.plugged) History.begin(this, now) else History.discard(this)

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(receiver, filter)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        runCatching { unregisterReceiver(receiver) }
        super.onDestroy()
    }

    private fun flag(name: String) = Prefs.store(this).getBoolean(name, false)
    private fun setFlag(name: String, value: Boolean) = Prefs.store(this).edit().putBoolean(name, value).apply()

    private fun connected() {
        val now = Battery.read(this)
        History.discard(this)
        History.begin(this, now)
        // Artıq hədəfdən yuxarıdırsa, dərhal xəbərdarlıq verməyə ehtiyac yoxdur
        val target = Prefs.int(this, "target")
        setFlag("targetSent", target > 0 && now.level >= target)
        setFlag("heatSent", false)
        Notify.cancel(this, Notify.LOW_ID)
        Notify.plugFeedback(this)
        showScreen()
    }

    private fun disconnected() {
        val now = Battery.read(this)
        History.end(this, now)
        Notify.cancel(this, Notify.SCREEN_ID, Notify.TARGET_ID, Notify.HEAT_ID)
        setFlag("lowSent", now.level <= LOW)
    }

    private fun changed(info: BatteryInfo) {
        if (info.plugged) {
            History.update(this, info)
            val target = Prefs.int(this, "target")
            if (target > 0 && info.level >= target && !flag("targetSent")) {
                setFlag("targetSent", true)
                Notify.alert(this, Notify.TARGET_ID, "Batareya ${info.level}% oldu", "Şarjdan çıxara bilərsiniz.")
            }
        } else if (info.level > LOW + 5) {
            setFlag("lowSent", false)
        } else if (info.level <= LOW && Prefs.bool(this, "low") && !flag("lowSent")) {
            setFlag("lowSent", true)
            Notify.alert(this, Notify.LOW_ID, "Batareya ${info.level}%", "Telefonu şarja qoşun.")
        }

        if (info.temp >= HOT && Prefs.bool(this, "heat") && !flag("heatSent")) {
            setFlag("heatSent", true)
            Notify.alert(
                this, Notify.HEAT_ID, "Batareya qızıb: ${info.temp}°C",
                "Şarjdan çıxarın, çexolu açın və telefonu sərin yerdə saxlayın."
            )
        } else if (info.temp < HOT - 3 && flag("heatSent")) {
            setFlag("heatSent", false)
        }

        val state = "${info.level}:${info.status}"
        if (state != shownState) {
            shownState = state
            Notify.update(this, info)
        }
    }

    private fun showScreen() {
        if (!Prefs.bool(this, "auto")) return
        // Zəng zamanı ekranın qarşısına çıxmırıq
        if (getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL) return
        if (Prefs.bool(this, "onlyLocked") &&
            getSystemService(PowerManager::class.java).isInteractive &&
            !getSystemService(KeyguardManager::class.java).isKeyguardLocked
        ) return

        val intent = ChargeActivity.intent(this, false)
        if (Settings.canDrawOverlays(this)) startActivity(intent) else Notify.screen(this, intent)
    }

    companion object {
        private const val LOW = 20
        private const val HOT = 42.0

        fun start(c: Context) {
            if (!Prefs.bool(c, "enabled")) return
            runCatching { c.startForegroundService(Intent(c, ChargeService::class.java)) }
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, ChargeService::class.java))
            History.discard(c)
        }
    }
}
