package com.argon.luvionxt.playback.queue

import com.argon.luvionxt.data.LocalGroups
import com.argon.luvionxt.data.model.HomeShelf
import com.argon.luvionxt.data.model.ShelfItem
import com.argon.luvionxt.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NextAlbumContinuationTest {

    private fun song(id: String, album: String) = Song(
        videoId = id,
        title = "Track $id",
        artist = "Artist",
        albumName = album,
        thumbnailUrl = null,
        fromAutoplay = false,
    )

    @Test
    fun isAlbumBrowseIdMatchesLocalAndOnlineAlbumsOnly() {
        val localAlbumId = LocalGroups.albumsOf("local:all", listOf(song("1", "Album A")), emptyList())
            .single().browseId
        val localArtistId = LocalGroups.artistsOf("local:all", listOf(song("1", "Album A")))
            .single().browseId

        assertTrue(isAlbumBrowseId(localAlbumId))
        assertTrue(isAlbumBrowseId("MPREb_abc123"))
        assertTrue(isAlbumBrowseId("OLAK5uy_xyz789"))
        assertFalse(isAlbumBrowseId(localArtistId))
        assertFalse(isAlbumBrowseId("VLPL12345"))
        assertFalse(isAlbumBrowseId("local:all"))
        assertFalse(isAlbumBrowseId(null))
    }

    @Test
    fun pickNextLocalAlbumAdvancesInOrderAndStopsWithoutLooping() {
        val albums = LocalGroups.albumsOf(
            "local:all",
            listOf(
                song("1", "Album A"),
                song("2", "Album B"),
                song("3", "Album C"),
            ),
            emptyList(),
        ).sortedBy { it.title }

        val first = albums[0]
        val second = albums[1]
        val third = albums[2]

        val next1 = pickNextLocalAlbum(first.browseId, albums, setOf(first.browseId))
        assertEquals(second.browseId, next1?.browseId)

        val next2 = pickNextLocalAlbum(second.browseId, albums, setOf(first.browseId, second.browseId))
        assertEquals(third.browseId, next2?.browseId)

        // At the end of the album list, stops cleanly (returns null) instead of looping.
        val next3 = pickNextLocalAlbum(
            third.browseId,
            albums,
            setOf(first.browseId, second.browseId, third.browseId),
        )
        assertNull(next3)
    }

    @Test
    fun pickNextOnlineAlbumFollowsArtistDiscographyAndSkipsVisited() {
        val a1 = ShelfItem("Album 1", "2020", null, null, "MPREb_1")
        val a2 = ShelfItem("Album 2", "2022", null, null, "MPREb_2")
        val a3 = ShelfItem("Album 3", "2024", null, null, "MPREb_3")
        val playlist = ShelfItem("Best Of", "Playlist", null, null, "VLPL_999")
        val sections = listOf(
            HomeShelf("Albums", listOf(a1, a2, a3)),
            HomeShelf("Playlists", listOf(playlist)),
        )

        val next1 = pickNextOnlineAlbum("MPREb_1", "Album 1", sections, setOf("MPREb_1"))
        assertEquals("MPREb_2", next1?.browseId)

        val next2 = pickNextOnlineAlbum("MPREb_2", "Album 2", sections, setOf("MPREb_1", "MPREb_2"))
        assertEquals("MPREb_3", next2?.browseId)

        val exhausted = pickNextOnlineAlbum(
            "MPREb_3",
            "Album 3",
            sections,
            setOf("MPREb_1", "MPREb_2", "MPREb_3"),
        )
        assertNull(exhausted)

        // Reaching the end of the artist's albums must not wrap back to an earlier unvisited album.
        val noWrap = pickNextOnlineAlbum("MPREb_3", "Album 3", sections, setOf("MPREb_3"))
        assertNull(noWrap)

        // Title-only match fallback when browseId differs (e.g. OLAK vs MPREb).
        val titleMatch = pickNextOnlineAlbum("OLAK5uy_alt", "album 1", sections, setOf("OLAK5uy_alt"))
        assertEquals("MPREb_2", titleMatch?.browseId)
    }

    @Test
    fun isAlbumBrowseIdMatchesDownloadsFolderAlbums() {
        val dlAlbum = LocalGroups.albumsOf("local:downloads", listOf(song("1", "DL Album")), emptyList())
            .single().browseId
        assertTrue(isAlbumBrowseId(dlAlbum))
    }

    @Test
    fun shouldApplyNextAlbumResultAllowsTrackAdvanceWithinSameAlbumButRejectsDifferentAlbum() {
        // Advancing from track N-1 to track N of the same album keeps activeAlbumNow == startedAlbumId.
        assertTrue(
            shouldApplyNextAlbumResult(
                enabled = true,
                repeatMode = androidx.media3.common.Player.REPEAT_MODE_OFF,
                inParty = false,
                contextMatches = true,
                radioMatches = true,
                activeAlbumNow = "MPREb_1",
                startedAlbumId = "MPREb_1",
            ),
        )
        // Switching to a different album or changing repeat mode discards the stale result.
        assertFalse(
            shouldApplyNextAlbumResult(
                enabled = true,
                repeatMode = androidx.media3.common.Player.REPEAT_MODE_OFF,
                inParty = false,
                contextMatches = true,
                radioMatches = true,
                activeAlbumNow = "MPREb_2",
                startedAlbumId = "MPREb_1",
            ),
        )
        assertFalse(
            shouldApplyNextAlbumResult(
                enabled = true,
                repeatMode = androidx.media3.common.Player.REPEAT_MODE_ALL,
                inParty = false,
                contextMatches = true,
                radioMatches = true,
                activeAlbumNow = "MPREb_1",
                startedAlbumId = "MPREb_1",
            ),
        )
    }
}
