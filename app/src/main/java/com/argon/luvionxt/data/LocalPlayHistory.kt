package com.argon.luvionxt.data

import android.content.Context
import android.content.SharedPreferences
import com.argon.luvionxt.data.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lightweight persisted playback history for Local Music's Recently Played
 * (up to [RECENT_LIMIT]) and Most Played (up to [RECENT_LIMIT]) views.
 *
 * Keys tracks by [Song.localUri] (or [Song.videoId] for clipped `.cue` entries),
 * so resolving against the live library automatically drops deleted files and
 * picks up edited tags/artwork.
 */
object LocalPlayHistory {
    private const val PREFS = "local_play_history"
    private const val KEY_RECENT = "recent_v1"
    private const val KEY_COUNTS = "counts_v1"
    private const val MAX_COUNT_ENTRIES = 2_000

    private val lock = Any()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var prefs: SharedPreferences? = null
    private var persistGeneration = 0L
    private var pendingRecent: List<String>? = null
    private var pendingCounts: Map<String, Int>? = null
    private var flushScheduled = false

    private val _recentKeys = MutableStateFlow<List<String>>(emptyList())
    val recentKeys: StateFlow<List<String>> = _recentKeys.asStateFlow()

    private val _playCounts = MutableStateFlow<Map<String, Int>>(emptyMap())
    val playCounts: StateFlow<Map<String, Int>> = _playCounts.asStateFlow()

    fun init(context: Context) {
        synchronized(lock) {
            if (prefs != null) return
            val store = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs = store
            val diskRecent = parseRecent(store.getString(KEY_RECENT, null))
            val preInitRecent = _recentKeys.value
            val mergedRecent = if (preInitRecent.isEmpty()) {
                diskRecent
            } else {
                var acc = diskRecent
                for (k in preInitRecent.asReversed()) acc = addRecent(acc, k, RECENT_LIMIT)
                acc
            }
            _recentKeys.value = mergedRecent
            if (preInitRecent.isNotEmpty()) persistRecentLocked(mergedRecent)

            val diskCounts = parseCounts(store.getString(KEY_COUNTS, null))
            val preInitCounts = _playCounts.value
            val mergedCounts = if (preInitCounts.isEmpty()) {
                diskCounts
            } else {
                val combined = LinkedHashMap<String, Int>(diskCounts.size + preInitCounts.size)
                combined.putAll(diskCounts)
                for ((k, v) in preInitCounts) combined[k] = (combined[k] ?: 0) + v
                combined
            }
            _playCounts.value = mergedCounts
            if (preInitCounts.isNotEmpty()) persistCountsLocked(mergedCounts)
        }
    }

    /** Records that a local track started audible playback (moves it to top of Recently Played). */
    fun recordStart(song: Song) {
        val key = keyOf(song) ?: return
        synchronized(lock) {
            val updated = addRecent(_recentKeys.value, key, RECENT_LIMIT)
            if (updated == _recentKeys.value) return
            _recentKeys.value = updated
            persistRecentLocked(updated)
        }
    }

    /** Increments a local track's play count once the listening threshold is reached. */
    fun recordCountedPlay(song: Song) {
        val key = keyOf(song) ?: return
        synchronized(lock) {
            val updated = incrementCount(_playCounts.value, key, MAX_COUNT_ENTRIES)
            _playCounts.value = updated
            persistCountsLocked(updated)
        }
    }

    /** Clears persisted Recently Played and Most Played history for Local Music. */
    fun clear() {
        synchronized(lock) {
            persistGeneration++
            pendingRecent = null
            pendingCounts = null
            _recentKeys.value = emptyList()
            _playCounts.value = emptyMap()
            val store = prefs ?: return
            // apply() updates SharedPreferences in-memory immediately and persists asynchronously,
            // preserving strict ordering against any record() call that runs right after clear().
            runCatching { store.edit().remove(KEY_RECENT).remove(KEY_COUNTS).apply() }
        }
    }

    internal fun keyOf(song: Song): String? {
        if (song.localUri == null && song.localPath == null) return null
        return if (song.clipStartMs != null || song.clipEndMs != null) {
            song.videoId
        } else {
            song.localUri ?: song.localPath ?: song.videoId
        }
    }

    internal fun addRecent(current: List<String>, key: String, limit: Int = RECENT_LIMIT): List<String> {
        if (current.firstOrNull() == key) return current
        val out = ArrayList<String>(minOf(current.size + 1, limit))
        out += key
        for (item in current) {
            if (item != key) {
                out += item
                if (out.size >= limit) break
            }
        }
        return out
    }

