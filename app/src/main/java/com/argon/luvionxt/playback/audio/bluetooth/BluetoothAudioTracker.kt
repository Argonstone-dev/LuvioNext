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

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.reflect.Method

/**
 * Realtime telemetry model capturing actual negotiated Bluetooth A2DP codec and transport state.
 */
data class BluetoothTelemetry(
    val isConnected: Boolean = false,
    val deviceName: String? = null,
    val codecName: String = "Unknown",
    val sampleRateHz: Int? = null,
    val bitDepth: Int? = null,
    val bitrateLabel: String = "Not exposed by Android",
    val mode: String? = null,
    val isAuthoritative: Boolean = false,
    val lastUpdatedMs: Long = 0L,
) {
    val isHighRes: Boolean
        get() = (sampleRateHz != null && sampleRateHz > 48000) || (bitDepth != null && bitDepth > 16)

    /**
     * Whether [codecName] names a codec Android actually reported. False for every
     * placeholder ("System Managed", "Unknown"), so callers never render a stand-in
     * string as if it were a negotiated codec.
     */
    val hasNamedCodec: Boolean
        get() = isAuthoritative && codecName.isNotBlank() && codecName != "Unknown"

    fun formattedSummary(): String = buildString {
        if (!isConnected) {
            append("Disconnected")
            return@buildString
        }
        append(codecName)
        if (bitDepth != null) append(" / $bitDepth-bit")
        if (sampleRateHz != null) append(" / $sampleRateHz Hz")
        if (mode != null && mode.isNotBlank()) {
            append(" ($mode)")
        } else if (bitrateLabel != "Not exposed by Android" && bitrateLabel.isNotBlank()) {
            append(" @ $bitrateLabel")
        }
    }
}

/**
 * Authoritative, non-blocking tracker monitoring Bluetooth A2DP codec and configuration changes.
 *
 * Features:
 * - Listens for [BluetoothA2dp.ACTION_CODEC_CONFIG_CHANGED] broadcasts for realtime updates.
 * - Queries active A2DP profile state using safe reflection across all Android versions.
 * - Extracts actual codec (LDAC, LHDC, aptX HD, aptX, AAC, SBC), sample rate, and bit depth.
 * - For LDAC, inspects vendor-specific bits for exact operational bitrate (990/660/330 kbps or ABR).
 * - NEVER invents, estimates, or infers bitrate from the codec name alone.
 * - Fully isolated from the audio callback thread: state is updated asynchronously and read atomically.
 */
class BluetoothAudioTracker(private val context: Context) {

    private val _telemetry = MutableStateFlow(BluetoothTelemetry())
    val telemetry: StateFlow<BluetoothTelemetry> = _telemetry.asStateFlow()

    private var a2dpProfile: BluetoothA2dp? = null
    private var isReceiverRegistered: Boolean = false

