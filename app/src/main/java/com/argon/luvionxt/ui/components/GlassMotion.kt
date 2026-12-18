/*
 * Navigation glass capture clock adapted from Auris by OreoMuncher45.
 * Original concept: Auris auris-2.3, GlassMotion.kt.
 * Copyright (C) 2026 BitChord / Auris contributors
 */
package com.argon.luvionxt.ui.components

/**
 * A monotonic, unobservable clock for a short-lived glass freeze.
 * Draw nodes poll this clock without triggering Compose recompositions.
 * The deadline prevents a canceled transition from freezing indefinitely.
 */
class GlassMotionClock(
    private val freezeWindowNs: Long = 500_000_000L,
    private val now: () -> Long = System::nanoTime,
) {
    @Volatile private var lastMotionAtNs: Long = Long.MIN_VALUE

    fun moved() {
        lastMotionAtNs = now()
    }

    fun settled() {
        lastMotionAtNs = Long.MIN_VALUE
    }

    fun frozen(): Boolean {
        val stamped = lastMotionAtNs
        val elapsed = now() - stamped
        return stamped != Long.MIN_VALUE && elapsed >= 0L && elapsed < freezeWindowNs
    }
}

/** Separate clocks prevent a finished navigation animation from thawing an ongoing scroll. */
object GlassMotion {
    val nav = GlassMotionClock()
    val scroll = GlassMotionClock()
}
