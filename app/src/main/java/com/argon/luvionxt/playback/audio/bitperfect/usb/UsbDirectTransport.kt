/*
 * Copyright (C) 2026 BitChord Project
 *
 * Adapted from Mornye (https://github.com/mornyeapp/Mornye),
 * android/app/src/main/kotlin/com/zarz/mornye/UsbDirectPlayback.kt,
 * Copyright 2026 zarzet.
 *
 * SPDX-License-Identifier: LGPL-3.0-only
 */
package com.argon.luvionxt.playback.audio.bitperfect.usb

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectDriver
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectPcm
import com.argon.luvionxt.playback.audio.bitperfect.DacMemory
import com.argon.luvionxt.playback.audio.bitperfect.DacVolume
import com.argon.luvionxt.playback.audio.bitperfect.VolumeKind
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectTransport
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectTransportException
import com.argon.luvionxt.playback.audio.bitperfect.FailureKind
import com.argon.luvionxt.playback.audio.bitperfect.HealthSnapshot
import com.argon.luvionxt.playback.audio.bitperfect.OutputDiagnostics
import com.argon.luvionxt.playback.audio.bitperfect.TransportFailure
import com.argon.luvionxt.playback.audio.bitperfect.TransportState
import com.argon.luvionxt.playback.audio.bitperfect.UsbVolumeMode
import com.argon.luvionxt.playback.audio.bitperfect.WriteResult
import com.argon.luvionxt.playback.audio.bitperfect.nextTransportGeneration
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** JNI over `usb_transport.cpp`. Handles are opaque ids, never pointers. */
internal object UsbDirectNative {
    init {
        System.loadLibrary("bitchord_usb")
    }

    /** [candidates] holds [CANDIDATE_INTS] values per candidate, in preference order. */
    external fun open(fd: Int, candidates: IntArray, maxSlots: Int = 0): Long
    /** Moves a stopped stream to another format with the DAC still claimed. */
    external fun retune(handle: Long, candidates: IntArray)
    external fun chosen(handle: Long): Int
    external fun workerTid(handle: Long): Int
    external fun workNs(handle: Long): Long
    external fun capacity(handle: Long): Int
    external fun write(handle: Long, data: ByteBuffer, offset: Int, count: Int): Int
    external fun setPlaying(handle: Long, playing: Boolean)
    external fun setSoftwareGain(handle: Long, gain: Float)
    external fun flush(handle: Long)
    external fun frames(handle: Long): Long
    external fun control(handle: Long, input: Boolean, request: Int, value: Int, index: Int, data: ByteArray): ByteArray
    external fun failed(handle: Long): Boolean
    /** Why the native worker stopped, or null while it runs. */
    external fun error(handle: Long): String?
    /**
     * Self-heal counters, no lock: [STATS_INTS] values, see [UsbHealth]. Null for a closed handle.
     */
    external fun stats(handle: Long): IntArray?
    external fun requestDrain(handle: Long)
    external fun requestFence(handle: Long)
    external fun fence(handle: Long): Boolean
    external fun close(handle: Long): Long

    const val CANDIDATE_INTS = 22
    const val STATS_INTS = 16
    const val TARGET_SLOTS = 32

    fun encode(plans: List<UsbDescriptors.Plan>): IntArray = plans.flatMap { plan ->
        val a = plan.alternate
        val f = plan.format
        val outer = a.selectors.getOrNull(0)
        val inner = a.selectors.getOrNull(1)
        val flags = (if (outer?.singlePin == true) 1 else 0) or
            (if (inner?.singlePin == true) 2 else 0) or
            (if (a.multiplied) 4 else 0)
        listOf(
            a.control, a.interface_, a.alternate, if (a.uac2) 1 else 0, a.clock,
            plan.data.address, plan.data.attributes, plan.data.maxPacket, plan.data.interval,
            if (plan.data.rateControl) 1 else 0,
            plan.feedback?.address ?: -1, plan.feedback?.maxPacket ?: 0,
            f.sampleRate, f.channels, f.subslot, f.bits, f.encoding.code,
            outer?.id ?: 0, outer?.pin ?: 0, inner?.id ?: 0, inner?.pin ?: 0, flags,
        )
    }.toIntArray()
}

/**
 * The direct USB driver: Android grants permission and opens the device, and
 * a native worker drives its isochronous endpoint with libusb, detaching
 * Android's own USB audio driver for as long as the stream is open.
 *
 * Hardware volume uses the DAC's Feature Unit. Before the first
 * transfer every controlled channel is brought down to at most -40 dB, and a
 * level the listener chose earlier on the same DAC is put back only as far as
 * the DAC's own knob now allows. On release the DAC is returned to the level
 * it had before the stream opened. A DAC with no usable volume control plays
 * with software volume or explicit fixed-volume approval.
 *
 * A failure never redirects to the phone speaker from here: the transport
 * stops, and the sink's owner decides what plays next.
 */
