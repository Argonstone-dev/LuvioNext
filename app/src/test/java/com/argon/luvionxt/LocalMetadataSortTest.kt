package com.argon.luvionxt

import com.argon.luvionxt.data.FastAudioTagReader
import com.argon.luvionxt.data.LocalAlphabet
import com.argon.luvionxt.data.LocalGroups
import com.argon.luvionxt.data.LocalTagWriter
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.settings.LocalMusicSort
import com.argon.luvionxt.data.settings.SongSort
import com.argon.luvionxt.data.smb.SmbTagCache
import com.argon.luvionxt.data.sortedForLibrary
import com.argon.luvionxt.data.sortedLocalGroups
import com.argon.luvionxt.download.Downloads
import com.argon.luvionxt.ui.screens.sortedForDetail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

class LocalMetadataSortTest {

    private fun song(
        id: String,
        title: String,
        album: String? = "Album",
        genre: String? = null,
        year: Int? = null,
        sampleRateHz: Int? = null,
        bitsPerSample: Int? = null,
        track: Int? = null,
        localPath: String? = null,
        localUri: String? = null,
    ) = Song(
        videoId = id,
        title = title,
        artist = "Artist",
        thumbnailUrl = null,
        albumName = album,
        trackNumber = track,
        localGenre = genre,
        localYear = year,
        localSampleRateHz = sampleRateHz,
        localBitsPerSample = bitsPerSample,
        localPath = localPath,
        localUri = localUri,
    )

    // ── ID3v1 / Winamp Genre Cleaning ────────────────────────────────────

    @Test
    fun `cleanId3Genre resolves numeric codes, parenthesized refs, and refinements`() {
        assertEquals("Rock", FastAudioTagReader.cleanId3Genre("(17)"))
        assertEquals("Pop", FastAudioTagReader.cleanId3Genre("13"))
        assertEquals("Alt Rock", FastAudioTagReader.cleanId3Genre("(17)Alt Rock"))
        assertEquals("Rock", FastAudioTagReader.cleanId3Genre("(17)(32)"))
        assertEquals("Remix", FastAudioTagReader.cleanId3Genre("(RX)"))
        assertEquals("Cover", FastAudioTagReader.cleanId3Genre("CR"))
        assertEquals("(Weird)", FastAudioTagReader.cleanId3Genre("((Weird)"))
        assertEquals("Pop Punk", FastAudioTagReader.cleanId3Genre("Pop Punk"))
        assertEquals("2000", FastAudioTagReader.cleanId3Genre("2000"))
        assertEquals("90", FastAudioTagReader.cleanId3Genre("90", allowBareNumeric = false))
        assertNull(FastAudioTagReader.cleanId3Genre("<unknown>"))
        assertNull(FastAudioTagReader.cleanId3Genre("   "))
    }

    // ── MP3 Seek-Backed & Stream Reader (Large APIC + MPEG Sample Rate) ──

    private fun id3v23Frame(id: String, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(id.toByteArray(Charsets.ISO_8859_1))
        out.write((payload.size ushr 24) and 0xFF)
        out.write((payload.size ushr 16) and 0xFF)
        out.write((payload.size ushr 8) and 0xFF)
        out.write(payload.size and 0xFF)
        out.write(0)
        out.write(0)
        out.write(payload)
        return out.toByteArray()
    }

    private fun id3v23TextFrame(id: String, text: String): ByteArray {
        val textBytes = text.toByteArray(Charsets.UTF_8)
        val payload = ByteArray(1 + textBytes.size)
        payload[0] = 3 // UTF-8
        System.arraycopy(textBytes, 0, payload, 1, textBytes.size)
        return id3v23Frame(id, payload)
    }

    private fun buildId3v23Header(body: ByteArray, extendedHeader: ByteArray? = null): ByteArray {
        val fullBody = ByteArrayOutputStream()
        if (extendedHeader != null) fullBody.write(extendedHeader)
        fullBody.write(body)
        val bodyBytes = fullBody.toByteArray()
        val sz = bodyBytes.size
        val out = ByteArrayOutputStream()
        out.write("ID3".toByteArray(Charsets.ISO_8859_1))
        out.write(3) // v2.3
        out.write(0)
        out.write(if (extendedHeader != null) 0x40 else 0x00)
        out.write((sz ushr 21) and 0x7F)
        out.write((sz ushr 14) and 0x7F)
        out.write((sz ushr 7) and 0x7F)
        out.write(sz and 0x7F)
        out.write(bodyBytes)
        return out.toByteArray()
    }

