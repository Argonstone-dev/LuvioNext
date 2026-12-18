package com.argon.luvionxt

import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.data.settings.SongSort
import com.argon.luvionxt.playback.contextEntryKey
import com.argon.luvionxt.ui.screens.matching
import com.argon.luvionxt.ui.screens.sortedForDetail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a tapped detail list may hand playback the page snapshot instead (#1141). */
class InPageOrderTest {

    private val page = List(5) { i ->
        Song(videoId = "track-$i", title = "Song $i", artist = "Artist", albumName = null, thumbnailUrl = null)
    }
    private val pageKeys = page.map { it.contextEntryKey() }
    private fun List<Song>.keys() = map { it.contextEntryKey() }

    @Test
    fun `the page as it came, or searched down, keeps its order`() {
        assertTrue(inPageOrder(page.sortedForDetail(SongSort.DEFAULT).keys(), pageKeys))
        assertTrue(inPageOrder(page.matching("Song 1").map { it.value }.keys(), pageKeys))
        assertTrue(inPageOrder(listOf(page[0], page[2], page[4]).keys(), pageKeys))
    }

    @Test
    fun `a sorted list does not`() {
        assertFalse(inPageOrder(page.sortedForDetail(SongSort.DATE_ADDED_ASC).keys(), pageKeys))
        assertFalse(inPageOrder(page.sortedForDetail(SongSort.TITLE_DESC).keys(), pageKeys))
    }

    @Test
    fun `a song the page doesn't have does not`() {
        assertFalse(inPageOrder(listOf("elsewhere"), pageKeys))
    }

    @Test
    fun `sortedForDetail orders by genre and date modified with blanks last`() {
        val tracks = listOf(
            Song(videoId = "1", title = "C", artist = "A", albumName = null, thumbnailUrl = null, localGenre = "Rock", localDateModifiedSeconds = 100L),
            Song(videoId = "2", title = "A", artist = "A", albumName = null, thumbnailUrl = null, localGenre = null, localDateModifiedSeconds = null),
            Song(videoId = "3", title = "B", artist = "A", albumName = null, thumbnailUrl = null, localGenre = "Jazz", localDateModifiedSeconds = 300L),
        )
        assertEquals(listOf("3", "1", "2"), tracks.sortedForDetail(SongSort.GENRE_ASC).map { it.videoId })
        assertEquals(listOf("1", "3", "2"), tracks.sortedForDetail(SongSort.GENRE_DESC).map { it.videoId })
        assertEquals(listOf("3", "1", "2"), tracks.sortedForDetail(SongSort.DATE_MODIFIED_DESC).map { it.videoId })
        assertEquals(listOf("1", "3", "2"), tracks.sortedForDetail(SongSort.DATE_MODIFIED_ASC).map { it.videoId })
    }

    @Test
    fun `detailSongSorts JSON persistence preserves commas and equals and reads legacy format`() {
        val original = mapOf(
            "local:group:artist:all:Tyler, The Creator" to SongSort.ALBUM_ASC,
            "local:group:album:all:Divide = Deluxe" to SongSort.DATE_MODIFIED_DESC,
            "VL123" to SongSort.GENRE_ASC,
        )
        val encoded = AppSettings.serializeDetailSongSorts(original)
        assertEquals(original, AppSettings.parseDetailSongSorts(encoded))

        val legacy = "local:group:album:all:AlbumA=TITLE_DESC,VL99=YEAR_ASC"
        assertEquals(
            mapOf(
                "local:group:album:all:AlbumA" to SongSort.TITLE_DESC,
                "VL99" to SongSort.YEAR_ASC,
            ),
            AppSettings.parseDetailSongSorts(legacy),
        )
    }
}
