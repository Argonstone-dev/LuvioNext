package com.argon.luvionxt.data.spotify

import android.content.Context
import android.os.SystemClock
import android.util.AtomicFile
import android.util.Log
import com.argon.luvionxt.data.model.ArtistRef
import com.argon.luvionxt.data.model.SPOTIFY_MISSING_PREFIX
import com.argon.luvionxt.data.model.SPOTIFY_PENDING_PREFIX
import com.argon.luvionxt.data.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Durable cache for the Spotify playlist menu and individual Spotify playlists
 * (including resolved YouTube Music matches and full-res covers).
 *
 * Parity with [com.argon.luvionxt.data.PlaylistSnapshotCache]:
 * - Instant cached render on open (zero loading flash or empty reset).
 * - Detached background sync so closing a playlist never wastes matching work.
 * - Incremental diff: unchanged playlists emit nothing; added tracks reuse all
 *   existing YouTube matches and only match truly new tracks.
 * - Batched UI emissions + stable `setVideoId` keys to eliminate Compose flicker.
 * - Bounded in-memory LRU + [trimMemory] hook for low-RAM DAPs and head units.
 */
object SpotifySnapshotCache {
    private const val TAG = "SpotifySnapshotCache"
    const val REVALIDATE_AFTER_MS = 6L * 60 * 60 * 1000
    private const val MAX_IDLE_MS = 30L * 24 * 60 * 60 * 1000
    private const val MAX_DISK_BYTES = 48L * 1024 * 1024
    private const val MAX_SNAPSHOT_BYTES = 16L * 1024 * 1024
    private const val DEFAULT_MAX_MEMORY_ENTRIES = 16
    private const val MATCH_PARALLELISM = 4
    private const val UI_FLUSH_INTERVAL_MS = 350L
    private const val UI_FLUSH_BATCH_SIZE = 12
    private const val DISK_CHECKPOINT_BATCH = 50
    private const val SCHEMA = 1

    data class MenuUiState(
        val accountKey: String = "",
        val playlists: List<SpotifyPlaylist> = emptyList(),
        val loading: Boolean = false,
        val syncing: Boolean = false,
        val error: String? = null,
    )

    data class PlaylistSnapshot(
        val playlistId: String,
        val title: String?,
        val subtitle: String?,
        val coverUrl: String?,
        val checkedAt: Long,
        val entries: List<CachedTrackEntry>,
    ) {
        fun toSongs(): List<Song> = entries.mapIndexed { index, entry -> entry.toSong(index) }
    }

    data class PlaylistUpdate(
        val accountKey: String,
        val browseId: String,
        val songs: List<Song>,
        val complete: Boolean,
        val title: String? = null,
        val subtitle: String? = null,
        val coverUrl: String? = null,
        val error: String? = null,
    )

    @Serializable
    data class CachedTrackEntry(
        val spotifyId: String,
        val title: String,
        val artist: String,
        val album: String? = null,
        val durationMs: Int = 0,
        val imageUrl: String? = null,
        val matched: StoredSong? = null,
        val missing: Boolean = false,
    ) {
        fun toSong(index: Int): Song {
            val stableKey = "sp:$index:$spotifyId"
            matched?.let { return it.toSong(stableKey, fallbackThumb = imageUrl) }
            val prefix = if (missing) SPOTIFY_MISSING_PREFIX else SPOTIFY_PENDING_PREFIX
            return Song(
                videoId = prefix + spotifyId,
                title = title,
                artist = artist,
                thumbnailUrl = imageUrl,
                durationText = durationMs.takeIf { it > 0 }?.let { ms ->
                    "%d:%02d".format(ms / 60000, ms / 1000 % 60)
                },
                albumName = album,
                setVideoId = stableKey,
            )
        }
    }

