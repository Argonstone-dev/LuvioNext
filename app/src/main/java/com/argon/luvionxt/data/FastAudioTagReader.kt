package com.argon.luvionxt.data

import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.charset.Charset
import java.util.Locale

/**
 * Pure-Kotlin, zero-IPC binary header tag reader for high-speed indexing of
 * large audiophile libraries (FLAC, MP3/ID3v2, DSF, WAV, AIFF).
 *
 * Reading the first few kilobytes directly avoids spawning Android's
 * `MediaMetadataRetriever` binder IPC per file (~0.2 ms vs 15–40 ms per file).
 * Callers fall back to `MediaMetadataRetriever` when this returns null or
 * misses required fields (e.g. M4A/MP4/WV/APE or video-track verification).
 */
object FastAudioTagReader {

    /**
     * Single parser schema version shared by every persistent tag cache
     * (`LocalLibraryIndex` and `SmbTagCache`). Bump whenever header parsing
     * gains new formats, tags, or audio-spec extraction so cached libraries
     * automatically refresh without wiping user data.
     */
    const val SCHEMA_VERSION: Int = 3

    data class FastTags(
        val title: String? = null,
        val artist: String? = null,
        val album: String? = null,
        val albumArtist: String? = null,
        val durationMs: Long? = null,
        val trackNumber: Int? = null,
        val discNumber: Int? = null,
        val sampleRateHz: Int? = null,
        val bitsPerSample: Int? = null,
        val channels: Int? = null,
        val genre: String? = null,
        val year: Int? = null,
        val replayGainTrackDb: Float? = null,
        val replayGainAlbumDb: Float? = null,
        val replayGainTrackPeak: Float? = null,
        val replayGainAlbumPeak: Float? = null,
    )

    private val LOSSLESS_EXTENSIONS = setOf("flac", "wav", "aiff", "aif", "wv", "ape", "alac", "dsf", "dff")
    private val DSD_EXTENSIONS = setOf("dsf", "dff")

    /**
     * Hi-Res rule: lossless format AND (bit depth > 16-bit OR sample rate > 44.1 kHz).
     * DSD (`dsf`/`dff`) is always Hi-Res. Lossy formats never get the badge.
     */
    fun isHiResAudio(extension: String?, sampleRateHz: Int?, bitsPerSample: Int?): Boolean {
        val ext = extension?.lowercase(Locale.ROOT)?.trimStart('.') ?: return false
        if (ext !in LOSSLESS_EXTENSIONS) return false
        if (ext in DSD_EXTENSIONS) return true
        val highBitDepth = bitsPerSample != null && bitsPerSample > 16
        val highSampleRate = sampleRateHz != null && sampleRateHz > 44_100
        return highBitDepth || highSampleRate
    }

    private const val MAX_HEADER_BYTES = 512 * 1024

    fun readFile(file: File): FastTags? {
        val ext = file.extension.lowercase(Locale.ROOT)
        return runCatching {
            when (ext) {
                "flac" -> readFlacFile(file)
                "mp3" -> readMp3File(file)
                "m4a", "mp4", "alac", "aac" -> readMp4File(file)
                else -> FileInputStream(file).use { fis ->
                    BufferedInputStream(fis, 16 * 1024).use { bis ->
                        readStream(bis, ext, file.length())
                    }
                }
            }
        }.getOrNull()
    }

    fun readStream(stream: InputStream, extension: String, fileSize: Long = -1L): FastTags? {
        val ext = extension.lowercase(Locale.ROOT)
        return when (ext) {
            "flac" -> readFlac(stream)
            "mp3" -> readMp3Stream(stream)
            "dsf" -> readDsf(stream, fileSize)
            "wav" -> readWav(stream)
            "aiff", "aif" -> readAiff(stream)
            "ogg", "oga", "opus" -> readOgg(stream)
            "m4a", "mp4", "alac", "aac" -> readMp4(stream)
            else -> null
        }
    }

    /**
     * Fast pure-Kotlin embedded cover art extraction for FLAC (`PICTURE` block
     * type 6) and MP3 (`ID3v2 APIC` frame), avoiding heavy `MediaMetadataRetriever`
     * binder IPC during background thumbnail caching and fast list scrolling.
     */
    fun readEmbeddedPictureFile(file: File, maxBytes: Int = 16 * 1024 * 1024): ByteArray? {
        val ext = file.extension.lowercase(Locale.ROOT)
        if (ext != "flac" && ext != "mp3") return null
        return runCatching {
            FileInputStream(file).use { fis ->
                BufferedInputStream(fis, 32 * 1024).use { bis ->
                    readEmbeddedPictureStream(bis, ext, maxBytes)
                }
            }
        }.getOrNull()
    }

    fun readEmbeddedPictureStream(
        stream: InputStream,
        extension: String,
        maxBytes: Int = 16 * 1024 * 1024,
    ): ByteArray? = when (extension.lowercase(Locale.ROOT)) {
        "flac" -> readFlacPicture(stream, maxBytes)
        "mp3" -> readId3v2Picture(stream, maxBytes)
        else -> null
    }

    private fun readFlacPicture(stream: InputStream, maxBytes: Int): ByteArray? {
        val magic = readExact(stream, 4) ?: return null
        if (magic[0] != 'f'.code.toByte() || magic[1] != 'L'.code.toByte() ||
            magic[2] != 'a'.code.toByte() || magic[3] != 'C'.code.toByte()
        ) return null

        var totalWalked = 4L
        val maxWalk = maxBytes.toLong() + 2L * 1024 * 1024
        while (totalWalked < maxWalk) {
            val blockHeader = readExact(stream, 4) ?: return null
            totalWalked += 4
            val isLast = (blockHeader[0].toInt() and 0x80) != 0
            val blockType = blockHeader[0].toInt() and 0x7F
            val length = ((blockHeader[1].toInt() and 0xFF) shl 16) or
                ((blockHeader[2].toInt() and 0xFF) shl 8) or
                (blockHeader[3].toInt() and 0xFF)

            if (blockType == 6 && length in 32..maxBytes) {
                val payload = readExact(stream, length) ?: return null
                var pos = 4 // picture type
                if (pos + 4 > payload.size) return null
                val mimeLen = be32(payload, pos)
                pos += 4 + mimeLen
                if (mimeLen < 0 || pos + 4 > payload.size) return null
                val descLen = be32(payload, pos)
                pos += 4 + descLen + 16 // desc + width/height/depth/colors
                if (descLen < 0 || pos + 4 > payload.size) return null
                val dataLen = be32(payload, pos)
                pos += 4
                if (dataLen in 1..maxBytes && pos + dataLen <= payload.size) {
                    return payload.copyOfRange(pos, pos + dataLen)
                }
                return null
            } else {
                if (!skipExact(stream, length.toLong())) return null
                totalWalked += length
            }
            if (isLast) break
        }
        return null
    }

    private fun readId3v2Picture(stream: InputStream, maxBytes: Int): ByteArray? {
        val header = readExact(stream, 10) ?: return null
        if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) {
            return null
        }
        val majorVersion = header[3].toInt() and 0xFF
        if (majorVersion !in 3..4) return null
        val flags = header[5].toInt() and 0xFF
        val tagSize = syncSafe32(header, 6)
        if (tagSize <= 0 || tagSize > maxBytes + 512 * 1024) return null

        var remaining = tagSize
        if ((flags and 0x40) != 0 && remaining >= 4) {
            val extHeader = readExact(stream, 4) ?: return null
            val extSize = if (majorVersion == 4) syncSafe32(extHeader, 0) else be32(extHeader, 0)
            val skipBytes = if (majorVersion == 4) extSize - 4 else extSize
            if (skipBytes > 0 && !skipExact(stream, skipBytes.toLong())) return null
            remaining -= (4 + skipBytes.coerceAtLeast(0))
        }

