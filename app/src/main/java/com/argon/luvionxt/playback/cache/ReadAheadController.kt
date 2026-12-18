package com.argon.luvionxt.playback.cache

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.argon.luvionxt.data.TrackLog
import com.argon.luvionxt.data.YtMusicRepository
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.data.settings.AudioQuality
import com.argon.luvionxt.data.sources.SourceKind
import com.argon.luvionxt.data.sources.SourceRegistry
import com.argon.luvionxt.data.sources.SourceResolver
import com.argon.luvionxt.data.sources.SourceStream
import com.argon.luvionxt.data.sources.TrackMatcher
import com.argon.luvionxt.download.Downloads
import com.argon.luvionxt.playback.AudioCache
import com.argon.luvionxt.playback.DirectSourceGate
import com.argon.luvionxt.playback.MusicOnlyPlayback
import com.argon.luvionxt.playback.OriginalVersion
import com.argon.luvionxt.playback.QualityUpgrade
import com.argon.luvionxt.playback.QueueShuffle
import com.argon.luvionxt.playback.StreamChoice
import com.argon.luvionxt.playback.asMusicOnlyOf
import com.argon.luvionxt.playback.canonicalIndex
import com.argon.luvionxt.playback.contextCycleId
import com.argon.luvionxt.playback.diagnostics.NerdStatsPublisher
import com.argon.luvionxt.playback.toMediaItem
import com.argon.luvionxt.playback.toSong
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What is fetched, checked or swapped ahead of the listener: read-ahead, the
 * Direct Source window, music-only versions, substitute lengths and cache
 * entries a changed setting has left behind.
 */
