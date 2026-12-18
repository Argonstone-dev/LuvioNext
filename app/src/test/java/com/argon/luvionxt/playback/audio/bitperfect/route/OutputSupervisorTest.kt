package com.argon.luvionxt.playback.audio.bitperfect.route

import com.argon.luvionxt.data.settings.BitPerfectMode
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectDriver
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectTransportException
import com.argon.luvionxt.playback.audio.bitperfect.FailureKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OutputSupervisorTest {
    private var now = 0L
    private val memory = RouteMemory { now }
    private val supervisor = OutputSupervisor(memory)
    private val narrow = candidate(24)
    private val wide = candidate(32)
    private val attempts = mutableListOf<Int>()

    /** Planned afresh each time, as the facade does. */
    private fun plan() = RoutePlan(
        BitPerfectMode.DAP_EXCLUSIVE,
        listOf(narrow, wide).map { candidate ->
            memory.blocked(candidate)?.let { RouteStep.Skip(RouteSkip(candidate.driver, it, candidate.bits)) }
                ?: RouteStep.Try(candidate)
        },
    )

    private fun open(refuse: Set<Int> = emptySet()) = supervisor.open(plan()) {
        attempts += it.bits
        if (it.bits in refuse) throw BitPerfectTransportException("refused_${it.bits}")
        it.bits
    }

    @Test fun aRetrySameFailureLeavesTheCandidateForTheNextOpen() {
        runCatching {
            supervisor.open(plan()) {
                throw BitPerfectTransportException("retune", awaitsHandback = true, retrySame = true)
            }
        }
        assertEquals(24, open())
    }

    @Test fun stallAdvancesToTheNextDepthAndExplainsWhy() {
        assertEquals(24, open())
        assertNull(supervisor.note)
        assertTrue(supervisor.recordFailure(FailureKind.TIMEOUT))
        assertEquals(32, open())
        assertEquals(RouteSkip(BitPerfectDriver.DIRECT_PCM, SkipReason.STALLED, 24), supervisor.note)
        assertFalse(supervisor.recordFailure(FailureKind.TIMEOUT))
        assertEquals(listOf(24, 32), attempts)
    }

    @Test fun refusedOpenMovesOnWithinOneCall() {
        assertEquals(32, open(refuse = setOf(24)))
        assertEquals(SkipReason.FAILED, supervisor.note?.reason)
    }

    @Test fun exhaustedLadderThrowsTheFirstReasonAndNeverRetriesWithinTheStream() {
        val error = assertThrows(BitPerfectTransportException::class.java) { open(refuse = setOf(24, 32)) }
        assertEquals("refused_24", error.message)
        now = RouteMemory.TRANSIENT_MS
        assertThrows(BitPerfectTransportException::class.java) { open() }
        assertEquals(listOf(24, 32), attempts)
    }

    @Test fun aNewStreamStartsFromTheTopAgainWhateverFailedInPassing() {
        open()
        supervisor.recordFailure(FailureKind.IO)
        // Within the stream it stays failed.
        assertEquals(32, open())
        supervisor.newStream()
        assertEquals(24, open())
        assertNull(supervisor.note)
    }

    @Test fun aNewStreamKeepsTheBlockOnARejectedFormat() {
        memory.record(narrow, FailureKind.FORMAT_REJECTED)
        supervisor.newStream()
        assertEquals(32, open())
        assertEquals(SkipReason.UNSUPPORTED, supervisor.note?.reason)
    }

    @Test fun aVanishedRouteIsNeitherCondemnedNorBlocked() {
        assertEquals(24, open())
        assertTrue(supervisor.recordFailure(FailureKind.ROUTE_CHANGED))
        assertNull(memory.blocked(narrow))
        assertEquals(24, open())
    }

    @Test fun aRouteThatKeepsVanishingIsFinallyCondemned() {
        repeat(2) {
            open()
            assertTrue(supervisor.recordFailure(FailureKind.ROUTE_CHANGED))
        }
        open()
        supervisor.recordFailure(FailureKind.ROUTE_CHANGED)
        assertEquals(SkipReason.FAILED, memory.blocked(narrow))
    }

    @Test fun idleReopenReturnsToTheSameWorkingOutput() {
        assertEquals(24, open())
        assertEquals(24, open())
    }

    private val direct = RouteCandidate(BitPerfectDriver.USB_DIRECT, "usb:dac", 96_000, 2, 24, false)
    private val mixer = RouteCandidate(BitPerfectDriver.ANDROID_MIXER, "android:7", 96_000, 2, 24, false)
    private fun usbPlan() = RoutePlan(
        BitPerfectMode.USB_DIRECT,
        listOf(direct, mixer).map { candidate ->
            memory.blocked(candidate)?.let { RouteStep.Skip(RouteSkip(candidate.driver, it, null)) }
                ?: RouteStep.Try(candidate)
        },
    )
    private val drivers = mutableListOf<BitPerfectDriver>()
    private fun openUsb(refuse: Throwable? = null) = supervisor.open(usbPlan()) {
        drivers += it.driver
        if (it.driver == BitPerfectDriver.USB_DIRECT && refuse != null) throw refuse
        it.driver
    }

    @Test fun directUsbFailingWhilePlayingIsTriedOnceMoreThenHeldBackAsAStall() {
        assertEquals(BitPerfectDriver.USB_DIRECT, openUsb())
        assertTrue(supervisor.recordFailure(FailureKind.IO, mayRetry = true))
        assertTrue(supervisor.retrying)
        assertNull(memory.blocked(direct))
        assertEquals(BitPerfectDriver.USB_DIRECT, openUsb())
        assertFalse(supervisor.retrying)
        assertTrue(supervisor.recordFailure(FailureKind.IO, mayRetry = true))
        assertFalse(supervisor.retrying)
        assertEquals(SkipReason.STALLED, memory.blocked(direct))
        assertEquals(BitPerfectDriver.ANDROID_MIXER, openUsb())
        assertEquals(listOf(BitPerfectDriver.USB_DIRECT, BitPerfectDriver.USB_DIRECT, BitPerfectDriver.ANDROID_MIXER), drivers)
    }

    @Test fun aRejectedRateOrAMissingDacIsNeverRetried() {
        openUsb()
        assertTrue(supervisor.recordFailure(FailureKind.FORMAT_REJECTED, mayRetry = true))
        assertFalse(supervisor.retrying)
        supervisor.newStream()
        memory.clear()
        openUsb()
        assertTrue(supervisor.recordFailure(FailureKind.IO, mayRetry = false))
        assertFalse(supervisor.retrying)
        assertEquals(SkipReason.FAILED, memory.blocked(direct))
    }

    @Test fun aFailedRetuneUsesUpTheRetry() {
        val retune = BitPerfectTransportException(
            com.argon.luvionxt.playback.audio.bitperfect.usb.UsbDirectTransport.RETUNE_FAILED,
            awaitsHandback = true, retrySame = true,
        )
        assertThrows(BitPerfectTransportException::class.java) { openUsb(refuse = retune) }
        assertTrue(supervisor.retrying)
        assertEquals(BitPerfectDriver.USB_DIRECT, openUsb())
        assertFalse(supervisor.retrying)
        assertTrue(supervisor.recordFailure(FailureKind.IO, mayRetry = true))
        assertFalse(supervisor.retrying)
        assertEquals(SkipReason.STALLED, memory.blocked(direct))
    }

    @Test fun aNewStreamGetsItsOwnRetry() {
        openUsb()
        supervisor.recordFailure(FailureKind.IO, mayRetry = true)
        supervisor.newStream()
        assertFalse(supervisor.retrying)
        openUsb()
        assertTrue(supervisor.recordFailure(FailureKind.IO, mayRetry = true))
        assertTrue(supervisor.retrying)
    }

    private fun candidate(bits: Int) =
        RouteCandidate(BitPerfectDriver.DIRECT_PCM, "wired:jack", 96_000, 2, bits, false)
}
