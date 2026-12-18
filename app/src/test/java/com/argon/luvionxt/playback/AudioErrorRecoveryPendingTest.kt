package com.argon.luvionxt.playback

import com.argon.luvionxt.playback.output.AudioErrorRecovery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioErrorRecoveryPendingTest {

    private var now = 100_000L
    private val recovery = AudioErrorRecovery { now }

    @Test
    fun aRetryIsPendingForAShortWindowAfterEachStepThatRetries() {
        assertEquals(AudioErrorRecovery.Step.RETRY, recovery.next())
        assertTrue(recovery.retryPending)
        now += AudioErrorRecovery.RETRY_WINDOW_MS
        assertFalse(recovery.retryPending)
    }

    @Test
    fun theSystemDefaultStepIsPendingToo() {
        recovery.next()
        now += 2_000L
        assertEquals(AudioErrorRecovery.Step.SYSTEM_DEFAULT, recovery.next())
        assertTrue(recovery.retryPending)
    }

    @Test
    fun theStopStepLeavesNothingPendingSoAPartyMayTryAgain() {
        recovery.next()
        now += 2_000L
        recovery.next()
        now += 2_000L
        assertEquals(AudioErrorRecovery.Step.STOP, recovery.next())
        assertFalse(recovery.retryPending)
    }

    @Test
    fun resetClearsAPendingRetry() {
        recovery.next()
        recovery.reset()
        assertFalse(recovery.retryPending)
    }
}
