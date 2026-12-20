package com.example.hotspot_bypass_vpn

import com.example.hotspot_bypass_vpn.core.Validation
import com.example.hotspot_bypass_vpn.core.Validation.PasswordProblem
import com.example.hotspot_bypass_vpn.core.Validation.SsidProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ValidationTest {

    @Test
    fun acceptsUsualHostAddresses() {
        assertTrue(Validation.isValidIpv4("192.168.49.1"))
        assertTrue(Validation.isValidIpv4(" 10.0.0.1 "))
        assertTrue(Validation.isValidIpv4("0.0.0.0"))
        assertTrue(Validation.isValidIpv4("255.255.255.255"))
    }

    @Test
    fun rejectsBadHostAddresses() {
        listOf("", "192.168.49", "192.168.49.1.5", "256.1.1.1", "1..1.1", "a.b.c.d", "1.1.1.-1", "1.1.1.1000", "+1.1.1.1")
            .forEach { assertFalse(it, Validation.isValidIpv4(it)) }
    }

    @Test
    fun parsesPortsInRange() {
        assertEquals(8080, Validation.parsePort("8080"))
        assertEquals(1, Validation.parsePort("1"))
        assertEquals(65535, Validation.parsePort(" 65535 "))
        assertNull(Validation.parsePort("0"))
        assertNull(Validation.parsePort("65536"))
        assertNull(Validation.parsePort("abc"))
        assertNull(Validation.parsePort(""))
    }

    @Test
    fun wifiNameMustStartWithDirect() {
        assertNull(Validation.ssidProblem("DIRECT-HotspotBypass"))
        assertEquals(SsidProblem.EMPTY, Validation.ssidProblem("  "))
        assertEquals(SsidProblem.MISSING_PREFIX, Validation.ssidProblem("MyHotspot"))
        assertEquals(SsidProblem.MISSING_PREFIX, Validation.ssidProblem("direct-lowercase"))
        assertEquals(SsidProblem.TOO_LONG, Validation.ssidProblem("DIRECT-" + "x".repeat(26)))
        assertNull(Validation.ssidProblem("DIRECT-" + "x".repeat(25)))
    }

    @Test
    fun passwordLengthAndCharacters() {
        assertNull(Validation.passwordProblem("87654321"))
        assertNull(Validation.passwordProblem("x".repeat(63)))
        assertEquals(PasswordProblem.TOO_SHORT, Validation.passwordProblem("1234567"))
        assertEquals(PasswordProblem.TOO_LONG, Validation.passwordProblem("x".repeat(64)))
        assertEquals(PasswordProblem.NOT_ASCII, Validation.passwordProblem("密码密码密码密码"))
    }
}
