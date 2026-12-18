package com.argon.luvionxt.playback.session

import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.FlagSet
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import androidx.media3.session.DefaultMediaNotificationProvider
import com.argon.luvionxt.data.listentogether.ListenTogether
import com.argon.luvionxt.playback.CrossfadeController
import com.argon.luvionxt.playback.PartySync
import com.argon.luvionxt.playback.QueueCoordinator
import com.argon.luvionxt.playback.QueueShuffle
import com.argon.luvionxt.playback.audio.bitperfect.DacVolume
import com.argon.luvionxt.playback.cast.CastSink
import com.argon.luvionxt.playback.cast.RemoteSpeaker
import com.argon.luvionxt.playback.replayFromHistory
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.roundToInt

/**
 * What the MediaSession, and so every control surface, actually talks to.
 *
 * Two behaviours are grafted onto the player here rather than left to
 * ExoPlayer's defaults:
 *
 * **Back restarts the track.** ExoPlayer already implements
 * restart-then-skip in [Player.seekToPrevious], gated on
 * `maxSeekToPreviousPosition`. External surfaces don't use it:
 * [DefaultMediaNotificationProvider] binds its previous button to
 * `COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM`, which skips unconditionally. So
 * that command is redirected rather than left to behave differently
 * depending on which back button was pressed.
 *
 * **A skip cancels the crossfade.** Blending is for a track running out,
 * not for one being changed: told to move on, the listener wants the song
 * they were on to stop, not to keep playing over the one they asked for.
 * So every skip tells [CrossfadeController] to drop whatever is in flight
 * and then moves the queue plainly.
 *
 * Command availability is deliberately untouched — mutating it through a
 * [ForwardingPlayer] means intercepting listener callbacks too. The one
 * consequence is the first track of a queue, where ExoPlayer withholds
 * `COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM` for want of a previous item: back
 * stays inert on those surfaces, exactly as it already was. In the app it
 * restarts, since that path asks for `COMMAND_SEEK_TO_PREVIOUS`.
 */
