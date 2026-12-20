package com.example.hotspot_bypass_vpn

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pGroup
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.hotspot_bypass_vpn.core.ConnectionState
import com.example.hotspot_bypass_vpn.core.HostError
import com.example.hotspot_bypass_vpn.core.HostState
import com.example.hotspot_bypass_vpn.core.Prefs
import com.example.hotspot_bypass_vpn.core.SystemChecks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.BindException
import java.net.InetSocketAddress
import java.net.ServerSocket

/**
 * Host mode: creates the Wi-Fi Direct group other devices join and runs the SOCKS5 proxy they
 * use. Publishes its state to [ConnectionState] so the UI never has to guess.
 *
 * The class name stays the same as in v6 so a pending restart alarm still works after the update.
 */
class HostService : Service() {

    companion object {
        /** Kept as "STOP" so notifications posted by v6 still work. */
        const val ACTION_STOP = "STOP"
        /** Re-reads the Wi-Fi name and password and rebuilds the group without stopping the proxy. */
        const val ACTION_RESTART_GROUP = "com.example.hotspot_bypass_vpn.RESTART_GROUP"
        const val EXTRA_WIFI_BAND = "WIFI_BAND"

        const val GROUP_OWNER_IP = "192.168.49.1"
        const val PROXY_PORT = 8080

        private const val NOTIFICATION_ID = 2
        private const val CHANNEL_ID = "host_service_channel"

        private val RETRY_DELAYS_MS = longArrayOf(1_000L, 2_000L, 4_000L)
        private const val GROUP_INFO_TRIES = 6
        private const val GROUP_INFO_GAP_MS = 500L
        private const val DEVICE_POLL_MS = 3_000L
        private const val RECREATE_DEBOUNCE_MS = 3_000L
        private const val DROP_GRACE_MS = 5_000L

        @Volatile
        var isServiceRunning = false
            private set
    }

    private lateinit var prefs: Prefs
    private lateinit var p2pManager: WifiP2pManager
    private var p2pChannel: WifiP2pManager.Channel? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile private var proxyServer: ProxyServer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    private var band = Prefs.BAND_2_4_GHZ
    /** Increases on every new group attempt, so callbacks from an older attempt are ignored. */
    private var generation = 0
    /** True while this service itself is removing and creating the group. */
    private var groupBusy = false
    private var receiverRegistered = false
    /** When the current group was published; drop notices right after it are leftovers of our own rebuild. */
    private var sharingSince = 0L

