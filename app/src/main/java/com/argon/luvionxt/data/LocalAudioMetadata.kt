package com.argon.luvionxt.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import com.argon.luvionxt.data.model.Song
import java.io.File

/**
 * Single source of truth for Android `MediaMetadataRetriever` fallback extraction and
 * metadata resolution across local indexing, Song Info, and Tag Editor.
 *
 * Every genre and year value is normalized through [FastAudioTagReader.cleanId3Genre] and
 * [FastAudioTagReader.parseYear] so numeric ID3 genres (`(17)`), `DATE` fallbacks, and
 * API 31+ sample rate / bit depth behave identically on every surface.
 */
internal object LocalAudioMetadata {

    data class RetrieverTags(
        val title: String? = null,
        val artist: String? = null,
        val album: String? = null,
        val albumArtist: String? = null,
        val durationMs: Long? = null,
        val trackNumber: Int? = null,
        val discNumber: Int? = null,
        val genre: String? = null,
        val year: Int? = null,
        val sampleRateHz: Int? = null,
        val bitsPerSample: Int? = null,
        val bitrateKbps: Int? = null,
        val hasVideo: Boolean = false,
        val hasEmbeddedArt: Boolean? = null,
        val readable: Boolean = false,
    )

    fun extractFromRetriever(
        context: Context,
        file: File? = null,
        uriString: String? = null,
        verifyNoVideo: Boolean = false,
        includeBitrate: Boolean = false,
        includeArtworkCheck: Boolean = false,
    ): RetrieverTags {
        val readableFile = file?.takeIf { it.exists() && it.canRead() }
        if (readableFile == null && uriString.isNullOrBlank()) return RetrieverTags()

        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var albumArtist: String? = null
        var durationMs: Long? = null
        var trackNumber: Int? = null
        var discNumber: Int? = null
        var genre: String? = null
        var year: Int? = null
        var sampleRateHz: Int? = null
        var bitsPerSample: Int? = null
        var bitrateKbps: Int? = null
        var hasVideo = false
        var hasEmbeddedArt: Boolean? = null

        val ok = runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                if (readableFile != null) {
                    retriever.setDataSource(readableFile.path)
                } else {
                    retriever.setDataSource(context, Uri.parse(uriString!!))
                }
                if (verifyNoVideo) {
                    val videoFlag = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
                    val audioFlag = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
                    if (videoFlag != null || audioFlag == null) {
                        hasVideo = true
                    }
                }
                if (!hasVideo) {
                    title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).cleanText()
                    artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).cleanText()
                    album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).cleanText()
                    albumArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST).cleanText()
                    durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull()?.takeIf { it > 0L }
                    trackNumber = parseTrackOrDisc(
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER),
                    )
                    discNumber = parseTrackOrDisc(
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER),
                    )
                    genre = FastAudioTagReader.cleanId3Genre(
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE).cleanText(),
                    )
                    year = FastAudioTagReader.parseYear(
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
                            ?.takeIf { it.isNotBlank() && it != "0" }
                            ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE),
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        sampleRateHz = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)
                            ?.toIntOrNull()?.takeIf { it in 8_000..11_289_600 }
                        bitsPerSample = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)
                            ?.toIntOrNull()?.takeIf { it in 1..64 }
                    }
                    if (includeBitrate) {
                        bitrateKbps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                            ?.toLongOrNull()?.takeIf { it > 0L }?.div(1_000L)?.toInt()
                    }
                    if (includeArtworkCheck) {
                        hasEmbeddedArt = retriever.embeddedPicture != null
                    }
                }
            } finally {
                runCatching { retriever.release() }
            }
        }.isSuccess

        return RetrieverTags(
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist,
            durationMs = durationMs,
            trackNumber = trackNumber,
            discNumber = discNumber,
            genre = genre,
            year = year,
            sampleRateHz = sampleRateHz,
            bitsPerSample = bitsPerSample,
            bitrateKbps = bitrateKbps,
            hasVideo = hasVideo,
            hasEmbeddedArt = hasEmbeddedArt,
            readable = ok,
        )
    }

    fun resolveGenre(song: Song, fast: FastAudioTagReader.FastTags?, retriever: RetrieverTags): String? =
        FastAudioTagReader.cleanId3Genre(song.localGenre, allowBareNumeric = false)
            ?: FastAudioTagReader.cleanId3Genre(fast?.genre, allowBareNumeric = false)
            ?: retriever.genre

    fun resolveYear(song: Song, fast: FastAudioTagReader.FastTags?, retriever: RetrieverTags): Int? =
        song.localYear?.takeIf { it in 1000..2999 }
            ?: fast?.year?.takeIf { it in 1000..2999 }
            ?: retriever.year

    private fun String?.cleanText(): String? {
        val trimmed = this?.trim() ?: return null
        if (trimmed.isEmpty() || trimmed.equals("<unknown>", ignoreCase = true) || trimmed.equals("null", ignoreCase = true)) {
            return null
        }
        return trimmed
    }

    private fun parseTrackOrDisc(raw: String?): Int? {
        val head = raw?.substringBefore('/')?.trim() ?: return null
        return head.toIntOrNull()?.takeIf { it in 1..999 }
    }
}
