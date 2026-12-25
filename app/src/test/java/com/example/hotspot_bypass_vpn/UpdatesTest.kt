package com.example.hotspot_bypass_vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class UpdatesTest {
    @Test
    fun comparesNumbersAndNotLetters() {
        for ((found, own) in listOf("6.2.0" to "6.1.3", "v6.10.0" to "6.9.9", "7.0" to "6.9.9", "6.1.3.1" to "6.1.3", "10.0.0" to "9.0.0")) {
            assertTrue("$found is newer than $own", isNewer(found, own))
            assertFalse("$own is not newer than $found", isNewer(own, found))
        }
        assertFalse(isNewer("v6.1.3", "6.1.3"))
        assertFalse(isNewer("6.1", "6.1.0"))
        for (wrong in listOf("", "newest", "6", "..", "99999999999.0", "<b>9.0</b>")) {
            assertFalse(wrong, isNewer(wrong, "6.1.3"))
            assertFalse(wrong, isNewer("6.1.3", wrong))
        }
    }

    /** A small web server that gives every question this answer. Returns the questions. */
    private fun answering(answer: String, test: (String) -> Unit): LinkedBlockingQueue<String> {
        val questions = LinkedBlockingQueue<String>()
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { server ->
            thread(isDaemon = true) {
                try {
                    while (true) server.accept().use { client ->
                        val lines = client.getInputStream().bufferedReader()
                        questions += generateSequence { lines.readLine()?.ifEmpty { null } }.joinToString("\n")
                        client.getOutputStream().write("$answer\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    }
                } catch (_: IOException) {
                    // The test is over.
                }
            }
            test("http://127.0.0.1:${server.localPort}/releases/latest")
        }
        return questions
    }

    @Test
    fun readsTheReleaseAndSaysNothingAboutThePhone() {
        val questions = answering("HTTP/1.1 302 Found\r\nLocation: https://github.com/a/b/releases/tag/v6.2.0") { address ->
            assertEquals("6.2.0", newestVersion(Proxy.NO_PROXY, address))
        }
        val question = questions.poll(2, TimeUnit.SECONDS)!!
        assertTrue(question, question.startsWith("HEAD ") && question.contains("User-Agent: HotspotBypassVPN\n"))
    }

    @Test
    fun refusesOtherAnswers() {
        for (answer in listOf(
            "HTTP/1.1 200 OK", "HTTP/1.1 302 Found\r\nLocation: https://github.com/login", "HTTP/1.1 302 Found\r\nLocation: http://portal/releases/tag/<b>9.0</b>", "HTTP/1.1 500 No"
        )) answering(answer) { address -> assertThrows(answer, IOException::class.java) { newestVersion(Proxy.NO_PROXY, address) } }
    }

    /** A connected device asks through the other phone, because this app does not use its own VPN. */
    @Test
    fun asksThroughTheOtherPhone() {
        val traffic = Traffic()
        val phone = ProxyServer(
            ProxyServer.Config(port = 0, accessPolicy = object : ProxyAccessPolicy {
                override fun isClientAllowed(local: InetAddress, remote: InetAddress) = true
                override fun isTargetAllowed(target: InetAddress) = true
            }),
            ProxyLogger { _, _, _ -> }, traffic
        )
        phone.start()
        try {
            assertTrue(phone.awaitStarted())
            answering("HTTP/1.1 302 Found\r\nLocation: https://github.com/a/b/releases/tag/v7.0.0") { address ->
                val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", phone.localPort()))
                assertEquals("7.0.0", newestVersion(proxy, address))
            }
        } finally {
            phone.stop()
        }
    }
}
