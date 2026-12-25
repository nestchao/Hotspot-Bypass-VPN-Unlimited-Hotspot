package com.example.hotspot_bypass_vpn

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import java.io.EOFException
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class ProxyServerIntegrationTest {
    private val resources = mutableListOf<Closeable>()
    private val servers = mutableListOf<ProxyServer>()

    @After
    fun tearDown() {
        resources.reversed().forEach {
            try {
                it.close()
            } catch (_: Exception) {
            }
        }
        servers.reversed().forEach {
            it.stop()
            assertTrue("Proxy workers did not stop", it.awaitStopped())
        }
    }

    @Test
    fun connectionBeyondCoreWorkerStartsImmediately() {
        val echo = TcpEchoServer().also { resources.add(it) }
        val proxy = startProxy(coreThreads = 1, maxThreads = 4, perClient = 4)

        val first = openTcpTunnel(proxy.localPort(), echo.port).also { resources.add(it) }
        assertEcho(first, "first")

        val second = openTcpTunnel(proxy.localPort(), echo.port, "127.0.0.2").also { resources.add(it) }
        assertEcho(second, "second")

        val metrics = proxy.metrics()
        assertEquals(2, metrics.activeConnections)
        assertEquals(2, metrics.activeTcpSessions)
        assertTrue("Executor never grew beyond its core worker", metrics.executorPoolSize >= 2)
        assertEquals(0, metrics.rejectedConnections)
    }

    @Test
    fun perClientAndGlobalLimitsPreserveCapacityAndReleaseItAfterDisconnect() {
        val echo = TcpEchoServer().also { resources.add(it) }
        val proxy = startProxy(coreThreads = 1, maxThreads = 2, perClient = 1)

        val first = openTcpTunnel(proxy.localPort(), echo.port).also { resources.add(it) }
        assertEcho(first, "held-open")

        val rejected = Socket("127.0.0.1", proxy.localPort()).also { resources.add(it) }
        rejected.soTimeout = 2_000
        rejected.getOutputStream().write(byteArrayOf(5, 1, 0))
        assertSocketClosed(rejected)
        assertTrue(awaitCondition { proxy.metrics().rejectedConnections == 1 })

        val secondDevice = openTcpTunnel(proxy.localPort(), echo.port, "127.0.0.2").also { resources.add(it) }
        assertEcho(secondDevice, "second-device")

        val globallyRejected = connectToProxy(proxy.localPort(), "127.0.0.3").also { resources.add(it) }
        globallyRejected.soTimeout = 2_000
        globallyRejected.getOutputStream().write(byteArrayOf(5, 1, 0))
        assertSocketClosed(globallyRejected)
        assertTrue(awaitCondition { proxy.metrics().rejectedConnections == 2 })

        first.close()
        assertTrue(awaitCondition { proxy.metrics().activeByClient["127.0.0.1"] == null })
        assertEcho(secondDevice, "survives-first-device-disconnect")

        val replacement = openTcpTunnel(proxy.localPort(), echo.port).also { resources.add(it) }
        assertEcho(replacement, "replacement")
        assertEquals(1, proxy.metrics().activeByClient["127.0.0.1"] ?: 0)
        assertEquals(1, proxy.metrics().activeByClient["127.0.0.2"] ?: 0)
    }

    @Test
    fun udpAssociationsRemainIndependentAndShutdownCleansEverything() {
        val udpEcho = UdpEchoServer().also { resources.add(it) }
        val proxy = startProxy(coreThreads = 1, maxThreads = 4, perClient = 4)

        val first = openUdpAssociation(proxy.localPort()).also { resources.add(it) }
        val second = openUdpAssociation(proxy.localPort()).also { resources.add(it) }
        val firstUdp = DatagramSocket().apply { soTimeout = 2_000 }.also { resources.add(it) }
        val secondUdp = DatagramSocket().apply { soTimeout = 2_000 }.also { resources.add(it) }

        assertUdpEcho(firstUdp, first.relayPort, udpEcho.port, "alpha")
        assertUdpEcho(secondUdp, second.relayPort, udpEcho.port, "beta")

        firstUdp.send(
            DatagramPacket(byteArrayOf(0, 0, 1, 1), 4, InetAddress.getByName("127.0.0.1"), first.relayPort)
        )
        assertUdpEcho(firstUdp, first.relayPort, udpEcho.port, "after-malformed")
        assertUdpEndpointRejected(secondUdp, first.relayPort, udpEcho.port)
        assertUdpEcho(firstUdp, first.relayPort, udpEcho.port, "still-isolated")
        assertEquals(2, proxy.metrics().activeUdpAssociations)

        first.close()
        assertTrue(awaitCondition { proxy.metrics().activeUdpAssociations == 1 })
        assertUdpEcho(secondUdp, second.relayPort, udpEcho.port, "survives-first-association-disconnect")
        second.close()
        assertTrue(awaitCondition { proxy.metrics().activeUdpAssociations == 0 })

        proxy.stop()
        assertTrue(proxy.awaitStopped())
        assertTrue(awaitCondition { proxy.metrics().activeConnections == 0 })
        assertEquals(0, proxy.metrics().activeTcpSessions)
        assertEquals(0, proxy.metrics().activeUdpAssociations)
    }

    @Test
    fun oneDeviceCannotOpenUdpTargetsWithoutLimit() {
        val targets = List(3) { UdpEchoServer().also { resources.add(it) } }
        val proxy = startProxy(coreThreads = 1, maxThreads = 4, perClient = 4, udpTargets = 2)
        val control = openUdpAssociation(proxy.localPort()).also { resources.add(it) }
        val socket = DatagramSocket().apply { soTimeout = 2_000 }.also { resources.add(it) }
        assertUdpEcho(socket, control.relayPort, targets[0].port, "first")
        assertUdpEcho(socket, control.relayPort, targets[1].port, "second")

        socket.soTimeout = 300
        val request = Socks5Parser.buildUdpHeader(InetAddress.getByName("127.0.0.1"), targets[2].port) + 1
        socket.send(DatagramPacket(request, request.size, InetAddress.getByName("127.0.0.1"), control.relayPort))
        try {
            socket.receive(DatagramPacket(ByteArray(100), 100))
            throw AssertionError("A third target was opened")
        } catch (_: SocketTimeoutException) {
        }

        socket.soTimeout = 2_000
        assertUdpEcho(socket, control.relayPort, targets[0].port, "the open ones still work")
        control.close() // gives its targets back
        assertTrue(awaitCondition { proxy.clients.values.sumOf { it.udpTargets.get() } == 0 })
        val next = openUdpAssociation(proxy.localPort()).also { resources.add(it) }
        val other = DatagramSocket().apply { soTimeout = 2_000 }.also { resources.add(it) }
        assertUdpEcho(other, next.relayPort, targets[2].port, "there is room again")
    }

    @Test
    fun shutdownClosesActiveTcpAndUdpConnections() {
        val echo = TcpEchoServer().also { resources.add(it) }
        val udpEcho = UdpEchoServer().also { resources.add(it) }
        val proxy = startProxy(coreThreads = 1, maxThreads = 4, perClient = 4)
        val tcp = openTcpTunnel(proxy.localPort(), echo.port).also { resources.add(it) }
        val udp = openUdpAssociation(proxy.localPort()).also { resources.add(it) }
        val datagrams = DatagramSocket().apply { soTimeout = 2_000 }.also { resources.add(it) }
        assertEcho(tcp, "active-tcp")
        assertUdpEcho(datagrams, udp.relayPort, udpEcho.port, "active-udp")
        proxy.stop()
        assertTrue(proxy.awaitStopped())
        assertSocketClosed(tcp)
        assertSocketClosed(udp.socket)
        assertEquals(0, proxy.metrics().activeConnections)
        assertEquals(0, proxy.metrics().activeTcpSessions)
        assertEquals(0, proxy.metrics().activeUdpAssociations)
        assertTrue(proxy.metrics().activeByClient.isEmpty())
    }

    @Test
    fun oneBusyPhoneCanHoldManyConnections() {
        val echo = TcpEchoServer().also { resources.add(it) }
        val limits = ProxyServer.Config()
        val proxy = startProxy(limits.coreThreads, limits.maxThreads, limits.maxConnectionsPerClient)

        val tunnels = List(240) { openTcpTunnel(proxy.localPort(), echo.port).also { resources.add(it) } }

        tunnels.forEachIndexed { index, tunnel -> assertEcho(tunnel, "tunnel-$index") }
        assertEquals(0, proxy.metrics().rejectedConnections)
    }

    @Test
    fun stopSucceedsWhileTheLastClientIsLeaving() {
        val echo = TcpEchoServer().also { resources.add(it) }
        // The bad moment is very short, so stop a little later each round to land on it.
        repeat(1_000) { round ->
            val proxy = startProxy(coreThreads = 1, maxThreads = 2, perClient = 2)
            openTcpTunnel(proxy.localPort(), echo.port).close()
            val stopAt = System.nanoTime() + (round % 200) * 2_000L
            while (System.nanoTime() < stopAt) Thread.onSpinWait()
            proxy.stop()
        }
    }

    @Test
    fun clientFromAnotherNetworkIsDisconnected() {
        // The default policy: this test client connects over loopback, not Wi-Fi Direct.
        val proxy = startProxy(coreThreads = 1, maxThreads = 4, perClient = 4, policy = WifiDirectAccessPolicy())

        val outsider = connectToProxy(proxy.localPort()).also { resources.add(it) }
        outsider.soTimeout = 2_000
        assertSocketClosed(outsider)
        assertTrue(awaitCondition { proxy.metrics().rejectedConnections == 1 })
        assertEquals(0, proxy.metrics().activeConnections)
    }

    @Test
    fun localTargetsAreRefusedAndNeverLogged() {
        val echo = TcpEchoServer().also { resources.add(it) }
        val udpEcho = UdpEchoServer().also { resources.add(it) }
        val logs = java.util.Collections.synchronizedList(mutableListOf<String>())
        val proxy = startProxy(
            coreThreads = 1, maxThreads = 4, perClient = 4, policy = AnyClientPolicy,
            logger = { _, message, error -> logs.add("$message ${error ?: ""}") }
        )

        listOf("127.0.0.1", "localhost").forEach { host ->
            assertEquals(host, Socks5Parser.REPLY_NOT_ALLOWED, connectReply(proxy.localPort(), host, echo.port))
        }
        assertEquals(
            Socks5Parser.REPLY_CONNECTION_REFUSED,
            connectReply(proxy.localPort(), "secret-site.invalid", 443)
        )

        val control = openUdpAssociation(proxy.localPort()).also { resources.add(it) }
        val udp = DatagramSocket().apply { soTimeout = 300 }.also { resources.add(it) }
        val request = Socks5Parser.buildUdpHeader(InetAddress.getByName("127.0.0.1"), udpEcho.port) + 1
        udp.send(DatagramPacket(request, request.size, InetAddress.getByName("127.0.0.1"), control.relayPort))
        try {
            udp.receive(DatagramPacket(ByteArray(64), 64))
            throw AssertionError("The proxy relayed UDP to a local address")
        } catch (_: SocketTimeoutException) {
        }

        assertTrue("Nothing was logged", awaitCondition { logs.any { "TCP connection failed" in it } })
        logs.toList().forEach {
            assertTrue("Log names a target: $it", "secret-site" !in it && "localhost" !in it && ":${echo.port}" !in it)
        }
    }

    private fun connectReply(proxyPort: Int, host: String, port: Int): Int =
        connectToProxy(proxyPort).use { socket ->
            socket.soTimeout = 10_000
            negotiate(socket)
            val name = host.toByteArray()
            socket.getOutputStream().write(byteArrayOf(5, 1, 0, 3, name.size.toByte()) + name + portBytes(port))
            readExactly(socket.getInputStream(), 10)[1].toInt()
        }

    /** The echo servers and clients in these tests are all on loopback. */
    private object AllowAllPolicy : ProxyAccessPolicy {
        override fun isClientAllowed(local: InetAddress, remote: InetAddress) = true
        override fun isTargetAllowed(target: InetAddress) = true
    }

    private object AnyClientPolicy : ProxyAccessPolicy {
        private val real = WifiDirectAccessPolicy()
        override fun isClientAllowed(local: InetAddress, remote: InetAddress) = true
        override fun isTargetAllowed(target: InetAddress) = real.isTargetAllowed(target)
    }

    private fun startProxy(
        coreThreads: Int,
        maxThreads: Int,
        perClient: Int,
        udpTargets: Int = 16,
        policy: ProxyAccessPolicy = AllowAllPolicy,
        logger: ProxyLogger = ProxyLogger { _, _, _ -> }
    ): ProxyServer {
        val proxy = ProxyServer(
            ProxyServer.Config(
                port = 0,
                coreThreads = coreThreads,
                maxThreads = maxThreads,
                maxConnectionsPerClient = perClient,
                workerKeepAliveMs = 500,
                connectTimeoutMs = 2_000,
                handshakeTimeoutMs = 2_000,
                socketPollIntervalMs = 100,
                tcpIdleTimeoutMs = 2_000,
                udpTargetTimeoutMs = 500,
                udpIdleTimeoutMs = 2_000,
                udpCleanupIntervalMs = 100,
                maxUdpTargetsPerClient = udpTargets,
                accessPolicy = policy
            ),
            logger
        )
        servers.add(proxy)
        proxy.start()
        assertTrue("Proxy did not bind", proxy.awaitStarted())
        return proxy
    }

    private fun openTcpTunnel(proxyPort: Int, targetPort: Int, localIp: String? = null): Socket {
        val socket = connectToProxy(proxyPort, localIp)
        socket.soTimeout = 2_000
        negotiate(socket)
        val request = byteArrayOf(5, 1, 0, 1, 127, 0, 0, 1) + portBytes(targetPort)
        socket.getOutputStream().write(request)
        socket.getOutputStream().flush()
        val reply = readExactly(socket.getInputStream(), 10)
        assertEquals("SOCKS CONNECT failed", 0, reply[1].toInt())
        return socket
    }

    private fun connectToProxy(proxyPort: Int, localIp: String? = null): Socket = Socket().apply {
        if (localIp != null) bind(InetSocketAddress(localIp, 0))
        connect(InetSocketAddress("127.0.0.1", proxyPort), 2_000)
    }

    private fun openUdpAssociation(proxyPort: Int): UdpControl {
        val socket = Socket("127.0.0.1", proxyPort)
        socket.soTimeout = 2_000
        negotiate(socket)
        socket.getOutputStream().write(byteArrayOf(5, 3, 0, 1, 0, 0, 0, 0, 0, 0))
        socket.getOutputStream().flush()
        val reply = readExactly(socket.getInputStream(), 10)
        assertEquals("SOCKS UDP ASSOCIATE failed", 0, reply[1].toInt())
        return UdpControl(socket, ((reply[8].toInt() and 0xFF) shl 8) or (reply[9].toInt() and 0xFF))
    }

    private fun negotiate(socket: Socket) {
        socket.getOutputStream().write(byteArrayOf(5, 1, 0))
        socket.getOutputStream().flush()
        assertArrayEquals(byteArrayOf(5, 0), readExactly(socket.getInputStream(), 2))
    }

    private fun assertEcho(socket: Socket, value: String) {
        val bytes = value.toByteArray()
        socket.getOutputStream().write(bytes)
        socket.getOutputStream().flush()
        assertArrayEquals(bytes, readExactly(socket.getInputStream(), bytes.size))
    }

    private fun assertUdpEcho(socket: DatagramSocket, relayPort: Int, targetPort: Int, value: String) {
        val payload = value.toByteArray()
        val request = Socks5Parser.buildUdpHeader(InetAddress.getByName("127.0.0.1"), targetPort) + payload
        socket.send(DatagramPacket(request, request.size, InetAddress.getByName("127.0.0.1"), relayPort))

        val buffer = ByteArray(1024)
        val response = DatagramPacket(buffer, buffer.size)
        socket.receive(response)
        val target = Socks5Parser.parseUdpHeader(response.data, response.length)
        assertTrue(target != null)
        assertArrayEquals(payload, response.data.copyOfRange(target!!.headerLength, response.length))
    }

    private fun assertUdpEndpointRejected(socket: DatagramSocket, relayPort: Int, targetPort: Int) {
        val previousTimeout = socket.soTimeout
        socket.soTimeout = 250
        val payload = "wrong-endpoint".toByteArray()
        val request = Socks5Parser.buildUdpHeader(InetAddress.getByName("127.0.0.1"), targetPort) + payload
        socket.send(DatagramPacket(request, request.size, InetAddress.getByName("127.0.0.1"), relayPort))
        try {
            socket.receive(DatagramPacket(ByteArray(1024), 1024))
            throw AssertionError("UDP association accepted traffic from a different source endpoint")
        } catch (_: SocketTimeoutException) {
            // Expected: an association stays bound to the first UDP source endpoint it observes.
        } finally {
            socket.soTimeout = previousTimeout
        }
    }

    private fun assertSocketClosed(socket: Socket) {
        try {
            assertEquals(-1, socket.getInputStream().read())
        } catch (_: SocketException) {
            // A reset is also a valid immediate rejection.
        }
    }

    private fun readExactly(input: InputStream, length: Int): ByteArray {
        val result = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val count = input.read(result, offset, length - offset)
            if (count < 0) throw EOFException("Expected $length bytes, received $offset")
            offset += count
        }
        return result
    }

    private fun portBytes(port: Int) = byteArrayOf((port ushr 8).toByte(), (port and 0xFF).toByte())

    private fun awaitCondition(timeoutMs: Long = 3_000, condition: () -> Boolean): Boolean {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (System.nanoTime() < deadline) {
            if (condition()) return true
            Thread.sleep(10)
        }
        return condition()
    }

    private data class UdpControl(val socket: Socket, val relayPort: Int) : Closeable {
        override fun close() = socket.close()
    }

    private class TcpEchoServer : Closeable {
        private val running = AtomicBoolean(true)
        private val server = ServerSocket(0)
        private val clients = ConcurrentHashMap.newKeySet<Socket>()
        val port: Int = server.localPort

        init {
            thread(name = "Test-TCP-Echo", isDaemon = true) {
                try {
                    while (running.get()) {
                        val client = server.accept()
                        clients.add(client)
                        thread(isDaemon = true) {
                            try {
                                val buffer = ByteArray(1024)
                                while (true) {
                                    val count = client.getInputStream().read(buffer)
                                    if (count < 0) break
                                    client.getOutputStream().write(buffer, 0, count)
                                    client.getOutputStream().flush()
                                }
                            } catch (_: Exception) {
                            } finally {
                                clients.remove(client)
                                client.close()
                            }
                        }
                    }
                } catch (_: SocketException) {
                }
            }
        }

        override fun close() {
            running.set(false)
            server.close()
            clients.toList().forEach { it.close() }
        }
    }

    private class UdpEchoServer : Closeable {
        private val running = AtomicBoolean(true)
        private val socket = DatagramSocket(0)
        val port: Int = socket.localPort

        init {
            thread(name = "Test-UDP-Echo", isDaemon = true) {
                val buffer = ByteArray(1024)
                try {
                    while (running.get()) {
                        val packet = DatagramPacket(buffer, buffer.size)
                        socket.receive(packet)
                        socket.send(DatagramPacket(packet.data, packet.length, packet.address, packet.port))
                    }
                } catch (_: SocketException) {
                }
            }
        }

        override fun close() {
            running.set(false)
            socket.close()
        }
    }
}