    @Serializable
    data class StoredSong(
        val videoId: String,
        val title: String,
        val artist: String,
        val thumbnailUrl: String? = null,
        val durationText: String? = null,
        val albumName: String? = null,
        val albumId: String? = null,
        val artistId: String? = null,
        val artists: List<StoredArtist> = emptyList(),
        val isExplicit: Boolean? = null,
    ) {
        fun toSong(stableKey: String, fallbackThumb: String?): Song = Song(
            videoId = videoId,
            title = title,
            artist = artist,
            thumbnailUrl = thumbnailUrl ?: fallbackThumb,
            durationText = durationText,
            albumName = albumName,
            albumId = albumId,
            artistId = artistId,
            artists = artists.map { ArtistRef(it.name, it.browseId) },
            setVideoId = stableKey,
            isExplicit = isExplicit,
        )

        companion object {
            fun from(song: Song) = StoredSong(
                videoId = song.videoId,
                title = song.title,
                artist = song.artist,
                thumbnailUrl = song.thumbnailUrl,
                durationText = song.durationText,
                albumName = song.albumName,
                albumId = song.albumId,
                artistId = song.artistId,
                artists = song.artists.map { StoredArtist(it.name, it.browseId) },
                isExplicit = song.isExplicit,
            )
        }
    }

    @Serializable
    data class StoredArtist(val name: String, val browseId: String? = null)

    @Serializable
    private data class StoredMenu(
        val schema: Int = SCHEMA,
        val accountKey: String,
        val checkedAt: Long,
        val playlists: List<StoredPlaylist>,
    )

    @Serializable
    private data class StoredPlaylist(
        val id: String,
        val name: String,
        val owner: String? = null,
        val imageUrl: String? = null,
    ) {
        fun toModel() = SpotifyPlaylist(id = id, name = name, owner = owner, imageUrl = imageUrl)

        companion object {
            fun from(p: SpotifyPlaylist) = StoredPlaylist(p.id, p.name, p.owner, p.imageUrl)
        }
    }

    @Serializable
    private data class StoredPlaylistSnapshot(
        val schema: Int = SCHEMA,
        val accountKey: String,
        val playlistId: String,
        val title: String? = null,
        val subtitle: String? = null,
        val coverUrl: String? = null,
        val checkedAt: Long,
        val entries: List<CachedTrackEntry>,
    )

