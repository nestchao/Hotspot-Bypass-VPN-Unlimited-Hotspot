package com.example.hotspot_bypass_vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import androidx.core.content.ContextCompat
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** The bytes that went through a service since it started, as the connected device sees them. */
internal class Traffic(private val total: Traffic? = null) {
    val down = AtomicLong()
    val up = AtomicLong()

    /** Counts here and in the total. */
    fun add(down: Boolean, bytes: Int) {
        (if (down) this.down else up).addAndGet(bytes.toLong())
        total?.add(down, bytes)
    }

    fun sum() = down.get() + up.get()
}

/**
 * Measures how long the internet takes to answer, as the laptop app does: it asks a DNS server a
 * question that says nothing about the user. With [proxy] the question goes through the host phone.
 */
internal class DelayProbe(
    private val proxy: () -> InetSocketAddress? = { null },
    private val dns: InetSocketAddress = InetSocketAddress(InetAddress.getByAddress(byteArrayOf(8, 8, 8, 8)), 53),
    private val wayOut: WayOut = UsualWay
) : Closeable {
    private var way: Way? = null
    private var number = 0

    private class Way(val socket: DatagramSocket, val to: InetSocketAddress, val header: ByteArray, val control: Socket?)

    /** The delay in milliseconds, or null when nothing answered in time. */
    @Synchronized
    fun measure(limitMs: Int = 1_000): Int? = try {
        val way = way ?: open().also { way = it }
        ask(way, limitMs)
    } catch (_: IOException) {
        close() // A new way next time.
        null
    }

    private fun open(): Way {
        val through = proxy() ?: return Way(wayOut.udp(), dns, ByteArray(0), null)
        val control = Socket()
        try {
            control.connect(through, 2_000)
            control.soTimeout = 2_000
            val from = DataInputStream(control.getInputStream())
            control.getOutputStream().write(byteArrayOf(5, 1, 0))
            if (ByteArray(2).also(from::readFully)[1].toInt() != 0) throw IOException("The proxy wants a password")
            control.getOutputStream().write(byteArrayOf(5, Socks5Parser.COMMAND_UDP_ASSOCIATE.toByte(), 0, 1, 0, 0, 0, 0, 0, 0))
            val reply = ByteArray(10).also(from::readFully)
            if (reply[1].toInt() != Socks5Parser.REPLY_SUCCEEDED || reply[3].toInt() != 1) throw IOException("No UDP through the proxy")
            val port = ((reply[8].toInt() and 0xff) shl 8) or (reply[9].toInt() and 0xff)
            return Way(DatagramSocket(), InetSocketAddress(through.address, port), Socks5Parser.buildUdpHeader(dns.address, dns.port), control)
        } catch (error: IOException) {
            control.close()
            throw error
        }
    }

    private fun ask(way: Way, limitMs: Int): Int {
        number = (number + 1) and 0xffff
        // Which address has "."? It has none, so the answer is short.
        val question = way.header + byteArrayOf((number shr 8).toByte(), number.toByte(), 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 1)
        val start = System.nanoTime()
        way.socket.send(DatagramPacket(question, question.size, way.to))
        val answer = DatagramPacket(ByteArray(2048), 2048)
        while (true) {
            val passed = ((System.nanoTime() - start) / 1_000_000).toInt()
            if (passed >= limitMs) throw IOException("No answer")
            way.socket.soTimeout = limitMs - passed
            answer.length = 2048
            way.socket.receive(answer)
            val at = way.header.size // The answer comes from the same server, so its header is as long.
            val data = answer.data
            if (answer.length >= at + 12 && data[at] == (number shr 8).toByte() && data[at + 1] == number.toByte() && data[at + 2] < 0) {
                return ((System.nanoTime() - start) / 1_000_000).toInt()
            }
        }
    }

    @Synchronized
    override fun close() {
        way?.socket?.close()
        try {
            way?.control?.close()
        } catch (_: IOException) {
            // It is closed either way.
        }
        way = null
    }
}

/** A delay in milliseconds, or -1 when nothing answered, and when it was measured. */
internal data class Delay(val at: Long, val ms: Int)

/**
 * Tells the app how a service is doing. The services run in processes of their own, so the app asks
 * with a broadcast once a second while its screen is open, and only then is the delay measured.
 */
