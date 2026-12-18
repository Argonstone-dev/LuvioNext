package com.argon.luvionxt.playback.audio

import com.argon.luvionxt.playback.AudioRouting.Kind
import com.argon.luvionxt.playback.audio.OutputArrivals.Key
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutputArrivalsTest {
    private val usb = Key(Kind.USB, "")
    private val buds = Key(Kind.BLUETOOTH, "Buds")
    private val jack = Key(Kind.WIRED, "")

    @Test
    fun devicesAlreadyConnectedHaveNoOrder() {
        val arrivals = OutputArrivals()
        assertFalse(arrivals.update(setOf(usb, buds)))
        assertNull(arrivals.newest)
    }

    @Test
    fun theLatestConnectionLeads() {
        val arrivals = OutputArrivals()
        arrivals.update(emptySet())
        assertTrue(arrivals.update(setOf(usb)))
        assertTrue(arrivals.update(setOf(usb, buds)))
        assertEquals(buds, arrivals.newest)
    }

    @Test
    fun removalFallsBackToThePreviousArrival() {
        val arrivals = OutputArrivals()
        arrivals.update(emptySet())
        arrivals.update(setOf(usb))
        arrivals.update(setOf(usb, jack))
        assertFalse(arrivals.update(setOf(usb)))
        assertEquals(usb, arrivals.newest)
        arrivals.update(emptySet())
        assertNull(arrivals.newest)
    }

    @Test
    fun aDeviceListedAgainWhileHeldIsNotNew() {
        val arrivals = OutputArrivals()
        arrivals.update(emptySet())
        arrivals.update(setOf(usb))
        arrivals.update(setOf(usb, buds))
        assertFalse(arrivals.update(setOf(usb, buds)))
        assertEquals(buds, arrivals.newest)
    }

    @Test
    fun reconnectingMakesADeviceNewestAgain() {
        val arrivals = OutputArrivals()
        arrivals.update(setOf(buds))
        arrivals.update(setOf(buds, usb))
        arrivals.update(setOf(usb))
        assertTrue(arrivals.update(setOf(usb, buds)))
        assertEquals(buds, arrivals.newest)
    }
}
