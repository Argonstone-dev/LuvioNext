package com.argon.luvionxt.playback

import android.app.ActivityManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.widget.Toast
import android.os.Bundle
import android.os.SystemClock
import com.argon.luvionxt.data.AppDiagnostics
import android.util.Log
import android.util.LruCache
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.datasource.DataSpec
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import com.argon.luvionxt.playback.cast.CastController
import com.argon.luvionxt.playback.cast.CastPlayback
import com.argon.luvionxt.playback.cast.Speakers
import com.argon.luvionxt.playback.cast.CastStream
import com.argon.luvionxt.playback.dsd.DsdExtractorsFactory
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectOutput
import com.argon.luvionxt.playback.audio.bitperfect.UsbHandback
import com.argon.luvionxt.playback.output.AudioErrorRecovery
import com.argon.luvionxt.playback.output.OutputCoordinator
import com.argon.luvionxt.playback.output.MeasuredStream
import com.argon.luvionxt.playback.output.OutputRouter
import com.argon.luvionxt.playback.output.BluetoothLossGuard
import com.argon.luvionxt.playback.output.OutputTriggers
import com.argon.luvionxt.playback.output.PlayerRebuilder
import com.argon.luvionxt.playback.audio.bitperfect.DacVolume
import com.argon.luvionxt.playback.audio.bluetooth.BluetoothAudioTracker
import com.argon.luvionxt.MainActivity
import com.argon.luvionxt.data.listentogether.ListenTogether
import com.argon.luvionxt.R
import com.argon.luvionxt.data.OfflinePlaylists
import com.argon.luvionxt.data.canvas.CanvasRepository
import com.argon.luvionxt.data.lyrics.EmbeddedLyrics
import com.argon.luvionxt.data.lyrics.LyricLine
import com.argon.luvionxt.data.lyrics.LyricsRepository
import com.argon.luvionxt.data.lyrics.LyricsSource
import com.argon.luvionxt.data.lyrics.lyricsArtist
import com.argon.luvionxt.data.settings.NowPlayingLayout
import com.argon.luvionxt.data.sources.SourceRegistry
import com.argon.luvionxt.download.Downloads
import com.argon.luvionxt.data.Http
import com.argon.luvionxt.auth.SignedIn
import com.argon.luvionxt.data.LikeState
import com.argon.luvionxt.data.NerdStats
import com.argon.luvionxt.data.TrackLog
import com.argon.luvionxt.data.innertube.PlaybackTracker
import com.argon.luvionxt.data.stats.ListeningRecorder
import com.argon.luvionxt.data.innertube.PlayerClient
import com.argon.luvionxt.data.model.LikeStatus
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.remote.RemoteArtworkStore
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.data.settings.BitPerfectMode
import com.argon.luvionxt.data.settings.permits
import com.argon.luvionxt.data.sources.SourceKind
import com.argon.luvionxt.ui.player.discardBlockedAutoMixAmbient
import com.argon.luvionxt.ui.player.prefetchAutoMixArtwork
import com.argon.luvionxt.widget.MediaWidget
import com.argon.luvionxt.widget.MediaWidgetSnapshot
import com.argon.luvionxt.wear.WearBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException
import java.util.Locale
import com.argon.luvionxt.playback.session.SessionPlayer
import com.argon.luvionxt.playback.recovery.PermanentAwareLoadErrorPolicy
import com.argon.luvionxt.playback.resolve.measure
import com.argon.luvionxt.playback.presence.ScrobblePresence
import com.argon.luvionxt.playback.lyrics.SessionLyrics
import com.argon.luvionxt.playback.library.AutoBrowseCatalog
import com.argon.luvionxt.playback.audio.SessionDsp
import com.argon.luvionxt.playback.session.AudioEffectSessionAdvertiser
import com.argon.luvionxt.playback.resolve.PlaybackStreamResolver
import com.argon.luvionxt.playback.diagnostics.NerdStatsPublisher
import com.argon.luvionxt.playback.cache.ReadAheadController
import com.argon.luvionxt.playback.progress.ProgressReporter
import com.argon.luvionxt.playback.queue.SessionQueue
import com.argon.luvionxt.playback.queue.saveQueueSnapshot
import com.argon.luvionxt.playback.queue.saveQueueSnapshotImmediately
import com.argon.luvionxt.playback.queue.savePlaybackState
import com.argon.luvionxt.playback.queue.restoreLastQueue
import com.argon.luvionxt.playback.queue.restoreBoundedQueueOrLast
import com.argon.luvionxt.playback.queue.invalidateQueueUndo
import com.argon.luvionxt.playback.queue.checkQueueUndoValidity
import com.argon.luvionxt.playback.queue.isQueueUndoRestoring
import com.argon.luvionxt.playback.queue.toggleShuffleFromSession
import com.argon.luvionxt.playback.queue.applyDeferredBoundedQueueEdit
import com.argon.luvionxt.playback.queue.resetAutoplayRadio
import com.argon.luvionxt.playback.queue.scheduleBoundedContextTopUp
import com.argon.luvionxt.playback.queue.rebuildBoundedContextAfterParty
import com.argon.luvionxt.playback.queue.loadAutoplayForCurrentTrack
import com.argon.luvionxt.playback.queue.observeAppModeForLocalOnly
import com.argon.luvionxt.playback.queue.refreshAutoplayIfQueueEmpty
import com.argon.luvionxt.playback.queue.autoplayEnabled
import com.argon.luvionxt.playback.queue.stashAutoplayTracks
import com.argon.luvionxt.playback.queue.restoreAutoplayTracks
import com.argon.luvionxt.playback.cast.RemoteSpeaker
import com.argon.luvionxt.playback.library.LibraryCallback
import com.argon.luvionxt.playback.library.MEDIA_RECENTS_ID
import com.argon.luvionxt.playback.library.MEDIA_PLAYLISTS_ID
import com.argon.luvionxt.playback.library.MEDIA_QUICK_PICKS_ID
import com.argon.luvionxt.playback.library.MEDIA_LIKED_ID
import com.argon.luvionxt.playback.library.MEDIA_MORE_ID
import com.argon.luvionxt.playback.upgrade.QualityUpgradeController
import com.argon.luvionxt.playback.upgrade.QualityUpgradeControllerHost
import com.argon.luvionxt.playback.version.VersionSwapController
import com.argon.luvionxt.playback.version.VersionSwapControllerHost
import com.argon.luvionxt.playback.recovery.PlaybackErrorRecovery
import com.argon.luvionxt.playback.recovery.PlaybackErrorRecoveryHost
import com.argon.luvionxt.playback.player.PlayerFactory
import com.argon.luvionxt.playback.player.PlayerFactoryHost
import com.argon.luvionxt.playback.player.TrackChangeDispatcher
import com.argon.luvionxt.playback.player.TrackChangeDispatcherHost
import com.argon.luvionxt.playback.session.SessionButtons
import com.argon.luvionxt.playback.session.SessionButtonsHost


/** Session command used by the media notification's and the 4×1 widget's Favorite button. */
/** How long the service may stay in the foreground, paused, while the watch plays. */
private const val WATCH_SESSION_FOREGROUND_MS = 6 * 60 * 60 * 1000L

/**
 * App-side gate for explicit quality retries.
 *
 * Automatic upgrades never pass through this object. Returning the remaining
 * wait rather than a Boolean gives the log enough information to distinguish
 * a deliberate throttle from a search which failed to start.
 */
internal class ManualUpgradeThrottle(private val cooldownMs: Long) {
    private var lastAcceptedAtMs: Long? = null

    @Synchronized
    fun tryAcquire(nowMs: Long): Long {
        val previous = lastAcceptedAtMs
        if (previous != null) {
            val remaining = cooldownMs - (nowMs - previous)
            if (remaining > 0) return remaining
        }
        lastAcceptedAtMs = nowMs
        return 0L
    }
}


/**
 * Background playback via Media3. A [MediaLibraryService] gives us the media
 * notification, lockscreen/Bluetooth controls, and Android Auto surface for
 * free; UI processes attach with a MediaController.
 *
 * Queue items carry a `bitchord://watch?v=<videoId>` URI. The actual stream
 * URL is resolved lazily by [ResolvingDataSource] the moment ExoPlayer opens
 * the item — stream URLs expire after a few hours, so resolving at play time
 * (on Media3's loader thread, hence runBlocking is safe) keeps queues valid.
 *
 * A single ExoPlayer owns the queue and backs the session for the service's
 * whole life; [CrossfadeController] rides on top of it as volume automation.
 */
@UnstableApi
class PlaybackService : MediaLibraryService() {

    private var mediaSession: MediaLibrarySession? = null
    private var sessionFacade: StableSessionPlayer? = null
    private val runtime = Runtime.getRuntime()
    private val memoryBudget by lazy {
        PlaybackMemoryBudget(runtime.maxMemory(), getSystemService(ActivityManager::class.java)?.isLowRamDevice == true)
    }
    private val songCache by lazy { LruCache<String, Song>(memoryBudget.browseCacheEntries) }
    private val bitPerfectPlayerTokens = mutableMapOf<ExoPlayer, Any>()
    private val bufferControls = mutableMapOf<ExoPlayer, PlaybackBufferControl>()
    private var qualityCheckPlayer: ExoPlayer? = null

    private fun usedHeapBytes(): Long = runtime.totalMemory() - runtime.freeMemory()

    private fun memoryUnderPressure(): Boolean = memoryBudget.isUnderPressure(usedHeapBytes())

    private fun recordPlaybackMemory(reason: String) {
        val active = bufferControls[player]?.allocatedBytes ?: 0
        val standby = bufferControls[spare]?.allocatedBytes ?: 0
        val quality = bufferControls[qualityCheckPlayer]?.allocatedBytes ?: 0
        val output = AudioOutputStatus.current.value
        // Where the rest of the process memory sits: the artwork cache and the native heap.
        val artwork = runCatching { coil3.SingletonImageLoader.get(this).memoryCache?.size }.getOrNull() ?: 0
        AppDiagnostics.record(
            "Playback memory ($reason): heap ${usedHeapBytes()}/${runtime.maxMemory()} B, " +
                "artwork cache $artwork B, native ${android.os.Debug.getNativeHeapAllocatedSize()} B, " +
                "active $active B, standby $standby B, quality $quality B, " +
                "route ${output.routeKind.name}, " +
                "transport ${output.transportType.name}, mode ${configuredBitPerfectMode.name}",
        )
    }

    private fun releaseBufferedPlayer(target: ExoPlayer) {
        bitPerfectPlayerTokens.remove(target)
        if (bufferControls.remove(target) == null) return
        if (qualityCheckPlayer === target) qualityCheckPlayer = null
        target.release()
    }

    private fun updatePlayerBufferRoles(outgoing: ExoPlayer, incoming: ExoPlayer) {
        bufferControls[outgoing]?.role = PlaybackBufferRole.STANDBY
        bufferControls[incoming]?.role = PlaybackBufferRole.ACTIVE
    }

    private val audioManager by lazy { getSystemService(AudioManager::class.java) }
    private val bluetoothTracker by lazy { BluetoothAudioTracker(this) }
    private var currentAudioInputFormat: Format? = null

    private val outputRouter: OutputRouter by lazy {
        OutputRouter(
            context = this,
            audioManager = audioManager,
            bluetooth = bluetoothTracker,
            players = { listOfNotNull(player, spare) },
            inputFormat = { currentAudioInputFormat },
            measure = { format ->
                val measured = format.measure()
                MeasuredStream(measured.sampleRateHz, measured.channels, measured.bitDepth)
            },
            onRouteKind = { bluetoothLoss.onRoute(it == AudioRouting.Kind.BLUETOOTH) },
        )
    }
    @Volatile private var measuredOutputSource: Pair<String, Format>? = null
    /**
     * The player the session is on. Swaps with [spare] at every crossfade — see
     * [adoptPlayer] — so anything reading it must read it *now* rather than
     * capturing it.
     */
    private var player: ExoPlayer? = null

    /**
     * The idle player. Between transitions it holds nothing; to arm one,
     * [CrossfadeController] loads it with the queue positioned on the incoming
     * track.
     */
    private var spare: ExoPlayer? = null

    private var crossfade: CrossfadeController? = null

