package com.argon.luvionxt.playback.audio.bitperfect.usb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbBusyFailureTest {

    @Test
    fun aDacStillBeingReleasedMakesTheOpenWaitWithoutCondemningDirectUsb() {
        val error = UsbDirectTransport.busyFailure(closingSinceMs = 10_000L, nowMs = 11_000L)
        assertEquals(UsbDirectTransport.CLOSING_MESSAGE, error.message)
        assertTrue(error.awaitsHandback)
        assertTrue(error.retrySame)
    }

    @Test
    fun aReleaseThatOutlastsTheWaitCountsAsBusySoTheLadderMovesOn() {
        val error = UsbDirectTransport.busyFailure(closingSinceMs = 10_000L, nowMs = 10_000L + UsbDirectTransport.CLOSING_WAIT_MS)
        assertEquals("usb_busy", error.message)
        assertFalse(error.awaitsHandback)
        assertFalse(error.retrySame)
    }

    @Test
    fun aLeaseWithNoReleaseInProgressIsBusy() {
        val error = UsbDirectTransport.busyFailure(closingSinceMs = null, nowMs = 50_000L)
        assertEquals("usb_busy", error.message)
        assertFalse(error.awaitsHandback)
    }
}