    /** Builds two back-to-back MPEG1 Layer III frames at 128 kbps for the given sample rate (44100 or 48000). */
    private fun mpeg1Layer3Frames(sampleRateHz: Int, mono: Boolean = false): ByteArray {
        val srIdx = when (sampleRateHz) {
            44_100 -> 0
            48_000 -> 1
            32_000 -> 2
            else -> error("Unsupported test sample rate: $sampleRateHz")
        }
        val frameLen = (144 * 128_000) / sampleRateHz
        val header = byteArrayOf(
            0xFF.toByte(),
            0xFB.toByte(), // MPEG1 (11) + Layer III (01) + no CRC (1)
            ((9 shl 4) or (srIdx shl 2)).toByte(), // bitrate idx 9 = 128 kbps
            (if (mono) 0xC0 else 0x00).toByte(),
        )
        val out = ByteArray(frameLen * 2)
        System.arraycopy(header, 0, out, 0, 4)
        System.arraycopy(header, 0, out, frameLen, 4)
        return out
    }

    @Test
    fun `readMp3File reads genre and year placed after 600KB APIC and extracts MPEG sample rate`() {
        val frames = ByteArrayOutputStream()
        frames.write(id3v23TextFrame("TIT2", "After Big Cover"))
        frames.write(id3v23Frame("APIC", ByteArray(600 * 1024) { 0x55 }))
        frames.write(id3v23TextFrame("TCON", "(17)"))
        frames.write(id3v23TextFrame("TDRC", "2021-05-01"))
        val mp3Bytes = ByteArrayOutputStream().apply {
            write(buildId3v23Header(frames.toByteArray()))
            write(mpeg1Layer3Frames(48_000, mono = false))
        }.toByteArray()

        val tmp = File.createTempFile("rechord-mp3-test", ".mp3")
        try {
            tmp.writeBytes(mp3Bytes)
            val tags = FastAudioTagReader.readFile(tmp)
            assertNotNull(tags)
            assertEquals("After Big Cover", tags!!.title)
            assertEquals("Rock", tags.genre)
            assertEquals(2021, tags.year)
            assertEquals(48_000, tags.sampleRateHz)
            assertEquals(2, tags.channels)
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `readMp3Stream extracts sample rate from both tagged and headerless MP3 streams`() {
        val frames = ByteArrayOutputStream().apply {
            write(id3v23TextFrame("TIT2", "Stream MP3"))
            write(id3v23TextFrame("TORY", "1998"))
        }.toByteArray()
        val tagged = ByteArrayOutputStream().apply {
            write(buildId3v23Header(frames))
            write(mpeg1Layer3Frames(44_100, mono = true))
        }.toByteArray()
        val parsedTagged = FastAudioTagReader.readStream(ByteArrayInputStream(tagged), "mp3")
        assertNotNull(parsedTagged)
        assertEquals(1998, parsedTagged!!.year)
        assertEquals(44_100, parsedTagged.sampleRateHz)
        assertEquals(1, parsedTagged.channels)

        val headerless = mpeg1Layer3Frames(48_000, mono = false)
        val parsedRaw = FastAudioTagReader.readStream(ByteArrayInputStream(headerless), "mp3")
        assertNotNull(parsedRaw)
        assertEquals(48_000, parsedRaw!!.sampleRateHz)
        assertEquals(2, parsedRaw.channels)
    }

    // ── MP4 gnre, Opus, fLaC dfLa, and Stream stsd ───────────────────────

    private fun mp4Box(type: String, payload: ByteArray): ByteArray {
        val out = ByteArray(8 + payload.size)
        val sz = out.size
        out[0] = ((sz ushr 24) and 0xFF).toByte()
        out[1] = ((sz ushr 16) and 0xFF).toByte()
        out[2] = ((sz ushr 8) and 0xFF).toByte()
        out[3] = (sz and 0xFF).toByte()
        System.arraycopy(type.toByteArray(Charsets.ISO_8859_1), 0, out, 4, 4)
        System.arraycopy(payload, 0, out, 8, payload.size)
        return out
    }

    private fun mp4FullBox(type: String, payload: ByteArray): ByteArray {
        val full = ByteArray(4 + payload.size)
        System.arraycopy(payload, 0, full, 4, payload.size)
        return mp4Box(type, full)
    }

    private fun mp4DataAtom(value: ByteArray, typeCode: Int = 1): ByteArray {
        val payload = ByteArray(8 + value.size)
        payload[3] = typeCode.toByte()
        System.arraycopy(value, 0, payload, 8, value.size)
        return mp4Box("data", payload)
    }

    @Test
    fun `readMp4File and readMp4 parse iTunes gnre and FLAC dfLa 96kHz 24-bit specs`() {
        // FLAC STREAMINFO: 96000 Hz, 2ch, 24-bit
        val sr = 96_000
        val chBits = 1 // 2 - 1
        val bpsBits = 23 // 24 - 1
        val streamInfo = ByteArray(34)
        streamInfo[10] = ((sr ushr 12) and 0xFF).toByte()
        streamInfo[11] = ((sr ushr 4) and 0xFF).toByte()
        streamInfo[12] = (((sr and 0x0F) shl 4) or (chBits shl 1) or ((bpsBits ushr 4) and 0x01)).toByte()
        streamInfo[13] = ((bpsBits and 0x0F) shl 4).toByte()

        val dflaPayload = ByteArrayOutputStream().apply {
            write(ByteArray(4)) // version/flags
            write(byteArrayOf(0x80.toByte(), 0x00, 0x00, 34)) // last block, STREAMINFO, len 34
            write(streamInfo)
        }.toByteArray()
        val dflaBox = mp4Box("dfLa", dflaPayload)

        val flacEntryPayload = ByteArrayOutputStream().apply {
            write(ByteArray(28)) // 8 reserved + 8 reserved + 2ch + 2ss + 4pre + 4sr16 (0)
            write(dflaBox)
        }.toByteArray()
        val flacEntry = mp4Box("fLaC", flacEntryPayload)
        val stsdPayload = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 1)) // entryCount = 1
            write(flacEntry)
        }.toByteArray()
        val stsd = mp4FullBox("stsd", stsdPayload)

