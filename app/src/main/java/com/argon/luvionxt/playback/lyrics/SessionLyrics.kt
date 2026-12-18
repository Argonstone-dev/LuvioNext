package com.argon.luvionxt.playback.lyrics

import android.content.Context
import androidx.media3.exoplayer.ExoPlayer
import com.argon.luvionxt.data.lyrics.EmbeddedLyrics
import com.argon.luvionxt.data.lyrics.LyricLine
import com.argon.luvionxt.data.lyrics.LyricsRepository
import com.argon.luvionxt.data.lyrics.lyricsArtist
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.playback.toSong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The synced lyric line shown as the playing track's subtitle on the lock
 * screen, the notification and other controllers.
 */
internal class SessionLyrics(
    private val context: Context,
    private val scope: CoroutineScope,
    /** The player the session is on, read on the main thread. */
    private val player: () -> ExoPlayer?,
    /** Where a looping blend says the listener is; null outside one. */
    private val loopPositionMs: () -> Long?,
) {
    private var serviceLyricsJob: Job? = null
    private var serviceLyrics: List<LyricLine>? = null
    private var lyricsTickerJob: Job? = null

    /** The subtitle last published, or null before any. */
    var subtitle: String? = null
        private set

    fun close() {
        lyricsTickerJob?.cancel()
        lyricsTickerJob = null
        serviceLyricsJob?.cancel()
        serviceLyricsJob = null
        serviceLyrics = null
    }

    fun load() {
        val currentSong = player()?.currentMediaItem?.toSong() ?: run {
            serviceLyrics = null
            stop()
            return
        }

        if (!AppSettings.syncedLyrics.value) {
            serviceLyrics = null
            stop()
            return
        }

        val trackDurationMs = (player()?.duration ?: 0L).takeIf { it > 0 } ?: 0L

        serviceLyricsJob?.cancel()
        serviceLyricsJob = scope.launch(Dispatchers.IO) {
            val localUri = currentSong.localUri
            val embedded = localUri?.let { EmbeddedLyrics.forUri(context, it) }
            // The file's plain words don't end the lookup: a source may have
            // them synced, which is all a lock-screen line can follow.
            var lines: List<LyricLine>? = embedded?.takeIf(EmbeddedLyrics::isSynced)
            if (lines == null) {
                val found = LyricsRepository.lyrics(
                    videoId = currentSong.videoId,
                    title = currentSong.title,
                    artist = currentSong.lyricsArtist(),
                    durationMs = trackDurationMs,
                    album = currentSong.albumName,
                    sources = AppSettings.lyricsSources.value,
                    order = AppSettings.lyricsSourceOrder.value,
                )
                lines = found?.lines?.takeIf(EmbeddedLyrics::isSynced) ?: embedded ?: found?.lines
            }
            withContext(Dispatchers.Main) {
                serviceLyrics = lines
                if (player()?.isPlaying == true) {
                    update()
                }
            }
        }
    }

    fun start() {
        if (lyricsTickerJob?.isActive == true) return
        lyricsTickerJob = scope.launch(Dispatchers.Main) {
            while (isActive) {
                update()
                delay(500L)
            }
        }
    }

    fun stop() {
        lyricsTickerJob?.cancel()
        lyricsTickerJob = null
        update()
    }

    fun update() {
        val exoPlayer = player() ?: return
        val currentSong = exoPlayer.currentMediaItem?.toSong() ?: return
        val lines = serviceLyrics
        val pos = loopPositionMs() ?: exoPlayer.currentPosition
        val subtitleText = if (lines != null && lines.isNotEmpty() && AppSettings.syncedLyrics.value) {
            val idx = lines.indexOfLast { it.timeMs <= pos }
            val currentLine = lines.getOrNull(idx)
            if (currentLine != null && !currentLine.isGap && currentLine.text.isNotBlank()) {
                "♪ ${currentLine.text}"
            } else {
                currentSong.artist
            }
        } else {
            currentSong.artist
        }

        if (subtitleText != subtitle) {
            subtitle = subtitleText
            // buildUpon() off the metadata that's already playing, not a fresh
            // Builder() — a synced lyric line can advance every second or two,
            // and re-stating setArtworkUri() on every tick made media3 treat
            // the cover as newly changed that often, racing its own artwork
            // decode/cache against the legacy MediaSession broadcast and
            // crashing with "cannot use a recycled source in createBitmap".
            // Carrying the existing artwork field forward keeps that field
            // untouched while still firing onMediaMetadataChanged for the
            // subtitle itself.
            exoPlayer.playlistMetadata = exoPlayer.mediaMetadata
                .buildUpon()
                .setSubtitle(subtitleText)
                .build()
        }
    }
}
