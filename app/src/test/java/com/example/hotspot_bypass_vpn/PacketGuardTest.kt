package com.example.hotspot_bypass_vpn

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class PacketGuardTest {
    private val arrived = CopyOnWriteArrayList<ByteArray>()
    private val onTheAir = AtomicInteger()

    @Volatile
    private var hostListens = true

    @Volatile
    private var clientListens = true

    private lateinit var client: PacketGuard
    private val host = PacketGuard { data, offset, length ->
        if (clientListens) client.receive(data.copyOfRange(offset, offset + length), length)
    }

    init {
        client = PacketGuard { data, offset, length ->
            onTheAir.incrementAndGet()
            val copy = data.copyOfRange(offset, offset + length)
            if (hostListens && host.receive(copy, length)) arrived += copy
        }
    }

    @After
    fun tearDown() {
        client.close()
        host.close()
    }

    private fun packet(id: Int, size: Int = 40) = ByteArray(size).also { it[3] = 1; it[10] = id.toByte() }

    private fun send(id: Int, size: Int = 40) = packet(id, size).let { client.send(it, 0, it.size) }

    @Test
    fun aPacketLostWhileTheHostIsAwayArrivesWhenItIsBack() {
        client.hello()
        hostListens = false
        send(1)
        Thread.sleep(100)
        assertEquals(0, arrived.size)
        hostListens = true
        Thread.sleep(200)
        assertEquals(1, arrived.size)
        assertArrayEquals("The header is plain again", packet(1), arrived[0])
    }

    @Test
    fun aLostConfirmationDoesNotDeliverThePacketTwice() {
        client.hello()
        clientListens = false
        send(1)
        Thread.sleep(150)
        clientListens = true
        Thread.sleep(250)
        assertTrue("It was sent again", onTheAir.get() > 2)
        assertEquals(1, arrived.size)
    }

    @Test
    fun aConfirmedPacketIsSentOnce() {
        client.hello()
        repeat(20) { send(it) }
        Thread.sleep(150)
        assertEquals(1 + 20, onTheAir.get())
        assertEquals((0 until 20).toList(), arrived.map { it[10].toInt() })
    }

    @Test
    fun itGivesUpOnAHostThatIsGone() {
        client.hello()
        hostListens = false
        send(1)
        Thread.sleep(500)
        val sent = onTheAir.get()
        assertEquals("One question, the packet and 5 more tries", 1 + 1 + 5, sent)
        Thread.sleep(200)
        assertEquals(sent, onTheAir.get())
    }

    @Test
    fun anOlderHostOnlyGetsPlainPackets() {
        val seen = CopyOnWriteArrayList<ByteArray>()
        PacketGuard { data, offset, length -> seen += data.copyOfRange(offset, offset + length) }.use { guard ->
            repeat(30) {
                guard.hello()
                packet(it).let { p -> guard.send(p, 0, p.size) }
            }
            val plain = seen.filter { it.size > 3 }
            assertEquals(30, plain.size)
            assertTrue(plain.all { it[0].toInt() == 0 && it[1].toInt() == 0 })
            assertEquals("It does not keep asking", 1, seen.size - plain.size)
        }
    }

    @Test
    fun bigPacketsAndDownloadsStayPlain() {
        client.hello()
        hostListens = false
        send(1, 1_300)
        repeat(300) { send(2) }
        Thread.sleep(450)
        val again = onTheAir.get() - 1 - 1 - 300
        assertTrue("$again sent again", again in 60..4 * 60)
    }

    @Test
    fun numbersStartOverWithoutLosingPackets() {
        client.hello()
        val total = 66_000
        // Above the limit packets are plain, so this goes in steps through every number.
        val direct = PacketGuard { _, _, _ -> }
        var delivered = 0
        for (i in 0 until total) {
            val number = i % 65_535 + 1
            val p = packet(1).also { it[0] = (number ushr 8).toByte(); it[1] = number.toByte() }
            if (direct.receive(p, p.size)) delivered++
        }
        assertEquals(total, delivered)
    }
}
