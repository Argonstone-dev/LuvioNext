package com.argon.luvionxt

import com.argon.luvionxt.data.ArtworkSearchRepository
import com.argon.luvionxt.data.LocalArtwork
import com.argon.luvionxt.data.LocalLibraryIndex
import com.argon.luvionxt.data.LocalTagWriter
import com.argon.luvionxt.data.NormalizedJpeg
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.settings.LocalTagOverride
import com.argon.luvionxt.download.Mp4Tagger
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

class LocalArtworkEmbedTest {

    @Test
    fun flacArtworkOnly_replacesPictureBlockAndPreservesVorbisAndAudio() {
        val streamInfo = ByteArray(34) { (it + 1).toByte() }
        val vorbis = "VENDOR_AND_TAGS".toByteArray(Charsets.UTF_8)
        val oldPicture = "OLD_PICTURE_DATA".toByteArray(Charsets.ISO_8859_1)
        val audioTail = byteArrayOf(0xFF.toByte(), 0xF8.toByte(), 0x11, 0x22, 0x33, 0x44)

        val flacIn = ByteArrayOutputStream().apply {
            write("fLaC".toByteArray(Charsets.ISO_8859_1))
            writeFlacBlock(this, type = 0, isLast = false, payload = streamInfo)
            writeFlacBlock(this, type = 4, isLast = false, payload = vorbis)
            writeFlacBlock(this, type = 6, isLast = true, payload = oldPicture)
            write(audioTail)
        }.toByteArray()

        val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02, 0xFF.toByte(), 0xD9.toByte())
        val out = ByteArrayOutputStream()
        assertTrue(
            LocalTagWriter.rewriteFlacArtworkOnly(
                ByteArrayInputStream(flacIn),
                out,
                NormalizedJpeg(fakeJpeg, width = 600, height = 600),
            ),
        )
        val written = out.toByteArray()
        assertEquals("fLaC", String(written, 0, 4, Charsets.ISO_8859_1))

