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
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.example.hotspot_bypass_vpn.core.ClientError
import com.example.hotspot_bypass_vpn.core.ClientState
import com.example.hotspot_bypass_vpn.core.ConnectionState
import com.example.hotspot_bypass_vpn.core.Prefs
import engine.Engine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Client mode: routes this phone's traffic through the host phone's SOCKS5 proxy with tun2socks.
 *
 * The class name stays the same as in v6 so Android's "Always-on VPN" setting and any pending
 * restart alarm keep pointing at it.
 */
class MyVpnServiceTun2Socks : VpnService() {

    companion object {
        const val ACTION_STOP = "com.example.hotspot_bypass_vpn.STOP"
        const val ACTION_RECONNECT = "com.example.hotspot_bypass_vpn.RECONNECT"
        const val EXTRA_PROXY_IP = "PROXY_IP"
        const val EXTRA_PROXY_PORT = "PROXY_PORT"

        /** Same value on the VPN interface and in tun2socks (v6 used 1350 and 1420). */
        const val VPN_MTU = 1350

        private const val NOTIFICATION_ID = 1
        private const val CHANNEL_ID = "vpn_channel"

        private const val START_CHECK_TRIES = 3
        private const val START_CHECK_GAP_MS = 2_000L
        private const val WATCHDOG_INTERVAL_MS = 15_000L
        private const val CONFIRM_MISS_DELAY_MS = 3_000L
        private const val RECONNECT_CHECK_GAP_MS = 5_000L
        private const val GIVE_UP_AFTER_MS = 120_000L
        private const val CHECK_TIMEOUT_MS = 4_000

        @Volatile
        var isServiceRunning = false
            private set
    }

    private lateinit var prefs: Prefs
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tunnelLock = Any()
    private var sessionJob: Job? = null

