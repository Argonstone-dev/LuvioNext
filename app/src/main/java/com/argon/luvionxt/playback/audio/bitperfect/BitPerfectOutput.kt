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

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.media.AudioManager
import android.os.Build
import android.util.Log
import com.argon.luvionxt.BuildConfig
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.data.settings.BitPerfectMode
import com.argon.luvionxt.playback.AudioRouting
import com.argon.luvionxt.playback.audio.bitperfect.route.AndroidUsbSnapshot
import com.argon.luvionxt.playback.audio.bitperfect.route.AndroidWarmup
import com.argon.luvionxt.playback.audio.bitperfect.route.DeviceProfiles
import com.argon.luvionxt.playback.audio.bitperfect.route.DeviceSnapshot
import com.argon.luvionxt.playback.audio.bitperfect.route.OutputRoutePlanner
import com.argon.luvionxt.playback.audio.bitperfect.route.OutputSupervisor
import com.argon.luvionxt.playback.audio.bitperfect.route.RouteCandidate
import com.argon.luvionxt.playback.audio.bitperfect.route.RouteMemory
import com.argon.luvionxt.playback.audio.bitperfect.route.RoutePlan
import com.argon.luvionxt.playback.audio.bitperfect.route.RoutingInputs
import com.argon.luvionxt.playback.audio.bitperfect.route.SettingsSnapshot
import com.argon.luvionxt.playback.audio.bitperfect.route.SkipReason
import com.argon.luvionxt.playback.audio.bitperfect.route.StreamFormat
import com.argon.luvionxt.playback.audio.bitperfect.route.UsbArrival
import com.argon.luvionxt.playback.audio.bitperfect.route.UsbDirectSnapshot
import com.argon.luvionxt.playback.audio.bitperfect.route.WiredSnapshot
import com.argon.luvionxt.playback.audio.bitperfect.usb.UsbDescriptors
import com.argon.luvionxt.playback.audio.bitperfect.usb.UsbDirectDevices
import com.argon.luvionxt.playback.audio.bitperfect.usb.UsbDirectTransport
import com.argon.luvionxt.playback.audio.bitperfect.usb.UsbVolume
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What a [BitPerfectAudioSink] asks of [BitPerfectOutput], kept narrow so a test can stand in for it. */
internal interface BitPerfectOutputs {
    fun canOpen(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any): Boolean

    fun open(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any): BitPerfectTransport

    fun release(requester: Any)

    fun publish(status: BitPerfectOutput.Status, requester: Any)

    fun publishIdle(requester: Any)

    fun isPolicyCurrent(transport: BitPerfectTransport): Boolean = true

    /** What changed under [transport], for the log; null while its policy still holds. */
    fun policyChange(transport: BitPerfectTransport): String? =
        if (isPolicyCurrent(transport)) null else "unknown"

    /** A new stream may try every candidate again. */
    fun newStream() = Unit

    /**
     * Records that [transport] failed. True when another candidate remains, so
     * the sink should release this one and [open] again.
     */
    fun recover(transport: BitPerfectTransport, reason: TransportFailure, requester: Any): Boolean = false

    fun reportAndroidMixerFallback(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any) = Unit

    /** See [BitPerfectOutput.normalOutputPending]. */
    fun normalOutputPending(): Boolean

    /**
     * Whether the reopen after a failure must still wait. Direct USB tried again
     * on the same DAC waits only a short settle; anything else waits for
     * [normalOutputPending].
     */
    fun reopenPending(): Boolean = normalOutputPending()

    /** Called when [BitPerfectAudioSink] stops waiting to reopen at the failover time limit. */
    fun onFailoverTimeout(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any) = Unit

    /** The volume the sink must apply to [transport]'s samples; null when it applies none. */
    fun softwareLevel(transport: BitPerfectTransport): Float? = null

    /** Linear gain the sink must apply to [transport]'s samples; null when it applies none. */
    fun softwareGain(transport: BitPerfectTransport): Double? =
        softwareLevel(transport)?.let(BitPerfectPcm::softwareGain)

    /** The share of the signal let through on [transport] while Android's volume cannot be lowered. */
    fun reductionGain(transport: BitPerfectTransport): Float = 1f

    /** The same for normal output. */
    fun normalReductionGain(): Float = 1f

    /** Silence to play on [transport] before the music; 0 when none is due. */
    fun leadInMs(transport: BitPerfectTransport): Int = 0

    /** The silence asked for on [transport] has been played through. */
    fun leadInPlayed(transport: BitPerfectTransport) = Unit

    /** The DAC may have switched away, so the next open is due its silence again. */
    fun forgetLeadIn() = Unit

    /**
     * Stops [requester]'s output but keeps the DAC claimed for its next open. True
     * when kept; otherwise the transport is still open, to be closed and released.
     */
    fun park(requester: Any): Boolean = false

    /** Gives back whatever [requester] left parked. */
    fun discardParked(requester: Any) = Unit

    /** Another app holds the audio, so an idle DAC is given up quickly. */
    fun audioTakenByAnotherApp(): Boolean = false

    /** Counts the listener's play and pause presses; see [FocusHandoff]. */
    fun listenerActions(): Int = 0
}

/**
 * Process-wide owner of the one exclusive output. [OutputRoutePlanner] decides
 * which outputs a stream may use and an [OutputSupervisor] per sink walks them;
 * this object gathers the device facts for the first and opens what the second
 * picks.
 *
 * Both crossfade players build a [BitPerfectAudioSink], but a DAC opened
 * bit-perfect has room for a single stream: Android's bit-perfect mixer
 * mutes everything else, and a claimed USB interface belongs to one handle.
 * Whichever sink opens first holds it until it releases; the other is told
 * no and stays on the ordinary path.
 *
 * A candidate that failed is remembered in [RouteMemory], so a track that keeps
 * failing is not retried on every buffer.
 */
internal object BitPerfectOutput {

    private const val TAG = "BitPerfectOutput"
    const val NO_ANDROID_MIXER_PROFILE = "no_android_mixer_profile"
    const val ANDROID_MIXER_FORMAT_MISMATCH = "android_mixer_format_mismatch"
    const val ANDROID_MIXER_REJECTED = "android_mixer_rejected"
    private const val MAX_RATE_ATTEMPTS = 3
    /** How long a stopped Direct USB stream may wait for the next one. */
    private const val PARK_MS = 1_500L
    private const val WIRED_ATTACHMENT = "wired:"
    private const val ANDROID_USB_ATTACHMENT = RouteMemory.ANDROID_ATTACHMENT

    data class Status(
        val active: Boolean = false,
        val driver: String? = null,
        val deviceName: String? = null,
        val sampleRateHz: Int = 0,
        val outputBits: Int = 0,
        val channelCount: Int = 0,
        val validOutputBits: Int = 0,
        val dacOutputVerified: Boolean = false,
        val sourceBits: Int = 0,
        val sourceRateHz: Int = 0,
        /** False once any sample of the current track had to be rounded. */
        val exact: Boolean = true,
        /**
         * The DAC can't take this track as it is, so it is being converted to
         * the best format the DAC has. Never [exact]: check this one first.
         */
        val dacLimited: Boolean = false,
        /** Why the last attempt fell back to normal output, if it did. */
        val fallbackReason: String? = null,
        val openingUsb: Boolean = false,
        val androidMixerOutputVerified: Boolean = false,
        val exclusiveOutputVerified: Boolean = false,
        val generation: Long? = null,
        val selectedVolumeMode: UsbVolumeMode? = null,
        val appliedGain: Float = 1f,
    )

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    private val _ready = MutableStateFlow(false)

    /**
     * Whether the selected mode has its device attached, so lossless tracks
     * will be going to the exclusive output: a USB DAC for either USB mode,
     * wired headphones for the built-in DAC. What settings fade and what
     * stops asking for Dolby Atmos follow this, not the bare mode — with the
     * mode on and nothing plugged in, everything plays as normal and should
     * look it.
     */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val _dacAttached = MutableStateFlow(false)

    /** Whether a USB DAC or a wired output that ReChord keeps settings for is plugged in. */
    val dacAttached: StateFlow<Boolean> = _dacAttached.asStateFlow()

    /** Only looks: safe to call from a screen, before playback has started anything. */
    fun refreshDacAttached(context: Context) {
        val audio = context.getSystemService(AudioManager::class.java)
        _dacAttached.value = UsbDirectDevices.manager(context)?.let(UsbDirectDevices::audioDevice) != null ||
            audio?.let(MixerTransport::usbDevice) != null ||
            audio?.let(ExclusiveTransport::wiredHiResDevice) != null
    }

    /** Fed by the session player; read by the sinks. */
    val focus = FocusHandoff()

    private var watching = false

