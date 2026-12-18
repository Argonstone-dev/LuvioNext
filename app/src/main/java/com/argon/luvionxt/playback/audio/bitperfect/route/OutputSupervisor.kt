package com.argon.luvionxt.playback.audio.bitperfect.route

import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectDriver
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectTransportException
import com.argon.luvionxt.playback.audio.bitperfect.FailureKind
import com.argon.luvionxt.playback.audio.bitperfect.usb.UsbDirectTransport

/**
 * The recovery ladder for one sink: walks a [RoutePlan], remembers what failed,
 * and never tries a failed candidate twice within a stream, even after its
 * [RouteMemory] entry has expired. The proof that a candidate works is the
 * transport's own progress watchdog; its verdict arrives at [recordFailure].
 */
internal class OutputSupervisor(private val memory: RouteMemory) {
    private val failed = HashSet<RouteCandidate>()
    private var plan: RoutePlan? = null
    private var current: RouteCandidate? = null
    private var routeLosses = 0

    /** Direct USB candidates given their one more try in this stream. */
    private val retried = HashSet<RouteCandidate>()

    /**
     * Set when the next open tries Direct USB again on the same DAC: it needs
     * only a short settle, not Android taking the DAC back. Cleared once that
     * open has an answer.
     */
    @Volatile var retrying = false
        private set

    /** The highest-priority output that was passed over, if any. */
    @Volatile var note: RouteSkip? = null
        private set

    @Synchronized
    fun newStream() {
        failed.clear()
        retried.clear()
        retrying = false
        routeLosses = 0
        plan = null
        current = null
        note = null
        memory.newStream()
    }

    /**
     * Direct USB that failed while playing gets one fresh claim before the
     * ladder moves on: a DAC that missed one format change usually takes the
     * next. A rate the DAC turned down is never tried again.
     */
    private fun takeRetry(candidate: RouteCandidate, kind: FailureKind) =
        candidate.driver == BitPerfectDriver.USB_DIRECT && kind != FailureKind.FORMAT_REJECTED &&
            retried.add(candidate)

    /** A Direct USB candidate failing again after its retry is held back as a stall, not a passing fault. */
    private fun recorded(candidate: RouteCandidate, kind: FailureKind) =
        if (candidate.driver == BitPerfectDriver.USB_DIRECT && candidate in retried &&
            kind != FailureKind.FORMAT_REJECTED
        ) {
            FailureKind.TIMEOUT
        } else {
            kind
        }

    /**
     * Opens the first candidate that will, or throws the first reason none did.
     * A failure that took the DAC ends the call at once: it is thrown still
     * marked [BitPerfectTransportException.awaitsHandback] when candidates
     * remain, for the caller to ask again once Android has the DAC back.
     */
    fun <T> open(plan: RoutePlan, factory: (RouteCandidate) -> T): T {
        synchronized(this) {
            this.plan = plan
            current = null
        }
        val passedOver = mutableListOf<RouteSkip>()
        var firstError: BitPerfectTransportException? = null
        for (step in plan.steps) {
            when (step) {
                is RouteStep.Skip -> passedOver += step.skip
                is RouteStep.Try -> {
                    val candidate = step.candidate
                    val alreadyFailed = synchronized(this) {
                        if (candidate in failed) {
                            skipOf(candidate, memory.blocked(candidate) ?: SkipReason.FAILED)
                        } else {
                            null
                        }
                    }
                    if (alreadyFailed != null) {
                        passedOver += alreadyFailed
                        continue
                    }
                    try {
                        val opened = factory(candidate)
                        synchronized(this) {
                            memory.forget(candidate)
                            retrying = false
                            current = candidate
                            note = passedOver.firstOrNull { !it.isAnsweredBy(candidate) }
                        }
                        return opened
                    } catch (error: BitPerfectTransportException) {
                        val rethrow = synchronized(this) {
                            if (error.retrySame) {
                                // A parked DAC that could not move is claimed afresh: that is its retry.
                                if (error.message == UsbDirectTransport.RETUNE_FAILED &&
                                    candidate.driver == BitPerfectDriver.USB_DIRECT && retried.add(candidate)
                                ) {
                                    retrying = true
                                }
                                error
                            } else {
                                retrying = false
                                val kind = recorded(candidate, error.kind)
                                failed += candidate
                                memory.record(candidate, kind)
                                passedOver += skipOf(candidate, RouteMemory.reasonFor(kind))
                                if (error.awaitsHandback) {
                                    note = passedOver.first()
                                    if (hasRemaining(plan)) {
                                        error
                                    } else {
                                        BitPerfectTransportException(error.message.orEmpty(), error, error.kind)
                                    }
                                } else {
                                    firstError = firstError ?: error
                                    null
                                }
                            }
                        }
                        if (rethrow != null) throw rethrow
                    }
                }
            }
        }
        synchronized(this) {
            note = passedOver.firstOrNull()
        }
        throw firstError ?: BitPerfectTransportException("format", kind = FailureKind.FORMAT_REJECTED)
    }

    /**
     * Condemns the open candidate, or with [mayRetry] lets Direct USB try once
     * more first ([retrying]). True when the plan still holds another to try.
     */
    @Synchronized
    fun recordFailure(kind: FailureKind, mayRetry: Boolean = false): Boolean {
        val candidate = current ?: return false
        current = null
        if (kind == FailureKind.ROUTE_CHANGED && routeLosses < MAX_ROUTE_LOSSES) {
            // The output went away (a DAC re-enumerating); it did not misbehave, so
            // it is neither condemned for this stream nor blocked for 30 seconds.
            routeLosses++
            return true
        }
        if (mayRetry && takeRetry(candidate, kind)) {
            retrying = true
            return true
        }
        val recordedKind = recorded(candidate, kind)
        failed += candidate
        memory.record(candidate, recordedKind)
        note = note ?: skipOf(candidate, RouteMemory.reasonFor(recordedKind))
        return plan?.let(::hasRemaining) == true
    }

    private companion object {
        /** Route losses forgiven per stream; a route that keeps vanishing is a fault. */
        const val MAX_ROUTE_LOSSES = 2
    }

    private fun hasRemaining(plan: RoutePlan) =
        plan.candidates.any { it !in failed && memory.blocked(it, plan.ignoredTransient) == null }

    private fun RouteSkip.isAnsweredBy(candidate: RouteCandidate) =
        candidate.convert && driver == candidate.driver && reason == SkipReason.UNSUPPORTED

    private fun skipOf(candidate: RouteCandidate, reason: SkipReason) = RouteSkip(
        candidate.driver, reason, candidate.bits.takeIf { candidate.driver == BitPerfectDriver.DIRECT_PCM },
    )
}
