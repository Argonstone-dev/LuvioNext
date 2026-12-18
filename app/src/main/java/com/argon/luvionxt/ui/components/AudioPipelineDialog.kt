package com.argon.luvionxt.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Size
import com.argon.luvionxt.playback.AudioRouting
import com.argon.luvionxt.playback.audio.LosslessOutput
import com.argon.luvionxt.playback.audio.AudioFidelity
import kotlin.math.roundToInt
import android.media.AudioFormat
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.argon.luvionxt.R
import com.argon.luvionxt.data.NerdStats
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.playback.AudioOutputStatus
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectOutput
import com.argon.luvionxt.playback.audio.bitperfect.UsbVolumeMode
import com.argon.luvionxt.playback.dsd.DsdFilter
import com.argon.luvionxt.playback.dsd.DsdFormat
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.isActive
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private val PIPELINE_ICON_TINT = Color.White.copy(alpha = 0.6f)

/**
 * Whether decoded samples are reaching the output unaltered, and what is
 * altering them when they aren't.
 *
 * Worth stating outright rather than leaving to be inferred from the rows
 * above it, because it is the one claim in this dialog a listener might act
 * on, and because the app otherwise breaks bit-exactness whenever the
 * equaliser or spatial audio is switched on without saying so anywhere.
 *
 * There are two independent ways to lose it, and the ordering names the
 * *first* one in the signal chain, which is also the first thing someone
 * would change to get it back:
 *
 * 1. A DSP stage is running. Every one of these is a filter or a gain, and
 *    none of them can run and leave the output bit-exact.
 * 2. The output encoding cannot carry the source — a 24-bit stream on a route
 *    that will not open a float track, or 32-bit integer PCM, which no
 *    AudioTrack route can carry. [outputExact] is the sink's own verdict on
 *    that; see `PrecisionAudioSink.publishOutputExactness`.
 *
 * Exactness here stops at the app and at integer sample values: Android's
 * mixer may still resample what leaves it, and a lossy decoder that happens to
 * emit integer PCM (no encoder priming) is not detected. The exclusive output
 * ([bitPerfect], set under Settings → Bit-perfect output) is the one path where
 * the samples reach the DAC unchanged, and every DSP stage is bypassed there.
 * The verdict below therefore says "integer-exact", not "source lossless".
 */
internal fun directStatusText(
    bitPerfectDriver: String?,
    directPlaybackActual: Boolean,
    directPlaybackRejected: Boolean,
    directPlaybackSupported: Boolean,
): String = when {
    bitPerfectDriver != null -> "Active ($bitPerfectDriver, bypasses mixer)"
    directPlaybackActual -> "Requested (Direct AudioTrack; mixer bypass unverified)"
    directPlaybackRejected -> "Rejected"
    directPlaybackSupported -> "Supported (Framework Mixed)"
    else -> "Not Supported (Mixed Path)"
}

internal fun bitExactVerdict(
    dsd: Boolean,
    bitPerfect: BitPerfectOutput.Status,
    outputExact: Boolean,
    outputExactDetail: String?,
    decodedRateHz: Int?,
    outputRateHz: Int?,
    channelChanged: Boolean,
    loudnessActive: Boolean,
    eqActive: Boolean,
    spatialActive: Boolean,
    bluetooth: Boolean = false,
    bluetoothCodec: String? = null,
): String = when {
    // Not a fault to fix: there is no DSD output path (native DSD or DoP)
    // here, so the PCM conversion is a deviation every DSD track carries,
    // whatever the stages after it do.
    dsd -> "No — DSD converted to PCM"
    bitPerfect.active && bitPerfect.dacLimited ->
        "No — ${bitPerfect.sourceBits}-bit / ${rateText(bitPerfect.sourceRateHz)} converted to " +
            "${bitPerfect.deviceName}'s max"
    // Sample-rate conversion must be reported even when sample precision
    // otherwise survives; bit-exact here means both format dimensions.
    decodedRateHz != null && outputRateHz != null && decodedRateHz != outputRateHz ->
        "No — sample rate converted ${rateText(decodedRateHz)} → ${rateText(outputRateHz)}"
    bitPerfect.active && bitPerfect.selectedVolumeMode == UsbVolumeMode.SOFTWARE && bitPerfect.appliedGain <= 0f ->
        "No — USB software volume muted"
    bitPerfect.active && bitPerfect.exact -> "Yes — exact decoded PCM to ${bitPerfect.deviceName}"
    bitPerfect.active -> "No — transport altered decoded PCM"
    channelChanged -> "No — channel count changed"
    loudnessActive -> "No — loudness normalization"
    eqActive -> "No — equalizer"
    spatialActive -> "No — spatial audio"
    // aptX Lossless is the one bit-exact A2DP codec; calling it a lossy
    // re-encode here would be wrong. LDAC/LHDC pass the addon gate but are lossy.
    bluetooth && bluetoothCodec?.let(LosslessOutput::isBitExactBluetoothCodec) != true ->
        "No — lossy Bluetooth${bluetoothCodec?.let { " ($it)" }.orEmpty()} re-encode"
    // Match BitChord: reports decoded PCM precision at AudioTrack.
    // The negotiated sample rate is also checked above; hardware-level
    // sample capture remains outside the scope of this readout.
    outputExact -> "Yes${outputExactDetail?.let { " ($it)" }.orEmpty()}"
    else -> "No — ${outputExactDetail ?: "converted downstream"}"
}

/**
 * Full audio playback pipeline inspection surface, opened from the "Audio Pipeline"
 * row at the bottom of [com.argon.luvionxt.ui.player.AudioOutputSheet].
 *
 * Displays live, authoritative details for each stage in the audio pipeline:
 * Track Info -> Decoder -> Resampler -> DSP -> Output Device.
 *
 * Same frosted card shape as [LyricsSourcesDialog] and [UpdateAvailableDialog] —
 * header with a title and subtitle, hairline-separated groups, a full-width
 * closing action — fixed to this player's own dark palette rather than the
 * theme-adaptive one those settings dialogs use, since everything else on this
 * screen is drawn in [Color.White] alphas regardless of the app's light/dark theme.
 */