internal class ReadAheadController(
    private val scope: CoroutineScope,
    private val nerdStats: NerdStatsPublisher,
    private val host: Host,
) {
    /** What read-ahead needs from the player's owner, on the main thread. */
    interface Host {
        val player: ExoPlayer?
        val spare: ExoPlayer?
        val upgradeLengthSlackMs: Long
        fun isBlending(): Boolean
        fun isSwappingVersion(): Boolean
        fun swapVersion(replacement: MediaItem)
        fun cancelStaleUpgrade()
        fun lookForBetterCopy(player: ExoPlayer)
        fun replaceWithYouTube(
            item: MediaItem,
            playbackUri: Uri,
            position: Long,
            keepComplete: Boolean,
            why: String,
        ): Boolean
    }

    private val player: ExoPlayer?
        get() = host.player
    private val spare: ExoPlayer?
        get() = host.spare

    /** The upcoming ids read-ahead was last asked to warm, so an unchanged queue isn't asked again. */
    private var preferredPrefetchRequest: List<String>? = null

    private var foreignCachePurgeJob: Job? = null

    /**
     * Lets go of what an addon or module served that cannot be kept — a partial
     * file, an upgrade's rendition, a manifest — and whatever Automix
     * downloaded only to analyse, for tracks the queue has moved past. A whole
     * addon file stays; see [AudioCache.dropForeignEntries].
     *
     * Delayed so a crossfade has finished with the outgoing track, and a
     * run of skips collapses into one pass. The tracks around the playhead
     * are kept: they may still be read, seeked through or analysed.
     */
    fun scheduleForeignCachePurge() {
        foreignCachePurgeJob?.cancel()
        foreignCachePurgeJob = scope.launch {
            delay(FOREIGN_CACHE_PURGE_DELAY_MS)
            val exoPlayer = player ?: return@launch
            val keep = buildSet {
                exoPlayer.currentMediaItem?.mediaId?.let(::add)
                val current = exoPlayer.currentMediaItemIndex
                if (current != C.INDEX_UNSET) {
                    val window = (current - 1)..(current + FOREIGN_CACHE_KEEP_AHEAD)
                    for (index in window) {
                        if (index in 0 until exoPlayer.mediaItemCount) add(exoPlayer.getMediaItemAt(index).mediaId)
                    }
                }
                spare?.currentMediaItem?.mediaId?.let(::add)
            }
            AudioCache.dropForeignEntries(keep)
        }
    }

    /**
     * The quality ceiling just stopped paying for [lost] — the setting was
     * lowered, the phone moved onto mobile data, or the watch took the music.
     *
     * [SourceRegistry.activeForPlayback] already keeps those sources out of
     * every resolve from here on, but a lot of playback is never resolved
     * again: read-ahead pins the next track's source ahead of time
     * ([StreamChoice]), an upgrade search started under the old ceiling can
     * still land ([QualityUpgrade]), and a partial addon file sits in the
     * cache waiting to be finished over the connection the new ceiling is
     * guarding. Each of those would keep an addon streaming after the listener
     * asked for it not to, so each is let go here. A whole addon file is not:
     * playing it off disk costs the connection nothing, which is all the
     * ceiling is about.
     *
     * Except for what is playing. Its cache entry is half filled and only its
     * own stream may finish it, so it plays out where it is and the new
     * ceiling starts with the next track. The next track is spared too once
     * the player has started loading it, for the same reason.
     */
    fun onCeilingLowered(ceiling: AudioQuality, lost: List<SourceKind>) {
        val exoPlayer = player ?: return
        val keep = buildSet {
            exoPlayer.currentMediaItem?.mediaId?.let(::add)
            spare?.currentMediaItem?.mediaId?.let(::add)
            val duration = exoPlayer.duration
            val next = exoPlayer.nextMediaItemIndex
            if (duration != C.TIME_UNSET && next != C.INDEX_UNSET &&
                exoPlayer.totalBufferedDuration >= duration - exoPlayer.currentPosition
            ) {
                add(exoPlayer.getMediaItemAt(next).mediaId)
            }
        }
        TrackLog.d(
            "BitChord",
            "quality ceiling now ${ceiling.name}; letting go of ${lost.joinToString { it.label }} " +
                "except for ${keep.joinToString()}",
        )
        val permitted = { stream: SourceStream -> SourceRegistry.permitsForPlayback(stream.sourceConfigId) }
        host.cancelStaleUpgrade()
        cancelPrefetch()
        StreamChoice.forgetWhere(keep) { !permitted(it) }
        QualityUpgrade.onCeilingLowered(keep, permitted)
        AudioCache.dropForeignEntries(keep, keepAnalysis = true)
        prefetchAround(exoPlayer)
        host.lookForBetterCopy(exoPlayer)
    }

    /**
     * Hands the cache the queue ahead of the one playing: [AudioCache.QUEUE_DEPTH]
     * tracks is more than it does anything with, but it decides that, not this.
     */
    fun prefetchAround(player: ExoPlayer) {
        // Direct Source Stream reads ahead from its own window instead — see
        // [driveDirectWindow]. Anything the ordinary read-ahead had running
        // for the old queue is dropped with it.
        if (DirectSourceGate.isActive()) {
            driveDirectWindow()
            if (preferredPrefetchRequest != null) cancelPrefetch()
            return
        }
        val nextIndex = player.nextMediaItemIndex
        // Repeat-one makes the next track this one, which is already playing.
        val upcomingSongs = if (nextIndex != C.INDEX_UNSET && nextIndex != player.currentMediaItemIndex) {
            val end = (nextIndex + AudioCache.QUEUE_DEPTH - 1).coerceAtMost(player.mediaItemCount - 1)
            // A video about to be converted plays under another id, so every
            // byte warmed for it now would be wasted.
            (nextIndex..end).map(player::getMediaItemAt)
                .filterNot { nerdStats.isLocalPlayback(it.mediaId, it) }
                .filterNot(MusicOnlyPlayback::wants)
                .map { it.toSong() }
        } else {
            emptyList()
        }
        // So whatever read-ahead writes for these can be named in the Cached
        // songs folder; its own requests carry nothing but an id.
        AudioCache.noteSongs(upcomingSongs)
        val request = upcomingSongs.map { it.videoId }
        if (request == preferredPrefetchRequest) return
        preferredPrefetchRequest = request

        fun warm(songs: List<Song>) {
            AudioCache.prefetchQueue(
                songs.map { song ->
                    // The title, artist and runtime the item was built with —
                    // see [Song.toMediaItem]. Read from the queued item because
                    // read-ahead has no other way to reach this metadata.
                    AudioCache.Upcoming(
                        mediaId = song.videoId,
                        target = TrackMatcher.targetOf(song),
                    )
                },
            )
        }

        warm(upcomingSongs)
    }

    /** Audio-version lookups running for the music-only setting, by video id. */
    private val musicOnlyLookups = HashMap<String, Job>()

    /**
     * Turns the playing row and the next one into their audio versions, for
     * "Prefer music-only version" — see [MusicOnlyPlayback]. Run whenever either
     * could have changed; a row already answered costs a map lookup.
     *
     * Not mid-blend or mid-swap, which both copy this queue onto the standby
     * player. Both end in [onTrackBecameCurrent], which comes back here.
     */
    fun convertVideosAround(exoPlayer: ExoPlayer) {
        if (!MusicOnlyPlayback.isActive()) return
        if (host.isBlending() || host.isSwappingVersion()) return
        val rows = listOf(exoPlayer.currentMediaItemIndex, exoPlayer.nextMediaItemIndex)
            .filter { it in 0 until exoPlayer.mediaItemCount }
            .distinct()
        MusicOnlyPlayback.forgetExcept(rows.map { exoPlayer.getMediaItemAt(it).mediaId }.toSet())
        for (index in rows) {
            val item = exoPlayer.getMediaItemAt(index)
            if (nerdStats.isLocalPlayback(item.mediaId, item)) continue
            if (!MusicOnlyPlayback.wants(item)) continue
            val video = item.toSong()
            val audio = YtMusicRepository.cachedAudioVersion(video.videoId)
            when {
                audio == null -> lookUpMusicOnly(video)
                audio.videoId == video.videoId || audio.isVideo -> MusicOnlyPlayback.settle(video.videoId)
                else -> {
                    applyMusicOnly(exoPlayer, index, item, video, audio)
                    // Replacing a row can run the whole transition, which trims
                    // history, so the indexes above may no longer hold.
                    convertVideosAround(exoPlayer)
                    return
                }
            }
        }
    }

    private fun lookUpMusicOnly(video: Song) {
        if (musicOnlyLookups[video.videoId]?.isActive == true) return
        musicOnlyLookups[video.videoId] = scope.launch {
            val audio = withTimeoutOrNull(MusicOnlyPlayback.ANSWER_TIMEOUT_MS) {
                runCatching { YtMusicRepository.resolveAudio(video) }.getOrNull()
            }
            musicOnlyLookups.remove(video.videoId)
            if (audio == null || audio.videoId == video.videoId) {
                TrackLog.d("BitChord", "music-only: no audio version, playing the video's own audio", about = video.videoId)
                MusicOnlyPlayback.settle(video.videoId)
            }
            val live = player ?: return@launch
            convertVideosAround(live)
            if (live.isPlaying) prefetchAround(live)
        }
    }

    private fun applyMusicOnly(exoPlayer: ExoPlayer, index: Int, item: MediaItem, video: Song, audio: Song) {
        TrackLog.d("BitChord", "music-only: playing '${audio.title}' (${audio.videoId})", about = video.videoId)
        YtMusicRepository.rememberVideoVersion(audio.videoId, video)
        val replacement = QueueShuffle.withQueueMetadata(
            audio.asMusicOnlyOf(video).toMediaItem(),
            newCanonicalIndex = item.canonicalIndex,
            newContextCycleId = item.contextCycleId,
        )
        val isCurrent = index == exoPlayer.currentMediaItemIndex
        // Only already audible when the setting was turned on with a video
        // playing: that one is switched over like the player menu's switch.
        if (isCurrent && exoPlayer.isPlaying) {
            TrackLog.d("BitChord", "automatic music-only audio swap to ${audio.videoId}", video.videoId)
            host.swapVersion(replacement)
            return
        }
        val position = if (isCurrent) exoPlayer.currentPosition else 0L
        exoPlayer.replaceMediaItem(index, replacement)
        // A queue restored paused part-way through a video resumes where it was.
        if (position > 0L) {
            val mapped = YtMusicRepository.versionTimeMap(video.videoId, audio.videoId)?.map(position) ?: position
            exoPlayer.seekTo(exoPlayer.currentMediaItemIndex, mapped.coerceAtLeast(0L))
        }
    }

    /** The playback URI [checkSubstituteLength] last measured, so each opened item is measured once. */
    private var lengthCheckedUri: String? = null

    /**
     * Puts a YouTube-queued track back on YouTube when the addon copy it
     * started on decodes to the wrong length — the check the upgrade path's
     * audition makes before any swap, made here for a copy that played from
     * the first note with no audition behind it.
     *
     * What it catches is what the catalogue cannot see: an addon's 30-second
     * preview, or a different cut, behind a row that claimed the right
     * runtime. [SourceResolver.directStream] already refuses what it can
     * measure up front — rows of the wrong length, files too small to hold the
     * track — and this is the guarantee behind it, since a server that will
     * not say how big its file is gets past that.
     *
     * The bar is the listener's "Track length tolerance", the same one the
     * audition and [SourceResolver.upgradeFor] use, measured against the
     * runtime the queue row carried (or the one [DirectSourceGate] looked up
     * for a row that carried none). A second is added for rounding, because
     * that runtime is whole seconds and the decoder's is not.
     *
     * Only a copy known to be an addon's is held to the tolerance. Bytes
     * already on disk from an earlier session have no record of who served
     * them, and may be YouTube's own, whose length can sit a few seconds off
     * its listing; those are refused only when they hold under half the
     * track, which is a preview played back from the cache and nothing else.
     *
     * Ticked from [driveDirectWindow], so it runs whether or not Direct Source
     * Stream is on: an addon that wins the ordinary race plays without an
     * audition too.
     */
    private fun checkSubstituteLength(exoPlayer: ExoPlayer) {
        val item = exoPlayer.currentMediaItem ?: return
        val uri = item.localConfiguration?.uri ?: return
        // A track picked from an addon is that addon's or nothing, an upgrade
        // was auditioned before it was swapped in, and a revert is YouTube's
        // own audio — none of them is a substitute to measure.
        if (uri.scheme != "bitchord" || uri.authority == "source") return
        if (QualityUpgrade.cacheTag(uri) != null) return
        val key = uri.toString()
        if (key == lengthCheckedUri) return
        if (exoPlayer.playbackState != Player.STATE_READY) return
        val decodedMs = exoPlayer.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: return
        lengthCheckedUri = key
        val videoId = uri.getQueryParameter("v") ?: return
        val expectedSec = SourceResolver.targetIn(uri).durationSec
            ?: DirectSourceGate.knownLength(videoId)
            ?: return
        val expectedMs = expectedSec * 1_000L
        val substituted = StreamChoice.isSubstitute(videoId)
        val unattributed = StreamChoice.of(videoId) == null && SourceResolver.canSubstituteForYouTube()
        val wrong = when {
            substituted -> abs(decodedMs - expectedMs) > host.upgradeLengthSlackMs + 1_000L
            unattributed -> decodedMs < expectedMs / 2
            else -> false
        }
        if (!wrong) return
        TrackLog.w(
            "BitChord",
            "'${item.mediaMetadata.title}' decodes to ${decodedMs}ms against ${expectedSec}s listed " +
                "(tolerance ±${AppSettings.upgradeLengthSlackSeconds.value}s) on " +
                if (substituted) "an addon copy" else "a cached copy of unknown origin",
            about = item.mediaId,
        )
        // From the top: what played was not this recording, so where it had
        // got to says nothing about where this one should start.
        host.replaceWithYouTube(
            item = item,
            playbackUri = uri,
            position = 0L,
            keepComplete = false,
            why = "is the wrong length on the copy it started on",
        )
    }

    /** Ticks [driveDirectWindow] for as long as the service runs. */
    fun watchDirectWindow() {
        scope.launch {
            while (isActive) {
                driveDirectWindow()
                delay(DIRECT_WINDOW_STEP_MS)
            }
        }
    }

    /** Prepare only the restored/current recording, without opening an audio output. */
    fun prepareDirectCurrent(exoPlayer: ExoPlayer) {
        if (!DirectSourceGate.isActive() || AudioCache.isOffline()) return
        val item = exoPlayer.currentMediaItem ?: return
        val uri = item.localConfiguration?.uri ?: return
        if (uri.scheme != "bitchord" || uri.authority != "watch" ||
            QualityUpgrade.cacheTag(uri) != null || item.mediaId in Downloads.saved.value ||
            OriginalVersion.isPinned(item.mediaId) || StreamChoice.substitutesRefused(item.mediaId) ||
            AudioCache.hasReusableFlac(uri)
        ) return
        if (StreamChoice.of(item.mediaId)?.format?.isLossless == true) return
        DirectSourceGate.prepare(item.mediaId, SourceResolver.targetIn(uri))
    }

    fun driveDirectWindow() {
        val exoPlayer = player ?: return
        checkSubstituteLength(exoPlayer)
        val audible = buildSet {
            exoPlayer.currentMediaItem?.mediaId?.let(::add)
            if (host.isBlending()) spare?.currentMediaItem?.mediaId?.let(::add)
        }
        val nextIndex = exoPlayer.nextMediaItemIndex
        val next = nextIndex.takeIf { it != C.INDEX_UNSET }?.let(exoPlayer::getMediaItemAt)
        DirectSourceGate.retain(audible + listOfNotNull(next?.mediaId))
        if (DirectSourceGate.onPlaying(audible)) AudioCache.cancelDirect()
        prepareDirectCurrent(exoPlayer)
        if (!DirectSourceGate.isActive() || !exoPlayer.isPlaying || AudioCache.isOffline() || next == null) return
        if (nerdStats.isLocalPlayback(next.mediaId, next)) return
        if (MusicOnlyPlayback.wants(next)) return
        if (!DirectSourceGate.openNext(next.mediaId)) return
        val song = next.toSong()
        if (song.isVideo) return
        AudioCache.noteSongs(listOf(song))
        AudioCache.prefetchDirect(AudioCache.Upcoming(
            song.videoId, next.localConfiguration?.uri?.let(SourceResolver::targetIn) ?: TrackMatcher.targetOf(song),
        ))
    }

    /**
     * Re-judges upcoming queue items on a `preferMusicOnly` toggle while keeping
     * any currently playing video untouched so flipping the setting does not
     * interrupt or swap the track mid-song.
     */
    fun onPreferMusicOnlyToggled(exoPlayer: ExoPlayer?, on: Boolean) {
        MusicOnlyPlayback.reset()
        cancelPrefetch()
        val live = exoPlayer ?: return
        if (on) {
            live.currentMediaItem?.toSong()?.takeIf { it.isVideo }?.let {
                MusicOnlyPlayback.keep(it.videoId)
            }
        }
        convertVideosAround(live)
        if (live.isPlaying) prefetchAround(live)
    }

    /** Stops both rendition selection and byte read-ahead, and makes resume retry. */
    fun cancelPrefetch() {
        preferredPrefetchRequest = null
        AudioCache.cancel()
    }

    private companion object {
        /** See [scheduleForeignCachePurge]: comfortably past the longest crossfade. */
        const val FOREIGN_CACHE_PURGE_DELAY_MS = 30_000L

        /** How many upcoming tracks [scheduleForeignCachePurge] leaves alone for read-ahead and Automix. */
        const val FOREIGN_CACHE_KEEP_AHEAD = 3

        /** How often [driveDirectWindow] checks whether the next track's window has opened. */
        const val DIRECT_WINDOW_STEP_MS = 500L
    }
}
