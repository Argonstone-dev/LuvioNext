package com.argon.luvionxt.playback.upgrade

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.BandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import com.argon.luvionxt.data.NerdStats
import com.argon.luvionxt.data.TrackLog
import com.argon.luvionxt.data.listentogether.ListenTogether
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.data.sources.SourceRegistry
import com.argon.luvionxt.data.sources.SourceResolver
import com.argon.luvionxt.data.sources.SourceStream
import com.argon.luvionxt.data.sources.StreamFormat
import com.argon.luvionxt.data.sources.TrackMatcher
import com.argon.luvionxt.download.Downloads
import com.argon.luvionxt.playback.AudioCache
import com.argon.luvionxt.playback.AudioOutputStatus
import com.argon.luvionxt.playback.ChunkedDataSource
import com.argon.luvionxt.playback.CrossfadeController
import com.argon.luvionxt.playback.EXTRA_QUALITY_UPGRADED
import com.argon.luvionxt.playback.ManualUpgradeThrottle
import com.argon.luvionxt.playback.OriginalVersion
import com.argon.luvionxt.playback.PlaybackBufferControl
import com.argon.luvionxt.playback.PlaybackBufferRole
import com.argon.luvionxt.playback.PlaybackService.Companion.RECOVERY_DELAY_MS
import com.argon.luvionxt.playback.PlaybackService.Companion.UPGRADE_HEADER_BYTES
import com.argon.luvionxt.playback.QualityUpgrade
import com.argon.luvionxt.playback.SeamlessUpgradeAlignment
import com.argon.luvionxt.playback.nextStartLead
import com.argon.luvionxt.playback.StreamChoice
import com.argon.luvionxt.playback.StreamContainer
import com.argon.luvionxt.playback.audio.SessionDsp
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectDriver
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectOutput
import com.argon.luvionxt.playback.cast.CastController
import com.argon.luvionxt.playback.cast.CastPlayback
import com.argon.luvionxt.playback.diagnostics.NerdStatsPublisher
import com.argon.luvionxt.playback.library.AutoBrowseCatalog
import com.argon.luvionxt.playback.output.PlayerRebuilder
import com.argon.luvionxt.playback.queue.SessionQueue
import com.argon.luvionxt.playback.queue.savePlaybackState
import com.argon.luvionxt.playback.recovery.CountingBandwidthMeter
import com.argon.luvionxt.playback.render.FfmpegFallbackRenderersFactory
import com.argon.luvionxt.playback.session.SessionPlayer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What [QualityUpgradeController] needs from the player's owner, on the main thread. */
internal interface QualityUpgradeControllerHost {
        val context: Context
        val scope: CoroutineScope
        var player: ExoPlayer?
        var spare: ExoPlayer?
        val crossfade: CrossfadeController?
        val mediaSession: MediaLibrarySession?
        val bitPerfectPlayerTokens: MutableMap<ExoPlayer, Any>
        val bufferControls: MutableMap<ExoPlayer, PlaybackBufferControl>
        var qualityCheckPlayer: ExoPlayer?
        var currentAudioInputFormat: Format?
        val mediaSourceFactory: DefaultMediaSourceFactory?
        var swappingMediaId: String?
        val versionSwapJob: Job?
        val playerRebuilder: PlayerRebuilder<ExoPlayer, MediaItem>
        val dsp: SessionDsp
        val nerdStats: NerdStatsPublisher
        val queue: SessionQueue
        val catalog: AutoBrowseCatalog
        val castPlayback: CastPlayback
        val playbackListener: Player.Listener
        val formatListener: AnalyticsListener
        fun memoryUnderPressure(): Boolean
        fun recordPlaybackMemory(reason: String)
        fun releaseBufferedPlayer(target: ExoPlayer)
        fun updatePlayerBufferRoles(outgoing: ExoPlayer, incoming: ExoPlayer)
        fun refreshRoute()
        fun switchSessionPlayer(player: Player, crossfade: CrossfadeController)
        fun refreshCustomLayouts()
        fun adoptFormatOf(incoming: ExoPlayer)
        fun adoptPlayer(outgoing: ExoPlayer, incoming: ExoPlayer)
        fun setSessionOwner(target: ExoPlayer, owns: Boolean)
        fun publishWidgetState(playing: Boolean? = null)
        fun playbackLoadControl(role: PlaybackBufferRole): PlaybackBufferControl
}

/**
 * The background hunt for a better copy of the playing track: finding it,
 * proving it on its own player, and moving playback onto it.
 */
internal class QualityUpgradeController(host: QualityUpgradeControllerHost) : QualityUpgradeControllerHost by host {

    /**
     * Starts the second look for the playing track, if it settled for less
     * than was asked for — see [QualityUpgrade].
     *
     * Runs at most once per track: [QualityUpgrade.lookAgain] drops the track
     * from its pending set whatever the answer, so the repeated calls this
     * gets cost nothing after the first. It needs to be called from several
     * places for that reason — a track becomes eligible at a different moment
     * depending on how it was reached. Called only from
     * `onIsPlayingChanged`, it fired for the first track of a session and for
     * nothing after it: the queue advancing while already playing is not a
     * change in `isPlaying`, so every track but the first kept a lookup that
     * had already found its FLAC and was never asked for it.
     *
     * Eligibility has two sources, because being resolved and being played are
     * not the same event. A track the resolver saw is already marked; a track
     * served from the disk cache was never resolved at all and is judged here
     * instead — see [adoptCachedTrack] and [QualityUpgrade.adoptUnresolved].
     */
    fun lookForBetterCopy(player: ExoPlayer) {
        // What was upgraded during a party only counts for that party.
        val party = ListenTogether.state.value
        val partyCode = party.code.takeIf { party.inParty }
        if (partyCode != partyUpgradedCode) {
            partyUpgraded.clear()
            partyUpgradedCode = partyCode
        }
        val item = player.currentMediaItem ?: return
        val mediaId = item.mediaId
        val uri = item.localConfiguration?.uri
        // Local device files play directly from storage — never hunt online for Hi-Res/Lossless/Opus.
        if (nerdStats.isLocalPlayback(mediaId, item)) return
        // The loader selected an entire FLAC from disk. No further
        // catalogue search or "Upgrading Quality" request is necessary.
        if (AudioCache.isReplayingCachedFlac(mediaId)) return
        // The swap is refused while casting (see [swapIn]), so auditioning a
        // better copy only churns a silent player under the live one and
        // re-offers the shelved proof every few seconds. The resolver raised
        // the "looking for a better copy" badge when it settled for less, and
        // only the upgrade job lowers it, so lower it here or it stays up.
        if (castPlayback.active || CastController.state.value.casting) {
            NerdStats.onLosslessRaceEnd(mediaId)
            return
        }
        // A party upgrades as BitChord does, with the plain swap. The one song
        // it already swapped is left alone, so a party that re-loads the
        // track after the swap cannot send the search round again.
        if (ListenTogether.state.value.inParty && mediaId in partyUpgraded) {
            NerdStats.onLosslessRaceEnd(mediaId)
            return
        }
        val alreadyPending = QualityUpgrade.isPending(mediaId)
        val shelved = QualityUpgrade.shelvedFor(mediaId)
        if (shelved != null && keepDirectUsbStream(player)) return
        if (shelved == null && !alreadyPending && !QualityUpgrade.couldStillUpgrade(mediaId, uri)) return
        if (upgradeJob?.isActive == true) {
            // Already hunting for this track. One left over from a track the
            // queue has moved past is a different matter: it can only come
            // back with an answer about a song nobody is listening to, and
            // until it does it holds the slot the current track needs.
            //
            // Unless it is proving a stream it already found, which
            // [cancelStaleUpgradeJob] leaves alone — the fields below are then
            // handed to this track while that one runs on unreferenced, which
            // is all it needs: it carries its own media id and ends itself by
            // shelving what it proved.
            if (upgradeFor == mediaId) return
            cancelStaleUpgradeJob()
        }
        upgradeFor = mediaId
        if (alreadyPending) {
            TrackLog.d("BitChord", "looking again for a better copy of $mediaId", about = mediaId)
        }
        upgradeJob = scope.launch(TrackLog.about(mediaId)) {
            // A previous visit to this track already did all the expensive
            // parts and lost the swap to a skip. Nothing about the answer has
            // gone stale — the stream is still parked and its bytes are still
            // on disk — so this goes straight to the swap and skips the ten
            // seconds of catalogue searching it would otherwise repeat.
            if (shelved != null) {
                TrackLog.d("BitChord", "re-offering the upgrade already proved for $mediaId")
                NerdStats.onLosslessRaceStart(mediaId)
                try {
                    swapIn(mediaId, shelved)
                } finally {
                    NerdStats.onLosslessRaceEnd(mediaId)
                }
                return@launch
            }
            // The runtime the decoder reports is the only measured evidence
            // about what is playing, and everything downstream weighs
            // candidates against it — so it is worth a short wait rather than
            // a null. It is genuinely not known yet at some of the moments
            // this is called from: a queue advance runs its transition before
            // the item it moved onto has finished preparing.
            val playingSeconds = withTimeoutOrNull(DURATION_SETTLE_MS) {
                while (true) {
                    val ms = withContext(Dispatchers.Main) {
                        this@QualityUpgradeController.player
                            ?.takeIf { it.currentMediaItem?.mediaId == mediaId }
                            ?.duration
                            ?: 0L
                    }
                    // Rounded, not truncated: catalogue runtimes are whole
                    // seconds, and truncating a 225.9s stream to 225 spent up to
                    // a second of the length tolerance before any candidate was
                    // weighed.
                    if (ms > 0) return@withTimeoutOrNull ((ms + 500) / 1000).toInt()
                    delay(UPGRADE_PROVE_STEP_MS)
                }
                @Suppress("UNREACHABLE_CODE") null
            }
            // Re-asked rather than carried down from above, because the wait
            // is long enough for the answer to have changed: the resolver runs
            // on the loader thread and marks a track pending as it opens the
            // source, which for a track being fetched is precisely what has to
            // happen before the decoder can report the runtime waited for just
            // above. Reading the flag from before the wait meant a freshly
            // resolved track arrived here looking un-resolved, was handed to
            // the cached-track path, was refused by it for being pending, and
            // lost its upgrade until the next progress sample came round.
            if (!QualityUpgrade.isPending(mediaId) &&
                (uri == null || !adoptCachedTrack(mediaId, uri, playingSeconds))
            ) {
                return@launch
            }
            val better = withContext(Dispatchers.IO) {
                QualityUpgrade.lookAgain(mediaId, playingSeconds)
            } ?: return@launch
            try {
                swapIn(mediaId, better)
            } finally {
                // The badge comes down when the upgrade is done, not when the
                // search that found it was — including the deliberate wait in
                // [swapIn] before the audio is allowed to be cut. See
                // [QualityUpgrade.lookAgain]. In `finally` because a queue
                // that moves on cancels this job, and a cancelled swap has to
                // put the badge out as surely as a completed one.
                NerdStats.onLosslessRaceEnd(mediaId)
            }
        }
    }

