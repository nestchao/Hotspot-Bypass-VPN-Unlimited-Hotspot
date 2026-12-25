package com.example.hotspot_bypass_vpn

import java.io.Closeable
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Sends small UDP packets again when they get lost on the Wi-Fi between the two phones.
 *
 * A host phone that is on no Wi-Fi itself looks for its saved networks every two minutes. For some
 * seconds its radio then leaves the shared channel again and again, for 100 to 300 ms, and everything
 * sent to it in that time is lost. With its screen on it does so every 20 seconds. Games notice that; a packet that arrives a little late is fine.
 *
 * Both sides have one guard for each UDP association. A guarded packet carries a number in the two
 * reserved bytes of its SOCKS5 header, which are otherwise zero, and the other side confirms it.
 * Older hosts drop packets with a number, so a client first asks with [hello] and sends plain packets
 * until it gets an answer. A host only uses numbers with a client that did.
 */
internal class PacketGuard(
    supported: Boolean = false,
    private val onSupported: () -> Unit = {},
    private val sendRaw: (data: ByteArray, offset: Int, length: Int) -> Unit
) : Closeable {
    private class Waiting(val packet: ByteArray) {
        var tries = 0
        var next: ScheduledFuture<*>? = null
    }

    private val waiting = ConcurrentHashMap<Int, Waiting>()
    private val lock = Any()
    private var lastNumber = 0
    private var windowStart = 0L
    private var sentInWindow = 0
    private var againInWindow = 0
    private var hellos = 0
    private var lastHello = 0L
    private val seen = IntArray(REMEMBERED)

    @Volatile
    private var on = supported

    @Volatile
    private var closed = false

    /** Asks the other side whether it knows guarded packets. Call it with every packet; it limits itself. */
    fun hello() {
        if (on) return
        synchronized(lock) {
            val now = System.nanoTime()
            if (hellos >= MAX_HELLOS || (hellos > 0 && now - lastHello < HELLO_PAUSE_NS)) return
            hellos++
            lastHello = now
        }
        control(0, HELLO)
    }

    /** Sends a packet that starts with a SOCKS5 UDP header, guarded when that makes sense. */
    fun send(data: ByteArray, offset: Int, length: Int) {
        val number = if (on && !closed && length <= MAX_GUARDED_SIZE) takeNumber() else 0
        if (number == 0) {
            sendRaw(data, offset, length)
            return
        }
        val packet = data.copyOfRange(offset, offset + length)
        packet[0] = (number ushr 8).toByte()
        packet[1] = number.toByte()
        val entry = Waiting(packet)
        waiting[number] = entry
        planNext(number, entry)
        sendRaw(packet, 0, packet.size)
    }

    /**
     * Takes a packet from the other side. True when it is to be passed on; its header is then plain
     * again. False for a confirmation and for a packet that already arrived.
     */
    fun receive(data: ByteArray, length: Int): Boolean {
        if (length < CONTROL_SIZE) return true
        val number = ((data[0].toInt() and 0xff) shl 8) or (data[1].toInt() and 0xff)
        if (length == CONTROL_SIZE) {
            when (data[2]) {
                CONFIRM -> waiting.remove(number)?.let { entry -> synchronized(entry) { entry.next?.cancel(false) } }
                HELLO -> {
                    on = true
                    control(0, HELLO_BACK)
                }
                HELLO_BACK -> {
                    on = true
                    onSupported()
                }
                else -> return true
            }
            return false
        }
        if (number == 0) return true
        on = true // Only a side that knows guarded packets sends one.
        control(number, CONFIRM)
        synchronized(seen) {
            if (seen[number % REMEMBERED] == number) return false
            seen[number % REMEMBERED] = number
        }
        data[0] = 0
        data[1] = 0
        return true
    }

    override fun close() {
        closed = true
        waiting.values.forEach { entry -> synchronized(entry) { entry.next?.cancel(false) } }
        waiting.clear()
    }

    /** The next number, or 0 when there is so much traffic that it is a download, which repairs itself. */
    private fun takeNumber(): Int = synchronized(lock) {
        updateWindow()
        if (sentInWindow >= MAX_IN_WINDOW) return 0
        sentInWindow++
        lastNumber = lastNumber % LAST_NUMBER + 1
        lastNumber
    }

    /** Whether one more packet may go out again now. On a busy link, confirmations are only slow. */
    private fun mayRepeat(): Boolean = synchronized(lock) {
        updateWindow()
        againInWindow++ < MAX_AGAIN_IN_WINDOW
    }

    private fun updateWindow() {
        val now = System.nanoTime()
        if (now - windowStart > WINDOW_NS) {
            windowStart = now
            sentInWindow = 0
            againInWindow = 0
        }
    }

    private fun planNext(number: Int, entry: Waiting) = synchronized(entry) {
        entry.next = timer.schedule({ sendAgain(number, entry) }, RESEND_AFTER_MS[entry.tries], TimeUnit.MILLISECONDS)
    }

    private fun sendAgain(number: Int, entry: Waiting) {
        if (closed || waiting[number] !== entry) return
        entry.tries++
        if (entry.tries < RESEND_AFTER_MS.size) planNext(number, entry) else waiting.remove(number, entry)
        if (!mayRepeat()) return
        try {
            sendRaw(entry.packet, 0, entry.packet.size)
        } catch (_: IOException) {
            waiting.remove(number, entry) // The association is ending.
        }
    }

    private fun control(number: Int, kind: Byte) {
        try {
            sendRaw(byteArrayOf((number ushr 8).toByte(), number.toByte(), kind), 0, CONTROL_SIZE)
        } catch (_: IOException) {
            // The next packet reports a socket that no longer works.
        }
    }

    private companion object {
        // Waits before each new try. The last one leaves about 0.3 s after the first packet; later is no
        // use to a game. Trying every 25 ms did not get packets through sooner on real phones.
        val RESEND_AFTER_MS = longArrayOf(30, 40, 60, 80, 100)
        const val MAX_AGAIN_IN_WINDOW = 60
        const val MAX_GUARDED_SIZE = 1_200
        const val MAX_IN_WINDOW = 25
        const val WINDOW_NS = 100_000_000L
        const val LAST_NUMBER = 65_535
        const val REMEMBERED = 1_024

        const val MAX_HELLOS = 5
        const val HELLO_PAUSE_NS = 200_000_000L

        // A control packet is the number and one of these, in the place of the SOCKS5 fragment byte.
        const val CONTROL_SIZE = 3
        const val CONFIRM: Byte = -1
        const val HELLO: Byte = -2
        const val HELLO_BACK: Byte = -3

        val timer = ScheduledThreadPoolExecutor(1) { task -> Thread(task, "PacketGuard").apply { isDaemon = true } }
            .apply { removeOnCancelPolicy = true }
    }
}
