package com.argon.luvionxt

import com.argon.luvionxt.data.FastAudioTagReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class FastAudioTagReaderTest {

    @Test
    fun parsesFlacStreamInfoAndVorbisComment() {
        val out = ByteArrayOutputStream()
        out.write("fLaC".toByteArray(Charsets.ISO_8859_1))

        // Block 0: STREAMINFO (not last), length = 34
        val streamInfo = ByteArray(34)
        // Sample rate = 44100 (0x0AC44), 20 bits at byte 10..12 upper nibble
        val sr = 44100
        streamInfo[10] = ((sr ushr 12) and 0xFF).toByte()
        streamInfo[11] = ((sr ushr 4) and 0xFF).toByte()
        streamInfo[12] = ((sr and 0x0F) shl 4).toByte()
        // Total samples = 44100 * 120 = 5_292_000 (120 seconds)
        val totalSamples = 44100L * 120L
        streamInfo[13] = ((totalSamples ushr 32) and 0x0F).toByte()
        streamInfo[14] = ((totalSamples ushr 24) and 0xFF).toByte()
        streamInfo[15] = ((totalSamples ushr 16) and 0xFF).toByte()
        streamInfo[16] = ((totalSamples ushr 8) and 0xFF).toByte()
        streamInfo[17] = (totalSamples and 0xFF).toByte()

        out.write(byteArrayOf(0x00, 0x00, 0x00, 34))
        out.write(streamInfo)

        // Block 4: VORBIS_COMMENT (last = 0x84)
        val vc = ByteArrayOutputStream()
        fun writeLe32(v: Int) {
            vc.write(v and 0xFF)
            vc.write((v ushr 8) and 0xFF)
            vc.write((v ushr 16) and 0xFF)
            vc.write((v ushr 24) and 0xFF)
        }
        val vendor = "ReChordTest".toByteArray(Charsets.UTF_8)
        writeLe32(vendor.size)
        vc.write(vendor)
        val comments = listOf(
            "TITLE=Time",
            "ARTIST=Pink Floyd",
            "ALBUM=The Dark Side of the Moon",
            "ALBUMARTIST=Pink Floyd",
            "TRACKNUMBER=4/10",
            "DISCNUMBER=1",
        )
        writeLe32(comments.size)
        for (c in comments) {
            val b = c.toByteArray(Charsets.UTF_8)
            writeLe32(b.size)
            vc.write(b)
        }
        val vcBytes = vc.toByteArray()
        out.write(
            byteArrayOf(
                0x84.toByte(),
                ((vcBytes.size ushr 16) and 0xFF).toByte(),
                ((vcBytes.size ushr 8) and 0xFF).toByte(),
                (vcBytes.size and 0xFF).toByte(),
            ),
        )
        out.write(vcBytes)

        val tags = FastAudioTagReader.readStream(ByteArrayInputStream(out.toByteArray()), "flac")
        assertNotNull(tags)
        assertEquals("Time", tags!!.title)
        assertEquals("Pink Floyd", tags.artist)
        assertEquals("The Dark Side of the Moon", tags.album)
        assertEquals("Pink Floyd", tags.albumArtist)
        assertEquals(120_000L, tags.durationMs)
        assertEquals(4, tags.trackNumber)
        assertEquals(1, tags.discNumber)
    }

    @Test
    fun parsesId3v23Frames() {
        val frames = ByteArrayOutputStream()
        fun writeFrame(id: String, text: String) {
            val textBytes = text.toByteArray(Charsets.UTF_8)
            val size = 1 + textBytes.size
            frames.write(id.toByteArray(Charsets.ISO_8859_1))
            frames.write(byteArrayOf(0, 0, ((size ushr 8) and 0xFF).toByte(), (size and 0xFF).toByte()))
            frames.write(byteArrayOf(0, 0)) // flags
            frames.write(3) // UTF-8 encoding
            frames.write(textBytes)
        }
        writeFrame("TIT2", "Hotel California")
        writeFrame("TPE1", "Eagles")
        writeFrame("TALB", "Hotel California")
        writeFrame("TRCK", "1/9")

        val body = frames.toByteArray()
        val out = ByteArrayOutputStream()
        out.write("ID3".toByteArray(Charsets.ISO_8859_1))
        out.write(byteArrayOf(3, 0, 0)) // v2.3.0, flags=0
        val sz = body.size
        out.write(
            byteArrayOf(
                ((sz ushr 21) and 0x7F).toByte(),
                ((sz ushr 14) and 0x7F).toByte(),
                ((sz ushr 7) and 0x7F).toByte(),
                (sz and 0x7F).toByte(),
            ),
        )
        out.write(body)

        val tags = FastAudioTagReader.readStream(ByteArrayInputStream(out.toByteArray()), "mp3")
        assertNotNull(tags)
        assertEquals("Hotel California", tags!!.title)
        assertEquals("Eagles", tags.artist)
        assertEquals("Hotel California", tags.album)
        assertEquals(1, tags.trackNumber)
    }

    @Test
    fun parsesWavDurationFromFmtAndDataChunks() {
        val out = ByteArrayOutputStream()
        fun writeLe32(v: Int) {
            out.write(v and 0xFF)
            out.write((v ushr 8) and 0xFF)
            out.write((v ushr 16) and 0xFF)
            out.write((v ushr 24) and 0xFF)
        }
        out.write("RIFF".toByteArray(Charsets.ISO_8859_1))
        writeLe32(1000)
        out.write("WAVE".toByteArray(Charsets.ISO_8859_1))
        out.write("fmt ".toByteArray(Charsets.ISO_8859_1))
        writeLe32(16)
        val fmt = ByteArray(16)
        // byteRate = 176400 (44.1kHz * 16-bit * stereo) at offset 8
        val byteRate = 176400
        fmt[8] = (byteRate and 0xFF).toByte()
        fmt[9] = ((byteRate ushr 8) and 0xFF).toByte()
        fmt[10] = ((byteRate ushr 16) and 0xFF).toByte()
        fmt[11] = ((byteRate ushr 24) and 0xFF).toByte()
        out.write(fmt)
        out.write("data".toByteArray(Charsets.ISO_8859_1))
        writeLe32(byteRate * 45) // 45 seconds

        val tags = FastAudioTagReader.readStream(ByteArrayInputStream(out.toByteArray()), "wav")
        assertNotNull(tags)
        assertEquals(45_000L, tags!!.durationMs)
    }

    @Test
    fun parsesFlacEmbeddedPicture() {
        val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4)
        val pic = ByteArrayOutputStream()
        fun writeBe32(v: Int) {
            pic.write((v ushr 24) and 0xFF)
            pic.write((v ushr 16) and 0xFF)
            pic.write((v ushr 8) and 0xFF)
            pic.write(v and 0xFF)
        }
        writeBe32(3) // front cover
        val mime = "image/jpeg".toByteArray(Charsets.ISO_8859_1)
        writeBe32(mime.size)
        pic.write(mime)
        writeBe32(0) // description len
        writeBe32(500); writeBe32(500); writeBe32(24); writeBe32(0)
        writeBe32(fakeJpeg.size)
        pic.write(fakeJpeg)
        val picBytes = pic.toByteArray()

        val out = ByteArrayOutputStream()
        out.write("fLaC".toByteArray(Charsets.ISO_8859_1))
        out.write(
            byteArrayOf(
                0x86.toByte(), // last=1, type=6 (PICTURE)
                ((picBytes.size ushr 16) and 0xFF).toByte(),
                ((picBytes.size ushr 8) and 0xFF).toByte(),
                (picBytes.size and 0xFF).toByte(),
            ),
        )
        out.write(picBytes)

        val extracted = FastAudioTagReader.readEmbeddedPictureStream(ByteArrayInputStream(out.toByteArray()), "flac")
        assertNotNull(extracted)
        assertEquals(fakeJpeg.toList(), extracted!!.toList())
    }

    @Test
    fun hiResAudioDetectionRules() {
        org.junit.Assert.assertFalse(FastAudioTagReader.isHiResAudio("flac", 44_100, 16))
        org.junit.Assert.assertTrue(FastAudioTagReader.isHiResAudio("flac", 44_100, 24))
        org.junit.Assert.assertTrue(FastAudioTagReader.isHiResAudio("flac", 96_000, 16))
        org.junit.Assert.assertTrue(FastAudioTagReader.isHiResAudio("wav", 192_000, 24))
        org.junit.Assert.assertTrue(FastAudioTagReader.isHiResAudio("dsf", null, null))
        org.junit.Assert.assertFalse(FastAudioTagReader.isHiResAudio("mp3", 96_000, 24))
        org.junit.Assert.assertFalse(FastAudioTagReader.isHiResAudio("flac", null, null))
    }

    @Test
    fun parsesGenreYearAndReplayGainHelpers() {
        assertEquals(1999, FastAudioTagReader.parseYear("1999-05-12"))
        assertEquals(2024, FastAudioTagReader.parseYear("2024"))
        org.junit.Assert.assertNull(FastAudioTagReader.parseYear("0"))
        assertEquals("Rock", FastAudioTagReader.cleanId3Genre("(17)Rock"))
        assertEquals("Rock", FastAudioTagReader.cleanId3Genre("(17)"))
        org.junit.Assert.assertNull(FastAudioTagReader.cleanId3Genre("(999)"))
        assertEquals(-6.45f, FastAudioTagReader.parseReplayGainDb("-6.45 dB")!!, 0.001f)
        assertEquals(2.1f, FastAudioTagReader.parseReplayGainDb("+2.10 dB")!!, 0.001f)
        assertEquals(0.98812f, FastAudioTagReader.parseReplayGainPeak("0.98812")!!, 0.0001f)
        org.junit.Assert.assertNull(FastAudioTagReader.parseReplayGainPeak("-1.0"))
    }

    @Test
    fun readFlacFile_seeksPastLargePictureToReadVorbisComment() {
        val temp = java.io.File.createTempFile("rechord-seek-flac", ".flac")
        try {
            val out = ByteArrayOutputStream()
            out.write("fLaC".toByteArray(Charsets.US_ASCII))
            // Block 0: STREAMINFO (not last, 34 bytes) -> 96kHz, 24-bit, 2ch, 480000 samples (5000ms)
            out.write(byteArrayOf(0x00, 0x00, 0x00, 34))
            val si = ByteArray(34)
            // 96000 = 0x17700: top 8 bits = 0x17, next 8 = 0x70, low 4 = 0x0
            si[10] = 0x17
            si[11] = 0x70
            // low 4 bits of sr (0) | (channels-1=1)<<1 | top bit of (bps-1=23=0x17 -> bit4=1)
            si[12] = ((0 shl 4) or (1 shl 1) or 1).toByte()
            // low 4 bits of (bps-1=23 -> 0x7) << 4 | top 4 bits of totalSamples (0)
            si[13] = (0x07 shl 4).toByte()
            val totalSamples = 480_000L
            si[14] = ((totalSamples ushr 24) and 0xFF).toByte()
            si[15] = ((totalSamples ushr 16) and 0xFF).toByte()
            si[16] = ((totalSamples ushr 8) and 0xFF).toByte()
            si[17] = (totalSamples and 0xFF).toByte()
            out.write(si)

            // Block 6: 700 KB PICTURE block (> MAX_HEADER_BYTES = 512 KB!) that streaming skip would walk past
            val picLen = 700 * 1024
            out.write(
                byteArrayOf(
                    0x06,
                    ((picLen ushr 16) and 0xFF).toByte(),
                    ((picLen ushr 8) and 0xFF).toByte(),
                    (picLen and 0xFF).toByte(),
                ),
            )
            out.write(ByteArray(picLen))

            // Block 4: VORBIS_COMMENT (isLast = true)
            val vc = ByteArrayOutputStream()
            fun writeLe32(v: Int) {
                vc.write(v and 0xFF)
                vc.write((v ushr 8) and 0xFF)
                vc.write((v ushr 16) and 0xFF)
                vc.write((v ushr 24) and 0xFF)
            }
            val comments = listOf("TITLE=After Picture", "ARTIST=Seek Artist", "ALBUM=Hi-Res Album", "REPLAYGAIN_TRACK_GAIN=-5.25 dB")
            writeLe32(0) // vendor len
            writeLe32(comments.size)
            for (c in comments) {
                val bytes = c.toByteArray(Charsets.UTF_8)
                writeLe32(bytes.size)
                vc.write(bytes)
            }
            val vcBytes = vc.toByteArray()
            out.write(
                byteArrayOf(
                    (0x80 or 0x04).toByte(),
                    ((vcBytes.size ushr 16) and 0xFF).toByte(),
                    ((vcBytes.size ushr 8) and 0xFF).toByte(),
                    (vcBytes.size and 0xFF).toByte(),
                ),
            )
            out.write(vcBytes)
            temp.writeBytes(out.toByteArray())

            val tags = FastAudioTagReader.readFile(temp)!!
            assertEquals("After Picture", tags.title)
            assertEquals("Seek Artist", tags.artist)
            assertEquals("Hi-Res Album", tags.album)
            assertEquals(96_000, tags.sampleRateHz)
            assertEquals(24, tags.bitsPerSample)
            assertEquals(2, tags.channels)
            assertEquals(5_000L, tags.durationMs)
            assertEquals(-5.25f, tags.replayGainTrackDb!!, 0.01f)
        } finally {
            temp.delete()
        }
    }

    @Test
    fun readMp4File_seeksPastMdatReadsTrailingMoovMvhdAlacAndIlst() {
        val temp = java.io.File.createTempFile("rechord-seek-alac", ".m4a")
        try {
            fun box(type: String, payload: ByteArray): ByteArray {
                val out = ByteArrayOutputStream()
                val size = 8 + payload.size
                out.write(byteArrayOf((size ushr 24).toByte(), (size ushr 16).toByte(), (size ushr 8).toByte(), size.toByte()))
                out.write(type.toByteArray(Charsets.ISO_8859_1))
                out.write(payload)
                return out.toByteArray()
            }
            fun be32Bytes(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())

            val ftyp = box("ftyp", "M4A ".toByteArray(Charsets.ISO_8859_1) + ByteArray(8))
            // 600 KB mdat placed BEFORE moov (streaming 512 KB reader would completely miss moov!)
            val mdat = box("mdat", ByteArray(600 * 1024))

            // mvhd v0: timescale = 1000, duration = 245000 (245s)
            val mvhdPayload = ByteArray(20)
            System.arraycopy(be32Bytes(1_000), 0, mvhdPayload, 12, 4)
            System.arraycopy(be32Bytes(245_000), 0, mvhdPayload, 16, 4)
            val mvhd = box("mvhd", mvhdPayload)

            // ALAC cookie atom (36 bytes total: 8 hdr + 4 ver/flags + 24 ALACSpecificConfig)
            val alacCookiePayload = ByteArray(28)
            alacCookiePayload[9] = 24 // bitDepth (child+17 = payload+9)
            alacCookiePayload[13] = 2 // numChannels (child+21 = payload+13)
            System.arraycopy(be32Bytes(96_000), 0, alacCookiePayload, 24, 4) // sampleRate (child+32 = payload+24)
            val alacCookie = box("alac", alacCookiePayload)

            val alacEntryPayload = ByteArray(28) + alacCookie
            alacEntryPayload[16] = 0
            alacEntryPayload[17] = 2 // channelCount
            alacEntryPayload[18] = 0
            alacEntryPayload[19] = 24 // sampleSize
            val alacEntry = box("alac", alacEntryPayload)
            val stsd = box("stsd", ByteArray(4) + be32Bytes(1) + alacEntry)
            val trak = box("trak", box("mdia", box("minf", box("stbl", stsd))))

            // ilst with title + artist
            fun textAtom(type: String, value: String): ByteArray {
                val dataPayload = ByteArray(8) + value.toByteArray(Charsets.UTF_8)
                return box(type, box("data", dataPayload))
            }
            val ilst = box("ilst", textAtom("\u00A9nam", "Trailing Moov") + textAtom("\u00A9ART", "ALAC Artist"))
            val meta = box("meta", ByteArray(4) + ilst)
            val udta = box("udta", meta)
            val moov = box("moov", mvhd + trak + udta)

            val fileBytes = ByteArrayOutputStream().apply {
                write(ftyp)
                write(mdat)
                write(moov)
            }.toByteArray()
            temp.writeBytes(fileBytes)

            val tags = FastAudioTagReader.readFile(temp)!!
            assertEquals("Trailing Moov", tags.title)
            assertEquals("ALAC Artist", tags.artist)
            assertEquals(245_000L, tags.durationMs)
            assertEquals(96_000, tags.sampleRateHz)
            assertEquals(24, tags.bitsPerSample)
            assertEquals(2, tags.channels)
        } finally {
            temp.delete()
        }
    }
}
