package com.argon.luvionxt

import com.argon.luvionxt.data.FastAudioTagReader
import com.argon.luvionxt.data.LocalGroups
import com.argon.luvionxt.data.LocalMediaRepository
import com.argon.luvionxt.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalMediaTagEnrichmentTest {

    private fun baseSong(
        id: String,
        title: String,
        artist: String,
        album: String?,
        albumArtist: String?,
        track: Int? = null,
        disc: Int? = null,
        path: String = "/storage/emulated/0/Music/Album/$id.flac",
    ) = Song(
        videoId = "local:$id",
        title = title,
        artist = artist,
        thumbnailUrl = null,
        albumName = album,
        localAlbumArtist = albumArtist,
        trackNumber = track,
        localDiscNumber = disc,
        localUri = "content://media/external/audio/media/$id",
        localPath = path,
    )

    @Test
    fun mergeMediaStoreFastTags_prefersEmbeddedTagsOverStaleMediaStore() {
        val stale = baseSong(
            id = "1",
            title = "01_stale_filename",
            artist = "Featured Artist",
            album = "Album (Wrong)",
            albumArtist = null,
            track = 99,
            disc = 1,
        )
        val fast = FastAudioTagReader.FastTags(
            title = "Real Track Title.flac",
            artist = "Primary Artist feat. Guest",
            album = "Real Album",
            albumArtist = "Primary Artist",
            trackNumber = 3,
            discNumber = 2,
            genre = "Indie Rock",
            year = 2024,
            sampleRateHz = 96_000,
            bitsPerSample = 24,
            channels = 2,
        )

        val merged = LocalMediaRepository.mergeMediaStoreFastTags(stale, fast, "FLAC", 42_000_000L)

        assertEquals("Real Track Title", merged.title)
        assertEquals("Primary Artist feat. Guest", merged.artist)
        assertEquals("Real Album", merged.albumName)
        assertEquals("Primary Artist", merged.localAlbumArtist)
        assertEquals(3, merged.trackNumber)
        assertEquals(2, merged.localDiscNumber)
        assertEquals("Indie Rock", merged.localGenre)
        assertEquals(2024, merged.localYear)
        assertTrue(merged.sourceHiRes)
        assertEquals("FLAC", merged.localFormat)
        assertEquals(42_000_000L, merged.localFileSizeBytes)
    }

    @Test
    fun mergeMediaStoreFastTags_fallsBackToMediaStoreWhenFastNullOrBlank() {
        val original = baseSong(
            id = "2",
            title = "MediaStore Title",
            artist = "MediaStore Artist",
            album = "MediaStore Album",
            albumArtist = "MediaStore Album Artist",
            track = 5,
            disc = 1,
        )
        val blankFast = FastAudioTagReader.FastTags(
            title = "   ",
            artist = "<unknown>",
            album = "",
            albumArtist = "null",
            trackNumber = 0,
            discNumber = -1,
            genre = "  ",
            year = 0,
        )

        val fromNull = LocalMediaRepository.mergeMediaStoreFastTags(original, null, "FLAC", 10_000L)
        val fromBlank = LocalMediaRepository.mergeMediaStoreFastTags(original, blankFast, "FLAC", 10_000L)

        for (merged in listOf(fromNull, fromBlank)) {
            assertEquals("MediaStore Title", merged.title)
            assertEquals("MediaStore Artist", merged.artist)
            assertEquals("MediaStore Album", merged.albumName)
            assertEquals("MediaStore Album Artist", merged.localAlbumArtist)
            assertEquals(5, merged.trackNumber)
            assertEquals(1, merged.localDiscNumber)
            assertNull(merged.localGenre)
            assertNull(merged.localYear)
        }
    }

    @Test
    fun mergeMediaStoreFastTags_reunitesSingleSplitTrackIntoAlbum() {
        val track1 = baseSong(
            id = "10",
            title = "Opening",
            artist = "Band",
            album = "Shared Album",
            albumArtist = "Band",
            track = 1,
        )
        // MediaStore wrote the track artist into ALBUM_ARTIST on track 2,
        // which splits track 2 into a separate album group from track 1.
        val splitTrack2 = baseSong(
            id = "11",
            title = "Collab Song",
            artist = "Band & Guest",
            album = "Shared Album",
            albumArtist = "Band & Guest",
            track = 2,
        )
        assertEquals(2, LocalGroups.albumsOf("local:all", listOf(track1, splitTrack2), emptyList()).size)

        val enrichedTrack2 = LocalMediaRepository.mergeMediaStoreFastTags(
            song = splitTrack2,
            fast = FastAudioTagReader.FastTags(
                album = "Shared Album",
                albumArtist = "Band",
            ),
            formatLabel = "FLAC",
            sizeBytes = 25_000_000L,
        )

        val albums = LocalGroups.albumsOf("local:all", listOf(track1, enrichedTrack2), emptyList())
        assertEquals(1, albums.size)
        assertEquals(2, albums.single().songs.size)
    }
}
