package com.argon.luvionxt.data.spotify

import com.argon.luvionxt.data.model.SPOTIFY_MISSING_PREFIX
import com.argon.luvionxt.data.model.SPOTIFY_PENDING_PREFIX
import com.argon.luvionxt.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifySnapshotCacheTest {
    private fun track(id: String, title: String = "Track $id") = SpotifyTrack(
        id = id,
        title = title,
        artist = "Artist",
        album = "Album",
        durationMs = 180_000,
        imageUrl = "https://img/$id.jpg",
    )

    private fun matchedEntry(id: String, ytId: String) = SpotifySnapshotCache.CachedTrackEntry(
        spotifyId = id,
        title = "Track $id",
        artist = "Artist",
        album = "Album",
        durationMs = 180_000,
        imageUrl = "https://img/$id.jpg",
        matched = SpotifySnapshotCache.StoredSong.from(
            Song(videoId = ytId, title = "Track $id", artist = "Artist", thumbnailUrl = null),
        ),
    )

    @Test
    fun accountKeyIsStablePerCookieAndBlankWhenSignedOut() {
        assertEquals("", SpotifySnapshotCache.accountKey(""))
        assertEquals("", SpotifySnapshotCache.accountKey("   "))
        val a = SpotifySnapshotCache.accountKey("sp_dc=tokenA")
        val b = SpotifySnapshotCache.accountKey("sp_dc=tokenB")
        assertEquals(a, SpotifySnapshotCache.accountKey(" sp_dc=tokenA "))
        assertNotEquals(a, b)
        assertEquals(16, a.length)
    }

    @Test
    fun mergeEntriesReusesExistingMatchesAndOnlyQueuesNewTracks() {
        val previous = listOf(
            matchedEntry("sp1", "yt1"),
            matchedEntry("sp2", "yt2"),
        )
        val fresh = listOf(
            track("sp1"),
            track("sp3"), // newly added
            track("sp2"), // reordered
        )

        val merged = SpotifySnapshotCache.mergeEntries(previous, fresh)
        assertFalse(merged.unchanged)
        assertEquals(listOf(1), merged.pendingIndices)
        assertEquals("yt1", merged.entries[0].matched?.videoId)
        assertEquals(null, merged.entries[1].matched)
        assertEquals("yt2", merged.entries[2].matched?.videoId)
    }

    @Test
    fun mergeEntriesMarksUnchangedWhenIdsAndMatchesStayIdentical() {
        val previous = listOf(
            matchedEntry("sp1", "yt1"),
            SpotifySnapshotCache.CachedTrackEntry(
                spotifyId = "sp2",
                title = "Track sp2",
                artist = "Artist",
                missing = true,
            ),
        )
        val fresh = listOf(track("sp1"), track("sp2"))

        val merged = SpotifySnapshotCache.mergeEntries(previous, fresh)
        assertTrue(merged.unchanged)
        assertTrue(merged.pendingIndices.isEmpty())

        // Forced refresh retries previously missing tracks while still reusing matched tracks.
        val forced = SpotifySnapshotCache.mergeEntries(previous, fresh, retryMissing = true)
        assertFalse(forced.unchanged)
        assertEquals(listOf(1), forced.pendingIndices)
        assertEquals("yt1", forced.entries[0].matched?.videoId)
    }

    @Test
    fun stableSetVideoIdPersistsAcrossPendingMatchedAndMissingStates() {
        val pending = SpotifySnapshotCache.CachedTrackEntry(
            spotifyId = "sp1",
            title = "Song",
            artist = "Artist",
            imageUrl = "https://img/sp1.jpg",
        ).toSong(index = 3)
        val matched = matchedEntry("sp1", "yt999").toSong(index = 3)
        val missing = SpotifySnapshotCache.CachedTrackEntry(
            spotifyId = "sp1",
            title = "Song",
            artist = "Artist",
            missing = true,
        ).toSong(index = 3)

        assertTrue(pending.videoId.startsWith(SPOTIFY_PENDING_PREFIX))
        assertEquals("yt999", matched.videoId)
        assertTrue(missing.videoId.startsWith(SPOTIFY_MISSING_PREFIX))
        // LazyColumn key (`setVideoId`) stays identical across state transitions -> zero row flicker.
        assertEquals("sp:3:sp1", pending.setVideoId)
        assertEquals(pending.setVideoId, matched.setVideoId)
        assertEquals(pending.setVideoId, missing.setVideoId)
        // Matched song falls back to Spotify artwork when YT match has none.
        assertEquals("https://img/sp1.jpg", matched.thumbnailUrl)
    }
}