    /**
     * Goes looking for a better copy of the playing track because the listener
     * asked for one — the player menu's "Upgrade quality".
     *
     * The way back from a revert, and the only thing that clears one: a track
     * pinned to YouTube's own upload is pinned against the automatic path
     * precisely so a search cannot quietly undo what the listener chose, so the
     * request to search again has to come from the same place the revert did.
     * See [OriginalVersion].
     *
     * Nothing is replaced here, and that is the whole of the design. The
     * obvious version of this rebuilt the reverted item as the ordinary,
     * substitutable entry it would have been queued as, and let the automatic
     * path take it from there. It worked, and it cost two breaks in the audio
     * where the feature only justifies one: the rebuild stopped the track and
     * started it again on the very same YouTube stream, seconds before the
     * upgrade landed and stopped it a second time. The first of those bought
     * nothing — nothing better had even been found yet.
     *
     * So the item is left exactly as it is and the search runs under it. The
     * two things standing in the way of that are handled where they live:
     * [QualityUpgrade.askByHand] exempts a reverted item's rendition marker
     * from the rule that would otherwise read it as "already upgraded", and
     * [QualityUpgrade.upgradedUri] drops `direct_youtube` from the URI it
     * builds, so the swap — when there is something worth swapping to — is
     * served the copy that was found rather than the one being replaced. The
     * listener hears one cut, for the change they asked for.
     */
    fun upgradeQualityNow() {
        val player = player ?: return
        val mediaId = player.currentMediaItem?.mediaId ?: return
        // No swap is allowed while casting; do not burn the cooldown or unpin
        // the track for a search that cannot land.
        if (castPlayback.active || CastController.state.value.casting) return
        // Do not charge the manual cooldown for a command that merely arrived
        // while this track's automatic or manual upgrade was already running.
        // The UI disables the row too, but the service is the authoritative
        // boundary for controllers which do not use that UI.
        if (mediaId in NerdStats.racingLossless.value ||
            (upgradeJob?.isActive == true && upgradeFor == mediaId)
        ) {
            TrackLog.d("BitChord", "manual upgrade ignored for $mediaId: upgrade already running", about = mediaId)
            return
        }
        val remaining = manualUpgradeThrottle.tryAcquire(SystemClock.elapsedRealtime())
        if (remaining > 0) {
            TrackLog.d(
                "BitChord",
                "manual upgrade ignored for $mediaId: ${remaining}ms cooldown remaining",
                about = mediaId,
            )
            return
        }
        OriginalVersion.unpin(mediaId)
        // A manual retry is a request for the addon's state *now*. In
        // particular, do not replay a successful empty search cached while one
        // of the addon's upstreams was unavailable or reuse an earlier stream
        // URL. Running calls are retained and joined; only completed track
        // answers are discarded. The manifest is intentionally unaffected.
        SourceRegistry.clearCompletedAddonTrackCalls()
        QualityUpgrade.askByHand(mediaId)
        // Asked for by hand: a party's one-swap-per-song rule is for the automatic search.
        partyUpgraded -= mediaId
        TrackLog.d("BitChord", "upgrade asked for by hand for $mediaId", about = mediaId)
        lookForBetterCopy(player)
    }

    /**
     * Decides whether a track nothing resolved is worth a second look, now that
     * the decoder has settled enough to say what it is playing.
     *
     * Two questions that need the player rather than the queue entry:
     *
     *  - **What codec is actually coming out.** A cache entry can already hold
     *    the FLAC a previous session upgraded to, and hunting a lossless copy
     *    of a track that is already lossless buys a break in the audio for
     *    nothing. An unknown codec is not read as "lossy": it means the
     *    renderer has not been configured yet, so the track is left un-adopted
     *    and the progress sampler asks again a few seconds later. A codec the
     *    renderer is reporting for *some other track* gets the same treatment,
     *    and has to, because it is indistinguishable from an answer — see
     *    [audioFormatFor] for what it cost to read one on trust.
     *  - **Whether the listener owns the file.** A downloaded track resolves to
     *    its own copy on disk — see the resolving data source above, which
     *    answers it before the module race is ever reached, so a download has
     *    never been a candidate for substitution. Reproduced here because this
     *    path skips that resolver entirely; without it the second look would
     *    spend data replacing a file the user deliberately saved.
     *
     * @param durationSec the runtime the decoder reports, waited for by the
     *   caller — needed here to turn the size of the cache entry into a
     *   bitrate. See [cachedFloor].
     */
    private suspend fun adoptCachedTrack(mediaId: String, uri: Uri, durationSec: Int?): Boolean {
        val format = withContext(Dispatchers.Main) {
            player
                ?.takeIf { it.currentMediaItem?.mediaId == mediaId && nerdStats.audioFormatFor == mediaId }
                ?.audioFormat
        } ?: return false
        val mime = format.sampleMimeType ?: return false
        val videoId = uri.getQueryParameter("v") ?: return false
        val downloaded = com.argon.luvionxt.download.Downloads.savedUri(context, videoId) != null
        if (downloaded) return false
        val target = SourceResolver.targetIn(uri)
        val expectedSec = target.durationSec
        if (TrackMatcher.isSevereMismatch(expectedSec, durationSec)) {
            TrackLog.w(
                "BitChord",
                "cached rendition duration mismatch: playing ${durationSec}s vs catalogue ${expectedSec}s for $videoId; discarding cache rendition",
                about = mediaId,
            )
            withContext(Dispatchers.IO) { AudioCache.discardRendition(uri) }
        }
        return QualityUpgrade.adoptUnresolved(
            mediaId = mediaId,
            uri = uri,
            target = target,
            playingMime = mime,
            playing = withContext(Dispatchers.IO) { cachedFloor(uri, format, durationSec) },
        )
    }

    /**
     * How good the bytes already on disk are, in the only terms a track nothing
     * resolved can be measured in.
     *
     * Two measurements, in order of directness:
     *
     *  - **What the decoder says.** `Format.bitrate` is populated for the
     *    containers that carry the field, which for what BitChord plays means
     *    MP4/AAC — the 320kbps copy a module served last session reports itself
     *    exactly.
     *  - **What the cache entry weighs.** Opus in WebM, which is what YouTube
     *    serves and so what most base entries hold, states no bitrate at all;
     *    but the rendition's full length is recorded in the cache index, and
     *    bytes over seconds *is* a bitrate. Slightly high, because container
     *    overhead counts toward the byte total and not toward the audio — which
     *    errs toward leaving the track alone, the right direction for a figure
     *    that decides whether to cut into playing audio.
     *
     * Null only when neither is available: an entry whose content length was
     * never recorded, or a runtime the decoder never reported. That is the old
     * behaviour of this path, and it is now the exception rather than the rule.
     *
     * The codec is deliberately not filled in. [StreamFormat.isLossless] reads
     * it, and a name carried over from the decoder's mime type would have to be
     * translated to be recognised — where being wrong means claiming a cached
     * stream is already lossless and abandoning the upgrade. Only the bitrate
     * is wanted here; [QualityUpgrade.adoptUnresolved] settles the lossless
     * question separately, from the mime type itself.
     */
    private fun cachedFloor(uri: Uri, format: Format, durationSec: Int?): StreamFormat? {
        format.bitrate.takeIf { it != Format.NO_VALUE && it > 0 }?.let {
            return StreamFormat(kbps = it / 1000)
        }
        val seconds = durationSec?.takeIf { it > 0 } ?: return null
        val bytes = AudioCache.contentLengthOf(uri).takeIf { it > 0 } ?: return null
        return StreamFormat(kbps = (bytes * 8 / seconds / 1000).toInt())
    }

    /** Where the playing track stands, read off the player in one hop. */
    private class SwapPoint(
        val item: MediaItem,
        val uri: String,
        val position: Long,
        val duration: Long,
    )

