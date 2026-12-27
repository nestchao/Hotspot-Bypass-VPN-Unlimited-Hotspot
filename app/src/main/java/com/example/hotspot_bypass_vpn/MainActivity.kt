package com.example.hotspot_bypass_vpn

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.net.wifi.p2p.WifiP2pGroup
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.UserManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import kotlin.concurrent.thread

private const val VPN_START_TIMEOUT_MS = 10_000L

class MainActivity : ComponentActivity(), WifiP2pManager.ConnectionInfoListener {

    private lateinit var manager: WifiP2pManager
    private lateinit var channel: WifiP2pManager.Channel
    private lateinit var receiver: BroadcastReceiver
    private val intentFilter = IntentFilter()

    private var hostInfoState = mutableStateOf<HostInfo?>(null)
    // Almost always this address, but Android can pick another one; see onConnectionInfoAvailable.
    private var groupOwnerIp = "192.168.49.1"
    private var logState = mutableStateListOf<String>()
    private var clientIp = mutableStateOf("192.168.49.1")
    private var clientPort = mutableStateOf("8080")
    private var selectedBand = mutableIntStateOf(1)
    private var ownWifiBand = mutableStateOf<Int?>(null)
    private var autostartOff = mutableStateOf(false)
    private var selectedTab = mutableIntStateOf(0)
    private var page = mutableStateOf(Page.HOME)

    // --- CRITICAL STATES ---
    private var isHostRunning = mutableStateOf(false)
    private var isClientRunning = mutableStateOf(false)
    // Turns true when the VPN service itself says it is up; isClientRunning is already true while it starts.
    private var isVpnReady = mutableStateOf(false)
    private var coachPath = mutableStateOf(CoachPath.DONE)
    private var onHostWifi = mutableStateOf(false)
    private var vpnProblem = mutableStateOf<VpnProblem?>(null)
    // When the VPN was asked to start, or null once the service has answered. See syncServiceStates.
    private var vpnStartedAt: Long? = null

    private lateinit var updates: Updates
    private var newer = mutableStateOf<String?>(null)
    private var newerLater = mutableStateOf(false)
    private var askingForUpdate = false
    private var updateCheck = mutableStateOf(UpdateCheck.IDLE)

    // What the running service says about itself, while this screen is open.
    private var live = mutableStateOf<Live?>(null)
    private val speed = SpeedMeter()
    private var answeredAt = 0L
    private val liveHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        manager = getSystemService(Context.WIFI_P2P_SERVICE) as WifiP2pManager
        channel = manager.initialize(this, mainLooper, null)