    /**
     * What the players currently in hand were built for.
     *
     * Read at construction rather than per buffer because it decides whether
     * Media3 may open a float AudioTrack at all, which cannot be changed under
     * a running renderer. Moving the setting therefore rebuilds both players.
     */
    private var configuredFloatOutput = false
    private var configuredBitPerfectMode = BitPerfectMode.OFF
    private val outputCoordinator: OutputCoordinator by lazy { OutputCoordinator(scope, outputHost) }
    private val audioErrorRecovery = AudioErrorRecovery(SystemClock::elapsedRealtime)

    /** Counts output changes asked for. */
    private var outputRevision = 0

    /** A device or pick has changed, so earlier output failures no longer count. */
    /**
     * Applies the route again, unless the players are being replaced: a rebuild
     * applies it to the new ones when it starts them.
     */
    private fun refreshRoute() {
        if (!playerRebuilder.isBusy) outputRouter.apply()
    }

    private fun forgetOutputFailures() {
        outputRouter.useSystemOutput = false
        audioErrorRecovery.reset()
    }

    private val playerRebuilder: PlayerRebuilder<ExoPlayer, MediaItem> by lazy { PlayerRebuilder(rebuildHost) }

    private val outputHost = object : OutputCoordinator.Host {
        override fun isSettled() = crossfade?.isTransitioning() != true && !upgrade.qualityUpgradeFadeActive &&
            versions.versionSwapJob?.isActive != true

        override suspend fun stopSettling() {
            versions.versionSwapJob?.cancel()
            if (upgrade.qualityUpgradeFadeActive) upgrade.upgradeJob?.cancel()
            versions.versionSwapJob?.join()
            while (upgrade.qualityUpgradeFadeActive) delay(16L)
        }

        override fun needsRebuild() = outputRouter.floatOutput() != configuredFloatOutput

        override fun reroute() {
            refreshRoute()
            // A player an earlier output failure stopped gets another go here.
            player?.takeIf(::stoppedByOutput)?.prepare()
        }

        override suspend fun rebuild() = playerRebuilder.rebuild()

        override fun onFailure(error: Exception) {
            AppDiagnostics.record("Output change failed", error)
        }
    }

    private val bluetoothLoss = BluetoothLossGuard(
        bluetoothListed = {
            audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                ?.any { AudioRouting.kindOf(it.type) == AudioRouting.Kind.BLUETOOTH } == true
        },
        pause = {
            playerRebuilder.onPlayIntent(false)
            player?.pause()
        },
    )

    private val outputTriggers: OutputTriggers by lazy {
        OutputTriggers(
            context = this,
            scope = scope,
            audioManager = audioManager,
            router = outputRouter,
            bluetooth = bluetoothTracker,
            bluetoothLoss = bluetoothLoss,
            listener = object : OutputTriggers.Listener {
                override fun onDevicesChanging() {
                    queue.queueUndoRouteRevision++
                    queue.invalidateQueueUndo()
                }

                override fun forgetOutputFailures() = this@PlaybackService.forgetOutputFailures()

                override fun request(rebuild: Boolean) = requestOutputReconfiguration(rebuild)

                override fun reroute() = refreshRoute()
            },
        )
    }

    private fun stoppedByOutput(target: Player): Boolean {
        val error = target.playerError ?: return false
        return target.playbackState == Player.STATE_IDLE && AudioErrorRecovery.isOutputError(error)
    }

    /** The output failed, not the track: no cache, retry budget or skip is spent on it. */
    private fun recoverFromOutputError(failed: ExoPlayer) {
        val step = audioErrorRecovery.next()
        TrackLog.w("BitChord", "audio output error ${failed.playerError?.errorCodeName}; recovery step $step")
        if (step == AudioErrorRecovery.Step.STOP) return
        val failedOn = outputRevision
        scope.launch {
            delay(RECOVERY_DELAY_MS)
            // Never start normal AudioTrack before Android's USB driver finishes re-attaching
            // a recently released DAC, or playback will route out the phone speaker.
            withTimeoutOrNull(HANDBACK_WAIT_MS) {
                while (BitPerfectOutput.normalOutputPending(this@PlaybackService)) delay(50)
            }
            // A newer output change reroutes and prepares the player itself.
            if (failedOn != outputRevision || failed !== player || !stoppedByOutput(failed)) return@launch
            // A new round of failures begins with the wanted output again.
            outputRouter.useSystemOutput = step == AudioErrorRecovery.Step.SYSTEM_DEFAULT
            refreshRoute()
            failed.prepare()
        }
    }

    /** Automix's DSP analyzer — see [com.argon.luvionxt.playback.smart.TrackAnalyzer]. */
    private val trackAnalyzer = com.argon.luvionxt.playback.smart.TrackAnalyzer(this, AudioCache)

    /** Shared with the crossfade's tail player, so both read the same disk cache. */
    private var mediaSourceFactory: DefaultMediaSourceFactory? = null

    /** Last sampled position of the playing track, in seconds. */
    private var lastPositionSeconds = 0L

    /** When the current track was chosen, for the time-to-first-audio log. */
    private var trackSelectedAt: Long? = null

    /**
     * The last track that actually made a sound, which is how [recoverFrom]
     * tells "this never started" from "this died in the middle".
     *
     * Deliberately a mediaId rather than a flag that gets cleared on every
     * transition. A retry *is* a seek, so a transition fires for it — the same
     * trap [recoveries] fell into — and a flag cleared there would make a track
     * that failed twenty seconds in look like a track that never began, which is
     * precisely the case that must not be skipped past. Holding the id instead
     * means the queue moving to a different track invalidates it for free, and
     * nothing has to be cleared anywhere.
     *
     * The one thing it is deliberately wrong about: a track played earlier in
     * the session and returned to — by repeat-one, by the previous button —
     * still counts as audible, so a later failure to start it is only retried
     * and not skipped. That errs towards leaving the listener where they are,
     * which is the safe direction for a queue.
     */
    private var audibleMediaId: String? = null

    /**
     * How many tracks in a row have been skipped for a plain playback error,
     * reset the moment anything actually plays — see [MAX_CONSECUTIVE_SKIPS].
     */
    private var consecutiveErrorSkips = 0

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private val effectSession by lazy { AudioEffectSessionAdvertiser(this) }

    private val dsp: SessionDsp = SessionDsp(scope) { player }

    private val nerdStats: NerdStatsPublisher by lazy {
        NerdStatsPublisher(this, scope, { player }, { currentAudioInputFormat })
    }

    private val readAhead: ReadAheadController by lazy { ReadAheadController(scope, nerdStats, readAheadHost) }

    private val readAheadHost: ReadAheadController.Host = object : ReadAheadController.Host {
        override val player: ExoPlayer?
            get() = this@PlaybackService.player
        override val spare: ExoPlayer?
            get() = this@PlaybackService.spare
        override val upgradeLengthSlackMs: Long
            get() = upgrade.upgradeLengthSlackMs

        override fun isBlending() = crossfade?.isTransitioning() == true

        override fun isSwappingVersion() = versions.versionSwapJob?.isActive == true

        override fun swapVersion(replacement: MediaItem) = versions.smoothSwapCurrentTrackVersion(replacement)

        override fun cancelStaleUpgrade() = upgrade.cancelStaleUpgradeJob()

        override fun lookForBetterCopy(player: ExoPlayer) = upgrade.lookForBetterCopy(player)

        override fun replaceWithYouTube(
            item: MediaItem,
            playbackUri: Uri,
            position: Long,
            keepComplete: Boolean,
            why: String,
        ) = recovery.replaceWithYouTube(item, playbackUri, position, keepComplete, why)
    }

    private val progress: ProgressReporter by lazy { ProgressReporter(scope, speakers, nerdStats, progressHost) }

    private val progressHost: ProgressReporter.Host = object : ProgressReporter.Host {
        override val player: ExoPlayer?
            get() = this@PlaybackService.player
        override val sessionPlayer: Player?
            get() = this@PlaybackService.mediaSession?.player
        override var lastPositionSeconds: Long
            get() = this@PlaybackService.lastPositionSeconds
            set(value) {
                this@PlaybackService.lastPositionSeconds = value
            }

        override fun memoryUnderPressure() = this@PlaybackService.memoryUnderPressure()

        override fun recordMemoryPressure() = recordPlaybackMemory("pressure")

        override fun savePlaybackState(player: ExoPlayer) = queue.savePlaybackState(player)

        override fun lookForBetterCopy(player: ExoPlayer) = upgrade.lookForBetterCopy(player)
    }

    private val queue: SessionQueue by lazy { SessionQueue(this, scope, queueHost) }

    private val queueHost: SessionQueue.Host = object : SessionQueue.Host {
        override val player: ExoPlayer?
            get() = this@PlaybackService.player
        override val crossfade: CrossfadeController?
            get() = this@PlaybackService.crossfade
        override val mediaSession: MediaLibrarySession?
            get() = this@PlaybackService.mediaSession
        override val partySync: PartySync?
            get() = this@PlaybackService.partySync
        override val versionSwapJob: Job?
            get() = versions.versionSwapJob
        override val outputRouter: OutputRouter
            get() = this@PlaybackService.outputRouter
        override val castPlayback: CastPlayback
            get() = this@PlaybackService.castPlayback
        override val watchSpeaker: RemoteSpeaker
            get() = this@PlaybackService.watchSpeaker
        override val speakers: Speakers
            get() = this@PlaybackService.speakers

        override fun refreshCustomLayouts() = buttons.refreshCustomLayouts()
    }

    private val libraryHost: LibraryCallback.Host = object : LibraryCallback.Host {
        override val mediaSession: MediaLibrarySession?
            get() = this@PlaybackService.mediaSession
        override val player: ExoPlayer?
            get() = this@PlaybackService.player
        override val partySync: PartySync?
            get() = this@PlaybackService.partySync
        override val castPlayback: CastPlayback
            get() = this@PlaybackService.castPlayback
        override val carControllers: MutableSet<MediaSession.ControllerInfo>
            get() = buttons.carControllers

        override fun canLike(item: MediaItem?) = buttons.canLike(item)

        override fun refreshCustomLayouts() = buttons.refreshCustomLayouts()

        override fun startStationFromSession() = buttons.startStationFromSession()

        override fun swapVersion(replacement: MediaItem, onSwapCommitted: (() -> Unit)?) =
            versions.smoothSwapCurrentTrackVersion(replacement, onSwapCommitted)

        override fun revertCurrentToOriginal() = versions.revertCurrentToOriginal()

        override fun swapCurrentToVersion(args: Bundle) = versions.swapCurrentToVersion(args)

        override fun toggleFavorite(videoId: String) = buttons.toggleFavoriteFromNotification(videoId)

        override fun upgradeQualityNow() = upgrade.upgradeQualityNow()
    }

    private val upgrade: QualityUpgradeController by lazy { QualityUpgradeController(upgradeHost) }

