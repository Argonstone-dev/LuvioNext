package com.argon.luvionxt.playback.audio.bitperfect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbHandbackTest {
    private var now = 0L
    private val handback = UsbHandback { now }

    @Test
    fun sinceReleaseIsNullUntilTheDirectDriverLetsGo() {
        assertNull(handback.sinceReleaseMs)
        now = 1_000L
        handback.start()
        assertEquals(0L, handback.sinceReleaseMs)
        now = 1_400L
        assertEquals(400L, handback.sinceReleaseMs)
        handback.clear()
        assertNull(handback.sinceReleaseMs)
    }

    @Test
    fun waitsOnlyWhileTheOutputIsNotListedAndEndsAtTheLimit() {
        handback.start()
        assertTrue(handback.pending { false })
        assertFalse(handback.pending { true })
        now = UsbHandback.LIMIT_MS + 1
        assertFalse(handback.pending { false })
        assertNull(handback.sinceReleaseMs)
    }
}
