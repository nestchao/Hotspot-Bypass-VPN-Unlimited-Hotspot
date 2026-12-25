package com.example.hotspot_bypass_vpn

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketException

/** Decides who may use the proxy and where the proxy may connect to. */
internal interface ProxyAccessPolicy {
    /** [local] is the address on this phone that the client connected to, [remote] is the client. */
    fun isClientAllowed(local: InetAddress, remote: InetAddress): Boolean

    /** [target] must be the resolved address that will be used, never a host name looked up again later. */
    fun isTargetAllowed(target: InetAddress): Boolean
}

/** One address of this phone and the network it belongs to. */
internal data class LocalNetwork(val interfaceName: String, val address: InetAddress, val prefixLength: Int) {
    fun contains(other: InetAddress): Boolean {
        val mine = address.address
        val theirs = other.address
        if (mine.size != theirs.size) return false
        return (0 until prefixLength.coerceIn(0, mine.size * 8)).all { bit ->
            val mask = 0x80 ushr (bit % 8)
            (mine[bit / 8].toInt() and mask) == (theirs[bit / 8].toInt() and mask)
        }
    }
}

/**
 * Only devices in the Wi-Fi Direct group may use the proxy, and only to reach other hosts.
 *
 * The proxy has no login, so without this anyone on another network the phone has joined could
 * use its mobile data, and any client could reach services that only trust local connections.
 * When the phone's networks cannot be read, nothing is allowed.
 */
internal class WifiDirectAccessPolicy(
    private val localNetworks: () -> List<LocalNetwork> = ::readLocalNetworks
) : ProxyAccessPolicy {

    override fun isClientAllowed(local: InetAddress, remote: InetAddress): Boolean {
        val networks = networksOrNull() ?: return false
        return groupNetworks(networks).any { it.address == local && it.contains(remote) }
    }

    override fun isTargetAllowed(target: InetAddress): Boolean {
        if (target.isLoopbackAddress || target.isAnyLocalAddress ||
            target.isLinkLocalAddress || target.isMulticastAddress || USUAL_GROUP.contains(target)
        ) return false

        if (target is Inet4Address) {
            val bytes = target.address
            // 0.0.0.0/8 means "this host", and 255.255.255.255 is everyone on the local network.
            if (bytes[0].toInt() == 0 || bytes.all { it.toInt() == -1 }) return false
        }
        if (target is Inet6Address && target.isIPv4CompatibleAddress) return false

        val networks = networksOrNull() ?: return false
        return networks.none { it.address == target } && groupNetworks(networks).none { it.contains(target) }
    }

    private fun networksOrNull(): List<LocalNetwork>? = try {
        localNetworks()
    } catch (_: SocketException) {
        null
    }

    /**
     * Android names Wi-Fi Direct interfaces p2p*. Their network is almost always 192.168.49.0/24,
     * but Android picks another one when the phone's Wi-Fi already uses it, so the interface
     * decides. The usual range is only the fallback for a phone that names the interface differently.
     */
    private fun groupNetworks(networks: List<LocalNetwork>): List<LocalNetwork> {
        val ipv4 = networks.filter { it.address is Inet4Address }
        return ipv4.filter { it.interfaceName.startsWith("p2p") }
            .ifEmpty { ipv4.filter { USUAL_GROUP.contains(it.address) } }
    }

    private companion object {
        val USUAL_GROUP = LocalNetwork("", InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 49, 1)), 24)
    }
}

private fun readLocalNetworks(): List<LocalNetwork> =
    NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().flatMap { network ->
        network.interfaceAddresses.filterNotNull().map {
            LocalNetwork(network.name, it.address, it.networkPrefixLength.toInt())
        }
    }