internal class UsbDirectTransport private constructor(
    private val connection: UsbDeviceConnection,
    @Volatile private var handle: Long,
    val usbDeviceId: Int,
    override val deviceName: String,
    /** The setup the DAC is streaming on. */
    private val plan: UsbDescriptors.Plan,
    private val volumeControl: UsbVolume.Volume?,
    val softwareVolume: Boolean,
    initialLevel: Float,
    private val keepAliveSpeaker: AudioDeviceInfo?,
    /** The DAC's volume unit on the open format, whether or not it could be used. */
    private val volumeFeature: UsbVolume.Feature?,
    /** Vendor and product ids in hex, `VVVV:PPPP`: names the DAC without a name or serial. */
    val usbIds: String,
    /** Ring-reset epoch captured at open/retune so a reset is never overwritten by a live handle. */
    private val ceilingEpoch: Int = ringResetEpoch.get(),
) : BitPerfectTransport {

    /** The setup the DAC is streaming on, in fixed tokens, for diagnostics. */
    val setupLabel: String
        get() = setupLabelOf(plan)

    private val format: UsbDescriptors.OutputFormat get() = plan.format

    override val driver = BitPerfectDriver.USB_DIRECT
    override val sampleRate = format.sampleRate
    override val channelCount = format.channels

    /** Samples are written left-aligned in the endpoint's container. */
    override val outputBits = format.subslot * 8
    override val validBits = format.bits
    override val bufferSizeFrames: Long = UsbDirectNative.capacity(handle).toLong()

    override val generation = nextTransportGeneration()
    override val selectedVolumeMode = when {
        volumeControl != null -> UsbVolumeMode.HARDWARE
        softwareVolume -> UsbVolumeMode.SOFTWARE
        else -> UsbVolumeMode.FIXED
    }
    override val appliedGain: Float
        get() = if (softwareVolume && format.encoding == UsbDescriptors.Encoding.PCM) softwareGain.toFloat() else 1f

    @Volatile private var failure: TransportFailure? = null
    @Volatile private var detached = false
    private var quiesced = true
    @Volatile private var lastFrames = 0L
    private var acceptedFrames = 0L
    private val progressWatchdog = UsbProgressWatchdog()
    private var playing = false
    private var finalFrame: Long? = null
    private var drainDeadlineNs = 0L

    fun accepts(rate: Int, channels: Int, sourceBits: Int): Boolean =
        !detached && failure == null && sampleRate == rate &&
            (channelCount == channels || (channels == 1 && channelCount == 2)) &&
            validBits >= sourceBits

    private val control: UsbControl = nativeControl(handle)

    val volume: UsbVolume.Snapshot? get() = volumeControl?.snapshot

    /** Called off the playback thread; the native worker serializes it with streaming. */
    fun setVolume(db: Double): UsbVolume.Snapshot {
        val volume = volumeControl ?: throw IllegalStateException("USB hardware volume unavailable")
        return synchronized(volume) {
            check(handle != 0L && !detached) { "USB output is closed" }
            volume.set(control, db)
        }
    }

    fun markDetached() {
        detached = true
        clearDeviceSession(usbDeviceId)
    }

    /** The level playback started at, saved for this DAC when it is new. */
    val startLevel: Float = initialLevel

    @Volatile private var softwareGain: Double = BitPerfectPcm.softwareGain(initialLevel)

    init {
        if (handle != 0L) {
            runCatching {
                UsbDirectNative.setSoftwareGain(handle, if (softwareVolume) softwareGain.toFloat() else 1f)
            }
        }
    }

    @Volatile var softwareLevel: Float = initialLevel
        set(value) {
            field = value
            val gain = BitPerfectPcm.softwareGain(value)
            softwareGain = gain
            if (softwareVolume) {
                val active = handle
                if (active != 0L) runCatching { UsbDirectNative.setSoftwareGain(active, gain.toFloat()) }
            }
        }

    override fun write(buffer: ByteBuffer, generation: Long, startFrame: Long): WriteResult {
        if (generation != this.generation || startFrame != acceptedFrames || finalFrame != null) {
            return WriteResult.Failed(TransportFailure(FailureKind.PROTOCOL, "Invalid USB write range"))
        }
        readFailure()?.let { return WriteResult.Failed(it) }
        if (handle == 0L) return WriteResult.Failed(TransportFailure(FailureKind.IO, "USB output closed"))
        val sampleBytes = outputBits / 8
        val frameBytes = sampleBytes * channelCount
        val bytes = (minOf(buffer.remaining(), MAX_WRITE) / frameBytes) * frameBytes
        if (buffer.remaining() % frameBytes != 0) {
            return WriteResult.Failed(TransportFailure(FailureKind.PROTOCOL, "Unaligned USB write"))
        }
        if (bytes == 0) return WriteResult.Backpressure
        // Software volume is applied natively at USB isochronous packet-packing time
        // so volume changes take effect in ~190 ms instead of waiting behind the ring buffer.
        val count = try {
            UsbDirectNative.write(handle, buffer, buffer.position(), minOf(buffer.remaining(), bytes))
        } catch (error: IllegalStateException) {
            return WriteResult.Failed(latch(FailureKind.IO, error.message ?: "USB write failed"))
        }
        if (count == 0) return WriteResult.Backpressure
        if (acceptedFrames == lastFrames) progressWatchdog.reset(System.nanoTime())
        val frames = count / frameBytes
        acceptedFrames += frames
        quiesced = false
        return WriteResult.Accepted(frames)
    }

    override fun play() {
        if (runNative { UsbDirectNative.setPlaying(handle, true) }) {
            SilentKeepAlive.start(keepAliveSpeaker)
            UsbHintSession.start(handle, android.os.Process.myTid())
            if (!playing) progressWatchdog.reset(System.nanoTime())
            playing = true
            quiesced = false
        }
    }

    override fun pause() {
        speedWindow.reset()
        val active = handle
        if (active != 0L) {
            SilentKeepAlive.pause()
            UsbHintSession.stop(active)
        }
        playing = false
        drainDeadlineNs = 0L
        runNative { UsbDirectNative.setPlaying(handle, false) }
    }

    override fun flush() {
        speedWindow.reset()
        val active = handle
        if (active != 0L) {
            SilentKeepAlive.pause()
            UsbHintSession.stop(active)
        }
        if (!quiesced && !runNative { UsbDirectNative.flush(handle) }) return
        quiesced = true
        playing = false
        lastFrames = 0
        acceptedFrames = 0
        finalFrame = null
        drainDeadlineNs = 0L
        progressWatchdog.reset(System.nanoTime())
    }

    private val openedAtMs = android.os.SystemClock.elapsedRealtime()
    @Volatile private var seenHealth: IntArray? = null
    private var reportedUnderruns = false
    private var reportedRingCaps = false
    private var reportedFeedback = false
    private val speedWindow = SpeedWindow()
    private var reportedSpeed = false
    private var reportedStall = false

    /**
     * Frames the DAC confirmed against wall time, judged only on a steady stream; see [SpeedWindow].
     * A DAC that plays at another speed than it is fed shows here, whatever its clock reports.
     */
    private fun checkSpeed(nowNs: Long, confirmed: Long, advanced: Boolean, steady: Boolean) {
        val result = speedWindow.tick(nowNs, confirmed, advanced, steady, sampleRate) ?: return
        if (result.stalled) {
            SilentKeepAlive.enableOnSchedulerStall(keepAliveSpeaker)
            if (!reportedStall) {
                reportedStall = true
                com.argon.luvionxt.data.AppDiagnostics.recordUsb(
                    "USB scheduler stall: healthCheck delayed ${result.elapsedNs / 1_000_000} ms " +
                        "(${result.frames} frames confirmed at ${sampleRate}Hz)",
                )
            }
            return
        }
        if (!reportedSpeed && kotlin.math.abs(result.ratio - 1.0) > UsbHealth.SPEED_TOLERANCE) {
            reportedSpeed = true
            val healthSuffix = seenHealth?.let { UsbHealth.of(it) }?.let {
                UsbHealth.speedDetailSuffix(it, hasFeedback = plan.feedback != null)
            }.orEmpty()
            com.argon.luvionxt.data.AppDiagnostics.recordUsb(
                "USB speed off: played ${"%.3f".format(java.util.Locale.ROOT, result.ratio)} of the rate set " +
                    "(${sampleRate}Hz) over ${result.elapsedNs / 1_000_000} ms, ${result.frames} frames confirmed" +
                    healthSuffix,
            )
        }
    }

    private val healthLock = Any()
    /** Writes a line only when a counter moved: a clean stream never gets here with anything to say. */
    private fun recordHealth(active: Long, fromClose: Boolean = false) = synchronized(healthLock) {
        val now = runCatching { UsbDirectNative.stats(active) }.getOrNull() ?: return
        val before = seenHealth
        if (before != null && before.contentEquals(now)) return
        seenHealth = now
        val health = UsbHealth.of(now)
        val prev = before?.let(UsbHealth::of)
        val onlyCleanSlotChange = prev != null &&
            now.copyOfRange(0, 12).contentEquals(before.copyOfRange(0, 12)) &&
            prev.lastFaultDetail == health.lastFaultDetail &&
            prev.softGlitches == health.softGlitches
        if (!fromClose && !onlyCleanSlotChange) {
            speedWindow.reset()
        }
        if (!detached && health.ringCeiling in 1 until UsbDirectNative.TARGET_SLOTS) {
            recordLearnedRingCeiling(usbDeviceId, health.ringCeiling, ceilingEpoch)
        }
        val healedChanged = prev == null ||
            !now.copyOfRange(0, UsbHealth.HEAL_INTS).contentEquals(before.copyOfRange(0, UsbHealth.HEAL_INTS)) ||
            prev.lastFaultDetail != health.lastFaultDetail ||
            prev.activeSlots != health.activeSlots ||
            prev.ringCeiling != health.ringCeiling ||
            prev.softGlitches != health.softGlitches
        if (health.needsLine && healedChanged) {
            com.argon.luvionxt.data.AppDiagnostics.recordUsb(health.line())
        }
        if (!reportedUnderruns && health.underruns >= UsbHealth.UNDERRUN_REPORT) {
            reportedUnderruns = true
            com.argon.luvionxt.data.AppDiagnostics.recordUsb(
                OutputDiagnostics.audioTrackUnderrunLine(
                    "USB_DIRECT", sampleRate, validBits, health.underruns,
                    android.os.SystemClock.elapsedRealtime() - openedAtMs,
                ).replace("AudioTrack underruns", "USB underruns"),
            )
        }
        if (!reportedFeedback && health.feedbackOff >= UsbHealth.FEEDBACK_OFF_REPORT) {
            reportedFeedback = true
            com.argon.luvionxt.data.AppDiagnostics.recordUsb(
                "USB feedback far from the rate set: ${health.feedbackOff} reads, last at " +
                    "${health.feedbackRatioMilli / 1000}.${(health.feedbackRatioMilli % 1000).toString().padStart(3, '0')} of nominal",
            )
        }
        if (!reportedRingCaps && health.ringCaps > 0) {
            reportedRingCaps = true
            com.argon.luvionxt.data.AppDiagnostics.recordUsb("USB ring capped ${health.ringCaps} times in this stream")
        }
    }

    override fun requestDrain(finalFrame: Long) {
        if (finalFrame != acceptedFrames) {
            latch(FailureKind.PROTOCOL, "Invalid USB drain boundary")
            return
        }
        if (this.finalFrame == null && runNative { UsbDirectNative.requestDrain(handle) }) {
            this.finalFrame = finalFrame
        }
    }

    override fun healthCheck(): HealthSnapshot {
        val active = handle
        if (active != 0L) {
            runNative(checkFailure = false) {
                val confirmed = UsbDirectNative.frames(active).coerceIn(lastFrames, acceptedFrames)
                val now = System.nanoTime()
                val advanced = confirmed > lastFrames
                lastFrames = confirmed
                val watchdogTick = progressWatchdog.onTick(
                    nowNs = now,
                    playing = playing,
                    hasPendingFrames = lastFrames < acceptedFrames,
                    advanced = advanced,
                )
                if (watchdogTick == UsbProgressWatchdog.TickResult.STALL_REANCHORED) {
                    SilentKeepAlive.enableOnSchedulerStall(keepAliveSpeaker)
                }
                if (UsbDirectNative.failed(active).not()) {
                    recordHealth(active)
                    if (playing) {
                        UsbHintSession.pulse(active, now, seenHealth?.let { UsbHealth.of(it).underruns } ?: 0)
                    }
                    checkSpeed(
                        now, confirmed, advanced,
                        steady = playing && finalFrame == null && confirmed < acceptedFrames,
                    )
                }
                if (UsbDirectNative.failed(active)) {
                    val cause = runCatching { UsbDirectNative.error(active) }.getOrNull() ?: "unknown"
                    if (failure == null) {
                        // The screen keeps the short message; the cause goes to diagnostics.
                        Log.w("UsbDirectTransport", "USB worker failed: $cause")
                        com.argon.luvionxt.data.AppDiagnostics.recordUsb(
                            "USB worker failed: ${OutputDiagnostics.sanitize(cause, 200)}",
                        )
                    }
                    recordHealth(active)
                    val kind = classifyWorkerFailure(cause)
                    val label = if (kind == FailureKind.ROUTE_CHANGED) "USB device disconnected" else "USB worker failed"
                    latch(kind, label)
                } else if (watchdogTick == UsbProgressWatchdog.TickResult.TIMED_OUT) {
                    latch(FailureKind.TIMEOUT, "USB output stopped confirming frames")
                }
                checkDrainDeadline(now)
            }
        }
        val fault = readFailure()
        val state = when {
            active == 0L -> TransportState.CLOSED
            fault != null -> TransportState.FAILED
            finalFrame == lastFrames -> TransportState.DRAINED
            finalFrame != null && playing -> TransportState.DRAINING
            playing -> TransportState.RUNNING
            quiesced -> TransportState.READY
            else -> TransportState.PAUSED
        }
        return HealthSnapshot(generation, state, lastFrames, fault)
    }

    private fun checkDrainDeadline(now: Long) {
        val end = finalFrame ?: return
        if (!playing || lastFrames >= end) return
        if (drainDeadlineNs == 0L) {
            drainDeadlineNs = now + (end - lastFrames) * 1_000_000_000L / sampleRate + PROGRESS_TIMEOUT_NS
        }
        if (now >= drainDeadlineNs) latch(FailureKind.TIMEOUT, "USB output drain timed out")
    }

    /**
     * Stops the stream but keeps the DAC claimed, ready for [retune]. False when
     * it cannot be stopped cleanly, in which case [close] it.
     */
    fun park(): Boolean {
        val parking = handle
        if (parking == 0L || readFailure() != null) return false
        SilentKeepAlive.pause()
        UsbHintSession.stop(parking)
        return runCatching {
            UsbDirectNative.requestFence(parking)
            check(UsbDirectNative.fence(parking))
            recordHealth(parking)
            updateConfirmed(UsbDirectNative.frames(parking))
        }.isSuccess
    }

    /**
     * The share of its travel the DAC's own volume is left at on close; null opens
     * it fully.
     */
    @Volatile var releaseLevel: Float? = null

    /**
     * A transport for another format on the same claimed DAC. This one gives up
     * its handle, so closing it does nothing. Throws when the DAC cannot move
     * without its volume changing hands; the caller then closes this one.
     */
    fun retune(rate: Int, channels: Int, sourceBits: Int, convert: Boolean): UsbDirectTransport {
        val moving = handle
        check(moving != 0L && !detached) { "USB output is closed" }
        val raw = checkNotNull(connection.rawDescriptors) { "No USB descriptors" }
        val candidates = plans(raw, rate, channels, sourceBits, convert).filter { plan ->
            featureOf(raw, plan) == volumeFeature
        }
        check(candidates.isNotEmpty()) { "No format keeps the DAC's volume control" }
        val usable = keepCurrent(plan, candidates, sourceBits)
        fun move() = UsbDirectNative.retune(moving, UsbDirectNative.encode(usable))
        val volume = volumeControl
        if (volume == null) {
            move()
        } else {
            // A DAC may reset its volume with its clock: every channel is put back
            // and confirmed before any audio, with no change slipping in between.
            synchronized(volume) {
                val levels = volume.levels(nativeControl(moving))
                move()
                volume.restore(nativeControl(moving), levels)
            }
        }
        val next = UsbDirectTransport(
            connection = connection,
            handle = moving,
            usbDeviceId = usbDeviceId,
            deviceName = deviceName,
            plan = usable[UsbDirectNative.chosen(moving)],
            volumeControl = volumeControl,
            softwareVolume = softwareVolume,
            initialLevel = softwareLevel,
            keepAliveSpeaker = keepAliveSpeaker,
            volumeFeature = volumeFeature,
            usbIds = usbIds,
            ceilingEpoch = ceilingEpoch,
        )
        next.releaseLevel = releaseLevel
        handle = 0
        return next
    }

    override fun close() {
        val closing = handle
        if (closing == 0L) return
        recordHealth(closing, fromClose = true)
        SilentKeepAlive.release()
        UsbHintSession.stop(closing)
        handle = 0
        runCatching { UsbDirectNative.requestFence(closing) }
        val closedAt = android.os.SystemClock.elapsedRealtime()
        val handback = FutureTask { finishClose(closing, closedAt) }
        closingSince[usbDeviceId] = closedAt
        Thread(handback, "ReChord-USB-Handback").apply { isDaemon = true }.start()
        try {
            handback.get(HANDBACK_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            com.argon.luvionxt.data.AppDiagnostics.recordUsb("USB handback still running after $HANDBACK_TIMEOUT_MS ms")
            latch(FailureKind.TIMEOUT, "USB handback timed out")
        } catch (_: ExecutionException) {
            latch(FailureKind.IO, "USB handback failed")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            latch(FailureKind.IO, "USB handback interrupted")
        }
    }

    private fun finishClose(closing: Long, closedAt: Long) {
        try {
            val volume = volumeControl
            if (volume == null) {
                confirmClose(closing)
            } else synchronized(volume) {
                // Stop sending audio before opening the DAC up for Android's driver.
                val restored = !detached && runCatching {
                    val fenced = UsbDirectNative.fence(closing)
                    updateConfirmed(UsbDirectNative.frames(closing))
                    fenced && volume.release(control, releaseLevel).let { true }
                }.getOrDefault(false)
                confirmClose(closing)
                if (!restored && !detached) {
                    // The Java descriptor is still open after libusb releases its interfaces.
                    runCatching {
                        val direct = UsbControl { input, request, value, index, data ->
                            val transferred = connection.controlTransfer(
                                if (input) 0xA1 else 0x21, request, value, index, data, data.size, 250,
                            )
                            check(transferred == data.size) { "USB volume control transfer failed" }
                        }
                        volume.release(direct, releaseLevel)
                    }.onFailure { error ->
                        if (!detached) {
                            val detail = OutputDiagnostics.sanitize(error.message ?: error.javaClass.simpleName, 160)
                            com.argon.luvionxt.data.AppDiagnostics.recordUsb(
                                "USB volume handoff skipped on $usbIds: $detail",
                            )
                        }
                    }
                }
            }
        } finally {
            try {
                connection.close()
            } finally {
                // Only this release's own mark: a stream opened in between may
                // already be closing and has put its own there.
                closingSince.remove(usbDeviceId, closedAt)
                leasedDevices.remove(usbDeviceId)
            }
        }
    }

    private fun confirmClose(closing: Long) = updateConfirmed(UsbDirectNative.close(closing))

    private fun updateConfirmed(confirmed: Long) {
        lastFrames = confirmed.coerceIn(lastFrames, acceptedFrames)
    }

    private fun readFailure(): TransportFailure? =
        if (detached) latch(FailureKind.ROUTE_CHANGED, "USB device disconnected") else failure

    private fun latch(kind: FailureKind, message: String): TransportFailure =
        failure ?: TransportFailure(kind, message).also { failure = it }

    private inline fun runNative(checkFailure: Boolean = true, block: () -> Unit): Boolean {
        if (handle == 0L || (checkFailure && readFailure() != null)) return false
        return try {
            block()
            true
        } catch (error: IllegalStateException) {
            latch(FailureKind.IO, error.message ?: "USB output failed")
            false
        }
    }

    companion object {
        private const val MAX_WRITE = 256 * 1024
        private const val HANDBACK_TIMEOUT_MS = 850L
        private val leasedDevices = ConcurrentHashMap.newKeySet<Int>()

        /** When each DAC's release started, while it is still finishing in the background. */
        private val closingSince = ConcurrentHashMap<Int, Long>()

        /** How long an open waits for a release in progress before the DAC counts as busy. */
        const val CLOSING_WAIT_MS = 3_000L

        const val CLOSING_MESSAGE = "usb_closing"
        const val CANNOT_OPEN_MESSAGE = "cannot_open_usb"
        private const val CANNOT_OPEN_RETRY_MS = 1_000L
        private val openRetrySince = ConcurrentHashMap<Int, Long>()

        /**
         * Attached USB device IDs whose UAC2/UAC1 Feature Unit rejected hardware volume
         * verification. Keyed by Android's per-attachment `UsbDevice.deviceId` so
         * subsequent opens (e.g. uncached track resolution or rate switches) skip repeat
         * failing probes and preserve the listener's saved software volume.
         */
        private val hardwareVolumeRejected = ConcurrentHashMap.newKeySet<Int>()
        private val hardwareVolumeFailures = ConcurrentHashMap<Int, Int>()

        /** Classifies native worker exits so physical USB unplugs do not report as I/O faults. */
        internal fun classifyWorkerFailure(cause: String): FailureKind {
            val lower = cause.lowercase(java.util.Locale.ROOT)
            return if ("disconnected" in lower || "no_device" in lower) {
                FailureKind.ROUTE_CHANGED
            } else {
                FailureKind.IO
            }
        }

        /**
         * Per-attachment xHCI safe ring-slot ceiling learned from transfer/submit faults
         * (keyed by Android UsbDevice.deviceId; cleared on physical unplug or DAC reset).
         * [ringResetEpoch] prevents a closing transport from writing back a pre-reset cap.
         */
        private val learnedRingCeilings = ConcurrentHashMap<Int, Int>()
        private val ringResetEpoch = java.util.concurrent.atomic.AtomicInteger(0)

        internal fun learnedRingCeiling(deviceId: Int): Int = learnedRingCeilings[deviceId] ?: 0

        internal fun recordLearnedRingCeiling(deviceId: Int, ceiling: Int, epoch: Int = ringResetEpoch.get()) {
            if (ceiling <= 0 || ceiling >= UsbDirectNative.TARGET_SLOTS) return
            if (epoch != ringResetEpoch.get()) return
            learnedRingCeilings.compute(deviceId) { _, current ->
                if (epoch != ringResetEpoch.get()) current
                else if (current != null && current in 1..ceiling) current
                else ceiling
            }
        }

        internal fun resetLearnedRingCeiling() {
            ringResetEpoch.incrementAndGet()
            learnedRingCeilings.clear()
        }

        internal fun clearDeviceSession(deviceId: Int) {
            hardwareVolumeRejected.remove(deviceId)
            hardwareVolumeFailures.remove(deviceId)
            openRetrySince.remove(deviceId)
            learnedRingCeilings.remove(deviceId)
        }

        private fun isPermanentVolumeRejection(error: Exception): Boolean {
            if (error !is IllegalStateException) return false
            val msg = error.message.orEmpty()
            return msg.startsWith("Invalid USB volume range") ||
                msg.startsWith("Unsupported USB volume ranges") ||
                msg.startsWith("USB volume read-back mismatch")
        }

        internal data class OpenedVolume(
            val control: UsbVolume.Volume?,
            val startLevel: Float,
        )

        internal fun openVolume(
            deviceId: Int,
            usbIds: String,
            feature: UsbVolume.Feature?,
            control: UsbControl,
            savedLevel: (VolumeKind) -> Float?,
            settle: (() -> Unit)? = null,
            recordDiagnostic: (String) -> Unit = com.argon.luvionxt.data.AppDiagnostics::recordUsb,
        ): OpenedVolume {
            if (feature == null || hardwareVolumeRejected.contains(deviceId)) {
                return OpenedVolume(
                    control = null,
                    startLevel = DacMemory.startLevel(savedLevel(VolumeKind.DIRECT_SOFTWARE)),
                )
            }
            val hwStart = DacMemory.startLevel(savedLevel(VolumeKind.DIRECT_HARDWARE))
            return try {
                val opened = if (settle != null) {
                    UsbVolume.Volume.open(control, feature, settle)
                } else {
                    UsbVolume.Volume.open(control, feature)
                }
                val applied = opened.start(control, hwStart, fallback = DacMemory.START_CAP)
                hardwareVolumeFailures.remove(deviceId)
                OpenedVolume(control = opened, startLevel = applied)
            } catch (error: Exception) {
                val permanent = isPermanentVolumeRejection(error)
                val failures = hardwareVolumeFailures.merge(deviceId, 1, Int::plus) ?: 1
                if (permanent || failures >= 2) {
                    hardwareVolumeRejected.add(deviceId)
                }
                val detail = OutputDiagnostics.sanitize(error.message ?: error.javaClass.simpleName, 160)
                recordDiagnostic("USB hardware volume unsupported on $usbIds: $detail; using software volume")
                val savedSw = DacMemory.startLevel(savedLevel(VolumeKind.DIRECT_SOFTWARE))
                // On a transient/non-permanent failure, a channel may have been left at an
                // unconfirmed hardware level — keep the START_CAP safety margin until confirmed.
                val safeLevel = if (permanent) savedSw else minOf(savedSw, DacMemory.START_CAP)
                OpenedVolume(
                    control = null,
                    startLevel = safeLevel,
                )
            }
        }

        /** The native error when the DAC's clock lists no range holding the rate. */
        const val RATE_NOT_OFFERED = "USB rate not offered"

        /** A parked DAC could not move to the next format. */
        const val RETUNE_FAILED = "usb_retune_failed"

        /**
         * The failure for an open that finds the DAC leased. While the previous
         * stream is still being released the DAC comes back by itself, so the
         * open waits for it and is not held against Direct USB; once that has
         * gone on past [CLOSING_WAIT_MS] the DAC is truly busy and the ladder
         * moves on, so a release that never finishes cannot hold playback.
         */
        internal fun busyFailure(closingSinceMs: Long?, nowMs: Long): BitPerfectTransportException =
            if (closingSinceMs != null && nowMs - closingSinceMs < CLOSING_WAIT_MS) {
                BitPerfectTransportException(CLOSING_MESSAGE, awaitsHandback = true, retrySame = true)
            } else {
                BitPerfectTransportException("usb_busy")
            }
        private const val PROGRESS_TIMEOUT_NS = 2_500_000_000L

        private fun nativeControl(nativeHandle: Long): UsbControl = UsbControl { input, request, value, index, data ->
            val reply = UsbDirectNative.control(nativeHandle, input, request, value, index, data)
            if (input) reply.copyInto(data)
        }

        fun open(
            manager: UsbManager,
            device: UsbDevice,
            rate: Int,
            channels: Int,
            sourceBits: Int,
            convert: Boolean,
            allowFixedVolume: Boolean,
            savedLevel: (VolumeKind) -> Float?,
            softwareVolume: Boolean,
            keepAliveSpeaker: AudioDeviceInfo? = null,
            widerFirst: Boolean = false,
        ): UsbDirectTransport {
            if (!leasedDevices.add(device.deviceId)) {
                throw busyFailure(closingSince[device.deviceId], android.os.SystemClock.elapsedRealtime())
            }
            val connection = try {
                manager.openDevice(device) ?: run {
                    val stillAttached = UsbDirectDevices.audioDevice(manager) != null
                    val now = android.os.SystemClock.elapsedRealtime()
                    val firstAt = if (stillAttached) {
                        openRetrySince.putIfAbsent(device.deviceId, now) ?: now
                    } else {
                        openRetrySince.remove(device.deviceId)
                        0L
                    }
                    val canRetry = stillAttached && now - firstAt < CANNOT_OPEN_RETRY_MS
                    if (!canRetry) openRetrySince.remove(device.deviceId)
                    throw BitPerfectTransportException(
                        CANNOT_OPEN_MESSAGE,
                        awaitsHandback = canRetry,
                        retrySame = canRetry,
                    )
                }
            } catch (error: Exception) {
                leasedDevices.remove(device.deviceId)
                throw error
            }
            openRetrySince.remove(device.deviceId)
            var handle = 0L
            var claimed = false
            try {
                val raw = connection.rawDescriptors ?: throw BitPerfectTransportException("no_descriptors")
                val usbIds = "${UsbDescriptors.hex4(device.vendorId)}:${UsbDescriptors.hex4(device.productId)}"
                com.argon.luvionxt.data.AppDiagnostics.noteUsbOpen(
                    "usb=$usbIds request ${rate}Hz/${sourceBits}bit convert=${if (convert) "yes" else "no"}",
                    usbIds,
                ) {
                    runCatching { UsbDescriptors.parse(raw).summary() }.getOrDefault("descriptors unreadable")
                }
                val supported = plans(raw, rate, channels, sourceBits, convert, widerFirst)
                if (supported.isEmpty()) throw BitPerfectTransportException("format", kind = FailureKind.FORMAT_REJECTED)
                val plans = if (softwareVolume || allowFixedVolume) supported else supported.filter { plan ->
                    UsbVolume.feature(raw, plan.alternate.control, plan.alternate.terminal, plan.format.channels) != null
                }
                if (plans.isEmpty()) throw BitPerfectTransportException("volume_unavailable")
                // A native open that fails may already have detached Android's driver.
                claimed = true
                handle = try {
                    UsbDirectNative.open(
                        connection.fileDescriptor,
                        UsbDirectNative.encode(plans),
                        learnedRingCeiling(device.deviceId),
                    )
                } catch (error: IllegalStateException) {
                    // The native message is `<reason>` or `<reason> | <attempts>`; the reason decides.
                    when (OutputDiagnostics.splitNative(error.message).first) {
                        "USB startup timed out" ->
                            throw BitPerfectTransportException("usb_startup_timeout", error, FailureKind.IO)
                        // The DAC said its clock lacks the rate: not worth another try at it.
                        RATE_NOT_OFFERED ->
                            throw BitPerfectTransportException("format", error, FailureKind.FORMAT_REJECTED)
                    }
                    throw BitPerfectTransportException("unsupported", error)
                }
                val plan = plans[UsbDirectNative.chosen(handle)]
                val control = nativeControl(handle)
                val feature = UsbVolume.feature(raw, plan.alternate.control, plan.alternate.terminal, plan.format.channels)
                if (feature == null && !allowFixedVolume && !softwareVolume) {
                    throw BitPerfectTransportException("volume_unavailable")
                }
                // The starting level is in place before any audio. A DAC whose own
                // volume cannot be read, set or confirmed gets the app's instead,
                // remembering the rejection for this attachment and preserving saved
                // software volume across fresh opens.
                val openedVolume = openVolume(
                    deviceId = device.deviceId,
                    usbIds = usbIds,
                    feature = feature,
                    control = control,
                    savedLevel = savedLevel,
                )
                val volume = openedVolume.control
                val startLevel = openedVolume.startLevel
                return UsbDirectTransport(
                    connection = connection,
                    handle = handle,
                    usbDeviceId = device.deviceId,
                    deviceName = device.productName?.takeIf { it.isNotBlank() } ?: "USB audio",
                    plan = plan,
                    volumeControl = volume,
                    softwareVolume = volume == null,
                    initialLevel = startLevel,
                    keepAliveSpeaker = keepAliveSpeaker,
                    volumeFeature = feature,
                    usbIds = usbIds,
                )
            } catch (error: Throwable) {
                try {
                    if (handle != 0L) runCatching { UsbDirectNative.close(handle) }
                    runCatching { connection.close() }
                } finally {
                    leasedDevices.remove(device.deviceId)
                }
                if (error is BitPerfectTransportException) {
                    if (!claimed) throw error
                    throw BitPerfectTransportException(
                        error.message.orEmpty(), error.cause, error.kind, awaitsHandback = true,
                    )
                }
                if (error is Exception || error is UnsatisfiedLinkError) {
                    throw BitPerfectTransportException("unsupported", error, awaitsHandback = claimed)
                }
                throw error
            }
        }

        internal fun setupLabelOf(plan: UsbDescriptors.Plan): String {
            val a = plan.alternate
            val f = plan.format
            val sync = when ((plan.data.attributes shr 2) and 3) {
                1 -> "async"
                2 -> "adaptive"
                3 -> "sync"
                else -> "none"
            }
            return "alt ${a.alternate}, ${f.sampleRate}Hz ${f.bits}-bit in ${f.subslot}-byte container, " +
                "${if (a.uac2) "UAC2" else "UAC1"}, sync=$sync, selectors=${a.selectors.size}, " +
                "multiplied=${if (a.multiplied) "yes" else "no"}, feedback=${if (plan.feedback != null) "yes" else "no"}"
        }

        private fun featureOf(raw: ByteArray, plan: UsbDescriptors.Plan): UsbVolume.Feature? =
            UsbVolume.feature(raw, plan.alternate.control, plan.alternate.terminal, plan.format.channels)

        /**
         * Every way the attached DAC could carry this stream, best first; only
         * unchanged without [convert]. With [widerFirst], used when Direct USB is
         * tried again after a failure, see [widerFirst].
         */
        fun plans(
            raw: ByteArray,
            rate: Int,
            channels: Int,
            sourceBits: Int,
            convert: Boolean,
            widerFirst: Boolean = false,
        ): List<UsbDescriptors.Plan> {
            val device = try {
                UsbDescriptors.parse(raw)
            } catch (_: UsbDescriptors.MalformedDescriptorException) {
                return emptyList()
            }
            val all = UsbDescriptors.dacFormats(device, rate, channels, sourceBits, convert)
                .mapNotNull { (alternate, format) -> UsbDescriptors.plan(alternate, format) }
            return (if (widerFirst) widerFirst(all) else all).take(32)
        }

        /**
         * Puts [current] first when it is among [candidates] and holds every bit
         * of the source: a 24-bit stream followed by a 16-bit track at the same
         * rate keeps its setup, so the DAC has nothing to switch.
         */
        internal fun keepCurrent(
            current: UsbDescriptors.Plan,
            candidates: List<UsbDescriptors.Plan>,
            sourceBits: Int,
        ): List<UsbDescriptors.Plan> =
            if (current in candidates && current.format.bits >= sourceBits) {
                listOf(current) + (candidates - current)
            } else {
                candidates
            }

        /**
         * Moves the next wider container at the first choice's rate ahead of it,
         * when one holds every bit it did: padding is lossless, and some DACs
         * stream reliably only on their wider setting. Order is otherwise kept.
         */
        internal fun widerFirst(plans: List<UsbDescriptors.Plan>): List<UsbDescriptors.Plan> {
            val first = plans.firstOrNull() ?: return plans
            val wider = plans.firstOrNull {
                it.format.sampleRate == first.format.sampleRate &&
                    it.format.channels == first.format.channels &&
                    it.format.encoding == first.format.encoding &&
                    it.format.subslot > first.format.subslot &&
                    it.format.bits >= first.format.bits
            } ?: return plans
            return listOf(wider) + (plans - wider)
        }
    }
}

/**
 * Tracks Direct USB frame confirmation timeouts while distinguishing an OS scheduler
 * freeze (where `healthCheck()` itself was delayed by >1 s before waking up) from a
 * genuinely hung or unplugged DAC. Re-anchoring on wake-up is capped so a truly dead
 * device still times out cleanly.
 */
internal class UsbProgressWatchdog(
    private val timeoutNs: Long = PROGRESS_TIMEOUT_NS,
    private val schedulerStallGapNs: Long = SCHEDULER_STALL_GAP_NS,
    private val maxConsecutiveStalls: Int = MAX_CONSECUTIVE_STALLS,
) {
    private var lastCheckNs = 0L
    private var progressNs = 0L
    private var consecutiveStalls = 0

    enum class TickResult { OK, STALL_REANCHORED, TIMED_OUT }

    fun reset(nowNs: Long) {
        progressNs = nowNs
        lastCheckNs = nowNs
        consecutiveStalls = 0
    }

    fun onTick(nowNs: Long, playing: Boolean, hasPendingFrames: Boolean, advanced: Boolean): TickResult {
        val gapNs = if (lastCheckNs > 0L) nowNs - lastCheckNs else 0L
        lastCheckNs = nowNs
        if (!playing || !hasPendingFrames) {
            progressNs = nowNs
            consecutiveStalls = 0
            return TickResult.OK
        }
        if (advanced) {
            progressNs = nowNs
            consecutiveStalls = 0
            return TickResult.OK
        }
        if (progressNs == 0L) {
            progressNs = nowNs
            return TickResult.OK
        }
        if (gapNs > schedulerStallGapNs && consecutiveStalls < maxConsecutiveStalls) {
            consecutiveStalls++
            progressNs = nowNs
            return TickResult.STALL_REANCHORED
        }
        return if (nowNs - progressNs >= timeoutNs) TickResult.TIMED_OUT else TickResult.OK
    }

    companion object {
        const val PROGRESS_TIMEOUT_NS = 2_500_000_000L
        const val SCHEDULER_STALL_GAP_NS = 1_000_000_000L
        const val MAX_CONSECUTIVE_STALLS = 2
    }
}

/**
 * Shared muted looping static AudioTrack active only while Direct USB is playing.
 * Created once and pinned to the built-in speaker so AudioFlinger is never churned
 * across sample-rate switches, while keeping Android 14+ (API 34+) and OEM schedulers
 * (e.g., Vivo OriginOS) aware that media playback is active during app switches or
 * screen-off transitions.
 */
internal object SilentKeepAlive {
    private val executor = java.util.concurrent.Executors.newSingleThreadExecutor {
        Thread(it, "ReChord-keepalive").apply { isDaemon = true }
    }
    @Volatile private var unsupported = false
    @Volatile private var stallDetected = false
    private var track: AudioTrack? = null

    /**
     * Android 14+ (API 34+) App Freezer / background cgroup throttling can stall
     * Direct USB workers when AudioFlinger sees no active AudioTrack during
     * background or screen-off transitions; start proactively on API 34+ and on
     * vivo/iQOO devices instead of waiting for the first multi-second stall.
     */
    internal fun shouldStartProactively(sdkInt: Int, manufacturer: String): Boolean =
        sdkInt >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            manufacturer.equals("vivo", ignoreCase = true) ||
            manufacturer.equals("iqoo", ignoreCase = true)

    fun enableOnSchedulerStall(speaker: AudioDeviceInfo?) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        if (stallDetected) return
        stallDetected = true
        start(speaker)
    }

    fun start(speaker: AudioDeviceInfo?) {
        if (!shouldStartProactively(android.os.Build.VERSION.SDK_INT, android.os.Build.MANUFACTURER) &&
            !stallDetected
        ) return
        if (unsupported) return
        if (speaker == null) return
        executor.execute {
            runCatching {
                if (unsupported) return@execute
                val active = track ?: createTrack(speaker)?.also { track = it } ?: run {
                    unsupported = true
                    return@execute
                }
                if (active.playState != AudioTrack.PLAYSTATE_PLAYING) {
                    active.play()
                    if (active.playState != AudioTrack.PLAYSTATE_PLAYING) {
                        runCatching { active.release() }
                        track = null
                        unsupported = true
                        com.argon.luvionxt.data.AppDiagnostics.recordUsb(
                            "USB keep-alive track did not enter PLAYING state; disabling",
                        )
                    }
                }
            }.onFailure {
                runCatching { track?.release() }
                track = null
                unsupported = true
                Log.w("UsbDirectTransport", "SilentKeepAlive start failed; disabling", it)
                com.argon.luvionxt.data.AppDiagnostics.recordUsb(
                    "USB keep-alive start failed: ${OutputDiagnostics.sanitize(it.message ?: it.javaClass.simpleName, 120)}",
                )
            }
        }
    }

    fun pause() {
        if (unsupported) return
        executor.execute {
            runCatching {
                track?.takeIf { it.playState == AudioTrack.PLAYSTATE_PLAYING }?.pause()
            }
        }
    }

    /** Releases the native AudioTrack when Direct USB closes so no AudioFlinger slot stays pinned. */
    fun release() {
        executor.execute {
            val active = track ?: return@execute
            track = null
            runCatching {
                if (active.playState == AudioTrack.PLAYSTATE_PLAYING) active.pause()
            }
            runCatching { active.release() }
        }
    }

    private fun createTrack(speaker: AudioDeviceInfo): AudioTrack? {
        val sampleRate = 48_000
        val minBytes = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(0)
        val rawBytes = maxOf(minBytes, (sampleRate / 5) * 2)
        val bytes = (rawBytes + 1) and 1.inv()
        val frames = bytes / 2
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(bytes)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        return try {
            if (t.state == AudioTrack.STATE_UNINITIALIZED) {
                Log.w("UsbDirectTransport", "SilentKeepAlive track uninitialized (bytes=$bytes)")
                t.release()
                return null
            }
            val written = t.write(ByteArray(bytes), 0, bytes)
            if (written != bytes || t.state != AudioTrack.STATE_INITIALIZED) {
                Log.w("UsbDirectTransport", "SilentKeepAlive track failed after write (written=$written/$bytes, state=${t.state})")
                t.release()
                return null
            }
            if (!t.setPreferredDevice(speaker)) {
                Log.w("UsbDirectTransport", "SilentKeepAlive failed to pin built-in speaker; skipping")
                t.release()
                return null
            }
            val loopStatus = t.setLoopPoints(0, frames, -1)
            if (loopStatus != AudioTrack.SUCCESS) {
                Log.w("UsbDirectTransport", "SilentKeepAlive setLoopPoints failed: $loopStatus")
                t.release()
                return null
            }
            t.setVolume(0f)
            Log.i("UsbDirectTransport", "SilentKeepAlive pinned to built-in speaker (frames=$frames, bytes=$bytes)")
            t
        } catch (e: Throwable) {
            runCatching { t.release() }
            throw e
        }
    }
}

