package com.example.hotspot_bypass_vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.net.wifi.WifiManager
import android.os.*
import androidx.core.app.NotificationCompat
import engine.Engine
import kotlin.concurrent.thread

class MyVpnServiceTun2Socks : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    private var proxyIp = ""
    private var proxyPort = 0
    private var wifiLock: WifiManager.WifiLock? = null
    @Volatile private var connectThread: Thread? = null
    @Volatile private var monitorThread: Thread? = null
    // Bumped on every start, so a thread left over from a previous start (for example after
    // RECONNECT VPN) cannot set up a second tunnel.
    @Volatile private var runId = 0

    companion object {
        const val ACTION_STOP = "com.example.hotspot_bypass_vpn.STOP"
        var isServiceRunning = false // ADD THIS

        private const val NOTIFICATION_ID = 1
        private const val ERROR_NOTIFICATION_ID = 11
        // Same value for the VPN interface and tun2socks (they were 1350 and 1420).
        private const val VPN_MTU = 1350
        // How long to keep trying to reach the host before giving up, e.g. after a reboot while
        // the phone has not joined the host's Wi-Fi yet.
        private const val HOST_WAIT_MS = 120_000L
        private const val HOST_RETRY_MS = 3_000L
        private const val HEALTH_CHECK_INTERVAL_MS = 30_000L
    }

    override fun onCreate() {
        super.onCreate()
        // No CPU wake lock: the tunnel does not need the CPU awake while the screen is off, and
        // apps that do work in the background hold their own wake locks. The Wi-Fi lock keeps
        // latency low while the phone is in use.
        wifiLock = createWifiLock(this, "BypassVPN::VpnWifiLock").apply { acquire() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = getSharedPreferences("bypass_vpn_prefs", Context.MODE_PRIVATE)

        if (intent?.action == ACTION_STOP) {
            isServiceRunning = false
            // Also clear vpn_was_running: the notification's Stop button does not go through
            // MainActivity, and BootReceiver would otherwise bring the VPN back after a reboot.
            prefs.edit()
                .putBoolean("vpn_is_running_flag", false)
                .putBoolean("vpn_was_running", false)
                .apply()
            DebugUtils.log("Stop Action Received via Intent")
            shutdownService()
            return START_NOT_STICKY
        }

        if (isServiceRunning) {
            startForegroundNotification()
            return START_STICKY
        }

        isServiceRunning = true
        prefs.edit().putBoolean("vpn_is_running_flag", true).apply()

        if (intent != null) {
            proxyIp = intent.getStringExtra("PROXY_IP") ?: "192.168.49.1"
            proxyPort = intent.getIntExtra("PROXY_PORT", 8080)
            prefs.edit()
                .putString("last_proxy_ip", proxyIp)
                .putInt("last_proxy_port", proxyPort)
                .apply()
        } else {
            proxyIp = prefs.getString("last_proxy_ip", "192.168.49.1") ?: "192.168.49.1"
            proxyPort = prefs.getInt("last_proxy_port", 8080)
            DebugUtils.log("Service restarted by system. Restored config: $proxyIp:$proxyPort")
        }

        startForegroundNotification()
        getSystemService(NotificationManager::class.java).cancel(ERROR_NOTIFICATION_ID)

        val currentRun = ++runId
        connectThread = thread(name = "VpnConnect") { connectWhenHostReachable(currentRun) }

        return START_STICKY
    }

    private fun isCurrentRun(run: Int) = isServiceRunning && run == runId

    // Waits for the host instead of giving up after one try: after a reboot or a restart from
    // the recent-apps screen, the phone often has not joined the host's Wi-Fi yet.
    private fun connectWhenHostReachable(run: Int) {
        val deadline = SystemClock.elapsedRealtime() + HOST_WAIT_MS
        while (isCurrentRun(run)) {
            if (DebugUtils.testProxyConnection(proxyIp, proxyPort)) {
                if (!isCurrentRun(run)) return
                if (startVpnWithTun2Socks(run)) startHealthMonitor(run)
                return
            }
            if (!isCurrentRun(run)) return
            if (SystemClock.elapsedRealtime() >= deadline) {
                failAndStop(
                    "Cannot reach the host at $proxyIp:$proxyPort. Check that this phone is " +
                        "connected to the host's Wi-Fi network and that sharing is on, then start the VPN again."
                )
                return
            }
            updateNotification("Waiting for host $proxyIp:$proxyPort... Join the host's Wi-Fi network.")
            try {
                Thread.sleep(HOST_RETRY_MS)
            } catch (_: InterruptedException) {
                return
            }
        }
    }

    // Checks the host every 30 s and shows in the notification when it cannot be reached, so
    // a dead connection is visible. tun2socks opens a new connection to the host for each
    // app connection, so traffic resumes on its own once the host is back. The sleeping
    // thread does not keep the phone awake.
    private fun startHealthMonitor(run: Int) {
        monitorThread = thread(name = "VpnHealth", isDaemon = true) {
            var failures = 0
            var showingProblem = false
            while (isCurrentRun(run)) {
                try {
                    Thread.sleep(HEALTH_CHECK_INTERVAL_MS)
                } catch (_: InterruptedException) {
                    return@thread
                }
                if (!isCurrentRun(run)) return@thread
                if (DebugUtils.testProxyConnection(proxyIp, proxyPort)) {
                    failures = 0
                    if (showingProblem) {
                        showingProblem = false
                        updateNotification("✓ VPN Active - Connected to $proxyIp:$proxyPort")
                    }
                } else if (++failures >= 2 && !showingProblem) {
                    showingProblem = true
                    updateNotification("⚠ Host $proxyIp:$proxyPort not reachable. Check the Wi-Fi connection.")
                }
            }
        }
    }

    private fun failAndStop(reason: String) {
        if (!isServiceRunning) return
        DebugUtils.error("Stopping VPN: $reason")
        postServiceErrorNotification(this, ERROR_NOTIFICATION_ID, "VPN stopped", reason)
        isServiceRunning = false
        getSharedPreferences("bypass_vpn_prefs", Context.MODE_PRIVATE).edit()
            .putBoolean("vpn_is_running_flag", false)
            .apply()
        shutdownService()
    }

    private fun shutdownService() {
        stopWorkerThreads()

        // 1. Close the interface first to drop the system VPN route
        try {
            vpnInterface?.close()
            vpnInterface = null
        } catch (e: Exception) {}

        // 2. Stop the native engine
        try {
            Engine.stop()
        } catch (e: Exception) {}

        // 3. Remove foreground status and stop
        stopForeground(true)
        stopSelf()

        DebugUtils.log("Service shutdown sequence complete")
    }

    /** Returns true when the tunnel and tun2socks are both up. */
    private fun startVpnWithTun2Socks(run: Int): Boolean {
        try {
            vpnInterface?.close()
            vpnInterface = null
            Thread.sleep(500)

            DebugUtils.log("Setting up VPN interface...")

            val builder = Builder()
                .setMtu(VPN_MTU) // LOWER MTU: 1350 is the "sweet spot" for gaming over proxies
                .addAddress("10.0.0.2", 24)
                .addRoute("0.0.0.0", 0) // Route EVERYTHING
                // .addRoute("::", 0) // Uncomment if you want to block IPv6 leaks
                .addDisallowedApplication(packageName)
                .addDnsServer("8.8.8.8")
                .addDnsServer("1.1.1.1")
                .setSession("Hotspot Bypass VPN")
                .setBlocking(true) // Crucial for gaming stability

            if (!isCurrentRun(run)) return false
            vpnInterface = builder.establish()

            if (vpnInterface == null) {
                failAndStop("Android did not allow the VPN. Open the app and tap START VPN to approve it.")
                return false
            }

            val fd = vpnInterface!!.fd
            DebugUtils.log("VPN interface established with fd: $fd")

            updateNotification("VPN Active - Routing through tun2socks")

            return startTun2Socks(fd)

        } catch (e: Exception) {
            DebugUtils.error("Failed to start VPN", e)
            failAndStop("Could not start the VPN: ${e.message}")
            return false
        }
    }

    // Runs on the proxy-check thread. Nothing has to wait here after Engine.start(): the old
    // version kept an extra thread waking every 500 ms for as long as the VPN was up.
    private fun startTun2Socks(fd: Int): Boolean {
        try {
            val socksProxy = "socks5://$proxyIp:$proxyPort"

            DebugUtils.log("Configuring tun2socks engine...")

            // 1. Create a Key object for configuration
            val key = engine.Key()

            // 2. Set the parameters using the Key object
            // Note: The device must be "fd://<number>" for Android
            key.setDevice("fd://$fd")
            key.setProxy(socksProxy)
            key.setMTU(VPN_MTU.toLong())
            // "info" logged every connection; warnings and errors are enough.
            key.setLogLevel("warn")

            // Optional: Some versions allow setting DNS here,
            // but often it's handled by the VPN Builder routes
            // key.setDNS("8.8.8.8,8.8.4.4")

            // 3. Register the configuration and start the engine
            Engine.insert(key)
            Engine.start()

            DebugUtils.log("✓ tun2socks started successfully!")
            updateNotification("✓ VPN Active - Connected to $proxyIp:$proxyPort")
            return true
        } catch (e: Exception) {
            // Without the engine the VPN interface would swallow all traffic: stop instead.
            DebugUtils.error("tun2socks error", e)
            failAndStop("tun2socks failed to start: ${e.message}")
            return false
        }
    }

    private fun startForegroundNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "vpn_channel",
                "VPN Service",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        val notification = buildNotification("Initializing tun2socks...")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(message: String): Notification {
        val stopIntent = Intent(this, MyVpnServiceTun2Socks::class.java).apply { action = ACTION_STOP }
        val stopPendingIntent = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, "vpn_channel")
            .setContentTitle("Hotspot Bypass VPN")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppPendingIntent(this))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop VPN", stopPendingIntent)
            .build()
    }

    private fun updateNotification(message: String) {
        // Once the service has begun stopping, do not put the notification back.
        if (!isServiceRunning) return
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(message))
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        DebugUtils.log("App swiped — scheduling VPN restart...")
        val prefs = getSharedPreferences("bypass_vpn_prefs", Context.MODE_PRIVATE)
        val savedIp = prefs.getString("last_proxy_ip", proxyIp) ?: proxyIp
        val savedPort = prefs.getInt("last_proxy_port", proxyPort)

        val restartIntent = Intent(applicationContext, MyVpnServiceTun2Socks::class.java).apply {
            putExtra("PROXY_IP", savedIp)
            putExtra("PROXY_PORT", savedPort)
        }
        scheduleServiceRestart(this, restartIntent, requestCode = 2, logTag = "VPN_DEBUG")

        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        DebugUtils.log("CRITICAL: Executing Stop Sequence...")
        isServiceRunning = false
        val prefs = getSharedPreferences("bypass_vpn_prefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("vpn_is_running_flag", false).apply()

        stopWorkerThreads()
        wifiLock?.let { if (it.isHeld) it.release() }

        try {
            vpnInterface?.close()
            vpnInterface = null
            DebugUtils.log("✓ VPN Interface closed (Routing removed)")
        } catch (e: Exception) {
            DebugUtils.error("Error closing interface", e)
        }

        try {
            Engine.stop()
            DebugUtils.log("✓ tun2socks engine stopped")
        } catch (e: Exception) {
            DebugUtils.error("Error stopping engine", e)
        }

        stopForeground(true)
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(NOTIFICATION_ID)

        DebugUtils.log("VPN Service fully destroyed")

        super.onDestroy()
    }


    private fun stopWorkerThreads() {
        connectThread?.interrupt()
        monitorThread?.interrupt()
        connectThread = null
        monitorThread = null
    }

    override fun onRevoke() {
        DebugUtils.log("VPN Permission revoked by system")
        // Another VPN took over or the user turned this one off in Settings: do not bring it
        // back after a reboot.
        isServiceRunning = false
        getSharedPreferences("bypass_vpn_prefs", Context.MODE_PRIVATE).edit()
            .putBoolean("vpn_is_running_flag", false)
            .putBoolean("vpn_was_running", false)
            .apply()
        stopWorkerThreads()
        stopSelf()
        super.onRevoke()
    }
}