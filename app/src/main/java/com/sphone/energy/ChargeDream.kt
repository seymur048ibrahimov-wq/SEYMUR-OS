package com.sphone.energy

import android.service.dreams.DreamService

/** Ekran qoruyucu: telefon şarjda olarkən ekran sönəndə göstərilir. */
class ChargeDream : DreamService(), Screen.Host {

    private var screen: Screen? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        isScreenBright = false
        screen = Screen(this, "dream", this).also {
            setContentView(it.view)
            it.start()
        }
    }

    override fun onDetachedFromWindow() {
        screen?.destroy()
        screen = null
        super.onDetachedFromWindow()
    }
}
