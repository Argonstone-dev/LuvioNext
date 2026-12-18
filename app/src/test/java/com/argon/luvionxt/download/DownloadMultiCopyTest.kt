package com.argon.luvionxt.download

import com.argon.luvionxt.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadMultiCopyTest {

    @Test
    fun `saved copies migration preserves existing copies and wraps legacy saved entries`() {
        val legacySaved = mapOf(
            "v1" to "content://media/external/audio/media/1",
            "v2" to "file:///downloads/v2.m4a",
        )
        val persisted = mapOf(
            "v1" to listOf(
                SavedCopy("content://media/external/audio/media/1", "Artist/Album", "MPREb1"),
                SavedCopy("content://media/external/audio/media/2", "Playlists/Gym", "VLPL1"),
            ),
        )
        val migrated = migrateSavedCopies(legacySaved, persisted)
        assertEquals(2, migrated["v1"]?.size)
        assertEquals(1, migrated["v2"]?.size)
        assertEquals("file:///downloads/v2.m4a", migrated["v2"]?.first()?.uri)
        assertEquals("", migrated["v2"]?.first()?.relativeFolder)

        val primary = derivePrimarySaved(migrated)
        assertEquals("content://media/external/audio/media/1", primary["v1"])
        assertEquals("file:///downloads/v2.m4a", primary["v2"])
    }

    @Test
    fun `copyInFolder matches case-insensitively and scopes to active storage location`() {
        val copies = mapOf(
            "v1" to listOf(
                SavedCopy("content://media/external/audio/media/1", "The Weeknd/After Hours", "MPREb1"),
                SavedCopy("content://media/external/audio/media/2", "Playlists/Gym Mix", "VLPL1"),
                SavedCopy("file:///data/user/0/app/files/downloads/The Weeknd/After Hours/song.m4a", "The Weeknd/After Hours", null),
                SavedCopy("content://com.android.externalstorage.documents/tree/1234-5678%3AMusic/document/1", "The Weeknd/After Hours", null),
            ),
        )
        assertEquals(
            "content://media/external/audio/media/1",
            Downloads.copyInFolder("v1", "the weeknd/after hours/", copies, mode = com.argon.luvionxt.data.settings.DownloadSaveMode.MUSIC)?.uri,
        )
        assertEquals(
            "content://media/external/audio/media/2",
            Downloads.copyInFolder("v1", "Playlists/Gym Mix", copies, mode = com.argon.luvionxt.data.settings.DownloadSaveMode.MUSIC)?.uri,
        )
        assertEquals(
            "file:///data/user/0/app/files/downloads/The Weeknd/After Hours/song.m4a",
            Downloads.copyInFolder("v1", "The Weeknd/After Hours", copies, mode = com.argon.luvionxt.data.settings.DownloadSaveMode.PRIVATE)?.uri,
        )
        assertEquals(
            "content://com.android.externalstorage.documents/tree/1234-5678%3AMusic/document/1",
            Downloads.copyInFolder(
                "v1",
                "The Weeknd/After Hours",
                copies,
                mode = com.argon.luvionxt.data.settings.DownloadSaveMode.CUSTOM,
                customTreeUri = "content://com.android.externalstorage.documents/tree/1234-5678%3AMusic",
            )?.uri,
        )
        // Different custom tree URI must NOT match as already downloaded.
        assertNull(
            Downloads.copyInFolder(
                "v1",
                "The Weeknd/After Hours",
                copies,
                mode = com.argon.luvionxt.data.settings.DownloadSaveMode.CUSTOM,
                customTreeUri = "content://com.android.externalstorage.documents/tree/9999-9999%3AMusic",
            ),
        )
        assertNull(Downloads.copyInFolder("v1", "Playlists/Road Trip", copies, mode = com.argon.luvionxt.data.settings.DownloadSaveMode.MUSIC))
        assertNull(Downloads.copyInFolder("v1", "Playlists/Gym Mix", copies, mode = com.argon.luvionxt.data.settings.DownloadSaveMode.MUSIC) { false })
    }

    @Test
    fun `isOwnedDownload checks all saved copies`() {
        val saved = mapOf("v1" to "content://1")
        val copies = mapOf(
            "v1" to listOf(
                SavedCopy("content://1", "Artist/Album"),
                SavedCopy("content://2", "Playlists/Mix"),
            ),
        )
        assertTrue(isOwnedDownload("v1", "content://1", saved, copies))
        assertTrue(isOwnedDownload("v1", "content://2", saved, copies))
        assertFalse(isOwnedDownload("v2", "content://2", saved, copies))
    }

    @Test
    fun `referencedPackageNames includes packages from secondary copies`() {
        val copies = mapOf(
            "v1" to listOf(
                SavedCopy("content://1", "Artist/Album"),
                SavedCopy("file:///data/files/offline-hls/pkg-v1/playlist.m3u8", ""),
            ),
        )
        val refs = Downloads.referencedPackageNames(saved = mapOf("v1" to "content://1"), copies = copies)
        assertTrue("pkg-v1" in refs)
    }

    @Test
    fun `PendingDownload persists DownloadOrigin, albumArtist, and trackNumber cleanly`() {
        val song = Song(
            videoId = "abc",
            title = "Blinding Lights",
            artist = "The Weeknd",
            albumName = "After Hours",
            localAlbumArtist = "The Weeknd",
            trackNumber = 3,
            thumbnailUrl = null,
        )
        val origin = DownloadOrigin(collectionId = "VLPL1", title = "Gym Mix", isPlaylist = true)
        val job = PendingDownload.from(song, from = "Gym Mix", origin = origin)
        val encoded = DownloadJobCodec.encode(listOf(job))
        val decoded = DownloadJobCodec.decode(encoded).single()
        assertEquals(origin, decoded.origin)
        assertEquals("The Weeknd", decoded.albumArtist)
        assertEquals(3, decoded.trackNumber)
        assertEquals(3, decoded.toSong().trackNumber)
        assertEquals("The Weeknd", decoded.toSong().localAlbumArtist)

        // Old journal JSON without origin/albumArtist/trackNumber still decodes.
        val legacyJson = """[{"videoId":"old1","title":"T","artist":"A"}]"""
        val legacy = DownloadJobCodec.decode(legacyJson).single()
        assertEquals("old1", legacy.videoId)
        assertNull(legacy.origin)
        assertNull(legacy.trackNumber)
        assertNotNull(legacy.toSong())
    }

    @Test
    fun `existingCopy deduplicates across folders by videoId and by same recording`() {
        val albumUri = "content://media/external/audio/media/10"
        val copies = mapOf(
            "vid_album" to listOf(
                SavedCopy(albumUri, "The Weeknd/After Hours", "MPREb1"),
            ),
        )
        val metadata = mapOf(
            "vid_album" to SavedSongMetadata(
                videoId = "vid_album",
                title = "Blinding Lights",
                artist = "The Weeknd",
                durationText = "3:20",
                uri = albumUri,
            ),
        )

        // Same videoId requested for a different playlist folder matches the existing album copy.
        val sameIdSong = Song("vid_album", "Blinding Lights", "The Weeknd", null, durationText = "3:20")
        val sameIdMatch = Downloads.existingCopy(
            song = sameIdSong,
            preferredFolder = "Playlists/Gym Mix",
            copies = copies,
            metadata = metadata,
            mode = com.argon.luvionxt.data.settings.DownloadSaveMode.MUSIC,
        )
        assertNotNull(sameIdMatch)
        assertTrue(sameIdMatch!!.sameVideoId)
        assertEquals(albumUri, sameIdMatch.copy.uri)

        // Different YouTube ID (e.g. single/playlist version) with same title + artist + duration within 3s matches.
        val recIndex = Downloads.buildRecordingIndex(metadata)
        val altIdSong = Song("vid_single", "  Blinding   Lights ", "the weeknd", null, durationText = "3:22")
        val altMatch = Downloads.existingCopy(
            song = altIdSong,
            preferredFolder = "Playlists/Gym Mix",
            copies = copies,
            metadata = metadata,
            recordingIndex = recIndex,
            mode = com.argon.luvionxt.data.settings.DownloadSaveMode.MUSIC,
        )
        assertNotNull(altMatch)
        assertFalse(altMatch!!.sameVideoId)
        assertEquals("vid_album", altMatch.matchedVideoId)
        assertEquals(albumUri, altMatch.copy.uri)

        // Unknown duration on a different videoId must NOT match (avoids Intro/Outro collisions).
        val untimedSong = Song("vid_untimed", "Blinding Lights", "The Weeknd", null, durationText = null)
        assertNull(
            Downloads.existingCopy(
                song = untimedSong,
                preferredFolder = "Playlists/Gym Mix",
                copies = copies,
                metadata = metadata,
                recordingIndex = recIndex,
                mode = com.argon.luvionxt.data.settings.DownloadSaveMode.MUSIC,
            ),
        )

        // Distinct edit (Live) or duration outside ±3s does NOT collide.
        val liveSong = Song("vid_live", "Blinding Lights (Live)", "The Weeknd", null, durationText = "3:20")
        assertNull(
            Downloads.existingCopy(
                song = liveSong,
                preferredFolder = "Playlists/Gym Mix",
                copies = copies,
                metadata = metadata,
                mode = com.argon.luvionxt.data.settings.DownloadSaveMode.MUSIC,
            ),
        )
        val extendedSong = Song("vid_ext", "Blinding Lights", "The Weeknd", null, durationText = "3:45")
        assertNull(
            Downloads.existingCopy(
                song = extendedSong,
                preferredFolder = "Playlists/Gym Mix",
                copies = copies,
                metadata = metadata,
                mode = com.argon.luvionxt.data.settings.DownloadSaveMode.MUSIC,
            ),
        )

        // Different storage mode does NOT match.
        assertNull(
            Downloads.existingCopy(
                song = sameIdSong,
                preferredFolder = "Playlists/Gym Mix",
                copies = copies,
                metadata = metadata,
                mode = com.argon.luvionxt.data.settings.DownloadSaveMode.PRIVATE,
            ),
        )
    }

    @Test
    fun `otherCollectionUris protects shared files while allowing legacy per-folder copies to be deleted`() {
        val sharedUri = "content://media/external/audio/media/42"
        val collections = mapOf(
            "VLPL_A" to SavedCollection("VLPL_A", "Playlist A", "", null, true, listOf("vid_album")),
            "VLPL_B" to SavedCollection("VLPL_B", "Playlist B", "", null, true, listOf("vid_single")),
        )
        val saved = mapOf("vid_album" to sharedUri, "vid_single" to sharedUri)
        val copies = mapOf(
            "vid_album" to listOf(SavedCopy(sharedUri, "Playlists/Playlist A", "VLPL_A")),
            "vid_single" to listOf(SavedCopy(sharedUri, "Playlists/Playlist A", "VLPL_B")),
        )
        val protectedWhenDeletingA = Downloads.otherCollectionUris("VLPL_A", collections, saved, copies)
        assertTrue(sharedUri in protectedWhenDeletingA)
        assertTrue(Downloads.isUriSharedWithOtherVideoId("vid_single", sharedUri, copies, saved))

        // Legacy multi-copy: same videoId has separate files for Album and Playlist.
        // Deleting the playlist protects the album file while allowing the playlist's own file to be deleted.
        val albumUri = "content://media/external/audio/media/100"
        val playlistUri = "content://media/external/audio/media/101"
        val multiCollections = mapOf(
            "MPREb_1" to SavedCollection("MPREb_1", "Album", "", null, false, listOf("v1")),
            "VLPL_1" to SavedCollection("VLPL_1", "Gym", "", null, true, listOf("v1")),
        )
        val multiCopies = mapOf(
            "v1" to listOf(
                SavedCopy(albumUri, "Artist/Album", "MPREb_1"),
                SavedCopy(playlistUri, "Playlists/Gym", "VLPL_1"),
            ),
        )
        val protectedWhenDeletingGym = Downloads.otherCollectionUris(
            "VLPL_1",
            multiCollections,
            mapOf("v1" to albumUri),
            multiCopies,
        )
        assertTrue(albumUri in protectedWhenDeletingGym)
        assertFalse(playlistUri in protectedWhenDeletingGym)
    }
}
