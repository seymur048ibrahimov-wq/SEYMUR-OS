package com.sphone.energy

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

/** Batareyanın anlıq vəziyyəti. Məlum olmayan rəqəmlər -1 (istilik üçün -1000) qaytarılır. */
data class BatteryInfo(
    val level: Int,
    val status: String,
    val plug: String,
    val temp: Double,
    val volt: Int,
    val ma: Double,
    val watt: Double,
    val health: String,
    val tech: String,
    val cap: Int,
    val cycles: Int,
    val eta: Int
) {
    val plugged get() = plug != "none"

    fun json(): JSONObject = JSONObject()
        .put("level", level).put("status", status).put("plug", plug).put("plugged", plugged)
        .put("temp", temp).put("volt", volt).put("ma", ma).put("watt", watt)
        .put("health", health).put("tech", tech).put("cap", cap).put("cycles", cycles).put("eta", eta)
}

object Battery {
    fun read(c: Context, changed: Intent? = null): BatteryInfo {
        val app = c.applicationContext
        val i = changed?.takeIf { it.action == Intent.ACTION_BATTERY_CHANGED }
            ?: app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val manager = app.getSystemService(BatteryManager::class.java)

        fun extra(name: String, fallback: Int) = i?.getIntExtra(name, fallback) ?: fallback

        val scale = extra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val level = (extra(BatteryManager.EXTRA_LEVEL, 0) * 100 / scale).coerceIn(0, 100)

        val plug = when (extra(BatteryManager.EXTRA_PLUGGED, 0)) {
            0 -> "none"
            BatteryManager.BATTERY_PLUGGED_AC -> "ac"
            BatteryManager.BATTERY_PLUGGED_USB -> "usb"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "wireless"
            else -> "dock"
        }
        val status = when (extra(BatteryManager.EXTRA_STATUS, 0)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "charging"
            BatteryManager.BATTERY_STATUS_FULL -> "full"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "notcharging"
            else -> "discharging"
        }
        val health = when (extra(BatteryManager.EXTRA_HEALTH, 0)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "overvoltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "cold"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "failure"
            else -> "unknown"
        }

        val rawTemp = extra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        val temp = if (rawTemp == Int.MIN_VALUE) -1000.0 else rawTemp / 10.0
        var volt = extra(BatteryManager.EXTRA_VOLTAGE, -1)
        if (volt in 1..20) volt *= 1000 // bəzi telefonlar volt qaytarır

        val ma = current(app, manager)
        var watt = if (ma >= 0 && volt > 0) volt / 1000.0 * ma / 1000.0 else -1.0
        if (watt > 200) watt = -1.0

        var cap = -1
        val counter = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        if (counter > 0 && level >= 15) {
            val mah = if (counter > 100_000) counter / 1000 else counter
            val full = (mah * 100L / level).toInt()
            if (full in 500..30_000) cap = full
        }

        val cycles = if (Build.VERSION.SDK_INT >= 34) extra(BatteryManager.EXTRA_CYCLE_COUNT, -1) else -1

        var eta = -1
        if (status == "charging") {
            if (Build.VERSION.SDK_INT >= 28) {
                val ms = manager.computeChargeTimeRemaining()
                if (ms > 0) eta = (ms / 60_000L).toInt().coerceAtLeast(1)
            }
            if (eta < 0 && cap > 0 && ma > 100) {
                val minutes = (cap * (100 - level) / 100.0 / ma * 60 * 1.15).roundToInt()
                if (minutes in 1..600) eta = minutes
            }
        }

        return BatteryInfo(
            level, status, plug, temp, volt, ma, watt, health,
            i?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY) ?: "", cap, cycles, eta
        )
    }

    /** Cərəyan mA ilə. Standart µA-dır, amma bəzi istehsalçılar mA qaytarır. */
    private fun current(c: Context, manager: BatteryManager): Double {
        val raw = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        if (raw == Int.MIN_VALUE || raw == 0) return -1.0
        val value = abs(raw.toLong())
        val store = Prefs.store(c)
        var micro = store.getBoolean("microAmps", false)
        if (!micro && value > 12_000) {
            micro = true
            store.edit().putBoolean("microAmps", true).apply()
        }
        val ma = if (micro) value / 1000.0 else value.toDouble()
        return if (ma > 25_000) -1.0 else ma
    }
}
