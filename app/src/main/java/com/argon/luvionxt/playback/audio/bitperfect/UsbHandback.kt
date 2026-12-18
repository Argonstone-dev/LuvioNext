package com.argon.luvionxt.playback.audio.bitperfect

/**
 * The gap between the direct driver letting go of a DAC and Android listing it
 * as an audio output again. Anything meant for Android's side of the DAC waits
 * it out, at most [LIMIT_MS]; a DAC that never comes back was unplugged.
 */
internal class UsbHandback(private val clock: () -> Long) {
    /** Called once when the wait ran out with the DAC's output still not listed. */
    var onLimit: (Long) -> Unit = {}

    private data class Release(val atMs: Long, val settleMs: Long)

    @Volatile private var release: Release? = null

    /**
     * With [settleMs] the wait lasts at least that long even though the output
     * is still listed: after a failed claim Android may not have removed it yet.
     */
    fun start(settleMs: Long = 0L) {
        release = Release(clock(), settleMs)
    }

    fun clear() {
        release = null
    }

    val recent: Boolean
        get() = release?.let { clock() - it.atMs <= LIMIT_MS } == true

    /** Time since the direct driver let go of the DAC; null with no release on record. */
    val sinceReleaseMs: Long?
        get() = release?.let { clock() - it.atMs }

    fun pending(outputListed: () -> Boolean): Boolean {
        val current = release ?: return false
        val elapsed = clock() - current.atMs
        if (elapsed > LIMIT_MS) {
            release = null
            if (!outputListed()) onLimit(elapsed)
            return false
        }
        return elapsed < current.settleMs || !outputListed()
    }

    companion object {
        const val LIMIT_MS = 3_000L
        const val FAILED_CLAIM_SETTLE_MS = 500L
        const val CLOSING_RETRY_MS = 250L
    }
}
