package com.example.hotspot_bypass_vpn

import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.io.Closeable
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket

/** How the proxy reaches the internet. */
internal interface WayOut {
    fun find(name: String): InetAddress
    fun tcp(): Socket
    fun udp(): DatagramSocket
}

/** The way that Android prefers. */
internal object UsualWay : WayOut {
    override fun find(name: String): InetAddress = InetAddress.getByName(name)
    override fun tcp() = Socket()
    override fun udp() = DatagramSocket()
}

/** Windows gives every device on its hotspot such an address. */
private val LAPTOP_HOTSPOT = LocalNetwork("", InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 137.toByte(), 1)), 24)

internal fun isLaptopHotspot(address: InetAddress) = LAPTOP_HOTSPOT.contains(address)

/**
 * Keeps the shared connection from going round in circles. When a laptop shares this phone's
 * internet with a console, it opens a hotspot. A phone that knows that hotspot joins it by itself,
 * and Android then prefers it to mobile data: what the laptop asks for would go back to the laptop,
 * and nobody is online. So on such a hotspot, the proxy keeps to mobile data.
 */
internal class NotBackToTheLaptop(private val connectivity: ConnectivityManager, private val onChange: () -> Unit) : WayOut, Closeable {
    @Volatile private var mobile: Network? = null
    private var hotspot: Network? = null
    private var asked = false

    private val wifi = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(network: Network, link: LinkProperties) {
            if (link.linkAddresses.any { isLaptopHotspot(it.address) }) joined(network) else if (network == hotspot) left()
        }

        override fun onLost(network: Network) {
            if (network == hotspot) left()
        }
    }

    private val data = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            synchronized(this@NotBackToTheLaptop) { if (!asked) return else mobile = network }
            onChange()
        }

        override fun onLost(network: Network) {
            if (network == mobile) mobile = null
        }
    }

    fun open() = connectivity.registerNetworkCallback(
        NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), wifi
    )

    @Synchronized
    private fun joined(network: Network) {
        hotspot = network
        if (asked) return
        asked = true
        // This also keeps mobile data on, which Android would turn off next to a Wi-Fi with internet.
        connectivity.requestNetwork(
            NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), data
        )
    }

    @Synchronized
    private fun left() {
        hotspot = null
        mobile = null
        if (asked) connectivity.unregisterNetworkCallback(data)
        asked = false
    }

    // Without mobile data there is only the usual way.
    override fun find(name: String): InetAddress = mobile?.getByName(name) ?: UsualWay.find(name)

    override fun tcp(): Socket = bound(Socket()) { bindSocket(it) }

    override fun udp(): DatagramSocket = bound(DatagramSocket()) { bindSocket(it) }

    private fun <T : Closeable> bound(socket: T, bind: Network.(T) -> Unit): T {
        try {
            mobile?.bind(socket)
            return socket
        } catch (error: Exception) {
            socket.close()
            throw error
        }
    }

    override fun close() {
        try {
            connectivity.unregisterNetworkCallback(wifi)
        } catch (_: IllegalArgumentException) {
            // It was never opened.
        }
        left()
    }
}
