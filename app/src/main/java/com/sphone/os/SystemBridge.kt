package com.sphone.os

import android.app.Activity
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.WallpaperManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.nfc.NfcAdapter
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.AlarmClock
import android.provider.Settings
import android.telephony.TelephonyManager
import android.text.format.DateFormat
import android.util.Base64
import android.view.KeyEvent
import android.webkit.JavascriptInterface
import android.widget.Toast
import org.json.JSONObject
import java.net.Inet4Address
import java.util.Locale
import java.util.TimeZone

/**
 * S Phone Ayarlar və menyu üçün körpü ("Sys" obyekti).
 * Android adi tətbiqə icazə verdiyi dəyərləri birbaşa dəyişir (parlaqlıq, səs, fırlanma, divar kağızı);
 * qalanları (Wi-Fi, Bluetooth və s.) üçün sistemin öz pəncərəsini açır.
 */
class SystemBridge(private val activity: Activity) {

    private val resolver get() = activity.contentResolver
    private val audio by lazy { activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private val notifications by lazy { activity.getSystemService(NotificationManager::class.java) }

    private val streams = mapOf(
        "media" to AudioManager.STREAM_MUSIC,
        "ring" to AudioManager.STREAM_RING,
        "notification" to AudioManager.STREAM_NOTIFICATION,
        "alarm" to AudioManager.STREAM_ALARM,
        "call" to AudioManager.STREAM_VOICE_CALL
    )

    /** Bəzi istehsalçılarda parlaqlığın maksimumu 255 deyil */
    private fun maxBrightness(): Int {
        val res = activity.resources
        val id = res.getIdentifier("config_screenBrightnessSettingMaximum", "integer", "android")
        return if (id > 0) res.getInteger(id).coerceAtLeast(1) else 255
    }

    private inline fun <T> safe(fallback: T, block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        fallback
    }

    private fun system(name: String, fallback: Int): Int = safe(fallback) { Settings.System.getInt(resolver, name, fallback) }

    @JavascriptInterface
    fun state(): String {
        val o = JSONObject()
        o.put("canWrite", Settings.System.canWrite(activity))
        val brightness = system(Settings.System.SCREEN_BRIGHTNESS, maxBrightness() / 2)
        o.put("brightness", (brightness * 100 / maxBrightness()).coerceIn(0, 100))
        o.put("autoBrightness", system(Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == 1)
        o.put("timeout", system(Settings.System.SCREEN_OFF_TIMEOUT, 30000))
        o.put("rotate", system(Settings.System.ACCELEROMETER_ROTATION, 0) == 1)

        o.put(
            "ringer", when (audio.ringerMode) {
                AudioManager.RINGER_MODE_SILENT -> "silent"
                AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
                else -> "normal"
            }
        )
        val volumes = JSONObject()
        streams.forEach { (name, stream) ->
            val max = audio.getStreamMaxVolume(stream).coerceAtLeast(1)
            volumes.put(name, audio.getStreamVolume(stream) * 100 / max)
        }
        o.put("volumes", volumes)
        o.put("playing", audio.isMusicActive)

        o.put("dndAccess", notifications.isNotificationPolicyAccessGranted)
        o.put(
            "dnd", safe(false) {
                val filter = notifications.currentInterruptionFilter
                filter != NotificationManager.INTERRUPTION_FILTER_ALL && filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
            }
        )

        // "unknown": telefon bu məlumatı vermir, "none": cihazda yoxdur
        o.put("bluetooth", safe("unknown") {
            val adapter = (activity.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager?)?.adapter
            if (adapter == null) "none" else if (adapter.isEnabled) "on" else "off"
        })
        o.put("nfc", safe("unknown") {
            val adapter = NfcAdapter.getDefaultAdapter(activity)
            if (adapter == null) "none" else if (adapter.isEnabled) "on" else "off"
        })
        o.put("location", safe(false) {
            val manager = activity.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            if (Build.VERSION.SDK_INT >= 28) manager.isLocationEnabled
            else manager.isProviderEnabled(LocationManager.GPS_PROVIDER) || manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        })
        o.put("secure", safe(false) { (activity.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isDeviceSecure })
        o.put("powerSave", safe(false) { (activity.getSystemService(Context.POWER_SERVICE) as PowerManager).isPowerSaveMode })

        val telephony = activity.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager?
        o.put("operator", safe("") { telephony?.networkOperatorName ?: "" })
        o.put("sim", safe("unknown") {
            when (telephony?.simState) {
                TelephonyManager.SIM_STATE_READY -> "ready"
                TelephonyManager.SIM_STATE_ABSENT -> "absent"
                TelephonyManager.SIM_STATE_PIN_REQUIRED, TelephonyManager.SIM_STATE_PUK_REQUIRED -> "locked"
                else -> "unknown"
            }
        })

        var ip = ""
        var wifi = false
        safe(Unit) {
            val connectivity = activity.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = connectivity.activeNetwork ?: return@safe
            wifi = connectivity.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            ip = connectivity.getLinkProperties(network)?.linkAddresses
                ?.map { it.address }?.firstOrNull { it is Inet4Address }?.hostAddress ?: ""
        }
        o.put("wifi", wifi).put("ip", ip)

        o.put("clock24", DateFormat.is24HourFormat(activity))
        o.put("language", Locale.getDefault().let { it.getDisplayName(it) })
        o.put("timezone", TimeZone.getDefault().id)
        return o.toString()
    }

    // ---------------- Birbaşa dəyişən ayarlar ----------------

    @JavascriptInterface
    fun requestWrite() = open(
        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.fromParts("package", activity.packageName, null))
    )

    private fun write(name: String, value: Int): Boolean =
        if (!Settings.System.canWrite(activity)) false
        else safe(false) { Settings.System.putInt(resolver, name, value) }

    @JavascriptInterface
    fun setBrightness(percent: Int): Boolean {
        if (!Settings.System.canWrite(activity)) return false
        write(Settings.System.SCREEN_BRIGHTNESS_MODE, 0)
        // 0 ekranı tam qaraltdığı üçün ən azı 1%
        return write(Settings.System.SCREEN_BRIGHTNESS, (percent.coerceIn(1, 100) * maxBrightness() / 100).coerceAtLeast(1))
    }

    @JavascriptInterface
    fun setAutoBrightness(on: Boolean): Boolean = write(Settings.System.SCREEN_BRIGHTNESS_MODE, if (on) 1 else 0)

    @JavascriptInterface
    fun setTimeout(milliseconds: Int): Boolean =
        write(Settings.System.SCREEN_OFF_TIMEOUT, milliseconds.coerceIn(15000, 1800000))

    @JavascriptInterface
    fun setRotate(on: Boolean): Boolean = write(Settings.System.ACCELEROMETER_ROTATION, if (on) 1 else 0)

    @JavascriptInterface
    fun setStream(name: String, percent: Int) {
        val stream = streams[name] ?: return
        safe(Unit) {
            val max = audio.getStreamMaxVolume(stream)
            audio.setStreamVolume(stream, (percent.coerceIn(0, 100) * max + 50) / 100, 0)
        }
    }

    @JavascriptInterface
    fun requestDnd() = open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))

