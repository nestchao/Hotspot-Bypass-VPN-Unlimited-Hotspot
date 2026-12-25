package com.example.hotspot_bypass_vpn

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

class JoinedTest {
    private val loopback = InetAddress.getByName("127.0.0.1")
    private val traffic = Traffic()
    private val proxy = ProxyServer(
        ProxyServer.Config(port = 0, accessPolicy = object : ProxyAccessPolicy {
            override fun isClientAllowed(local: InetAddress, remote: InetAddress) = true
            override fun isTargetAllowed(target: InetAddress) = true
        }),
        ProxyLogger { _, _, _ -> }, traffic
    ).also { it.start(); assertTrue(it.awaitStarted()) }

    @After
    fun tearDown() = proxy.stop()

    @Test
    fun theHostLearnsTheName() {
        Socket(loopback, proxy.localPort()).use { tellName(it, "Mia's Pad\n 平板") }
        assertEquals("Mia's Pad 平板", proxy.clients.getValue("127.0.0.1").name)
        // An empty name does not remove it.
        Socket(loopback, proxy.localPort()).use { tellName(it, " \n") }
        assertEquals("Mia's Pad 平板", proxy.clients.getValue("127.0.0.1").name)
    }

    /** A host with an older app picks the usual way; the name must not be sent to it. */
    @Test
    fun anOlderHostNeverGetsTheName() {
        val received = LinkedBlockingQueue<List<Byte>>()
        ServerSocket(0, 5, loopback).use { server ->
            thread(isDaemon = true) {
                server.accept().use {
                    val greeting = ByteArray(4).also { bytes -> java.io.DataInputStream(it.getInputStream()).readFully(bytes) }
                    it.getOutputStream().write(byteArrayOf(5, 0))
                    received += greeting.toList() + it.getInputStream().readBytes().toList()
                }
            }
            Socket(loopback, server.localPort).use { tellName(it, "Mia's Pad") }
            assertEquals(listOf<Byte>(5, 2, 0, 0x80.toByte()), received.poll(3, TimeUnit.SECONDS))
        }
    }

    @Test
    fun countsForTheDeviceAndForAll() {
        val one = ProxyClient(traffic)
        val two = ProxyClient(traffic)
        one.traffic.add(down = true, 700)
        one.traffic.add(down = false, 50)
        two.traffic.add(down = true, 1_000)
        assertEquals(1_750, traffic.sum())
        assertEquals(750, one.traffic.sum())

        one.name = "Pad"
        one.seen = 5
        two.seen = 9
        // The same kind of map as in the proxy: it does not take null as a key.
        val clients = ConcurrentHashMap(mapOf("192.168.49.71" to one, "192.168.49.20" to two))
        // Android tells the addresses: one that never used the proxy, one that has no address yet.
        assertEquals(
            listOf(Joined("Pad", "192.168.49.71", 750), Joined(null, "192.168.49.30", 0), Joined(null, null, 0)),
            joinedDevices(3, listOf("192.168.49.71", "192.168.49.30", null), clients)
        )
        // An older Android tells only how many there are.
        assertEquals(listOf(Joined(null, "192.168.49.20", 1_000)), joinedDevices(1, null, clients))
        assertEquals(3, joinedDevices(3, null, clients).size)
        assertEquals(emptyList<Joined>(), joinedDevices(0, null, clients))
    }

    @Test
    fun aDeviceThatLeftLosesItsName() {
        val clients = ConcurrentHashMap(mapOf("a" to ProxyClient(traffic), "b" to ProxyClient(traffic)))
        fun names(before: List<String?>?, now: List<String?>?, count: Int): List<String?> {
            clients.forEach { it.value.name = it.key }
            forgetNames(clients, before, now, count)
            return listOf("a", "b").map { clients.getValue(it).name }
        }
        assertEquals(listOf("a", "b"), names(listOf("a"), listOf("a"), 1)) // b told its name before Android listed it
        assertEquals(listOf(null, "b"), names(listOf("a", null), listOf("b"), 1))
        assertEquals(listOf("a", "b"), names(null, null, 1)) // an older Android gives no addresses
        assertEquals(listOf(null, null), names(null, null, 0))
    }

    @Test
    fun aLongNameIsCutBetweenLetters() {
        assertEquals(20, cutName("平".repeat(40)).length)
        assertEquals(60, cutName("a".repeat(300)).length)
        assertEquals("😀".repeat(15), cutName("😀".repeat(20)))
    }

    @Test
    fun theMonthGoesOnAfterARestartAndStartsAgain() {
        val total = MonthTotal("2026-12", 5_000)
        assertEquals(5_300, total.update("2026-12", 300))
        assertEquals(5_400, total.update("2026-12", 400))
        assertEquals(50, total.update("2027-01", 450))
    }

    @Test
    fun dataAsText() {
        val texts = listOf(null, 0L, 9_940_000L, 12_300_000L, 999_600_000L, 3_412_000_000L, 41_870_000_000L, 312_400_000_000L).map { dataText(it) }
        assertEquals(listOf("–" to "GB", "0.0" to "MB", "9.9" to "MB", "12" to "MB", "1.00" to "GB", "3.41" to "GB", "41.9" to "GB", "312" to "GB"), texts)
    }
}
