package com.example.hotspot_bypass_vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TryForTest {
    private var attempts = 0

    @Test
    fun keepsTryingUntilTheHostAnswers() {
        assertTrue(tryFor(5_000, 1, { false }) { ++attempts == 4 })
        assertEquals(4, attempts)
    }

    @Test
    fun aTimeoutOfZeroTriesOnce() {
        assertFalse(tryFor(0, 1, { false }) { attempts++; false })
        assertEquals(1, attempts)
    }

    @Test
    fun givesUpWhenTheTimeIsOver() {
        val start = System.nanoTime()
        assertFalse(tryFor(100, 10, { false }) { attempts++; false })
        assertTrue(attempts > 1)
        assertTrue((System.nanoTime() - start) / 1_000_000 in 100..3_000)
    }

    @Test
    fun stopsAsSoonAsTheVpnIsStopped() {
        assertFalse(tryFor(60_000, 1, { attempts == 2 }) { attempts++; false })
        assertEquals(2, attempts)
    }
}
