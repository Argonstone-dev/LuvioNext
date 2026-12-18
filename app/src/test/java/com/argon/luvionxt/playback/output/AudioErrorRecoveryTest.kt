package com.argon.luvionxt.playback.output

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioErrorRecoveryTest {
    private var now = 0L
    private val recovery = AudioErrorRecovery { now }

    @Test
    fun repeatedFailuresClimbTheLadderAndStop() {
        assertEquals(AudioErrorRecovery.Step.RETRY, recovery.next())
        assertEquals(AudioErrorRecovery.Step.SYSTEM_DEFAULT, recovery.next())
        repeat(5) { assertEquals(AudioErrorRecovery.Step.STOP, recovery.next()) }
    }

    @Test
    fun aQuietSpellOrANewOutputStartsOver() {
        repeat(3) { recovery.next() }
        now += AudioErrorRecovery.QUIET_MS + 1
        assertEquals(AudioErrorRecovery.Step.RETRY, recovery.next())
        recovery.next()
        recovery.reset()
        assertEquals(AudioErrorRecovery.Step.RETRY, recovery.next())
    }

    @Test
    fun onlyAudioOutputErrorsAreTheOutputs() {
        assertTrue(AudioErrorRecovery.isOutputError(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED))
        assertTrue(AudioErrorRecovery.isOutputError(PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED))
        assertFalse(AudioErrorRecovery.isOutputError(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        assertFalse(AudioErrorRecovery.isOutputError(PlaybackException.ERROR_CODE_DECODING_FAILED))
        assertFalse(AudioErrorRecovery.isOutputError(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED))
    }

    @Test
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun stuckPlayingTimeoutRoutesToOutputRecoveryButBufferingTimeoutDoesNot() {
        val stuckPlaying = androidx.media3.common.util.StuckPlayerException(
            androidx.media3.common.util.StuckPlayerException.STUCK_PLAYING_NO_PROGRESS,
            10_000,
        )
        val stuckNotEnding = androidx.media3.common.util.StuckPlayerException(
            androidx.media3.common.util.StuckPlayerException.STUCK_PLAYING_NOT_ENDING,
            10_000,
        )
        val stuckBuffering = androidx.media3.common.util.StuckPlayerException(
            androidx.media3.common.util.StuckPlayerException.STUCK_BUFFERING_NO_PROGRESS,
            10_000,
        )
        assertTrue(AudioErrorRecovery.isStuckPlayingError(PlaybackException.ERROR_CODE_TIMEOUT, stuckPlaying))
        assertFalse(AudioErrorRecovery.isStuckPlayingError(PlaybackException.ERROR_CODE_TIMEOUT, stuckNotEnding))
        assertTrue(
            AudioErrorRecovery.isStuckPlayingError(
                PlaybackException.ERROR_CODE_TIMEOUT,
                RuntimeException("wrapped", stuckPlaying),
            ),
        )
        assertTrue(
            AudioErrorRecovery.isOutputError(
                PlaybackException("stuck playing", stuckPlaying, PlaybackException.ERROR_CODE_TIMEOUT),
            ),
        )
        assertFalse(
            AudioErrorRecovery.isOutputError(
                PlaybackException("stuck buffering", stuckBuffering, PlaybackException.ERROR_CODE_TIMEOUT),
            ),
        )
        assertFalse(AudioErrorRecovery.isStuckPlayingError(PlaybackException.ERROR_CODE_TIMEOUT, stuckBuffering))
        assertFalse(
            AudioErrorRecovery.isStuckPlayingError(
                PlaybackException.ERROR_CODE_TIMEOUT,
                java.net.SocketTimeoutException("read timed out"),
            ),
        )
        assertFalse(AudioErrorRecovery.isStuckPlayingError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT, stuckPlaying))
    }
}
