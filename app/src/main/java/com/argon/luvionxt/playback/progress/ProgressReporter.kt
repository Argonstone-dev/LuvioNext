package com.argon.luvionxt.playback.progress

import android.os.SystemClock
import com.argon.luvionxt.playback.sleepPauseTarget
import androidx.media3.common.Player
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import com.argon.luvionxt.data.innertube.PlaybackTracker
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.data.stats.ListeningRecorder
import com.argon.luvionxt.playback.SleepTimer
import com.argon.luvionxt.playback.cast.Speakers
import com.argon.luvionxt.playback.diagnostics.NerdStatsPublisher
import com.argon.luvionxt.playback.toSong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The loops that follow playback by the clock: the once-a-second sample that
 * feeds history and statistics, and the sleep timer.
 */
internal class ProgressReporter(
    private val scope: CoroutineScope,
    private val speakers: Speakers,
    private val nerdStats: NerdStatsPublisher,
    private val host: Host,
) {
    /** What the loops need from the player's owner, on the main thread. */
    interface Host {
        val player: ExoPlayer?

        /** The session's player, which routes pause to whichever speaker is sounding. */
        val sessionPlayer: Player?

        /** The whole seconds last heard of the current track. */
        var lastPositionSeconds: Long

        fun memoryUnderPressure(): Boolean
        fun recordMemoryPressure()
        fun savePlaybackState(player: ExoPlayer)
        fun lookForBetterCopy(player: ExoPlayer)
    }

    private val player: ExoPlayer?
        get() = host.player

    private var lastPressureReportAt: Long? = null

    /**
     * Feeds played-seconds to [PlaybackTracker]. The tracker can't read the
     * player itself — ExoPlayer is confined to this thread — and a history
     * entry with no watchtime behind it barely registers as a listen, so the
     * sampling has to come from here.
     */
    fun reportProgress() {
        scope.launch {
            // Whether the last tick counted listening on a remote speaker: see below.
            var remoteSampling = false
            while (isActive) {
                // Re-read every tick rather than captured once: the session
                // moves between two players, and a sampler pinned to the one
                // that happened to be first would go on reporting a player that
                // has been silent since the last crossfade.
                val player = host.player
                if (player != null && (player.isPlaying || player.isLoading) && host.memoryUnderPressure()) {
                    val now = SystemClock.elapsedRealtime()
                    if (lastPressureReportAt?.let { now - it >= 30_000 } != false) {
                        lastPressureReportAt = now
                        host.recordMemoryPressure()
                    }
                }
                if (player != null && player.isPlaying) {
                    host.lastPositionSeconds = player.currentPosition / 1000
                    player.currentMediaItem?.mediaId?.let {
                        PlaybackTracker.onProgress(it, host.lastPositionSeconds)
                    }
                    // The device's own listening record — see [ListeningRecorder],
                    // which counts wall-clock time between ticks rather than
                    // reading the position. This loop is the only place in the app
                    // that ticks exactly while audio is coming out, which is what
                    // makes it the right place to count from.
                    player.currentMediaItem?.toSong()?.let {
                        ListeningRecorder.onSample(it, player.duration)
                    }
                    // Only two primitive preference values. Queue JSON is
                    // written from onTimelineChanged, never from this loop.
                    host.savePlaybackState(player)
                    // The renderer can settle on its format a moment after the
                    // track change, which no callback of ours follows up on.
                    nerdStats.publishNerdStats()
                    // The backstop for the second look. The callbacks that
                    // start it fire at moments a track may not be resolved
                    // yet — the resolve happens on the loader thread when the
                    // source is opened, which for a track skipped to directly
                    // is after its own transition has been and gone. Cheap to
                    // repeat: it returns immediately unless the track is
                    // pending and nothing is already looking.
                    host.lookForBetterCopy(player)
                } else if (speakers.active) {
                    // On a speaker (Cast, the watch) the phone's player is held paused on
                    // purpose and the receiver owns the clock, so the branch above never runs and
                    // none of that listening reached the listening record. The receiver's own
                    // isPlaying is the tick here; the phone's current item is the receiver's track
                    // (it follows the receiver), and the receiver knows the real length.
                    val playingRemotely = speakers.isPlaying
                    if (playingRemotely) {
                        player?.currentMediaItem?.toSong()?.let {
                            val length = speakers.durationMs.takeIf { d -> d != C.TIME_UNSET && d > 0 }
                                ?: (player?.duration ?: 0L)
                            ListeningRecorder.onSample(it, length)
                        }
                    } else if (remoteSampling) {
                        // Paused on the speaker: close the gap like a local pause does.
                        ListeningRecorder.onStopped()
                    }
                    remoteSampling = playingRemotely
                } else if (remoteSampling) {
                    remoteSampling = false
                    ListeningRecorder.onStopped()
                }
                delay(PROGRESS_SAMPLE_MS)
            }
        }
    }

    /**
     * Pause when the sleep timer runs out.
     *
     * `collectLatest` is what makes re-setting the timer work: the pending wait
     * is cancelled and restarted on the new deadline instead of both firing.
     */
    fun watchSleepTimer() {
        scope.launch {
            SleepTimer.deadline.collectLatest { deadline ->
                if (deadline == null) return@collectLatest
                // The player this timer turned down, if it did. Only that one
                // is turned back up: the crossfade owns both players' volume
                // the rest of the time, and resetting it whenever a timer is
                // cancelled or reset would cut into a fade it is running.
                var faded: ExoPlayer? = null
                try {
                    val fadeDurationMs = if (AppSettings.sleepTimerFadeOut.value) SleepTimer.FADE_OUT_DURATION_MS else 0L
                    val totalRemaining = deadline - SystemClock.elapsedRealtime()
                    val waitBeforeFade = (totalRemaining - fadeDurationMs).coerceAtLeast(0L)
                    if (waitBeforeFade > 0) delay(waitBeforeFade)

                    val remainingBeforeFade = deadline - SystemClock.elapsedRealtime()
                    if (fadeDurationMs > 0 && remainingBeforeFade > 0) {
                        val fadeStart = SystemClock.elapsedRealtime()
                        val actualDuration = remainingBeforeFade.coerceAtMost(fadeDurationMs)
                        while (true) {
                            val elapsed = SystemClock.elapsedRealtime() - fadeStart
                            val remaining = (actualDuration - elapsed).coerceAtLeast(0L)
                            player?.let {
                                it.volume = SleepTimer.calculateFadeVolume(remaining, actualDuration, true)
                                faded = it
                            }
                            if (elapsed >= actualDuration) break
                            delay(100L)
                        }
                    }

                    sleepPauseTarget(host.sessionPlayer, player)?.pause()
                    SleepTimer.cancel()
                } finally {
                    faded?.volume = 1f
                }
            }
        }
    }

    private companion object {
        /** How often played-seconds are sampled off the player. */
        const val PROGRESS_SAMPLE_MS = 5_000L
    }
}
