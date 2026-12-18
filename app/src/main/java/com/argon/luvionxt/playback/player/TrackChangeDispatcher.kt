package com.argon.luvionxt.playback.player

import android.content.Context
import com.argon.luvionxt.playback.sleepPauseTarget
import android.os.SystemClock
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.argon.luvionxt.data.NerdStats
import com.argon.luvionxt.data.TrackLog
import com.argon.luvionxt.data.innertube.PlaybackTracker
import com.argon.luvionxt.data.listentogether.ListenTogether
import com.argon.luvionxt.data.model.QueueTier
import com.argon.luvionxt.data.stats.ListeningRecorder
import com.argon.luvionxt.playback.AudioCache
import com.argon.luvionxt.playback.AudioOutputStatus
import com.argon.luvionxt.playback.CrossfadeController
import com.argon.luvionxt.playback.QualityUpgrade
import com.argon.luvionxt.playback.SessionTasteFeedback
import com.argon.luvionxt.playback.SleepTimer
import com.argon.luvionxt.playback.audio.SessionDsp
import com.argon.luvionxt.playback.cache.ReadAheadController
import com.argon.luvionxt.playback.diagnostics.NerdStatsPublisher
import com.argon.luvionxt.playback.lyrics.SessionLyrics
import com.argon.luvionxt.playback.presence.ScrobblePresence
import com.argon.luvionxt.playback.queue.SessionQueue
import com.argon.luvionxt.playback.queue.isQueueUndoRestoring
import com.argon.luvionxt.playback.queue.saveBoundedContextSnapshot
import com.argon.luvionxt.playback.queue.savePlaybackState
import com.argon.luvionxt.playback.queue.scheduleBoundedContextTopUp
import com.argon.luvionxt.playback.queue.syncBoundedContextCursor
import com.argon.luvionxt.playback.queueHistoryTrimCount
import com.argon.luvionxt.playback.queueTier
import com.argon.luvionxt.playback.recovery.PlaybackErrorRecovery
import com.argon.luvionxt.playback.rotateExpiredHistory
import com.argon.luvionxt.playback.toSong
import com.argon.luvionxt.playback.upgrade.QualityUpgradeController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel

/** What [TrackChangeDispatcher] needs from the player's owner, on the main thread. */
internal interface TrackChangeDispatcherHost {
        val context: Context
        val scope: CoroutineScope
        val player: ExoPlayer?
        val sessionPlayer: Player?
        val crossfade: CrossfadeController?
        var currentAudioInputFormat: Format?
        var lastPositionSeconds: Long
        var trackSelectedAt: Long?
        var audibleMediaId: String?
        var consecutiveErrorSkips: Int
        var swappingMediaId: String?
        val dsp: SessionDsp
        val nerdStats: NerdStatsPublisher
        val readAhead: ReadAheadController
        val queue: SessionQueue
        val upgrade: QualityUpgradeController
        val recovery: PlaybackErrorRecovery
        val lyrics: SessionLyrics
        val presence: ScrobblePresence
        fun recordPlaybackMemory(reason: String)
        fun publishWidgetState(playing: Boolean? = null)
}

/**
 * What happens when a track becomes the current one, in order, however it got
 * there: the queue moving on, the listener, or a handoff between the players.
 */
internal class TrackChangeDispatcher(host: TrackChangeDispatcherHost) : TrackChangeDispatcherHost by host {

    private val remoteArtwork = RemoteArtworkResolver(host)

    fun registerCurrentPlay() {
        player?.currentMediaItem?.mediaId?.let(PlaybackTracker::onPlaying)
    }

