package com.example.hotspot_bypass_vpn

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** The relay in front of the real proxy server, as on a client phone and its host. */
class HostRelayTest {
    private val loopback = InetAddress.getByName("127.0.0.1")
    private val resources = mutableListOf<Closeable>()
    private val opened = mutableListOf<Closeable>()

    private val sockets = object : HostSockets {
        override fun tcp() = Socket().also { synchronized(opened) { opened += it } }
        override fun udp() = DatagramSocket().also { synchronized(opened) { opened += it } }
    }

    private val proxy = ProxyServer(
        ProxyServer.Config(
            port = 0,
            accessPolicy = object : ProxyAccessPolicy {
                override fun isClientAllowed(local: InetAddress, remote: InetAddress) = true
                override fun isTargetAllowed(target: InetAddress) = true
            }
        ),
        ProxyLogger { _, _, _ -> }
    ).also { it.start(); assertTrue(it.awaitStarted()) }

    private val relay = HostRelay(InetSocketAddress(loopback, proxy.localPort()), sockets).also { it.start() }

    @After
    fun tearDown() {
        relay.close()
        resources.reversed().forEach { it.close() }
        proxy.stop()
    }

    @Test
    fun largeTransferArrivesCompleteAfterTheAppStoppedSending() {
        val server = ServerSocket(0, 10, loopback).also { resources += it }
        // Reads everything first and only then answers, so the half-closed connection must stay open.
        thread(isDaemon = true) { server.accept().use { it.getOutputStream().write(it.getInputStream().readBytes()) } }

        val data = ByteArray(3_000_000) { (it * 31).toByte() }
        val app = connect(server.localPort)
        app.getOutputStream().write(data)
        app.shutdownOutput()
        assertArrayEquals(data, app.getInputStream().readBytes())
    }

    @Test
    fun manyConnectionsAtOnceStaySeparate() {
        val server = echoServer()
        val apps = (1..40).map { connect(server.localPort) }
        apps.forEachIndexed { i, app -> app.getOutputStream().write("connection-%03d".format(i).toByteArray()) }
        apps.forEachIndexed { i, app ->
            assertEquals("connection-%03d".format(i), String(read(app, 14)))
        }
    }

    @Test
    fun udpGoesThroughTheRelayInBothDirections() {
        val echo = DatagramSocket(0, loopback).also { resources += it }
        thread(isDaemon = true) {
            val packet = DatagramPacket(ByteArray(65_535), 65_535)
            try {
                while (true) {
                    packet.length = 65_535
                    echo.receive(packet)
                    echo.send(packet)
                }
            } catch (_: IOException) {
            }
        }
        val control = greet()
        control.getOutputStream().write(byteArrayOf(5, 3, 0, 1, 0, 0, 0, 0, 0, 0))
        val reply = read(control, 10)
        assertArrayEquals(byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1), reply.copyOf(8))
        val relayPort = ((reply[8].toInt() and 0xff) shl 8) or (reply[9].toInt() and 0xff)

        val udp = DatagramSocket().apply { soTimeout = 3_000 }.also { resources += it }
        for (size in listOf(1, 1_300, 8_000)) {
            val sent = byteArrayOf(0, 0, 0, 1, 127, 0, 0, 1) + portBytes(echo.localPort) + ByteArray(size) { it.toByte() }
            udp.send(DatagramPacket(sent, sent.size, loopback, relayPort))
            val answer = DatagramPacket(ByteArray(65_535), 65_535)
            udp.receive(answer)
            assertArrayEquals(sent, answer.data.copyOf(answer.length))
        }
        assertEquals("One control and one datagram socket to the host", 2, synchronized(opened) { opened.size })

        // Another app on this phone finds the port. The answers still go to the first one.
        val stranger = DatagramSocket().also { resources += it }
        fun packet(text: String) = byteArrayOf(0, 0, 0, 1, 127, 0, 0, 1) + portBytes(echo.localPort) + text.toByteArray()
        packet("stranger").let { stranger.send(DatagramPacket(it, it.size, loopback, relayPort)) }
        packet("mine").let { udp.send(DatagramPacket(it, it.size, loopback, relayPort)) }
        val answer = DatagramPacket(ByteArray(100), 100).also(udp::receive)
        assertArrayEquals(packet("mine"), answer.data.copyOf(answer.length))