    private data class PlaylistKey(val accountKey: String, val playlistId: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

    private val _menuState = MutableStateFlow(MenuUiState())
    val menuState: StateFlow<MenuUiState> = _menuState.asStateFlow()

    private val menuLock = Any()
    private var menuJob: Job? = null
    private var menuCheckedAt: Long = 0L
    @Volatile private var activeAccountKey: String = ""
    @Volatile private var foregroundReturnAtMs: Long = 0L

    @Volatile private var maxMemoryEntries = DEFAULT_MAX_MEMORY_ENTRIES
    private val memoryLock = Any()
    private val memory = object : LinkedHashMap<PlaylistKey, PlaylistSnapshot>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<PlaylistKey, PlaylistSnapshot>): Boolean =
            size > maxMemoryEntries
    }
    private val locks = ConcurrentHashMap<PlaylistKey, Any>()
    private val jobs = ConcurrentHashMap<PlaylistKey, Job>()
    private val lastProbe = ConcurrentHashMap<PlaylistKey, Long>()

    private val syncingLock = Any()
    private val syncingCounts = HashMap<String, Int>()
    private val _syncing = MutableStateFlow<Set<String>>(emptySet())
    val syncingBrowseIds: StateFlow<Set<String>> = _syncing.asStateFlow()

    private val updatesFlow = MutableSharedFlow<PlaylistUpdate>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val updates = updatesFlow.asSharedFlow()

    fun isSpotifyPlaylist(browseId: String): Boolean = browseId.startsWith(SPOTIFY_PAGE_PREFIX)

    fun accountKey(cookie: String): String {
        val trimmed = cookie.trim()
        if (trimmed.isEmpty()) return ""
        return sha256(trimmed).take(16)
    }

    fun configureMemoryLimit(maxEntries: Int) {
        val cap = maxEntries.coerceAtLeast(1)
        maxMemoryEntries = cap
        synchronized(memoryLock) {
            val iter = memory.entries.iterator()
            while (memory.size > cap && iter.hasNext()) {
                iter.next()
                iter.remove()
            }
        }
    }

    /** Clears in-memory playlist snapshots under memory pressure; disk cache stays intact. */
    fun trimMemory() {
        synchronized(memoryLock) { memory.clear() }
    }

    /** Marks snapshots checked before now as eligible for background revalidation after returning to ReChord. */
    fun onAppForegroundReturn() {
        foregroundReturnAtMs = System.currentTimeMillis()
        synchronized(menuLock) { menuCheckedAt = 0L }
        lastProbe.clear()
    }

    private fun cancelAllPlaylistJobs() {
        val activeJobs = synchronized(jobs) {
            val copy = jobs.values.toList()
            jobs.clear()
            copy
        }
        activeJobs.forEach { it.cancel() }
    }

    /**
     * Loads the cached Spotify playlist menu immediately (no spinner if cached) and
     * revalidates in the background when stale or when [force] is true.
     */
    fun ensureMenuLoaded(context: Context, cookie: String, force: Boolean = false) {
        val account = accountKey(cookie)
        if (account.isEmpty()) {
            synchronized(menuLock) {
                menuJob?.cancel()
                menuJob = null
                menuCheckedAt = 0L
                activeAccountKey = ""
                _menuState.value = MenuUiState()
            }
            cancelAllPlaylistJobs()
            trimMemory()
            return
        }
        val appContext = context.applicationContext
        var switchedAccount = false
        synchronized(menuLock) {
            if (activeAccountKey != account) {
                switchedAccount = true
                menuJob?.cancel()
                menuJob = null
                menuCheckedAt = 0L
                activeAccountKey = account
                _menuState.value = MenuUiState(accountKey = account)
            }
            if (menuJob?.isActive == true && !force) return
            val job = scope.launch {
                val dir = cacheDir(appContext)
                val cached = readMenuFromDisk(dir, account)
                ensureActive()
                synchronized(menuLock) {
                    if (activeAccountKey != account) return@launch
                    val current = _menuState.value
                    if (cached != null && (current.accountKey != account || current.playlists.isEmpty())) {
                        _menuState.value = MenuUiState(
                            accountKey = account,
                            playlists = cached.playlists,
                            loading = false,
                            syncing = false,
                            error = null,
                        )
                    }
                }
                val now = System.currentTimeMillis()
                val lastCheck = maxOf(menuCheckedAt, cached?.checkedAt ?: 0L)
                val staleAfterReturn = lastCheck < foregroundReturnAtMs
                if (!force && !staleAfterReturn && cached != null && now - lastCheck in 0L until REVALIDATE_AFTER_MS) {
                    return@launch
                }
                synchronized(menuLock) {
                    if (activeAccountKey != account) return@launch
                    val hasRows = _menuState.value.accountKey == account && _menuState.value.playlists.isNotEmpty()
                    _menuState.value = _menuState.value.copy(
                        accountKey = account,
                        loading = !hasRows,
                        syncing = hasRows,
                        error = null,
                    )
                }
                val result = try {
                    Result.success(SpotifyLibrary.playlists())
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (err: Exception) {
                    Result.failure(err)
                }
                ensureActive()
                result.onSuccess { fetched ->
                    val refreshedAt = System.currentTimeMillis()
                    synchronized(menuLock) {
                        if (activeAccountKey != account) return@onSuccess
                        menuCheckedAt = refreshedAt
                        val existing = _menuState.value.playlists
                        val changed = fetched != existing || cached == null
                        if (changed) {
                            _menuState.value = MenuUiState(
                                accountKey = account,
                                playlists = fetched,
                                loading = false,
                                syncing = false,
                                error = null,
                            )
                        } else {
                            _menuState.value = _menuState.value.copy(
                                loading = false,
                                syncing = false,
                                error = null,
                            )
                        }
                    }
                    writeMenuToDisk(dir, account, fetched, refreshedAt)
                }.onFailure { err ->
                    Log.w(TAG, "Spotify menu sync failed; keeping existing cache", err)
                    synchronized(menuLock) {
                        if (activeAccountKey != account) return@onFailure
                        _menuState.value = _menuState.value.copy(
                            loading = false,
                            syncing = false,
                            error = if (_menuState.value.playlists.isEmpty()) err.message else null,
                        )
                    }
                }
            }
            menuJob = job
            job.invokeOnCompletion {
                synchronized(menuLock) { if (menuJob === job) menuJob = null }
            }
        }
        if (switchedAccount) {
            cancelAllPlaylistJobs()
            trimMemory()
        }
    }

    suspend fun readPlaylist(context: Context, cookie: String, playlistId: String): PlaylistSnapshot? =
        withContext(Dispatchers.IO) {
            val account = accountKey(cookie)
            if (account.isEmpty()) return@withContext null
            val key = PlaylistKey(account, playlistId)
            synchronized(lock(key)) { readPlaylistLocked(cacheDir(context.applicationContext), key) }
        }

    /**
     * Detached background sync for one Spotify playlist: fetches fresh tracks and cover,
     * reuses cached YouTube matches for unchanged tracks, matches only new tracks in
     * batched UI updates, and persists the snapshot atomically to disk.
     */
    fun requestPlaylistSync(
        context: Context,
        cookie: String,
        playlistId: String,
        title: String? = null,
        subtitle: String? = null,
        thumbnailUrl: String? = null,
        force: Boolean = false,
    ): Job? {
        val account = accountKey(cookie)
        if (account.isEmpty()) return null
        if (activeAccountKey.isNotEmpty() && activeAccountKey != account) {
            cancelAllPlaylistJobs()
            trimMemory()
        }
        activeAccountKey = account
        val key = PlaylistKey(account, playlistId)
        val appContext = context.applicationContext
        synchronized(jobs) {
            jobs[key]?.takeIf { it.isActive }?.let { return it }
            val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                try {
                    syncPlaylist(appContext, key, title, subtitle, thumbnailUrl, force)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    Log.w(TAG, "Spotify playlist sync failed; keeping existing cache", error)
                }
            }
            jobs[key] = job
            job.invokeOnCompletion { jobs.remove(key, job) }
            job.start()
            return job
        }
    }

    private suspend fun syncPlaylist(
        context: Context,
        key: PlaylistKey,
        fallbackTitle: String?,
        fallbackSubtitle: String?,
        fallbackThumb: String?,
        force: Boolean,
    ) {
        val dir = cacheDir(context)
        val browseId = SPOTIFY_PAGE_PREFIX + key.playlistId
        val cached = synchronized(lock(key)) { readPlaylistLocked(dir, key) }
        val now = System.currentTimeMillis()
        val hasPending = cached?.entries?.any { it.matched == null && !it.missing } == true
        val lastCheck = maxOf(lastProbe[key] ?: 0L, cached?.checkedAt ?: 0L)
        val staleAfterReturn = lastCheck < foregroundReturnAtMs
        if (!force && !staleAfterReturn && cached != null && !hasPending &&
            now - lastCheck in 0L until REVALIDATE_AFTER_MS
        ) {
            return
        }
        beginSyncing(browseId)
        try {
            val coverDeferred = scope.async {
                runCatching { SpotifyLibrary.cover(key.playlistId) }.getOrNull()
            }

            val tracks = try {
                SpotifyLibrary.tracks(key.playlistId) { soFar ->
                    // Progressive rows only when we have no cached snapshot on screen yet.
                    if (cached == null && soFar.isNotEmpty() && activeAccountKey == key.accountKey) {
                        val preview = mergeEntries(emptyList(), soFar).entries
                        updatesFlow.tryEmit(
                            PlaylistUpdate(
                                accountKey = key.accountKey,
                                browseId = browseId,
                                songs = preview.mapIndexed { i, e -> e.toSong(i) },
                                complete = false,
                                title = fallbackTitle,
                                subtitle = fallbackSubtitle,
                                coverUrl = fallbackThumb,
                            ),
                        )
                    }
                }
            } catch (cancel: CancellationException) {
                coverDeferred.cancel()
                throw cancel
            } catch (err: Exception) {
                coverDeferred.cancel()
                if (cached == null && activeAccountKey == key.accountKey) {
                    updatesFlow.emit(
                        PlaylistUpdate(
                            accountKey = key.accountKey,
                            browseId = browseId,
                            songs = emptyList(),
                            complete = true,
                            error = err.message,
                        ),
                    )
                }
                return
            }

            if (activeAccountKey != key.accountKey) {
                coverDeferred.cancel()
                return
            }
            val latestCover = coverDeferred.await()?.takeIf { it.isNotBlank() }
                ?: cached?.coverUrl
                ?: fallbackThumb
            val resolvedTitle = fallbackTitle?.takeIf { it.isNotBlank() } ?: cached?.title
            val resolvedSubtitle = fallbackSubtitle?.takeIf { it.isNotBlank() } ?: cached?.subtitle

            if (tracks.isEmpty()) {
                if (cached == null && activeAccountKey == key.accountKey) {
                    updatesFlow.emit(
                        PlaylistUpdate(
                            accountKey = key.accountKey,
                            browseId = browseId,
                            songs = emptyList(),
                            complete = true,
                        ),
                    )
                }
                return
            }

            val merged = mergeEntries(cached?.entries.orEmpty(), tracks, retryMissing = force)
            val checkedAt = System.currentTimeMillis()
            lastProbe[key] = checkedAt

            if (merged.unchanged && cached != null && latestCover == cached.coverUrl) {
                val refreshed = cached.copy(checkedAt = checkedAt)
                if (activeAccountKey == key.accountKey) {
                    synchronized(lock(key)) { writePlaylistLocked(dir, key, refreshed) }
                }
                return
            }

            val working = merged.entries.toMutableList()
            val workLock = Any()
            val initialSnapshot = PlaylistSnapshot(
                playlistId = key.playlistId,
                title = resolvedTitle,
                subtitle = resolvedSubtitle,
                coverUrl = latestCover,
                checkedAt = checkedAt,
                entries = working.toList(),
            )
            if (activeAccountKey != key.accountKey) return
            synchronized(lock(key)) { writePlaylistLocked(dir, key, initialSnapshot) }
            updatesFlow.emit(
                PlaylistUpdate(
                    accountKey = key.accountKey,
                    browseId = browseId,
                    songs = initialSnapshot.toSongs(),
                    complete = merged.pendingIndices.isEmpty(),
                    title = resolvedTitle,
                    subtitle = resolvedSubtitle,
                    coverUrl = latestCover,
                ),
            )

            if (merged.pendingIndices.isEmpty()) return

            val gate = Semaphore(MATCH_PARALLELISM)
            val sinceLastEmit = AtomicInteger(0)
            val sinceLastDisk = AtomicInteger(0)
            val lastEmitAt = AtomicLong(SystemClock.elapsedRealtime())

            coroutineScope {
                for (index in merged.pendingIndices) {
                    val track = tracks[index]
                    launch {
                        gate.withPermit {
                            if (activeAccountKey != key.accountKey) return@withPermit
                            val matchResult = try {
                                Result.success(SpotifyImporter.matchTrack(track))
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (err: Exception) {
                                Result.failure(err)
                            }
                            if (activeAccountKey != key.accountKey) return@withPermit
                            val updatedEntry = when {
                                matchResult.isFailure -> working[index] // transient network error: keep pending for retry
                                matchResult.getOrNull() != null -> {
                                    val match = matchResult.getOrNull()!!
                                    working[index].copy(
                                        matched = StoredSong.from(
                                            match.copy(thumbnailUrl = match.thumbnailUrl ?: track.imageUrl),
                                        ),
                                        missing = false,
                                    )
                                }
                                else -> working[index].copy(matched = null, missing = true)
                            }
                            val snapshotList = synchronized(workLock) {
                                working[index] = updatedEntry
                                val count = sinceLastEmit.incrementAndGet()
                                val nowElapsed = SystemClock.elapsedRealtime()
                                val shouldEmit = count >= UI_FLUSH_BATCH_SIZE ||
                                    nowElapsed - lastEmitAt.get() >= UI_FLUSH_INTERVAL_MS
                                if (shouldEmit) {
                                    sinceLastEmit.set(0)
                                    lastEmitAt.set(nowElapsed)
                                    working.toList()
                                } else null
                            }
                            if (sinceLastDisk.incrementAndGet() >= DISK_CHECKPOINT_BATCH &&
                                activeAccountKey == key.accountKey
                            ) {
                                sinceLastDisk.set(0)
                                val checkpoint = synchronized(workLock) { working.toList() }
                                synchronized(lock(key)) {
                                    writePlaylistLocked(
                                        dir,
                                        key,
                                        PlaylistSnapshot(
                                            playlistId = key.playlistId,
                                            title = resolvedTitle,
                                            subtitle = resolvedSubtitle,
                                            coverUrl = latestCover,
                                            checkedAt = System.currentTimeMillis(),
                                            entries = checkpoint,
                                        ),
                                    )
                                }
                            }
                            if (snapshotList != null && activeAccountKey == key.accountKey) {
                                updatesFlow.emit(
                                    PlaylistUpdate(
                                        accountKey = key.accountKey,
                                        browseId = browseId,
                                        songs = snapshotList.mapIndexed { i, e -> e.toSong(i) },
                                        complete = false,
                                        title = resolvedTitle,
                                        subtitle = resolvedSubtitle,
                                        coverUrl = latestCover,
                                    ),
                                )
                            }
                        }
                    }
                }
            }

            if (activeAccountKey != key.accountKey) return
            val finalEntries = synchronized(workLock) { working.toList() }
            val finalSnapshot = PlaylistSnapshot(
                playlistId = key.playlistId,
                title = resolvedTitle,
                subtitle = resolvedSubtitle,
                coverUrl = latestCover,
                checkedAt = System.currentTimeMillis(),
                entries = finalEntries,
            )
            synchronized(lock(key)) { writePlaylistLocked(dir, key, finalSnapshot) }
            updatesFlow.emit(
                PlaylistUpdate(
                    accountKey = key.accountKey,
                    browseId = browseId,
                    songs = finalSnapshot.toSongs(),
                    complete = true,
                    title = resolvedTitle,
                    subtitle = resolvedSubtitle,
                    coverUrl = latestCover,
                ),
            )
        } finally {
            endSyncing(browseId)
        }
    }

    internal data class MergeResult(
        val entries: List<CachedTrackEntry>,
        val pendingIndices: List<Int>,
        val unchanged: Boolean,
    )

    /**
     * Pure diff-merge: reuses cached YouTube matches for any track already present by
     * `spotifyId`, and returns only the indices that still need matching.
     */
    internal fun mergeEntries(
        previous: List<CachedTrackEntry>,
        fresh: List<SpotifyTrack>,
        retryMissing: Boolean = false,
    ): MergeResult {
        val reused = HashMap<String, CachedTrackEntry>(previous.size)
        for (entry in previous) {
            if (entry.matched != null || (!retryMissing && entry.missing)) {
                reused.putIfAbsent(entry.spotifyId, entry)
            }
        }
        val entries = ArrayList<CachedTrackEntry>(fresh.size)
        val pending = ArrayList<Int>()
        for (index in fresh.indices) {
            val track = fresh[index]
            val prior = reused[track.id]
            val entry = CachedTrackEntry(
                spotifyId = track.id,
                title = track.title,
                artist = track.artist,
                album = track.album,
                durationMs = track.durationMs,
                imageUrl = track.imageUrl,
                matched = prior?.matched,
                missing = !retryMissing && prior?.matched == null && prior?.missing == true,
            )
            entries += entry
            if (entry.matched == null && !entry.missing) pending += index
        }
        val sameOrder = previous.size == fresh.size &&
            previous.indices.all { previous[it].spotifyId == fresh[it].id }
        val unchanged = sameOrder && pending.isEmpty()
        return MergeResult(entries, pending, unchanged)
    }

    private fun beginSyncing(browseId: String) {
        synchronized(syncingLock) {
            val count = (syncingCounts[browseId] ?: 0) + 1
            syncingCounts[browseId] = count
            if (count == 1) _syncing.value = _syncing.value + browseId
        }
    }

    private fun endSyncing(browseId: String) {
        synchronized(syncingLock) {
            val next = (syncingCounts[browseId] ?: 1) - 1
            if (next <= 0) {
                syncingCounts.remove(browseId)
                _syncing.value = _syncing.value - browseId
            } else {
                syncingCounts[browseId] = next
            }
        }
    }

    private fun lock(key: PlaylistKey): Any = locks.computeIfAbsent(key) { Any() }

    private fun cacheDir(context: Context): File =
        File(context.filesDir, "spotify_snapshots").apply { mkdirs() }

    internal fun menuFile(dir: File, accountKey: String): File =
        File(dir, "menu_$accountKey.json")

    internal fun playlistFile(dir: File, accountKey: String, playlistId: String): File =
        File(dir, "pl_${sha256("$accountKey\u0000$playlistId").take(32)}.json")

    internal fun readMenuFromDisk(dir: File, accountKey: String): Pair<List<SpotifyPlaylist>, Long>? {
        val file = menuFile(dir, accountKey)
        if (!file.exists() || file.length() <= 0L || file.length() > MAX_SNAPSHOT_BYTES) return null
        return runCatching {
            val raw = AtomicFile(file).openRead().bufferedReader().use { it.readText() }
            val stored = json.decodeFromString<StoredMenu>(raw)
            if (stored.schema != SCHEMA || stored.accountKey != accountKey) return null
            stored.playlists.map { it.toModel() } to stored.checkedAt
        }.getOrNull()
    }

    private val Pair<List<SpotifyPlaylist>, Long>.playlists get() = first
    private val Pair<List<SpotifyPlaylist>, Long>.checkedAt get() = second

    internal fun writeMenuToDisk(dir: File, accountKey: String, playlists: List<SpotifyPlaylist>, checkedAt: Long) {
        val raw = json.encodeToString(
            StoredMenu(
                accountKey = accountKey,
                checkedAt = checkedAt,
                playlists = playlists.map(StoredPlaylist::from),
            ),
        )
        val bytes = raw.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_SNAPSHOT_BYTES) return
        val atomic = AtomicFile(menuFile(dir, accountKey))
        val out = atomic.startWrite()
        try {
            out.write(bytes)
            atomic.finishWrite(out)
        } catch (e: Exception) {
            atomic.failWrite(out)
            throw e
        }
    }

    private fun readPlaylistLocked(dir: File, key: PlaylistKey): PlaylistSnapshot? {
        synchronized(memoryLock) { memory[key] }?.let { return it }
        val file = playlistFile(dir, key.accountKey, key.playlistId)
        if (!file.exists() || file.length() <= 0L || file.length() > MAX_SNAPSHOT_BYTES) return null
        return runCatching {
            val raw = AtomicFile(file).openRead().bufferedReader().use { it.readText() }
            val stored = json.decodeFromString<StoredPlaylistSnapshot>(raw)
            if (stored.schema != SCHEMA || stored.accountKey != key.accountKey ||
                stored.playlistId != key.playlistId
            ) return null
            val snapshot = PlaylistSnapshot(
                playlistId = stored.playlistId,
                title = stored.title,
                subtitle = stored.subtitle,
                coverUrl = stored.coverUrl,
                checkedAt = stored.checkedAt,
                entries = stored.entries,
            )
            synchronized(memoryLock) { memory[key] = snapshot }
            file.setLastModified(System.currentTimeMillis())
            snapshot
        }.getOrNull()
    }

    private fun writePlaylistLocked(dir: File, key: PlaylistKey, snapshot: PlaylistSnapshot) {
        val raw = json.encodeToString(
            StoredPlaylistSnapshot(
                accountKey = key.accountKey,
                playlistId = key.playlistId,
                title = snapshot.title,
                subtitle = snapshot.subtitle,
                coverUrl = snapshot.coverUrl,
                checkedAt = snapshot.checkedAt,
                entries = snapshot.entries,
            ),
        )
        val bytes = raw.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_SNAPSHOT_BYTES) return
        val atomic = AtomicFile(playlistFile(dir, key.accountKey, key.playlistId))
        val out = atomic.startWrite()
        try {
            out.write(bytes)
            atomic.finishWrite(out)
            synchronized(memoryLock) { memory[key] = snapshot }
        } catch (e: Exception) {
            atomic.failWrite(out)
            throw e
        }
        prune(dir)
    }

    private fun prune(dir: File) {
        val now = System.currentTimeMillis()
        val files = dir.listFiles()?.filter { it.isFile && it.name.startsWith("pl_") }.orEmpty()
            .sortedBy { it.lastModified() }
        var totalBytes = files.sumOf { it.length() }
        for (file in files) {
            val expired = now - file.lastModified() > MAX_IDLE_MS
            if (!expired && totalBytes <= MAX_DISK_BYTES) break
            val len = file.length()
            if (file.delete()) totalBytes -= len
        }
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