    /**
     * Quality improvement is NOT a new song. Transfer the audio-session owner
     * without restarting history, scrobbling, next-track state or upgrade jobs.
     */
    private fun adoptPlayerForQualityUpgrade(
        outgoing: ExoPlayer,
        incoming: ExoPlayer,
        outputConfig: AudioSink.AudioTrackConfig?,
    ) {
        // Audio-focus ownership was transferred and verified *before* calling
        // this. Do not reconfigure an already playing AudioTrack during adoption.
        outgoing.removeListener(playbackListener)
        outgoing.removeAnalyticsListener(formatListener)
        player = incoming
        BitPerfectOutput.setAudiblePlayer(bitPerfectPlayerTokens[incoming])
        spare = outgoing
        updatePlayerBufferRoles(outgoing, incoming)
        dsp.swapRoles()
        incoming.addListener(playbackListener)
        incoming.addAnalyticsListener(formatListener)
        adoptFormatOf(incoming)
        switchSessionPlayer(incoming, requireNotNull(crossfade))
        crossfade?.listenTo(incoming)
        currentAudioInputFormat = incoming.audioFormat
        dsp.activeTrackIsDolbyAtmos = NerdStats.isDolbyAtmosMime(currentAudioInputFormat?.sampleMimeType)
        dsp.applySpatialAudioEnabled()
        refreshRoute()
        outputConfig?.let {
            AudioOutputStatus.publishAudioTrack(
                it.encoding, it.sampleRate, it.bufferSize, Integer.bitCount(it.channelConfig),
                mediaId = incoming.currentMediaItem?.mediaId,
            )
        }
        incoming.volume = 1f
        outgoing.stop()
        outgoing.clearMediaItems()
        outgoing.volume = 1f
        swappingMediaId = null
        queue.savePlaybackState(incoming)
        refreshCustomLayouts()
        publishWidgetState()
    }

    /**
     * Optional mid-track upgrade: never lower the old source's gain until the
     * standby decoder is advancing, buffered and aligned. Mixer output only;
     * a bit-perfect DAC retains the original single-stream replacement.
     */
    private suspend fun trySeamlessQualityUpgrade(
        mediaId: String,
        replacement: MediaItem,
        requiresLossless: Boolean,
    ): Boolean {
        lastSeamlessFailure = null
        val active = player ?: return fail("not_eligible")
        val standby = spare ?: return fail("not_eligible")
        val index = active.currentMediaItemIndex
        if (!smoothSwapAllowed() ||
            qualityUpgradeFadeActive || versionSwapJob?.isActive == true ||
            crossfade?.isTransitioning() == true || playerRebuilder.isBusy ||
            castPlayback.active || CastController.state.value.casting ||
            BitPerfectOutput.ready.value || BitPerfectOutput.status.value.active ||
            !active.isPlaying || active.playbackState != Player.STATE_READY ||
            active.currentMediaItem?.mediaId != mediaId ||
            index !in 0 until active.mediaItemCount
        ) {
            return fail("not_eligible")
        }

        val originalDuration = active.duration
        val originalPosition = active.currentPosition
        if (originalDuration <= 0 || originalDuration - originalPosition < UPGRADE_MIN_REMAINING_MS) return fail("too_little_time_left")
        qualityUpgradeFadeActive = true
        var adopted = false
        var focusTransferred = false
        var standbyOutputConfig: AudioSink.AudioTrackConfig? = null
        val standbyOutputListener = object : AnalyticsListener {
            override fun onAudioTrackInitialized(
                eventTime: AnalyticsListener.EventTime,
                audioTrackConfig: AudioSink.AudioTrackConfig,
            ) {
                standbyOutputConfig = audioTrackConfig
            }
        }
        standby.addAnalyticsListener(standbyOutputListener)
        try {
            val items = List(active.mediaItemCount) { i ->
                if (i == index) replacement else active.getMediaItemAt(i)
            }
            standby.stop()
            standby.clearMediaItems()
            standby.playWhenReady = false
            standby.volume = 0f
            standby.skipSilenceEnabled = active.skipSilenceEnabled
            standby.repeatMode = active.repeatMode
            standby.shuffleModeEnabled = active.shuffleModeEnabled
            standby.setPlaybackSpeed(AppSettings.playbackSpeed.value)
            standby.setMediaItems(items, index, originalPosition)
            dsp.armSpare(mediaId, standby)
            standby.prepare()

            fun valid(): Boolean = player === active &&
                active.currentMediaItemIndex == index &&
                active.currentMediaItem?.mediaId == mediaId &&
                active.isPlaying &&
                smoothSwapAllowed() &&
                !BitPerfectOutput.ready.value && !BitPerfectOutput.status.value.active &&
                !castPlayback.active && !CastController.state.value.casting &&
                crossfade?.isTransitioning() != true

            val prepareDeadline = SystemClock.elapsedRealtime() + 10_000L
            while (valid() && standby.playbackState != Player.STATE_READY &&
                standby.playerError == null && SystemClock.elapsedRealtime() < prepareDeadline
            ) delay(25)
            if (!valid() || standby.playbackState != Player.STATE_READY || standby.playerError != null) return fail(if (valid()) "prepare_timeout" else "invalidated")

            // Different cuts or long introductions are inappropriate for a blind
            // clock-based blend; preserve the playing stream instead.
            if (standby.duration <= 0 || abs(standby.duration - originalDuration) > 700L) {
                return fail("duration_mismatch")
            }

            // Seeking the playing standby to correct it never settled: how late
            // it lands changes from one seek to the next. It is brought in step
            // by starting it from a held, ready position instead.
            val alignment = SeamlessUpgradeAlignment()
            if (!startStandbyInStep(active, standby, index, requiresLossless, alignment, ::valid)) return false

            // Equal-power blend: both players must continue advancing. Do not
            // seek within the audible overlap; failed alignment simply abandons
            // this optional upgrade and keeps the original stream.
            val started = SystemClock.elapsedRealtime()
            while (true) {
                if (!valid() || !standby.isPlaying ||
                    standby.playbackState != Player.STATE_READY ||
                    standby.playerError != null
                ) return fail("blend_invalidated")
                val now = SystemClock.elapsedRealtime()
                val rawDrift = active.currentPosition - standby.currentPosition
                val measuredDrift = alignment.measureDrift(now, rawDrift)
                val elapsed = now - started
                if (abs(rawDrift) > 300L ||
                    (measuredDrift != null && abs(measuredDrift) > BLEND_DRIFT_LIMIT_MS) ||
                    (measuredDrift == null && (abs(rawDrift) > BLEND_DRIFT_LIMIT_MS || elapsed >= seamlessUpgradeFadeMs))
                ) {
                    TrackLog.d("BitChord", "smooth upgrade blend drift: raw=${rawDrift}ms averaged=${measuredDrift}ms after ${elapsed}ms")
                    return fail("fade_drift")
                }
                if (measuredDrift == null) {
                    delay(16)
                    continue
                }
                val fraction = (elapsed.toFloat() / seamlessUpgradeFadeMs).coerceIn(0f, 1f)
                isBlendingVolume = true
                val gainIn = sin(fraction * (PI / 2.0)).toFloat()
                val gainOut = cos(fraction * (PI / 2.0)).toFloat()
                standby.volume = gainIn
                active.volume = gainOut
                val trim = 1f / sqrt((gainIn + gainOut).coerceAtLeast(1f))
                dsp.setBlendTrim(trim)
                if (fraction >= 1f) break
                delay(16)
            }
            // IMPORTANT: focus ownership transfer may reconfigure or briefly
            // suspend a renderer. Do it while the old decoder is still alive,
            // and test the new one *after* the change before committing the
            // MediaSession and stopping the original. That prevents a tiny
            // audio-focus glitch becoming an irreversible pause.
            // Keep a quiet copy of the outgoing audio underneath the focus
            // transition. If Android suspends the incoming AudioTrack for a
            // fraction of a second, this is preferable to digital silence.
            active.volume = 0.20f
            setSessionOwner(active, owns = false)
            setSessionOwner(standby, owns = true)
            focusTransferred = true
            val probePosition = standby.currentPosition
            // Media3 can report the same position across multiple polls even
            // when the renderer is playing. Commit on observed progress.
            val focusDeadline = SystemClock.elapsedRealtime() + 1_000L
            while (true) {
                if (!valid() || !standby.isPlaying ||
                    standby.playbackState != Player.STATE_READY ||
                    standby.playerError != null
                ) {
                    return fail(if (valid()) "focus_stall" else "invalidated")
                }
                if (standby.currentPosition > probePosition) break
                if (SystemClock.elapsedRealtime() >= focusDeadline) {
                    return fail(if (valid()) "focus_stall" else "invalidated")
                }
                delay(20)
            }
            active.volume = 0f
            adoptPlayerForQualityUpgrade(active, standby, standbyOutputConfig)
            adopted = true
            return true
        } finally {
            try {
                standby.removeAnalyticsListener(standbyOutputListener)
                dsp.setBlendTrim(1f)
                if (!adopted) {
                    if (focusTransferred && player === active) {
                        // Restore focus responsibility while the outgoing source
                        // can still play; never leave the stopped standby owning it.
                        setSessionOwner(standby, owns = false)
                        setSessionOwner(active, owns = true)
                    }
                    // Keep the incoming output alive until the outgoing source
                    // has recovered its volume. Stopping the standby first caused
                    // exactly the gap this feature is supposed to eliminate.
                    val originalGain = active.volume
                    if (player === active && active.isPlaying && originalGain < 1f) {
                        withContext(NonCancellable) {
                            val started = SystemClock.elapsedRealtime()
                            while (SystemClock.elapsedRealtime() - started < 150L &&
                                player === active && active.isPlaying
                            ) {
                                val fraction = ((SystemClock.elapsedRealtime() - started) / 150f)
                                    .coerceIn(0f, 1f)
                                active.volume = originalGain + (1f - originalGain) * fraction
                                delay(12)
                            }
                        }
                    }
                    active.volume = 1f
                    standby.volume = 0f
                    standby.stop()
                    standby.clearMediaItems()
                    standby.playWhenReady = false
                    standby.volume = 1f
                }
            } finally {
                isBlendingVolume = false
                qualityUpgradeFadeActive = false
            }
        }
    }

