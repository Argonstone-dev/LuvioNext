package com.argon.luvionxt.playback.output

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The one owner of output changes. Every trigger only calls [request]; a single
 * consumer applies them in turn. A change under way is never cancelled by a
 * newer one: the newer one runs after it and reads the output as it is by then.
 * Only cancelling [scope] stops it.
 */
internal class OutputCoordinator(
    scope: CoroutineScope,
    private val host: Host,
) {
    interface Host {
        /** False while a blend or a version swap should finish first. */
        fun isSettled(): Boolean

        /** The wait for [isSettled] ran out: end whatever is still running, and its cleanup. */
        suspend fun stopSettling()

        /** Whether the players' sink configuration no longer suits the output. */
        fun needsRebuild(): Boolean

        /** Points the existing players at the current output. */
        fun reroute()

        /** Replaces the players, keeping what was playing. Safe to call again after it threw. */
        suspend fun rebuild()

        fun onFailure(error: Exception)
    }

    private val signals = Channel<Unit>(Channel.CONFLATED)
    private var rebuildWanted = false

    init {
        scope.launch { for (signal in signals) apply() }
    }

    /** Something about the output changed. Call from the thread [scope] runs on. */
    fun request(rebuild: Boolean = false) {
        if (rebuild) rebuildWanted = true
        signals.trySend(Unit)
    }

    private suspend fun apply() {
        val settled = withTimeoutOrNull(SETTLE_LIMIT_MS) {
            while (!host.isSettled()) delay(POLL_MS)
        } != null
        if (!settled) guard { withTimeoutOrNull(SETTLE_LIMIT_MS) { host.stopSettling() } }
        // Read after the wait, so everything asked for meanwhile is covered.
        val asked = rebuildWanted
        rebuildWanted = false
        var rebuild = asked
        guard { rebuild = asked || host.needsRebuild() }
        if (!rebuild) {
            guard { host.reroute() }
            return
        }
        for (attempt in 1..REBUILD_ATTEMPTS) {
            try {
                host.rebuild()
                return
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                host.onFailure(error)
                if (attempt < REBUILD_ATTEMPTS) delay(RETRY_DELAY_MS)
            }
        }
        // Still owed: the next output change tries again.
        rebuildWanted = true
    }

    private inline fun guard(action: () -> Unit) {
        try {
            action()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            host.onFailure(error)
        }
    }

    companion object {
        const val SETTLE_LIMIT_MS = 3_000L
        const val RETRY_DELAY_MS = 500L
        const val REBUILD_ATTEMPTS = 2
        private const val POLL_MS = 50L
    }
}
