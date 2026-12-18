package com.argon.luvionxt.download

import com.argon.luvionxt.data.model.ArtistRef
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.data.settings.DownloadSaveMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadPathTemplateTest {

    @Test
    fun `default templates validate cleanly`() {
        assertTrue(DownloadPathTemplate.validate(DownloadPathTemplate.DEFAULT_TEMPLATE, isPlaylist = false).isValid)
        assertTrue(DownloadPathTemplate.validate(DownloadPathTemplate.DEFAULT_PLAYLIST_TEMPLATE, isPlaylist = true).isValid)
        DownloadPathTemplate.SONG_PRESETS.forEach { preset ->
            assertTrue("Preset failed: $preset", DownloadPathTemplate.validate(preset, isPlaylist = false).isValid)
        }
        DownloadPathTemplate.PLAYLIST_PRESETS.forEach { preset ->
            assertTrue("Preset failed: $preset", DownloadPathTemplate.validate(preset, isPlaylist = true).isValid)
        }
    }

    @Test
    fun `unknown tags suggest case-insensitive or close typo matches`() {
        val caseMismatch = DownloadPathTemplate.validate("{albumArtist}/{title}")
        assertFalse(caseMismatch.isValid)
        val err1 = caseMismatch.error as DownloadPathTemplate.ValidationError.UnknownTag
        assertEquals("albumArtist", err1.found)
        assertEquals("albumartist", err1.suggestion)

        val typo = DownloadPathTemplate.validate("{artst} - {title}")
        val err2 = typo.error as DownloadPathTemplate.ValidationError.UnknownTag
        assertEquals("artst", err2.found)
        assertEquals("artist", err2.suggestion)

        val far = DownloadPathTemplate.validate("{zzzzz} - {title}")
        val err3 = far.error as DownloadPathTemplate.ValidationError.UnknownTag
        assertNull(err3.suggestion)

        val oldTrack = DownloadPathTemplate.validate("{track} - {title}")
        val err4 = oldTrack.error as DownloadPathTemplate.ValidationError.UnknownTag
        assertEquals("tracknumber", err4.suggestion)

        val removedId = DownloadPathTemplate.validate("{artist} - {id}")
        assertTrue(removedId.error is DownloadPathTemplate.ValidationError.UnknownTag)
    }

    @Test
    fun `insertTagAtCursor inserts at end, middle, or replaces selection`() {
        val (endText, endCur) = DownloadPathTemplate.insertTagAtCursor("{artist} - ", 11, 11, "{title}")
        assertEquals("{artist} - {title}", endText)
        assertEquals(18, endCur)

        val (midText, midCur) = DownloadPathTemplate.insertTagAtCursor("{artist}/{title}", 8, 8, "/{album}")
        assertEquals("{artist}/{album}/{title}", midText)
        assertEquals(16, midCur)

        val (repText, repCur) = DownloadPathTemplate.insertTagAtCursor("{artist} - {album}", 11, 18, "{title}")
        assertEquals("{artist} - {title}", repText)
        assertEquals(18, repCur)
    }

    @Test
    fun `broken braces, traversal, prefixes, illegal chars, and missing unique tags are rejected`() {
        assertEquals(DownloadPathTemplate.ValidationError.Empty, DownloadPathTemplate.validate("   ").error)
        assertEquals(DownloadPathTemplate.ValidationError.LeadingSlash, DownloadPathTemplate.validate("/{title}").error)
        assertEquals(DownloadPathTemplate.ValidationError.TrailingSlash, DownloadPathTemplate.validate("{artist}/{title}/").error)
        assertEquals(DownloadPathTemplate.ValidationError.EmptySegment, DownloadPathTemplate.validate("{artist}//{title}").error)
        assertEquals(DownloadPathTemplate.ValidationError.ParentTraversal, DownloadPathTemplate.validate("../{title}").error)
        assertEquals(DownloadPathTemplate.ValidationError.DriveOrSchemePrefix, DownloadPathTemplate.validate("C:/{title}").error)
        assertEquals(DownloadPathTemplate.ValidationError.DriveOrSchemePrefix, DownloadPathTemplate.validate("content://foo/{title}").error)
        assertEquals(DownloadPathTemplate.ValidationError.NestedBrace, DownloadPathTemplate.validate("{artist - {title}").error)
        assertEquals(DownloadPathTemplate.ValidationError.UnclosedBrace, DownloadPathTemplate.validate("{artist} - {title").error)
        assertEquals(DownloadPathTemplate.ValidationError.StrayClosingBrace, DownloadPathTemplate.validate("{artist}} - {title}").error)
        assertEquals(DownloadPathTemplate.ValidationError.EmptyTag, DownloadPathTemplate.validate("{} - {title}").error)
        assertEquals(DownloadPathTemplate.ValidationError.MissingUniqueTag, DownloadPathTemplate.validate("{artist}/{album}").error)
        assertTrue(DownloadPathTemplate.validate("{artist}: {title}").error is DownloadPathTemplate.ValidationError.IllegalCharacter)
        assertTrue(DownloadPathTemplate.validate("{artist}? {title}").error is DownloadPathTemplate.ValidationError.IllegalCharacter)
    }

    @Test
    fun `playlist tag in song template is a warning, not an error`() {
        val result = DownloadPathTemplate.validate("{playlist}/{artist} - {title}", isPlaylist = false)
        assertTrue(result.isValid)
        assertEquals(DownloadPathTemplate.ValidationWarning.PlaylistTagInSongTemplate, result.warning)

        val playlistResult = DownloadPathTemplate.validate("{playlist}/{artist} - {title}", isPlaylist = true)
        assertTrue(playlistResult.isValid)
        assertNull(playlistResult.warning)
    }

    @Test
    fun `renders default song and playlist templates and drops empty folders and separators`() {
        val full = DownloadPathTemplate.Metadata(
            title = "Blinding Lights",
            artist = "The Weeknd",
            albumArtist = "The Weeknd",
            album = "After Hours",
            trackNumber = 1,
            playlist = "Gym Mix",
            id = "abc123",
        )
        val songPath = DownloadPathTemplate.render(DownloadPathTemplate.DEFAULT_TEMPLATE, full, "m4a", isPlaylist = false)
        assertEquals("The Weeknd/After Hours", songPath.relativeFolder)
        assertEquals("The Weeknd - Blinding Lights.m4a", songPath.fileName)

        val playlistPath = DownloadPathTemplate.render(
            DownloadPathTemplate.DEFAULT_PLAYLIST_TEMPLATE,
            full,
            "m4a",
            isPlaylist = true,
        )
        assertEquals("Playlists/Gym Mix", playlistPath.relativeFolder)
        assertEquals("01 - The Weeknd - Blinding Lights.m4a", playlistPath.fileName)

        // Single song: no album, no track number -> empty album folder dropped, leading separator dropped.
        val single = full.copy(album = null, trackNumber = null, playlist = null)
        val singleSongPath = DownloadPathTemplate.render(DownloadPathTemplate.DEFAULT_TEMPLATE, single, "m4a")
        assertEquals("The Weeknd", singleSongPath.relativeFolder)
        assertEquals("The Weeknd - Blinding Lights.m4a", singleSongPath.fileName)

        val singleWithTrackTemplate = DownloadPathTemplate.render("{tracknumber} - {artist} - {title}", single, "m4a")
        assertEquals("", singleWithTrackTemplate.relativeFolder)
        assertEquals("The Weeknd - Blinding Lights.m4a", singleWithTrackTemplate.fileName)
    }

    @Test
    fun `caps folder and file stem in UTF-8 bytes without splitting multibyte characters`() {
        val cjk = "あ".repeat(100) // 300 UTF-8 bytes
        val meta = DownloadPathTemplate.Metadata(
            title = cjk,
            artist = cjk,
            albumArtist = cjk,
            album = cjk,
            id = "id1",
        )
        val rendered = DownloadPathTemplate.render(DownloadPathTemplate.DEFAULT_TEMPLATE, meta, "flac")
        rendered.folders.forEach { folder ->
            assertTrue(folder.toByteArray(Charsets.UTF_8).size <= DownloadPathTemplate.MAX_FOLDER_BYTES)
        }
        val stem = rendered.fileName.removeSuffix(".flac")
        assertTrue(stem.toByteArray(Charsets.UTF_8).size <= DownloadPathTemplate.MAX_STEM_BYTES)
        // Ensure valid UTF-8 round-trip (no broken surrogates)
        assertEquals(stem, String(stem.toByteArray(Charsets.UTF_8), Charsets.UTF_8))

        val next = DownloadPathTemplate.nextAvailableName(rendered.fileName) { false }
        assertTrue(next.toByteArray(Charsets.UTF_8).size <= DownloadPathTemplate.MAX_FILE_NAME_BYTES)
    }

    @Test
    fun `reserved FAT32 names are made safe`() {
        val meta = DownloadPathTemplate.Metadata(title = "CON", artist = "AUX", albumArtist = "NUL", album = "PRN", id = "x")
        val rendered = DownloadPathTemplate.render("{albumartist}/{album}/{title}", meta, "m4a")
        assertEquals(listOf("NUL_", "PRN_"), rendered.folders)
        assertEquals("CON_.m4a", rendered.fileName)
    }

    @Test
    fun `invalid saved template falls back to default`() {
        assertEquals(
            DownloadPathTemplate.DEFAULT_TEMPLATE,
            DownloadPathTemplate.effective("../{bad}/", isPlaylist = false),
        )
        assertEquals(
            DownloadPathTemplate.DEFAULT_PLAYLIST_TEMPLATE,
            DownloadPathTemplate.effective("", isPlaylist = true),
        )
    }

    @Test
    fun `albumArtist falls back from explicit to localAlbumArtist to lead credited artist to artist`() {
        val song = Song(
            videoId = "v1",
            title = "Song",
            artist = "Artist A, Artist B",
            artists = listOf(ArtistRef("Artist A", "idA"), ArtistRef("Artist B", "idB")),
            thumbnailUrl = null,
        )
        assertEquals("Album Artist", DownloadPathTemplate.albumArtistFor(song, "Album Artist"))
        assertEquals("Artist A", DownloadPathTemplate.albumArtistFor(song, null))
        assertEquals(
            "The Weeknd",
            DownloadPathTemplate.extractAlbumArtistFromSubtitle("Album • The Weeknd • 2020"),
        )
    }

    @Test
    fun `download save mode migration preserves explicit choice and flips default to MUSIC`() {
        assertEquals(
            DownloadSaveMode.MUSIC,
            AppSettings.resolveDownloadSaveMode(null, hasLegacyExportKey = false, legacyExportValue = false, folderUri = null),
        )
        assertEquals(
            DownloadSaveMode.MUSIC,
            AppSettings.resolveDownloadSaveMode(null, hasLegacyExportKey = true, legacyExportValue = true, folderUri = null),
        )
        assertEquals(
            DownloadSaveMode.PRIVATE,
            AppSettings.resolveDownloadSaveMode(null, hasLegacyExportKey = true, legacyExportValue = false, folderUri = null),
        )
        assertEquals(
            DownloadSaveMode.MUSIC,
            AppSettings.resolveDownloadSaveMode("CUSTOM", hasLegacyExportKey = false, legacyExportValue = false, folderUri = null),
        )
        assertEquals(
            DownloadSaveMode.CUSTOM,
            AppSettings.resolveDownloadSaveMode("CUSTOM", hasLegacyExportKey = false, legacyExportValue = false, folderUri = "content://tree/1"),
        )
    }

    @Test
    fun `reservation keys are folder-scoped and case-insensitive`() {
        assertEquals(
            DownloadStore.reservationKey("Artist/Album", "Song.M4A"),
            DownloadStore.reservationKey("artist/album/", "song.m4a"),
        )
        assertFalse(
            DownloadStore.reservationKey("Artist/Album1", "song.m4a") ==
                DownloadStore.reservationKey("Artist/Album2", "song.m4a"),
        )
        assertEquals("Music/ReChord", DownloadStore.mediaStoreRelativePath(""))
        assertEquals("Music/ReChord/Artist/Album", DownloadStore.mediaStoreRelativePath("Artist/Album"))
    }

    @Test
    fun `unsuitable SAF tree document ids are rejected and valid ones format cleanly`() {
        assertTrue(DownloadStore.isUnsuitableTreeDocumentId("primary:"))
        assertTrue(DownloadStore.isUnsuitableTreeDocumentId("1234-5678:"))
        assertTrue(DownloadStore.isUnsuitableTreeDocumentId("primary:Android/data"))
        assertTrue(DownloadStore.isUnsuitableTreeDocumentId("primary:Android/data/com.example"))
        assertTrue(DownloadStore.isUnsuitableTreeDocumentId("primary:Android/obb"))
        assertFalse(DownloadStore.isUnsuitableTreeDocumentId("primary:Music/ReChord"))
        assertFalse(DownloadStore.isUnsuitableTreeDocumentId("1234-5678:Music"))

        assertEquals("Music/ReChord", DownloadStore.displayNameForTreeDocumentId("primary:Music/ReChord"))
        assertEquals("1234-5678/Music", DownloadStore.displayNameForTreeDocumentId("1234-5678:Music"))
    }
}
