package com.argon.luvionxt.ui.player

import com.argon.luvionxt.playback.AudioRouting
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectOutput

/** What `AudioOutputStatus` calls an output it has no name for. */
private const val UNNAMED_OUTPUT = "System default"

private val USB_NAME_PREFIX = Regex("^USB[- ]Audio\\s*-\\s*", RegexOption.IGNORE_CASE)

/** Android lists a DAC as "USB-Audio - Name"; the caption names the path itself. */
internal fun cleanUsbName(name: String): String = name.trim().replace(USB_NAME_PREFIX, "")

/**
 * Whether the output is bit-perfect, converted to the DAC's limit, or a USB path
 * worth naming. A DSD track is converted to PCM first, so it is never bit-perfect.
 * [playingElsewhere] is a Cast receiver or the watch being the speaker.
 */
internal fun outputPathUi(
    routeKind: AudioRouting.Kind,
    routeName: String,
    status: BitPerfectOutput.Status,
    dsd: Boolean,
    playingElsewhere: Boolean,
): OutputFormatUi {
    val verified = status.dacOutputVerified || status.exclusiveOutputVerified || status.androidMixerOutputVerified
    val bitPerfect = verified && status.exact && status.appliedGain > 0f && !dsd
    val dacLimited = status.active && status.dacLimited && !dsd
    val onUsb = routeKind == AudioRouting.Kind.USB || status.dacOutputVerified || status.openingUsb
    val usb = if (!onUsb || playingElsewhere) {
        null
    } else {
        val path = when {
            bitPerfect -> UsbPath.BITPERFECT
            status.dacOutputVerified || status.exclusiveOutputVerified ||
                (dsd && status.androidMixerOutputVerified) -> UsbPath.DIRECT
            else -> UsbPath.AUDIO
        }
        // Direct USB hides the DAC from Android, so its own name comes first.
        val name = status.deviceName?.takeIf { it.isNotBlank() }
            ?: routeName.takeIf { routeKind == AudioRouting.Kind.USB && it != UNNAMED_OUTPUT }.orEmpty()
        UsbOutputUi(path, cleanUsbName(name))
    }
    return OutputFormatUi(bitPerfect = bitPerfect, dacLimited = dacLimited, usb = usb)
}
