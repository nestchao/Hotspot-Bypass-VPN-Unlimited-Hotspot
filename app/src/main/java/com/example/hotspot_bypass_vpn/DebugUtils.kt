package com.example.hotspot_bypass_vpn

import android.util.Log
import com.example.hotspot_bypass_vpn.core.DiagnosticsLog
import java.net.InetSocketAddress
import java.net.Socket

object DebugUtils {
    private const val TAG = "VPN_DEBUG"

    fun log(message: String) {
        Log.d(TAG, "[${Thread.currentThread().name}] $message")
        DiagnosticsLog.add(message)
    }

    fun error(message: String, e: Throwable? = null) {
        Log.e(TAG, "[${Thread.currentThread().name}] $message", e)
        DiagnosticsLog.add(if (e?.message != null) "ERROR $message: ${e.message}" else "ERROR $message")
    }

    /** One TCP connect to the host. Returns true when it answers within [timeoutMs]. */
    fun testProxyConnection(proxyIp: String, proxyPort: Int, timeoutMs: Int = 5000): Boolean {
        return try {
            // use {} closes the socket on failure too, not only after a successful connect.
            Socket().use { it.connect(InetSocketAddress(proxyIp, proxyPort), timeoutMs) }
            true
        } catch (e: Exception) {
            log("Host $proxyIp:$proxyPort did not answer: ${e.message}")
            false
        }
    }
}
