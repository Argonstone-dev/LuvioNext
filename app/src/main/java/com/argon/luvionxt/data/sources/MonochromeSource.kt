package com.argon.luvionxt.data.sources

import com.argon.luvionxt.data.Http
import com.argon.luvionxt.data.TrackLog
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.sources.module.SharedCalls
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URI
import java.util.Collections
import java.util.Locale
import java.util.concurrent.TimeUnit

private const val TAG = "LuvioNext"

/**
 * Lossless FLAC from Monochrome's conductor (v2) API.
 *
 *  1. `/catalog/search/tracks` answers a title-and-artist query with the
 *     catalogue's rows; [SourceResolver] matches them against the track being
 *     played.
 *  2. `/v2/play/{id}?q=lossless` hands back a short-lived link to the audio and
 *     a request id (`rid`).
 *  3. The link's first bytes are read: a file that opens as `fLaC` is handed up
 *     with the bit depth and sample rate its STREAMINFO states; anything else
 *     is a miss. Nothing in the search row says which files are FLAC, so this
 *     is the only way to know before playing AAC under a lossless label.
 *  4. The outcome goes back to `/v2/report/{rid}`, and a link that wasn't FLAC
 *     is asked for again with `failed={rid}` (at most [MAX_PLAY_ATTEMPTS]
 *     times) so Monochrome can offer another.
 *
 * Calls to Monochrome's own hosts carry the session from [MonochromeSession]
 * as `s`; a 401 renews it once and retries. Every request says it is Luvio
 * Next, under its own name and version, as Monochrome asks of the apps that
 * use it.
 *
 * [SourceConfig.baseUrl] is blank for the shipped instance and falls back to
 * [DEFAULT_BASE]; it exists so a test can point this at a local server.
 */
