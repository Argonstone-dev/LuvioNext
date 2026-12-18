package com.argon.luvionxt

import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.sources.MusicSource
import com.argon.luvionxt.data.sources.SourceHealth
import com.argon.luvionxt.data.sources.SourceKind
import com.argon.luvionxt.data.sources.SourceResolver
import com.argon.luvionxt.data.sources.SourceStream
import com.argon.luvionxt.data.sources.StreamFormat
import com.argon.luvionxt.data.sources.StreamRequest
import com.argon.luvionxt.data.sources.TrackMatcher
import com.argon.luvionxt.download.DownloadStore
import com.argon.luvionxt.download.SavedCopy
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Issue39PlaybackMismatchTest {

    private class FakeSource(
        private val results: List<Song>,
        private val url: String = "https://example.com/audio.flac",
    ) : MusicSource {
        override val configId: String = "fake-addon"
        override val kind: SourceKind = SourceKind.ADDON
        override val displayName: String = "FakeAddon"

        override suspend fun health(): SourceHealth = SourceHealth.Ok()

        override suspend fun search(
            query: String,
            limit: Int,
            waitForAll: Boolean,
            request: StreamRequest?,
        ): List<Song> = results

        override suspend fun stream(
            trackId: String,
            request: StreamRequest,
        ): SourceStream = SourceStream(
            url = url,
            format = StreamFormat(codec = "flac", kbps = 900, sampleRateHz = 44100, bitDepth = 16),
            sourceConfigId = configId,
        )
    }

    @Test
    fun `strict substitution rejects unrelated artist even when runtime matches within 2s`() = runBlocking {
        val wrongArtistSong = Song(
            videoId = "wrong-1",
            title = "Midnight",
            artist = "Different Band",
            thumbnailUrl = null,
            durationText = "3:30",
        )
        val target = TrackMatcher.Target(
            title = "Midnight",
            artist = "Original Artist",
            durationSec = 210,
        )
        val matched = SourceResolver.bestAcross(
            sources = listOf(FakeSource(listOf(wrongArtistSong))),
            target = target,
            request = StreamRequest.Lossless,
            strictLength = true,
            requireSharedArtist = true,
        )
        assertNull("Unrelated artist must not substitute even on exact duration", matched)
    }

    @Test
    fun `strict substitution rejects duration drift beyond slack`() = runBlocking {
        val wrongLengthSong = Song(
            videoId = "wrong-2",
            title = "Midnight",
            artist = "Original Artist",
            thumbnailUrl = null,
            durationText = "4:00",
        )
        val target = TrackMatcher.Target(
            title = "Midnight",
            artist = "Original Artist",
            durationSec = 210,
        )
        val matched = SourceResolver.bestAcross(
            sources = listOf(FakeSource(listOf(wrongLengthSong))),
            target = target,
            request = StreamRequest.Lossless,
            strictLength = true,
            requireSharedArtist = true,
            driftSec = 2,
        )
        assertNull("30s duration drift must be rejected under strictLength", matched)
    }

    @Test
    fun `strict substitution accepts genuine matching track`() = runBlocking {
        val rightSong = Song(
            videoId = "right-1",
            title = "Midnight",
            artist = "Original Artist",
            thumbnailUrl = null,
            durationText = "3:31",
        )
        val target = TrackMatcher.Target(
            title = "Midnight",
            artist = "Original Artist",
            durationSec = 210,
        )
        val matched = SourceResolver.bestAcross(
            sources = listOf(FakeSource(listOf(rightSong))),
            target = target,
            request = StreamRequest.Lossless,
            strictLength = true,
            requireSharedArtist = true,
            driftSec = 2,
        )
        assertEquals("https://example.com/audio.flac", matched?.second?.url)
    }

    @Test
    fun `SavedCopy legacy JSON without displayName deserializes safely`() {
        val json = Json { ignoreUnknownKeys = true }
        val legacy = json.decodeFromString(
            SavedCopy.serializer(),
            """{"uri":"content://media/external/audio/media/42","relativeFolder":"Albums"}""",
        )
        assertEquals("content://media/external/audio/media/42", legacy.uri)
        assertEquals("Albums", legacy.relativeFolder)
        assertNull(legacy.displayName)

        val current = json.decodeFromString(
            SavedCopy.serializer(),
            """{"uri":"content://media/external/audio/media/42","displayName":"Artist - Song.flac"}""",
        )
        assertEquals("Artist - Song.flac", current.displayName)
    }

    @Test
    fun `MediaStore display name verification rejects reassigned IDs and allows legacy or unreadable null`() {
        assertTrue(DownloadStore.matchesMediaStoreDisplayName("Artist - Song.flac", "Artist - Song.flac"))
        assertTrue(DownloadStore.matchesMediaStoreDisplayName("artist - song.flac", "Artist - Song.flac"))
        assertTrue(DownloadStore.matchesMediaStoreDisplayName("Anything.mp3", null))
        assertTrue(DownloadStore.matchesMediaStoreDisplayName(null, "Artist - Song.flac"))
        assertFalse(DownloadStore.matchesMediaStoreDisplayName("Other Artist - Wrong Song.mp3", "Artist - Song.flac"))
    }
}