    /**
     * Brings the muted standby in step with the playing original without
     * seeking it while it plays. How late a seek lands changes from one seek to
     * the next, so correcting by seeking never settled. Starting a held, ready
     * player takes about the same time on every try: the standby is positioned
     * just ahead of the playhead, held, and started when the playhead is
     * [startLeadMs] short of it. What the start then missed by adjusts the lead
     * for the next try. Gives up through [fail], which names the reason.
     */
    private suspend fun startStandbyInStep(
        active: ExoPlayer,
        standby: ExoPlayer,
        index: Int,
        requiresLossless: Boolean,
        alignment: SeamlessUpgradeAlignment,
        valid: () -> Boolean,
    ): Boolean {
        // The lead and the head start are in media time; a faster stream needs
        // proportionally more of both for the same wall-clock delay.
        val speed = active.playbackParameters.speed.coerceIn(0.5f, 4f)
        fun scaled(ms: Long) = (ms * speed).toLong()
        val maxLeadMs = scaled(700L)
        // Below zero the standby is started after the playhead has passed the
        // held position: some outputs report the standby ahead even when it
        // starts exactly on time.
        val minLeadMs = -scaled(1_000L)
        var startLeadMs = (INITIAL_START_LEAD_MS * speed).toLong()
        var aheadMs = (START_AHEAD_MS * speed).toLong()
        var previousTry: Pair<Long, Long>? = null
        val deadline = SystemClock.elapsedRealtime() + START_IN_STEP_BUDGET_MS
        for (attempt in 1..MAX_START_ATTEMPTS) {
            if (!valid()) return fail("invalidated")
            if (SystemClock.elapsedRealtime() >= deadline) return fail("align_timeout")
            val tryStartedAt = SystemClock.elapsedRealtime()
            standby.playWhenReady = false
            aheadMs = maxOf(aheadMs, startLeadMs + scaled(750L))
            val target = active.currentPosition + aheadMs
            if (standby.duration > 0 && target > standby.duration - scaled(1_000L)) return fail("too_little_time_left")
            standby.seekTo(index, target)
            // The player may still report READY from before the seek; give the
            // seek time to take hold before asking whether it is held.
            delay(120)
            val bufferDeadline = minOf(SystemClock.elapsedRealtime() + 6_000L, deadline)
            fun held() = standby.playbackState == Player.STATE_READY &&
                standby.bufferedPosition >= minOf(target + 2_500L, standby.duration)
            while (valid() && standby.playerError == null && !held() &&
                SystemClock.elapsedRealtime() < bufferDeadline
            ) delay(10)
            if (!valid() || standby.playerError != null || !held()) {
                return fail(if (valid()) "buffer_timeout" else "invalidated")
            }
            val heldAt = SystemClock.elapsedRealtime()
            if (active.currentPosition > target - startLeadMs) {
                // The wait outlasted the head start; try again from further ahead.
                aheadMs += scaled(600L)
                continue
            }
            while (valid() && active.currentPosition < target - startLeadMs) {
                // A scrub backwards would otherwise leave this waiting out the whole gap.
                if (target - startLeadMs - active.currentPosition > aheadMs - startLeadMs + 500L ||
                    SystemClock.elapsedRealtime() >= deadline
                ) return fail("align_timeout")
                delay(2)
            }
            if (!valid()) return fail("invalidated")
            if (active.currentPosition > target - startLeadMs + scaled(300L)) {
                // Scrubbed past the held position while waiting.
                aheadMs += scaled(600L)
                continue
            }
            standby.play()
            val playedAt = SystemClock.elapsedRealtime()
            val startDeadline = minOf(playedAt + 1_800L, deadline)
            while (valid() && !standby.isPlaying && standby.playerError == null &&
                SystemClock.elapsedRealtime() < startDeadline
            ) delay(5)
            if (!valid() || !standby.isPlaying || standby.playerError != null) {
                return fail(if (valid()) "start_timeout" else "invalidated")
            }
            TrackLog.d(
                "BitChord",
                "smooth upgrade try #$attempt: lead=${startLeadMs}ms held in ${heldAt - tryStartedAt}ms, " +
                    "waited ${playedAt - heldAt}ms, playing ${SystemClock.elapsedRealtime() - playedAt}ms after start",
            )

            alignment.reset()
            var offSince = 0L
            var offSign = 0
            var lastDrift: Long? = null
            val measureUntil = minOf(SystemClock.elapsedRealtime() + 2_200L, deadline)
            while (true) {
                val now = SystemClock.elapsedRealtime()
                if (!valid() || standby.playerError != null) return fail("invalidated")
                if (now >= measureUntil) break
                val ready = standby.isPlaying && (!requiresLossless ||
                    NerdStats.isLosslessMime(standby.audioFormat?.sampleMimeType))
                if (!ready) alignment.reset()
                val drift = if (ready) {
                    alignment.measureDrift(now, active.currentPosition - standby.currentPosition)
                } else null
                if (drift == null) {
                    alignment.clearDecision()
                    offSince = 0L
                    delay(20)
                    continue
                }
                lastDrift = drift
                if (alignment.sample(now, standby.currentPosition, drift, ready)) {
                    TrackLog.d("BitChord", "smooth upgrade in step on try #$attempt: drift=${drift}ms lead=${startLeadMs}ms")
                    return true
                }
                if (abs(drift) > START_TOLERANCE_MS) {
                    val sign = if (drift > 0) 1 else -1
                    if (sign != offSign) {
                        offSign = sign
                        offSince = 0L
                    }
                    if (offSince == 0L) offSince = now
                    if (now - offSince >= 500L) break
                } else {
                    offSince = 0L
                }
                delay(20)
            }
            // The try ended without settling, either off by a steady amount or
            // out of time. What it last measured says how to start the next one;
            // a try with no reading at all is simply repeated.
            val drift = lastDrift
            if (drift == null) {
                TrackLog.d("BitChord", "smooth upgrade try #$attempt had no drift reading; trying again")
                continue
            }
            // A drift this large is a scrub, not a start that was early or late.
            if (abs(drift) > scaled(1_500L)) return fail("align_timeout")
            if (abs(drift) <= START_TOLERANCE_MS) {
                TrackLog.d("BitChord", "smooth upgrade try #$attempt did not settle: drift=${drift}ms lead=${startLeadMs}ms")
                continue
            }
            val nextLead = nextStartLead(startLeadMs, drift, previousTry, minLeadMs, maxLeadMs, scaled(400L))
            TrackLog.d("BitChord", "smooth upgrade start try #$attempt missed: drift=${drift}ms lead=${startLeadMs}ms -> ${nextLead}ms")
            previousTry = startLeadMs to drift
            startLeadMs = nextLead
        }
        return fail("align_timeout")
    }

    // Short enough that the two decoders' small timing differences do not smear
    // into a comb-filtered mix.
    private val seamlessUpgradeFadeMs = 400L

    /** Why the last smooth attempt gave up; read by the retry in [swapIn]. */
    private var lastSeamlessFailure: String? = null

    private fun fail(reason: String): Boolean {
        lastSeamlessFailure = reason
        TrackLog.d("BitChord", "smooth upgrade gave up: $reason")
        return false
    }

    /** Causes worth one more attempt; the rest would fail the same way again. */
    private fun isTransient(reason: String?): Boolean = reason in TRANSIENT_SMOOTH_FAILURES

    /** Tracks already swapped for a better copy during the current party. */
    private val partyUpgraded = HashSet<String>()

    /** The party [partyUpgraded] was filled in; a different one starts it empty. */
    private var partyUpgradedCode: String? = null

    /**
     * The blended hand-over to the better copy: the "seamless quality upgrade"
     * setting, never in a Listen Together party, where BitChord's plain swap is
     * what runs.
     */
    private fun smoothSwapAllowed(): Boolean =
        AppSettings.seamlessQualityUpgrade.value && !ListenTogether.state.value.inParty

    /**
     * A direct USB stream is not flushed and re-opened mid-track for an upgrade:
     * with the seamless setting on, and always in a party, where the swap would
     * also move this device against the others.
     */
    private fun keepDirectUsbStream(player: ExoPlayer): Boolean {
        val output = BitPerfectOutput.status.value
        return (AppSettings.seamlessQualityUpgrade.value || ListenTogether.state.value.inParty) &&
            player.playWhenReady &&
            ((output.active && output.driver == BitPerfectDriver.USB_DIRECT.label) || output.openingUsb)
    }

