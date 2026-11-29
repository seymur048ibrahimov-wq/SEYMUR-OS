package com.sphone.os

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONObject

/** Görünüş assets/index.html faylıdır; bu sinif onu telefonun məlumatları ilə bağlayır. */
@SuppressLint("SetJavaScriptEnabled")
class Screen(private val context: Context, private val screenMode: String, private val host: Host) {

    interface Host {
        fun close() {}
        fun dim(on: Boolean) {}
        fun permission(name: String) {}
        fun preview() {}
    }

    val view = WebView(context)

    private val handler = Handler(Looper.getMainLooper())
    private var ready = false
    private var registered = false
    private var insetTop = 0
    private var insetBottom = 0

    private val tick = object : Runnable {
        override fun run() {
            push(null)
            handler.postDelayed(this, 2000)
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> js("window.onPlug && window.onPlug(true)")
                Intent.ACTION_POWER_DISCONNECTED -> js("window.onPlug && window.onPlug(false)")
                else -> push(intent)
            }
        }
    }

    init {
        val dark = screenMode != "main" && Prefs.string(context, "bg") == "dark"
        view.setBackgroundColor(if (dark) Color.BLACK else Color.parseColor("#F4F6F5"))
        view.settings.javaScriptEnabled = true
        view.settings.textZoom = 100
        view.isVerticalScrollBarEnabled = false
        view.overScrollMode = View.OVER_SCROLL_NEVER
        view.isHapticFeedbackEnabled = false
        view.setOnLongClickListener { true }
        view.setOnApplyWindowInsetsListener { v, insets ->
            readInsets(insets)
            v.onApplyWindowInsets(insets)
        }
        view.addJavascriptInterface(Bridge(), "Android")
        view.loadUrl("file:///android_asset/enerji.html")
    }

    @Suppress("DEPRECATION")
    private fun readInsets(insets: WindowInsets) {
        val density = context.resources.displayMetrics.density
        var top: Int
        val bottom: Int
        if (Build.VERSION.SDK_INT >= 30) {
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            top = bars.top
            bottom = bars.bottom
        } else {
            top = insets.systemWindowInsetTop
            bottom = insets.systemWindowInsetBottom
        }
        if (Build.VERSION.SDK_INT >= 28) top = maxOf(top, insets.displayCutout?.safeInsetTop ?: 0)
        insetTop = (top / density).toInt()
        insetBottom = (bottom / density).toInt()
        pushInsets()
    }

    private fun js(code: String) {
        if (ready) view.evaluateJavascript(code, null)
    }

    private fun pushInsets() =
        js("window.onInsets && window.onInsets($insetTop, $insetBottom, ${Gestures.system(context)})")

    private fun push(intent: Intent?) {
        if (ready) js("window.onBattery && window.onBattery(${Battery.read(context, intent).json()})")
    }

    fun start() {
        if (!registered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_BATTERY_CHANGED)
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
            }
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else context.registerReceiver(receiver, filter)
            registered = true
        }
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    fun stop() {
        handler.removeCallbacks(tick)
        if (registered) {
            runCatching { context.unregisterReceiver(receiver) }
            registered = false
        }
    }

    fun resume() = js("window.onResumeApp && window.onResumeApp()")

    fun back(unhandled: () -> Unit) {
        if (!ready) return unhandled()
        view.evaluateJavascript("window.onBack && window.onBack()") { if (it != "true") unhandled() }
    }

    fun destroy() {
        stop()
        ready = false
        view.destroy()
    }

    private fun permissions(): JSONObject = JSONObject()
        .put("sdk", Build.VERSION.SDK_INT)
        .put("overlay", Settings.canDrawOverlays(context))
        .put("notif", context.getSystemService(NotificationManager::class.java).areNotificationsEnabled())
        .put(
            "battery",
            context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
        )

    inner class Bridge {
        @JavascriptInterface fun mode(): String = screenMode
        @JavascriptInterface fun settings(): String = Prefs.json(context).toString()
        @JavascriptInterface fun battery(): String = Battery.read(context).json().toString()
        @JavascriptInterface fun history(): String = History.list(context).toString()
        @JavascriptInterface fun permissions(): String = this@Screen.permissions().toString()

        @JavascriptInterface
        fun setSetting(key: String, value: String) {
            Prefs.set(context, key, value)
            if (key == "enabled") handler.post {
                if (value == "true") ChargeService.start(context) else ChargeService.stop(context)
            }
        }

        @JavascriptInterface fun clearHistory() = History.clear(context)
        @JavascriptInterface fun permission(name: String) { handler.post { host.permission(name) } }
        @JavascriptInterface fun preview() { handler.post { host.preview() } }
        @JavascriptInterface fun close() { handler.post { host.close() } }
        @JavascriptInterface fun dim(on: Boolean) { handler.post { host.dim(on) } }

        @JavascriptInterface
        fun ready() {
            handler.post {
                this@Screen.ready = true
                pushInsets()
                push(null)
            }
        }
    }
}
