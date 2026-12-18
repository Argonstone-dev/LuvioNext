package com.argon.luvionxt.playback.audio.bitperfect

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemOutputHoldTest {
    private var now = 1_000L
    private val hold = SystemOutputHold { now }

    @Test fun holdsForAWhileAndThenLetsTheExclusiveOutputsTryAgain() {
        assertFalse(hold.active)
        assertTrue(hold.engage())
        assertTrue(hold.active)
        now += SystemOutputHold.HOLD_MS - 1
        assertTrue(hold.active)
        now += 1
        assertFalse(hold.active)
    }

    @Test fun onlyTheFirstEngageWithinAHoldIsNew() {
        assertTrue(hold.engage())
        now += 1_000
        assertFalse(hold.engage())
        now += SystemOutputHold.HOLD_MS
        assertTrue(hold.engage())
    }

    @Test fun aDeviceChangeClearsItAtOnce() {
        hold.engage()
        hold.clear()
        assertFalse(hold.active)
    }
}