    private suspend fun swapIn(mediaId: String, stream: SourceStream) {
        // A search or a shelved proof can outlive the ceiling it was made
        // under — see [onCeilingLowered]. Asked again here, where it decides
        // whether the audio is cut, rather than only where it was found.
        if (!SourceRegistry.permitsForPlayback(stream.sourceConfigId)) {
            TrackLog.d("BitChord", "upgrade dropped: the quality ceiling no longer allows its source", about = mediaId)
            return
        }
        val owner = withContext(Dispatchers.Main) { player } ?: return
        val at = withContext(Dispatchers.Main) { swapPointFor(mediaId) } ?: return
        if (at.duration > 0 && at.duration - at.position < UPGRADE_MIN_REMAINING_MS) {
            TrackLog.d("BitChord", "upgrade abandoned: only ${at.duration - at.position}ms of the track left")
            return
        }

        val upgradedUri = QualityUpgrade.upgradedUri(at.uri)
        // Whether the rendition entry already holds *this* stream's bytes,
        // asked before [force] overwrites the record of what filled it. True
        // only for a shelved upgrade being re-offered, where throwing the entry
        // away would mean paying for the same megabytes twice — and where
        // keeping it is safe for the one reason the discard exists: the file
        // under that key came from this very URL.
        val alreadyFilled = QualityUpgrade.forcedStream(Uri.parse(upgradedUri))?.url == stream.url
        // Parked before the audition rather than at the swap: the silent player
        // reaches its bytes through the same resolving data source the real one
        // does, and that is where a marked URI is turned back into a stream.
        QualityUpgrade.force(mediaId, stream)
        val warmedThrough = auditionUpgrade(owner, mediaId, at, upgradedUri, stream, alreadyFilled)
            // The audition takes seconds, long enough for the ceiling to drop
            // under it; treated as a failed one, so nothing is cut.
            ?.takeIf { SourceRegistry.permitsForPlayback(stream.sourceConfigId) }
        if (warmedThrough == null) {
            val obsolete = withContext(Dispatchers.Main) {
                player !== owner || owner.currentMediaItem?.mediaId != mediaId
            }
            if (obsolete && SourceRegistry.permitsForPlayback(stream.sourceConfigId)) {
                QualityUpgrade.shelve(mediaId, stream)
                return
            }
            // Nothing was cut, so there is nothing to put back: the listener
            // keeps the stream they already had and never learns this
            // happened. Which is the point — this is the failure that used to
            // arrive as a break in the audio followed by the same lossy stream
            // returning a few seconds later. Dropping the parked stream stops
            // [QualityUpgrade.forcedStream] serving a URL that has just failed
            // to prove itself.
            QualityUpgrade.forget(mediaId)
            withContext(Dispatchers.IO) { AudioCache.discardRendition(Uri.parse(upgradedUri)) }
            return
        }

        // There used to be an unconditional five-second hold here, keyed off the
        // track's own position, so that an upgrade arriving with the first note
        // could not cut the song a millisecond in. Its own reasoning said it was
        // "almost always already past by now", and that turned out to be the
        // whole story: by the time this line is reached the search, the stream
        // lookup and the audition have all run, and the audition alone spends
        // seconds on the network. So the guard was not usually deciding to wait
        // — it was adding its five seconds to whatever the swap had already
        // cost, on exactly the tracks that had been quickest to find a better
        // copy. Removed rather than shortened: it is the crossfade grace below
        // that protects the case an upgrade can genuinely spoil, and it does so
        // by asking whether a transition actually happened rather than assuming
        // one might have.
        //
        // Never cut into a crossfade in flight. `replaceMediaItem` tears the
        // session player's source down and rebuilds it — CrossfadeController
        // is either syncing its tail player's position against that same
        // source (arming), riding a ~90ms handoff between the two (lapping),
        // or ramping volume off the incoming track's own position (fading),
        // and all three read a session-player discontinuity as either an
        // unrecognised seek (bail, with an audible ramp-out) or a progress
        // calculation reset to whatever position the new source opens at.
        // Either way the blend breaks rather than merely waits.
        //
        // Bounded so a stuck flag can never leave the upgrade waiting forever;
        // past the timeout this falls through to the same check made again,
        // authoritatively, below — so an unusually long-running crossfade
        // still gets one more look rather than being forced through.
        //
        // This loop is only the coarse wait. [crossfade] is read again inside
        // the `withContext` below with no suspension between that read and
        // `replaceMediaItem` — both run on the same single-threaded Main
        // dispatcher [scope] does — so that second check is the one this
        // logic actually depends on for correctness, not this one.
        var waitedForCrossfade = 0L
        while (withContext(Dispatchers.Main) { crossfade?.isTransitioning() } == true &&
            waitedForCrossfade < UPGRADE_CROSSFADE_WAIT_TIMEOUT_MS
        ) {
            delay(UPGRADE_CROSSFADE_POLL_MS)
            waitedForCrossfade += UPGRADE_CROSSFADE_POLL_MS
        }

        // Nor the instant one ends. The loop above releases on the tick the
        // blend completes, and a swap made there lands its cut a few hundred
        // milliseconds after the incoming track finally stood alone: the
        // listener hears the mix land and the music stop, in that order, which
        // reads as the transition having broken rather than as a track quietly
        // getting better. This is the one delay on this path, and it is why the
        // blanket one above it could go: a hold measured from the track's own
        // start never covered this case anyway, since an Automix hands over at a
        // cue point that can be well past it.
        //
        // Keyed off when a transition last ended rather than off whether the
        // loop above actually waited, so the same grace covers an upgrade
        // shelved by the check below and re-offered moments later — the same
        // swap, the same few seconds after the same blend, arriving by a
        // different route. And nothing is held back on a track nowhere near a
        // transition: the reading is then already long past the grace.
        withContext(Dispatchers.Main) { crossfade?.msSinceTransition() }?.let { since ->
            if (smoothSwapAllowed() && since < UPGRADE_AFTER_CROSSFADE_MS) {
                val settle = UPGRADE_AFTER_CROSSFADE_MS - since
                TrackLog.d("BitChord", "upgrade for $mediaId holding ${settle}ms; a transition just ended")
                delay(settle)
            }
        }

        withContext(Dispatchers.Main) {
            val now = swapPointFor(mediaId)
            if (crossfade?.isTransitioning() == true) {
                // Caught right before the swap that would have broken it —
                // everything spent proving this stream is still worth keeping
                // for next time rather than throwing away, exactly like the
                // "queue moved on" case just below.
                QualityUpgrade.shelve(mediaId, stream)
                TrackLog.d("BitChord", "upgrade for $mediaId shelved: a crossfade was still running")
                return@withContext
            }
            if (now == null) {
                // The queue moved on between the upgrade being proved and the
                // swap being made — a skip, or a track that ran out. Everything
                // this cost is still in hand, so it goes on the shelf rather
                // than in the bin; see [QualityUpgrade.shelve]. Logged because
                // this used to be the one exit here that left no trace at all,
                // and from the logs "found a FLAC, cached it, swapped nothing"
                // was indistinguishable from never having looked.
                QualityUpgrade.shelve(mediaId, stream)
                TrackLog.d("BitChord", "upgrade for $mediaId proved but the queue moved on; shelved")
                return@withContext
            }
            val player = player ?: return@withContext
            if (now.duration > 0 && now.duration - now.position < UPGRADE_MIN_REMAINING_MS) {
                TrackLog.d("BitChord", "upgrade abandoned: only ${now.duration - now.position}ms of the track left")
                QualityUpgrade.forget(mediaId)
                return@withContext
            }
            // The parked stream can be taken away underneath a swap in flight:
            // a playback failure on the *old* stream runs [recoverFrom], which
            // forgets the pending upgrade along with everything else it clears.
            // Swapping onto a marked URI with nothing parked behind it would
            // send the resolver off to find a stream of its own and write it
            // into the rendition entry the audition just filled — two files,
            // one key, which is the corruption the audition exists to avoid.
            if (QualityUpgrade.forcedStream(Uri.parse(upgradedUri)) == null) {
                TrackLog.d("BitChord", "upgrade abandoned: its stream was dropped while it was being proved")
                return@withContext
            }
            // Not fatal, just slower than intended, and worth being able to see
            // in a log: the audition buffers ahead of a moving target and can
            // only lose that race on a connection that is barely keeping up.
            if (now.position > warmedThrough) {
                TrackLog.d(
                    "BitChord",
                    "upgrade landing at ${now.position}ms, past the ${warmedThrough}ms warmed for it",
                )
            }

            // Read before the swap overwrites it — see [watchUpgrade]'s
            // NerdStats cleanup for why the pre-upgrade claim has to be
            // captured here rather than looked up again on revert.
            val previousFormat = NerdStats.declaredFormat(mediaId)
            val upgradedMetadata = now.item.mediaMetadata.buildUpon()
                .setExtras(Bundle(now.item.mediaMetadata.extras ?: Bundle()).apply {
                    putBoolean(EXTRA_QUALITY_UPGRADED, true)
                })
                .build()
            val upgradedItem = now.item.buildUpon()
                .setUri(upgradedUri)
                .setMediaMetadata(upgradedMetadata)
                .withResolvedStreamType(stream.url)
                .build()
            val originalIndex = player.currentMediaItemIndex
            val seamlessRequested = smoothSwapAllowed() &&
                !BitPerfectOutput.ready.value && !BitPerfectOutput.status.value.active &&
                !castPlayback.active && !CastController.state.value.casting
            lastSeamlessFailure = null
            var seamlessApplied = false
            if (seamlessRequested) {
                seamlessApplied = trySeamlessQualityUpgrade(mediaId, upgradedItem, stream.format.isLossless == true)
                if (!seamlessApplied && isTransient(lastSeamlessFailure)) {
                    // One more go before the plain stop-and-restart swap, which
                    // is the audible gap this path exists to avoid. Only for a
                    // cause that can pass: a length mismatch would fail again.
                    TrackLog.d("BitChord", "smooth upgrade for $mediaId did not land ($lastSeamlessFailure); trying once more", about = mediaId)
                    delay(SMOOTH_SWAP_RETRY_DELAY_MS)
                    seamlessApplied = trySeamlessQualityUpgrade(mediaId, upgradedItem, stream.format.isLossless == true)
                } else if (seamlessApplied) {
                    TrackLog.d("BitChord", "smooth upgrade for $mediaId landed", about = mediaId)
                }
            }
            if (!seamlessApplied && lastSeamlessFailure == "too_little_time_left") {
                // The track ran down while the smooth swap was being set up; a
                // restart swap now would cut the end of it.
                TrackLog.d("BitChord", "upgrade for $mediaId abandoned: too little of the track left", about = mediaId)
                QualityUpgrade.forget(mediaId)
                NerdStats.onLosslessRaceEnd(mediaId)
                return@withContext
            }
            if (!seamlessApplied) {
                // The fade is optional. The proved stream can still replace
                // the same queue item using the active output and play intent.
                val latest = swapPointFor(mediaId)
                if (this@QualityUpgradeController.player !== player ||
                    player.currentMediaItemIndex != originalIndex ||
                    latest == null || latest.uri != now.uri ||
                    crossfade?.isTransitioning() == true || versionSwapJob?.isActive == true ||
                    castPlayback.active || CastController.state.value.casting
                ) {
                    QualityUpgrade.shelve(mediaId, stream)
                    return@withContext
                }
                if (!SourceRegistry.permitsForPlayback(stream.sourceConfigId) ||
                    QualityUpgrade.forcedStream(Uri.parse(upgradedUri))?.url != stream.url
                ) return@withContext

                // Replacing the active item flushes the Direct USB sink even
                // when the replacement is already buffered.
                if (keepDirectUsbStream(player)) {
                    QualityUpgrade.shelve(mediaId, stream)
                    return@withContext
                }

                swappingMediaId = mediaId
                if (ListenTogether.state.value.inParty) partyUpgraded += mediaId
                player.replaceMediaItem(originalIndex, upgradedItem)
                player.seekTo(originalIndex, latest.position)
                player.prepare()
            }
            val upgradedSourceName = stream.sourceConfigId?.let { SourceRegistry.config(it)?.displayName }
                ?: "Upgrade"
            NerdStats.onSourceStream(mediaId, stream.format, upgradedSourceName)
            NerdStats.recordSource(mediaId, upgradedSourceName)
            if (seamlessApplied) nerdStats.publishNerdStats()
            if (stream.format.isLossless == true) {
                AudioCache.markSuccessfulFlacUpgrade(Uri.parse(upgradedUri), stream.sourceConfigId)
            }
            QualityUpgrade.unshelve(mediaId)
            TrackLog.d("BitChord", "upgraded to ${stream.format.summary} at ${now.position}ms ($upgradedSourceName)")
            watchUpgrade(mediaId, now.uri, (this@QualityUpgradeController.player ?: player).currentPosition, now.duration, previousFormat)
            if (QualityUpgrade.continueAfterLossySwap(mediaId)) {
                // The immediate JioSaavn improvement stays audible while a
                // slower lossless source is checked against its higher-quality
                // floor. Wait for this pass to release `upgradeJob`; otherwise
                // the second pass would see the first one as still active and
                // return without starting its lookup.
                val firstPass = upgradeJob
                scope.launch {
                    firstPass?.join()
                    lookForBetterCopy(player)
                }
            }
            // The opening again, this time sized for Automix rather than for
            // a container header.
            //
            // An upgraded rendition is only ever fetched from the swap point
            // onward, so its first seconds are the one region nothing downloads
            // on its own — [UPGRADE_HEADER_BYTES] covers the header and stops
            // well short of enough *audio* to measure. A megabyte of lossless is
            // four seconds, against the twelve the analyzer needs, so a track
            // that upgrades early could never be analysed from any rendition:
            // the lossless copy had no audio at its head and the copy it
            // replaced was discarded.
            //
            // After the swap and off the main thread, because nothing waits on
            // it — the upgrade is already audible and this only decides whether
            // the *next* transition can be a real mix.
            //
            // Which in a party it cannot be: the transition there is the plain
            // one everybody moves through together, and nothing is analysed for
            // it — see [CrossfadeController] and
            // [com.argon.luvionxt.playback.smart.TrackAnalyzer]. This is the one
            // fetch Automix makes that neither of those two gates, and a
            // megabyte pulled for an analysis that will not run is a megabyte
            // taken off the connection the party is syncing over.
            if (!ListenTogether.state.value.inParty && !memoryUnderPressure()) {
                launch(Dispatchers.IO) {
                    AudioCache.warmRange(Uri.parse(upgradedUri), 0, ANALYSIS_HEAD_BYTES)
                }
            }
        }
    }

