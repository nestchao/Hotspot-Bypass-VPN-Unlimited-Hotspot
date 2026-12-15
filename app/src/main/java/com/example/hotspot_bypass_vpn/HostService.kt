package com.example.hotspot_bypass_vpn

import android.annotation.SuppressLint
import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pManager
import android.os.*
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import android.util.Log
import kotlin.concurrent.thread

class HostService : Service() {

    private var proxyServer: ProxyServer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    private lateinit var p2pManager: WifiP2pManager
    private lateinit var p2pChannel: WifiP2pManager.Channel
    private var preferredBand = 1 // 1 for 2.4GHz, 2 for 5GHz

    private val mainHandler = Handler(Looper.getMainLooper())
    private var groupAttempts = 0
    private var groupActive = false
    private var waitingForWifi = false
    private var p2pReceiverRegistered = false

    companion object {
        var isServiceRunning = false
        private const val TAG = "HostService"
        private const val NOTIFICATION_ID = 2
        private const val ERROR_NOTIFICATION_ID = 12
        private const val MAX_GROUP_ATTEMPTS = 3
        private const val GROUP_RETRY_DELAY_MS = 3_000L
        // Keep the CPU awake this long after the last client connection closes, so a client
        // that reconnects right away does not wait for the phone to wake up.
        private const val LOCK_RELEASE_DELAY_MS = 120_000L
    }

    private val releaseLocksRunnable = Runnable { releaseLocks() }

