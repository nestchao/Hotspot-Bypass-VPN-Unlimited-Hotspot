package com.example.hotspot_bypass_vpn

import android.app.AppOpsManager
import android.content.Context
import android.os.Build
import android.os.Process

/** Opens Xiaomi's list of apps that may start by themselves. */
internal const val AUTOSTART_SETTINGS = "miui.intent.action.OP_AUTO_START"

private const val OP_XIAOMI_AUTOSTART = 10008

/**
 * Whether this is a Xiaomi, Redmi or POCO device with "Autostart" off for this app. With it off, the
 * system may not let the VPN's recovery alarm start the app again after it was closed to free memory.
 * There is no public way to ask, so an answer we cannot read counts as "not off".
 */
internal fun isAutostartOff(context: Context): Boolean {
    if (!Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true)) return false
    return try {
        val ops = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val check = AppOpsManager::class.java.getMethod(
            "checkOpNoThrow", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java
        )
        check.invoke(ops, OP_XIAOMI_AUTOSTART, Process.myUid(), context.packageName) != AppOpsManager.MODE_ALLOWED
    } catch (_: Exception) {
        false
    }
}