        while (remaining >= 10) {
            val fh = readExact(stream, 10) ?: return null
            remaining -= 10
            if (fh[0] == 0.toByte()) return null
            val frameId = String(fh, 0, 4, Charsets.ISO_8859_1)
            val frameSize = if (majorVersion == 4) syncSafe32(fh, 4) else be32(fh, 4)
            if (frameSize <= 0 || frameSize > remaining) return null
            if (frameId == "APIC" && frameSize in 16..maxBytes) {
                val payload = readExact(stream, frameSize) ?: return null
                val encoding = payload[0].toInt() and 0xFF
                var pos = 1
                // Null-terminated MIME string (ISO-8859-1)
                while (pos < payload.size && payload[pos] != 0.toByte()) pos++
                pos += 1 // null terminator
                if (pos >= payload.size) return null
                pos += 1 // picture type byte
                // Null-terminated description (1-byte null for ISO-8859-1/UTF-8, 2-byte null for UTF-16)
                if (encoding == 1 || encoding == 2) {
                    while (pos + 1 < payload.size && (payload[pos] != 0.toByte() || payload[pos + 1] != 0.toByte())) {
                        pos += 2
                    }
                    pos += 2
                } else {
                    while (pos < payload.size && payload[pos] != 0.toByte()) pos++
                    pos += 1
                }
                if (pos < payload.size) {
                    val imgLen = payload.size - pos
                    if (imgLen in 1..maxBytes) return payload.copyOfRange(pos, payload.size)
                }
                return null
            } else {
                if (!skipExact(stream, frameSize.toLong())) return null
                remaining -= frameSize
            }
        }
        return null
    }

    // ── FLAC (STREAMINFO + VORBIS_COMMENT) ────────────────────────────────

    internal fun readFlac(stream: InputStream): FastTags? {
        val magic = readExact(stream, 4) ?: return null
        if (magic[0] != 'f'.code.toByte() || magic[1] != 'L'.code.toByte() ||
            magic[2] != 'a'.code.toByte() || magic[3] != 'C'.code.toByte()
        ) return null

        var durationMs: Long? = null
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var albumArtist: String? = null
        var trackNumber: Int? = null
        var discNumber: Int? = null
        var sampleRateHz: Int? = null
        var bitsPerSample: Int? = null
        var channels: Int? = null
        var genre: String? = null
        var year: Int? = null
        var rgTrackDb: Float? = null
        var rgAlbumDb: Float? = null
        var rgTrackPeak: Float? = null
        var rgAlbumPeak: Float? = null

        var bytesRead = 4
        while (bytesRead < MAX_HEADER_BYTES) {
            val blockHeader = readExact(stream, 4) ?: break
            bytesRead += 4
            val isLast = (blockHeader[0].toInt() and 0x80) != 0
            val blockType = blockHeader[0].toInt() and 0x7F
            val length = ((blockHeader[1].toInt() and 0xFF) shl 16) or
                ((blockHeader[2].toInt() and 0xFF) shl 8) or
                (blockHeader[3].toInt() and 0xFF)

            if (blockType == 0 && length >= 34) {
                // STREAMINFO: bytes 10..17 pack 20-bit sampleRate, 3-bit channels, 5-bit bps, 36-bit totalSamples.
                // Always read only the 34-byte header and skip any excess so malformed 24-bit lengths
                // cannot trigger a 16 MiB allocation.
                val payload = readExact(stream, 34) ?: break
                if (length > 34 && !skipExact(stream, (length - 34).toLong())) break
                bytesRead += length
                val sampleRate = ((payload[10].toInt() and 0xFF) shl 12) or
                    ((payload[11].toInt() and 0xFF) shl 4) or
                    ((payload[12].toInt() and 0xF0) ushr 4)
                val ch = ((payload[12].toInt() and 0x0E) ushr 1) + 1
                val bps = (((payload[12].toInt() and 0x01) shl 4) or ((payload[13].toInt() and 0xF0) ushr 4)) + 1
                val totalSamples = ((payload[13].toLong() and 0x0F) shl 32) or
                    ((payload[14].toLong() and 0xFF) shl 24) or
                    ((payload[15].toLong() and 0xFF) shl 16) or
                    ((payload[16].toLong() and 0xFF) shl 8) or
                    (payload[17].toLong() and 0xFF)
                if (sampleRate > 0) sampleRateHz = sampleRate
                if (bps in 1..64) bitsPerSample = bps
                if (ch in 1..16) channels = ch
                if (sampleRate > 0 && totalSamples > 0) {
                    durationMs = (totalSamples * 1_000L) / sampleRate
                }
            } else if (blockType == 4 && length in 8..MAX_HEADER_BYTES) {
                // VORBIS_COMMENT
                val payload = readExact(stream, length) ?: break
                bytesRead += length
                val comments = parseVorbisComment(payload)
                title = comments["TITLE"] ?: title
                artist = comments["ARTIST"] ?: artist
                album = comments["ALBUM"] ?: album
                albumArtist = comments["ALBUMARTIST"] ?: comments["ALBUM ARTIST"] ?: albumArtist
                trackNumber = parseNumber(comments["TRACKNUMBER"]) ?: trackNumber
                discNumber = parseNumber(comments["DISCNUMBER"]) ?: discNumber
                genre = comments["GENRE"] ?: genre
                year = parseYear(comments["DATE"] ?: comments["YEAR"] ?: comments["ORIGINALDATE"]) ?: year
                rgTrackDb = parseReplayGainDb(comments["REPLAYGAIN_TRACK_GAIN"]) ?: rgTrackDb
                rgAlbumDb = parseReplayGainDb(comments["REPLAYGAIN_ALBUM_GAIN"]) ?: rgAlbumDb
                rgTrackPeak = parseReplayGainPeak(comments["REPLAYGAIN_TRACK_PEAK"]) ?: rgTrackPeak
                rgAlbumPeak = parseReplayGainPeak(comments["REPLAYGAIN_ALBUM_PEAK"]) ?: rgAlbumPeak
                if (durationMs != null) break // Got both STREAMINFO and VORBIS_COMMENT.
            } else {
                // Skip PADDING, PICTURE, SEEKTABLE, etc. without allocating huge buffers.
                if (!skipExact(stream, length.toLong())) break
                bytesRead += length
            }
            if (isLast) break
        }

        if (title == null && artist == null && album == null && durationMs == null) return null
        return FastTags(
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist,
            durationMs = durationMs,
            trackNumber = trackNumber,
            discNumber = discNumber,
            sampleRateHz = sampleRateHz,
            bitsPerSample = bitsPerSample,
            channels = channels,
            genre = genre,
            year = year,
            replayGainTrackDb = rgTrackDb,
            replayGainAlbumDb = rgAlbumDb,
            replayGainTrackPeak = rgTrackPeak,
            replayGainAlbumPeak = rgAlbumPeak,
        )
    }

    /**
     * Seek-backed FLAC header reader: jumps directly over multi-megabyte `PICTURE`
     * and `PADDING` blocks via `RandomAccessFile.seek` with zero payload reads.
     */
    internal fun readFlacFile(file: File): FastTags? = RandomAccessFile(file, "r").use { raf ->
        val fileLen = raf.length()
        if (fileLen < 42L) return null
        val magic = ByteArray(4)
        raf.readFully(magic)
        if (magic[0] != 'f'.code.toByte() || magic[1] != 'L'.code.toByte() ||
            magic[2] != 'a'.code.toByte() || magic[3] != 'C'.code.toByte()
        ) return null

        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var albumArtist: String? = null
        var durationMs: Long? = null
        var trackNumber: Int? = null
        var discNumber: Int? = null
        var sampleRateHz: Int? = null
        var bitsPerSample: Int? = null
        var channels: Int? = null
        var genre: String? = null
        var year: Int? = null
        var rgTrackDb: Float? = null
        var rgAlbumDb: Float? = null
        var rgTrackPeak: Float? = null
        var rgAlbumPeak: Float? = null
        var gotVorbis = false

        val blockHeader = ByteArray(4)
        var blocksSeen = 0
        while (blocksSeen < 128 && raf.filePointer + 4L <= fileLen) {
            blocksSeen++
            raf.readFully(blockHeader)
            val isLast = (blockHeader[0].toInt() and 0x80) != 0
            val blockType = blockHeader[0].toInt() and 0x7F
            val length = ((blockHeader[1].toInt() and 0xFF) shl 16) or
                ((blockHeader[2].toInt() and 0xFF) shl 8) or
                (blockHeader[3].toInt() and 0xFF)
            val payloadStart = raf.filePointer
            val nextBlock = payloadStart + length.toLong()
            if (nextBlock > fileLen) break

            if (blockType == 0 && length >= 34) {
                val payload = ByteArray(34)
                raf.readFully(payload)
                val sampleRate = ((payload[10].toInt() and 0xFF) shl 12) or
                    ((payload[11].toInt() and 0xFF) shl 4) or
                    ((payload[12].toInt() and 0xF0) ushr 4)
                val ch = ((payload[12].toInt() and 0x0E) ushr 1) + 1
                val bps = (((payload[12].toInt() and 0x01) shl 4) or ((payload[13].toInt() and 0xF0) ushr 4)) + 1
                val totalSamples = ((payload[13].toLong() and 0x0F) shl 32) or
                    ((payload[14].toLong() and 0xFF) shl 24) or
                    ((payload[15].toLong() and 0xFF) shl 16) or
                    ((payload[16].toLong() and 0xFF) shl 8) or
                    (payload[17].toLong() and 0xFF)
                if (sampleRate > 0) sampleRateHz = sampleRate
                if (bps in 1..64) bitsPerSample = bps
                if (ch in 1..16) channels = ch
                if (sampleRate > 0 && totalSamples > 0) {
                    durationMs = (totalSamples * 1_000L) / sampleRate
                }
                if (length > 34) raf.seek(nextBlock)
            } else if (blockType == 4 && length in 8..MAX_HEADER_BYTES) {
                val payload = ByteArray(length)
                raf.readFully(payload)
                val comments = parseVorbisComment(payload)
                title = comments["TITLE"] ?: title
                artist = comments["ARTIST"] ?: artist
                album = comments["ALBUM"] ?: album
                albumArtist = comments["ALBUMARTIST"] ?: comments["ALBUM ARTIST"] ?: albumArtist
                trackNumber = parseNumber(comments["TRACKNUMBER"]) ?: trackNumber
                discNumber = parseNumber(comments["DISCNUMBER"]) ?: discNumber
                genre = comments["GENRE"] ?: genre
                year = parseYear(comments["DATE"] ?: comments["YEAR"] ?: comments["ORIGINALDATE"]) ?: year
                rgTrackDb = parseReplayGainDb(comments["REPLAYGAIN_TRACK_GAIN"]) ?: rgTrackDb
                rgAlbumDb = parseReplayGainDb(comments["REPLAYGAIN_ALBUM_GAIN"]) ?: rgAlbumDb
                rgTrackPeak = parseReplayGainPeak(comments["REPLAYGAIN_TRACK_PEAK"]) ?: rgTrackPeak
                rgAlbumPeak = parseReplayGainPeak(comments["REPLAYGAIN_ALBUM_PEAK"]) ?: rgAlbumPeak
                gotVorbis = true
                if (durationMs != null) break
            } else {
                // O(1) seek past PICTURE, PADDING, SEEKTABLE, APPLICATION, etc.
                raf.seek(nextBlock)
            }
            if (isLast || (durationMs != null && gotVorbis)) break
        }

        if (title == null && artist == null && album == null && durationMs == null) return null
        FastTags(
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist,
            durationMs = durationMs,
            trackNumber = trackNumber,
            discNumber = discNumber,
            sampleRateHz = sampleRateHz,
            bitsPerSample = bitsPerSample,
            channels = channels,
            genre = genre,
            year = year,
            replayGainTrackDb = rgTrackDb,
            replayGainAlbumDb = rgAlbumDb,
            replayGainTrackPeak = rgTrackPeak,
            replayGainAlbumPeak = rgAlbumPeak,
        )
    }

    private fun parseVorbisComment(data: ByteArray): Map<String, String> {
        val result = HashMap<String, String>()
        var offset = 0
        if (data.size < 8) return result
        val vendorLen = le32(data, offset)
        offset += 4
        if (vendorLen < 0 || offset + vendorLen + 4 > data.size) return result
        offset += vendorLen
        val count = le32(data, offset)
        offset += 4
        if (count <= 0 || count > 2048) return result
        for (i in 0 until count) {
            if (offset + 4 > data.size) break
            val len = le32(data, offset)
            offset += 4
            if (len < 0 || offset + len > data.size) break
            val entry = String(data, offset, len, Charsets.UTF_8)
            offset += len
            val eq = entry.indexOf('=')
            if (eq > 0) {
                val key = entry.substring(0, eq).uppercase(Locale.ROOT)
                val value = entry.substring(eq + 1).trim()
                if (value.isNotEmpty() && key !in result) {
                    result[key] = value
                }
            }
        }
        return result
    }

    // ── DSF (DSD Stream File: DSD chunk + fmt chunk + trailing ID3v2) ─────

    internal fun readDsf(stream: InputStream, fileSize: Long): FastTags? {
        val dsdHeader = readExact(stream, 28) ?: return null
        if (dsdHeader[0] != 'D'.code.toByte() || dsdHeader[1] != 'S'.code.toByte() ||
            dsdHeader[2] != 'D'.code.toByte() || dsdHeader[3] != ' '.code.toByte()
        ) return null

        val metadataOffset = le64(dsdHeader, 20)
        val fmtChunk = readExact(stream, 52) ?: return null
        var durationMs: Long? = null
        var sampleRateHz: Int? = null
        var channels: Int? = null
        var bitsPerSample: Int? = null
        if (fmtChunk[0] == 'f'.code.toByte() && fmtChunk[1] == 'm'.code.toByte() &&
            fmtChunk[2] == 't'.code.toByte() && fmtChunk[3] == ' '.code.toByte()
        ) {
            val ch = le32(fmtChunk, 24)
            val sampleFreq = le32(fmtChunk, 28)
            val bps = le32(fmtChunk, 32)
            val sampleCount = le64(fmtChunk, 36)
            if (ch in 1..16) channels = ch
            if (sampleFreq > 0) sampleRateHz = sampleFreq
            if (bps in 1..64) bitsPerSample = bps
            if (sampleFreq > 0 && sampleCount > 0) {
                durationMs = (sampleCount * 1_000L) / sampleFreq
            }
        }

        // If metadataOffset points to a trailing ID3v2 block and fileSize is known,
        // skip to it when small or let caller handle via File seek if huge.
        var id3: FastTags? = null
        if (metadataOffset > 80 && (fileSize <= 0 || metadataOffset < fileSize)) {
            val toSkip = metadataOffset - 80L
            if (toSkip in 0..(128L * 1024 * 1024) && skipExact(stream, toSkip)) {
                id3 = readId3v2(stream)
            }
        }

        if (id3 == null && durationMs == null && sampleRateHz == null) return null
        return (id3 ?: FastTags()).copy(
            durationMs = durationMs ?: id3?.durationMs,
            sampleRateHz = sampleRateHz ?: id3?.sampleRateHz,
            channels = channels ?: id3?.channels,
            bitsPerSample = bitsPerSample ?: id3?.bitsPerSample,
        )
    }

    // ── ID3v2.3 / ID3v2.4 + MPEG Audio Frame Header (MP3, DSF trailing tag) ──

    private val MP3_WANTED_FRAMES = setOf(
        "TIT2", "TPE1", "TALB", "TPE2", "TRCK", "TPOS", "TCON", "TDRC", "TYER", "TDOR", "TORY", "TXXX",
    )

    /**
     * Seek-backed MP3 reader: O(1)-seeks past large `APIC` artwork/padding frames so
     * `TCON`/`TDRC`/`TYER` placed after multi-MB covers are never truncated, then
     * inspects the first valid MPEG audio frame header for exact sample rate & channels.
     */
    internal fun readMp3File(file: File): FastTags? = RandomAccessFile(file, "r").use { raf ->
        val fileLen = raf.length()
        if (fileLen < 4L) return null

        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var albumArtist: String? = null
        var trackNumber: Int? = null
        var discNumber: Int? = null
        var genre: String? = null
        var primaryYear: Int? = null
        var fallbackYear: Int? = null
        var rgTrackDb: Float? = null
        var rgAlbumDb: Float? = null
        var rgTrackPeak: Float? = null
        var rgAlbumPeak: Float? = null
        var audioOffset = 0L

        if (fileLen >= 10L) {
            val header = ByteArray(10)
            raf.readFully(header)
            if (header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte()) {
                val majorVersion = header[3].toInt() and 0xFF
                val flags = header[5].toInt() and 0xFF
                val tagSize = syncSafe32(header, 6)
                if (tagSize > 0) {
                    val tagEnd = minOf(10L + tagSize.toLong(), fileLen)
                    audioOffset = tagEnd
                    if (majorVersion in 3..4) {
                        var pos = 10L
                        if ((flags and 0x40) != 0 && pos + 4L <= tagEnd) {
                            val extBuf = ByteArray(4)
                            raf.seek(pos)
                            raf.readFully(extBuf)
                            val extSize = if (majorVersion == 4) syncSafe32(extBuf, 0) else be32(extBuf, 0)
                            val extSkip = if (majorVersion == 4) extSize.toLong() else extSize.toLong() + 4L
                            if (extSkip > 0L) pos = minOf(pos + extSkip, tagEnd)
                        }
                        val frameHeader = ByteArray(10)
                        var framesRead = 0
                        while (pos + 10L <= tagEnd && framesRead < 512) {
                            framesRead++
                            raf.seek(pos)
                            raf.readFully(frameHeader)
                            if (frameHeader[0] == 0.toByte()) break
                            val frameId = String(frameHeader, 0, 4, Charsets.ISO_8859_1)
                            val frameSize = if (majorVersion == 4) syncSafe32(frameHeader, 4) else be32(frameHeader, 4)
                            val payloadStart = pos + 10L
                            val nextPos = payloadStart + frameSize.toLong()
                            if (frameSize <= 0 || nextPos > tagEnd) break
                            if (frameId in MP3_WANTED_FRAMES && frameSize <= 65_536) {
                                val payload = ByteArray(frameSize)
                                raf.readFully(payload)
                                when (frameId) {
                                    "TIT2" -> decodeId3Text(payload, 0, frameSize)?.let { title = it }
                                    "TPE1" -> decodeId3Text(payload, 0, frameSize)?.let { artist = it }
                                    "TALB" -> decodeId3Text(payload, 0, frameSize)?.let { album = it }
                                    "TPE2" -> decodeId3Text(payload, 0, frameSize)?.let { albumArtist = it }
                                    "TRCK" -> parseNumber(decodeId3Text(payload, 0, frameSize))?.let { trackNumber = it }
                                    "TPOS" -> parseNumber(decodeId3Text(payload, 0, frameSize))?.let { discNumber = it }
                                    "TCON" -> cleanId3Genre(decodeId3Text(payload, 0, frameSize))?.let { genre = it }
                                    "TDRC", "TYER" -> parseYear(decodeId3Text(payload, 0, frameSize))?.let { primaryYear = it }
                                    "TDOR", "TORY" -> parseYear(decodeId3Text(payload, 0, frameSize))?.let { fallbackYear = it }
                                    "TXXX" -> decodeId3Txxx(payload, 0, frameSize)?.let { (desc, value) ->
                                        when (desc.uppercase(Locale.ROOT)) {
                                            "REPLAYGAIN_TRACK_GAIN" -> parseReplayGainDb(value)?.let { rgTrackDb = it }
                                            "REPLAYGAIN_ALBUM_GAIN" -> parseReplayGainDb(value)?.let { rgAlbumDb = it }
                                            "REPLAYGAIN_TRACK_PEAK" -> parseReplayGainPeak(value)?.let { rgTrackPeak = it }
                                            "REPLAYGAIN_ALBUM_PEAK" -> parseReplayGainPeak(value)?.let { rgAlbumPeak = it }
                                        }
                                    }
                                }
                            }
                            pos = nextPos
                        }
                    }
                }
            }
        }

        var sampleRateHz: Int? = null
        var channels: Int? = null
        if (audioOffset < fileLen) {
            val scanLen = minOf(16L * 1024L, fileLen - audioOffset).toInt()
            if (scanLen >= 4) {
                val audioBuf = ByteArray(scanLen)
                raf.seek(audioOffset)
                raf.readFully(audioBuf)
                parseMpegFrameHeader(audioBuf, 0, audioBuf.size)?.let { (sr, ch) ->
                    sampleRateHz = sr
                    channels = ch
                }
            }
        }

        val year = primaryYear ?: fallbackYear
        if (title == null && artist == null && album == null && albumArtist == null &&
            genre == null && year == null && sampleRateHz == null &&
            rgTrackDb == null && rgAlbumDb == null
        ) return null
        FastTags(
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist,
            trackNumber = trackNumber,
            discNumber = discNumber,
            sampleRateHz = sampleRateHz,
            channels = channels,
            genre = genre,
            year = year,
            replayGainTrackDb = rgTrackDb,
            replayGainAlbumDb = rgAlbumDb,
            replayGainTrackPeak = rgTrackPeak,
            replayGainAlbumPeak = rgAlbumPeak,
        )
    }

    internal fun readMp3Stream(stream: InputStream): FastTags? {
        val header = readExact(stream, 10) ?: return null
        if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) {
            val tail = readUpTo(stream, 16 * 1024 - 10)
            val combined = ByteArray(header.size + tail.size)
            System.arraycopy(header, 0, combined, 0, header.size)
            System.arraycopy(tail, 0, combined, header.size, tail.size)
            val (sr, ch) = parseMpegFrameHeader(combined, 0, combined.size) ?: return null
            return FastTags(sampleRateHz = sr, channels = ch)
        }
        val majorVersion = header[3].toInt() and 0xFF
        val flags = header[5].toInt() and 0xFF
        val tagSize = syncSafe32(header, 6)
        if (tagSize <= 0) return null

        val readLimit = tagSize.coerceAtMost(MAX_HEADER_BYTES)
        val body = readExact(stream, readLimit) ?: return null
        val tags = if (majorVersion in 3..4) parseId3v2Body(body, majorVersion, flags) else null

        val remainingTag = (tagSize - readLimit).toLong()
        var mpegSpec: Pair<Int, Int>? = null
        if (remainingTag <= 0L || (remainingTag <= 16L * 1024 * 1024 && skipExact(stream, remainingTag))) {
            val audioBuf = readUpTo(stream, 16 * 1024)
            mpegSpec = parseMpegFrameHeader(audioBuf, 0, audioBuf.size)
        }

        if (tags == null && mpegSpec == null) return null
        return (tags ?: FastTags()).copy(
            sampleRateHz = mpegSpec?.first ?: tags?.sampleRateHz,
            channels = mpegSpec?.second ?: tags?.channels,
        )
    }

    internal fun readId3v2(stream: InputStream): FastTags? {
        val header = readExact(stream, 10) ?: return null
        if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) {
            return null
        }
        val majorVersion = header[3].toInt() and 0xFF
        if (majorVersion !in 3..4) return null
        val flags = header[5].toInt() and 0xFF
        val tagSize = syncSafe32(header, 6)
        if (tagSize <= 0) return null

        val readLimit = tagSize.coerceAtMost(MAX_HEADER_BYTES)
        val body = readExact(stream, readLimit) ?: return null
        return parseId3v2Body(body, majorVersion, flags)
    }

    private fun parseId3v2Body(body: ByteArray, majorVersion: Int, flags: Int): FastTags? {
        var offset = 0
        // Skip extended header if present (guard against negative/corrupt 32-bit sizes).
        if ((flags and 0x40) != 0 && offset + 4 <= body.size) {
            val extSize = if (majorVersion == 4) syncSafe32(body, offset) else be32(body, offset)
            val extSkip = if (majorVersion == 4) extSize.toLong() else extSize.toLong() + 4L
            if (extSkip !in 1L..body.size.toLong()) return null
            offset = extSkip.toInt()
        }

        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var albumArtist: String? = null
        var trackNumber: Int? = null
        var discNumber: Int? = null
        var genre: String? = null
        var primaryYear: Int? = null
        var fallbackYear: Int? = null
        var rgTrackDb: Float? = null
        var rgAlbumDb: Float? = null
        var rgTrackPeak: Float? = null
        var rgAlbumPeak: Float? = null

        while (offset + 10 <= body.size) {
            if (body[offset] == 0.toByte()) break // Padding reached.
            val frameId = String(body, offset, 4, Charsets.ISO_8859_1)
            val frameSize = if (majorVersion == 4) syncSafe32(body, offset + 4) else be32(body, offset + 4)
            offset += 10
            if (frameSize <= 0 || frameSize > body.size - offset) break

            when (frameId) {
                "TIT2" -> decodeId3Text(body, offset, frameSize)?.let { title = it }
                "TPE1" -> decodeId3Text(body, offset, frameSize)?.let { artist = it }
                "TALB" -> decodeId3Text(body, offset, frameSize)?.let { album = it }
                "TPE2" -> decodeId3Text(body, offset, frameSize)?.let { albumArtist = it }
                "TRCK" -> parseNumber(decodeId3Text(body, offset, frameSize))?.let { trackNumber = it }
                "TPOS" -> parseNumber(decodeId3Text(body, offset, frameSize))?.let { discNumber = it }
                "TCON" -> cleanId3Genre(decodeId3Text(body, offset, frameSize))?.let { genre = it }
                "TDRC", "TYER" -> parseYear(decodeId3Text(body, offset, frameSize))?.let { primaryYear = it }
                "TDOR", "TORY" -> parseYear(decodeId3Text(body, offset, frameSize))?.let { fallbackYear = it }
                "TXXX" -> decodeId3Txxx(body, offset, frameSize)?.let { (desc, value) ->
                    when (desc.uppercase(Locale.ROOT)) {
                        "REPLAYGAIN_TRACK_GAIN" -> parseReplayGainDb(value)?.let { rgTrackDb = it }
                        "REPLAYGAIN_ALBUM_GAIN" -> parseReplayGainDb(value)?.let { rgAlbumDb = it }
                        "REPLAYGAIN_TRACK_PEAK" -> parseReplayGainPeak(value)?.let { rgTrackPeak = it }
                        "REPLAYGAIN_ALBUM_PEAK" -> parseReplayGainPeak(value)?.let { rgAlbumPeak = it }
                    }
                }
            }
            offset += frameSize
        }

        val year = primaryYear ?: fallbackYear
        if (title == null && artist == null && album == null && albumArtist == null &&
            genre == null && year == null && rgTrackDb == null && rgAlbumDb == null
        ) return null
        return FastTags(
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist,
            trackNumber = trackNumber,
            discNumber = discNumber,
            genre = genre,
            year = year,
            replayGainTrackDb = rgTrackDb,
            replayGainAlbumDb = rgAlbumDb,
            replayGainTrackPeak = rgTrackPeak,
            replayGainAlbumPeak = rgAlbumPeak,
        )
    }

    /**
     * Extracts `(sampleRateHz, channels)` from the first valid MPEG audio frame header.
     * Prefers a match confirmed by a second consecutive frame sync at the computed frame length
     * to avoid false positives inside padding or trailing metadata.
     */
    private fun parseMpegFrameHeader(buf: ByteArray, start: Int, end: Int): Pair<Int, Int>? {
        var firstCandidate: Pair<Int, Int>? = null
        var i = start
        while (i + 4 <= end) {
            if ((buf[i].toInt() and 0xFF) == 0xFF && (buf[i + 1].toInt() and 0xE0) == 0xE0) {
                val b1 = buf[i + 1].toInt() and 0xFF
                val b2 = buf[i + 2].toInt() and 0xFF
                val b3 = buf[i + 3].toInt() and 0xFF
                val versionBits = (b1 ushr 3) and 0x03
                val layerBits = (b1 ushr 1) and 0x03
                val bitrateIdx = (b2 ushr 4) and 0x0F
                val srIdx = (b2 ushr 2) and 0x03
                val padding = (b2 ushr 1) and 0x01
                if (versionBits != 1 && layerBits != 0 && bitrateIdx in 1..14 && srIdx in 0..2) {
                    val sampleRate = when (versionBits) {
                        3 -> MPEG1_SAMPLE_RATES[srIdx]
                        2 -> MPEG2_SAMPLE_RATES[srIdx]
                        else -> MPEG25_SAMPLE_RATES[srIdx]
                    }
                    val channels = if (((b3 ushr 6) and 0x03) == 3) 1 else 2
                    val bitrateKbps = mpegBitrateKbps(versionBits, layerBits, bitrateIdx)
                    if (bitrateKbps > 0) {
                        val frameLen = when (layerBits) {
                            3 -> ((12 * bitrateKbps * 1000) / sampleRate + padding) * 4 // Layer I
                            2 -> (144 * bitrateKbps * 1000) / sampleRate + padding // Layer II
                            else -> ((if (versionBits == 3) 144 else 72) * bitrateKbps * 1000) / sampleRate + padding // Layer III
                        }
                        if (frameLen >= 24) {
                            if (firstCandidate == null) firstCandidate = sampleRate to channels
                            val next = i + frameLen
                            if (next + 4 <= end &&
                                (buf[next].toInt() and 0xFF) == 0xFF &&
                                (buf[next + 1].toInt() and 0xE0) == 0xE0
                            ) {
                                val nb1 = buf[next + 1].toInt() and 0xFF
                                val nb2 = buf[next + 2].toInt() and 0xFF
                                val nVersion = (nb1 ushr 3) and 0x03
                                val nLayer = (nb1 ushr 1) and 0x03
                                val nBitrate = (nb2 ushr 4) and 0x0F
                                val nSr = (nb2 ushr 2) and 0x03
                                if (nVersion == versionBits && nLayer == layerBits && nSr == srIdx && nBitrate in 1..14) {
                                    return sampleRate to channels
                                }
                            }
                        }
                    }
                }
            }
            i++
        }
        return firstCandidate
    }

    private fun mpegBitrateKbps(versionBits: Int, layerBits: Int, idx: Int): Int {
        if (idx !in 1..14) return 0
        return when {
            versionBits == 3 && layerBits == 3 -> MPEG1_L1_BITRATES[idx]
            versionBits == 3 && layerBits == 2 -> MPEG1_L2_BITRATES[idx]
            versionBits == 3 && layerBits == 1 -> MPEG1_L3_BITRATES[idx]
            layerBits == 3 -> MPEG2_L1_BITRATES[idx]
            else -> MPEG2_L23_BITRATES[idx]
        }
    }

    private fun decodeId3Text(data: ByteArray, offset: Int, length: Int): String? {
        if (length <= 1) return null
        val encoding = data[offset].toInt() and 0xFF
        val textOffset = offset + 1
        val textLen = length - 1
        val charset: Charset = when (encoding) {
            0 -> Charsets.ISO_8859_1
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            3 -> Charsets.UTF_8
            else -> Charsets.UTF_8
        }
        return runCatching {
            String(data, textOffset, textLen, charset)
                .trim { it == '\u0000' || it.isWhitespace() }
                .takeIf { it.isNotEmpty() && it != "<unknown>" }
        }.getOrNull()
    }

    // ── WAV (RIFF fmt + data + LIST/INFO) ─────────────────────────────────

    internal fun readWav(stream: InputStream): FastTags? {
        val riff = readExact(stream, 12) ?: return null
        if (String(riff, 0, 4, Charsets.ISO_8859_1) != "RIFF" ||
            String(riff, 8, 4, Charsets.ISO_8859_1) != "WAVE"
        ) return null

        var byteRate = 0
        var dataSize = 0L
        var sampleRateHz: Int? = null
        var bitsPerSample: Int? = null
        var channels: Int? = null
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var trackNumber: Int? = null
        var genre: String? = null
        var year: Int? = null

        var scanned = 12
        while (scanned < MAX_HEADER_BYTES) {
            val chunkHeader = readExact(stream, 8) ?: break
            scanned += 8
            val chunkId = String(chunkHeader, 0, 4, Charsets.ISO_8859_1)
            val chunkSize = le32(chunkHeader, 4).toLong() and 0xFFFFFFFFL
            val paddedSize = chunkSize + (chunkSize and 1L)

            when (chunkId) {
                "fmt " -> if (chunkSize >= 16 && chunkSize <= 4096) {
                    val fmt = readExact(stream, chunkSize.toInt()) ?: break
                    val ch = (fmt[2].toInt() and 0xFF) or ((fmt[3].toInt() and 0xFF) shl 8)
                    val sr = le32(fmt, 4)
                    byteRate = le32(fmt, 8)
                    val bps = (fmt[14].toInt() and 0xFF) or ((fmt[15].toInt() and 0xFF) shl 8)
                    if (ch in 1..16) channels = ch
                    if (sr > 0) sampleRateHz = sr
                    if (bps in 1..64) bitsPerSample = bps
                    if (paddedSize > chunkSize) skipExact(stream, paddedSize - chunkSize)
                    scanned += paddedSize.toInt()
                } else {
                    if (!skipExact(stream, paddedSize)) break
                    scanned += paddedSize.toInt()
                }
                "data" -> {
                    dataSize = chunkSize
                    break // Audio payload reached; duration can be computed.
                }
                "LIST" -> if (chunkSize in 4..65536) {
                    val listData = readExact(stream, chunkSize.toInt()) ?: break
                    if (paddedSize > chunkSize) skipExact(stream, paddedSize - chunkSize)
                    scanned += paddedSize.toInt()
                    if (String(listData, 0, 4, Charsets.ISO_8859_1) == "INFO") {
                        var pos = 4
                        while (pos + 8 <= listData.size) {
                            val id = String(listData, pos, 4, Charsets.ISO_8859_1)
                            val sz = le32(listData, pos + 4)
                            pos += 8
                            if (sz < 0 || pos + sz > listData.size) break
                            val value = String(listData, pos, sz, Charsets.UTF_8)
                                .trim { it == '\u0000' || it.isWhitespace() }
                                .takeIf { it.isNotEmpty() }
                            when (id) {
                                "INAM" -> title = value ?: title
                                "IART" -> artist = value ?: artist
                                "IPRD" -> album = value ?: album
                                "ITRK" -> trackNumber = parseNumber(value) ?: trackNumber
                                "IGNR" -> genre = value ?: genre
                                "ICRD" -> year = parseYear(value) ?: year
                            }
                            pos += sz + (sz and 1)
                        }
                    }
                } else {
                    if (!skipExact(stream, paddedSize)) break
                    scanned += paddedSize.toInt()
                }
                else -> {
                    if (!skipExact(stream, paddedSize)) break
                    scanned += paddedSize.toInt()
                }
            }
        }

        val durationMs = if (byteRate > 0 && dataSize > 0) (dataSize * 1_000L) / byteRate else null
        if (durationMs == null && title == null && artist == null && album == null) return null
        return FastTags(
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            trackNumber = trackNumber,
            sampleRateHz = sampleRateHz,
            bitsPerSample = bitsPerSample,
            channels = channels,
            genre = genre,
            year = year,
        )
    }

    // ── AIFF (FORM COMM duration) ─────────────────────────────────────────

    internal fun readAiff(stream: InputStream): FastTags? {
        val form = readExact(stream, 12) ?: return null
        val magic = String(form, 0, 4, Charsets.ISO_8859_1)
        val formType = String(form, 8, 4, Charsets.ISO_8859_1)
        if (magic != "FORM" || (formType != "AIFF" && formType != "AIFC")) return null

        var durationMs: Long? = null
        var sampleRateHz: Int? = null
        var bitsPerSample: Int? = null
        var channels: Int? = null
        var title: String? = null
        var artist: String? = null
        var scanned = 12
        while (scanned < MAX_HEADER_BYTES) {
            val chunkHeader = readExact(stream, 8) ?: break
            scanned += 8
            val chunkId = String(chunkHeader, 0, 4, Charsets.ISO_8859_1)
            val chunkSize = be32(chunkHeader, 4).toLong() and 0xFFFFFFFFL
            val paddedSize = chunkSize + (chunkSize and 1L)
            when (chunkId) {
                "COMM" -> if (chunkSize >= 18 && chunkSize <= 4096) {
                    val comm = readExact(stream, chunkSize.toInt()) ?: break
                    val ch = ((comm[0].toInt() and 0xFF) shl 8) or (comm[1].toInt() and 0xFF)
                    val sampleFrames = be32(comm, 2).toLong() and 0xFFFFFFFFL
                    val bps = ((comm[6].toInt() and 0xFF) shl 8) or (comm[7].toInt() and 0xFF)
                    val sampleRate = parseExtended80(comm, 8)
                    if (ch in 1..16) channels = ch
                    if (bps in 1..64) bitsPerSample = bps
                    if (sampleRate > 0.0) sampleRateHz = sampleRate.toInt()
                    if (sampleFrames > 0 && sampleRate > 0.0) {
                        durationMs = ((sampleFrames.toDouble() / sampleRate) * 1_000.0).toLong()
                    }
                    if (paddedSize > chunkSize) skipExact(stream, paddedSize - chunkSize)
                    scanned += paddedSize.toInt()
                } else {
                    if (!skipExact(stream, paddedSize)) break
                    scanned += paddedSize.toInt()
                }
                "NAME" -> if (chunkSize in 1..4096) {
                    val raw = readExact(stream, chunkSize.toInt()) ?: break
                    title = String(raw, Charsets.UTF_8).trim { it == '\u0000' || it.isWhitespace() }.ifEmpty { null }
                    if (paddedSize > chunkSize) skipExact(stream, paddedSize - chunkSize)
                    scanned += paddedSize.toInt()
                } else {
                    if (!skipExact(stream, paddedSize)) break
                    scanned += paddedSize.toInt()
                }
                "AUTH" -> if (chunkSize in 1..4096) {
                    val raw = readExact(stream, chunkSize.toInt()) ?: break
                    artist = String(raw, Charsets.UTF_8).trim { it == '\u0000' || it.isWhitespace() }.ifEmpty { null }
                    if (paddedSize > chunkSize) skipExact(stream, paddedSize - chunkSize)
                    scanned += paddedSize.toInt()
                } else {
                    if (!skipExact(stream, paddedSize)) break
                    scanned += paddedSize.toInt()
                }
                "SSND" -> break
                else -> {
                    if (!skipExact(stream, paddedSize)) break
                    scanned += paddedSize.toInt()
                }
            }
        }
        if (durationMs == null && title == null && artist == null) return null
        return FastTags(
            title = title,
            artist = artist,
            durationMs = durationMs,
            sampleRateHz = sampleRateHz,
            bitsPerSample = bitsPerSample,
            channels = channels,
        )
    }

    // ── Ogg Vorbis / Opus (OggS pages -> VorbisComment / OpusTags) ───────

    internal fun readOgg(stream: InputStream): FastTags? {
        val buf = readUpTo(stream, 64 * 1024)
        if (buf.size < 32) return null
        if (buf[0] != 'O'.code.toByte() || buf[1] != 'g'.code.toByte() ||
            buf[2] != 'g'.code.toByte() || buf[3] != 'S'.code.toByte()
        ) return null

        var sampleRateHz: Int? = null
        var channels: Int? = null
        val opusHeadIdx = indexOfBytes(
            buf,
            byteArrayOf('O'.code.toByte(), 'p'.code.toByte(), 'u'.code.toByte(), 's'.code.toByte(), 'H'.code.toByte(), 'e'.code.toByte(), 'a'.code.toByte(), 'd'.code.toByte()),
        )
        if (opusHeadIdx >= 0 && opusHeadIdx + 16 <= buf.size) {
            val ch = buf[opusHeadIdx + 9].toInt() and 0xFF
            if (ch in 1..16) channels = ch
            // Per RFC 7845, Ogg Opus always decodes at 48 kHz.
            sampleRateHz = 48_000
        } else {
            val vorbisIdIdx = indexOfBytes(
                buf,
                byteArrayOf(0x01, 'v'.code.toByte(), 'o'.code.toByte(), 'r'.code.toByte(), 'b'.code.toByte(), 'i'.code.toByte(), 's'.code.toByte()),
            )
            if (vorbisIdIdx >= 0 && vorbisIdIdx + 16 <= buf.size) {
                val ch = buf[vorbisIdIdx + 11].toInt() and 0xFF
                val sr = le32(buf, vorbisIdIdx + 12)
                if (ch in 1..16) channels = ch
                if (sr in 8_000..768_000) sampleRateHz = sr
            }
        }

        val opusIdx = indexOfBytes(buf, byteArrayOf('O'.code.toByte(), 'p'.code.toByte(), 'u'.code.toByte(), 's'.code.toByte(), 'T'.code.toByte(), 'a'.code.toByte(), 'g'.code.toByte(), 's'.code.toByte()))
        val vorbisIdx = if (opusIdx < 0) indexOfBytes(buf, byteArrayOf(0x03, 'v'.code.toByte(), 'o'.code.toByte(), 'r'.code.toByte(), 'b'.code.toByte(), 'i'.code.toByte(), 's'.code.toByte())) else -1
        val commentOffset = when {
            opusIdx >= 0 -> opusIdx + 8
            vorbisIdx >= 0 -> vorbisIdx + 7
            else -> -1
        }
        val comments = if (commentOffset >= 0 && commentOffset + 8 <= buf.size) {
            parseVorbisComment(buf.copyOfRange(commentOffset, buf.size))
        } else {
            emptyMap()
        }
        if (comments.isEmpty() && sampleRateHz == null) return null

        val r128Track = comments["R128_TRACK_GAIN"]?.trim()?.toIntOrNull()?.let { it / 256.0f + 5.0f }
        val r128Album = comments["R128_ALBUM_GAIN"]?.trim()?.toIntOrNull()?.let { it / 256.0f + 5.0f }
        return FastTags(
            title = comments["TITLE"],
            artist = comments["ARTIST"],
            album = comments["ALBUM"],
            albumArtist = comments["ALBUMARTIST"] ?: comments["ALBUM ARTIST"],
            trackNumber = parseNumber(comments["TRACKNUMBER"]),
            discNumber = parseNumber(comments["DISCNUMBER"]),
            sampleRateHz = sampleRateHz,
            channels = channels,
            genre = comments["GENRE"],
            year = parseYear(comments["DATE"] ?: comments["YEAR"] ?: comments["ORIGINALDATE"]),
            replayGainTrackDb = parseReplayGainDb(comments["REPLAYGAIN_TRACK_GAIN"]) ?: r128Track,
            replayGainAlbumDb = parseReplayGainDb(comments["REPLAYGAIN_ALBUM_GAIN"]) ?: r128Album,
            replayGainTrackPeak = parseReplayGainPeak(comments["REPLAYGAIN_TRACK_PEAK"]),
            replayGainAlbumPeak = parseReplayGainPeak(comments["REPLAYGAIN_ALBUM_PEAK"]),
        )
    }

    // ── MP4 / M4A / ALAC (seek-backed moov + mvhd + stsd + ilst) ─────────

    /**
     * Seek-backed MP4/M4A/ALAC reader: jumps straight past `mdat` in O(1) without
     * allocating a 512 KB header buffer, supports trailing `moov` boxes, and reads
     * `mvhd` duration, `stsd` (`alac`/`mp4a`) sample rate/bit depth/channels, and `ilst` tags.
     */
    internal fun readMp4File(file: File): FastTags? = RandomAccessFile(file, "r").use { raf ->
        val fileLen = raf.length()
        if (fileLen < 16L) return null

        var durationMs: Long? = null
        var sampleRateHz: Int? = null
        var bitsPerSample: Int? = null
        var channels: Int? = null
        var ilstTags: FastTags? = null
        val header = ByteArray(16)

        fun readBoxHeader(offset: Long, limit: Long): Triple<String, Long, Long>? {
            if (offset + 8L > limit) return null
            raf.seek(offset)
            raf.readFully(header, 0, 8)
            val size32 = be32(header, 0).toLong() and 0xFFFFFFFFL
            val type = String(header, 4, 4, Charsets.ISO_8859_1)
            return when (size32) {
                0L -> Triple(type, offset + 8L, limit)
                1L -> {
                    if (offset + 16L > limit) return null
                    raf.readFully(header, 8, 8)
                    val size64 = be64(header, 8)
                    if (size64 < 16L || offset + size64 > limit) return null
                    Triple(type, offset + 16L, offset + size64)
                }
                else -> {
                    if (size32 < 8L || offset + size32 > limit) return null
                    Triple(type, offset + 8L, offset + size32)
                }
            }
        }

        fun parseMvhd(payloadStart: Long, end: Long) {
            val len = (end - payloadStart).toInt()
            if (len < 20) return
            val buf = ByteArray(minOf(len, 36))
            raf.seek(payloadStart)
            raf.readFully(buf)
            val version = buf[0].toInt() and 0xFF
            if (version == 0 && buf.size >= 20) {
                val timescale = be32(buf, 12).toLong() and 0xFFFFFFFFL
                val duration = be32(buf, 16).toLong() and 0xFFFFFFFFL
                if (timescale > 0L && duration > 0L) durationMs = (duration * 1_000L) / timescale
            } else if (version == 1 && buf.size >= 32) {
                val timescale = be32(buf, 20).toLong() and 0xFFFFFFFFL
                val duration = be64(buf, 24)
                if (timescale > 0L && duration > 0L && duration < Long.MAX_VALUE / 1_000L) {
                    durationMs = (duration * 1_000L) / timescale
                }
            }
        }

        fun parseStsd(payloadStart: Long, end: Long) {
            val len = (end - payloadStart).toInt()
            if (len < 16 || len > 64 * 1024) return
            val buf = ByteArray(len)
            raf.seek(payloadStart)
            raf.readFully(buf)
            parseMp4StsdPayload(buf, 0, buf.size)?.let { (sr, bps, ch) ->
                if (sr != null) sampleRateHz = sr
                if (bps != null) bitsPerSample = bps
                if (ch != null) channels = ch
            }
        }

        fun parseIlstFromFile(start: Long, end: Long): FastTags? {
            var title: String? = null
            var artist: String? = null
            var album: String? = null
            var albumArtist: String? = null
            var genre: String? = null
            var year: Int? = null
            var trackNumber: Int? = null
            var discNumber: Int? = null
            var rgTrackDb: Float? = null
            var rgAlbumDb: Float? = null
            var rgTrackPeak: Float? = null
            var rgAlbumPeak: Float? = null

            var pos = start
            var atoms = 0
            while (pos + 8L <= end && atoms < 256) {
                atoms++
                val atom = readBoxHeader(pos, end) ?: break
                val (atomType, atomPayload, atomEnd) = atom
                val payloadLen = atomEnd - atomPayload
                // Skip `covr` (embedded artwork, often multi-MB) and oversized binary atoms via O(1) seek
                // so text tags placed after artwork are still read with minimal heap allocation.
                if (atomType != "covr" && payloadLen in 1L..32_768L) {
                    val buf = ByteArray(payloadLen.toInt())
                    raf.seek(atomPayload)
                    raf.readFully(buf)
                    when (atomType) {
                        "\u00A9nam" -> readMp4DataText(buf, 0, buf.size)?.let { title = it }
                        "\u00A9ART" -> readMp4DataText(buf, 0, buf.size)?.let { artist = it }
                        "\u00A9alb" -> readMp4DataText(buf, 0, buf.size)?.let { album = it }
                        "aART" -> readMp4DataText(buf, 0, buf.size)?.let { albumArtist = it }
                        "\u00A9gen" -> cleanId3Genre(readMp4DataText(buf, 0, buf.size), allowBareNumeric = false)?.let { genre = it }
                        "gnre" -> if (genre == null) readMp4StandardGenre(buf, 0, buf.size)?.let { genre = it }
                        "\u00A9day" -> parseYear(readMp4DataText(buf, 0, buf.size))?.let { year = it }
                        "trkn" -> readMp4PairFirst(buf, 0, buf.size)?.let { trackNumber = it }
                        "disk" -> readMp4PairFirst(buf, 0, buf.size)?.let { discNumber = it }
                        "----" -> readMp4Freeform(buf, 0, buf.size)?.let { (name, value) ->
                            when (name.uppercase(Locale.ROOT)) {
                                "REPLAYGAIN_TRACK_GAIN" -> parseReplayGainDb(value)?.let { rgTrackDb = it }
                                "REPLAYGAIN_ALBUM_GAIN" -> parseReplayGainDb(value)?.let { rgAlbumDb = it }
                                "REPLAYGAIN_TRACK_PEAK" -> parseReplayGainPeak(value)?.let { rgTrackPeak = it }
                                "REPLAYGAIN_ALBUM_PEAK" -> parseReplayGainPeak(value)?.let { rgAlbumPeak = it }
                            }
                        }
                    }
                }
                pos = atomEnd
            }

            if (title == null && artist == null && album == null && genre == null &&
                year == null && trackNumber == null && discNumber == null &&
                rgTrackDb == null && rgAlbumDb == null
            ) return null
            return FastTags(
                title = title,
                artist = artist,
                album = album,
                albumArtist = albumArtist,
                trackNumber = trackNumber,
                discNumber = discNumber,
                genre = genre,
                year = year,
                replayGainTrackDb = rgTrackDb,
                replayGainAlbumDb = rgAlbumDb,
                replayGainTrackPeak = rgTrackPeak,
                replayGainAlbumPeak = rgAlbumPeak,
            )
        }

        fun walkContainer(start: Long, end: Long, depth: Int) {
            if (depth > 8) return
            var pos = start
            var steps = 0
            while (pos + 8L <= end && steps < 256) {
                steps++
                val box = readBoxHeader(pos, end) ?: break
                val (type, payloadStart, boxEnd) = box
                when (type) {
                    "mvhd" -> parseMvhd(payloadStart, boxEnd)
                    "stsd" -> if (sampleRateHz == null) parseStsd(payloadStart, boxEnd)
                    "ilst" -> if (ilstTags == null) {
                        ilstTags = parseIlstFromFile(payloadStart, boxEnd)
                    }
                    "meta" -> {
                        // ISO BMFF FullBox `meta` begins with 4 version/flags bytes; QuickTime-style
                        // `meta` has no version/flags and starts immediately with a child box (`hdlr`).
                        val childStart = if (payloadStart + 8L <= boxEnd) {
                            val peek = ByteArray(8)
                            raf.seek(payloadStart)
                            raf.readFully(peek)
                            val quickTimeChild = String(peek, 4, 4, Charsets.ISO_8859_1)
                            if (quickTimeChild == "hdlr" || quickTimeChild == "ilst") payloadStart else payloadStart + 4L
                        } else {
                            payloadStart
                        }
                        walkContainer(childStart, boxEnd, depth + 1)
                    }
                    "moov", "trak", "mdia", "minf", "stbl", "udta" -> walkContainer(payloadStart, boxEnd, depth + 1)
                }
                pos = boxEnd
            }
        }

        var topPos = 0L
        var topBoxes = 0
        var sawFtypOrMoov = false
        while (topPos + 8L <= fileLen && topBoxes < 64) {
            topBoxes++
            val box = readBoxHeader(topPos, fileLen) ?: break
            val (type, payloadStart, boxEnd) = box
            when (type) {
                "ftyp" -> sawFtypOrMoov = true
                "moov" -> {
                    sawFtypOrMoov = true
                    walkContainer(payloadStart, boxEnd, 1)
                    break
                }
            }
            topPos = boxEnd
        }
        if (!sawFtypOrMoov) return null

        val tags = ilstTags
        if (tags == null && durationMs == null && sampleRateHz == null) return null
        FastTags(
            title = tags?.title,
            artist = tags?.artist,
            album = tags?.album,
            albumArtist = tags?.albumArtist,
            durationMs = durationMs ?: tags?.durationMs,
            trackNumber = tags?.trackNumber,
            discNumber = tags?.discNumber,
            sampleRateHz = sampleRateHz ?: tags?.sampleRateHz,
            bitsPerSample = bitsPerSample ?: tags?.bitsPerSample,
            channels = channels ?: tags?.channels,
            genre = tags?.genre,
            year = tags?.year,
            replayGainTrackDb = tags?.replayGainTrackDb,
            replayGainAlbumDb = tags?.replayGainAlbumDb,
            replayGainTrackPeak = tags?.replayGainTrackPeak,
            replayGainAlbumPeak = tags?.replayGainAlbumPeak,
        )
    }

    internal fun readMp4(stream: InputStream): FastTags? {
        val buf = readUpTo(stream, MAX_HEADER_BYTES)
        if (buf.size < 16) return null
        val stsdSpec = findMp4StsdInBuffer(buf)
        val ilstStart = indexOfBytes(buf, byteArrayOf('i'.code.toByte(), 'l'.code.toByte(), 's'.code.toByte(), 't'.code.toByte()))
        val ilstTags = if (ilstStart >= 4) {
            val ilstSize = be32(buf, ilstStart - 4)
            if (ilstSize > 8) {
                val ilstEnd = (ilstStart - 4 + ilstSize).coerceAtMost(buf.size)
                parseMp4Ilst(buf, ilstStart + 4, ilstEnd)
            } else null
        } else null
        if (ilstTags == null && stsdSpec == null) return null
        return (ilstTags ?: FastTags()).copy(
            sampleRateHz = stsdSpec?.first ?: ilstTags?.sampleRateHz,
            bitsPerSample = stsdSpec?.second ?: ilstTags?.bitsPerSample,
            channels = stsdSpec?.third ?: ilstTags?.channels,
        )
    }

    private fun findMp4StsdInBuffer(buf: ByteArray): Triple<Int?, Int?, Int?>? {
        val stsdTag = byteArrayOf('s'.code.toByte(), 't'.code.toByte(), 's'.code.toByte(), 'd'.code.toByte())
        var searchFrom = 4
        while (searchFrom + 16 <= buf.size) {
            val rel = indexOfBytes(buf, stsdTag, searchFrom)
            if (rel < 4) return null
            val boxSize = be32(buf, rel - 4)
            val payloadStart = rel + 4
            if (boxSize in 24..(64 * 1024) && rel - 4 + boxSize <= buf.size) {
                val parsed = parseMp4StsdPayload(buf, payloadStart, rel - 4 + boxSize)
                if (parsed != null) return parsed
            }
            searchFrom = rel + 4
        }
        return null
    }

    /**
     * Parses an ISO BMFF `stsd` payload (`version/flags + entryCount + AudioSampleEntry[]`)
     * into `(sampleRateHz, bitsPerSample, channels)`. Shared by seek-backed and stream MP4 readers.
     */
    private fun parseMp4StsdPayload(buf: ByteArray, start: Int, end: Int): Triple<Int?, Int?, Int?>? {
        if (end - start < 16) return null
        val entryCount = be32(buf, start + 4)
        if (entryCount !in 1..64) return null
        var pos = start + 8
        var parsed = 0
        var sampleRateHz: Int? = null
        var bitsPerSample: Int? = null
        var channels: Int? = null
        while (parsed < entryCount && pos + 8 <= end) {
            val entrySize = be32(buf, pos)
            if (entrySize < 36 || entrySize > end - pos) break
            val codec = String(buf, pos + 4, 4, Charsets.ISO_8859_1)
            val entryEnd = pos + entrySize
            if (codec == "alac" || codec == "mp4a" || codec == "fLaC" || codec == "lpcm" || codec == "Opus") {
                val ch = ((buf[pos + 24].toInt() and 0xFF) shl 8) or (buf[pos + 25].toInt() and 0xFF)
                val ss = ((buf[pos + 26].toInt() and 0xFF) shl 8) or (buf[pos + 27].toInt() and 0xFF)
                val sr16 = ((buf[pos + 32].toInt() and 0xFF) shl 8) or (buf[pos + 33].toInt() and 0xFF)
                if (ch in 1..16) channels = ch
                if (ss in 8..64 && (codec == "alac" || codec == "lpcm")) bitsPerSample = ss
                if (sr16 in 8_000..768_000) sampleRateHz = sr16
                if (codec == "Opus") sampleRateHz = 48_000

                // Inspect codec-specific child cookie boxes (`alac`, `dfLa`, `dOps`).
                var child = pos + 36
                while (child + 8 <= entryEnd) {
                    val cSize = be32(buf, child)
                    if (cSize < 8 || cSize > entryEnd - child) break
                    val cType = String(buf, child + 4, 4, Charsets.ISO_8859_1)
                    when {
                        codec == "alac" && cType == "alac" && cSize >= 36 -> {
                            val alacBitDepth = buf[child + 17].toInt() and 0xFF
                            val alacChannels = buf[child + 21].toInt() and 0xFF
                            val alacSampleRate = be32(buf, child + 32)
                            if (alacBitDepth in 8..64) bitsPerSample = alacBitDepth
                            if (alacChannels in 1..16) channels = alacChannels
                            if (alacSampleRate in 8_000..768_000) sampleRateHz = alacSampleRate
                            break
                        }
                        codec == "fLaC" && cType == "dfLa" && cSize >= 50 -> {
                            // 8 box header + 4 version/flags + 4 FLAC metadata block header + 34 STREAMINFO
                            val si = child + 16
                            val sr = ((buf[si + 10].toInt() and 0xFF) shl 12) or
                                ((buf[si + 11].toInt() and 0xFF) shl 4) or
                                ((buf[si + 12].toInt() and 0xF0) ushr 4)
                            val fCh = ((buf[si + 12].toInt() and 0x0E) ushr 1) + 1
                            val fBps = (((buf[si + 12].toInt() and 0x01) shl 4) or ((buf[si + 13].toInt() and 0xF0) ushr 4)) + 1
                            if (sr in 8_000..768_000) sampleRateHz = sr
                            if (fCh in 1..16) channels = fCh
                            if (fBps in 1..64) bitsPerSample = fBps
                            break
                        }
                        codec == "Opus" && cType == "dOps" && cSize >= 18 -> {
                            val oCh = buf[child + 9].toInt() and 0xFF
                            if (oCh in 1..16) channels = oCh
                            sampleRateHz = 48_000
                            break
                        }
                    }
                    child += cSize
                }
                if (sampleRateHz != null || bitsPerSample != null || channels != null) {
                    return Triple(sampleRateHz, bitsPerSample, channels)
                }
                break
            }
            pos = entryEnd
            parsed++
        }
        return null
    }

    private fun parseMp4Ilst(buf: ByteArray, start: Int, ilstEnd: Int): FastTags? {
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var albumArtist: String? = null
        var genre: String? = null
        var year: Int? = null
        var trackNumber: Int? = null
        var discNumber: Int? = null
        var rgTrackDb: Float? = null
        var rgAlbumDb: Float? = null
        var rgTrackPeak: Float? = null
        var rgAlbumPeak: Float? = null

        var pos = start
        while (pos + 8 <= ilstEnd) {
            val atomSize = be32(buf, pos)
            if (atomSize < 8 || atomSize > ilstEnd - pos) break
            val atomType = String(buf, pos + 4, 4, Charsets.ISO_8859_1)
            val atomEnd = pos + atomSize
            when (atomType) {
                "\u00A9nam" -> readMp4DataText(buf, pos + 8, atomEnd)?.let { title = it }
                "\u00A9ART" -> readMp4DataText(buf, pos + 8, atomEnd)?.let { artist = it }
                "\u00A9alb" -> readMp4DataText(buf, pos + 8, atomEnd)?.let { album = it }
                "aART" -> readMp4DataText(buf, pos + 8, atomEnd)?.let { albumArtist = it }
                "\u00A9gen" -> cleanId3Genre(readMp4DataText(buf, pos + 8, atomEnd), allowBareNumeric = false)?.let { genre = it }
                "gnre" -> if (genre == null) readMp4StandardGenre(buf, pos + 8, atomEnd)?.let { genre = it }
                "\u00A9day" -> parseYear(readMp4DataText(buf, pos + 8, atomEnd))?.let { year = it }
                "trkn" -> readMp4PairFirst(buf, pos + 8, atomEnd)?.let { trackNumber = it }
                "disk" -> readMp4PairFirst(buf, pos + 8, atomEnd)?.let { discNumber = it }
                "----" -> readMp4Freeform(buf, pos + 8, atomEnd)?.let { (name, value) ->
                    when (name.uppercase(Locale.ROOT)) {
                        "REPLAYGAIN_TRACK_GAIN" -> parseReplayGainDb(value)?.let { rgTrackDb = it }
                        "REPLAYGAIN_ALBUM_GAIN" -> parseReplayGainDb(value)?.let { rgAlbumDb = it }
                        "REPLAYGAIN_TRACK_PEAK" -> parseReplayGainPeak(value)?.let { rgTrackPeak = it }
                        "REPLAYGAIN_ALBUM_PEAK" -> parseReplayGainPeak(value)?.let { rgAlbumPeak = it }
                    }
                }
            }
            pos = atomEnd
        }

        if (title == null && artist == null && album == null && genre == null &&
            year == null && rgTrackDb == null && rgAlbumDb == null
        ) return null
        return FastTags(
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist,
            trackNumber = trackNumber,
            discNumber = discNumber,
            genre = genre,
            year = year,
            replayGainTrackDb = rgTrackDb,
            replayGainAlbumDb = rgAlbumDb,
            replayGainTrackPeak = rgTrackPeak,
            replayGainAlbumPeak = rgAlbumPeak,
        )
    }

    private fun readMp4DataText(buf: ByteArray, start: Int, end: Int): String? {
        var pos = start
        while (pos + 16 <= end) {
            val sz = be32(buf, pos)
            if (sz < 16 || sz > end - pos) break
            if (String(buf, pos + 4, 4, Charsets.ISO_8859_1) == "data") {
                return String(buf, pos + 16, sz - 16, Charsets.UTF_8)
                    .trim { it == '\u0000' || it.isWhitespace() }
                    .takeIf { it.isNotEmpty() }
            }
            pos += sz
        }
        return null
    }

    private fun readMp4StandardGenre(buf: ByteArray, start: Int, end: Int): String? {
        var pos = start
        while (pos + 18 <= end) {
            val sz = be32(buf, pos)
            if (sz < 18 || sz > end - pos) break
            if (String(buf, pos + 4, 4, Charsets.ISO_8859_1) == "data") {
                val code1Based = ((buf[pos + 16].toInt() and 0xFF) shl 8) or (buf[pos + 17].toInt() and 0xFF)
                return id3v1GenreName(code1Based - 1)
            }
            pos += sz
        }
        return null
    }

    private fun readMp4PairFirst(buf: ByteArray, start: Int, end: Int): Int? {
        var pos = start
        while (pos + 20 <= end) {
            val sz = be32(buf, pos)
            if (sz < 20 || sz > end - pos) break
            if (String(buf, pos + 4, 4, Charsets.ISO_8859_1) == "data") {
                val n = ((buf[pos + 18].toInt() and 0xFF) shl 8) or (buf[pos + 19].toInt() and 0xFF)
                return n.takeIf { it in 1..999 }
            }
            pos += sz
        }
        return null
    }

    private fun readMp4Freeform(buf: ByteArray, start: Int, end: Int): Pair<String, String>? {
        var name: String? = null
        var value: String? = null
        var pos = start
        while (pos + 12 <= end) {
            val sz = be32(buf, pos)
            if (sz < 12 || sz > end - pos) break
            val type = String(buf, pos + 4, 4, Charsets.ISO_8859_1)
            when (type) {
                "name" -> name = String(buf, pos + 12, sz - 12, Charsets.UTF_8).trim { it == '\u0000' || it.isWhitespace() }
                "data" -> if (sz > 16) {
                    value = String(buf, pos + 16, sz - 16, Charsets.UTF_8).trim { it == '\u0000' || it.isWhitespace() }
                }
            }
            pos += sz
        }
        return if (!name.isNullOrEmpty() && !value.isNullOrEmpty()) name to value else null
    }

    private fun decodeId3Txxx(data: ByteArray, offset: Int, length: Int): Pair<String, String>? {
        if (length <= 2) return null
        val encoding = data[offset].toInt() and 0xFF
        val bodyStart = offset + 1
        val bodyEnd = offset + length
        val isUtf16 = encoding == 1 || encoding == 2
        val charset = when (encoding) {
            0 -> Charsets.ISO_8859_1
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            else -> Charsets.UTF_8
        }
        var split = -1
        if (isUtf16) {
            var i = bodyStart
            while (i + 1 < bodyEnd) {
                if (data[i] == 0.toByte() && data[i + 1] == 0.toByte()) {
                    split = i
                    break
                }
                i += 2
            }
        } else {
            for (i in bodyStart until bodyEnd) {
                if (data[i] == 0.toByte()) {
                    split = i
                    break
                }
            }
        }
        if (split <= bodyStart) return null
        val valStart = split + if (isUtf16) 2 else 1
        if (valStart >= bodyEnd) return null
        val desc = runCatching {
            String(data, bodyStart, split - bodyStart, charset).trim { it == '\u0000' || it.isWhitespace() }
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        val value = runCatching {
            String(data, valStart, bodyEnd - valStart, charset).trim { it == '\u0000' || it.isWhitespace() }
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        return desc to value
    }

    internal fun parseYear(raw: String?): Int? {
        val text = raw?.trim() ?: return null
        val match = YEAR_REGEX.find(text) ?: return null
        return match.value.toIntOrNull()?.takeIf { it in 1000..2999 }
    }

    internal fun cleanId3Genre(raw: String?, allowBareNumeric: Boolean = true): String? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() && !it.equals("<unknown>", ignoreCase = true) } ?: return null
        // ID3v2.3 escaped literal leading "(" uses "(("
        if (text.startsWith("((")) {
            return text.substring(1).trim().takeIf { it.isNotEmpty() }
        }
        // ID3v2.4 bare numeric code ("17") or refinement ("RX", "CR")
        if (allowBareNumeric) {
            if (text.equals("RX", ignoreCase = true)) return "Remix"
            if (text.equals("CR", ignoreCase = true)) return "Cover"
            text.toIntOrNull()?.let { code ->
                return id3v1GenreName(code) ?: text
            }
        }
        // ID3v2.3 parenthesized code(s), optionally followed by custom refinement text: "(17)", "(17)Alt Rock", "(RX)"
        val parenMatch = ID3_GENRE_PAREN_PREFIX.find(text)
        if (parenMatch != null) {
            val remainder = text.substring(parenMatch.range.last + 1).trim()
            if (remainder.isNotEmpty()) return remainder
            val token = parenMatch.groupValues[1]
            return when {
                token.equals("RX", ignoreCase = true) -> "Remix"
                token.equals("CR", ignoreCase = true) -> "Cover"
                else -> token.toIntOrNull()?.let(::id3v1GenreName)
            }
        }
        return text
    }

    internal fun id3v1GenreName(index: Int): String? =
        ID3V1_GENRES.getOrNull(index)

    internal fun parseReplayGainDb(raw: String?): Float? {
        val text = raw?.trim() ?: return null
        val cleaned = text.replace("dB", "", ignoreCase = true).trim()
        val parsed = cleaned.toFloatOrNull() ?: return null
        if (!parsed.isFinite() || parsed < -40f || parsed > 40f) return null
        return parsed
    }

    internal fun parseReplayGainPeak(raw: String?): Float? {
        val parsed = raw?.trim()?.toFloatOrNull() ?: return null
        if (!parsed.isFinite() || parsed <= 0f || parsed > 4f) return null
        return parsed
    }

    private fun readUpTo(stream: InputStream, maxBytes: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(minOf(maxBytes, 16 * 1024))
        val chunk = ByteArray(8 * 1024)
        var remaining = maxBytes
        while (remaining > 0) {
            val n = stream.read(chunk, 0, minOf(chunk.size, remaining))
            if (n <= 0) break
            out.write(chunk, 0, n)
            remaining -= n
        }
        return out.toByteArray()
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, startIndex: Int = 0): Int {
        if (needle.isEmpty() || startIndex < 0 || haystack.size - startIndex < needle.size) return -1
        outer@ for (i in startIndex..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private val YEAR_REGEX = Regex("\\b(1\\d{3}|2\\d{3})\\b")
    private val ID3_GENRE_PAREN_PREFIX = Regex("^\\((\\d+|RX|CR)\\)(?:\\((?:\\d+|RX|CR)\\))*\\s*", RegexOption.IGNORE_CASE)

    private val MPEG1_SAMPLE_RATES = intArrayOf(44_100, 48_000, 32_000)
    private val MPEG2_SAMPLE_RATES = intArrayOf(22_050, 24_000, 16_000)
    private val MPEG25_SAMPLE_RATES = intArrayOf(11_025, 12_000, 8_000)
    private val MPEG1_L1_BITRATES = intArrayOf(0, 32, 64, 96, 128, 160, 192, 224, 256, 288, 320, 352, 384, 416, 448)
    private val MPEG1_L2_BITRATES = intArrayOf(0, 32, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384)
    private val MPEG1_L3_BITRATES = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
    private val MPEG2_L1_BITRATES = intArrayOf(0, 32, 48, 56, 64, 80, 96, 112, 128, 144, 160, 176, 192, 224, 256)
    private val MPEG2_L23_BITRATES = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)

    /** Standard 192-entry ID3v1 + Winamp genre table (0..191). */
    private val ID3V1_GENRES = arrayOf(
        "Blues", "Classic Rock", "Country", "Dance", "Disco", "Funk", "Grunge", "Hip-Hop",
        "Jazz", "Metal", "New Age", "Oldies", "Other", "Pop", "R&B", "Rap",
        "Reggae", "Rock", "Techno", "Industrial", "Alternative", "Ska", "Death Metal", "Pranks",
        "Soundtrack", "Euro-Techno", "Ambient", "Trip-Hop", "Vocal", "Jazz+Funk", "Fusion", "Trance",
        "Classical", "Instrumental", "Acid", "House", "Game", "Sound Clip", "Gospel", "Noise",
        "AlternRock", "Bass", "Soul", "Punk", "Space", "Meditative", "Instrumental Pop", "Instrumental Rock",
        "Ethnic", "Gothic", "Darkwave", "Techno-Industrial", "Electronic", "Pop-Folk", "Eurodance", "Dream",
        "Southern Rock", "Comedy", "Cult", "Gangsta", "Top 40", "Christian Rap", "Pop/Funk", "Jungle",
        "Native American", "Cabaret", "New Wave", "Psychedelic", "Rave", "Showtunes", "Trailer", "Lo-Fi",
        "Tribal", "Acid Punk", "Acid Jazz", "Polka", "Retro", "Musical", "Rock & Roll", "Hard Rock",
        "Folk", "Folk-Rock", "National Folk", "Swing", "Fast Fusion", "Bebob", "Latin", "Revival",
        "Celtic", "Bluegrass", "Avantgarde", "Gothic Rock", "Progressive Rock", "Psychedelic Rock", "Symphonic Rock", "Slow Rock",
        "Big Band", "Chorus", "Easy Listening", "Acoustic", "Humour", "Speech", "Chanson", "Opera",
        "Chamber Music", "Sonata", "Symphony", "Booty Bass", "Primus", "Porn Groove", "Satire", "Slow Jam",
        "Club", "Tango", "Samba", "Folklore", "Ballad", "Power Ballad", "Rhythmic Soul", "Freestyle",
        "Duet", "Punk Rock", "Drum Solo", "A capella", "Euro-House", "Dance Hall", "Goa", "Drum & Bass",
        "Club-House", "Hardcore", "Terror", "Indie", "BritPop", "Negerpunk", "Polsk Punk", "Beat",
        "Christian Gangsta Rap", "Heavy Metal", "Black Metal", "Crossover", "Contemporary Christian", "Christian Rock", "Merengue", "Salsa",
        "Thrash Metal", "Anime", "JPop", "Synthpop", "Abstract", "Art Rock", "Baroque", "Bhangra",
        "Big Beat", "Breakbeat", "Chillout", "Downtempo", "Dub", "EBM", "Eclectic", "Electro",
        "Electroclash", "Emo", "Experimental", "Garage", "Global", "IDM", "Illbient", "Industro-Goth",
        "Jam Band", "Krautrock", "Leftfield", "Lounge", "Math Rock", "New Romantic", "Nu-Breakz", "Post-Punk",
        "Post-Rock", "Psytrance", "Shoegaze", "Space Rock", "Trop Rock", "World Music", "Neoclassical", "Audiobook",
        "Audio Theatre", "Neue Deutsche Welle", "Podcast", "Indie Rock", "G-Funk", "Dubstep", "Garage Rock", "Psybient",
    )

    // ── Byte helpers ──────────────────────────────────────────────────────

    private fun parseExtended80(data: ByteArray, offset: Int): Double {
        if (offset + 10 > data.size) return 0.0
        val exp = ((data[offset].toInt() and 0x7F) shl 8) or (data[offset + 1].toInt() and 0xFF)
        var mantissa = 0L
        for (i in 2..9) {
            mantissa = (mantissa shl 8) or (data[offset + i].toLong() and 0xFF)
        }
        if (exp == 0 && mantissa == 0L) return 0.0
        val unbiased = exp - 16383 - 63
        // Unsigned 64-bit mantissa to Double.
        val mantissaDouble = if (mantissa >= 0) mantissa.toDouble()
        else (mantissa ushr 1).toDouble() * 2.0 + (mantissa and 1L).toDouble()
        return mantissaDouble * Math.pow(2.0, unbiased.toDouble())
    }

    private fun parseNumber(raw: String?): Int? {
        val head = raw?.substringBefore('/')?.trim() ?: return null
        return head.toIntOrNull()?.takeIf { it in 1..999 }
    }

    private fun le32(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or
            ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or
            ((b[o + 3].toInt() and 0xFF) shl 24)

    private fun le64(b: ByteArray, o: Int): Long =
        (b[o].toLong() and 0xFF) or
            ((b[o + 1].toLong() and 0xFF) shl 8) or
            ((b[o + 2].toLong() and 0xFF) shl 16) or
            ((b[o + 3].toLong() and 0xFF) shl 24) or
            ((b[o + 4].toLong() and 0xFF) shl 32) or
            ((b[o + 5].toLong() and 0xFF) shl 40) or
            ((b[o + 6].toLong() and 0xFF) shl 48) or
            ((b[o + 7].toLong() and 0xFF) shl 56)

    private fun be32(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 24) or
            ((b[o + 1].toInt() and 0xFF) shl 16) or
            ((b[o + 2].toInt() and 0xFF) shl 8) or
            (b[o + 3].toInt() and 0xFF)

    private fun be64(b: ByteArray, o: Int): Long =
        ((b[o].toLong() and 0xFF) shl 56) or
            ((b[o + 1].toLong() and 0xFF) shl 48) or
            ((b[o + 2].toLong() and 0xFF) shl 40) or
            ((b[o + 3].toLong() and 0xFF) shl 32) or
            ((b[o + 4].toLong() and 0xFF) shl 24) or
            ((b[o + 5].toLong() and 0xFF) shl 16) or
            ((b[o + 6].toLong() and 0xFF) shl 8) or
            (b[o + 7].toLong() and 0xFF)

    private fun syncSafe32(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0x7F) shl 21) or
            ((b[o + 1].toInt() and 0x7F) shl 14) or
            ((b[o + 2].toInt() and 0x7F) shl 7) or
            (b[o + 3].toInt() and 0x7F)

    private fun readExact(stream: InputStream, count: Int): ByteArray? {
        if (count < 0) return null
        val buf = ByteArray(count)
        var read = 0
        while (read < count) {
            val n = stream.read(buf, read, count - read)
            if (n <= 0) return null
            read += n
        }
        return buf
    }

    private fun skipExact(stream: InputStream, count: Long): Boolean {
        var remaining = count
        val scratch = ByteArray(4096)
        while (remaining > 0) {
            val skipped = stream.skip(remaining)
            if (skipped > 0) {
                remaining -= skipped
            } else {
                val n = stream.read(scratch, 0, minOf(remaining, scratch.size.toLong()).toInt())
                if (n <= 0) return false
                remaining -= n
            }
        }
        return true
    }
}
