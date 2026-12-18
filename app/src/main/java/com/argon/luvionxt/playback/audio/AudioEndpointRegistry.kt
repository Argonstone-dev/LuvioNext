/*
 * Copyright (C) 2026 BitChord Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 */
package com.argon.luvionxt.playback.audio

import android.content.res.Configuration
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.os.Build
import com.argon.luvionxt.data.settings.BitPerfectMode
import com.argon.luvionxt.data.settings.OutputPcmMode
import com.argon.luvionxt.data.settings.WiredHiResDriver
import com.argon.luvionxt.playback.AudioOutputPolicy
import com.argon.luvionxt.playback.AudioRouting

/**
 * Single source of truth for resolving the active audio output path across all
 * supported hardware endpoints (Android 14+ USB, Direct USB, DAP built-in Hi-Res,
 * standard wired headphones, Bluetooth LDAC/AAC, HDMI, and phone speaker).
 *
 * Pure and stateless by design so every hardware combination is directly unit-testable.
 */
internal object AudioPathPlanner {

    /**
     * True when Android Auto projection is active (car mode AND a remote-submix
     * capture output) and should keep the standard mixer path. Requiring both
     * avoids false positives during normal-mode screen recording / Live Caption
     * and preserves USB DAC / wired Hi-Res playback on standalone Android car
     * head units or car launchers without remote submix.
     */
    fun isCarProjectionRoute(
        uiModeType: Int,
        outputDeviceTypes: Collection<Int>,
    ): Boolean =
        uiModeType == Configuration.UI_MODE_TYPE_CAR &&
            AudioDeviceInfo.TYPE_REMOTE_SUBMIX in outputDeviceTypes

    /**
     * Resolves the effective [BitPerfectMode] for the active hardware and user settings.
     *
     * Rules:
     * - On Android 14+, selecting [BitPerfectMode.USB_ANDROID] never silently hijacks
     *   exclusive [BitPerfectMode.USB_DIRECT], preserving browsing and other-app audio.
     * - On wired / DAP headphone jacks, automatically engages [BitPerfectMode.DAP_EXCLUSIVE]
     *   when [wiredHiResDriver] is [WiredHiResDriver.AUTO] and no USB DAC is routed.
     * - Selecting [WiredHiResDriver.STANDARD_AUDIO_TRACK] bypasses exclusive/direct
     *   and stays on the standard AudioTrack route with full 32-bit float precision.
     */
    fun resolveEffectiveBitPerfectMode(
        configuredMode: BitPerfectMode,
        wiredHiResDriver: WiredHiResDriver,
        selectedOutputKind: AudioRouting.Kind?,
        hasUsbDirectDevice: Boolean,
        hasAndroidUsbDevice: Boolean,
        hasWiredHiResDevice: Boolean,
        hasBluetoothOutput: Boolean,
        sdkInt: Int = Build.VERSION.SDK_INT,
        newestOutputKind: AudioRouting.Kind? = null,
        isCarProjection: Boolean = false,
    ): BitPerfectMode {
        if (configuredMode == BitPerfectMode.OFF || isCarProjection) return BitPerfectMode.OFF
        val usbDriver = if (configuredMode == BitPerfectMode.USB_ANDROID && sdkInt >= 34) {
            BitPerfectMode.USB_ANDROID
        } else {
            BitPerfectMode.USB_DIRECT
        }
        val usbAttached = when (usbDriver) {
            BitPerfectMode.USB_DIRECT -> hasUsbDirectDevice
            BitPerfectMode.USB_ANDROID -> hasAndroidUsbDevice
            else -> false
        }
        val wiredBitPerfectAllowed =
            wiredHiResDriver == WiredHiResDriver.AUTO && hasWiredHiResDevice && sdkInt >= 27

        // A picked output wins, then the newest connection.
        val targetKind = selectedOutputKind ?: newestOutputKind
        if (targetKind != null) {
            return when (targetKind) {
                AudioRouting.Kind.USB -> if (usbAttached) usbDriver else BitPerfectMode.OFF
                AudioRouting.Kind.WIRED ->
                    if (wiredBitPerfectAllowed) BitPerfectMode.DAP_EXCLUSIVE else BitPerfectMode.OFF
                else -> BitPerfectMode.OFF
            }
        }
        // Connection order unknown: a USB DAC keeps priority.
        if (usbAttached) {
            return usbDriver
        }
        if (wiredBitPerfectAllowed && !hasBluetoothOutput) {
            return BitPerfectMode.DAP_EXCLUSIVE
        }
        return BitPerfectMode.OFF
    }

    /**
     * Resolves whether the standard AudioTrack + DSP route should open a 32-bit float
     * track (preserving 24-bit / 32-bit float audio up to 384 kHz end-to-end).
     */
    fun shouldEnableFloatOutput(
        requestedMode: OutputPcmMode,
        routeKind: AudioRouting.Kind,
        advertisedEncodings: IntArray,
        directFloatSupported: Boolean,
        directPcm24Or32Supported: Boolean,
        bluetoothCodecBitDepth: Int?,
    ): Boolean {
        val isExternalWiredOrUsb = routeKind == AudioRouting.Kind.USB ||
            routeKind == AudioRouting.Kind.WIRED ||
            routeKind == AudioRouting.Kind.HDMI
        val advertisesHiRes = AudioFormat.ENCODING_PCM_FLOAT in advertisedEncodings ||
            (isExternalWiredOrUsb &&
                (AudioFormat.ENCODING_PCM_24BIT_PACKED in advertisedEncodings ||
                    AudioFormat.ENCODING_PCM_32BIT in advertisedEncodings)) ||
            (requestedMode == OutputPcmMode.FLOAT_32 && routeKind == AudioRouting.Kind.WIRED)
        val directHiResSupported = directFloatSupported ||
            (isExternalWiredOrUsb && directPcm24Or32Supported)
        return AudioOutputPolicy.shouldUseFloatOutput(
            requestedMode = requestedMode,
            routeKind = routeKind,
            advertisesPcmFloat = advertisesHiRes || directHiResSupported,
            bluetoothCodecBitDepth = bluetoothCodecBitDepth,
        )
    }
}
