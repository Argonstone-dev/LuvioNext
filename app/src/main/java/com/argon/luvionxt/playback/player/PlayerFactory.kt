package com.argon.luvionxt.playback.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Timeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.argon.luvionxt.playback.AudioCache
import com.argon.luvionxt.playback.AudioOutputPolicy
import com.argon.luvionxt.playback.BACK_RESTARTS_AFTER_MS
import com.argon.luvionxt.playback.EqualizerProcessor
import com.argon.luvionxt.playback.LoudnessProcessor
import com.argon.luvionxt.playback.PlaybackBufferControl
import com.argon.luvionxt.playback.PlaybackBufferRole
import com.argon.luvionxt.playback.PlaybackMemoryBudget
import com.argon.luvionxt.playback.PlaybackService.Companion.AUDIO_ATTRIBUTES
import com.argon.luvionxt.playback.SpatialAudioProcessor
import com.argon.luvionxt.playback.TransitionFilterProcessor
import com.argon.luvionxt.playback.audio.DspChain
import com.argon.luvionxt.playback.audio.PrecisionAudioSink
import com.argon.luvionxt.playback.audio.SessionDsp
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectAudioSink
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectOutput
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectRoutingSink
import com.argon.luvionxt.playback.output.OutputRouter
import com.argon.luvionxt.playback.render.FfmpegFallbackRenderersFactory
import kotlinx.coroutines.flow.first

/** What [PlayerFactory] needs from the player's owner, on the main thread. */
internal interface PlayerFactoryHost {
        val context: Context
        val memoryBudget: PlaybackMemoryBudget
        val bitPerfectPlayerTokens: MutableMap<ExoPlayer, Any>
        val bufferControls: MutableMap<ExoPlayer, PlaybackBufferControl>
        val outputRouter: OutputRouter
        var measuredOutputSource: Pair<String, Format>?
        val configuredFloatOutput: Boolean
        val mediaSourceFactory: DefaultMediaSourceFactory?
        val dsp: SessionDsp
        fun memoryUnderPressure(): Boolean
}

/**
 * Builds the players: their buffering, their decoders and the audio sink each
 * one plays through, normal or exclusive.
 */
internal class PlayerFactory(host: PlayerFactoryHost) : PlayerFactoryHost by host {

    /**
     * Both players, built identically. Only [ownsSession] differs, and only at
     * construction — it moves at every handoff, see [setSessionOwner].
     *
     * They share the media source factory, so whichever one is arming reads from
     * the same on-disk cache the other is playing out of rather than
     * re-resolving a stream URL for audio that is already local.
     */
    fun buildPlayer(
        stages: SessionDsp.Chain,
        ownsSession: Boolean,
    ): ExoPlayer {
        val playerToken = Any()
        val role = if (ownsSession) PlaybackBufferRole.ACTIVE else PlaybackBufferRole.STANDBY
        val loadControl = playbackLoadControl(role)
        return ExoPlayer.Builder(context)
            .setRenderersFactory(silenceSkippingRenderers(stages.spatial, stages.equalizer, stages.filter, stages.loudness, playerToken))
            .setMediaSourceFactory(requireNotNull(mediaSourceFactory))
            .setLoadControl(loadControl)
            .setAudioAttributes(AUDIO_ATTRIBUTES, /* handleAudioFocus = */ ownsSession)
            // Direct USB and AAudio exclusive feed the DAC from this process.
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setMaxSeekToPreviousPositionMs(BACK_RESTARTS_AFTER_MS)
            .build().also {
                bufferControls[it] = loadControl
                bitPerfectPlayerTokens[it] = playerToken
            }
    }

