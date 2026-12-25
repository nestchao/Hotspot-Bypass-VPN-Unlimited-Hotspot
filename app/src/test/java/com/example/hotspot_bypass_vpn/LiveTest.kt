package com.example.hotspot_bypass_vpn

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.concurrent.thread

class LiveTest {
    private val loopback = InetAddress.getByName("127.0.0.1")
    private val resources = mutableListOf<Closeable>()
    @Volatile private var silent = false

    /** Answers DNS questions as a server does: the same number, with the answer bit set. */
    private val dns = DatagramSocket(0, loopback).also { socket ->
        resources += socket
        thread(isDaemon = true) {
            try {
                while (true) {
                    val packet = DatagramPacket(ByteArray(512), 512)
                    socket.receive(packet)
                    if (silent) continue
                    packet.data[2] = 0x81.toByte()
                    // An old answer first, which must not count.
                    val old = packet.data.copyOf(packet.length).also { it[1] = (it[1] + 9).toByte() }
                    socket.send(DatagramPacket(old, old.size, packet.socketAddress))
                    Thread.sleep(20)
                    socket.send(packet)
                }
            } catch (_: Exception) {
                // The test is over.
            }
        }
    }
    private val dnsAddress = InetSocketAddress(loopback, dns.localPort)

    @After
    fun tearDown() = resources.reversed().forEach { it.close() }

    private fun proxy(traffic: Traffic): ProxyServer = ProxyServer(
        ProxyServer.Config(port = 0, accessPolicy = object : ProxyAccessPolicy {
            override fun isClientAllowed(local: InetAddress, remote: InetAddress) = true
            override fun isTargetAllowed(target: InetAddress) = true
        }),
        ProxyLogger { _, _, _ -> }, traffic
    ).also { it.start(); assertTrue(it.awaitStarted()); resources += Closeable { it.stop() } }

    @Test
    fun measuresTheDelayDirectly() {
        val probe = DelayProbe(dns = dnsAddress).also { resources += it }
        repeat(3) { assertTrue(probe.measure()!! in 15..900) }
    }

    @Test
    fun measuresTheDelayThroughTheRelayAndTheHost_andCountsBothWays() {
        val hostTraffic = Traffic()
        val proxy = proxy(hostTraffic)
        val sockets = object : HostSockets {
            override fun tcp() = Socket()
            override fun udp() = DatagramSocket()
        }
        val traffic = Traffic()
        val relay = HostRelay(InetSocketAddress(loopback, proxy.localPort()), sockets, traffic = traffic).also { it.start(); resources += it }
        val probe = DelayProbe({ InetSocketAddress(loopback, relay.port) }, dnsAddress).also { resources += it }
        repeat(3) { assertNotNull(probe.measure()) }
        assertEquals(3 * 17L, hostTraffic.up.get())
        assertTrue(hostTraffic.down.get() >= 3 * 17)
        assertTrue(traffic.up.get() > 0 && traffic.down.get() > 0)

        // The internet goes away and comes back.
        silent = true
        assertNull(probe.measure(200))
        silent = false
        assertNotNull(probe.measure())
    }

    @Test
    fun noHostGivesNoDelay() {
        val gone = Socket().use { it.bind(InetSocketAddress(loopback, 0)); it.localPort }
        assertNull(DelayProbe({ InetSocketAddress(loopback, gone) }, dnsAddress).measure(200))
    }

    @Test
    fun speedIsTheAverageOfTheLastSeconds() {
        val meter = SpeedMeter()
        assertEquals(null to null, meter.take(1_000, 0, 0))
        assertEquals(8.0 to 0.8, meter.take(2_000, 1_000_000, 100_000))
        for (second in 3..10) meter.take(second * 1_000L, 1_000_000, 100_000)
        assertEquals(0.0 to 0.0, meter.take(11_000, 1_000_000, 100_000))
        // The service started again and counts from nothing.
        assertEquals(null to null, meter.take(12_000, 500, 0))
        assertEquals(null to null, meter.take(13_000, -1, -1))
    }

    private fun live(vararg ms: Int) = Live(0, 0, null, null, ms.mapIndexed { i, d -> Delay(i * 2_000L, d) })

    @Test
    fun oneLateOrMissingAnswerSaysLittle() {
        assertEquals(50, live(48, 50, 900, -1, 47).delay)
        assertFalse(live(50, -1, -1).offline)
        assertTrue(live(50, -1, -1, -1).offline)
        assertNull(live(50, 50, -1, -1, -1).delay)
        assertFalse(live(-1, -1).offline)
        assertNull(live().delay)
    }

    @Test
    fun saysWhenAndroidWentToAnotherWifi() {
        val ui = Ui(vpn = true, vpnReady = true, live = live(50, -1, -1, -1))
        assertTrue(leftHostWifi(ui))
        assertFalse(leftHostWifi(ui.copy(onHostWifi = true)))
        assertFalse(leftHostWifi(ui.copy(live = live(50, 51))))
        assertTrue(leftHostWifi(ui.copy(vpnReady = false, live = null))) // still looking for the phone after a restart
        assertFalse(leftHostWifi(ui.copy(address = "10.0.0.9"))) // not a Wi-Fi this app knows
    }

    @Test
    fun theLineHasGapsWhereNothingWasMeasured() {
        val times = listOf(Delay(0, 40), Delay(2_000, 41), Delay(60_000, 42), Delay(62_000, -1), Delay(64_000, 43))
        assertEquals(listOf(2, 1, 1), pieces(times).map { it.size })
    }

    @Test
    fun figures() {
        assertEquals(listOf("–", "0.0", "9.9", "10", "25"), listOf(null, 0.0, 9.94, 9.96, 24.6).map(::speedText))
        assertEquals(listOf("59" to "s", "1" to "min", "59" to "min", "1:05" to "h"), listOf(59L, 60, 3599, 3900).map(::timeText))
    }
}