@Composable
fun AudioPipelineDialog(
    hazeState: HazeState,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isPlaying: Boolean = false,
) {
    val nerdStats by NerdStats.current.collectAsStateWithLifecycle()
    val outputStatus by AudioOutputStatus.current.collectAsStateWithLifecycle()
    val bitPerfect by BitPerfectOutput.status.collectAsStateWithLifecycle()

    val eqEnabled by AppSettings.equalizerEnabled.collectAsStateWithLifecycle()
    val eqPreset by AppSettings.equalizerPreset.collectAsStateWithLifecycle()
    val spatialAudio by AppSettings.spatialAudio.collectAsStateWithLifecycle()
    val loudnessNormalization by AppSettings.loudnessNormalization.collectAsStateWithLifecycle()
    val replayGainMode by AppSettings.replayGainMode.collectAsStateWithLifecycle()
    val anyLoudnessEnabled = loudnessNormalization ||
        replayGainMode != com.argon.luvionxt.data.settings.ReplayGainMode.OFF

    val context = LocalContext.current
    val density = LocalDensity.current
    val isReducedMotion = remember(context) {
        try {
            val resolver = context.contentResolver
            val animScale = Settings.Global.getFloat(
                resolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1.0f,
            )
            animScale == 0f
        } catch (_: Exception) {
            false
        }
    }

    val isSignalActive = isPlaying && !isReducedMotion

    val flowAlpha by animateFloatAsState(
        targetValue = if (isSignalActive) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (isSignalActive) 450 else 320,
            easing = if (isSignalActive) LinearOutSlowInEasing else FastOutLinearInEasing,
        ),
        label = "pipelineFlowAlpha",
    )

    var pulseProgress by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isSignalActive) {
        if (!isSignalActive) {
            pulseProgress = 0f
            return@LaunchedEffect
        }
        pulseProgress = 0f
        val anim = Animatable(0f)
        while (isActive) {
            anim.snapTo(0f)
            anim.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 2400,
                    easing = LinearEasing,
                ),
            ) {
                pulseProgress = value
            }
        }
    }

    var columnCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val stageCenters = remember { mutableStateMapOf<Int, Offset>() }
    val interactionRadiusPx = with(density) { 24.dp.toPx() }

    val stageActivation: (Int) -> Float = { idx ->
        calculateStageActivation(idx, pulseProgress, flowAlpha, stageCenters, interactionRadiusPx)
    }
    val onStageIconPositioned: (Int, Offset) -> Unit = { idx, center ->
        // Reported on every layout pass; only a real move should redraw.
        if (stageCenters[idx] != center) stageCenters[idx] = center
    }

    AudioPopupCard(
        hazeState = hazeState,
        title = stringResource(R.string.audio_pipeline),
        subtitle = stringResource(R.string.audio_pipeline_subtitle),
        doneLabel = stringResource(R.string.done),
        onDismiss = onDismiss,
        modifier = modifier,
    ) {
        // The signal flow redraws every frame while playing. On its own
        // layer, each frame re-records just these lines rather than every
        // stage row and the frosted card they sit on.
        Spacer(
            Modifier
                .matchParentSize()
                .graphicsLayer {}
                .drawBehind {
                    drawSignalFlow(stageCenters, flowAlpha, pulseProgress, interactionRadiusPx)
                },
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { columnCoordinates = it },
        ) {
            // 1. Track Info Stage
            val sourceName = nerdStats?.sourceName ?: "—"
            // DSD is the one source whose own rate is not the rate the
            // rest of the pipeline runs at: DsdExtractor hands the
            // renderer 176.4 kHz PCM, so every stage after this one has
            // to be told that rate instead of the DSD bit rate.
            val dsdRateHz = nerdStats?.takeIf { it.mimeType?.startsWith("audio/dsd") == true }?.sampleRateHz
            val pcmRateHz = if (dsdRateHz != null) DsdFormat.PCM_RATE else nerdStats?.sampleRateHz
            val codec = NerdStats.codecLabel(nerdStats?.mimeType) ?: nerdStats?.mimeType ?: "—"
            val format = nerdStats?.container?.let { "$codec ($it)" } ?: codec
            // A lossy codec has no bit depth of its own; the decoder's PCM
            // depth is not the source's, so it is only shown for lossless.
            val bitDepth = if (nerdStats?.isLossless == true) {
                nerdStats?.bitDepth?.let { "$it-bit" }
                    ?: nerdStats?.claimed?.bitDepth?.let { "$it-bit" }
                    ?: "—"
            } else {
                "—"
            }
            val sampleRate = nerdStats?.sampleRateHz?.let(::rateText)
                ?: nerdStats?.claimed?.sampleRateHz?.let(::rateText)
                ?: "—"
            val bitrate = nerdStats?.bitrateKbps?.let { "$it kbps" } ?: "—"
            val pcmDataRate = nerdStats?.pcmDataRateKbps?.let { "$it kbps" } ?: "—"
            val channels = when (nerdStats?.channels) {
                1 -> stringResource(R.string.mono)
                2 -> stringResource(R.string.stereo)
                null -> "—"
                else -> "${nerdStats?.channels} (Surround)"
            }

            // Fidelity is a diagnostic score for the active output path, not a
            // measurement of the source recording's sound quality.
            val audioTrackMatchesSource = nerdStats?.mediaId?.let { it == outputStatus.audioTrackMediaId } == true
            val comparableAudioTrackRate = outputStatus.actualSampleRateHz.takeIf { audioTrackMatchesSource }
            val verifiedUsb = bitPerfect.dacOutputVerified || bitPerfect.androidMixerOutputVerified
            val verifiedDedicated = verifiedUsb || bitPerfect.exclusiveOutputVerified
            val fidelity = AudioFidelity.assess(
                AudioFidelity.Inputs(
                    routeKind = if (verifiedUsb) AudioRouting.Kind.USB else outputStatus.routeKind,
                    usbOpening = bitPerfect.openingUsb,
                    selectedVolumeMode = bitPerfect.selectedVolumeMode,
                    appliedGain = bitPerfect.appliedGain,
                    // This driver owns the audio stream when active. Its telemetry,
                    // not the old AudioTrack snapshot, describes the DAC endpoint.
                    verifiedTransportActive = verifiedDedicated,
                    verifiedTransportExact = bitPerfect.active && bitPerfect.exact,
                    transportDescription = bitPerfect.driver,
                    dacLimited = bitPerfect.active && bitPerfect.dacLimited,
                    sourceBits = bitPerfect.sourceBits.takeIf { bitPerfect.active && it > 0 },
                    outputBits = bitPerfect.validOutputBits.takeIf { verifiedDedicated && it > 0 },
                    outputExact = !bitPerfect.active && outputStatus.outputExact,
                    // reset() clears the exactness detail while a new decoder/sink
                    // is being configured. Unknown is not proof of PCM loss.
                    outputExactKnown = !bitPerfect.active && audioTrackMatchesSource &&
                        outputStatus.outputExactDetail != null,
                    dspAvailable = outputStatus.dspAvailable,
                    // BitPerfectAudioSink routes decoded PCM around PrecisionAudioSink's
                    // processing chain, including on a DAC-limited converted stream.
                    dspBypassed = bitPerfect.active,
                    loudnessActive = anyLoudnessEnabled && outputStatus.loudnessGainDb != null,
                    equalizerActive = eqEnabled,
                    spatialActive = spatialAudio,
                    dsd = dsdRateHz != null,
                    sourceRateHz = if (bitPerfect.active) bitPerfect.sourceRateHz else pcmRateHz,
                    outputRateHz = if (bitPerfect.active) bitPerfect.sampleRateHz else comparableAudioTrackRate,
                ),
            )
            FidelitySummary(fidelity)

            PipelineRule()
            PipelineSection(
                stageIndex = 0,
                icon = Icons.AutoMirrored.Rounded.InsertDriveFile,
                title = stringResource(R.string.pipeline_track_info),
                columnCoordinates = columnCoordinates,
                stageActivationProvider = stageActivation,
                onStageIconPositioned = onStageIconPositioned,
            ) {
                PipelineRow(stringResource(R.string.pipeline_source), sourceName)
                PipelineRow(stringResource(R.string.pipeline_format), format)
                PipelineRow(stringResource(R.string.pipeline_bit_depth), bitDepth)
                PipelineRow(stringResource(R.string.pipeline_sample_rate), sampleRate)
                PipelineRow(stringResource(R.string.pipeline_bitrate), bitrate)
                PipelineRow(stringResource(R.string.pipeline_pcm_data_rate), pcmDataRate)
                PipelineRow(stringResource(R.string.pipeline_channels), channels)
            }

            // 2. Decoder Stage
            val decoderName = if (dsdRateHz != null) {
                "DSD to PCM (native FIR decimator)"
            } else {
                outputStatus.decoderName ?: "—"
            }

            PipelineRule()
            PipelineSection(
                stageIndex = 1,
                icon = Icons.Rounded.Memory,
                title = stringResource(R.string.pipeline_decoder),
                columnCoordinates = columnCoordinates,
                stageActivationProvider = stageActivation,
                onStageIconPositioned = onStageIconPositioned,
            ) {
                PipelineRow(stringResource(R.string.pipeline_decoder_name), decoderName)
                outputStatus.decoderOutputEncoding?.let {
                    val withRate = if (dsdRateHz != null) "$it / ${rateText(DsdFormat.PCM_RATE)}" else it
                    PipelineRow(stringResource(R.string.pipeline_format), withRate)
                }
            }

            // 3. Resampler Stage
            // For DSD this is the decimation DsdExtractor did: the one
            // step that actually changes the rate, so it is described
            // as what it is rather than as a resample, and its output
            // side is the PCM it produced, not the DSD rate.
            val inRate = dsdRateHz ?: if (bitPerfect.active) bitPerfect.sourceRateHz else nerdStats?.sampleRateHz
            val outRate = when {
                dsdRateHz != null -> DsdFormat.PCM_RATE
                bitPerfect.active -> bitPerfect.sampleRateHz
                else -> comparableAudioTrackRate
            }
            val isPassthrough = inRate != null && outRate != null && inRate == outRate
            val ioRateText = if (inRate != null && outRate != null) {
                "${rateText(inRate)} → ${rateText(outRate)}"
            } else if (inRate != null) {
                "${rateText(inRate)} → —"
            } else if (outRate != null) {
                "— → ${rateText(outRate)}"
            } else {
                "—"
            }
            val resamplerType = when {
                dsdRateHz != null ->
                    "FIR decimation ×${dsdRateHz / DsdFormat.PCM_RATE}, ${DsdFormat.tapsFor(dsdRateHz)} taps"
                inRate == null || outRate == null -> "—"
                isPassthrough -> "None"
                else -> "Resampler"
            }
            val cutoffText = if (dsdRateHz != null) rateText(DsdFilter.CUTOFF_HZ) else "—"
            val qualityText = when {
                dsdRateHz != null -> "DSD to PCM, full band below the cutoff"
                inRate == null || outRate == null -> "—"
                isPassthrough -> "Passthrough"
                else -> "Resampled"
            }

            PipelineRule()
            PipelineSection(
                stageIndex = 2,
                icon = Icons.Rounded.Tune,
                title = if (dsdRateHz != null) "DSD to PCM" else stringResource(R.string.pipeline_resampler),
                columnCoordinates = columnCoordinates,
                stageActivationProvider = stageActivation,
                onStageIconPositioned = onStageIconPositioned,
            ) {
                PipelineRow(stringResource(R.string.pipeline_io_rate), ioRateText)
                PipelineRow(stringResource(R.string.pipeline_type), resamplerType)
                PipelineRow(stringResource(R.string.pipeline_cutoff), cutoffText)
                PipelineRow(stringResource(R.string.pipeline_quality), qualityText)
            }

            // 4. DSP Stage
            val pcmFormat = outputStatus.dspFormat
            val dspRate = comparableAudioTrackRate ?: pcmRateHz
            val dspRateText = dspRate?.let(::rateText) ?: "—"
            val eqPresetText = if (eqEnabled) {
                eqPreset.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
            } else {
                "Flat"
            }
            val stereoExpandText = if (spatialAudio) "250%" else "100%"
            val buffersText = outputStatus.bufferSize?.let { size ->
                val rate = comparableAudioTrackRate
                val bytesPerSample = when (outputStatus.actualEncoding) {
                    AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_32BIT -> 4
                    AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
                    else -> 2
                }
                val channelCount = nerdStats?.channels ?: 2
                val bytesPerFrame = bytesPerSample * channelCount
                val frames = if (bytesPerFrame > 0) size / bytesPerFrame else 0
                if (rate != null && rate > 0 && frames > 0) {
                    val ms = (frames * 1000L) / rate
                    "2x (${ms}ms, $frames frames)"
                } else {
                    "—"
                }
            } ?: "—"

            // Loudness reads before the rest of the DSP stage because
            // that is the order the samples meet them in — see
            // [DspChain] on why the level correction goes first.
            val loudnessGainText = when {
                !anyLoudnessEnabled -> stringResource(R.string.off)
                outputStatus.loudnessGainDb == null -> "—"
                else -> stringResource(
                    R.string.loudness_gain_db,
                    "%+.1f".format(Locale.ROOT, outputStatus.loudnessGainDb),
                )
            }
            val loudnessMeasuredText = outputStatus.loudnessLufs?.let {
                stringResource(R.string.loudness_lufs, "%+.1f".format(Locale.ROOT, it))
            } ?: "—"

            PipelineRule()
            PipelineSection(
                stageIndex = 3,
                icon = Icons.Rounded.GraphicEq,
                title = stringResource(R.string.pipeline_dsp),
                columnCoordinates = columnCoordinates,
                stageActivationProvider = stageActivation,
                onStageIconPositioned = onStageIconPositioned,
            ) {
                PipelineRow(stringResource(R.string.pipeline_pcm_format), if (bitPerfect.active) "Bypassed" else pcmFormat)
                PipelineRow(stringResource(R.string.pipeline_sample_rate), if (bitPerfect.active) rateText(bitPerfect.sampleRateHz) else dspRateText)
                if (bitPerfect.active) {
                    PipelineRow("Processing", "Bypassed")
                } else {
                    PipelineRow(stringResource(R.string.pipeline_loudness_gain), loudnessGainText)
                    PipelineRow(stringResource(R.string.pipeline_loudness_measured), loudnessMeasuredText)
                    PipelineRow(stringResource(R.string.pipeline_eq_preset), eqPresetText)
                    PipelineRow(stringResource(R.string.pipeline_stereo_expand), stereoExpandText)
                    PipelineRow(stringResource(R.string.pipeline_buffers), buffersText)
                }
                PipelineRow(
                    stringResource(R.string.pipeline_output_api),
                    if (bitPerfect.active) bitPerfect.driver ?: "Dedicated output"
                    else "AudioTrack",
                )
                // The verdict, rather than the settings. Names whichever
                // stage is altering samples — or, when none is, whether
                // the route can carry the decoder's own encoding —
                // instead of leaving the reader to infer it from four
                // rows above.
                val channelChanged = outputStatus.actualChannelCount?.let { count ->
                    nerdStats?.channels?.let { it != count }
                } == true
                val hasAudioTrackEvidence = !bitPerfect.active && audioTrackMatchesSource &&
                    outputStatus.actualEncoding != null && outputStatus.actualSampleRateHz != null &&
                    outputStatus.outputExactDetail != null
                val verifiedDedicated = bitPerfect.dacOutputVerified ||
                    bitPerfect.exclusiveOutputVerified ||
                    bitPerfect.androidMixerOutputVerified
                if (verifiedDedicated || hasAudioTrackEvidence) {
                    PipelineRow(
                        if (verifiedDedicated) "Bit-exact to DAC" else "Bit-exact to AudioTrack",
                        bitExactVerdict(
                            dsd = dsdRateHz != null,
                            bitPerfect = bitPerfect,
                            outputExact = outputStatus.outputExact,
                            outputExactDetail = outputStatus.outputExactDetail,
                            decodedRateHz = if (bitPerfect.active) bitPerfect.sourceRateHz else pcmRateHz,
                            outputRateHz = if (bitPerfect.active) bitPerfect.sampleRateHz else comparableAudioTrackRate,
                            channelChanged = channelChanged,
                            loudnessActive = anyLoudnessEnabled && outputStatus.loudnessGainDb != null,
                            eqActive = eqEnabled,
                            spatialActive = spatialAudio,
                            bluetooth = outputStatus.routeKind == AudioRouting.Kind.BLUETOOTH,
                            bluetoothCodec = outputStatus.bluetoothTelemetry?.takeIf { it.hasNamedCodec }?.codecName,
                        ),
                    )
                }
            }

            // 5. Output Device Stage
            val deviceName = outputStatus.deviceName.ifBlank { "System default" }
            val audioTrackEncoding = when (outputStatus.actualEncoding.takeIf { audioTrackMatchesSource }) {
                AudioFormat.ENCODING_PCM_FLOAT -> "Float32"
                AudioFormat.ENCODING_PCM_24BIT_PACKED -> "PCM24"
                AudioFormat.ENCODING_PCM_32BIT -> "PCM32"
                AudioFormat.ENCODING_PCM_16BIT -> "PCM16"
                else -> null
            }
            val audioTrackRate = comparableAudioTrackRate
            val appChannels = when (outputStatus.actualChannelCount) {
                1 -> stringResource(R.string.mono)
                2 -> stringResource(R.string.stereo)
                null -> null
                else -> "${outputStatus.actualChannelCount} ch"
            }
            val audioTrackText = when {
                audioTrackEncoding != null && audioTrackRate != null ->
                    listOfNotNull(audioTrackEncoding, rateText(audioTrackRate), appChannels).joinToString(" / ")
                audioTrackEncoding != null -> audioTrackEncoding
                audioTrackRate != null -> rateText(audioTrackRate)
                else -> "—"
            }

            PipelineRule()
            PipelineSection(
                stageIndex = 4,
                icon = Icons.AutoMirrored.Rounded.VolumeUp,
                title = stringResource(R.string.pipeline_output_device),
                columnCoordinates = columnCoordinates,
                stageActivationProvider = stageActivation,
                onStageIconPositioned = onStageIconPositioned,
            ) {
                val verifiedDedicated = bitPerfect.dacOutputVerified ||
                    bitPerfect.exclusiveOutputVerified ||
                    bitPerfect.androidMixerOutputVerified
                val verifiedUsb = bitPerfect.dacOutputVerified || bitPerfect.androidMixerOutputVerified
                val routeLabel = if (verifiedUsb) {
                    "USB"
                } else {
                    when (outputStatus.routeKind) {
                        com.argon.luvionxt.playback.AudioRouting.Kind.USB -> "USB"
                        com.argon.luvionxt.playback.AudioRouting.Kind.WIRED -> "Wired"
                        com.argon.luvionxt.playback.AudioRouting.Kind.BLUETOOTH -> "Bluetooth"
                        com.argon.luvionxt.playback.AudioRouting.Kind.HDMI -> "HDMI"
                        com.argon.luvionxt.playback.AudioRouting.Kind.PHONE -> "Phone Speaker"
                        com.argon.luvionxt.playback.AudioRouting.Kind.OTHER -> "Audio Output"
                    }
                }
                PipelineRow(stringResource(R.string.pipeline_device_name), bitPerfect.deviceName ?: deviceName)
                PipelineRow("Route", routeLabel)
                if (verifiedDedicated) {
                    PipelineRow(
                        "Transport",
                        bitPerfect.driver ?: when {
                            bitPerfect.dacOutputVerified -> "Direct USB"
                            bitPerfect.androidMixerOutputVerified -> "Android 14+ USB"
                            else -> "Direct Hi-Res PCM"
                        },
                    )
                    val volume = when (bitPerfect.selectedVolumeMode) {
                        UsbVolumeMode.HARDWARE -> "DAC hardware"
                        UsbVolumeMode.SOFTWARE -> "Software (${(bitPerfect.appliedGain * 100).toInt()}%)"
                        UsbVolumeMode.FIXED -> "Fixed"
                        null -> null
                    }
                    if (volume != null) PipelineRow("USB volume", volume)
                    val channelText = when (bitPerfect.channelCount) {
                        1 -> stringResource(R.string.mono)
                        2 -> stringResource(R.string.stereo)
                        else -> "${bitPerfect.channelCount} ch"
                    }
                    PipelineRow("Decoded PCM", "${bitPerfect.sourceBits}-bit / ${rateText(bitPerfect.sourceRateHz)} / $channelText")
                    val precision = when {
                        bitPerfect.validOutputBits < bitPerfect.sourceBits ->
                            "${bitPerfect.validOutputBits}-bit precision in ${bitPerfect.outputBits}-bit PCM"
                        bitPerfect.sourceBits < bitPerfect.outputBits && bitPerfect.exact ->
                            "${bitPerfect.sourceBits}-bit samples in ${bitPerfect.outputBits}-bit PCM"
                        else -> "${bitPerfect.outputBits}-bit PCM"
                    }
                    PipelineRow("Active DAC output", "$precision / ${rateText(bitPerfect.sampleRateHz)} / $channelText")
                    val changes = buildList {
                        if (bitPerfect.sourceRateHz != bitPerfect.sampleRateHz) {
                            add("Resampled ${rateText(bitPerfect.sourceRateHz)} → ${rateText(bitPerfect.sampleRateHz)}")
                        }
                        if (bitPerfect.sourceBits > bitPerfect.validOutputBits) {
                            add("Reduced ${bitPerfect.sourceBits} → ${bitPerfect.validOutputBits} bit")
                        }
                        if (isEmpty() && !bitPerfect.exact) {
                            add(
                                if (verifiedUsb) "PCM samples changed in the USB output path"
                                else "PCM samples changed in the output path",
                            )
                        }
                    }
                    if (changes.isNotEmpty()) PipelineRow("Changes", changes.joinToString(" · "))
                } else if (!bitPerfect.active && audioTrackEncoding != null && audioTrackRate != null) {
                    PipelineRow("AudioTrack", audioTrackText)
                }
                if (bitPerfect.fallbackReason == BitPerfectOutput.NO_ANDROID_MIXER_PROFILE) {
                    PipelineRow(stringResource(R.string.pipeline_usb_mode), stringResource(R.string.usb_standard_android))
                } else if (bitPerfect.fallbackReason == BitPerfectOutput.ANDROID_MIXER_FORMAT_MISMATCH) {
                    PipelineRow(stringResource(R.string.pipeline_usb_mode), stringResource(R.string.bit_perfect_usb_format_mismatch))
                } else if (bitPerfect.fallbackReason == BitPerfectOutput.ANDROID_MIXER_REJECTED) {
                    PipelineRow(stringResource(R.string.pipeline_usb_mode), stringResource(R.string.bit_perfect_usb_request_failed))
                }

                outputStatus.usbEndpointFormat?.let {
                    PipelineRow("USB Device Capability", formatUsbCapability(it))
                    PipelineNote("Reported by Android for the connected USB device. This describes device capabilities and may differ from the active playback format.")
                }

                if (outputStatus.routeKind == com.argon.luvionxt.playback.AudioRouting.Kind.BLUETOOTH) {
                    val bt = outputStatus.bluetoothTelemetry
                    outputStatus.bluetoothProfile?.let { PipelineRow("Bluetooth", it) }
                    if (bt != null && bt.isConnected) {
                        PipelineRow("Codec", if (bt.hasNamedCodec) bt.codecName else "System Managed")
                        bt.bitDepth?.let { PipelineRow("Codec Bits", "$it-bit") }
                        bt.sampleRateHz?.let { PipelineRow("Codec Sample Rate", rateText(it)) }
                        PipelineRow("Codec Bitrate", bt.bitrateLabel)
                        bt.mode?.let { PipelineRow("Codec Mode", it) }
                    } else {
                        PipelineRow("Codec", "System Managed")
                    }
                }

                if (!bitPerfect.active && outputStatus.floatFallback && audioTrackEncoding == "PCM16") {
                    PipelineRow("Output precision", "32-bit float requested · 16-bit PCM active")
                }
            }
        }
    }
}

