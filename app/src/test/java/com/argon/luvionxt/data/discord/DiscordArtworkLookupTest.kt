package com.argon.luvionxt.data.discord

import com.argon.luvionxt.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DiscordArtworkLookupTest {

    @Before
    fun setUp() {
        DiscordArtworkLookup.trimMemory()
    }

    @Test
    fun sourceFromValue_defaultsToAutoForUnknownOrNull() {
        assertEquals(DiscordArtworkSource.AUTO, DiscordArtworkSource.fromValue(null))
        assertEquals(DiscordArtworkSource.AUTO, DiscordArtworkSource.fromValue(""))
        assertEquals(DiscordArtworkSource.AUTO, DiscordArtworkSource.fromValue("spotify"))
        assertEquals(DiscordArtworkSource.APPLE_MUSIC, DiscordArtworkSource.fromValue("apple_music"))
        assertEquals(DiscordArtworkSource.DEEZER, DiscordArtworkSource.fromValue("deezer"))
        assertEquals(DiscordArtworkSource.YOUTUBE_MUSIC, DiscordArtworkSource.fromValue("youtube_music"))
        assertEquals(DiscordArtworkSource.OFF, DiscordArtworkSource.fromValue("off"))
    }

    @Test
    fun cleanHelpers_stripFeaturedEditionsAndGenericPlaceholders() {
        assertEquals("Daft Punk", DiscordArtworkLookup.cleanArtist("Daft Punk feat. Pharrell Williams"))
        assertEquals("Daft Punk", DiscordArtworkLookup.cleanArtist("Daft Punk; Pharrell Williams"))
        assertEquals("AC/DC", DiscordArtworkLookup.cleanArtist("AC/DC"))
        assertEquals("Simon & Garfunkel", DiscordArtworkLookup.cleanArtist("Simon & Garfunkel"))
        assertEquals("Tyler, The Creator", DiscordArtworkLookup.cleanArtist("Tyler, The Creator"))
        assertEquals("", DiscordArtworkLookup.cleanArtist("Unknown Artist"))
        assertEquals("", DiscordArtworkLookup.cleanArtist("<unknown>"))

        assertEquals("Random Access Memories", DiscordArtworkLookup.cleanAlbum("Random Access Memories (Deluxe Edition)"))
        assertEquals("With or Without You", DiscordArtworkLookup.cleanTitle("With or Without You"))
        assertEquals("Song (With Strings)", DiscordArtworkLookup.cleanTitle("Song (With Strings)"))
        assertEquals("", DiscordArtworkLookup.cleanAlbum("Unknown Album"))
        assertEquals("", DiscordArtworkLookup.cleanAlbum("Downloads"))
    }

    @Test
    fun matchesCandidate_rejectsSubstringFalsePositivesAndBlankArtistMismatches() {
        assertFalse(
            DiscordArtworkLookup.matchesCandidate(
                candArtist = "Heart",
                candAlbum = "Dreamboat Annie",
                candTrack = "",
                targetArtist = "Art",
                targetAlbum = "Dreamboat Annie",
                targetTitle = "",
            ),
        )
        assertFalse(
            DiscordArtworkLookup.matchesCandidate(
                candArtist = "Queen",
                candAlbum = "Hits",
                candTrack = "",
                targetArtist = "Queen",
                targetAlbum = "Greatest Hits",
                targetTitle = "",
            ),
        )
        assertFalse(
            DiscordArtworkLookup.matchesCandidate(
                candArtist = "Random Artist",
                candAlbum = "Different Album",
                candTrack = "",
                targetArtist = "",
                targetAlbum = "Random Access Memories",
                targetTitle = "",
            ),
        )
    }

    @Test
    fun clearTransientBackoff_clearsBackoffWithoutDroppingHits() {
        val key = DiscordArtworkLookup.cacheKey(
            DiscordArtworkSource.AUTO,
            "Daft Punk",
            "Random Access Memories",
            "Get Lucky",
        )
        DiscordArtworkLookup.putCacheForTest(key, "https://example.com/art.jpg")
        DiscordArtworkLookup.setBackoffForTest("other", System.currentTimeMillis() + 30_000L)
        assertTrue(DiscordArtworkLookup.hasBackoffForTest("other"))

        DiscordArtworkLookup.clearTransientBackoff()
        assertFalse(DiscordArtworkLookup.hasBackoffForTest("other"))
        assertEquals("https://example.com/art.jpg", DiscordArtworkLookup.getCacheForTest(key))
    }

    @Test
    fun matchesCandidate_acceptsMatchingAlbumAndRejectsWrongArtistOrAlbum() {
        assertTrue(
            DiscordArtworkLookup.matchesCandidate(
                candArtist = "Daft Punk",
                candAlbum = "Random Access Memories (10th Anniversary Edition)",
                candTrack = "",
                targetArtist = "Daft Punk",
                targetAlbum = "Random Access Memories",
                targetTitle = "Get Lucky",
            ),
        )
        assertFalse(
            DiscordArtworkLookup.matchesCandidate(
                candArtist = "Completely Different Band",
                candAlbum = "Random Access Memories",
                candTrack = "",
                targetArtist = "Daft Punk",
                targetAlbum = "Random Access Memories",
                targetTitle = "Get Lucky",
            ),
        )
        assertFalse(
            DiscordArtworkLookup.matchesCandidate(
                candArtist = "Daft Punk",
                candAlbum = "Homework",
                candTrack = "Around the World",
                targetArtist = "Daft Punk",
                targetAlbum = "Random Access Memories",
                targetTitle = "Get Lucky",
            ),
        )
    }

    @Test
    fun isSafeHttpsUrl_rejectsNonHttpsAndJsonUnsafeCharacters() {
        assertTrue(DiscordArtworkLookup.isSafeHttpsUrl("https://is1-ssl.mzstatic.com/image/thumb/500x500bb.jpg"))
        assertFalse(DiscordArtworkLookup.isSafeHttpsUrl("http://example.com/cover.jpg"))
        assertFalse(DiscordArtworkLookup.isSafeHttpsUrl("content://media/external/audio/albumart/1"))
        assertFalse(DiscordArtworkLookup.isSafeHttpsUrl("https://example.com/a\"b.jpg"))
        assertFalse(DiscordArtworkLookup.isSafeHttpsUrl("https://example.com/a\\b.jpg"))
    }

    @Test
    fun trimMemory_clearsCachedArtworkEntries() {
        val key = DiscordArtworkLookup.cacheKey(
            DiscordArtworkSource.AUTO,
            "Daft Punk",
            "Random Access Memories",
            "Get Lucky",
        )
        DiscordArtworkLookup.putCacheForTest(key, "https://example.com/art.jpg")
        assertEquals("https://example.com/art.jpg", DiscordArtworkLookup.getCacheForTest(key))

        DiscordArtworkLookup.trimMemory()
        assertNull(DiscordArtworkLookup.getCacheForTest(key))
    }

    @Test
    fun watchUrl_onlyReturnsUrlForValidYouTubeVideoIds() {
        val ytSong = Song(videoId = "dQw4w9WgXcQ", title = "Song", artist = "Artist", thumbnailUrl = null)
        val localSong = Song(videoId = "content://media/external/audio/media/42", title = "Local", artist = "Artist", thumbnailUrl = null)
        val smbSong = Song(videoId = "smb:nas/music/track.flac", title = "SMB", artist = "Artist", thumbnailUrl = null)
        val webDavSong = Song(videoId = "webdav:https://nas/track.flac", title = "WebDAV", artist = "Artist", thumbnailUrl = null)

        assertEquals("https://music.youtube.com/watch?v=dQw4w9WgXcQ", DiscordRPC.watchUrl(ytSong))
        assertNull(DiscordRPC.watchUrl(localSong))
        assertNull(DiscordRPC.watchUrl(smbSong))
        assertNull(DiscordRPC.watchUrl(webDavSong))
    }
}
