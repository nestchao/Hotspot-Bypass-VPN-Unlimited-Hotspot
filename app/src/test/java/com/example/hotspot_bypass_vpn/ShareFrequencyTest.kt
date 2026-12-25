package com.example.hotspot_bypass_vpn

import org.junit.Assert.assertEquals
import org.junit.Test

class ShareFrequencyTest {
    @Test
    fun sharesOnTheChannelOfTheHostsOwnWifi() {
        assertEquals(5240, shareFrequency(2, 5240))
        assertEquals(2462, shareFrequency(1, 2462))
    }

    @Test
    fun keepsTheChosenBandWhenTheHostsWifiIsOnTheOther() {
        assertEquals(2437, shareFrequency(1, 5240))
        assertEquals(5180, shareFrequency(2, 2462))
    }

    @Test
    fun usesTheDefaultWithoutWifi() {
        assertEquals(2437, shareFrequency(1, null))
        assertEquals(5180, shareFrequency(2, -1))
    }

    @Test
    fun recognisesTheBandOfAWifi() {
        assertEquals(1, wifiBand(2412))
        assertEquals(2, wifiBand(5825))
        assertEquals(null, wifiBand(-1))
        assertEquals(null, wifiBand(5955)) // 6 GHz, which the app cannot share on
    }
}
