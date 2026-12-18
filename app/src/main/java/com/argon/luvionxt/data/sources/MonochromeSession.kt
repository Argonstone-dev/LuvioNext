package com.argon.luvionxt.data.sources

import android.content.Context
import android.content.SharedPreferences
import com.argon.luvionxt.BuildConfig
import com.argon.luvionxt.auth.EncryptedPrefs
import com.argon.luvionxt.data.Http
import com.argon.luvionxt.data.TrackLog
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

private const val TAG = "LuvioNext"

/**
 * The session Monochrome's API asks for before it will search or play.
 *
 * Monochrome's own site passes a short Cloudflare Turnstile check, trades the
 * token for a session at its conductor, and adds that session as `s` to every
 * call. This does the same: [MonochromeCheck] runs the check in a WebView —
 * out of sight when Cloudflare passes it on its own, a small card when it
 * wants a tap — and the token is traded at [SESSION_URL].
 *
 * One check serves every song that asks at once. A check that doesn't pass
 * rests longer each time ([REST_MS]), so a phone nobody is looking at doesn't
 * open a browser for every track. The session is kept across restarts and
 * renewed [RENEW_AHEAD_S] before it ends, so a song never starts on one about
 * to run out.
 */
object MonochromeSession {

    const val CHECK_URL = "https://monochrome.st/challenge"
    const val TURNSTILE_FIELD = "cf-turnstile-response"
    const val SESSION_URL = "https://conductor.monochrome.st/session"

    /** The hosts Monochrome's own site adds the session to. */
    val SESSION_HOSTS = setOf(
        "conductor.monochrome.st",
        "apiv2.monochrome.st",
        "apiv2n2.monochrome.st",
        "search-api.monochrome.st",
        "tracks.monochrome.st",
        "senl.monochrome.st",
    )

    /** Monochrome asks each app to say who it is, under its own name and version. */
    val USER_AGENT: String get() = "LuvioNext/v${BuildConfig.VERSION_NAME}"

    /** The part added to a WebView's own user agent. */
    val WEBVIEW_TOKEN: String get() = "LuvioNext/${BuildConfig.VERSION_NAME}"

    private const val RENEW_AHEAD_S = 30L * 60
    private const val NO_SESSION_S = 40L * 60
    private const val DEFAULT_WAIT_MS = 8_000L
    private val REST_MS = longArrayOf(0L, 60_000L, 5 * 60_000L, 15 * 60_000L)

    private const val KEY_VALUE = "session"
    private const val KEY_EXPIRES = "session_expires"

    private class Held(val value: String, val expiresAt: Long)

    @Volatile private var held: Held? = null
    @Volatile private var appContext: Context? = null
    private var prefs: SharedPreferences? = null

    private val lock = Any()
    private var checking: CompletableFuture<Held?>? = null
    private var failedChecks = 0
    private var lastFailedAt = 0L

    private val json = Json { ignoreUnknownKeys = true }

    fun init(context: Context) {
        appContext = context.applicationContext
        val p = EncryptedPrefs.open(context, "luvionxt_monochrome", "luvionxt_monochrome_plain")
        prefs = p
        val value = p.getString(KEY_VALUE, null)
        val expires = p.getLong(KEY_EXPIRES, 0L)
        if (value != null && expires > 0L) held = Held(value, expires)
    }

    /** Whether calls to [host] carry a session. Servers added from other sites don't. */
    fun needed(host: String): Boolean = host in SESSION_HOSTS

    /**
     * The session to add as `s`: blank when Monochrome says none is needed for
     * now, null when the check hasn't passed (yet). Blocks up to [waitMs] for a
     * check that has to run; never call it on the main thread.
     */
    fun acquire(waitMs: Long = DEFAULT_WAIT_MS): String? {
        val live = held?.takeIf { it.expiresAt > nowS() }
        if (live != null && live.expiresAt - RENEW_AHEAD_S > nowS()) return live.value
        val running = startCheck()
        // One about to end is still good for this song; the renewal runs alongside.
        if (live != null) return live.value
        return runCatching { running?.get(waitMs, TimeUnit.MILLISECONDS) }.getOrNull()?.value
    }

    /** Drops [value] after Monochrome refused it, so the next call runs a new check. */
    fun invalidate(value: String?) {
        if (held?.value != value) return
        held = null
        prefs?.edit()?.remove(KEY_VALUE)?.remove(KEY_EXPIRES)?.apply()
    }

    private fun startCheck(): CompletableFuture<Held?>? = synchronized(lock) {
        checking?.let { return it }
        val rest = REST_MS[failedChecks.coerceAtMost(REST_MS.lastIndex)]
        if (System.currentTimeMillis() - lastFailedAt < rest) return null
        val future = CompletableFuture<Held?>()
        checking = future
        thread(name = "MonochromeCheck", isDaemon = true) {
            val fresh = runCatching { newSession() }.getOrNull()
            synchronized(lock) {
                checking = null
                if (fresh != null) {
                    failedChecks = 0
                } else {
                    failedChecks++
                    lastFailedAt = System.currentTimeMillis()
                }
            }
            future.complete(fresh)
        }
        future
    }

    private fun newSession(): Held? {
        val context = appContext ?: return null
        val token = MonochromeCheck.run(context) ?: return null
        val body = buildJsonObject { put("token", token) }.toString()
            .toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url(SESSION_URL)
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .post(body)
            .build()
        Http.transportClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                TrackLog.w(TAG, "Monochrome turned the quick check down (${response.code})")
                return null
            }
            val root = runCatching { json.parseToJsonElement(response.body.string()) as? JsonObject }
                .getOrNull() ?: return null
            val value = (root["session"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val now = nowS()
            // Like Monochrome's own site: no session back means none is needed for a while.
            val expiresAt = (root["expires"] as? JsonPrimitive)?.longOrNull
                ?.takeIf { value.isNotEmpty() && it > now } ?: (now + NO_SESSION_S)
            val fresh = Held(value, expiresAt)
            held = fresh
            prefs?.edit()?.putString(KEY_VALUE, value)?.putLong(KEY_EXPIRES, expiresAt)?.apply()
            TrackLog.d(TAG, "Monochrome quick check passed")
            return fresh
        }
    }

    private fun nowS(): Long = System.currentTimeMillis() / 1000
}
