package com.example.hotspot_bypass_vpn

import android.annotation.SuppressLint
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pManager
import android.os.*
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import android.util.Log

// 2437 MHz = 2.4 GHz channel 6 | 5180 MHz = 5 GHz channel 36
internal fun defaultShareFrequency(band: Int): Int = if (band == 1) 2437 else 5180

/**
 * The channel to share on. When this phone is on a Wi-Fi in the chosen band, that is the Wi-Fi's own
 * channel: many phones have one radio for both, and switching between two channels delays every packet.
 */
internal fun shareFrequency(band: Int, ownWifiFrequency: Int?): Int =
    ownWifiFrequency?.takeIf { wifiBand(it) == band } ?: defaultShareFrequency(band)

/** The band number used by the band choice, or null when the phone is on no Wi-Fi or on another band. */
internal fun wifiBand(frequency: Int?): Int? = when (frequency) {
    in 2400..2500 -> 1
    in 5150..5900 -> 2
    else -> null
}

@Suppress("DEPRECATION")
internal fun ownWifiFrequency(context: Context): Int? =
    (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).connectionInfo?.frequency

class HostService : Service() {

    private var proxyServer: ProxyServer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    private lateinit var p2pManager: WifiP2pManager
    private lateinit var p2pChannel: WifiP2pManager.Channel
    private var preferredBand = 1 // 1 for 2.4GHz, 2 for 5GHz
    private var credentials: WifiCredentials? = null

    companion object {
        var isServiceRunning = false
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
            prefs.edit().putBoolean("host_is_running_flag", false).apply()
            stopGroupAndService()
            return START_NOT_STICKY
        }

        val notification = createNotification("Host is active")

        if (isServiceRunning) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(2, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(2, notification)
            }
            acquireLocks()
            return START_STICKY
        }

        isServiceRunning = true
        prefs.edit().putBoolean("host_is_running_flag", true).apply()

        if (intent != null) {
            preferredBand = intent.getIntExtra("WIFI_BAND", 1)
            prefs.edit().putInt("last_wifi_band", preferredBand).apply()
        } else {
            preferredBand = prefs.getInt("last_wifi_band", 1)
        }
        // The system restarts this service without an intent, in a new process that reads the
        // saved values from disk.
        credentials = WifiCredentials.from(intent) ?: WifiCredentials.read(this)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(2, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(2, notification)
        }
        acquireLocks()

        if (proxyServer == null) {
            proxyServer = ProxyServer()
            proxyServer?.start()
        }

        setupWifiDirectGroup()

        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun setupWifiDirectGroup() {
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
        // Use the Builder to set the specific password (Android 10+). Without saved credentials
        // Android picks a random name and password, which the app shows as well.
        val wifi = credentials
        if (wifi != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            createGroup(wifi, shareFrequency(preferredBand, ownWifiFrequency(this)))
        } else {
            createLegacyGroup()
        }
    }

    @SuppressLint("MissingPermission")
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun createGroup(wifi: WifiCredentials, frequency: Int) {
        try {
            val config = WifiP2pConfig.Builder()
                .setNetworkName(wifi.ssid)
                .setPassphrase(wifi.password)
                .setGroupOperatingFrequency(frequency)
                .build()

            p2pManager.createGroup(p2pChannel, config, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    updateNotification("✓ Sharing Active")
                }
                override fun onFailure(reason: Int) {
                    // Sharing is not allowed on every channel a router may use.
                    val default = defaultShareFrequency(preferredBand)
                    if (frequency != default) {
                        Log.w("HostService", "Sharing on $frequency MHz failed ($reason), trying $default MHz")
                        createGroup(wifi, default)
                        return
                    }
                    Log.e("HostService", "Config Group failed ($reason), trying legacy...")
                    createLegacyGroup()
                }
            })
        } catch (e: Exception) {
            Log.e("HostService", "Builder error: ${e.message}")
            createLegacyGroup()
        }
    }

    @SuppressLint("MissingPermission")
    private fun createLegacyGroup() {
        p2pManager.createGroup(p2pChannel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                updateNotification("✓ Sharing Active (Auto Password)")
            }
            override fun onFailure(reason: Int) {
                updateNotification("✗ Failed to create group")
            }
        })
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        Log.d("HostService", "App swiped — scheduling restart...")
        val prefs = getSharedPreferences("bypass_vpn_prefs", Context.MODE_PRIVATE)
        val savedBand = prefs.getInt("last_wifi_band", preferredBand)

        val restartIntent = Intent(applicationContext, HostService::class.java).apply {
            putExtra("WIFI_BAND", savedBand)
            credentials?.putInto(this)
        }
        scheduleServiceRestart(this, restartIntent, requestCode = 1, logTag = "HostService")

        super.onTaskRemoved(rootIntent)
    }

    private fun createNotification(content: String): Notification {
        val channelId = "host_service_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Host Service", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        val stopIntent = Intent(this, HostService::class.java).apply { action = "STOP" }
        val stopPendingIntent = PendingIntent.getService(this, 0, stopIntent, PendingIntent.FLAG_IMMUTABLE)

        return NotificationCompat.Builder(this, channelId)
            .setContentTitle("Hotspot Bypass Host")
            .setContentText(content)
            .setSmallIcon(android.R.drawable.ic_menu_share)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop Sharing", stopPendingIntent)
            .build()
    }

    private fun updateNotification(content: String) {
        val notification = createNotification(content)
        getSystemService(NotificationManager::class.java).notify(2, notification)
    }

    private fun acquireLocks() {
        // onStartCommand runs again on every restart request. Reuse the locks we already hold
        // instead of creating new ones, which left the old wake lock held forever.
        if (wakeLock?.isHeld != true) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BypassVPN::HostWakeLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        }

        if (wifiLock?.isHeld != true) {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "BypassVPN::WifiLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    private fun stopGroupAndService() {
        p2pManager.removeGroup(p2pChannel, null)
        stopProxyServer()
        stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() {
        val prefs = getSharedPreferences("bypass_vpn_prefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("host_is_running_flag", false).apply()
        wakeLock?.let { if (it.isHeld) it.release() }
        wifiLock?.let { if (it.isHeld) it.release() }
        // The system can destroy the service without a STOP intent. Shut the proxy down here too,
        // so its threads and sockets do not outlive the service. stop() is safe to call twice.
        stopProxyServer()
        isServiceRunning = false
        super.onDestroy()
    }

    private fun stopProxyServer() {
        proxyServer?.stop()
        proxyServer = null
    }

    override fun onBind(intent: Intent?): IBinder? = null
}