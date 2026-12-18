package com.argon.luvionxt.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class SleeveFootHoldTest {
    private val laidOut = 112f // pixels from the card's centre, where the line is laid out

    @Test fun aCardWithoutABannerBehindItIsLeftExactlyAsItWas() {
        assertEquals(0f, sleeveFootHold(laidOut, cardScale = 1f, share = 0f), 0.001f)
        assertEquals(0f, sleeveFootHold(laidOut, cardScale = 0.86f, share = 0f), 0.001f)
        assertEquals(1f, sleeveFootCounterScale(cardScale = 0.86f, share = 0f), 0.001f)
    }

    @Test fun theLineLandsOnTheSameScreenPositionPlayingAndPaused() {
        // What the card's own scaling does to an offset: screen = scale * (laidOut + hold).
        fun screenPosition(scale: Float) = scale * (laidOut + sleeveFootHold(laidOut, scale, share = 1f))
        assertEquals(screenPosition(0.86f), screenPosition(1f), 0.001f)
        assertEquals(screenPosition(0.86f), screenPosition(0.93f), 0.001f)
    }

    @Test fun thePausedPositionIsTheOneItIsHeldAt() {
        // Paused already sits where the sleeve's shrink puts it: nothing to add there.
        assertEquals(0f, sleeveFootHold(laidOut, cardScale = 0.86f, share = 1f), 0.001f)
        // Playing it is moved up by the shrink it no longer takes: 14% of the distance.
        assertEquals(-laidOut * 0.14f, sleeveFootHold(laidOut, cardScale = 1f, share = 1f), 0.01f)
    }

    @Test fun theLineKeepsItsFullSizeWhateverTheSleeveDoes() {
        for (scale in listOf(0.86f, 0.9f, 1f)) {
            assertEquals(1f, scale * sleeveFootCounterScale(scale, share = 1f), 0.001f)
        }
    }

    @Test fun onlyAShortPortraitWindowHoldsTheLine() {
        assertEquals(1f, sleeveFootShare(bannerShown = 1f, spotifyCanvas = false, shortPortrait = true), 0.001f)
        assertEquals(0.5f, sleeveFootShare(bannerShown = 0.5f, spotifyCanvas = false, shortPortrait = true), 0.001f)
        // A phone with room to spare, and a Spotify Canvas, are left exactly as they were.
        assertEquals(0f, sleeveFootShare(bannerShown = 1f, spotifyCanvas = false, shortPortrait = false), 0.001f)
        assertEquals(0f, sleeveFootShare(bannerShown = 1f, spotifyCanvas = true, shortPortrait = true), 0.001f)
    }

    @Test fun theHoldFadesInWithTheBanner() {
        val half = sleeveFootHold(laidOut, cardScale = 1f, share = 0.5f)
        assertEquals(sleeveFootHold(laidOut, 1f, 1f) / 2f, half, 0.001f)
    }
}