        val blocks = parseFlacBlocks(written)
        assertEquals(listOf(0, 4, 6), blocks.first.map { it.first })
        assertArrayEquals(streamInfo, blocks.first[0].second)
        assertArrayEquals(vorbis, blocks.first[1].second)
        val pic = blocks.first[2].second
        // Picture type 3 (Front Cover) + MIME "image/jpeg" + width/height 600 + payload
        assertEquals(3, readBe32(pic, 0))
        val mimeLen = readBe32(pic, 4)
        assertEquals("image/jpeg", String(pic, 8, mimeLen, Charsets.ISO_8859_1))
        val afterDesc = 8 + mimeLen + 4
        assertEquals(600, readBe32(pic, afterDesc))
        assertEquals(600, readBe32(pic, afterDesc + 4))
        assertEquals(24, readBe32(pic, afterDesc + 8))
        val dataLen = readBe32(pic, afterDesc + 16)
        assertEquals(fakeJpeg.size, dataLen)
        assertArrayEquals(fakeJpeg, pic.copyOfRange(afterDesc + 20, afterDesc + 20 + dataLen))
        // Audio frames verbatim
        assertArrayEquals(audioTail, written.copyOfRange(blocks.second, written.size))
    }

    @Test
    fun mp3ArtworkOnly_replacesApicInId3v24AndPreservesOtherFramesAndMpeg() {
        val mpeg = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x00, 0x12, 0x34)
        val tit2Payload = byteArrayOf(3) + "Hello World".toByteArray(Charsets.UTF_8)
        val oldApic = byteArrayOf(0) + "image/png\u0000".toByteArray(Charsets.ISO_8859_1) + byteArrayOf(3, 0, 9, 9, 9)

        val frames = ByteArrayOutputStream().apply {
            writeId3Frame(this, "TIT2", tit2Payload, syncSafe = true)
            writeId3Frame(this, "APIC", oldApic, syncSafe = true)
        }.toByteArray()
        val mp3In = ByteArrayOutputStream().apply {
            writeId3Header(this, major = 4, bodySize = frames.size)
            write(frames)
            write(mpeg)
        }.toByteArray()

        val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x55, 0x66, 0xFF.toByte(), 0xD9.toByte())
        val out = ByteArrayOutputStream()
        assertTrue(
            LocalTagWriter.rewriteMp3ArtworkOnly(
                ByteArrayInputStream(mp3In),
                out,
                NormalizedJpeg(fakeJpeg, 800, 800),
            ),
        )
        val written = out.toByteArray()
        assertEquals("ID3", String(written, 0, 3, Charsets.ISO_8859_1))
        assertEquals(4, written[3].toInt() and 0xFF) // Preserved ID3v2.4
        val tagSize = readSyncSafe(written, 6)
        val parsed = parseId3Frames(written.copyOfRange(10, 10 + tagSize), syncSafe = true)
        assertEquals(listOf("TIT2", "APIC"), parsed.map { it.first })
        assertArrayEquals(tit2Payload, parsed[0].second)
        val apic = parsed[1].second
        assertTrue(String(apic, 1, 10, Charsets.ISO_8859_1) == "image/jpeg")
        assertArrayEquals(fakeJpeg, apic.copyOfRange(apic.size - fakeJpeg.size, apic.size))
        assertArrayEquals(mpeg, written.copyOfRange(10 + tagSize, written.size))
    }

    @Test
    fun mp4ReplaceCover_updatesCovrInPlacePreservesTextAtomsAndPatchesStco() {
        val mdatPayload = byteArrayOf(0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77, 0x88.toByte())
        val baseMp4 = buildMinimalMp4(mdatPayload)
        val taggedInitial = Mp4Tagger.tag(
            bytes = baseMp4,
            title = "Keep Title",
            artist = "Keep Artist",
            album = "Keep Album",
            lyrics = null,
            cover = ByteArray(16) { 0xAA.toByte() },
            coverIsPng = false,
        )

        val biggerCover = ByteArray(48) { 0xBB.toByte() }
        val replacedLarger = Mp4Tagger.replaceCover(taggedInitial, biggerCover, coverIsPng = false)
        assertTrue(String(replacedLarger, Charsets.ISO_8859_1).contains("Keep Title"))
        assertTrue(String(replacedLarger, Charsets.ISO_8859_1).contains("Keep Artist"))
        assertEquals(1, countOccurrences(replacedLarger, "covr".toByteArray(Charsets.ISO_8859_1)))
        assertEquals(1, countOccurrences(replacedLarger, "udta".toByteArray(Charsets.ISO_8859_1)))
        val stcoAfterGrow = readFirstStcoOffset(replacedLarger)
        assertArrayEquals(mdatPayload, replacedLarger.copyOfRange(stcoAfterGrow, stcoAfterGrow + mdatPayload.size))

        val smallerCover = ByteArray(8) { 0xCC.toByte() }
        val replacedSmaller = Mp4Tagger.replaceCover(replacedLarger, smallerCover, coverIsPng = false)
        assertEquals(1, countOccurrences(replacedSmaller, "covr".toByteArray(Charsets.ISO_8859_1)))
        val stcoAfterShrink = readFirstStcoOffset(replacedSmaller)
        assertArrayEquals(mdatPayload, replacedSmaller.copyOfRange(stcoAfterShrink, stcoAfterShrink + mdatPayload.size))
    }

    @Test
    fun promoteEmbeddedCover_movesEmbeddedAheadOfFolderSidecar() {
        val url = "localcover:rev123|file%3A%2Fmusic%2Ffolder.jpg|embedded%3Acontent%3A%2F%2F1|mediastore%3Acontent%3A%2F%2F1"
        val promoted = LocalArtwork.promoteEmbeddedCover(url)
        assertEquals(
            "localcover:rev123|embedded%3Acontent%3A%2F%2F1|file%3A%2Fmusic%2Ffolder.jpg|mediastore%3Acontent%3A%2F%2F1",
            promoted,
        )
    }

    @Test
    fun tagOverride_backwardCompatibleAndAppliesCustomAndEmbeddedPreference() {
        val oldJson = """{"title":"Edited","year":2024}"""
        val decoded = Json.decodeFromString(LocalTagOverride.serializer(), oldJson)
        assertEquals("Edited", decoded.title)
        assertEquals(null, decoded.customArtworkPath)
        assertFalse(decoded.preferEmbeddedCover)

        val tmpArt = File.createTempFile("rechord-test-art-", ".jpg").apply {
            writeBytes(byteArrayOf(1, 2, 3))
            deleteOnExit()
        }
        val songCustom = Song(
            videoId = "s1", title = "T1", artist = "A", albumName = "Alb", thumbnailUrl = "localcover:r|file%3Aa|embedded%3Ab",
            localUri = "content://1", localAlbumArtwork = "localcover:r|file%3Aa|embedded%3Ab",
        )
        val songPreferEmb = Song(
            videoId = "s2", title = "T2", artist = "A", albumName = "Alb", thumbnailUrl = "localcover:r|embedded%3Ab|file%3Aa",
            localUri = "content://2", localAlbumArtwork = "localcover:r|file%3Aa|embedded%3Ab",
        )
        val applied = LocalLibraryIndex.applyTagOverrides(
            listOf(songCustom, songPreferEmb),
            overrides = mapOf(
                "content://1" to LocalTagOverride(customArtworkPath = tmpArt.absolutePath),
                "content://2" to LocalTagOverride(preferEmbeddedCover = true),
            ),
        )
        assertEquals("file://${tmpArt.absolutePath}", applied[0].thumbnailUrl)
        assertEquals("file://${tmpArt.absolutePath}", applied[0].localAlbumArtwork)
        assertEquals("localcover:r|embedded%3Ab|file%3Aa", applied[1].localAlbumArtwork)
    }

    @Test
    fun artworkSearchUrlUpgradesAndSampleSize() {
        assertEquals(
            "https://is1-ssl.mzstatic.com/image/thumb/Music/1200x1200bb.jpg",
            ArtworkSearchRepository.upgradeItunesUrl(
                "https://is1-ssl.mzstatic.com/image/thumb/Music/100x100bb.jpg",
                1200,
            ),
        )
        assertEquals(4, ArtworkSearchRepository.computeInSampleSize(4800, 4800, 1200))
        assertEquals(1, ArtworkSearchRepository.computeInSampleSize(1200, 1200, 1200))
    }

    // ── Binary fixture helpers ────────────────────────────────────────────

    private fun writeFlacBlock(out: ByteArrayOutputStream, type: Int, isLast: Boolean, payload: ByteArray) {
        out.write((if (isLast) 0x80 else 0) or (type and 0x7F))
        out.write((payload.size ushr 16) and 0xFF)
        out.write((payload.size ushr 8) and 0xFF)
        out.write(payload.size and 0xFF)
        out.write(payload)
    }

    private fun parseFlacBlocks(bytes: ByteArray): Pair<List<Pair<Int, ByteArray>>, Int> {
        val out = ArrayList<Pair<Int, ByteArray>>()
        var pos = 4
        while (pos + 4 <= bytes.size) {
            val isLast = (bytes[pos].toInt() and 0x80) != 0
            val type = bytes[pos].toInt() and 0x7F
            val len = ((bytes[pos + 1].toInt() and 0xFF) shl 16) or
                ((bytes[pos + 2].toInt() and 0xFF) shl 8) or
                (bytes[pos + 3].toInt() and 0xFF)
            pos += 4
            out.add(type to bytes.copyOfRange(pos, pos + len))
            pos += len
            if (isLast) break
        }
        return out to pos
    }

    private fun writeId3Header(out: ByteArrayOutputStream, major: Int, bodySize: Int) {
        out.write("ID3".toByteArray(Charsets.ISO_8859_1))
        out.write(major)
        out.write(0)
        out.write(0)
        out.write((bodySize ushr 21) and 0x7F)
        out.write((bodySize ushr 14) and 0x7F)
        out.write((bodySize ushr 7) and 0x7F)
        out.write(bodySize and 0x7F)
    }

    private fun writeId3Frame(out: ByteArrayOutputStream, id: String, payload: ByteArray, syncSafe: Boolean) {
        out.write(id.toByteArray(Charsets.ISO_8859_1))
        val sz = payload.size
        if (syncSafe) {
            out.write((sz ushr 21) and 0x7F)
            out.write((sz ushr 14) and 0x7F)
            out.write((sz ushr 7) and 0x7F)
            out.write(sz and 0x7F)
        } else {
            out.write((sz ushr 24) and 0xFF)
            out.write((sz ushr 16) and 0xFF)
            out.write((sz ushr 8) and 0xFF)
            out.write(sz and 0xFF)
        }
        out.write(0)
        out.write(0)
        out.write(payload)
    }

    private fun parseId3Frames(body: ByteArray, syncSafe: Boolean): List<Pair<String, ByteArray>> {
        val out = ArrayList<Pair<String, ByteArray>>()
        var pos = 0
        while (pos + 10 <= body.size && body[pos] != 0.toByte()) {
            val id = String(body, pos, 4, Charsets.ISO_8859_1)
            val sz = if (syncSafe) readSyncSafe(body, pos + 4) else readBe32(body, pos + 4)
            pos += 10
            out.add(id to body.copyOfRange(pos, pos + sz))
            pos += sz
        }
        return out
    }

    private fun readBe32(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or
            ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or
            (b[off + 3].toInt() and 0xFF)

    private fun readSyncSafe(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0x7F) shl 21) or
            ((b[off + 1].toInt() and 0x7F) shl 14) or
            ((b[off + 2].toInt() and 0x7F) shl 7) or
            (b[off + 3].toInt() and 0x7F)

    private fun mp4Box(type: String, payload: ByteArray): ByteArray {
        val out = ByteArray(8 + payload.size)
        val sz = 8 + payload.size
        out[0] = ((sz ushr 24) and 0xFF).toByte()
        out[1] = ((sz ushr 16) and 0xFF).toByte()
        out[2] = ((sz ushr 8) and 0xFF).toByte()
        out[3] = (sz and 0xFF).toByte()
        type.toByteArray(Charsets.ISO_8859_1).copyInto(out, 4)
        payload.copyInto(out, 8)
        return out
    }

    private fun buildMinimalMp4(mdatPayload: ByteArray): ByteArray {
        val ftyp = mp4Box("ftyp", "M4A ".toByteArray(Charsets.ISO_8859_1) + ByteArray(4))
        // Dummy stco with 1 entry; compute exact mdat content offset once moov size is known.
        fun makeMoov(mdatContentOffset: Int): ByteArray {
            val stcoPayload = ByteArray(12).apply {
                this[7] = 1 // entry count = 1
                this[8] = ((mdatContentOffset ushr 24) and 0xFF).toByte()
                this[9] = ((mdatContentOffset ushr 16) and 0xFF).toByte()
                this[10] = ((mdatContentOffset ushr 8) and 0xFF).toByte()
                this[11] = (mdatContentOffset and 0xFF).toByte()
            }
            val stbl = mp4Box("stbl", mp4Box("stco", stcoPayload))
            val minf = mp4Box("minf", stbl)
            val mdia = mp4Box("mdia", minf)
            val trak = mp4Box("trak", mdia)
            return mp4Box("moov", trak)
        }
        val probeMoov = makeMoov(0)
        val mdatContentOffset = ftyp.size + probeMoov.size + 8
        val moov = makeMoov(mdatContentOffset)
        val mdat = mp4Box("mdat", mdatPayload)
        return ftyp + moov + mdat
    }

    private fun readFirstStcoOffset(bytes: ByteArray): Int {
        val marker = "stco".toByteArray(Charsets.ISO_8859_1)
        for (i in 0..(bytes.size - 16)) {
            if (bytes[i] == marker[0] && bytes[i + 1] == marker[1] && bytes[i + 2] == marker[2] && bytes[i + 3] == marker[3]) {
                return readBe32(bytes, i + 12)
            }
        }
        error("stco not found")
    }

    private fun countOccurrences(haystack: ByteArray, needle: ByteArray): Int {
        var count = 0
        for (i in 0..(haystack.size - needle.size)) {
            var match = true
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) {
                    match = false
                    break
                }
            }
            if (match) count++
        }
        return count
    }
}
