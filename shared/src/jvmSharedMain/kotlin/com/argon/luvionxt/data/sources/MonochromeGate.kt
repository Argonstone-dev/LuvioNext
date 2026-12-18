package com.argon.luvionxt.data.sources

import com.argon.luvionxt.data.MonotonicClock
import com.argon.luvionxt.data.TrackLog
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.util.concurrent.ConcurrentHashMap

/**
 * A circuit breaker for Monochrome's audio endpoints, shared by every part of
 * the app that talks to them.
 *
 * Once Monochrome answers 429 to a play or file request, nobody asks again
 * until it has had time to recover; whatever wanted the file falls back to the
 * next source at once. It sits in [Http.client][com.argon.luvionxt.data.Http]
 * as an interceptor so the probe, the player and read-ahead all see the same
 * answer, and none of them needs to know it exists.
 *
 *  - **Closed**: requests go through.
 *  - **Open**, for a window after a 429: requests are answered here with a 429
 *    of our own, marked [SYNTHETIC_HEADER]; nothing reaches the network. The
 *    window is the server's `Retry-After` when it sends one, else it doubles
 *    from [BASE_WINDOW_MS] up to [MAX_WINDOW_MS].
 *  - **Half-open**, once the window has passed: exactly one request goes
 *    through as a trial. A success closes the circuit, a 429 reopens it.
 *
 * A 429 that arrives while the circuit is already open is a straggler from
 * before it opened, and does not lengthen the window.
 */
class MonochromeGate(
    private val now: () -> Long = { MonotonicClock.nowMs() },
) : Interceptor {

    private val hosts: MutableSet<String> = ConcurrentHashMap.newKeySet<String>().apply {
        add(DEFAULT_HOST)
        add(LEGACY_HOST)
    }

    private var openUntilMs = 0L
    private var trips = 0
    private var trialInFlight = false

    @Volatile
    private var lastRefusedAtMs = 0L

    /** Gates [host] too: a Monochrome instance at another address, or a test server. */
    fun watch(host: String) {
        hosts += host
    }

    fun watches(host: String): Boolean = host in hosts

    /** Whether [url] is one of the audio requests this gates. Search is limited apart. */
    fun gates(url: HttpUrl): Boolean =
        url.host in hosts && GATED_PREFIXES.any { url.encodedPath.startsWith(it) }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!gates(request.url)) return chain.proceed(request)
        val trial = when (admit()) {
            Admission.REFUSED -> return refusal(chain)
            Admission.TRIAL -> true
            Admission.OPEN_DOOR -> false
        }
        // Settled whatever happens, so a trial that ended on an unexpected
        // throwable can't leave the circuit answering 429 until the process dies.
        var code: Int? = null
        var retryAfterMs: Long? = null
        try {
            return chain.proceed(request).also {
                code = it.code
                retryAfterMs = it.header("Retry-After")?.trim()?.toLongOrNull()?.let { s -> s * 1000L }
            }
        } finally {
            settle(code, trial, retryAfterMs)
        }
    }

    private enum class Admission { OPEN_DOOR, TRIAL, REFUSED }

    private fun admit(): Admission = synchronized(this) {
        val at = now()
        when {
            at < openUntilMs -> Admission.REFUSED
            trips == 0 -> Admission.OPEN_DOOR
            trialInFlight -> Admission.REFUSED
            else -> {
                trialInFlight = true
                Admission.TRIAL
            }
        }.also { if (it == Admission.REFUSED) lastRefusedAtMs = at }
    }

    private fun settle(code: Int?, trial: Boolean, retryAfterMs: Long?) = synchronized(this) {
        if (trial) trialInFlight = false
        val at = now()
        when {
            code == 429 -> {
                lastRefusedAtMs = at
                if (at < openUntilMs) return@synchronized
                trips++
                val window = windowFor(trips, retryAfterMs)
                openUntilMs = at + window
                TrackLog.w(TAG, "Monochrome refused a request; leaving it alone for ${window / 1000}s (trip $trips)")
            }
            code != null && code in 200..299 && trial -> {
                trips = 0
                TrackLog.d(TAG, "Monochrome is answering again")
            }
        }
    }

    private fun refusal(chain: Interceptor.Chain): Response = Response.Builder()
        .request(chain.request())
        .protocol(Protocol.HTTP_1_1)
        .code(429)
        .message("Too Many Requests")
        .header(SYNTHETIC_HEADER, "1")
        .header("Retry-After", ((remainingMs() + 999) / 1000).coerceAtLeast(1).toString())
        .body("".toResponseBody())
        .build()

    /** How much longer the circuit stays open; zero once a trial may be made. */
    fun remainingMs(): Long = synchronized(this) { (openUntilMs - now()).coerceAtLeast(0L) }

    /** Whether a request made at or after [sinceMs] was refused, by the server or by this. */
    fun refusedSince(sinceMs: Long): Boolean = lastRefusedAtMs >= sinceMs

    /** Whether a lookup that can wait should leave Monochrome out right now. */
    fun isResting(): Boolean = synchronized(this) {
        now() < openUntilMs || (trips > 0 && trialInFlight)
    }

    /** Back to closed with no history. For tests. */
    fun reset() = synchronized(this) {
        openUntilMs = 0L
        trips = 0
        trialInFlight = false
        lastRefusedAtMs = 0L
    }

    companion object {
        /** The one every request goes through; installed in [Http.client][com.argon.luvionxt.data.Http]. */
        val shared = MonochromeGate()

        /** Monochrome's conductor (v2) API. */
        const val DEFAULT_HOST = "conductor.monochrome.st"

        /** The older track streamer, which still answers on some deployments. */
        const val LEGACY_HOST = "tracks.monochrome.st"

        /** Set on a refusal made here, so it can be told from the server's own. */
        const val SYNTHETIC_HEADER = "X-LuvioNext-Circuit"

        private val GATED_PREFIXES = listOf("/v2/play/", "/track/")

        /** Used when the server gives no Retry-After. */
        const val BASE_WINDOW_MS = 30_000L
        const val MAX_WINDOW_MS = 10 * 60_000L

        fun windowMs(trips: Int): Long =
            (BASE_WINDOW_MS shl (trips - 1).coerceIn(0, 8)).coerceAtMost(MAX_WINDOW_MS)

        /** The server's own Retry-After wins, within sane bounds. */
        fun windowFor(trips: Int, retryAfterMs: Long?): Long =
            retryAfterMs?.coerceIn(1_000L, MAX_WINDOW_MS) ?: windowMs(trips)

        private const val TAG = "LuvioNext"
    }
}
