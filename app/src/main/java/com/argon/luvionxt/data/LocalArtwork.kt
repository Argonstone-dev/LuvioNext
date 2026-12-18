package com.argon.luvionxt.data

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Size
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.size.Dimension
import android.graphics.Bitmap
import okio.Path.Companion.toOkioPath
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import com.argon.luvionxt.data.model.CARD_ART_PX
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.remote.EmbeddedArt
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.yield
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.buffer
import okio.source

internal fun localArtworkRevisionToken(
    modifiedMs: Long,
    sizeBytes: Long,
    sidecarSignatures: List<String>,
): String = "r3:$modifiedMs:$sizeBytes:${sidecarSignatures.joinToString()}"

internal object LocalArtwork {
    internal const val REVISION_VERSION = 3
    private const val PREFIX = "localcover:"
    private const val MAX_BYTES = 16 * 1024 * 1024
    internal val coverBaseNames = listOf("cover", "folder", "front", "albumart", "album", "artwork")
    internal val coverExtensions = setOf("jpg", "jpeg", "png", "webp")
    private val discouragedArtworkNames = listOf(
        "back", "rear", "booklet", "inside", "disc", "disk", "cd", "logo", "artist", "banner",
    )
    private val artworkDispatcher = Dispatchers.IO.limitedParallelism(2)
    private const val THUMB_PX = 256
    private const val FULL_MEDIASTORE_PX = 1200
    /** Rows and cards use the cached thumbnail; headers and the player read the full cover. */
    private const val THUMB_FETCH_MAX_PX = CARD_ART_PX

    internal fun usesThumbnail(widthPx: Int?, heightPx: Int?): Boolean =
        widthPx != null && heightPx != null && widthPx <= THUMB_FETCH_MAX_PX && heightPx <= THUMB_FETCH_MAX_PX

    internal fun cacheKey(url: String, widthPx: Int?, heightPx: Int?): String? {
        if (!url.startsWith(PREFIX)) return null
        return if (usesThumbnail(widthPx, heightPx)) "$url#thumb" else "$url#full"
    }

    /**
     * Separates cached 256 px list thumbnails (`#thumb`) from full-resolution embedded/folder
     * covers (`#full`) in Coil's memory cache so opening an Album/Artist page never reuses a
     * blurry thumbnail previously decoded for a grid card.
     */
    class Keyer : coil3.key.Keyer<coil3.Uri> {
        override fun key(data: coil3.Uri, options: Options): String? {
            val width = (options.size.width as? Dimension.Pixels)?.px
            val height = (options.size.height as? Dimension.Pixels)?.px
            return cacheKey(data.toString(), width, height)
        }
    }
    private const val THUMB_CACHE_BYTES = 256L * 1024 * 1024
    private const val THUMB_CACHE_DIR = "local-thumbnails"
    private const val TRASH_SUFFIX = ".trash-"

    @Volatile private var sharedDiskCache: DiskCache? = null
    private val cacheLock = Any()
    private const val ABSENT_COVERS_FILE = "absent-covers.txt"
    private const val MAX_ABSENT_COVERS = 50_000
    @Volatile private var absentLoaded = false
    @Volatile private var absentDirty = false
    private val absentWriteLock = Any()
    private val absentCovers = ConcurrentHashMap.newKeySet<String>()
    private val absentOrder = ArrayDeque<String>()

    private fun absentCoversFile(context: Context): File =
        File(File(context.applicationContext.cacheDir, THUMB_CACHE_DIR), ABSENT_COVERS_FILE)

    private fun ensureAbsentLoaded(context: Context) {
        if (absentLoaded) return
        val file = absentCoversFile(context)
        synchronized(cacheLock) {
            if (!absentLoaded) {
                if (file.isFile) {
                    runCatching {
                        file.bufferedReader().useLines { lines ->
                            for (line in lines) {
                                if (line.isBlank()) continue
                                if (absentCovers.size >= MAX_ABSENT_COVERS) {
                                    absentDirty = true
                                    break
                                }
                                if (absentCovers.add(line)) {
                                    absentOrder.addLast(line)
                                }
                            }
                        }
                    }
                }
                absentLoaded = true
            }
        }
    }

