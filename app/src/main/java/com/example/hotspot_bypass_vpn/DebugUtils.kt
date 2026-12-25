package com.example.hotspot_bypass_vpn

import android.util.Log
import java.net.InetSocketAddress
import java.net.Socket

object DebugUtils {
    private const val TAG = "VPN_DEBUG"

    fun log(message: String) {
        Log.d(TAG, "[${Thread.currentThread().name}] $message")
    }

    fun error(message: String, e: Throwable? = null) {
        Log.e(TAG, "[${Thread.currentThread().name}] $message", e)
    }

    fun testProxyConnection(proxyIp: String, proxyPort: Int, openSocket: () -> Socket = { Socket() }): Boolean {
        return try {
            log("Testing connection to proxy: $proxyIp:$proxyPort")
            // use {} closes the socket on failure too, not only after a successful connect.
            openSocket().use { it.connect(InetSocketAddress(proxyIp, proxyPort), 5000) }
            log("✓ Proxy connection test PASSED")
            true
        } catch (e: Exception) {
            error("✗ Proxy connection test FAILED: ${e.message}")
            false
        }
    }
}
