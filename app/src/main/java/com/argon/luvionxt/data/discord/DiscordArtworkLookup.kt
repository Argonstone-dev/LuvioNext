package com.argon.luvionxt.data.discord

import com.argon.luvionxt.data.ArtworkSearchRepository
import com.argon.luvionxt.data.Http
import com.argon.luvionxt.data.YtMusicRepository
import com.argon.luvionxt.data.model.BrowseType
import com.argon.luvionxt.data.model.SearchFilter
import com.argon.luvionxt.data.model.SearchResult
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.model.artworkAt
import com.argon.luvionxt.data.settings.AppMode
import com.argon.luvionxt.data.settings.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Online catalog used to look up HTTPS album covers for local, SMB, WebDAV,
 * or downloaded tracks whose artwork URI Discord cannot fetch directly.
 */
enum class DiscordArtworkSource(val value: String) {
    AUTO("auto"),
    APPLE_MUSIC("apple_music"),
    DEEZER("deezer"),
    YOUTUBE_MUSIC("youtube_music"),
    OFF("off"),
    ;

    companion object {
        fun fromValue(value: String?): DiscordArtworkSource =
            entries.firstOrNull { it.value == value } ?: AUTO
    }
}

/**
 * Resolves HTTPS album cover URLs for tracks without an HTTP artwork URI so
 * Discord's `external-assets` endpoint can display the album cover on the
 * Rich Presence card.
 */
object DiscordArtworkLookup {

    private const val SOURCE_TIMEOUT_MS = 4_000L
    private const val TRANSIENT_BACKOFF_MS = 45_000L
    private const val ART_SIZE_PX = 500
    private const val MAX_RESPONSE_BYTES = 256L * 1024L
    private const val MAX_CACHE_ENTRIES = 128
    private const val MAX_BACKOFF_ENTRIES = 64
    private const val MISS_SENTINEL = ""
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    private val GENERIC_ALBUMS = setOf(
        "unknown",
        "unknown album",
        "<unknown>",
        "null",
        "downloads",
        "download",
        "music",
        "audio",
        "local",
        "single",
        "singles",
    )

    private val GENERIC_ARTISTS = setOf(
        "unknown",
        "unknown artist",
        "<unknown>",
        "various artists",
        "various",
        "null",
    )

    private val FEATURED_REGEX = Regex(
        """\s*(?:[\(\[](?:feat\.?|ft\.?|featuring)\b[^\)\]]*[\)\]]|\b(?:feat\.?|ft\.?|featuring)\b.*$)""",
        RegexOption.IGNORE_CASE,
    )
    private val EDITION_REGEX = Regex(
        """\s*[\(\[](?:deluxe|remaster(?:ed)?|expanded|special|anniversary|bonus|explicit|clean|standard|live|mono|stereo|single|ep|version|\d{4}\s*remaster)[^\)\]]*[\)\]]""",
        RegexOption.IGNORE_CASE,
    )
    private val MULTI_ARTIST_SPLIT = Regex("""\s*;\s*""")
    private val NON_ALNUM_REGEX = Regex("""[^\p{L}\p{N}\s]+""")
    private val WHITESPACE_REGEX = Regex("""\s+""")

    private sealed class Outcome {
        data class Hit(val url: String) : Outcome()
        data object Miss : Outcome()
        data object TransientError : Outcome()
    }

    private val cacheLock = Any()
    private val cache = object : LinkedHashMap<String, String>(MAX_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }
    private val transientBackoffUntil = object : LinkedHashMap<String, Long>(MAX_BACKOFF_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean =
            size > MAX_BACKOFF_ENTRIES
    }

    fun trimMemory() {
        synchronized(cacheLock) {
            cache.clear()
            transientBackoffUntil.clear()
        }
    }

    /** Called when connectivity changes so previously rate-limited/timed-out keys can retry. */
    fun clearTransientBackoff() {
        synchronized(cacheLock) { transientBackoffUntil.clear() }
    }

