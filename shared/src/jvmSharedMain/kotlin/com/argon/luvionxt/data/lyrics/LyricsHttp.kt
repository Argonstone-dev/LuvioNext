package com.argon.luvionxt.data.lyrics

import com.argon.luvionxt.data.Http
import kotlinx.serialization.json.Json
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import java.util.concurrent.TimeUnit

/**
 * Shared plumbing for the lyric providers.
 *
 * They are all raced against each other by [LyricsRepository], so a provider
 * that hangs holds up the whole lookup. [LYRICS_TIMEOUT_SECONDS] is deliberately
 * far shorter than [Http]'s stream-oriented timeouts: a lyric that arrives
 * after the second chorus is of no use to anyone, and the fallbacks behind it
 * are the better answer.
 */
private const val LYRICS_TIMEOUT_SECONDS = 6L

internal const val LYRICS_AGENT = "BitChord (https://github.com/bitchord)"

val lyricsJson = Json { ignoreUnknownKeys = true; isLenient = true }

private val client by lazy {
    // Derived from the shared client, so the connection pool and DNS stay
    // common — only the deadline differs.
    Http.client.newBuilder()
        .callTimeout(LYRICS_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .connectTimeout(3, TimeUnit.SECONDS)
        .build()
}

private val extendedClient by lazy {
    client.newBuilder().callTimeout(8, TimeUnit.SECONDS).build()
}

/** Body of a successful GET, or null for any failure at all. */
internal fun lyricsGet(url: String, extended: Boolean = false): String? =
    lyricsExchange(url, if (extended) extendedClient else client)

internal fun lyricsPost(url: String, json: String, bearer: String? = null): String? =
    lyricsExchange(url, client, json, bearer)

private fun lyricsExchange(
    url: String,
    transport: okhttp3.OkHttpClient,
    json: String? = null,
    bearer: String? = null,
): String? = runCatching {
    val request = Request.Builder().url(url)
        .header("User-Agent", LYRICS_AGENT)
        .header("Accept", "application/json")
        .apply {
            if (json != null) post(json.toRequestBody("application/json".toMediaTypeOrNull()))
            if (bearer != null) header("Authorization", "Bearer $bearer")
        }.build()
    transport.newCall(request).execute().use { response ->
        if (response.isSuccessful) response.body?.string() else null
    }
}.getOrNull()
