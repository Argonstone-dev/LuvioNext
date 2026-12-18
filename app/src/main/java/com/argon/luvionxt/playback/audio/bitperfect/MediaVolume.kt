package com.argon.luvionxt.playback.audio.bitperfect

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow

/**
 * Android's media volume as a USB DAC is due to get it: the listener's level
 * first, else the default. At most those two requests, once per attachment or
 * change of path, and playback never waits: Android may ignore either.
 */
internal class MediaVolumeRequest {
    sealed interface Outcome {
        data object NotDue : Outcome
        data object NotTargeted : Outcome
        data object Applied : Outcome

        /** Neither took; Android shows [current]. */
        data class Refused(val current: Int) : Outcome
    }

    private var settled: Any? = null

    @Volatile var pending = false
        private set

    /** Due for [attachment] unless its request has already been made. */
    @Synchronized
    fun arm(attachment: Any) {
        if (settled != attachment) pending = true
    }

    /** Whether [attachment] has had its request, so a volume seen on it is real. */
    @Synchronized
    fun isSettled(attachment: Any): Boolean = !pending && settled == attachment

    /** What was done no longer stands: the DAC left, or something else drove it. */
    @Synchronized
    fun clear() {
        pending = false
        settled = null
    }

    /**
     * With [mayRaise] false, because which DAC would be set is not certain, the
     * volume is only ever lowered.
     */
    @Synchronized
    fun attempt(
        attachment: Any,
        targetsDac: Boolean,
        target: Int,
        fallback: Int,
        read: () -> Int,
        set: (Int) -> Unit,
        mayRaise: Boolean = true,
    ): Outcome {
        if (!pending) return Outcome.NotDue
        if (!targetsDac) return Outcome.NotTargeted
        pending = false
        settled = attachment
        fun takes(wanted: Int) = runCatching {
            val index = if (mayRaise) wanted else minOf(wanted, read())
            if (read() != index) set(index)
            read() == index
        }.getOrDefault(false)
        if (takes(target) || (fallback != target && takes(fallback))) return Outcome.Applied
        return Outcome.Refused(runCatching(read).getOrDefault(target))
    }
}

/**
 * While Android shows more than the default and will not move, ReChord plays
 * quieter, so that the DAC is heard at about the default. It lets go once the
 * listener has brought the volume down to that step.
 */
internal class MediaVolumeGuard(private val gainBetween: (current: Int, target: Int) -> Float) {
    private var target: Int? = null

    /** The share of the signal ReChord lets through: 1 unless it is reducing. */
    @Volatile var gain = 1f
        private set

    val engaged: Boolean
        @Synchronized get() = target != null

    /** The Android volume step ReChord holds the playing loudness to; null when not reducing. */
    val targetIndex: Int?
        @Synchronized get() = target

    @Synchronized
    fun engage(current: Int, defaultIndex: Int) {
        if (current <= defaultIndex) return
        target = defaultIndex
        gain = gainBetween(current, defaultIndex)
    }

    /** Follows a volume change. True when this one ended the reduction. */
    @Synchronized
    fun onVolume(current: Int): Boolean {
        val goal = target ?: return false
        if (current <= goal) {
            release()
            return true
        }
        gain = gainBetween(current, goal)
        return false
    }

    @Synchronized
    fun release() {
        target = null
        gain = 1f
    }

    companion object {
        /**
         * The gain that makes step [current] sound like step [target]: from
         * Android's decibels for both steps where it gives usable ones, else from
         * ReChord's own volume curve.
         */
        fun gainFor(current: Int, target: Int, max: Int, currentDb: Float?, targetDb: Float?): Float {
            if (currentDb != null && targetDb != null) {
                val difference = targetDb - currentDb
                if (difference.isFinite() && difference < 0f) return 10f.pow(difference / 20f)
            }
            val full = max.coerceAtLeast(1).toFloat()
            val from = BitPerfectPcm.softwareGain(current / full)
            if (from <= 0.0) return 1f
            return (BitPerfectPcm.softwareGain(target / full) / from).toFloat().coerceIn(0f, 1f)
        }
    }
}

/**
 * Matches Android 14+ bit-perfect mixer software attenuation to Android's own
 * `STREAM_MUSIC` decibel curve for the USB DAC so the same volume percentage
 * produces the same loudness on mixer, Direct PCM, and normal output.
 */
internal object MediaVolumeCurve {
    /**
     * Validates a full `STREAM_MUSIC` decibel table once so the curve never switches
     * mid-slider between Android's decibels and [BitPerfectPcm.softwareGain].
     * Returns null if any step `1..lastIndex` is invalid, non-monotonic, or flat.
     */
    fun validate(dbSteps: FloatArray): FloatArray? {
        if (dbSteps.size < 2) return null
        val maxDb = dbSteps.last()
        if (!maxDb.isFinite()) return null
        var previous = Float.NEGATIVE_INFINITY
        var hasAttenuation = false
        for (index in 1 until dbSteps.size) {
            val db = dbSteps[index]
            if (!db.isFinite() || db > maxDb + 0.01f || db < previous - 0.01f) return null
            if (db < maxDb - 0.1f) hasAttenuation = true
            previous = db
        }
        return if (hasAttenuation) dbSteps else null
    }

    /** Linear gain for [level] using a pre-validated [dbSteps] table (or fallback when null). */
    fun gainForTable(level: Float, dbSteps: FloatArray?): Double {
        if (level <= 0f) return 0.0
        if (level >= 1f) return 1.0
        if (dbSteps == null || dbSteps.size < 2) return BitPerfectPcm.softwareGain(level)
        val maxIndex = dbSteps.lastIndex
        val maxDb = dbSteps[maxIndex]
        val pos = level.toDouble() * maxIndex
        val low = floor(pos).toInt().coerceIn(0, maxIndex)
        val high = ceil(pos).toInt().coerceIn(0, maxIndex)
        val frac = pos - low
        if (low == 0) {
            if (high == 0) return 0.0
            val highGain = 10.0.pow(((dbSteps[high] - maxDb).coerceAtMost(0f)).toDouble() / 20.0)
            return (highGain * frac).coerceIn(0.0, 1.0)
        }
        val interpDb = (dbSteps[low] + (dbSteps[high] - dbSteps[low]) * frac) - maxDb
        return 10.0.pow(interpDb.coerceAtMost(0.0) / 20.0).coerceIn(0.0, 1.0)
    }

    fun gainFor(level: Float, maxIndex: Int, dbAt: (Int) -> Float?): Double {
        if (level <= 0f) return 0.0
        if (level >= 1f) return 1.0
        if (maxIndex <= 0) return BitPerfectPcm.softwareGain(level)
        val raw = FloatArray(maxIndex + 1) { index -> dbAt(index) ?: Float.NaN }
        return gainForTable(level, validate(raw))
    }
}