    private val upgradeHost: QualityUpgradeControllerHost = object : QualityUpgradeControllerHost {
        override val context: Context
            get() = this@PlaybackService

        override val scope: CoroutineScope
            get() = this@PlaybackService.scope

        override var player: ExoPlayer?
            get() = this@PlaybackService.player
            set(value) {
                this@PlaybackService.player = value
            }

        override var spare: ExoPlayer?
            get() = this@PlaybackService.spare
            set(value) {
                this@PlaybackService.spare = value
            }

        override val crossfade: CrossfadeController?
            get() = this@PlaybackService.crossfade

        override val mediaSession: MediaLibrarySession?
            get() = this@PlaybackService.mediaSession

        override val bitPerfectPlayerTokens: MutableMap<ExoPlayer, Any>
            get() = this@PlaybackService.bitPerfectPlayerTokens

        override val bufferControls: MutableMap<ExoPlayer, PlaybackBufferControl>
            get() = this@PlaybackService.bufferControls

        override var qualityCheckPlayer: ExoPlayer?
            get() = this@PlaybackService.qualityCheckPlayer
            set(value) {
                this@PlaybackService.qualityCheckPlayer = value
            }

        override var currentAudioInputFormat: Format?
            get() = this@PlaybackService.currentAudioInputFormat
            set(value) {
                this@PlaybackService.currentAudioInputFormat = value
            }

        override val mediaSourceFactory: DefaultMediaSourceFactory?
            get() = this@PlaybackService.mediaSourceFactory

        override var swappingMediaId: String?
            get() = this@PlaybackService.swappingMediaId
            set(value) {
                this@PlaybackService.swappingMediaId = value
            }

        override val versionSwapJob: Job?
            get() = versions.versionSwapJob

        override val playerRebuilder: PlayerRebuilder<ExoPlayer, MediaItem>
            get() = this@PlaybackService.playerRebuilder

        override val dsp: SessionDsp
            get() = this@PlaybackService.dsp

        override val nerdStats: NerdStatsPublisher
            get() = this@PlaybackService.nerdStats

        override val queue: SessionQueue
            get() = this@PlaybackService.queue

        override val catalog: AutoBrowseCatalog
            get() = this@PlaybackService.catalog

        override val castPlayback: CastPlayback
            get() = this@PlaybackService.castPlayback

        override val playbackListener: Player.Listener
            get() = this@PlaybackService.playbackListener

        override val formatListener: AnalyticsListener
            get() = this@PlaybackService.formatListener

        override fun memoryUnderPressure(): Boolean =
            this@PlaybackService.memoryUnderPressure()

        override fun recordPlaybackMemory(reason: String): Unit =
            this@PlaybackService.recordPlaybackMemory(reason)

        override fun releaseBufferedPlayer(target: ExoPlayer): Unit =
            this@PlaybackService.releaseBufferedPlayer(target)

        override fun updatePlayerBufferRoles(outgoing: ExoPlayer, incoming: ExoPlayer): Unit =
            this@PlaybackService.updatePlayerBufferRoles(outgoing, incoming)

        override fun refreshRoute(): Unit =
            this@PlaybackService.refreshRoute()

        override fun switchSessionPlayer(player: Player, crossfade: CrossfadeController) =
            this@PlaybackService.switchSessionPlayer(player, crossfade)

        override fun refreshCustomLayouts(): Unit =
            buttons.refreshCustomLayouts()

        override fun adoptFormatOf(incoming: ExoPlayer): Unit =
            this@PlaybackService.adoptFormatOf(incoming)

        override fun adoptPlayer(outgoing: ExoPlayer, incoming: ExoPlayer): Unit =
            this@PlaybackService.adoptPlayer(outgoing, incoming)

        override fun setSessionOwner(target: ExoPlayer, owns: Boolean): Unit =
            this@PlaybackService.setSessionOwner(target, owns)

        override fun publishWidgetState(playing: Boolean?): Unit =
            this@PlaybackService.publishWidgetState(playing)

        override fun playbackLoadControl(role: PlaybackBufferRole): PlaybackBufferControl =
            playerFactory.playbackLoadControl(role)
    }

    private val versions: VersionSwapController by lazy { VersionSwapController(versionsHost) }

    private val versionsHost: VersionSwapControllerHost = object : VersionSwapControllerHost {
        override val context: Context
            get() = this@PlaybackService

        override val scope: CoroutineScope
            get() = this@PlaybackService.scope

        override var player: ExoPlayer?
            get() = this@PlaybackService.player
            set(value) {
                this@PlaybackService.player = value
            }

        override var spare: ExoPlayer?
            get() = this@PlaybackService.spare
            set(value) {
                this@PlaybackService.spare = value
            }

        override val crossfade: CrossfadeController?
            get() = this@PlaybackService.crossfade

        override val mediaSession: MediaLibrarySession?
            get() = this@PlaybackService.mediaSession

        override val remoteSpeakerActive: Boolean
            get() = this@PlaybackService.speakers.active

        override val bitPerfectPlayerTokens: MutableMap<ExoPlayer, Any>
            get() = this@PlaybackService.bitPerfectPlayerTokens

        override var swappingMediaId: String?
            get() = this@PlaybackService.swappingMediaId
            set(value) {
                this@PlaybackService.swappingMediaId = value
            }

        override val playerRebuilder: PlayerRebuilder<ExoPlayer, MediaItem>
            get() = this@PlaybackService.playerRebuilder

        override val dsp: SessionDsp
            get() = this@PlaybackService.dsp

        override val progress: ProgressReporter
            get() = this@PlaybackService.progress

        override val upgrade: QualityUpgradeController
            get() = this@PlaybackService.upgrade

        override val playbackListener: Player.Listener
            get() = this@PlaybackService.playbackListener

        override val formatListener: AnalyticsListener
            get() = this@PlaybackService.formatListener

        override fun updatePlayerBufferRoles(outgoing: ExoPlayer, incoming: ExoPlayer): Unit =
            this@PlaybackService.updatePlayerBufferRoles(outgoing, incoming)

        override fun switchSessionPlayer(player: Player, crossfade: CrossfadeController) =
            this@PlaybackService.switchSessionPlayer(player, crossfade)

        override fun refreshCustomLayouts(): Unit =
            buttons.refreshCustomLayouts()

        override fun adoptFormatOf(incoming: ExoPlayer): Unit =
            this@PlaybackService.adoptFormatOf(incoming)

        override fun adoptPlayer(outgoing: ExoPlayer, incoming: ExoPlayer): Unit =
            this@PlaybackService.adoptPlayer(outgoing, incoming)

        override fun setSessionOwner(target: ExoPlayer, owns: Boolean): Unit =
            this@PlaybackService.setSessionOwner(target, owns)

        override fun onTrackBecameCurrent(
            mediaItem: MediaItem?,
            previousEnded: Boolean,
            reason: Int,
            alreadyAudible: Boolean,
        ): Unit =
            tracks.onTrackBecameCurrent(mediaItem, previousEnded, reason, alreadyAudible)
    }

    private val recovery: PlaybackErrorRecovery by lazy { PlaybackErrorRecovery(recoveryHost) }

    private val recoveryHost: PlaybackErrorRecoveryHost = object : PlaybackErrorRecoveryHost {
        override val context: Context
            get() = this@PlaybackService

        override val scope: CoroutineScope
            get() = this@PlaybackService.scope

        override val player: ExoPlayer?
            get() = this@PlaybackService.player

        override val audibleMediaId: String?
            get() = this@PlaybackService.audibleMediaId

        override var consecutiveErrorSkips: Int
            get() = this@PlaybackService.consecutiveErrorSkips
            set(value) {
                this@PlaybackService.consecutiveErrorSkips = value
            }

        override var swappingMediaId: String?
            get() = this@PlaybackService.swappingMediaId
            set(value) {
                this@PlaybackService.swappingMediaId = value
            }

        override val queue: SessionQueue
            get() = this@PlaybackService.queue

        override val progress: ProgressReporter
            get() = this@PlaybackService.progress

        override fun recoverFromOutputError(failed: ExoPlayer): Unit =
            this@PlaybackService.recoverFromOutputError(failed)
    }

    private val playerFactory: PlayerFactory by lazy { PlayerFactory(playerFactoryHost) }

    private val playerFactoryHost: PlayerFactoryHost = object : PlayerFactoryHost {
        override val context: Context
            get() = this@PlaybackService

        override val memoryBudget: PlaybackMemoryBudget
            get() = this@PlaybackService.memoryBudget

        override val bitPerfectPlayerTokens: MutableMap<ExoPlayer, Any>
            get() = this@PlaybackService.bitPerfectPlayerTokens

        override val bufferControls: MutableMap<ExoPlayer, PlaybackBufferControl>
            get() = this@PlaybackService.bufferControls

        override val outputRouter: OutputRouter
            get() = this@PlaybackService.outputRouter

        override var measuredOutputSource: Pair<String, Format>?
            get() = this@PlaybackService.measuredOutputSource
            set(value) {
                this@PlaybackService.measuredOutputSource = value
            }

        override val configuredFloatOutput: Boolean
            get() = this@PlaybackService.configuredFloatOutput

        override val mediaSourceFactory: DefaultMediaSourceFactory?
            get() = this@PlaybackService.mediaSourceFactory

        override val dsp: SessionDsp
            get() = this@PlaybackService.dsp

        override fun memoryUnderPressure(): Boolean =
            this@PlaybackService.memoryUnderPressure()
    }

    private val tracks: TrackChangeDispatcher by lazy { TrackChangeDispatcher(tracksHost) }

    private val tracksHost: TrackChangeDispatcherHost = object : TrackChangeDispatcherHost {
        override val context: Context
            get() = this@PlaybackService

        override val scope: CoroutineScope
            get() = this@PlaybackService.scope

        override val player: ExoPlayer?
            get() = this@PlaybackService.player
        override val sessionPlayer: Player?
            get() = this@PlaybackService.mediaSession?.player

        override val crossfade: CrossfadeController?
            get() = this@PlaybackService.crossfade

        override var currentAudioInputFormat: Format?
            get() = this@PlaybackService.currentAudioInputFormat
            set(value) {
                this@PlaybackService.currentAudioInputFormat = value
            }

        override var lastPositionSeconds: Long
            get() = this@PlaybackService.lastPositionSeconds
            set(value) {
                this@PlaybackService.lastPositionSeconds = value
            }

        override var trackSelectedAt: Long?
            get() = this@PlaybackService.trackSelectedAt
            set(value) {
                this@PlaybackService.trackSelectedAt = value
            }

        override var audibleMediaId: String?
            get() = this@PlaybackService.audibleMediaId
            set(value) {
                this@PlaybackService.audibleMediaId = value
            }

        override var consecutiveErrorSkips: Int
            get() = this@PlaybackService.consecutiveErrorSkips
            set(value) {
                this@PlaybackService.consecutiveErrorSkips = value
            }

        override var swappingMediaId: String?
            get() = this@PlaybackService.swappingMediaId
            set(value) {
                this@PlaybackService.swappingMediaId = value
            }

        override val dsp: SessionDsp
            get() = this@PlaybackService.dsp

        override val nerdStats: NerdStatsPublisher
            get() = this@PlaybackService.nerdStats

        override val readAhead: ReadAheadController
            get() = this@PlaybackService.readAhead

        override val queue: SessionQueue
            get() = this@PlaybackService.queue

        override val upgrade: QualityUpgradeController
            get() = this@PlaybackService.upgrade

        override val recovery: PlaybackErrorRecovery
            get() = this@PlaybackService.recovery

        override val lyrics: SessionLyrics
            get() = this@PlaybackService.lyrics

        override val presence: ScrobblePresence
            get() = this@PlaybackService.presence

        override fun recordPlaybackMemory(reason: String): Unit =
            this@PlaybackService.recordPlaybackMemory(reason)

        override fun publishWidgetState(playing: Boolean?): Unit =
            this@PlaybackService.publishWidgetState(playing)
    }

    private val buttons: SessionButtons by lazy { SessionButtons(buttonsHost) }

    private val buttonsHost: SessionButtonsHost = object : SessionButtonsHost {
        override val context: Context
            get() = this@PlaybackService

        override val scope: CoroutineScope
            get() = this@PlaybackService.scope

        override val player: ExoPlayer?
            get() = this@PlaybackService.player

        override val mediaSession: MediaLibrarySession?
            get() = this@PlaybackService.mediaSession

        override val queue: SessionQueue
            get() = this@PlaybackService.queue
    }

    private val lyrics: SessionLyrics by lazy {
        SessionLyrics(this, scope, { player }, { crossfade?.loopPositionMs() })
    }

    private val catalog: AutoBrowseCatalog by lazy {
        AutoBrowseCatalog(this, scope, songCache) { mediaSession }
    }

    private val presence: ScrobblePresence by lazy { ScrobblePresence(this, scope) { player } }

    /**
     * The stream resolver the player's own data source runs, kept so a Cast
     * receiver can be handed the URL it would have produced — see
     * [resolveForCast]. Null until [onCreate] has built it.
     */
    private var streamResolver: ResolvingDataSource.Resolver? = null

    /**
     * What plays on a Cast receiver, when the music is on one. The phone's
     * player keeps the queue and is held paused; this is what the session
     * player answers with in the meantime. See [CastPlayback].
     */
    private val castPlayback = CastPlayback(
        scope = scope,
        localPlayer = { player },
        resolve = ::resolveForCast,
        say = { message -> Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show() },
    )

    /**
     * The BitChord watch app as the speaker — the same model as Cast: the phone
     * keeps the queue paused, the watch plays it and owns the clock. See
     * [WearBridge.createSpeaker].
     */
    private val watchSpeaker by lazy {
        WearBridge.createSpeaker(this, scope, localPlayer = { player }, onChanged = { publishWidgetState() })
    }

    /** Every remote speaker, as the one the session player reports. */
    private val speakers by lazy { Speakers(listOf(castPlayback, watchSpeaker)) }

    /**
     * Binds playback to a Listen Together party, when there is one.
     *
     * Here rather than in the UI because a party has to outlive the app
     * being backgrounded and the screen going off — see [PartySync].
     */
    private var partySync: PartySync? = null


    /**
     * Everything the service books against the player it is currently on.
     *
     * A field rather than an anonymous object registered once, because the
     * session moves between two players at every crossfade — see [adoptPlayer]
     * — and this has to move with it. It is attached to exactly one player at a
     * time: the one [player] names.
     */

