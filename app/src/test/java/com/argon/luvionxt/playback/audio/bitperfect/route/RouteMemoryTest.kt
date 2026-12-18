package com.argon.luvionxt.playback.audio.bitperfect.route

import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectDriver
import com.argon.luvionxt.playback.audio.bitperfect.FailureKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteMemoryTest {
    private var now = 0L
    private val memory = RouteMemory { now }
    private val usb = candidate(BitPerfectDriver.USB_DIRECT)
    private val mixer = candidate(BitPerfectDriver.ANDROID_MIXER)

    @Test fun transientFailureExpires() {
        memory.record(usb, FailureKind.IO)
        assertEquals(SkipReason.FAILED, memory.blocked(usb))
        now = RouteMemory.TRANSIENT_MS
        assertNull(memory.blocked(usb))
    }

    @Test fun stalledOutputGetsOneMoreChance() {
        memory.record(usb, FailureKind.TIMEOUT)
        now = RouteMemory.STALL_RETRY_MS - 1
        assertEquals(SkipReason.STALLED, memory.blocked(usb))
        now = RouteMemory.STALL_RETRY_MS
        assertNull(memory.blocked(usb))
        memory.record(usb, FailureKind.TIMEOUT)
        now = Long.MAX_VALUE / 2
        assertEquals(SkipReason.STALLED, memory.blocked(usb))
        memory.invalidate { it == usb }
        memory.record(usb, FailureKind.TIMEOUT)
        now += RouteMemory.STALL_RETRY_MS
        assertNull(memory.blocked(usb))
    }

    @Test fun repeatedStallAndRejectionLastUntilInvalidated() {
        memory.record(usb, FailureKind.TIMEOUT)
        memory.record(usb, FailureKind.TIMEOUT)
        memory.record(mixer, FailureKind.FORMAT_REJECTED)
        now = Long.MAX_VALUE / 2
        assertEquals(SkipReason.STALLED, memory.blocked(usb))
        assertEquals(SkipReason.UNSUPPORTED, memory.blocked(mixer))
        assertNull(memory.blocked(usb.copy(bits = 24)))
        assertNull(memory.blocked(usb.copy(attachment = "other attachment")))
        memory.clear()
        assertNull(memory.blocked(usb))
        assertNull(memory.blocked(mixer))
    }

    @Test fun usbInvalidationPreservesOtherRoutes() {
        memory.record(usb, FailureKind.TIMEOUT)
        memory.record(mixer, FailureKind.TIMEOUT)
        memory.invalidateUsb()
        assertNull(memory.blocked(usb))
        assertEquals(SkipReason.STALLED, memory.blocked(mixer))
    }

    @Test fun usbSettingsChangesRevokeTheRevisionAndForgetDirectUsb() {
        val attachment = RouteMemory.UsbAttachment(1, "DAC", permitted = true, fixedApproved = false)
        val software = RouteMemory.UsbSettings(attachment, softwareVolume = true)
        memory.updateUsb(software)
        val initial = memory.usbRevision
        memory.updateUsb(software.copy())
        assertEquals(initial, memory.usbRevision)
        for (change in listOf(
            software.copy(softwareVolume = false),
            software.copy(attachment = attachment.copy(fixedApproved = true)),
            software.copy(attachment = attachment.copy(permitted = false)),
            software.copy(attachment = null),
        )) {
            val previous = memory.usbRevision
            memory.record(usb, FailureKind.TIMEOUT)
            memory.updateUsb(change)
            assertTrue(memory.usbRevision > previous)
            assertNull(memory.blocked(usb))
        }
    }

    @Test fun oldestEntryIsEvicted() {
        memory.record(usb, FailureKind.TIMEOUT)
        for (offset in 1..128) memory.record(usb.copy(sampleRate = usb.sampleRate + offset), FailureKind.TIMEOUT)
        assertNull(memory.blocked(usb))
        assertEquals(SkipReason.STALLED, memory.blocked(usb.copy(sampleRate = usb.sampleRate + 128)))
    }

    @Test fun aNewStreamForgetsWhatOnlyFailedInPassingButNotARejectedFormat() {
        val rejected = candidate(BitPerfectDriver.DIRECT_PCM)
        memory.record(usb, FailureKind.IO)
        memory.record(mixer, FailureKind.TIMEOUT)
        memory.record(rejected, FailureKind.FORMAT_REJECTED)
        memory.newStream()
        assertNull(memory.blocked(usb))
        assertEquals(SkipReason.STALLED, memory.blocked(mixer))
        assertEquals(SkipReason.UNSUPPORTED, memory.blocked(rejected))
    }

    @Test fun theOneTryPerTrackIgnoresOnlyBlocksThatWillExpire() {
        val rejected = candidate(BitPerfectDriver.DIRECT_PCM)
        memory.record(usb, FailureKind.IO)
        memory.record(mixer, FailureKind.TIMEOUT)
        memory.record(rejected, FailureKind.FORMAT_REJECTED)
        assertNull(memory.blocked(usb, ignoreTransient = true))
        assertNull(memory.blocked(mixer, ignoreTransient = true))
        assertEquals(SkipReason.UNSUPPORTED, memory.blocked(rejected, ignoreTransient = true))
    }

    @Test fun anOpenedCandidateIsForgotten() {
        memory.record(mixer, FailureKind.TIMEOUT)
        memory.forget(mixer)
        assertNull(memory.blocked(mixer))
    }

    @Test fun aReattachedDacDropsItsAndroidSideEntriesToo() {
        val direct = candidate(BitPerfectDriver.DIRECT_PCM).copy(attachment = RouteMemory.ANDROID_ATTACHMENT + "7")
        val wired = candidate(BitPerfectDriver.DIRECT_PCM).copy(attachment = "wired:jack")
        memory.record(direct, FailureKind.FORMAT_REJECTED)
        memory.record(wired, FailureKind.FORMAT_REJECTED)
        memory.record(usb, FailureKind.FORMAT_REJECTED)
        val before = memory.usbRevision
        memory.invalidateUsb()
        assertEquals(before + 1, memory.usbRevision)
        assertNull(memory.blocked(direct))
        assertNull(memory.blocked(usb))
        assertEquals(SkipReason.UNSUPPORTED, memory.blocked(wired))
    }

    @Test fun theLogSaysWhatAboutTheDacChanged() {
        val a = RouteMemory.UsbAttachment(4, "dac", permitted = false, fixedApproved = false)
        memory.updateUsb(RouteMemory.UsbSettings(a, softwareVolume = false))
        assertEquals("first seen", memory.lastUsbChange)
        memory.updateUsb(RouteMemory.UsbSettings(a.copy(permitted = true), softwareVolume = false))
        assertEquals("permission false->true", memory.lastUsbChange)
        memory.updateUsb(RouteMemory.UsbSettings(a.copy(permitted = true), softwareVolume = true))
        assertEquals("software volume false->true", memory.lastUsbChange)
        memory.updateUsb(RouteMemory.UsbSettings(null, softwareVolume = true))
        assertEquals("DAC detached", memory.lastUsbChange)
    }

    private fun candidate(driver: BitPerfectDriver) = RouteCandidate(driver, "attachment", 48_000, 2, 32, false)
}
