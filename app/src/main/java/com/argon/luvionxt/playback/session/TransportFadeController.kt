package com.argon.luvionxt.playback.session

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.Player
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlin.math.PI
import kotlin.math.cos

/**
 * Smooth volume fade controller for manual play, pause, next, and previous actions.
 *
 * Lives on [SessionPlayer] so in-app buttons, Bluetooth headsets, Wear OS, Android Auto,
 * and lockscreen controls share the exact same behavior without growing `PlaybackService.kt`.
 * Always bypassed when disabled (`0 ms`), when Bit-Perfect output or Cast is active, or
 * when another controller (Crossfade, AutoMix, Quality Upgrade, Sleep Timer) owns volume.
 */
internal class TransportFadeController(
    private val durationMsProvider: () -> Int,
    private val isOutputBypassed: () -> Boolean,
    private val isExternalVolumeOwner: () -> Boolean,
    private val schedule: (delayMs: Long, runnable: Runnable) -> Cancellable = defaultScheduler(),
    private val clockMs: () -> Long = SystemClock::elapsedRealtime,
) {
    fun interface Cancellable {
        fun cancel()
    }

    private enum class Mode { NONE, FADE_IN, FADE_OUT_PAUSE, FADE_OUT_SKIP }

    private var activeJob: Cancellable? = null
    private var activeMode: Mode = Mode.NONE
    private var activePlayer: Player? = null
    private var pendingCommit: (() -> Unit)? = null
    private var pendingFuture: SettableFuture<Unit>? = null
    private var touchedVolume: Boolean = false

    val hasPendingPause: Boolean get() = activeMode == Mode.FADE_OUT_PAUSE && pendingCommit != null

    fun fadeInPlay(player: Player, startPlayback: () -> Unit) {
        val dur = durationMsProvider().coerceIn(0, MAX_FADE_MS)
        if (dur <= 0 || isOutputBypassed() || isExternalVolumeOwner()) {
            // Only discard a pending pause on explicit play; never drop a pending skip.
            val wasPendingPause = activeMode == Mode.FADE_OUT_PAUSE
            cancelAndRestore(player, commitPending = !wasPendingPause)
            startPlayback()
            return
        }
        val prevMode = activeMode
        val prevCommit = pendingCommit
        val prevFuture = detachPendingFuture()
        cancelPendingOnly()

        if (prevMode == Mode.FADE_OUT_PAUSE) {
            // User tapped Play mid-pause-fade: cancel the pause and smoothly ramp back up.
            val from = player.volume.coerceIn(0f, 1f)
            startPlayback()
            prevFuture?.set(Unit)
            if (from >= 0.99f) {
                finishAtUnity(player)
                return
            }
            val span = (dur * (1f - from)).toLong().coerceAtLeast(STEP_MS)
            startRamp(player, from, 1f, span, Mode.FADE_IN) {
                finishAtUnity(player)
            }
            return
        }

        if (prevMode == Mode.FADE_OUT_SKIP && prevCommit != null) {
            // Never drop a pending skip on Play: execute the skip first, then fade in.
            prevCommit()
            val from = player.volume.coerceIn(0f, 1f)
            startPlayback()
            prevFuture?.set(Unit)
            val span = (dur * (1f - from)).toLong().coerceAtLeast(STEP_MS)
            startRamp(player, from, 1f, span, Mode.FADE_IN) {
                finishAtUnity(player)
            }
            return
        }
        prevFuture?.set(Unit)

        if (player.isPlaying) {
            if (touchedVolume) finishAtUnity(player)
            startPlayback()
            return
        }
        touchedVolume = true
        activePlayer = player
        player.volume = 0f
        startPlayback()
        startRamp(player, 0f, 1f, dur.toLong(), Mode.FADE_IN) {
            finishAtUnity(player)
        }
    }

    fun fadeOutPause(player: Player, commitPause: () -> Unit): ListenableFuture<*> {
        val dur = durationMsProvider().coerceIn(0, MAX_FADE_MS)
        if (dur <= 0 || isOutputBypassed() || isExternalVolumeOwner() || !player.playWhenReady) {
            cancelAndRestore(player, commitPending = true)
            commitPause()
            return Futures.immediateVoidFuture()
        }
        if (activeMode == Mode.FADE_OUT_PAUSE) {
            // Second pause tap while fading out finishes immediately.
            val prevFuture = detachPendingFuture()
            cancelPendingOnly()
            commitPause()
            finishAtUnity(player)
            prevFuture?.set(Unit)
            return Futures.immediateVoidFuture()
        }
        if (activeMode == Mode.FADE_OUT_SKIP) {
            // Carry out the pending skip before pausing.
            val prevFuture = detachPendingFuture()
            val skip = pendingCommit
            cancelPendingOnly()
            skip?.invoke()
            commitPause()
            finishAtUnity(player)
            prevFuture?.set(Unit)
            return Futures.immediateVoidFuture()
        }
        cancelPendingOnly()
        val from = player.volume.coerceIn(0f, 1f)
        if (from <= 0.01f) {
            commitPause()
            finishAtUnity(player)
            return Futures.immediateVoidFuture()
        }
        val span = (dur * from).toLong().coerceAtLeast(STEP_MS)
        val future = SettableFuture.create<Unit>()
        touchedVolume = true
        activePlayer = player
        pendingCommit = commitPause
        pendingFuture = future
        startRamp(player, from, 0f, span, Mode.FADE_OUT_PAUSE) {
            val action = pendingCommit
            pendingCommit = null
            if (pendingFuture === future) pendingFuture = null
            action?.invoke()
            finishAtUnity(player)
            future.set(Unit)
        }
        return future
    }

    fun fadeSkip(player: Player, performSkip: () -> Unit): ListenableFuture<*> {
        val dur = durationMsProvider().coerceIn(0, MAX_FADE_MS)
        if (dur <= 0 || isOutputBypassed() || isExternalVolumeOwner() || !player.playWhenReady) {
            cancelAndRestore(player, commitPending = true)
            performSkip()
            return Futures.immediateVoidFuture()
        }
        val halfMs = (dur / 2).coerceIn(MIN_SKIP_HALF_MS, MAX_SKIP_HALF_MS).toLong()
        if (activeMode == Mode.FADE_OUT_SKIP) {
            // Rapid repeated taps execute BOTH the pending skip and the new skip immediately
            // so 2 taps skip 2 tracks without stacking fade-out delays.
            val prevFuture = detachPendingFuture()
            val firstSkip = pendingCommit
            cancelPendingOnly()
            touchedVolume = true
            activePlayer = player
            player.volume = 0f
            firstSkip?.invoke()
            performSkip()
            prevFuture?.set(Unit)
            if (player.playWhenReady && !isOutputBypassed() && !isExternalVolumeOwner()) {
                startRamp(player, 0f, 1f, halfMs, Mode.FADE_IN) {
                    finishAtUnity(player)
                }
            } else {
                finishAtUnity(player)
            }
            return Futures.immediateVoidFuture()
        }
        if (activeMode == Mode.FADE_OUT_PAUSE) {
            // User skipped while pausing: execute the pause first, then skip immediately at unity.
            val prevFuture = detachPendingFuture()
            val pause = pendingCommit
            cancelPendingOnly()
            pause?.invoke()
            finishAtUnity(player)
            performSkip()
            prevFuture?.set(Unit)
            return Futures.immediateVoidFuture()
        }
        cancelPendingOnly()
        val from = player.volume.coerceIn(0f, 1f)
        val future = SettableFuture.create<Unit>()
        touchedVolume = true
        activePlayer = player
        pendingCommit = performSkip
        pendingFuture = future
        startRamp(player, from, 0f, halfMs, Mode.FADE_OUT_SKIP) {
            val action = pendingCommit
            pendingCommit = null
            if (pendingFuture === future) pendingFuture = null
            action?.invoke()
            // Complete the future right after the skip commits so SimpleBasePlayer's placeholder
            // matches the real ExoPlayer media item with zero A->B->A->B bounce while fading in.
            future.set(Unit)
            if (player.playWhenReady && !isOutputBypassed() && !isExternalVolumeOwner()) {
                player.volume = 0f
                startRamp(player, 0f, 1f, halfMs, Mode.FADE_IN) {
                    finishAtUnity(player)
                }
            } else {
                finishAtUnity(player)
            }
        }
        return future
    }

    /**
     * Cancels any active ramp and restores unity volume. When [commitPending] is true
     * (default), any deferred pause or skip is executed immediately so user intent is
     * never silently dropped. Returns whether a pause was pending and committed.
     */
    fun cancelAndRestore(player: Player? = null, commitPending: Boolean = true): Boolean {
        val wasPendingPause = activeMode == Mode.FADE_OUT_PAUSE && pendingCommit != null
        val deferred = if (commitPending) pendingCommit else null
        val prevFuture = detachPendingFuture()
        cancelPendingOnly()
        val target = player ?: activePlayer
        activePlayer = null
        deferred?.invoke()
        if (touchedVolume) {
            touchedVolume = false
            if (target != null && !isExternalVolumeOwner()) {
                runCatching { target.volume = 1f }
            }
        }
        prevFuture?.set(Unit)
        return commitPending && wasPendingPause
    }

    /**
     * Prepares for a direct seek to a specific queue item: cancels any pending skip fade
     * without firing its stale skip action (so it cannot jump away from the user's explicit
     * target), while still committing any pending pause so pause intent is never lost.
     */
    fun cancelPendingSkip(player: Player? = null) {
        val dropSkip = activeMode == Mode.FADE_OUT_SKIP
        cancelAndRestore(player, commitPending = !dropSkip)
    }

    private fun detachPendingFuture(): SettableFuture<Unit>? = pendingFuture.also { pendingFuture = null }

    private fun cancelPendingOnly() {
        activeJob?.cancel()
        activeJob = null
        activeMode = Mode.NONE
        pendingCommit = null
        detachPendingFuture()?.set(Unit)
    }

    private fun finishAtUnity(player: Player) {
        activeJob = null
        activeMode = Mode.NONE
        activePlayer = null
        pendingCommit = null
        touchedVolume = false
        if (!isExternalVolumeOwner()) {
            runCatching { player.volume = 1f }
        }
    }

    private fun startRamp(
        player: Player,
        from: Float,
        to: Float,
        durationMs: Long,
        mode: Mode,
        onComplete: () -> Unit,
    ) {
        activeMode = mode
        activePlayer = player
        val startTime = clockMs()
        val safeSpan = durationMs.coerceAtLeast(1L)

        lateinit var step: Runnable
        step = Runnable {
            if (activeMode != mode || activePlayer !== player) return@Runnable
            if (isOutputBypassed() || isExternalVolumeOwner()) {
                cancelAndRestore(player, commitPending = true)
                return@Runnable
            }
            val elapsed = (clockMs() - startTime).coerceAtLeast(0L)
            val progress = (elapsed.toFloat() / safeSpan.toFloat()).coerceIn(0f, 1f)
            val eased = cosineEase(progress)
            val level = (from + (to - from) * eased).coerceIn(0f, 1f)
            runCatching { player.volume = level }
            if (progress >= 1f) {
                activeJob = null
                activeMode = Mode.NONE
                onComplete()
            } else {
                activeJob = schedule(STEP_MS, step)
            }
        }
        activeJob = schedule(STEP_MS, step)
    }

    companion object {
        const val STEP_MS = 16L
        const val MAX_FADE_MS = 1000
        const val MIN_SKIP_HALF_MS = 80
        const val MAX_SKIP_HALF_MS = 350

        internal fun cosineEase(progress: Float): Float {
            val p = progress.coerceIn(0f, 1f)
            return (0.5 - 0.5 * cos(p * PI)).toFloat()
        }

        private fun defaultScheduler(): (Long, Runnable) -> Cancellable {
            val handler = Handler(Looper.getMainLooper())
            return { delayMs, runnable ->
                handler.postDelayed(runnable, delayMs)
                Cancellable { handler.removeCallbacks(runnable) }
            }
        }
    }
}
