package com.argon.luvionxt.playback.render

import android.content.Context
import android.os.Handler
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import kotlinx.coroutines.flow.first

/**
 * The stock renderers, plus FFmpeg after the MediaCodec one.
 *
 * FFmpeg comes last so it only gets a track no platform decoder takes: Dolby
 * Digital (Plus, Atmos) on phones without Dolby's own decoder. Atmos
 * then plays as its 5.1 bed, folded down to stereo — the object layer needs
 * Dolby's decoder, which is the only thing that can read it. Same sink as the
 * MediaCodec renderer, so the DSP chain and the precision path see no
 * difference between the two.
 *
 * ALAC and AC-4 go to FFmpeg on every device, because MediaCodec is never
 * offered them ([withoutUnreliablePlatformDecoders]); the platform AC-4 decoders proved
 * unreliable, much as the ALAC ones below did. Samsung ships no ALAC codec, which is where FFmpeg
 * was proved; Qualcomm vendor images ship `c2.qti.alac.sw.decoder`, which
 * released itself on its first input buffer (realme RMX3842, Android 16) and
 * misreports position on the tracks it does play. A codec that fails mid-
 * playback is never retried on the next renderer — the track just falls to
 * YouTube — so the only fix is not to start there. Nothing is given up: the
 * vendor codec is software as well, and lossless decoders agree to the bit.
 *
 * Shared by the real players and the upgrade audition, which must be able to
 * decode whatever it is auditioning or it can never prove it — and with the
 * same decoder, or the proof is of something else.
 */
internal open class FfmpegFallbackRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    protected open fun onSourceFormat(format: Format) = Unit


    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        val first = out.size
        super.buildAudioRenderers(
            context,
            extensionRendererMode,
            withoutUnreliablePlatformDecoders(mediaCodecSelector),
            enableDecoderFallback,
            audioSink,
            eventHandler,
            eventListener,
            out,
        )
        val platform = (first until out.size).firstOrNull { out[it] is MediaCodecAudioRenderer }
        if (platform != null) {
            out[platform] = object : MediaCodecAudioRenderer(
                context, withoutUnreliablePlatformDecoders(mediaCodecSelector), enableDecoderFallback,
                eventHandler, eventListener, audioSink,
            ) {
                override fun onOutputFormatChanged(format: Format, mediaFormat: android.media.MediaFormat?) {
                    // This executes on the playback thread before the decoded sink
                    // is configured, including when the decoder is reused.
                    onSourceFormat(format)
                    super.onOutputFormatChanged(format, mediaFormat)
                }
            }
        }
        out.add(FfmpegAudioRenderer(eventHandler, eventListener, audioSink))
    }
}

/**
 * [selector] with no decoders for ALAC or AC-4, so `MediaCodecAudioRenderer`
 * reports them unsupported and the track selector hands them to FFmpeg —
 * unless this build's FFmpeg cannot decode one (an ABI it was not built for),
 * where a vendor codec is still better than none. Wraps rather than replaces,
 * so a subclass's own selector (the FLAC one) keeps working underneath.
 *
 * AC-4 joins ALAC for the same reason: the platform decoders that claim it
 * misbehave mid-track, and a codec that fails mid-playback is never retried
 * on the next renderer.
 */
private fun withoutUnreliablePlatformDecoders(selector: MediaCodecSelector) =
    MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
        val ffmpegFirst = when (mimeType) {
            MimeTypes.AUDIO_ALAC -> ffmpegDecodesAlac
            MimeTypes.AUDIO_AC4 -> ffmpegDecodesAc4
            else -> false
        }
        if (ffmpegFirst) {
            emptyList()
        } else {
            selector.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
        }
    }

/**
 * Asked once per process, and only when such a track is first looked at: the
 * native library then loads on the playback thread, as it did before, rather
 * than on the main thread while a player is built.
 */
private val ffmpegDecodesAlac by lazy { FfmpegLibrary.supportsFormat(MimeTypes.AUDIO_ALAC) }

private val ffmpegDecodesAc4 by lazy { FfmpegLibrary.supportsFormat(MimeTypes.AUDIO_AC4) }