    /** Main thread. Null unless [mediaId] is still current and has another upgrade slot. */
    private fun swapPointFor(mediaId: String): SwapPoint? {
        val player = player ?: return null
        val item = player.currentMediaItem ?: return null
        if (item.mediaId != mediaId) return null
        val uri = item.localConfiguration?.uri?.toString() ?: return null
        // One mid-track lossy improvement (typically Opus → JioSaavn) must not
        // prevent the requested lossless copy from replacing it. Two marked
        // URIs get distinct cache entries through [QualityUpgrade.upgradedUri].
        if (uri.contains("${QualityUpgrade.MARKER}=hifi-")) return null
        // A track the listener is holding on YouTube's own upload is not a
        // candidate for anything, whatever was already in flight for it. The
        // revert can land in the middle of a hunt — that is when the "Upgrading
        // quality" badge makes it most tempting to press — and the search
        // behind it neither knows nor can be told.
        //
        // The pin is the test rather than the item's `direct_youtube`, because
        // those two come apart in exactly the case this must not block: an
        // upgrade asked for by hand leaves the reverted item in place and
        // unpins the track, and swapping against that item is the whole point.
        // See [OriginalVersion] and [QualityUpgrade.askByHand].
        if (OriginalVersion.isPinned(mediaId)) {
            TrackLog.d("BitChord", "no swap for $mediaId: it is held on the original", about = mediaId)
            return null
        }
        return SwapPoint(item, uri, player.currentPosition, player.duration)
    }

    /**
     * Proves the upgraded stream on a second, silent player before a note of
     * the one playing is touched.
     *
     * This is the difference between a swap that is heard and one that is not.
     * `replaceMediaItem` + `prepare` tears the old source down first and builds
     * the new one from nothing: a connection to the CDN, a container header, a
     * range request for wherever the seek lands, a decoder configured, and only
     * then audio. Measured on this device that ran to about a second of silence
     * every time, and the whole of it was spent doing work that had no reason to
     * wait for the music to stop.
     *
     * So it doesn't. A throwaway player opens the same upgraded URI, seeked to
     * where the listener is, and fills the *same on-disk cache entry* the real
     * player will read from — [QualityUpgrade.MARKER] keys that entry apart from
     * the rendition being replaced, which is what makes this safe. When the swap
     * finally happens the bytes are already local, the container is already
     * known to parse, and what is left is a decoder init. The old stream plays
     * through all of it.
     *
     * The second thing it buys is that a failed upgrade stops costing anything.
     * Every way this can go wrong — a dead URL, a 403, a truncated body, a
     * catalogue that matched the wrong cut of the song, a source that promised
     * FLAC and serves Opus — now happens to a player nobody is listening to, and
     * the answer is simply that no swap occurs. Before, all of them were
     * discovered *after* the audio had been cut, and cost a break, several
     * seconds of silence in `STATE_BUFFERING`, and a second break putting the
     * old stream back. See [watchUpgrade], which is now the backstop for this
     * rather than the first line of defence.
     *
     * Silent by construction rather than by volume: with `playWhenReady` false
     * the renderers are enabled and decode — which is all the proof needed —
     * but nothing is started and no second `AudioTrack` is ever opened. It takes
     * no audio focus and backs no session, so nothing else in the app can see it.
     *
     * @return how far into the track the upgrade is buffered and ready, or null
     *   if it never got there.
     */
    private suspend fun auditionUpgrade(
        owner: ExoPlayer,
        mediaId: String,
        at: SwapPoint,
        upgradedUri: String,
        stream: SourceStream,
        renditionAlreadyFilled: Boolean,
    ): Long? = qualityCheckMutex.withLock {
        fun stillCurrent() = player === owner && owner.currentMediaItem?.mediaId == mediaId

        if (!withContext(Dispatchers.Main) { stillCurrent() }) return@withLock null
        QualityUpgrade.beginAudition(mediaId)
        val startedAt = SystemClock.elapsedRealtime()
        // Bytes actually read, since bufferedPosition can run far ahead of them on DASH.
        val meter = CountingBandwidthMeter(DefaultBandwidthMeter.getSingletonInstance(context))
        var audition: ExoPlayer? = null
        val warmedThrough = try {
            withContext(Dispatchers.IO) {
                // Open the header before the audition seeks away. Both reads
                // write to the same disk cache entry and must run in order.
                if (!renditionAlreadyFilled) AudioCache.discardRendition(Uri.parse(upgradedUri))

                AudioCache.warmRange(Uri.parse(upgradedUri), 0, UPGRADE_HEADER_BYTES)
            }
            val checking = withContext(Dispatchers.Main) {
                if (!stillCurrent()) return@withContext null
                buildAuditionPlayer(meter).also { audition = it }.apply {
                    setMediaItem(
                        at.item.buildUpon()
                            .setUri(upgradedUri)
                            .withResolvedStreamType(stream.url)
                            .build(),
                    )
                    seekTo(at.position)
                    prepare()
                    recordPlaybackMemory("quality")
                }
            } ?: return@withLock null
            withTimeoutOrNull(UPGRADE_AUDITION_MS) {
                while (true) {
                    val verdict = withContext(Dispatchers.Main) {
                        if (!stillCurrent()) return@withContext Audition.Rejected("playback changed")
                        auditionVerdict(checking, at.duration, stream, meter.bytes.get())
                    }
                    when (verdict) {
                        is Audition.Ready -> return@withTimeoutOrNull verdict.bufferedTo
                        is Audition.Rejected -> {
                            TrackLog.w("BitChord", "upgrade dropped before it was heard: ${verdict.why}")
                            return@withTimeoutOrNull null
                        }
                        Audition.Waiting -> delay(UPGRADE_PROVE_STEP_MS)
                    }
                }
                @Suppress("UNREACHABLE_CODE") null
            }
        } finally {
            // Not optional and not cancellable: a queue that moves on cancels
            // this job, and a player left behind holds an audio decoder and a
            // write lock on a cache entry for the rest of the session.
            try {
                withContext(NonCancellable + Dispatchers.Main) { audition?.let(::releaseBufferedPlayer) }
            } finally {
                QualityUpgrade.endAudition(mediaId)
            }
        }
        val took = SystemClock.elapsedRealtime() - startedAt
        if (warmedThrough == null) {
            TrackLog.d("BitChord", "upgrade for $mediaId never proved itself in ${took}ms")
            return null
        }
        TrackLog.d(
            "BitChord",
            "upgrade to ${stream.format.summary} proved in ${took}ms, buffered through ${warmedThrough}ms",
        )
        // Media3 locks a cache entry to one writer, and the audition lets go of
        // its hold as the sources are released rather than as `release()`
        // returns. Swapping onto a key still held would have the real player
        // stream bytes it has already paid to cache, or block behind the lock —
        // the stall [AudioCache]'s key factory documents. Free to wait for: the
        // old stream is still playing.
        delay(AUDITION_RELEASE_MS)
        TrackLog.d("BitChord", AudioCache.cachedSummary(Uri.parse(upgradedUri)))
        warmedThrough
    }

