package com.example.hotspot_bypass_vpn

import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/** Opens sockets that reach the host phone. They are not connected yet. */
internal interface HostSockets {
    fun tcp(): Socket
    fun udp(): DatagramSocket
}

/**
 * Passes SOCKS5 connections from this phone on to the host phone. tun2socks cannot tie its sockets
 * to a network: its interface option needs a system call that Android 11 and later block. So it
 * connects to this relay on the loopback address, and [sockets] reach the host over the right Wi-Fi.
 */
internal class HostRelay(
    private val host: InetSocketAddress,
    private val sockets: HostSockets,
    private val connectTimeoutMs: Int = 5_000,
    private val traffic: Traffic = Traffic()
) : Closeable {
    private val loopback = InetAddress.getByName("127.0.0.1")
    private val server = ServerSocket(0, 128, loopback)
    private val open = ConcurrentHashMap.newKeySet<Closeable>()
    private val executor = Executors.newCachedThreadPool { task -> Thread(task, "HostRelay").apply { isDaemon = true } }

    @Volatile
    private var closed = false

    // Known after the first answer, so that later UDP associations are guarded from their first packet.
    @Volatile
    private var hostGuards = false

    val port: Int get() = server.localPort

    fun start() {
        executor.execute {
            while (!closed) {
                val client = try {
                    server.accept()
                } catch (_: IOException) {
                    break
                }
                try {
                    executor.execute { serve(client) }
                } catch (_: RejectedExecutionException) {
                    closeQuietly(client)
                }
            }
        }
    }

    override fun close() {
        closed = true
        closeQuietly(server)
        open.forEach(::closeQuietly)
        executor.shutdownNow()
    }

    private fun serve(client: Socket) = session { track ->
        track(client)
        client.tcpNoDelay = true
        val remote = sockets.tcp()
        track(remote)
        remote.tcpNoDelay = true
        remote.connect(host, connectTimeoutMs)

        val fromClient = DataInputStream(client.getInputStream())
        val fromHost = DataInputStream(remote.getInputStream())

        // Greeting: version, number of methods, methods. Answer: version, chosen method.
        val greeting = readBytes(fromClient, 2)
        remote.getOutputStream().write(greeting + readBytes(fromClient, greeting[1].toInt() and 0xff))
        val method = readBytes(fromHost, 2)
        client.getOutputStream().write(method)
        if (method[1].toInt() != 0) return@session

        val request = readMessage(fromClient)
        remote.getOutputStream().write(request)
        if (request[1].toInt() == Socks5Parser.COMMAND_UDP_ASSOCIATE) {
            relayUdp(client, remote, readMessage(fromHost), track)
        } else {
            relayTcp(client, remote)
        }
    }

    private fun relayTcp(client: Socket, remote: Socket) {
        val download = executor.submit {
            try {
                copy(remote.getInputStream(), client.getOutputStream(), down = true)
                client.shutdownOutput()
            } catch (_: IOException) {
                closeQuietly(client)
                closeQuietly(remote)
            }
        }
        copy(client.getInputStream(), remote.getOutputStream(), down = false)
        remote.shutdownOutput()
        // The app is done sending. Do not wait forever for a host that went away.
        remote.soTimeout = HALF_CLOSED_TIMEOUT_MS
        download.get()
    }

    private fun relayUdp(client: Socket, remote: Socket, reply: ByteArray, track: (Closeable) -> Unit) {
        if (reply[1].toInt() != Socks5Parser.REPLY_SUCCEEDED) {
            client.getOutputStream().write(reply)
            return
        }
        val hostPort = ((reply[reply.size - 2].toInt() and 0xff) shl 8) or (reply[reply.size - 1].toInt() and 0xff)
        val local = DatagramSocket(0, loopback)
        track(local)
        val outside = sockets.udp()
        track(outside)
        outside.connect(InetSocketAddress(host.address, hostPort))

        val guard = PacketGuard(hostGuards, { hostGuards = true }) { data, offset, length ->
            outside.send(DatagramPacket(data, offset, length))
        }
        track(guard)

        fun closeAll() = listOf(guard, local, outside, client, remote).forEach(::closeQuietly)
        fun run(block: () -> Unit) = executor.execute {
            try {
                block()
            } catch (_: IOException) {
                // The association ended.
            } finally {
                closeAll()
            }
        }

        var app: SocketAddress? = null
        val appLock = Any()
        run {
            forward(local, { packet ->
                // The VPN engine uses one socket. Another app on this phone must not get its answers.
                val known = synchronized(appLock) { app ?: packet.socketAddress.also { app = it } }
                if (packet.socketAddress != known) return@forward
                guard.hello()
                guard.send(packet.data, 0, packet.length)
                traffic.add(down = false, packet.length)
            })
        }
        run {
            forward(outside, { packet ->
                val to = synchronized(appLock) { app }
                if (guard.receive(packet.data, packet.length) && to != null) {
                    local.send(DatagramPacket(packet.data, packet.length, to))
                    traffic.add(down = true, packet.length)
                }
            })
        }
        run { drain(remote.getInputStream()) }

        val port = local.localPort
        client.getOutputStream().write(
            byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, (port ushr 8).toByte(), port.toByte())
        )
        // The association lives as long as this connection.
        drain(client.getInputStream())
    }

    /** Runs [block] and closes everything it tracked afterwards, also when the relay stops. */
    private fun session(block: (track: (Closeable) -> Unit) -> Unit) {
        val own = mutableListOf<Closeable>()
        try {
            block { socket ->
                own += socket
                open += socket
                if (closed) throw IOException("The relay is stopping")
            }
        } catch (_: Exception) {
            // The app sees its connection close, as it would without the relay.
        } finally {
            own.forEach(::closeQuietly)
            open.removeAll(own.toSet())
        }
    }

    private fun forward(from: DatagramSocket, send: (DatagramPacket) -> Unit) {
        val buffer = ByteArray(65_535)
        while (true) {
            val packet = DatagramPacket(buffer, buffer.size)
            from.receive(packet)
            send(packet)
        }
    }

    private fun copy(from: InputStream, to: OutputStream, down: Boolean) {
        val buffer = ByteArray(32 * 1024)
        while (true) {
            val count = from.read(buffer)
            if (count < 0) return
            to.write(buffer, 0, count)
            traffic.add(down, count)
        }
    }

    private fun drain(from: InputStream) {
        val buffer = ByteArray(256)
        while (from.read(buffer) >= 0) Unit
    }

    /** A SOCKS5 request or reply: version, command or result, reserved, address type, address, port. */
    private fun readMessage(from: DataInputStream): ByteArray {
        val head = readBytes(from, 4)
        return when (head[3].toInt()) {
            1 -> head + readBytes(from, 4 + 2)
            4 -> head + readBytes(from, 16 + 2)
            3 -> {
                val length = readBytes(from, 1)
                head + length + readBytes(from, (length[0].toInt() and 0xff) + 2)
            }
            else -> throw IOException("Unknown address type")
        }
    }

    private fun readBytes(from: DataInputStream, count: Int) = ByteArray(count).also(from::readFully)

    private fun closeQuietly(socket: Closeable) {
        try {
            socket.close()
        } catch (_: IOException) {
            // It is closed either way.
        }
    }

    private companion object {
        const val HALF_CLOSED_TIMEOUT_MS = 60_000
    }
}
