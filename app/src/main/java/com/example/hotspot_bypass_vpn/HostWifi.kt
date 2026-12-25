package com.example.hotspot_bypass_vpn

import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.io.IOException
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The Wi-Fi network the host phone is on. It has no internet of its own, so with mobile data on
 * Android sends every ordinary socket over mobile data, where the host cannot be reached.
 * Asking for this network also keeps it connected next to mobile data.
 */
internal class HostWifi(
    private val connectivity: ConnectivityManager,
    private val host: InetAddress
) : ConnectivityManager.NetworkCallback(), HostSockets {
    private val found = CountDownLatch(1)

    @Volatile
    private var network: Network? = null

    fun open() {
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        connectivity.requestNetwork(request, this)
    }

    /** Waits until Android reports a Wi-Fi that contains the host. False when there is none. */
    fun await(timeoutMs: Long): Boolean {
        found.await(timeoutMs, TimeUnit.MILLISECONDS)
        return network != null
    }

    /** Whether Android already uses this Wi-Fi for sockets that are not tied to a network. */
    fun isDefault(): Boolean = network != null && network == connectivity.activeNetwork

    override fun tcp(): Socket = open(Socket()) { bindSocket(it) }

    override fun udp(): DatagramSocket = open(DatagramSocket()) { bindSocket(it) }

    private fun <T : java.io.Closeable> open(socket: T, bind: Network.(T) -> Unit): T {
        try {
            (network ?: throw IOException("The host's Wi-Fi is not connected")).bind(socket)
            return socket
        } catch (error: IOException) {
            socket.close()
            throw error
        }
    }

    fun close() {
        try {
            connectivity.unregisterNetworkCallback(this)
        } catch (_: IllegalArgumentException) {
            // It was never opened.
        }
    }

    override fun onLinkPropertiesChanged(changed: Network, link: LinkProperties) {
        if (link.routes.any { !it.isDefaultRoute && it.matches(host) }) {
            network = changed
            found.countDown()
        }
    }

    override fun onLost(lost: Network) {
        if (lost == network) network = null
    }
}
