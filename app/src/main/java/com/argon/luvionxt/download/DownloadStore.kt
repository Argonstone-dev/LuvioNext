package com.argon.luvionxt.download

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.system.Os
import com.argon.luvionxt.data.DebugLog as Log
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.data.settings.DownloadSaveMode
import androidx.annotation.RequiresApi
import com.argon.luvionxt.data.model.Song
import java.io.File
import java.io.OutputStream
import java.util.Locale

/**
 * Where a downloaded track goes, and how it gets there.
 *
 * The destination is the device's own Music folder, in a `ReChord`
 * subfolder — somewhere the file manager lists, other players can open, and a
 * user can back up or delete without going through this app. That choice is
 * what makes this class necessary at all: an app-private directory would be
 * four lines of [File], but a shared one crosses the scoped-storage line and
 * the two sides of that line have nothing in common.
 *
 * It goes through the audio collection rather than Downloads because that is
 * where audio belongs and where every other player on the device looks. What
 * first ruled Downloads out was narrower and is worth keeping on the record:
 * the files were `.webm` then — a container extension Android's own mime table
 * ties to video regardless of what MIME type this class declares for it — and a
 * Gallery app crawling Downloads for video-looking files does not care what a
 * column says otherwise. Nothing writes `.webm` any more (see [storable] and
 * `StreamResolver.resolveForDownload`), so that particular trap is behind us;
 * the conclusion it led to is still the right one.
 *
 *  - **API 29+** goes through [MediaStore]. There is no filesystem path to
 *    write to; the store mints a row, hands back a content uri, and the file
 *    exists at a location it chooses. `IS_PENDING` keeps the row invisible to
 *    everything else until the bytes are all there, so a cancelled download is
 *    never a half-file somebody can find and play.
 *  - **API 26–28** is a real path and a runtime permission. The file is written
 *    beside its final name with a `.part` suffix and renamed on completion,
 *    which is the same guarantee `IS_PENDING` gives for free above, and the
 *    media scanner is told afterwards or the file stays invisible to everything
 *    that reads the index rather than the disk.
 *
 * Neither side writes tags — this class only ever copies the bytes the server
 * on the other end sent. [MediaTagger] rewrites the finished file afterwards to
 * add them; the filename below is what every downloaded track carries
 * regardless of whether that rewrite finds a layout it recognises.
 */
object DownloadStore {

    private const val TAG = "BitChord"

    /** The subfolder of Music that everything lands in. */
    const val FOLDER = "ReChord"

    private val relativePath: String get() = "${Environment.DIRECTORY_MUSIC ?: "Music"}/$FOLDER"

