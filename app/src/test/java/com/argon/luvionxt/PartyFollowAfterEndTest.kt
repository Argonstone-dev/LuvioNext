package com.argon.luvionxt

import androidx.media3.common.C
import androidx.media3.common.Player
import com.argon.luvionxt.playback.shouldFollowAfterEnd
import com.argon.luvionxt.playback.shouldRecoverStopped
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PartyFollowAfterEndTest {

    private val duration = 197_000L

    @Test
    fun endedPlayerFollowsAPartyThatWentBackToTheStart() {
        assertTrue(shouldFollowAfterEnd(Player.STATE_ENDED, 300L, duration))
    }

    @Test
    fun endedPlayerFollowsAPartyThatSeekedBackMidTrack() {
        assertTrue(shouldFollowAfterEnd(Player.STATE_ENDED, 90_000L, duration))
    }

    @Test
    fun endedPlayerStaysEndedWhenThePartyEndedToo() {
        assertFalse(shouldFollowAfterEnd(Player.STATE_ENDED, duration - 500L, duration))
        assertFalse(shouldFollowAfterEnd(Player.STATE_ENDED, duration + 4_000L, duration))
    }

    @Test
    fun unknownDurationNeverFollows() {
        assertFalse(shouldFollowAfterEnd(Player.STATE_ENDED, 300L, C.TIME_UNSET))
        assertFalse(shouldFollowAfterEnd(Player.STATE_ENDED, 300L, 0L))
    }

    @Test
    fun aPlayerThatHasNotEndedIsLeftToTheDriftChecks() {
        assertFalse(shouldFollowAfterEnd(Player.STATE_READY, 300L, duration))
        assertFalse(shouldFollowAfterEnd(Player.STATE_BUFFERING, 300L, duration))
    }

    @Test
    fun anUnknownPartyPositionNeverFollows() {
        assertFalse(shouldFollowAfterEnd(Player.STATE_ENDED, -1L, duration))
    }

    @Test
    fun aPartyParkedAtItsOwnShorterEndIsNotFollowed() {
        // This device's copy runs 205 s; the party's track is listed at 200 s
        // and its position is held at 200 s.
        assertFalse(shouldFollowAfterEnd(Player.STATE_ENDED, 200_000L, 205_000L, 200_000L))
        assertTrue(shouldFollowAfterEnd(Player.STATE_ENDED, 1_000L, 205_000L, 200_000L))
    }

    @Test
    fun aStoppedPlayerGetsOneTryPerPartyControl() {
        assertTrue(shouldRecoverStopped(stopped = true, seq = 7L, lastTriedSeq = 6L))
        assertFalse(shouldRecoverStopped(stopped = true, seq = 7L, lastTriedSeq = 7L))
        assertTrue(shouldRecoverStopped(stopped = true, seq = 8L, lastTriedSeq = 7L))
    }

    @Test
    fun aPlayerThatIsNotStoppedIsNeverPreparedAgain() {
        assertFalse(shouldRecoverStopped(stopped = false, seq = 7L, lastTriedSeq = 6L))
    }
}
