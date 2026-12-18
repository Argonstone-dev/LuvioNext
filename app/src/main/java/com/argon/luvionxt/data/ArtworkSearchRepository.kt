package com.argon.luvionxt.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.argon.luvionxt.data.model.BrowseType
import com.argon.luvionxt.data.model.SearchFilter
import com.argon.luvionxt.data.model.SearchResult
import com.argon.luvionxt.data.model.artworkAt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import kotlin.math.max
import kotlin.math.roundToInt

enum class ArtworkSource {
    ITUNES,
    DEEZER,
    YOUTUBE_MUSIC,
}

data class ArtworkCandidate(
    val id: String,
    val title: String,
    val subtitle: String,
    val previewUrl: String,
    val fullUrl: String,
    val width: Int?,
    val height: Int?,
    val source: ArtworkSource,
)

data class NormalizedJpeg(
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
)

/**
 * Multi-source online album art search (iTunes, Deezer, YouTube Music) plus OOM-safe
 * JPEG normalization for both remote URLs and local Photo Picker URIs.
 */
object ArtworkSearchRepository {

    private const val MAX_COVER_SIDE = 1200
    private const val JPEG_QUALITY = 90
    private const val SOURCE_TIMEOUT_MS = 6_000L
    private const val MAX_IMAGE_DOWNLOAD_BYTES = 16 * 1024 * 1024
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    private val ITUNES_SIZE_REGEX = Regex("""/\d+x\d+(bb|sr|cc|bf)?\.(jpg|jpeg|png|webp)$""", RegexOption.IGNORE_CASE)