class MonochromeSource(
    override val config: SourceConfig,
    private val gate: MonochromeGate = MonochromeGate.shared,
    /** What a row with no artist is shown as; the registry passes the app's own words. */
    private val unknownArtist: () -> String = { DEFAULT_UNKNOWN_ARTIST },
) : MusicSource, SourceRegistry.ConfigBacked {

    override val configId: String get() = config.id
    override val kind: SourceKind get() = SourceKind.MONOCHROME
    override val displayName: String get() = config.label.ifBlank { SourceKind.MONOCHROME.label }

    private val base: String get() = config.baseUrl.ifBlank { DEFAULT_BASE }.trimEnd('/')

    /**
     * Where shared calls run — not the caller's scope. The resolver cancels
     * every source still running the moment one answers, and the request it
     * would tear down has usually reached the server already.
     */
    private val calls = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val searches = SharedCalls<List<MonochromeRow>>(SEARCH_TTL_MS, calls, log = ::logReuse)

    /** What a track id's link turned out to be. Short-lived: the link itself expires. */
    private val probes = SharedCalls<Probe?>(PROBE_TTL_MS, calls, log = ::logReuse)

    /** Each row's length by track id, from the searches that issued the ids; gives the stream's real bitrate. */
    private val durations: MutableMap<String, Int> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Int>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>) = size > MAX_DURATIONS
        },
    )

    private val probeGate = Semaphore(MAX_PARALLEL_PROBES)

    private fun logReuse(line: String) = TrackLog.d(TAG, line)

    init {
        base.toHttpUrlOrNull()?.host?.let(gate::watch)
    }

    override suspend fun health(): SourceHealth = withContext(Dispatchers.IO) {
        attempt { callApi("/catalog/search/tracks", listOf("q" to "test", "limit" to "1")) }.fold(
            onSuccess = {
                if (it.code in 200..299) SourceHealth.Ok()
                else SourceHealth.Unreachable("HTTP ${it.code}")
            },
            onFailure = { SourceHealth.Unreachable(it.message ?: it.javaClass.simpleName) },
        )
    }

    /**
     * Rows for [query], as [Song]s tagged with this source's id. Never throws:
     * a server that is down, slow or waiting on its check is a source with
     * nothing to offer this time, which is how [SourceResolver] already treats
     * an empty answer.
     */
    override suspend fun search(
        query: String,
        limit: Int,
        waitForAll: Boolean,
        request: StreamRequest?,
    ): List<Song> {
        if (query.isBlank()) return emptyList()
        val rows = searches.get(
            key = query.lowercase(Locale.ROOT),
            describe = { "▶ Monochrome search \"$query\"" },
        ) {
            attempt { rowsOf(searchBody(query), unknownArtist()) }
        }.getOrElse {
            TrackLog.w(TAG, "Monochrome search failed for \"$query\": ${it.message}")
            return emptyList()
        }
        TrackLog.d(TAG, "  ✓ Monochrome returned ${rows.size} rows for \"$query\"")
        rows.forEach { row -> row.durationSec?.let { durations[row.id] = it } }
        return rows.take(limit).map { it.toSong() }
    }

    private suspend fun searchBody(query: String): String = withContext(Dispatchers.IO) {
        val response = callApi(
            "/catalog/search/tracks",
            listOf("q" to query, "limit" to SEARCH_LIMIT.toString()),
        )
        if (response.code == 429) throw IOException("HTTP 429")
        if (response.code !in 200..299) throw IOException("HTTP ${response.code}")
        response.body
    }

    /** The FLAC for [trackId], or null when there isn't one to give. */
    override suspend fun stream(trackId: String, request: StreamRequest): SourceStream? {
        // A FLAC cannot honour a bitrate cap.
        if (request is StreamRequest.Capped) return null
        if (!TRACK_ID.matches(trackId)) {
            TrackLog.w(TAG, "Monochrome: refusing malformed track id '$trackId'")
            return null
        }
        val probe = probes.get(
            key = trackId,
            describe = { "▶ Monochrome open $trackId" },
        ) {
            attempt { probeGate.withPermit { withContext(Dispatchers.IO) { openFlac(trackId) } } }
        }.getOrElse {
            TrackLog.w(TAG, "Monochrome: couldn't open $trackId: ${it.message}")
            return null
        } ?: return null
        val format = StreamFormat(
            codec = "flac",
            // Stated, not guessed: the file's size over the catalogue's length.
            kbps = bitrateKbps(probe.totalBytes, durations[trackId]),
            sampleRateHz = probe.info?.sampleRateHz,
            bitDepth = probe.info?.bitDepth,
        )
        TrackLog.d(TAG, "  ✓ Monochrome $trackId is ${format.summary}, ${format.kbps ?: "?"} kbps")
        return SourceStream(
            url = probe.url,
            format = format,
            headers = mapOf("User-Agent" to MonochromeSession.USER_AGENT),
            durationSec = durations[trackId],
        )
    }

    /**
     * Asks for the track's audio link and reads its head, falling over to
     * another link when the first isn't FLAC. Null for a track Monochrome
     * doesn't have or whose files aren't FLAC; throws when the server can't be
     * asked, so the failure isn't remembered.
     */
    private fun openFlac(trackId: String): Probe? {
        var failedRid: String? = null
        repeat(MAX_PLAY_ATTEMPTS) {
            val params = buildList {
                add("q" to "lossless")
                failedRid?.let { add("failed" to it) }
            }
            val play = callApi("/v2/play/$trackId", params)
            when {
                play.code == 404 -> return null
                play.code == 429 -> throw IOException("HTTP 429")
                play.code !in 200..299 -> throw IOException("HTTP ${play.code}")
            }
            val root = runCatching { json.parseToJsonElement(play.body) as? JsonObject }.getOrNull()
                ?: throw IOException("Unreadable play answer")
            val audioUrl = (root["url"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                ?.let { resolveUrl(it) }
                ?: throw IOException("No audio link in play answer")
            val rid = (root["rid"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

            val startedAt = System.currentTimeMillis()
            val head = readHead(audioUrl)
            val elapsedMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L)

            if (head.code == 429) {
                rid?.let { report(it, ok = false, ms = elapsedMs, lossless = false) }
                throw IOException("HTTP 429")
            }
            if (head.code in 200..299 && isFlac(head.bytes)) {
                rid?.let { report(it, ok = true, ms = elapsedMs, lossless = true) }
                return Probe(
                    url = audioUrl,
                    info = flacInfo(head.bytes),
                    totalBytes = totalBytes(head.code, head.contentRange, head.contentLength),
                )
            }
            TrackLog.w(TAG, "Monochrome: $trackId isn't FLAC (HTTP ${head.code}); asking for another link")
            rid?.let { report(it, ok = false, ms = elapsedMs, lossless = false) }
            // Without a request id there is nothing to ask another link by.
            if (rid == null) return null
            failedRid = rid
        }
        return null
    }

    private class Head(val code: Int, val bytes: ByteArray, val contentRange: String?, val contentLength: String?)

    private fun readHead(url: String): Head {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", MonochromeSession.USER_AGENT)
            .header("Range", "bytes=0-${HEAD_BYTES - 1}")
            .build()
        probeClient.newCall(request).execute().use { response ->
            // A server that ignores the range answers 200 with the whole file; only its first bytes are read.
            val bytes = if (response.isSuccessful) {
                val source = response.body.source()
                source.request(HEAD_BYTES.toLong())
                source.buffer.readByteArray(minOf(HEAD_BYTES.toLong(), source.buffer.size))
            } else {
                ByteArray(0)
            }
            return Head(response.code, bytes, response.header("Content-Range"), response.header("Content-Length"))
        }
    }

    /** Tells Monochrome how a link fared, off the critical path. */
    private fun report(rid: String, ok: Boolean, ms: Long, lossless: Boolean) {
        calls.launch {
            runCatching {
                val body = buildJsonObject {
                    put("ok", ok)
                    put("ms", ms)
                    put("lossless", lossless)
                }.toString().toRequestBody("text/plain".toMediaType())
                val request = Request.Builder()
                    .url("$base/v2/report/$rid")
                    .header("User-Agent", MonochromeSession.USER_AGENT)
                    .post(body)
                    .build()
                probeClient.newCall(request).execute().close()
            }
        }
    }

    private class Probe(val url: String, val info: FlacInfo?, val totalBytes: Long?)

    private class ApiResponse(val code: Int, val body: String)

    /**
     * A GET against the conductor with the session added where Monochrome's
     * own hosts want one. A 401 means the session was refused: it is dropped,
     * a new check runs, and the call is made once more.
     */
    private fun callApi(path: String, params: List<Pair<String, String>>): ApiResponse {
        val host = base.toHttpUrlOrNull()?.host ?: throw IOException("Not a URL Monochrome can be asked at")
        val gated = MonochromeSession.needed(host)
        var session: String? = if (gated) {
            MonochromeSession.acquire() ?: throw IOException("Monochrome's quick check hasn't passed yet")
        } else {
            null
        }
        var renewed = false
        while (true) {
            val response = execute(path, params, session)
            if (response.code == 401 && gated && !renewed) {
                renewed = true
                MonochromeSession.invalidate(session)
                session = MonochromeSession.acquire() ?: throw IOException("Monochrome's quick check hasn't passed yet")
                continue
            }
            return response
        }
    }

    private fun execute(path: String, params: List<Pair<String, String>>, session: String?): ApiResponse {
        val url = "$base$path".toHttpUrlOrNull()?.newBuilder()?.apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
            if (!session.isNullOrEmpty()) addQueryParameter("s", session)
        }?.build() ?: throw IOException("Not a URL Monochrome can be asked at")
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", MonochromeSession.USER_AGENT)
            .build()
        apiClient.newCall(request).execute().use { response ->
            // Bounded: an answer here is a few kilobytes, and a body that outgrows the cap is not one.
            val source = response.body.source()
            if (source.request(MAX_JSON_BYTES + 1)) throw IOException("Answer larger than $MAX_JSON_BYTES bytes")
            return ApiResponse(response.code, source.readUtf8())
        }
    }

    private fun resolveUrl(target: String): String? =
        runCatching { URI("$base/").resolve(target).toString() }.getOrNull()

    private fun MonochromeRow.toSong() = Song(
        videoId = SourceRegistry.trackKey(config.id, id),
        title = title,
        artist = artist,
        albumName = album,
        thumbnailUrl = artwork,
        durationText = durationSec?.let { String.format(Locale.ROOT, "%d:%02d", it / 60, it % 60) },
        // Every row is offered as lossless and checked when opened — the
        // search answer says nothing about which file is behind it.
        sourceQuality = ModuleSource.LOSSLESS,
        isExplicit = explicit,
    )

    internal companion object {
        const val DEFAULT_BASE = "https://conductor.monochrome.st"
        const val DEFAULT_UNKNOWN_ARTIST = "Unknown Artist"

        /** How many rows to ask for: the resolver opens the best three at most. */
        const val SEARCH_LIMIT = 15

        /** `fLaC`, then the STREAMINFO block's header and body. */
        const val HEAD_BYTES = 42

        const val SEARCH_TTL_MS = 10 * 60 * 1000L

        /** The audio link is short-lived, so what was learned about it is kept only briefly. */
        const val PROBE_TTL_MS = 90 * 1000L

        const val MAX_PARALLEL_PROBES = 2
        const val MAX_PLAY_ATTEMPTS = 3
        const val MAX_DURATIONS = 512
        const val MAX_JSON_BYTES = 2L * 1024 * 1024

        private val PLAIN_HTTP = Regex("^http://")

        /** The ids the catalogue issues: long decimal numbers. Kept loose, but never a path. */
        private val TRACK_ID = Regex("""[A-Za-z0-9_-]{1,64}""")

        // Short, because the live resolve waits on these before audio starts
        // and the next source is always there to fall back to.
        private val apiClient: OkHttpClient by lazy {
            Http.transportClient.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()
        }
        private val probeClient: OkHttpClient by lazy {
            Http.transportClient.newBuilder().callTimeout(10, TimeUnit.SECONDS).build()
        }

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            explicitNulls = false
            coerceInputValues = true
        }

        /** The playable rows in a search answer, in the server's order. */
        fun rowsOf(body: String, unknownArtist: String = DEFAULT_UNKNOWN_ARTIST): List<MonochromeRow> =
            json.decodeFromString<MonochromeSearch>(body).tracks.mapNotNull { track ->
                if (track.playable == false) return@mapNotNull null
                val id = (track.trackId ?: track.id)?.takeIf { TRACK_ID.matches(it) } ?: return@mapNotNull null
                val title = track.title?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val names = track.artistNames.filter { it.isNotBlank() }.ifEmpty {
                    track.artists.mapNotNull { (it.displayName ?: it.name)?.takeIf(String::isNotBlank) }
                }
                MonochromeRow(
                    id = id,
                    title = title,
                    artist = names.joinToString(", ").ifBlank { unknownArtist },
                    album = (track.albumTitle ?: track.releaseTitle)?.takeIf { it.isNotBlank() },
                    // Milliseconds now; seconds in older answers. No track is
                    // under ten seconds long in ms or over ten thousand in s.
                    durationSec = track.duration?.takeIf { it > 0 }
                        ?.let { if (it > 10_000) (it / 1000).toInt() else it.toInt() },
                    artwork = track.artwork?.replace(PLAIN_HTTP, "https://"),
                    explicit = track.explicit,
                )
            }.distinctBy { it.id }

        /**
         * The whole file's size from a probe's answer: the total after the
         * slash of a `206`'s `Content-Range`, or a `200`'s `Content-Length`
         * when the server ignored the range.
         */
        fun totalBytes(code: Int, contentRange: String?, contentLength: String?): Long? {
            val total = if (code == 206) {
                contentRange?.substringAfterLast('/', "")?.trim()?.toLongOrNull()
            } else {
                contentLength?.trim()?.toLongOrNull()
            }
            return total?.takeIf { it > 0 }
        }

        /** The stream's average bitrate, container and all. Null when either half isn't known. */
        fun bitrateKbps(totalBytes: Long?, durationSec: Int?): Int? {
            if (totalBytes == null || durationSec == null || durationSec <= 0) return null
            return (totalBytes * 8 / (durationSec * 1000L)).toInt().takeIf { it > 0 }
        }

        fun isFlac(head: ByteArray): Boolean =
            head.size >= 4 && head[0] == 'f'.code.toByte() && head[1] == 'L'.code.toByte() &&
                head[2] == 'a'.code.toByte() && head[3] == 'C'.code.toByte()

        /**
         * The bit depth and sample rate from a FLAC's head, or null when the
         * bytes don't hold a readable STREAMINFO. After `fLaC` comes a 4-byte
         * block header (type 0, length 34), then block and frame sizes (10
         * bytes), then 20 bits of sample rate, 3 of channels − 1 and 5 of bits
         * per sample − 1. Nothing is assumed when they're missing: a format
         * left blank is honest, where a guessed 16/44.1 would be shown as fact.
         */
        fun flacInfo(head: ByteArray): FlacInfo? {
            if (!isFlac(head) || head.size < 26) return null
            val b = { i: Int -> head[i].toInt() and 0xff }
            if ((b(4) and 0x7f) != 0) return null
            val rate = (b(18) shl 12) or (b(19) shl 4) or (b(20) shr 4)
            val bits = (((b(20) and 0x01) shl 4) or (b(21) shr 4)) + 1
            if (rate !in 1..655_350 || bits !in 4..32) return null
            val totalSamples = ((b(21) and 0x0f).toLong() shl 32) or (b(22).toLong() shl 24) or
                (b(23).toLong() shl 16) or (b(24).toLong() shl 8) or b(25).toLong()
            return FlacInfo(bitDepth = bits, sampleRateHz = rate, totalSamples = totalSamples.takeIf { it > 0 })
        }
    }
}

