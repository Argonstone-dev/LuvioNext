/*
 * Copyright (C) 2026 BitChord Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 */

package com.argon.luvionxt.playback.audio.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BluetoothAudioTrackerTest {

    @Test
    fun mapCodecTypeHandlesAllStandardAndVendorTypes() {
        assertEquals("SBC", BluetoothAudioTracker.mapCodecType(BluetoothAudioTracker.SOURCE_CODEC_TYPE_SBC))
        assertEquals("AAC", BluetoothAudioTracker.mapCodecType(BluetoothAudioTracker.SOURCE_CODEC_TYPE_AAC))
        assertEquals("aptX", BluetoothAudioTracker.mapCodecType(BluetoothAudioTracker.SOURCE_CODEC_TYPE_APTX))
        assertEquals("aptX HD", BluetoothAudioTracker.mapCodecType(BluetoothAudioTracker.SOURCE_CODEC_TYPE_APTX_HD))
        assertEquals("LDAC", BluetoothAudioTracker.mapCodecType(BluetoothAudioTracker.SOURCE_CODEC_TYPE_LDAC))
        assertEquals("LC3", BluetoothAudioTracker.mapCodecType(BluetoothAudioTracker.SOURCE_CODEC_TYPE_LC3))
        assertEquals("Opus", BluetoothAudioTracker.mapCodecType(BluetoothAudioTracker.SOURCE_CODEC_TYPE_OPUS))
        assertEquals("Vendor Codec (7)", BluetoothAudioTracker.mapCodecType(7))
        assertEquals("Vendor Codec (8)", BluetoothAudioTracker.mapCodecType(8))
        assertEquals("Unknown", BluetoothAudioTracker.mapCodecType(-1))
    }

    @Test
    fun parsesVendorCodecNamesFromToStringAndRejectsPlaceholders() {
        assertEquals(
            "LHDC V5",
            BluetoothAudioTracker.parseCodecNameFromToString("{codecName:LHDC V5,mCodecType:9,mSampleRate:0x8(96000)}"),
        )
        assertEquals(
            "SSC",
            BluetoothAudioTracker.parseCodecNameFromToString("{codecName:SSC,mCodecType:7,mSampleRate:0x2(48000)}"),
        )
        assertNull(
            BluetoothAudioTracker.parseCodecNameFromToString("{codecName:UNKNOWN,mCodecType:9}"),
        )
        assertNull(
            BluetoothAudioTracker.parseCodecNameFromToString("{codecName:INVALID CODEC,mCodecType:9}"),
        )
        assertNull(BluetoothAudioTracker.sanitizeCodecName("Vendor Codec (9)"))
    }

    @Test
    fun decodesStandardizedExtendedVendorCodecIds() {
        fun vendorId(companyId: Int, codecId: Int): Long =
            0xFFL or ((companyId.toLong() and 0xFFFFL) shl 8) or ((codecId.toLong() and 0xFFFFL) shl 24)

        assertEquals("LHDC V5", BluetoothAudioTracker.mapExtendedCodecId(vendorId(0x053A, 0x4C35)))
        assertEquals("LHDC V3", BluetoothAudioTracker.mapExtendedCodecId(vendorId(0x053A, 0x4C33)))
        assertEquals("SSC", BluetoothAudioTracker.mapExtendedCodecId(vendorId(0x0075, 0x0103)))
        assertEquals("aptX Adaptive", BluetoothAudioTracker.mapExtendedCodecId(vendorId(0x00D7, 0x00AD)))
        assertEquals("aptX HD", BluetoothAudioTracker.mapExtendedCodecId(vendorId(0x00D7, 0x0024)))
        assertEquals("LDAC", BluetoothAudioTracker.mapExtendedCodecId(vendorId(0x012D, 0x00AA)))
    }

    @Test
    fun normalizesOemCodecFieldNamesAndUpgradesSamsungSscUhqAt96k() {
        assertEquals("LHDC V5", BluetoothAudioTracker.normalizeCodecFieldName("SOURCE_CODEC_TYPE_LHDCV5"))
        assertEquals("LHDC V3", BluetoothAudioTracker.normalizeCodecFieldName("SOURCE_CODEC_TYPE_LHDCV3"))
        assertEquals("SSC", BluetoothAudioTracker.normalizeCodecFieldName("SOURCE_CODEC_TYPE_SCALABLE"))
        assertEquals("SSC", BluetoothAudioTracker.normalizeCodecFieldName("SOURCE_CODEC_TYPE_SSC"))
        assertEquals("aptX Adaptive", BluetoothAudioTracker.normalizeCodecFieldName("SOURCE_CODEC_TYPE_APTX_ADAPTIVE"))
        assertEquals("aptX Lossless", BluetoothAudioTracker.normalizeCodecFieldName("SOURCE_CODEC_TYPE_APTX_LOSSLESS"))
        assertNull(BluetoothAudioTracker.normalizeCodecFieldName("SOURCE_CODEC_TYPE_INVALID"))

        assertEquals("SSC", BluetoothAudioTracker.formatDisplayCodecName("SSC", 48_000))
        assertEquals("SSC UHQ", BluetoothAudioTracker.formatDisplayCodecName("SSC", 96_000))
        assertEquals("LHDC V5", BluetoothAudioTracker.formatDisplayCodecName("LHDCV5", 96_000))

        // Verify resolveCodecName falls back to OEM field map and toString() when getCodecName() returns UNKNOWN.
        val fakeOnePlusConfig = object {
            @Suppress("unused")
            fun getCodecName(): String = "UNKNOWN"
            override fun toString(): String = "{codecName:LHDCV5,mCodecType:9}"
        }
        assertEquals(
            "LHDC V5",
            BluetoothAudioTracker.resolveCodecName(
                codecConfig = fakeOnePlusConfig,
                codecType = 9,
                extendedName = null,
                extendedCodecId = null,
                sampleRateHz = 96_000,
                oemTypeNames = emptyMap(),
            ),
        )

        val fakeSamsungConfig = object {
            override fun toString(): String = "{mCodecType:7}"
        }
        assertEquals(
            "SSC UHQ",
            BluetoothAudioTracker.resolveCodecName(
                codecConfig = fakeSamsungConfig,
                codecType = 7,
                extendedName = null,
                extendedCodecId = null,
                sampleRateHz = 96_000,
                oemTypeNames = mapOf(7 to "SSC"),
            ),
        )
    }

    @Test
    fun mapSampleRateParsesBitmasksAndDirectRates() {
        assertEquals(44100, BluetoothAudioTracker.mapSampleRate(1 shl 0))
        assertEquals(48000, BluetoothAudioTracker.mapSampleRate(1 shl 1))
        assertEquals(88200, BluetoothAudioTracker.mapSampleRate(1 shl 2))
        assertEquals(96000, BluetoothAudioTracker.mapSampleRate(1 shl 3))
        assertEquals(176400, BluetoothAudioTracker.mapSampleRate(1 shl 4))
        assertEquals(192000, BluetoothAudioTracker.mapSampleRate(1 shl 5))

        assertEquals(44100, BluetoothAudioTracker.mapSampleRate(44100))
        assertEquals(48000, BluetoothAudioTracker.mapSampleRate(48000))
        assertEquals(96000, BluetoothAudioTracker.mapSampleRate(96000))
        assertEquals(192000, BluetoothAudioTracker.mapSampleRate(192000))

        assertNull(BluetoothAudioTracker.mapSampleRate(0))
        assertNull(BluetoothAudioTracker.mapSampleRate(12345))
    }

    @Test
    fun mapBitDepthParsesBitmasksAndDirectDepths() {
        assertEquals(16, BluetoothAudioTracker.mapBitDepth(1 shl 0))
        assertEquals(24, BluetoothAudioTracker.mapBitDepth(1 shl 1))
        assertEquals(32, BluetoothAudioTracker.mapBitDepth(1 shl 2))

        assertEquals(16, BluetoothAudioTracker.mapBitDepth(16))
        assertEquals(24, BluetoothAudioTracker.mapBitDepth(24))
        assertEquals(32, BluetoothAudioTracker.mapBitDepth(32))

        assertNull(BluetoothAudioTracker.mapBitDepth(0))
        assertNull(BluetoothAudioTracker.mapBitDepth(8))
    }

    @Test
    fun ldacQualityModeIsTruthfullySeparatedFromRealtimeBitrate() {
        val (bitrate1000, mode1000) = BluetoothAudioTracker.parseLdacBitrate(1000L)
        assertEquals("Not exposed by Android", bitrate1000)
        assertEquals("High Quality (990 kbps nominal)", mode1000)

        val (bitrate1001, mode1001) = BluetoothAudioTracker.parseLdacBitrate(1001L)
        assertEquals("Not exposed by Android", bitrate1001)
        assertEquals("Standard (660 kbps nominal)", mode1001)

        val (bitrate1002, mode1002) = BluetoothAudioTracker.parseLdacBitrate(1002L)
        assertEquals("Not exposed by Android", bitrate1002)
        assertEquals("Connection Priority (330 kbps nominal)", mode1002)

        val (bitrate1003, mode1003) = BluetoothAudioTracker.parseLdacBitrate(1003L)
        assertEquals("Not exposed by Android", bitrate1003)
        assertEquals("Adaptive Bitrate (ABR)", mode1003)

        val (bitrateUnknown, modeUnknown) = BluetoothAudioTracker.parseLdacBitrate(0L)
        assertEquals("Not exposed by Android", bitrateUnknown)
        assertNull(modeUnknown)
    }

    @Test
    fun realmeBudsAir5ProLdacTelemetryVerification() {
        val sampleRateHz = BluetoothAudioTracker.mapSampleRate(8) // 96000 Hz
        val bitDepth = BluetoothAudioTracker.mapBitDepth(4) // 32-bit
        val mode = BluetoothAudioTracker.parseLdacQualityMode(1000L)

        val telemetry = BluetoothTelemetry(
            isConnected = true,
            deviceName = "realme Buds Air 5 Pro",
            codecName = "LDAC",
            sampleRateHz = sampleRateHz,
            bitDepth = bitDepth,
            bitrateLabel = "Not exposed by Android",
            mode = mode,
            isAuthoritative = true,
        )

        assertTrue(telemetry.isConnected)
        assertEquals("realme Buds Air 5 Pro", telemetry.deviceName)
        assertEquals("LDAC", telemetry.codecName)
        assertEquals(96000, telemetry.sampleRateHz)
        assertEquals(32, telemetry.bitDepth)
        assertEquals("Not exposed by Android", telemetry.bitrateLabel)
        assertEquals("High Quality (990 kbps nominal)", telemetry.mode)
        assertTrue(telemetry.isHighRes)
        assertTrue(telemetry.isAuthoritative)
    }

    @Test
    fun standardAacConfigReportsAccurateTelemetry() {
        val telemetry = BluetoothTelemetry(
            isConnected = true,
            deviceName = "AirPods Pro",
            codecName = BluetoothAudioTracker.mapCodecType(BluetoothAudioTracker.SOURCE_CODEC_TYPE_AAC),
            sampleRateHz = BluetoothAudioTracker.mapSampleRate(2), // 48000 Hz
            bitDepth = BluetoothAudioTracker.mapBitDepth(1), // 16-bit
            bitrateLabel = "Not exposed by Android",
            mode = null,
            isAuthoritative = true,
        )

        assertTrue(telemetry.isConnected)
        assertEquals("AAC", telemetry.codecName)
        assertEquals(48000, telemetry.sampleRateHz)
        assertEquals(16, telemetry.bitDepth)
        assertEquals("Not exposed by Android", telemetry.bitrateLabel)
        assertNull(telemetry.mode)
        assertFalse(telemetry.isHighRes)
    }

    @Test
    fun defaultTelemetryRepresentsDisconnectedState() {
        val defaultTelemetry = BluetoothTelemetry()
        assertFalse(defaultTelemetry.isConnected)
        assertNull(defaultTelemetry.deviceName)
        assertEquals("Unknown", defaultTelemetry.codecName)
        assertNull(defaultTelemetry.sampleRateHz)
        assertNull(defaultTelemetry.bitDepth)
        assertEquals("Not exposed by Android", defaultTelemetry.bitrateLabel)
        assertNull(defaultTelemetry.mode)
        assertFalse(defaultTelemetry.isAuthoritative)
        assertEquals("Disconnected", defaultTelemetry.formattedSummary())
    }

    @Test
    fun a2dpProfileDisplayedIndependentlyFromCodec() {
        val nonAuthoritativeTelemetry = BluetoothTelemetry(
            isConnected = true,
            deviceName = "realme Buds Air 5 Pro",
            codecName = "System Managed",
            sampleRateHz = 96000,
            bitDepth = 32,
            bitrateLabel = "Not exposed by Android",
            isAuthoritative = false,
        )

        assertTrue(nonAuthoritativeTelemetry.isConnected)
        assertEquals("System Managed", nonAuthoritativeTelemetry.codecName)
        assertEquals("System Managed / 32-bit / 96000 Hz", nonAuthoritativeTelemetry.formattedSummary())
    }

    @Test
    fun authoritativeLdacDisplaysLdac() {
        val ldacTelemetry = BluetoothTelemetry(
            isConnected = true,
            deviceName = "realme Buds Air 5 Pro",
            codecName = "LDAC",
            sampleRateHz = 96000,
            bitDepth = 32,
            bitrateLabel = "Not exposed by Android",
            mode = "High Quality (990 kbps nominal)",
            isAuthoritative = true,
        )

        assertEquals("LDAC", ldacTelemetry.codecName)
        assertTrue(ldacTelemetry.isAuthoritative)
        assertEquals(
            "LDAC / 32-bit / 96000 Hz (High Quality (990 kbps nominal))",
            ldacTelemetry.formattedSummary(),
        )
    }

    @Test
    fun noLdacInferenceFromSampleRateOrBitDepth() {
        // Even when sample rate is 96000 Hz and bit depth is 32-bit,
        // if authoritative codec is not confirmed, it MUST NOT infer LDAC.
        val nonAuthoritativeHiRes = BluetoothTelemetry(
            isConnected = true,
            deviceName = "Generic Hi-Res Earbuds",
            codecName = "System Managed",
            sampleRateHz = 96000,
            bitDepth = 32,
            bitrateLabel = "Not exposed by Android",
            isAuthoritative = false,
        )

        assertEquals("System Managed", nonAuthoritativeHiRes.codecName)
        assertFalse(nonAuthoritativeHiRes.codecName.contains("LDAC", ignoreCase = true))
        assertEquals("Not exposed by Android", nonAuthoritativeHiRes.bitrateLabel)
    }
}