    /**
     * Renderers whose audio sink only skips silence worth skipping.
     *
     * Media3's stock threshold is 100ms, which eats the breaths, rests and
     * pre-chorus beats *inside* a song — the setting reads as "make the music
     * sound rushed" rather than "trim dead air". A second-long floor leaves
     * musical pauses alone and still collapses the run-in and run-out of a
     * track. Everything else about the chain stays default, so
     * `skipSilenceEnabled` keeps driving it as before.
     */
    private fun silenceSkippingRenderers(
        spatial: SpatialAudioProcessor,
        equalizer: EqualizerProcessor,
        transition: TransitionFilterProcessor,
        loudness: LoudnessProcessor,
        playerToken: Any,
    ) = object : FfmpegFallbackRenderersFactory(context) {
        private var rendererSourceFormat: Format? = null

        override fun onSourceFormat(format: Format) {
            rendererSourceFormat = format
        }

        init {
            // Do not force PCM_FLOAT onto an OEM speaker mixer merely because
            // the preference asks for it. The selected route must advertise
            // the format; otherwise Media3 uses its stable PCM16 path.
            //
            // Which way this cuts is worth stating, because it reads backwards:
            // float is what *preserves* a hi-res source rather than what
            // embellishes it, since it is the only AudioTrack encoding Media3
            // will open that carries a 24-bit sample intact.
            setEnableAudioFloatOutput(configuredFloatOutput)
            // c2.sec.flac.decoder produces one extra 232.2ms timestamp
            // advance per decoded buffer when Media3 requests float PCM.
            // Decode FLAC through the platform software codec on affected Samsung devices.
            setMediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
                val selector = if (mimeType == MimeTypes.AUDIO_FLAC) {
                    MediaCodecSelector.PREFER_SOFTWARE
                } else {
                    MediaCodecSelector.DEFAULT
                }
                val candidates = selector.getDecoderInfos(
                    mimeType,
                    requiresSecureDecoder,
                    requiresTunnelingDecoder,
                )
                if (mimeType == MimeTypes.AUDIO_FLAC) {
                    candidates.filterNot { AudioOutputPolicy.isUnsafeFloatFlacDecoder(it.name) }
                } else {
                    candidates
                }
            }
        }

        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioTrackPlaybackParams: Boolean,
        ): AudioSink {
            val defaultBufferSizeProvider = DefaultAudioTrackBufferSizeProvider.Builder().build()
            val cappedBufferSizeProvider = DefaultAudioSink.AudioTrackBufferSizeProvider {
                minBufferSizeInBytes, encoding, outputMode, pcmFrameSize, sampleRate, bitrate,
                maxAudioTrackPlaybackSpeed ->
                defaultBufferSizeProvider.getBufferSizeInBytes(
                    minBufferSizeInBytes,
                    encoding,
                    outputMode,
                    pcmFrameSize,
                    sampleRate,
                    bitrate,
                    minOf(maxAudioTrackPlaybackSpeed, 2.0),
                )
            }
            val defaultSink = DefaultAudioSink.Builder(context)
                .setAudioTrackBufferSizeProvider(cappedBufferSizeProvider)
                .setEnableFloatOutput(enableFloatOutput)
                // Speed handled by the AudioTrack itself on a float-capable
                // route, rather than by Sonic. `DefaultAudioSink.configure`
                // appends `audioProcessorChain.getAudioProcessors()` — which is
                // where Sonic lives — only on its 16-bit branch; the float
                // branch gets the format converter and nothing else. With the
                // stock flag, changing speed on a float route therefore left
                // the audio playing at 1x while `getMediaDuration` went on
                // scaling, so the position clock drifted away from the sound.
                // AudioTrack's own playback params work on either branch.
                //
                // Silence skipping is in that same dropped chain and has no
                // such escape hatch; the equaliser screen says so, and the
                // equaliser itself is unaffected because it runs upstream in
                // [PrecisionAudioSink], not here.
                .setEnableAudioTrackPlaybackParams(
                    enableAudioTrackPlaybackParams || enableFloatOutput,
                )
                .setAudioProcessorChain(
                    DefaultAudioSink.DefaultAudioProcessorChain(
                        emptyArray<AudioProcessor>(),
                        SilenceSkippingAudioProcessor(
                            MIN_SILENCE_US,
                            SilenceSkippingAudioProcessor.DEFAULT_SILENCE_RETENTION_RATIO,
                            SilenceSkippingAudioProcessor.DEFAULT_MAX_SILENCE_TO_KEEP_DURATION_US,
                            SilenceSkippingAudioProcessor.DEFAULT_MIN_VOLUME_TO_KEEP_PERCENTAGE,
                            SilenceSkippingAudioProcessor.DEFAULT_SILENCE_THRESHOLD_LEVEL,
                        ),
                        SonicAudioProcessor(),
                    ),
                )
                .build()

            // Transition filtering last of the three: widening is a
            // property of the track, and a bass swap that ran before it
            // would have its own low end fed back in by the crossfeed —
            // or, once the equaliser is in the chain, by whatever the
            // listener's low band was set to. The equaliser sits between
            // them for the same reason: it belongs to the listener and
            // the whole session, while the transition filter belongs to
            // one handoff and has to have the last word on it.
            val dspChain = DspChain(spatial, equalizer, transition, loudness)
            val precision = PrecisionAudioSink(
                delegate = defaultSink,
                dspChain = dspChain,
                enableFloatOutput = enableFloatOutput,
                preferredOutputEncodingProvider = { config ->
                    val mediaId = config.mediaPeriodId?.let { id ->
                        val period = config.timeline.getIndexOfPeriod(id.periodUid)
                        if (period == C.INDEX_UNSET) null
                        else config.timeline.getWindow(
                            config.timeline.getPeriod(period, Timeline.Period()).windowIndex, Timeline.Window(),
                        ).mediaItem.mediaId
                    }
                    val source = rendererSourceFormat ?: measuredOutputSource?.takeIf { it.first == mediaId }?.second
                    outputRouter.preferredEncoding(config.format, source, publishTelemetry = transition === dsp.activeFilter)
                },
                // Which of the two sinks the listener can hear, told by the
                // role its transition filter currently holds — [activeFilter]
                // and [spareFilter] trade places at every handoff. Only the
                // audible one writes telemetry, so the idle player's reset
                // cannot publish "not exact" over the playing track's verdict.
                isAudible = { transition === dsp.activeFilter },
            )
            // In front of everything above: a track the bit-perfect output can
            // carry skips the DSP chain and Media3's sink altogether.
            return BitPerfectRoutingSink(
                precision,
                BitPerfectAudioSink(
                    BitPerfectOutput.forContext(context, playerToken),
                    wakeAfter = { delayMs, check ->
                        Looper.myLooper()?.let { Handler(it).postDelayed(check, delayMs) }
                    },
                ),
            )
        }
    }

    /**
     * Buffers as far ahead as a whole track rather than a rolling window.
     *
     * Media3's audio default stops loading at 13 buffer segments — around 830kB,
     * or 40 seconds of a 160kbps stream — and everything past that is fetched
     * only as playback consumes it. Since the data source writes through to
     * [AudioCache], how far ahead the player loads is also how much of the
     * track ends up on disk, and a seek past the buffered part is the one that
     * has to wait on the network.
     *
     * This matters for the track playback *starts* on. Everything after it is
     * on disk in full before it is reached, read ahead while it was still the
     * queued track — a first track has had no such chance.
     *
     * The byte ceiling is what governs; the duration is set past any song so
     * that it never becomes the binding constraint.
     *
     * Two further departures from the defaults, both about how long the
     * listener waits for sound:
     *
     *  - **Back buffer.** Media3 keeps nothing behind the playhead, so a seek
     *    *backwards* drops the buffer and reloads, while a seek forwards lands
     *    in samples already held. Half a minute of history closes that gap for
     *    the seek people actually make — nudging back a few seconds to catch a
     *    lyric — and it is deliberately no longer than that. The byte ceiling
     *    above counts *everything* the player holds, history included, so a
     *    back buffer wide enough to keep a whole track would spend the entire
     *    read-ahead budget on audio already heard: past the ceiling, loading
     *    stops, and since every second played moves a second from the front of
     *    the buffer to the back, the total never falls again and it never
     *    restarts. Read-ahead collapses and the track stalls every couple of
     *    seconds for the rest of its length. Seeking further back than this
     *    window is a disk read anyway, not a network one — [AudioCache] has
     *    written every byte already played.
     *  - **Thresholds to (re)start playback.** The defaults — 2.5s of audio
     *    before starting, 5s before resuming after a rebuffer — are sized for
     *    streaming video over a network that might stall again. Here the bytes
     *    are usually already on disk, so those seconds are spent waiting on a
     *    buffer that fills instantly and are simply dead air after a seek.
     *    Resuming is given more room than starting: a stall means the network
     *    is genuinely struggling, and coming back with a second of audio in
     *    hand only buys the next stall.
     */
    fun playbackLoadControl(role: PlaybackBufferRole): PlaybackBufferControl {
        val checkingQuality = role == PlaybackBufferRole.QUALITY_CHECK
        return PlaybackBufferControl(
            budget = memoryBudget,
            role = role,
            minBufferMs = (memoryBudget.minimumReadAheadUs(role) / 1000).toInt(),
            maxBufferMs = if (checkingQuality) AUDITION_BUFFER_MS else FAR_BUFFER_MS,
            startBufferMs = START_PLAYBACK_MS,
            rebufferMs = if (checkingQuality) START_PLAYBACK_MS else RESUME_PLAYBACK_MS,
            backBufferMs = if (checkingQuality) 0 else memoryBudget.backBufferMs,
            underPressure = ::memoryUnderPressure,
        )
    }

    private companion object {
        /** Shortest gap "skip silence" is allowed to touch. */
        const val MIN_SILENCE_US = 1_000_000L
        /** Outer time ceiling for low-bitrate audio that fits in the byte budget. */
        const val FAR_BUFFER_MS = 15 * 60 * 1000
        /** Enough to cover the decoder's own latency, not seconds of dead air. */
        const val START_PLAYBACK_MS = 500
        /** More room after a stall than at the start — see the load control. */
        const val RESUME_PLAYBACK_MS = 2_000
        /** Time ceiling for proving a quality upgrade on the silent player. */
        const val AUDITION_BUFFER_MS = 40_000
    }
}