    /** Starts following the attached devices; [refreshReady] covers the mode and USB. */
    @Synchronized
    fun watch(context: Context) {
        if (watching) return
        watching = true
        val app = context.applicationContext
        app.contentResolver.registerContentObserver(
            android.provider.Settings.System.CONTENT_URI,
            true,
            object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) = onMediaVolumeChanged(app)
            },
        )
        // Device changes are the playback service's to report, once it has noted
        // which output arrived: [refreshReady] depends on that order.
        refreshReady(app)
    }

    private var lastOutputMode: BitPerfectMode? = null
    private var lastAndroidUsbId: Int? = null
    @Volatile private var effectiveMode: BitPerfectMode = BitPerfectMode.OFF

    private const val ROUTE_CHECK_INTERVAL_MS = 1_000L
    private const val CAPABILITY_PREFS = "rechord_dac_capabilities"
    private const val MEMORY_PREFS = "rechord_dac_memory"
    private const val LEGACY_VOLUME_PREFIX = "usb_sw_vol_"
    private val probeExecutor = Executors.newSingleThreadExecutor { Thread(it, "ReChord-DAC-probe") }

    internal data class WiredCapabilities(
        val key: String,
        val aaudioExclusiveSupported: Boolean,
        val directRatesByDepth: Map<Int, Set<Int>>,
    )

    @Volatile private var wiredCapabilities: WiredCapabilities? = null
    @Volatile private var probingWiredKey: String? = null

    private val _usbHasHardwareVolume = MutableStateFlow(false)
    val usbHasHardwareVolume: StateFlow<Boolean> = _usbHasHardwareVolume.asStateFlow()

    private fun wiredKey(device: android.media.AudioDeviceInfo): String {
        val addr = if (Build.VERSION.SDK_INT >= 28) device.address.orEmpty() else ""
        return "${Build.FINGERPRINT}|${device.type}|$addr|${device.productName}"
    }

    private fun loadWiredCapabilities(context: Context, key: String): WiredCapabilities? {
        val encoded = context.getSharedPreferences(CAPABILITY_PREFS, Context.MODE_PRIVATE)
            .getString("wired_$key", null) ?: return null
        var aaudio = false
        val rates = LinkedHashMap<Int, Set<Int>>()
        for (part in encoded.split(';')) {
            if (part.startsWith("ex=")) {
                aaudio = part.substringAfter("ex=") == "1"
            } else if (':' in part) {
                val rate = part.substringBefore(':').toIntOrNull() ?: continue
                val depths = part.substringAfter(':').split(',').mapNotNullTo(LinkedHashSet()) { it.toIntOrNull() }
                if (depths.isNotEmpty()) rates[rate] = depths
            }
        }
        return WiredCapabilities(key, aaudio, rates)
    }

    private fun saveWiredCapabilities(context: Context, caps: WiredCapabilities) {
        val encoded = buildString {
            append("ex=").append(if (caps.aaudioExclusiveSupported) '1' else '0')
            for ((rate, depths) in caps.directRatesByDepth) {
                append(';').append(rate).append(':').append(depths.joinToString(","))
            }
        }
        context.getSharedPreferences(CAPABILITY_PREFS, Context.MODE_PRIVATE).edit()
            .putString("wired_${caps.key}", encoded)
            .apply()
    }

    private fun ensureWiredCapabilities(context: Context, audio: AudioManager?) {
        val wired = audio?.let(ExclusiveTransport::wiredHiResDevice)
        if (wired == null) {
            wiredCapabilities = null
            probingWiredKey = null
            return
        }
        val key = wiredKey(wired)
        if (wiredCapabilities?.key == key) return
        val cached = loadWiredCapabilities(context, key)
        if (cached != null) {
            wiredCapabilities = cached
            return
        }
        // AudioManager.getDirectPlaybackSupport queries the current active route;
        // do not probe or persist wired capabilities while Bluetooth or USB is active.
        val activeKind = runCatching { audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }
            .getOrNull()
            ?.let { AudioRouting.activeOf(it, null) }
            ?.let { AudioRouting.kindOf(it.type) }
        if (activeKind != AudioRouting.Kind.WIRED) return
        if (probingWiredKey == key) return
        probingWiredKey = key
        val app = context.applicationContext
        probeExecutor.execute {
            val directMap = if (Build.VERSION.SDK_INT >= 29) {
                DirectAudioTrackTransport.probeCapabilities()
            } else {
                emptyMap()
            }
            val aaudioOk = if (Build.VERSION.SDK_INT >= 27) {
                runCatching {
                    ExclusiveTransport.open(audio, 48_000, 2, 16, convert = true).close()
                    true
                }.getOrDefault(false)
            } else {
                false
            }
            val probed = WiredCapabilities(key, aaudioOk, directMap)
            saveWiredCapabilities(app, probed)
            Log.i(
                TAG,
                "Probed & persisted wired DAC (${wired.productName}): aaudioExclusive=$aaudioOk, directRates=${directMap.keys}",
            )
            synchronized(this@BitPerfectOutput) {
                if (probingWiredKey == key) {
                    wiredCapabilities = probed
                    probingWiredKey = null
                    recomputeReady()
                }
            }
        }
    }

    private fun selectedOutputKind(audio: AudioManager?): AudioRouting.Kind? {
        // Remembered with the pick: Direct USB hides the picked DAC from Android.
        AudioRouting.selectedKind?.let { return it }
        val selectedId = AudioRouting.selectedId.value ?: return null
        val device = audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.firstOrNull { it.id == selectedId }
            ?: return null
        return AudioRouting.kindOf(device.type)
    }

    private fun hasBluetoothOutput(audio: AudioManager?): Boolean =
        audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.any {
            AudioRouting.kindOf(it.type) == AudioRouting.Kind.BLUETOOTH
        } == true

    private fun isCarProjection(context: Context, audio: AudioManager?): Boolean {
        val uiMode = context.getSystemService(android.app.UiModeManager::class.java)?.currentModeType
            ?: android.content.res.Configuration.UI_MODE_TYPE_NORMAL
        val outTypes = runCatching {
            audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.map { it.type }
        }.getOrNull().orEmpty()
        return com.argon.luvionxt.playback.audio.AudioPathPlanner.isCarProjectionRoute(
            uiModeType = uiMode,
            outputDeviceTypes = outTypes,
        )
    }

    /**
     * Resolves the active bit-perfect driver for the user's configured mode,
     * automatically engaging built-in Hi-Res (AAudio Exclusive) on wired/DAP
     * outputs when no USB DAC is routed, following the Audio Output
     * Picker and then the newest connection.
     */
    internal fun resolveEffectiveMode(
        configuredMode: BitPerfectMode,
        selectedOutputKind: AudioRouting.Kind?,
        hasUsbDirectDevice: Boolean,
        hasAndroidUsbDevice: Boolean,
        hasWiredHiResDevice: Boolean,
        hasBluetoothOutput: Boolean,
        sdkInt: Int = Build.VERSION.SDK_INT,
        wiredHiResDriver: com.argon.luvionxt.data.settings.WiredHiResDriver = AppSettings.wiredHiResDriver.value,
        newestOutputKind: AudioRouting.Kind? = null,
        isCarProjection: Boolean = false,
    ): BitPerfectMode = com.argon.luvionxt.playback.audio.AudioPathPlanner.resolveEffectiveBitPerfectMode(
        configuredMode = configuredMode,
        wiredHiResDriver = wiredHiResDriver,
        selectedOutputKind = selectedOutputKind,
        newestOutputKind = newestOutputKind,
        hasUsbDirectDevice = hasUsbDirectDevice,
        hasAndroidUsbDevice = hasAndroidUsbDevice,
        hasWiredHiResDevice = hasWiredHiResDevice,
        hasBluetoothOutput = hasBluetoothOutput,
        sdkInt = sdkInt,
        isCarProjection = isCarProjection,
    )

    private fun effectiveConfiguredMode(): BitPerfectMode = AppSettings.effectiveBitPerfectMode()

    private fun resolveEffectiveMode(context: Context, audio: AudioManager?): BitPerfectMode {
        val configuredMode = effectiveConfiguredMode()
        if (configuredMode == BitPerfectMode.OFF) return BitPerfectMode.OFF
        val hasDirect = UsbDirectDevices.manager(context)?.let(UsbDirectDevices::audioDevice) != null
        val hasAndroidUsb = Build.VERSION.SDK_INT >= 34 && audio?.let(MixerTransport::usbDevice) != null
        val hasWired = audio?.let(ExclusiveTransport::wiredHiResDevice) != null
        return resolveEffectiveMode(
            configuredMode = configuredMode,
            selectedOutputKind = selectedOutputKind(audio),
            newestOutputKind = AudioRouting.newestKind,
            hasUsbDirectDevice = hasDirect,
            hasAndroidUsbDevice = hasAndroidUsb,
            hasWiredHiResDevice = hasWired,
            hasBluetoothOutput = hasBluetoothOutput(audio),
            isCarProjection = isCarProjection(context, audio),
        )
    }

    @Synchronized
    fun refreshReady(context: Context) {
        appContextForApprovals = context.applicationContext
        val audio = context.getSystemService(AudioManager::class.java)
        val mode = resolveEffectiveMode(context, audio)
        effectiveMode = mode
        val usbSettings = syncRouteMemory(context, audio)
        ensureWiredCapabilities(context, audio)
        val androidUsb = if (mode == BitPerfectMode.USB_ANDROID && Build.VERSION.SDK_INT >= 34) {
            audio?.let(MixerTransport::usbDevice)
        } else null
        if (mode != lastOutputMode || androidUsb?.id != lastAndroidUsbId) {
            if (active == null) _status.value = Status()
            lastOutputMode = mode
            lastAndroidUsbId = androidUsb?.id
        }
        val attached = when (mode) {
            BitPerfectMode.OFF -> false
            BitPerfectMode.USB_ANDROID -> Build.VERSION.SDK_INT >= 34 && audio != null && androidUsb != null && (
                !MixerTransport.bitPerfectProfiles(audio, androidUsb).isNullOrEmpty() ||
                    (mediaTargetsUsb(audio) && DirectAudioTrackTransport.candidateDepths().any {
                        DirectAudioTrackTransport.supports(48_000, 2, it) ||
                            DirectAudioTrackTransport.supports(44_100, 2, it)
                    }) ||
                    (androidWarmupSince()?.let { it in 0 until AndroidWarmup.WINDOW_MS } == true)
                )
            // Android's own driver lets go of the DAC while this one streams,
            // so it is looked for as a USB device, not an audio output.
            BitPerfectMode.USB_DIRECT ->
                UsbDirectDevices.manager(context)?.let(UsbDirectDevices::audioDevice) != null
            BitPerfectMode.DAP_EXCLUSIVE -> Build.VERSION.SDK_INT >= 27 &&
                audio?.let(ExclusiveTransport::wiredHiResDevice) != null
        }
        this.attached = attached
        refreshDacAttached(context)
        val directDevice = if (mode == BitPerfectMode.USB_DIRECT) {
            UsbDirectDevices.manager(context)?.let(UsbDirectDevices::audioDevice)
        } else null
        applySavedDriver(context, audio)
        refreshLeadIn(context, audio)
        refreshRateSwitching(context)
        // A parked claim lasts only while Direct USB would still open it the same way.
        val staleParked = parkedStream?.let { held ->
            if (!isParkedPolicyCurrent(held)) detachParkedLocked { it === held } else null
        }
        closeParkedAsync(staleParked)
        // A DAC that has left owes nothing. One still here is asked again only when
        // Direct USB or the mixer gives it back, not as the driver is being settled.
        if (!usbDacPresent(context)) forgetMediaVolume()
        leaveMediaIfOffDac(context)
        armMediaVolume(context)
        applyMediaVolume(context)
        refreshFixedVolumeDevice(context, directDevice)
        val direct = active as? UsbDirectTransport
        val attachment = usbSettings.attachment
        if (directDevice != null && direct != null && direct.usbDeviceId == directDevice.deviceId &&
            attachment != null && attachment.matches(directDevice) && attachment.permitted &&
            OutputRoutePlanner.volumeMode(
                direct.volume != null, usbSettings.softwareVolume, attachment.fixedApproved,
            ) == null
        ) {
            offerFixedVolumeApproval()
        }
        recomputeReady()
    }

    @Volatile private var appContextForApprovals: Context? = null
    @Volatile private var attached = false

    /**
     * Re-derived whenever any of its inputs moves — the mode, the attached
     * device, or the output opening and closing — rather than only on device
     * events. Computed once at the moment the mode went off, it caught the
     * stream that was still closing and stayed true with the mode off.
     */
    private fun recomputeReady() {
        _ready.value = effectiveMode != BitPerfectMode.OFF && !routeExhausted &&
            (attached || _status.value.active)
    }

    /** The last stereo plan offered nothing exclusive. */
    private var routeExhausted = false

    /** Per-sink reopen/warmup timers so a spare crossfade sink cannot clobber the active sink. */
    private class ReopenState {
        @Volatile var directRetryAtMs = 0L
        @Volatile var policyReopenDirect = false
        @Volatile var androidPollAtMs = 0L
        @Volatile var androidWaitStartedAtMs: Long? = null
        @Volatile var seenDetachGen = 0L

        fun syncDetach(gen: Long) {
            if (seenDetachGen != gen) {
                seenDetachGen = gen
                androidPollAtMs = 0L
                androidWaitStartedAtMs = null
            }
        }

        fun reset(gen: Long) {
            seenDetachGen = gen
            policyReopenDirect = false
            androidPollAtMs = 0L
            androidWaitStartedAtMs = null
        }
    }

    @Volatile private var detachGeneration = 0L

    fun forContext(context: Context, playerToken: Any? = null): BitPerfectOutputs {
        val app = context.applicationContext
        val supervisor = OutputSupervisor(routeMemory)
        val reopen = ReopenState().apply { seenDetachGen = detachGeneration }
        return object : BitPerfectOutputs {
            override fun canOpen(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any) =
                canOpen(app, sampleRate, channels, sourceBits, requester)

            override fun open(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any) =
                open(app, supervisor, reopen, StreamFormat(sampleRate, channels, sourceBits), requester)

            override fun newStream() {
                reopen.reset(detachGeneration)
                supervisor.newStream()
            }

            override fun recover(transport: BitPerfectTransport, reason: TransportFailure, requester: Any) =
                this@BitPerfectOutput.recover(supervisor, reopen, transport, reason, requester)

            override fun release(requester: Any) = this@BitPerfectOutput.release(requester)

            override fun publish(status: Status, requester: Any) =
                publishScoped(status, requester, playerToken)

            override fun publishIdle(requester: Any) = clearScoped(requester, playerToken)

            override fun isPolicyCurrent(transport: BitPerfectTransport) =
                this@BitPerfectOutput.policyChange(transport) == null

            override fun policyChange(transport: BitPerfectTransport) =
                this@BitPerfectOutput.policyChange(transport)

            override fun reportAndroidMixerFallback(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any) {
                reportForPlayer(app, StreamFormat(sampleRate, channels, sourceBits), playerToken)
            }

            override fun normalOutputPending(): Boolean {
                // Normal output cannot start while the DAC is still claimed.
                closeParked()
                val pending = normalOutputPending(app)
                // Android has the DAC back: set its volume before sound arrives.
                if (!pending) {
                    followMediaRoute(app)
                    applyMediaVolume(app)
                }
                return pending
            }

            override fun reopenPending(): Boolean {
                reopen.syncDetach(detachGeneration)
                return if (android.os.SystemClock.elapsedRealtime() < reopen.androidPollAtMs) {
                    true
                } else if (supervisor.retrying || reopen.policyReopenDirect) {
                    android.os.SystemClock.elapsedRealtime() < reopen.directRetryAtMs
                } else {
                    normalOutputPending()
                }
            }

            override fun onFailoverTimeout(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any) {
                this@BitPerfectOutput.onFailoverTimeout(
                    app, reopen, StreamFormat(sampleRate, channels, sourceBits),
                )
            }

            override fun softwareLevel(transport: BitPerfectTransport) = sinkLevel(transport)

            override fun softwareGain(transport: BitPerfectTransport) = sinkGain(transport)

            override fun reductionGain(transport: BitPerfectTransport) = reductionOn(transport)

            override fun normalReductionGain() = mediaGuard.gain

            override fun leadInMs(transport: BitPerfectTransport) =
                this@BitPerfectOutput.leadInMs(transport)

            override fun leadInPlayed(transport: BitPerfectTransport) =
                this@BitPerfectOutput.leadInPlayed(transport)

            override fun forgetLeadIn() = this@BitPerfectOutput.forgetLeadIn()

            override fun park(requester: Any) = this@BitPerfectOutput.park(requester)

            override fun discardParked(requester: Any) = this@BitPerfectOutput.discardParked(requester)

            override fun audioTakenByAnotherApp() = focus.taken

            override fun listenerActions() = focus.listenerActions
        }
    }

    /** Fixed-volume approval belongs to a DAC, never to a global setting. */
    data class FixedVolumeDevice(val key: String, val label: String, val approved: Boolean)
    private const val FIXED_VOLUME_PREFS = "rechord_usb_fixed_volume_approvals"
    private val _fixedVolumeDevice = MutableStateFlow<FixedVolumeDevice?>(null)
    val fixedVolumeDevice: StateFlow<FixedVolumeDevice?> = _fixedVolumeDevice.asStateFlow()
    private val _fixedVolumeApprovalRequest = MutableStateFlow<FixedVolumeDevice?>(null)
    val fixedVolumeApprovalRequest: StateFlow<FixedVolumeDevice?> = _fixedVolumeApprovalRequest.asStateFlow()
    private var declinedDuringAttachment: String? = null

    private fun deviceKey(device: UsbDevice): String {
        // A serial distinguishes two identical models when Android exposes it.
        // Otherwise permission is remembered per USB model, not transient deviceId.
        val serial = runCatching { device.serialNumber }.getOrNull().orEmpty()
        return "${device.vendorId}:${device.productId}:${device.manufacturerName.orEmpty()}:" +
            "${device.productName.orEmpty()}:$serial"
    }

    private fun isFixedVolumeApproved(context: Context, device: UsbDevice): Boolean =
        context.getSharedPreferences(FIXED_VOLUME_PREFS, Context.MODE_PRIVATE)
            .getBoolean(deviceKey(device), false)

    private fun refreshFixedVolumeDevice(context: Context, device: UsbDevice?) {
        if (device == null) {
            _fixedVolumeDevice.value = null
            _fixedVolumeApprovalRequest.value = null
            _usbHasHardwareVolume.value = false
            declinedDuringAttachment = null
            return
        }
        val key = deviceKey(device)
        val approved = isFixedVolumeApproved(context, device)
        val info = FixedVolumeDevice(key, device.productName?.takeIf(String::isNotBlank) ?: "USB DAC", approved)
        _fixedVolumeDevice.value = info
        if (approved || _fixedVolumeApprovalRequest.value?.key != key) {
            _fixedVolumeApprovalRequest.value = null
        }
        val prefs = context.getSharedPreferences(CAPABILITY_PREFS, Context.MODE_PRIVATE)
        val prefKey = "usb_hw_vol_$key"
        if (prefs.contains(prefKey)) {
            _usbHasHardwareVolume.value = prefs.getBoolean(prefKey, false)
        } else {
            val usb = UsbDirectDevices.manager(context)
            val raw = if (usb != null && usb.hasPermission(device)) UsbDirectDevices.rawDescriptors(usb, device) else null
            if (raw != null) {
                val plans = UsbDirectTransport.plans(raw, 48_000, 2, 16, convert = true)
                val hasHwVol = plans.any { plan ->
                    UsbVolume.feature(raw, plan.alternate.control, plan.alternate.terminal, plan.format.channels) != null
                }
                prefs.edit().putBoolean(prefKey, hasHwVol).apply()
                _usbHasHardwareVolume.value = hasHwVol
            } else {
                _usbHasHardwareVolume.value = false
            }
        }
    }

    private fun requestFixedVolumeApproval(context: Context, device: UsbDevice) {
        refreshFixedVolumeDevice(context, device)
        offerFixedVolumeApproval()
    }

    private fun offerFixedVolumeApproval() {
        val info = _fixedVolumeDevice.value ?: return
        if (!info.approved && declinedDuringAttachment != info.key) {
            _fixedVolumeApprovalRequest.value = info
        }
    }

    /** Changes whenever the attached DAC, or what Direct USB is allowed to do with it, does. */
    fun usbAccessSignature(context: Context): String? {
        val manager = UsbDirectDevices.manager(context) ?: return null
        val device = UsbDirectDevices.audioDevice(manager) ?: return null
        return "${device.deviceId}:${manager.hasPermission(device)}:${isFixedVolumeApproved(context, device)}"
    }

    /** Explicit approval, once per connected DAC, after a warning dialog. */
    fun approveFixedVolume(context: Context) {
        val device = UsbDirectDevices.manager(context)?.let(UsbDirectDevices::audioDevice) ?: return
        val request = _fixedVolumeApprovalRequest.value ?: return
        if (request.key != deviceKey(device)) return
        context.getSharedPreferences(FIXED_VOLUME_PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(request.key, true).apply()
        declinedDuringAttachment = null
        refreshReady(context)
        UsbDirectDevices.onChanged?.invoke()
    }

    /** Called by a settings toggle to request approval for the current DAC. */
    fun requestCurrentFixedVolumeApproval() {
        _fixedVolumeDevice.value?.takeIf { !it.approved }?.let {
            declinedDuringAttachment = null
            _fixedVolumeApprovalRequest.value = it
        }
    }

    fun dismissFixedVolumeApproval() {
        declinedDuringAttachment = _fixedVolumeApprovalRequest.value?.key
        _fixedVolumeApprovalRequest.value = null
    }

    fun revokeFixedVolume(context: Context) {
        val device = UsbDirectDevices.manager(context)?.let(UsbDirectDevices::audioDevice) ?: return
        context.getSharedPreferences(FIXED_VOLUME_PREFS, Context.MODE_PRIVATE).edit()
            .remove(deviceKey(device)).apply()
        refreshReady(context)
        UsbDirectDevices.onChanged?.invoke()
    }

    /** The DAC's Feature Unit volume while direct USB output is open; null otherwise. */
    private val _hardwareVolume = MutableStateFlow<UsbVolume.Snapshot?>(null)
    val hardwareVolume: StateFlow<UsbVolume.Snapshot?> = _hardwareVolume.asStateFlow()
    private data class PendingVolume(val transport: UsbDirectTransport, val db: Double)
    private val pendingVolume = AtomicReference<PendingVolume?>(null)
    private val volumeExecutor = Executors.newSingleThreadExecutor { Thread(it, "BitChord-USB-volume") }

    init {
        // A detached DAC stops its stream at once rather than at the next write.
        UsbDirectDevices.onDetached = { deviceId ->
            var detachedParked: Parked? = null
            synchronized(this) {
                (active as? UsbDirectTransport)?.takeIf { it.usbDeviceId == deviceId }?.let {
                    it.markDetached()
                    publishVolume(null)
                    DacVolume.onSoftwareLevel(null)
                }
                routeMemory.invalidateUsb()
                // A DAC that is really gone has nothing to wait for.
                handback.clear()
                usbArrival.onDetached(deviceId)
                detachGeneration++
                leadHeard = null
                parked?.takeIf { it.usbDeviceId == deviceId }?.let {
                    it.markDetached()
                    detachedParked = detachParkedLocked { cur -> cur.transport === it }
                }
            }
            closeParkedAsync(detachedParked)
        }
    }

    /**
     * Serializes blocking transport open/retune I/O on ExoPlayer's audio thread.
     * Lock order: openLock -> BitPerfectOutput (this) -> OutputSupervisor -> RouteMemory -> memoryLock / DacVolume.
     * Main-thread methods must never acquire openLock.
     */
    private val openLock = Any()
    private var owner: Any? = null
    private var openingRequester: Any? = null
    private var openCancelledByRelease = false
    @Volatile private var active: BitPerfectTransport? = null

    private val handback = UsbHandback { android.os.SystemClock.elapsedRealtime() }.apply {
        onLimit = { waitedMs ->
            com.argon.luvionxt.data.AppDiagnostics.recordUsb(
                "handback limit reached after $waitedMs ms: Android never listed the DAC's output again",
            )
        }
    }

    val hasActiveDirectUsb: Boolean get() = active is UsbDirectTransport || parked != null

    /** The mode the current devices and picks resolve to. */
    val currentMode: BitPerfectMode get() = effectiveMode

    /** Whether the current devices and picks still call for Direct USB. */
    val targetsDirectUsb: Boolean get() = effectiveMode == BitPerfectMode.USB_DIRECT

    /** The DAC Direct USB holds, which Android does not list meanwhile. */
    val heldUsbName: String? get() = ((active as? UsbDirectTransport) ?: parked)?.deviceName

    val directHandbackRecent: Boolean get() = handback.recent

    /**
     * Whether a track meant for Android's side of the DAC should wait: the
     * direct driver has just let go of it, and Android's own USB audio driver
     * has not re-attached yet. Until it does the DAC is not an audio output at
     * all, and a track started now would play from the phone's speaker — a local
     * Dolby or multichannel file following a lossless one, say. See [UsbHandback].
     */
    fun normalOutputPending(context: Context): Boolean = handback.pending {
        context.getSystemService(AudioManager::class.java)?.let(MixerTransport::usbDevice) != null
    }

    private val routeMemory = RouteMemory(
        clock = { android.os.SystemClock.elapsedRealtime() },
        onLasting = { candidate, reason -> saveLastingFailure(candidate, reason) },
    )
    private var routedSettings: SettingsSnapshot? = null
    private var routedWiredId: Int? = null
    private var lastUsbSettings: RouteMemory.UsbSettings? = null
    @Volatile private var activeUsbPolicy: ActiveUsbPolicy? = null
    private data class ActiveUsbPolicy(
        val revision: Long,
        val softwareVolume: Boolean,
        val convert: Boolean,
    )

    private fun settingsSnapshot() = SettingsSnapshot(
        mode = effectiveConfiguredMode(),
        wiredDriver = AppSettings.wiredHiResDriver.value,
        convert = AppSettings.convertForLimitedDac.value,
    )

    /** Forgets whatever a changed setting or re-attached device has made stale. */
    @Synchronized
    private fun syncRouteMemory(context: Context, audio: AudioManager?): RouteMemory.UsbSettings {
        val settings = settingsSnapshot()
        if (routedSettings != settings) {
            if (routedSettings != null) routeMemory.clear()
            routedSettings = settings
            routeExhausted = false
        }
        val wiredId = audio?.let(ExclusiveTransport::wiredHiResDevice)?.id
        if (routedWiredId != wiredId) {
            // A replugged jack keeps its attachment key, so its history is dropped here.
            routeMemory.invalidate { it.attachment.startsWith(WIRED_ATTACHMENT) }
            routedWiredId = wiredId
            routeExhausted = false
        }
        val manager = UsbDirectDevices.manager(context)
        val usb = manager?.let(UsbDirectDevices::audioDevice)
        val attachment = if (manager != null && usb != null) {
            RouteMemory.UsbAttachment(
                usb.deviceId, usb.deviceName, manager.hasPermission(usb), isFixedVolumeApproved(context, usb),
            )
        } else null
        // A DAC newly attached starts the window in which Android may not yet offer its outputs.
        // The first look only records what is already there.
        usbArrival.look(attachment?.deviceId, android.os.SystemClock.elapsedRealtime())
        val usbSettings = RouteMemory.UsbSettings(attachment, AppSettings.usbSoftwareVolume.value)
        val previous = lastUsbSettings
        lastUsbSettings = usbSettings
        if (routeMemory.updateUsb(usbSettings)) {
            routeExhausted = false
            // Clear the repeated-error hold only on an explicit user-level access change,
            // never on a bare deviceId re-enumeration (which preserves the rebuild-loop guard).
            val userAccessChange = previous != null && (
                (previous.attachment?.permitted != true && attachment?.permitted == true) ||
                    (previous.attachment?.fixedApproved != true && attachment?.fixedApproved == true) ||
                    previous.softwareVolume != usbSettings.softwareVolume
                )
            if (userAccessChange) systemOutputHold.clear()
        }
        return usbSettings
    }

    private fun RouteMemory.UsbAttachment.matches(device: UsbDevice): Boolean =
        deviceId == device.deviceId && deviceName == device.deviceName

    /** Null while [transport] still matches the mode and settings it opened under; otherwise what changed. */
    private fun policyChange(transport: BitPerfectTransport): String? {
        if (active !== transport) return "output replaced"
        if (transport !is UsbDirectTransport) return null
        val policy = activeUsbPolicy ?: return "no policy recorded"
        return when {
            effectiveMode != BitPerfectMode.USB_DIRECT -> "mode now ${effectiveMode.name}, opened as USB_DIRECT"
            policy.revision != routeMemory.usbRevision ->
                "usb settings changed (${routeMemory.lastUsbChange.ifEmpty { "unknown" }})"
            policy.softwareVolume != AppSettings.usbSoftwareVolume.value ->
                "software volume ${policy.softwareVolume}->${AppSettings.usbSoftwareVolume.value}"
            policy.convert != AppSettings.convertForLimitedDac.value ->
                "convert ${policy.convert}->${AppSettings.convertForLimitedDac.value}"
            else -> null
        }
    }

    /** Gathers the facts the planner needs; details only for the outputs the mode can use. */
    private fun routingInputs(context: Context, audio: AudioManager, format: StreamFormat): RoutingInputs {
        val usbSettings = syncRouteMemory(context, audio)
        val settings = settingsSnapshot()
        val mode = resolveEffectiveMode(context, audio)
        effectiveMode = mode
        val manager = UsbDirectDevices.manager(context)
        val usb = manager?.let(UsbDirectDevices::audioDevice)
        val usbDirect = if (manager != null && usb != null) {
            usbDirectSnapshot(manager, usb, usbSettings, settings, format, mode == BitPerfectMode.USB_DIRECT)
        } else null
        val usbMode = mode == BitPerfectMode.USB_DIRECT || mode == BitPerfectMode.USB_ANDROID
        val androidUsbDevice = MixerTransport.usbDevice(audio)
        return RoutingInputs(
            settings = settings,
            device = DeviceSnapshot(
                sdkInt = Build.VERSION.SDK_INT,
                selectedOutputKind = selectedOutputKind(audio),
                newestKind = AudioRouting.newestKind,
                hasBluetooth = hasBluetoothOutput(audio),
                usbDirect = usbDirect,
                androidUsb = androidUsbDevice?.let { androidUsbSnapshot(audio, it, format, usbMode) },
                wired = ExclusiveTransport.wiredHiResDevice(audio)?.let {
                    wiredSnapshot(context, it, settings, format, mode == BitPerfectMode.DAP_EXCLUSIVE)
                },
                isCarProjection = isCarProjection(context, audio),
            ),
            format = format,
        )
    }

    private fun usbDirectSnapshot(
        manager: UsbManager,
        device: UsbDevice,
        usbSettings: RouteMemory.UsbSettings,
        settings: SettingsSnapshot,
        format: StreamFormat,
        inUse: Boolean,
    ): UsbDirectSnapshot {
        val attachment = usbSettings.attachment?.takeIf { it.matches(device) }
        val base = UsbDirectSnapshot(device.deviceName, permitted = attachment?.permitted == true)
        if (!inUse || !base.permitted) return base
        val raw = UsbDirectDevices.rawDescriptors(manager, device) ?: return base
        /** Whether the DAC takes the stream, and how its volume would then be handled. */
        fun support(convert: Boolean): Pair<Boolean, UsbVolumeMode?> {
            val plans = UsbDirectTransport.plans(
                raw, format.sampleRate, format.channels, format.sourceBits, convert,
            )
            val hardware = plans.any { plan ->
                UsbVolume.feature(raw, plan.alternate.control, plan.alternate.terminal, plan.format.channels) != null
            }
            return plans.isNotEmpty() to OutputRoutePlanner.volumeMode(
                hardware, usbSettings.softwareVolume, attachment?.fixedApproved == true,
            )
        }
        val (exact, exactVolume) = support(convert = false)
        val (converted, convertedVolume) = if (settings.convert) support(convert = true) else false to null
        return base.copy(
            formatSupported = exact,
            volumeMode = exactVolume,
            convertedSupported = converted,
            convertedVolumeMode = convertedVolume,
        )
    }

    private fun androidUsbSnapshot(
        audio: AudioManager,
        device: android.media.AudioDeviceInfo,
        format: StreamFormat,
        inUse: Boolean,
    ): AndroidUsbSnapshot {
        val profile = DeviceProfiles.forDevice(device.productName?.toString().orEmpty())
        val base = AndroidUsbSnapshot(ANDROID_USB_ATTACHMENT + device.id, profile = profile)
        if (!inUse) return base
        val mixer = if (Build.VERSION.SDK_INT >= 34) {
            val profiles = MixerTransport.bitPerfectProfiles(audio, device).orEmpty()
            listOf(false, true).map { convert ->
                MixerTransport.bestFormat(
                    profiles, format.sampleRate, format.channels, format.sourceBits, convert,
                ) != null
            }
        } else {
            listOf(false, false)
        }
        return base.copy(
            mixerExact = mixer[0],
            mixerConverted = mixer[1],
            directDepths = directDepths(listOf(format.sampleRate), format.channels, cached = null),
            nativeDepths = nativeDepths(device),
        )
    }

    private fun wiredSnapshot(
        context: Context,
        device: android.media.AudioDeviceInfo,
        settings: SettingsSnapshot,
        format: StreamFormat,
        inUse: Boolean,
    ): WiredSnapshot {
        val key = wiredKey(device)
        val profile = DeviceProfiles.forDevice(device.productName?.toString().orEmpty())
        val base = WiredSnapshot(WIRED_ATTACHMENT + key, profile = profile)
        if (!inUse) return base
        val caps = wiredCapabilities?.takeIf { it.key == key }
            ?: loadWiredCapabilities(context, key)?.also { wiredCapabilities = it }
        // Capabilities are probed for stereo only.
        val cached = caps?.directRatesByDepth?.takeIf { format.channels == 2 }
        val rates = if (settings.convert) {
            val offered = cached?.keys?.takeIf { it.isNotEmpty() }?.toList()
                ?: device.sampleRates.takeIf { it.isNotEmpty() }?.toList()
                ?: BitPerfectPcm.STANDARD_RATES
            BitPerfectPcm.rankRates(format.sampleRate, offered + format.sampleRate).take(MAX_RATE_ATTEMPTS)
        } else {
            listOf(format.sampleRate)
        }
        return base.copy(
            aaudioExclusive = caps?.aaudioExclusiveSupported,
            directDepths = directDepths(rates, format.channels, cached),
        )
    }

    /** The depths the output itself reports; empty when it reports none Direct PCM can use. */
    private fun nativeDepths(device: android.media.AudioDeviceInfo): Set<Int> {
        if (Build.VERSION.SDK_INT < 31) return emptySet()
        return device.encodings.map(MixerTransport::bits).filterTo(LinkedHashSet()) { it > 0 }
    }

    /** What Android offered for the USB output, for the log; numbers only. */
    private fun androidUsbDetail(
        context: Context,
        audio: AudioManager,
        format: StreamFormat,
        transport: BitPerfectTransport,
    ): String {
        val device = MixerTransport.usbDevice(audio)
        val usb = UsbDirectDevices.manager(context)?.let(UsbDirectDevices::audioDevice)
        val mixer = if (device != null && Build.VERSION.SDK_INT >= 34) {
            MixerTransport.bitPerfectProfiles(audio, device)
                ?.map { "${it.format.sampleRate}/${MixerTransport.bits(it.format.encoding)}" }
        } else {
            null
        }
        val profiles = if (device != null && Build.VERSION.SDK_INT >= 31) {
            device.audioProfiles.map { profile ->
                "${OutputDiagnostics.encodingName(profile.format)}@${profile.sampleRates.sorted().joinToString(",")}"
            }
        } else {
            emptyList()
        }
        // An empty list means Android lists no limit; otherwise Android resamples a rate that is not in it.
        val rates = device?.sampleRates?.toSet().orEmpty()
        val rateListed = when {
            device == null -> "unknown"
            rates.isEmpty() -> "any"
            transport.sampleRate in rates -> "yes"
            else -> "no"
        }
        return OutputDiagnostics.androidUsbDetail(
            usbIds = usb?.let { "${UsbDescriptors.hex4(it.vendorId)}:${UsbDescriptors.hex4(it.productId)}" },
            mixerStatus = device?.let { MixerTransport.mixerStatus(audio, it) } ?: "no usb output",
            mixer = mixer,
            encodings = device?.encodings?.map(OutputDiagnostics::encodingName).orEmpty(),
            profiles = profiles,
            directDepths = directDepths(listOf(format.sampleRate), format.channels, cached = null)[format.sampleRate]
                .orEmpty(),
            opened = transport.outputBits.takeIf { transport.driver == BitPerfectDriver.DIRECT_PCM },
            rateListed = rateListed,
            volume = "${audio.getStreamVolume(AudioManager.STREAM_MUSIC)}/${audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)}",
            guardEngaged = synchronized(this) { mediaGuard.engaged },
        )
    }

    /** What Direct PCM offers at each of [rates]; a probed capability is trusted over a new query. */
    private fun directDepths(rates: List<Int>, channels: Int, cached: Map<Int, Set<Int>>?): Map<Int, Set<Int>> {
        if (Build.VERSION.SDK_INT < 29) return emptyMap()
        return rates.associateWith { rate ->
            DirectAudioTrackTransport.candidateDepths().filterTo(LinkedHashSet()) { bits ->
                cached?.get(rate)?.contains(bits) == true ||
                    DirectAudioTrackTransport.supports(rate, channels, bits)
            }
        }
    }

    private fun plan(context: Context, inputs: RoutingInputs): RoutePlan {
        val memory = dacMemory(context)
        val audio = context.getSystemService(AudioManager::class.java)
        val ids = HashMap<String, DacId?>()
        fun planWith(ignoreTransient: Boolean) = OutputRoutePlanner.plan(inputs) { candidate ->
            routeMemory.blocked(candidate, ignoreTransient) ?: ids.getOrPut(candidate.attachment) {
                dacId(context, audio, candidate.attachment)
            }?.let { memory.failure(it, candidate) }?.takeUnless { isDirectStall(candidate, it) }
        }.copy(ignoredTransient = ignoreTransient)
        var plan = planWith(false)
        // Every output is held back only for a while: the best one gets its try on each stream
        // before normal output is chosen.
        if (plan.candidates.isEmpty() && plan.mode != BitPerfectMode.OFF &&
            plan.skipped.any { it.reason == SkipReason.FAILED || it.reason == SkipReason.STALLED }
        ) {
            val retry = planWith(true)
            if (retry.candidates.isNotEmpty()) plan = retry
        }
        // While the DAC is between drivers, or Android has not offered its outputs yet, absence proves nothing.
        val warming = androidWarming(context, plan)
        if (!normalOutputPending(context) && !warming) {
            recordAndroidSupportFact(context, audio, plan)
            routeExhausted = OutputRoutePlanner.exhausted(plan, inputs.format.channels, routeExhausted)
            recomputeReady()
        }
        return plan
    }

    /** Asks for the one thing only the listener can grant, when it is what blocks Direct USB. */
    private fun offerBlockedApproval(context: Context, plan: RoutePlan) {
        if (plan.skipped.none { it.reason == SkipReason.VOLUME_APPROVAL_NEEDED }) return
        val device = UsbDirectDevices.manager(context)?.let(UsbDirectDevices::audioDevice) ?: return
        requestFixedVolumeApproval(context, device)
    }

    /** Triggers a debounced USB permission request when Direct USB is skipped for missing permission. */
    private fun offerBlockedPermission(context: Context, plan: RoutePlan) {
        if (plan.skipped.none { it.driver == BitPerfectDriver.USB_DIRECT && it.reason == SkipReason.PERMISSION_NEEDED }) {
            return
        }
        UsbDirectDevices.schedulePermissionRequest(context)
    }

    private val systemOutputHold = SystemOutputHold { android.os.SystemClock.elapsedRealtime() }

    /** Set while a failing output is passed over: no sink takes an exclusive one, until it lapses. */
    var systemOutputOnly: Boolean
        get() = systemOutputHold.active
        set(value) {
            if (!value) {
                systemOutputHold.clear()
            } else if (systemOutputHold.engage()) {
                com.argon.luvionxt.data.AppDiagnostics.recordUsb(
                    "exclusive outputs passed over for Android's own choice after repeated output errors; " +
                        "retried after ${SystemOutputHold.HOLD_MS / 1000} s",
                )
            }
        }

    /** Whether a sink asking for this stream now could get the exclusive output. */
    @Synchronized
    fun canOpen(context: Context, sampleRate: Int, channels: Int, sourceBits: Int, requester: Any): Boolean {
        val audio = context.getSystemService(AudioManager::class.java) ?: return false
        val held = systemOutputOnly
        val format = StreamFormat(sampleRate, channels, sourceBits)
        if (held) recordNormalWithDac(context, audio, "system output only", null, format)
        // Another player holding or opening the output is a crossfade or pre-buffer probe, not a fault.
        if (held || (owner != null && owner !== requester) ||
            (openingRequester != null && openingRequester !== requester)
        ) return false
        if (effectiveConfiguredMode() == BitPerfectMode.OFF) {
            effectiveMode = BitPerfectMode.OFF
            return false
        }
        val plan = plan(context, routingInputs(context, audio, format))
        offerBlockedApproval(context, plan)
        offerBlockedPermission(context, plan)
        if (plan.candidates.isNotEmpty()) return true
        // The DAC's Android outputs are only missing for a moment: [open] waits for them. The same
        // just after a release or a plug, when an empty plan is not yet an answer (see [AndroidWarmup]).
        val waits = channels in 1..2 &&
            (((plan.mode == BitPerfectMode.USB_DIRECT || plan.mode == BitPerfectMode.USB_ANDROID) &&
                normalOutputPending(context)) || androidWarming(context, plan))
        // Mode OFF (a picked speaker, Bluetooth, HDMI) and more than two channels are choices, not faults.
        if (!waits && plan.mode != BitPerfectMode.OFF && channels in 1..2) {
            recordNormalWithDac(context, audio, "no output of the plan can open", plan, format)
        }
        return waits
    }

    /** What Android answered for the Android USB steps, for the log; see [OutputDiagnostics.androidSkipDetail]. */
    private fun androidSkipDetail(audio: AudioManager, format: StreamFormat): String {
        val device = MixerTransport.usbDevice(audio)
        val mixerStatus = device?.let { MixerTransport.mixerStatus(audio, it) } ?: "no usb output"
        val mixerHasFormat = if (device != null && Build.VERSION.SDK_INT >= 34) {
            MixerTransport.bitPerfectProfiles(audio, device)?.any {
                it.format.sampleRate == format.sampleRate &&
                    MixerTransport.bits(it.format.encoding) >= format.sourceBits
            }
        } else {
            null
        }
        val probe = if (Build.VERSION.SDK_INT >= 29) {
            DirectAudioTrackTransport.candidateDepths().associateWith {
                DirectAudioTrackTransport.supports(format.sampleRate, format.channels, it)
            }
        } else {
            emptyMap()
        }
        val route = runCatching { audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull()
            ?.let { AudioRouting.activeOf(it, null) }
            ?.let { AudioRouting.kindOf(it.type)?.name } ?: "none"
        return OutputDiagnostics.androidSkipDetail(mixerStatus, mixerHasFormat, probe, route)
    }

    /** One line when a stream goes to normal output while a USB DAC is attached; see [OutputDiagnostics]. */
    private fun recordNormalWithDac(
        context: Context,
        audio: AudioManager,
        reason: String,
        plan: RoutePlan?,
        format: StreamFormat,
    ) {
        runCatching {
            val manager = UsbDirectDevices.manager(context)
            val direct = manager?.let(UsbDirectDevices::audioDevice)
            val listed = MixerTransport.usbDevice(audio) != null
            if (direct == null && !listed) return
            OutputDiagnostics.recordOnce(
                OutputDiagnostics.normalWithDacLine(
                    reason = reason,
                    configured = effectiveConfiguredMode().name,
                    effective = (plan?.mode ?: effectiveMode).name,
                    picked = AudioRouting.selectedKind?.name ?: "none",
                    newest = AudioRouting.newestKind?.name ?: "none",
                    sdk = Build.VERSION.SDK_INT,
                    androidListed = listed,
                    directPermission = direct?.let { manager.hasPermission(it) },
                    ladder = plan?.let(OutputDiagnostics::ladder).orEmpty(),
                    android = androidSkipDetail(audio, format),
                ),
            )
        }
    }

    private data class OpenPrep(
        val inputs: RoutingInputs,
        val plan: RoutePlan,
        val warming: Boolean,
        val usbRevision: Long,
        val softwareVolume: Boolean,
        val detachGen: Long,
    )

    /** Opens the first output of the plan that will, for [requester], or throws with the reason. */
    private fun open(
        context: Context,
        supervisor: OutputSupervisor,
        reopen: ReopenState,
        format: StreamFormat,
        requester: Any,
    ): BitPerfectTransport {
        val audio = context.getSystemService(AudioManager::class.java)
            ?: throw BitPerfectTransportException("no_audio_manager")
        val prep = synchronized(this) {
            if ((owner != null && owner !== requester) ||
                (openingRequester != null && openingRequester !== requester)
            ) {
                throw BitPerfectTransportException("busy")
            }
            val detachGen = detachGeneration
            reopen.syncDetach(detachGen)
            val inputs = routingInputs(context, audio, format)
            val plan = plan(context, inputs)
            offerBlockedApproval(context, plan)
            offerBlockedPermission(context, plan)
            val warming = androidWarming(context, plan)
            noteWarmupEnd(context, audio, reopen, plan, warming)
            if (plan.ignoredTransient) {
                OutputDiagnostics.recordOnce(
                    "retrying outputs held back after an earlier fault: ${OutputDiagnostics.ladder(plan).joinToString(",")}",
                )
            }
            val prepared = OpenPrep(
                inputs = inputs,
                plan = plan,
                warming = warming,
                usbRevision = routeMemory.usbRevision,
                softwareVolume = AppSettings.usbSoftwareVolume.value,
                detachGen = detachGen,
            )
            // Claim the open slot last so an exception during prep can never strand openingRequester.
            openingRequester = requester
            openCancelledByRelease = false
            prepared
        }
        var chosen: RouteCandidate? = null
        var directDacId: DacId? = null
        val transport: BitPerfectTransport
        val androidUsb: Boolean
        try {
            synchronized(openLock) {
                val opened = try {
                    supervisor.open(prep.plan) { candidate ->
                        directDacId = null
                        try {
                            openCandidate(
                                context, audio, prep.inputs, reopen, candidate, supervisor.retrying,
                            ) { directDacId = it }.also { chosen = candidate }
                        } catch (error: BitPerfectTransportException) {
                            OutputDiagnostics.recordOpenFailure(
                                OutputDiagnostics.openFailureLine(
                                    candidate.driver, format.sampleRate, format.sourceBits, candidate.convert, error,
                                ),
                                error,
                                candidate.driver,
                            )
                            if (!error.awaitsHandback &&
                                (prep.plan.mode == BitPerfectMode.USB_DIRECT || prep.plan.mode == BitPerfectMode.USB_ANDROID) &&
                                error.kind == FailureKind.ROUTE_CHANGED &&
                                usbAttachedNow(context)
                            ) {
                                reopen.androidPollAtMs = android.os.SystemClock.elapsedRealtime() + AndroidWarmup.POLL_MS
                                throw BitPerfectTransportException(
                                    error.message.orEmpty(), error, error.kind, awaitsHandback = true, retrySame = true,
                                )
                            }
                            throw error
                        }
                    }
                } catch (error: BitPerfectTransportException) {
                    // Only a claim still waiting for the previous release keeps the short settle.
                    if (!(error.awaitsHandback && error.message == UsbDirectTransport.CLOSING_MESSAGE)) {
                        reopen.policyReopenDirect = false
                    }
                    if (!error.awaitsHandback && prep.warming) {
                        // Android may not offer the DAC's outputs yet: ask again shortly, until the window ends.
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (reopen.androidWaitStartedAtMs == null) reopen.androidWaitStartedAtMs = now
                        reopen.androidPollAtMs = now + AndroidWarmup.POLL_MS
                        throw BitPerfectTransportException(
                            error.message.orEmpty(), error, error.kind, awaitsHandback = true,
                        )
                    }
                    if (!error.awaitsHandback &&
                        (prep.plan.mode == BitPerfectMode.USB_DIRECT || prep.plan.mode == BitPerfectMode.USB_ANDROID) &&
                        normalOutputPending(context)
                    ) {
                        throw BitPerfectTransportException(
                            error.message.orEmpty(), error, error.kind, awaitsHandback = true,
                        )
                    }
                    throw error
                }
                reopen.policyReopenDirect = false
                androidUsb = opened !is UsbDirectTransport &&
                    opened.driver != BitPerfectDriver.ANDROID_MIXER &&
                    chosen?.attachment?.startsWith(WIRED_ATTACHMENT) == false
                val direct = opened as? UsbDirectTransport
                val abortReason = synchronized(this) {
                    val detachedDuringOpen = direct != null && detachGeneration != prep.detachGen
                    val wasCancelled = (openingRequester === requester && openCancelledByRelease) ||
                        (owner != null && owner !== requester)
                    when {
                        detachedDuringOpen -> "usb_detached"
                        wasCancelled -> "released"
                        else -> {
                            openingRequester = null
                            openCancelledByRelease = false
                            if (androidUsb) {
                                // The DAC's media volume is in place before any audio.
                                armMediaVolume(context, androidDrives = true)
                                applyMediaVolume(context)
                            }
                            owner = requester
                            leadTarget = chosen?.attachment
                                ?.takeIf { !it.startsWith(WIRED_ATTACHMENT) }
                                ?.let { dacId(context, audio, it) }
                                ?.let { opened to it }
                            if (direct != null) {
                                _usbHasHardwareVolume.value = direct.volume != null
                                directDacId?.let { id ->
                                    val kind = directKind(direct)
                                    volumeTarget = VolumeTarget(direct, id, kind)
                                    useVolumeMemory(id, kind)
                                }
                            }
                            activeUsbPolicy = direct?.let {
                                ActiveUsbPolicy(prep.usbRevision, prep.softwareVolume, prep.inputs.settings.convert)
                            }
                            active = opened
                            if (direct == null) {
                                val id = chosen?.let { dacId(context, audio, it.attachment) }
                                // Android passes a bit-perfect mixer's samples past its media volume,
                                // so the sink scales them using the DAC's shared Android media level and dB curve.
                                if (opened.driver == BitPerfectDriver.ANDROID_MIXER) {
                                    val saved = id?.let { dacMemory(context).mediaVolume(it) }
                                    val level = saved ?: currentMediaLevelOnDac(context, audio) ?: DacMemory.MEDIA_DEFAULT
                                    val dbSteps = mixerVolumeDbSteps(audio)
                                    sinkVolume = SinkVolume.of(opened, level, dbSteps)
                                    volumeTarget = id?.let { VolumeTarget(opened, it, VolumeKind.ANDROID_MEDIA) }
                                    id?.let { useVolumeMemory(it, VolumeKind.ANDROID_MEDIA) }
                                }
                            }
                            publishVolume(direct?.volume)
                            DacVolume.onSoftwareLevel(
                                if (direct == null) sinkVolume?.level else direct.takeIf { it.softwareVolume }?.softwareLevel,
                            )
                            null
                        }
                    }
                }
                if (abortReason != null) {
                    if (abortReason == "usb_detached") direct?.markDetached()
                    runCatching { opened.close() }.onFailure { Log.w(TAG, "Could not close aborted transport", it) }
                    if (direct != null) {
                        synchronized(this) {
                            if (active !is UsbDirectTransport && parked == null) letGoOfUsb()
                        }
                    }
                    throw BitPerfectTransportException(abortReason, kind = FailureKind.ROUTE_CHANGED)
                }
                transport = opened
            }
        } finally {
            synchronized(this) {
                if (openingRequester === requester) {
                    openingRequester = null
                    openCancelledByRelease = false
                }
            }
        }
        // Why a preferred output was passed over is for the logs, not the screen.
        supervisor.note?.let {
            Log.i(TAG, "Using ${transport.driver.label} for $format; passed over $it")
            OutputDiagnostics.recordPassedOver(transport.driver, it, transport.sampleRate, transport.validBits) {
                // Android's side of a USB DAC: what it offered, when the mixer was passed over or Direct PCM plays.
                if (it.driver == BitPerfectDriver.ANDROID_MIXER ||
                    (transport.driver == BitPerfectDriver.DIRECT_PCM && androidUsb)
                ) {
                    androidUsbDetail(context, audio, format, transport)
                } else {
                    ""
                }
            }
        }
        OutputDiagnostics.noteOpened(
            transport.driver,
            OutputDiagnostics.openSummary(
                driver = transport.driver,
                usbIds = (transport as? UsbDirectTransport)?.usbIds,
                sourceRate = format.sampleRate,
                sourceBits = format.sourceBits,
                outRate = transport.sampleRate,
                container = transport.outputBits,
                validBits = transport.validBits,
                converted = chosen?.convert == true,
                volume = transport.selectedVolumeMode,
            ),
        )
        return transport
    }

    @Synchronized
    private fun recover(
        supervisor: OutputSupervisor,
        reopen: ReopenState,
        transport: BitPerfectTransport,
        reason: TransportFailure,
        requester: Any,
    ): Boolean {
        if (owner !== requester || active !== transport) return false
        if (reason.policy) {
            // Not a fault: nothing is blocked, counted or waited on beyond the DAC's own settle.
            val direct = effectiveMode == BitPerfectMode.USB_DIRECT
            // The settle time is in place before the flag that waits on it.
            if (direct) reopen.directRetryAtMs = android.os.SystemClock.elapsedRealtime() + UsbHandback.FAILED_CLAIM_SETTLE_MS
            reopen.policyReopenDirect = direct
            return true
        }
        if (reason.kind == FailureKind.ROUTE_CHANGED) {
            val usbStillAttached = appContextForApprovals
                ?.let(UsbDirectDevices::manager)
                ?.let(UsbDirectDevices::audioDevice) != null
            // A DAC that is re-enumerating comes back as an Android output shortly.
            // Only for the DAC's own outputs: a wired jack's route loss has no wait.
            if (usbStillAttached && leadTarget?.first === transport) {
                val now = android.os.SystemClock.elapsedRealtime()
                handback.start(UsbHandback.FAILED_CLAIM_SETTLE_MS)
                reopen.androidPollAtMs = now + AndroidWarmup.POLL_MS
                if (transport is UsbDirectTransport) {
                    reopen.directRetryAtMs = now + UsbHandback.FAILED_CLAIM_SETTLE_MS
                }
            }
        }
        // Without the DAC there is nothing to retry: the ladder moves on as before.
        val more = supervisor.recordFailure(reason.kind, mayRetry = transport is UsbDirectTransport && usbDirectAttached())
        com.argon.luvionxt.data.AppDiagnostics.recordUsb(
            "output failed while playing: ${transport.driver.name} kind=${reason.kind.name}, " +
                "code=${OutputDiagnostics.sanitize(reason.message, 64)}, retry=${if (supervisor.retrying) "yes" else "no"}, " +
                "more=${if (more) "yes" else "no"}",
        )
        if (supervisor.retrying) {
            // The claim is given up and taken again after a short settle.
            reopen.directRetryAtMs = android.os.SystemClock.elapsedRealtime() + UsbHandback.FAILED_CLAIM_SETTLE_MS
        }
        return more
    }

    /** When a USB DAC was last seen newly attached (not at the first look); see [AndroidWarmup]. */
    private val usbArrival = UsbArrival()

    /** Time since the DAC was released by Direct USB or attached, whichever is the more recent. */
    private fun androidWarmupSince(): Long? {
        val now = android.os.SystemClock.elapsedRealtime()
        return AndroidWarmup.sinceChange(handback.sinceReleaseMs, usbArrival.seenAtMs?.let { now - it })
    }

    private fun usbAttachedNow(context: Context) =
        UsbDirectDevices.manager(context)?.let(UsbDirectDevices::audioDevice) != null

    private fun attachedUsbDeviceId(context: Context): Int? =
        UsbDirectDevices.manager(context)?.let(UsbDirectDevices::audioDevice)?.deviceId

    /** True when Android routes media to the listed USB DAC but exposes zero bit-perfect mixer and Direct PCM profiles. */
    private fun androidUsbLacksExclusiveOutput(audio: AudioManager?): Boolean {
        if (audio == null || Build.VERSION.SDK_INT < 29 || hasActiveDirectUsb) return false
        val usbAudio = MixerTransport.usbDevice(audio) ?: return false
        if (!mediaTargetsUsb(audio)) return false
        val hasMixer = Build.VERSION.SDK_INT >= 34 &&
            !MixerTransport.bitPerfectProfiles(audio, usbAudio).isNullOrEmpty()
        if (hasMixer) return false
        val hasDirect = DirectAudioTrackTransport.candidateDepths().any { depth ->
            DirectAudioTrackTransport.supports(48_000, 2, depth) ||
                DirectAudioTrackTransport.supports(44_100, 2, depth)
        }
        return !hasDirect
    }

    private fun recordAndroidSupportFact(context: Context, audio: AudioManager?, plan: RoutePlan) {
        val deviceId = attachedUsbDeviceId(context) ?: return
        val hasAndroidExclusive = plan.candidates.any {
            it.driver == BitPerfectDriver.ANDROID_MIXER || it.driver == BitPerfectDriver.DIRECT_PCM
        }
        if (hasAndroidExclusive) {
            usbArrival.clearAndroidUnsupported(deviceId)
        } else if (plan.candidates.isEmpty() &&
            (plan.mode == BitPerfectMode.USB_ANDROID || plan.mode == BitPerfectMode.USB_DIRECT) &&
            androidUsbLacksExclusiveOutput(audio)
        ) {
            usbArrival.markAndroidUnsupported(deviceId)
        }
    }

    /** Whether [plan] is empty only because Android may not offer the DAC's outputs yet. */
    private fun androidWarming(context: Context, plan: RoutePlan): Boolean {
        val deviceId = attachedUsbDeviceId(context)
        return AndroidWarmup.waits(
            mode = plan.mode,
            usbAttached = deviceId != null,
            planHasOutput = plan.candidates.isNotEmpty(),
            sinceChangeMs = androidWarmupSince(),
            knownUnsupported = usbArrival.isAndroidUnsupported(deviceId),
        )
    }

    /** One line when a wait for Android's outputs ends, so a log shows whether it was worth it. */
    private fun noteWarmupEnd(
        context: Context,
        audio: AudioManager,
        reopen: ReopenState,
        plan: RoutePlan,
        warming: Boolean,
    ) {
        val began = reopen.androidWaitStartedAtMs ?: return
        if (warming && plan.candidates.isEmpty()) return
        reopen.androidWaitStartedAtMs = null
        recordAndroidSupportFact(context, audio, plan)
        val waited = android.os.SystemClock.elapsedRealtime() - began
        com.argon.luvionxt.data.AppDiagnostics.recordUsb(
            if (plan.candidates.isNotEmpty()) {
                "Android offered the DAC's outputs after waiting $waited ms"
            } else {
                "Android offered no output for the DAC after waiting $waited ms"
            },
        )
    }

    /** Flush warmup expiry diagnostics when the sink's failover cap cuts off the wait before another [open]. */
    @Synchronized
    private fun onFailoverTimeout(context: Context, reopen: ReopenState, format: StreamFormat) {
        val began = reopen.androidWaitStartedAtMs ?: return
        reopen.androidWaitStartedAtMs = null
        reopen.androidPollAtMs = 0L
        val waited = android.os.SystemClock.elapsedRealtime() - began
        com.argon.luvionxt.data.AppDiagnostics.recordUsb(
            "Android offered no output for the DAC after waiting $waited ms",
        )
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        val plan = plan(context, routingInputs(context, audio, format))
        if (plan.candidates.isEmpty() && plan.mode != BitPerfectMode.OFF) {
            recordNormalWithDac(context, audio, "no output of the plan can open", plan, format)
        }
    }

    private fun usbDirectAttached() =
        appContextForApprovals?.let(UsbDirectDevices::manager)?.let(UsbDirectDevices::audioDevice) != null

    /** Opens exactly [candidate]. Trying anything else is the supervisor's business. */
    private fun openCandidate(
        context: Context,
        audio: AudioManager,
        inputs: RoutingInputs,
        reopen: ReopenState,
        candidate: RouteCandidate,
        retrying: Boolean,
        onDirectDac: (DacId) -> Unit,
    ): BitPerfectTransport {
        val format = inputs.format
        if (candidate.driver != BitPerfectDriver.USB_DIRECT) closeParked()
        return when (candidate.driver) {
            BitPerfectDriver.USB_DIRECT -> openUsbDirect(context, format, reopen, candidate.convert, retrying, onDirectDac)
            BitPerfectDriver.ANDROID_MIXER -> {
                if (Build.VERSION.SDK_INT < 34) throw BitPerfectTransportException("android_version")
                MixerTransport.open(
                    audio, format.sampleRate, format.channels, format.sourceBits, candidate.convert,
                )
            }
            BitPerfectDriver.AAUDIO_EXCLUSIVE -> {
                if (Build.VERSION.SDK_INT < 27) throw BitPerfectTransportException("android_version")
                ExclusiveTransport.open(
                    audio, format.sampleRate, format.channels, format.sourceBits, candidate.convert,
                    // The exact candidate has already answered for the track's own format.
                    skipExact = candidate.convert,
                )
            }
            BitPerfectDriver.DIRECT_PCM -> {
                if (Build.VERSION.SDK_INT < 29) throw BitPerfectTransportException("android_version")
                val wired = candidate.attachment.startsWith(WIRED_ATTACHMENT)
                val device = if (wired) {
                    ExclusiveTransport.wiredHiResDevice(audio)
                } else {
                    MixerTransport.usbDevice(audio)
                } ?: throw BitPerfectTransportException("exclusive_unavailable", kind = FailureKind.ROUTE_CHANGED)
                val profile = if (wired) inputs.device.wired?.profile else inputs.device.androidUsb?.profile
                DirectAudioTrackTransport.open(
                    device = device,
                    rate = candidate.sampleRate,
                    channels = candidate.channels,
                    bits = candidate.bits,
                    routing = DirectRouting.of(
                        wired,
                        usbAttached = MixerTransport.usbDevice(audio) != null ||
                            UsbDirectDevices.manager(context)?.let(UsbDirectDevices::audioDevice) != null,
                        competing = inputs.device.hasBluetooth || inputs.device.selectedOutputKind != null,
                    ),
                    progressTimeoutMs = requireNotNull(profile).progressTimeoutMs,
                )
            }
        }
    }

    /** With [retrying], Direct USB is tried again after failing while playing; see [UsbDirectTransport.widerFirst]. */
    private fun openUsbDirect(
        context: Context,
        format: StreamFormat,
        reopen: ReopenState,
        convert: Boolean,
        retrying: Boolean,
        onDirectDac: (DacId) -> Unit,
    ): BitPerfectTransport {
        val usb = UsbDirectDevices.manager(context)
        val device = usb?.let(UsbDirectDevices::audioDevice)
        if (usb == null || device == null) {
            throw BitPerfectTransportException("no_usb", kind = FailureKind.ROUTE_CHANGED)
        }
        val devKey = deviceKey(device)
        val prefs = context.getSharedPreferences(CAPABILITY_PREFS, Context.MODE_PRIVATE)
        val id = usbDacId(device)
        val memory = dacMemory(context)
        retuneParked(context, format, reopen, convert)?.let { (retuned, retunedId) ->
            retunedId?.let(onDirectDac)
            return retuned
        }
        // A level saved by an earlier version counts only up to the starting cap.
        val legacy = prefs.getFloat("$LEGACY_VOLUME_PREFIX$devKey", -1f)
            .takeIf { it > 0f && it <= 1f }?.coerceAtMost(DacMemory.START_CAP)
        var asked: VolumeKind? = null
        try {
            return UsbDirectTransport.open(
                manager = usb,
                device = device,
                rate = format.sampleRate,
                channels = format.channels,
                sourceBits = format.sourceBits,
                convert = convert,
                allowFixedVolume = isFixedVolumeApproved(context, device),
                savedLevel = { kind ->
                    asked = kind
                    memory.volume(id, kind) ?: memory.oldDirectVolume(id, legacy)
                },
                softwareVolume = AppSettings.usbSoftwareVolume.value,
                keepAliveSpeaker = context.getSystemService(AudioManager::class.java)
                    ?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                    ?.firstOrNull { it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER },
                widerFirst = retrying,
            ).also { direct ->
                com.argon.luvionxt.data.AppDiagnostics.updateUsbOpen(
                    "path=${if (retrying) "retry" else "fresh"} usb=${direct.usbIds} ${direct.setupLabel}",
                )
                prefs.edit().putBoolean("usb_hw_vol_$devKey", direct.volume != null).apply()
                val kind = directKind(direct)
                // Restore DAC hardware volume to 0 dB on Direct USB close so Android's
                // mixer / media paths are never double-attenuated — unless Android refused
                // to control media volume on this DAC, in which case release at a safe
                // MEDIA_DEFAULT level instead of full-scale 0 dB.
                direct.releaseLevel = DacMemory.MEDIA_DEFAULT.takeIf { memory.volumeRefused(id) }
                // An old level moves only to a control that actually took it.
                if (kind == asked) {
                    memory.adoptOldVolume(id, kind, legacy)
                    prefs.edit().remove("$LEGACY_VOLUME_PREFIX$devKey").apply()
                }
                onDirectDac(id)
            }
        } catch (error: BitPerfectTransportException) {
            if (error.awaitsHandback &&
                (error.message == UsbDirectTransport.CLOSING_MESSAGE ||
                    error.message == UsbDirectTransport.CANNOT_OPEN_MESSAGE)
            ) {
                // Nothing was claimed: the stream before this one is still being
                // released or the DAC is waking from USB suspend. Poll briefly
                // within FAILOVER_LIMIT_MS instead of condemning Direct USB.
                val retryMs = UsbHandback.CLOSING_RETRY_MS
                handback.start(retryMs)
                val now = android.os.SystemClock.elapsedRealtime()
                reopen.androidPollAtMs = now + retryMs
                if (retrying || reopen.policyReopenDirect) {
                    reopen.directRetryAtMs = now + retryMs
                }
            } else if (error.awaitsHandback) {
                handback.start(UsbHandback.FAILED_CLAIM_SETTLE_MS)
                // The claim may have reset what Android had set.
                synchronized(this) { forgetMediaVolume() }
            }
            if (error.message == "volume_unavailable") {
                prefs.edit().putBoolean("usb_hw_vol_$devKey", false).apply()
                _usbHasHardwareVolume.value = false
                synchronized(this) { requestFixedVolumeApproval(context, device) }
            }
            throw error
        }
    }

    /** Where a change on [transport] is saved: its own memory, however late it arrives. */
    private data class VolumeTarget(val transport: BitPerfectTransport, val dac: DacId, val kind: VolumeKind)
    @Volatile private var volumeTarget: VolumeTarget? = null

    private val volumeState = VolumeState()

    private fun useVolumeMemory(dac: DacId, kind: VolumeKind) {
        if (volumeState.use(VolumeState.Memory(dac, kind))) {
            Log.i(TAG, "Volume memory: $kind (was ${volumeState.last?.kind ?: "none"})")
        }
    }

    private fun directKind(transport: UsbDirectTransport) =
        if (transport.volume != null) VolumeKind.DIRECT_HARDWARE else VolumeKind.DIRECT_SOFTWARE

    /** The app's own volume and pre-computed gain for an open bit-perfect mixer output. */
    private data class SinkVolume(
        val transport: BitPerfectTransport,
        val level: Float,
        val gain: Double,
        val dbSteps: FloatArray?,
    ) {
        fun withLevel(next: Float): SinkVolume = of(transport, next, dbSteps)

        companion object {
            fun of(transport: BitPerfectTransport, level: Float, dbSteps: FloatArray?): SinkVolume {
                val gain = MediaVolumeCurve.gainForTable(level, dbSteps)
                return SinkVolume(transport, level, gain, dbSteps)
            }
        }
    }
    @Volatile private var sinkVolume: SinkVolume? = null

    /** Cached validated `STREAM_MUSIC` dB tables keyed by (deviceType, maxIndex); empty array = invalid. */
    private val mixerDbTableCache = java.util.concurrent.ConcurrentHashMap<Pair<Int, Int>, FloatArray>()

    private fun sinkLevel(transport: BitPerfectTransport): Float? {
        if (transport.driver != BitPerfectDriver.ANDROID_MIXER) return null
        return sinkVolume?.takeIf { it.transport === transport }?.level ?: DacMemory.MEDIA_DEFAULT
    }

    private fun sinkGain(transport: BitPerfectTransport): Double? {
        if (transport.driver != BitPerfectDriver.ANDROID_MIXER) return null
        return sinkVolume?.takeIf { it.transport === transport }?.gain
            ?: BitPerfectPcm.softwareGain(DacMemory.MEDIA_DEFAULT)
    }

    private fun currentMediaLevelOnDac(context: Context, audio: AudioManager?): Float? {
        if (mediaGuard.engaged) {
            return mediaGuard.targetIndex
                ?.let { it.toFloat() / mediaMax.coerceAtLeast(1) }
                ?.takeIf { it > 0f && it <= 1f }
                ?: DacMemory.MEDIA_DEFAULT
        }
        if (audio == null || !mediaOnDac(audio) || !mediaDacCertain(context, audio)) return null
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) return null
        val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        return (current.toFloat() / max).takeIf { it > 0f && it <= 1f }
    }

    private fun mixerVolumeDbSteps(audio: AudioManager?): FloatArray? {
        if (audio == null || Build.VERSION.SDK_INT < 28) return null
        val usb = MixerTransport.usbDevice(audio) ?: return null
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) return null
        val cached = mixerDbTableCache.computeIfAbsent(usb.type to max) {
            val raw = FloatArray(max + 1) { index ->
                runCatching { audio.getStreamVolumeDb(AudioManager.STREAM_MUSIC, index, usb.type) }
                    .getOrDefault(Float.NaN)
            }
            MediaVolumeCurve.validate(raw) ?: FloatArray(0)
        }
        return cached.takeIf { it.size >= 2 }
    }

    private val mediaVolume = MediaVolumeRequest()

    private val _guardedLevel = MutableStateFlow<Float?>(null)

    /** The loudness held while Android will not lower its volume, as a share of its range; null when not reducing. */
    val guardedMediaLevel: StateFlow<Float?> = _guardedLevel.asStateFlow()

    private val _volumeEvents = MutableStateFlow(0)

    /** Counts every change of a volume in force, so a screen reads Android's again. */
    val volumeEvents: StateFlow<Int> = _volumeEvents.asStateFlow()
    private var mediaMax = 15

    private fun publishMediaVolume() {
        _guardedLevel.value = mediaGuard.targetIndex?.let { it.toFloat() / mediaMax.coerceAtLeast(1) }
        _volumeEvents.value += 1
    }

    /** What the bound [MediaVolumeGuard] needs to know about Android's volume steps. */
    @Volatile private var volumeSteps: ((Int, Int) -> Float)? = null
    private val mediaGuard = MediaVolumeGuard { current, target -> volumeSteps?.invoke(current, target) ?: 1f }

    /** The last media volume step seen on the DAC, so only a change counts as the listener's. */
    private var seenMediaIndex: Int? = null
    private var routeCheckedAtMs = 0L

    /**
     * Whether USB still lists the DAC. Android drops its output a moment after
     * USB does, and in between the DAC cannot be told apart from a new one.
     */
    private fun usbDacPresent(context: Context): Boolean =
        UsbDirectDevices.manager(context)?.let(UsbDirectDevices::audioDevice) != null

    /** A USB DAC that Android drives is due its media volume, bit-perfect on or off. */
    private fun armMediaVolume(context: Context, androidDrives: Boolean = false) {
        val manager = UsbDirectDevices.manager(context) ?: return
        val device = UsbDirectDevices.audioDevice(manager) ?: return
        // Direct USB is about to take this one over and set its own volume.
        if (!androidDrives && effectiveMode == BitPerfectMode.USB_DIRECT && manager.hasPermission(device)) return
        mediaVolume.arm(device.deviceId)
    }

    private fun forgetMediaVolume() {
        mediaVolume.clear()
        mediaGuard.release()
        seenMediaIndex = null
        volumeState.leave(VolumeKind.ANDROID_MEDIA)
        publishMediaVolume()
    }

    /**
     * Puts the listener's media volume, else [DacMemory.MEDIA_DEFAULT], in place
     * before sound reaches a USB DAC through Android. Android keeps that volume
     * per output, only sets the active one and may ignore the request: playback
     * carries on, and where it shows more than the default ReChord plays quieter.
     * A bit-perfect mixer ignores the volume and Direct USB bypasses it.
     */
    @Synchronized
    private fun applyMediaVolume(context: Context) {
        val open = active
        if (open is UsbDirectTransport || open?.driver == BitPerfectDriver.ANDROID_MIXER) {
            // ReChord's volume applies here; the next Android path asks afresh.
            forgetMediaVolume()
            return
        }
        if (!mediaVolume.pending) return
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        val usb = MixerTransport.usbDevice(audio) ?: return
        // Playback is going elsewhere: the request waits.
        if (!mediaOnDac(audio)) return
        val attached = UsbDirectDevices.manager(context)?.let(UsbDirectDevices::audioDevice) ?: return
        val id = dacId(context, audio, ANDROID_USB_ATTACHMENT + usb.id) ?: return
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        mediaMax = max
        val fallback = DacMemory.mediaIndex(DacMemory.MEDIA_DEFAULT, max)
        val certain = mediaDacCertain(context, audio)
        val saved = if (certain) dacMemory(context).mediaVolume(id) else null
        val target = saved?.let { DacMemory.mediaIndex(it, max) } ?: fallback
        val before = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val outcome = mediaVolume.attempt(
            attachment = attached.deviceId,
            targetsDac = true,
            target = target,
            fallback = fallback,
            read = { audio.getStreamVolume(AudioManager.STREAM_MUSIC) },
            set = { audio.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0) },
            mayRaise = certain,
        )
        if (outcome != MediaVolumeRequest.Outcome.Applied && outcome !is MediaVolumeRequest.Outcome.Refused) return
        seenMediaIndex = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        // The level is in place: changes from here are saved as Android's.
        useVolumeMemory(id, VolumeKind.ANDROID_MEDIA)
        val refused = outcome is MediaVolumeRequest.Outcome.Refused
        if (refused) Log.w(TAG, "Android did not set the media volume")
        // Only a volume that moved clears a refusal: one already in place proves nothing.
        if (certain && (refused || seenMediaIndex != before)) dacMemory(context).saveVolumeRefused(id, refused)
        // This request supersedes any earlier reduction, another DAC's included.
        val guardTarget = if (certain) target else fallback
        if (outcome is MediaVolumeRequest.Outcome.Refused && outcome.current > guardTarget) {
            volumeSteps = { current, goal -> reductionGain(audio, usb.type, current, goal, max) }
            mediaGuard.engage(outcome.current, guardTarget)
        } else {
            mediaGuard.release()
        }
        publishMediaVolume()
    }

    private fun reductionGain(audio: AudioManager, type: Int, current: Int, target: Int, max: Int): Float {
        fun decibels(index: Int) = if (Build.VERSION.SDK_INT >= 28) {
            runCatching { audio.getStreamVolumeDb(AudioManager.STREAM_MUSIC, index, type) }.getOrNull()
        } else {
            null
        }
        return MediaVolumeGuard.gainFor(current, target, max, decibels(current), decibels(target))
    }

    /** A system setting changed: save the DAC's media volume if the listener moved it. */
    @Synchronized
    private fun onMediaVolumeChanged(context: Context) {
        try {
            handleMediaVolumeChanged(context)
        } finally {
            publishMediaVolume()
        }
    }

    private fun handleMediaVolumeChanged(context: Context) {
        applyMediaVolume(context)
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        val attached = UsbDirectDevices.manager(context)?.let(UsbDirectDevices::audioDevice) ?: return
        val open = active
        if (open is UsbDirectTransport || open?.driver == BitPerfectDriver.ANDROID_MIXER) return
        if (!mediaVolume.isSettled(attached.deviceId)) return
        if (volumeState.current?.kind != VolumeKind.ANDROID_MEDIA) return
        val usb = MixerTransport.usbDevice(audio) ?: return
        if (!mediaOnDac(audio)) {
            forgetMediaVolume()
            return
        }
        if (!mediaDacCertain(context, audio)) {
            mediaGuard.onVolume(audio.getStreamVolume(AudioManager.STREAM_MUSIC))
            return
        }
        val index = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (index == seenMediaIndex) return
        seenMediaIndex = index
        // A level above the default reached while still reducing is not a choice of one.
        if (mediaGuard.engaged && !mediaGuard.onVolume(index)) return
        val id = dacId(context, audio, ANDROID_USB_ATTACHMENT + usb.id) ?: return
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        dacMemory(context).saveMediaVolume(id, index.toFloat() / max)
    }

    /**
     * Follows media on and off the DAC, which no device callback reports: a
     * reduction ends once media has left, never before, and the DAC is asked
     * again when media returns. Looked up at most once a second.
     */
    @Synchronized
    private fun followMediaRoute(context: Context) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - routeCheckedAtMs < ROUTE_CHECK_INTERVAL_MS) return
        routeCheckedAtMs = now
        leaveMediaIfOffDac(context)
        armMediaVolume(context, androidDrives = true)
    }

    @Synchronized
    private fun leaveMediaIfOffDac(context: Context) {
        val attached = UsbDirectDevices.manager(context)?.let(UsbDirectDevices::audioDevice)
        if (!mediaGuard.engaged && (attached == null || !mediaVolume.isSettled(attached.deviceId))) return
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        if (!mediaOnDac(audio)) forgetMediaVolume()
    }

    /**
     * Whether ReChord's media is on the USB DAC: Android routes media there and
     * the listener's pick, or the newest connection, does not send it elsewhere.
     */
    private fun mediaOnDac(audio: AudioManager): Boolean {
        val wanted = selectedOutputKind(audio) ?: AudioRouting.newestKind
        return (wanted == null || wanted == AudioRouting.Kind.USB) && mediaTargetsUsb(audio)
    }

    /** The reduction for [transport]: only an exclusive output on a USB DAC that follows media volume. */
    private fun reductionOn(transport: BitPerfectTransport): Float {
        if (transport.driver == BitPerfectDriver.USB_DIRECT || transport.driver == BitPerfectDriver.ANDROID_MIXER) {
            return 1f
        }
        return if (leadTarget?.first === transport) mediaGuard.gain else 1f
    }

    /**
     * Whether the DAC whose volume would be read or set is known: Android must
     * say where media plays, which it only does from Android 13, and one USB DAC
     * must be attached.
     */
    private fun mediaDacCertain(context: Context, audio: AudioManager): Boolean {
        if (Build.VERSION.SDK_INT < 33) return false
        val usbOutputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter { AudioRouting.kindOf(it.type) == AudioRouting.Kind.USB }
            .map { it.address }
            .distinct()
        val attached = UsbDirectDevices.manager(context)?.deviceList?.values.orEmpty()
            .count(UsbDirectDevices::isAudioPlaybackDevice)
        return usbOutputs.size == 1 && attached == 1
    }

    private fun mediaTargetsUsb(audio: AudioManager): Boolean {
        val target = if (Build.VERSION.SDK_INT >= 33) {
            val media = android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .build()
            audio.getAudioDevicesForAttributes(media).firstOrNull()?.type
        } else {
            AudioRouting.activeOf(audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS), null)?.type
        }
        return target != null && AudioRouting.kindOf(target) == AudioRouting.Kind.USB
    }

    private val memoryLock = Any()
    @Volatile private var memoryInstance: DacMemory? = null

    private fun dacMemory(context: Context): DacMemory = memoryInstance ?: synchronized(memoryLock) {
        memoryInstance ?: DacMemory(
            object : DacMemory.Store {
                private val prefs = context.applicationContext
                    .getSharedPreferences(MEMORY_PREFS, Context.MODE_PRIVATE)

                override fun get(key: String): String? = prefs.getString(key, null)
                override fun put(key: String, value: String) = prefs.edit().putString(key, value).apply()
                override fun clear() = prefs.edit().clear().apply()
            },
            stamp = "${BuildConfig.VERSION_CODE}|${Build.FINGERPRINT}",
        ).also { memoryInstance = it }
    }

    private fun usbDacId(device: UsbDevice): DacId = DacId.usb(
        model = "${device.vendorId}:${device.productId}:${device.manufacturerName.orEmpty()}:" +
            device.productName.orEmpty(),
        serial = runCatching { device.serialNumber }.getOrNull().orEmpty(),
    )

    /** Which DAC a candidate's attachment stands for, the same one whichever path reaches it. */
    private fun dacId(context: Context, audio: AudioManager?, attachment: String): DacId? {
        val wired = attachment.startsWith(WIRED_ATTACHMENT)
        val device = audio?.let {
            if (wired) ExclusiveTransport.wiredHiResDevice(it) else MixerTransport.usbDevice(it)
        }
        if (!wired) {
            val manager = UsbDirectDevices.manager(context)
            val direct = manager?.let(UsbDirectDevices::audioDevice)
            // With several USB devices attached, the USB identity must belong to
            // the output Android names; Direct USB has no Android output.
            val matches = direct != null && (device == null || manager.deviceList.size == 1 ||
                direct.productName?.let { device.productName?.toString()?.contains(it) } == true)
            if (matches) return usbDacId(requireNotNull(direct))
        }
        if (device == null) return null
        val address = if (Build.VERSION.SDK_INT >= 28) device.address.orEmpty() else ""
        return DacId.output(device.type, device.productName?.toString().orEmpty(), address)
    }

    private fun saveLastingFailure(candidate: RouteCandidate, reason: SkipReason) {
        // A Direct USB stall is held only until the app restarts: a DAC that
        // misses a format change once is not given up for good.
        if (isDirectStall(candidate, reason)) return
        val context = appContextForApprovals ?: return
        val audio = context.getSystemService(AudioManager::class.java)
        val id = dacId(context, audio, candidate.attachment) ?: return
        dacMemory(context).saveFailure(id, candidate, reason)
    }

    /** Includes stalls saved by earlier versions, which are no longer honoured. */
    private fun isDirectStall(candidate: RouteCandidate, reason: SkipReason) =
        candidate.driver == BitPerfectDriver.USB_DIRECT && reason == SkipReason.STALLED

    /**
     * What a USB DAC was last given its lead-in silence for: the format on the
     * wire, which is what the DAC switches on. A 16-bit track kept on a 24-bit
     * setup is no switch.
     */
    private data class LeadFormat(
        val dac: String,
        val driver: BitPerfectDriver,
        val sampleRate: Int,
        val outputBits: Int,
        val validBits: Int,
    )

    /** The DAC behind the open transport; null on an output that gets no lead-in. */
    @Volatile private var leadTarget: Pair<BitPerfectTransport, DacId>? = null
    private var leadDue: Pair<BitPerfectTransport, LeadFormat>? = null
    private var leadHeard: LeadFormat? = null

    private val _leadInChoice = MutableStateFlow<Int?>(null)

    /** The attached USB DAC's lead-in silence in milliseconds; null without one. */
    val leadInChoice: StateFlow<Int?> = _leadInChoice.asStateFlow()

    @Synchronized
    private fun leadInMs(transport: BitPerfectTransport): Int {
        val (_, id) = leadTarget?.takeIf { it.first === transport } ?: return 0
        val format = LeadFormat(
            id.read.first(), transport.driver, transport.sampleRate, transport.outputBits, transport.validBits,
        )
        if (format == leadHeard) return 0
        // Not heard until played through: a reopen during the silence gets it again.
        leadHeard = null
        leadDue = transport to format
        val context = appContextForApprovals ?: return 0
        return dacMemory(context).leadInMs(id)
    }

    @Synchronized
    private fun leadInPlayed(transport: BitPerfectTransport) {
        leadDue?.takeIf { it.first === transport }?.let { leadHeard = it.second }
    }

    @Synchronized
    private fun forgetLeadIn() {
        leadHeard = null
    }

    /** The USB DAC whose settings apply: the attached one, held or listed. */
    private fun attachedUsbDac(context: Context, audio: AudioManager?): DacId? {
        val listed = audio?.let(MixerTransport::usbDevice)
        return dacId(context, audio, ANDROID_USB_ATTACHMENT + listed?.id)
    }

    private fun refreshLeadIn(context: Context, audio: AudioManager?) {
        val id = attachedUsbDac(context, audio)
        if (id == null) leadHeard = null
        _leadInChoice.value = id?.let(dacMemory(context)::leadInMs)
    }

    /** Takes effect the next time an output opens; playback is left alone. */
    @Synchronized
    fun chooseLeadIn(context: Context, millis: Int) {
        val id = attachedUsbDac(context, context.getSystemService(AudioManager::class.java)) ?: return
        dacMemory(context).saveLeadInMs(id, millis)
        leadHeard = null
        _leadInChoice.value = millis
    }

    /** A stopped Direct USB stream whose DAC is still claimed, waiting to be retuned. */
    private class Parked(
        val transport: UsbDirectTransport,
        val requester: Any,
        val policy: ActiveUsbPolicy?,
        val expiry: ScheduledFuture<*>,
    )

    @Volatile private var parkedStream: Parked? = null
    private val parked: UsbDirectTransport? get() = parkedStream?.transport
    private val parkTimer by lazy {
        Executors.newSingleThreadScheduledExecutor { Thread(it, "ReChord-DAC-park").apply { isDaemon = true } }
    }

    private val _reconnectOnRateChange = MutableStateFlow<Boolean?>(null)

    /** Whether the attached USB DAC is released between formats; null without one. */
    val reconnectOnRateChange: StateFlow<Boolean?> = _reconnectOnRateChange.asStateFlow()

    private fun attachedDirectDac(context: Context): DacId? =
        UsbDirectDevices.manager(context)?.let(UsbDirectDevices::audioDevice)?.let(::usbDacId)

    private fun refreshRateSwitching(context: Context) {
        _reconnectOnRateChange.value =
            attachedDirectDac(context)?.let(dacMemory(context)::reconnectsOnRateChange)
    }

    /** Playback is left alone; the choice applies at the next change of format. */
    @Synchronized
    fun chooseRateSwitching(context: Context, reconnect: Boolean) {
        val id = attachedDirectDac(context) ?: return
        dacMemory(context).saveReconnectOnRateChange(id, reconnect)
        _reconnectOnRateChange.value = reconnect
        // What failed under the other choice may work under this one. The open
        // stream's policy is untouched, so playback carries on.
        routeMemory.invalidate { it.driver == BitPerfectDriver.USB_DIRECT }
        if (reconnect) closeParkedAsync(detachParkedLocked())
    }

    @Synchronized
    private fun park(requester: Any): Boolean {
        if (owner !== requester) return false
        val transport = active as? UsbDirectTransport ?: return false
        val context = appContextForApprovals ?: return false
        val dac = attachedDirectDac(context) ?: return false
        if (policyChange(transport) != null || dacMemory(context).reconnectsOnRateChange(dac)) return false
        if (!transport.park()) return false
        val expiry = parkTimer.schedule({ expireParked(transport) }, PARK_MS, TimeUnit.MILLISECONDS)
        parkedStream = Parked(transport, requester, activeUsbPolicy, expiry)
        leasedStatus = null
        owner = null
        active = null
        // The volume control stays on the parked DAC, so a change made now is kept.
        activeUsbPolicy = null
        return true
    }

    private fun expireParked(transport: UsbDirectTransport) {
        closeParked { it.transport === transport }
    }

    private fun discardParked(requester: Any) {
        closeParked { it.requester === requester }
    }

    /** Detaches a parked DAC under this monitor without running blocking USB close I/O. */
    private fun detachParkedLocked(predicate: (Parked) -> Boolean = { true }): Parked? {
        val held = parkedStream ?: return null
        if (!predicate(held)) return null
        parkedStream = null
        held.expiry.cancel(false)
        if (volumeTarget?.transport === held.transport) volumeTarget = null
        leadHeard = null
        letGoOfUsb()
        publishIdle()
        return held
    }

    /** Closes a detached parked DAC outside this monitor and refreshes handback on completion. */
    private fun closeDetachedParked(held: Parked) {
        runCatching { held.transport.close() }.onFailure { Log.w(TAG, "Could not close the parked DAC", it) }
        synchronized(this) {
            if (active !is UsbDirectTransport && parked == null) {
                if (usbDirectAttached()) handback.start() else handback.clear()
            }
        }
    }

    private fun closeParkedAsync(held: Parked?) {
        if (held != null) parkTimer.execute { closeDetachedParked(held) }
    }

    /** Gives a parked DAC back to Android, closing USB I/O outside this monitor. */
    private fun closeParked(predicate: (Parked) -> Boolean = { true }) {
        val held = synchronized(this) { detachParkedLocked(predicate) } ?: return
        closeDetachedParked(held)
    }

    /** Whether Direct USB would still open the parked DAC the way it was opened. */
    private fun isParkedPolicyCurrent(held: Parked): Boolean {
        val policy = held.policy ?: return false
        return effectiveMode == BitPerfectMode.USB_DIRECT && policy.revision == routeMemory.usbRevision &&
            policy.softwareVolume == AppSettings.usbSoftwareVolume.value &&
            policy.convert == AppSettings.convertForLimitedDac.value
    }

    /** Starts the handback once Direct USB has closed. */
    private fun letGoOfUsb() {
        val usbStillAttached = appContextForApprovals
            ?.let(UsbDirectDevices::manager)
            ?.let(UsbDirectDevices::audioDevice) != null
        if (usbStillAttached) handback.start() else handback.clear()
        volumeState.leave(VolumeKind.DIRECT_HARDWARE, VolumeKind.DIRECT_SOFTWARE)
        // Direct USB drove the DAC: Android's volume is due again.
        forgetMediaVolume()
        // Android drives the released DAC at full hardware volume, whichever
        // driver stays selected.
        if (usbStillAttached) appContextForApprovals?.let { armMediaVolume(it, androidDrives = true) }
        publishVolume(null)
        DacVolume.onSoftwareLevel(null)
    }

    /** Moves the parked DAC to [format]; null with none parked. A failure closes it for a fresh claim. */
    private fun retuneParked(
        context: Context,
        format: StreamFormat,
        reopen: ReopenState,
        convert: Boolean,
    ): Pair<BitPerfectTransport, DacId?>? {
        val device = UsbDirectDevices.manager(context)?.let(UsbDirectDevices::audioDevice)
        val (held, policyOk) = synchronized(this) {
            val h = parkedStream ?: return null
            parkedStream = null
            h.expiry.cancel(false)
            h to isParkedPolicyCurrent(h)
        }
        val retuned = runCatching {
            check(policyOk) { "USB settings changed" }
            check(device != null && device.deviceId == held.transport.usbDeviceId) { "Another DAC" }
            held.transport.retune(format.sampleRate, format.channels, format.sourceBits, convert)
        }.getOrElse { error ->
            Log.w(TAG, "Could not retune; claiming the DAC again", error)
            com.argon.luvionxt.data.AppDiagnostics.recordUsb(
                "USB retune failed: ${OutputDiagnostics.sanitize(error.message.orEmpty(), 120)}",
            )
            synchronized(this) {
                if (volumeTarget?.transport === held.transport) volumeTarget = null
                leadHeard = null
                letGoOfUsb()
                publishIdle()
            }
            closeDetachedParked(held)
            if (OutputDiagnostics.splitNative(error.message).first == UsbDirectTransport.RATE_NOT_OFFERED) {
                // The DAC said it lacks the rate: no retry, the ladder moves on once Android has it back.
                throw BitPerfectTransportException(
                    "format", error, FailureKind.FORMAT_REJECTED, awaitsHandback = device != null,
                )
            }
            // The fresh claim is the retry: it waits a short settle, not Android taking the DAC back.
            if (device != null) {
                reopen.directRetryAtMs = android.os.SystemClock.elapsedRealtime() + UsbHandback.FAILED_CLAIM_SETTLE_MS
            }
            throw BitPerfectTransportException(
                UsbDirectTransport.RETUNE_FAILED, error, awaitsHandback = true, retrySame = true,
            )
        }
        (retuned as? UsbDirectTransport)?.let {
            com.argon.luvionxt.data.AppDiagnostics.updateUsbOpen("path=retune usb=${it.usbIds} ${it.setupLabel}")
        }
        return retuned to device?.let(::usbDacId)
    }

    private var driverDac: String? = null

    /** Applies the USB driver saved for a newly connected DAC, or the default without one. */
    private fun applySavedDriver(context: Context, audio: AudioManager?) {
        val id = UsbDirectDevices.manager(context)?.let(UsbDirectDevices::audioDevice)?.let(::usbDacId)
        if (id == null && audio != null && MixerTransport.usbDevice(audio) != null) {
            // Android still lists the USB DAC (e.g. brief USB reset or re-enumeration):
            // do not treat a transient UsbManager absence as an unplug and revert the mode.
            return
        }
        val name = id?.read?.first()
        if (name == driverDac) return
        driverDac = name
        val memory = dacMemory(context)
        val current = AppSettings.usbBitPerfectDriver.value
        val saved = id?.let(memory::driver)
        if (saved != null && memory.defaultDriver == null) memory.defaultDriver = current
        val wanted = saved ?: memory.defaultDriver ?: return
        if (wanted != current) AppSettings.setUsbBitPerfectDriver(wanted)
    }

    /** The listener chose a USB driver: it belongs to the connected DAC, or is the default. */
    @Synchronized
    fun chooseUsbDriver(context: Context, driver: BitPerfectMode) {
        val memory = dacMemory(context)
        val id = UsbDirectDevices.manager(context)?.let(UsbDirectDevices::audioDevice)?.let(::usbDacId)
        if (id == null) {
            memory.defaultDriver = driver
        } else {
            if (memory.defaultDriver == null) memory.defaultDriver = AppSettings.usbBitPerfectDriver.value
            memory.saveDriver(id, driver)
        }
        AppSettings.setUsbBitPerfectDriver(driver)
    }

    /** Forgets every DAC. A connected one goes to the starting level at once. */
    fun resetSavedDacSettings(context: Context) {
        var clearedParked: Parked? = null
        synchronized(this) {
            clearedParked = detachParkedLocked()
            val memory = dacMemory(context)
            val defaultDriver = memory.defaultDriver
            memory.clear()
            defaultDriver?.let(AppSettings::setUsbBitPerfectDriver)
            val prefs = context.getSharedPreferences(CAPABILITY_PREFS, Context.MODE_PRIVATE)
            val legacy = prefs.all.keys.filter { it.startsWith(LEGACY_VOLUME_PREFIX) }
            prefs.edit().apply { legacy.forEach(::remove) }.apply()
            routeMemory.clear()
            routeExhausted = false
            leadHeard = null
            forgetMediaVolume()
            UsbDirectTransport.resetLearnedRingCeiling()
        }
        closeParkedAsync(clearedParked)
        // Outside the lock: DacVolume calls back into this object while holding its own.
        val open = volumeTarget
        val resetLevel = if (open?.kind == VolumeKind.ANDROID_MEDIA) DacMemory.MEDIA_DEFAULT else DacMemory.START_CAP
        if (DacVolume.level.value != null) DacVolume.set(resetLevel)
        // The starting level is not the listener's choice. Queued behind the
        // hardware request above, which saves once the DAC confirms it.
        open?.let { target ->
            volumeExecutor.execute { dacMemory(context).forgetVolume(target.dac, target.kind) }
        }
        refreshReady(context)
        UsbDirectDevices.onChanged?.invoke()
    }

    fun setSoftwareVolume(level: Float) {
        val (transport, dac, kind) = volumeTarget ?: run {
            // An output with no name to save under still follows the control.
            sinkVolume?.takeIf { it.transport === active }?.let { sinkVolume = it.withLevel(level) }
            return
        }
        if (active !== transport && parked !== transport) return
        if (transport is UsbDirectTransport) {
            if (!transport.softwareVolume) return
            transport.softwareLevel = level
        } else {
            sinkVolume = sinkVolume?.takeIf { it.transport === transport }?.withLevel(level)
                ?: SinkVolume.of(transport, level, dbSteps = null)
        }
        appContextForApprovals?.let { context ->
            val memory = dacMemory(context)
            if (kind == VolumeKind.ANDROID_MEDIA) {
                memory.saveMediaVolume(dac, level)
            } else {
                memory.saveVolume(dac, kind, level)
            }
        }
    }

    private fun publishVolume(snapshot: UsbVolume.Snapshot?) {
        _hardwareVolume.value = snapshot
        _volumeEvents.value += 1
        DacVolume.onSnapshot(snapshot)
    }

    @Synchronized
    fun release(requester: Any) {
        if (openingRequester === requester) {
            openCancelledByRelease = true
        }
        if (owner !== requester) return
        if (active is UsbDirectTransport) letGoOfUsb()
        val leftMixer = active?.driver == BitPerfectDriver.ANDROID_MIXER
        leasedStatus = null
        owner = null
        active = null
        volumeTarget = null
        sinkVolume = null
        activeUsbPolicy = null
        if (leftMixer) {
            volumeState.leave(VolumeKind.ANDROID_MEDIA)
            // Media volume counts again: it is due before the next audio.
            forgetMediaVolume()
            appContextForApprovals?.let { armMediaVolume(it, androidDrives = true) }
        }
        publishVolume(null)
        DacVolume.onSoftwareLevel(null)
    }

    /**
     * Sets the DAC's own volume while direct USB output is open. Requests
     * arrive as fast as a slider moves; only the latest pending one is sent.
     */
    fun setHardwareVolume(db: Double) {
        val targetTransport = (active as? UsbDirectTransport) ?: parked ?: return
        if (pendingVolume.getAndSet(PendingVolume(targetTransport, db)) != null) return
        volumeExecutor.execute {
            val pending = pendingVolume.getAndSet(null) ?: return@execute
            // A retune hands the same DAC to a new transport; the change follows it.
            val transport = ((active as? UsbDirectTransport) ?: parked)
                ?.takeIf { it.usbDeviceId == pending.transport.usbDeviceId } ?: return@execute
            runCatching { transport.setVolume(pending.db) }
                .onSuccess { snapshot ->
                    val level = DacVolume.fractionOf(
                        snapshot.copy(currentDb = pending.db.coerceAtMost(snapshot.maxDb)),
                    )
                    volumeTarget?.takeIf { it.transport === transport }?.let { target ->
                        appContextForApprovals?.let { dacMemory(it).saveVolume(target.dac, target.kind, level) }
                    }
                    synchronized(this) {
                        if (active !== transport && parked !== transport) return@onSuccess
                        synchronized(DacVolume) {
                            if (pendingVolume.get() == null) publishVolume(snapshot) else _hardwareVolume.value = snapshot
                        }
                    }
                }
                .onFailure { Log.w(TAG, "USB volume change failed", it) }
        }
    }

    /** Explains why a stream that is starting on normal output is not on the exclusive one. */
    @Synchronized
    private fun reportNormalOutput(context: Context, format: StreamFormat) {
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        if (effectiveConfiguredMode() == BitPerfectMode.OFF || owner != null || _status.value.active) return
        val inputs = routingInputs(context, audio, format)
        val plan = plan(context, inputs)
        if (plan.mode == BitPerfectMode.OFF) return
        if (plan.skipped.isNotEmpty()) Log.i(TAG, "Normal output for $format: ${plan.skipped}")
        if (plan.mode == BitPerfectMode.USB_ANDROID && Build.VERSION.SDK_INT >= 34) {
            val device = MixerTransport.usbDevice(audio) ?: return
            val profiles = MixerTransport.bitPerfectProfiles(audio, device)
            val mixerMatches = inputs.device.androidUsb?.let {
                if (inputs.settings.convert) it.mixerConverted else it.mixerExact
            } == true
            val reason = when {
                profiles == null -> ANDROID_MIXER_REJECTED
                profiles.isEmpty() -> NO_ANDROID_MIXER_PROFILE
                !mixerMatches -> ANDROID_MIXER_FORMAT_MISMATCH
                else -> null
            }
            if (reason != null) {
                Log.i(TAG, "Android USB fallback ($reason) for $format on ${device.productName}; profiles=$profiles")
                publish(Status(fallbackReason = reason))
            }
        }
    }

    private var statusOwner: Any? = null
    private var audiblePlayerToken: Any? = null
    private var leasedStatus: LeasedStatus? = null

    private data class LeasedStatus(val requester: Any, val player: Any?, val status: Status)

    @Synchronized
    fun setAudiblePlayer(token: Any?) {
        if (audiblePlayerToken === token) return
        audiblePlayerToken = token
        val current = leasedStatus?.takeIf {
            it.player === token && it.requester === owner && it.status.generation == active?.generation
        }
        statusOwner = current?.requester
        publish(current?.status ?: Status())
    }

    @Synchronized
    private fun publishScoped(status: Status, requester: Any, playerToken: Any?) {
        if (owner != null && owner !== requester) return
        if (status.generation != null && active?.generation != status.generation) return
        if (owner === requester) leasedStatus = LeasedStatus(requester, playerToken, status)
        if (playerToken !== audiblePlayerToken) return
        statusOwner = requester
        publish(status)
    }

    @Synchronized
    private fun clearScoped(requester: Any, playerToken: Any?) {
        if (playerToken !== audiblePlayerToken || statusOwner !== requester) return
        publishIdle()
    }

    @Synchronized
    private fun reportForPlayer(context: Context, format: StreamFormat, playerToken: Any?) {
        if (playerToken === audiblePlayerToken) reportNormalOutput(context, format)
    }

    private fun publish(status: Status) {
        _status.value = status
        recomputeReady()
    }

    /** Clears an active status, leaving a fallback reason in place for the settings row. */
    private fun publishIdle() {
        val current = _status.value
        if ((current.active || current.openingUsb) && current.fallbackReason == null) _status.value = Status()
        recomputeReady()
    }

}