    private fun recordAbsentCover(context: Context, url: String) {
        ensureAbsentLoaded(context)
        synchronized(cacheLock) {
            if (absentCovers.add(url)) {
                absentOrder.addLast(url)
                while (absentCovers.size > MAX_ABSENT_COVERS) {
                    val oldest = absentOrder.removeFirstOrNull()
                    if (oldest != null) {
                        absentCovers.remove(oldest)
                    } else {
                        val it = absentCovers.iterator()
                        if (it.hasNext()) {
                            it.next()
                            it.remove()
                        } else break
                    }
                }
                absentDirty = true
            }
        }
    }

    private fun flushAbsentCovers(context: Context) {
        synchronized(absentWriteLock) {
            synchronized(cacheLock) {
                if (!absentDirty) return
                absentDirty = false
            }
            val written = runCatching {
                val file = absentCoversFile(context)
                file.parentFile?.mkdirs()
                val tmp = File(file.parentFile, "${file.name}.tmp")
                tmp.bufferedWriter().use { writer ->
                    var first = true
                    for (url in absentCovers) {
                        if (!first) writer.newLine()
                        first = false
                        writer.write(url)
                    }
                }
                if (!tmp.renameTo(file)) {
                    file.bufferedWriter().use { writer ->
                        var first = true
                        for (url in absentCovers) {
                            if (!first) writer.newLine()
                            first = false
                            writer.write(url)
                        }
                    }
                    tmp.delete()
                }
            }.isSuccess
            if (!written) {
                synchronized(cacheLock) { absentDirty = true }
            }
        }
    }

    private fun thumbnailCache(context: Context): DiskCache {
        sharedDiskCache?.let { return it }
        return synchronized(cacheLock) {
            sharedDiskCache ?: DiskCache.Builder()
                .directory(File(context.applicationContext.cacheDir, THUMB_CACHE_DIR).toOkioPath())
                .maxSizeBytes(THUMB_CACHE_BYTES)
                .build()
                .also { sharedDiskCache = it }
        }
    }

    data class SidecarCover(
        /** `"file:/path/to/cover.jpg"` or `"content://..."` */
        val source: String,
        /** Revision token combining mtime and byte length so replaced covers invalidate cache. */
        val signature: String,
    )

    fun isCoverFileName(name: String): Boolean {
        val dot = name.lastIndexOf('.')
        if (dot <= 0) return false
        val ext = name.substring(dot + 1).lowercase(Locale.ROOT)
        return ext in coverExtensions
    }

    fun coverSortOrder(name: String): Int {
        val base = name.substringBeforeLast('.').lowercase(Locale.ROOT)
        val preferred = coverBaseNames.indexOf(base)
        if (preferred >= 0) return preferred
        return if (discouragedArtworkNames.any { token -> base.contains(token) }) 1_000 else 100
    }

    fun decorate(
        songs: List<Song>,
        prediscoveredCovers: Map<String, List<SidecarCover>> = emptyMap(),
    ): List<Song> {
        val directories = songs.groupBy { it.localPath?.let { path -> File(path).parentFile?.path } }
        val covers: Map<String?, List<SidecarCover>> = directories.mapValues { (dirPath, tracks) ->
            // Suppress a shared folder cover when a directory mixes multiple distinct albums
            // or holds multiple untagged loose files, while allowing compilation albums whose
            // tracks share one album name across differing guest artists to keep cover.jpg.
            val distinctAlbums = tracks.mapNotNull {
                it.albumName?.trim()?.lowercase(Locale.ROOT)?.takeIf(String::isNotEmpty)
            }.distinct()
            val mixedLooseUntagged = tracks.size > 1 && tracks.any { it.albumName.isNullOrBlank() }
            if (dirPath == null || distinctAlbums.size > 1 || mixedLooseUntagged) {
                emptyList()
            } else {
                prediscoveredCovers[dirPath] ?: scanDirectoryCovers(File(dirPath))
            }
        }
        return songs.map { song ->
            decorateOne(song, covers[song.localPath?.let { File(it).parentFile?.path }].orEmpty())
        }
    }

    fun decorateOne(song: Song, sidecars: List<SidecarCover>): Song {
        return decorateOne(song, sidecars, mediaRevision = null)
    }