    /**
     * Resolves an HTTPS album artwork URL for [song] from [source], or null
     * when disabled, offline, or no confident catalog match is found.
     */
    suspend fun resolve(song: Song, source: DiscordArtworkSource): String? {
        if (source == DiscordArtworkSource.OFF) return null
        if (AppSettings.meteredConnection.value == null) return null

        val artist = cleanArtist(song.artist)
        val album = cleanAlbum(song.albumName)
        val title = cleanTitle(song.title)
        if (artist.isBlank() && album.isBlank() && title.isBlank()) return null

        val localOnly = AppSettings.appMode.value == AppMode.LOCAL_ONLY
        val nowMs = System.currentTimeMillis()
        val key = cacheKey(source, artist, album, title, localOnly)
        synchronized(cacheLock) {
            cache[key]?.let { cached -> return cached.ifEmpty { null } }
            val backoffUntil = transientBackoffUntil[key]
            if (backoffUntil != null && nowMs < backoffUntil) return null
        }

        val order = when (source) {
            DiscordArtworkSource.AUTO -> if (localOnly) {
                listOf(DiscordArtworkSource.APPLE_MUSIC, DiscordArtworkSource.DEEZER)
            } else {
                listOf(
                    DiscordArtworkSource.APPLE_MUSIC,
                    DiscordArtworkSource.DEEZER,
                    DiscordArtworkSource.YOUTUBE_MUSIC,
                )
            }
            else -> listOf(source)
        }

        var hadTransientError = false
        val useAlbum = album.isNotBlank()
        val query = buildQuery(artist, album, title)
        for (provider in order) {
            val outcome = withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                withContext(Dispatchers.IO) {
                    when (provider) {
                        DiscordArtworkSource.APPLE_MUSIC ->
                            lookupItunes(query, useAlbum, artist, album, title)
                        DiscordArtworkSource.DEEZER ->
                            lookupDeezer(query, useAlbum, artist, album, title)
                        DiscordArtworkSource.YOUTUBE_MUSIC ->
                            lookupYouTubeMusic(query, useAlbum, artist, album, title)
                        else -> Outcome.Miss
                    }
                }
            } ?: Outcome.TransientError

            when (outcome) {
                is Outcome.Hit -> {
                    if (isSafeHttpsUrl(outcome.url)) {
                        synchronized(cacheLock) { cache[key] = outcome.url }
                        return outcome.url
                    }
                }
                Outcome.TransientError -> hadTransientError = true
                Outcome.Miss -> Unit
            }
        }

        // Downloaded YouTube tracks with local file:// covers can always fall back
        // to YouTube's standard thumbnail when YouTube Music or Auto is selected.
        if (DiscordRPC.isYouTubeVideoId(song.videoId) &&
            (source == DiscordArtworkSource.AUTO || source == DiscordArtworkSource.YOUTUBE_MUSIC)
        ) {
            val ytFallback = "https://i.ytimg.com/vi/${song.videoId}/hqdefault.jpg"
            if (!hadTransientError) {
                synchronized(cacheLock) { cache[key] = ytFallback }
            }
            return ytFallback
        }

