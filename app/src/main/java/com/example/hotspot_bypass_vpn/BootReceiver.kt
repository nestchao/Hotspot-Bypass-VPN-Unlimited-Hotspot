package com.example.hotspot_bypass_vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build

/**
 * What to start again after the phone restarts, and the host's address for the VPN.
 *
 * Only the main process writes this file. The services run in other processes and also write
 * "bypass_vpn_prefs", which can put back an old value there: a stopped VPN then started again at boot.
 * Until the first change here, the values that older versions kept in that file still count.
 */
internal object StartAtBoot {
    const val DEFAULT_IP = "192.168.49.1"
    const val DEFAULT_PORT = 8080

    private fun prefs(context: Context) = context.getSharedPreferences("start_at_boot", Context.MODE_PRIVATE)
    private fun old(context: Context) = context.getSharedPreferences("bypass_vpn_prefs", Context.MODE_PRIVATE)

    fun sharing(context: Context) = prefs(context).getBoolean("sharing", old(context).getBoolean("host_was_running", false))
    fun vpn(context: Context) = prefs(context).getBoolean("vpn", old(context).getBoolean("vpn_was_running", false))
    fun ip(context: Context): String =
        prefs(context).getString("ip", null) ?: old(context).getString("last_proxy_ip", null) ?: DEFAULT_IP
    fun port(context: Context) = prefs(context).getInt("port", old(context).getInt("last_proxy_port", DEFAULT_PORT))

    fun saveSharing(context: Context, on: Boolean) = prefs(context).edit().putBoolean("sharing", on).apply()
    fun saveVpn(context: Context, on: Boolean) = prefs(context).edit().putBoolean("vpn", on).apply()

    fun saveAddress(context: Context, ip: String, port: Int) =
        prefs(context).edit().putString("ip", ip).putInt("port", port).apply()
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            if (StartAtBoot.sharing(context)) {
                val band = context.getSharedPreferences("bypass_vpn_prefs", Context.MODE_PRIVATE).getInt("selected_band", 1)
                val hostIntent = Intent(context, HostService::class.java).putExtra("WIFI_BAND", band)
                // Also replaces the old shared password if the app was updated but not opened yet.
                WifiCredentials.loadOrCreate(context).putInto(hostIntent)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(hostIntent)
                } else {
                    context.startService(hostIntent)
                }
            }

            // Android forgets at a restart which app may start a VPN. prepare() claims that again, and is
            // null as long as the user's permission still stands.
            if (StartAtBoot.vpn(context) && VpnService.prepare(context) == null) {
                val vpnIntent = Intent(context, MyVpnServiceTun2Socks::class.java)
                    .putExtra("PROXY_IP", StartAtBoot.ip(context))
                    .putExtra("PROXY_PORT", StartAtBoot.port(context))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(vpnIntent)
                } else {
                    context.startService(vpnIntent)
                }
            }
        }
    }
}