package com.argon.luvionxt.playback.audio.bitperfect.route

import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectDriver
import com.argon.luvionxt.playback.audio.bitperfect.FailureKind

/**
 * Failures learned while the process runs, per candidate. Those that will not
 * expire are also handed to [onLasting], which may save them per DAC.
 *
 * A rejected format stays blocked until the device or a routing setting
 * changes. A stalled output gets one more chance after [STALL_RETRY_MS] and
 * then stays blocked the same way, so a broken one does not keep interrupting.
 * Anything else is retried after [TRANSIENT_MS].
 */
internal class RouteMemory(
    private val onLasting: (RouteCandidate, SkipReason) -> Unit = { _, _ -> },
    private val clock: () -> Long,
) {
    data class UsbAttachment(
        val deviceId: Int,
        val deviceName: String,
        val permitted: Boolean,
        val fixedApproved: Boolean,
    )

    data class UsbSettings(val attachment: UsbAttachment?, val softwareVolume: Boolean)

    private data class Entry(val reason: SkipReason, val expiresAtMs: Long)

    private val entries = LinkedHashMap<RouteCandidate, Entry>()
    private val stalled = HashSet<RouteCandidate>()
    private var usbSettings: UsbSettings? = null

    /** Moves whenever an open Direct USB session may no longer match its settings. */
    @Volatile var usbRevision = 0L
        private set

    /** [ignoreTransient]: only a block that will not expire counts, for the one try per track. */
    @Synchronized
    fun blocked(candidate: RouteCandidate, ignoreTransient: Boolean = false): SkipReason? {
        val entry = entries[candidate] ?: return null
        if (clock() >= entry.expiresAtMs) {
            entries.remove(candidate)
            return null
        }
        if (ignoreTransient && entry.expiresAtMs != Long.MAX_VALUE) return null
        return entry.reason
    }

    fun record(candidate: RouteCandidate, kind: FailureKind) {
        val lasting = synchronized(this) {
            val reason = reasonFor(kind)
            val expiresAt = when (reason) {
                SkipReason.FAILED -> clock() + TRANSIENT_MS
                SkipReason.STALLED -> if (stalled.add(candidate)) clock() + STALL_RETRY_MS else Long.MAX_VALUE
                else -> Long.MAX_VALUE
            }
            entries.remove(candidate)
            entries[candidate] = Entry(reason, expiresAt)
            if (entries.size > MAX_ENTRIES) entries.remove(entries.keys.first())
            if (expiresAt == Long.MAX_VALUE) reason else null
        }
        if (lasting != null) onLasting(candidate, lasting)
    }

    @Synchronized
    fun invalidate(predicate: (RouteCandidate) -> Boolean) {
        entries.keys.removeAll(predicate)
        stalled.removeAll(predicate)
    }

    @Synchronized
    fun clear() {
        entries.clear()
        stalled.clear()
    }

    /** True when the settings differ from the last ones seen. */
    @Synchronized
    fun updateUsb(settings: UsbSettings): Boolean {
        if (usbSettings == settings) return false
        lastUsbChange = describeChange(usbSettings, settings)
        usbSettings = settings
        invalidateUsb()
        return true
    }

    @Synchronized
    fun invalidateUsb() {
        usbRevision++
        // The same DAC reached through Android's side is as stale as its Direct USB entries.
        invalidate { it.driver == BitPerfectDriver.USB_DIRECT || it.attachment.startsWith(ANDROID_ATTACHMENT) }
    }

    /** A new stream starts again from the top: what only failed in passing is forgotten. */
    @Synchronized
    fun newStream() {
        entries.values.removeAll { it.reason == SkipReason.FAILED }
    }

    /** A candidate that opened has answered for itself. */
    @Synchronized
    fun forget(candidate: RouteCandidate) {
        entries.remove(candidate)
    }

    /** What the last [updateUsb] saw change, for the log; empty before the first. */
    @Volatile var lastUsbChange: String = ""
        private set

    private fun describeChange(old: UsbSettings?, new: UsbSettings): String {
        if (old == null) return "first seen"
        val parts = mutableListOf<String>()
        if (old.softwareVolume != new.softwareVolume) parts += "software volume ${old.softwareVolume}->${new.softwareVolume}"
        val a = old.attachment
        val b = new.attachment
        when {
            a == null && b != null -> parts += "DAC attached"
            a != null && b == null -> parts += "DAC detached"
            a != null && b != null -> {
                if (a.deviceId != b.deviceId || a.deviceName != b.deviceName) parts += "DAC changed"
                if (a.permitted != b.permitted) parts += "permission ${a.permitted}->${b.permitted}"
                if (a.fixedApproved != b.fixedApproved) parts += "fixed volume ${a.fixedApproved}->${b.fixedApproved}"
            }
        }
        return parts.joinToString(", ").ifEmpty { "unknown" }
    }

    companion object {
        /** Prefix of a candidate's attachment when it is the DAC's Android output. */
        const val ANDROID_ATTACHMENT = "android:"
        const val TRANSIENT_MS = 30_000L
        const val STALL_RETRY_MS = 5 * 60_000L
        private const val MAX_ENTRIES = 128

        fun reasonFor(kind: FailureKind): SkipReason = when (kind) {
            FailureKind.FORMAT_REJECTED -> SkipReason.UNSUPPORTED
            FailureKind.TIMEOUT -> SkipReason.STALLED
            FailureKind.ROUTE_CHANGED, FailureKind.IO, FailureKind.PROTOCOL -> SkipReason.FAILED
        }
    }
}
