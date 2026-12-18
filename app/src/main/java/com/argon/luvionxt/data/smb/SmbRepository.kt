package com.argon.luvionxt.data.smb

import com.argon.luvionxt.data.FastAudioTagReader
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.remote.RemoteArtwork
import com.argon.luvionxt.data.settings.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * SMB library as [Song] rows, shaped like every other library in the app so
 * the same Songs / Artists / Albums view can draw it.
 *
 * Reads leading file headers (cached in [SmbTagCache] by id + size + mtime)
 * via [FastAudioTagReader] so embedded artist, album artist, album, track/disc
 * numbers, duration, genre, year, Hi-Res specs, and ReplayGain populate
 * accurately, with smart path/filename fallbacks when tags are absent.
 */
object SmbRepository {

    private const val TAG_READ_CONCURRENCY = 4
    private const val CACHE_CHECKPOINT_EVERY = 500
    private const val UNKNOWN_ARTIST = "Unknown Artist"

    private data class HeaderReadResult(
        val readSucceeded: Boolean,
        val tags: FastAudioTagReader.FastTags?,
    )

    fun isConfigured(): Boolean =
        SmbConfig.isConfigured(AppSettings.smbHost.value, AppSettings.smbShare.value)

    suspend fun getSongs(): List<Song> = withContext(Dispatchers.IO) {
        if (!isConfigured()) return@withContext emptyList()
        val host = SmbAuth.host
        val share = SmbAuth.share
        val basePath = SmbAuth.basePath
        val listing = SmbClient.listLibrary().getOrThrow()
        val audio = listing.audio
        if (audio.isEmpty()) return@withContext emptyList()
        val artByDir = listing.images.groupBy { dirKey(it.path) }
        val results = arrayOfNulls<Song>(audio.size)
        val nextIndex = AtomicInteger(0)
        val newlyCached = AtomicInteger(0)
        val workerCount = minOf(TAG_READ_CONCURRENCY, audio.size)
        try {
            coroutineScope {
                repeat(workerCount) {
                    launch {
                        while (true) {
                            ensureActive()
                            val idx = nextIndex.getAndIncrement()
                            if (idx >= audio.size) break
                            val entry = audio[idx]
                            val id = SmbConfig.idFor(host, share, entry.path)
                            val cached = SmbTagCache.get(id, entry.size, entry.lastModifiedMs)
                            val fastTags = cached ?: run {
                                val result = readFastTags(entry)
                                if (result.readSucceeded) {
                                    SmbTagCache.put(id, entry.size, entry.lastModifiedMs, result.tags)
                                    if (newlyCached.incrementAndGet() % CACHE_CHECKPOINT_EVERY == 0) {
                                        SmbTagCache.saveIfDirty()
                                    }
                                }
                                result.tags
                            }
                            val coverUrls = artByDir[dirKey(entry.path)].orEmpty()
                                .map { streamUrl(host, share, it.path) }
                            results[idx] = mergeSmbTags(
                                host = host,
                                share = share,
                                basePath = basePath,
                                entry = entry,
                                coverUrl = RemoteArtwork.pick(coverUrls),
                                fastTags = fastTags,
                            )
                        }
                    }
                }
            }
            results.filterNotNull()
        } finally {
            SmbTagCache.saveIfDirty()
        }
    }

    suspend fun testConnection(
        host: String,
        share: String,
        basePath: String,
        username: String,
        password: String,
    ): Result<Unit> = SmbClient.testConnection(host, share, basePath, username, password)

    private fun readFastTags(entry: SmbClient.Entry): HeaderReadResult {
        val ext = entry.path.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext.isBlank()) return HeaderReadResult(readSucceeded = true, tags = null)
        val headerResult = runCatching { SmbClient.readHeader(entry.path) }
        if (headerResult.isFailure) {
            return HeaderReadResult(readSucceeded = false, tags = null)
        }
        val header = headerResult.getOrNull() ?: ByteArray(0)
        if (header.isEmpty()) return HeaderReadResult(readSucceeded = true, tags = null)
        val parsed = runCatching {
            FastAudioTagReader.readStream(ByteArrayInputStream(header), ext, entry.size)
        }.getOrNull()
        return HeaderReadResult(readSucceeded = true, tags = parsed)
    }

    internal fun mergeSmbTags(
        host: String,
        share: String,
        basePath: String,
        entry: SmbClient.Entry,
        coverUrl: String?,
        fastTags: FastAudioTagReader.FastTags?,
    ): Song {
        val fullPath = entry.path
        val ext = fullPath.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val formatLabel = ext.takeIf { it.isNotBlank() }?.uppercase(Locale.ROOT)
        val inferred = SmbConfig.inferPathMetadata(fullPath, basePath)

        val title = fastTags?.title.cleanSmbTag() ?: inferred.title
        val artist = fastTags?.artist.cleanSmbTag() ?: inferred.artist ?: UNKNOWN_ARTIST
        val albumArtist = fastTags?.albumArtist.cleanSmbTag()
            ?: inferred.albumArtist
            ?: fastTags?.artist.cleanSmbTag()
        val albumName = fastTags?.album.cleanSmbTag() ?: inferred.albumName
        val trackNumber = fastTags?.trackNumber?.takeIf { it > 0 } ?: inferred.trackNumber
        val discNumber = fastTags?.discNumber?.takeIf { it > 0 } ?: inferred.discNumber
        val durationText = fastTags?.durationMs?.takeIf { it > 0L }?.let(::formatDuration)
        val sr = fastTags?.sampleRateHz
        val bps = fastTags?.bitsPerSample
        val ch = fastTags?.channels
        val hiRes = FastAudioTagReader.isHiResAudio(ext, sr, bps)
        val genre = fastTags?.genre.cleanSmbTag()
        val year = fastTags?.year?.takeIf { it in 1000..2999 }

        return SmbConfig.songFor(host, share, fullPath, albumName = albumName).copy(
            title = title,
            artist = artist,
            albumName = albumName,
            localAlbumArtist = albumArtist,
            trackNumber = trackNumber,
            localDiscNumber = discNumber,
            durationText = durationText,
            thumbnailUrl = coverUrl,
            sourceHiRes = hiRes,
            localSampleRateHz = sr,
            localBitsPerSample = bps,
            localChannels = ch,
            localFormat = formatLabel,
            localFileSizeBytes = entry.size.takeIf { it > 0L },
            localGenre = genre,
            localYear = year,
            localReplayGainTrackDb = fastTags?.replayGainTrackDb,
            localReplayGainAlbumDb = fastTags?.replayGainAlbumDb,
            localReplayGainTrackPeak = fastTags?.replayGainTrackPeak,
            localReplayGainAlbumPeak = fastTags?.replayGainAlbumPeak,
        )
    }

    private fun String?.cleanSmbTag(): String? {
        val trimmed = this?.trim() ?: return null
        if (trimmed.isEmpty() || trimmed.equals("<unknown>", ignoreCase = true) || trimmed.equals("null", ignoreCase = true)) {
            return null
        }
        return trimmed
    }

    private fun formatDuration(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) "%d:%02d:%02d".format(Locale.US, hours, minutes, seconds)
        else "%d:%02d".format(Locale.US, minutes, seconds)
    }

    private fun streamUrl(host: String, share: String, path: String): String =
        "smb://${SmbConfig.normalizeHost(host)}/${share.trim().trim('/')}/${path.trim('/')}"

    private fun dirKey(path: String): String =
        path.trim('/').substringBeforeLast('/', "").lowercase(Locale.ROOT)
}
