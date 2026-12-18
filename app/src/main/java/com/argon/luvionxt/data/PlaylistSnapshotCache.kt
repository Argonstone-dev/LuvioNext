package com.argon.luvionxt.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.argon.luvionxt.auth.AuthStore
import com.argon.luvionxt.data.model.ArtistRef
import com.argon.luvionxt.data.model.LibraryState
import com.argon.luvionxt.data.model.PlaybackSourceType
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.playlist.PlaylistIndexBuilder
import com.argon.luvionxt.data.playlist.preservePlaylistAddedOrder
import com.argon.luvionxt.data.playlist.comparePlaylistSnapshots
import com.argon.luvionxt.data.playlist.PlaylistMetadata
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Durable playlist-only cache. Stores track metadata, never signed streaming URLs,
 * continuation tokens or cookies. The key includes the Google account and channel.
 *
 * Network pagination is detached from the detail-screen lifecycle: dismissing a
 * playlist or starting playback cannot invalidate a completed background scan.
 */
object PlaylistSnapshotCache {
    private const val TAG = "PlaylistSnapshotCache"
    const val REVALIDATE_AFTER_MS = 6L * 60 * 60 * 1000
    private const val METADATA_PROBE_AFTER_MS = 10L * 1000
    private const val RETURN_FULL_CHECK_COOLDOWN_MS = 15L * 1000
    private const val RECENT_DAYS = 7L
    private const val MAX_IDLE_MS = 30L * 24 * 60 * 60 * 1000
    private const val MAX_CACHE_BYTES = 96L * 1024 * 1024
    private const val MAX_SNAPSHOT_BYTES = 24L * 1024 * 1024
    private const val DEFAULT_MAX_MEMORY_ENTRIES = 16
    private const val MAX_SCAN_PAGES = 200
    private const val INTER_PAGE_DELAY_MS = 150L
    private const val WORK_NAME = "youtube_playlist_snapshot_sync"
    private const val SCHEMA = 1

