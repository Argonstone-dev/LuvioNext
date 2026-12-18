package com.argon.luvionxt.playback

import kotlin.math.abs

/**
 * The lead for the next start of the standby, in media ms. A positive drift
 * (active minus standby) means it started late, so it starts earlier.
 *
 * The first correction is damped, because one millisecond of lead has been seen
 * to move the drift by about two and a half. From the second, the two points
 * measured so far give the slope, which is used when it points the expected way.
 */
internal fun nextStartLead(
    lead: Long,
    drift: Long,
    previous: Pair<Long, Long>?,
    minLead: Long,
    maxLead: Long,
    maxStep: Long,
): Long {
    var step = drift * 0.4
    if (previous != null) {
        val (previousLead, previousDrift) = previous
        val leadChange = lead - previousLead
        if (leadChange != 0L) {
            val slope = (drift - previousDrift).toDouble() / leadChange
            if (slope in -6.0..-0.3) step = -drift / slope
        }
    }
    val bounded = step.coerceIn(-maxStep.toDouble(), maxStep.toDouble()).toLong()
    return (lead + bounded).coerceIn(minLead, maxLead)
}

internal class SeamlessUpgradeAlignment {
    private val driftSamples = ArrayDeque<Pair<Long, Long>>()

    // Average across several position updates from each player.
    fun measureDrift(nowMs: Long, rawDriftMs: Long): Long? {
        while (driftSamples.isNotEmpty() && nowMs - driftSamples.first().first > 300L) {
            driftSamples.removeFirst()
        }
        driftSamples.addLast(nowMs to rawDriftMs)
        if (nowMs - driftSamples.first().first < 250L) return null
        return driftSamples.sumOf { it.second } / driftSamples.size
    }

    private var alignedSinceMs: Long? = null
    private var initialPositionMs = 0L
    private var driftSinceMs = 0L
    private var driftDirection = 0

    fun sample(nowMs: Long, positionMs: Long, driftMs: Long, ready: Boolean): Boolean {
        if (!ready) {
            reset()
            return false
        }
        if (abs(driftMs) > alignmentToleranceMs) {
            alignedSinceMs = null
            val direction = driftMs.compareTo(0L)
            if (direction != driftDirection) {
                driftDirection = direction
                driftSinceMs = nowMs
            }
            return false
        }
        driftDirection = 0
        val since = alignedSinceMs
        if (since == null) {
            alignedSinceMs = nowMs
            initialPositionMs = positionMs
            return false
        }
        return nowMs - since >= 350L && positionMs > initialPositionMs
    }

    private var previousSeekLeadMs: Long? = null

    fun correctionTarget(nowMs: Long, activePositionMs: Long, measuredDriftMs: Long): Long? {
        if (driftDirection == 0 || nowMs - driftSinceMs < 350L) return null
        // The first seek establishes how far the active player moves while
        // standby recovers. On later seeks, correct the measured residual.
        val lead = previousSeekLeadMs?.let { (it + measuredDriftMs).coerceIn(0L, 400L) } ?: 0L
        previousSeekLeadMs = lead
        return activePositionMs + lead
    }

    private val alignmentToleranceMs = 55L

    fun reset() {
        driftSamples.clear()
        clearDecision()
    }

    fun clearDecision() {
        driftDirection = 0
        alignedSinceMs = null
    }
}