    /**
     * Everything that has to happen when a different song becomes the one
     * playing: history, scrobbles, ListenBrainz, the sleep timer, read-ahead
     * and the second look for a better copy.
     *
     * Called from two places, and it has to be, because there are now two ways
     * for the current song to change. ExoPlayer's own item transition covers
     * the ordinary ones — the queue advancing, a skip, a repeat. A crossfade
     * covers none of them: the incoming track starts life as the *first* item
     * of the other player, which fires a transition on a player nothing is
     * listening to yet, so [adoptPlayer] calls this by hand at the handoff.
     * Before that split existed this logic lived inside the callback, and
     * moving to two players would have silently stopped every crossfaded track
     * from being scrobbled, recorded, or read ahead for.
     *
     * @param previousEnded whether the song being replaced ran to its end, as
     *   opposed to being skipped past. Only an ended song is a listen.
     * @param alreadyAudible whether the track was already sounding when it
     *   became current, which is only true of a crossfade handoff.
     */
    fun onTrackBecameCurrent(
        mediaItem: MediaItem?,
        previousEnded: Boolean,
        reason: Int,
        alreadyAudible: Boolean = false,
    ) {
        val exoPlayer = player ?: return
        if (mediaItem != null) recordPlaybackMemory("track")
        queue.syncBoundedContextCursor(exoPlayer, mediaItem)
        if (queue.boundedContextWindow != null && !ListenTogether.state.value.inParty) {
            queue.saveBoundedContextSnapshot(exoPlayer)
        }
        currentAudioInputFormat = null
        NerdStats.onTrackTransition(mediaItem?.mediaId)
        // A rendition discarded and fetched again comes back under the same
        // URI, so a size measured for the last track isn't kept past it.
        nerdStats.measuredBitrateCache.clear()
        AudioOutputStatus.onTrackTransition()
        // The entry this track is read from now counts as played — the only
        // kind the Cached songs folder lists. See [AudioCache.Origin].
        mediaItem?.let { AudioCache.notePlayed(it.toSong(), it.localConfiguration?.uri) }
        readAhead.scheduleForeignCachePurge()
        mediaItem?.mediaId?.let { id ->
            nerdStats.resolveLocalBitrate(id, mediaItem)
        }

        // A crossfade handoff never fires [formatListener] for the entering
        // track — [CrossfadeController] starts its decoder during ARMING,
        // while the listener is still on the outgoing player, and it isn't
        // reattached until this handoff, by which point the format has
        // already been reported once and won't be again. The claim from
        // source resolution stands in until the decoder itself confirms or
        // corrects it — see [formatListener]'s onAudioInputFormatChanged.
        dsp.activeTrackIsDolbyAtmos = NerdStats.declaredFormat(mediaItem?.mediaId)?.isDolbyAtmos == true
        dsp.applySpatialAudioEnabled()

        // A genuinely different track, so the gain is re-read for it. A
        // quality upgrade never reaches here — it returns early in
        // [Player.Listener.onMediaItemTransition] via [swappingMediaId] — which
        // is precisely what carries the applied gain across the swap.
        dsp.setupLoudness(mediaItem?.mediaId)
        if (mediaItem == null || !nerdStats.isLocalPlayback(mediaItem.mediaId, mediaItem)) {
            dsp.scheduleLoudnessRetry(mediaItem?.mediaId)
        }

        // Keep a real, bounded history in the player rather than merely hiding
        // old rows in Compose. MediaController mirrors the playlist across the
        // session boundary, persistence snapshots it, and crossfade duplicates
        // it onto the standby player, so letting completed entries accumulate
        // made every one of those paths progressively more expensive.
        val expiredHistory = queueHistoryTrimCount(exoPlayer.currentMediaItemIndex)
        if (expiredHistory > 0 && !queue.isQueueUndoRestoring(exoPlayer)) {
            if (queue.boundedContextWindow != null) {
                // In bounded mode the logical QueueWindow owns repeat/cycle
                // state. The player timeline only retains the recent history;
                // rotating expired rows would reintroduce them ahead of the
                // logical cursor and make a cycle look unconsumed.
                exoPlayer.removeMediaItems(0, expiredHistory)
            } else if (exoPlayer.repeatMode == Player.REPEAT_MODE_ALL) {
                // Repeat-all still means the whole queue. Rotate history that
                // has fallen out of the visible 25-song window to the end
                // instead of deleting it; it becomes upcoming again in the
                // same order and the loop can continue indefinitely.
                exoPlayer.rotateExpiredHistory(expiredHistory)
            } else {
                exoPlayer.removeMediaItems(0, expiredHistory)
            }
        }
        queue.scheduleBoundedContextTopUp()
        // A *different* track is a clean slate for [recoverFrom], and so is the
        // same track becoming current for any reason other than that method's
        // own retry. The distinction is the whole of the reported loading loop.
        //
        // This was an unconditional clear, on the reasoning that the count exists
        // to stop one broken stream looping rather than to hold a grudge for the
        // session — and that reasoning is right about the listener pressing play
        // again, which is why it is kept below. What it missed is that "a track
        // became current" is not the same event as "something other than the
        // retry happened": ExoPlayer fires a transition for PLAYLIST_CHANGED and
        // for SEEK, and [recoverFrom]'s recovery *is* a seek — so the counter was
        // reset by the very retries it was counting. The report shows four resets
        // in 2m41s, each followed by a fresh "attempt 1", eight failures against
        // a budget of two, and roughly twenty-seven full resolve walks for one
        // unplayable track. [retryingMediaId] is the one case that must not
        // reset; everything else still does.
        val becameCurrent = mediaItem?.mediaId
        if (becameCurrent == null || becameCurrent != recovery.retryingMediaId) {
            recovery.recoveries.clear()
        }
        recovery.retryingMediaId = null

        // Where the wait starts, for the log in onIsPlayingChanged — unless
        // there was no wait. A crossfaded track has been audible for as long as
        // it has been current, so `onIsPlayingChanged` will never fire for it
        // and an armed timer would sit there until some unrelated buffering
        // blip tripped it, reporting a wait of seconds for a track that started
        // instantly. Measured one at 16871ms.
        trackSelectedAt = if (alreadyAudible) null else SystemClock.elapsedRealtime()
        if (alreadyAudible) {
            TrackLog.d(
                "BitChord",
                "TIMING first audio: 0ms, the crossfade covered it",
                about = mediaItem?.mediaId,
            )
            // The other way a track becomes audible. `onIsPlayingChanged` never
            // fires across a crossfade handoff — the incoming track has been
            // sounding since before it was current — so without this a blended
            // advance would leave every track looking like it never started.
            audibleMediaId = mediaItem?.mediaId
            consecutiveErrorSkips = 0
        }
        // And the same instant on the wall clock, which is the one
        // logcat stamps its lines with — see [TrackLog].
        mediaItem?.mediaId?.let(TrackLog::onTrackStarted)
        // A play beginning is what ends the last one's upgrade verdict. Here
        // rather than in [QualityUpgrade.forget] because that runs on the
        // failure and rollback paths, where a previous "no" is exactly what
        // should be kept.
        mediaItem?.mediaId?.let {
            QualityUpgrade.onPlaybackStarted(
                it,
                mediaItem.localConfiguration?.uri?.let(QualityUpgrade::cacheTag),
            )
        }
        TrackLog.d(
            "BitChord",
            "TIMING track selected: ${mediaItem?.mediaId} (reason=$reason)",
            about = mediaItem?.mediaId,
        )

        // currentPosition already belongs to the new item by now, so
        // the outgoing track is closed out on the last sampled value.
        val prevPlayedMs = lastPositionSeconds * 1000L
        PlaybackTracker.onTrackChanged(lastPositionSeconds)
        lastPositionSeconds = 0

        // And the local record, which needs the transition even when the track
        // id doesn't change: repeat-one plays the same song again, and without
        // this the second play through is a continuation of the first and is
        // never counted.
        ListeningRecorder.onStopped()
        val newSong = mediaItem?.toSong()
        val durationMs = exoPlayer.duration.takeIf { it > 0 }

        // ListenBrainz: submit finished for old song (when it ended naturally or
        // reached ListenBrainz's ≥50% / ≥4-minute threshold) and playing_now for
        // the new song.
        val ended = previousEnded
        val prevSong = presence.listeningSong
        val prevDurMs = presence.listeningDurationMs
        if (prevSong != null) {
            if (ended || prevPlayedMs >= 30_000L || (prevDurMs != null && prevDurMs > 0L && prevPlayedMs * 2L >= prevDurMs)) {
                SessionTasteFeedback.recordCompletedOrLiked(prevSong)
            } else if (
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK &&
                prevPlayedMs < SessionTasteFeedback.EARLY_SKIP_THRESHOLD_MS &&
                prevSong.queueTier != com.argon.luvionxt.data.model.QueueTier.USER_QUEUE
            ) {
                if (SessionTasteFeedback.recordEarlySkip(prevSong)) {
                    val cooledArtist = SessionTasteFeedback.primaryArtistKey(prevSong)
                    if (cooledArtist.isNotBlank()) {
                        val currentIdx = exoPlayer.currentMediaItemIndex
                        for (i in exoPlayer.mediaItemCount - 1 downTo currentIdx + 1) {
                            val upcoming = exoPlayer.getMediaItemAt(i).toSong()
                            if (upcoming.queueTier == com.argon.luvionxt.data.model.QueueTier.AUTOPLAY &&
                                SessionTasteFeedback.primaryArtistKey(upcoming) == cooledArtist
                            ) {
                                exoPlayer.removeMediaItem(i)
                            }
                        }
                    }
                }
            }
        }
        presence.onTrackListen(newSong, durationMs, exoPlayer.isPlaying, ended, prevPlayedMs)

        // The renderer is still configured for the track that just ended at
        // this point. Clear its measurements before Discord takes its snapshot
        // too, otherwise a new lossy track briefly inherits the previous
        // track's Lossless/Atmos line and that stale network push can win the
        // race against the decoder's correction.
        NerdStats.current.value = null

        // Discord: the whole of "live updating" for a card whose bar Discord
        // draws itself. Only a track change needs a new presence; the countdown
        // in between is Discord's own arithmetic.
        presence.pushIfPlaying(exoPlayer)

        // "Sleep after this song": the queue moving on by itself is the
        // moment the track the user meant has finished. REPEAT counts
        // too, or the timer would never fire with repeat-one on.
        if (ended && SleepTimer.afterTrack.value) {
            sleepPauseTarget(sessionPlayer, exoPlayer)?.pause()
            SleepTimer.cancel()
        }
        if (exoPlayer.isPlaying) registerCurrentPlay()
        queue.savePlaybackState(exoPlayer)
        readAhead.convertVideosAround(exoPlayer)
        readAhead.prefetchAround(exoPlayer)
        // The second look belongs to the track it was started for; the
        // queue moving on ends it — unless it is already proving what it
        // found, see [cancelStaleUpgradeJob] — and starts the new
        // track's own, which nothing else here would. The
        // track arriving has usually been resolved already, by
        // ExoPlayer preparing the next item while this one played, so
        // it is pending by now; the ones that aren't are picked up by
        // the sampler in [reportProgress].
        upgrade.cancelStaleUpgradeJob()
        upgrade.lookForBetterCopy(exoPlayer)
        // Covers crossfades too: a blended advance never reaches
        // onMediaItemTransition, and [adoptPlayer] calls this handler by hand.
        publishWidgetState()
        remoteArtwork.resolveIfNeeded(mediaItem)
        lyrics.load()
        if (exoPlayer.isPlaying) lyrics.start()
    }
}
