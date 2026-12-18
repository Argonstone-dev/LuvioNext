package com.argon.luvionxt.playback.audio.bitperfect

import com.argon.luvionxt.data.settings.BitPerfectMode
import com.argon.luvionxt.playback.audio.bitperfect.route.RouteCandidate
import com.argon.luvionxt.playback.audio.bitperfect.route.SkipReason

/**
 * The names one DAC is saved under, in [write], and looked up under, in [read]:
 * its own name first, then names that may stand for another unit of its model.
 * A USB serial number is only readable with access to the DAC, so a DAC is also
 * known by its model.
 */
internal data class DacId(val read: List<String>, val write: List<String>) {
    companion object {
        const val ANON_PREFIX = "anon:"

        fun usb(model: String, serial: String): DacId {
            val shared = "usb:$model"
            // "anon" holds only what was saved while no serial was readable.
            val hidden = "$ANON_PREFIX$model"
            val own = if (serial.isEmpty()) hidden else "$shared:$serial"
            val other = if (serial.isEmpty()) shared else hidden
            return DacId(read = listOf(own, other), write = listOf(own, shared))
        }

        fun output(type: Int, product: String, address: String): DacId {
            val key = "out:$type|$product|$address"
            return DacId(listOf(key), listOf(key))
        }
    }
}

/**
 * The volume controls a USB DAC can be played through, each remembered apart:
 * their scales differ, so one level does not sound the same on another.
 */
internal enum class VolumeKind { DIRECT_HARDWARE, DIRECT_SOFTWARE, ANDROID_MEDIA }

/**
 * Which volume memory is in use, and which was before. Only the one in use
 * may be saved to by a change that does not name its own.
 */
internal class VolumeState {
    data class Memory(val dac: DacId, val kind: VolumeKind)

    var current: Memory? = null
        private set
    var last: Memory? = null
        private set

    /** Moves to [next]; null while nothing is in use. False when nothing changed. */
    @Synchronized
    fun use(next: Memory?): Boolean {
        if (next == current) return false
        current?.let { last = it }
        current = next
        return true
    }

    /** Stops using the memory in use if it is one of [kinds]. */
    @Synchronized
    fun leave(vararg kinds: VolumeKind) {
        if (current?.kind in kinds) use(null)
    }
}

/**
 * What ReChord remembers about each DAC across connections and restarts: its
 * volumes, the USB driver chosen for it, and the outputs known to fail on it.
 *
 * [stamp] names the app and Android build; failures learned under another one
 * are forgotten, since an update may have fixed them.
 */
internal class DacMemory(private val store: Store, private val stamp: String) {
    interface Store {
        fun get(key: String): String?
        fun put(key: String, value: String)
        fun clear()
    }

    /** A level that may belong to another unit of the model counts only up to [START_CAP]. */
    fun volume(id: DacId, kind: VolumeKind): Float? {
        fun level(name: String) = store.get("${prefix(kind)}$name")?.toFloatOrNull()?.takeIf { it > 0f && it <= 1f }
        return level(id.read.first())
            ?: id.read.drop(1).firstNotNullOfOrNull(::level)?.coerceAtMost(START_CAP)
    }

    /**
     * Saves a level the listener set. Silence is never saved: a DAC comes back
     * at the last level that could be heard.
     */
    fun saveVolume(id: DacId, kind: VolumeKind, level: Float) {
        require(kind != VolumeKind.ANDROID_MEDIA) { "Android's volume has its own rules" }
        if (level > 0f && level <= 1f) save(id, prefix(kind), level.toString())
    }

    /** Drops the level saved for [id] and [kind], so that it starts at its default again. */
    fun forgetVolume(id: DacId, kind: VolumeKind) {
        save(id, prefix(kind), "")
        if (kind == VolumeKind.ANDROID_MEDIA) save(id, LEGACY_MIXER_LEVEL, "")
    }

    /**
     * The level saved before each control had its own, which names none. It
     * stands for whichever Direct USB control is used first, [other] being one
     * kept elsewhere; null once either has a level of its own.
     */
    fun oldDirectVolume(id: DacId, other: Float? = null): Float? {
        if (hasDirectVolume(id)) return null
        fun level(name: String) = store.get("$OLD_VOLUME$name")?.toFloatOrNull()?.takeIf { it > 0f && it <= 1f }
        return level(id.read.first())
            ?: id.read.drop(1).firstNotNullOfOrNull(::level)?.coerceAtMost(START_CAP)
            ?: other
    }

    /**
     * Gives that level to [kind], once the DAC has opened with it. Every name it
     * was saved under moves, so a DAC read by its model alone still finds it.
     * The mixer never takes it.
     */
    fun adoptOldVolume(id: DacId, kind: VolumeKind, other: Float? = null) {
        if (kind != VolumeKind.DIRECT_HARDWARE && kind != VolumeKind.DIRECT_SOFTWARE) return
        if (hasDirectVolume(id)) return
        var moved = false
        for (name in (id.read + id.write).distinct()) {
            val old = store.get("$OLD_VOLUME$name")?.takeIf { it.isNotEmpty() } ?: continue
            store.put("${prefix(kind)}$name", old)
            store.put("$OLD_VOLUME$name", "")
            moved = true
        }
        if (!moved && other != null) saveVolume(id, kind, other)
    }

    private fun hasDirectVolume(id: DacId) = volume(id, VolumeKind.DIRECT_HARDWARE) != null ||
        volume(id, VolumeKind.DIRECT_SOFTWARE) != null

    private fun prefix(kind: VolumeKind) = when (kind) {
        VolumeKind.DIRECT_HARDWARE -> "vol_hw:"
        VolumeKind.DIRECT_SOFTWARE -> "vol_sw:"
        VolumeKind.ANDROID_MEDIA -> MEDIA_LEVEL
    }