    /**
     * Whether saving needs `WRITE_EXTERNAL_STORAGE` asked for at runtime.
     *
     * Only below API 29. From there on the app writes through the media store,
     * which grants access to rows it created and needs no permission for them —
     * and the permission it would ask for isn't grantable anyway.
     *
     * Every version check in this file is written out inline rather than
     * routed through this, deliberately: lint reads an inline `SDK_INT`
     * comparison as a guard around the API-29 calls beside it and does not
     * read a boolean property the same way, so hiding the check behind a name
     * costs a `NewApi` error on the release build.
     */
    fun needsLegacyPermission(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

    private val nameLock = Any()
    private val safLock = Any()
    private val reservedNames = HashSet<String>()

    /** First `Name (n).ext` not already present in the target folder. */
    fun nextAvailableName(context: Context, name: String, relativeFolder: String = ""): String =
        nextAvailableName(name) { existing(context, it, relativeFolder) != null }

    internal fun reservationKey(relativeFolder: String, name: String): String {
        val folder = relativeFolder.trim('/').lowercase(Locale.ROOT)
        val file = name.lowercase(Locale.ROOT)
        return if (folder.isEmpty()) file else "$folder/$file"
    }

    /**
     * Reserve a destination name and begin writing it, atomically.
     *
     * Two workers can finish downloads with the same artist/title at once; both
     * seeing "no file yet" and choosing the same name would make one overwrite
     * the other. The reservation closes the gap between choosing and writing,
     * and is released by [Pending.commit] or [Pending.abort].
     */
    fun reserveAndBegin(
        context: Context,
        baseName: String,
        mimeType: String,
        relativeFolder: String = "",
    ): Pending = synchronized(nameLock) {
        val cleanFolder = relativeFolder.trim('/')
        var candidate = baseName
        if (reservationKey(cleanFolder, candidate) in reservedNames || existing(context, candidate, cleanFolder) != null) {
            candidate = nextAvailableName(baseName) { next ->
                reservationKey(cleanFolder, next) in reservedNames || existing(context, next, cleanFolder) != null
            }
        }
        val key = reservationKey(cleanFolder, candidate)
        reservedNames += key
        try {
            begin(context, candidate, mimeType, cleanFolder).also { pending ->
                pending.releaseReservation = { synchronized(nameLock) { reservedNames.remove(key) } }
            }
        } catch (t: Throwable) {
            reservedNames.remove(key)
            throw t
        }
    }

    /** Distinct from a network failure: a full device must say so. */
    internal fun requireFreeSpace(availableBytes: Long, minimumBytes: Long) {
        if (availableBytes < minimumBytes) {
            throw InsufficientSpaceException(
                "Not enough free storage — ${minimumBytes / (1024 * 1024)} MB is required before downloading",
            )
        }
    }

    /**
     * Extra room a transfer must leave beside the bytes it still has to write.
     *
     * Tagging rewrites the finished file with the cover and lyrics embedded, so
     * the last thing a download does needs somewhere to put a second copy of
     * itself. Eight megabytes covers a full-size cover and a long lyric sheet;
     * anything larger would start refusing downloads that would in fact have
     * finished.
     */
    internal const val TRANSFER_HEADROOM_BYTES = 8L * 1024 * 1024

    /**
     * Whether a transfer with [remainingBytes] still to write fits in
     * [availableBytes].
     *
     * A null or negative remainder means the length is not known — a chunked
     * response, or a manifest being fetched segment by segment — and only the
     * headroom is required. That is deliberately the conservative choice in the
     * other direction: refusing a download because of a guess is worse than
     * letting it run and failing at ENOSPC, which [Downloads] now reports as a
     * storage fault rather than a network one.
     */
    internal fun transferFits(availableBytes: Long, remainingBytes: Long?): Boolean {
        val remaining = (remainingBytes ?: 0L).coerceAtLeast(0L)
        return availableBytes >= remaining + TRANSFER_HEADROOM_BYTES
    }

    /** Free space on the volume downloads are currently being written to. */
    fun availableBytes(context: Context): Long = StatFs(freeSpacePath(context)).availableBytes

    /**
     * Fail a transfer that cannot finish, before it writes the bytes it would
     * have to throw away.
     *
     * The check at [begin] is a snapshot taken before the first byte; a queue of
     * four lossless albums can fill the device long before the last one starts.
     * This is the same question asked again mid-flight, which is the only way a
     * download that is *already* doomed stops early enough to say why.
     */
    fun requireTransferSpace(context: Context, remainingBytes: Long?) {
        val available = availableBytes(context)
        if (transferFits(available, remainingBytes)) return
        val needed = ((remainingBytes ?: 0L).coerceAtLeast(0L) + TRANSFER_HEADROOM_BYTES) / (1024 * 1024)
        throw InsufficientSpaceException(
            "Not enough free storage to finish this download — $needed MB still to write",
        )
    }

    // ---- Naming -------------------------------------------------------------

    /**
     * Render the folder and file name for [song] using the active path template.
     */
    fun pathFor(
        song: Song,
        extension: String,
        explicitAlbumArtist: String? = null,
        playlistTitle: String? = null,
        trackNumber: Int? = null,
        isPlaylist: Boolean = false,
        templateOverride: String? = null,
    ): DownloadPathTemplate.RenderedPath {
        val template = templateOverride ?: if (isPlaylist) {
            AppSettings.downloadPlaylistTemplate.value
        } else {
            AppSettings.downloadTemplate.value
        }
        return DownloadPathTemplate.render(
            template = template,
            meta = DownloadPathTemplate.metadataFor(
                song = song,
                explicitAlbumArtist = explicitAlbumArtist,
                playlistTitle = playlistTitle,
                trackNumberOverride = trackNumber,
            ),
            extension = extension,
            isPlaylist = isPlaylist,
        )
    }

    /**
     * What the file is called according to the active song template.
     */
    fun fileNameFor(song: Song, extension: String): String =
        pathFor(song, extension).fileName

    /** Name allocation that never overwrites an unrelated recording, capped to 255 UTF-8 bytes. */
    internal fun nextAvailableName(name: String, taken: (String) -> Boolean): String =
        DownloadPathTemplate.nextAvailableName(name, taken = taken)

/** Free space required before starting a new download. */
    private const val MIN_FREE_BYTES = 64L * 1024 * 1024

    class InsufficientSpaceException(message: String) : IllegalStateException(message)

    /** What a file of some codec is called and what the store is told it is. */
    class Storable(val extension: String, val mimeType: String)

    /**
     * How to file a track of [codec], or null if this device won't have it.
     *
     * A source that can serve lossless does not thereby serve something Android
     * will keep: the media store's audio collection accepts a closed list of
     * MIME types, and one it doesn't recognise is refused outright at [begin] —
     * which is a download that cannot start rather than one that sounds worse
     * than hoped.
     *
     * Only asked of manifests now, whose segments [ManifestFile] joins into one
     * of these. A plain file is named for what its opening bytes are — see
     * [Downloader.Container] — because a codec label alone can't tell raw ADTS
     * from AAC-in-MP4, and this table used to send every addon `aac` and `mp3`
     * to YouTube for want of an entry.
     *
     * Kept as a table rather than derived from the codec string because two of
     * these are not the identity mapping they look like. WAV's registered type
     * is `audio/x-wav` on Android, and ALAC ships inside an MP4 container, so an
     * ALAC file is an `.m4a` as far as both the store and [Mp4Tagger] are
     * concerned — the tagger works on the box tree and never asks what the
     * samples inside are.
     */
    fun storable(codec: String?): Storable? = when (codec?.lowercase(Locale.ROOT)?.trim()) {
        "flac", "x-flac" -> Storable("flac", "audio/flac")
        "wav", "x-wav", "wave" -> Storable("wav", "audio/x-wav")
        "alac", "m4a", "mp4", "eac3-joc", "ec3-joc", "dolby-atmos" -> Storable("m4a", "audio/mp4")
        else -> null
    }

    // ---- Lookup -------------------------------------------------------------

    /**
     * The uri of a file already saved under this name, or null.
     *
     * Worth asking before every download because the media store does not
     * refuse a duplicate — it silently renames it to `… (1)`, and a user who
     * taps download twice gets two copies rather than being told they already
     * have one.
     */
    internal fun mediaStoreRelativePath(relativeFolder: String): String {
        val clean = relativeFolder.trim('/')
        return if (clean.isEmpty()) relativePath else "$relativePath/$clean"
    }

    fun existing(context: Context, name: String, relativeFolder: String = ""): Uri? =
        when (AppSettings.downloadSaveMode.value) {
            DownloadSaveMode.PRIVATE ->
                privateFile(context, name, relativeFolder).takeIf { it.exists() }?.let(Uri::fromFile)
            DownloadSaveMode.CUSTOM -> {
                val tree = AppSettings.downloadFolderUri.value
                if (!tree.isNullOrBlank()) {
                    safExisting(context, Uri.parse(tree), name, relativeFolder)
                } else {
                    null
                }
            }
            DownloadSaveMode.MUSIC -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    mediaStoreEntry(context, name, relativeFolder)
                } else {
                    legacyFile(name, relativeFolder).takeIf { it.exists() }?.let(Uri::fromFile)
                }
            }
        }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun mediaStoreEntry(context: Context, name: String, relativeFolder: String): Uri? = runCatching {
        val exact = mediaStoreRelativePath(relativeFolder)
        val selection: String
        val args: Array<String>
        if (relativeFolder.trim('/').isEmpty()) {
            val legacyRel = "${Environment.DIRECTORY_MUSIC ?: "Music"}/BitChord"
            selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND (" +
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR " +
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR " +
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR " +
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ?)"
            args = arrayOf(name, exact, "$exact/", legacyRel, "$legacyRel/")
        } else {
            selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND (" +
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR " +
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ?)"
            args = arrayOf(name, exact, "$exact/")
        }
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.MediaColumns._ID),
            selection,
            args,
            null,
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI.buildUpon()
                .appendPath(cursor.getLong(0).toString())
                .build()
        }
    }.onFailure { Log.w(TAG, "media store lookup failed for $name: ${it.message}") }.getOrNull()

    /**
     * Returns the current MediaStore [MediaStore.MediaColumns.DISPLAY_NAME] for a
     * `content://media/` URI, or null for non-MediaStore URIs or unreadable rows.
     */
    fun displayNameOf(context: Context, uri: Uri): String? {
        if (uri.scheme != "content" || uri.authority != MediaStore.AUTHORITY) return null
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.takeIf(String::isNotBlank) else null
            }
        }.getOrNull()
    }

    internal fun matchesMediaStoreDisplayName(actual: String?, expected: String?): Boolean {
        if (expected.isNullOrBlank() || actual.isNullOrBlank()) return true
        return actual.equals(expected, ignoreCase = true)
    }

    /**
     * Whether [uri] still names a file that is there.
     *
     * A [SecurityException] or an unmounted/unavailable SAF tree means the
     * storage is temporarily inaccessible — return true so records are never
     * permanently wiped when an SD card is removed or permission is paused.
     */
    fun exists(context: Context, uri: Uri, expectedDisplayName: String? = null): Boolean = try {
        when {
            uri.scheme == "file" -> uri.path?.let { File(it).exists() } == true
            DocumentsContract.isDocumentUri(context, uri) -> {
                val openable = runCatching {
                    context.contentResolver.openFileDescriptor(uri, "r")?.use { true } == true
                }
                if (openable.getOrNull() == true) {
                    true
                } else {
                    // Only treat as genuinely deleted if the parent tree root is
                    // currently mounted and readable; otherwise keep the record.
                    val rootReachable = isSafTreeRootReachable(context, uri)
                    !rootReachable
                }
            }
            else -> {
                val openable = context.contentResolver.openFileDescriptor(uri, "r")?.use { true } == true
                if (!openable) {
                    false
                } else if (uri.authority == MediaStore.AUTHORITY && !expectedDisplayName.isNullOrBlank()) {
                    matchesMediaStoreDisplayName(displayNameOf(context, uri), expectedDisplayName)
                } else {
                    true
                }
            }
        }
    } catch (_: SecurityException) {
        true
    } catch (_: Throwable) {
        false
    }

    private fun isSafTreeRootReachable(context: Context, docUri: Uri): Boolean = runCatching {
        val treeDocId = DocumentsContract.getTreeDocumentId(docUri)
        val rootUri = DocumentsContract.buildDocumentUriUsingTree(docUri, treeDocId)
        context.contentResolver.query(
            rootUri,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
            null,
            null,
            null,
        )?.use { it.moveToFirst() } == true
    }.getOrDefault(false)

    fun delete(context: Context, uri: Uri): Boolean = runCatching {
        if (uri.scheme == "file") {
            uri.path?.let { path ->
                val file = File(path)
                val deleted = if (file.name == "playlist.m3u8" && file.parentFile?.parentFile?.name == "offline-hls") {
                    file.parentFile?.deleteRecursively() == true
                } else {
                    file.delete()
                }
                if (deleted) {
                    cleanupEmptyParents(file.parentFile, legacyRoot())
                    cleanupEmptyParents(file.parentFile, File(context.filesDir, "downloads"))
                }
                deleted
            } == true
        } else if (DocumentsContract.isDocumentUri(context, uri)) {
            val deleted = DocumentsContract.deleteDocument(context.contentResolver, uri)
            if (deleted) cleanupEmptySafParents(context, uri)
            deleted
        } else {
            context.contentResolver.delete(uri, null, null) > 0
        }
    }.onFailure { Log.w(TAG, "could not delete $uri: ${it.message}") }.getOrDefault(false)

    internal fun cleanupEmptyParents(start: File?, stopAt: File) {
        val stopCanonical = runCatching { stopAt.canonicalFile }.getOrElse { stopAt }
        var current = start
        while (current != null) {
            val currentCanonical = runCatching { current.canonicalFile }.getOrElse { current }
            if (currentCanonical == stopCanonical) break
            if (!currentCanonical.path.startsWith(stopCanonical.path + File.separator)) break
            val children = current.listFiles()
            if (children == null || children.isNotEmpty()) break
            if (!current.delete()) break
            current = current.parentFile
        }
    }

    // ---- Writing ------------------------------------------------------------

    /**
     * A destination that exists but is not yet a file anyone else can see.
     *
     * Every path out of here is either [commit] or [abort]; there is no third
     * option, because the thing being protected against is a partial file
     * surviving a failure and looking like a whole one.
     */
    class Pending internal constructor(
        private val context: Context,
        val uri: Uri,
        val name: String,
        /** Set on the legacy/private path: the `.part` file being written. */
        private val part: File?,
        /** Set on the legacy/private path: what [part] is renamed to. */
        private val target: File?,
        /** Set on the custom SAF path: local cache file downloaded & tagged before copy. */
        private val safCacheFile: File? = null,
        private val safTreeUri: Uri? = null,
        private val safRelativeFolder: String = "",
        private val safMimeType: String = "",
    ) {
        internal var releaseReservation: (() -> Unit)? = null
        private var reservationReleased = false

        private fun releaseOnce() {
            if (reservationReleased) return
            reservationReleased = true
            releaseReservation?.invoke()
            releaseReservation = null
        }
        /** The bytes being built, whether MediaStore, legacy `.part`, or SAF cache file. */
        val tagUri: Uri get() = safCacheFile?.let(Uri::fromFile) ?: part?.let(Uri::fromFile) ?: uri

        fun openStream(): OutputStream =
            safCacheFile?.outputStream()
                ?: part?.outputStream()
                ?: context.contentResolver.openOutputStream(uri)
                ?: error("Could not open $name for writing")

        /** @return the uri the finished file can be reached at. */
        fun commit(): Uri {
            try {
                return commitNow()
            } finally {
                releaseOnce()
            }
        }

        private fun commitNow(): Uri {
            if (safCacheFile != null && safTreeUri != null) {
                return commitSaf(safCacheFile, safTreeUri)
            }
            if (part != null && target != null) {
                if (!part.renameTo(target)) error("Could not finish writing $name")
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(target.absolutePath),
                    null,
                    null,
                )
                return Uri.fromFile(target)
            }
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                null,
                null,
            )
            return uri
        }

        private fun commitSaf(cacheFile: File, treeUri: Uri): Uri {
            var createdUri: Uri? = null
            try {
                // Serialize folder creation and document creation so concurrent
                // album workers never split tracks across `Album` and `Album (1)`.
                val docUri = synchronized(safLock) {
                    val parentDocId = resolveSafFolder(context, treeUri, safRelativeFolder, create = true)
                        ?: error("Picked download folder is unavailable")
                    val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
                    DocumentsContract.createDocument(
                        context.contentResolver,
                        parentUri,
                        safMimeType.ifBlank { "application/octet-stream" },
                        name,
                    ) ?: error("Could not create $name in the chosen folder")
                }
                createdUri = docUri
                context.contentResolver.openOutputStream(docUri, "w")?.use { out ->
                    cacheFile.inputStream().buffered().use { input ->
                        input.copyTo(out, 64 * 1024)
                    }
                } ?: error("Could not write $name to the chosen folder")
                return docUri
            } catch (t: Throwable) {
                createdUri?.let { doc ->
                    runCatching { DocumentsContract.deleteDocument(context.contentResolver, doc) }
                }
                throw t
            } finally {
                cacheFile.delete()
            }
        }

        fun abort() {
            try {
                safCacheFile?.delete()
                part?.delete()
                if (safCacheFile == null && part == null) {
                    runCatching { context.contentResolver.delete(uri, null, null) }
                }
            } finally {
                releaseOnce()
            }
        }
    }

    /**
     * Reserve [name] and return somewhere to write it.
     *
     * @throws IllegalStateException if the folder or the store row can't be
     *   made — a failure worth surfacing, since every one of them means the
     *   download cannot start rather than that it might not finish.
     */
    fun begin(
        context: Context,
        name: String,
        mimeType: String,
        relativeFolder: String = "",
    ): Pending {
        if (AppSettings.downloadSaveMode.value == DownloadSaveMode.CUSTOM) {
            val rawTree = AppSettings.downloadFolderUri.value
            if (rawTree.isNullOrBlank() || !hasPersistedSafGrant(context, rawTree)) {
                AppSettings.setDownloadSaveMode(DownloadSaveMode.MUSIC)
                error("Picked download folder permission was lost — switched back to Music/ReChord. Tap retry to download.")
            }
            if (!hasWritableSafPermission(context, rawTree)) {
                error("Picked download folder is temporarily unavailable (check SD card or folder access) — tap retry when ready.")
            }
            val treeUri = Uri.parse(rawTree)
            // Cache-file tagging requires room on internal cache AND on the picked volume.
            requireFreeSpace(StatFs(context.cacheDir.path).availableBytes, MIN_FREE_BYTES)
            safAvailableBytes(context, treeUri)?.let { requireFreeSpace(it, MIN_FREE_BYTES) }
            val stagingDir = File(context.cacheDir, "download-saf-staging")
            if (!stagingDir.exists() && !stagingDir.mkdirs()) {
                error("Could not prepare temporary download folder")
            }
            val cacheFile = File(stagingDir, "dl-${System.nanoTime()}-${name.hashCode()}.part")
            cacheFile.delete()
            return Pending(
                context = context,
                uri = Uri.fromFile(cacheFile),
                name = name,
                part = null,
                target = null,
                safCacheFile = cacheFile,
                safTreeUri = treeUri,
                safRelativeFolder = relativeFolder.trim('/'),
                safMimeType = mimeType,
            )
        }
        requireFreeSpace(StatFs(freeSpacePath(context)).availableBytes, MIN_FREE_BYTES)
        if (!AppSettings.downloadsUseVisibleStorage) {
            val target = privateFile(context, name, relativeFolder)
            val folder = target.parentFile ?: error("No download folder")
            if (!folder.exists() && !folder.mkdirs()) error("Could not create ${folder.path}")
            val part = File(folder, ".$name.part")
            part.delete()
            return Pending(context, Uri.fromFile(target), name, part = part, target = target)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, mediaStoreRelativePath(relativeFolder))
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            // A MIME type the audio collection doesn't recognise is not a null
            // return but an IllegalArgumentException thrown from inside the
            // resolver, several frames away from anything that names the
            // download it belongs to. Every type written here came from
            // [storable] or from the stream resolver, so landing in this branch
            // means one of those two is wrong about this device — worth saying
            // in those words the first time it happens again.
            val uri = runCatching {
                context.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            }.getOrElse { cause ->
                Log.w(TAG, "the media store refused $mimeType for $name: ${cause.message}")
                error("Android won't store ${name.substringAfterLast('.', mimeType)} files in Music")
            } ?: error("Could not create $name in Music")
            return Pending(context, uri, name, part = null, target = null)
        }

        val target = legacyFile(name, relativeFolder)
        val folder = target.parentFile ?: error("No Music folder on this device")
        if (!folder.exists() && !folder.mkdirs()) error("Could not create ${folder.path}")
        val part = File(folder, "$name.part")
        part.delete()
        return Pending(context, Uri.fromFile(target), name, part = part, target = target)
    }

    @Suppress("DEPRECATION")
    private fun legacyRoot(): File = File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
        FOLDER,
    )

    private fun legacyFile(name: String, relativeFolder: String = ""): File {
        val base = legacyRoot()
        val clean = relativeFolder.trim('/')
        return if (clean.isEmpty()) File(base, name) else File(File(base, clean), name)
    }

    /**
     * The volume a download is about to be written to.
     *
     * Not always [Context.getFilesDir]. An exported download lands in the shared
     * Music folder, which on many phones is a different volume — and the only
     * one a full card affects — so measuring internal storage there answered the
     * wrong question: a device with no room left in Music passed the check and
     * then failed during the transfer. The copy that never leaves app storage
     * does live under filesDir, and that is what is measured for it.
     */
    /** Where offline HLS and DASH packages live — one directory each. */
    private fun packageRoot(context: Context): File = File(context.filesDir, "offline-hls")

    /**
     * A package directory younger than this is assumed to be a download that is
     * still running.
     *
     * The only way a package directory exists without a record pointing at it is
     * that its download has not finished yet — [Downloads.remember] is what
     * writes the record, and it runs after the bytes. A day is far longer than
     * any download takes and far shorter than a user would notice storage
     * disappearing, so it separates "in flight" from "abandoned" without asking
     * anything that can rage.
     */
    internal const val ORPHAN_MIN_AGE_MS = 24L * 60 * 60 * 1000L

    /**
     * Package directories that no record points at and that are too old to be a
     * download in progress.
     *
     * Both conditions are necessary. Referenced-only would never delete anything,
     * which is the state this finding describes; age-only would delete the
     * package a download is currently filling. Takes the directory listing and
     * the clock rather than reading them so the rule can be tested on a folder
     * it built itself.
     */
    internal fun orphanedPackages(
        root: File,
        referenced: Set<String>,
        nowMillis: Long,
        minAgeMillis: Long = ORPHAN_MIN_AGE_MS,
    ): List<File> {
        val entries = root.listFiles() ?: return emptyList()
        return entries.filter { entry ->
            entry.isDirectory &&
                entry.name !in referenced &&
                nowMillis - entry.lastModified() >= minAgeMillis
        }
    }

    /**
     * Delete [packages] and everything inside them.
     *
     * Separate from the sweep so the rule and the deleting can be tested without
     * a `Context`, and so nothing here needs a logger: this is called with
     * directories a test built itself.
     *
     * @return how many directories were removed.
     */
    internal fun removePackages(packages: List<File>): Int =
        packages.count { it.deleteRecursively() }

    /**
     * Remove the packages [orphanedPackages] names, and everything inside them.
     *
     * Covers the sidecars as well as the audio: a package holds `playlist.m3u8`,
     * its segments, `lyrics.lrc` and `cover.jpg`, so reclaiming the directory is
     * what reclaims the artwork too — including the covers that belong to a
     * package whose record was lost.
     *
     * @return how many directories were removed.
     */
    fun reclaimOrphanedPackages(
        context: Context,
        referenced: Set<String>,
        nowMillis: Long = System.currentTimeMillis(),
        minAgeMillis: Long = ORPHAN_MIN_AGE_MS,
    ): Int {
        val orphans = orphanedPackages(packageRoot(context), referenced, nowMillis, minAgeMillis)
        val removed = removePackages(orphans)
        if (removed > 0) Log.d(TAG, "reclaimed $removed orphaned offline packages")
        return removed
    }

    private fun freeSpacePath(context: Context): String =
        if (AppSettings.downloadsUseVisibleStorage) {
            @Suppress("DEPRECATION")
            Environment.getExternalStorageDirectory().path
        } else {
            context.filesDir.path
        }

    private fun privateFile(context: Context, name: String, relativeFolder: String = ""): File {
        val base = File(context.filesDir, "downloads")
        val clean = relativeFolder.trim('/')
        return if (clean.isEmpty()) File(base, name) else File(File(base, clean), name)
    }

    // ---- Custom SAF folder (DocumentsContract) ------------------------------

    /** True when [treeUri] points at a storage root or Android/data/obb that should be refused. */
    fun isUnsuitableTreeUri(treeUri: Uri): Boolean {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return true
        return isUnsuitableTreeDocumentId(docId)
    }

    internal fun isUnsuitableTreeDocumentId(docId: String): Boolean {
        val trimmed = docId.trim()
        if (trimmed.isEmpty()) return true
        val colon = trimmed.indexOf(':')
        if (colon < 0) return false
        val path = trimmed.substring(colon + 1).trim('/').lowercase(Locale.ROOT)
        if (path.isEmpty()) return true
        if (path == "android/data" || path.startsWith("android/data/")) return true
        if (path == "android/obb" || path.startsWith("android/obb/")) return true
        return false
    }

    /** Human-readable display label for a persisted SAF tree URI. */
    fun displayNameForTreeUri(rawUri: String?): String? {
        if (rawUri.isNullOrBlank()) return null
        val docId = runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(rawUri)) }.getOrNull()
            ?: return null
        return displayNameForTreeDocumentId(docId)
    }

    internal fun displayNameForTreeDocumentId(docId: String): String {
        val colon = docId.indexOf(':')
        if (colon < 0) return docId
        val volume = docId.substring(0, colon)
        val path = docId.substring(colon + 1).trim('/')
        return when {
            volume.equals("primary", ignoreCase = true) -> path.ifEmpty { "Internal storage" }
            path.isEmpty() -> volume
            else -> "$volume/$path"
        }
    }

    /** True when the app still holds a persisted read+write URI grant for [rawTreeUri]. */
    fun hasPersistedSafGrant(context: Context, rawTreeUri: String?): Boolean {
        if (rawTreeUri.isNullOrBlank()) return false
        return runCatching {
            val treeUri = Uri.parse(rawTreeUri)
            context.contentResolver.persistedUriPermissions.any { perm ->
                perm.uri == treeUri && perm.isReadPermission && perm.isWritePermission
            }
        }.getOrDefault(false)
    }

    /** True when the app holds a persisted read+write grant and the folder still exists. */
    fun hasWritableSafPermission(context: Context, rawTreeUri: String?): Boolean {
        if (!hasPersistedSafGrant(context, rawTreeUri)) return false
        return runCatching {
            val treeUri = Uri.parse(rawTreeUri!!)
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            context.contentResolver.query(
                rootUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null,
                null,
                null,
            )?.use { it.moveToFirst() } == true
        }.getOrDefault(false)
    }

    /** Clean up stale SAF cache staging files left behind by a killed process. */
    fun reclaimStaleSafStaging(
        context: Context,
        nowMillis: Long = System.currentTimeMillis(),
        minAgeMillis: Long = ORPHAN_MIN_AGE_MS,
    ): Int {
        val dir = File(context.cacheDir, "download-saf-staging")
        val files = dir.listFiles() ?: return 0
        var removed = 0
        for (file in files) {
            if (file.isFile && nowMillis - file.lastModified() >= minAgeMillis && file.delete()) {
                removed++
            }
        }
        return removed
    }

    /** Release [oldUri]'s persisted grant only if no Local Music setting still references it. */
    fun releaseDownloadFolderGrantIfUnused(context: Context, oldUri: String?) {
        if (oldUri.isNullOrBlank()) return
        val inUseByLocal = oldUri == AppSettings.localMusicFolderUri.value ||
            AppSettings.localMusicFolders.value.any { it.id == oldUri } ||
            AppSettings.localMusicExcludedFolders.value.any { it.id == oldUri }
        if (inUseByLocal) return
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(oldUri),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
    }

    private fun safAvailableBytes(context: Context, treeUri: Uri): Long? = runCatching {
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
        context.contentResolver.openFileDescriptor(rootUri, "r")?.use { pfd ->
            val stat = Os.fstatvfs(pfd.fileDescriptor)
            stat.f_bavail * stat.f_frsize
        }
    }.getOrNull()?.takeIf { it > 0 }

    private fun safExisting(context: Context, treeUri: Uri, name: String, relativeFolder: String): Uri? = runCatching {
        val parentDocId = resolveSafFolder(context, treeUri, relativeFolder, create = false) ?: return@runCatching null
        val childDocId = findSafChild(context, treeUri, parentDocId, name, wantDir = false) ?: return@runCatching null
        DocumentsContract.buildDocumentUriUsingTree(treeUri, childDocId)
    }.getOrNull()

    private fun resolveSafFolder(
        context: Context,
        treeUri: Uri,
        relativeFolder: String,
        create: Boolean,
    ): String? {
        var currentDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return null
        val segments = relativeFolder.trim('/').split('/').filter { it.isNotEmpty() }
        for (segment in segments) {
            val existing = findSafChild(context, treeUri, currentDocId, segment, wantDir = true)
            currentDocId = if (existing != null) {
                existing
            } else if (create) {
                val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, currentDocId)
                val created = DocumentsContract.createDocument(
                    context.contentResolver,
                    parentUri,
                    DocumentsContract.Document.MIME_TYPE_DIR,
                    segment,
                ) ?: return null
                DocumentsContract.getDocumentId(created)
            } else {
                return null
            }
        }
        return currentDocId
    }

    private fun findSafChild(
        context: Context,
        treeUri: Uri,
        parentDocId: String,
        name: String,
        wantDir: Boolean,
    ): String? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        return context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            if (idIdx < 0 || nameIdx < 0 || mimeIdx < 0) return@use null
            while (cursor.moveToNext()) {
                val childName = cursor.getString(nameIdx) ?: continue
                val mime = cursor.getString(mimeIdx) ?: ""
                val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                if (isDir == wantDir && childName.equals(name, ignoreCase = true)) {
                    return@use cursor.getString(idIdx)
                }
            }
            null
        }
    }

    private fun cleanupEmptySafParents(context: Context, deletedDocUri: Uri) {
        synchronized(safLock) {
            runCatching {
                val rawTree = AppSettings.downloadFolderUri.value ?: return
                val treeUri = Uri.parse(rawTree)
                val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
                val docId = DocumentsContract.getDocumentId(deletedDocUri)
                if (!docId.startsWith(rootDocId) || docId == rootDocId) return
                var parentId = docId.substringBeforeLast('/', missingDelimiterValue = "")
                while (parentId.isNotEmpty() && parentId != rootDocId && parentId.startsWith(rootDocId)) {
                    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
                    val empty = context.contentResolver.query(
                        childrenUri,
                        arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                        null,
                        null,
                        null,
                    )?.use { !it.moveToFirst() } ?: false
                    if (!empty) break
                    val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentId)
                    if (!DocumentsContract.deleteDocument(context.contentResolver, parentUri)) break
                    parentId = parentId.substringBeforeLast('/', missingDelimiterValue = "")
                }
            }
        }
    }
}