    suspend fun search(query: String, albumMode: Boolean): List<ArtworkCandidate> = coroutineScope {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@coroutineScope emptyList()

        val itunesJob = async(Dispatchers.IO) {
            withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                runCatching { searchItunes(trimmed, albumMode) }.getOrDefault(emptyList())
            }.orEmpty()
        }
        val deezerJob = async(Dispatchers.IO) {
            withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                runCatching { searchDeezer(trimmed, albumMode) }.getOrDefault(emptyList())
            }.orEmpty()
        }
        val ytmJob = async(Dispatchers.IO) {
            withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                runCatching { searchYouTubeMusic(trimmed, albumMode) }.getOrDefault(emptyList())
            }.orEmpty()
        }

        val itunes = itunesJob.await()
        val deezer = deezerJob.await()
        val ytm = ytmJob.await()

        val seenUrls = HashSet<String>()
        val seenIds = HashSet<String>()
        val combined = ArrayList<ArtworkCandidate>(itunes.size + deezer.size + ytm.size)
        // Interleave sources so "All" shows variety right at the top.
        val maxLen = maxOf(itunes.size, deezer.size, ytm.size)
        for (i in 0 until maxLen) {
            for (list in listOf(itunes, deezer, ytm)) {
                val item = list.getOrNull(i) ?: continue
                if (seenUrls.add(item.fullUrl) && seenIds.add(item.id)) combined.add(item)
            }
        }
        combined
    }

    private fun searchItunes(query: String, albumMode: Boolean): List<ArtworkCandidate> {
        val entity = if (albumMode) "album" else "song"
        val encoded = URLEncoder.encode(query, "UTF-8")
        val body = httpGetText("https://itunes.apple.com/search?term=$encoded&entity=$entity&limit=12")
            ?: return emptyList()
        val arr = JSONObject(body).optJSONArray("results") ?: JSONArray()
        val out = ArrayList<ArtworkCandidate>(arr.length())
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val rawUrl = obj.optString("artworkUrl100").takeIf { it.isNotBlank() }
                ?: obj.optString("artworkUrl60").takeIf { it.isNotBlank() }
                ?: continue
            val full = upgradeItunesUrl(rawUrl, 1200)
            if (!seen.add(full)) continue
            val preview = upgradeItunesUrl(rawUrl, 300)
            val title = if (albumMode) {
                obj.optString("collectionName").ifBlank { obj.optString("trackName") }
            } else {
                obj.optString("trackName").ifBlank { obj.optString("collectionName") }
            }
            val artist = obj.optString("artistName")
            val id = "itunes:${obj.optLong("collectionId")}:${obj.optLong("trackId")}:$i"
            out.add(
                ArtworkCandidate(
                    id = id,
                    title = title,
                    subtitle = artist,
                    previewUrl = preview,
                    fullUrl = full,
                    width = 1200,
                    height = 1200,
                    source = ArtworkSource.ITUNES,
                ),
            )
        }
        return out
    }

    private fun searchDeezer(query: String, albumMode: Boolean): List<ArtworkCandidate> {
        val endpoint = if (albumMode) "album" else "track"
        val encoded = URLEncoder.encode(query, "UTF-8")
        val body = httpGetText("https://api.deezer.com/search/$endpoint?q=$encoded&limit=12")
            ?: return emptyList()
        val arr = JSONObject(body).optJSONArray("data") ?: JSONArray()
        val out = ArrayList<ArtworkCandidate>(arr.length())
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val albumObj = if (albumMode) obj else obj.optJSONObject("album")
            val full = albumObj?.optString("cover_xl")?.takeIf { it.isNotBlank() }
                ?: albumObj?.optString("cover_big")?.takeIf { it.isNotBlank() }
                ?: continue
            if (!seen.add(full)) continue
            val preview = albumObj.optString("cover_medium").takeIf { it.isNotBlank() } ?: full
            val title = obj.optString("title")
            val artist = obj.optJSONObject("artist")?.optString("name").orEmpty()
            val id = "deezer:$endpoint:${obj.optLong("id")}:$i"
            out.add(
                ArtworkCandidate(
                    id = id,
                    title = title,
                    subtitle = artist,
                    previewUrl = preview,
                    fullUrl = full,
                    width = 1000,
                    height = 1000,
                    source = ArtworkSource.DEEZER,
                ),
            )
        }
        return out
    }

    private suspend fun searchYouTubeMusic(query: String, albumMode: Boolean): List<ArtworkCandidate> {
        val allResults = YtMusicRepository.search(query, SearchFilter.ALL).getOrNull().orEmpty()
        val extraResults = if (albumMode) {
            YtMusicRepository.search(query, SearchFilter.ALBUMS).getOrNull().orEmpty() +
                YtMusicRepository.search(query, SearchFilter.PLAYLISTS).getOrNull().orEmpty().take(4)
        } else {
            YtMusicRepository.search(query, SearchFilter.PLAYLISTS).getOrNull().orEmpty().take(4)
        }
        val merged = allResults + extraResults
        val out = ArrayList<ArtworkCandidate>()
        val seenUrls = HashSet<String>()
        val seenIds = HashSet<String>()
        for (result in merged) {
            when (result) {
                is SearchResult.Browse -> {
                    val item = result.item
                    if (item.type != BrowseType.ALBUM && item.type != BrowseType.PLAYLIST) continue
                    val raw = item.thumbnailUrl?.takeIf { it.isNotBlank() } ?: continue
                    val full = upgradeYtmUrl(raw, 1200)
                    val id = "ytm:${item.browseId}"
                    if (!seenUrls.add(full) || !seenIds.add(id)) continue
                    out.add(
                        ArtworkCandidate(
                            id = id,
                            title = item.title,
                            subtitle = item.subtitle,
                            previewUrl = upgradeYtmUrl(raw, 300),
                            fullUrl = full,
                            width = 1200,
                            height = 1200,
                            source = ArtworkSource.YOUTUBE_MUSIC,
                        ),
                    )
                }
                is SearchResult.Track, is SearchResult.TopTrack -> {
                    val song = when (result) {
                        is SearchResult.Track -> result.song
                        is SearchResult.TopTrack -> result.song
                        else -> continue
                    }
                    val raw = song.thumbnailUrl?.takeIf { it.isNotBlank() } ?: continue
                    val full = upgradeYtmUrl(raw, 1200)
                    val id = "ytm:song:${song.videoId}"
                    if (!seenUrls.add(full) || !seenIds.add(id)) continue
                    out.add(
                        ArtworkCandidate(
                            id = id,
                            title = song.title,
                            subtitle = song.artist,
                            previewUrl = upgradeYtmUrl(raw, 300),
                            fullUrl = full,
                            width = 1200,
                            height = 1200,
                            source = ArtworkSource.YOUTUBE_MUSIC,
                        ),
                    )
                }
                else -> Unit
            }
            if (out.size >= 16) break
        }
        return out
    }

    internal fun upgradeItunesUrl(raw: String, sizePx: Int): String =
        if (ITUNES_SIZE_REGEX.containsMatchIn(raw)) {
            raw.replace(ITUNES_SIZE_REGEX, "/${sizePx}x${sizePx}bb.jpg")
        } else {
            raw
        }

    internal fun upgradeYtmUrl(raw: String, sizePx: Int): String =
        raw.artworkAt(sizePx) ?: raw

    suspend fun fetchAndNormalizeJpeg(url: String): NormalizedJpeg? = withContext(Dispatchers.IO) {
        val raw = runCatching { httpGetBytes(url) }.getOrNull() ?: return@withContext null
        normalizeJpegBytes(raw)
    }

    suspend fun decodeAndNormalizeJpeg(context: Context, uri: Uri): NormalizedJpeg? = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val probeStream = resolver.openInputStream(uri) ?: return@runCatching null
            probeStream.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            val opts = BitmapFactory.Options().apply {
                inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, MAX_COVER_SIDE)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decodeStream = resolver.openInputStream(uri) ?: return@runCatching null
            val decoded = decodeStream.use { BitmapFactory.decodeStream(it, null, opts) }
                ?: return@runCatching null
            bitmapToNormalizedJpeg(decoded)
        }.getOrNull()
    }

    private fun normalizeJpegBytes(raw: ByteArray): NormalizedJpeg? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, MAX_COVER_SIDE)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(raw, 0, raw.size, opts) ?: return@runCatching null
        bitmapToNormalizedJpeg(decoded)
    }.getOrNull()

    private fun bitmapToNormalizedJpeg(source: Bitmap): NormalizedJpeg? {
        val w = source.width
        val h = source.height
        if (w <= 0 || h <= 0) {
            source.recycle()
            return null
        }
        val longest = max(w, h)
        val scaled = if (longest > MAX_COVER_SIDE) {
            val scale = MAX_COVER_SIDE.toFloat() / longest.toFloat()
            val nw = (w * scale).roundToInt().coerceAtLeast(1)
            val nh = (h * scale).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(source, nw, nh, true).also {
                if (it !== source) source.recycle()
            }
        } else {
            source
        }
        return try {
            val out = ByteArrayOutputStream()
            if (!scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) return null
            NormalizedJpeg(bytes = out.toByteArray(), width = scaled.width, height = scaled.height)
        } finally {
            scaled.recycle()
        }
    }

    internal fun computeInSampleSize(width: Int, height: Int, maxSide: Int): Int {
        var sample = 1
        val longest = max(width, height)
        while (longest / (sample * 2) >= maxSide) {
            sample *= 2
        }
        return sample
    }

    private fun httpGetText(url: String): String? {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        Http.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            return response.body?.string()
        }
    }

    private fun httpGetBytes(url: String): ByteArray? {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        Http.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body ?: return null
            val len = body.contentLength()
            if (len > MAX_IMAGE_DOWNLOAD_BYTES) return null
            val out = ByteArrayOutputStream()
            body.byteStream().use { input ->
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > MAX_IMAGE_DOWNLOAD_BYTES) return null
                    out.write(buf, 0, n)
                }
            }
            return out.toByteArray()
        }
    }
}
