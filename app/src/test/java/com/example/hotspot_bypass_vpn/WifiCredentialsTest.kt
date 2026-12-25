package com.example.hotspot_bypass_vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WifiCredentialsTest {
    @Test
    fun generatedPasswordsAreValidAndDifferent() {
        val passwords = List(200) { WifiCredentials.generatePassword() }
        passwords.forEach {
            assertEquals(12, it.length)
            assertNull(WifiCredentials.passwordProblem(it))
        }
        assertEquals(passwords.size, passwords.toSet().size)
    }

    @Test
    fun oldSharedPasswordIsReplacedOnUpgrade() {
        val migrated = WifiCredentials.migrate("DIRECT-ab-Home", "87654321")
        assertEquals("DIRECT-ab-Home", migrated.ssid)
        assertNotEquals("87654321", migrated.password)
    }

    @Test
    fun customPasswordIsKeptOnUpgrade() {
        assertEquals("my own password", WifiCredentials.migrate(null, "my own password").password)
    }

    @Test
    fun freshInstallGetsARandomPassword() {
        val fresh = WifiCredentials.migrate(null, null)
        assertEquals(WifiCredentials.DEFAULT_SSID, fresh.ssid)
        assertNull(WifiCredentials.passwordProblem(fresh.password))
    }

    @Test
    fun unusablePasswordsAreRefused() {
        listOf("87654321", "", "short77", "xy".repeat(32), "pässword1", "12345678", "99999999", "zyxwvuts", "Password1").forEach {
            assertNotNull("Accepted '$it'", WifiCredentials.passwordProblem(it))
        }
        listOf("12345679", "xy".repeat(31), "with space ~!", "my own password").forEach {
            assertNull("Refused '$it'", WifiCredentials.passwordProblem(it))
        }
    }

    @Test
    fun passwordIsNotPrinted() {
        assertFalse(WifiCredentials("DIRECT-ab", "secret-word").toString().contains("secret-word"))
    }
}
