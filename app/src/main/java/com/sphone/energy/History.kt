package com.sphone.energy

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max

/** Şarj tarixçəsi: son 100 şarj. */
object History {
    private const val LIMIT = 100

    fun list(c: Context): JSONArray =
        runCatching { JSONArray(Prefs.store(c).getString("history", "[]")) }.getOrDefault(JSONArray())

    private fun active(c: Context): JSONObject? =
        Prefs.store(c).getString("active", null)?.let { runCatching { JSONObject(it) }.getOrNull() }

    private fun save(c: Context, session: JSONObject) =
        Prefs.store(c).edit().putString("active", session.toString()).apply()

    fun begin(c: Context, info: BatteryInfo) {
        if (active(c) != null) return
        save(
            c, JSONObject()
                .put("start", System.currentTimeMillis())
                .put("from", info.level).put("to", info.level).put("plug", info.plug)
                .put("maxTemp", max(info.temp, 0.0)).put("sumW", 0.0).put("countW", 0)
        )
    }

    fun update(c: Context, info: BatteryInfo) {
        val s = active(c) ?: return
        s.put("to", info.level)
        if (info.plugged) s.put("plug", info.plug)
        s.put("maxTemp", max(s.optDouble("maxTemp", 0.0), info.temp))
        if (info.status == "charging" && info.watt > 0) {
            s.put("sumW", s.optDouble("sumW", 0.0) + info.watt)
            s.put("countW", s.optInt("countW") + 1)
        }
        save(c, s)
    }

    fun end(c: Context, info: BatteryInfo) {
        val s = active(c) ?: return
        discard(c)
        val now = System.currentTimeMillis()
        val from = s.optInt("from")
        val to = info.level
        // Qısa və dəyişikliksiz toxunuşlar tarixçəyə düşmür
        if (now - s.optLong("start") < 60_000 && from == to) return
        val count = s.optInt("countW")
        val entry = JSONObject()
            .put("start", s.optLong("start")).put("end", now)
            .put("from", from).put("to", to).put("plug", s.optString("plug"))
            .put("maxTemp", s.optDouble("maxTemp", 0.0))
            .put("avgW", if (count > 0) s.optDouble("sumW") / count else -1.0)
        val old = list(c)
        val fresh = JSONArray()
        for (k in max(0, old.length() - LIMIT + 1) until old.length()) fresh.put(old.get(k))
        fresh.put(entry)
        Prefs.store(c).edit().putString("history", fresh.toString()).apply()
    }

    fun discard(c: Context) = Prefs.store(c).edit().remove("active").apply()

    fun clear(c: Context) = Prefs.store(c).edit().remove("history").apply()
}
