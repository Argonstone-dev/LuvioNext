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

import android.media.AudioFormat
import com.argon.luvionxt.data.settings.BitPerfectMode
import com.argon.luvionxt.data.settings.OutputPcmMode
import com.argon.luvionxt.data.settings.WiredHiResDriver
import com.argon.luvionxt.playback.AudioRouting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioEndpointRegistryTest {

    @Test
    fun android14UsbNeverSilentlyHijacksDirectUsb() {
        val mode = AudioPathPlanner.resolveEffectiveBitPerfectMode(
            configuredMode = BitPerfectMode.USB_ANDROID,
            wiredHiResDriver = WiredHiResDriver.AUTO,
            selectedOutputKind = null,
            hasUsbDirectDevice = true,
            hasAndroidUsbDevice = false,
            hasWiredHiResDevice = false,
            hasBluetoothOutput = false,
            sdkInt = 34,
        )
        assertEquals(BitPerfectMode.OFF, mode)
    }

    @Test
    fun android14UsbActivatesWhenAndroidUsbDevicePresent() {
        val mode = AudioPathPlanner.resolveEffectiveBitPerfectMode(
            configuredMode = BitPerfectMode.USB_ANDROID,
            wiredHiResDriver = WiredHiResDriver.AUTO,
            selectedOutputKind = null,
            hasUsbDirectDevice = true,
            hasAndroidUsbDevice = true,
            hasWiredHiResDevice = false,
            hasBluetoothOutput = false,
            sdkInt = 34,
        )
        assertEquals(BitPerfectMode.USB_ANDROID, mode)
    }

    @Test
    fun android14DirectUsbOptInWorks() {
        val mode = AudioPathPlanner.resolveEffectiveBitPerfectMode(
            configuredMode = BitPerfectMode.USB_DIRECT,
            wiredHiResDriver = WiredHiResDriver.AUTO,
            selectedOutputKind = null,
            hasUsbDirectDevice = true,
            hasAndroidUsbDevice = true,
            hasWiredHiResDevice = false,
            hasBluetoothOutput = false,
            sdkInt = 34,
        )
        assertEquals(BitPerfectMode.USB_DIRECT, mode)
    }

    @Test
    fun dapWiredHiResEngagesAutoAndRespectsStandardAudioTrackOverride() {
        val autoMode = AudioPathPlanner.resolveEffectiveBitPerfectMode(
            configuredMode = BitPerfectMode.USB_DIRECT,
            wiredHiResDriver = WiredHiResDriver.AUTO,
            selectedOutputKind = null,
            hasUsbDirectDevice = false,
            hasAndroidUsbDevice = false,
            hasWiredHiResDevice = true,
            hasBluetoothOutput = false,
            sdkInt = 31,
        )
        assertEquals(BitPerfectMode.DAP_EXCLUSIVE, autoMode)

        val standardOverride = AudioPathPlanner.resolveEffectiveBitPerfectMode(
            configuredMode = BitPerfectMode.USB_DIRECT,
            wiredHiResDriver = WiredHiResDriver.STANDARD_AUDIO_TRACK,
            selectedOutputKind = null,
            hasUsbDirectDevice = false,
            hasAndroidUsbDevice = false,
            hasWiredHiResDevice = true,
            hasBluetoothOutput = false,
            sdkInt = 31,
        )
        assertEquals(BitPerfectMode.OFF, standardOverride)
    }

    @Test
    fun theNewestConnectionTakesOverUnlessAnOutputIsPicked() {
        fun mode(newest: AudioRouting.Kind?, picked: AudioRouting.Kind? = null) =
            AudioPathPlanner.resolveEffectiveBitPerfectMode(
                configuredMode = BitPerfectMode.USB_DIRECT,
                wiredHiResDriver = WiredHiResDriver.AUTO,
                selectedOutputKind = picked,
                hasUsbDirectDevice = true,
                hasAndroidUsbDevice = false,
                hasWiredHiResDevice = true,
                hasBluetoothOutput = true,
                sdkInt = 31,
                newestOutputKind = newest,
            )
        // Order unknown: the USB DAC leads.
        assertEquals(BitPerfectMode.USB_DIRECT, mode(newest = null))
        assertEquals(BitPerfectMode.USB_DIRECT, mode(newest = AudioRouting.Kind.USB))
        assertEquals(BitPerfectMode.OFF, mode(newest = AudioRouting.Kind.BLUETOOTH))
        assertEquals(BitPerfectMode.DAP_EXCLUSIVE, mode(newest = AudioRouting.Kind.WIRED))
        assertEquals(BitPerfectMode.USB_DIRECT, mode(AudioRouting.Kind.BLUETOOTH, picked = AudioRouting.Kind.USB))
    }

    @Test
    fun floatOutputPreservesHiResOnDapUsbAndLdacWhileKeepingSpeakerAndPcm16Safe() {
        // Phone speaker always stays 16-bit
        assertFalse(
            AudioPathPlanner.shouldEnableFloatOutput(
                requestedMode = OutputPcmMode.FLOAT_32,
                routeKind = AudioRouting.Kind.PHONE,
                advertisedEncodings = intArrayOf(AudioFormat.ENCODING_PCM_FLOAT),
                directFloatSupported = true,
                directPcm24Or32Supported = true,
                bluetoothCodecBitDepth = null,
            ),
        )
        // DAP wired 4.4mm with Direct 24/32-bit preserves Float32 in AUTO
        assertTrue(
            AudioPathPlanner.shouldEnableFloatOutput(
                requestedMode = OutputPcmMode.AUTO,
                routeKind = AudioRouting.Kind.WIRED,
                advertisedEncodings = intArrayOf(),
                directFloatSupported = false,
                directPcm24Or32Supported = true,
                bluetoothCodecBitDepth = null,
            ),
        )
        // USB DAC advertising 32-bit preserves Float32 in AUTO and FLOAT_32
        assertTrue(
            AudioPathPlanner.shouldEnableFloatOutput(
                requestedMode = OutputPcmMode.AUTO,
                routeKind = AudioRouting.Kind.USB,
                advertisedEncodings = intArrayOf(AudioFormat.ENCODING_PCM_32BIT),
                directFloatSupported = false,
                directPcm24Or32Supported = false,
                bluetoothCodecBitDepth = null,
            ),
        )
        // Explicit 16-bit always stays 16-bit
        assertFalse(
            AudioPathPlanner.shouldEnableFloatOutput(
                requestedMode = OutputPcmMode.PCM_16,
                routeKind = AudioRouting.Kind.WIRED,
                advertisedEncodings = intArrayOf(AudioFormat.ENCODING_PCM_FLOAT),
                directFloatSupported = true,
                directPcm24Or32Supported = true,
                bluetoothCodecBitDepth = null,
            ),
        )
        // Bluetooth LDAC 24-bit uses Float32; AAC 16-bit stays 16-bit
        assertTrue(
            AudioPathPlanner.shouldEnableFloatOutput(
                requestedMode = OutputPcmMode.AUTO,
                routeKind = AudioRouting.Kind.BLUETOOTH,
                advertisedEncodings = intArrayOf(),
                directFloatSupported = false,
                directPcm24Or32Supported = false,
                bluetoothCodecBitDepth = 24,
            ),
        )
        assertFalse(
            AudioPathPlanner.shouldEnableFloatOutput(
                requestedMode = OutputPcmMode.AUTO,
                routeKind = AudioRouting.Kind.BLUETOOTH,
                advertisedEncodings = intArrayOf(),
                directFloatSupported = false,
                directPcm24Or32Supported = false,
                bluetoothCodecBitDepth = 16,
            ),
        )
    }

    @Test
    fun carProjectionRequiresBothCarModeAndRemoteSubmixAndDisablesPlanner() {
        // Android Auto projection (UI_MODE_TYPE_CAR + TYPE_REMOTE_SUBMIX) disables bit-perfect.
        assertTrue(
            AudioPathPlanner.isCarProjectionRoute(
                uiModeType = android.content.res.Configuration.UI_MODE_TYPE_CAR,
                outputDeviceTypes = listOf(android.media.AudioDeviceInfo.TYPE_REMOTE_SUBMIX),
            ),
        )
        // Normal-mode screen recording / Live Caption (REMOTE_SUBMIX without car mode) does NOT disable bit-perfect.
        assertFalse(
            AudioPathPlanner.isCarProjectionRoute(
                uiModeType = android.content.res.Configuration.UI_MODE_TYPE_NORMAL,
                outputDeviceTypes = listOf(android.media.AudioDeviceInfo.TYPE_REMOTE_SUBMIX),
            ),
        )
        // Standalone car head unit or car launcher (car mode without REMOTE_SUBMIX) still allows USB/wired DACs.
        assertFalse(
            AudioPathPlanner.isCarProjectionRoute(
                uiModeType = android.content.res.Configuration.UI_MODE_TYPE_CAR,
                outputDeviceTypes = listOf(android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES),
            ),
        )
        assertFalse(
            AudioPathPlanner.isCarProjectionRoute(
                uiModeType = android.content.res.Configuration.UI_MODE_TYPE_CAR,
                outputDeviceTypes = listOf(android.media.AudioDeviceInfo.TYPE_USB_DEVICE),
            ),
        )
        val plan = com.argon.luvionxt.playback.audio.bitperfect.route.OutputRoutePlanner.plan(
            com.argon.luvionxt.playback.audio.bitperfect.route.RoutingInputs(
                settings = com.argon.luvionxt.playback.audio.bitperfect.route.SettingsSnapshot(
                    mode = BitPerfectMode.USB_DIRECT,
                    wiredDriver = WiredHiResDriver.AUTO,
                    convert = false,
                ),
                device = com.argon.luvionxt.playback.audio.bitperfect.route.DeviceSnapshot(
                    sdkInt = 34,
                    usbDirect = com.argon.luvionxt.playback.audio.bitperfect.route.UsbDirectSnapshot(
                        attachment = "usb:1",
                        permitted = true,
                        formatSupported = true,
                        volumeMode = com.argon.luvionxt.playback.audio.bitperfect.UsbVolumeMode.HARDWARE,
                    ),
                    isCarProjection = true,
                ),
                format = com.argon.luvionxt.playback.audio.bitperfect.route.StreamFormat(44_100, 2, 16),
            ),
        )
        assertEquals(BitPerfectMode.OFF, plan.mode)
        assertTrue(plan.candidates.isEmpty())
    }
}
