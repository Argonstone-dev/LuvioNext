package com.argon.luvionxt

import com.argon.luvionxt.data.FastAudioTagReader
import com.argon.luvionxt.data.remote.RemoteArtwork
import com.argon.luvionxt.data.smb.SmbAuth
import com.argon.luvionxt.data.smb.SmbClient
import com.argon.luvionxt.data.smb.SmbConfig
import com.argon.luvionxt.data.smb.SmbConnection
import com.argon.luvionxt.data.smb.SmbRepository
import com.argon.luvionxt.data.smb.SmbTagCache
import com.argon.luvionxt.playback.SmbDataSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmbTest {

    @Test
    fun normalizesHost() {
        assertEquals("nas.local", SmbConfig.normalizeHost("nas.local"))
        assertEquals("nas.local", SmbConfig.normalizeHost("smb://nas.local/Music"))
        assertEquals("nas", SmbConfig.normalizeHost("\\\\NAS\\Music"))
        assertEquals("192.168.1.10", SmbConfig.normalizeHost("192.168.1.10:445"))
        assertEquals("", SmbConfig.normalizeHost("  "))
    }

    @Test
    fun splitsHostPort() {
        assertEquals("nas.local" to 445, SmbConfig.splitHostPort("nas.local"))
        assertEquals("nas.local" to 4445, SmbConfig.splitHostPort("nas.local:4445"))
        assertEquals("h" to 1445, SmbConfig.splitHostPort("smb://h:1445/x"))
        assertEquals("::1" to 1445, SmbConfig.splitHostPort("[::1]:1445"))
        assertEquals("::1" to 445, SmbConfig.splitHostPort("[::1]"))
        assertEquals("nas" to 445, SmbConfig.splitHostPort("nas:99999"))
        assertEquals("nas" to 445, SmbConfig.splitHostPort("nas:abc"))
    }

    @Test
    fun detectsConfiguration() {
        assertTrue(SmbConfig.isConfigured("nas.local", "Music"))
        assertFalse(SmbConfig.isConfigured("", "Music"))
        assertFalse(SmbConfig.isConfigured("nas.local", ""))
        assertFalse(SmbConfig.isConfigured("  ", "  "))
    }

    @Test
    fun detectsMediaFiles() {
        assertTrue(SmbConfig.isAudioFile("song.flac"))
        assertTrue(SmbConfig.isAudioFile("Song.MP3"))
        assertTrue(SmbConfig.isAudioFile("track.dsf"))
        assertTrue(SmbConfig.isAudioFile("track.dff"))
        assertTrue(SmbConfig.isAudioFile("track.wv"))
        assertTrue(SmbConfig.isAudioFile("track.ape"))
        assertTrue(SmbConfig.isAudioFile("track.alac"))
        assertTrue(SmbConfig.isAudioFile("track.oga"))
        assertFalse(SmbConfig.isAudioFile("cover.jpg"))
        assertTrue(SmbConfig.isImageFile("cover.jpg"))
        assertTrue(SmbConfig.isImageFile("folder.PNG"))
        assertFalse(SmbConfig.isImageFile("song.mp3"))
    }

    @Test
    fun buildsStableIdsAndUrls() {
        val song = SmbConfig.songFor("NAS.local", "Music", "Artist/Album/Artist - Title.flac", "Album")
        assertEquals("smb:nas.local/Music/Artist/Album/Artist - Title.flac", song.videoId)
        assertEquals("smb://nas.local/Music/Artist/Album/Artist - Title.flac", song.localUri)
        assertEquals("Title", song.title)
        assertEquals("Artist", song.artist)
        assertEquals("Album", song.albumName)
        assertTrue(SmbConfig.isSmbId(song.videoId))
        assertFalse(SmbConfig.isSmbId("abc123"))
    }

    @Test
    fun blankCredentialsLogInAsGuestNotAnonymous() {
        val guest = SmbConnection.authFor("", "")
        assertTrue(guest.isGuest)
        assertFalse(guest.isAnonymous)
        assertTrue(SmbConnection.authFor("  ", "").isGuest)
    }

    @Test
    fun credentialsLogInAsThemselves() {
        val user = SmbConnection.authFor("rairulyle", "secret")
        assertEquals("rairulyle", user.username)
        assertEquals("secret", String(user.password))
        assertEquals("", user.domain)
        assertFalse(user.isGuest)
        assertFalse(user.isAnonymous)
    }

    @Test
    fun relativePath_stripsHostAndShare() {
        assertEquals(
            "Album/song.mp3",
            SmbConfig.relativePath("smb://nas/Music/Album/song.mp3", "Music"),
        )
        // A URL baked under another share fails loudly instead of opening a
        // same-named stranger.
        assertNull(SmbConfig.relativePath("smb://nas/Other/song.mp3", "Music"))
        assertNull(SmbConfig.relativePath("smb://nas/Music", "Music"))
        assertNull(SmbConfig.relativePath("not a url", "Music"))
    }

    @Test
    fun dataSourceDisplayPath_matchesConfig() {
        SmbAuth.share = "Music"
        try {
            val ds = SmbDataSource()
            assertEquals("Album/song.mp3", ds.displayPath("smb://nas/Music/Album/song.mp3"))
            assertNull(ds.displayPath("smb://nas/Other/song.mp3"))
        } finally {
            SmbAuth.share = ""
        }
    }

    @Test
    fun artworkPrefersConventionalCovers() {
        assertEquals(
            "smb://nas/Music/Album/folder.png",
            RemoteArtwork.pick(
                listOf(
                    "smb://nas/Music/Album/IMG_1.jpg",
                    "smb://nas/Music/Album/folder.png",
                ),
            ),
        )
        assertNull(RemoteArtwork.pick(emptyList()))
    }

    @Test
    fun inferPathMetadata_parsesTrackNumbersAndFolderHierarchy() {
        val standard = SmbConfig.inferPathMetadata("Music/Radiohead/OK Computer/01 - Airbag.flac", "Music")
        assertEquals("Airbag", standard.title)
        assertEquals("Radiohead", standard.artist)
        assertEquals("Radiohead", standard.albumArtist)
        assertEquals("OK Computer", standard.albumName)
        assertEquals(1, standard.trackNumber)
        assertNull(standard.discNumber)

        val multiDisc = SmbConfig.inferPathMetadata("Pink Floyd/The Wall/Disc 2/03 Comfortably Numb.flac")
        assertEquals("Comfortably Numb", multiDisc.title)
        assertEquals("Pink Floyd", multiDisc.artist)
        assertEquals("Pink Floyd", multiDisc.albumArtist)
        assertEquals("The Wall", multiDisc.albumName)
        assertEquals(3, multiDisc.trackNumber)
        assertEquals(2, multiDisc.discNumber)

        val flatArtistTitle = SmbConfig.inferPathMetadata("02 - Daft Punk - Aerodynamic.flac")
        assertEquals("Aerodynamic", flatArtistTitle.title)
        assertEquals("Daft Punk", flatArtistTitle.artist)
        assertEquals(2, flatArtistTitle.trackNumber)
        assertNull(flatArtistTitle.albumName)

        // Song titles beginning with a number must not be misread as track numbers.
        val numberedTitle = SmbConfig.inferPathMetadata("Green Day/21st Century Breakdown/21 Guns.flac")
        assertEquals("21 Guns", numberedTitle.title)
        assertNull(numberedTitle.trackNumber)

        val singleDigitTitle = SmbConfig.inferPathMetadata("Ariana Grande/thank u, next/7 Rings.flac")
        assertEquals("7 Rings", singleDigitTitle.title)
        assertNull(singleDigitTitle.trackNumber)
    }

    @Test
    fun mergeSmbTags_prefersEmbeddedTagsAndFallsBackToPathMetadata() {
        val entry = SmbClient.Entry("Radiohead/OK Computer/01 - Airbag.flac", isDirectory = false, size = 35_000_000L, lastModifiedMs = 1_700_000_000L)
        val fast = FastAudioTagReader.FastTags(
            title = "Airbag (Remastered)",
            artist = "Radiohead",
            album = "OK Computer OKNOTOK",
            albumArtist = "Radiohead",
            durationMs = 284_000L,
            trackNumber = 1,
            discNumber = 1,
            sampleRateHz = 96_000,
            bitsPerSample = 24,
            channels = 2,
            genre = "Alternative Rock",
            year = 1997,
            replayGainTrackDb = -6.5f,
        )

        val enriched = SmbRepository.mergeSmbTags(
            host = "nas.local",
            share = "Music",
            basePath = "",
            entry = entry,
            coverUrl = "smb://nas.local/Music/Radiohead/OK Computer/cover.jpg",
            fastTags = fast,
        )
        assertEquals("Airbag (Remastered)", enriched.title)
        assertEquals("Radiohead", enriched.artist)
        assertEquals("Radiohead", enriched.localAlbumArtist)
        assertEquals("OK Computer OKNOTOK", enriched.albumName)
        assertEquals(1, enriched.trackNumber)
        assertEquals(1, enriched.localDiscNumber)
        assertEquals("4:44", enriched.durationText)
        assertEquals("Alternative Rock", enriched.localGenre)
        assertEquals(1997, enriched.localYear)
        assertTrue(enriched.sourceHiRes)
        assertEquals("FLAC", enriched.localFormat)
        assertEquals(96_000, enriched.localSampleRateHz)
        assertEquals(24, enriched.localBitsPerSample)
        assertEquals(-6.5f, enriched.localReplayGainTrackDb)

        // When header reading fails / returns null, path metadata still gives real artist + album + track #
        val fallback = SmbRepository.mergeSmbTags(
            host = "nas.local",
            share = "Music",
            basePath = "",
            entry = entry,
            coverUrl = null,
            fastTags = null,
        )
        assertEquals("Airbag", fallback.title)
        assertEquals("Radiohead", fallback.artist)
        assertEquals("Radiohead", fallback.localAlbumArtist)
        assertEquals("OK Computer", fallback.albumName)
        assertEquals(1, fallback.trackNumber)
    }

    @Test
    fun smbTagCache_streamsToDiskAndReloadsAfterTrimMemory() {
        val tempFile = java.io.File.createTempFile("smb_tag_cache_test", ".json")
        try {
            tempFile.delete()
            SmbTagCache.resetForTest(tempFile)
            val id = "smb:nas.local/Music/Radiohead/01 - Airbag.flac"
            val tags = FastAudioTagReader.FastTags(
                title = "Airbag",
                artist = "Radiohead",
                album = "OK Computer",
                albumArtist = "Radiohead",
                sampleRateHz = 96_000,
                bitsPerSample = 24,
            )
            SmbTagCache.put(id, size = 35_000_000L, lastModifiedMs = 1_700_000_000L, tags = tags)
            SmbTagCache.saveIfDirty()
            assertTrue(tempFile.isFile && tempFile.length() > 0L)

            // Releasing in-memory entries must still reload seamlessly from disk on next read.
            SmbTagCache.trimMemory()
            val reloaded = SmbTagCache.get(id, size = 35_000_000L, lastModifiedMs = 1_700_000_000L)
            assertEquals("Airbag", reloaded?.title)
            assertEquals("Radiohead", reloaded?.albumArtist)
            assertEquals(96_000, reloaded?.sampleRateHz)
            // Mismatched size or mtime misses cache.
            assertNull(SmbTagCache.get(id, size = 35_000_001L, lastModifiedMs = 1_700_000_000L))
            assertNull(SmbTagCache.get(id, size = 35_000_000L, lastModifiedMs = 1_700_000_001L))
        } finally {
            SmbTagCache.resetForTest(null)
            tempFile.delete()
        }
    }

    @Test
    fun fastAudioTagReader_doesNotOomOnMalformedFlacStreamInfoLength() {
        // "fLaC" + blockType=0 (STREAMINFO, isLast=true) + 24-bit length=0xFFFFFF (16 MiB)
        // followed by only 40 bytes of stream data.
        val malformed = ByteArray(48)
        malformed[0] = 'f'.code.toByte()
        malformed[1] = 'L'.code.toByte()
        malformed[2] = 'a'.code.toByte()
        malformed[3] = 'C'.code.toByte()
        malformed[4] = 0x80.toByte() // isLast=1, blockType=0 (STREAMINFO)
        malformed[5] = 0xFF.toByte()
        malformed[6] = 0xFF.toByte()
        malformed[7] = 0xFF.toByte()
        // Should return cleanly without allocating 16 MiB or throwing.
        val result = FastAudioTagReader.readStream(malformed.inputStream(), "flac")
        assertNull(result?.title)
    }
}