    /**
     * Tells Media3 the type of a stream found behind one of our virtual
     * `bitchord://` playback URIs.
     *
     * The resolver replaces that URI with the real URL only after
     * [DefaultMediaSourceFactory] has selected a source implementation. A
     * Tidal upgrade is a manifest, but its virtual URI has no manifest suffix,
     * so the factory otherwise locks it into a progressive source and fails to
     * parse the manifest as audio bytes.
     *
     * Which manifest kind arrives is the backend's choice and it has already
     * changed once — see [StreamContainer], which holds that reasoning and the
     * test itself now that three paths need it rather than this one.
     */
    private fun MediaItem.Builder.withResolvedStreamType(streamUrl: String): MediaItem.Builder =
        StreamContainer.manifestMimeOf(streamUrl)?.let(::setMimeType) ?: this

    /** How an audition in progress is coming along — see [auditionUpgrade]. */
    private sealed interface Audition {
        data object Waiting : Audition

        /** Good, and buffered through this position in the track. */
        class Ready(val bufferedTo: Long) : Audition

        class Rejected(val why: String) : Audition
    }

    /** User-selected duration tolerance, exposed in seconds and applied here in milliseconds. */
    val upgradeLengthSlackMs: Long
        get() = AppSettings.upgradeLengthSlackSeconds.value * 1_000L

    /**
     * Main thread. Everything that has to be true before the audio is cut,
     * asked of the audition player rather than of the catalogue that made the
     * claims.
     */
    private fun auditionVerdict(
        audition: ExoPlayer,
        previousDuration: Long,
        stream: SourceStream,
        bytesLoaded: Long,
    ): Audition {
        audition.playerError?.let {
            return Audition.Rejected("${it.errorCodeName} opening ${stream.format.summary}")
        }
        // The failure a mid-track swap cannot survive, and the one that never
        // raises an error: a replacement that came up short does not fail, it
        // reaches the end of what it has and reports the track as over. Caught
        // here it costs nothing at all; caught after the swap it costs the
        // listener their song. See [watchUpgrade].
        if (audition.playbackState == Player.STATE_ENDED) {
            return Audition.Rejected("replacement ended immediately")
        }
        if (audition.playbackState != Player.STATE_READY) return Audition.Waiting
        val length = audition.duration
        if (length <= 0) return Audition.Waiting
        if (previousDuration > 0 && abs(length - previousDuration) > upgradeLengthSlackMs) {
            return Audition.Rejected("replacement is ${length}ms against ${previousDuration}ms")
        }
        // What the decoder was actually configured with, against what the
        // source said it was sending. The one failure mode a claim cannot
        // catch, because the claim is the thing that is wrong: a catalogue
        // advertising FLAC and serving a transcode buys a break in the audio
        // for no gain whatsoever.
        val mime = audition.audioFormat?.sampleMimeType
        if (mime != null && stream.format.isLossless == true && !NerdStats.isLosslessMime(mime)) {
            return Audition.Rejected("promised ${stream.format.summary}, decoder was handed $mime")
        }
        val buffered = audition.bufferedPosition
        // Aimed at where the listener will be, not where they were when this
        // started: the audition buffers ahead of a track that is still playing,
        // so the window it has to cover keeps moving. On any connection worth
        // upgrading over, buffering outruns playback and this converges in a
        // couple of seconds; on one where it doesn't, the swap would have
        // stalled anyway and the timeout is the right answer.
        val wantedThrough = (player?.currentPosition ?: 0L) + UPGRADE_PREBUFFER_MS
        // The only reason to settle for less: there is no more track to buffer.
        //
        // `isLoading` was tried here as a second escape — "the loader has
        // stopped of its own accord, so this is as good as it gets" — and it
        // was wrong every single time. [ChunkedDataSource] closes and reopens
        // the upstream every two megabytes, and `isLoading` goes false in the
        // gap between one range finishing and the next being asked for. A poll
        // landing in that gap read it as a full buffer, so every upgrade was
        // declared ready with roughly one chunk in hand and the swap then
        // landed seconds past the end of it, back on the network:
        //
        // ```
        //   upgrade to FLAC proved in 8701ms, buffered through 32496ms
        //   upgrade landing at 39889ms, past the 32496ms warmed for it
        // ```
        if (buffered >= wantedThrough || audition.bufferedPercentage >= 100) {
            // Measured: "buffered through 23466ms" with 2.7kB actually cached, and the swap then looped.
            if (bytesLoaded < MIN_PROVEN_LOAD_BYTES) return Audition.Waiting
            return Audition.Ready(buffered)
        }
        return Audition.Waiting
    }

    /**
     * The throwaway player an upgrade is proved on.
     *
     * Shares the media source factory, and therefore the disk cache, with the
     * real one — which is the entire point: what this fetches is what the real
     * player reads a moment later. Deliberately plainer than the two players
     * [buildPlayer] builds, because nothing here is ever heard: stock
     * renderers plus the FFmpeg fallback, no spatial processor, no audio
     * session, no focus, no session. The fallback is not optional: without it
     * a rendition only FFmpeg is given (ALAC) can never leave
     * `STATE_BUFFERING`, and every upgrade to one times out unproven.
     *
     * The quality check has its own buffer budget to get [UPGRADE_PREBUFFER_MS]
     * ahead of the moving playhead. Its buffers are released before any swap.
     */
    private fun buildAuditionPlayer(meter: BandwidthMeter): ExoPlayer {
        val loadControl = playbackLoadControl(PlaybackBufferRole.QUALITY_CHECK)
        return ExoPlayer.Builder(context)
            .setRenderersFactory(FfmpegFallbackRenderersFactory(context))
            .setMediaSourceFactory(requireNotNull(mediaSourceFactory))
            .setBandwidthMeter(meter)
            .setLoadControl(loadControl)
            .build().also {
                bufferControls[it] = loadControl
                qualityCheckPlayer = it
                it.playWhenReady = false
                it.volume = 0f
            }
    }

