package com.argon.luvionxt.ui.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Reads the volume again whenever the output changes. Android keeps one media
 * volume per output and swaps which is in force a moment after the route
 * moves, without announcing it, so the level is read at once and again twice
 * as it settles. A newer change starts the reads over.
 */
internal class VolumeFollowsRoute(
    scope: CoroutineScope,
    signals: Flow<*>,
    private val refresh: () -> Unit,
    private val readsAtMs: List<Long> = READS_AT_MS,
) {
    init {
        scope.launch {
            signals.collectLatest {
                var last = 0L
                for (at in readsAtMs) {
                    delay(at - last)
                    last = at
                    refresh()
                }
            }
        }
    }

    companion object {
        val READS_AT_MS = listOf(0L, 300L, 1_200L)
    }
}
