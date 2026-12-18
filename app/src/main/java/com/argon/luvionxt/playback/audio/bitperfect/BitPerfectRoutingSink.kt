/*
 * Copyright (C) 2026 BitChord Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 */
package com.argon.luvionxt.playback.audio.bitperfect

import android.media.AudioDeviceInfo
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.AuxEffectInfo
import androidx.media3.common.Format
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioOffloadSupport
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioSink
import java.nio.ByteBuffer

/**
 * Chooses an output per [configure]. An outgoing stream drains before a new
 * format takes its endpoint. A failed exclusive stream is fenced once and its
 * original, unconfirmed PCM is replayed through [normal] before new samples.
 *
 * After the direct USB driver releases a DAC, normal output waits for Android
 * to reclaim it so audio intended for the DAC does not start on the speaker
 * in between. Attributes, session, volume, and listener are shared by both
 * sinks.
 */
@OptIn(UnstableApi::class)
internal class BitPerfectRoutingSink(
    private val normal: AudioSink,
    private val bitPerfect: BitPerfectAudioSink,
) : AudioSink {
    private var active: AudioSink = normal
    private var requestedVolume = 1f
    private var appliedReduction = 1f
    private var activeConfig: AudioSink.AudioSinkConfig? = null
    private var nextConfig: AudioSink.AudioSinkConfig? = null
    private var replay: DecodedPcmStaging? = null
    private var reportNormalConfig = false
    private var failedOver = false
    private var awaitingNormalPosition = AudioSink.CURRENT_POSITION_NOT_SET
    private var endRequested = false
    private var normalDrainStarted = false
    private var playing = false
    private var deferredNormalError: Exception? = null

    /** Whether the newly configured stream will use the exclusive output. */
    val isBitPerfect: Boolean
        get() = nextConfig?.let(bitPerfect::canAccept) ?: (active === bitPerfect)

    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
        val wantsExclusive = bitPerfect.canAccept(audioSinkConfig)
        val continues = if (active === bitPerfect) {
            wantsExclusive && bitPerfect.canContinue(audioSinkConfig.format)
        } else {
            !wantsExclusive && replay == null
        }
        if (activeConfig == null || (nextConfig == null && continues)) {
            activate(audioSinkConfig, wantsExclusive)
        } else {
            // Keep the outgoing configuration and staging intact until its
            // last frame has drained, including on a fault during this drain.
            nextConfig = audioSinkConfig
        }
    }

    private fun activate(config: AudioSink.AudioSinkConfig, wantsExclusive: Boolean = bitPerfect.canAccept(config)) {
        activeConfig = config
        failedOver = false
        reportNormalConfig = false
        endRequested = false
        normalDrainStarted = false
        awaitingNormalPosition = AudioSink.CURRENT_POSITION_NOT_SET
        if (wantsExclusive) {
            try {
                bitPerfect.configureSelected(config)
                active = bitPerfect
            } catch (error: AudioSink.ConfigurationException) {
                Log.i(TAG, "Using normal output: ${error.message}")
                active = normal
            }
        } else {
            active = normal
        }
        if (active === normal) {
            bitPerfect.noteNormalOutput()
            normal.configure(config)
            reportNormalConfig = true
        }
        if (playing) active.play()
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        throwDeferredNormalError()
        if (!advanceConfiguration()) return false
        if (active === bitPerfect) {
            try {
                return bitPerfect.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
            } catch (error: AudioSink.InitializationException) {
                beginHandoff(error)
            } catch (error: AudioSink.WriteException) {
                beginHandoff(error)
            }
        }
        if (!prepareNormal()) return false
        val pcm = replay ?: return normal.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        if (!pcm.replayTo(normal)) return false
        while (buffer.hasRemaining()) {
            val before = buffer.position()
            pcm.offer(buffer, presentationTimeUs)
            val ready = pcm.replayTo(normal)
            if (!buffer.hasRemaining()) return true
            if (!ready || buffer.position() == before) return false
        }
        return true
    }

    private fun advanceConfiguration(): Boolean {
        val pending = nextConfig ?: return true
        if (!drainActive()) return false
        // Between two exclusive streams a flush lets the DAC stay claimed.
        if (staysExclusive(pending)) active.flush() else active.reset()
        replay = null
        nextConfig = null
        activate(pending)
        return true
    }

    private fun staysExclusive(next: AudioSink.AudioSinkConfig) =
        active === bitPerfect && bitPerfect.canAccept(next)

    private fun prepareNormal(): Boolean {
        // Android must reclaim the USB interface before normal output starts,
        // including the first buffer after an exclusive transport fails.
        if (bitPerfect.holdsNormalOutput()) return false
        syncReduction()
        if (reportNormalConfig) {
            reportNormalConfig = false
            activeConfig?.format?.let(bitPerfect::reportAndroidMixerFallback)
        }
        return true
    }

    override fun playToEndOfStream() {
        throwDeferredNormalError()
        if (!advanceConfiguration()) return
        endRequested = true
        drainActive()
    }

    private fun drainActive(): Boolean {
        if (active === bitPerfect) {
            try {
                bitPerfect.playToEndOfStream()
                return bitPerfect.isEnded()
            } catch (error: AudioSink.WriteException) {
                beginHandoff(error)
            }
        }
        val pcm = replay
        if (pcm != null) {
            pcm.finish()
            if (!prepareNormal() || !pcm.replayTo(normal)) return false
        }
        normal.playToEndOfStream()
        normalDrainStarted = true
        return normal.isEnded()
    }

    override fun isEnded(): Boolean = nextConfig == null && deferredNormalError == null &&
        if (active === bitPerfect) bitPerfect.isEnded()
        else (!endRequested || normalDrainStarted) && replay?.hasPlayableFrames != true && normal.isEnded()

    override fun hasPendingData(): Boolean =
        nextConfig != null || deferredNormalError != null || replay?.hasPlayableFrames == true ||
            (endRequested && active === normal && !normalDrainStarted) || active.hasPendingData()

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        // Health must keep advancing through renderer starvation and EOS.
        // Media3 accepts checked sink errors from buffer and drain calls.
        var outgoingPosition = AudioSink.CURRENT_POSITION_NOT_SET
        if (active === bitPerfect) {
            outgoingPosition = bitPerfect.getCurrentPositionUs(sourceEnded)
            val reason = bitPerfect.pendingFailure()
            if (deferredNormalError == null) {
                runNormalOnPositionTick {
                    if (reason != null) {
                        beginHandoff(BitPerfectTransportException(reason.message, kind = reason.kind))
                    } else if (nextConfig != null) {
                        advanceConfiguration()
                    }
                }
            }
            if (active === bitPerfect) return outgoingPosition
        }
        if (deferredNormalError == null && replay != null) {
            runNormalOnPositionTick {
                if (nextConfig != null) {
                    advanceConfiguration()
                } else if (endRequested) {
                    drainActive()
                } else if (prepareNormal()) {
                    replay?.replayTo(normal)
                }
            }
        }
        val position = normal.getCurrentPositionUs(sourceEnded)
        if (position == AudioSink.CURRENT_POSITION_NOT_SET) {
            return if (awaitingNormalPosition != AudioSink.CURRENT_POSITION_NOT_SET) {
                awaitingNormalPosition
            } else {
                outgoingPosition
            }
        }
        awaitingNormalPosition = AudioSink.CURRENT_POSITION_NOT_SET
        return position
    }

    override fun play() {
        playing = true
        active.play()
    }

    override fun pause() {
        playing = false
        active.pause()
    }

    override fun flush() {
        active.flush()
        replay = if (failedOver) replay?.fresh() else null
        endRequested = false
        normalDrainStarted = false
        deferredNormalError = null
        awaitingNormalPosition = AudioSink.CURRENT_POSITION_NOT_SET
        nextConfig?.let {
            nextConfig = null
            if (!staysExclusive(it)) active.reset()
            activate(it)
        }
    }

    override fun reset() {
        nextConfig = null
        activeConfig = null
        replay = null
        failedOver = false
        endRequested = false
        normalDrainStarted = false
        deferredNormalError = null
        reportNormalConfig = false
        awaitingNormalPosition = AudioSink.CURRENT_POSITION_NOT_SET
        normal.reset()
        bitPerfect.reset()
        active = normal
    }

    override fun release() {
        replay = null
        normal.release()
        bitPerfect.release()
    }

    override fun handleDiscontinuity() {
        replay?.handleDiscontinuity()
        active.handleDiscontinuity()
    }

    override fun supportsFormat(format: Format): Boolean =
        bitPerfect.canAccept(format) || normal.supportsFormat(format)

    /**
     * Answered for the exclusive output first: this is what tells a FLAC
     * decoder it may emit float, the only form in which Android's decoders
     * hand over a 24-bit sample intact.
     */
    override fun getFormatSupport(format: Format): Int =
        if (bitPerfect.canAccept(format)) {
            AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
        } else {
            normal.getFormatSupport(format)
        }

    override fun getFormatOffloadSupport(format: Format): AudioOffloadSupport =
        normal.getFormatOffloadSupport(format)

    override fun getAudioTrackBufferSizeUs(): Long = active.getAudioTrackBufferSizeUs()

    override fun getPlaybackParameters(): PlaybackParameters = active.playbackParameters

    override fun getSkipSilenceEnabled(): Boolean = active.skipSilenceEnabled

    override fun getAudioAttributes(): AudioAttributes? = normal.audioAttributes

    override fun getAudioCapabilities(): AudioCapabilities? = normal.audioCapabilities

    override fun setListener(listener: AudioSink.Listener) = both { it.setListener(listener) }
    override fun setPlayerId(playerId: PlayerId?) = both { it.setPlayerId(playerId) }
    override fun setClock(clock: Clock) = both { it.setClock(clock) }
    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) =
        both { it.setPlaybackParameters(playbackParameters) }
    override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) =
        both { it.setSkipSilenceEnabled(skipSilenceEnabled) }
    override fun setAudioAttributes(audioAttributes: AudioAttributes) = both { it.setAudioAttributes(audioAttributes) }
    override fun setAudioSessionId(audioSessionId: Int) = both { it.setAudioSessionId(audioSessionId) }
    override fun setAuxEffectInfo(auxEffectInfo: AuxEffectInfo) = both { it.setAuxEffectInfo(auxEffectInfo) }
    override fun setPreferredDevice(audioDeviceInfo: AudioDeviceInfo?) =
        both { it.setPreferredDevice(audioDeviceInfo) }
    override fun setVirtualDeviceId(virtualDeviceId: Int) = both { it.setVirtualDeviceId(virtualDeviceId) }
    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) =
        both { it.setOutputStreamOffsetUs(outputStreamOffsetUs) }
    override fun setVolume(volume: Float) {
        requestedVolume = volume
        appliedReduction = bitPerfect.normalReductionGain()
        normal.setVolume(volume * appliedReduction)
        bitPerfect.setVolume(volume)
    }

    /** Keeps normal output at the reduction in force, before more audio reaches it. */
    private fun syncReduction() {
        val reduction = bitPerfect.normalReductionGain()
        if (reduction == appliedReduction) return
        appliedReduction = reduction
        normal.setVolume(requestedVolume * reduction)
    }
    override fun setOffloadMode(offloadMode: Int) = normal.setOffloadMode(offloadMode)
    override fun setOffloadDelayPadding(delayInFrames: Int, paddingInFrames: Int) =
        normal.setOffloadDelayPadding(delayInFrames, paddingInFrames)
    override fun setAudioOutputProvider(audioOutputProvider: AudioOutputProvider) =
        normal.setAudioOutputProvider(audioOutputProvider)
    override fun enableTunnelingV21() = normal.enableTunnelingV21()
    override fun disableTunneling() = normal.disableTunneling()

    private fun beginHandoff(error: Exception) {
        if (failedOver) return
        failedOver = true
        val pendingFault = bitPerfect.pendingFailure()
        val usbDirectDisconnect = bitPerfect.lastFault?.driver == BitPerfectDriver.USB_DIRECT.name && (
            pendingFault?.kind == FailureKind.ROUTE_CHANGED ||
                (error as? BitPerfectTransportException)?.kind == FailureKind.ROUTE_CHANGED
            )
        val expectedDeparture = pendingFault?.policy == true || usbDirectDisconnect
        // Only record a Recent-app-events exception when an active exclusive transport
        // actually faulted mid-playback (not policy switches, physical Direct USB unplugs,
        // or warmup handoffs on phones whose Android USB HAL offers no exclusive output,
        // which recordUsb already logs).
        if (!expectedDeparture && bitPerfect.lastFault != null) {
            com.argon.luvionxt.data.AppDiagnostics.record("Exclusive audio fallback", error)
        }
        com.argon.luvionxt.data.AppDiagnostics.recordUsb(fallbackNote(bitPerfect.lastFault, error, SystemClock.elapsedRealtime()))
        Log.w(TAG, "Bit-perfect output failed; continuing on normal output", error)
        val pcm = bitPerfect.beginHandoff()
        awaitingNormalPosition = pcm?.positionUs ?: AudioSink.CURRENT_POSITION_NOT_SET
        replay = pcm
        active = normal
        val config = requireNotNull(activeConfig)
        val format = config.format
        val normalConfig = if (pcm == null || (format.encoderDelay == 0 && format.encoderPadding == 0)) {
            config
        } else {
            val trimmed = format.buildUpon().setEncoderDelay(0).setEncoderPadding(0).build()
            AudioSink.AudioSinkConfig.Builder(trimmed)
                .setPreferredBufferSizeOverride(config.preferredBufferSizeOverride)
                .setOutputChannelMapping(config.outputChannelMapping)
                .setTimeline(config.timeline)
                .setMediaPeriodId(config.mediaPeriodId)
                .build()
        }
        normal.configure(normalConfig)
        reportNormalConfig = true
        normalDrainStarted = false
        if (playing) normal.play()
    }

    private fun runNormalOnPositionTick(tick: () -> Unit) {
        try {
            tick()
        } catch (error: AudioSink.ConfigurationException) {
            deferredNormalError = error
        } catch (error: AudioSink.InitializationException) {
            deferredNormalError = error
        } catch (error: AudioSink.WriteException) {
            deferredNormalError = error
        }
    }

    private fun throwDeferredNormalError() {
        val error = deferredNormalError ?: return
        deferredNormalError = null
        throw error
    }

    private inline fun both(action: (AudioSink) -> Unit) {
        action(normal)
        action(bitPerfect)
    }

    private companion object {
        const val TAG = "BitPerfectRoutingSink"
    }
}

/** One line saying why bit-perfect output was left for normal output. Fixed codes and numbers only. */
internal fun fallbackNote(fault: FaultNote?, error: Exception, nowMs: Long): String {
    val kind = (error as? BitPerfectTransportException)?.kind?.name
    return if (fault != null) {
        "fell back to normal output ${nowMs - fault.atMs} ms after the first fault: " +
            "driver=${fault.driver}, kind=${fault.kind}, code=${fault.code}"
    } else {
        "fell back to normal output: ${error.javaClass.simpleName}" + (kind?.let { ", kind=$it" } ?: "")
    }
}