    internal fun artworkRevisionToken(
        modifiedMs: Long,
        sizeBytes: Long,
        sidecars: List<SidecarCover>,
    ): String = localArtworkRevisionToken(modifiedMs, sizeBytes, sidecars.map { it.signature })

    fun decorateOne(
        song: Song,
        sidecars: List<SidecarCover>,
        mediaRevision: FileRevisionToken?,
    ): Song {
        val media = song.localUri ?: return song
        val embedded = if (song.localPath != null) "embedded:$media|path:${song.localPath}" else "embedded:$media"
        val preferredSidecars = sidecars.filter { coverSortOrder(it.signature.substringBefore(':')) < 100 }
        val otherSidecars = sidecars - preferredSidecars.toSet()
        val preferredSources = preferredSidecars.map { it.source }
        val otherSources = otherSidecars.map { it.source }
        val mediaStoreThumb = if (media.startsWith("content://media/")) "mediastore:$media" else null
        val fallback = song.thumbnailUrl?.takeUnless { it.startsWith(PREFIX) }
        val localFile = song.localPath?.let(::File)
        val revision = mediaRevision?.let {
            artworkRevisionToken(it.modifiedMs, it.sizeBytes, sidecars)
        } ?: artworkRevisionToken(
            modifiedMs = localFile?.let { runCatching { it.lastModified() }.getOrDefault(0L) }
                ?.takeIf { it > 0L }
                ?: (song.localDateModifiedSeconds ?: 0L) * 1_000L,
            sizeBytes = localFile?.let { runCatching { it.length() }.getOrDefault(0L) } ?: 0L,
            sidecars = sidecars,
        )
        fun url(vararg sources: String?) = PREFIX +
            (listOf(revision) + sources.filterNotNull()).joinToString("|") { Uri.encode(it) }
        return song.copy(
            // A row and Now Playing belong to one exact file, so its embedded
            // sleeve wins. Album/folder tiles prefer an explicitly named shared
            // cover, then the representative track's embedded sleeve. Arbitrary
            // directory images, MediaStore thumbnails, and legacy fallbacks finish the chain.
            thumbnailUrl = url(
                embedded,
                *preferredSources.toTypedArray(),
                *otherSources.toTypedArray(),
                mediaStoreThumb,
                fallback,
            ),
            localAlbumArtwork = url(
                *preferredSources.toTypedArray(),
                embedded,
                *otherSources.toTypedArray(),
                mediaStoreThumb,
                fallback,
            ),
        )
    }

    data class FileRevisionToken(val modifiedMs: Long, val sizeBytes: Long)

    fun scanDirectoryCovers(directory: File): List<SidecarCover> = runCatching {
        if (!directory.isDirectory || !directory.canRead()) return emptyList()
        directory.listFiles()?.filter {
            it.isFile && isCoverFileName(it.name)
        }?.sortedWith(
            compareBy<File> { coverSortOrder(it.name) }
                .thenByDescending { it.length() }
                .thenBy { it.name.lowercase(Locale.ROOT) },
        )?.map { file ->
            SidecarCover(
                source = "file:${file.path}",
                signature = "${file.name}:${file.lastModified()}:${file.length()}",
            )
        }.orEmpty()
    }.getOrDefault(emptyList())

    /**
     * Covers for a file opened on its own. Only images named as covers count: its
     * folder was never scanned, so any other picture there may be unrelated.
     */
    fun decorateSingle(song: Song): Song {
        val folder = song.localPath?.let { File(it).parentFile }
        val covers = folder?.let(::scanDirectoryCovers).orEmpty()
            .filter { coverSortOrder(it.signature.substringBefore(':')) < 100 }
        return decorateOne(song, covers)
    }

    fun albumCover(tracks: List<Song>): String? =
        tracks.firstNotNullOfOrNull { it.localAlbumArtwork?.takeIf { u -> u.startsWith(PREFIX) || u.startsWith("file://") } }
            ?: tracks.firstNotNullOfOrNull { it.thumbnailUrl }