/**
 * Best-effort Android ADPF (API 31+) PerformanceHintManager session for the Direct USB
 * native worker and ExoPlayer feeder thread. Keeps Android 14-17 schedulers from clamping
 * USB audio threads into starved background CPU quotas when the user alt-tabs away,
 * without waking the internal speaker amplifier.
 */
private object UsbHintSession {
    private const val TARGET_WORK_NS = 4_000_000L
    private const val PULSE_INTERVAL_NS = 200_000_000L
    private val lock = Any()
    private var session: android.os.PerformanceHintManager.Session? = null
    private var ownerHandle: Long = 0L
    private var activeTids: IntArray = IntArray(0)
    private var lastPulseNs = 0L
    private var lastUnderruns = 0

    fun start(handle: Long, feederTid: Int) {
        if (android.os.Build.VERSION.SDK_INT < 31 || handle == 0L) return
        val context = UsbDirectDevices.applicationContext() ?: return
        val workerTid = runCatching { UsbDirectNative.workerTid(handle) }.getOrDefault(0)
        val tids = intArrayOf(workerTid, feederTid).filter { it > 0 }.distinct().toIntArray()
        if (tids.isEmpty()) return
        synchronized(lock) {
            if (session != null && ownerHandle == handle && activeTids.contentEquals(tids)) return
            closeLocked()
            runCatching {
                val mgr = context.getSystemService(android.os.PerformanceHintManager::class.java) ?: return@runCatching
                session = mgr.createHintSession(tids, TARGET_WORK_NS)
                ownerHandle = handle
                activeTids = tids
                lastPulseNs = 0L
                lastUnderruns = 0
            }
        }
    }

