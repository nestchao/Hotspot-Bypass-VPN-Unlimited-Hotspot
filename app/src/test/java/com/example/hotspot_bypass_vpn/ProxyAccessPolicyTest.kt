package com.example.hotspot_bypass_vpn

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class ProxyAccessPolicyTest {
    private val policy = policyFor("p2p-wlan0-0" to "192.168.49.1", "wlan0" to "192.168.1.5", "rmnet0" to "100.70.1.2")

    private fun policyFor(vararg networks: Pair<String, String>) = WifiDirectAccessPolicy {
        networks.map { (name, address) -> LocalNetwork(name, ip(address), 24) }
    }

    @Test
    fun groupOnAnotherSubnetStillWorks() {
        val moved = policyFor("wlan0" to "192.168.49.7", "p2p-wlan0-0" to "192.168.183.1")
        assertTrue(moved.isClientAllowed(ip("192.168.183.1"), ip("192.168.183.20")))
        // This home Wi-Fi uses the range that Wi-Fi Direct usually has.
        assertFalse(moved.isClientAllowed(ip("192.168.49.7"), ip("192.168.49.20")))
        assertFalse(moved.isTargetAllowed(ip("192.168.183.20")))
    }

    @Test
    fun interfaceWithAnotherNameWorksOnTheUsualSubnet() {
        val odd = policyFor("wlan0" to "192.168.1.5", "wlan1" to "192.168.49.1")
        assertTrue(odd.isClientAllowed(ip("192.168.49.1"), ip("192.168.49.20")))
        assertFalse(odd.isClientAllowed(ip("192.168.1.5"), ip("192.168.1.20")))
    }

    @Test
    fun nothingIsAllowedWhenTheNetworksCannotBeRead() {
        val broken = WifiDirectAccessPolicy { throw java.net.SocketException("no access") }
        assertFalse(broken.isClientAllowed(ip("192.168.49.1"), ip("192.168.49.20")))
        assertFalse(broken.isTargetAllowed(ip("8.8.8.8")))
    }

    @Test
    fun onlyClientsInsideTheWifiDirectGroupAreAllowed() {
        assertTrue(policy.isClientAllowed(ip("192.168.49.1"), ip("192.168.49.20")))

        assertFalse(policy.isClientAllowed(ip("192.168.1.5"), ip("192.168.1.20")))
        assertFalse(policy.isClientAllowed(ip("192.168.1.5"), ip("192.168.49.20")))
        assertFalse(policy.isClientAllowed(ip("192.168.49.1"), ip("192.168.50.20")))
        assertFalse(policy.isClientAllowed(ip("127.0.0.1"), ip("127.0.0.1")))
        assertFalse(policy.isClientAllowed(ip("fe80::1"), ip("fe80::2")))
    }

    @Test
    fun localTargetsAreRefused() {
        listOf(
            "127.0.0.1", "127.8.9.10", "0.0.0.0", "0.1.2.3", "169.254.1.1", "224.0.0.251",
            "255.255.255.255", "192.168.49.1", "192.168.49.77", "100.70.1.2",
            "::1", "::", "fe80::1", "ff02::fb", "::ffff:127.0.0.1", "::127.0.0.1", "::ffff:192.168.49.1"
        ).forEach { assertFalse("Allowed $it", policy.isTargetAllowed(ip(it))) }
    }

    @Test
    fun internetTargetsAreAllowed() {
        listOf("8.8.8.8", "1.1.1.1", "192.168.48.1", "255.255.255.254", "2606:4700:4700::1111")
            .forEach { assertTrue("Refused $it", policy.isTargetAllowed(ip(it))) }
    }

    @Test
    fun addressesOfThisDeviceAreRefusedByDefault() {
        java.net.NetworkInterface.getNetworkInterfaces().toList()
            .flatMap { it.inetAddresses.toList() }
            .forEach { assertFalse("Allowed $it", WifiDirectAccessPolicy().isTargetAllowed(it)) }
    }

    private fun ip(text: String): InetAddress = InetAddress.getByName(text)
}
