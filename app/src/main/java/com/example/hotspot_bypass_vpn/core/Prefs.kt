package com.example.hotspot_bypass_vpn.core

import android.content.Context
import android.content.SharedPreferences

/**
 * Typed access to the app's saved settings. The file name and every key are the same as in
 * v6.x, so an update keeps the saved Wi-Fi name, password, band and last host address.
 */
class Prefs(context: Context) {

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    var wifiSsid: String
        get() = sp.getString(KEY_WIFI_SSID, DEFAULT_SSID) ?: DEFAULT_SSID
        set(value) = sp.edit().putString(KEY_WIFI_SSID, value).apply()

    var wifiPassword: String
        get() = sp.getString(KEY_WIFI_PASSWORD, DEFAULT_PASSWORD) ?: DEFAULT_PASSWORD
        set(value) = sp.edit().putString(KEY_WIFI_PASSWORD, value).apply()

    /** Band picked on the Share screen: [BAND_2_4_GHZ] or [BAND_5_GHZ]. */
    var selectedBand: Int
        get() = sp.getInt(KEY_SELECTED_BAND, BAND_2_4_GHZ)
        set(value) = sp.edit().putInt(KEY_SELECTED_BAND, value).apply()

    /** Band the host service last started with; used when the system restarts it. */
    var lastWifiBand: Int
        get() = sp.getInt(KEY_LAST_WIFI_BAND, BAND_2_4_GHZ)
        set(value) = sp.edit().putInt(KEY_LAST_WIFI_BAND, value).apply()

    var lastProxyIp: String
        get() = sp.getString(KEY_LAST_PROXY_IP, DEFAULT_HOST_IP) ?: DEFAULT_HOST_IP
        set(value) = sp.edit().putString(KEY_LAST_PROXY_IP, value).apply()

    var lastProxyPort: Int
        get() = sp.getInt(KEY_LAST_PROXY_PORT, DEFAULT_PORT)
        set(value) = sp.edit().putInt(KEY_LAST_PROXY_PORT, value).apply()

    /** Written by HostService while it runs. */
    var hostRunningFlag: Boolean
        get() = sp.getBoolean(KEY_HOST_RUNNING_FLAG, false)
        set(value) = sp.edit().putBoolean(KEY_HOST_RUNNING_FLAG, value).apply()

    /** Written by the VPN service while it runs. */
    var vpnRunningFlag: Boolean
        get() = sp.getBoolean(KEY_VPN_RUNNING_FLAG, false)
        set(value) = sp.edit().putBoolean(KEY_VPN_RUNNING_FLAG, value).apply()

    /** The user turned sharing on and has not turned it off; read by BootReceiver. */
    var hostWasRunning: Boolean
        get() = sp.getBoolean(KEY_HOST_WAS_RUNNING, false)
        set(value) = sp.edit().putBoolean(KEY_HOST_WAS_RUNNING, value).apply()

    /** The user connected the VPN and has not disconnected; read by BootReceiver. */
    var vpnWasRunning: Boolean
        get() = sp.getBoolean(KEY_VPN_WAS_RUNNING, false)
        set(value) = sp.edit().putBoolean(KEY_VPN_WAS_RUNNING, value).apply()

    var guideSeen: Boolean
        get() = sp.getBoolean(KEY_GUIDE_SEEN, false)
        set(value) = sp.edit().putBoolean(KEY_GUIDE_SEEN, value).apply()

    companion object {
        const val FILE_NAME = "bypass_vpn_prefs"

        const val KEY_WIFI_SSID = "wifi_ssid"
        const val KEY_WIFI_PASSWORD = "wifi_password"
        const val KEY_SELECTED_BAND = "selected_band"
        const val KEY_LAST_WIFI_BAND = "last_wifi_band"
        const val KEY_LAST_PROXY_IP = "last_proxy_ip"
        const val KEY_LAST_PROXY_PORT = "last_proxy_port"
        const val KEY_HOST_RUNNING_FLAG = "host_is_running_flag"
        const val KEY_VPN_RUNNING_FLAG = "vpn_is_running_flag"
        const val KEY_HOST_WAS_RUNNING = "host_was_running"
        const val KEY_VPN_WAS_RUNNING = "vpn_was_running"
        const val KEY_GUIDE_SEEN = "guide_seen"

        const val DEFAULT_SSID = "DIRECT-HotspotBypass"
        const val DEFAULT_PASSWORD = "87654321"
        const val DEFAULT_HOST_IP = "192.168.49.1"
        const val DEFAULT_PORT = 8080

        const val BAND_2_4_GHZ = 1
        const val BAND_5_GHZ = 2
    }
}