/** The signal bus, the travelling pulse and the node rings behind the five stage icons. */
private fun DrawScope.drawSignalFlow(
    stageCenters: Map<Int, Offset>,
    flowAlpha: Float,
    pulseProgress: Float,
    interactionRadiusPx: Float,
) {
    if (stageCenters.size < 5) return

    val p0 = stageCenters[0] ?: return
    val p1 = stageCenters[1] ?: return
    val p2 = stageCenters[2] ?: return
    val p3 = stageCenters[3] ?: return
    val p4 = stageCenters[4] ?: return

    val xCenter = p0.x
    val y0 = p0.y
    val y4 = p4.y
    val totalHeight = y4 - y0
    if (totalHeight <= 0f) return

    val currentFlowAlpha = flowAlpha
    val currentProgress = pulseProgress
    val stagePoints = listOf(p0, p1, p2, p3, p4)
    val nodeRadius = 11.5.dp.toPx()

    // 1. Static Node-to-Node Signal Bus Segments (~2.dp, butt caps at node rims)
    val busAlpha = if (currentFlowAlpha > 0f) 0.22f + 0.06f * currentFlowAlpha else 0.18f
    val busStroke = 2.dp.toPx()

    for (i in 0 until stagePoints.size - 1) {
        val yStart = stagePoints[i].y + nodeRadius
        val yEnd = stagePoints[i + 1].y - nodeRadius
        if (yEnd > yStart) {
            drawLine(
                color = Color.White.copy(alpha = busAlpha),
                start = Offset(xCenter, yStart),
                end = Offset(xCenter, yEnd),
                strokeWidth = busStroke,
                cap = StrokeCap.Butt,
            )

            // Subtle ambient under-glow along the bus when powered
            if (currentFlowAlpha > 0f) {
                drawLine(
                    color = Color.White.copy(alpha = 0.05f * currentFlowAlpha),
                    start = Offset(xCenter, yStart),
                    end = Offset(xCenter, yEnd),
                    strokeWidth = 4.5.dp.toPx(),
                    cap = StrokeCap.Butt,
                )
            }
        }
    }

    // 2. Dynamic Travelling Signal Pulse along Segments (When Playing)
    if (currentFlowAlpha > 0f && currentProgress <= 0.95f) {
        val pulseVisibility = if (currentProgress <= 0.85f) {
            1f
        } else {
            (1f - (currentProgress - 0.85f) / 0.10f).coerceIn(0f, 1f)
        } * currentFlowAlpha

        if (pulseVisibility > 0.01f) {
            val s = (currentProgress / 0.85f).coerceIn(0f, 1f)
            val yPulse = y0 + s * totalHeight

            val tailLength = 38.dp.toPx()
            val leadLength = 8.dp.toPx()

            for (i in 0 until stagePoints.size - 1) {
                val yStart = stagePoints[i].y + nodeRadius
                val yEnd = stagePoints[i + 1].y - nodeRadius
                if (yEnd <= yStart) continue

                val pStart = max(yStart, yPulse - tailLength)
                val pEnd = min(yEnd, yPulse + leadLength)

                if (pEnd > pStart) {
                    // A. Soft Halo Line along Segment
                    val haloBrush = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Transparent,
                            0.60f to Color.White.copy(alpha = 0.14f * pulseVisibility),
                            0.88f to Color.White.copy(alpha = 0.28f * pulseVisibility),
                            1.0f to Color.Transparent,
                        ),
                        startY = yPulse - tailLength,
                        endY = yPulse + leadLength,
                    )
                    drawLine(
                        brush = haloBrush,
                        start = Offset(xCenter, pStart),
                        end = Offset(xCenter, pEnd),
                        strokeWidth = 6.dp.toPx(),
                        cap = StrokeCap.Butt,
                    )

                    // B. Brilliant Core Energy Line along Segment
                    val coreBrush = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Transparent,
                            0.50f to Color.White.copy(alpha = 0.45f * pulseVisibility),
                            0.86f to Color.White.copy(alpha = 0.98f * pulseVisibility),
                            1.0f to Color.Transparent,
                        ),
                        startY = yPulse - tailLength,
                        endY = yPulse + leadLength,
                    )
                    drawLine(
                        brush = coreBrush,
                        start = Offset(xCenter, pStart),
                        end = Offset(xCenter, pEnd),
                        strokeWidth = 2.25.dp.toPx(),
                        cap = StrokeCap.Butt,
                    )

                    // C. Leading Micro-Photon Pip (when pulse head is on this segment)
                    if (yPulse in yStart..yEnd) {
                        val headCenter = Offset(xCenter, yPulse)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.35f * pulseVisibility),
                                    Color.Transparent,
                                ),
                                center = headCenter,
                                radius = 7.dp.toPx(),
                            ),
                            radius = 7.dp.toPx(),
                            center = headCenter,
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.98f * pulseVisibility),
                            radius = 1.75.dp.toPx(),
                            center = headCenter,
                        )
                    }
                }
            }
        }
    }

    // 3. Precision Node Anchors & White Outline Glow at Each Stage
    for (i in stagePoints.indices) {
        val stageCenter = Offset(xCenter, stagePoints[i].y)
        val act = calculateStageActivation(i, currentProgress, currentFlowAlpha, stageCenters, interactionRadiusPx)

        // A. Dark Backing Base (Seamless with card, guarantees zero bleed into icon interior)
        drawCircle(
            color = Color(0xFF131315),
            radius = nodeRadius,
            center = stageCenter,
        )

        // B. Subtle White Ambient Halo (Restrained when idle, blooms gently when active)
        val haloAlpha = 0.10f + 0.24f * act * currentFlowAlpha
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = haloAlpha * 0.40f),
                    0.45f to Color.White.copy(alpha = haloAlpha),
                    1.0f to Color.Transparent,
                ),
                center = stageCenter,
                radius = nodeRadius + 5.dp.toPx(),
            ),
            radius = nodeRadius + 5.dp.toPx(),
            center = stageCenter,
        )

        // C. Active Outer Luminous Flare Ring (When pulse arrives)
        if (currentFlowAlpha > 0f && act > 0.02f) {
            drawCircle(
                color = Color.White.copy(alpha = 0.20f * act * currentFlowAlpha),
                radius = nodeRadius + 1.2.dp.toPx(),
                center = stageCenter,
                style = Stroke(width = 2.dp.toPx()),
            )
        }

        // D. Precision White Outline Micro-Ring (Crisp hardware boundary)
        val ringAlpha = (0.35f + 0.55f * act * currentFlowAlpha).coerceIn(0f, 1f)
        drawCircle(
            color = Color.White.copy(alpha = ringAlpha),
            radius = nodeRadius,
            center = stageCenter,
            style = Stroke(width = 1.dp.toPx()),
        )

        // E. High-Luminance Core Edge (When peak active)
        if (currentFlowAlpha > 0f && act > 0.05f) {
            drawCircle(
                color = Color.White.copy(alpha = 0.60f * act * currentFlowAlpha),
                radius = nodeRadius,
                center = stageCenter,
                style = Stroke(width = 1.5.dp.toPx()),
            )
        }
    }
}

