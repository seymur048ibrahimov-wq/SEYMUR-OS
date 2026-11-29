package com.sphone.os

import android.content.Context

object Gestures {
    /** Telefonda Android-in tam ekran jestləri açıqdırmı (2 = jest naviqasiyası) */
    fun system(c: Context): Boolean {
        val id = c.resources.getIdentifier("config_navBarInteractionMode", "integer", "android")
        return id > 0 && c.resources.getInteger(id) == 2
    }
}
