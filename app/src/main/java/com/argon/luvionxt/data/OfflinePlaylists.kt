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
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * A playlist of files on this device, made in the Local Music folder's
 * Playlists tab — the offline player's own playlists, which never touch the
 * account. [LIKED_ID] is always there and always first.
 *
 * Tracks are held by [Song.localUri], the one thing about a file that the
 * folder, the player and a download all agree on. A track's row is kept whole
 * so the page can be drawn without listing the device first; whether the file
 * is still there is asked when the page is read (see
 * [LocalMediaRepository.present]), not by rewriting the record.
 */
data class OfflinePlaylist(
    val id: String,
    val title: String,
    /** In the order they were added; the newest like first for [LIKED_ID]. */
    val songs: List<Song>,
    /** Canonical source key for playlists auto-imported from on-device `.m3u/.m3u8/.pls/.xspf/.wpl` files. */
    val sourceKey: String? = null,
    val sourceModifiedMs: Long? = null,
    /** Set once the user manually edits or reorders an auto-imported playlist so scans never overwrite their changes. */
    val userModified: Boolean = false,
    /** Absolute path to a user-uploaded JPEG cover in `filesDir/custom_art/`, or null for default 2x2 collage. */
    val customCoverPath: String? = null,
) {
    val browseId: String get() = OfflinePlaylists.PREFIX + id
    val isLiked: Boolean get() = id == OfflinePlaylists.LIKED_ID

    fun customCoverUrl(): String? =
        customCoverPath?.takeIf { it.isNotBlank() && java.io.File(it).isFile }?.let { "file://$it" }
}

/**
 * The store behind [OfflinePlaylist]: in memory as a [StateFlow], on disk as
 * one JSON document written off the main thread.
 *
 * Writes are conflated — ten likes in a row are ten state updates and at most
 * a couple of disk writes, each of the newest state — so nothing here ever
 * waits on the disk.
 */
object OfflinePlaylists {
    /**
     * Under `local:` like every other page whose tracks are on the device —
     * which keeps the download button off it — in a segment of its own.
     */
    const val PREFIX = "local:offline:"
    const val LIKED_ID = "liked"

    private const val PREF_NAME = "bitchord_offline_playlists"
    private const val KEY_PLAYLISTS = "playlists_json"
    private const val KEY_DISMISSED_SOURCES = "dismissed_sources_json"

    private lateinit var prefs: SharedPreferences
    private val lock = Any()
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var dismissedSources: Set<String> = emptySet()

    /** Set by [init] to the app's own wording for the built-in playlist. */
    private var likedTitle = "Liked songs"

    private val _playlists = MutableStateFlow(listOf(OfflinePlaylist(LIKED_ID, likedTitle, emptyList())))
    val playlists: StateFlow<List<OfflinePlaylist>> = _playlists.asStateFlow()

    private val _liked = MutableStateFlow<Set<String>>(emptySet())

    /** The [Song.localUri]s in [LIKED_ID], for a heart to be drawn without a scan. */
    val liked: StateFlow<Set<String>> = _liked.asStateFlow()

    fun init(context: Context, likedTitle: String) {
        if (this::prefs.isInitialized) return
        this.likedTitle = likedTitle
        prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        synchronized(lock) {
            dismissedSources = loadDismissedSources()
        }
        publish(load())
        // Everything after what was just read, however soon it comes: a like
        // made before this collector is up is still the newest state when it is.
        val loaded = _playlists.value
        io.launch {
            playlists.filter { it !== loaded }.conflate().collect { persist(it) }
        }
    }

    fun isOfflinePlaylist(browseId: String?): Boolean = browseId?.startsWith(PREFIX) == true

    fun isLikedPage(browseId: String?): Boolean = browseId == PREFIX + LIKED_ID

