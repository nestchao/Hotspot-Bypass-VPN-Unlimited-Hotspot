package com.example.hotspot_bypass_vpn

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WifiDirectSettingsTest {
    @Test
    fun acceptsValidNamesAndPasswords() {
        assertNull(WifiDirectSettings.ssidError(WifiDirectSettings.DEFAULT_SSID))
        assertNull(WifiDirectSettings.ssidError("DIRECT-a1"))
        assertNull(WifiDirectSettings.passwordError("12345678"))
        assertNull(WifiDirectSettings.passwordError("x".repeat(63)))
    }

    @Test
    fun rejectsNamesAndroidRefuses() {
        assertNotNull(WifiDirectSettings.ssidError("MyHotspot"))
        assertNotNull(WifiDirectSettings.ssidError("DIRECT-"))
        assertNotNull(WifiDirectSettings.ssidError("DIRECT-#x"))
        assertNotNull(WifiDirectSettings.ssidError("DIRECT-ab" + "c".repeat(30)))
    }

    @Test
    fun rejectsPasswordsAndroidRefuses() {
        assertNotNull(WifiDirectSettings.passwordError("1234567"))
        assertNotNull(WifiDirectSettings.passwordError("x".repeat(64)))
        assertNotNull(WifiDirectSettings.passwordError("密码密码密码密码"))
    }
}
