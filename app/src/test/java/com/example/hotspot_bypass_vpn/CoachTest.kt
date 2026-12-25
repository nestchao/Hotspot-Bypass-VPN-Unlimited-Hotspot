package com.example.hotspot_bypass_vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoachTest {
    private fun step(
        path: CoachPath, host: Boolean = false, details: Boolean = false, vpn: Boolean = false, ready: Boolean = false, wifi: Boolean = false
    ) = coachStep(path, host, details, vpn, ready, wifi)

    @Test
    fun sharingPointsAtTheButtonAndThenAtTheDetails() {
        assertEquals(CoachStep.HOST_START, step(CoachPath.SHARE))
        assertNull(step(CoachPath.SHARE, host = true))
        assertEquals(CoachStep.HOST_DETAILS, step(CoachPath.SHARE, host = true, details = true))
    }

    @Test
    fun connectingAsksForTheWifiBeforeTheButton() {
        assertEquals(CoachStep.CLIENT_WIFI, step(CoachPath.CONNECT))
        assertEquals(CoachStep.CLIENT_START, step(CoachPath.CONNECT, wifi = true))
    }

    @Test
    fun theVpnIsOnlyCalledOnAfterTheServiceSaidSo() {
        assertNull(step(CoachPath.CONNECT, wifi = true, vpn = true))
        assertEquals(CoachStep.CLIENT_DONE, step(CoachPath.CONNECT, wifi = true, vpn = true, ready = true))
    }

    @Test
    fun neverPointsAtAButtonThatIsSwitchedOff() {
        assertNull(step(CoachPath.SHARE, vpn = true, ready = true))
        assertNull(step(CoachPath.CONNECT, host = true, details = true, wifi = true))
    }

    @Test
    fun aClosedGuideStaysClosed() {
        assertNull(step(CoachPath.DONE))
        assertNull(step(CoachPath.DONE, host = true, details = true))
    }
}