    fun get(browseId: String?): OfflinePlaylist? {
        val id = browseId?.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX) ?: return null
        return _playlists.value.firstOrNull { it.id == id }
    }

    fun isLiked(song: Song): Boolean = song.localUri?.let { it in _liked.value } == true

    /** Likes or unlikes a device file; returns whether it is liked now. */
    fun toggleLike(song: Song): Boolean {
        val key = song.localUri ?: return false
        var nowLiked = false
        mutate { list ->
            nowLiked = key !in _liked.value
            list.map { playlist ->
                if (!playlist.isLiked) return@map playlist
                val rest = playlist.songs.filterNot { it.localUri == key }
                playlist.copy(songs = if (nowLiked) listOf(song.stored()) + rest else rest)
            }
        }
        return nowLiked
    }

    /** A new, empty playlist — or one holding [songs], when it was made to take them. */
    fun create(title: String, songs: List<Song> = emptyList()): OfflinePlaylist {
        val playlist = OfflinePlaylist(
            id = "p" + System.currentTimeMillis().toString(36),
            title = title.trim(),
            songs = distinctPlaylistSongs(songs),
        )
        mutate { it + playlist }
        return playlist
    }

    internal fun distinctPlaylistSongs(songs: List<Song>): List<Song> =
        songs.filter { it.localUri != null }.distinctBy { it.playlistKey() }.map { it.stored() }

    private fun Song.playlistKey(): String =
        if (clipStartMs != null || clipEndMs != null) {
            "${localUri.orEmpty()}#${clipStartMs ?: 0L}:${clipEndMs ?: -1L}"
        } else {
            localUri.orEmpty()
        }

    class AddResult(val added: Int, val alreadyThere: Int)

    /**
     * Adds [songs] to every playlist in [ids], each at most once per playlist.
     * [AddResult.added] counts the playlists that took at least one of them.
     */
    fun add(ids: Collection<String>, songs: List<Song>): AddResult {
        val incoming = songs.filter { it.localUri != null }.distinctBy { it.playlistKey() }
        var added = 0
        var alreadyThere = 0
        mutate { list ->
            list.map { playlist ->
                if (playlist.id !in ids) return@map playlist
                val known = playlist.songs.mapTo(HashSet()) { it.playlistKey() }
                val fresh = incoming.filter { known.add(it.playlistKey()) }.map { it.stored() }
                if (fresh.isEmpty()) {
                    alreadyThere++
                    return@map playlist
                }
                added++
                // Liked keeps its newest first, as a like from the menu does.
                playlist.copy(
                    songs = if (playlist.isLiked) fresh + playlist.songs else playlist.songs + fresh,
                    userModified = true,
                )
            }
        }
        return AddResult(added, alreadyThere)
    }

    fun remove(browseId: String, song: Song) {
        val id = browseId.removePrefix(PREFIX)
        if (song.localUri == null) return
        val key = song.playlistKey()
        mutate { list ->
            list.map {
                if (it.id == id) it.copy(songs = it.songs.filterNot { s -> s.playlistKey() == key }, userModified = true)
                else it
            }
        }
    }

    /** Liked is the app's, not the user's: it can't be renamed or deleted. */
    fun rename(browseId: String, title: String) {
        val id = browseId.removePrefix(PREFIX)
        if (id == LIKED_ID || title.isBlank()) return
        mutate { list -> list.map { if (it.id == id) it.copy(title = title.trim(), userModified = true) else it } }
    }

    fun delete(browseId: String) {
        val id = browseId.removePrefix(PREFIX)
        if (id == LIKED_ID) return
        synchronized(lock) {
            val target = _playlists.value.firstOrNull { it.id == id }
            target?.customCoverPath?.let { runCatching { java.io.File(it).delete() } }
            val source = target?.sourceKey
            if (!source.isNullOrBlank()) {
                dismissedSources = dismissedSources + source
                persistDismissedSourcesLocked(dismissedSources)
            }
            publish(_playlists.value.filterNot { it.id == id })
        }
    }

    /** Sets or clears (when [jpeg] == null) a manual custom cover image for an offline playlist. */
    fun setCustomCover(context: Context, browseId: String, jpeg: NormalizedJpeg?): String? {
        val id = browseId.removePrefix(PREFIX)
        if (id == LIKED_ID || id.isBlank()) return null
        val appContext = context.applicationContext
        val oldPath = get(browseId)?.customCoverPath
        val newPath = if (jpeg != null && jpeg.bytes.isNotEmpty()) {
            val dir = java.io.File(appContext.filesDir, "custom_art").apply { mkdirs() }
            val out = java.io.File(dir, "playlist_${id}_${System.currentTimeMillis()}.jpg")
            runCatching {
                out.writeBytes(jpeg.bytes)
                out.absolutePath
            }.getOrNull() ?: return null
        } else {
            null
        }
        mutate { list ->
            list.map { pl ->
                if (pl.id == id) pl.copy(customCoverPath = newPath) else pl
            }
        }
        if (!oldPath.isNullOrBlank() && oldPath != newPath) {
            runCatching { java.io.File(oldPath).delete() }
            LocalArtwork.invalidateCoversFor(appContext, listOf("file://$oldPath"))
        }
        return newPath?.let { "file://$it" }
    }

    /**
     * Replaces a playlist's song order (used by drag-to-reorder on local playlists),
     * preserving any tracks added to the live playlist while the reorder screen was open.
     */
    fun reorder(browseId: String, reorderedSongs: List<Song>, originalSnapshot: List<Song> = emptyList()): Boolean {
        val id = browseId.removePrefix(PREFIX)
        val cleaned = distinctPlaylistSongs(reorderedSongs)
        val reorderedKeys = cleaned.mapTo(HashSet()) { it.playlistKey() }
        val originalKeys = if (originalSnapshot.isNotEmpty()) {
            originalSnapshot.mapTo(HashSet()) { it.playlistKey() }
        } else reorderedKeys
        var changed = false
        mutate { list ->
            list.map { playlist ->
                if (playlist.id != id) return@map playlist
                changed = true
                // Keep any track added concurrently while the user was dragging rows.
                val concurrentAdditions = playlist.songs.filter { s ->
                    val k = s.playlistKey()
                    k !in originalKeys && k !in reorderedKeys
                }
                val merged = if (playlist.isLiked) concurrentAdditions + cleaned else cleaned + concurrentAdditions
                playlist.copy(songs = merged, userModified = true)
            }
        }
        return changed
    }

    fun isSourceDismissed(sourceKey: String): Boolean = synchronized(lock) { sourceKey in dismissedSources }

    fun findBySource(sourceKey: String): OfflinePlaylist? =
        _playlists.value.firstOrNull { it.sourceKey == sourceKey }

    /**
     * Creates or updates an auto-imported playlist for [sourceKey] (e.g. an on-device `.m3u8` file).
     * Skips if the user explicitly deleted this auto-imported playlist earlier, or if [sourceModifiedMs]
     * matches the already-imported revision.
     */
    fun upsertAutoImported(
        sourceKey: String,
        sourceModifiedMs: Long,
        title: String,
        songs: List<Song>,
    ): OfflinePlaylist? {
        if (sourceKey.isBlank()) return null
        val cleaned = distinctPlaylistSongs(songs)
        if (cleaned.isEmpty()) return null
        var result: OfflinePlaylist? = null
        synchronized(lock) {
            if (sourceKey in dismissedSources) return null
            val current = _playlists.value
            val existing = current.firstOrNull { it.sourceKey == sourceKey }
            if (existing != null) {
                if (existing.userModified || sourceModifiedMs <= 0L || existing.sourceModifiedMs == sourceModifiedMs) {
                    return existing
                }
                val updated = existing.copy(
                    songs = cleaned,
                    sourceModifiedMs = sourceModifiedMs,
                )
                result = updated
                publish(current.map { if (it.id == existing.id) updated else it })
            } else {
                val created = OfflinePlaylist(
                    id = "p" + System.currentTimeMillis().toString(36) + "_" + (sourceKey.hashCode().toUInt().toString(36)),
                    title = title.trim().ifEmpty { "Playlist" },
                    songs = cleaned,
                    sourceKey = sourceKey,
                    sourceModifiedMs = sourceModifiedMs,
                )
                result = created
                publish(current + created)
            }
        }
        return result
    }

    private inline fun mutate(change: (List<OfflinePlaylist>) -> List<OfflinePlaylist>) {
        synchronized(lock) { publish(change(_playlists.value)) }
    }

    /** Sets the list and the liked set together, Liked pinned first. */
    private fun publish(list: List<OfflinePlaylist>) {
        val liked = list.firstOrNull { it.isLiked } ?: OfflinePlaylist(LIKED_ID, likedTitle, emptyList())
        val ordered = listOf(liked.copy(title = likedTitle)) + list.filterNot { it.isLiked }
        _playlists.value = ordered
        _liked.value = liked.songs.mapNotNullTo(HashSet()) { it.localUri }
    }

    /**
     * Only what playing and drawing a row needs. The queue fields a song picks
     * up on its way through the player are left behind: they describe where it
     * was played from last, not the file.
     */
    private fun Song.stored(): Song = Song(
        videoId = videoId,
        title = title,
        artist = artist,
        thumbnailUrl = thumbnailUrl,
        durationText = durationText,
        artistId = artistId,
        albumId = albumId,
        albumName = albumName,
        localUri = localUri,
        localPath = localPath,
        localDateAddedSeconds = localDateAddedSeconds,
        localDateModifiedSeconds = localDateModifiedSeconds,
        trackNumber = trackNumber,
        clipStartMs = clipStartMs,
        clipEndMs = clipEndMs,
    )

    private fun load(): List<OfflinePlaylist> {
        val raw = prefs.getString(KEY_PLAYLISTS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { i ->
                val obj = array.getJSONObject(i)
                val songs = obj.getJSONArray("songs")
                OfflinePlaylist(
                    id = obj.getString("id"),
                    title = obj.optString("title"),
                    songs = (0 until songs.length()).mapNotNull { songFrom(songs.getJSONObject(it)) },
                    sourceKey = obj.optString("sourceKey").takeIf { it.isNotEmpty() },
                    sourceModifiedMs = if (obj.has("sourceModifiedMs") && !obj.isNull("sourceModifiedMs")) {
                        obj.optLong("sourceModifiedMs")
                    } else null,
                    userModified = obj.optBoolean("userModified", false),
                    customCoverPath = obj.optString("customCoverPath").takeIf { it.isNotEmpty() },
                )
            }
        }.getOrElse {
            DebugLog.w("BitChord", "Offline playlists unreadable: ${it.message}")
            emptyList()
        }
    }

    private fun persist(list: List<OfflinePlaylist>) {
        runCatching {
            val array = JSONArray()
            list.forEach { playlist ->
                val songs = JSONArray()
                playlist.songs.forEach { songs.put(it.toJson()) }
                array.put(
                    JSONObject()
                        .put("id", playlist.id)
                        .put("title", playlist.title)
                        .put("songs", songs)
                        .putOpt("sourceKey", playlist.sourceKey)
                        .putOpt("sourceModifiedMs", playlist.sourceModifiedMs)
                        .put("userModified", playlist.userModified)
                        .putOpt("customCoverPath", playlist.customCoverPath),
                )
            }
            prefs.edit().putString(KEY_PLAYLISTS, array.toString()).apply()
        }.onFailure { DebugLog.w("BitChord", "Offline playlists not saved: ${it.message}") }
    }

    private fun loadDismissedSources(): Set<String> {
        if (!this::prefs.isInitialized) return emptySet()
        val raw = prefs.getString(KEY_DISMISSED_SOURCES, null) ?: return emptySet()
        return runCatching {
            val arr = JSONArray(raw)
            buildSet {
                for (i in 0 until arr.length()) {
                    arr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                }
            }
        }.getOrDefault(emptySet())
    }

    private fun persistDismissedSourcesLocked(sources: Set<String>) {
        if (!this::prefs.isInitialized) return
        runCatching {
            val arr = JSONArray()
            sources.forEach { arr.put(it) }
            prefs.edit().putString(KEY_DISMISSED_SOURCES, arr.toString()).apply()
        }
    }

    internal fun Song.toJson(): JSONObject = JSONObject().apply {
        put("videoId", videoId)
        put("title", title)
        put("artist", artist)
        putOpt("thumbnailUrl", thumbnailUrl)
        putOpt("durationText", durationText)
        putOpt("artistId", artistId)
        putOpt("albumId", albumId)
        putOpt("albumName", albumName)
        putOpt("localUri", localUri)
        putOpt("localPath", localPath)
        localDateAddedSeconds?.let { put("added", it) }
        localDateModifiedSeconds?.let { put("modified", it) }
        trackNumber?.let { put("track", it) }
        clipStartMs?.let { put("clipStartMs", it) }
        clipEndMs?.let { put("clipEndMs", it) }
    }

    internal fun songFrom(obj: JSONObject): Song? {
        fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }
        val uri = obj.text("localUri") ?: return null
        return Song(
            videoId = obj.text("videoId") ?: uri,
            title = obj.optString("title"),
            artist = obj.optString("artist"),
            thumbnailUrl = obj.text("thumbnailUrl"),
            durationText = obj.text("durationText"),
            artistId = obj.text("artistId"),
            albumId = obj.text("albumId"),
            albumName = obj.text("albumName"),
            localUri = uri,
            localPath = obj.text("localPath"),
            localDateAddedSeconds = if (obj.has("added")) obj.getLong("added") else null,
            localDateModifiedSeconds = if (obj.has("modified")) obj.getLong("modified") else null,
            trackNumber = if (obj.has("track")) obj.getInt("track") else null,
            clipStartMs = if (obj.has("clipStartMs")) obj.getLong("clipStartMs") else null,
            clipEndMs = if (obj.has("clipEndMs")) obj.getLong("clipEndMs") else null,
        )
    }
}

/**
 * As the Playlists tab lists it and its page opens — the same [LocalGroup]
 * an album out of the folder is. Liked keeps its heart rather than borrowing
 * the sleeve of whatever was liked last.
 */
fun OfflinePlaylist.toGroup(): LocalGroup = LocalGroup(
    browseId = browseId,
    title = title,
    subtitle = "",
    thumbnailUrl = if (isLiked) null else (customCoverUrl() ?: songs.firstNotNullOfOrNull { it.thumbnailUrl }),
    type = com.argon.luvionxt.data.model.BrowseType.PLAYLIST,
    songs = songs,
)
