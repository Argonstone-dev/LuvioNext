package com.argon.luvionxt.playback.audio.bitperfect

import androidx.media3.common.Player

/**
 * Whether another app holds the audio, and how often the listener has pressed
 * play or pause since. A sink uses the first to give the DAC up quickly, and the
 * second to tell a listener's play from audio simply coming back.
 */
internal class FocusHandoff {
    /** Lost until the listener acts, and lost until the other app finishes. */
    @Volatile
    private var lasting = false

    @Volatile
    private var passing = false

    val taken: Boolean get() = lasting || passing

    @Volatile
    var listenerActions = 0
        private set

    fun onPlayWhenReady(playWhenReady: Boolean, reason: Int) {
        when (reason) {
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS -> if (!playWhenReady) lasting = true
            Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST,
            Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE,
            -> {
                lasting = false
                passing = false
                listenerActions++
            }
        }
    }

    fun onSuppression(reason: Int) {
        passing = reason == Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS
    }
}
