package com.sphone.os

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/** Bütün ayarlar telefonun özündə saxlanılır. */
object Prefs {
    private val bools = mapOf(
        "enabled" to true, "auto" to true, "onlyLocked" to false, "clock" to true,
        "stats" to true, "sound" to true, "vibrate" to true, "heat" to true, "low" to true
    )
    private val ints = mapOf("duration" to 60, "target" to 80)
    private val strings = mapOf(
        "style" to "battery", "bg" to "dark", "color" to "auto",
        // Əsas ekranda seçilmiş menyu rəngi
        "accent" to "#10a372", "deep" to "#04503a"
    )

    fun store(c: Context): SharedPreferences = c.getSharedPreferences("sphone", Context.MODE_PRIVATE)

    fun bool(c: Context, key: String) = store(c).getBoolean(key, bools.getValue(key))
    fun int(c: Context, key: String) = store(c).getInt(key, ints.getValue(key))
    fun string(c: Context, key: String) = store(c).getString(key, null) ?: strings.getValue(key)

    fun set(c: Context, key: String, value: String) {
        val edit = store(c).edit()
        when (key) {
            in bools -> edit.putBoolean(key, value == "true")
            in ints -> edit.putInt(key, value.toIntOrNull() ?: ints.getValue(key))
            in strings -> edit.putString(key, value)
        }
        edit.apply()
    }

    fun json(c: Context): JSONObject {
        val o = JSONObject()
        bools.keys.forEach { o.put(it, bool(c, it)) }
        ints.keys.forEach { o.put(it, int(c, it)) }
        strings.keys.forEach { o.put(it, string(c, it)) }
        return o
    }
}