        intentFilter.apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
        }

        // From here to onDestroy, so that a failure is not missed while another app is in front.
        ContextCompat.registerReceiver(
            this, vpnStatusReceiver, IntentFilter(MyVpnServiceTun2Socks.ACTION_STATUS), ContextCompat.RECEIVER_NOT_EXPORTED
        )

        // Load saved band preference
        selectedBand.intValue = getSharedPreferences("bypass_vpn_prefs", Context.MODE_PRIVATE).getInt("selected_band", 1)

        updates = Updates(this)
        showUpdate()

        coachPath.value = loadCoachPath(this)
        // A connected device opens on its own page.
        if (coachPath.value == CoachPath.CONNECT || isServiceRunning(MyVpnServiceTun2Socks::class.java)) selectedTab.intValue = 1
        // Turning the device makes a new activity; stay on the same screen.
        savedInstanceState?.let {
            selectedTab.intValue = it.getInt("tab")
            page.value = Page.valueOf(it.getString("page") ?: Page.HOME.name)
        } ?: showTabFrom(intent)

        checkPermissions()

        setContent {
            BypassVPNTheme {
                BackHandler(enabled = page.value != Page.HOME) { page.value = Page.HOME }
                App(state(), actions)
            }
        }
    }

    // A tap on a notification.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        showTabFrom(intent)
    }

    private fun showTabFrom(intent: Intent?) {
        val tab = intent?.getIntExtra(Notice.EXTRA_TAB, -1) ?: -1
        if (tab < 0) return
        selectedTab.intValue = tab
        page.value = Page.HOME
    }

    private fun state() = Ui(
        page = page.value, tab = selectedTab.intValue, sharing = isHostRunning.value, details = hostInfoState.value,
        vpn = isClientRunning.value, vpnReady = isVpnReady.value, onHostWifi = onHostWifi.value && !isHostRunning.value, live = live.value,
        band = selectedBand.intValue, ownBand = ownWifiBand.value, address = clientIp.value, port = clientPort.value,
        problem = vpnProblem.value, autostartOff = autostartOff.value, coach = coachPath.value, log = logState.toList(),
        version = updates.own, newer = newer.value, newerLater = newerLater.value, check = updateCheck.value
    )

    private val actions = object : Actions {
        override fun open(page: Page) {
            if (updateCheck.value != UpdateCheck.ASKING) updateCheck.value = UpdateCheck.IDLE
            this@MainActivity.page.value = page
        }
        override fun choose(tab: Int) { selectedTab.intValue = tab }
        override fun coach(path: CoachPath) {
            setCoachPath(path)
            if (path == CoachPath.SHARE) selectedTab.intValue = 0
            if (path == CoachPath.CONNECT) selectedTab.intValue = 1
        }
        override fun band(band: Int) {
            selectedBand.intValue = band
            getSharedPreferences("bypass_vpn_prefs", Context.MODE_PRIVATE).edit().putInt("selected_band", band).apply()
        }
        override fun startSharing() = handleStartHost()
        override fun stopSharing() = handleStopHost()
        override fun address(ip: String, port: String) {
            clientIp.value = ip
            clientPort.value = port
        }
        override fun startVpn() = handleConnectClient()
        override fun stopVpn() = handleStopClient()
        override fun reconnect() = handleReconnectVPN()
        override fun joined() { onHostWifi.value = true }
        override fun openSettings(action: String) = this@MainActivity.openSettings(action)
        override fun checkForUpdate() {
            updateCheck.value = UpdateCheck.ASKING
            lookForUpdate(byHand = true)
        }
        override fun download() {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(NEWEST_APK)))
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(this@MainActivity, "Open $NEWEST_APK in a browser.", Toast.LENGTH_LONG).show()
            }
        }
        override fun notNow() {
            updates.notNow()
            showUpdate()
        }
        override fun credentials() = WifiCredentials.loadOrCreate(this@MainActivity)
        override fun save(credentials: WifiCredentials) {
            WifiCredentials.save(this@MainActivity, credentials)
            if (isHostRunning.value) {
                handleStopHost()
                Handler(Looper.getMainLooper()).postDelayed({ handleStartHost() }, 2000)
            }
            page.value = Page.HOME
        }
    }

    private fun setCoachPath(path: CoachPath) {
        coachPath.value = path
        saveCoachPath(this, path)
    }

    private fun showUpdate() {
        newer.value = updates.newer
        newerLater.value = updates.later
    }

    /**
     * Asks at most once a day, or when the user wants it. Without internet it stays quiet, except for
     * the answer in the settings, and asks again when the app is opened.
     */
    private fun lookForUpdate(byHand: Boolean = false) {
        if (BuildConfig.FDROID || askingForUpdate || !(byHand || updates.isDue)) return
        askingForUpdate = true
        // This app does not use its own VPN, so on the other phone's Wi-Fi it asks through that phone.
        val port = clientPort.value.toIntOrNull()?.takeIf { it in 1..65535 } ?: 8080
        val proxy = if (isVpnReady.value) Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved(clientIp.value.trim(), port)) else Proxy.NO_PROXY
        thread {
            val found = try { newestVersion(proxy) } catch (e: IOException) { null }
            runOnUiThread {
                askingForUpdate = false
                if (found != null) updates.found(found)
                if (updateCheck.value == UpdateCheck.ASKING) updateCheck.value = if (found != null) UpdateCheck.NEWEST else UpdateCheck.FAILED
                showUpdate()
            }
        }
    }

    private fun closeCoach() = setCoachPath(CoachPath.DONE)

    private fun handleReconnectVPN() {
        logState.add("Reconnecting VPN...")
        val stopIntent = Intent(this, MyVpnServiceTun2Socks::class.java).apply {
            action = MyVpnServiceTun2Socks.ACTION_STOP
        }
        startService(stopIntent)
        thread {
            Thread.sleep(2000)
            runOnUiThread {
                startVpnService(clientIp.value, clientPort.value.toIntOrNull() ?: 8080)
                logState.add("VPN reconnected")
            }
        }
    }

    private fun handleStartHost() {
        if (checkHardwareStatus()) {
            if (!isIgnoringBatteryOptimizations()) {
                Toast.makeText(this, "Choose \"Allow\" or \"No restrictions\", then start sharing again.", Toast.LENGTH_LONG).show()
                openSettings(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                return
            }
            val intent = Intent(this, HostService::class.java).apply { putExtra("WIFI_BAND", selectedBand.intValue) }
            WifiCredentials.loadOrCreate(this).putInto(intent)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
            isHostRunning.value = true
            logState.add("Starting Host Service...")
            forgetLive()
            StartAtBoot.saveSharing(this, true)
        }
    }

    private fun handleStopHost() {
        stopSharing(this)
        hostInfoState.value = null
        isHostRunning.value = false
        forgetLive()
        logState.add("Host Service Stopped.")
    }

    private fun handleConnectClient() {
        val address = clientIp.value.trim()
        val port = clientPort.value.toIntOrNull()
        val validAddress = address.split('.').let { octets ->
            octets.size == 4 && octets.all { it.isNotEmpty() && it.length <= 3 && (it.toIntOrNull()?.let { number -> number in 0..255 } == true) }
        }
        if (!validAddress || port == null || port !in 1..65535) {
            Toast.makeText(this, "Enter a valid host IP and port (1-65535).", Toast.LENGTH_LONG).show()
            return
        }
        if (checkHardwareStatus()) {
            if (!isIgnoringBatteryOptimizations()) {
                vpnProblem.value = VpnProblem.BATTERY_LIMITED
                logState.add("VPN not started: battery saving is on for this app.")
                return
            }
            if (getPrivateDnsMode() == "hostname") {
                Toast.makeText(this, "Disable Private DNS first!", Toast.LENGTH_LONG).show()
                navigateToPrivateDnsSettings()
                return
            }
            prepareVpn(address, port)
        }
    }

    private fun handleStopClient() {
        stopVpn(this)
        isClientRunning.value = false
        isVpnReady.value = false
        vpnStartedAt = null
        forgetLive()
        logState.add("VPN Client Stopped.")
    }

    private fun startVpnService(ip: String, port: Int) {
        StartAtBoot.saveAddress(this, ip, port)
        val intent = Intent(this, MyVpnServiceTun2Socks::class.java).apply {
            putExtra("PROXY_IP", ip)
            putExtra("PROXY_PORT", port)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
        isClientRunning.value = true
        isVpnReady.value = false
        vpnStartedAt = SystemClock.elapsedRealtime()
        vpnProblem.value = null
        forgetLive()
        logState.add("VPN Client Starting...")
        StartAtBoot.saveVpn(this, true)
        saveVpnWanted(this, true)
    }

    override fun onConnectionInfoAvailable(info: WifiP2pInfo?) {
        if (info != null && info.groupFormed && info.isGroupOwner && isServiceRunning(HostService::class.java)) {
            isHostRunning.value = true
            info.groupOwnerAddress?.hostAddress?.let { address ->
                groupOwnerIp = address
                hostInfoState.value = hostInfoState.value?.copy(ip = address)
            }
        }
    }

    fun updateGroupInfo(group: WifiP2pGroup?) {
        // The Wi-Fi stays up when Android closes the service or the app is updated. Without the service
        // nothing is shared, so that must not look like sharing.
        val sharing = isServiceRunning(HostService::class.java)
        if (group != null && group.isGroupOwner && sharing) {
            hostInfoState.value = HostInfo(
                ssid = group.networkName ?: "Unknown",
                pass = group.passphrase ?: "N/A",
                ip = groupOwnerIp,
                port = "8080"
            )
            isHostRunning.value = true
        } else if (!sharing) {
            hostInfoState.value = null
            isHostRunning.value = false
        }
    }

    private fun checkPermissions() {
        val permissions = mutableListOf(wifiDirectPermission, Manifest.permission.CHANGE_WIFI_STATE, Manifest.permission.ACCESS_WIFI_STATE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        ActivityCompat.requestPermissions(this, permissions.toTypedArray(), 101)
    }

    private fun checkHardwareStatus(): Boolean {
        val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager
        if (!wifiManager.isWifiEnabled) {
            startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
            return false
        }
        return true
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            pm.isIgnoringBatteryOptimizations(packageName)
        } else true
    }

    private fun prepareVpn(ip: String, port: Int) {
        val intent = VpnService.prepare(this)
        if (intent != null) {
            startActivityForResult(intent, 102)
        } else {
            startVpnService(ip, port)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 102) return
        if (resultCode == RESULT_OK) {
            startVpnService(clientIp.value, clientPort.value.toIntOrNull() ?: 8080)
        } else {
            showVpnRefusal()
        }
    }

    // Android closes its VPN question without showing it when another VPN is always-on or when VPNs
    // are restricted. The result is the same as when the user taps Cancel.
    private fun showVpnRefusal() {
        val userManager = getSystemService(Context.USER_SERVICE) as UserManager
        val restricted = userManager.hasUserRestriction(UserManager.DISALLOW_CONFIG_VPN)
        vpnProblem.value = if (restricted) VpnProblem.RESTRICTED else VpnProblem.NOT_ALLOWED
        logState.add(if (restricted) "VPN not started: this phone does not allow new VPNs." else "VPN not started: Android did not allow it.")
    }

    private fun openSettings(action: String) {
        val intent = Intent(action)
        // As its own task: otherwise the app's icon would lead back to the Wi-Fi page.
        if (action == Settings.ACTION_WIFI_SETTINGS) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // This page opens for one app, so it has to be told which.
        if (action == Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS) intent.data = Uri.parse("package:$packageName")
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private val vpnStatusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            intent?.getStringExtra(MyVpnServiceTun2Socks.EXTRA_LOG)?.let { logState.add(it) }
            val problem = intent?.getStringExtra(MyVpnServiceTun2Socks.EXTRA_PROBLEM)?.let(VpnProblem::valueOf)
            vpnStartedAt = null
            vpnProblem.value = problem
            isClientRunning.value = problem == null
            isVpnReady.value = problem == null
            saveVpnWanted(this@MainActivity, problem == null)
            if (problem == null) lookForUpdate()
        }
    }

    override fun onResume() {
        super.onResume()
        receiver = WiFiDirectBroadcastReceiver(manager, channel, this)
        registerReceiver(receiver, intentFilter)

        // SYNC STATES ON RESUME
        syncServiceStates()
        ownWifiBand.value = wifiBand(ownWifiFrequency(this))
        autostartOff.value = isAutostartOff(this)
        onHostWifi.value = isOnHostWifi(this)
        // Someone who already shares or connects does not need the first-time guide.
        if (coachPath.value == CoachPath.ASK && (isHostRunning.value || isClientRunning.value || isVpnWanted(this))) closeCoach()
        if (!isClientRunning.value && isVpnWanted(this)) {
            vpnProblem.value = VpnProblem.STOPPED
            selectedTab.intValue = 1 // The message is on the client screen.
            saveVpnWanted(this, false)
        }
        if (vpnProblem.value == VpnProblem.BATTERY_LIMITED && isIgnoringBatteryOptimizations()) vpnProblem.value = null

        ContextCompat.registerReceiver(this, liveReceiver, IntentFilter(LiveReport.ANSWER), ContextCompat.RECEIVER_NOT_EXPORTED)
        answeredAt = SystemClock.elapsedRealtime()
        liveHandler.post(askForLive)
        showUpdate()
        lookForUpdate()
    }

    private val askForLive = object : Runnable {
        override fun run() {
            liveHandler.postDelayed(this, 1_000)
            val sharing = isHostRunning.value && hostInfoState.value != null
            if (!sharing && !isClientRunning.value) {
                answeredAt = SystemClock.elapsedRealtime()
                return
            }
            sendBroadcast(Intent(if (sharing) LiveReport.SHARING else LiveReport.VPN).setPackage(packageName))
            if (SystemClock.elapsedRealtime() - answeredAt < if (live.value == null) 2_500 else 4_000) return
            // It does not answer: it was stopped in its notification, or Android closed it.
            answeredAt = SystemClock.elapsedRealtime()
            forgetLive()
            syncServiceStates()
            isVpnReady.value = false // If the VPN runs, it is still looking for the other phone.
            onHostWifi.value = isOnHostWifi(this@MainActivity)
            if (!isHostRunning.value) hostInfoState.value = null
        }
    }

    private val liveReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent) {
            // A late answer from a service that was stopped.
            if (!(if (intent.getStringExtra("question") == LiveReport.SHARING) isHostRunning.value else isClientRunning.value)) return
            answeredAt = SystemClock.elapsedRealtime()
            isVpnReady.value = isClientRunning.value
            if (isVpnReady.value) onHostWifi.value = isOnHostWifi(this@MainActivity) // Android can move to another Wi-Fi.
            val now = intent.getLongExtra("now", 0)
            val (down, up) = speed.take(now, intent.getLongExtra("down", -1), intent.getLongExtra("up", -1))
            val at = intent.getLongArrayExtra("at") ?: LongArray(0)
            val ms = intent.getIntArrayExtra("ms") ?: IntArray(0)
            live.value = Live(
                now, (now - intent.getLongExtra("started", now)) / 1000, down, up, List(minOf(at.size, ms.size)) { Delay(at[it], ms[it]) },
                used = intent.getLongExtra("down", -1).takeIf { it >= 0 }?.plus(intent.getLongExtra("up", 0)),
                month = intent.getLongExtra("month", -1).takeIf { it >= 0 },
                joined = (intent.getLongArrayExtra("bytes") ?: LongArray(0)).mapIndexed { i, bytes ->
                    Joined(intent.getStringArrayExtra("names")?.getOrNull(i), intent.getStringArrayExtra("ips")?.getOrNull(i), bytes)
                }
            )
        }
    }

    private fun forgetLive() {
        live.value = null
        speed.clear()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", selectedTab.intValue)
        outState.putString("page", page.value.name)
    }

    override fun onPause() {
        super.onPause()
        try { unregisterReceiver(receiver) } catch (e: Exception) {}
        liveHandler.removeCallbacks(askForLive)
        unregisterReceiver(liveReceiver)
        speed.clear() // The next speed is not the average over the time away.
    }

    override fun onDestroy() {
        unregisterReceiver(vpnStatusReceiver)
        super.onDestroy()
    }

    private fun getPrivateDnsMode(): String {
        return try {
            Settings.Global.getString(contentResolver, "private_dns_mode") ?: "off"
        } catch (e: Exception) { "unknown" }
    }

    private fun navigateToPrivateDnsSettings() {
        try {
            startActivity(Intent("android.settings.DNS_SETTINGS"))
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun isServiceRunning(serviceClass: Class<*>): Boolean {
        val manager = getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        @Suppress("DEPRECATION")
        for (service in manager.getRunningServices(Integer.MAX_VALUE)) {
            // A service whose process was killed can stay listed, without a process.
            if (serviceClass.name == service.service.className && service.pid != 0) {
                return true
            }
        }
        return false
    }

    private fun syncServiceStates() {
        // Coming back from Android's VPN question, the service was only just asked to start and is not
        // listed yet. Its own answer follows within seconds.
        val starting = vpnStartedAt?.let { SystemClock.elapsedRealtime() - it < VPN_START_TIMEOUT_MS } == true
        isClientRunning.value = starting || isServiceRunning(MyVpnServiceTun2Socks::class.java)
        if (!starting) isVpnReady.value = isClientRunning.value
        isHostRunning.value = isServiceRunning(HostService::class.java)

        if (mayUseWifiDirect(this)) {
            try {
                manager.requestGroupInfo(channel) { group ->
                    if (group != null) {
                        updateGroupInfo(group)
                    } else {
                        if (!isServiceRunning(HostService::class.java)) {
                            isHostRunning.value = false
                        }
                    }
                }
                manager.requestConnectionInfo(channel, this)
            } catch (e: SecurityException) {
                logState.add("Sync error: Permission denied")
            }
        }
    }
}
