package com.example.hotspot_bypass_vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.math.BigInteger
import java.security.MessageDigest

class QrCodeTest {
    private val wifi = wifiQrText("DIRECT-HotspotBypass", "k7mp4x9t")

    /** Of the rows as hexadecimal numbers. */
    private fun hash(code: Array<BooleanArray>): String {
        val rows = code.joinToString("\n") { row -> BigInteger(row.joinToString("") { if (it) "1" else "0" }, 2).toString(16) }
        return MessageDigest.getInstance("SHA-256").digest(rows.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    /** The expected codes are from another program, Python's qrcode. */
    @Test
    fun sameAsAnotherProgram() {
        assertEquals("ed95880b9ca9b078d2407fc70b3791a13e6de382a66ca0d5c2627eb3aaf8ae41", hash(qrCode(wifi, 3)))
        assertEquals("a251c928811cf6aa5c77909bbe556751037f8c92cbd2c85e66601c7b4cef438b", hash(qrCode("a".repeat(200), 6)))
        assertEquals("6c8ccf73324399ef0c9af797a72906b07b4b5d2ca399f2ea3393097474dfea5f", hash(qrCode("x", 0)))
    }

    @Test
    fun namesWithSpecialSigns() {
        assertEquals("WIFI:T:WPA;S:DIRECT-HotspotBypass;P:k7mp4x9t;;", wifi)
        assertEquals("""WIFI:T:WPA;S:a\;b\\c;P:\"x\,y\:z;;""", wifiQrText("""a;b\c""", """"x,y:z"""))
    }

    @Test
    fun theLongestWifiFits() {
        qrCode(wifiQrText("n".repeat(32), ";".repeat(63)))
        assertThrows(IllegalArgumentException::class.java) { qrCode("a".repeat(214)) }
    }

    /** Writes codes of every size, to try them with a reader: set QR_OUT to a folder. */
    @Test
    fun writeForAReader() {
        val folder = System.getenv("QR_OUT") ?: return
        for (length in 1..213 step 4) {
            val text = "k7Mp;4x:9t\\".repeat(20).take(length)
            File(folder, "$length.txt").writeText(text + "\n" + qrCode(text).joinToString("\n") { row -> row.joinToString("") { if (it) "1" else "0" } })
        }
    }
}
