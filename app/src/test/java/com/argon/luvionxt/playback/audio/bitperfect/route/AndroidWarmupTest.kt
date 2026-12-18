package com.argon.luvionxt.playback.audio.bitperfect.route

import com.argon.luvionxt.data.settings.BitPerfectMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidWarmupTest {

    private fun waits(
        mode: BitPerfectMode = BitPerfectMode.USB_ANDROID,
        attached: Boolean = true,
        hasOutput: Boolean = false,
        since: Long? = 100L,
    ) = AndroidWarmup.waits(mode, attached, hasOutput, since)

    @Test
    fun waitsInBothUsbModesWhileTheDacIsNewAndTheStreamHasNoOutput() {
        assertTrue(waits(BitPerfectMode.USB_ANDROID))
        assertTrue(waits(BitPerfectMode.USB_DIRECT))
    }

    @Test
    fun anyOutputInThePlanIsPlayedAtOnce() {
        assertFalse(waits(hasOutput = true))
    }

    @Test
    fun theWindowIsShortAndEndsByItself() {
        assertTrue(waits(since = AndroidWarmup.WINDOW_MS - 1))
        assertFalse(waits(since = AndroidWarmup.WINDOW_MS))
        assertFalse(waits(since = 60_000L))
    }

    @Test
    fun neverWaitsWithoutAChangeOrADacOrOutsideTheUsbModes() {
        assertFalse(waits(since = null))
        assertFalse(waits(attached = false))
        assertFalse(waits(BitPerfectMode.OFF))
        assertFalse(waits(BitPerfectMode.DAP_EXCLUSIVE))
        assertFalse(waits(since = -1L))
    }

    @Test
    fun aDacAlreadyThereAtTheFirstLookOpensNoWindow() {
        val arrival = UsbArrival()
        arrival.look(7, 1_000L)
        assertNull(arrival.seenAtMs)
        arrival.look(7, 2_000L)
        assertNull(arrival.seenAtMs)
    }

    @Test
    fun aLaterAttachStampsTheTimeAndAnUnplugOrClearEndsIt() {
        val arrival = UsbArrival()
        arrival.look(null, 0L)
        arrival.look(7, 5_000L)
        assertEquals(5_000L, arrival.seenAtMs)
        // The same device seen again keeps its time.
        arrival.look(7, 9_000L)
        assertEquals(5_000L, arrival.seenAtMs)
        arrival.look(null, 10_000L)
        assertNull(arrival.seenAtMs)
        // A replug starts a new window; a cleared one stays cleared until the next change.
        arrival.look(8, 20_000L)
        assertEquals(20_000L, arrival.seenAtMs)
        arrival.clear()
        assertNull(arrival.seenAtMs)
        arrival.look(8, 21_000L)
        assertNull(arrival.seenAtMs)
    }

    @Test
    fun physicalDetachForgetsDeviceIdSoSameIdReattachOpensNewWindow() {
        val arrival = UsbArrival()
        arrival.look(8, 1_000L)
        assertNull(arrival.seenAtMs)
        arrival.onDetached(8)
        assertNull(arrival.seenAtMs)
        arrival.look(8, 25_000L)
        assertEquals(25_000L, arrival.seenAtMs)
    }

    @Test
    fun theMoreRecentOfReleaseAndAttachCounts() {
        assertEquals(200L, AndroidWarmup.sinceChange(200L, 900L))
        assertEquals(50L, AndroidWarmup.sinceChange(null, 50L))
        assertEquals(70L, AndroidWarmup.sinceChange(70L, null))
        assertNull(AndroidWarmup.sinceChange(null, null))
    }

    @Test
    fun knownUnsupportedSkipsRepeatWarmupWaitUntilDetachOrDeviceChange() {
        assertFalse(AndroidWarmup.waits(BitPerfectMode.USB_ANDROID, usbAttached = true, planHasOutput = false, sinceChangeMs = 100L, knownUnsupported = true))
        val arrival = UsbArrival()
        arrival.look(7, 1_000L)
        assertFalse(arrival.isAndroidUnsupported(7))
        arrival.markAndroidUnsupported(7)
        assertTrue(arrival.isAndroidUnsupported(7))
        assertFalse(arrival.isAndroidUnsupported(8))

        // Clearing when Android offers an exclusive output resets the marker.
        arrival.clearAndroidUnsupported(7)
        assertFalse(arrival.isAndroidUnsupported(7))

        // Physical detach clears the marker so a replug gets a fresh warmup window.
        arrival.markAndroidUnsupported(7)
        arrival.onDetached(7)
        assertFalse(arrival.isAndroidUnsupported(7))

        // Switching to a different USB device also clears the marker.
        arrival.look(9, 2_000L)
        arrival.markAndroidUnsupported(9)
        arrival.look(10, 3_000L)
        assertFalse(arrival.isAndroidUnsupported(9))
        assertFalse(arrival.isAndroidUnsupported(10))
    }
}
