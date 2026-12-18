package com.argon.luvionxt.playback.audio.bitperfect.route

import com.argon.luvionxt.data.settings.BitPerfectMode
import com.argon.luvionxt.data.settings.WiredHiResDriver
import com.argon.luvionxt.playback.AudioRouting
import com.argon.luvionxt.playback.audio.bitperfect.UsbVolumeMode

/** Everything route selection may depend on, captured before any device is claimed. */
internal data class RoutingInputs(
    val settings: SettingsSnapshot,
    val device: DeviceSnapshot,
    val format: StreamFormat,
)

internal data class StreamFormat(val sampleRate: Int, val channels: Int, val sourceBits: Int)

internal data class SettingsSnapshot(
    val mode: BitPerfectMode,
    val wiredDriver: WiredHiResDriver,
    val convert: Boolean,
)

internal data class DeviceSnapshot(
    val sdkInt: Int,
    val selectedOutputKind: AudioRouting.Kind? = null,
    val hasBluetooth: Boolean = false,
    val usbDirect: UsbDirectSnapshot? = null,
    val androidUsb: AndroidUsbSnapshot? = null,
    val wired: WiredSnapshot? = null,
    val newestKind: AudioRouting.Kind? = null,
    val isCarProjection: Boolean = false,
)

/** A USB audio device as ReChord's own driver sees it. */
internal data class UsbDirectSnapshot(
    val attachment: String,
    val permitted: Boolean,
    /** Whether its descriptors offer this stream unchanged; meaningless without permission. */
    val formatSupported: Boolean = false,
    /** Null when volume can be neither controlled nor bypassed with approval. */
    val volumeMode: UsbVolumeMode? = null,
    /** The same two answers when the stream may be converted to fit the DAC. */
    val convertedSupported: Boolean = false,
    val convertedVolumeMode: UsbVolumeMode? = null,
)

/** The same DAC as one of Android's audio outputs. */
internal data class AndroidUsbSnapshot(
    val attachment: String,
    val mixerExact: Boolean = false,
    val mixerConverted: Boolean = false,
    /** Direct PCM depths by output rate, in the order rates should be tried. */
    val directDepths: Map<Int, Set<Int>> = emptyMap(),
    val profile: DeviceProfile = DeviceProfile(),
    /** Depths the output itself reports (`AudioDeviceInfo.encodings`); empty when unknown. */
    val nativeDepths: Set<Int> = emptySet(),
)

/** A DAP's own headphone or line output. */
internal data class WiredSnapshot(
    val attachment: String,
    /** Null until probed: only opening a stream says whether exclusive mode is granted. */
    val aaudioExclusive: Boolean? = null,
    /** Direct PCM depths by output rate, in the order rates should be tried. */
    val directDepths: Map<Int, Set<Int>> = emptyMap(),
    val profile: DeviceProfile = DeviceProfile(),
)