internal class SessionPlayer(
    player: Player,
    private val crossfade: CrossfadeController,
    /**
     * Reports that what just came through here was the *user's* doing.
     *
     * This wrapper is the door every external surface knocks on — the
     * app, the notification, a headset button, Android Auto — while the
     * service's own programmatic moves go straight to the ExoPlayer
     * underneath it. That asymmetry is the whole reason a party can tell
     * a listener's action from its own corrections. See [PartySync].
     */
    private val onUserIntent: () -> Unit,
    private val onQueueReplaced: (List<MediaItem>) -> Unit,
    /** @see PartySync.shouldDeferPlay */
    private val deferPlayToParty: () -> Boolean,
    /** @see PartySync.onLockedTransport */
    private val lockedTransport: (Boolean) -> Boolean,
    /** Cast or the watch, whichever is the speaker — its clock is what this reports. */
    private val cast: RemoteSpeaker,
    private val onQueueUndoRouteChanged: () -> Unit,
    /** Flips the app's own shuffle — the queue edit in [QueueShuffle]. */
    private val onShuffleRequest: () -> Unit,
    /** A play or pause meant for this phone's player. */
    private val onPlayIntent: (Boolean) -> Unit,
    /** Whether an output failure left the player needing to be prepared again. */
    private val stoppedByOutput: (Player) -> Boolean,
    private val getSubtitle: () -> String?,
) : ForwardingPlayer(player), CastSink {

    // The listeners registered through this wrapper, kept so the receiver's
    // changes can be announced to them. The phone's own player never
    // announces them — it is paused, and as far as it knows nothing is
    // happening.
    private val listeners = CopyOnWriteArraySet<Player.Listener>()
    private var reportedPlayWhenReady = false
    private var reportedPlaybackState = Player.STATE_IDLE
    private var reportedIsPlaying = false
    private val transportFade = TransportFadeController(
        durationMsProvider = { com.argon.luvionxt.data.settings.AppSettings.playbackFadeMs.value },
        isOutputBypassed = {
            cast.active || com.argon.luvionxt.playback.audio.bitperfect.BitPerfectOutput.status.value.active
        },
        isExternalVolumeOwner = {
            crossfade.isTransitioning() ||
                com.argon.luvionxt.playback.upgrade.QualityUpgradeController.isBlendingVolume ||
                (com.argon.luvionxt.data.settings.AppSettings.sleepTimerFadeOut.value &&
                    com.argon.luvionxt.playback.SleepTimer.remainingMs()
                        ?.let { it < com.argon.luvionxt.playback.SleepTimer.FADE_OUT_DURATION_MS } == true)
        },
    )

    /** Flushes any deferred pause/skip fade before this wrapper is retired or swapped. */
    fun flushPendingTransportFade(): Boolean = transportFade.cancelAndRestore(wrappedPlayer, commitPending = true)

    /** Pauses immediately with no fade (used when handing off a pause across a player swap). */
    fun pauseNow() {
        transportFade.cancelAndRestore(wrappedPlayer, commitPending = false)
        super.pause()
    }

    init {
        cast.sink = this
    }

    private companion object {
        val CAST_DEVICE: DeviceInfo = DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE)
            .setMinVolume(0)
            .setMaxVolume(100)
            .build()

        /** A hardware key press, as a share of the receiver's range. */
        const val VOLUME_STEP = 0.05f

        /**
         * A DAC on direct USB output, whose volume is its own hardware
         * attenuator: remote, as far as Android's volume keys are
         * concerned, since the music stream no longer reaches it.
         */
        val DAC_DEVICE: DeviceInfo = DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE)
            .setMinVolume(0)
            .setMaxVolume(100)
            .build()

        val DEVICE_VOLUME_COMMANDS = intArrayOf(
            Player.COMMAND_GET_DEVICE_VOLUME,
            Player.COMMAND_SET_DEVICE_VOLUME,
            Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS,
            Player.COMMAND_ADJUST_DEVICE_VOLUME,
            Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS,
        )
    }

    /** The DAC's own volume stands in for the device's, unless a receiver is the speaker. */
    private val dac: Boolean get() = !cast.active && DacVolume.level.value != null

    private fun dacVolume(): Int = ((DacVolume.level.value ?: 0f) * 100).roundToInt()

    override fun getAvailableCommands(): Player.Commands =
        if (dac) super.getAvailableCommands().buildUpon().addAll(*DEVICE_VOLUME_COMMANDS).build()
        else super.getAvailableCommands()

    override fun isCommandAvailable(command: Int): Boolean =
        (dac && command in DEVICE_VOLUME_COMMANDS) || super.isCommandAvailable(command)

    /**
     * The DAC volume came or went ([routeChanged]), or moved. Told by the
     * service, since this wrapper is replaced at every handoff.
     */
    fun onDacVolumeChanged(routeChanged: Boolean) {
        if (cast.active) return
        if (routeChanged) {
            val commands = availableCommands
            listeners.forEach { it.onAvailableCommandsChanged(commands) }
            val events = Player.Events(FlagSet.Builder().add(Player.EVENT_AVAILABLE_COMMANDS_CHANGED).build())
            listeners.forEach { it.onEvents(this, events) }
            onRemoteRouteChanged()
        } else {
            onRemoteVolumeChanged()
        }
    }

    override fun addListener(listener: Player.Listener) {
        listeners += listener
        super.addListener(listener)
    }

    override fun removeListener(listener: Player.Listener) {
        listeners -= listener
        super.removeListener(listener)
    }

    // While a receiver is the speaker the phone's player is paused and its
    // clock is stale, so everything that describes playback is the
    // receiver's. The queue, the metadata and the commands stay the
    // phone's.
    override fun getPlayWhenReady() = if (cast.active) cast.playWhenReady else super.getPlayWhenReady()

    override fun isPlaying() = if (cast.active) cast.isPlaying else super.isPlaying()

    override fun getPlaybackState() = if (cast.active) cast.playbackState else super.getPlaybackState()

    // During a loop mix the song loops and follows the tempo ramp, so its
    // playhead is the mix's own, not the player's: the seek bar, the
    // lyrics and every controller read it here.
    override fun getCurrentPosition() =
        if (cast.active) cast.positionMs else crossfade.loopPositionMs() ?: super.getCurrentPosition()

    override fun getContentPosition() =
        if (cast.active) cast.positionMs else crossfade.loopPositionMs() ?: super.getContentPosition()

    private var lastMixPositionMs = C.TIME_UNSET

    /**
     * Re-anchors every controller on the loop mix's playhead. A wrap is a
     * deliberate jump back, announced as one (the lyrics follow it); a
     * re-anchor through the ramp is reported moving forward, so nothing
     * reads it as a seek.
     */
    fun announceMixPosition(wrapped: Boolean) {
        val now = currentPosition
        val before = if (wrapped && lastMixPositionMs != C.TIME_UNSET) lastMixPositionMs else (now - 1).coerceAtLeast(0L)
        lastMixPositionMs = now
        fun info(position: Long) = Player.PositionInfo(
            null,
            currentMediaItemIndex,
            currentMediaItem,
            null,
            currentPeriodIndex,
            position,
            position,
            C.INDEX_UNSET,
            C.INDEX_UNSET,
        )
        val old = info(before)
        val new = info(now)
        listeners.forEach { it.onPositionDiscontinuity(old, new, Player.DISCONTINUITY_REASON_INTERNAL) }
        val events = Player.Events(FlagSet.Builder().add(Player.EVENT_POSITION_DISCONTINUITY).build())
        listeners.forEach { it.onEvents(this, events) }
    }

    override fun getBufferedPosition() = if (cast.active) cast.positionMs else super.getBufferedPosition()

    override fun getContentBufferedPosition() =
        if (cast.active) cast.positionMs else super.getContentBufferedPosition()

    override fun getDuration(): Long =
        if (cast.active && cast.durationMs != C.TIME_UNSET) cast.durationMs else super.getDuration()

    override fun getContentDuration(): Long =
        if (cast.active && cast.durationMs != C.TIME_UNSET) cast.durationMs else super.getContentDuration()

    // The receiver is a remote output with a volume of its own, which is
    // what makes the hardware keys move it instead of the phone's.
    override fun getDeviceInfo(): DeviceInfo = when {
        cast.active -> CAST_DEVICE
        dac -> DAC_DEVICE
        else -> super.getDeviceInfo()
    }

    override fun getDeviceVolume(): Int = when {
        cast.active -> cast.deviceVolume
        dac -> dacVolume()
        else -> super.getDeviceVolume()
    }

    override fun isDeviceMuted(): Boolean = if (cast.active || dac) false else super.isDeviceMuted()

    override fun setDeviceVolume(volume: Int, flags: Int) {
        when {
            cast.active -> cast.setVolume(volume / 100f)
            dac -> DacVolume.set(volume / 100f)
            else -> super.setDeviceVolume(volume, flags)
        }
    }

    @Suppress("DEPRECATION")
    override fun setDeviceVolume(volume: Int) {
        when {
            cast.active -> cast.setVolume(volume / 100f)
            dac -> DacVolume.set(volume / 100f)
            else -> super.setDeviceVolume(volume)
        }
    }

    override fun increaseDeviceVolume(flags: Int) {
        when {
            cast.active -> nudgeReceiverVolume(+VOLUME_STEP)
            dac -> DacVolume.step(+1)
            else -> super.increaseDeviceVolume(flags)
        }
    }

    @Suppress("DEPRECATION")
    override fun increaseDeviceVolume() {
        when {
            cast.active -> nudgeReceiverVolume(+VOLUME_STEP)
            dac -> DacVolume.step(+1)
            else -> super.increaseDeviceVolume()
        }
    }

    override fun decreaseDeviceVolume(flags: Int) {
        when {
            cast.active -> nudgeReceiverVolume(-VOLUME_STEP)
            dac -> DacVolume.step(-1)
            else -> super.decreaseDeviceVolume(flags)
        }
    }

    @Suppress("DEPRECATION")
    override fun decreaseDeviceVolume() {
        when {
            cast.active -> nudgeReceiverVolume(-VOLUME_STEP)
            dac -> DacVolume.step(-1)
            else -> super.decreaseDeviceVolume()
        }
    }

    override fun setDeviceMuted(muted: Boolean, flags: Int) {
        if (!cast.active && !dac) super.setDeviceMuted(muted, flags)
    }

    @Suppress("DEPRECATION")
    override fun setDeviceMuted(muted: Boolean) {
        if (!cast.active && !dac) super.setDeviceMuted(muted)
    }

    private fun nudgeReceiverVolume(delta: Float) =
        cast.setVolume(cast.deviceVolume / 100f + delta)

    override fun onRemotePlaybackChanged() {
        val flags = FlagSet.Builder()
        val playWhenReady = getPlayWhenReady()
        val state = getPlaybackState()
        val playing = isPlaying()
        if (playWhenReady != reportedPlayWhenReady) {
            reportedPlayWhenReady = playWhenReady
            flags.add(Player.EVENT_PLAY_WHEN_READY_CHANGED)
            listeners.forEach {
                it.onPlayWhenReadyChanged(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE)
            }
        }
        if (state != reportedPlaybackState) {
            reportedPlaybackState = state
            flags.add(Player.EVENT_PLAYBACK_STATE_CHANGED)
            listeners.forEach { it.onPlaybackStateChanged(state) }
        }
        if (playing != reportedIsPlaying) {
            reportedIsPlaying = playing
            flags.add(Player.EVENT_IS_PLAYING_CHANGED)
            listeners.forEach { it.onIsPlayingChanged(playing) }
        }
        // Always: a controller extrapolates the position from the last one
        // it was given, and has to be re-anchored whenever the receiver
        // has been seeked, stalled or resumed.
        flags.add(Player.EVENT_POSITION_DISCONTINUITY)
        val position = Player.PositionInfo(
            null,
            currentMediaItemIndex,
            currentMediaItem,
            null,
            currentPeriodIndex,
            currentPosition,
            contentPosition,
            C.INDEX_UNSET,
            C.INDEX_UNSET,
        )
        listeners.forEach {
            it.onPositionDiscontinuity(position, position, Player.DISCONTINUITY_REASON_INTERNAL)
        }
        val events = Player.Events(flags.build())
        listeners.forEach { it.onEvents(this, events) }
    }

    override fun onRemoteRouteChanged() {
        onQueueUndoRouteChanged()
        val info = getDeviceInfo()
        listeners.forEach { it.onDeviceInfoChanged(info) }
        val events = Player.Events(FlagSet.Builder().add(Player.EVENT_DEVICE_INFO_CHANGED).build())
        listeners.forEach { it.onEvents(this, events) }
        onRemoteVolumeChanged()
    }

    override fun onRemoteVolumeChanged() {
        val volume = getDeviceVolume()
        val muted = isDeviceMuted()
        listeners.forEach { it.onDeviceVolumeChanged(volume, muted) }
        val events = Player.Events(FlagSet.Builder().add(Player.EVENT_DEVICE_VOLUME_CHANGED).build())
        listeners.forEach { it.onEvents(this, events) }
    }

    /** Back, on a receiver: restart past the first seconds, else the previous track. */
    private fun castPrevious() {
        if (cast.positionMs > wrappedPlayer.maxSeekToPreviousPosition || !wrappedPlayer.hasPreviousMediaItem()) {
            cast.seekTo(0L)
        } else {
            wrappedPlayer.seekToPreviousMediaItem()
        }
    }

    /**
     * Whether this device is a listener in a party its host has taken
     * control of — see [ListenTogether.State.controlsLocked].
     *
     * Checked here, at the door, rather than only in the app: the
     * notification, a headset button and Android Auto all arrive through
     * this wrapper too, and a listener who can skip the party's track from
     * their lock screen is not restricted at all.
     *
     * What this is not is the enforcement. The server refuses these actions
     * from a listener independently; this is what stops a surface from
     * appearing to work and then being silently overruled.
     */
    private fun locked(): Boolean = ListenTogether.state.value.controlsLocked

    override fun play() {
        // Locked, this plays only here — the party carries on untouched and
        // this device rejoins it wherever it has got to. See
        // [PartySync.onLockedTransport], which owns that catch-up.
        if (lockedTransport(true)) return
        onUserIntent()
        // Held back only when a party will schedule the start for everyone
        // at once — see [PartySync.shouldDeferPlay], which starts the player
        // itself on the party's instant, and starts it anyway if the party
        // never answers. Outside a party this is an ordinary play().
        if (deferPlayToParty()) return
        if (cast.active) {
            cast.play()
            return
        }
        onPlayIntent(true)
        transportFade.fadeInPlay(wrappedPlayer) {
            if (stoppedByOutput(wrappedPlayer)) super.prepare()
            super.play()
        }
    }

    override fun pause() {
        pauseAsync()
    }

    internal fun pauseAsync(): ListenableFuture<*> {
        if (lockedTransport(false)) return Futures.immediateVoidFuture()
        onAutoMixInterruptingIntent()
        if (cast.active) {
            cast.pause()
            return Futures.immediateVoidFuture()
        }
        onPlayIntent(false)
        return transportFade.fadeOutPause(wrappedPlayer) {
            super.pause()
        }
    }

    // Not blocked when locked: stopping is this device going quiet, which
    // is the listener's own business, and the lifecycle paths that call it
    // are not asking to move the party.
    override fun stop() {
        transportFade.cancelAndRestore(wrappedPlayer, commitPending = true)
        crossfade.cancelAutoMixVisual()
        if (locked()) { super.stop(); return }
        onUserIntent()
        super.stop()
    }

    override fun release() {
        transportFade.cancelAndRestore(wrappedPlayer, commitPending = true)
        super.release()
    }

    /**
     * A shuffle button outside the app — a car, a Bluetooth headset,
     * Android Auto, another app's controller — asks for ExoPlayer's own
     * shuffle mode. That mode plays the queue in a hidden random order while
     * the queue and the app's button still show it in order, so it is never
     * passed down: the request becomes the app's shuffle instead, which
     * rearranges the queue itself (see [QueueShuffle]).
     */
    override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {
        if (shuffleModeEnabled != QueueShuffle.enabled.value) onShuffleRequest()
    }

    /**
     * The app's shuffle, not ExoPlayer's (always off): what an outside
     * controller draws its button from. Reporting ExoPlayer's left a car
     * showing shuffle off, so its next tap asked for "on" again and shuffle
     * could be turned on from the car but never off.
     */
    override fun getShuffleModeEnabled(): Boolean = QueueShuffle.enabled.value

    /** [QueueShuffle] changed; tell the controllers, which never hear it from ExoPlayer. */
    fun onShuffleChanged(enabled: Boolean) {
        listeners.forEach { it.onShuffleModeEnabledChanged(enabled) }
        val events = Player.Events(FlagSet.Builder().add(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED).build())
        listeners.forEach { it.onEvents(this, events) }
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (lockedTransport(playWhenReady)) return
        if (playWhenReady) onUserIntent() else onAutoMixInterruptingIntent()
        if (playWhenReady && deferPlayToParty()) return
        if (cast.active) {
            if (playWhenReady) cast.play() else cast.pause()
            return
        }
        if (playWhenReady) {
            onPlayIntent(true)
            transportFade.fadeInPlay(wrappedPlayer) {
                if (stoppedByOutput(wrappedPlayer)) super.prepare()
                super.setPlayWhenReady(true)
            }
        } else {
            onPlayIntent(false)
            transportFade.fadeOutPause(wrappedPlayer) {
                super.setPlayWhenReady(false)
            }
        }
    }

    private fun onAutoMixInterruptingIntent() {
        crossfade.cancelAutoMixVisual()
        onUserIntent()
    }

    // The playhead belongs to the party while locked: it goes where the
    // host puts it, and a local seek would only be dragged back by the next
    // reconcile anyway.
    override fun seekTo(positionMs: Long) {
        if (locked()) return
        transportFade.cancelAndRestore(wrappedPlayer)
        onAutoMixInterruptingIntent()
        if (cast.active) {
            cast.seekTo(positionMs)
            return
        }
        super.seekTo(positionMs)
    }

    override fun seekBack() {
        if (locked()) return
        transportFade.cancelAndRestore(wrappedPlayer)
        onAutoMixInterruptingIntent()
        if (cast.active) {
            cast.seekTo(cast.positionMs - seekBackIncrement)
            return
        }
        super.seekBack()
    }

    override fun seekForward() {
        if (locked()) return
        transportFade.cancelAndRestore(wrappedPlayer)
        onAutoMixInterruptingIntent()
        if (cast.active) {
            cast.seekTo(cast.positionMs + seekForwardIncrement)
            return
        }
        super.seekForward()
    }

    override fun seekToPrevious() {
        seekToPreviousAsync()
    }

    internal fun seekToPreviousAsync(): ListenableFuture<*> {
        if (locked()) return Futures.immediateVoidFuture()
        onAutoMixInterruptingIntent()
        if (cast.active) {
            castPrevious()
            return Futures.immediateVoidFuture()
        }
        return transportFade.fadeSkip(wrappedPlayer) { super.seekToPrevious() }
    }

    override fun seekToDefaultPosition() {
        if (locked()) return
        transportFade.cancelAndRestore(wrappedPlayer)
        onAutoMixInterruptingIntent()
        if (cast.active) {
            cast.seekTo(0L)
            return
        }
        super.seekToDefaultPosition()
    }

    override fun seekToDefaultPosition(mediaItemIndex: Int) {
        if (locked()) return
        transportFade.cancelAndRestore(wrappedPlayer)
        onAutoMixInterruptingIntent()
        super.seekToDefaultPosition(mediaItemIndex)
    }

    override fun setMediaItems(mediaItems: List<MediaItem>, resetPosition: Boolean) {
        if (locked()) return
        transportFade.cancelAndRestore(wrappedPlayer)
        onAutoMixInterruptingIntent()
        onQueueReplaced(mediaItems)
        super.setMediaItems(mediaItems, resetPosition)
    }

    override fun setMediaItems(
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ) {
        if (locked()) return
        transportFade.cancelAndRestore(wrappedPlayer)
        onAutoMixInterruptingIntent()
        onQueueReplaced(mediaItems)
        super.setMediaItems(mediaItems, startIndex, startPositionMs)
    }

    // Every other way the running order can change from outside: Play next,
    // Add to queue, removing a row, dragging one. None of these move the
    // playhead, so before they were reported the party's copy of the queue
    // silently went stale and only caught up at the next track change.
    //
    // All refused while locked: the queue is what plays next, so a listener
    // who can reorder it is still choosing the music.
    override fun addMediaItems(index: Int, mediaItems: List<MediaItem>) {
        if (locked()) return
        onAutoMixInterruptingIntent()
        super.addMediaItems(index, mediaItems)
    }

    override fun addMediaItems(mediaItems: List<MediaItem>) {
        if (locked()) return
        onAutoMixInterruptingIntent()
        super.addMediaItems(mediaItems)
    }

    override fun removeMediaItem(index: Int) {
        if (locked()) return
        onAutoMixInterruptingIntent()
        super.removeMediaItem(index)
    }

    override fun removeMediaItems(fromIndex: Int, toIndex: Int) {
        if (locked()) return
        onAutoMixInterruptingIntent()
        super.removeMediaItems(fromIndex, toIndex)
    }

    override fun moveMediaItem(currentIndex: Int, newIndex: Int) {
        if (locked()) return
        onAutoMixInterruptingIntent()
        super.moveMediaItem(currentIndex, newIndex)
    }

    override fun moveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int) {
        if (locked()) return
        onAutoMixInterruptingIntent()
        super.moveMediaItems(fromIndex, toIndex, newIndex)
    }

    override fun replaceMediaItems(
        fromIndex: Int,
        toIndex: Int,
        mediaItems: List<MediaItem>,
    ) {
        if (locked()) return
        onAutoMixInterruptingIntent()
        super.replaceMediaItems(fromIndex, toIndex, mediaItems)
    }

    override fun clearMediaItems() {
        if (locked()) return
        onAutoMixInterruptingIntent()
        super.clearMediaItems()
    }

    override fun getMediaMetadata(): MediaMetadata {
        val base = wrappedPlayer.mediaMetadata
        val subtitle = getSubtitle()
        return if (!subtitle.isNullOrBlank()) {
            base.buildUpon().setSubtitle(subtitle).build()
        } else {
            base
        }
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        if (locked()) return
        onUserIntent()
        crossfade.onSkipRequested()
        if (mediaItemIndex !in 0 until wrappedPlayer.mediaItemCount) return
        transportFade.cancelPendingSkip(wrappedPlayer)
        // The track already on the receiver: a position in it is the
        // receiver's to seek, not the paused phone's.
        if (cast.active && mediaItemIndex == wrappedPlayer.currentMediaItemIndex) {
            cast.seekTo(positionMs)
            return
        }
        if (mediaItemIndex <= wrappedPlayer.currentMediaItemIndex) {
            wrappedPlayer.seekTo(mediaItemIndex, positionMs)
            return
        }
        // A direct choice of a later queue row bypasses items between
        // current and target (and an AutoPlay row, even the next one,
        // becomes the new context). The in-app queue tap lands here too (as a
        // controller seek), so the notification, Auto, Wear and the app
        // all follow the one plan in [QueueTimeline.computeJumpOrder] —
        // in particular, bypassed USER_QUEUE rows are re-pinned after the
        // target rather than left behind the playhead, where
        // [QueueCoordinator.consumePlayedUserQueue] would delete them.
        QueueCoordinator.jumpToQueueItem(
            wrappedPlayer,
            mediaItemIndex,
            positionMs = positionMs,
            play = false,
        )
    }

    /**
     * The queue screen's history tap: [QueueCoordinator.replayFromHistory]
     * on the native player, so the moved row keeps its source and metadata.
     * Not a [seekTo] override, which every surface shares and which keeps
     * an earlier index a plain backward seek.
     */
    fun replayFromHistory(index: Int): Boolean {
        if (locked()) return false
        if (index !in 0 until wrappedPlayer.currentMediaItemIndex) return false
        onUserIntent()
        crossfade.onSkipRequested()
        return QueueCoordinator.replayFromHistory(wrappedPlayer, index)
    }

    override fun seekToPreviousMediaItem() {
        seekToPreviousMediaItemAsync()
    }

    internal fun seekToPreviousMediaItemAsync(): ListenableFuture<*> {
        if (locked()) return Futures.immediateVoidFuture()
        onUserIntent()
        crossfade.onSkipRequested()
        if (cast.active) {
            castPrevious()
            return Futures.immediateVoidFuture()
        }
        return transportFade.fadeSkip(wrappedPlayer) { wrappedPlayer.seekToPreviousMediaItem() }
    }

    override fun seekToNextMediaItem() {
        seekToNextMediaItemAsync()
    }

    internal fun seekToNextMediaItemAsync(): ListenableFuture<*> {
        if (locked()) return Futures.immediateVoidFuture()
        onUserIntent()
        crossfade.onSkipRequested()
        return transportFade.fadeSkip(wrappedPlayer) { wrappedPlayer.seekToNextMediaItem() }
    }

    override fun seekToNext() {
        seekToNextAsync()
    }

    internal fun seekToNextAsync(): ListenableFuture<*> {
        if (locked()) return Futures.immediateVoidFuture()
        onUserIntent()
        crossfade.onSkipRequested()
        return transportFade.fadeSkip(wrappedPlayer) { wrappedPlayer.seekToNext() }
    }
}
