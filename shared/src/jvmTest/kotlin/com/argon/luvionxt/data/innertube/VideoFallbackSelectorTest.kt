package com.argon.luvionxt.data.innertube

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VideoFallbackSelectorTest {

    @Test
    fun prefersMp4AtOrUnderMaxHeight() {
        val candidates = listOf(
            StreamResolver.VideoCandidate("https://example.com/v1080.webm", 1920, 1080, "video/webm", 3_000_000),
            StreamResolver.VideoCandidate("https://example.com/v1080.mp4", 1920, 1080, "video/mp4", 2_500_000),
            StreamResolver.VideoCandidate("https://example.com/v720.mp4", 1280, 720, "video/mp4", 1_500_000),
            StreamResolver.VideoCandidate("https://example.com/v2160.webm", 3840, 2160, "video/webm", 12_000_000),
        )
        val chosen = StreamResolver.selectVideoCandidate(candidates, maxHeight = 1080)
        assertEquals("https://example.com/v1080.mp4", chosen?.url)
    }

    @Test
    fun fallsBackToWebmWhenNoMp4UnderCap() {
        val candidates = listOf(
            StreamResolver.VideoCandidate("https://example.com/v720.webm", 1280, 720, "video/webm", 1_800_000),
            StreamResolver.VideoCandidate("https://example.com/v1440.mp4", 2560, 1440, "video/mp4", 6_000_000),
        )
        val chosen = StreamResolver.selectVideoCandidate(candidates, maxHeight = 1080)
        assertEquals("https://example.com/v720.webm", chosen?.url)
    }

    @Test
    fun picksLowestAboveCapWhenNothingFitsUnderCap() {
        val candidates = listOf(
            StreamResolver.VideoCandidate("https://example.com/v1440.webm", 2560, 1440, "video/webm", 6_000_000),
            StreamResolver.VideoCandidate("https://example.com/v720.mp4", 1280, 720, "video/mp4", 1_500_000),
        )
        val chosen = StreamResolver.selectVideoCandidate(candidates, maxHeight = 480)
        assertEquals("https://example.com/v720.mp4", chosen?.url)
    }

    @Test
    fun filtersBlankAndLiveUrls() {
        val candidates = listOf(
            StreamResolver.VideoCandidate("", 1920, 1080, "video/mp4", 2_000_000),
            StreamResolver.VideoCandidate("https://rr1.googlevideo.com/videoplayback?live=1", 1920, 1080, "video/mp4", 2_000_000),
            StreamResolver.VideoCandidate("https://rr1.googlevideo.com/videoplayback?source=yt_live_broadcast", 1280, 720, "video/mp4", 1_000_000),
            StreamResolver.VideoCandidate("https://manifest.googlevideo.com/api/manifest/hls_playlist/live/1/index.m3u8", 1280, 720, "application/x-mpegURL", 1_000_000),
            StreamResolver.VideoCandidate("https://manifest.googlevideo.com/api/manifest/hls_playlist/source/yt_live_broadcast/index.m3u8", 1280, 720, "application/x-mpegURL", 1_000_000),
        )
        assertNull(StreamResolver.selectVideoCandidate(candidates, maxHeight = 1080))
    }

    @Test
    fun parsesResolutionFallbackAndDetectsHls() {
        assertEquals(1080, StreamResolver.parseVideoHeight(0, "1080p60"))
        assertEquals(720, StreamResolver.parseVideoHeight(720, "480p"))
        assertEquals(0, StreamResolver.parseVideoHeight(0, "unknown"))
        assertTrue(InnerTubeXResolver.isHlsStream("https://manifest.googlevideo.com/api/manifest/hls_playlist/index.m3u8", null))
        assertTrue(InnerTubeXResolver.isHlsStream("https://example.com/stream", "application/x-mpegURL"))
        assertFalse(InnerTubeXResolver.isHlsStream("https://rr1.googlevideo.com/videoplayback?itag=137", "video/mp4"))
    }
}
