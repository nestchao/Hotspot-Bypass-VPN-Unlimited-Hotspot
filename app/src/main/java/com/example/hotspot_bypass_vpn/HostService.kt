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
import androidx.core.app.NotificationCompat
import android.util.Log

class HostService : Service() {

    private var proxyServer: ProxyServer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    private lateinit var p2pManager: WifiP2pManager
    private lateinit var p2pChannel: WifiP2pManager.Channel
    private var preferredBand = 1 // 1 for 2.4GHz, 2 for 5GHz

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
            // Also clear host_was_running: the notification's Stop button does not go through
            // MainActivity, and BootReceiver would otherwise resume sharing after a reboot.
            prefs.edit()
                .putBoolean("host_is_running_flag", false)
                .putBoolean("host_was_running", false)
                .apply()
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
        // Use the Builder to set the specific password (Android 10+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val prefs = getSharedPreferences("bypass_vpn_prefs", MODE_PRIVATE)
                val ssid = prefs.getString("wifi_ssid", "DIRECT-HotspotBypass") ?: "DIRECT-HotspotBypass"
                val password = prefs.getString("wifi_password", "87654321") ?: "87654321"

                // 2437MHz = 2.4GHz Channel 6 | 5180MHz = 5GHz Channel 36
                val frequency = if (preferredBand == 1) 2437 else 5180

                val config = WifiP2pConfig.Builder()
                    .setNetworkName(ssid)
                    .setPassphrase(password)
                    .setGroupOperatingFrequency(frequency)
                    .build()

                p2pManager.createGroup(p2pChannel, config, object : WifiP2pManager.ActionListener {
                    override fun onSuccess() {
                        updateNotification("✓ Sharing Active | Pass: $password")
                    }
                    override fun onFailure(reason: Int) {
                        Log.e("HostService", "Config Group failed ($reason), trying legacy...")
                        createLegacyGroup()
                    }
                })
                return
            } catch (e: Exception) {
                Log.e("HostService", "Builder error: ${e.message}")
            }
        }
        createLegacyGroup()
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