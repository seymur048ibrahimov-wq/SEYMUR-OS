package com.seymur.os

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.View
import android.view.WindowManager

/**
 * Oxu rejimi: bütün ekranın üstünə isti sarı rəngli şəffaf qat qoyur.
 * "Digər tətbiqlərin üzərində göstər" icazəsi tələb edir. Qat toxunuşları qəbul etmir.
 */
object ReadingFilter {

    private var layer: View? = null

    fun apply(context: Context, on: Boolean, percent: Int) {
        val app = context.applicationContext
        val manager = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (!on || !Settings.canDrawOverlays(app)) {
            remove(manager)
            return
        }
        // Pəncərə şəffaflığı 0.8-dir (Android 12+ toxunuşu buraxsın), 50% sarılıq ≈ 0.22 örtük verir
        val color = Color.argb((percent.coerceIn(0, 100) * 1.4f).toInt(), 255, 168, 0)
        layer?.let {
            it.setBackgroundColor(color)
            return
        }
        val view = View(app)
        view.setBackgroundColor(color)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        params.alpha = 0.8f
        if (Build.VERSION.SDK_INT >= 30) {
            params.fitInsetsTypes = 0
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        try {
            manager.addView(view, params)
            layer = view
        } catch (e: Exception) {
            layer = null
        }
    }

    private fun remove(manager: WindowManager) {
        val view = layer ?: return
        layer = null
        try {
            manager.removeView(view)
        } catch (e: Exception) {
            // Sistem qatı artıq silibsə, edəcək bir şey yoxdur
        }
    }
}