    private fun hasBluetoothConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.BLUETOOTH_CONNECT,
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile == BluetoothProfile.A2DP) {
                a2dpProfile = proxy as? BluetoothA2dp
                refreshCurrentDevice()
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.A2DP) {
                a2dpProfile = null
                _telemetry.value = BluetoothTelemetry()
            }
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            when (action) {
                ACTION_CODEC_CONFIG_CHANGED -> {
                    parseCodecStatusIntent(intent)
                }
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, BluetoothProfile.STATE_DISCONNECTED)
                    if (state == BluetoothProfile.STATE_CONNECTED) {
                        refreshCurrentDevice()
                    } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                        _telemetry.value = BluetoothTelemetry()
                    }
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (state == BluetoothAdapter.STATE_OFF || state == BluetoothAdapter.STATE_TURNING_OFF) {
                        _telemetry.value = BluetoothTelemetry()
                    } else if (state == BluetoothAdapter.STATE_ON) {
                        refreshCurrentDevice()
                    }
                }
                BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED -> {
                    refreshCurrentDevice()
                }
            }
        }
    }

    /**
     * Starts monitoring Bluetooth codec and connection broadcasts.
     */
    fun start() {
        if (!isReceiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(ACTION_CODEC_CONFIG_CHANGED)
                addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
                } else {
                    context.registerReceiver(receiver, filter)
                }
                isReceiverRegistered = true
            } catch (e: Throwable) {
                Log.w(TAG, "Failed to register Bluetooth receiver", e)
            }
        }

        try {
            val adapter = BluetoothAdapter.getDefaultAdapter()
            adapter?.getProfileProxy(context, profileListener, BluetoothProfile.A2DP)
        } catch (e: Throwable) {
            Log.w(TAG, "Failed to bind A2DP profile proxy", e)
        }

        if (a2dpProfile != null) {
            refreshCurrentDevice()
        }
    }

    /**
     * Stops monitoring and releases profile proxies.
     */
    fun stop() {
        if (isReceiverRegistered) {
            try {
                context.unregisterReceiver(receiver)
            } catch (_: Throwable) {
            }
            isReceiverRegistered = false
        }
        val proxy = a2dpProfile
        if (proxy != null) {
            try {
                BluetoothAdapter.getDefaultAdapter()?.closeProfileProxy(BluetoothProfile.A2DP, proxy)
            } catch (_: Throwable) {
            }
            a2dpProfile = null
        }
        _telemetry.value = BluetoothTelemetry()
    }

    /**
     * Asynchronously queries the active A2DP device's codec status.
     * Uses BLUETOOTH_CONNECT permission when granted; falls back safely to AudioManager if not.
     */
    fun refreshCurrentDevice() {
        val a2dp = a2dpProfile ?: return

        if (!hasBluetoothConnectPermission()) {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
            val btDevice = audioManager?.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)?.firstOrNull {
                it.isSink && it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
            }
            if (btDevice != null) {
                val name = btDevice.productName?.toString()?.trim().takeIf { !it.isNullOrBlank() } ?: "Bluetooth Device"
                val current = _telemetry.value
                if (!current.isConnected) {
                    _telemetry.value = BluetoothTelemetry(
                        isConnected = true,
                        deviceName = name,
                        codecName = "System Managed",
                        bitrateLabel = "Not exposed by Android",
                        isAuthoritative = false,
                        lastUpdatedMs = SystemClock.elapsedRealtime(),
                    )
                }
            } else {
                _telemetry.value = BluetoothTelemetry()
            }
            return
        }

        try {
            @SuppressLint("MissingPermission")
            val connectedDevices = a2dp.connectedDevices
            val activeDevice = connectedDevices.firstOrNull()
            if (activeDevice == null) {
                _telemetry.value = BluetoothTelemetry()
                return
            }

            val deviceName = try {
                @SuppressLint("MissingPermission")
                activeDevice.name ?: activeDevice.alias ?: "Bluetooth Device"
            } catch (_: Throwable) {
                "Bluetooth Device"
            }

            // Query codec status via A2DP profile proxy
            val method: Method? = try {
                a2dp.javaClass.getMethod("getCodecStatus", BluetoothDevice::class.java)
            } catch (_: Throwable) {
                null
            }

            val codecStatus = method?.invoke(a2dp, activeDevice)
            if (codecStatus != null) {
                val parsed = parseCodecStatusObject(codecStatus, deviceName)
                if (parsed != null) {
                    _telemetry.value = parsed
                    return
                }
            }

            _telemetry.value = BluetoothTelemetry(
                isConnected = true,
                deviceName = deviceName,
                codecName = "System Managed",
                bitrateLabel = "Not exposed by Android",
                isAuthoritative = false,
                lastUpdatedMs = SystemClock.elapsedRealtime(),
            )
        } catch (e: Throwable) {
            Log.d(TAG, "Error refreshing A2DP device status: ${e.message}")
        }
    }

    private fun parseCodecStatusIntent(intent: Intent) {
        val deviceName = if (hasBluetoothConnectPermission()) {
            val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            }
            try {
                @SuppressLint("MissingPermission")
                device?.name ?: device?.alias ?: _telemetry.value.deviceName ?: "Bluetooth Device"
            } catch (_: Throwable) {
                _telemetry.value.deviceName ?: "Bluetooth Device"
            }
        } else {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
            val btDevice = audioManager?.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)?.firstOrNull {
                it.isSink && it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
            }
            btDevice?.productName?.toString()?.trim() ?: _telemetry.value.deviceName ?: "Bluetooth Device"
        }

        val codecStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_CODEC_STATUS, android.bluetooth.BluetoothCodecStatus::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_CODEC_STATUS)
        } ?: intent.extras?.get(EXTRA_CODEC_STATUS)

        if (codecStatus != null) {
            val parsed = parseCodecStatusObject(codecStatus, deviceName)
            if (parsed != null) {
                _telemetry.value = parsed
                return
            }
        }
        refreshCurrentDevice()
    }

    internal fun parseCodecStatusObject(codecStatus: Any, deviceName: String): BluetoothTelemetry? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && codecStatus is android.bluetooth.BluetoothCodecStatus) {
                val codecConfig = codecStatus.codecConfig ?: return null
                parseCodecConfigTyped(codecConfig, deviceName)
            } else {
                val getCodecConfigMethod = codecStatus.javaClass.getMethod("getCodecConfig")
                val codecConfig = getCodecConfigMethod.invoke(codecStatus) ?: return null
                parseCodecConfigReflective(codecConfig, deviceName)
            }
        } catch (e: Throwable) {
            Log.d(TAG, "Failed to parse BluetoothCodecStatus: ${e.message}")
            null
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.TIRAMISU)
    internal fun parseCodecConfigTyped(
        codecConfig: android.bluetooth.BluetoothCodecConfig,
        deviceName: String,
    ): BluetoothTelemetry {
        val codecType = codecConfig.codecType
        val sampleRateMask = codecConfig.sampleRate
        val bitsMask = codecConfig.bitsPerSample
        val codecSpecific1 = codecConfig.codecSpecific1

        // API 35's extended type is the primary public place a vendor codec —
        // LHDC, Samsung SSC, aptX Adaptive/Lossless — is named; the classic
        // codecType has no AOSP constant for any of them.
        val extendedName = if (Build.VERSION.SDK_INT >= 35) {
            runCatching { codecConfig.extendedCodecType?.codecName }.getOrNull()
        } else {
            null
        }
        val extendedCodecId = if (Build.VERSION.SDK_INT >= 35) {
            runCatching { codecConfig.extendedCodecType?.codecId }.getOrNull()
        } else {
            null
        }
        val sampleRateHz = mapSampleRate(sampleRateMask)
        val bitDepth = mapBitDepth(bitsMask)
        val codecName = resolveCodecName(
            codecConfig = codecConfig,
            codecType = codecType,
            extendedName = extendedName,
            extendedCodecId = extendedCodecId,
            sampleRateHz = sampleRateHz,
        )
        val mode = when (codecType) {
            SOURCE_CODEC_TYPE_LDAC -> parseLdacQualityMode(codecSpecific1)
            else -> null
        }

        return BluetoothTelemetry(
            isConnected = true,
            deviceName = deviceName,
            codecName = codecName,
            sampleRateHz = sampleRateHz,
            bitDepth = bitDepth,
            bitrateLabel = "Not exposed by Android",
            mode = mode,
            isAuthoritative = true,
            lastUpdatedMs = SystemClock.elapsedRealtime(),
        )
    }

    internal fun parseCodecConfigReflective(
        codecConfig: Any,
        deviceName: String,
    ): BluetoothTelemetry {
        val clazz = codecConfig.javaClass

        val codecType = try {
            clazz.getMethod("getCodecType").invoke(codecConfig) as? Int ?: -1
        } catch (_: Throwable) {
            -1
        }

        val sampleRateMask = try {
            clazz.getMethod("getSampleRate").invoke(codecConfig) as? Int ?: 0
        } catch (_: Throwable) {
            0
        }

        val bitsMask = try {
            clazz.getMethod("getBitsPerSample").invoke(codecConfig) as? Int ?: 0
        } catch (_: Throwable) {
            0
        }

        val codecSpecific1 = try {
            val method = clazz.getMethod("getCodecSpecific1")
            (method.invoke(codecConfig) as? Number)?.toLong() ?: 0L
        } catch (_: Throwable) {
            0L
        }

        val sampleRateHz = mapSampleRate(sampleRateMask)
        val bitDepth = mapBitDepth(bitsMask)
        val codecName = resolveCodecName(
            codecConfig = codecConfig,
            codecType = codecType,
            extendedName = null,
            extendedCodecId = null,
            sampleRateHz = sampleRateHz,
        )
        val mode = when (codecType) {
            SOURCE_CODEC_TYPE_LDAC -> parseLdacQualityMode(codecSpecific1)
            else -> null
        }

        return BluetoothTelemetry(
            isConnected = true,
            deviceName = deviceName,
            codecName = codecName,
            sampleRateHz = sampleRateHz,
            bitDepth = bitDepth,
            bitrateLabel = "Not exposed by Android",
            mode = mode,
            isAuthoritative = true,
            lastUpdatedMs = SystemClock.elapsedRealtime(),
        )
    }

    companion object {
        private const val TAG = "BluetoothAudioTracker"

        const val ACTION_CODEC_CONFIG_CHANGED = "android.bluetooth.a2dp.profile.action.CODEC_CONFIG_CHANGED"
        const val EXTRA_CODEC_STATUS = "android.bluetooth.extra.CODEC_STATUS"

        // BluetoothCodecConfig Codec Types
        const val SOURCE_CODEC_TYPE_SBC = 0
        const val SOURCE_CODEC_TYPE_AAC = 1
        const val SOURCE_CODEC_TYPE_APTX = 2
        const val SOURCE_CODEC_TYPE_APTX_HD = 3
        const val SOURCE_CODEC_TYPE_LDAC = 4
        const val SOURCE_CODEC_TYPE_LC3 = 5
        const val SOURCE_CODEC_TYPE_OPUS = 6

        fun mapCodecType(type: Int): String = when (type) {
            SOURCE_CODEC_TYPE_SBC -> "SBC"
            SOURCE_CODEC_TYPE_AAC -> "AAC"
            SOURCE_CODEC_TYPE_APTX -> "aptX"
            SOURCE_CODEC_TYPE_APTX_HD -> "aptX HD"
            SOURCE_CODEC_TYPE_LDAC -> "LDAC"
            SOURCE_CODEC_TYPE_LC3 -> "LC3"
            SOURCE_CODEC_TYPE_OPUS -> "Opus"
            else -> if (type > 6) "Vendor Codec ($type)" else "Unknown"
        }

        private val CODEC_NAME_IN_TO_STRING = Regex(
            pattern = """(?:^|[{,(\[\s])(?:m?[Cc]odecName)\s*[:=]\s*([^,})\]]+)""",
        )

        private val PLACEHOLDER_CODEC_NAMES = setOf(
            "UNKNOWN",
            "UNKNOWN CODEC",
            "INVALID",
            "INVALID CODEC",
            "NONE",
            "OPTIONAL",
            "VENDOR",
            "DEFAULT",
        )

        private val OEM_CODEC_TYPE_NAMES: Map<Int, String> by lazy {
            runCatching {
                val clazz = Class.forName("android.bluetooth.BluetoothCodecConfig")
                val map = HashMap<Int, String>()
                for (field in clazz.declaredFields.sortedBy { it.name }) {
                    if (!java.lang.reflect.Modifier.isStatic(field.modifiers)) continue
                    if (field.type != Int::class.javaPrimitiveType) continue
                    val fieldName = field.name
                    if (!fieldName.startsWith("SOURCE_CODEC_TYPE_")) continue
                    val normalized = normalizeCodecFieldName(fieldName) ?: continue
                    val value = runCatching {
                        field.isAccessible = true
                        field.getInt(null)
                    }.getOrNull() ?: continue
                    if (value > SOURCE_CODEC_TYPE_OPUS && value !in map) {
                        map[value] = normalized
                    }
                }
                map
            }.getOrDefault(emptyMap())
        }

        internal fun resolveCodecName(
            codecConfig: Any,
            codecType: Int,
            extendedName: String?,
            extendedCodecId: Long?,
            sampleRateHz: Int?,
            oemTypeNames: Map<Int, String> = OEM_CODEC_TYPE_NAMES,
        ): String {
            val clazz = codecConfig.javaClass
            val raw = sanitizeCodecName(extendedName)
                ?: extendedCodecId?.let(::mapExtendedCodecId)
                ?: sanitizeCodecName(
                    runCatching { clazz.getMethod("getCodecName").invoke(codecConfig) as? String }.getOrNull(),
                )
                ?: sanitizeCodecName(
                    runCatching {
                        clazz.getMethod("getCodecName", Int::class.javaPrimitiveType).invoke(null, codecType) as? String
                    }.getOrNull(),
                )
                ?: parseCodecNameFromToString(runCatching { codecConfig.toString() }.getOrNull())
                ?: oemTypeNames[codecType]
                ?: mapCodecType(codecType)
            return formatDisplayCodecName(raw, sampleRateHz)
        }

        internal fun sanitizeCodecName(raw: String?): String? {
            val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val upper = trimmed.uppercase(java.util.Locale.ROOT)
            if (upper in PLACEHOLDER_CODEC_NAMES) return null
            if (upper.startsWith("UNKNOWN") || upper.startsWith("INVALID") || upper.startsWith("VENDOR CODEC")) {
                return null
            }
            if (trimmed.all { it.isDigit() || it == '-' }) return null
            return trimmed
        }

        internal fun parseCodecNameFromToString(text: String?): String? {
            if (text.isNullOrBlank()) return null
            return CODEC_NAME_IN_TO_STRING.findAll(text)
                .firstNotNullOfOrNull { sanitizeCodecName(it.groupValues[1]) }
        }

        /**
         * Decodes standardized 64-bit Bluetooth A2DP vendor codec IDs exposed by
         * Android 15+ `BluetoothCodecType.getCodecId()`:
         * - bits 0..7 = 0xFF (vendor codec)
         * - bits 8..23 = 16-bit Bluetooth SIG Company ID
         * - bits 24..39 = 16-bit vendor-defined codec ID
         */
        internal fun mapExtendedCodecId(codecId: Long): String? {
            val baseType = (codecId and 0xFFL).toInt()
            if (baseType != 0xFF) return null
            val companyId = ((codecId ushr 8) and 0xFFFFL).toInt()
            val vendorCodecId = ((codecId ushr 24) and 0xFFFFL).toInt()
            return when (companyId) {
                0x053A -> when (vendorCodecId) { // Savitech
                    0x4C35 -> "LHDC V5"
                    0x4C34 -> "LHDC V4"
                    0x4C33 -> "LHDC V3"
                    0x4C32 -> "LHDC V2"
                    0x4C31 -> "LHDC V1"
                    0x4C4C -> "LLAC"
                    else -> "LHDC"
                }
                0x0075 -> "SSC" // Samsung Electronics
                0x012D -> if (vendorCodecId == 0x00AA) "LDAC" else null // Sony
                0x00D7 -> when (vendorCodecId) { // Qualcomm Technologies
                    0x0024 -> "aptX HD"
                    0x00AD -> "aptX Adaptive"
                    else -> null
                }
                0x000A -> when (vendorCodecId) { // Qualcomm / CSR
                    0x0002 -> "aptX TWS+"
                    else -> null
                }
                0x004F -> if (vendorCodecId == 0x0001) "aptX" else null // APT Licensing
                else -> null
            }
        }

        internal fun normalizeCodecFieldName(fieldName: String): String? {
            val suffix = fieldName.removePrefix("SOURCE_CODEC_TYPE_").uppercase(java.util.Locale.ROOT)
            if (suffix.isEmpty() || suffix in setOf("INVALID", "DEFAULT", "MAX", "COUNT", "UNKNOWN", "OPTIONAL")) {
                return null
            }
            return when (suffix) {
                "SBC" -> "SBC"
                "AAC" -> "AAC"
                "APTX" -> "aptX"
                "APTX_HD" -> "aptX HD"
                "APTX_ADAPTIVE" -> "aptX Adaptive"
                "APTX_LOSSLESS" -> "aptX Lossless"
                "APTX_TWSP", "APTX_TWS" -> "aptX TWS+"
                "LDAC" -> "LDAC"
                "LC3" -> "LC3"
                "OPUS" -> "Opus"
                "LHDCV5", "LHDC_V5", "LHDC5" -> "LHDC V5"
                "LHDCV4", "LHDC_V4", "LHDC4" -> "LHDC V4"
                "LHDCV3", "LHDC_V3", "LHDC3" -> "LHDC V3"
                "LHDCV2", "LHDC_V2", "LHDC2" -> "LHDC V2"
                "LHDCV1", "LHDC_V1", "LHDC1" -> "LHDC V1"
                "LHDC" -> "LHDC"
                "LLAC" -> "LLAC"
                "SSC_UHQ", "SCALABLE_UHQ" -> "SSC UHQ"
                "SSC", "SCALABLE", "SAMSUNG", "SEAMLESS", "SAMSUNG_SCALABLE", "SAMSUNG_SEAMLESS" -> "SSC"
                else -> suffix.replace('_', ' ')
            }
        }

        internal fun formatDisplayCodecName(name: String, sampleRateHz: Int?): String {
            val normalized = when (name.trim().uppercase(java.util.Locale.ROOT)) {
                "LHDCV5", "LHDC_V5", "LHDC5" -> "LHDC V5"
                "LHDCV4", "LHDC_V4", "LHDC4" -> "LHDC V4"
                "LHDCV3", "LHDC_V3", "LHDC3" -> "LHDC V3"
                "LHDCV2", "LHDC_V2", "LHDC2" -> "LHDC V2"
                "LHDCV1", "LHDC_V1", "LHDC1" -> "LHDC V1"
                "SCALABLE", "SAMSUNG SCALABLE", "SAMSUNG SEAMLESS" -> "SSC"
                else -> name.trim()
            }
            val upper = normalized.uppercase(java.util.Locale.ROOT)
            val isSamsungSsc = upper == "SSC" ||
                ("SAMSUNG" in upper && ("SEAMLESS" in upper || "SCALABLE" in upper || "SSC" in upper))
            return if (isSamsungSsc && "UHQ" !in upper && sampleRateHz != null && sampleRateHz >= 88_200) {
                "SSC UHQ"
            } else {
                normalized
            }
        }

        fun mapSampleRate(mask: Int): Int? = when {
            mask in setOf(44100, 48000, 88200, 96000, 176400, 192000) -> mask
            mask <= 0 || mask > 63 -> null
            (mask and (1 shl 5)) != 0 -> 192000
            (mask and (1 shl 4)) != 0 -> 176400
            (mask and (1 shl 3)) != 0 -> 96000
            (mask and (1 shl 2)) != 0 -> 88200
            (mask and (1 shl 1)) != 0 -> 48000
            (mask and (1 shl 0)) != 0 -> 44100
            else -> null
        }

        fun mapBitDepth(mask: Int): Int? = when {
            mask in setOf(16, 24, 32) -> mask
            mask <= 0 || mask > 7 -> null
            (mask and (1 shl 2)) != 0 -> 32
            (mask and (1 shl 1)) != 0 -> 24
            (mask and (1 shl 0)) != 0 -> 16
            else -> null
        }

        /**
         * Parses LDAC vendor-specific parameter 1 for the configured nominal quality mode.
         *
         * AOSP LDAC values (from a2dp_vendor_ldac_constants.h):
         * 1000 = High Quality (990 kbps nominal)
         * 1001 = Standard (660 kbps nominal)
         * 1002 = Connection Priority (330 kbps nominal)
         * 1003 = Adaptive Bitrate (ABR)
         */
        fun parseLdacQualityMode(param1: Long): String? = when (param1) {
            1000L -> "High Quality (990 kbps nominal)"
            1001L -> "Standard (660 kbps nominal)"
            1002L -> "Connection Priority (330 kbps nominal)"
            1003L -> "Adaptive Bitrate (ABR)"
            else -> null
        }

        /**
         * Parses LDAC bitrate information.
         * Nominal mode and realtime bitrate are kept strictly separated:
         * realtime bitrate is never guessed or faked and remains "Not exposed by Android".
         */
        fun parseLdacBitrate(param1: Long): Pair<String, String?> {
            return Pair("Not exposed by Android", parseLdacQualityMode(param1))
        }
    }
}
