package com.argon.luvionxt.data

import com.argon.luvionxt.data.model.LibraryState
import com.argon.luvionxt.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PlaylistSnapshotCacheTest {

    private val sampleSong = Song(
        videoId = "abc123",
        title = "Track One",
        artist = "Artist One",
        thumbnailUrl = "https://example.invalid/art.jpg",
    )

    @Test
    fun libraryState_roundTripsThroughSnapshotJson() {
        val snapshot = PlaylistSnapshotCache.Snapshot(
            songs = listOf(sampleSong),
            checkedAt = 123456L,
            title = "Public Playlist",
            subtitle = "Curator",
            thumbnailUrl = "https://example.invalid/cover.jpg",
            owned = false,
            library = LibraryState(playlistId = "PL12345", saved = true),
        )
        val raw = PlaylistSnapshotCache.encodeSnapshotJson("acct:prof", "VLPL12345", snapshot)
        val decoded = PlaylistSnapshotCache.decodeSnapshotJson(raw, "acct:prof", "VLPL12345")

        assertNotNull(decoded)
        assertEquals(LibraryState("PL12345", true), decoded?.library)
        assertEquals(false, decoded?.owned)
        assertEquals("Public Playlist", decoded?.title)
        assertEquals(1, decoded?.songs?.size)
    }

    @Test
    fun legacySchema1SnapshotWithoutLibraryFields_decodesCleanlyWithNullLibrary() {
        val legacyJson = """
            {
              "schema": 1,
              "listener": "acct:prof",
              "browseId": "VLPLlegacy",
              "checkedAt": 999,
              "title": "Old Playlist",
              "owned": false,
              "songs": [
                {
                  "videoId": "v1",
                  "title": "Song 1",
                  "artist": "Artist 1"
                }
              ]
            }
        """.trimIndent()

        val decoded = PlaylistSnapshotCache.decodeSnapshotJson(legacyJson, "acct:prof", "VLPLlegacy")
        assertNotNull(decoded)
        assertNull(decoded?.library)
        assertEquals("Old Playlist", decoded?.title)
        assertEquals(listOf("v1"), decoded?.songs?.map { it.videoId })
    }

    @Test
    fun libraryState_handlesUnsavedFalseRoundTrip() {
        val snapshot = PlaylistSnapshotCache.Snapshot(
            songs = listOf(sampleSong),
            checkedAt = 500L,
            library = LibraryState(playlistId = "PLunsaved", saved = false),
        )
        val raw = PlaylistSnapshotCache.encodeSnapshotJson("acct:prof", "VLPLunsaved", snapshot)
        val decoded = PlaylistSnapshotCache.decodeSnapshotJson(raw, "acct:prof", "VLPLunsaved")

        assertEquals(LibraryState("PLunsaved", false), decoded?.library)
    }

    @Test
    fun pendingLibraryOverride_takesPrecedenceOverStaleServerStateUntilCleared() {
        val optimistic = LibraryState("PLsync", saved = true)
        val staleServer = LibraryState("PLsync", saved = false)
        PlaylistSnapshotCache.setPendingLibraryState("acct:prof", "VLPLsync", optimistic)
        assertEquals(
            optimistic,
            PlaylistSnapshotCache.effectiveLibraryState("acct:prof", "VLPLsync", staleServer, null),
        )
        PlaylistSnapshotCache.clearPendingLibraryState("acct:prof", "VLPLsync", optimistic)
        assertEquals(
            staleServer,
            PlaylistSnapshotCache.effectiveLibraryState("acct:prof", "VLPLsync", staleServer, null),
        )
    }
}