        // iTunes gnre = 18 (1-based => index 17 = "Rock") + ©day = "2024"
        val gnreAtom = mp4Box("gnre", mp4DataAtom(byteArrayOf(0, 18), typeCode = 0))
        val dayAtom = mp4Box("\u00A9day", mp4DataAtom("2024".toByteArray(Charsets.UTF_8)))
        val ilst = mp4Box("ilst", gnreAtom + dayAtom)
        val meta = mp4FullBox("meta", ilst)
        val udta = mp4Box("udta", meta)
        val moov = mp4Box("moov", mp4Box("trak", mp4Box("mdia", mp4Box("minf", mp4Box("stbl", stsd)))) + udta)
        val ftyp = mp4Box("ftyp", "M4A ".toByteArray(Charsets.ISO_8859_1))
        val mp4Bytes = ftyp + moov

        val tmp = File.createTempFile("rechord-mp4-dfla", ".m4a")
        try {
            tmp.writeBytes(mp4Bytes)
            val fileTags = FastAudioTagReader.readFile(tmp)
            assertNotNull(fileTags)
            assertEquals("Rock", fileTags!!.genre)
            assertEquals(2024, fileTags.year)
            assertEquals(96_000, fileTags.sampleRateHz)
            assertEquals(24, fileTags.bitsPerSample)
            assertEquals(2, fileTags.channels)

            val streamTags = FastAudioTagReader.readStream(ByteArrayInputStream(mp4Bytes), "m4a")
            assertNotNull(streamTags)
            assertEquals("Rock", streamTags!!.genre)
            assertEquals(2024, streamTags.year)
            assertEquals(96_000, streamTags.sampleRateHz)
            assertEquals(24, streamTags.bitsPerSample)
        } finally {
            tmp.delete()
        }
    }

    // ── OGG Vorbis / Opus & DSF Sample Rate ──────────────────────────────

    @Test
    fun `readOgg extracts Vorbis and Opus sample rates and ORIGINALDATE year`() {
        val vorbis = ByteArrayOutputStream().apply {
            write("OggS".toByteArray(Charsets.ISO_8859_1))
            write(ByteArray(24))
            write(byteArrayOf(0x01) + "vorbis".toByteArray(Charsets.ISO_8859_1))
            write(ByteArray(4)) // version
            write(2) // channels
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(44_100).array())
            write(byteArrayOf(0x03) + "vorbis".toByteArray(Charsets.ISO_8859_1))
            val vendor = "test".toByteArray(Charsets.UTF_8)
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(vendor.size).array())
            write(vendor)
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(2).array())
            for (c in listOf("GENRE=Jazz", "ORIGINALDATE=1959-08-17")) {
                val b = c.toByteArray(Charsets.UTF_8)
                write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(b.size).array())
                write(b)
            }
        }.toByteArray()
        val vorbisTags = FastAudioTagReader.readStream(ByteArrayInputStream(vorbis), "ogg")
        assertNotNull(vorbisTags)
        assertEquals(44_100, vorbisTags!!.sampleRateHz)
        assertEquals(2, vorbisTags.channels)
        assertEquals("Jazz", vorbisTags.genre)
        assertEquals(1959, vorbisTags.year)

        val opus = ByteArrayOutputStream().apply {
            write("OggS".toByteArray(Charsets.ISO_8859_1))
            write(ByteArray(24))
            write("OpusHead".toByteArray(Charsets.ISO_8859_1))
            write(1) // version
            write(2) // channels
            write(ByteArray(8))
        }.toByteArray()
        val opusTags = FastAudioTagReader.readStream(ByteArrayInputStream(opus), "opus")
        assertNotNull(opusTags)
        assertEquals(48_000, opusTags!!.sampleRateHz)
        assertEquals(2, opusTags.channels)
    }

    @Test
    fun `readDsf populates sampleRateHz, channels, and bitsPerSample`() {
        val dsf = ByteBuffer.allocate(80).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("DSD ".toByteArray(Charsets.ISO_8859_1))
            putLong(28L) // chunk size
            putLong(80L) // total size
            putLong(0L) // metadata offset
            put("fmt ".toByteArray(Charsets.ISO_8859_1))
            putLong(52L)
            putInt(1) // format version
            putInt(0) // format id
            putInt(2) // channel type
            putInt(2) // channel num (offset 24)
            putInt(2_822_400) // sample freq DSD64 (offset 28)
            putInt(1) // bits per sample (offset 32)
            putLong(2_822_400L * 10L) // 10 seconds
        }.array()
        val tags = FastAudioTagReader.readStream(ByteArrayInputStream(dsf), "dsf", dsf.size.toLong())
        assertNotNull(tags)
        assertEquals(2_822_400, tags!!.sampleRateHz)
        assertEquals(2, tags.channels)
        assertEquals(1, tags.bitsPerSample)
        assertEquals(10_000L, tags.durationMs)
    }

    // ── Symmetric Tag Writer (FLAC & MP3) ────────────────────────────────

    @Test
    fun `rewriteFlacStream clears legacy YEAR and ORIGINALDATE when updating or clearing year`() {
        val vorbisOut = ByteArrayOutputStream().apply {
            val v = "test".toByteArray(Charsets.UTF_8)
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v.size).array())
            write(v)
            val comments = listOf("TITLE=Old", "YEAR=2001", "ORIGINALDATE=2000", "GENRE=Pop")
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(comments.size).array())
            for (c in comments) {
                val b = c.toByteArray(Charsets.UTF_8)
                write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(b.size).array())
                write(b)
            }
        }.toByteArray()
        val streamInfo = ByteArray(34)
        streamInfo[10] = ((44_100 ushr 12) and 0xFF).toByte()
        streamInfo[11] = ((44_100 ushr 4) and 0xFF).toByte()
        streamInfo[12] = (((44_100 and 0x0F) shl 4) or (1 shl 1)).toByte()
        streamInfo[13] = (15 shl 4).toByte()

        val flac = ByteArrayOutputStream().apply {
            write("fLaC".toByteArray(Charsets.ISO_8859_1))
            write(byteArrayOf(0x00, 0x00, 0x00, 34))
            write(streamInfo)
            write(byteArrayOf(0x84.toByte(), ((vorbisOut.size ushr 16) and 0xFF).toByte(), ((vorbisOut.size ushr 8) and 0xFF).toByte(), (vorbisOut.size and 0xFF).toByte()))
            write(vorbisOut)
            write(byteArrayOf(0xFF.toByte(), 0xF8.toByte(), 0x00, 0x00))
        }.toByteArray()

        val edited = ByteArrayOutputStream()
        val ok = LocalTagWriter.rewriteFlacStream(
            ByteArrayInputStream(flac),
            edited,
            LocalTagWriter.EditableTags(
                title = "Cleared Year",
                artist = "Artist",
                album = "Album",
                albumArtist = "",
                trackNumber = 1,
                discNumber = null,
                genre = "Rock",
                year = "",
            ),
        )
        assertTrue(ok)
        val reread = FastAudioTagReader.readStream(ByteArrayInputStream(edited.toByteArray()), "flac")
        assertNotNull(reread)
        assertEquals("Rock", reread!!.genre)
        assertNull("Legacy YEAR/ORIGINALDATE must not survive clearing year", reread.year)

        // When year is kept/updated, ORIGINALDATE must be preserved in the Vorbis comments.
        val keptOut = ByteArrayOutputStream()
        assertTrue(
            LocalTagWriter.rewriteFlacStream(
                ByteArrayInputStream(flac),
                keptOut,
                LocalTagWriter.EditableTags(
                    title = "Remaster",
                    artist = "Artist",
                    album = "Album",
                    albumArtist = "",
                    trackNumber = 1,
                    discNumber = null,
                    genre = "Rock",
                    year = "2015",
                ),
            ),
        )
        val keptBytes = keptOut.toByteArray()
        assertTrue(
            "ORIGINALDATE=2000 must be preserved when year is non-blank",
            String(keptBytes, Charsets.UTF_8).contains("ORIGINALDATE=2000"),
        )
    }

    @Test
    fun `rewriteMp3Stream skips ID3v2 extended header preserving APIC and removes TDOR`() {
        val extHeader = byteArrayOf(0, 0, 0, 6, 0, 0, 0, 0, 0, 0) // v2.3 4-byte size + 6 bytes
        val apicPayload = byteArrayOf(0) +
            "image/jpeg".toByteArray(Charsets.ISO_8859_1) +
            byteArrayOf(0, 3, 0) +
            ByteArray(16) { (it + 1).toByte() }
        val body = ByteArrayOutputStream().apply {
            write(id3v23TextFrame("TIT2", "Old"))
            write(id3v23TextFrame("TDOR", "1995"))
            write(id3v23Frame("APIC", apicPayload))
        }.toByteArray()
        val mp3 = buildId3v23Header(body, extendedHeader = extHeader) + mpeg1Layer3Frames(48_000)

        val edited = ByteArrayOutputStream()
        val ok = LocalTagWriter.rewriteMp3Stream(
            ByteArrayInputStream(mp3),
            edited,
            LocalTagWriter.EditableTags(
                title = "New Title",
                artist = "Artist",
                album = "Album",
                albumArtist = "",
                trackNumber = 3,
                discNumber = null,
                genre = "Jazz",
                year = "",
            ),
        )
        assertTrue(ok)
        val outBytes = edited.toByteArray()
        val reread = FastAudioTagReader.readStream(ByteArrayInputStream(outBytes), "mp3")
        assertNotNull(reread)
        assertEquals("New Title", reread!!.title)
        assertEquals("Jazz", reread.genre)
        assertNull("TDOR fallback year must be cleared", reread.year)
        assertEquals(48_000, reread.sampleRateHz)
        assertNotNull(
            "APIC artwork must be preserved when input ID3v2 had an extended header",
            FastAudioTagReader.readEmbeddedPictureStream(ByteArrayInputStream(outBytes), "mp3"),
        )
    }

    // ── Unified Sorting (Genre, Year incl. 0, Sample Rate, Filename) ─────

    @Test
    fun `unified sorting orders genre, year with 0 last, sample rate, and filename consistently`() {
        val s1 = song("1", "Track A", genre = "Rock", year = 2024, sampleRateHz = 44_100, bitsPerSample = 16, localPath = "/m/c.flac")
        val s2 = song("2", "Track B", genre = "Jazz", year = 1999, sampleRateHz = 96_000, bitsPerSample = 24, localPath = "/m/a.flac")
        val s3 = song("3", "Track C", genre = "Pop", year = 0, sampleRateHz = 48_000, bitsPerSample = 16, localUri = "file:///m/b.opus")
        val s4 = song("4", "Track D", genre = null, year = null, sampleRateHz = null, bitsPerSample = null, localPath = "/m/d.mp3")
        val list = listOf(s1, s2, s3, s4)
        val alpha = LocalAlphabet(Locale.US, ignoreThe = false)

        // Genre ASC & DESC (missing last in both)
        assertEquals(listOf("2", "3", "1", "4"), list.sortedForLibrary(LocalMusicSort.GENRE_ASC).map { it.videoId })
        assertEquals(listOf("1", "3", "2", "4"), list.sortedForLibrary(LocalMusicSort.GENRE_DESC).map { it.videoId })
        assertEquals(listOf("2", "3", "1", "4"), list.sortedForDetail(SongSort.GENRE_ASC, alpha).map { it.videoId })
        assertEquals(listOf("1", "3", "2", "4"), list.sortedForDetail(SongSort.GENRE_DESC, alpha).map { it.videoId })

        // Year ASC & DESC (0 and null both sort last!)
        assertEquals(listOf("2", "1", "3", "4"), list.sortedForLibrary(LocalMusicSort.YEAR_ASC).map { it.videoId })
        assertEquals(listOf("1", "2", "3", "4"), list.sortedForLibrary(LocalMusicSort.YEAR_DESC).map { it.videoId })
        assertEquals(listOf("2", "1", "3", "4"), list.sortedForDetail(SongSort.YEAR_ASC, alpha).map { it.videoId })
        assertEquals(listOf("1", "2", "3", "4"), list.sortedForDetail(SongSort.YEAR_DESC, alpha).map { it.videoId })

        // Sample Rate ASC & DESC (null/0 last in both)
        assertEquals(listOf("1", "3", "2", "4"), list.sortedForLibrary(LocalMusicSort.SAMPLE_RATE_ASC).map { it.videoId })
        assertEquals(listOf("2", "3", "1", "4"), list.sortedForLibrary(LocalMusicSort.SAMPLE_RATE_DESC).map { it.videoId })
        assertEquals(listOf("1", "3", "2", "4"), list.sortedForDetail(SongSort.SAMPLE_RATE_ASC, alpha).map { it.videoId })
        assertEquals(listOf("2", "3", "1", "4"), list.sortedForDetail(SongSort.SAMPLE_RATE_DESC, alpha).map { it.videoId })

        // Filename ASC uses localPath or file:// localUri
        assertEquals(listOf("2", "3", "1", "4"), list.sortedForLibrary(LocalMusicSort.FILENAME_ASC).map { it.videoId })

        // LocalGroup year sort ignores 0
        val groups = listOf(
            LocalGroups.albumsOf("local:all", listOf(s3), emptyList()).single().copy(browseId = "g0", title = "Zero"),
            LocalGroups.albumsOf("local:all", listOf(s2), emptyList()).single().copy(browseId = "g1999", title = "Old"),
            LocalGroups.albumsOf("local:all", listOf(s1), emptyList()).single().copy(browseId = "g2024", title = "New"),
        )
        assertEquals(listOf("g1999", "g2024", "g0"), groups.sortedLocalGroups(LocalMusicSort.YEAR_ASC, alpha).map { it.browseId })
        assertEquals(listOf("g2024", "g1999", "g0"), groups.sortedLocalGroups(LocalMusicSort.YEAR_DESC, alpha).map { it.browseId })
    }

    // ── List-Scoped groupByIdCache & Downloads / SMB Schema Caches ───────

    @Test
    fun `LocalGroups songsOf never returns stale pre-rescan songs for a new snapshot of equal size`() {
        LocalGroups.clearCaches()
        val before = listOf(
            song("a", "Song A", album = "TestAlbum", genre = null, year = null, sampleRateHz = null),
            song("b", "Song B", album = "TestAlbum", genre = null, year = null, sampleRateHz = null),
        )
        val alpha = LocalAlphabet(Locale.US, ignoreThe = true)
        val cachedGroups = LocalGroups.getOrComputeSortedTabGroups(before, "albums", LocalMusicSort.TITLE_ASC, alpha) {
            LocalGroups.albumsOf("local:all", before, emptyList())
        }
        val browseId = cachedGroups.single().browseId
        assertEquals(listOf<String?>(null, null), LocalGroups.songsOf(browseId, before).map { it.localGenre })

        val afterRescan = listOf(
            song("a", "Song A", album = "TestAlbum", genre = "Rock", year = 2020, sampleRateHz = 48_000),
            song("b", "Song B", album = "TestAlbum", genre = "Jazz", year = 2019, sampleRateHz = 96_000),
        )
        val refreshed = LocalGroups.songsOf(browseId, afterRescan)
        assertEquals(listOf("Rock", "Jazz"), refreshed.map { it.localGenre })
        assertEquals(listOf(48_000, 96_000), refreshed.map { it.localSampleRateHz })
    }

    @Test
    fun `Downloads parseDownloadFormatSpecs extracts sample rate and bit depth`() {
        assertEquals(96_000 to 24, Downloads.parseDownloadFormatSpecs("FLAC • 96 kHz • 24-bit"))
        assertEquals(48_000 to null, Downloads.parseDownloadFormatSpecs("OPUS • 48 kHz"))
        assertEquals(44_100 to null, Downloads.parseDownloadFormatSpecs("AAC • 44.1 kHz"))
        assertEquals(null to null, Downloads.parseDownloadFormatSpecs(null))
    }

    @Test
    fun `SmbTagCache invalidates entries from older FastAudioTagReader schema versions`() {
        val tmp = File.createTempFile("rechord-smb-cache", ".json")
        try {
            // Legacy cache JSON without schemaVersion (defaults to 0 != SCHEMA_VERSION)
            tmp.writeText("""{"smb:host/share/song.mp3":{"size":1024,"lastModifiedMs":1000,"title":"Old"}}""")
            SmbTagCache.resetForTest(tmp)
            assertNull(SmbTagCache.get("smb:host/share/song.mp3", 1024L, 1000L))

            // Newly stored entry carries current FastAudioTagReader.SCHEMA_VERSION and hits cleanly
            SmbTagCache.put(
                "smb:host/share/song.mp3",
                1024L,
                1000L,
                FastAudioTagReader.FastTags(title = "Fresh", genre = "Rock", sampleRateHz = 48_000),
            )
            val hit = SmbTagCache.get("smb:host/share/song.mp3", 1024L, 1000L)
            assertNotNull(hit)
            assertEquals("Rock", hit!!.genre)
            assertEquals(48_000, hit.sampleRateHz)
        } finally {
            SmbTagCache.resetForTest(null)
            tmp.delete()
        }
    }

    @Test
    fun `malformed ID3v2 negative extSize and MP4 Int MAX_VALUE box size fail safely without throwing`() {
        // ID3v2.3 with extended header flag 0x40 and negative 32-bit extSize (0x80000000)
        val badId3 = byteArrayOf(
            'I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0x40,
            0, 0, 0, 20,
            0x80.toByte(), 0, 0, 0,
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
        )
        assertNull(FastAudioTagReader.readStream(ByteArrayInputStream(badId3), "mp3"))

        // MP4 `gnre` atom containing a `data`-like child whose 32-bit size is Int.MAX_VALUE
        val badGnrePayload = byteArrayOf(
            0x7F, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
            'd'.code.toByte(), 'a'.code.toByte(), 't'.code.toByte(), 'a'.code.toByte(),
            0, 0, 0, 0, 0, 0, 0, 0, 0, 18,
        )
        val badMp4 = mp4Box("ilst", mp4Box("gnre", badGnrePayload))
        assertNull(FastAudioTagReader.readStream(ByteArrayInputStream(badMp4), "m4a"))
    }
}
