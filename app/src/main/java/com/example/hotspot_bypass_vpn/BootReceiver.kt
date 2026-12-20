package com.example.hotspot_bypass_vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.example.hotspot_bypass_vpn.core.Prefs

/** Starts sharing or the VPN again after a reboot if it was on when the phone turned off. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = Prefs(context)

        if (prefs.hostWasRunning) {
            ContextCompat.startForegroundService(context, Intent(context, HostService::class.java))
        }

        if (prefs.vpnWasRunning) {
            ContextCompat.startForegroundService(context, Intent(context, MyVpnServiceTun2Socks::class.java))
        }
    }
}
