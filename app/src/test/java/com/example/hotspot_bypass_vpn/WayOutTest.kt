package com.example.hotspot_bypass_vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class WayOutTest {
    private val loopback = InetAddress.getByName("127.0.0.1")

    /** Counts what goes out through it, and knows a name that nobody else does. */
    private val way = object : WayOut {
        val tcp = AtomicInteger()
        val udp = AtomicInteger()
        override fun find(name: String): InetAddress = if (name == "only.here") loopback else UsualWay.find(name)
        override fun tcp() = Socket().also { tcp.incrementAndGet() }
        override fun udp() = DatagramSocket().also { udp.incrementAndGet() }
    }

    private fun withProxy(test: (InetSocketAddress, ProxyServer) -> Unit) {
        val proxy = ProxyServer(
            ProxyServer.Config(port = 0, accessPolicy = object : ProxyAccessPolicy {
                override fun isClientAllowed(local: InetAddress, remote: InetAddress) = true
                override fun isTargetAllowed(target: InetAddress) = true
            }),
            ProxyLogger { _, _, _ -> }, Traffic(), way
        )
        proxy.start()
        assertTrue(proxy.awaitStarted())
        try {
            test(InetSocketAddress(loopback, proxy.localPort()), proxy)
        } finally {
            proxy.stop()
        }
    }

    @Test
    fun theLaptopsHotspotIsKnownByItsAddress() {
        assertTrue(isLaptopHotspot(InetAddress.getByName("192.168.137.174")))
        for (other in listOf("192.168.49.1", "192.168.1.20", "10.0.0.2", "::1")) assertFalse(isLaptopHotspot(InetAddress.getByName(other)))
    }

    @Test
    fun namesAndConnectionsUseTheWayOut() = withProxy { address, _ ->
        ServerSocket(0, 5, loopback).use { target ->
            thread(isDaemon = true) { target.accept().use { it.getOutputStream().write(7) } }
            Socket(address.address, address.port).use { client ->
                client.soTimeout = 3_000
                val name = "only.here".toByteArray()
                client.getOutputStream().write(byteArrayOf(5, 1, 0))
                client.getOutputStream().write(
                    byteArrayOf(5, 1, 0, 3, name.size.toByte()) + name + byteArrayOf((target.localPort shr 8).toByte(), target.localPort.toByte())
                )
                val answer = java.io.DataInputStream(client.getInputStream())
                answer.readFully(ByteArray(2 + 10))
                assertEquals(7, answer.read())
            }
        }
        assertEquals(1, way.tcp.get())
    }

    /** A game's connection must not stay on the way that leads back to the laptop. */
    @Test
    fun udpGoesOnOverTheNewWay() = withProxy { address, proxy ->
        DatagramSocket(0, loopback).use { dns ->
            thread(isDaemon = true) {
                val packet = DatagramPacket(ByteArray(2048), 2048)
                while (!dns.isClosed) try {
                    packet.length = 2048
                    dns.receive(packet)
                    packet.data[2] = 0x80.toByte()
                    dns.send(packet)
                } catch (_: java.io.IOException) {
                    break
                }
            }
            DelayProbe({ address }, InetSocketAddress(loopback, dns.localPort)).use { probe ->
                assertNotNull(probe.measure())
                assertNotNull(probe.measure())
                assertEquals(1, way.udp.get())
                proxy.useNewWayOut()
                assertNotNull(probe.measure())
                assertEquals(2, way.udp.get())
            }
        }
    }
}