    /** Səssiz rejim "Narahat etməyin" icazəsi tələb edir; false qayıdarsa icazə istənməlidir */
    @JavascriptInterface
    fun setRinger(mode: String): Boolean = safe(false) {
        audio.ringerMode = when (mode) {
            "silent" -> AudioManager.RINGER_MODE_SILENT
            "vibrate" -> AudioManager.RINGER_MODE_VIBRATE
            else -> AudioManager.RINGER_MODE_NORMAL
        }
        true
    }

    @JavascriptInterface
    fun setDnd(on: Boolean): Boolean {
        if (!notifications.isNotificationPolicyAccessGranted) return false
        return safe(false) {
            notifications.setInterruptionFilter(
                if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL
            )
            true
        }
    }

    /** Hazırda işləyən musiqi tətbiqinə qulaqlıq düyməsi kimi əmr göndərilir */
    @JavascriptInterface
    fun media(command: String) {
        val code = when (command) {
            "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    @JavascriptInterface
    fun vibrate() = safe(Unit) {
        @Suppress("DEPRECATION")
        val vibrator = activity.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        vibrator.vibrate(VibrationEffect.createOneShot(180, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    /** S Phone divar kağızını Android-in kilid və ya əsas ekranına yazır. target: lock | home | both */
    @JavascriptInterface
    fun setWallpaper(data: String, target: String) {
        Thread {
            val done = safe(false) {
                val bytes = Base64.decode(data.substringAfter(","), Base64.DEFAULT)
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@safe false
                val flags = when (target) {
                    "lock" -> WallpaperManager.FLAG_LOCK
                    "home" -> WallpaperManager.FLAG_SYSTEM
                    else -> WallpaperManager.FLAG_LOCK or WallpaperManager.FLAG_SYSTEM
                }
                val result = WallpaperManager.getInstance(activity).setBitmap(bitmap, null, true, flags)
                bitmap.recycle()
                result != 0
            }
            toast(if (done) "Divar kağızı qoyuldu" else "Divar kağızını qoymaq alınmadı")
        }.start()
    }

    // ---------------- Android-in öz ekranları ----------------

    private fun intentsFor(name: String): List<Intent> {
        fun action(value: String) = Intent(value)
        val q = Build.VERSION.SDK_INT >= 29
        return when (name) {
            "internet" -> listOfNotNull(
                if (q) action(Settings.Panel.ACTION_INTERNET_CONNECTIVITY) else null, action(Settings.ACTION_WIRELESS_SETTINGS)
            )
            "wifi" -> listOfNotNull(if (q) action(Settings.Panel.ACTION_WIFI) else null, action(Settings.ACTION_WIFI_SETTINGS))
            "nfc" -> listOfNotNull(if (q) action(Settings.Panel.ACTION_NFC) else null, action(Settings.ACTION_NFC_SETTINGS))
            "volume" -> listOfNotNull(if (q) action(Settings.Panel.ACTION_VOLUME) else null, action(Settings.ACTION_SOUND_SETTINGS))
            "bluetooth" -> listOf(action(Settings.ACTION_BLUETOOTH_SETTINGS))
            "hotspot" -> listOf(action("android.settings.TETHER_SETTINGS"), action(Settings.ACTION_WIRELESS_SETTINGS))
            "operator" -> listOf(action(Settings.ACTION_NETWORK_OPERATOR_SETTINGS), action(Settings.ACTION_WIRELESS_SETTINGS))
            "datausage" -> listOfNotNull(
                if (Build.VERSION.SDK_INT >= 28) action(Settings.ACTION_DATA_USAGE_SETTINGS) else null,
                action(Settings.ACTION_WIRELESS_SETTINGS)
            )
            "notifications" -> listOf(action("android.settings.NOTIFICATION_SETTINGS"), action(Settings.ACTION_SETTINGS))
            "dnd" -> listOf(action("android.settings.ZEN_MODE_SETTINGS"), action(Settings.ACTION_SOUND_SETTINGS))
            "defaultApps" -> listOf(action(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS), action(Settings.ACTION_APPLICATION_SETTINGS))
            "allApps" -> listOf(action(Settings.ACTION_APPLICATION_SETTINGS))
            "security" -> listOf(action(Settings.ACTION_SECURITY_SETTINGS))
            "biometric" -> listOfNotNull(
                if (Build.VERSION.SDK_INT >= 30) action(Settings.ACTION_BIOMETRIC_ENROLL) else null,
                action(Settings.ACTION_SECURITY_SETTINGS)
            )
            "locale" -> listOf(action(Settings.ACTION_LOCALE_SETTINGS))
            "date" -> listOf(action(Settings.ACTION_DATE_SETTINGS))
            "keyboard" -> listOf(action(Settings.ACTION_INPUT_METHOD_SETTINGS))
            "accessibility" -> listOf(action(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            "accounts" -> listOf(action(Settings.ACTION_SYNC_SETTINGS))
            "developer" -> listOf(action(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS), action(Settings.ACTION_DEVICE_INFO_SETTINGS))
            "update" -> listOf(action("android.settings.SYSTEM_UPDATE_SETTINGS"), action(Settings.ACTION_DEVICE_INFO_SETTINGS))
            "batterysaver" -> listOf(action(Settings.ACTION_BATTERY_SAVER_SETTINGS))
            "textsize" -> listOf(action(Settings.ACTION_DISPLAY_SETTINGS))
            "gestures" -> listOf(action("com.android.settings.GESTURE_NAVIGATION_SETTINGS"), action(Settings.ACTION_DISPLAY_SETTINGS))
            "alarm" -> listOf(action(AlarmClock.ACTION_SHOW_ALARMS))
            "calculator" -> listOf(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR))
            else -> listOf(action(Settings.ACTION_SETTINGS))
        }
    }

    /** Adı verilən sistem pəncərəsini açır; birincisi telefonda yoxdursa ehtiyat variant sınanır */
    @JavascriptInterface
    fun panel(name: String) {
        activity.runOnUiThread {
            val opened = intentsFor(name).any { intent ->
                safe(false) {
                    activity.startActivity(intent)
                    true
                }
            }
            if (!opened) toast("Bu telefonda açıla bilmədi")
        }
    }

    private fun open(intent: Intent) {
        activity.runOnUiThread {
            if (!safe(false) { activity.startActivity(intent); true }) toast("Bu telefonda açıla bilmədi")
        }
    }

    private fun toast(message: String) {
        activity.runOnUiThread { Toast.makeText(activity, message, Toast.LENGTH_SHORT).show() }
    }
}