    /**
     * Reorders a `localart://` source chain so the track's own `embedded:` artwork
     * takes priority over folder sidecar images (`folder.jpg`/`cover.jpg`).
     */
    internal fun promoteEmbeddedCover(url: String): String {
        if (!url.startsWith(PREFIX)) return url
        val parts = url.removePrefix(PREFIX).split('|')
        if (parts.size < 3) return url
        val embeddedIdx = parts.indexOfFirst { it.startsWith("embedded%3A") || it.startsWith("embedded:") }
        if (embeddedIdx <= 1) return url
        val reordered = ArrayList<String>(parts.size)
        reordered.add(parts[0]) // revision token
        reordered.add(parts[embeddedIdx])
        for (i in 1 until parts.size) {
            if (i != embeddedIdx) reordered.add(parts[i])
        }
        return PREFIX + reordered.joinToString("|")
    }

    /** Evicts Coil memory cache, disk thumbnail cache, and absent-cover flags for replaced covers. */
    fun invalidateCoversFor(context: Context, urls: Collection<String>) {
        if (urls.isEmpty()) return
        val appContext = context.applicationContext
        val unique = urls.filter { it.isNotBlank() }.toSet()
        if (unique.isEmpty()) return
        synchronized(cacheLock) {
            val removed = absentCovers.removeAll(unique)
            if (removed) {
                absentOrder.removeAll(unique)
                absentDirty = true
            }
        }
        runCatching {
            val disk = thumbnailCache(appContext)
            for (u in unique) {
                disk.remove(u)
                disk.remove("$u#thumb")
                disk.remove("$u#full")
            }
        }
        runCatching {
            val mem = coil3.SingletonImageLoader.get(appContext).memoryCache ?: return@runCatching
            for (u in unique) {
                mem.remove(coil3.memory.MemoryCache.Key(u))
                mem.remove(coil3.memory.MemoryCache.Key("$u#thumb"))
                mem.remove(coil3.memory.MemoryCache.Key("$u#full"))
            }
        }
    }

    fun clearThumbnailCache(context: Context) {
        synchronized(absentWriteLock) {
            synchronized(cacheLock) {
                runCatching { sharedDiskCache?.clear() }
                sharedDiskCache = null
                absentCovers.clear()
                absentOrder.clear()
                absentLoaded = false
                absentDirty = false
                runCatching { File(context.cacheDir, THUMB_CACHE_DIR).deleteRecursively() }
                runCatching { File(context.cacheDir, "embedded_art").deleteRecursively() }
            }
        }
    }

    /**
     * Releases the in-memory absent-cover set under memory pressure without
     * doing disk I/O on the main thread (skips clearing if unflushed entries exist).
     */
    fun trimMemory() {
        synchronized(cacheLock) {
            if (absentDirty) return
            absentCovers.clear()
            absentOrder.clear()
            absentLoaded = false
        }
    }

    /** Pre-loads persisted absent-cover URLs off the main thread at app startup. */
    fun warmAbsentCovers(context: Context) {
        ensureAbsentLoaded(context)
    }

    /** Lock-free in-memory check (zero disk I/O) for URLs already known to have no decodable art. */
    fun isKnownMissing(url: String): Boolean = url in absentCovers

    private fun knownMissing(context: Context, url: String): Boolean {
        ensureAbsentLoaded(context)
        return url in absentCovers
    }

    private const val PREWARM_BATCH = 12
    private const val PREWARM_CONCURRENCY_IDLE = 2
    private const val PREWARM_CONCURRENCY_PLAYING = 1
    private const val PREWARM_PLAYING_PACE_MS = 20L
    private val prewarmDispatcher = Dispatchers.IO.limitedParallelism(PREWARM_CONCURRENCY_IDLE)
    private val thumbnailLocks = Array(32) { Mutex() }
    @Volatile private var userScrollingUntilMs: Long = 0L
    /** Set by PlaybackService so background thumbnail pre-warming throttles while audio plays. */
    @Volatile var playbackActive: Boolean = false

    private fun thumbnailLock(url: String): Mutex =
        thumbnailLocks[(url.hashCode() and Int.MAX_VALUE) % thumbnailLocks.size]

    internal fun warmKeys(songs: List<Song>): List<String> = songs.asSequence()
        .flatMap { sequenceOf(it.localAlbumArtwork, it.thumbnailUrl) }
        .filterNotNull()
        .filter { it.startsWith(PREFIX) }
        .distinct()
        .toList()