    fun pulse(handle: Long, nowNs: Long, underruns: Int) {
        if (android.os.Build.VERSION.SDK_INT < 31 || handle == 0L) return
        synchronized(lock) {
            val active = session ?: return
            if (ownerHandle != handle) return
            val underrunGrew = underruns > lastUnderruns
            if (!underrunGrew && nowNs - lastPulseNs < PULSE_INTERVAL_NS) return
            lastPulseNs = nowNs
            lastUnderruns = underruns
            val measuredNs = runCatching { UsbDirectNative.workNs(handle) }.getOrDefault(0L)
            val reportNs = when {
                underrunGrew -> maxOf(measuredNs, TARGET_WORK_NS + 1_500_000L)
                measuredNs > 0L -> measuredNs
                else -> return
            }
            runCatching { active.reportActualWorkDuration(reportNs) }
        }
    }

    fun stop(handle: Long) {
        if (android.os.Build.VERSION.SDK_INT < 31 || handle == 0L) return
        synchronized(lock) {
            if (ownerHandle == handle) closeLocked()
        }
    }

    private fun closeLocked() {
        val current = session ?: return
        session = null
        ownerHandle = 0L
        activeTids = IntArray(0)
        runCatching { current.close() }
    }
}

/** The native self-heal counters, in the order `stats` returns them. */
internal data class UsbHealth(
    val recoveries: Int,
    val lastReason: Int,
    val lastRecoveryMs: Int,
    val lastReady: Int,
    val rateCheck: Int,
    val layoutShift: Int,
    val reprogrammed: Int,
    val underruns: Int,
    val ringCaps: Int,
    /** Feedback reads far from the rate set, and the last as a thousandths ratio of nominal. */
    val feedbackOff: Int = 0,
    val feedbackRatioMilli: Int = 0,
    /** Transfers held silent while the clock looked suspect. */
    val clockHolds: Int = 0,
    /** Last native USB fault detail (URB status, 100+packet status, 200 short OUT, <0 libusb submit error). */
    val lastFaultDetail: Int = 0,
    /** Active xHCI transfer ring slot budget. */
    val activeSlots: Int = 0,
    /** Locked xHCI transfer ring slot ceiling. */
    val ringCeiling: Int = 0,
    /** Isochronous packets absorbed on soft single-packet glitches without alt-0 teardown. */
    val softGlitches: Int = 0,
) {
    /** A recovery ran, a soft iso fault stepped down the ring, or the clock/feedback needed more than the plain path. */
    val needsLine: Boolean
        get() = recoveries > 0 || lastFaultDetail != 0 || softGlitches > 0 || rateCheck >= 2 || layoutShift > 0 || reprogrammed > 0

    fun line(): String {
        val base = "USB self-heal: recoveries=$recoveries, reason=${reasonName(lastReason)}, " +
            "took=${lastRecoveryMs}ms, clockReady=${when (lastReady) { 1 -> "yes"; else -> "no" }}, " +
            "rateCheck=${rateCheckName(rateCheck)}, layoutShift=$layoutShift, reprogrammed=$reprogrammed"
        val extras = buildString {
            if (lastFaultDetail != 0) append(", detail=${faultDetailName(lastFaultDetail)}")
            if (activeSlots > 0 || ringCeiling > 0) append(", slots=$activeSlots/$ringCeiling")
            if (softGlitches > 0) append(", glitches=$softGlitches")
        }
        return base + extras
    }

    companion object {
        const val UNDERRUN_REPORT = 3
        const val FEEDBACK_OFF_REPORT = 5
        /** Played frames over wall time must stay within this of the rate set. */
        const val SPEED_TOLERANCE = 0.03
        const val SPEED_WINDOW_NS = 4_000_000_000L
        /** Elapsed beyond [SPEED_WINDOW_NS] indicates a scheduler/process freeze rather than clock drift. */
        const val STALL_EXCESS_NS = 1_500_000_000L

        fun speedDetailSuffix(health: UsbHealth, hasFeedback: Boolean = true): String {
            val feedbackText = when {
                !hasFeedback -> "none"
                health.feedbackOff > 0 && health.feedbackRatioMilli > 0 ->
                    "${health.feedbackRatioMilli / 1000}.${(health.feedbackRatioMilli % 1000).toString().padStart(3, '0')} of nominal (${health.feedbackOff} off)"
                health.feedbackOff > 0 -> "${health.feedbackOff} off"
                else -> "ok"
            }
            return ", feedback $feedbackText, ${health.underruns} underruns"
        }

        /** Played frames per second over the window, as a fraction of the rate set. */
        fun speedRatio(frames: Long, elapsedNs: Long, rate: Int): Double =
            if (elapsedNs <= 0 || rate <= 0) 1.0 else frames * 1e9 / elapsedNs / rate
        /** The leading counters that describe a self-heal; the rest are quality counters. */
        const val HEAL_INTS = 7

        fun of(values: IntArray): UsbHealth {
            fun at(i: Int) = values.getOrElse(i) { 0 }
            return UsbHealth(
                at(0), at(1), at(2), at(3), at(4), at(5), at(6), at(7), at(8), at(9), at(10), at(11),
                at(12), at(13), at(14), at(15),
            )
        }

        fun faultDetailName(code: Int): String = when {
            code == 200 -> "short_out"
            code in 101..109 -> "pkt_${transferStatusName(code - 100)}"
            code in 1..9 -> "urb_${transferStatusName(code)}"
            code < 0 -> "submit_${libusbErrorName(code)}"
            else -> "none"
        }

        private fun transferStatusName(status: Int): String = when (status) {
            1 -> "ERROR"
            2 -> "TIMED_OUT"
            3 -> "CANCELLED"
            4 -> "STALL"
            5 -> "NO_DEVICE"
            6 -> "OVERFLOW"
            else -> status.toString()
        }

        private fun libusbErrorName(error: Int): String = when (error) {
            -1 -> "IO"
            -2 -> "INVALID_PARAM"
            -3 -> "ACCESS"
            -4 -> "NO_DEVICE"
            -5 -> "NOT_FOUND"
            -6 -> "BUSY"
            -7 -> "TIMEOUT"
            -8 -> "OVERFLOW"
            -9 -> "PIPE"
            -10 -> "INTERRUPTED"
            -11 -> "NO_MEM"
            -12 -> "NOT_SUPPORTED"
            -99 -> "OTHER"
            else -> error.toString()
        }

        fun reasonName(code: Int) = when (code) {
            1 -> "transfer_error"
            2 -> "submit_failed"
            3 -> "queue_empty"
            4 -> "feedback_transfer_failed"
            5 -> "clock_looked_off"
            6 -> "clock_rate_changed"
            else -> "none"
        }

        fun rateCheckName(code: Int) = when (code) {
            1 -> "matched"
            2 -> "unreadable"
            3 -> "wrong"
            else -> "none"
        }
    }
}

