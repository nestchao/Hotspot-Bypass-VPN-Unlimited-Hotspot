package com.example.hotspot_bypass_vpn.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Why sharing stopped or could not start. The UI turns each one into plain words. */
enum class HostError {
    /** Wi-Fi Direct group could not be created, even after retries and the legacy fallback. */
    GROUP_FAILED,
    /** Another app already uses the proxy port. */
    PORT_IN_USE,
    /** The proxy server failed to start for another reason. */
    PROXY_FAILED,
    /** Wi-Fi Direct is not available on this phone. */
    P2P_UNSUPPORTED,
    /** Location / nearby-devices permission was missing. */
    PERMISSION_MISSING
}

/** Why the VPN stopped or could not start. */
enum class ClientError {
    /** The host phone did not answer the first checks. */
    HOST_UNREACHABLE,
    /** The connection to the host was lost and did not come back. */
    HOST_LOST,
    /** Android refused to create the VPN interface. */
    VPN_INTERFACE_FAILED,
    /** The tun2socks engine failed to start. */
    ENGINE_FAILED,
    /** Another VPN app took over, or the VPN permission was removed. */
    REVOKED
}

sealed interface HostState {
    data object Off : HostState
    data object Starting : HostState
    data class Sharing(
        val ssid: String,
        val password: String,
        val ip: String,
        val port: Int,
        val band: Int,
        val connectedDevices: Int
    ) : HostState
    data class Error(val reason: HostError, val detail: String? = null) : HostState
}

sealed interface ClientState {
    data object Off : ClientState
    data object Checking : ClientState
    data class Connected(val ip: String, val port: Int) : ClientState
    data class Reconnecting(val attempt: Int) : ClientState
    data class Error(val reason: ClientError, val ip: String, val port: Int) : ClientState
}

val HostState.isActive: Boolean get() = this is HostState.Starting || this is HostState.Sharing
val ClientState.isActive: Boolean
    get() = this is ClientState.Checking || this is ClientState.Connected || this is ClientState.Reconnecting

/**
 * One place for the state of both modes. Both services run in the app's main process and write
 * here; the UI only reads. This replaces the old getRunningServices() guesses and log broadcasts.
 */
object ConnectionState {
    private val _host = MutableStateFlow<HostState>(HostState.Off)
    val host: StateFlow<HostState> = _host.asStateFlow()

    private val _client = MutableStateFlow<ClientState>(ClientState.Off)
    val client: StateFlow<ClientState> = _client.asStateFlow()

    /** True while an app screen is on top, so the host only polls device counts when someone looks. */
    private val _uiVisible = MutableStateFlow(false)
    val uiVisible: StateFlow<Boolean> = _uiVisible.asStateFlow()

    fun setHost(state: HostState) {
        _host.value = state
    }

    fun updateHost(transform: (HostState) -> HostState) = _host.update(transform)

    fun setClient(state: ClientState) {
        _client.value = state
    }

    fun setUiVisible(visible: Boolean) {
        _uiVisible.value = visible
    }
}

/** The diagnostics log shown (collapsed) in Settings. Keeps the newest [MAX_LINES] lines. */
object DiagnosticsLog {
    private const val MAX_LINES = 300
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    fun add(message: String) {
        val stamped = synchronized(timeFormat) { timeFormat.format(Date()) } + "  " + message
        _lines.update { (it + stamped).takeLast(MAX_LINES) }
    }

    fun clear() {
        _lines.value = emptyList()
    }
}