    /** Pauses background thumbnail pre-warming while the user is actively scrolling Local Music. */
    fun notifyUserScrolling(durationMs: Long = 350L) {
        userScrollingUntilMs = android.os.SystemClock.elapsedRealtime() + durationMs
    }

    private fun isLowBatteryOrPowerSave(context: Context): Boolean = runCatching {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        if (pm?.isPowerSaveMode == true) return@runCatching true
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? android.os.BatteryManager
        val pct = bm?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 100
        val charging = bm?.isCharging == true
        !charging && pct in 1..15
    }.getOrDefault(false)

    private fun canWarmArtwork(context: Context): Boolean {
        if (isLowBatteryOrPowerSave(context)) return false
        val runtime = Runtime.getRuntime()
        val limit = runtime.maxMemory()
        if (runtime.totalMemory() - runtime.freeMemory() >= limit - limit / 4) return false
        val power = context.getSystemService(android.os.PowerManager::class.java)
        return android.os.Build.VERSION.SDK_INT < 29 ||
            power == null || power.currentThermalStatus < android.os.PowerManager.THERMAL_STATUS_LIGHT
    }

    /** Warm every missing local thumbnail in bounded, scroll-friendly batches (continues screen-off). */
    suspend fun prewarmThumbnails(
        context: Context,
        keys: List<String>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Boolean = withContext(prewarmDispatcher) {
        if (keys.isEmpty()) return@withContext true
        if (!canWarmArtwork(context)) return@withContext false

        suspend fun awaitScrollIdle() {
            while (true) {
                val remaining = userScrollingUntilMs - android.os.SystemClock.elapsedRealtime()
                if (remaining <= 0L) break
                delay(remaining)
            }
        }

        awaitScrollIdle()
        ensureAbsentLoaded(context)
        val cache = runCatching { thumbnailCache(context) }.getOrNull() ?: return@withContext false
        val missing = keys.filter { !knownMissing(context, it) && thumbnailIsMissing(cache, it) }
        if (missing.isEmpty()) return@withContext true
        onProgress(0, missing.size)
        val complete = AtomicBoolean(true)
        val aborted = AtomicBoolean(false)
        val doneCount = AtomicInteger(0)
        val nextIndex = AtomicInteger(0)
        val maxConcurrency = if (playbackActive) PREWARM_CONCURRENCY_PLAYING else PREWARM_CONCURRENCY_IDLE
        val workerCount = maxConcurrency.coerceAtMost(missing.size)
        try {
            coroutineScope {
                (0 until workerCount).map {
                    async {
                        while (true) {
                            if (aborted.get()) break
                            val index = nextIndex.getAndIncrement()
                            if (index >= missing.size) break
                            val url = missing[index]
                            yield()
                            awaitScrollIdle()
                            val checkStride = if (playbackActive) 4 else PREWARM_BATCH
                            if (index % checkStride == 0 && !canWarmArtwork(context)) {
                                aborted.set(true)
                                break
                            }
                            var decodedNow = false
                            thumbnailLock(url).withLock {
                                if (!knownMissing(context, url) && thumbnailIsMissing(cache, url)) {
                                    // Lower priority only around the synchronous decode so it never
                                    // leaks onto shared Dispatchers.IO threads across suspension points.
                                    val prevPriority = runCatching {
                                        android.os.Process.getThreadPriority(android.os.Process.myTid())
                                    }.getOrNull()
                                    runCatching {
                                        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                                    }
                                    val bytes = try {
                                        decodeArtwork(context, url, cache)
                                    } finally {
                                        if (prevPriority != null) {
                                            runCatching { android.os.Process.setThreadPriority(prevPriority) }
                                        }
                                    }
                                    decodedNow = true
                                    val handled = if (bytes != null) saveThumbnail(cache, url, bytes) else knownMissing(context, url)
                                    if (!handled) complete.set(false)
                                }
                            }
                            if (decodedNow && playbackActive) {
                                delay(PREWARM_PLAYING_PACE_MS)
                            }
                            val done = doneCount.incrementAndGet()
                            if (done == missing.size || done % PREWARM_BATCH == 0) {
                                onProgress(done, missing.size)
                            }
                        }
                    }
                }.awaitAll()
            }
        } finally {
            flushAbsentCovers(context)
        }
        !aborted.get() && complete.get()
    }

    private fun thumbnailIsMissing(cache: DiskCache, url: String): Boolean =
        runCatching { cache.openSnapshot(url)?.use { false } ?: true }.getOrDefault(false)

    private fun cachedThumbnail(cache: DiskCache, url: String): SourceFetchResult? =
        runCatching { cache.openSnapshot(url) }.getOrNull()?.let { snapshot ->
            SourceFetchResult(
                source = ImageSource(
                    file = snapshot.data,
                    fileSystem = cache.fileSystem,
                    diskCacheKey = url,
                    closeable = snapshot,
                ),
                mimeType = null,
                dataSource = DataSource.DISK,
            )
        }

    private fun saveThumbnail(cache: DiskCache, url: String, bytes: ByteArray): Boolean = synchronized(cacheLock) {
        if (cache !== sharedDiskCache) return@synchronized false
        runCatching {
            val editor = cache.openEditor(url) ?: return@runCatching !thumbnailIsMissing(cache, url)
            try {
                cache.fileSystem.write(editor.metadata) {}
                cache.fileSystem.write(editor.data) { write(bytes) }
                editor.commit()
                true
            } catch (error: Exception) {
                editor.abort()
                throw error
            }
        }.getOrDefault(false)
    }

    class Factory(private val context: Context) : Fetcher.Factory<coil3.Uri> {
        override fun create(data: coil3.Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            val url = data.toString()
            if (!url.startsWith(PREFIX)) return null
            return object : Fetcher {
                override suspend fun fetch(): SourceFetchResult {
                    val thumbnails = thumbnailCache(context)
                    val width = options.size.width as? Dimension.Pixels
                    val height = options.size.height as? Dimension.Pixels
                    val small = usesThumbnail(width?.px, height?.px)
                    if (small) {
                        cachedThumbnail(thumbnails, url)?.let { return it }
                    }
                    return withContext(artworkDispatcher) {
                        if (small) {
                            thumbnailLock(url).withLock {
                                cachedThumbnail(thumbnails, url) ?: readArtwork(options.context, url, thumbnails)
                            }
                        } else {
                            readArtwork(options.context, url)
                        }
                    }
                }
            }
        }
    }

    private fun decodeArtwork(context: Context, url: String, thumbnails: DiskCache?): ByteArray? {
        if (thumbnails != null && knownMissing(context, url)) return null
        var confirmedAbsent = true
        val sources = url.removePrefix(PREFIX).split('|').drop(1)
        val fullRes = thumbnails == null
        for (encoded in sources) {
            val source = Uri.decode(encoded)
            val result = runCatching { read(context, source, fullRes = fullRes) }
            val bytes = result.getOrNull()
            if (result.isFailure || bytes != null) confirmedAbsent = false
            if (bytes != null) decodeCover(bytes, thumbnails != null)?.let { return it }
        }
        if (confirmedAbsent && thumbnails != null && sources.isNotEmpty()) {
            recordAbsentCover(context, url)
        }
        return null
    }

    private fun readArtwork(context: Context, url: String, thumbnails: DiskCache? = null): SourceFetchResult {
        val bytes = decodeArtwork(context, url, thumbnails) ?: error("No readable local cover")
        if (thumbnails != null) saveThumbnail(thumbnails, url, bytes)
        return SourceFetchResult(
            source = ImageSource(bytes.inputStream().source().buffer(), FileSystem.SYSTEM),
            mimeType = null,
            dataSource = DataSource.DISK,
        )
    }

    private fun decodeCover(bytes: ByteArray, thumbnail: Boolean): ByteArray? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            null
        } else if (!thumbnail) {
            // Bounds verified; let Coil decode the full-resolution image once directly.
            bytes
        } else {
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            val sample = Integer.highestOneBit((longest / THUMB_PX).coerceAtLeast(1))
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
                inSampleSize = sample
                // Opaque JPEG thumbnails need half the decode memory with RGB_565.
                if (bounds.outMimeType == "image/jpeg") {
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
            })
            if (bitmap == null) {
                null
            } else {
                var resized: Bitmap? = null
                try {
                    val ratio = (THUMB_PX.toFloat() / maxOf(bitmap.width, bitmap.height)).coerceAtMost(1f)
                    val target = if (ratio == 1f) bitmap else Bitmap.createScaledBitmap(
                        bitmap, (bitmap.width * ratio).toInt().coerceAtLeast(1),
                        (bitmap.height * ratio).toInt().coerceAtLeast(1), true,
                    ).also { resized = it }
                    val output = ByteArrayOutputStream()
                    val format = if (target.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                    if (target.compress(format, 80, output)) output.toByteArray() else null
                } finally {
                    resized?.takeIf { it !== bitmap }?.recycle()
                    bitmap.recycle()
                }
            }
        }
    } catch (_: OutOfMemoryError) {
        null
    }

    private fun read(context: Context, source: String, fullRes: Boolean = false): ByteArray? = when {
        source.startsWith("embedded:") -> {
            val raw = source.removePrefix("embedded:")
            val mediaUri = raw.substringBefore("|path:")
            val filePath = raw.substringAfter("|path:", "").takeIf { it.isNotBlank() }
            readEmbeddedPicture(context, mediaUri, filePath)
        }
        source.startsWith("mediastore:") -> {
            val mediaUri = source.removePrefix("mediastore:")
            readMediaStoreThumbnail(context, mediaUri, targetPx = if (fullRes) FULL_MEDIASTORE_PX else THUMB_PX)
        }
        source.startsWith("file:") -> {
            val file = File(source.removePrefix("file:"))
            if (!file.isFile || !file.canRead()) throw java.io.IOException("Artwork file is unavailable")
            file.takeIf { it.length() in 1..MAX_BYTES.toLong() }?.readBytes()
        }
        else -> checkNotNull(context.contentResolver.openInputStream(Uri.parse(source))).use { stream ->
            stream.source().buffer().use { input ->
                if (input.request(MAX_BYTES.toLong() + 1)) null else input.readByteArray()
            }
        }
    }

    /**
     * 3-tier embedded picture extraction:
     * 1. [FastAudioTagReader] (pure-Kotlin FLAC/MP3 fast path, zero IPC)
     * 2. [EmbeddedArt.extract] over local [File] or [ContentResolver] `ParcelFileDescriptor`
     *    (covers M4A/ALAC/OGG/Opus/SAF/MediaStore content URIs without IPC)
     * 3. [MediaMetadataRetriever] (system fallback for WMA/WAV/APE/AIFF/exotic containers)
     *
     * Throws only if the underlying file/URI could not be opened by any tier so unmounted
     * media is never cached in `absent-covers.txt`.
     */
    private fun readEmbeddedPicture(context: Context, mediaUri: String, filePath: String?): ByteArray? {
        val resolvedFile = filePath?.let(::File)
            ?: mediaUri.takeIf { it.startsWith("file://") }?.let { Uri.parse(it).path?.let(::File) }
        var openedAny = false
        var lastError: Throwable? = null

        // Tier 1: FastAudioTagReader (FLAC/MP3 only; avoids falsely marking non-FLAC/MP3 as openedAny)
        val ext = resolvedFile?.extension?.lowercase(Locale.ROOT)
        if (resolvedFile != null && (ext == "flac" || ext == "mp3") && resolvedFile.isFile && resolvedFile.canRead()) {
            val fastResult = runCatching {
                FastAudioTagReader.readEmbeddedPictureFile(resolvedFile, MAX_BYTES)
            }
            if (fastResult.isSuccess) {
                val fastPicture = fastResult.getOrNull()
                if (fastPicture != null && fastPicture.isNotEmpty()) return fastPicture
            } else {
                lastError = fastResult.exceptionOrNull()
            }
        }

        // Tier 2: EmbeddedArt.extract over File or ParcelFileDescriptor (M4A/ALAC/OGG/Opus/SAF)
        val embeddedResult = extractEmbeddedViaReader(context, mediaUri, resolvedFile)
        if (embeddedResult.isSuccess) {
            val (didRead, bytes) = embeddedResult.getOrThrow()
            if (didRead) openedAny = true
            if (bytes != null && bytes.isNotEmpty()) return bytes
        } else {
            lastError = embeddedResult.exceptionOrNull()
        }

        // Tier 3: MediaMetadataRetriever (URI first, then file path fallback)
        val retrieverResult = runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                try {
                    retriever.setDataSource(context, Uri.parse(mediaUri))
                } catch (uriError: Throwable) {
                    if (resolvedFile != null && resolvedFile.isFile && resolvedFile.canRead()) {
                        retriever.setDataSource(resolvedFile.path)
                    } else {
                        throw uriError
                    }
                }
                retriever.embeddedPicture?.takeIf { it.size <= MAX_BYTES }
            } finally {
                runCatching { retriever.release() }
            }
        }
        if (retrieverResult.isSuccess) {
            openedAny = true
            val retrieverPicture = retrieverResult.getOrNull()
            if (retrieverPicture != null && retrieverPicture.isNotEmpty()) return retrieverPicture
        } else {
            lastError = retrieverResult.exceptionOrNull()
        }

        if (!openedAny && lastError != null) throw lastError!!
        return null
    }

    private fun extractEmbeddedViaReader(
        context: Context,
        mediaUri: String,
        resolvedFile: File?,
    ): Result<Pair<Boolean, ByteArray?>> = runCatching {
        if (resolvedFile != null && resolvedFile.isFile && resolvedFile.canRead()) {
            RandomAccessFile(resolvedFile, "r").use { raf ->
                val fileSize = raf.length()
                var readError: Throwable? = null
                val reader = object : EmbeddedArt.Reader {
                    override val size: Long = fileSize
                    override fun read(offset: Long, length: Int): ByteArray {
                        if (length <= 0 || offset < 0 || offset >= fileSize) return ByteArray(0)
                        return try {
                            val count = minOf(length.toLong(), fileSize - offset).toInt()
                            val buf = ByteArray(count)
                            raf.seek(offset)
                            var at = 0
                            while (at < count) {
                                val n = raf.read(buf, at, count - at)
                                if (n <= 0) break
                                at += n
                            }
                            if (at == count) buf else buf.copyOf(at)
                        } catch (t: Throwable) {
                            readError = t
                            throw t
                        }
                    }
                }
                val extracted = EmbeddedArt.extract(reader)?.bytes?.takeIf { it.size <= MAX_BYTES }
                if (extracted == null && readError != null) throw readError!!
                return@runCatching true to extracted
            }
        }
        val pfd = context.contentResolver.openFileDescriptor(Uri.parse(mediaUri), "r") ?: return@runCatching (false to null)
        pfd.use { descriptor ->
            FileInputStream(descriptor.fileDescriptor).use { fis ->
                val channel = fis.channel
                val fileSize = runCatching { channel.size() }.getOrDefault(-1L)
                if (fileSize <= 0L) return@runCatching (false to null)
                var readError: Throwable? = null
                val reader = object : EmbeddedArt.Reader {
                    override val size: Long = fileSize
                    override fun read(offset: Long, length: Int): ByteArray {
                        if (length <= 0 || offset < 0 || offset >= fileSize) return ByteArray(0)
                        return try {
                            val count = minOf(length.toLong(), fileSize - offset).toInt()
                            val buf = ByteBuffer.allocate(count)
                            var pos = offset
                            while (buf.hasRemaining()) {
                                val n = channel.read(buf, pos)
                                if (n <= 0) break
                                pos += n
                            }
                            val readBytes = buf.position()
                            if (readBytes == count) buf.array() else buf.array().copyOf(readBytes)
                        } catch (t: Throwable) {
                            readError = t
                            throw t
                        }
                    }
                }
                val extracted = EmbeddedArt.extract(reader)?.bytes?.takeIf { it.size <= MAX_BYTES }
                if (extracted == null && readError != null) throw readError!!
                true to extracted
            }
        }
    }

    private fun readMediaStoreThumbnail(context: Context, mediaUri: String, targetPx: Int = THUMB_PX): ByteArray? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val bitmap = try {
            context.contentResolver.loadThumbnail(Uri.parse(mediaUri), Size(targetPx, targetPx), null)
        } catch (_: Throwable) {
            return null
        }
        return try {
            val out = ByteArrayOutputStream()
            val format = if (bitmap.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            if (bitmap.compress(format, 85, out)) out.toByteArray() else null
        } finally {
            bitmap.recycle()
        }
    }
}
