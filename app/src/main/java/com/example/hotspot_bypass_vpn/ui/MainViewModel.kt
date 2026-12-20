package com.example.hotspot_bypass_vpn.ui

import android.app.Application
import android.content.Intent
import android.net.VpnService
import android.os.Build
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.hotspot_bypass_vpn.HostService
import com.example.hotspot_bypass_vpn.MyVpnServiceTun2Socks
import com.example.hotspot_bypass_vpn.core.CheckItem
import com.example.hotspot_bypass_vpn.core.ClientState
import com.example.hotspot_bypass_vpn.core.ConnectionState
import com.example.hotspot_bypass_vpn.core.DiagnosticsLog
import com.example.hotspot_bypass_vpn.core.HostState
import com.example.hotspot_bypass_vpn.core.Prefs
import com.example.hotspot_bypass_vpn.core.SystemChecks
import com.example.hotspot_bypass_vpn.core.Validation
import com.example.hotspot_bypass_vpn.core.isActive
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** One-off requests the screen cannot do itself: they need the Activity. */
sealed interface UiEvent {
    data class RequestVpnPermission(val intent: Intent) : UiEvent
}

/** Result of pressing Save in Settings. */
data class WifiSettingsErrors(
    val ssid: Validation.SsidProblem? = null,
    val password: Validation.PasswordProblem? = null
) {
    val isValid: Boolean get() = ssid == null && password == null
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app: Application get() = getApplication()
    val prefs = Prefs(application)

    val host: StateFlow<HostState> = ConnectionState.host
    val client: StateFlow<ClientState> = ConnectionState.client
    val log: StateFlow<List<String>> = DiagnosticsLog.lines

    private val _shareChecks = MutableStateFlow(SystemChecks.shareChecks(application))
    val shareChecks: StateFlow<List<CheckItem>> = _shareChecks.asStateFlow()

    private val _connectChecks = MutableStateFlow(SystemChecks.connectChecks(application))
    val connectChecks: StateFlow<List<CheckItem>> = _connectChecks.asStateFlow()

    private val _currentWifi = MutableStateFlow<String?>(null)
    val currentWifi: StateFlow<String?> = _currentWifi.asStateFlow()

    private val _band = MutableStateFlow(prefs.selectedBand)
    val band: StateFlow<Int> = _band.asStateFlow()

    /** True after the user dismissed the VPN prompt, until the next attempt. */
    private val _vpnDenied = MutableStateFlow(false)
    val vpnDenied: StateFlow<Boolean> = _vpnDenied.asStateFlow()

    private val events = Channel<UiEvent>(Channel.BUFFERED)
    val uiEvents: Flow<UiEvent> = events.receiveAsFlow()

    private var pendingConnect: Pair<String, Int>? = null

    /** Navigation back stack. The last entry is on screen. */
    val backStack: SnapshotStateList<Screen> = mutableStateListOf<Screen>(Screen.Home).apply {
        if (!prefs.guideSeen) add(Screen.Guide(chapter = null))
    }

    /** +1 when the last change pushed a screen, -1 when it went back; drives the slide direction. */
    var lastNavDirection = 1
        private set

    val appVersion: String = try {
        @Suppress("DEPRECATION")
        application.packageManager.getPackageInfo(application.packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }

    // ---- Checks ----

    /** Runs every check again. Called on each resume, so rows update after a trip to Settings. */
    fun refreshChecks() {
        _shareChecks.value = SystemChecks.shareChecks(app)
        _connectChecks.value = SystemChecks.connectChecks(app)
        _currentWifi.value = SystemChecks.currentWifiName(app)
        reconcileStaleState()
    }

    /**
     * If a service died without telling us, do not show it as running. Starting/Checking are
     * skipped: the service may simply not have reached onStartCommand yet.
     */
    private fun reconcileStaleState() {
        if (host.value is HostState.Sharing && !HostService.isServiceRunning) {
            ConnectionState.setHost(HostState.Off)
        }
        val c = client.value
        if ((c is ClientState.Connected || c is ClientState.Reconnecting) && !MyVpnServiceTun2Socks.isServiceRunning) {
            ConnectionState.setClient(ClientState.Off)
        }
    }

    // ---- Navigation ----

    fun navigate(screen: Screen) {
        if (backStack.lastOrNull() == screen) return
        lastNavDirection = 1
        backStack.add(screen)
    }

    fun back(): Boolean {
        if (backStack.size <= 1) return false
        lastNavDirection = -1
        backStack.removeAt(backStack.lastIndex)
        return true
    }

    /** Opens a flow from a notification tap, on top of Home. */
    fun openFromNotification(screen: Screen) {
        lastNavDirection = 1
        backStack.clear()
        backStack.add(Screen.Home)
        backStack.add(screen)
    }

    fun finishGuide() {
        prefs.guideSeen = true
        if (backStack.lastOrNull() is Screen.Guide) back()
    }

    // ---- Share ----

    fun setBand(value: Int) {
        _band.value = value
        prefs.selectedBand = value
    }

    fun startSharing() {
        if (client.value.isActive) return
        val intent = Intent(app, HostService::class.java).putExtra(HostService.EXTRA_WIFI_BAND, _band.value)
        ConnectionState.setHost(HostState.Starting)
        ContextCompat.startForegroundService(app, intent)
    }

    fun stopSharing() {
        if (HostService.isServiceRunning) {
            app.startService(Intent(app, HostService::class.java).setAction(HostService.ACTION_STOP))
        } else {
            prefs.hostWasRunning = false
            ConnectionState.setHost(HostState.Off)
        }
    }

    fun dismissHostError() {
        if (host.value is HostState.Error) ConnectionState.setHost(HostState.Off)
    }

    // ---- Connect ----

    /** Validates, saves and starts the VPN (asking for permission first if Android needs it). */
    fun connect(ipText: String, portText: String): Boolean {
        val ip = ipText.trim()
        val port = Validation.parsePort(portText)
        if (!Validation.isValidIpv4(ip) || port == null) return false
        if (host.value.isActive) return false

        prefs.lastProxyIp = ip
        prefs.lastProxyPort = port
        _vpnDenied.value = false

        val permissionIntent = VpnService.prepare(app)
        if (permissionIntent != null) {
            pendingConnect = ip to port
            viewModelScope.launch { events.send(UiEvent.RequestVpnPermission(permissionIntent)) }
        } else {
            startVpn(ip, port)
        }
        return true
    }

    fun onVpnPermissionResult(granted: Boolean) {
        val target = pendingConnect
        pendingConnect = null
        if (granted && target != null) {
            startVpn(target.first, target.second)
        } else if (!granted) {
            _vpnDenied.value = true
        }
    }

    private fun startVpn(ip: String, port: Int) {
        ConnectionState.setClient(ClientState.Checking)
        val intent = Intent(app, MyVpnServiceTun2Socks::class.java)
            .putExtra(MyVpnServiceTun2Socks.EXTRA_PROXY_IP, ip)
            .putExtra(MyVpnServiceTun2Socks.EXTRA_PROXY_PORT, port)
        ContextCompat.startForegroundService(app, intent)
    }

    fun reconnect() {
        if (VpnService.prepare(app) != null) {
            // Permission was lost (another VPN took over): go through the normal flow.
            connect(prefs.lastProxyIp, prefs.lastProxyPort.toString())
            return
        }
        val intent = Intent(app, MyVpnServiceTun2Socks::class.java)
            .setAction(MyVpnServiceTun2Socks.ACTION_RECONNECT)
            .putExtra(MyVpnServiceTun2Socks.EXTRA_PROXY_IP, prefs.lastProxyIp)
            .putExtra(MyVpnServiceTun2Socks.EXTRA_PROXY_PORT, prefs.lastProxyPort)
        ConnectionState.setClient(ClientState.Checking)
        ContextCompat.startForegroundService(app, intent)
    }

    fun disconnect() {
        if (MyVpnServiceTun2Socks.isServiceRunning) {
            app.startService(Intent(app, MyVpnServiceTun2Socks::class.java).setAction(MyVpnServiceTun2Socks.ACTION_STOP))
        } else {
            prefs.vpnWasRunning = false
            ConnectionState.setClient(ClientState.Off)
        }
    }

    fun dismissClientError() {
        if (client.value is ClientState.Error) ConnectionState.setClient(ClientState.Off)
        _vpnDenied.value = false
    }

    // ---- Settings ----

    fun checkWifiSettings(ssid: String, password: String) = WifiSettingsErrors(
        ssid = Validation.ssidProblem(ssid),
        password = Validation.passwordProblem(password)
    )

    /** Saves the Wi-Fi name and password. Returns true if sharing was restarted to use them. */
    fun saveWifiSettings(ssid: String, password: String): Boolean {
        if (!checkWifiSettings(ssid, password).isValid) return false
        val changed = ssid != prefs.wifiSsid || password != prefs.wifiPassword
        prefs.wifiSsid = ssid
        prefs.wifiPassword = password
        if (changed && HostService.isServiceRunning && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.startForegroundService(
                app,
                Intent(app, HostService::class.java).setAction(HostService.ACTION_RESTART_GROUP)
            )
            return true
        }
        return false
    }

    fun clearLog() = DiagnosticsLog.clear()
}
