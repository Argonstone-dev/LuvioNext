package com.argon.luvionxt.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MusicLinkTest {
    @Test
    fun parsesSongsPlaylistsAlbumsArtistsPodcastsAndSearch() {
        assertEquals(
            LinkRequest.Track("dQw4w9WgXcQ"),
            MusicLink.parseUrl("https://music.youtube.com/watch?v=dQw4w9WgXcQ&si=abc"),
        )
        assertEquals(
            LinkRequest.Track("dQw4w9WgXcQ"),
            MusicLink.parseUrl("https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RDAMVM123"),
        )
        assertEquals(
            LinkRequest.Track("dQw4w9WgXcQ"),
            MusicLink.parseUrl("https://youtu.be/dQw4w9WgXcQ?si=xyz"),
        )
        assertEquals(
            LinkRequest.Track("shortId123"),
            MusicLink.parseUrl("https://www.youtube.com/shorts/shortId123"),
        )
        assertEquals(
            LinkRequest.Page("VLPL123456"),
            MusicLink.parseUrl("https://music.youtube.com/playlist?list=PL123456"),
        )
        assertEquals(
            LinkRequest.Page("VLPL123456"),
            MusicLink.parseUrl("https://music.youtube.com/playlist?list=VLPL123456"),
        )
        assertEquals(
            LinkRequest.Page("VLOLAK5uy_album123"),
            MusicLink.parseUrl("https://music.youtube.com/playlist?list=OLAK5uy_album123"),
        )
        assertEquals(
            LinkRequest.Page("VLOLAK5uy_album123"),
            MusicLink.parseUrl("https://music.youtube.com/watch?list=OLAK5uy_album123"),
        )
        assertEquals(
            LinkRequest.Page("MPREb_release123"),
            MusicLink.parseUrl("https://music.youtube.com/browse/MPREb_release123"),
        )
        assertEquals(
            LinkRequest.Page("UCartist123"),
            MusicLink.parseUrl("https://music.youtube.com/channel/UCartist123"),
        )
        assertEquals(
            LinkRequest.Search("Radiohead", play = false),
            MusicLink.parseUrl("https://music.youtube.com/@Radiohead"),
        )
        assertEquals(
            LinkRequest.Page("MPSPP_pod123"),
            MusicLink.parseUrl("https://music.youtube.com/podcast/MPSPP_pod123"),
        )
        assertEquals(
            LinkRequest.Track("dQw4w9WgXcQ"),
            MusicLink.parseUrl("https://music.youtube.com/podcast/dQw4w9WgXcQ"),
        )
        assertEquals(
            LinkRequest.Search("Blinding Lights", play = false),
            MusicLink.parseUrl("https://music.youtube.com/search?q=Blinding+Lights"),
        )
        assertNull(MusicLink.parseUrl("https://open.spotify.com/track/123"))
    }

    @Test
    fun stripsTrailingPunctuationFromSharedMessages() {
        val extracted = MusicLink.firstUrl("Check this out: https://music.youtube.com/watch?v=abc123).")
        assertEquals("https://music.youtube.com/watch?v=abc123", extracted)
        assertEquals(LinkRequest.Track("abc123"), MusicLink.parseUrl(extracted!!))
    }
}