private fun calculateStageActivation(
    stageIndex: Int,
    progress: Float,
    flowAlpha: Float,
    stageCenters: Map<Int, Offset>,
    interactionRadiusPx: Float,
): Float {
    if (flowAlpha <= 0.001f || stageCenters.size < 5) return 0f
    val p0 = stageCenters[0] ?: return 0f
    val p4 = stageCenters[4] ?: return 0f
    val totalHeight = p4.y - p0.y
    if (totalHeight <= 0f) return 0f

    val targetY = stageCenters[stageIndex]?.y ?: return 0f

    val yPulse = if (progress <= 0.85f) {
        val s = (progress / 0.85f).coerceIn(0f, 1f)
        p0.y + s * totalHeight
    } else {
        p4.y
    }

    val dy = abs(yPulse - targetY)
    if (dy > interactionRadiusPx) return 0f

    val p = 1f - (dy / interactionRadiusPx)
    val raw = (0.5f - 0.5f * kotlin.math.cos(p * Math.PI.toFloat())).coerceIn(0f, 1f)

    val absorption = if (stageIndex == 4 && progress > 0.85f) {
        if (progress >= 0.95f) 0f else 1f - ((progress - 0.85f) / 0.10f)
    } else 1f

    return (raw * absorption * flowAlpha).coerceIn(0f, 1f)
}