    data class Snapshot(
        val songs: List<Song>,
        val checkedAt: Long,
        val title: String? = null,
        val subtitle: String? = null,
        val thumbnailUrl: String? = null,
        val owned: Boolean? = null,
        val library: LibraryState? = null,
    )
    data class Update(
        val listener: String,
        val browseId: String,
        val songs: List<Song>,
        val continuation: String?,
        val complete: Boolean,
        val owned: Boolean?,
        // Metadata is only authoritative after a complete successful scan.
        val title: String? = null,
        val subtitle: String? = null,
        val thumbnailUrl: String? = null,
        val library: LibraryState? = null,
        val addedVideoIds: Set<String> = emptySet(),
        val removedVideoIds: Set<String> = emptySet(),
    )
    private data class Key(val listener: String, val browseId: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var maxMemoryEntries = DEFAULT_MAX_MEMORY_ENTRIES
    private val memoryLock = Any()
    private val memory = object : LinkedHashMap<Key, Snapshot>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Snapshot>): Boolean =
            size > maxMemoryEntries
    }
    private val locks = ConcurrentHashMap<Key, Any>()
    /**
     * Pending optimistic/confirmed library-state overrides per playlist so toggling +/✓
     * during an active multi-page sync never discards the sync or flickers back to stale state.
     */
    private val libraryOverrides = ConcurrentHashMap<Key, LibraryState>()

    /** Records an optimistic library toggle immediately before the network call starts. */
    fun setPendingLibraryState(listener: String, browseId: String, library: LibraryState) {
        libraryOverrides[Key(listener, browseId)] = library
    }

    /** Clears an optimistic library toggle if the network call fails and matches [expected]. */
    fun clearPendingLibraryState(listener: String, browseId: String, expected: LibraryState) {
        libraryOverrides.remove(Key(listener, browseId), expected)
    }

    internal fun effectiveLibraryState(
        listener: String,
        browseId: String,
        serverLibrary: LibraryState?,
        cachedLibrary: LibraryState?,
    ): LibraryState? = libraryOverrides[Key(listener, browseId)] ?: serverLibrary ?: cachedLibrary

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

    private fun memoryGet(key: Key): Snapshot? = synchronized(memoryLock) { memory[key] }
    private fun memoryPut(key: Key, snapshot: Snapshot) {
        synchronized(memoryLock) { memory[key] = snapshot }
    }
    private fun memoryRemove(key: Key) {
        synchronized(memoryLock) { memory.remove(key) }
    }
    private val revisions = ConcurrentHashMap<Key, AtomicLong>()
    private val jobs = ConcurrentHashMap<Key, Job>()
    private val lastMetadataProbe = ConcurrentHashMap<Key, Long>()
    private val lastReturnFullCheck = ConcurrentHashMap<Key, Long>()
    private val updatesFlow = MutableSharedFlow<Update>(
        extraBufferCapacity = 128,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val updates = updatesFlow.asSharedFlow()
    private val syncingLock = Any()
    private val syncingCounts = HashMap<String, Int>()
    private val _syncing = MutableStateFlow<Set<String>>(emptySet())
    val syncingBrowseIds: StateFlow<Set<String>> = _syncing.asStateFlow()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

    fun isPlaylist(browseId: String): Boolean = browseId.startsWith("VL")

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

    /** Clears probe cooldowns when returning from another app (e.g., YouTube Music). */
    fun onAppForegroundReturn() {
        lastMetadataProbe.clear()
    }

    fun schedule(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.UNMETERED)
            .build()
        val work = PeriodicWorkRequestBuilder<PlaylistSnapshotWorker>(12, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, work,
        )
    }

    suspend fun read(context: Context, listener: String, browseId: String): Snapshot? =
        withContext(Dispatchers.IO) {
            val key = Key(listener, browseId)
            synchronized(lock(key)) { readLocked(context, key) }
        }

    /**
     * Only one continuation walk per account/profile/playlist. Cached pages
     * remain visible until the entire replacement snapshot has succeeded.
     */
    fun requestSync(
        context: Context,
        listener: String,
        browseId: String,
        firstPage: YtMusicRepository.SongPage? = null,
        force: Boolean = false,
        checkOnReturn: Boolean = false,
    ): Job {
        val key = Key(listener, browseId)
        synchronized(jobs) {
            jobs[key]?.takeIf { it.isActive }?.let { return it }
            val appContext = context.applicationContext
            val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                try {
                    sync(appContext, key, firstPage, force, checkOnReturn)
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel // Cancellation is cooperative, never an error to swallow.
                } catch (error: Exception) {
                    // Keep the last complete snapshot and avoid an uncaught
                    // exception from a fire-and-forget synchronization job.
                    Log.w(TAG, "Playlist sync failed; keeping existing cache", error)
                }
            }
            jobs[key] = job
            job.invokeOnCompletion { jobs.remove(key, job) }
            job.start()
            return job
        }
    }

    private suspend fun sync(
        context: Context,
        key: Key,
        firstPage: YtMusicRepository.SongPage?,
        force: Boolean,
        checkOnReturn: Boolean,
    ) {
        if (activeListener(context) != key.listener) return
        val cached = read(context, key.listener, key.browseId)
        // Only throttle the costly app-return full scan. The Library feed,
        // ordinary metadata probes, manual refresh and six-hour verification
        // remain independent. Same-playlist active jobs already deduplicate.
        val now = System.currentTimeMillis()
        if (checkOnReturn && !force && cached != null &&
            now - cached.checkedAt in 0L until REVALIDATE_AFTER_MS
        ) {
            if (!PlaylistMetadata.shouldRunReturnCheck(
                    now, lastReturnFullCheck[key], RETURN_FULL_CHECK_COOLDOWN_MS
                )
            ) return
            lastReturnFullCheck[key] = now
        }
        val startedRevision = revision(key).get()
        // Short-circuit before marking syncing when probe cooldown hasn't elapsed.
        val probeEligible = !force && firstPage == null && cached != null &&
            System.currentTimeMillis() - cached.checkedAt < REVALIDATE_AFTER_MS
        if (probeEligible) {
            val probeNow = System.currentTimeMillis()
            val last = lastMetadataProbe[key] ?: 0L
            if (!checkOnReturn && probeNow - last < METADATA_PROBE_AFTER_MS) return
            // Record the attempt before calling the network. A failed request
            // must not cause another request on every rapid re-open.
            lastMetadataProbe[key] = probeNow
        }
        beginSyncing(key.browseId)
        try {
            syncNetwork(context, key, cached, startedRevision, firstPage, probeEligible, checkOnReturn)
        } finally {
            endSyncing(key.browseId)
        }
    }

    private suspend fun syncNetwork(
        context: Context,
        key: Key,
        cached: Snapshot?,
        startedRevision: Long,
        firstPage: YtMusicRepository.SongPage?,
        probeEligible: Boolean,
        checkOnReturn: Boolean,
    ) {
        var firstPageToScan = firstPage
        if (probeEligible && cached != null) {
            val probe = YtMusicRepository.browseSongs(key.browseId).getOrNull()
            if (probe == null) {
                Log.d(TAG, "Playlist metadata probe failed; keeping complete cached songs")
                return
            }
            val metadataChanged = PlaylistMetadata.hasChanged(cached.songs, probe.header?.subtitle)
            val firstPageChanged = PlaylistMetadata.firstPageChanged(
                cached.songs, probe.songs, hasContinuation = probe.continuation != null,
            )
            val headerArtChanged = probe.header?.thumbnailUrl?.takeIf(String::isNotBlank)
                ?.let { it != cached.thumbnailUrl } == true
            val headerTitleChanged = probe.header?.title?.takeIf(String::isNotBlank)
                ?.let { it != cached.title } == true
            val headerSubtitleChanged = probe.header?.subtitle?.takeIf(String::isNotBlank)
                ?.let { it != cached.subtitle } == true
            val headerLibrary = effectiveLibraryState(key.listener, key.browseId, probe.library, cached.library)
            val headerLibraryChanged = headerLibrary != cached.library

            if (!checkOnReturn && !metadataChanged && !firstPageChanged) {
                // Even if track list is unchanged, apply refreshed collage art / title / subtitle / library from Page 1.
                if (headerArtChanged || headerTitleChanged || headerSubtitleChanged || headerLibraryChanged) {
                    val refreshed = cached.copy(
                        title = probe.header?.title?.takeIf(String::isNotBlank) ?: cached.title,
                        subtitle = probe.header?.subtitle?.takeIf(String::isNotBlank) ?: cached.subtitle,
                        thumbnailUrl = probe.header?.thumbnailUrl?.takeIf(String::isNotBlank) ?: cached.thumbnailUrl,
                        owned = probe.owned ?: cached.owned,
                        library = headerLibrary,
                    )
                    val written = withContext(Dispatchers.IO) {
                        synchronized(lock(key)) {
                            if (startedRevision != revision(key).get() ||
                                activeListener(context) != key.listener) false
                            else {
                                writeLocked(context, key, refreshed)
                                true
                            }
                        }
                    }
                    if (written) {
                        updatesFlow.emit(Update(
                            key.listener, key.browseId, refreshed.songs, continuation = null,
                            complete = true, owned = refreshed.owned,
                            title = refreshed.title, subtitle = refreshed.subtitle,
                            thumbnailUrl = refreshed.thumbnailUrl,
                            library = refreshed.library,
                        ))
                    }
                }
                Log.d(TAG, "Playlist unchanged on Page 1; retaining cache")
                return
            }

            // Fast path: merge Page 1 onto the existing cached tail immediately so newly
            // liked/added/removed songs appear in < 0.5 s without waiting for all pages.
            if (firstPageChanged || metadataChanged) {
                val headMerge = PlaylistMetadata.mergeFirstPage(
                    cached = cached.songs,
                    fetchedFirstPage = probe.songs,
                    hasContinuation = probe.continuation != null,
                )
                if (headMerge.anchored) {
                    val headDated = preservePlaylistAddedOrder(cached.songs, headMerge.merged)
                    val headSnapshot = Snapshot(
                        songs = headDated,
                        checkedAt = if (headMerge.complete) System.currentTimeMillis() else cached.checkedAt,
                        title = probe.header?.title?.takeIf(String::isNotBlank) ?: cached.title,
                        subtitle = probe.header?.subtitle?.takeIf(String::isNotBlank) ?: cached.subtitle,
                        thumbnailUrl = probe.header?.thumbnailUrl?.takeIf(String::isNotBlank) ?: cached.thumbnailUrl,
                        owned = probe.owned ?: cached.owned,
                        library = effectiveLibraryState(key.listener, key.browseId, probe.library, cached.library),
                    )
                    val headDelta = withContext(Dispatchers.IO) {
                        synchronized(lock(key)) {
                            if (startedRevision != revision(key).get() ||
                                activeListener(context) != key.listener) null
                            else {
                                val previous = readLocked(context, key)
                                val prevIds = previous?.songs?.mapTo(HashSet()) { it.videoId }.orEmpty()
                                val nextIds = headDated.mapTo(HashSet()) { it.videoId }
                                val visibleChange = previous == null ||
                                    comparePlaylistSnapshots(previous.songs, headDated).changed ||
                                    previous.owned != headSnapshot.owned ||
                                    previous.title != headSnapshot.title ||
                                    previous.subtitle != headSnapshot.subtitle ||
                                    previous.thumbnailUrl != headSnapshot.thumbnailUrl ||
                                    previous.library != headSnapshot.library
                                writeLocked(context, key, headSnapshot)
                                Triple(visibleChange, nextIds - prevIds, prevIds - nextIds)
                            }
                        }
                    }
                    if (headDelta != null && headDelta.first) {
                        Log.d(TAG, "Fast Page-1 head-merge updated visible playlist")
                        updatesFlow.emit(Update(
                            key.listener, key.browseId, headSnapshot.songs, continuation = null,
                            complete = true, owned = headSnapshot.owned,
                            title = headSnapshot.title,
                            subtitle = headSnapshot.subtitle,
                            thumbnailUrl = headSnapshot.thumbnailUrl,
                            library = headSnapshot.library,
                            addedVideoIds = headDelta.second,
                            removedVideoIds = headDelta.third,
                        ))
                    }
                    val summary = PlaylistMetadata.fromHeader(probe.header?.subtitle)
                    val countMatches = summary.count == null || summary.count == headDated.size
                    if (headMerge.complete || (!checkOnReturn && countMatches)) {
                        if (headMerge.complete && checkOnReturn) {
                            lastReturnFullCheck[key] = System.currentTimeMillis()
                        }
                        return
                    }
                }
            }

            if (checkOnReturn && !metadataChanged && !firstPageChanged) {
                Log.d(TAG, "External return: verifying complete playlist for deeper edits")
            } else {
                Log.d(TAG, "Playlist change detected; continuing complete background refresh")
            }
            firstPageToScan = probe // Reuse the first page; never fetch it twice.
        }
        val first = firstPageToScan ?: YtMusicRepository.browseSongs(key.browseId).getOrNull() ?: return
        val builder = PlaylistIndexBuilder()
        if (!builder.addPage(first.songs, first.continuation)) return

        // Only first-time loads stream partial rows to the UI; an existing full
        // cache must never be replaced by a partial refresh or a failed scan.
        val progressive = cached == null
        if (progressive) updatesFlow.emit(Update(
            key.listener, key.browseId, builder.progress(), first.continuation,
            complete = false, owned = first.owned,
        ))
        var token = first.continuation
        var pages = 1
        while (token != null) {
            if (activeListener(context) != key.listener) return
            if (pages++ >= MAX_SCAN_PAGES) return
            delay(INTER_PAGE_DELAY_MS)
            val page = YtMusicRepository.moreSongs(token).getOrNull() ?: return
            if (!builder.addPage(page.songs, page.continuation)) return
            token = page.continuation
            if (progressive) updatesFlow.emit(Update(
                key.listener, key.browseId, builder.progress(), token,
                complete = false, owned = first.owned,
            ))
        }
        val complete = builder.completeSnapshot() ?: return
        val dated = preservePlaylistAddedOrder(cached?.songs, complete)
        val newSnapshot = Snapshot(
            songs = dated,
            checkedAt = System.currentTimeMillis(),
            title = first.header?.title ?: cached?.title,
            subtitle = first.header?.subtitle ?: cached?.subtitle,
            thumbnailUrl = first.header?.thumbnailUrl ?: cached?.thumbnailUrl,
            owned = first.owned ?: cached?.owned,
            library = effectiveLibraryState(key.listener, key.browseId, first.library, cached?.library),
        )
        val changeResult = withContext(Dispatchers.IO) {
            synchronized(lock(key)) {
                if (startedRevision != revision(key).get() ||
                    activeListener(context) != key.listener) null
                else {
                    // Persist the successful check time, but don't ask the UI to
                    // rebuild the full playlist when nothing visible changed.
                    val previous = readLocked(context, key)
                    val prevIds = previous?.songs?.mapTo(HashSet()) { it.videoId }.orEmpty()
                    val nextIds = dated.mapTo(HashSet()) { it.videoId }
                    val visibleChange = previous == null ||
                        comparePlaylistSnapshots(previous.songs, dated).changed ||
                        previous.owned != newSnapshot.owned ||
                        previous.title != newSnapshot.title ||
                        previous.subtitle != newSnapshot.subtitle ||
                        previous.thumbnailUrl != newSnapshot.thumbnailUrl ||
                        previous.library != newSnapshot.library
                    writeLocked(context, key, newSnapshot)
                    Triple(visibleChange, nextIds - prevIds, prevIds - nextIds)
                }
            }
        }
        // Use the time of successful verification, not only its start:
        // long playlists should not trigger another full scan immediately.
        if (changeResult != null && checkOnReturn) lastReturnFullCheck[key] = System.currentTimeMillis()
        if (changeResult != null && changeResult.first) {
            Log.d(TAG, "Complete playlist refresh changed visible content")
            updatesFlow.emit(Update(
                key.listener, key.browseId, newSnapshot.songs, continuation = null,
                complete = true, owned = newSnapshot.owned,
                title = newSnapshot.title,
                subtitle = newSnapshot.subtitle,
                thumbnailUrl = newSnapshot.thumbnailUrl,
                library = newSnapshot.library,
                addedVideoIds = changeResult.second,
                removedVideoIds = changeResult.third,
            ))
        } else if (changeResult != null) {
            Log.d(TAG, "Complete playlist verified; no visible changes")
        }
    }

    /**
     * Applies a confirmed local edit immediately to memory + disk without forcing a
     * full 200-page reload on next open (clears only the short Page-1 probe cooldown).
     */
    fun mutate(
        context: Context,
        listener: String,
        browseId: String,
        forceFullRecheck: Boolean = false,
        transform: (List<Song>) -> List<Song>,
    ): Job {
        val key = Key(listener, browseId)
        revision(key).incrementAndGet()
        lastMetadataProbe.remove(key)
        return scope.launch {
            if (activeListener(context) != key.listener) return@launch
            val current: Snapshot
            val updated: Snapshot
            val addedIds: Set<String>
            val removedIds: Set<String>
            synchronized(lock(key)) {
                current = readLocked(context, key) ?: return@launch
                val nextSongs = preservePlaylistAddedOrder(current.songs, transform(current.songs))
                val prevIds = current.songs.mapTo(HashSet()) { it.videoId }
                val nextIds = nextSongs.mapTo(HashSet()) { it.videoId }
                addedIds = nextIds - prevIds
                removedIds = prevIds - nextIds
                updated = current.copy(
                    songs = nextSongs,
                    checkedAt = if (forceFullRecheck) 0L else current.checkedAt,
                )
                writeLocked(context, key, updated)
            }
            updatesFlow.emit(Update(
                listener = listener,
                browseId = browseId,
                songs = updated.songs,
                continuation = null,
                complete = true,
                owned = updated.owned,
                title = updated.title,
                subtitle = updated.subtitle,
                thumbnailUrl = updated.thumbnailUrl,
                library = updated.library,
                addedVideoIds = addedIds,
                removedVideoIds = removedIds,
            ))
        }
    }

    /** Convenience mutator for background services (e.g. PlaybackService) using the active account. */
    fun mutateActive(
        context: Context,
        browseId: String,
        transform: (List<Song>) -> List<Song>,
    ): Job? {
        val listener = activeListener(context) ?: return null
        return mutate(context, listener, browseId, forceFullRecheck = false, transform = transform)
    }

    /** Updates cached playlist header metadata (e.g. rename) without reloading songs. */
    fun updateMetadata(
        context: Context,
        listener: String,
        browseId: String,
        title: String? = null,
        subtitle: String? = null,
        thumbnailUrl: String? = null,
    ): Job {
        val key = Key(listener, browseId)
        revision(key).incrementAndGet()
        return scope.launch {
            if (activeListener(context) != key.listener) return@launch
            val updated: Snapshot
            synchronized(lock(key)) {
                val current = readLocked(context, key) ?: return@launch
                updated = current.copy(
                    title = title ?: current.title,
                    subtitle = subtitle ?: current.subtitle,
                    thumbnailUrl = thumbnailUrl ?: current.thumbnailUrl,
                )
                writeLocked(context, key, updated)
            }
            updatesFlow.emit(Update(
                listener = listener,
                browseId = browseId,
                songs = updated.songs,
                continuation = null,
                complete = true,
                owned = updated.owned,
                title = updated.title,
                subtitle = updated.subtitle,
                thumbnailUrl = updated.thumbnailUrl,
                library = updated.library,
            ))
        }
    }

    /**
     * Persists a confirmed Add/Remove Library toggle immediately into the cached snapshot
     * without bumping the sync revision, so an in-flight multi-page load is never discarded.
     */
    fun updateLibraryState(
        context: Context,
        listener: String,
        browseId: String,
        library: LibraryState,
    ): Job {
        val key = Key(listener, browseId)
        libraryOverrides[key] = library
        return scope.launch {
            if (activeListener(context) != key.listener) return@launch
            val updated: Snapshot
            synchronized(lock(key)) {
                val current = readLocked(context, key)
                if (current == null) {
                    // First-load sync has not finished writing yet; leave libraryOverrides intact
                    // so the completing sync persists this confirmed state automatically.
                    return@launch
                }
                if (current.library == library) {
                    libraryOverrides.remove(key, library)
                    return@launch
                }
                updated = current.copy(library = library)
                writeLocked(context, key, updated)
                libraryOverrides.remove(key, library)
            }
            updatesFlow.emit(Update(
                listener = listener,
                browseId = browseId,
                songs = updated.songs,
                continuation = null,
                complete = true,
                owned = updated.owned,
                title = updated.title,
                subtitle = updated.subtitle,
                thumbnailUrl = updated.thumbnailUrl,
                library = updated.library,
            ))
        }
    }

    /** Seeds a newly created playlist directly into cache so its first open is instant. */
    fun seed(
        context: Context,
        listener: String,
        browseId: String,
        songs: List<Song>,
        title: String? = null,
        subtitle: String? = null,
        thumbnailUrl: String? = null,
        owned: Boolean = true,
    ): Job {
        val key = Key(listener, browseId)
        revision(key).incrementAndGet()
        return scope.launch {
            if (activeListener(context) != key.listener) return@launch
            val dated = preservePlaylistAddedOrder(null, songs)
            val snapshot = Snapshot(
                songs = dated,
                checkedAt = System.currentTimeMillis(),
                title = title,
                subtitle = subtitle,
                thumbnailUrl = thumbnailUrl,
                owned = owned,
            )
            synchronized(lock(key)) {
                writeLocked(context, key, snapshot)
            }
            updatesFlow.emit(Update(
                listener = listener,
                browseId = browseId,
                songs = snapshot.songs,
                continuation = null,
                complete = true,
                owned = snapshot.owned,
                title = snapshot.title,
                subtitle = snapshot.subtitle,
                thumbnailUrl = snapshot.thumbnailUrl,
            ))
        }
    }

    fun remove(context: Context, listener: String, browseId: String) {
        val key = Key(listener, browseId)
        revision(key).incrementAndGet()
        lastMetadataProbe.remove(key)
        lastReturnFullCheck.remove(key)
        scope.launch {
            synchronized(lock(key)) {
                memoryRemove(key)
                AtomicFile(fileFor(context, key)).delete()
            }
        }
    }

    suspend fun recentlyOpened(context: Context, listener: String): List<String> =
        withContext(Dispatchers.IO) {
            val dir = cacheDirectory(context)
            val now = System.currentTimeMillis()
            dir.listFiles().orEmpty()
                .filter { it.isFile && now - it.lastModified() <= RECENT_DAYS * 24 * 60 * 60 * 1000 }
                .sortedByDescending(File::lastModified)
                .mapNotNull { file ->
                    runCatching {
                        if (file.length() > MAX_SNAPSHOT_BYTES) return@runCatching null
                        val parsed = json.decodeFromString<StoredSnapshot>(
                            AtomicFile(file).openRead().bufferedReader().use { it.readText() },
                        )
                        parsed.browseId.takeIf { parsed.schema == SCHEMA && parsed.listener == listener }
                    }.getOrNull()
                }
                .distinct().take(2)
        }

    private fun activeListener(context: Context): String? {
        val auth = AuthStore(context.applicationContext)
        val account = auth.activeSession?.accountId ?: return "anonymous"
        val profile = auth.activeProfileId ?: return null
        return "$account:$profile"
    }

    private fun lock(key: Key): Any = locks.computeIfAbsent(key) { Any() }
    private fun revision(key: Key) = revisions.computeIfAbsent(key) { AtomicLong() }

    internal fun encodeSnapshotJson(listener: String, browseId: String, snapshot: Snapshot): String =
        json.encodeToString(
            StoredSnapshot(
                listener = listener,
                browseId = browseId,
                checkedAt = snapshot.checkedAt,
                title = snapshot.title,
                subtitle = snapshot.subtitle,
                thumbnailUrl = snapshot.thumbnailUrl,
                owned = snapshot.owned,
                libraryPlaylistId = snapshot.library?.playlistId,
                librarySaved = snapshot.library?.saved,
                songs = snapshot.songs.map(StoredSong::from),
            ),
        )

    internal fun decodeSnapshotJson(raw: String, expectedListener: String, expectedBrowseId: String): Snapshot? {
        val stored = json.decodeFromString<StoredSnapshot>(raw)
        if (stored.schema != SCHEMA || stored.listener != expectedListener ||
            stored.browseId != expectedBrowseId
        ) return null
        val decoded = stored.songs.map { it.toSong() }
        val ordered = if (decoded.any { it.playlistAddedOrdinal == null }) {
            preservePlaylistAddedOrder(decoded, decoded)
        } else decoded
        val library = stored.libraryPlaylistId?.takeIf(String::isNotBlank)?.let { id ->
            stored.librarySaved?.let { saved -> LibraryState(id, saved) }
        }
        return Snapshot(
            songs = ordered,
            checkedAt = stored.checkedAt,
            title = stored.title,
            subtitle = stored.subtitle,
            thumbnailUrl = stored.thumbnailUrl,
            owned = stored.owned,
            library = library,
        )
    }

    private fun readLocked(context: Context, key: Key): Snapshot? {
        memoryGet(key)?.let { return it }
        val file = fileFor(context, key)
        if (!file.exists() || (file.length() <= 0L || file.length() > MAX_SNAPSHOT_BYTES)) return null
        return runCatching {
            val raw = AtomicFile(file).openRead().bufferedReader().use { it.readText() }
            val snapshot = decodeSnapshotJson(raw, key.listener, key.browseId) ?: return null
            memoryPut(key, snapshot)
            file.setLastModified(System.currentTimeMillis())
            snapshot
        }.getOrNull()
    }

    private fun writeLocked(context: Context, key: Key, snapshot: Snapshot) {
        val raw = encodeSnapshotJson(key.listener, key.browseId, snapshot)
        val bytes = raw.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_SNAPSHOT_BYTES) return
        val atomic = AtomicFile(fileFor(context, key))
        val output = atomic.startWrite()
        try {
            output.write(bytes)
            atomic.finishWrite(output)
            memoryPut(key, snapshot)
        } catch (e: Exception) {
            atomic.failWrite(output)
            throw e
        }
        prune(context)
    }

    private fun fileFor(context: Context, key: Key): File {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest((key.listener + "\u0000" + key.browseId).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(cacheDirectory(context), "$hash.json")
    }
    private fun cacheDirectory(context: Context) =
        File(context.filesDir, "playlist-snapshots").apply { mkdirs() }

    private fun prune(context: Context) {
        val files = cacheDirectory(context).listFiles().orEmpty()
            .filter { it.isFile }.sortedByDescending(File::lastModified)
        val now = System.currentTimeMillis()
        var size = 0L
        files.forEach { file ->
            size += file.length()
            if (now - file.lastModified() > MAX_IDLE_MS || size > MAX_CACHE_BYTES) {
                file.delete()
            }
        }
    }

    @Serializable
    private data class StoredSnapshot(
        val schema: Int = SCHEMA,
        val listener: String,
        val browseId: String,
        val checkedAt: Long,
        val title: String? = null,
        val subtitle: String? = null,
        val thumbnailUrl: String? = null,
        val owned: Boolean? = null,
        val libraryPlaylistId: String? = null,
        val librarySaved: Boolean? = null,
        val songs: List<StoredSong>,
    )
    @Serializable
    private data class StoredArtist(val name: String, val browseId: String? = null)

    @Serializable
    private data class StoredSong(
        val videoId: String,
        val title: String,
        val artist: String,
        val thumbnailUrl: String? = null,
        val durationText: String? = null,
        val artistId: String? = null,
        val artists: List<StoredArtist> = emptyList(),
        val albumId: String? = null,
        val albumName: String? = null,
        val isVideo: Boolean = false,
        val isVideoOrigin: Boolean = false,
        val setVideoId: String? = null,
        val playlistAddedOrdinal: Long? = null,
        val trackNumber: Int? = null,
        val sourceQuality: String? = null,
        val sourceHiRes: Boolean = false,
        val isExplicit: Boolean? = null,
        val playbackSource: String? = null,
        val playbackSourceType: String? = null,
        val playbackSourceId: String? = null,
    ) {
        fun toSong(): Song = Song(
            videoId = videoId, title = title, artist = artist, thumbnailUrl = thumbnailUrl,
            durationText = durationText, artistId = artistId,
            artists = artists.map { ArtistRef(it.name, it.browseId) },
            albumId = albumId, albumName = albumName, isVideo = isVideo,
            isVideoOrigin = isVideoOrigin, setVideoId = setVideoId,
            playlistAddedOrdinal = playlistAddedOrdinal,
            trackNumber = trackNumber, sourceQuality = sourceQuality, sourceHiRes = sourceHiRes,
            isExplicit = isExplicit, playbackSource = playbackSource,
            playbackSourceType = playbackSourceType?.let {
                runCatching { PlaybackSourceType.valueOf(it) }.getOrNull()
            },
            playbackSourceId = playbackSourceId,
        )
        companion object {
            fun from(song: Song): StoredSong = StoredSong(
                videoId = song.videoId, title = song.title, artist = song.artist,
                thumbnailUrl = song.thumbnailUrl, durationText = song.durationText,
                artistId = song.artistId,
                artists = song.artists.map { StoredArtist(it.name, it.browseId) },
                albumId = song.albumId, albumName = song.albumName, isVideo = song.isVideo,
                isVideoOrigin = song.isVideoOrigin, setVideoId = song.setVideoId,
                playlistAddedOrdinal = song.playlistAddedOrdinal,
                trackNumber = song.trackNumber, sourceQuality = song.sourceQuality,
                sourceHiRes = song.sourceHiRes, isExplicit = song.isExplicit,
                playbackSource = song.playbackSource,
                playbackSourceType = song.playbackSourceType?.name,
                playbackSourceId = song.playbackSourceId,
            )
        }
    }
}

/** Limited, Wi-Fi-only revalidation of recently visited playlists. No audio downloads. */
class PlaylistSnapshotWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val auth = AuthStore(applicationContext)
        val account = auth.activeSession?.accountId ?: return Result.success()
        val profile = auth.activeProfileId ?: return Result.success()
        val listener = "$account:$profile"
        PlaylistSnapshotCache.recentlyOpened(applicationContext, listener).forEach { browseId ->
            PlaylistSnapshotCache.requestSync(applicationContext, listener, browseId).join()
        }
        return Result.success()
    }
}
