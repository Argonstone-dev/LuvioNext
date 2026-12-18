package com.argon.luvionxt.playback.audio

import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.settings.ReplayGainMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ReplayGainTest {

    @Test
    fun modeOffAlwaysReturnsNull() {
        val info = ReplayGainStore.ReplayGainInfo(trackGainDb = -6.5f, albumGainDb = -4.0f, trackPeak = 0.95f)
        assertNull(
            ReplayGainStore.computeGainDb(
                info = info,
                mode = ReplayGainMode.OFF,
                isAlbumContext = true,
                preampDb = 0f,
                preventClipping = true,
            ),
        )
    }

    @Test
    fun smartModeSwitchesBetweenAlbumAndTrackGainByContext() {
        val info = ReplayGainStore.ReplayGainInfo(
            trackGainDb = -7.2f,
            albumGainDb = -3.4f,
            trackPeak = 0.98f,
            albumPeak = 0.99f,
        )
        val albumGain = ReplayGainStore.computeGainDb(info, ReplayGainMode.SMART, isAlbumContext = true, preampDb = 0f, preventClipping = true)
        val trackGain = ReplayGainStore.computeGainDb(info, ReplayGainMode.SMART, isAlbumContext = false, preampDb = 0f, preventClipping = true)
        assertEquals(-3.4f, albumGain!!, 0.001f)
        assertEquals(-7.2f, trackGain!!, 0.001f)
    }

    @Test
    fun fallsBackToAvailableTagWhenSelectedTagIsMissing() {
        val trackOnly = ReplayGainStore.ReplayGainInfo(trackGainDb = -5.0f)
        assertEquals(
            -5.0f,
            ReplayGainStore.computeGainDb(trackOnly, ReplayGainMode.ALBUM, isAlbumContext = true, preampDb = 0f, preventClipping = true)!!,
            0.001f,
        )
        val albumOnly = ReplayGainStore.ReplayGainInfo(albumGainDb = -2.5f)
        assertEquals(
            -2.5f,
            ReplayGainStore.computeGainDb(albumOnly, ReplayGainMode.TRACK, isAlbumContext = false, preampDb = 0f, preventClipping = true)!!,
            0.001f,
        )
    }

    @Test
    fun preampAndPreventClippingClampPositiveGainBelowFullScale() {
        // Peak 0.5 allows +6.02 dB headroom before clipping; track gain +4 dB + preamp +5 dB = +9 dB -> clamped to ~+6.02 dB.
        val info = ReplayGainStore.ReplayGainInfo(trackGainDb = 4.0f, trackPeak = 0.5f)
        val safe = ReplayGainStore.computeGainDb(info, ReplayGainMode.TRACK, isAlbumContext = false, preampDb = 5.0f, preventClipping = true)
        val unclamped = ReplayGainStore.computeGainDb(info, ReplayGainMode.TRACK, isAlbumContext = false, preampDb = 5.0f, preventClipping = false)
        assertEquals(6.0206f, safe!!, 0.01f)
        assertEquals(9.0f, unclamped!!, 0.001f)
    }

    @Test
    fun syncFromLibraryIndexesByBothVideoIdAndLocalUri() {
        val song = Song(
            videoId = "vid_1",
            title = "Quiet Track",
            artist = "Artist",
            thumbnailUrl = null,
            localUri = "content://media/audio/99",
            localReplayGainTrackDb = -4.25f,
            localReplayGainTrackPeak = 0.89f,
        )
        ReplayGainStore.syncFromLibrary(listOf(song))
        assertNotNull(ReplayGainStore.infoFor("vid_1"))
        assertEquals(-4.25f, ReplayGainStore.infoFor("content://media/audio/99")?.trackGainDb!!, 0.001f)
        ReplayGainStore.syncFromLibrary(emptyList())
        assertNull(ReplayGainStore.infoFor("vid_1"))
    }

    @Test
    fun peakAboveOnePullsGainNegativeAndPreampAndTotalClampsHold() {
        // Hot master with true peak 1.25 (> full scale) has max safe gain ~ -1.94 dB.
        val hot = ReplayGainStore.ReplayGainInfo(trackGainDb = 0.0f, trackPeak = 1.25f)
        val clamped = ReplayGainStore.computeGainDb(hot, ReplayGainMode.TRACK, isAlbumContext = false, preampDb = 0f, preventClipping = true)
        assertEquals(-1.938f, clamped!!, 0.01f)

        // Preamp input outside [-6, +6] clamps to [-6, +6]; total gain clamps to [-20, +12].
        val extreme = ReplayGainStore.ReplayGainInfo(trackGainDb = -18.0f)
        assertEquals(
            -20.0f,
            ReplayGainStore.computeGainDb(extreme, ReplayGainMode.TRACK, isAlbumContext = false, preampDb = -10f, preventClipping = false)!!,
            0.001f,
        )
        val quiet = ReplayGainStore.ReplayGainInfo(trackGainDb = 10.0f)
        assertEquals(
            12.0f,
            ReplayGainStore.computeGainDb(quiet, ReplayGainMode.TRACK, isAlbumContext = false, preampDb = 10f, preventClipping = false)!!,
            0.001f,
        )
    }

    @Test
    fun missingAlbumGainUsesTrackPeakAndPerMediaIdContextAndRegisterWork() {
        // Album mode with missing albumGain falls back to trackGain AND trackPeak (not albumPeak).
        val info = ReplayGainStore.ReplayGainInfo(trackGainDb = 5.0f, albumGainDb = null, trackPeak = 0.5f, albumPeak = 0.99f)
        val gain = ReplayGainStore.computeGainDb(info, ReplayGainMode.ALBUM, isAlbumContext = true, preampDb = 2.0f, preventClipping = true)
        assertEquals(6.0206f, gain!!, 0.01f)

        ReplayGainStore.setAlbumContext("track_a", true)
        ReplayGainStore.setAlbumContext("track_b", false)
        assertEquals(true, ReplayGainStore.isAlbumContextFor("track_a"))
        assertEquals(false, ReplayGainStore.isAlbumContextFor("track_b"))

        val single = Song(
            videoId = "ext_1",
            title = "External",
            artist = "Art",
            thumbnailUrl = null,
            localUri = "content://ext/1",
            localReplayGainTrackDb = -3.5f,
        )
        ReplayGainStore.register(single)
        assertEquals(-3.5f, ReplayGainStore.infoFor("content://ext/1")?.trackGainDb!!, 0.001f)
    }
}