// Fidelity card adapted from Auris by OreoMuncher45 (GPL-3.0).
/** The one number, and the arithmetic behind it. */
@Composable
private fun FidelitySummary(assessment: AudioFidelity.Assessment) {
    val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val badgeColor = when {
        assessment.verification == AudioFidelity.Verification.VERIFIED -> Color(0xFF84D9AE)
        assessment.outputLabel == "Bluetooth Wireless" -> Color(0xFF9DB4FF)
        assessment.verification == AudioFidelity.Verification.MODIFIED -> Color(0xFFFFB86B)
        assessment.outputLabel.startsWith("High-Precision") || assessment.outputLabel == "Direct Output" ||
            assessment.outputLabel == AudioFidelity.LABEL_DIRECT_USB ||
            assessment.outputLabel == AudioFidelity.LABEL_USB_AUDIO ->
            Color(0xFF74C7FF)
        else -> Color.White.copy(alpha = 0.78f)
    }
    val accent = when {
        assessment.verification == AudioFidelity.Verification.VERIFIED -> Color(0xFF84D9AE)
        assessment.outputLabel == "Bluetooth Wireless" -> Color(0xFF9DB4FF)
        assessment.verification == AudioFidelity.Verification.MODIFIED -> Color(0xFFFFB86B)
        assessment.outputLabel.startsWith("High-Precision") || assessment.outputLabel == "Direct Output" ||
            assessment.outputLabel == AudioFidelity.LABEL_DIRECT_USB ||
            assessment.outputLabel == AudioFidelity.LABEL_USB_AUDIO ->
            Color(0xFF74C7FF)
        else -> Color.White
    }
    val animatedTarget by animateFloatAsState(
        targetValue = assessment.score.toFloat(),
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "fidelityScore",
    )
    val animatedScore = if (reduceAnimation) assessment.score.toFloat() else animatedTarget

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 2.dp)
            .background(Color.White.copy(alpha = 0.05f), RoundedCornerShape(18.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.size(78.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.matchParentSize()) {
                    val stroke = 5.dp.toPx()
                    val inset = stroke / 2f
                    val arcSize = Size(size.width - stroke, size.height - stroke)
                    val topLeft = Offset(inset, inset)
                    drawArc(
                        color = Color.White.copy(alpha = 0.12f),
                        startAngle = 135f,
                        sweepAngle = 270f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                    val sweep = 270f * (animatedScore / 100f).coerceIn(0f, 1f)
                    if (sweep > 0f) {
                        drawArc(
                            color = accent.copy(alpha = 0.14f),
                            startAngle = 135f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = stroke * 2.4f, cap = StrokeCap.Round),
                        )
                        drawArc(
                            color = accent.copy(alpha = 0.92f),
                            startAngle = 135f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = stroke, cap = StrokeCap.Round),
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = animatedScore.roundToInt().toString(),
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontSize = 26.sp,
                            fontWeight = FontWeight.W700,
                        ),
                        color = accent,
                    )
                    Text(
                        text = "/ 100",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = Color.White.copy(alpha = 0.45f),
                    )
                }
            }

            Spacer(Modifier.width(16.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    text = "FIDELITY",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.4.sp,
                    ),
                    color = Color.White.copy(alpha = 0.5f),
                )
                Text(
                    text = assessment.grade,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = Color.White,
                    modifier = Modifier.padding(top = 1.dp),
                )
                Box(
                    modifier = Modifier
                        .padding(top = 5.dp)
                        .background(badgeColor.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                        .border(0.5.dp, badgeColor.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = assessment.outputLabel,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                        color = badgeColor,
                    )
                }

            }
        }

        if (assessment.activeEffects.isNotEmpty()) {
            Text(
                text = assessment.activeEffects.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                color = Color.White.copy(alpha = 0.58f),
                modifier = Modifier.padding(top = 10.dp),
            )
        }

        val shown = assessment.deductions.sortedByDescending { it.points }.take(3)
        if (shown.isEmpty()) {
            Text(
                text = when (assessment.verification) {
                    AudioFidelity.Verification.VERIFIED -> "Exact audio sent to DAC"
                    AudioFidelity.Verification.UNVERIFIED ->
                        if (assessment.grade == AudioFidelity.GRADE_ORIGINAL) assessment.verificationDetail
                        else "Checking output…"
                    AudioFidelity.Verification.MODIFIED -> "Audio adjusted"
                },
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                color = Color.White.copy(alpha = 0.68f),
                modifier = Modifier.padding(top = 8.dp),
            )
        } else {
            // The deduction already explains the modification; avoid repeating it.
            Spacer(Modifier.height(14.dp))
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.10f)),
            )
            Spacer(Modifier.height(8.dp))
            shown.forEach { deduction ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        text = when (deduction.label) {
                            "Output cannot preserve decoded PCM precision" ->
                                "PCM precision reduced during playback"
                            else -> deduction.label
                        },
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                        ),
                        color = Color.White.copy(alpha = 0.68f),
                    )
                    Text(
                        text = "−${deduction.points}",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = Color(0xFFFFB86B),
                    )
                }
            }
        }
    }
}

