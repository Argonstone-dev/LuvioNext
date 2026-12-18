package com.argon.luvionxt.playback.audio

import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.settings.ReplayGainMode
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.log10

/**
 * Lock-free, audio-thread-safe store for per-track ReplayGain tags and pure
 * gain computation (Track / Album / Smart + Preamp + Peak Clipping Prevention).
 *
 * Read directly from [SessionDsp.loudnessGainFor] on ExoPlayer's audio thread:
 * performs only O(1) map reads and scalar math with zero allocations or I/O.
 */
object ReplayGainStore {

    data class ReplayGainInfo(
        val trackGainDb: Float? = null,
        val albumGainDb: Float? = null,
        val trackPeak: Float? = null,
        val albumPeak: Float? = null,
    ) {
        val hasAnyGain: Boolean get() = trackGainDb != null || albumGainDb != null
    }

    @Volatile
    private var entries: Map<String, ReplayGainInfo> = emptyMap()
    private val extraEntries = ConcurrentHashMap<String, ReplayGainInfo>()
    private val albumContextByMediaId = ConcurrentHashMap<String, Boolean>()

    /** Replaces the indexed library ReplayGain snapshot atomically (safe for concurrent audio-thread readers). */
    fun syncFromLibrary(songs: List<Song>) {
        if (songs.isEmpty()) {
            entries = emptyMap()
            return
        }
        val map = HashMap<String, ReplayGainInfo>(songs.size)
        for (song in songs) {
            val info = infoFromSong(song) ?: continue
            map[song.videoId] = info
            song.localUri?.takeIf { it.isNotBlank() && it != song.videoId }?.let { map[it] = info }
        }
        entries = map
    }

    /** Registers a single song opened outside the main library index. */
    fun register(song: Song) {
        val info = infoFromSong(song) ?: return
        if (extraEntries.size > 256) extraEntries.clear()
        extraEntries[song.videoId] = info
        song.localUri?.takeIf { it.isNotBlank() && it != song.videoId }?.let { extraEntries[it] = info }
    }

    fun infoFor(mediaId: String): ReplayGainInfo? = entries[mediaId] ?: extraEntries[mediaId]

    /** Records per-track album-context flag so gapless and crossfade transitions never shift the other player's gain. */
    fun setAlbumContext(mediaId: String?, isAlbum: Boolean) {
        val id = mediaId?.takeIf { it.isNotBlank() } ?: return
        if (albumContextByMediaId.size > 512) albumContextByMediaId.clear()
        albumContextByMediaId[id] = isAlbum
    }

    fun isAlbumContextFor(mediaId: String): Boolean = albumContextByMediaId[mediaId] == true

    internal fun infoFromSong(song: Song): ReplayGainInfo? {
        if (song.localReplayGainTrackDb == null && song.localReplayGainAlbumDb == null) return null
        return ReplayGainInfo(
            trackGainDb = song.localReplayGainTrackDb,
            albumGainDb = song.localReplayGainAlbumDb,
            trackPeak = song.localReplayGainTrackPeak,
            albumPeak = song.localReplayGainAlbumPeak,
        )
    }

    /**
     * Computes effective ReplayGain adjustment in dB for [info] under the active user settings.
     * Returns `null` when ReplayGain is [ReplayGainMode.OFF] or when no usable gain tag is present.
     */
    fun computeGainDb(
        info: ReplayGainInfo,
        mode: ReplayGainMode,
        isAlbumContext: Boolean,
        preampDb: Float,
        preventClipping: Boolean,
    ): Float? {
        if (mode == ReplayGainMode.OFF) return null
        val useAlbum = when (mode) {
            ReplayGainMode.OFF -> return null
            ReplayGainMode.TRACK -> false
            ReplayGainMode.ALBUM -> true
            ReplayGainMode.SMART -> isAlbumContext
        }
        val baseGain = if (useAlbum) {
            info.albumGainDb ?: info.trackGainDb
        } else {
            info.trackGainDb ?: info.albumGainDb
        } ?: return null

        val peak = if (useAlbum) {
            if (info.albumGainDb != null) info.albumPeak ?: info.trackPeak else info.trackPeak ?: info.albumPeak
        } else {
            if (info.trackGainDb != null) info.trackPeak ?: info.albumPeak else info.albumPeak ?: info.trackPeak
        }

        var gainDb = baseGain + preampDb.coerceIn(MIN_PREAMP_DB, MAX_PREAMP_DB)
        if (preventClipping && peak != null && peak.isFinite() && peak > 0f) {
            val maxSafeGainDb = (20.0 * log10(1.0 / peak.toDouble())).toFloat()
            if (gainDb > maxSafeGainDb) {
                gainDb = maxSafeGainDb
            }
        }
        return gainDb.coerceIn(MIN_TOTAL_GAIN_DB, MAX_TOTAL_GAIN_DB)
    }

    const val MIN_PREAMP_DB = -6f
    const val MAX_PREAMP_DB = 6f
    const val MIN_TOTAL_GAIN_DB = -20f
    const val MAX_TOTAL_GAIN_DB = 12f
}
