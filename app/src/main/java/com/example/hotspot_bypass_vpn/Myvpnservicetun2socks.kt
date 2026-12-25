package com.example.hotspot_bypass_vpn

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.VpnService
import android.net.wifi.WifiManager
import android.os.*
import android.provider.Settings
import engine.Engine
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.concurrent.thread

class MyVpnServiceTun2Socks : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    private var proxyIp = ""
    private var proxyPort = 0
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    @Volatile private var hostWifi: HostWifi? = null
    @Volatile private var hostRelay: HostRelay? = null
    @Volatile private var destroyed = false
    @Volatile private var live: LiveReport? = null
    private var connectedSince: Long? = null

    companion object {
        const val ACTION_STOP = "com.example.hotspot_bypass_vpn.STOP"
        var isServiceRunning = false // ADD THIS

        /** Tells the app what happened. This service runs in its own process. */
        const val ACTION_STATUS = "com.example.hotspot_bypass_vpn.VPN_STATUS"
        const val EXTRA_LOG = "log"
        /** Name of a [VpnProblem]. Absent when nothing is wrong. */
        const val EXTRA_PROBLEM = "problem"

        private const val FIND_WIFI_TIMEOUT_MS = 1_500L
        /** How long to look for the host after Android closed and restarted the VPN. Nobody may be there to try again. */
        private const val RECONNECT_FOR_MS = 120_000L
        private const val RECONNECT_PAUSE_MS = 3_000L

        // Some systems (Xiaomi's among them) do not restart a service they closed to free memory, whatever
        // it asked for. So while the VPN runs, an alarm that starts it again is always a few seconds away
        // and keeps being moved. It only goes off when this process is gone.
        private const val ACTION_RECOVER = "com.example.hotspot_bypass_vpn.RECOVER"
        private const val RECOVER_REQUEST_CODE = 3
        private const val RECOVER_AFTER_MS = 10_000L
        private const val RECOVER_REFRESH_MS = 5_000L
    }

    private val traffic = Traffic()
    @Volatile private var usage: Usage? = null
    private val recoverHandler = Handler(Looper.getMainLooper())
    private val moveRecoveryAlarm = object : Runnable {
        override fun run() {
            if (destroyed || !isServiceRunning) return
            scheduleServiceRestart(this@MyVpnServiceTun2Socks, recoverIntent(), RECOVER_REQUEST_CODE, "VPN_DEBUG", RECOVER_AFTER_MS)
            recoverHandler.postDelayed(this, RECOVER_REFRESH_MS)
        }
    }

    private fun recoverIntent() = Intent(applicationContext, MyVpnServiceTun2Socks::class.java)
        .setAction(ACTION_RECOVER)
        .putExtra("PROXY_IP", proxyIp)
        .putExtra("PROXY_PORT", proxyPort)

    private fun startRecoveryAlarm() {
        recoverHandler.removeCallbacks(moveRecoveryAlarm)
        recoverHandler.post(moveRecoveryAlarm)
    }

    private fun stopRecoveryAlarm() {
        recoverHandler.removeCallbacks(moveRecoveryAlarm)
        cancelServiceRestart(this, recoverIntent(), RECOVER_REQUEST_CODE)
    }

    override fun onCreate() {
        super.onCreate()
        acquireLocks()
    }

    private fun acquireLocks() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BypassVPN::VpnWakeLock")
        wakeLock?.acquire()

        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "BypassVPN::VpnWifiLock")
        wifiLock?.acquire()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = getSharedPreferences("bypass_vpn_prefs", Context.MODE_PRIVATE)

        if (intent?.action == ACTION_STOP) {
            isServiceRunning = false
            prefs.edit().putBoolean("vpn_is_running_flag", false).apply()
            DebugUtils.log("Stop Action Received via Intent")
            stopRecoveryAlarm()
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

        val restarted = intent == null || intent.action == ACTION_RECOVER
        if (restarted) {
            DebugUtils.log("The VPN was closed and is starting again.")
            startRecoveryAlarm()
        }
        thread(name = "ProxyTest") {
            try {
                connectToHost(if (restarted) RECONNECT_FOR_MS else 0)
            } catch (e: Exception) {
                DebugUtils.error("Failed to connect", e)
                fail(VpnProblem.FAILED, "VPN not started: ${e.message}")
            }
        }

        return START_STICKY
    }

    private fun connectToHost(tryForMs: Long) {
        // Each time this device joins, because the other phone forgets the name when it stops sharing.
        val wifi = HostWifi(getSystemService(ConnectivityManager::class.java), InetAddress.getByName(proxyIp)) { tellHostName() }
        hostWifi = wifi
        wifi.open()
        if (tryForMs > 0) Notice.VPN.show(this, "Connecting again…", "Looking for the other phone.")
        var onHostWifi = false
        val stopped = { destroyed || !isServiceRunning }
        val reachable = tryFor(tryForMs, RECONNECT_PAUSE_MS, stopped) {
            onHostWifi = wifi.await(FIND_WIFI_TIMEOUT_MS)
            DebugUtils.testProxyConnection(proxyIp, proxyPort) { if (onHostWifi) wifi.tcp() else Socket() }
        }

        if (stopped()) {
            // Stopped in the meantime. onDestroy may have run before the network was requested.
            wifi.close()
            return
        }
        if (!reachable) {
            fail(
                if (onHostWifi) VpnProblem.HOST_SILENT else VpnProblem.NOT_ON_HOST_WIFI,
                "VPN not started: cannot reach the host at $proxyIp:$proxyPort" +
                    if (onHostWifi) "." else ", and this phone is not on its Wi-Fi."
            )
            return
        }
        if (onHostWifi) {
            // With mobile data on, Android often prefers it because the host's Wi-Fi has no internet.
            // The relay keeps to the Wi-Fi, and it sends lost game packets again.
            DebugUtils.log("Reaching the host over its Wi-Fi.")
            hostRelay = HostRelay(InetSocketAddress(proxyIp, proxyPort), wifi, traffic = traffic).also { it.start() }
        }
        startVpnWithTun2Socks()
    }

    private fun tellHostName() {
        val name = Settings.Global.getString(contentResolver, "device_name")?.ifBlank { null } ?: Build.MODEL
        thread(name = "TellName", isDaemon = true) {
            repeat(5) {
                if (destroyed) return@thread
                try {
                    hostWifi!!.tcp().use { socket ->
                        socket.connect(InetSocketAddress(proxyIp, proxyPort), 3_000)
                        tellName(socket, name)
                    }
                    return@thread
                } catch (_: Exception) {
                    Thread.sleep(3_000) // The host may still be starting.
                }
            }
        }
    }

    /** Shows the problem in the app and stops. */
    private fun fail(problem: VpnProblem, log: String) {
        reportStatus(log, problem)
        stopSelf()
    }

    private fun reportStatus(log: String, problem: VpnProblem? = null) {
        val intent = Intent(ACTION_STATUS).setPackage(packageName).putExtra(EXTRA_LOG, log)
        problem?.let { intent.putExtra(EXTRA_PROBLEM, it.name) }
        sendBroadcast(intent)
    }

    private fun shutdownService() {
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

    private fun startVpnWithTun2Socks() {
        try {
            vpnInterface?.close()
            vpnInterface = null
            Thread.sleep(500)

            DebugUtils.log("Setting up VPN interface...")

            val builder = Builder()
                .setMtu(1350) // LOWER MTU: 1350 is the "sweet spot" for gaming over proxies
                .addAddress("10.0.0.2", 24)
                .addRoute("0.0.0.0", 0) // Route EVERYTHING
                // No IPv6 address, route or DNS server here: Android then blocks IPv6, so it cannot go around the VPN.
                .addDisallowedApplication(packageName)
                .addDnsServer("8.8.8.8")
                .addDnsServer("1.1.1.1")
                .setSession("Hotspot Bypass VPN")
                .setBlocking(true) // Crucial for gaming stability

            vpnInterface = builder.establish()

            if (vpnInterface == null) {
                DebugUtils.error("Failed to establish VPN interface")
                fail(VpnProblem.FAILED, "VPN not started: Android did not create the VPN.")
                return
            }

            val fd = vpnInterface!!.fd
            DebugUtils.log("VPN interface established with fd: $fd")

            startTun2Socks(fd)

        } catch (e: Exception) {
            DebugUtils.error("Failed to start VPN", e)
            fail(VpnProblem.FAILED, "VPN not started: ${e.message}")
        }
    }

    // Runs on the proxy-check thread. Nothing has to wait here after Engine.start(): the old
    // version kept an extra thread waking every 500 ms for as long as the VPN was up.
    private fun startTun2Socks(fd: Int) {
        try {
            val socksProxy = "socks5://" + (hostRelay?.let { "127.0.0.1:${it.port}" } ?: "$proxyIp:$proxyPort")

            DebugUtils.log("Configuring tun2socks engine...")

            // 1. Create a Key object for configuration
            val key = engine.Key()

            // 2. Set the parameters using the Key object
            // Note: The device must be "fd://<number>" for Android
            key.setDevice("fd://$fd")
            key.setProxy(socksProxy)
            key.setMTU(1420L)
            // "info" logs every destination, and "warning" logs each one that fails.
            key.setLogLevel("error")

            // Optional: Some versions allow setting DNS here,
            // but often it's handled by the VPN Builder routes
            // key.setDNS("8.8.8.8,8.8.4.4")

            // 3. Register the configuration and start the engine
            Engine.insert(key)
            Engine.start()

            DebugUtils.log("✓ tun2socks started successfully!")
            startRecoveryAlarm()
            val host = InetSocketAddress(proxyIp, proxyPort)
            // Without the relay, the data goes past this app and cannot be counted.
            val relay = hostRelay
            if (relay != null) usage = Usage(this, Notice.VPN, traffic)
            live = LiveReport(this, LiveReport.VPN, traffic.takeIf { relay != null }, DelayProbe({ relay?.let { InetSocketAddress("127.0.0.1", it.port) } ?: host }), usage)
            connectedSince = System.currentTimeMillis()
            if (!destroyed) getSystemService(NotificationManager::class.java).notify(Notice.VPN.id, notification())
            reportStatus("VPN connected to $proxyIp:$proxyPort" + if (hostRelay != null) " over the host's Wi-Fi" else "")
        } catch (e: Exception) {
            DebugUtils.error("tun2socks error", e)
            fail(VpnProblem.FAILED, "VPN not started: ${e.message}")
        }
    }

    private fun notification(): Notification {
        val since = connectedSince ?: return Notice.VPN.build(this, "Starting the VPN…", "This takes a few seconds.")
        return Notice.VPN.build(this, "The VPN is on", "Using the other phone's internet", since)
    }

    private fun startForegroundNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(Notice.VPN.id, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(Notice.VPN.id, notification())
        }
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
        destroyed = true
        stopRecoveryAlarm()
        isServiceRunning = false
        val prefs = getSharedPreferences("bypass_vpn_prefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("vpn_is_running_flag", false).apply()

        wakeLock?.let { if (it.isHeld) it.release() }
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
        live?.close()
        usage?.close()
        hostRelay?.close()
        hostWifi?.close()

        stopForeground(true)
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(1)

        DebugUtils.log("VPN Service fully destroyed")

        super.onDestroy()
    }


    override fun onRevoke() {
        DebugUtils.log("VPN Permission revoked by system")
        stopSelf()
        super.onRevoke()
    }
}