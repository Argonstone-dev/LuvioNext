package com.argon.luvionxt.data

import com.argon.luvionxt.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistFileParserTest {

    private fun song(id: String, title: String, artist: String, path: String) = Song(
        videoId = id,
        title = title,
        artist = artist,
        thumbnailUrl = null,
        localUri = "content://media/external/audio/media/$id",
        localPath = path,
    )

    private val library = listOf(
        song("local:1", "Midnight City", "M83", "/storage/emulated/0/Music/M83/01 Midnight City.flac"),
        song("local:2", "Intro", "The xx", "/storage/emulated/0/Music/The xx/01 Intro.mp3"),
        song("local:album", "Full Album Image", "Pink Floyd", "/storage/emulated/0/Music/Pink Floyd/DSOTM.flac"),
    )

    @Test
    fun parsesM3u8WithBomWindowsSlashesAndFileUri() {
        val text = "\uFEFF#EXTM3U\n" +
            "#PLAYLIST:Night Drive\n" +
            "#EXTINF:243,M83 - Midnight City\n" +
            "file:///Music/M83/01%20Midnight%20City.flac\n" +
            "#EXTINF:127,The xx - Intro\n" +
            "D:\\Audio\\The xx\\01 Intro.mp3\n"
        val parsed = PlaylistFileParser.parse(text, "night.m3u8")
        assertEquals("Night Drive", parsed.title)
        assertEquals(2, parsed.entries.size)

        val matched = PlaylistFileParser.matchAgainstLibrary(parsed, library, "night.m3u8")
        assertEquals("Night Drive", matched.title)
        assertEquals(listOf("local:1", "local:2"), matched.matched.map { it.videoId })
    }

    @Test
    fun parsesPlsEntriesInNumericOrder() {
        val text = """
            [playlist]
            PlaylistName=Favorites
            File2=01 Intro.mp3
            Title2=The xx - Intro
            File1=01 Midnight City.flac
            Title1=M83 - Midnight City
            NumberOfEntries=2
        """.trimIndent()
        val parsed = PlaylistFileParser.parse(text, "favs.pls")
        assertEquals("Favorites", parsed.title)
        assertEquals(listOf("01 Midnight City.flac", "01 Intro.mp3"), parsed.entries.map { it.location })
        val matched = PlaylistFileParser.matchAgainstLibrary(parsed, library, "favs.pls")
        assertEquals(listOf("local:1", "local:2"), matched.matched.map { it.videoId })
    }

    @Test
    fun parsesXspfAndWpl() {
        val xspf = """
            <?xml version="1.0" encoding="UTF-8"?>
            <playlist><title>Chill &amp; Focus</title>
            <trackList>
              <track><location>file:///Music/M83/01%20Midnight%20City.flac</location><title>Midnight City</title><creator>M83</creator></track>
            </trackList></playlist>
        """.trimIndent()
        val xspfParsed = PlaylistFileParser.parse(xspf, "chill.xspf")
        assertEquals("Chill & Focus", xspfParsed.title)
        assertEquals(1, PlaylistFileParser.matchAgainstLibrary(xspfParsed, library, "chill.xspf").matched.size)

        val wpl = """
            <smil><head><title>Windows Mix</title></head><body><seq>
              <media src="..\The xx\01 Intro.mp3"/>
            </seq></body></smil>
        """.trimIndent()
        val wplParsed = PlaylistFileParser.parse(wpl, "mix.wpl")
        assertEquals("Windows Mix", wplParsed.title)
        assertEquals(listOf("local:2"), PlaylistFileParser.matchAgainstLibrary(wplParsed, library, "mix.wpl").matched.map { it.videoId })
    }

    @Test
    fun parsesSingleFileCueWithUniqueIdsAndClipTimestamps() {
        val cue = """
            PERFORMER "Pink Floyd"
            TITLE "Dark Side of the Moon"
            FILE "DSOTM.flac" WAVE
              TRACK 01 AUDIO
                TITLE "Speak to Me"
                INDEX 01 00:00:00
              TRACK 02 AUDIO
                TITLE "Breathe"
                INDEX 01 01:07:37
              TRACK 03 AUDIO
                TITLE "On the Run"
                INDEX 01 03:56:00
        """.trimIndent()
        val parsed = PlaylistFileParser.parse(cue, "dsotm.cue")
        assertEquals("Dark Side of the Moon", parsed.title)
        assertEquals(3, parsed.entries.size)

        val matched = PlaylistFileParser.matchAgainstLibrary(parsed, library, "dsotm.cue")
        assertEquals(3, matched.matched.size)
        // Unique Song videoIds so LazyColumn keys never collide.
        assertEquals(3, matched.matched.map { it.videoId }.distinct().size)
        assertEquals("Speak to Me", matched.matched[0].title)
        assertEquals(0L, matched.matched[0].clipStartMs)
        assertEquals(67_493L, matched.matched[0].clipEndMs)
        assertEquals("Breathe", matched.matched[1].title)
        assertEquals(67_493L, matched.matched[1].clipStartMs)
        assertEquals(236_000L, matched.matched[1].clipEndMs)
        assertEquals("On the Run", matched.matched[2].title)
        assertEquals(236_000L, matched.matched[2].clipStartMs)
        assertNull(matched.matched[2].clipEndMs)
        assertTrue(matched.matched.all { it.localPath == "/storage/emulated/0/Music/Pink Floyd/DSOTM.flac" })

        // Saving through OfflinePlaylists must keep all 3 cue tracks and preserve clip bounds.
        val stored = OfflinePlaylists.distinctPlaylistSongs(matched.matched)
        assertEquals(3, stored.size)
        assertEquals(67_493L, stored[1].clipStartMs)
        assertEquals(236_000L, stored[1].clipEndMs)
    }

    @Test
    fun `expandLibraryWithCueSheets splits multi-side FLAC album with metadata, last-track durations, and no duplicates`() {
        val dir = "/storage/emulated/0/Music/Bohemian Rhapsody"
        val sideA = Song(
            videoId = "local:sideA",
            title = "SideA",
            artist = "Unknown Artist",
            thumbnailUrl = "localcover:r3:sideA",
            durationText = "10:00",
            localUri = "content://media/external/audio/media/101",
            localPath = "$dir/SideA.flac",
            sourceQuality = "192 kHz / 24-bit FLAC",
            sourceHiRes = true,
        )
        val sideB = Song(
            videoId = "local:sideB",
            title = "SideB",
            artist = "Unknown Artist",
            thumbnailUrl = "localcover:r3:sideB",
            durationText = "8:30",
            localUri = "content://media/external/audio/media/102",
            localPath = "$dir/SideB.flac",
            sourceQuality = "192 kHz / 24-bit FLAC",
            sourceHiRes = true,
        )
        val unrelated = Song(
            videoId = "local:other",
            title = "Normal Track",
            artist = "Other Artist",
            thumbnailUrl = null,
            durationText = "3:30",
            localUri = "content://media/external/audio/media/200",
            localPath = "/storage/emulated/0/Music/Other/Track.flac",
        )
        val cue = """
            REM GENRE Rock
            REM DATE 2018
            PERFORMER "Queen"
            TITLE "Bohemian Rhapsody (OST)"
            FILE "SIDEA.WAV" WAVE
              TRACK 01 AUDIO
                TITLE "20th Century Fox Fanfare"
                PERFORMER "Brian May"
                INDEX 01 00:00:00
              TRACK 02 AUDIO
                TITLE "Somebody to Love"
                INDEX 01 00:25:00
            FILE "SideB.flac" WAVE
              TRACK 03 AUDIO
                TITLE "Doing All Right"
                PERFORMER "Smile"
                INDEX 01 00:00:00
              TRACK 04 AUDIO
                TITLE "Keep Yourself Alive"
                INDEX 01 03:20:00
        """.trimIndent()

        // Include a duplicate .cue in the same folder to confirm tracks never double.
        val expanded = PlaylistFileParser.expandLibraryWithCueSheets(
            library = listOf(sideA, sideB, unrelated),
            cueSheets = listOf(
                PlaylistFileParser.CueSheetSource("album.cue", dir, cue),
                PlaylistFileParser.CueSheetSource("copy.cue", dir, cue),
            ),
        )
        assertEquals(5, expanded.size)
        // First 4 are the split tracks replacing SideA + SideB; 5th is the untouched unrelated song.
        assertEquals("20th Century Fox Fanfare", expanded[0].title)
        assertEquals("Brian May", expanded[0].artist)
        assertEquals("Bohemian Rhapsody (OST)", expanded[0].albumName)
        assertEquals("Queen", expanded[0].localAlbumArtist)
        assertEquals(2018, expanded[0].localYear)
        assertEquals("Rock", expanded[0].localGenre)
        assertEquals("0:25", expanded[0].durationText)
        assertEquals(0L, expanded[0].clipStartMs)
        assertEquals(25_000L, expanded[0].clipEndMs)
        assertTrue(expanded[0].sourceHiRes)

        // Last track on SideA calculates exact remaining duration (10:00 - 0:25 = 9:35).
        assertEquals("Somebody to Love", expanded[1].title)
        assertEquals("Queen", expanded[1].artist)
        assertEquals("9:35", expanded[1].durationText)
        assertEquals(25_000L, expanded[1].clipStartMs)
        assertNull(expanded[1].clipEndMs)

        // SideB tracks resolve cleanly too, with last track duration = 8:30 - 3:20 = 5:10.
        assertEquals("Doing All Right", expanded[2].title)
        assertEquals("Smile", expanded[2].artist)
        assertEquals("3:20", expanded[2].durationText)
        assertEquals("Keep Yourself Alive", expanded[3].title)
        assertEquals("5:10", expanded[3].durationText)

        // Unrelated track remains untouched.
        assertEquals("local:other", expanded[4].videoId)
    }

    @Test
    fun `expandLibraryWithCueSheets leaves 1-track-per-file EAC rips untouched`() {
        val dir = "/storage/emulated/0/Music/EACAlbum"
        val t1 = song("local:1", "Track One", "Band", "$dir/01.flac")
        val t2 = song("local:2", "Track Two", "Band", "$dir/02.flac")
        val library = listOf(t1, t2)
        val eacCue = """
            TITLE "Album"
            FILE "01.flac" WAVE
              TRACK 01 AUDIO
                TITLE "Track One"
                INDEX 01 00:00:00
            FILE "02.flac" WAVE
              TRACK 02 AUDIO
                TITLE "Track Two"
                INDEX 01 00:00:00
        """.trimIndent()
        val result = PlaylistFileParser.expandLibraryWithCueSheets(
            library = library,
            cueSheets = listOf(PlaylistFileParser.CueSheetSource("Album.cue", dir, eacCue)),
        )
        assertTrue(result === library)
    }

    @Test
    fun `decodePlaylistBytes handles UTF-8, Shift_JIS, GB18030, EUC-KR, Windows-1251, and Windows-1252`() {
        val sjisText = "TITLE \"夜に駆ける\""
        val sjisBytes = sjisText.toByteArray(java.nio.charset.Charset.forName("Shift_JIS"))
        assertEquals(sjisText, PlaylistFileParser.decodePlaylistBytes(sjisBytes))

        val gbkText = "TITLE \"青花瓷\""
        val gbkBytes = gbkText.toByteArray(java.nio.charset.Charset.forName("GB18030"))
        assertEquals(gbkText, PlaylistFileParser.decodePlaylistBytes(gbkBytes))

        val krText = "TITLE \"밤편지\""
        val krBytes = krText.toByteArray(java.nio.charset.Charset.forName("EUC-KR"))
        assertEquals(krText, PlaylistFileParser.decodePlaylistBytes(krBytes))

        val ruText = "TITLE \"Привет мир\""
        val ruBytes = ruText.toByteArray(java.nio.charset.Charset.forName("windows-1251"))
        assertEquals(ruText, PlaylistFileParser.decodePlaylistBytes(ruBytes))

        val latinText = "Über Café.flac"
        val latinBytes = latinText.toByteArray(java.nio.charset.Charset.forName("windows-1252"))
        assertEquals(latinText, PlaylistFileParser.decodePlaylistBytes(latinBytes))
    }

    @Test
    fun `matchAgainstLibrary skips split cue tracks for path matching and never nests cue ids`() {
        val dir = "/storage/emulated/0/Music/Queen"
        val splitTrack1 = song("local:sideA#cue:1", "Fanfare", "Brian May", "$dir/SideA.flac").copy(
            durationText = "0:25",
            clipStartMs = 0L,
            clipEndMs = 25_000L,
        )
        val rawSideA = song("local:sideA", "SideA", "Unknown Artist", "$dir/SideA.flac").copy(
            durationText = "10:00",
        )
        val m3u = PlaylistFileParser.parse("#EXTM3U\nSideA.flac\n", "album.m3u")
        val m3uResult = PlaylistFileParser.matchAgainstLibrary(m3u, listOf(splitTrack1, rawSideA), "album.m3u")
        assertEquals(listOf("local:sideA"), m3uResult.matched.map { it.videoId })

        val cue = PlaylistFileParser.parse(
            """
                FILE "SideA.flac" WAVE
                  TRACK 01 AUDIO
                    TITLE "Fanfare"
                    INDEX 01 00:00:00
                  TRACK 02 AUDIO
                    TITLE "Somebody"
                    INDEX 01 00:25:00
            """.trimIndent(),
            "album.cue",
        )
        val cueOnlySplit = PlaylistFileParser.matchAgainstLibrary(cue, listOf(splitTrack1), "album.cue")
        assertEquals(0, cueOnlySplit.matched.size)
        val cueWithRaw = PlaylistFileParser.matchAgainstLibrary(cue, listOf(splitTrack1, rawSideA), "album.cue")
        assertEquals(listOf("local:sideA#cue:1", "local:sideA#cue:2"), cueWithRaw.matched.map { it.videoId })
        assertEquals("9:35", cueWithRaw.matched[1].durationText)
    }

    @Test
    fun `eac gaps-appended cue assigns track to following file`() {
        val cue = """
            TITLE "Album"
            FILE "01.flac" WAVE
              TRACK 01 AUDIO
                TITLE "First"
                INDEX 01 00:00:00
              TRACK 02 AUDIO
                TITLE "Second"
                INDEX 00 03:10:00
            FILE "02.flac" WAVE
                INDEX 01 00:00:00
        """.trimIndent()
        val parsed = PlaylistFileParser.parse(cue, "eac.cue")
        assertEquals(2, parsed.entries.size)
        assertEquals("01.flac", parsed.entries[0].location)
        assertEquals("02.flac", parsed.entries[1].location)
        assertNull(parsed.entries[0].clipStartMs)
        assertNull(parsed.entries[1].clipStartMs)
    }

    @Test
    fun `ambiguous filename and mismatched artist are not mis-matched`() {
        val lib = listOf(
            song("a", "Intro", "Artist A", "/Music/AlbumA/01.flac"),
            song("b", "Intro", "Artist B", "/Music/AlbumB/01.flac"),
        )
        val m3u = """
            #EXTM3U
            #EXTINF:60,Artist C - Intro
            01.flac
        """.trimIndent()
        val parsed = PlaylistFileParser.parse(m3u, "test.m3u")
        val result = PlaylistFileParser.matchAgainstLibrary(parsed, lib, "test.m3u")
        assertEquals(0, result.matched.size)
    }

    @Test
    fun `colliding two-segment disc paths resolve by parent folder or 3-segment suffix and stay safe when ambiguous`() {
        val lib = listOf(
            song("a1", "Opening", "Artist A", "/storage/emulated/0/Music/AlbumA/CD1/01.flac"),
            song("b1", "Opening", "Artist B", "/storage/emulated/0/Music/AlbumB/CD1/01.flac"),
        )
        val relativeM3u = "#EXTM3U\nCD1/01.flac\n"
        val parsedRelative = PlaylistFileParser.parse(relativeM3u, "disc.m3u")

        // Without parent path or distinguishing segments, colliding CD1/01.flac must NOT silently pick wrong album.
        assertEquals(0, PlaylistFileParser.matchAgainstLibrary(parsedRelative, lib, "disc.m3u").matched.size)

        // With playlistParentPath, relative resolution picks the exact album's track.
        val resolvedB = PlaylistFileParser.matchAgainstLibrary(
            parsedRelative,
            lib,
            "disc.m3u",
            playlistParentPath = "/storage/emulated/0/Music/AlbumB",
        )
        assertEquals(listOf("b1"), resolvedB.matched.map { it.videoId })

        // With 3-segment suffix in the playlist entry, matches uniquely even without parent path.
        val parsedSuffix3 = PlaylistFileParser.parse("#EXTM3U\nAlbumB/CD1/01.flac\n", "disc.m3u")
        assertEquals(
            listOf("b1"),
            PlaylistFileParser.matchAgainstLibrary(parsedSuffix3, lib, "disc.m3u").matched.map { it.videoId },
        )

        // Parent-relative ../ navigation resolves cleanly and duplicate identical entries do not self-collide.
        val duplicatedLib = lib + lib.last()
        val parsedParentNav = PlaylistFileParser.parse("#EXTM3U\n../AlbumB/CD1/01.flac\n", "disc.m3u")
        assertEquals(
            listOf("b1"),
            PlaylistFileParser.matchAgainstLibrary(
                parsedParentNav,
                duplicatedLib,
                "disc.m3u",
                playlistParentPath = "/storage/emulated/0/Music/AlbumA",
            ).matched.map { it.videoId },
        )
    }

    @Test
    fun `wpl apostrophe and file url plus sign match cleanly`() {
        val lib = listOf(
            song("1", "Welcome", "Guns N' Roses", "/Music/Guns N' Roses/C+C.flac"),
        )
        val wpl = """<smil><body><seq><media src="file:///Music/Guns%20N'%20Roses/C+C.flac"/></seq></body></smil>"""
        val parsed = PlaylistFileParser.parse(wpl, "rock.wpl")
        val result = PlaylistFileParser.matchAgainstLibrary(parsed, lib, "rock.wpl")
        assertEquals(1, result.matched.size)
        assertEquals("1", result.matched[0].videoId)
    }

    @Test
    fun `cp1252 bytes decode without replacement characters`() {
        val cp1252 = "Caf\u00E9.flac".toByteArray(java.nio.charset.Charset.forName("windows-1252"))
        assertEquals("Caf\u00E9.flac", PlaylistFileParser.decodePlaylistBytes(cp1252))
    }

    @Test
    fun `formatM3u8 writes valid EXTINF and excludes cue from auto import`() {
        org.junit.Assert.assertFalse("cue" in PlaylistFileParser.AUTO_IMPORT_PLAYLIST_EXTENSIONS)
        org.junit.Assert.assertTrue("m3u8" in PlaylistFileParser.AUTO_IMPORT_PLAYLIST_EXTENSIONS)
        val tracks = listOf(
            Song(
                videoId = "1",
                title = "Track One",
                artist = "Artist A",
                thumbnailUrl = null,
                durationText = "3:45",
                localUri = "content://1",
                localPath = "/storage/emulated/0/Music/01.flac",
            ),
            Song(
                videoId = "2",
                title = "Track Two",
                artist = "Artist B",
                thumbnailUrl = null,
                durationText = "1:02:05",
                localUri = "content://2",
                localPath = null,
            ),
        )
        val m3u8 = PlaylistFileParser.formatM3u8(tracks)
        val lines = m3u8.lines().filter { it.isNotEmpty() }
        assertEquals("#EXTM3U", lines[0])
        assertEquals("#EXTINF:225,Artist A - Track One", lines[1])
        assertEquals("/storage/emulated/0/Music/01.flac", lines[2])
        assertEquals("#EXTINF:3725,Artist B - Track Two", lines[3])
        assertEquals("content://2", lines[4])
    }
}
