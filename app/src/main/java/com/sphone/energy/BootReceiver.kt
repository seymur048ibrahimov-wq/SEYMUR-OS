package com.sphone.energy

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Telefon yenidən başladıqda və ya tətbiq yeniləndikdə xidməti bərpa edir. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON" -> ChargeService.start(context)
        }
    }
}
