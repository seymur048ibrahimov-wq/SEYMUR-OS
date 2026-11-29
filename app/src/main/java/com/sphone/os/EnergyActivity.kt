package com.sphone.os

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View

/** "Enerji" bölməsi: batareya, şarj tarixçəsi və şarj ekranının ayarları. */
class EnergyActivity : Activity(), Screen.Host {

    private lateinit var screen: Screen

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        screen = Screen(this, "main", this)
        setContentView(screen.view)
        Notify.channels(this)
    }

    override fun onStart() {
        super.onStart()
        screen.start()
    }

    override fun onResume() {
        super.onResume()
        ChargeService.start(this)
        screen.resume()
    }

    override fun onStop() {
        screen.stop()
        super.onStop()
    }

    override fun onDestroy() {
        screen.destroy()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = screen.back { finish() }

    override fun preview() = startActivity(ChargeActivity.intent(this, true))

    override fun close() = finish()

    override fun permission(name: String) {
        val self = Uri.parse("package:$packageName")
        when (name) {
            "overlay" -> open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, self))
            "battery" -> open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            "appinfo" -> open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, self))
            "dream" -> open(Intent(Settings.ACTION_DREAM_SETTINGS))
            "notif" ->
                if (Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFICATIONS)
                else openNotificationSettings()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == NOTIFICATIONS) {
            val denied = grantResults.firstOrNull() == PackageManager.PERMISSION_DENIED
            // Sistem artıq soruşmursa, ayarları açırıq
            if (denied && Build.VERSION.SDK_INT >= 33 &&
                !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
            ) openNotificationSettings()
            screen.resume()
        }
    }

    private fun openNotificationSettings() = open(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
    )

    private fun open(intent: Intent) {
        runCatching { startActivity(intent) }
            .onFailure { runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) } }
    }

    private companion object {
        const val NOTIFICATIONS = 1
    }
}