/** One pipeline stage: an icon, its title, and the label/value rows under it. */
@Composable
private fun PipelineSection(
    stageIndex: Int,
    icon: ImageVector,
    title: String,
    columnCoordinates: LayoutCoordinates?,
    stageActivationProvider: (Int) -> Float,
    onStageIconPositioned: (Int, Offset) -> Unit,
    content: @Composable () -> Unit,
) {
    var iconCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }

    fun reportCenter(child: LayoutCoordinates?, parent: LayoutCoordinates?) {
        if (child == null || parent == null || !child.isAttached || !parent.isAttached) return
        val center = parent.localPositionOf(
            child,
            Offset(child.size.width / 2f, child.size.height / 2f),
        )
        onStageIconPositioned(stageIndex, center)
    }

    // Covers the first pass, when the column may not have reported yet.
    LaunchedEffect(iconCoordinates, columnCoordinates) {
        reportCenter(iconCoordinates, columnCoordinates)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
    ) {
        // Left Column: Dedicated Icon / Signal Node lane (icon size strictly preserved at 15dp)
        Box(
            modifier = Modifier.size(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier
                    .size(15.dp)
                    .onGloballyPositioned { coords ->
                        iconCoordinates = coords
                        // The coordinates object never changes, so the effect
                        // above only runs once. A section growing when stats
                        // arrive moves every icon below it; track that here.
                        reportCenter(coords, columnCoordinates)
                    }
                    .graphicsLayer {
                        val act = stageActivationProvider(stageIndex)
                        alpha = (0.80f + 0.20f * act).coerceIn(0f, 1f)
                    },
            )
        }

        Spacer(Modifier.width(14.dp))

        // Right Column: Dedicated Information lane (Title + Telemetry Rows)
        Column(
            modifier = Modifier.weight(1f),
        ) {
            Text(
                text = title.uppercase(),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.W600,
                    letterSpacing = 0.5.sp,
                ),
                color = Color.White,
                modifier = Modifier
                    .padding(top = 3.dp)
                    .graphicsLayer {
                        val act = stageActivationProvider(stageIndex)
                        alpha = (0.65f + 0.32f * act).coerceIn(0f, 1f)
                    },
            )
            Spacer(Modifier.height(7.dp))
            content()
        }
    }
}

