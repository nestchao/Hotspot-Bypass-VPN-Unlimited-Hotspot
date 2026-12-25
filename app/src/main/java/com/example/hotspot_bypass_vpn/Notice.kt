package com.example.hotspot_bypass_vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat

/** The two notifications that stay while a service runs. A tap opens the app on the right page. */
internal enum class Notice(val id: Int, private val channel: String, private val channelName: String, val tab: Int, private val stop: String) {
    VPN(1, "vpn_channel", "VPN", 1, "Stop VPN"),
    SHARING(2, "host_service_channel", "Sharing", 0, "Stop sharing");

    /** [since] is when the service began to work; the notification then counts the time. */
    fun build(context: Context, title: String, text: String, since: Long? = null): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(channel, channelName, NotificationManager.IMPORTANCE_LOW))
        }
        // As the app's icon does it, so that an open app comes to the front as it was left.
        val open = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_TAB, tab)
        val end = Intent(context, StopReceiver::class.java).setAction(name)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notice)
            .setColor(0xFF1D56D8.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(PendingIntent.getActivity(context, id, open, flags))
            .addAction(0, stop, PendingIntent.getBroadcast(context, id, end, flags))
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setShowWhen(since != null)
            .setUsesChronometer(since != null)
            .setWhen(since ?: 0)
            .build()
    }

    fun show(context: Context, title: String, text: String, since: Long? = null) =
        context.getSystemService(NotificationManager::class.java).notify(id, build(context, title, text, since))

    companion object {
        const val EXTRA_TAB = "tab"
    }
}

/**
 * The stop buttons in the notifications. It runs in the app's main process, which keeps what the user
 * wants: stopping only the service would look like a failure when the app opens again.
 */
class StopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Notice.SHARING.name -> stopSharing(context)
            Notice.VPN.name -> stopVpn(context)
        }
    }
}

internal fun stopSharing(context: Context) {
    saveServiceState(context, hostRunning = false)
    context.startService(Intent(context, HostService::class.java).setAction("STOP"))
}

internal fun stopVpn(context: Context) {
    saveServiceState(context, vpnRunning = false)
    saveVpnWanted(context, false)
    context.startService(Intent(context, MyVpnServiceTun2Socks::class.java).setAction(MyVpnServiceTun2Socks.ACTION_STOP))
}

/** What to start again after the phone restarts. */
internal fun saveServiceState(context: Context, hostRunning: Boolean? = null, vpnRunning: Boolean? = null) {
    context.getSharedPreferences("bypass_vpn_prefs", Context.MODE_PRIVATE).edit().apply {
        hostRunning?.let { putBoolean("host_was_running", it) }
        vpnRunning?.let { putBoolean("vpn_was_running", it) }
        apply()
    }
}

// Whether the user started the VPN and has not been told that it ended. Kept in a file of its own:
// the VPN's process also writes bypass_vpn_prefs and can put back an old value.
private fun vpnWantedPrefs(context: Context) = context.getSharedPreferences("vpn_wanted", Context.MODE_PRIVATE)

internal fun isVpnWanted(context: Context) = vpnWantedPrefs(context).getBoolean("wanted", false)

internal fun saveVpnWanted(context: Context, wanted: Boolean) = vpnWantedPrefs(context).edit().putBoolean("wanted", wanted).apply()