    private val p2pReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION) return
            @Suppress("DEPRECATION")
            val info: WifiP2pInfo? = intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_INFO)
            onP2pConnectionChanged(info)
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        p2pManager = getSystemService(Context.WIFI_P2P_SERVICE) as WifiP2pManager
        p2pChannel = p2pManager.initialize(applicationContext, mainLooper) {
            DebugUtils.log("Wi-Fi Direct channel lost")
            p2pChannel = null
        }
        createChannel()
        watchVisibilityForDeviceCount()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            DebugUtils.log("Stop sharing requested")
            prefs.hostWasRunning = false
            ConnectionState.setHost(HostState.Off)
            shutdown()
            return START_NOT_STICKY
        }

        startInForeground(buildNotification(getString(R.string.notif_host_starting), null))

        if (intent?.action == ACTION_RESTART_GROUP) {
            if (isServiceRunning) {
                DebugUtils.log("Wi-Fi settings changed, rebuilding the group")
                ConnectionState.setHost(HostState.Starting)
                setupGroup()
                return START_STICKY
            }
            // Not running: start normally below.
        } else if (isServiceRunning) {
            return START_STICKY
        }

        if (!SystemChecks.hasPermissions(this, SystemChecks.nearbyPermissions())) {
            fail(HostError.PERMISSION_MISSING)
            return START_NOT_STICKY
        }

        isServiceRunning = true
        prefs.hostRunningFlag = true
        band = if (intent?.hasExtra(EXTRA_WIFI_BAND) == true) {
            intent.getIntExtra(EXTRA_WIFI_BAND, Prefs.BAND_2_4_GHZ)
        } else {
            prefs.lastWifiBand
        }
        prefs.lastWifiBand = band

        ConnectionState.setHost(HostState.Starting)
        acquireLocks()
        registerP2pReceiver()

        scope.launch {
            val proxyError = withContext(Dispatchers.IO) { startProxy() }
            if (proxyError != null) {
                fail(proxyError)
                return@launch
            }
            if (isServiceRunning) setupGroup()
        }
        return START_STICKY
    }

    // ---- Proxy ----

    /** Starts the proxy and waits until it is really listening. Returns an error or null. */
    private fun startProxy(): HostError? {
        if (proxyServer != null) return null
        val server = ProxyServer()
        server.start()
        if (server.awaitStarted(5_000L)) {
            proxyServer = server
            DebugUtils.log("Proxy listening on port $PROXY_PORT")
            return null
        }
        server.stop()
        return if (isPortInUse(PROXY_PORT)) {
            DebugUtils.error("Port $PROXY_PORT is already used by another app")
            HostError.PORT_IN_USE
        } else {
            DebugUtils.error("Proxy server did not start")
            HostError.PROXY_FAILED
        }
    }

    private fun isPortInUse(port: Int): Boolean = try {
        ServerSocket().use {
            it.reuseAddress = true
            it.bind(InetSocketAddress("0.0.0.0", port))
        }
        false
    } catch (e: BindException) {
        true
    } catch (e: Exception) {
        false
    }

    // ---- Wi-Fi Direct group ----

    /** Removes any old group, then creates ours, retrying with backoff on BUSY/ERROR. */
    @SuppressLint("MissingPermission")
    private fun setupGroup() {
        val channel = p2pChannel ?: run {
            p2pChannel = p2pManager.initialize(applicationContext, mainLooper) { p2pChannel = null }
            p2pChannel
        } ?: return fail(HostError.P2P_UNSUPPORTED)

        val myGeneration = ++generation
        groupBusy = true
        p2pManager.removeGroup(channel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() = createGroup(myGeneration, attempt = 0, legacy = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)
            override fun onFailure(reason: Int) = createGroup(myGeneration, attempt = 0, legacy = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)
        })
    }

    @SuppressLint("MissingPermission")
    private fun createGroup(myGeneration: Int, attempt: Int, legacy: Boolean) {
        if (myGeneration != generation || !isServiceRunning) return
        val channel = p2pChannel ?: return fail(HostError.P2P_UNSUPPORTED)

        val listener = object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                if (myGeneration != generation) return
                DebugUtils.log(if (legacy) "Group created (automatic name and password)" else "Group created")
                readGroupInfo(myGeneration, tries = 0)
            }

            override fun onFailure(reason: Int) {
                if (myGeneration != generation) return
                DebugUtils.error("Creating the group failed: ${p2pReason(reason)} (try ${attempt + 1})")
                when {
                    reason == WifiP2pManager.P2P_UNSUPPORTED -> fail(HostError.P2P_UNSUPPORTED)
                    attempt < RETRY_DELAYS_MS.size -> mainHandler.postDelayed(
                        { createGroup(myGeneration, attempt + 1, legacy) },
                        RETRY_DELAYS_MS[attempt]
                    )
                    !legacy -> {
                        DebugUtils.log("Falling back to a group with an automatic name and password")
                        createGroup(myGeneration, attempt = 0, legacy = true)
                    }
                    else -> fail(HostError.GROUP_FAILED, p2pReason(reason))
                }
            }
        }

        try {
            if (!legacy && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // 2437 MHz = 2.4 GHz channel 6, 5180 MHz = 5 GHz channel 36.
                val frequency = if (band == Prefs.BAND_5_GHZ) 5180 else 2437
                val config = WifiP2pConfig.Builder()
                    .setNetworkName(prefs.wifiSsid)
                    .setPassphrase(prefs.wifiPassword)
                    .setGroupOperatingFrequency(frequency)
                    .build()
                p2pManager.createGroup(channel, config, listener)
            } else {
                p2pManager.createGroup(channel, listener)
            }
        } catch (e: IllegalArgumentException) {
            // Bad saved name or password: use the automatic group instead of failing.
            DebugUtils.error("Saved Wi-Fi name or password was refused", e)
            if (!legacy) createGroup(myGeneration, attempt = 0, legacy = true) else fail(HostError.GROUP_FAILED, e.message)
        } catch (e: SecurityException) {
            fail(HostError.PERMISSION_MISSING)
        }
    }

    /** The group info is sometimes null right after creation, so it is read a few times. */
    @SuppressLint("MissingPermission")
    private fun readGroupInfo(myGeneration: Int, tries: Int) {
        val channel = p2pChannel ?: return fail(HostError.P2P_UNSUPPORTED)
        try {
            p2pManager.requestGroupInfo(channel) { group: WifiP2pGroup? ->
                if (myGeneration != generation || !isServiceRunning) return@requestGroupInfo
                if (group != null && group.isGroupOwner) {
                    publishSharing(group)
                } else if (tries + 1 < GROUP_INFO_TRIES) {
                    mainHandler.postDelayed({ readGroupInfo(myGeneration, tries + 1) }, GROUP_INFO_GAP_MS)
                } else {
                    fail(HostError.GROUP_FAILED, "no group info")
                }
            }
        } catch (e: SecurityException) {
            fail(HostError.PERMISSION_MISSING)
        }
    }

    private fun publishSharing(group: WifiP2pGroup) {
        groupBusy = false
        sharingSince = System.currentTimeMillis()
        val ssid = group.networkName ?: prefs.wifiSsid
        val password = group.passphrase ?: ""
        DebugUtils.log("Sharing as \"$ssid\" on ${if (band == Prefs.BAND_5_GHZ) "5" else "2.4"} GHz")
        ConnectionState.setHost(
            HostState.Sharing(
                ssid = ssid,
                password = password,
                ip = GROUP_OWNER_IP,
                port = PROXY_PORT,
                band = band,
                connectedDevices = connectedDeviceCount()
            )
        )
        prefs.hostWasRunning = true
        updateNotification(buildNotification(getString(R.string.notif_host_sharing, ssid), password))
    }

    /** Recreates the group if it drops while we are sharing (for example after Wi-Fi toggles). */
    private fun onP2pConnectionChanged(info: WifiP2pInfo?) {
        if (!isServiceRunning || groupBusy) return
        if (ConnectionState.host.value !is HostState.Sharing) return
        if (info != null && info.groupFormed) return
        if (System.currentTimeMillis() - sharingSince < DROP_GRACE_MS) return

        groupBusy = true
        // Wait a moment, then look again: only rebuild if the group is really gone.
        mainHandler.postDelayed({ recheckGroup() }, RECREATE_DEBOUNCE_MS)
    }

    @SuppressLint("MissingPermission")
    private fun recheckGroup() {
        if (!isServiceRunning) return
        val channel = p2pChannel
        val myGeneration = generation
        if (channel == null) {
            setupGroup()
            return
        }
        try {
            p2pManager.requestGroupInfo(channel) { group: WifiP2pGroup? ->
                if (myGeneration != generation || !isServiceRunning) return@requestGroupInfo
                if (group != null && group.isGroupOwner) {
                    publishSharing(group)
                } else {
                    DebugUtils.log("Wi-Fi Direct group dropped, creating it again")
                    ConnectionState.setHost(HostState.Starting)
                    setupGroup()
                }
            }
        } catch (e: SecurityException) {
            fail(HostError.PERMISSION_MISSING)
        }
    }

    private fun registerP2pReceiver() {
        if (receiverRegistered) return
        ContextCompat.registerReceiver(
            this,
            p2pReceiver,
            IntentFilter(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        receiverRegistered = true
    }

    private fun unregisterP2pReceiver() {
        if (!receiverRegistered) return
        try {
            unregisterReceiver(p2pReceiver)
        } catch (_: IllegalArgumentException) {
        }
        receiverRegistered = false
    }

    private fun p2pReason(reason: Int): String = when (reason) {
        WifiP2pManager.ERROR -> "ERROR"
        WifiP2pManager.P2P_UNSUPPORTED -> "P2P_UNSUPPORTED"
        WifiP2pManager.BUSY -> "BUSY"
        else -> "code $reason"
    }

    // ---- Connected devices ----

    private fun connectedDeviceCount(): Int =
        proxyServer?.metrics()?.activeByClient?.count { it.value > 0 } ?: 0

    /** Reads the device count every few seconds, but only while an app screen is visible. */
    private fun watchVisibilityForDeviceCount() {
        scope.launch {
            ConnectionState.uiVisible.collectLatest { visible ->
                while (visible && isActive) {
                    val count = connectedDeviceCount()
                    ConnectionState.updateHost { state ->
                        if (state is HostState.Sharing && state.connectedDevices != count) {
                            state.copy(connectedDevices = count)
                        } else {
                            state
                        }
                    }
                    delay(DEVICE_POLL_MS)
                }
            }
        }
    }

    // ---- Stop and errors ----

    private fun fail(reason: HostError, detail: String? = null) {
        DebugUtils.error("Sharing stopped: $reason${detail?.let { " ($it)" } ?: ""}")
        ConnectionState.setHost(HostState.Error(reason, detail))
        prefs.hostWasRunning = false
        shutdown()
    }

    @SuppressLint("MissingPermission")
    private fun shutdown() {
        generation++
        mainHandler.removeCallbacksAndMessages(null)
        unregisterP2pReceiver()
        p2pChannel?.let { p2pManager.removeGroup(it, null) }
        stopProxy()
        releaseLocks()
        isServiceRunning = false
        prefs.hostRunningFlag = false
        stopForegroundCompat()
        stopSelf()
    }

    private fun stopProxy() {
        val server = proxyServer ?: return
        proxyServer = null
        // stop() closes sockets; do it off the main thread.
        Thread({ server.stop() }, "ProxyStop").start()
    }

    // ---- Locks ----

    private fun acquireLocks() {
        // onStartCommand can run again on every restart request. Reuse the locks we already hold.
        if (wakeLock?.isHeld != true) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BypassVPN::HostWakeLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
        if (wifiLock?.isHeld != true) {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "BypassVPN::WifiLock").apply {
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
                getString(R.string.notif_channel_host),
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(title: String, password: String?): Notification {
        val open = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.EXTRA_OPEN_SCREEN, MainActivity.SCREEN_SHARE)
        val openPending = PendingIntent.getActivity(
            this, 20, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = Intent(this, HostService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(this, 0, stopIntent, PendingIntent.FLAG_IMMUTABLE)

        val text = password?.let { getString(R.string.notif_host_password, it) }
            ?: getString(R.string.notif_host_tap_to_open)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_stat_share)
            .setContentIntent(openPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(R.drawable.ic_stat_stop, getString(R.string.action_stop_sharing), stopPending)
            .build()
    }

    private fun startInForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(notification: Notification) {
        if (!isServiceRunning) return
        getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification)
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
            DebugUtils.log("App swiped away, scheduling a sharing restart")
            val restartIntent = Intent(applicationContext, HostService::class.java).apply {
                putExtra(EXTRA_WIFI_BAND, prefs.lastWifiBand)
            }
            scheduleServiceRestart(this, restartIntent, requestCode = 1, logTag = "HostService")
        }
        super.onTaskRemoved(rootIntent)
    }

    @SuppressLint("MissingPermission")
    override fun onDestroy() {
        if (isServiceRunning) {
            // Destroyed by the system without a STOP: clean up the same way.
            generation++
            mainHandler.removeCallbacksAndMessages(null)
            unregisterP2pReceiver()
            p2pChannel?.let { p2pManager.removeGroup(it, null) }
            stopProxy()
            isServiceRunning = false
        }
        releaseLocks()
        scope.cancel()
        prefs.hostRunningFlag = false
        if (ConnectionState.host.value !is HostState.Error) {
            ConnectionState.setHost(HostState.Off)
        }
        DebugUtils.log("Host service stopped")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