@Composable
private fun PipelineRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp),
    ) {
        val text = buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = Color.White)) {
                append("$label: ")
            }
            withStyle(SpanStyle(fontWeight = FontWeight.Normal, color = Color.White.copy(alpha = 0.82f))) {
                append(value)
            }
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
            ),
        )
    }
}

/** Hairline separator between stages, indented to align with the text column and clear the signal lane. */
@Composable
internal fun PipelineRule(modifier: Modifier = Modifier.padding(start = 52.dp, end = 16.dp)) {
    Box(
        modifier
            .fillMaxWidth()
            .height(0.5.dp)
            .background(Color.White.copy(alpha = 0.14f)),
    )
}

/** Full-bleed closing action, [AlertAction]'s shape fixed to this screen's white-on-dark palette. */
@Composable
internal fun PipelineDoneAction(label: String, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(ACTION_HEIGHT)
            .background(
                if (pressed) Color.White.copy(alpha = 0.09f) else Color.Transparent,
            )
            .clickable(
                indication = null,
                interactionSource = interactionSource,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 17.sp,
                fontWeight = FontWeight.W600,
            ),
            color = Color.White,
        )
    }
}

@Composable
private fun PipelineNote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall.copy(
            fontSize = 11.sp,
            lineHeight = 14.sp,
            color = Color.White.copy(alpha = 0.60f),
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 1.dp, bottom = 4.dp),
    )
}

/** 44100 -> "44.1 kHz", 2822400 -> "2.8224 MHz". */
private fun rateText(hz: Int): String =
    NerdStats.megahertzLabel(hz) ?: "${"%.1f".format(Locale.ROOT, hz / 1000f).removeSuffix(".0")} kHz"

internal fun formatUsbCapability(raw: String): String {
    var formatted = raw
        .replace("PCM32", "PCM 32-bit")
        .replace("PCM24", "PCM 24-bit")
        .replace("PCM16", "PCM 16-bit")
        .replace("Float32", "Float 32-bit")

    val hzRegex = Regex("""(\d+)\s*Hz""")
    formatted = hzRegex.replace(formatted) { matchResult ->
        val hz = matchResult.groupValues[1].toIntOrNull()
            ?: return@replace matchResult.value
        rateText(hz)
    }
    return formatted
}