    private val playbackListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            val activePlayer = this@PlaybackService.player ?: return
            if (player === activePlayer) effectSession.update(activePlayer)
            if (player === activePlayer) {
                queue.queueUndoMutationSettled?.complete(Unit)
                queue.queueUndoRestoreBatch?.takeIf { it.matches(activePlayer) }?.settled?.complete(Unit)
            }
            queue.checkQueueUndoValidity()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            // The player this fired on, which is by definition the one the
            // session is currently pointed at.
            val exoPlayer = player ?: return
            // The only number that describes what a listener actually
            // waits through. Every other timing in this app measures one
            // leg of getting a track started — a resolve, a client walk, an
            // extraction — and a leg being fast has repeatedly turned out
            // to say nothing about whether sound arrived quickly, because
            // the legs that were measured were the ones running in the
            // background for tracks nobody was waiting on.
            if (isPlaying) {
                trackSelectedAt?.let {
                    TrackLog.d(
                        "BitChord",
                        "TIMING first audio: ${SystemClock.elapsedRealtime() - it}ms since track selected",
                        about = exoPlayer.currentMediaItem?.mediaId,
                    )
                    trackSelectedAt = null
                }
                // Sound is out of the speaker, so whatever happens to this track
                // from here is a failure mid-song. Also the one thing that can
                // say the queue is not simply unplayable end to end.
                audibleMediaId = exoPlayer.currentMediaItem?.mediaId
                consecutiveErrorSkips = 0
            }
            if (isPlaying) tracks.registerCurrentPlay()
            // Nothing to read ahead for while paused, and a pause is often
            // the last thing that happens before the process goes idle.
            if (isPlaying) readAhead.prefetchAround(exoPlayer) else readAhead.cancelPrefetch()
            if (isPlaying) upgrade.lookForBetterCopy(exoPlayer)
            queue.savePlaybackState(exoPlayer)
            // Not strictly needed for the glyph — onPlayWhenReadyChanged has
            // already flipped that — but this is where hasNext/hasPrevious and
            // the artwork are known to be settled.
            publishWidgetState()

            // The listening record has to be told a pause happened, not merely
            // stop being told about play: its sampler measures the gap between
            // ticks, and an unclosed one across a pause is an afternoon on the
            // lock screen arriving as an afternoon of listening.
            if (!isPlaying) ListeningRecorder.onStopped()

