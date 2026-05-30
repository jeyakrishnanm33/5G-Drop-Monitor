package com.fivegguard.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.fivegguard.service.NetworkMonitorService
import com.fivegguard.util.Prefs

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val validActions = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED
        )
        if (intent.action !in validActions) return

        // Start the service immediately inside onReceive to maintain the system's
        // foreground service start exemption on Android 12+ (no Handler delay)
        if (Prefs.isServiceEnabled(context)) {
            try {
                NetworkMonitorService.start(context)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
}