/**
 * Judges played frames against wall time on a steady stream only. It arms on the first confirmed
 * advance (the worker holds silence while priming, 250-350 ms), waits [WARMUP_NS] more, then measures
 * one [UsbHealth.SPEED_WINDOW_NS] window. Any pause, flush, drain or counter change resets it.
 */
internal class SpeedWindow {
    data class Result(
        val ratio: Double,
        val elapsedNs: Long,
        val frames: Long = 0L,
        val stalled: Boolean = false,
    )

    private var armedNs = 0L
    private var sinceNs = 0L
    private var fromFrames = 0L

    fun reset() {
        armedNs = 0L
        sinceNs = 0L
    }

    fun tick(nowNs: Long, confirmed: Long, advanced: Boolean, steady: Boolean, rate: Int): Result? {
        if (!steady) {
            reset()
            return null
        }
        if (sinceNs == 0L) {
            if (armedNs == 0L) {
                if (advanced) armedNs = nowNs
                return null
            }
            if (nowNs - armedNs < WARMUP_NS) return null
            sinceNs = nowNs
            fromFrames = confirmed
            return null
        }
        val elapsed = nowNs - sinceNs
        if (elapsed < UsbHealth.SPEED_WINDOW_NS) return null
        val frames = confirmed - fromFrames
        val stalled = elapsed > UsbHealth.SPEED_WINDOW_NS + UsbHealth.STALL_EXCESS_NS
        val ratio = UsbHealth.speedRatio(frames, elapsed, rate)
        sinceNs = nowNs
        fromFrames = confirmed
        return Result(ratio, elapsed, frames, stalled = stalled)
    }

    private companion object {
        const val WARMUP_NS = 1_000_000_000L
    }
}