            presence.onPlayingChanged(isPlaying, exoPlayer)
            com.argon.luvionxt.data.LocalArtwork.playbackActive = isPlaying
            if (isPlaying) lyrics.start() else lyrics.stop()
        }

        /**
         * The one callback the home-screen widget can be driven from.
         *
         * `onIsPlayingChanged` is too late by seconds: this app resolves a
         * stream before it can buffer one, and for a YouTube track that means a
         * NewPipe extraction, all of which happens with `isPlaying` still false.
         * A widget keyed on that answers a tap on play by leaving the play glyph
         * exactly where it was — the control reads as broken, and the obvious
         * response is to tap it again. `playWhenReady` flips on the command, not
         * on the audio, which is what the media notification shows too.
         */
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // The audio controller may use an end-of-item hold to hand off late.
            if (!playWhenReady && reason != Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                crossfade?.cancelAutoMixVisual()
            }
            // Something started the phone's own player while a receiver is the
            // speaker — an internal path, since the session player's door
            // already sends a listener's play to the receiver. The phone goes
            // quiet again and the receiver is asked instead.
            if (playWhenReady) player?.let(speakers::onLocalStartedPlaying)
            publishWidgetState(playing = playWhenReady)
            // The only place the *reason* can be read. A party has to tell a
            // pause the listener asked for from one another app imposed, and
            // [Player] does not keep the answer around to be asked later.
            partySync?.onPlayWhenReadyChanged(playWhenReady, reason)
            BitPerfectOutput.focus.onPlayWhenReady(playWhenReady, reason)
        }

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            BitPerfectOutput.focus.onSuppression(playbackSuppressionReason)
        }

        /**
         * A seek is the one change to a playing track that no other callback
         * reports, and the only one Discord cannot work out for itself: its bar
         * is drawn from two absolute instants, so moving the playhead without
         * sending new ones leaves the profile counting down from where the
         * listener no longer is.
         */
        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            val exoPlayer = player ?: return
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                queue.invalidateQueueUndo()
                presence.pushIfPlaying(exoPlayer)
                lyrics.update()
                // The watch extrapolates its progress ring from the last
                // position it was given, the same way Discord does.
                WearBridge.republish(this@PlaybackService, exoPlayer)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            queue.invalidateQueueUndo()
            // The player this fired on, which is by definition the one the
            // session is currently pointed at.
            val exoPlayer = player ?: return
            // A quality swap replaces the playing item, which Media3
            // reports here as a playlist change — indistinguishable, from
            // this callback's point of view, from the queue moving on. It
            // is not the queue moving on: it is the same song, at the same
            // position, from a better source. Letting the bookkeeping below
            // run for it scrobbled the track twice, wrote a second history
            // entry, resubmitted it to ListenBrainz and closed out its
            // play count mid-play — all of which happened, and all of which
            // are invisible until someone reads their listening history.
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED &&
                mediaItem?.mediaId != null &&
                mediaItem.mediaId == swappingMediaId
            ) {
                swappingMediaId = null
                return
            }

            // A receiver, if it is the speaker, is put on whatever became
            // current — or it is the one that moved, and this is the phone
            // catching up, which [CastPlayback] tells apart by track.
            // A queue inverse loads the receiver explicitly with the saved clock/play state.
            // Do not let the ordinary transition path race it with a zero-position load.
            if (!queue.isQueueUndoRestoring(exoPlayer)) speakers.onLocalTransition(mediaItem, reason)

            // No crossfade case to allow for here any more. A blended advance
            // never reaches this callback — the incoming track starts as the
            // *first* item of the other player — so it is booked by
            // [adoptPlayer] instead, and what is left arriving here is only ever
            // ExoPlayer moving the queue on by itself, a repeat, or a skip.
            tracks.onTrackBecameCurrent(
                mediaItem,
                previousEnded = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT,
                reason = reason,
            )
            // Prune consumed USER_QUEUE entries when playback enters CONTEXT,
            // keeping the timeline clean and ensuring REPEAT_MODE_ALL loops only CONTEXT items.
            if (!queue.isQueueUndoRestoring(exoPlayer)) QueueCoordinator.consumePlayedUserQueue(exoPlayer)

            // The queue moving on by itself. Nobody pressed anything, but it
            // is still this device deciding what the party plays next, and no
            // other path reports it: an automatic advance never passes through
            // the session wrapper. A skip does pass through it, and is reported
            // there; publishing is debounced, so being told twice costs nothing.
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                partySync?.onLocalIntent()
            }
            queue.autoplayLoadJob?.cancel()
            queue.autoplayLoadJob = null
            queue.autoplaySeed = null
            queue.loadAutoplayForCurrentTrack()
            lyrics.load()
            if (exoPlayer.isPlaying) lyrics.start()
            buttons.refreshCustomLayouts()
        }

        /**
         * A failed stream is not a failed track: nothing else in this
         * service ever calls [Player.prepare] again, so before this
         * existed a single read error left the player in `STATE_IDLE` for
         * good. The notification kept the song on it, the play button kept
         * being pressed, and nothing happened — which is exactly what a
         * broken app looks like from the outside.
         */
        override fun onPlayerError(error: PlaybackException) {
            recordPlaybackMemory("error")
            AppDiagnostics.record("Playback error ${error.errorCode}", error)
            crossfade?.cancelAutoMixVisual()
            // The player this fired on, which is by definition the one the
            // session is currently pointed at.
            val exoPlayer = player ?: return
            recovery.recoverFrom(error, exoPlayer)
        }

        // Nothing follows the last track, so there is no transition to
        // pause on — the queue simply runs out and the timer is spent.
        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_IDLE) crossfade?.cancelAutoMixVisual()
            // The player this fired on, which is by definition the one the
            // session is currently pointed at.
            val exoPlayer = player ?: return
            if (state == Player.STATE_ENDED) {
                if (SleepTimer.afterTrack.value) exoPlayer.pause()
                SleepTimer.cancel()
                // The queue ran dry, so no transition will ever close the last
                // track out. Without this its history entry keeps whatever
                // watchtime the 30-second sampler happened to have reported and
                // is never marked finished — so the one play most likely to be
                // a full, deliberate listen is the one recorded as abandoned.
                PlaybackTracker.onPlaybackFinished(lastPositionSeconds)
                lastPositionSeconds = 0
                presence.onQueueEnded(exoPlayer)
                // A missed/empty AutoPlay response can let the last queued
                // track finish before anything is appended. There will be no
                // item transition to run the ordinary refill path, so give the
                // still-enabled empty queue another chance here.
                queue.refreshAutoplayIfQueueEmpty()
            }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            queue.invalidateQueueUndo()
            val previous = queue.lastRepeatMode
            queue.lastRepeatMode = repeatMode
            // Repeat can also be changed through the media session (headsets, widgets,
            // other controllers). Persist those changes, not just taps in Now Playing.
            // A listening party can impose its own mode; don't replace the local choice.
            if (!ListenTogether.state.value.inParty &&
                AppSettings.repeatMode.value != repeatMode
            ) {
                AppSettings.setRepeatMode(repeatMode)
            }
            speakers.onLocalRepeatChanged(repeatMode)
            player?.let { WearBridge.republish(this@PlaybackService, it) }
            // Repeat-one makes the "next" track this one again.
            player?.let { dsp.followQueue(it) }
            // Repeat-all loops the queue as it stands; AutoPlay's tracks are the
            // opposite of that — an endless supply of new ones — so they come
            // back out first, and native REPEAT_MODE_ALL then wraps a plain
            // queue exactly as it should. [loadAutoplayForCurrentTrack] leaves
            // it alone for as long as repeat-all stays on.
            //
            // Done here rather than in the UI that used to do it because this is
            // the only place that sees the *previous* mode, and taking the
            // tracks back is only half the job: they have to go in again when
            // the loop ends, or a listener who cycles repeat on and straight
            // back off is left with a queue that simply stops after the playing
            // track.
            when {
                repeatMode == Player.REPEAT_MODE_ALL -> {
                    queue.stashAutoplayTracks()
                    // A bounded context may retain physical history before its
                    // final current item. Materialise the logical next cycle
                    // before native repeat-all can wrap into that history.
                    // The scheduler defers this append while crossfade owns
                    // the players and applies it at settlement.
                    if (queue.boundedContextWindow != null) queue.scheduleBoundedContextTopUp()
                }
                previous == Player.REPEAT_MODE_ALL -> queue.restoreAutoplayTracks()
            }
            // Turning repeat-all back off can leave the current item at the end
            // of the queue, which is the same trigger as a normal transition.
            queue.loadAutoplayForCurrentTrack()
        }

        /**
         * AutoPlay appends to the queue after the transition that ran it
         * dry, so the track to read ahead for often only exists once the
         * timeline has changed.
         */
        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            // The player this fired on, which is by definition the one the
            // session is currently pointed at.
            val exoPlayer = player ?: return
            queue.checkQueueUndoValidity()
            // Whether or not it is playing: a held video buffers until this answers.
            readAhead.convertVideosAround(exoPlayer)
            // Also when about to play: a joiner's queue arrives while it is still
            // starting, and the lookup is only useful ahead of time.
            if (exoPlayer.isPlaying ||
                (exoPlayer.playWhenReady && exoPlayer.playbackState != Player.STATE_IDLE &&
                    exoPlayer.playbackState != Player.STATE_ENDED) ||
                // A joiner still starting up is waiting for the party's clock; a
                // paused party is not worth downloading for.
                (ListenTogether.state.value.inParty && exoPlayer.playbackState == Player.STATE_BUFFERING)
            ) {
                readAhead.prefetchAround(exoPlayer)
            }
            // A queue edit can change what follows gaplessly, and the loudness
            // stage switches to that track on its own at the boundary.
            dsp.followQueue(exoPlayer)
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                crossfade?.checkAutoMixVisualTimeline(exoPlayer)
                speakers.onLocalQueueChanged()
                queue.saveQueueSnapshot(exoPlayer)
                buttons.refreshCustomLayouts()
                // Queue edits can remove AutoPlay's whole tail while leaving
                // its old seed memoized. Detect that state at its source and
                // make the current track eligible for a fresh load.
                queue.refreshAutoplayIfQueueEmpty()
            }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            dsp.setupLoudness(player?.currentMediaItem?.mediaId)
        }
    }

    /** Registered alongside [playbackListener], and moved with it. */
    private val formatListener = object : AnalyticsListener {
        override fun onAudioInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) {
            // Taken off the event's own window rather than off the player,
            // so it names the track this format arrived for even if the
            // queue has moved on again since. See [audioFormatFor].
            nerdStats.audioFormatFor = eventTime.mediaId()
            // Ground truth for a real-device listening test: this is the
            // renderer's own Format, straight off the decoder with none of
            // the app's caching/upgrade logic in between, so it's the one
            // line that can prove a "hi-res" session never quietly slid
            // onto a lower-rate stream mid-track. `adb logcat -s DECODE:I`.
            val measured = format.measure()
            val khz = measured.sampleRateHz
                ?.let { "%.1fkHz".format(Locale.ROOT, it / 1000.0) } ?: "?kHz"
            val kbps = format.bitrate.takeIf { it > 0 }
                ?.let { "${it / 1000}kbps" } ?: "bitrate n/a"
            val depth = measured.bitDepth?.let { "${it}-bit" } ?: "?-bit"
            val channels = measured.channels?.let { "${it}ch" } ?: "?ch"
            TrackLog.i(
                "DECODE",
                "${nerdStats.audioFormatFor} <- ${format.sampleMimeType} $khz $kbps $depth $channels",
                about = nerdStats.audioFormatFor,
            )
            dsp.activeTrackIsDolbyAtmos = NerdStats.isDolbyAtmosMime(format.sampleMimeType)
            dsp.applySpatialAudioEnabled()
            nerdStats.publishNerdStats()
            currentAudioInputFormat = format
            measuredOutputSource = nerdStats.audioFormatFor?.let { it to format }
            refreshRoute()
        }

        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            AudioOutputStatus.publishDecoder(decoderName)
            TrackLog.i(
                "AUDIO_OUT",
                "decoder=$decoderName initialized in ${initializationDurationMs}ms",
                about = eventTime.mediaId(),
            )
        }

        override fun onAudioTrackInitialized(
            eventTime: AnalyticsListener.EventTime,
            audioTrackConfig: AudioSink.AudioTrackConfig,
        ) {
            AudioOutputStatus.publishAudioTrack(
                encoding = audioTrackConfig.encoding,
                sampleRateHz = audioTrackConfig.sampleRate,
                bufferSize = audioTrackConfig.bufferSize,
                channelCount = Integer.bitCount(audioTrackConfig.channelConfig),
                mediaId = eventTime.mediaId(),
            )
            TrackLog.i(
                "AUDIO_OUT",
                "AudioTrack ${audioTrackConfig.sampleRate}Hz encoding=${audioTrackConfig.encoding}",
                about = eventTime.mediaId(),
            )
        }

    }

    /**
     * Which track an analytics event is about, taken off the event's own window.
     *
     * The player has moved on by the time some of these arrive — a format
     * change for the outgoing track lands after the transition — so its
     * `currentMediaItem` names the wrong one. The event carries the timeline it
     * was raised against, which does not.
     */
    private fun AnalyticsListener.EventTime.mediaId(): String? = timeline
        .takeIf { windowIndex < it.windowCount }
        ?.getWindow(windowIndex, Timeline.Window())
        ?.mediaItem
        ?.mediaId

    override fun onCreate() {
        super.onCreate()

        if (com.argon.luvionxt.data.innertube.Innertube.cookie == null) {
            com.argon.luvionxt.data.innertube.Innertube.cookie = com.argon.luvionxt.auth.AuthStore(this).cookie
        }

        // First, because everything below assumes it is standing up fresh and
        // one of the two ways this service starts does not give it that.
        //
        // A cold start runs in a new process, where the session-scoped state
        // these two hold is empty anyway. A *warm* one doesn't: closing the app
        // destroys the service while Android keeps the process to reuse, so
        // without this a second service inherits the first one's idea of what
        // was playing and what has already been asked about. That cost the
        // reported bug all three of its symptoms — a badge reading "Lossless"
        // over a player holding no bytes, and a track that had been upgraded to
        // FLAC playing its cached Opus with no second look, permanently, because
        // its id was still recorded as answered. Both are documented where the
        // state lives.
        NerdStats.forgetLastSession()
        nerdStats.localBitrateCache.clear()
        nerdStats.measuredBitrateCache.clear()
        QualityUpgrade.forgetLastSession()
        DirectSourceGate.reset()

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setChannelId(CHANNEL_ID)
                .setChannelName(R.string.playback_channel_name)
                .build()
                .apply { setSmallIcon(R.drawable.ic_notification_logo) },
        )

        // Both the player screen and notification route their Shuffle command
        // here. Observe its state so either surface's icon follows the queue
        // edit once that single service-side transaction has completed.
        scope.launch {
            QueueShuffle.enabled
                .collectLatest { enabled ->
                    buttons.refreshCustomLayouts()
                    publishWidgetState()
                    mediaSession?.player.asSessionPlayer()?.onShuffleChanged(enabled)
                }
        }
        // While the watch is the speaker this process serves its audio, and a
        // paused service drops out of the foreground after ten minutes — after
        // which Android may freeze the process mid-stream. Held up for the
        // length of the session instead.
        scope.launch {
            WearBridge.watchSession.collect { onWatch ->
                setForegroundServiceTimeoutMs(
                    if (onWatch) WATCH_SESSION_FOREGROUND_MS else DEFAULT_FOREGROUND_SERVICE_TIMEOUT_MS,
                )
            }
        }
        // Signing in or out adds or removes Like everywhere at once.
        scope.launch {
            SignedIn.state(this@PlaybackService)
                .drop(1)
                .collectLatest {
                    buttons.refreshCustomLayouts()
                    publishWidgetState()
                }
        }
        scope.launch {
            LikeState.overrides
                .map { it[player?.currentMediaItem?.mediaId] }
                .distinctUntilChanged()
                .collectLatest {
                    buttons.refreshCustomLayouts()
                    publishWidgetState()
                }
        }
        // A device file's heart, liked from the app, the notification or a widget.
        scope.launch {
            OfflinePlaylists.liked
                .map { liked -> player?.currentMediaItem?.toSong()?.localUri?.let { it in liked } }
                .distinctUntilChanged()
                .collectLatest {
                    buttons.refreshCustomLayouts()
                    publishWidgetState()
                }
        }

        bluetoothTracker.start()
        outputTriggers.observeBluetooth()
        scope.launch {
            // Every resolve reads the ceiling afresh, but not everything that
            // plays is resolved afresh — see [onCeilingLowered].
            var previous = AppSettings.effectiveAudioQuality
            combine(
                AppSettings.audioQualityWifi,
                AppSettings.audioQualityCellular,
                AppSettings.meteredConnection,
                AppSettings.streamCeilingOverride,
            ) { _, _, _, _ -> AppSettings.effectiveAudioQuality }
                .distinctUntilChanged()
                .collect { ceiling ->
                    val lost = SourceKind.entries.filter { previous.permits(it) && !ceiling.permits(it) }
                    previous = ceiling
                    if (lost.isNotEmpty()) readAhead.onCeilingLowered(ceiling, lost)
                }
        }

        val streamResolver = PlaybackStreamResolver(scope).resolver

        this.streamResolver = streamResolver

        // No user agent on the factory: the right one depends on which client
        // minted the URL, so it is set per request below. Setting it here as
        // well would not override that — OkHttpDataSource *appends* the
        // factory's agent after the request's, and the fetch would go out
        // carrying two contradictory User-Agent headers.
        val resolvingFactory = ResolvingDataSource.Factory(
            // Innermost, so it chunks the real googlevideo URL the resolver
            // above has already substituted in — see [ChunkedDataSource] for
            // why an open-ended read of one is worth avoiding.
            ChunkedDataSource.Factory(OkHttpDataSource.Factory(Http.client), STREAM_CHUNK_BYTES),
        ) { dataSpec ->
            // Wrapped rather than folded into the resolver above so the record
            // is made in one place for every branch of it, and made from what
            // the resolver *returned* rather than from what each branch meant
            // to return. Nothing above this line knows what is really on the
            // end of a `bitchord://` URI and nothing below it knows which
            // track's bytes it is fetching; this is the seam where both are in
            // hand. See [StreamContainer].
            streamResolver.resolveDataSpec(dataSpec).also { resolved ->
                mediaIdIn(dataSpec.uri)?.let { StreamContainer.served(it, resolved.uri.toString()) }
                // The same seam tells the cache whose file it is writing, which
                // decides whether the entry outlives the track — see
                // [AudioCache.Origin].
                AudioCache.recordServed(dataSpec, resolved.uri.toString())
            }
        }
        // Read-ahead resolves streams through the same chain the player does.
        // smb:// tracks read straight off the share below the cache (so they
        // cache and seek like HTTP); everything else flows as before, and the
        // YouTube resolver never sees a scheme it cannot answer.
        val defaultDataSourceFactory = SmbDataSource.RoutingFactory(
            DefaultDataSource.Factory(this, resolvingFactory),
        )
        AudioCache.setUpstream(defaultDataSourceFactory)
        // DsdExtractorsFactory: the stock extractors plus DSF/DFF, which Media3
        // cannot open at all. A DSD file leaves the extractor as float PCM.
        mediaSourceFactory = DefaultMediaSourceFactory(
            MusicOnlyPlayback.holdingFactory(AudioCache.playbackFactory(defaultDataSourceFactory)),
            DsdExtractorsFactory(),
        )
            .setLoadErrorHandlingPolicy(PermanentAwareLoadErrorPolicy())
        // The watch, when it is the speaker, reads tracks through this same chain.
        WearBridge.attachStreams(AudioCache.playbackFactory(defaultDataSourceFactory))

        configuredFloatOutput = outputRouter.floatOutput()
        configuredBitPerfectMode = AppSettings.bitPerfectMode.value
        val exoPlayer = playerFactory.buildPlayer(
            dsp.first,
            ownsSession = true,
        )
        val sparePlayer = playerFactory.buildPlayer(
            dsp.second,
            ownsSession = false,
        )
        player = exoPlayer
        BitPerfectOutput.setAudiblePlayer(bitPerfectPlayerTokens[exoPlayer])
        spare = sparePlayer
        // Both sinks feed the same session id, so the system equalizer and any
        // other effect attached to the app applies to whichever player happens
        // to be audible. Without it a crossfade would audibly change EQ halfway
        // through, and again at every handoff.
        sparePlayer.audioSessionId = exoPlayer.audioSessionId
        outputTriggers.registerDevices()
        outputRouter.apply()

        AppSettings.audioSessionId.value = exoPlayer.audioSessionId
        applySettings(exoPlayer)
        applySettings(sparePlayer)
        observeSettings()
        presence.observe()
        progress.watchSleepTimer()
        val restored = if (PartyPersonalQueueStash.hasStash()) {
            val stashed = PartyPersonalQueueStash.load()
            PartyPersonalQueueStash.clear()
            if (stashed != null && stashed.songs.isNotEmpty()) {
                queue.persistedQueueStart = 0
                exoPlayer.setMediaItems(stashed.songs.map { it.toMediaItem() }, stashed.index, stashed.positionMs)
                true
            } else {
                queue.restoreLastQueue(exoPlayer)
            }
        } else {
            queue.restoreBoundedQueueOrLast(exoPlayer)
        }
        if (restored) {
            readAhead.prepareDirectCurrent(exoPlayer)
            publishWidgetState()
        } else {
            MediaWidgetSnapshot.save(this, MediaWidgetSnapshot.EMPTY)
            MediaWidget.refresh(this)
        }
        // History pings fire once a track is actually audible — both when
        // playback starts and when the queue moves on while already playing.
        queue.lastRepeatMode = exoPlayer.repeatMode
        exoPlayer.addListener(playbackListener)
        if (restored) readAhead.convertVideosAround(exoPlayer)
        // After the player exists and before the session is built: the
        // session's wrapper reports the user's actions to it.
        partySync = PartySync(
            scope,
            player = { player },
            stoppedByOutput = { stoppedByOutput(it) && !audioErrorRecovery.retryPending },
        ).also { it.start() }
        // AutoPlay has one shared supplier in a party. The host supplies it
        // while connected; if they disappear, the lowest stable connected member
        // ID takes over. That election is deterministic on every phone, so two
        // listeners never append different recommendations at once.
        scope.launch {
            ListenTogether.state
                .map { state -> Triple(state.code, state.playback.autoplayEnabled, autoplaySupplierId(state)) }
                .distinctUntilChanged()
                .collectLatest { (code, enabled, supplierId) ->
                    if (code != null) {
                        queue.resetAutoplayRadio()
                        if (enabled && supplierId == ListenTogether.state.value.you?.memberId) {
                            queue.loadAutoplayForCurrentTrack()
                        }
                    }
                }
        }
        scope.launch {
            var wasInParty = ListenTogether.state.value.inParty
            ListenTogether.state
                .map { it.inParty }
                .distinctUntilChanged()
                .collect { inParty ->
                    if (wasInParty && !inParty) queue.rebuildBoundedContextAfterParty()
                    wasInParty = inParty
                }
        }
        queue.observeAppModeForLocalOnly()
        queue.loadAutoplayForCurrentTrack()

        // Only the analytics listener reports the format the audio renderer was
        // configured with. Treated as a trigger rather than a source: the
        // publisher reads the format off the player, so it can't go stale
        // against the track the bitrate is looked up for.
        exoPlayer.addAnalyticsListener(formatListener)

        progress.reportProgress()
        readAhead.watchDirectWindow()

        val controller = createCrossfadeController()
        crossfade = controller
        QueueShuffle.isCrossfadeTransitioning = { crossfade?.isTransitioning() == true }
        controller.start()

        mediaSession = MediaLibrarySession.Builder(
            this,
            StableSessionPlayer(newSessionPlayer(exoPlayer, controller)).also { sessionFacade = it },
            LibraryCallback(this, scope, songCache, catalog, queue, libraryHost),
        )
            .setId(SESSION_ID)
            .setBitmapLoader(CacheBitmapLoader(SessionArtworkLoader(this, scope)))
            .setSessionActivity(sessionActivity())
            .setSessionExtras(transportSlotReservations())
            .build()
        buttons.refreshCustomLayouts()

        // Last, so a receiver that outlived the app is adopted by a service
        // whose queue is already restored.
        CastController.ensureStarted(this)
        CastController.attach(castPlayback)
    }

    /**
     * Keeps Previous and Next in their places even while there is nowhere to go.
     *
     * Without these, Media3 converts the custom layout by moving its first
     * button into the Back slot when Previous is unavailable, and into the
     * Forward slot when Next is: on the last song of a queue, or a single song
     * opened from a link, that was Favorite, sitting exactly where Next was.
     * System UI follows the same two keys when it lays out the platform
     * session. Phones whose panels hold their button positions turned a tap on
     * "Next" into a Like on YouTube Music. With them set, an unavailable
     * Previous or Next just leaves its slot empty or disabled.
     *
     * Queue edits copy [MediaSession.getSessionExtras] before adding to them,
     * so these stay set for the life of the session.
     */
    private fun transportSlotReservations() = Bundle().apply {
        putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_PREV, true)
        putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_NEXT, true)
    }

    /** Points the media session at the player that now owns playback. */
    private fun switchSessionPlayer(player: Player, crossfade: CrossfadeController) {
        val next = newSessionPlayer(player, crossfade)
        sessionFacade?.switchTo(next) ?: StableSessionPlayer(next).also { sessionFacade = it; mediaSession?.player = it }
    }

    private fun newSessionPlayer(player: Player, crossfade: CrossfadeController) = SessionPlayer(
        player,
        crossfade,
        onUserIntent = { queue.invalidateQueueUndo(); partySync?.onLocalIntent() },
        onQueueUndoRouteChanged = { queue.queueUndoRouteRevision++; queue.invalidateQueueUndo() },
        onQueueReplaced = { items ->
            queue.resetAutoplayRadio()
            items.firstNotNullOfOrNull { item ->
                val extras = item.mediaMetadata.extras ?: return@firstNotNullOfOrNull null
                val cursor = extras.getString(EXTRA_ARTIST_RADIO_CURSOR) ?: return@firstNotNullOfOrNull null
                queue.autoplayRadio.continueArtistRadio(
                    item.toSong(), cursor, extras.getString(EXTRA_ARTIST_RADIO_NAME), extras.getString(EXTRA_ARTIST_RADIO_ID),
                )
            }
        },
        deferPlayToParty = { partySync?.shouldDeferPlay() == true },
        lockedTransport = { playing -> partySync?.onLockedTransport(playing) == true },
        cast = speakers,
        onShuffleRequest = queue::toggleShuffleFromSession,
        onPlayIntent = { playing -> playerRebuilder.onPlayIntent(playing) },
        stoppedByOutput = ::stoppedByOutput,
    ) { lyrics.subtitle }

    /**
     * The stream a Cast receiver can open for [item], or null when there is none
     * it can: a file on this phone, or a source that needs headers the
     * receiver cannot send. Runs the same resolver the player's own data source
     * does, so the receiver is handed the URL the phone would have played.
     */
    private suspend fun resolveForCast(item: MediaItem): CastStream? = withContext(Dispatchers.IO) {
        val uri = item.localConfiguration?.uri ?: return@withContext null
        val resolver = streamResolver ?: return@withContext null
        // Ungated: the receiver plays items this player is not on.
        val resolved = DirectSourceGate.ungated { resolver.resolveDataSpec(DataSpec(uri)) }.uri
        if (resolved.scheme == "http" || resolved.scheme == "https") {
            CastStream(resolved.toString(), CastPlayback.mimeTypeOf(resolved))
        } else {
            // The item's URI may be a local/offline path for a downloaded track.
            // Fall back to resolving the remote stream URL using the same path
            // non-downloaded tracks use, so the receiver gets an HTTP URL it can
            // reach — see #1085. Only allow this when the videoId is a known
            // downloaded YouTube id (key in Downloads.saved); reject external
            // local files whose videoId is a content:// URI that cannot resolve.
            val fallback = if (uri.scheme == "content" || uri.scheme == "file") {
                item.mediaId.takeIf { it.isNotBlank() }?.let { vid ->
                    if (Downloads.saved.value.containsKey(vid)) "bitchord://watch?v=$vid" else null
                }
            } else null
            if (fallback != null) {
                runCatching {
                    DirectSourceGate.ungated { resolver.resolveDataSpec(DataSpec(fallback.toUri())) }.uri
                        .takeIf { it.scheme == "http" || it.scheme == "https" }
                }.getOrNull()?.let { url ->
                    CastStream(url.toString(), CastPlayback.mimeTypeOf(url))
                }
            } else null
        }
    }

    private var autoMixArtworkJob: Job? = null
    private var autoMixArtworkGeneration: Long? = null

    private fun allowsAutoMixArtwork(generation: Long, mini: Boolean = false): Boolean =
        AppSettings.nowPlayingLayout.value == NowPlayingLayout.DEFAULT &&
            AppSettings.autoMixArtwork.value.allows(AppSettings.smartFadeEnabled.value, generation, mini)

    private fun allowsAnyAutoMixArtwork(generation: Long): Boolean =
        allowsAutoMixArtwork(generation) || allowsAutoMixArtwork(generation, mini = true)

    private fun prefetchAutoMixIncoming(item: MediaItem) {
        autoMixArtworkJob?.cancel()
        val coverGeneration = AutoMixVisualFeed.state.value?.takeIf {
            it.phase == AutoMixVisualPhase.ARMED && allowsAnyAutoMixArtwork(it.generation)
        }?.generation
        autoMixArtworkGeneration = coverGeneration
        if (coverGeneration == null) return
        autoMixArtworkJob = scope.launch {
            val song = item.toSong()
            // Canvas resolution is independent of still-art extraction and decoding.
            launch {
                if (allowsAutoMixArtwork(coverGeneration) &&
                    AppSettings.appMode.value != com.argon.luvionxt.data.settings.AppMode.LOCAL_ONLY && AppSettings.animatedCanvas.value &&
                    (AppSettings.meteredConnection.value != true || AppSettings.canvasOverCellular.value)
                ) {
                    // The repository handles provider settings and caches both hits and settled misses.
                    CanvasRepository.canvasFor(song)
                }
            }

            try {
                val artUrl = song.thumbnailUrl ?: if (
                    song.videoId.startsWith("webdav:") || song.videoId.startsWith("smb:")
                ) {
                    withContext(Dispatchers.IO) { RemoteArtworkStore.resolveArt(this@PlaybackService, song) }
                } else {
                    null
                }
                if (artUrl != null) {
                    prefetchAutoMixArtwork(
                        this@PlaybackService, artUrl, coverGeneration,
                        prepareCover = { allowsAutoMixArtwork(it) },
                        prepareMiniCover = { allowsAutoMixArtwork(it, mini = true) },
                    ) { generation ->
                        AutoMixVisualFeed.pending(generation)?.phase == AutoMixVisualPhase.ARMED
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("BitChord", "AutoMix artwork prefetch failed", e)
            }
        }
    }

    private fun createCrossfadeController() = CrossfadeController(
            scope,
            active = { requireNotNull(player) },
            standby = { requireNotNull(spare) },
            onHandoff = ::adoptPlayer,
            analysisFor = { item -> trackAnalyzer.analysisFor(item.mediaId) },
            requestAnalysis = { item, durationMs ->
                item.localConfiguration?.uri?.takeUnless { memoryUnderPressure() }?.let { uri ->
                    trackAnalyzer.request(item.mediaId, uri, durationMs / 1000.0)
                }
            },
            // "Incoming" and "outgoing" here are session roles, not players:
            // the session player's sink and the spare's. The controller maps
            // its two tracks onto them according to which side of the
            // mid-blend handoff it is on — so these read the role fields fresh
            // on every call rather than closing over an instance that will
            // have changed hands.
            filters = object : TransitionFilters {
                override fun incoming(lowPassHz: Float, highPassHz: Float) =
                    dsp.activeFilter.setCutoffs(lowPassHz, highPassHz)

                override fun outgoing(lowPassHz: Float, highPassHz: Float) =
                    dsp.spareFilter.setCutoffs(lowPassHz, highPassHz)

                override fun incomingLeadMs(): Long = dsp.activeFilter.leadUs / 1000

                override fun outgoingLeadMs(): Long = dsp.spareFilter.leadUs / 1000

                override fun incomingEcho(delaySeconds: Float, send: Float, dry: Float) =
                    dsp.activeFilter.setEcho(delaySeconds, send, dry)

                override fun outgoingEcho(delaySeconds: Float, send: Float, dry: Float) =
                    dsp.spareFilter.setEcho(delaySeconds, send, dry)

                override fun parkEchoes() {
                    dsp.parkEchoes()
                }
            },
            analysisRunningFor = { item -> trackAnalyzer.isAnalysing(item.mediaId) },
            // The standby is still the spare when this runs — it only becomes
            // the session player at the handoff — so the incoming track is
            // levelled on its own sink before it renders a frame, and the
            // outgoing track keeps its own gain for the rest of the blend.
            onArmIncoming = { item, nextId -> dsp.armSpare(item.mediaId, nextId) },
            onArmAutoMixIncoming = ::prefetchAutoMixIncoming,
            // Both sinks, not a role: the trim is about what the pair sums to.
            onBlendHeadroom = { trim ->
                dsp.setBlendTrim(trim)
            },
            onSettled = {
                if (queue.boundedEditState.hasPendingEdits) {
                    scope.launch {
                        queue.applyDeferredBoundedQueueEdit()
                    }
                }
            },
            versionSwapActive = { versions.versionSwapJob?.isActive == true || upgrade.qualityUpgradeFadeActive },
            // Direct Source Stream fetches the next track only in the last
            // seconds before the blend, so the marker waits for its audio:
            // a window shown over a track that may still fall back to YouTube
            // promises a blend that could start late or not at all.
            // The same for a next track still waiting to become its audio version.
            nextStreamReady = { item ->
                !MusicOnlyPlayback.wants(item) &&
                    (!DirectSourceGate.isActive() || DirectSourceGate.isStreamReady(item))
            },
            mixWaveform = { item, durationMs, from, to, bins ->
                item.localConfiguration?.uri?.takeUnless { memoryUnderPressure() }?.let { uri ->
                    trackAnalyzer.mixWaveform(item.mediaId, uri, durationMs / 1000.0, from, to, bins)
                }
            },
            // Each sink's loop-mix port rides on its transition filter, so the
            // player and the port trade roles together at every handoff.
            loopPortOf = { target ->
                when {
                    target === player -> dsp.activeFilter.loop
                    target === spare -> dsp.spareFilter.loop
                    else -> null
                }
            },
            loopRegion = { item, durationMs, from, to, rate ->
                item.localConfiguration?.uri?.takeUnless { memoryUnderPressure() }?.let { uri ->
                    trackAnalyzer.loopRegion(item.mediaId, uri, durationMs / 1000.0, from, to, rate)
                }
            },
            syncedLines = ::loopMixLyrics,
            loudnessGain = dsp::loudnessGainFor,
            onMixPositionJump = { wrapped -> mediaSession?.player.asSessionPlayer()?.announceMixPosition(wrapped) },
        )

    /**
     * A track's synced lyrics for the loop mix, which lets a loop be vouched
     * instrumental by when its lines are sung rather than by the vocal model.
     * Only with synced lyrics switched on, and never for longer than
     * [LOOP_MIX_LYRICS_TIMEOUT_MS]: the mask stands in for whatever doesn't come.
     */
    private suspend fun loopMixLyrics(item: MediaItem, durationMs: Long): List<LyricLine>? {
        if (!AppSettings.syncedLyrics.value) return null
        val song = item.toSong()
        return kotlinx.coroutines.withTimeoutOrNull(LOOP_MIX_LYRICS_TIMEOUT_MS) {
            // Only timed lines say when a loop is sung; the file's plain words can't.
            song.localUri?.let { EmbeddedLyrics.forUri(this@PlaybackService, it) }
                ?.takeIf(EmbeddedLyrics::isSynced)
                ?: LyricsRepository.lyrics(
                    videoId = song.videoId,
                    title = song.title,
                    artist = song.lyricsArtist(),
                    durationMs = durationMs,
                    album = song.albumName,
                    sources = AppSettings.lyricsSources.value,
                    order = AppSettings.lyricsSourceOrder.value,
                )?.lines
        }
    }

    /**
     * Credits [incoming]'s configured audio format to its own current track,
     * for a player taken over mid-play.
     *
     * [formatListener] reports a format once, when the renderer is configured,
     * and the incoming player configured its renderer during the blend, while
     * the listener was still on the outgoing one. So [audioFormatFor] went on
     * naming the outgoing track for the whole of the incoming one, and
     * [adoptCachedTrack] — which refuses any format not credited to the track
     * asking — never got past it: a track crossfaded into from the disk cache
     * never had its second look, and never showed "Upgrading quality".
     *
     * A renderer that has no format yet credits nothing; its callback is still
     * to come, and now there is a listener to hear it.
     */
    private fun adoptFormatOf(incoming: ExoPlayer) {
        if (incoming.audioFormat == null) return
        nerdStats.audioFormatFor = incoming.currentMediaItem?.mediaId
    }

    /**
     * Moves the session onto the player the crossfade has just started the
     * incoming track on. This is the whole of the handoff: no seek, no
     * re-buffer, and no audio rendered twice.
     *
     * Order matters in one place — focus is released on the outgoing player
     * *before* the incoming one asks for it, so the app never holds two focus
     * requests at once and never briefly holds none.
     */
    private fun adoptPlayer(outgoing: ExoPlayer, incoming: ExoPlayer) {
        setSessionOwner(outgoing, owns = false)
        setSessionOwner(incoming, owns = true)

        outgoing.removeListener(playbackListener)
        outgoing.removeAnalyticsListener(formatListener)
        // The fields move before the listeners are attached, so anything the
        // first callback reads already describes the new arrangement.
        player = incoming
        BitPerfectOutput.setAudiblePlayer(bitPerfectPlayerTokens[incoming])
        spare = outgoing
        updatePlayerBufferRoles(outgoing, incoming)
        dsp.swapRoles()
        incoming.addListener(playbackListener)
        incoming.addAnalyticsListener(formatListener)
        adoptFormatOf(incoming)

        switchSessionPlayer(incoming, requireNotNull(crossfade))

        // The queue moving on used to arrive here as an item transition on the
        // one player that owned the queue. It cannot any more — the incoming
        // track started as its own player's *first* item, which fires on a
        // player nothing was listening to yet — so the bookkeeping that hung off
        // that callback is driven explicitly instead. Without this the crossfade
        // would silently stop scrobbling, stop writing history, stop honouring
        // "sleep after this song" and stop reading ahead.
        tracks.onTrackBecameCurrent(
            incoming.currentMediaItem,
            previousEnded = true,
            reason = Player.MEDIA_ITEM_TRANSITION_REASON_AUTO,
            alreadyAudible = true,
        )
        // A blended advance never reaches the listener-driven prune above: do
        // it here so consumed USER_QUEUE rows cannot be replayed by repeat-all.
        QueueCoordinator.consumePlayedUserQueue(incoming)

        // A crossfade starts the incoming item on the player that was idle, so
        // it never delivers onMediaItemTransition to playbackListener. Keep
        // AutoPlay's refill on the same track-change path as the ordinary
        // player transition: otherwise the initial suggestions are consumed
        // one by one and a long background session eventually runs dry.
        queue.autoplayLoadJob?.cancel()
        queue.autoplayLoadJob = null
        queue.autoplaySeed = null
        queue.loadAutoplayForCurrentTrack()
    }

    /**
     * Only one player may handle audio focus at a time.
     *
     * Two focus-handling players in one process fight each other: the standby
     * taking focus as it starts would have Media3 pause the player that lost it,
     * cutting the outgoing track dead instead of fading it. Focus follows the
     * session. "Becoming noisy" is [outputTriggers]' to hear: only Bluetooth loss pauses.
     */
    private fun setSessionOwner(target: ExoPlayer, owns: Boolean) {
        target.setAudioAttributes(AUDIO_ATTRIBUTES, /* handleAudioFocus = */ owns)
    }

    /**
     * Where a tap on the session lands. Media3 uses this both as the media
     * notification's contentIntent and as the session activity handed to the
     * platform MediaSession.
     *
     * This is not cosmetic on One UI: Samsung's Now Bar / Live Notification
     * chip is a launcher for the session, so a session that advertises nowhere
     * to go is skipped and only the plain shade notification survives. Same
     * reason the notification itself was previously un-tappable.
     */
    private fun sessionActivity(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            // MainActivity is singleTask, so this resumes the existing task
            // rather than stacking a second copy of the UI.
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * The track whose item this service is about to replace under it, so that
     * [Player.Listener.onMediaItemTransition] can tell a quality swap from the
     * queue actually moving on. Cleared by the transition it describes.
     */
    private var swappingMediaId: String? = null

    /**
     * Replaces the playing track's audio with [stream], keeping the position.
     *
     * The break this causes is the whole cost of the feature, so the guards
     * are worth more than the swap is:
     *
     *  - The track must still be the one the search was started for. A skip
     *    during the lookup makes the answer worthless, not merely late.
     *  - There has to be enough of it left to be worth interrupting. Cutting
     *    the last few seconds of a song to improve the last few seconds of a
     *    song is a straight loss.
     *  - **The replacement has to be ready before anything is taken away.**
     *    See [auditionUpgrade]; this is what the break costs, so it is what
     *    the cut is bought against.
     *
     * The mechanism is [MediaItem.buildUpon] with a marked URI rather than a
     * new item: Media3 only rebuilds a media source when the replacement's
     * playback URI differs, so an item rebuilt identically would be accepted
     * and quietly keep playing the old stream.
     */


    /**
     * Tell the home-screen widgets what is playing.
     *
     * Kept out of [saveQueue] even though every caller does both: that one also
     * runs from the per-second sampler in [reportProgress], and pushing a bitmap
     * to the launcher once a second would be a lot of work to redraw the same
     * picture.
     *
     * [playing] overrides what the player reports, for the one caller that knows
     * better than it does — teardown, where the player is still nominally set to
     * play right up to the moment it is released.
     */
    private fun publishWidgetState(playing: Boolean? = null) {
        val exoPlayer = player
        val song = exoPlayer?.currentMediaItem?.toSong()
        if (song == null) {
            // Clearing the queue is a real state: do not leave the launcher
            // and the watch showing the last track's controls forever.
            MediaWidgetSnapshot.save(this, MediaWidgetSnapshot.EMPTY)
            return
        }
        // LikeState only knows ratings this process has seen: a fresh service
        // started from the widget or a restart has none until something seeds
        // it. Unknown is not "not liked", so keep what was last published for
        // this same track rather than emptying a heart that was right.
        val liked = (if (song.localUri != null) OfflinePlaylists.isLiked(song) else null)
            ?: LikeState.overrides.value[song.videoId]?.let { it == LikeStatus.LIKE }
            ?: MediaWidgetSnapshot.load(this).takeIf { it.mediaId == song.videoId }?.isLiked
            ?: false
        val reported: Player = mediaSession?.player ?: exoPlayer
        val snapshot = MediaWidgetSnapshot(
            mediaId = song.videoId,
            title = song.title,
            artist = song.artist,
            artworkUrl = song.thumbnailUrl,
            // playWhenReady, not isPlaying — see MediaWidgetSnapshot.isPlaying.
            // Through the session player, which answers for Cast or the watch
            // while one of them is the speaker.
            isPlaying = playing ?: reported.playWhenReady,
            hasPrevious = exoPlayer.hasPreviousMediaItem(),
            hasNext = exoPlayer.hasNextMediaItem(),
            isLiked = liked,
            canLike = buttons.canLike(exoPlayer.currentMediaItem),
            shuffleEnabled = QueueShuffle.enabled.value,
        )
        MediaWidgetSnapshot.save(this, snapshot)
        MediaWidget.refresh(this)
        // The watch app follows the widget — same moments, same snapshot.
        WearBridge.publish(this, snapshot, reported, playing)
    }

    /**
     * Push current settings onto a player. Called for both: whichever one is
     * idle right now is the one the next transition will start a song on, so it
     * cannot be left on stale settings.
     */
    private fun applySettings(player: ExoPlayer) {
        player.skipSilenceEnabled = AppSettings.skipSilence.value
        player.setPlaybackSpeed(AppSettings.playbackSpeed.value)
        // Restore persisted shuffle and repeat states on startup. Assign both
        // values: Android can destroy and recreate the service while retaining
        // this process, so QueueShuffle's process-wide object may still hold
        // the previous service instance's value. Only assigning `true` made a
        // stale enabled state consume the first tap meant to enable Shuffle.
        QueueShuffle.setEnabled(AppSettings.shuffleEnabled.value)
        // ExoPlayer's own shuffle stays off: the app shuffles by reordering the
        // queue, and this mode would play that queue in a hidden random order.
        player.shuffleModeEnabled = false
        // The session reports the app's shuffle to controllers (see
        // SessionPlayer.getShuffleModeEnabled), and a controller predicting
        // Next walks the timeline's shuffle order. Unshuffled, that order is
        // the queue itself, which is what the app's shuffle plays.
        player.setShuffleOrder(ShuffleOrder.UnshuffledShuffleOrder(player.mediaItemCount))
        player.repeatMode = AppSettings.repeatMode.value
    }

    private fun requestOutputReconfiguration(rebuild: Boolean = false) {
        outputRevision++
        outputCoordinator.request(rebuild)
    }

    /**
     * The service's side of [playerRebuilder], which orders these steps and runs
     * them again after a failure. The old AudioTrack is released only after the
     * MediaSession points at the new player, unless Direct USB is being left.
     */
    private val rebuildHost: PlayerRebuilder.Host<ExoPlayer, MediaItem> = object : PlayerRebuilder.Host<ExoPlayer, MediaItem> {
        private var retiringActive: ExoPlayer? = null
        private var retiringSpare: ExoPlayer? = null
        private var nextMode = BitPerfectMode.OFF

        override fun activePlayer(): ExoPlayer? {
            val active = player ?: return null
            retiringActive = active
            retiringSpare = spare ?: return null
            recordPlaybackMemory("rebuild")
            return active
        }

        override fun isReadable(player: ExoPlayer) = player in bufferControls

        override fun capture(player: ExoPlayer) = PlayerRebuilder.Snapshot(
            items = List(player.mediaItemCount) { player.getMediaItemAt(it) },
            index = player.currentMediaItemIndex.takeIf { it != C.INDEX_UNSET } ?: 0,
            position = player.currentPosition.coerceAtLeast(0L),
            playWhenReady = player.playWhenReady,
            repeatMode = player.repeatMode,
        )

        override fun detach(player: ExoPlayer) {
            player.playWhenReady = false
            crossfade?.release()
            player.removeListener(playbackListener)
            player.removeAnalyticsListener(formatListener)
        }

        override fun leavingDirect(): Boolean {
            nextMode = AppSettings.bitPerfectMode.value
            return (configuredBitPerfectMode == BitPerfectMode.USB_DIRECT ||
                BitPerfectOutput.status.value.dacOutputVerified) &&
                (nextMode != BitPerfectMode.USB_DIRECT || !BitPerfectOutput.targetsDirectUsb)
        }

        override fun releaseOld() {
            retiringActive?.let(::releaseBufferedPlayer)
            retiringSpare?.let(::releaseBufferedPlayer)
            qualityCheckPlayer?.let(::releaseBufferedPlayer)
            // Released players are not held on to until the next rebuild.
            retiringActive = null
            retiringSpare = null
        }

        override suspend fun awaitNormalOutput() {
            withTimeoutOrNull(HANDBACK_WAIT_MS) {
                while (BitPerfectOutput.normalOutputPending(this@PlaybackService)) delay(50)
            }
            BitPerfectOutput.refreshReady(this@PlaybackService)
        }

        override fun build(afterDirect: Boolean): ExoPlayer {
            configuredBitPerfectMode = nextMode
            configuredFloatOutput = outputRouter.floatOutput()
            dsp.resetRoles()
            val newActive = playerFactory.buildPlayer(
                dsp.first,
                ownsSession = true,
            )
            val newSpare = try {
                playerFactory.buildPlayer(
                    dsp.second,
                    ownsSession = false,
                )
            } catch (error: Exception) {
                releaseBufferedPlayer(newActive)
                throw error
            }
            player = newActive
            BitPerfectOutput.setAudiblePlayer(bitPerfectPlayerTokens[newActive])
            spare = newSpare
            return newActive
        }

        override fun restore(player: ExoPlayer, snapshot: PlayerRebuilder.Snapshot<MediaItem>) {
            val newSpare = requireNotNull(spare)
            newSpare.audioSessionId = player.audioSessionId
            AppSettings.audioSessionId.value = player.audioSessionId
            applySettings(player)
            applySettings(newSpare)
            player.repeatMode = snapshot.repeatMode
            dsp.applyEqualizer()
            dsp.applySpatialAudioEnabled()
            val items = snapshot.items
            if (items.isNotEmpty()) {
                val index = snapshot.index.coerceIn(items.indices)
                player.setMediaItems(items, index, snapshot.position)
                // By hand, because the listener is attached below this: the
                // transition `setMediaItems` fires lands before anything is
                // listening, so the ordinary setup path in [onTrackBecameCurrent]
                // never runs for the track the rebuild resumes on.
                dsp.setupLoudness(items.getOrNull(index)?.mediaId)
            }
            player.addListener(playbackListener)
            player.addAnalyticsListener(formatListener)

            val newCrossfade = createCrossfadeController()
            crossfade = newCrossfade
            newCrossfade.start()
            switchSessionPlayer(player, newCrossfade)
        }

        override fun applyRoute() = outputRouter.apply()

        override fun start(player: ExoPlayer, playWhenReady: Boolean) {
            player.playWhenReady = playWhenReady
            if (player.mediaItemCount > 0) player.prepare()
            TrackLog.i(
                "AUDIO_OUT",
                "live output switch: ${if (configuredFloatOutput) "PCM_FLOAT" else "PCM_16BIT"}",
                about = player.currentMediaItem?.mediaId,
            )
        }
    }

    /** Runs [body] against both players, in whichever roles they currently hold. */
    private inline fun eachPlayer(body: (ExoPlayer) -> Unit) {
        player?.let(body)
        spare?.let(body)
    }

    private fun observeSettings() {
        scope.launch {
            combine(
                AppSettings.directSourceStream,
                SourceRegistry.configs,
                combine(
                    AppSettings.audioQualityWifi,
                    AppSettings.audioQualityCellular,
                    AppSettings.meteredConnection,
                    AppSettings.streamCeilingOverride,
                ) { _, _, _, _ -> AppSettings.effectiveAudioQuality }.distinctUntilChanged(),
            ) { direct, sources, ceiling -> Triple(direct, sources, ceiling) }
                .drop(1)
                .collect {
                    readAhead.cancelPrefetch()
                    AudioCache.cancelDirect()
                    DirectSourceGate.reset()
                    readAhead.driveDirectWindow()
                }
        }
        scope.launch {
            combine(AppSettings.autoMixArtwork, AppSettings.nowPlayingLayout) { art, layout ->
                art to layout
            }.collect {
                if (autoMixArtworkGeneration?.let { !allowsAnyAutoMixArtwork(it) } == true) {
                    autoMixArtworkJob?.cancel()
                    autoMixArtworkGeneration = null
                }
                discardBlockedAutoMixAmbient { allowsAutoMixArtwork(it) }
            }
        }
        scope.launch {
            AppSettings.smartFadeEnabled.collect { enabled ->
                if (!enabled) crossfade?.cancelAutoMixVisual()
            }
        }
        scope.launch {
            AppSettings.skipSilence.collect { on -> eachPlayer { it.skipSilenceEnabled = on } }
        }
        scope.launch {
            AppSettings.preferMusicOnly.drop(1).collect { on -> readAhead.onPreferMusicOnlyToggled(player, on) }
        }
        outputTriggers.observe()
        scope.launch {
            var available = false
            DacVolume.level.collect { level ->
                val now = level != null
                mediaSession?.player.asSessionPlayer()?.onDacVolumeChanged(routeChanged = now != available)
                available = now
            }
        }
        scope.launch {
            // Not applied to a player mid-transition: [CrossfadeController]
            // stacks a beatmatch stretch on top of this setting, and writing the
            // raw value over it would drop the incoming track back to its own
            // tempo halfway through a blend. The controller re-reads the setting
            // when it restores the rate, so the change still lands.
            AppSettings.playbackSpeed.collect { speed ->
                if (crossfade?.isTransitioning() == true) return@collect
                crossfade?.applyPlaybackSpeed(speed) ?: eachPlayer { it.setPlaybackSpeed(speed) }
            }
        }
        scope.launch {
            lyricsSettingChanges(
                AppSettings.syncedLyrics,
                AppSettings.lyricsSources,
                AppSettings.lyricsSourceOrder,
            ).collect {
                lyrics.load()
            }
        }
        dsp.observeSettings()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        mediaSession

    /**
     * Called by Android when the user swipes this app's task away from the
     * recent apps screen.
     *
     * When [AppSettings.stopOnTaskRemoved] is on we stop the player and let the
     * service die naturally; otherwise we leave it running in the background so
     * music continues past the swipe, which is the default Android behaviour for
     * a foreground-service-backed media session.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (AppSettings.stopOnTaskRemoved.value) {
            crossfade?.cancelAutoMixVisual()
            // A receiver left playing with nothing on the phone to drive it
            // would run out its few queued tracks and stop on its own anyway;
            // better to say so now than leave the TV on a casting screen.
            if (castPlayback.active) CastController.disconnect(resumeHere = false)
            // Both, or a swipe-away mid-crossfade leaves the outgoing track
            // playing on its own out of a service that is on its way out.
            eachPlayer { it.stop() }
            stopSelf()
        }
    }


    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (com.argon.luvionxt.shouldTrimUiMemory(level)) {
            trackAnalyzer.trimMemory()
        }
    }

    override fun onDestroy() {
        DirectSourceGate.reset()
        crossfade?.cancelAutoMixVisual()
        queue.invalidateQueueUndo()
        queue.queueUndoRestoreBatch = null
        queue.queueUndoMutationSettled = null
        WearBridge.attachStreams(null)
        WearBridge.releaseSpeaker()
        // Let go of the receiver's player but leave its session alone: a
        // service that idles out while casting is not the listener choosing to
        // stop, and the next one picks the session up where it was.
        CastController.detach(castPlayback)
        castPlayback.release()
        effectSession.close()
        bluetoothTracker.stop()
        outputTriggers.close()
        outputRouter.useSystemOutput = false
        partySync?.stop()
        partySync = null
        player?.let { queue.saveQueueSnapshotImmediately(it) }
        // And to leave the widgets showing a play button. Nothing else reports a
        // swipe-away, so a widget left on the home screen would sit there with a
        // pause glyph on a service that no longer exists.
        publishWidgetState(playing = false)
        lyrics.close()
        readAhead.cancelPrefetch()
        trackAnalyzer.release()
        dsp.close()
        // The YouTube Music history entry for whatever was playing, closed out
        // on the same terms as the ListenBrainz submit below: a swipe-away never
        // fires STATE_ENDED, and the tracker's own scope outlives this service,
        // so the ping still goes out after the service scope is cancelled.
        PlaybackTracker.onPlaybackFinished(
            player?.currentPosition?.div(1000) ?: lastPositionSeconds,
        )
        // Before the scope is cancelled: the last scrobble and the Discord teardown.
        presence.close()
        // Last chance to get the current track's minutes onto disk: the scope is
        // cancelled a few lines down and the sampler goes with it.
        ListeningRecorder.onStopped()
        scope.cancel()
        QueueShuffle.isCrossfadeTransitioning = null
        crossfade?.release()
        crossfade = null
        mediaSession?.release()
        mediaSession = null
        player?.removeListener(playbackListener)
        player?.removeAnalyticsListener(formatListener)
        player?.let(::releaseBufferedPlayer)
        player = null
        BitPerfectOutput.setAudiblePlayer(null)
        // Released too, and not conditionally: mid-crossfade it is holding a
        // decoder and an open audio track of its own, and the service going away
        // is not a reason to leave either behind.
        spare?.let(::releaseBufferedPlayer)
        spare = null
        rebuildHost.releaseOld()
        qualityCheckPlayer?.let(::releaseBufferedPlayer)
        AudioOutputStatus.reset()
        NerdStats.forgetLastSession()
        nerdStats.localBitrateCache.clear()
        nerdStats.measuredBitrateCache.clear()
        super.onDestroy()
    }

    internal companion object {

        val ROOT_CHILDREN: List<String> = listOf(
            MEDIA_QUICK_PICKS_ID,
            MEDIA_RECENTS_ID,
            MEDIA_PLAYLISTS_ID,
            MEDIA_LIKED_ID,
            MEDIA_MORE_ID,
        )

        /**
         * Shared by both players. Identical on purpose: they take turns being
         * the session, and a difference here would be an audible change of
         * routing at the handoff.
         */
        val AUDIO_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setSpatializationBehavior(C.SPATIALIZATION_BEHAVIOR_NEVER)
            .build()


        const val CHANNEL_ID = "bitchord_playback"
        const val SESSION_ID = "BitChordPlayback"






        /** Upper bound per range; [PlayerClient.rangeBytesFor] narrows it per client. */
        const val STREAM_CHUNK_BYTES = 1L * 1024 * 1024


        /** How long the loop mix waits for a song's synced lyrics before planning on the vocal mask. */
        const val LOOP_MIX_LYRICS_TIMEOUT_MS = 10_000L














        /**
         * How much of the upgraded file's opening is fetched before the
         * audition starts — see [AudioCache.warmRange] for why the audition
         * cannot be relied on to leave it behind.
         *
         * A megabyte because a FLAC header is not a header: STREAMINFO is 34
         * bytes, but the seek table, the tags and an embedded cover in front of
         * the first audio frame routinely run to hundreds of kilobytes, and a
         * range that stops short of the first frame buys nothing at all.
         */
        const val UPGRADE_HEADER_BYTES = 1L * 1024 * 1024










        /**
         * The pause before a retry. Media3 refuses to remove a cache entry a
         * reader still holds, and the reader is let go asynchronously as the
         * failed source is released, so the discard needs a moment to land
         * before the same track is asked for again.
         */
        const val RECOVERY_DELAY_MS = 350L

        /** The longest a rebuild waits for Android to list a released DAC again. */
        const val HANDBACK_WAIT_MS = UsbHandback.LIMIT_MS + 500L
    }
}

/**
 * Every lyric setting the service's lyrics depend on, emitting once per real
 * change. The order and the syllable preference pick a different answer from
 * the same providers, so each of them is a reload as much as the switch is.
 */
internal fun lyricsSettingChanges(
    synced: Flow<Boolean>,
    sources: Flow<Set<LyricsSource>>,
    order: Flow<List<LyricsSource>>,
    prioritizeSyllableSync: Flow<Boolean> = kotlinx.coroutines.flow.flowOf(false),
): Flow<List<Any>> = combine(synced, sources, order, prioritizeSyllableSync) { s, src, o, p ->
    listOf(s, src, o, p)
}.distinctUntilChanged()
