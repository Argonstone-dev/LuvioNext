package com.argon.luvionxt

import com.argon.luvionxt.data.FastAudioTagReader
import com.argon.luvionxt.data.LocalGroups
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.settings.LocalMusicSort
import com.argon.luvionxt.data.settings.SongSort
import com.argon.luvionxt.data.sortedForAlbum
import com.argon.luvionxt.data.sortedForLibrary
import com.argon.luvionxt.data.useTrackTags
import com.argon.luvionxt.download.Mp4Tagger
import com.argon.luvionxt.ui.screens.sortedForDetail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LocalTrackNumberSortTest {

    private fun song(
        id: String,
        title: String,
        track: Int? = null,
        disc: Int? = null,
        album: String? = null,
        year: Int? = null,
        genre: String? = null,
        artist: String = "Artist",
    ) = Song(
        videoId = id,
        title = title,
        artist = artist,
        albumName = album,
        thumbnailUrl = null,
        trackNumber = track,
        localDiscNumber = disc,
        localYear = year,
        localGenre = genre,
    )

    @Test
    fun `TRACK_NUMBER_ASC sorts by disc then track with untagged last`() {
        val input = listOf(
            song("u1", "Alpha Untagged", track = null),
            song("d2t1", "Disc 2 Track 1", track = 1, disc = 2),
            song("d1t3", "Track 3", track = 3, disc = 1),
            song("d1t1", "Track 1", track = 1, disc = 1),
            song("d1t2", "Track 2", track = 2, disc = null),
        )
        val sorted = input.sortedForLibrary(LocalMusicSort.TRACK_NUMBER_ASC)
        assertEquals(listOf("d1t1", "d1t2", "d1t3", "d2t1", "u1"), sorted.map { it.videoId })
    }

    @Test
    fun `TRACK_NUMBER_DESC sorts by disc then track descending with untagged still last`() {
        val input = listOf(
            song("u1", "Alpha Untagged", track = null),
            song("d1t1", "Track 1", track = 1, disc = 1),
            song("d2t1", "Disc 2 Track 1", track = 1, disc = 2),
            song("d1t3", "Track 3", track = 3, disc = 1),
        )
        val sorted = input.sortedForLibrary(LocalMusicSort.TRACK_NUMBER_DESC)
        assertEquals(listOf("d2t1", "d1t3", "d1t1", "u1"), sorted.map { it.videoId })
    }

    @Test
    fun `YEAR, ARTIST, and GENRE sorts keep album tracks in disc and track number order`() {
        val input = listOf(
            song("t3", "Alpha Track 3", track = 3, disc = 1, album = "Hybrid Theory", year = 2000, genre = "Rock"),
            song("t1", "Zeta Track 1", track = 1, disc = 1, album = "Hybrid Theory", year = 2000, genre = "Rock"),
            song("t2", "Middle Track 2", track = 2, disc = 1, album = "Hybrid Theory", year = 2000, genre = "Rock"),
            song("newer", "Newer Album Track 1", track = 1, disc = 1, album = "Meteora", year = 2003, genre = "Rock"),
        )

        assertEquals(
            listOf("newer", "t1", "t2", "t3"),
            input.sortedForDetail(SongSort.YEAR_DESC).map { it.videoId },
        )
        assertEquals(
            listOf("t1", "t2", "t3", "newer"),
            input.sortedForDetail(SongSort.ARTIST_ASC).map { it.videoId },
        )
        assertEquals(
            listOf("t1", "t2", "t3", "newer"),
            input.sortedForDetail(SongSort.GENRE_ASC).map { it.videoId },
        )
        assertEquals(
            listOf("newer", "t1", "t2", "t3"),
            input.sortedForLibrary(LocalMusicSort.YEAR_DESC).map { it.videoId },
        )
        assertEquals(
            listOf("t1", "t2", "t3", "newer"),
            input.sortedForLibrary(LocalMusicSort.ARTIST_ASC).map { it.videoId },
        )
        assertEquals(
            listOf("t1", "t2", "t3", "newer"),
            input.sortedForLibrary(LocalMusicSort.GENRE_ASC).map { it.videoId },
        )
    }

    @Test
    fun `non-contiguous album track numbers stay sorted and useTrackTags tolerates album casing`() {
        val input = listOf(
            song("t9", "Nine", track = 9, disc = 1, album = "Brand New Eyes"),
            song("t1", "One", track = 1, disc = 1, album = "brand new eyes "),
            song("t8", "Eight", track = 8, disc = 1, album = "Brand New Eyes"),
            song("t4", "Four", track = 4, disc = 1, album = "BRAND NEW EYES"),
        )
        assertTrue(input.useTrackTags())
        val sorted = input.sortedForAlbum()
        assertEquals(listOf(1, 4, 8, 9), sorted.map { it.trackNumber })
    }

    @Test
    fun `sortedForAlbum places untagged rows after all discs`() {
        val input = listOf(
            song("untagged", "Bonus", track = null, disc = null, album = "Double"),
            song("d2t1", "Disc 2 Track 1", track = 1, disc = 2, album = "Double"),
            song("d1t5", "Disc 1 Track 5", track = 5, disc = 1, album = "Double"),
        )
        assertEquals(listOf("d1t5", "d2t1", "untagged"), input.sortedForAlbum().map { it.videoId })
    }

    @Test
    fun `Mp4Tagger replaceTags updates trkn and other tags in place without reverting on rescan`() {
        // Minimal valid MP4: ftyp + moov (containing an empty mvhd placeholder) + mdat
        fun box(type: String, payload: ByteArray): ByteArray {
            val out = ByteArray(8 + payload.size)
            val sz = out.size
            out[0] = ((sz ushr 24) and 0xFF).toByte()
            out[1] = ((sz ushr 16) and 0xFF).toByte()
            out[2] = ((sz ushr 8) and 0xFF).toByte()
            out[3] = (sz and 0xFF).toByte()
            type.toByteArray(Charsets.ISO_8859_1).copyInto(out, 4)
            payload.copyInto(out, 8)
            return out
        }

        val baseMp4 = box("ftyp", "M4A \u0000\u0000\u0000\u0000M4A ".toByteArray(Charsets.ISO_8859_1)) +
            box("moov", box("mvhd", ByteArray(32))) +
            box("mdat", byteArrayOf(1, 2, 3, 4))

        // First tag with cover + lyrics + track 1, then simulate an old duplicate-udta edit,
        // then apply replaceTags setting track 5, disc 2, albumArtist, genre, year.
        val withOldTags = Mp4Tagger.replaceTags(
            bytes = Mp4Tagger.tag(
                bytes = baseMp4,
                title = "Old Title",
                artist = "Old Artist",
                album = "Album",
                lyrics = "[00:01.00]Hello",
                cover = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()),
                coverIsPng = false,
            ),
            title = "Old Title",
            artist = "Old Artist",
            album = "Album",
            trackNumber = 1,
            discNumber = 1,
        )
        // Simulate legacy duplicate udta from older builds
        val doubleUdta = Mp4Tagger.tag(
            bytes = withOldTags,
            title = "Stale Duplicate",
            artist = "Old Artist",
            album = "Album",
            lyrics = null,
            cover = null,
            coverIsPng = false,
        )
        val updated = Mp4Tagger.replaceTags(
            bytes = doubleUdta,
            title = "Track Five",
            artist = "Paramore",
            album = "Brand New Eyes",
            albumArtist = "Paramore",
            trackNumber = 5,
            discNumber = 2,
            genre = "Rock",
            year = "2009",
        )

        val tmp = File.createTempFile("mp4-tag-test-", ".m4a")
        try {
            tmp.writeBytes(updated)
            val parsed = FastAudioTagReader.readFile(tmp)!!
            assertEquals("Track Five", parsed.title)
            assertEquals("Paramore", parsed.artist)
            assertEquals("Brand New Eyes", parsed.album)
            assertEquals("Paramore", parsed.albumArtist)
            assertEquals(5, parsed.trackNumber)
            assertEquals(2, parsed.discNumber)
            assertEquals("Rock", parsed.genre)
            assertEquals(2009, parsed.year)
            // Cover and lyrics must remain intact
            assertTrue(String(updated, Charsets.ISO_8859_1).contains("covr"))
            assertTrue(String(updated, Charsets.UTF_8).contains("[00:01.00]Hello"))
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `LocalGroups clearCaches evicts stale album track order after in-place tag edit`() {
        LocalGroups.clearCaches()
        val before = listOf(
            song("a", "Song A", track = 1, album = "Partial"),
            song("b", "Song B", track = 2, album = "Partial"),
        )
        val group = LocalGroups.albumsOf("local:all", before, emptyList()).single()
        assertEquals(listOf(1, 2), LocalGroups.songsOf(group.browseId, before).map { it.trackNumber })

        val after = listOf(
            song("a", "Song A", track = 5, album = "Partial"),
            song("b", "Song B", track = 2, album = "Partial"),
        )
        LocalGroups.clearCaches()
        val refreshed = LocalGroups.songsOf(group.browseId, after)
        assertEquals(listOf("b", "a"), refreshed.map { it.videoId })
        assertEquals(listOf(2, 5), refreshed.map { it.trackNumber })
    }

    @Test
    fun `Mp4Tagger replaceTagsOrNull returns null when moov box is missing`() {
        val malformed = byteArrayOf(0, 0, 0, 12, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(), 0, 0, 0, 0)
        val result = Mp4Tagger.replaceTagsOrNull(
            bytes = malformed,
            title = "Track Five",
            artist = "Artist",
            album = "Album",
            trackNumber = 5,
        )
        assertEquals(null, result)
    }
}