    /**
     * The listener's Android media volume for this DAC, as a share of Android's range.
     * Shared by Android 14+ bit-perfect mixer, Direct PCM, and normal output; falls back
     * to any legacy mixer-only entry (capped at [MEDIA_DEFAULT] since it used a steeper curve)
     * until overwritten.
     */
    fun mediaVolume(id: DacId): Float? =
        first(id, MEDIA_LEVEL)?.toFloatOrNull()?.takeIf { it > 0f && it <= 1f }
            ?: first(id, LEGACY_MIXER_LEVEL)?.toFloatOrNull()?.takeIf { it > 0f && it <= 1f }
                ?.coerceAtMost(MEDIA_DEFAULT)

    /** Saves the media volume the listener set; silence is never saved. */
    fun saveMediaVolume(id: DacId, level: Float) {
        if (level > 0f && level <= 1f) {
            save(id, MEDIA_LEVEL, level.toString())
            save(id, LEGACY_MIXER_LEVEL, "")
        }
    }

    /** Whether Android last refused to set this DAC's media volume. */
    fun volumeRefused(id: DacId): Boolean = first(id, MEDIA_REFUSED) == true.toString()

    fun saveVolumeRefused(id: DacId, refused: Boolean) {
        if (refused != volumeRefused(id)) save(id, MEDIA_REFUSED, refused.toString())
    }

    fun driver(id: DacId): BitPerfectMode? = first(id, DRIVER)?.let(::driverNamed)

    fun saveDriver(id: DacId, driver: BitPerfectMode) = save(id, DRIVER, driver.name)

    /** The driver for a DAC with no choice of its own. */
    var defaultDriver: BitPerfectMode?
        get() = store.get(DEFAULT_DRIVER)?.let(::driverNamed)
        set(value) {
            if (value != null) store.put(DEFAULT_DRIVER, value.name)
        }

    fun failure(id: DacId, candidate: RouteCandidate): SkipReason? {
        val prefix = signature(candidate) + "="
        val reason = failures(id).firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix) ?: return null
        return SkipReason.entries.firstOrNull { it.name == reason }
    }

    fun saveFailure(id: DacId, candidate: RouteCandidate, reason: SkipReason) {
        val signature = signature(candidate)
        val kept = failures(id).filterNot { it.startsWith("$signature=") }.takeLast(MAX_FAILURES - 1)
        save(id, FAILURES, (listOf(stamp) + kept + "$signature=${reason.name}").joinToString("\n"))
    }

    /** Silence played before music when this DAC opens in a new format. */
    fun leadInMs(id: DacId): Int =
        first(id, LEAD_IN)?.toIntOrNull()?.takeIf { it in LEAD_IN_CHOICES_MS } ?: DEFAULT_LEAD_IN_MS

    fun saveLeadInMs(id: DacId, millis: Int) = save(id, LEAD_IN, millis.toString())

    /** Whether this DAC is released between formats instead of being retuned. */
    fun reconnectsOnRateChange(id: DacId): Boolean = first(id, RATE) == RECONNECT

    fun saveReconnectOnRateChange(id: DacId, reconnect: Boolean) =
        save(id, RATE, if (reconnect) RECONNECT else KEEP)

    fun clear() = store.clear()

    private fun failures(id: DacId): List<String> {
        val lines = first(id, FAILURES)?.split('\n') ?: return emptyList()
        return if (lines.firstOrNull() == stamp) lines.drop(1) else emptyList()
    }

    private fun signature(candidate: RouteCandidate) = with(candidate) {
        "${driver.name}|$sampleRate|$channels|$bits|$convert"
    }

    private fun driverNamed(name: String) = BitPerfectMode.entries.firstOrNull { it.name == name }

    /**
     * A setting as last chosen. The model's name comes first: every save writes
     * it, with or without a readable serial number, while a DAC's own name can
     * keep an older choice. Identical DACs therefore share their settings.
     */
    private fun first(id: DacId, field: String): String? =
        (listOf(id.write.last()) + id.read).firstNotNullOfOrNull { store.get("$field$it") }

    private fun save(id: DacId, field: String, value: String) = id.write.forEach { store.put("$field$it", value) }

    companion object {
        /** Where a DAC starts when the listener has set no level for it, or setting theirs fails. */
        const val START_CAP = 0.4f

        /** Android's media volume for a USB DAC with no level of the listener's, or one it refuses. */
        const val MEDIA_DEFAULT = 0.6f

        /** Where a DAC starts: the listener's level, however loud or quiet, else [START_CAP]. */
        fun startLevel(saved: Float?): Float = saved ?: START_CAP

        /** Android's media volume step for [level] of a range of [max] steps. */
        fun mediaIndex(level: Float, max: Int): Int = (level * max + 0.001f).toInt().coerceIn(0, max)

        val LEAD_IN_CHOICES_MS = listOf(0, 500, 1_000, 2_000)
        const val DEFAULT_LEAD_IN_MS = 500

        private const val LEAD_IN = "lead:"
        private const val RATE = "rate:"
        private const val RECONNECT = "reconnect"
        private const val KEEP = "keep"
        private const val OLD_VOLUME = "vol:"
        private const val DRIVER = "drv:"
        private const val MEDIA_LEVEL = "media_level:"
        private const val LEGACY_MIXER_LEVEL = "vol_mixer:"
        private const val MEDIA_REFUSED = "media_refused:"
        private const val FAILURES = "fail:"
        private const val DEFAULT_DRIVER = "default_driver"
        private const val MAX_FAILURES = 64
    }
}
