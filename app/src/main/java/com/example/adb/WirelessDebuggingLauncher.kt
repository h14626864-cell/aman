package com.example.adb

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings

/**
 * Opens the phone's own Wireless debugging screen, where the pairing code lives.
 *
 * The dedicated activity is not exposed by every OEM, so this tries the direct component,
 * then the public action, then the developer-options screen; whichever exists wins.
 */
object WirelessDebuggingLauncher {
    fun open(context: Context): Boolean {
        val candidates = listOf(
            Intent().setComponent(
                ComponentName(
                    "com.android.settings",
                    "com.android.settings.Settings\$WirelessDebuggingActivity"
                )
            ),
            Intent("android.settings.WIRELESS_DEBUGGING_SETTINGS"),
            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
        )
        for (intent in candidates) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return true
            } catch (_: Throwable) {
                // Try the next one.
            }
        }
        return false
    }
}
