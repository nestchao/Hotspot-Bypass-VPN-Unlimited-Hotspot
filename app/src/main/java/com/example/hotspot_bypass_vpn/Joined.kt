package com.example.hotspot_bypass_vpn

import java.io.DataInputStream
import java.io.IOException
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger

/** A device on this phone's Wi-Fi. The name is null when it has not told one, the address when it has none yet. */
internal data class Joined(val name: String?, val ip: String?, val bytes: Long)

/** What the proxy knows about a device. */
internal class ProxyClient(total: Traffic) {
    val traffic = Traffic(total)
    @Volatile var name: String? = null
    @Volatile var seen = 0L // in System.nanoTime
    val udpTargets = AtomicInteger() // open now
}

/**
 * The devices to show. Android knows how many have joined, and from Android 15 on also their [addresses];
 * before that, the ones that used the proxy last are the ones that are there.
 */
internal fun joinedDevices(count: Int, addresses: List<String?>?, clients: Map<String, ProxyClient>): List<Joined> {
    val ips = addresses ?: clients.entries.sortedByDescending { it.value.seen }.take(count).map { it.key }
    val known = ips.filterNotNull().map { ip -> clients[ip].let { Joined(it?.name, ip, it?.traffic?.sum() ?: 0) } }
    return known.sortedByDescending { it.bytes } + List(maxOf(0, count - known.size)) { Joined(null, null, 0) }
}

/** A device that left says its name again when it is back. Until then its address can go to another one. */
internal fun forgetNames(clients: Map<String, ProxyClient>, before: List<String?>?, now: List<String?>?, count: Int) {
    val gone = if (count == 0) clients.keys else before.orEmpty().filterNotNull() - now.orEmpty().filterNotNull().toSet()
    for (ip in gone) clients[ip]?.name = null
}

internal const val MAX_DEVICE_NAME = 60 // bytes

/**
 * Tells the phone that shares what this device is called, for its list. The name is offered as a
 * private way to sign in to the proxy (SOCKS5 method 0x80): an older app picks the usual way, and
 * then the name is not sent at all.
 */
internal fun tellName(socket: Socket, name: String) {
    socket.soTimeout = 5_000
    val input = DataInputStream(socket.getInputStream())
    socket.getOutputStream().write(byteArrayOf(5, 2, Socks5Parser.METHOD_NO_AUTH.toByte(), Socks5Parser.METHOD_NAME.toByte()))
    val answer = ByteArray(2).also(input::readFully)
    if (answer[1].toInt() and 0xff != Socks5Parser.METHOD_NAME) return
    val bytes = cutName(name).toByteArray()
    socket.getOutputStream().write(byteArrayOf(bytes.size.toByte()) + bytes)
    if (input.read() < 0) throw IOException("The name was not taken")
}

/** A name as it can be shown: one line, not too long. */
internal fun cutName(name: String): String {
    var text = name.filter { !it.isISOControl() && it.category != CharCategory.FORMAT }.trim()
    while (text.toByteArray().size > MAX_DEVICE_NAME) text = text.substring(0, text.offsetByCodePoints(text.length, -1))
    return text
}