/** [runCatching] for code that may be cancelled: a cancellation is the caller going away, not a failure to report. */
private inline fun <T> attempt(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

/** What a FLAC's STREAMINFO states. */
internal data class FlacInfo(val bitDepth: Int, val sampleRateHz: Int, val totalSamples: Long? = null) {
    val durationMs: Long? get() = totalSamples?.let { it * 1000L / sampleRateHz }
}

/** One search row, reduced to what matching and opening need. */
internal data class MonochromeRow(
    val id: String,
    val title: String,
    val artist: String,
    val album: String?,
    val durationSec: Int?,
    val artwork: String?,
    val explicit: Boolean?,
)

@Serializable
internal data class MonochromeSearch(val tracks: List<MonochromeTrack> = emptyList())

@Serializable
internal data class MonochromeArtist(val displayName: String? = null, val name: String? = null)

/** A row as the catalogue sends it; every field optional, since the server owes us nothing. */
@Serializable
internal data class MonochromeTrack(
    val id: String? = null,
    val trackId: String? = null,
    val title: String? = null,
    val artistNames: List<String> = emptyList(),
    val artists: List<MonochromeArtist> = emptyList(),
    val albumTitle: String? = null,
    val releaseTitle: String? = null,
    val duration: Long? = null,
    val explicit: Boolean? = null,
    val playable: Boolean? = null,
    val artwork: String? = null,
)