    private var vpnInterface: ParcelFileDescriptor? = null
    private var engineRunning = false
    @Volatile private var proxyIp = Prefs.DEFAULT_HOST_IP
    @Volatile private var proxyPort = Prefs.DEFAULT_PORT

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            DebugUtils.log("Disconnect requested")
            prefs.vpnWasRunning = false
            ConnectionState.setClient(ClientState.Off)
            shutdown()
            return START_NOT_STICKY
        }

        // Android needs startForeground() soon after every start request.
        startInForeground(getString(R.string.notif_vpn_checking))

        if (isServiceRunning) {
            if (intent?.action == ACTION_RECONNECT) {
                DebugUtils.log("Reconnect requested")
                startSession(rebuild = true)
            }
            return START_STICKY
        }

        isServiceRunning = true
        prefs.vpnRunningFlag = true

        if (intent?.hasExtra(EXTRA_PROXY_IP) == true) {
            proxyIp = intent.getStringExtra(EXTRA_PROXY_IP) ?: Prefs.DEFAULT_HOST_IP
            proxyPort = intent.getIntExtra(EXTRA_PROXY_PORT, Prefs.DEFAULT_PORT)
            prefs.lastProxyIp = proxyIp
            prefs.lastProxyPort = proxyPort
        } else {
            proxyIp = prefs.lastProxyIp
            proxyPort = prefs.lastProxyPort
            DebugUtils.log("Started by the system. Using saved host $proxyIp:$proxyPort")
        }

        acquireLocks()
        startSession(rebuild = false)
        return START_STICKY
    }

    /** Checks the host, brings the tunnel up, then watches the host until stopped. */
    private fun startSession(rebuild: Boolean) {
        sessionJob?.cancel()
        sessionJob = scope.launch {
            ConnectionState.setClient(ClientState.Checking)
            updateNotification(getString(R.string.notif_vpn_checking))

            var reachable = false
            for (attempt in 1..START_CHECK_TRIES) {
                DebugUtils.log("Checking host $proxyIp:$proxyPort (try $attempt of $START_CHECK_TRIES)")
                if (DebugUtils.testProxyConnection(proxyIp, proxyPort, CHECK_TIMEOUT_MS)) {
                    reachable = true
                    break
                }
                if (attempt < START_CHECK_TRIES) delay(START_CHECK_GAP_MS)
            }
            if (!isActive) return@launch

            if (!reachable) {
                fail(ClientError.HOST_UNREACHABLE)
                return@launch
            }

            val error = if (rebuild) rebuildTunnel() else startTunnel()
            if (error != null) {
                fail(error)
                return@launch
            }

            connected()
            watchHost()
        }
    }

    private fun connected() {
        DebugUtils.log("Connected through $proxyIp:$proxyPort")
        prefs.vpnWasRunning = true
        ConnectionState.setClient(ClientState.Connected(proxyIp, proxyPort))
        updateNotification(getString(R.string.notif_vpn_connected, proxyIp, proxyPort))
    }

    /**
     * Light watchdog: one TCP connect to the host every 15 s. Two misses in a row switch to
     * Reconnecting; the tunnel is rebuilt as soon as the host answers again. After about two
     * minutes without the host it gives up with a clear error.
     */
    private suspend fun CoroutineScope.watchHost() {
        while (isActive) {
            delay(WATCHDOG_INTERVAL_MS)
            if (DebugUtils.testProxyConnection(proxyIp, proxyPort, CHECK_TIMEOUT_MS)) continue
            // Confirm before telling the user: one miss can be a busy host.
            delay(CONFIRM_MISS_DELAY_MS)
            if (DebugUtils.testProxyConnection(proxyIp, proxyPort, CHECK_TIMEOUT_MS)) continue

            DebugUtils.log("Host stopped answering, trying to reconnect")
            val lostAt = System.currentTimeMillis()
            var attempt = 0
            var back = false
            while (isActive && System.currentTimeMillis() - lostAt < GIVE_UP_AFTER_MS) {
                attempt++
                ConnectionState.setClient(ClientState.Reconnecting(attempt))
                updateNotification(getString(R.string.notif_vpn_reconnecting, attempt))
                if (DebugUtils.testProxyConnection(proxyIp, proxyPort, CHECK_TIMEOUT_MS)) {
                    back = true
                    break
                }
                delay(RECONNECT_CHECK_GAP_MS)
            }
            if (!isActive) return

            if (!back) {
                fail(ClientError.HOST_LOST)
                return
            }

            val error = rebuildTunnel()
            if (error != null) {
                fail(error)
                return
            }
            connected()
        }
    }

    private fun startTunnel(): ClientError? = synchronized(tunnelLock) {
        val pfd = try {
            Builder()
                .setMtu(VPN_MTU)
                .addAddress("10.0.0.2", 24)
                .addRoute("0.0.0.0", 0)
                .addDisallowedApplication(packageName)
                .addDnsServer("8.8.8.8")
                .addDnsServer("1.1.1.1")
                .setSession(getString(R.string.app_name))
                .setConfigureIntent(openAppIntent())
                .setBlocking(true)
                .establish()
        } catch (e: Exception) {
            DebugUtils.error("Could not create the VPN interface", e)
            null
        }

        if (pfd == null) {
            DebugUtils.error("Android did not create the VPN interface (VPN permission missing?)")
            return ClientError.VPN_INTERFACE_FAILED
        }
        vpnInterface = pfd

        try {
            val key = engine.Key()
            key.setDevice("fd://${pfd.fd}")
            key.setProxy("socks5://$proxyIp:$proxyPort")
            key.setMTU(VPN_MTU.toLong())
            key.setLogLevel("info")
            Engine.insert(key)
            Engine.start()
            engineRunning = true
            DebugUtils.log("tun2socks started (MTU $VPN_MTU)")
            null
        } catch (e: Exception) {
            DebugUtils.error("tun2socks failed to start", e)
            closeTunnel()
            ClientError.ENGINE_FAILED
        }
    }

    /** Tears the tunnel down in the same order v6 did (interface, then engine) and builds it again. */
    private suspend fun rebuildTunnel(): ClientError? {
        closeTunnel()
        delay(300L)
        return startTunnel()
    }

    private fun closeTunnel() = synchronized(tunnelLock) {
        try {
            vpnInterface?.close()
        } catch (e: Exception) {
            DebugUtils.error("Error closing the VPN interface", e)
        }
        vpnInterface = null

        if (engineRunning) {
            try {
                Engine.stop()
            } catch (e: Exception) {
                DebugUtils.error("Error stopping tun2socks", e)
            }
            engineRunning = false
        }
    }

    private fun fail(reason: ClientError) {
        DebugUtils.error("VPN stopped: $reason")
        // Do not bring a dead connection back after a reboot.
        prefs.vpnWasRunning = false
        ConnectionState.setClient(ClientState.Error(reason, proxyIp, proxyPort))
        shutdown()
    }

    private fun shutdown() {
        sessionJob?.cancel()
        sessionJob = null
        closeTunnel()
        isServiceRunning = false
        prefs.vpnRunningFlag = false
        releaseLocks()
        stopForegroundCompat()
        stopSelf()
    }

    private fun acquireLocks() {
        if (wakeLock?.isHeld != true) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BypassVPN::VpnWakeLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
        if (wifiLock?.isHeld != true) {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "BypassVPN::VpnWifiLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    private fun releaseLocks() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wifiLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        wifiLock = null
    }

    // ---- Notification ----

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_vpn),
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun openAppIntent(): PendingIntent {
        val open = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.EXTRA_OPEN_SCREEN, MainActivity.SCREEN_CONNECT)
        return PendingIntent.getActivity(
            this, 10, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun buildNotification(text: String): Notification {
        val stopIntent = Intent(this, MyVpnServiceTun2Socks::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(this, 11, stopIntent, PendingIntent.FLAG_IMMUTABLE)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notif_vpn_title))
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_stat_vpn)
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(R.drawable.ic_stat_stop, getString(R.string.action_disconnect), stopPending)
            .build()
    }

    private fun startInForeground(text: String) {
        val notification = buildNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(text: String) {
        if (!isServiceRunning) return
        getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    // ---- Lifecycle ----

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (isServiceRunning) {
            DebugUtils.log("App swiped away, scheduling a VPN restart")
            val restartIntent = Intent(applicationContext, MyVpnServiceTun2Socks::class.java).apply {
                putExtra(EXTRA_PROXY_IP, prefs.lastProxyIp)
                putExtra(EXTRA_PROXY_PORT, prefs.lastProxyPort)
            }
            scheduleServiceRestart(this, restartIntent, requestCode = 2, logTag = "VPN_DEBUG")
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onRevoke() {
        DebugUtils.log("VPN permission revoked (another VPN started or it was turned off in Settings)")
        prefs.vpnWasRunning = false
        ConnectionState.setClient(ClientState.Off)
        shutdown()
        super.onRevoke()
    }

    override fun onDestroy() {
        sessionJob?.cancel()
        closeTunnel()
        scope.cancel()
        releaseLocks()
        isServiceRunning = false
        prefs.vpnRunningFlag = false
        // If the system stopped us without an error, show Off rather than a stale "Connected".
        if (ConnectionState.client.value !is ClientState.Error) {
            ConnectionState.setClient(ClientState.Off)
        }
        getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        DebugUtils.log("VPN service stopped")
        super.onDestroy()
    }
}
