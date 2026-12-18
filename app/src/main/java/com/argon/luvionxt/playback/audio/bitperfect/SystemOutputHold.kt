package com.argon.luvionxt.playback.audio.bitperfect

/**
 * Passing the exclusive outputs over for Android's own choice after repeated output errors
 * is a pause, not a verdict: it ends by itself after [HOLD_MS], so the next tracks start from
 * the top of the ladder again. Device changes and a service stop clear it sooner.
 */
internal class SystemOutputHold(private val clock: () -> Long) {
    private var engagedAtMs = NOT_ENGAGED

    val active: Boolean
        @Synchronized get() = engagedAtMs != NOT_ENGAGED && clock() - engagedAtMs < HOLD_MS

    /** True when this call started the hold, so it is logged once. */
    @Synchronized
    fun engage(): Boolean {
        val started = !(engagedAtMs != NOT_ENGAGED && clock() - engagedAtMs < HOLD_MS)
        engagedAtMs = clock()
        return started
    }

    @Synchronized
    fun clear() {
        engagedAtMs = NOT_ENGAGED
    }

    companion object {
        const val HOLD_MS = 20_000L
        private const val NOT_ENGAGED = Long.MIN_VALUE
    }
}
