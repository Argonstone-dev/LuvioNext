package com.argon.luvionxt.playback.audio.bitperfect.route

import com.argon.luvionxt.data.settings.BitPerfectMode

/**
 * A USB DAC is listed by Android a moment before its outputs are all offered: right after Direct
 * USB lets go of it, or after a plug (Android's own USB audio waits up to 2.5 s for a newly
 * attached device). In that moment the mixer profiles and the Direct PCM probe can answer "none"
 * for an output that is about to work, so a plan with nothing in it is not yet an answer.
 * [waits] says to hold the stream and plan again; the window is short and ends by itself, after
 * which the plan stands and normal output takes the track exactly as before.
 */
internal object AndroidWarmup {
    const val WINDOW_MS = 2_500L

    /** The pause between two plans while waiting, so the probes are not asked on every tick. */
    const val POLL_MS = 100L

    /**
     * [sinceChangeMs] is the time since the DAC was released by Direct USB or attached, null when
     * neither happened. Only a plan with no output at all waits: any candidate is played at once.
     * When [knownUnsupported] is true, Android already listed this plugged DAC with zero
     * bit-perfect mixer and Direct PCM profiles, so repeating the 2.5 s wait adds only silence.
     */
    fun waits(
        mode: BitPerfectMode,
        usbAttached: Boolean,
        planHasOutput: Boolean,
        sinceChangeMs: Long?,
        knownUnsupported: Boolean = false,
    ): Boolean =
        !knownUnsupported &&
            (mode == BitPerfectMode.USB_DIRECT || mode == BitPerfectMode.USB_ANDROID) &&
            usbAttached && !planHasOutput && sinceChangeMs != null && sinceChangeMs in 0 until WINDOW_MS

    /** The more recent of the two moments. */
    fun sinceChange(sinceReleaseMs: Long?, sinceAttachMs: Long?): Long? =
        listOfNotNull(sinceReleaseMs, sinceAttachMs).minOrNull()
}

/**
 * When a USB DAC was last seen newly attached. The first look only records what is already there,
 * so a DAC present at start-up opens no window; a later change of device does.
 */
internal class UsbArrival {
    private var synced = false
    private var last: Int? = null
    private var unsupportedDeviceId: Int? = null

    @Volatile
    var seenAtMs: Long? = null
        private set

    @Synchronized
    fun look(deviceId: Int?, nowMs: Long) {
        if (synced && deviceId != last) {
            seenAtMs = if (deviceId != null) nowMs else null
            unsupportedDeviceId = null
        }
        last = deviceId
        synced = true
    }

    /** The DAC is gone for good: no window is left to wait in. */
    @Synchronized
    fun clear() {
        seenAtMs = null
    }

    /** Physical USB detach: forgets both the active window and [deviceId] so a re-attach opens a fresh window. */
    @Synchronized
    fun onDetached(deviceId: Int) {
        seenAtMs = null
        if (last == deviceId) last = null
        if (unsupportedDeviceId == deviceId) unsupportedDeviceId = null
    }

    /** Records that Android listed [deviceId] with zero bit-perfect mixer and Direct PCM support. */
    @Synchronized
    fun markAndroidUnsupported(deviceId: Int) {
        unsupportedDeviceId = deviceId
    }

    /** Clears the unsupported marker when Android offers an exclusive output for the DAC. */
    @Synchronized
    fun clearAndroidUnsupported(deviceId: Int? = null) {
        if (deviceId == null || unsupportedDeviceId == deviceId) unsupportedDeviceId = null
    }

    /** Whether [deviceId] already proved to have no Android exclusive outputs during this attachment. */
    @Synchronized
    fun isAndroidUnsupported(deviceId: Int?): Boolean =
        deviceId != null && unsupportedDeviceId == deviceId
}