internal class LiveReport(
    private val context: Context, private val question: String, private val traffic: Traffic?, private val probe: DelayProbe,
    private val usage: Usage? = null, private val devices: () -> List<Joined> = { emptyList() }
) : BroadcastReceiver(), Closeable {
    private val started = SystemClock.elapsedRealtime()
    private val delays = ArrayDeque<Delay>()
    private val executor = Executors.newSingleThreadExecutor { task -> Thread(task, "Delay").apply { isDaemon = true } }
    private val measuring = AtomicBoolean()
    private var measured = 0L

    init {
        ContextCompat.registerReceiver(context, this, IntentFilter(question), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onReceive(receiverContext: Context, intent: Intent) {
        val now = SystemClock.elapsedRealtime()
        if (now - measured >= MEASURE_EVERY_MS && measuring.compareAndSet(false, true)) {
            measured = now
            try {
                executor.execute(::measure)
            } catch (_: RejectedExecutionException) {
                return // The service is ending.
            }
        }
        val seen = synchronized(delays) {
            while (delays.isNotEmpty() && now - delays.first().at > HISTORY_MS) delays.removeFirst()
            delays.toList()
        }
        val joined = devices()
        context.sendBroadcast(
            Intent(ANSWER).setPackage(context.packageName).putExtra("question", question)
                .putExtra("now", now).putExtra("started", started).putExtra("month", usage?.thisMonth() ?: -1L)
                .putExtra("names", Array(joined.size) { joined[it].name }).putExtra("ips", Array(joined.size) { joined[it].ip })
                .putExtra("bytes", LongArray(joined.size) { joined[it].bytes })
                .putExtra("down", traffic?.down?.get() ?: -1L).putExtra("up", traffic?.up?.get() ?: -1L)
                .putExtra("at", LongArray(seen.size) { seen[it].at }).putExtra("ms", IntArray(seen.size) { seen[it].ms })
        )
    }

    private fun measure() {
        try {
            val ms = probe.measure() ?: -1
            synchronized(delays) { delays.addLast(Delay(SystemClock.elapsedRealtime(), ms)) }
        } finally {
            measuring.set(false)
        }
    }

    override fun close() {
        context.unregisterReceiver(this)
        // Off this thread: Android does not let the main thread use the network, also not to end it.
        executor.execute(probe::close)
        executor.shutdown()
    }

    companion object {
        const val SHARING = "com.example.hotspot_bypass_vpn.LIVE_SHARING"
        const val VPN = "com.example.hotspot_bypass_vpn.LIVE_VPN"
        const val ANSWER = "com.example.hotspot_bypass_vpn.LIVE"
        const val HISTORY_MS = 300_000L
        private const val MEASURE_EVERY_MS = 2_000L
    }
}

/** What the dashboard shows. A speed is null when it is not known (yet). */
internal data class Live(
    val now: Long, val seconds: Long, val down: Double?, val up: Double?, val delays: List<Delay>,
    /** Bytes since the service started, and in this month. Null when they cannot be counted. */
    val used: Long? = null, val month: Long? = null, val joined: List<Joined> = emptyList()
) {
    /** The middle one of the last few: one late answer says little. Null when there is none. */
    val delay: Int? get() = if (offline) null else delays.takeLast(5).map { it.ms }.filter { it >= 0 }.sorted().let { it.getOrNull(it.size / 2) }

    /** Nothing answered three times in a row. */
    val offline: Boolean get() = delays.size >= 3 && delays.takeLast(3).all { it.ms < 0 }
}

/** Turns the byte counts of a service into speeds, over the last few seconds. */
internal class SpeedMeter {
    private class Count(val at: Long, val down: Long, val up: Long)

    private val counts = ArrayDeque<Count>()

    /** Download and upload in megabits per second. */
    fun take(at: Long, down: Long, up: Long): Pair<Double?, Double?> {
        if (down < 0) return null to null
        // The service started again.
        if (counts.isNotEmpty() && (down < counts.last().down || up < counts.last().up)) counts.clear()
        counts.addLast(Count(at, down, up))
        while (counts.size > 2 && at - counts[1].at >= 2_000) counts.removeFirst()
        val first = counts.first()
        val ms = at - first.at
        if (ms <= 0) return null to null
        return (down - first.down) * 8 / 1000.0 / ms to (up - first.up) * 8 / 1000.0 / ms
    }

    fun clear() = counts.clear()
}

internal fun speedText(mbps: Double?): String = when {
    mbps == null -> "–"
    mbps < 9.95 -> String.format(java.util.Locale.US, "%.1f", mbps)
    else -> Math.round(mbps).toString()
}

/** A number and its unit. */
internal fun timeText(seconds: Long): Pair<String, String> = when {
    seconds < 60 -> "$seconds" to "s"
    seconds < 3600 -> "${seconds / 60}" to "min"
    else -> "${seconds / 3600}:${(seconds / 60 % 60).toString().padStart(2, '0')}" to "h"
}