    /**
     * Puts the old stream back if the upgraded one turns out to be broken.
     *
     * Learned the hard way: a swapped-in source that comes up short — a
     * truncated body, a CDN that answers a range request with something other
     * than the file — does not raise an error. It reports no duration, plays
     * for a few seconds and hits end-of-stream, and ExoPlayer does the correct
     * thing with a track that has ended, which is to advance to the next one.
     * The listener's song simply vanishes eight seconds in. That is a far worse
     * outcome than the lossy stream this was trying to improve on, so the new
     * source has to prove itself against the length the old one already knew
     * before it is allowed to keep the track.
     */
    private fun watchUpgrade(
        mediaId: String,
        previousUri: String,
        position: Long,
        previousDuration: Long,
        previousFormat: StreamFormat?,
    ) {
        if (previousDuration <= 0) return
        scope.launch(TrackLog.about(mediaId)) {
            val agreed = withTimeoutOrNull(UPGRADE_PROVE_MS) {
                while (true) {
                    val current = player?.takeIf { it.currentMediaItem?.mediaId == mediaId }
                        ?: return@withTimeoutOrNull false
                    val now = current.duration
                    if (now > 0) return@withTimeoutOrNull abs(now - previousDuration) <= upgradeLengthSlackMs
                    // The failure this whole check exists for, caught when it
                    // happens rather than at the ceiling: a replacement that
                    // came up short does not raise an error, it reaches the
                    // end of what it has and reports the track as over. That
                    // is a decisive no, and waiting out the rest of the window
                    // for it only delays the old stream coming back.
                    if (current.playbackState == Player.STATE_ENDED) return@withTimeoutOrNull false
                    delay(UPGRADE_PROVE_STEP_MS)
                }
                @Suppress("UNREACHABLE_CODE") false
            }
            if (agreed == true) return@launch
            val player = player ?: return@launch
            val item = player.currentMediaItem ?: return@launch
            if (item.mediaId != mediaId) return@launch
            // State and buffered position alongside the length: a replacement
            // that loaded and disagreed about the track looks identical here
            // to one that never loaded at all, and only the second is a fault
            // in the stream rather than a wrong match.
            TrackLog.w(
                "BitChord",
                "upgrade reverted: replacement reports ${player.duration}ms against " +
                    "${previousDuration}ms (state=${player.playbackState}, " +
                    "buffered=${player.bufferedPosition}ms)",
            )
            QualityUpgrade.forget(mediaId)
            // The FLAC/whatever claim recorded when the swap went out is no
            // longer what's playing — restore what was declared before it
            // (or clear it, if nothing was), so "stats for nerds" doesn't
            // keep calling the fallback lossless after the upgrade it
            // borrowed that claim from got reverted.
            if (previousFormat != null) {
                val prevSource = StreamChoice.of(mediaId)?.sourceConfigId?.let { SourceRegistry.config(it)?.displayName }
                    ?: if (StreamChoice.isSubstitute(mediaId)) "Module" else "YouTube"
                NerdStats.onSourceStream(mediaId, previousFormat, prevSource)
            } else {
                NerdStats.clearDeclared(mediaId)
            }
            swappingMediaId = mediaId
            val abandoned = item.localConfiguration?.uri
            player.replaceMediaItem(
                player.currentMediaItemIndex,
                item.buildUpon()
                    .setUri(previousUri)
                    // The item being reverted may have declared DASH/HLS for
                    // its upgrade. The previous stream must be sniffed afresh.
                    .setMimeType(null)
                    .build(),
            )
            player.seekTo(player.currentMediaItemIndex, position)
            player.prepare()
            // Whatever the replacement wrote is a prefix of a file nothing will
            // ever finish, under a key the *next* upgrade of this track would
            // key to as well — see [AudioCache.discardRendition]. Off the main
            // thread and behind the same pause a recovery takes, because the
            // source just released still holds the entry for a moment.
            abandoned?.let {
                launch(Dispatchers.IO) {
                    delay(RECOVERY_DELAY_MS)
                    AudioCache.discardRendition(it)
                }
            }
        }
    }

    /** Prevents the normal track-transition engine from claiming our standby decoder. */
    var qualityUpgradeFadeActive = false

    /** Rate limit for listener-requested retries; automatic upgrades do not touch it. */
    private val manualUpgradeThrottle = ManualUpgradeThrottle(MANUAL_UPGRADE_COOLDOWN_MS)

    private val qualityCheckMutex = Mutex()

    /** The background hunt for a better copy of whatever is playing. */
    var upgradeJob: Job? = null

    /** Which track [upgradeJob] is hunting for — see [lookForBetterCopy]. */
    private var upgradeFor: String? = null

    /**
     * Stop a stale search immediately. The quality check stops its own player
     * when playback changes, then shelves the candidate for another attempt.

     */
    fun cancelStaleUpgradeJob() {
        if (QualityUpgrade.isAuditioning(upgradeFor)) return
        upgradeJob?.cancel()
    }

    internal companion object {
        /**
         * How much of a track has to be left for a mid-track quality swap to
         * be worth the break in the audio it costs.
         */
        const val UPGRADE_MIN_REMAINING_MS = 20_000L
        const val SMOOTH_SWAP_RETRY_DELAY_MS = 1_500L
        const val INITIAL_START_LEAD_MS = 150L
        const val START_AHEAD_MS = 900L
        const val MAX_START_ATTEMPTS = 5
        const val START_IN_STEP_BUDGET_MS = 16_000L
        const val START_TOLERANCE_MS = 55L
        const val BLEND_DRIFT_LIMIT_MS = 110L
        val TRANSIENT_SMOOTH_FAILURES = setOf(
            "prepare_timeout", "buffer_timeout", "start_timeout", "align_timeout", "fade_drift", "focus_stall",
        )
        /** Minimum interval between accepted listener-requested quality retries. */
        const val MANUAL_UPGRADE_COOLDOWN_MS = 30_000L
        /** How often to recheck [CrossfadeController.isTransitioning] while an upgrade waits on one. */
        const val UPGRADE_CROSSFADE_POLL_MS = 250L
        /**
         * Longest an upgrade waits on a crossfade before giving up and
         * checking once more, authoritatively, right at the swap point. Well
         * past the longest transition either mode plans — 12s for a manual
         * crossfade, or a Automix's own beat-bounded overlap, plus its arm
         * lead — so this is a guard against something stuck, not a limit
         * expected to bind in the ordinary case.
         */
        const val UPGRADE_CROSSFADE_WAIT_TIMEOUT_MS = 20_000L
        /**
         * How long a transition has to have been over before an upgrade may cut
         * into the track it handed to.
         *
         * Not a second guard on the same thing as
         * [UPGRADE_CROSSFADE_WAIT_TIMEOUT_MS]'s loop, which only keeps the swap
         * out of a blend *in flight*. This is about the moment just after one:
         * the mix resolves, and the music stops a quarter of a second later for
         * a rebuild the listener has no reason to connect to bitrate. Long
         * enough for the new track to have established itself as the thing
         * playing, short enough that an upgrade is not being meaningfully
         * delayed — and it applies only where a transition actually ran, so the
         * ordinary swap, minutes from any blend, is as immediate as it was.
         */
        const val UPGRADE_AFTER_CROSSFADE_MS = 5_000L
        /**
         * How long a replacement gets to report a length before it is
         * disbelieved.
         *
         * This is silence, not patience: the swap has already cut the audio,
         * and the track sits in `STATE_BUFFERING` for the whole of it before
         * the old stream comes back. It was cut from eight seconds to two and
         * a half on the strength of "a replacement that works reports its
         * length in well under a tenth of this" — which was true of what the
         * swap landed on at the time, and is not true of a FLAC. Measured
         * here, an upgrade to a 16-bit Qobuz stream was still buffering its
         * first chunk when the window closed:
         *
         * ```
         *   upgrade reverted: replacement reports -9223372036854775807ms
         *     against 259141ms (state=2, buffered=5002ms)
         * ```
         *
         * — a working FLAC thrown away for being slower to open than a lossy
         * MP4, which is the one thing this feature exists to fetch. The
         * failure the short window was protecting against is caught by state
         * now rather than by the clock (see [watchUpgrade]), so the ceiling
         * only bounds the genuinely stuck case, and can afford to be long
         * enough for a large file over a phone connection.
         */
        const val UPGRADE_PROVE_MS = 10_000L
        const val UPGRADE_PROVE_STEP_MS = 200L
        /**
         * How long an upgrade gets to prove itself before the swap is dropped.
         *
         * Nothing like [UPGRADE_PROVE_MS], and for one reason: that window is
         * silence and this one is music. The audition runs on a player nobody
         * is listening to while the old stream plays through the whole of it,
         * so the only thing a longer ceiling costs is a decoder held open a
         * few seconds more. Generous enough for a cold hi-res FLAC over a
         * phone connection, since a stream slow to open is exactly the one
         * this feature exists to fetch and exactly the one the old
         * cut-then-wait order threw away.
         */
        const val UPGRADE_AUDITION_MS = 25_000L
        /**
         * How far past the listener an upgrade has to be buffered before it is
         * allowed to take over.
         *
         * This is the number that makes the swap inaudible. Everything inside
         * this window is on disk by the time the real player asks for it, so
         * the seam is a decoder init rather than a round trip to a CDN. It has
         * to cover the drift as well: the track keeps playing while the
         * audition buffers, so the swap lands some seconds past where the
         * audition started, and a window shorter than the audition takes would
         * put the swap point back on the network. Twelve seconds is comfortably
         * more than either.
         */
        const val UPGRADE_PREBUFFER_MS = 12_000L
        /** Loaded media bytes an audition needs before its buffered position is believed. */
        const val MIN_PROVEN_LOAD_BYTES = UPGRADE_HEADER_BYTES
        /**
         * Opening fetched after an upgrade so the track stays analysable. Four
         * megabytes is a little over twelve seconds of lossless — the shortest
         * window Automix's head pass accepts — and many times that for a
         * compressed rendition, which simply finishes sooner.
         */
        const val ANALYSIS_HEAD_BYTES = 4L * 1024 * 1024
        /**
         * The pause between releasing the audition player and swapping onto
         * what it cached. Same reason as [RECOVERY_DELAY_MS] — Media3 lets go
         * of a cache entry as the source is released, not as the call returns —
         * and free here, because the old stream is still playing.
         */
        const val AUDITION_RELEASE_MS = 250L
        /**
         * How long the second look waits for the playing track to report its
         * own length before giving up and going on the claimed one.
         *
         * Costs nothing when it isn't needed — a prepared track answers on the
         * first poll — and it runs with the music still playing, so what it
         * spends is patience rather than silence.
         */
        const val DURATION_SETTLE_MS = 8_000L

        /** True while a seamless quality-upgrade volume blend owns `active.volume`. */
        @Volatile var isBlendingVolume: Boolean = false
    }
}