        control.close()
        assertTrue("UDP sockets stay open after the app is done", await { allClosed() })
    }

    /** A host whose radio is away 150 ms of every 400 ms, as while Android looks for saved networks. */
    @Test
    fun gamePacketsSurviveAHostThatKeepsLookingAway() {
        val echo = DatagramSocket(0, loopback).also { resources += it }
        thread(isDaemon = true) {
            val packet = DatagramPacket(ByteArray(2_000), 2_000)
            try {
                while (true) {
                    packet.length = 2_000
                    echo.receive(packet)
                    echo.send(packet)
                }
            } catch (_: IOException) {
            }
        }
        val start = System.nanoTime()
        fun away() = (System.nanoTime() - start) / 1_000_000 % 400 < 150
        val lossy = object : HostSockets {
            override fun tcp() = Socket()
            override fun udp() = object : DatagramSocket() {
                override fun send(packet: DatagramPacket) = if (away()) Unit else super.send(packet)
            }
        }
        HostRelay(InetSocketAddress(loopback, proxy.localPort()), lossy).use { bad ->
            bad.start()
            val control = Socket(loopback, bad.port).apply { soTimeout = 3_000 }.also { resources += it }
            control.getOutputStream().write(byteArrayOf(5, 1, 0))
            read(control, 2)
            control.getOutputStream().write(byteArrayOf(5, 3, 0, 1, 0, 0, 0, 0, 0, 0))
            val reply = read(control, 10)
            val relayPort = ((reply[8].toInt() and 0xff) shl 8) or (reply[9].toInt() and 0xff)
            val udp = DatagramSocket().apply { soTimeout = 600 }.also { resources += it }
            val got = mutableListOf<Int>()
            val reader = thread {
                val answer = DatagramPacket(ByteArray(2_000), 2_000)
                try {
                    while (true) {
                        answer.length = 2_000
                        udp.receive(answer)
                        got += answer.data[10].toInt()
                    }
                } catch (_: IOException) {
                }
            }
            for (i in 0 until 100) {
                val sent = byteArrayOf(0, 0, 0, 1, 127, 0, 0, 1) + portBytes(echo.localPort) + byteArrayOf(i.toByte(), 7)
                udp.send(DatagramPacket(sent, sent.size, loopback, relayPort))
                Thread.sleep(30)
            }
            reader.join()
            // Only before the host has answered the first question can packets still be lost.
            assertTrue("lost ${(0 until 100) - got.toSet()}", ((25 until 100) - got.toSet()).isEmpty())
            assertEquals("Nothing arrives twice", got.size, got.toSet().size)
        }
    }

    @Test
    fun refusalOfTheHostReachesTheApp() {
        val closedPort = ServerSocket(0).use { it.localPort }
        val app = greet()
        app.getOutputStream().write(byteArrayOf(5, 1, 0, 1, 127, 0, 0, 1) + portBytes(closedPort))
        assertNotEquals(0, read(app, 10)[1].toInt())
    }

    @Test
    fun lostWifiClosesTheConnectionInsteadOfHanging() {
        val broken = object : HostSockets {
            override fun tcp(): Socket = throw IOException("The host's Wi-Fi is not connected")
            override fun udp(): DatagramSocket = throw IOException("The host's Wi-Fi is not connected")
        }
        HostRelay(InetSocketAddress(loopback, proxy.localPort()), broken).use { lost ->
            lost.start()
            val app = Socket(loopback, lost.port).apply { soTimeout = 3_000 }.also { resources += it }
            assertEquals(-1, app.getInputStream().read())
        }
    }

    @Test
    fun closingTheRelayEndsEveryConnection() {
        val server = echoServer()
        val app = connect(server.localPort)
        app.getOutputStream().write("hello".toByteArray())
        read(app, 5)
        relay.close()
        val ended = try {
            app.getInputStream().read() == -1
        } catch (_: IOException) {
            true
        }
        assertTrue(ended)
        assertTrue(await { allClosed() })
    }

    private fun allClosed() = synchronized(opened) {
        opened.all { if (it is Socket) it.isClosed else (it as DatagramSocket).isClosed }
    }

    private fun echoServer() = ServerSocket(0, 100, loopback).also { server ->
        resources += server
        thread(isDaemon = true) {
            try {
                while (true) {
                    val client = server.accept()
                    thread(isDaemon = true) { client.use { it.getInputStream().copyTo(it.getOutputStream()) } }
                }
            } catch (_: IOException) {
            }
        }
    }

    private fun greet() = Socket(loopback, relay.port).apply { soTimeout = 10_000 }.also {
        resources += it
        it.getOutputStream().write(byteArrayOf(5, 1, 0))
        assertArrayEquals(byteArrayOf(5, 0), read(it, 2))
    }

    private fun connect(port: Int) = greet().also {
        it.getOutputStream().write(byteArrayOf(5, 1, 0, 1, 127, 0, 0, 1) + portBytes(port))
        assertEquals(0, read(it, 10)[1].toInt())
    }

    private fun read(socket: Socket, count: Int) = ByteArray(count).also { DataInputStream(socket.getInputStream()).readFully(it) }

    private fun portBytes(port: Int) = byteArrayOf((port ushr 8).toByte(), port.toByte())

    private fun await(condition: () -> Boolean): Boolean {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while (System.nanoTime() < end) if (condition()) return true else Thread.sleep(20)
        return condition()
    }
}
