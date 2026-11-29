package com.sphone.energy

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager

/** Şarja qoşanda kilid ekranının üstündə açılan görünüş. */
class ChargeActivity : Activity(), Screen.Host {

    private lateinit var screen: Screen
    private var preview = false
    private val handler = Handler(Looper.getMainLooper())
    private val leave = Runnable { close() }

    private val plugReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (preview) return
            handler.removeCallbacks(leave)
            if (intent.action == Intent.ACTION_POWER_DISCONNECTED) handler.postDelayed(leave, 1600)
        }
    }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preview = intent.getBooleanExtra(PREVIEW, false)

        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        if (Prefs.string(this, "bg") == "light") window.setBackgroundDrawable(ColorDrawable(Color.WHITE))

        screen = Screen(this, if (preview) "preview" else "charge", this)
        setContentView(screen.view)
        Notify.cancel(this, Notify.SCREEN_ID)

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(plugReceiver, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(plugReceiver, filter)

        // Bildirişdən gec açılıbsa və şarj artıq ayrılıbsa, bağlanır
        if (!preview) handler.postDelayed({ if (!Battery.read(this).plugged) close() }, 3000)
    }

    /** Sınaq görünüşü açıq ikən şarj qoşulsa, əsl şarj ekranına keçir. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (preview && !intent.getBooleanExtra(PREVIEW, false)) {
            setIntent(intent)
            recreate()
        }
    }

    override fun onStart() {
        super.onStart()
        screen.start()
    }

    override fun onStop() {
        screen.stop()
        super.onStop()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(plugReceiver) }
        screen.destroy()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideBars()
    }

    @Suppress("DEPRECATION")
    private fun hideBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    /** Ana ekran düyməsi basılanda şarj görünüşü arxada qalmır. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = screen.back { finish() }

    @Suppress("DEPRECATION")
    override fun close() {
        finish()
        overridePendingTransition(0, android.R.anim.fade_out)
    }

    override fun dim(on: Boolean) {
        window.attributes = window.attributes.apply {
            screenBrightness = if (on) 0.08f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
    }

    companion object {
        private const val PREVIEW = "preview"

        fun intent(c: Context, preview: Boolean): Intent = Intent(c, ChargeActivity::class.java)
            .putExtra(PREVIEW, preview)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
    }
}