    // Follows Wi-Fi Direct being turned off and on (for example when the user turns Wi-Fi off).
    // Sharing pauses while it is off and the group is created again when it comes back.
    private val p2pStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION || !isServiceRunning) return
            val state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
            if (state == WifiP2pManager.WIFI_P2P_STATE_ENABLED) {
                if (waitingForWifi) {
                    waitingForWifi = false
                    Log.d(TAG, "Wi-Fi Direct is back; creating the group again")
                    groupAttempts = 0
                    setupWifiDirectGroup()
                }
            } else if (state == WifiP2pManager.WIFI_P2P_STATE_DISABLED) {
                if (!waitingForWifi) {
                    waitingForWifi = true
                    groupActive = false
                    mainHandler.removeCallbacksAndMessages(null)
                    releaseLocks()
                    updateNotification("Paused: turn Wi-Fi on to resume sharing")
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        p2pManager = getSystemService(Context.WIFI_P2P_SERVICE) as WifiP2pManager
        p2pChannel = p2pManager.initialize(applicationContext, mainLooper, null)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = getSharedPreferences("bypass_vpn_prefs", Context.MODE_PRIVATE)

        if (intent?.action == "STOP") {
            isServiceRunning = false
            // Also clear host_was_running: the notification's Stop button does not go through
            // MainActivity, and BootReceiver would otherwise resume sharing after a reboot.
            prefs.edit()
                .putBoolean("host_is_running_flag", false)
                .putBoolean("host_was_running", false)
                .apply()
            stopGroupAndService()
            return START_NOT_STICKY
        }

        val notification = createNotification("Starting...")

        if (isServiceRunning) {
            startForegroundCompat(notification)
            return START_STICKY
        }

        isServiceRunning = true
        prefs.edit().putBoolean("host_is_running_flag", true).apply()
        getSystemService(NotificationManager::class.java).cancel(ERROR_NOTIFICATION_ID)

        if (intent != null) {
            preferredBand = intent.getIntExtra("WIFI_BAND", 1)
            prefs.edit().putInt("last_wifi_band", preferredBand).apply()
        } else {
            preferredBand = prefs.getInt("last_wifi_band", 1)
        }

        startForegroundCompat(notification)

        if (proxyServer == null) {
            val server = ProxyServer()
            // The CPU and Wi-Fi locks are held only while a client has a connection open (and
            // for a while after), not for as long as sharing is on.
            server.onActivityChanged = { mainHandler.post { onProxyActivityChanged() } }
            proxyServer = server
            server.start()
            thread(name = "ProxyStartCheck", isDaemon = true) {
                if (!server.awaitStarted()) {
                    mainHandler.post {
                        if (proxyServer === server) {
                            failAndStop("The proxy could not open port 8080. Another app may be using it.")
                        }
                    }
                }
            }
        }

        if (!p2pReceiverRegistered) {
            // The broadcast is sticky: registering delivers the current state right away.
            ContextCompat.registerReceiver(
                this, p2pStateReceiver,
                IntentFilter(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            p2pReceiverRegistered = true
        }

        groupAttempts = 0
        setupWifiDirectGroup()

        return START_STICKY
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    @SuppressLint("MissingPermission")
    private fun setupWifiDirectGroup() {
        if (!isServiceRunning || waitingForWifi) return
        groupAttempts++
        // First, remove any existing group to avoid "Busy" errors
        p2pManager.removeGroup(p2pChannel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                createGroupWithPassword()
            }
            override fun onFailure(reason: Int) {
                // If no group exists, just create the new one
                createGroupWithPassword()
            }
        })
    }

    @SuppressLint("MissingPermission")
    private fun createGroupWithPassword() {
        if (!isServiceRunning || waitingForWifi) return
        // Use the Builder to set the specific password (Android 10+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val prefs = getSharedPreferences("bypass_vpn_prefs", MODE_PRIVATE)
                val ssid = prefs.getString("wifi_ssid", WifiDirectSettings.DEFAULT_SSID) ?: WifiDirectSettings.DEFAULT_SSID
                val password = prefs.getString("wifi_password", "87654321") ?: "87654321"

                // Ask for a band rather than one fixed channel: a fixed 5 GHz channel (36) fails
                // where that channel is not allowed or busy, and the legacy fallback then lost
                // the password the user had set.
                val band = if (preferredBand == 1) {
                    WifiP2pConfig.GROUP_OWNER_BAND_2GHZ
                } else {
                    WifiP2pConfig.GROUP_OWNER_BAND_5GHZ
                }

                val config = WifiP2pConfig.Builder()
                    .setNetworkName(ssid)
                    .setPassphrase(password)
                    .setGroupOperatingBand(band)
                    .build()

                p2pManager.createGroup(p2pChannel, config, object : WifiP2pManager.ActionListener {
                    override fun onSuccess() {
                        onGroupCreated("✓ Sharing Active | Pass: $password")
                    }
                    override fun onFailure(reason: Int) {
                        Log.e(TAG, "Config Group failed ($reason), trying legacy...")
                        createLegacyGroup()
                    }
                })
                return
            } catch (e: Exception) {
                Log.e(TAG, "Builder error: ${e.message}")
            }
        }
        createLegacyGroup()
    }

    @SuppressLint("MissingPermission")
    private fun createLegacyGroup() {
        p2pManager.createGroup(p2pChannel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                onGroupCreated("✓ Sharing Active (Auto Password)")
            }
            override fun onFailure(reason: Int) {
                onGroupFailed(reason)
            }
        })
    }

    private fun onGroupCreated(message: String) {
        if (!isServiceRunning) return
        groupActive = true
        groupAttempts = 0
        updateNotification(message)
    }

    // A group can fail while Wi-Fi is still starting (for example right after boot) or while the
    // Wi-Fi Direct framework is busy. Try a few times before giving up, and then stop the
    // service with a reason instead of staying "active" without a network.
    private fun onGroupFailed(reason: Int) {
        if (!isServiceRunning || waitingForWifi) return
        val reasonText = when (reason) {
            WifiP2pManager.P2P_UNSUPPORTED -> "Wi-Fi Direct is not supported on this phone"
            WifiP2pManager.BUSY -> "Wi-Fi Direct is busy"
            else -> "error $reason"
        }
        Log.e(TAG, "Group creation failed: $reasonText (attempt $groupAttempts)")
        if (reason != WifiP2pManager.P2P_UNSUPPORTED && groupAttempts < MAX_GROUP_ATTEMPTS) {
            updateNotification("Retrying Wi-Fi Direct ($reasonText)...")
            mainHandler.postDelayed({ setupWifiDirectGroup() }, GROUP_RETRY_DELAY_MS)
        } else {
            failAndStop("Could not create the Wi-Fi Direct network ($reasonText). Turn Wi-Fi off and on, then start sharing again.")
        }
    }

    private fun failAndStop(reason: String) {
        if (!isServiceRunning) return
        Log.e(TAG, "Stopping: $reason")
        postServiceErrorNotification(this, ERROR_NOTIFICATION_ID, "Sharing stopped", reason)
        isServiceRunning = false
        getSharedPreferences("bypass_vpn_prefs", Context.MODE_PRIVATE).edit()
            .putBoolean("host_is_running_flag", false)
            .apply()
        stopGroupAndService()
    }

    private fun onProxyActivityChanged() {
        val server = proxyServer ?: return
        if (server.activeConnectionCount() > 0) {
            mainHandler.removeCallbacks(releaseLocksRunnable)
            acquireLocks()
        } else {
            mainHandler.removeCallbacks(releaseLocksRunnable)
            mainHandler.postDelayed(releaseLocksRunnable, LOCK_RELEASE_DELAY_MS)
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        Log.d(TAG, "App swiped — scheduling restart...")
        val prefs = getSharedPreferences("bypass_vpn_prefs", Context.MODE_PRIVATE)
        val savedBand = prefs.getInt("last_wifi_band", preferredBand)

        val restartIntent = Intent(applicationContext, HostService::class.java).apply {
            putExtra("WIFI_BAND", savedBand)
        }
        scheduleServiceRestart(this, restartIntent, requestCode = 1, logTag = TAG)

        super.onTaskRemoved(rootIntent)
    }

    private fun createNotification(content: String): Notification {
        val channelId = "host_service_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Host Service", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        val stopIntent = Intent(this, HostService::class.java).apply { action = "STOP" }
        val stopPendingIntent = PendingIntent.getService(
            this, 0, stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, channelId)
            .setContentTitle("Hotspot Bypass Host")
            .setContentText(content)
            .setSmallIcon(android.R.drawable.ic_menu_share)
            .setContentIntent(openAppPendingIntent(this))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop Sharing", stopPendingIntent)
            .build()
    }

    private fun updateNotification(content: String) {
        if (!isServiceRunning) return
        val notification = createNotification(content)
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
    }

    private fun acquireLocks() {
        // Reuse the locks we already hold instead of creating new ones, which left the old wake
        // lock held forever.
        if (wakeLock?.isHeld != true) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BypassVPN::HostWakeLock").apply {
                setReferenceCounted(false)
                acquire()
            }
            Log.d(TAG, "Client connected: holding wake and Wi-Fi locks")
        }

        if (wifiLock?.isHeld != true) {
            wifiLock = createWifiLock(this, "BypassVPN::WifiLock").apply { acquire() }
        }
    }

    private fun releaseLocks() {
        if (wakeLock?.isHeld == true) Log.d(TAG, "No clients for a while: releasing wake and Wi-Fi locks")
        wakeLock?.let { if (it.isHeld) it.release() }
        wifiLock?.let { if (it.isHeld) it.release() }
    }

    private fun stopGroupAndService() {
        mainHandler.removeCallbacksAndMessages(null)
        groupActive = false
        p2pManager.removeGroup(p2pChannel, null)
        stopProxyServer()
        releaseLocks()
        stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() {
        val prefs = getSharedPreferences("bypass_vpn_prefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("host_is_running_flag", false).apply()
        mainHandler.removeCallbacksAndMessages(null)
        if (p2pReceiverRegistered) {
            try { unregisterReceiver(p2pStateReceiver) } catch (_: Exception) {}
            p2pReceiverRegistered = false
        }
        releaseLocks()
        // The system can destroy the service without a STOP intent. Shut the proxy down here too,
        // so its threads and sockets do not outlive the service. stop() is safe to call twice.
        stopProxyServer()
        isServiceRunning = false
        super.onDestroy()
    }

    private fun stopProxyServer() {
        proxyServer?.onActivityChanged = null
        proxyServer?.stop()
        proxyServer = null
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