        // Never permanently cache timeouts or network/IO errors: apply a short
        // backoff to avoid hammering catalogs on seek/pause, cleared on reconnect.
        synchronized(cacheLock) {
            if (hadTransientError) {
                transientBackoffUntil[key] = System.currentTimeMillis() + TRANSIENT_BACKOFF_MS
            } else {
                transientBackoffUntil.remove(key)
                cache[key] = MISS_SENTINEL
            }
        }
        return null
    }

    private suspend fun lookupItunes(
        query: String,
        albumMode: Boolean,
        targetArtist: String,
        targetAlbum: String,
        targetTitle: String,
    ): Outcome {
        val entity = if (albumMode) "album" else "song"
        val encoded = URLEncoder.encode(query, "UTF-8")
        val body = httpGetText("https://itunes.apple.com/search?term=$encoded&entity=$entity&limit=6")
            ?: return Outcome.TransientError
        val arr = runCatching { JSONObject(body).optJSONArray("results") }.getOrNull()
            ?: return Outcome.TransientError
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val candArtist = obj.optString("artistName")
            val candAlbum = obj.optString("collectionName")
            val candTrack = obj.optString("trackName")
            if (!matchesCandidate(candArtist, candAlbum, candTrack, targetArtist, targetAlbum, targetTitle)) {
                continue
            }
            val rawUrl = obj.optString("artworkUrl100").takeIf { it.isNotBlank() }
                ?: obj.optString("artworkUrl60").takeIf { it.isNotBlank() }
                ?: continue
            val upgraded = ArtworkSearchRepository.upgradeItunesUrl(rawUrl, ART_SIZE_PX)
            if (isSafeHttpsUrl(upgraded)) return Outcome.Hit(upgraded)
        }
        return Outcome.Miss
    }

    private suspend fun lookupDeezer(
        query: String,
        albumMode: Boolean,
        targetArtist: String,
        targetAlbum: String,
        targetTitle: String,
    ): Outcome {
        val endpoint = if (albumMode) "album" else "track"
        val encoded = URLEncoder.encode(query, "UTF-8")
        val body = httpGetText("https://api.deezer.com/search/$endpoint?q=$encoded&limit=6")
            ?: return Outcome.TransientError
        val arr = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull()
            ?: return Outcome.TransientError
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val albumObj = if (albumMode) obj else obj.optJSONObject("album")
            val candArtist = obj.optJSONObject("artist")?.optString("name").orEmpty()
            val candAlbum = if (albumMode) obj.optString("title") else albumObj?.optString("title").orEmpty()
            val candTrack = if (albumMode) "" else obj.optString("title")
            if (!matchesCandidate(candArtist, candAlbum, candTrack, targetArtist, targetAlbum, targetTitle)) {
                continue
            }
            val url = albumObj?.optString("cover_big")?.takeIf { it.isNotBlank() }
                ?: albumObj?.optString("cover_xl")?.takeIf { it.isNotBlank() }
                ?: albumObj?.optString("cover_medium")?.takeIf { it.isNotBlank() }
                ?: continue
            if (isSafeHttpsUrl(url)) return Outcome.Hit(url)
        }
        return Outcome.Miss
    }

    private suspend fun lookupYouTubeMusic(
        query: String,
        albumMode: Boolean,
        targetArtist: String,
        targetAlbum: String,
        targetTitle: String,
    ): Outcome {
        val filter = if (albumMode) SearchFilter.ALBUMS else SearchFilter.SONGS
        val results = YtMusicRepository.search(query, filter).getOrElse { return Outcome.TransientError }
        for (result in results) {
            when (result) {
                is SearchResult.Browse -> {
                    val item = result.item
                    if (item.type != BrowseType.ALBUM) continue
                    if (!matchesCandidate(item.subtitle, item.title, "", targetArtist, targetAlbum, targetTitle)) {
                        continue
                    }
                    val url = item.thumbnailUrl?.artworkAt(ART_SIZE_PX) ?: continue
                    if (isSafeHttpsUrl(url)) return Outcome.Hit(url)
                }
                is SearchResult.Track -> {
                    val s = result.song
                    if (!matchesCandidate(s.artist, s.albumName.orEmpty(), s.title, targetArtist, targetAlbum, targetTitle)) {
                        continue
                    }
                    val url = s.thumbnailUrl?.artworkAt(ART_SIZE_PX) ?: continue
                    if (isSafeHttpsUrl(url)) return Outcome.Hit(url)
                }
                is SearchResult.TopTrack -> {
                    val s = result.song
                    if (!matchesCandidate(s.artist, s.albumName.orEmpty(), s.title, targetArtist, targetAlbum, targetTitle)) {
                        continue
                    }
                    val url = s.thumbnailUrl?.artworkAt(ART_SIZE_PX) ?: continue
                    if (isSafeHttpsUrl(url)) return Outcome.Hit(url)
                }
                else -> Unit
            }
        }
        return Outcome.Miss
    }

    private suspend fun httpGetText(url: String): String? = suspendCancellableCoroutine { cont ->
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        val call = Http.client.newCall(request)
        call.timeout().timeout(SOURCE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resume(null)
            }

            override fun onResponse(call: Call, response: Response) {
                val text = runCatching {
                    response.use { res ->
                        if (!res.isSuccessful) return@use null
                        val body = res.body ?: return@use null
                        if (body.contentLength() > MAX_RESPONSE_BYTES) return@use null
                        val source = body.source()
                        if (source.request(MAX_RESPONSE_BYTES + 1L)) null else source.readUtf8()
                    }
                }.getOrNull()
                if (cont.isActive) cont.resume(text)
            }
        })
    }

    internal fun cleanArtist(raw: String?): String {
        val stripped = raw.orEmpty()
            .replace(FEATURED_REGEX, "")
            .trim()
        if (stripped.lowercase(Locale.ROOT) in GENERIC_ARTISTS) return ""
        val first = MULTI_ARTIST_SPLIT.split(stripped).firstOrNull()?.trim().orEmpty()
        return if (first.lowercase(Locale.ROOT) in GENERIC_ARTISTS) "" else first
    }

    internal fun cleanAlbum(raw: String?): String {
        val stripped = raw.orEmpty()
            .replace(EDITION_REGEX, "")
            .trim()
        return if (stripped.lowercase(Locale.ROOT) in GENERIC_ALBUMS) "" else stripped
    }

    internal fun cleanTitle(raw: String?): String = raw.orEmpty()
        .replace(FEATURED_REGEX, "")
        .replace(EDITION_REGEX, "")
        .trim()

    internal fun buildQuery(artist: String, album: String, title: String): String {
        val primary = album.ifBlank { title }
        return listOf(artist, primary).filter { it.isNotBlank() }.joinToString(" ")
    }

    internal fun cacheKey(
        source: DiscordArtworkSource,
        artist: String,
        album: String,
        title: String,
        localOnly: Boolean = false,
    ): String {
        val scope = if (source == DiscordArtworkSource.AUTO && localOnly) "auto_local" else source.value
        return "$scope|${normalize(artist)}|${normalize(album.ifBlank { title })}"
    }

    internal fun isSafeHttpsUrl(url: String?): Boolean =
        !url.isNullOrBlank() &&
            url.startsWith("https://") &&
            '"' !in url &&
            '\\' !in url &&
            '\n' !in url &&
            '\r' !in url

    internal fun matchesCandidate(
        candArtist: String,
        candAlbum: String,
        candTrack: String,
        targetArtist: String,
        targetAlbum: String,
        targetTitle: String,
    ): Boolean {
        if (targetArtist.isBlank()) {
            // Without an artist, only accept an exact non-trivial album match so we
            // don't attach another artist's cover for generic titles like "Greatest Hits".
            val normAlbum = normalize(targetAlbum)
            if (normAlbum.length < 4) return false
            return normalize(candAlbum.replace(EDITION_REGEX, "")) == normAlbum
        }
        if (!fuzzyMatch(candArtist, targetArtist)) {
            return false
        }
        return when {
            targetAlbum.isNotBlank() ->
                fuzzyMatch(candAlbum, targetAlbum) || fuzzyMatch(candTrack, targetAlbum)
            targetTitle.isNotBlank() ->
                fuzzyMatch(candTrack, targetTitle) || fuzzyMatch(candAlbum, targetTitle)
            else -> false
        }
    }

    private fun fuzzyMatch(candidate: String, target: String): Boolean {
        val normCand = normalize(candidate.replace(EDITION_REGEX, "").replace(FEATURED_REGEX, ""))
        val normTarget = normalize(target)
        if (normCand.isBlank() || normTarget.isBlank()) return false
        if (normCand == normTarget) return true
        // Very short names (1-2 chars like "Up" or "19") must match exactly.
        if (normTarget.length < 3 || normCand.length < 3) return false
        if (containsWholePhrase(normCand, normTarget) ||
            (normCand.length * 4 >= normTarget.length * 3 && containsWholePhrase(normTarget, normCand))
        ) {
            return true
        }
        val targetTokens = normTarget.split(' ').filter { it.length >= 2 }.toSet()
        if (targetTokens.isEmpty()) return false
        val candTokens = normCand.split(' ').filter { it.length >= 2 }.toSet()
        val overlap = targetTokens.count { it in candTokens }
        return if (targetTokens.size <= 2) {
            overlap == targetTokens.size
        } else {
            overlap * 4 >= targetTokens.size * 3
        }
    }

    private fun containsWholePhrase(haystack: String, needle: String): Boolean =
        " $haystack ".contains(" $needle ")

    private fun normalize(raw: String): String = raw
        .lowercase(Locale.ROOT)
        .replace(NON_ALNUM_REGEX, " ")
        .replace(WHITESPACE_REGEX, " ")
        .trim()

    internal fun putCacheForTest(key: String, value: String) {
        synchronized(cacheLock) { cache[key] = value }
    }

    internal fun getCacheForTest(key: String): String? =
        synchronized(cacheLock) { cache[key] }

    internal fun setBackoffForTest(key: String, untilMs: Long) {
        synchronized(cacheLock) { transientBackoffUntil[key] = untilMs }
    }

    internal fun hasBackoffForTest(key: String): Boolean =
        synchronized(cacheLock) { transientBackoffUntil.containsKey(key) }
}
