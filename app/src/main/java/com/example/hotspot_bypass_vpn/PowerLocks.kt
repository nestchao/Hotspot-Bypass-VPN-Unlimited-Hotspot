package com.example.hotspot_bypass_vpn

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build

/**
 * Creates a Wi-Fi lock that keeps Wi-Fi out of power-save mode.
 *
 * WIFI_MODE_FULL_HIGH_PERF does nothing from Android 14 (API 34). LOW_LATENCY replaces it there;
 * Android applies it only while the app is in the foreground with the screen on, which also
 * means it stops costing battery once the screen is off.
 */
@Suppress("DEPRECATION")
internal fun createWifiLock(context: Context, tag: String): WifiManager.WifiLock {
    val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        WifiManager.WIFI_MODE_FULL_LOW_LATENCY
    } else {
        WifiManager.WIFI_MODE_FULL_HIGH_PERF
    }
    return wm.createWifiLock(mode, tag).apply { setReferenceCounted(false) }
}
