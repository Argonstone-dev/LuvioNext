package com.argon.luvionxt.playback.output

/**
 * Replaces the players when the sink configuration no longer suits the output,
 * keeping what was playing and the listener's play or pause choice. A rebuild
 * that threw is safe to run again: what it must restore is kept until one
 * succeeds. Runs on one thread, one rebuild at a time.
 */
internal class PlayerRebuilder<P : Any, I>(private val host: Host<P, I>) {
    data class Snapshot<I>(
        val items: List<I>,
        val index: Int,
        val position: Long,
        val playWhenReady: Boolean,
        val repeatMode: Int,
    )

    interface Host<P : Any, I> {
        /** The player to replace; null when there is none. */
        fun activePlayer(): P?

        /** Whether [player] is alive, so that its queue can still be trusted. */
        fun isReadable(player: P): Boolean

        fun capture(player: P): Snapshot<I>

        /** Silences the old players and stops listening to them. */
        fun detach(player: P)

        /** Whether Direct USB must be let go before the replacements are built. */
        fun leavingDirect(): Boolean

        fun releaseOld()

        /** Waits, within a limit, for Android to take the DAC back. */
        suspend fun awaitNormalOutput()

        /** Builds both replacements and makes them the service's players. */
        fun build(afterDirect: Boolean): P

        /** Settings, queue, listeners and session for the new player. */
        fun restore(player: P, snapshot: Snapshot<I>)

        /** Points the new players at the output. A pause it brings on still counts. */
        fun applyRoute()

        fun start(player: P, playWhenReady: Boolean)
    }

    /** What the rebuild under way, or the one that failed, must restore. */
    private var unfinished: Snapshot<I>? = null

    /** A play or pause asked for while [unfinished] stands. */
    private var intent: Boolean? = null

    /** A player a rebuild failed to finish setting up; its queue is not to be trusted. */
    private var halfBuilt: P? = null

    var isRunning = false
        private set

    /** True while the players may be released or half built. */
    val isBusy: Boolean
        get() = isRunning || unfinished != null

    /** A play or pause that lands on a player about to be replaced. */
    fun onPlayIntent(playing: Boolean) {
        if (unfinished != null) intent = playing
    }

    suspend fun rebuild() {
        val old = host.activePlayer() ?: return
        isRunning = true
        try {
            // After a failed attempt, a player still holding the queue is the truth,
            // edits included; the earlier snapshot covers one released or half built.
            val earlier = unfinished
            val readable = host.isReadable(old) && old !== halfBuilt
            val snapshot = if (earlier != null && !readable) {
                earlier
            } else {
                val captured = host.capture(old)
                // The first attempt paused the player itself.
                if (earlier != null) captured.copy(playWhenReady = earlier.playWhenReady) else captured
            }
            if (earlier == null) intent = null
            unfinished = snapshot

            host.detach(old)
            val direct = host.leavingDirect()
            if (direct) {
                host.releaseOld()
                host.awaitNormalOutput()
            }
            val player = host.build(afterDirect = direct)
            halfBuilt = player
            host.restore(player, snapshot)
            if (!direct) host.releaseOld()
            host.applyRoute()
            host.start(player, intent ?: snapshot.playWhenReady)
            unfinished = null
            intent = null
            halfBuilt = null
        } finally {
            isRunning = false
        }
    }
}