    internal fun incrementCount(
        current: Map<String, Int>,
        key: String,
        maxEntries: Int = MAX_COUNT_ENTRIES,
    ): Map<String, Int> {
        val next = LinkedHashMap<String, Int>(current.size + 1)
        next.putAll(current)
        next[key] = (next[key] ?: 0) + 1
        if (next.size > maxEntries) {
            // Always preserve the just-counted key so newly played songs can accumulate plays
            // even after the map reaches its cap.
            val currentCount = next.getValue(key)
            val others = next.entries
                .asSequence()
                .filter { it.key != key }
                .sortedByDescending { it.value }
                .take((maxEntries - 1).coerceAtLeast(0))
            val trimmed = LinkedHashMap<String, Int>(maxEntries)
            trimmed[key] = currentCount
            for (entry in others) trimmed[entry.key] = entry.value
            return trimmed
        }
        return next
    }

    /** Resolves ordered [recentKeys] against [songs], preserving newest-first order and pruning deleted files. */
    internal fun resolveRecentlyPlayed(
        songs: List<Song>,
        keys: List<String>,
        limit: Int = RECENT_LIMIT,
    ): List<Song> {
        if (songs.isEmpty() || keys.isEmpty()) return emptyList()
        val byKey = indexSongs(songs)
        val out = ArrayList<Song>(minOf(keys.size, limit))
        val seen = HashSet<String>(minOf(keys.size, limit))
        for (key in keys) {
            val song = byKey[key] ?: continue
            val canonical = keyOf(song) ?: song.videoId
            if (seen.add(canonical)) {
                out += song
                if (out.size >= limit) break
            }
        }
        return out
    }

    /** Resolves [songs] ordered by highest play count descending, breaking ties by recentness then title. */
    internal fun resolveMostPlayed(
        songs: List<Song>,
        counts: Map<String, Int>,
        recentOrder: List<String> = emptyList(),
        limit: Int = RECENT_LIMIT,
    ): List<Song> {
        if (songs.isEmpty() || counts.isEmpty()) return emptyList()
        val recentRank = HashMap<String, Int>(recentOrder.size)
        recentOrder.forEachIndexed { index, key -> recentRank.putIfAbsent(key, index) }
        return songs.mapNotNull { song ->
            val key = keyOf(song) ?: return@mapNotNull null
            val count = counts[key] ?: counts[song.videoId] ?: return@mapNotNull null
            if (count <= 0) return@mapNotNull null
            Triple(song, count, recentRank[key] ?: Int.MAX_VALUE)
        }.sortedWith(
            compareByDescending<Triple<Song, Int, Int>> { it.second }
                .thenBy { it.third }
                .thenBy { it.first.title.lowercase() },
        ).take(limit).map { it.first }
    }

    private fun indexSongs(songs: List<Song>): Map<String, Song> {
        val map = HashMap<String, Song>(songs.size * 2)
        for (song in songs) {
            keyOf(song)?.let { map.putIfAbsent(it, song) }
            song.localUri?.let { map.putIfAbsent(it, song) }
            song.localPath?.let { map.putIfAbsent(it, song) }
            map.putIfAbsent(song.videoId, song)
        }
        return map
    }

    private fun persistRecentLocked(keys: List<String>) {
        if (prefs == null) return
        pendingRecent = keys
        scheduleFlushLocked()
    }

    private fun persistCountsLocked(counts: Map<String, Int>) {
        if (prefs == null) return
        pendingCounts = counts
        scheduleFlushLocked()
    }

    private fun scheduleFlushLocked() {
        if (flushScheduled) return
        flushScheduled = true
        ioScope.launch {
            while (true) {
                val (store, gen, recent, counts) = synchronized(lock) {
                    val r = pendingRecent
                    val c = pendingCounts
                    pendingRecent = null
                    pendingCounts = null
                    if (r == null && c == null) {
                        flushScheduled = false
                        return@launch
                    }
                    Quad(prefs, persistGeneration, r, c)
                }
                if (store == null) continue
                runCatching {
                    val editor = store.edit()
                    if (recent != null) {
                        val array = JSONArray()
                        recent.forEach { array.put(it) }
                        editor.putString(KEY_RECENT, array.toString())
                    }
                    if (counts != null) {
                        val obj = JSONObject()
                        counts.forEach { (k, v) -> if (v > 0) obj.put(k, v) }
                        editor.putString(KEY_COUNTS, obj.toString())
                    }
                    synchronized(lock) {
                        if (persistGeneration == gen) editor.apply()
                    }
                }
            }
        }
    }

    private data class Quad(
        val store: SharedPreferences?,
        val gen: Long,
        val recent: List<String>?,
        val counts: Map<String, Int>?,
    )

    private fun parseRecent(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i -> arr.optString(i).takeIf { it.isNotBlank() } }
                .distinct()
                .take(RECENT_LIMIT)
        }.getOrDefault(emptyList())
    }

    private fun parseCounts(raw: String?): Map<String, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val map = LinkedHashMap<String, Int>()
            val it = obj.keys()
            while (it.hasNext()) {
                val key = it.next()
                val value = obj.optInt(key, 0)
                if (value > 0) map[key] = value
            }
            map
        }.getOrDefault(emptyMap())
    }
}
