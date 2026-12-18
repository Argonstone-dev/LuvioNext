package com.argon.luvionxt.playback.audio.bitperfect

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusHandoffTest {
    private val focus = FocusHandoff()

    @Test
    fun aShortLossIsTakenUntilItEnds() {
        focus.onSuppression(Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS)
        assertTrue(focus.taken)
        focus.onSuppression(Player.PLAYBACK_SUPPRESSION_REASON_NONE)
        assertFalse(focus.taken)
        assertEquals(0, focus.listenerActions)
    }

    @Test
    fun aLastingLossIsTakenUntilTheListenerActs() {
        focus.onPlayWhenReady(false, Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)
        assertTrue(focus.taken)
        focus.onPlayWhenReady(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        assertFalse(focus.taken)
        assertEquals(1, focus.listenerActions)
    }

    @Test
    fun aShortLossThatTurnsLastingStaysTaken() {
        focus.onSuppression(Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS)
        focus.onPlayWhenReady(false, Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)
        focus.onSuppression(Player.PLAYBACK_SUPPRESSION_REASON_NONE)
        assertTrue(focus.taken)
    }

    @Test
    fun theListenersOwnPauseIsNotALoss() {
        focus.onPlayWhenReady(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        assertFalse(focus.taken)
    }
}
