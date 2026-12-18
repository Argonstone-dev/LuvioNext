package com.argon.luvionxt.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.data.settings.LocalTagOverride
import com.argon.luvionxt.download.Mp4Tagger
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Pure-Kotlin, atomic in-place tag writer for local audio files:
 * - **FLAC**: rewrites `VORBIS_COMMENT` metadata block while preserving `STREAMINFO`,
 *   `PICTURE` artwork, `SEEKTABLE`, and audio frames verbatim.
 * - **MP3**: rewrites ID3v2.3 frames (`TIT2`, `TPE1`, `TALB`, `TPE2`, `TRCK`, `TPOS`,
 *   `TCON`, `TYER`) while preserving `APIC` artwork, unknown frames, and MPEG audio frames.
 * - **M4A/MP4**: delegates to [Mp4Tagger] (preserving embedded artwork via retriever).
 * - **WAV / AIFF / WV / APE / DSF / OGG / OPUS**: saved as an app-only override in
 *   [AppSettings.localMusicTagOverrides] (never touches the file).
 */
object LocalTagWriter {

    data class EditableTags(
        val title: String,
        val artist: String,
        val album: String,
        val albumArtist: String,
        val trackNumber: Int?,
        val discNumber: Int?,
        val genre: String,
        val year: String,
    )

    sealed class SaveResult {
        data class Saved(val updatedSong: Song, val appOnly: Boolean) : SaveResult()
        data class NeedsWritePermission(val mediaUri: Uri) : SaveResult()
        data class Error(val message: String) : SaveResult()
    }

    sealed class BatchArtworkResult {
        data class Saved(
            val updatedSongs: List<Song>,
            val embeddedCount: Int,
            val appOnlyCount: Int,
        ) : BatchArtworkResult()
        data class NeedsWritePermission(val mediaUris: List<Uri>) : BatchArtworkResult()
        data class Error(val message: String) : BatchArtworkResult()
    }

    private val DIRECT_WRITE_EXTS = setOf("flac", "mp3", "m4a", "mp4")
    private const val MAX_MP4_BYTES = 64L * 1024 * 1024
    private const val MIN_MP4_BYTES = 16L * 1024 * 1024
    private const val MAX_TAG_REGION_BYTES = 24 * 1024 * 1024

    private fun maxMp4DirectBytes(): Long {
        val rt = Runtime.getRuntime()
        val used = (rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)
        val freeHeadroom = (rt.maxMemory() - used).coerceAtLeast(0L)
        // Mp4Tagger allocates ~3x file bytes transiently; scale limit to available headroom.
        return (freeHeadroom / 4L).coerceIn(MIN_MP4_BYTES, MAX_MP4_BYTES)
    }

    fun supportsDirectFileWrite(song: Song): Boolean {
        if (song.clipStartMs != null) return false
        val ext = songExtension(song) ?: return false
        return ext in DIRECT_WRITE_EXTS
    }

    fun songExtension(song: Song): String? =
        song.localPath?.substringAfterLast('.', "")?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() }
            ?: song.localFormat?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() }

    suspend fun saveTags(
        context: Context,
        song: Song,
        tags: EditableTags,
        afterSystemGrant: Boolean = false,
    ): SaveResult = withContext(Dispatchers.IO) {
        val updatedSong = song.copy(
            title = tags.title.trim().ifBlank { song.title },
            artist = tags.artist.trim().ifBlank { "Unknown Artist" },
            albumName = tags.album.trim().ifBlank { null },
            localAlbumArtist = tags.albumArtist.trim().ifBlank { null },
            trackNumber = tags.trackNumber,
            localDiscNumber = tags.discNumber,
            localGenre = tags.genre.trim().ifBlank { null },
            localYear = FastAudioTagReader.parseYear(tags.year),
        )
        val ext = songExtension(song)
        val file = song.localPath?.let(::File)?.takeIf { it.exists() && it.isFile }
        val directSupported = song.clipStartMs == null && ext in DIRECT_WRITE_EXTS &&
            (ext !in setOf("m4a", "mp4") || (file != null && file.length() <= maxMp4DirectBytes()))

        if (!directSupported) {
            return@withContext saveAppOnly(context, updatedSong, tags)
        }

        val canDirectFileWrite = file != null && file.canWrite() && LocalFileOps.hasAllFilesAccess()
        if (canDirectFileWrite && file != null) {
            val ok = runCatching {
                when (ext) {
                    "flac" -> writeFlacFile(file, tags)
                    "mp3" -> writeMp3File(file, tags)
                    "m4a", "mp4" -> writeMp4File(file, tags)
                    else -> false
                }
            }.getOrDefault(false)
            if (ok) {
                MediaScannerConnection.scanFile(context.applicationContext, arrayOf(file.path), null, null)
                val key = updatedSong.localUri ?: updatedSong.videoId
                clearTextOverridesPreservingArtwork(key, updatedSong.videoId)
                LocalLibraryIndex.updateSongInPlace(context, updatedSong, newLastModifiedMs = file.lastModified())
                return@withContext SaveResult.Saved(updatedSong, appOnly = false)
            }
        }

        // Scoped storage fallback (Android 11+ without All-Files access): use content:// write
        val contentUri = LocalFileOps.resolveMediaStoreUri(context, song)
        if (contentUri != null) {
            if (!afterSystemGrant && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R &&
                !LocalFileOps.hasAllFilesAccess()
            ) {
                return@withContext SaveResult.NeedsWritePermission(contentUri)
            }
            val ok = runCatching { writeViaContentUri(context, contentUri, ext!!, tags) }.getOrDefault(false)
            if (ok) {
                if (file != null) {
                    MediaScannerConnection.scanFile(context.applicationContext, arrayOf(file.path), null, null)
                }
                val key = updatedSong.localUri ?: updatedSong.videoId
                clearTextOverridesPreservingArtwork(key, updatedSong.videoId)
                LocalLibraryIndex.updateSongInPlace(context, updatedSong, newLastModifiedMs = System.currentTimeMillis())
                return@withContext SaveResult.Saved(updatedSong, appOnly = false)
            }
        }

        // If direct write failed (e.g. read-only SD card), never lose the user's edit — save app-only.
        saveAppOnly(context, updatedSong, tags)
    }

    private fun clearTextOverridesPreservingArtwork(vararg keys: String) {
        val current = AppSettings.localMusicTagOverrides.value
        val existingArt = keys.firstNotNullOfOrNull { current[it] }
            ?.takeIf { !it.customArtworkPath.isNullOrBlank() || it.preferEmbeddedCover }
        AppSettings.removeLocalTagOverrides(keys.toList())
        if (existingArt != null) {
            AppSettings.setLocalTagOverride(
                keys.first(),
                LocalTagOverride(
                    customArtworkPath = existingArt.customArtworkPath,
                    preferEmbeddedCover = existingArt.preferEmbeddedCover,
                ),
            )
        }
    }

    private suspend fun saveAppOnly(context: Context, updatedSong: Song, tags: EditableTags): SaveResult {
        val key = if (updatedSong.clipStartMs != null) updatedSong.videoId else (updatedSong.localUri ?: updatedSong.videoId)
        val existing = AppSettings.localMusicTagOverrides.value[key]
            ?: AppSettings.localMusicTagOverrides.value[updatedSong.videoId]
        AppSettings.setLocalTagOverride(
            key,
            LocalTagOverride(
                title = updatedSong.title,
                artist = updatedSong.artist,
                albumName = updatedSong.albumName,
                albumArtist = updatedSong.localAlbumArtist,
                trackNumber = tags.trackNumber,
                discNumber = tags.discNumber,
                genre = updatedSong.localGenre,
                year = updatedSong.localYear,
                customArtworkPath = existing?.customArtworkPath,
                preferEmbeddedCover = existing?.preferEmbeddedCover == true,
            ),
        )
        LocalLibraryIndex.updateSongInPlace(context, updatedSong)
        return SaveResult.Saved(updatedSong, appOnly = true)
    }

    // ── Artwork-only batch embedding & app-only fallback ──────────────────

    fun hasCustomArtworkOverride(song: Song): Boolean {
        val overrides = AppSettings.localMusicTagOverrides.value
        val key = if (song.clipStartMs != null) song.videoId else (song.localUri ?: song.videoId)
        val ov = overrides[key] ?: overrides[song.videoId] ?: return false
        return !ov.customArtworkPath.isNullOrBlank()
    }

    /**
     * Clears app-only custom artwork overrides for [songs] without touching any audio files.
     * Restores the track's own embedded / folder cover immediately.
     */
    suspend fun clearCustomArtworkOverrides(
        context: Context,
        songs: List<Song>,
    ): BatchArtworkResult = withContext(Dispatchers.IO) {
        if (songs.isEmpty()) return@withContext BatchArtworkResult.Saved(emptyList(), 0, 0)
        val appContext = context.applicationContext
        val updatedList = ArrayList<Song>(songs.size)
        val staleUrls = HashSet<String>()
        for (song in songs) {
            song.thumbnailUrl?.let(staleUrls::add)
            song.localAlbumArtwork?.let(staleUrls::add)
            val key = if (song.clipStartMs != null) song.videoId else (song.localUri ?: song.videoId)
            val existing = AppSettings.localMusicTagOverrides.value[key]
                ?: AppSettings.localMusicTagOverrides.value[song.videoId]
            val oldCustomPath = existing?.customArtworkPath
            val merged = (existing ?: LocalTagOverride()).copy(customArtworkPath = null)
            if (isEmptyOverride(merged)) {
                AppSettings.removeLocalTagOverrides(listOf(key, song.videoId))
            } else {
                AppSettings.setLocalTagOverride(key, merged)
            }
            deleteCustomFileIfUnused(oldCustomPath, excludeKey = key)
            val file = song.localPath?.let(::File)?.takeIf { it.exists() && it.isFile }
            val decorated = decorateAfterArtworkChange(
                song = song,
                modifiedMs = file?.lastModified()?.takeIf { it > 0L } ?: System.currentTimeMillis(),
                sizeBytes = file?.length() ?: (song.localFileSizeBytes ?: 0L),
                preferEmbedded = merged.preferEmbeddedCover,
            )
            decorated.thumbnailUrl?.let(staleUrls::add)
            decorated.localAlbumArtwork?.let(staleUrls::add)
            updatedList.add(decorated)
        }
        LocalArtwork.invalidateCoversFor(appContext, staleUrls)
        LocalLibraryIndex.updateSongsInPlace(appContext, updatedList)
        LocalGroups.clearCaches()
        BatchArtworkResult.Saved(updatedSongs = updatedList, embeddedCount = 0, appOnlyCount = updatedList.size)
    }

    /**
     * Replaces artwork for one or more local songs. Embeds JPEG directly into FLAC/MP3/M4A files
     * without touching any text tags or lyrics, requests a single batch MediaStore write permission
     * on Android 11+ when needed, and falls back to app-only custom artwork storage for unsupported
     * formats (WAV/AIFF/WV/APE/DSF) or read-only storage.
     */
    suspend fun saveArtworkBatch(
        context: Context,
        songs: List<Song>,
        jpeg: NormalizedJpeg,
        afterSystemGrant: Boolean = false,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): BatchArtworkResult = withContext(Dispatchers.IO) {
        if (songs.isEmpty()) return@withContext BatchArtworkResult.Saved(emptyList(), 0, 0)
        val appContext = context.applicationContext

        // Pre-flight Android 11+ batch write permission for all MediaStore tracks needing it.
        if (!afterSystemGrant && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R &&
            !LocalFileOps.hasAllFilesAccess()
        ) {
            val needUris = songs.mapNotNull { song ->
                val ext = songExtension(song)
                val file = song.localPath?.let(::File)?.takeIf { it.exists() && it.isFile }
                val directSupported = song.clipStartMs == null && ext in DIRECT_WRITE_EXTS &&
                    (ext !in setOf("m4a", "mp4") || (file == null || file.length() <= maxMp4DirectBytes()))
                val isSaf = song.localUri?.startsWith("content://com.android.externalstorage") == true
                if (!directSupported || isSaf) null else LocalFileOps.resolveMediaStoreUri(appContext, song)
            }.distinct()
            if (needUris.isNotEmpty()) {
                return@withContext BatchArtworkResult.NeedsWritePermission(needUris)
            }
        }

        val updatedList = ArrayList<Song>(songs.size)
        val modifiedByKey = HashMap<String, Long>(songs.size)
        val scanPaths = ArrayList<String>()
        val staleUrls = HashSet<String>()
        var embeddedCount = 0
        var appOnlyCount = 0

        // Shared custom artwork file for any app-only fallback tracks in this batch.
        var sharedCustomPath: String? = null
        fun ensureCustomArtFile(): String? {
            sharedCustomPath?.let { return it }
            val dir = File(appContext.filesDir, "custom_art").apply { mkdirs() }
            val digest = MessageDigest.getInstance("SHA-256").digest(jpeg.bytes)
                .take(12).joinToString("") { "%02x".format(it) }
            val out = File(dir, "art_${digest}_${System.currentTimeMillis()}.jpg")
            return runCatching {
                out.writeBytes(jpeg.bytes)
                out.absolutePath.also { sharedCustomPath = it }
            }.getOrNull()
        }

        for ((index, song) in songs.withIndex()) {
            onProgress(index, songs.size)
            song.thumbnailUrl?.let(staleUrls::add)
            song.localAlbumArtwork?.let(staleUrls::add)

            val ext = songExtension(song)
            val file = song.localPath?.let(::File)?.takeIf { it.exists() && it.isFile }
            val directSupported = song.clipStartMs == null && ext in DIRECT_WRITE_EXTS &&
                (ext !in setOf("m4a", "mp4") || (file == null || file.length() <= maxMp4DirectBytes()))
            val key = if (song.clipStartMs != null) song.videoId else (song.localUri ?: song.videoId)
            val existingOverride = AppSettings.localMusicTagOverrides.value[key]
                ?: AppSettings.localMusicTagOverrides.value[song.videoId]

            var embedded = false
            var newModMs = System.currentTimeMillis()
            var newSizeBytes = file?.length() ?: (song.localFileSizeBytes ?: 0L)

            if (directSupported && ext != null) {
                val canDirectFileWrite = file != null && file.canWrite() && LocalFileOps.hasAllFilesAccess()
                if (canDirectFileWrite && file != null) {
                    embedded = runCatching { writeArtworkFile(file, ext, jpeg) }.getOrDefault(false)
                    if (embedded) {
                        newModMs = file.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
                        newSizeBytes = file.length()
                        scanPaths.add(file.path)
                    }
                }
                if (!embedded) {
                    val safUri = song.localUri
                        ?.takeIf { it.startsWith("content://com.android.externalstorage") }
                        ?.let { runCatching { Uri.parse(it) }.getOrNull() }
                    val targetUri = safUri ?: LocalFileOps.resolveMediaStoreUri(appContext, song)
                    if (targetUri != null) {
                        embedded = runCatching {
                            writeArtworkViaContentUri(appContext, targetUri, ext, jpeg)
                        }.getOrDefault(false)
                        if (embedded) {
                            newModMs = file?.lastModified()?.takeIf { it > 0L } ?: System.currentTimeMillis()
                            newSizeBytes = file?.length()?.takeIf { it > 0L }
                                ?: ((song.localFileSizeBytes ?: 0L) + (jpeg?.bytes?.size ?: 0))
                        }
                    }
                }
            }

            if (embedded) {
                embeddedCount++
                val mergedOverride = (existingOverride ?: LocalTagOverride()).copy(
                    customArtworkPath = null,
                    preferEmbeddedCover = true,
                )
                AppSettings.setLocalTagOverride(key, mergedOverride)
                deleteCustomFileIfUnused(existingOverride?.customArtworkPath, excludeKey = key)
                val decorated = decorateAfterArtworkChange(
                    song = song,
                    modifiedMs = newModMs,
                    sizeBytes = newSizeBytes,
                    preferEmbedded = true,
                )
                decorated.thumbnailUrl?.let(staleUrls::add)
                decorated.localAlbumArtwork?.let(staleUrls::add)
                updatedList.add(decorated)
                modifiedByKey[key] = newModMs
            } else {
                // App-only fallback: write the new custom art file BEFORE touching the old override.
                val customPath = ensureCustomArtFile()
                    ?: return@withContext BatchArtworkResult.Error("Could not save custom artwork")
                appOnlyCount++
                val mergedOverride = (existingOverride ?: LocalTagOverride()).copy(
                    customArtworkPath = customPath,
                    preferEmbeddedCover = false,
                )
                AppSettings.setLocalTagOverride(key, mergedOverride)
                if (existingOverride?.customArtworkPath != customPath) {
                    deleteCustomFileIfUnused(existingOverride?.customArtworkPath, excludeKey = key)
                }
                val fileUrl = "file://$customPath"
                val updated = song.copy(thumbnailUrl = fileUrl, localAlbumArtwork = fileUrl)
                updated.thumbnailUrl?.let(staleUrls::add)
                updated.localAlbumArtwork?.let(staleUrls::add)
                updatedList.add(updated)
            }
        }
        onProgress(songs.size, songs.size)

        if (scanPaths.isNotEmpty()) {
            MediaScannerConnection.scanFile(appContext, scanPaths.toTypedArray(), null, null)
        }
        LocalArtwork.invalidateCoversFor(appContext, staleUrls)
        LocalLibraryIndex.updateSongsInPlace(appContext, updatedList, modifiedByKey)
        LocalGroups.clearCaches()

        BatchArtworkResult.Saved(
            updatedSongs = updatedList,
            embeddedCount = embeddedCount,
            appOnlyCount = appOnlyCount,
        )
    }

    private fun decorateAfterArtworkChange(
        song: Song,
        modifiedMs: Long,
        sizeBytes: Long,
        preferEmbedded: Boolean,
    ): Song {
        val folder = song.localPath?.let { File(it).parentFile }
        val sidecars = folder?.let(LocalArtwork::scanDirectoryCovers).orEmpty()
        val decorated = LocalArtwork.decorateOne(
            song = song,
            sidecars = sidecars,
            mediaRevision = LocalArtwork.FileRevisionToken(modifiedMs, sizeBytes),
        )
        return if (preferEmbedded && decorated.localAlbumArtwork != null) {
            decorated.copy(localAlbumArtwork = LocalArtwork.promoteEmbeddedCover(decorated.localAlbumArtwork!!))
        } else {
            decorated
        }
    }

    private fun isEmptyOverride(ov: LocalTagOverride): Boolean =
        ov.title == null && ov.artist == null && ov.albumName == null && ov.albumArtist == null &&
            ov.trackNumber == null && ov.discNumber == null && ov.genre == null && ov.year == null &&
            ov.customArtworkPath == null && !ov.preferEmbeddedCover

    private fun deleteCustomFileIfUnused(path: String?, excludeKey: String) {
        if (path.isNullOrBlank()) return
        val stillReferenced = AppSettings.localMusicTagOverrides.value.any { (k, ov) ->
            k != excludeKey && ov.customArtworkPath == path
        }
        if (!stillReferenced) {
            runCatching { File(path).delete() }
        }
    }

    private fun writeArtworkFile(file: File, ext: String, jpeg: NormalizedJpeg?): Boolean {
        if (ext == "m4a" || ext == "mp4") {
            if (file.length() > maxMp4DirectBytes()) return false
            val original = file.readBytes()
            val rewritten = Mp4Tagger.replaceCover(original, jpeg?.bytes, coverIsPng = false)
            if (rewritten === original && jpeg != null) return false
            val tmp = File(file.parentFile ?: return false, ".${file.name}.rechord.tmp")
            return try {
                tmp.writeBytes(rewritten)
                replaceAtomically(tmp, file)
            } catch (_: Exception) {
                runCatching { tmp.delete() }
                false
            }
        }
        val tmp = File(file.parentFile ?: return false, ".${file.name}.rechord.tmp")
        return try {
            val ok = BufferedInputStream(FileInputStream(file), 64 * 1024).use { input ->
                BufferedOutputStream(FileOutputStream(tmp), 64 * 1024).use { output ->
                    when (ext) {
                        "flac" -> rewriteFlacArtworkOnly(input, output, jpeg)
                        "mp3" -> rewriteMp3ArtworkOnly(input, output, jpeg)
                        else -> false
                    }
                }
            }
            if (!ok) {
                tmp.delete()
                return false
            }
            replaceAtomically(tmp, file)
        } catch (_: Exception) {
            runCatching { tmp.delete() }
            false
        }
    }

    private fun writeArtworkViaContentUri(
        context: Context,
        uri: Uri,
        ext: String,
        jpeg: NormalizedJpeg?,
    ): Boolean {
        val tmpIn = File.createTempFile("rechord-art-in-", ".$ext", context.cacheDir)
        val tmpOut = File.createTempFile("rechord-art-out-", ".$ext", context.cacheDir)
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tmpIn).use { output -> input.copyTo(output) }
            } ?: return false
            val ok = when (ext) {
                "flac" -> FileInputStream(tmpIn).use { i -> FileOutputStream(tmpOut).use { o -> rewriteFlacArtworkOnly(i, o, jpeg) } }
                "mp3" -> FileInputStream(tmpIn).use { i -> FileOutputStream(tmpOut).use { o -> rewriteMp3ArtworkOnly(i, o, jpeg) } }
                "m4a", "mp4" -> {
                    if (tmpIn.length() > maxMp4DirectBytes()) return false
                    val original = tmpIn.readBytes()
                    val rewritten = Mp4Tagger.replaceCover(original, jpeg?.bytes, coverIsPng = false)
                    if (rewritten === original && jpeg != null) return false
                    tmpOut.writeBytes(rewritten)
                    true
                }
                else -> false
            }
            if (!ok) return false
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                FileInputStream(tmpOut).use { input -> input.copyTo(out) }
            } ?: return false
            true
        } finally {
            runCatching { tmpIn.delete() }
            runCatching { tmpOut.delete() }
        }
    }

    internal fun rewriteFlacArtworkOnly(
        input: InputStream,
        output: OutputStream,
        jpeg: NormalizedJpeg?,
    ): Boolean {
        val magic = readExact(input, 4) ?: return false
        if (String(magic, Charsets.ISO_8859_1) != "fLaC") return false

        val blocks = ArrayList<Pair<Int, ByteArray>>()
        var totalBlockBytes = 0
        while (true) {
            val hdr = readExact(input, 4) ?: return false
            val isLast = (hdr[0].toInt() and 0x80) != 0
            val type = hdr[0].toInt() and 0x7F
            val len = ((hdr[1].toInt() and 0xFF) shl 16) or
                ((hdr[2].toInt() and 0xFF) shl 8) or
                (hdr[3].toInt() and 0xFF)
            totalBlockBytes += len
            if (len < 0 || totalBlockBytes > MAX_TAG_REGION_BYTES) return false
            val payload = readExact(input, len) ?: return false
            if (type != 6) {
                blocks.add(type to payload)
            }
            if (isLast) break
        }

        if (jpeg != null && jpeg.bytes.isNotEmpty()) {
            blocks.add(6 to encodeFlacPictureBlock(jpeg))
        }

        output.write(magic)
        for (i in blocks.indices) {
            val (type, payload) = blocks[i]
            val lastBit = if (i == blocks.lastIndex) 0x80 else 0
            val len = payload.size
            output.write(lastBit or (type and 0x7F))
            output.write((len ushr 16) and 0xFF)
            output.write((len ushr 8) and 0xFF)
            output.write(len and 0xFF)
            output.write(payload)
        }
        input.copyTo(output, bufferSize = 64 * 1024)
        output.flush()
        return true
    }

    private fun encodeFlacPictureBlock(jpeg: NormalizedJpeg): ByteArray {
        val mime = "image/jpeg".toByteArray(Charsets.ISO_8859_1)
        val out = ByteArrayOutputStream(32 + mime.size + jpeg.bytes.size)
        writeBe32(out, 3) // Picture type 3 = Cover (front)
        writeBe32(out, mime.size)
        out.write(mime)
        writeBe32(out, 0) // Description length
        writeBe32(out, jpeg.width)
        writeBe32(out, jpeg.height)
        writeBe32(out, 24) // Color depth
        writeBe32(out, 0) // Indexed colors
        writeBe32(out, jpeg.bytes.size)
        out.write(jpeg.bytes)
        return out.toByteArray()
    }

    internal fun rewriteMp3ArtworkOnly(
        input: InputStream,
        output: OutputStream,
        jpeg: NormalizedJpeg?,
    ): Boolean {
        val preservedFrames = ArrayList<Triple<String, ByteArray, ByteArray>>()
        val prefix = ByteArray(10)
        val firstRead = readUpTo(input, prefix)
        var pendingPrefix: ByteArray? = null
        var targetMajor = 3

        if (firstRead == 10 && prefix[0] == 'I'.code.toByte() && prefix[1] == 'D'.code.toByte() && prefix[2] == '3'.code.toByte()) {
            val major = prefix[3].toInt() and 0xFF
            val flags = prefix[5].toInt() and 0xFF
            // Avoid corrupting rare tag-level unsynchronized ID3v2 streams.
            if ((flags and 0x80) != 0) return false
            if (major != 3 && major != 4) return false
            targetMajor = major

            val tagSize = ((prefix[6].toInt() and 0x7F) shl 21) or
                ((prefix[7].toInt() and 0x7F) shl 14) or
                ((prefix[8].toInt() and 0x7F) shl 7) or
                (prefix[9].toInt() and 0x7F)
            if (tagSize < 0 || tagSize > MAX_TAG_REGION_BYTES) return false
            val tagBody = readExact(input, tagSize) ?: return false

            var pos = 0
            if ((flags and 0x40) != 0 && tagBody.size >= 4) {
                // Skip extended header (v2.3 excludes 4-byte size field; v2.4 syncsafe includes it).
                pos = if (major == 4) {
                    ((tagBody[0].toInt() and 0x7F) shl 21) or
                        ((tagBody[1].toInt() and 0x7F) shl 14) or
                        ((tagBody[2].toInt() and 0x7F) shl 7) or
                        (tagBody[3].toInt() and 0x7F)
                } else {
                    4 + (((tagBody[0].toInt() and 0xFF) shl 24) or
                        ((tagBody[1].toInt() and 0xFF) shl 16) or
                        ((tagBody[2].toInt() and 0xFF) shl 8) or
                        (tagBody[3].toInt() and 0xFF))
                }
                if (pos < 0 || pos > tagBody.size) return false
            }

            while (pos + 10 <= tagBody.size) {
                if (tagBody[pos] == 0.toByte()) break
                val id = String(tagBody, pos, 4, Charsets.ISO_8859_1)
                val frameSize = if (major == 4) {
                    ((tagBody[pos + 4].toInt() and 0x7F) shl 21) or
                        ((tagBody[pos + 5].toInt() and 0x7F) shl 14) or
                        ((tagBody[pos + 6].toInt() and 0x7F) shl 7) or
                        (tagBody[pos + 7].toInt() and 0x7F)
                } else {
                    ((tagBody[pos + 4].toInt() and 0xFF) shl 24) or
                        ((tagBody[pos + 5].toInt() and 0xFF) shl 16) or
                        ((tagBody[pos + 6].toInt() and 0xFF) shl 8) or
                        (tagBody[pos + 7].toInt() and 0xFF)
                }
                val frameFlags = byteArrayOf(tagBody[pos + 8], tagBody[pos + 9])
                pos += 10
                if (frameSize < 0 || pos + frameSize > tagBody.size) break
                if (frameSize == 0) continue
                if (id != "APIC") {
                    preservedFrames.add(Triple(id, frameFlags, tagBody.copyOfRange(pos, pos + frameSize)))
                }
                pos += frameSize
            }
            // ID3v2.4 footer flag (0x10): skip trailing 10-byte `3DI` footer so it doesn't leak into MPEG audio.
            if (major == 4 && (flags and 0x10) != 0) {
                readExact(input, 10) ?: return false
            }
        } else if (firstRead > 0) {
            pendingPrefix = prefix.copyOf(firstRead)
            if (jpeg == null || jpeg.bytes.isEmpty()) {
                output.write(pendingPrefix)
                input.copyTo(output, bufferSize = 64 * 1024)
                output.flush()
                return true
            }
        }

        val framesOut = ByteArrayOutputStream()
        fun writeFrame(id: String, frameFlags: ByteArray, payload: ByteArray) {
            framesOut.write(id.toByteArray(Charsets.ISO_8859_1))
            val sz = payload.size
            if (targetMajor == 4) {
                framesOut.write((sz ushr 21) and 0x7F)
                framesOut.write((sz ushr 14) and 0x7F)
                framesOut.write((sz ushr 7) and 0x7F)
                framesOut.write(sz and 0x7F)
            } else {
                framesOut.write((sz ushr 24) and 0xFF)
                framesOut.write((sz ushr 16) and 0xFF)
                framesOut.write((sz ushr 8) and 0xFF)
                framesOut.write(sz and 0xFF)
            }
            framesOut.write(frameFlags)
            framesOut.write(payload)
        }

        for ((id, frameFlags, payload) in preservedFrames) {
            writeFrame(id, frameFlags, payload)
        }
        if (jpeg != null && jpeg.bytes.isNotEmpty()) {
            val mime = "image/jpeg".toByteArray(Charsets.ISO_8859_1)
            val apic = ByteArrayOutputStream(mime.size + 4 + jpeg.bytes.size).apply {
                write(0) // ISO-8859-1 encoding
                write(mime)
                write(0) // NUL-terminated MIME
                write(3) // Picture type 3 = Cover (front)
                write(0) // Empty NUL-terminated description
                write(jpeg.bytes)
            }.toByteArray()
            writeFrame("APIC", byteArrayOf(0, 0), apic)
        }

        val bodyBytes = framesOut.toByteArray()
        val sz = bodyBytes.size
        output.write(
            byteArrayOf(
                'I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(),
                targetMajor.toByte(), 0, 0,
                ((sz ushr 21) and 0x7F).toByte(),
                ((sz ushr 14) and 0x7F).toByte(),
                ((sz ushr 7) and 0x7F).toByte(),
                (sz and 0x7F).toByte(),
            ),
        )
        output.write(bodyBytes)
        if (pendingPrefix != null) output.write(pendingPrefix)
        input.copyTo(output, bufferSize = 64 * 1024)
        output.flush()
        return true
    }

    private fun writeBe32(out: ByteArrayOutputStream, v: Int) {
        out.write((v ushr 24) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    private fun writeViaContentUri(context: Context, uri: Uri, ext: String, tags: EditableTags): Boolean {
        val tmpIn = File.createTempFile("rechord-tag-in-", ".$ext", context.cacheDir)
        val tmpOut = File.createTempFile("rechord-tag-out-", ".$ext", context.cacheDir)
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tmpIn).use { output -> input.copyTo(output) }
            } ?: return false
            val ok = when (ext) {
                "flac" -> FileInputStream(tmpIn).use { i -> FileOutputStream(tmpOut).use { o -> rewriteFlacStream(i, o, tags) } }
                "mp3" -> FileInputStream(tmpIn).use { i -> FileOutputStream(tmpOut).use { o -> rewriteMp3Stream(i, o, tags) } }
                "m4a", "mp4" -> {
                    val rewritten = rewriteMp4Bytes(tmpIn, tags) ?: return false
                    tmpOut.writeBytes(rewritten)
                    true
                }
                else -> false
            }
            if (!ok) return false
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                FileInputStream(tmpOut).use { input -> input.copyTo(out) }
            } ?: return false
            true
        } finally {
            runCatching { tmpIn.delete() }
            runCatching { tmpOut.delete() }
        }
    }

    // ── FLAC VORBIS_COMMENT atomic writer ─────────────────────────────────

    internal fun writeFlacFile(file: File, tags: EditableTags): Boolean {
        val tmp = File(file.parentFile ?: return false, ".${file.name}.rechord.tmp")
        return try {
            val ok = BufferedInputStream(FileInputStream(file), 64 * 1024).use { input ->
                BufferedOutputStream(FileOutputStream(tmp), 64 * 1024).use { output ->
                    rewriteFlacStream(input, output, tags)
                }
            }
            if (!ok) {
                tmp.delete()
                return false
            }
            replaceAtomically(tmp, file)
        } catch (_: Exception) {
            runCatching { tmp.delete() }
            false
        }
    }

    internal fun rewriteFlacStream(input: InputStream, output: OutputStream, tags: EditableTags): Boolean {
        val magic = readExact(input, 4) ?: return false
        if (String(magic, Charsets.ISO_8859_1) != "fLaC") return false

        val blocks = ArrayList<Pair<Int, ByteArray>>()
        var vendor = "ReChord"
        val existingComments = LinkedHashMap<String, String>()
        var totalBlockBytes = 0

        while (true) {
            val hdr = readExact(input, 4) ?: return false
            val isLast = (hdr[0].toInt() and 0x80) != 0
            val type = hdr[0].toInt() and 0x7F
            val len = ((hdr[1].toInt() and 0xFF) shl 16) or
                ((hdr[2].toInt() and 0xFF) shl 8) or
                (hdr[3].toInt() and 0xFF)
            totalBlockBytes += len
            if (len < 0 || totalBlockBytes > MAX_TAG_REGION_BYTES) return false
            val payload = readExact(input, len) ?: return false
            if (type == 4) {
                parseVorbisCommentsPreserving(payload, existingComments)?.let { vendor = it }
            } else {
                blocks.add(type to payload)
            }
            if (isLast) break
        }

        // Update edited fields while preserving any extra Vorbis comments (ReplayGain, MusicBrainz, etc.)
        fun putOrRemove(key: String, value: String?) {
            existingComments.keys.removeAll { it.equals(key, ignoreCase = true) }
            if (!value.isNullOrBlank()) existingComments[key] = value.trim()
        }
        putOrRemove("TITLE", tags.title)
        putOrRemove("ARTIST", tags.artist)
        putOrRemove("ALBUM", tags.album)
        putOrRemove("ALBUMARTIST", tags.albumArtist)
        existingComments.keys.removeAll { it.equals("ALBUM ARTIST", ignoreCase = true) }
        putOrRemove("TRACKNUMBER", tags.trackNumber?.toString())
        putOrRemove("DISCNUMBER", tags.discNumber?.toString())
        putOrRemove("GENRE", tags.genre)
        putOrRemove("DATE", tags.year)
        // Always remove duplicate YEAR alias; preserve Picard ORIGINALDATE unless the user
        // explicitly cleared the year (so a cleared year cannot snap back on rescan).
        existingComments.keys.removeAll { it.equals("YEAR", ignoreCase = true) }
        if (tags.year.isBlank()) {
            existingComments.keys.removeAll { it.equals("ORIGINALDATE", ignoreCase = true) }
        }

        val vorbisPayload = encodeVorbisComments(vendor, existingComments)
        // Insert VORBIS_COMMENT right after STREAMINFO (index 1)
        val insertIdx = if (blocks.isNotEmpty() && blocks[0].first == 0) 1 else 0
        blocks.add(insertIdx, 4 to vorbisPayload)

        output.write(magic)
        for (i in blocks.indices) {
            val (type, payload) = blocks[i]
            val lastBit = if (i == blocks.lastIndex) 0x80 else 0
            val len = payload.size
            output.write(lastBit or (type and 0x7F))
            output.write((len ushr 16) and 0xFF)
            output.write((len ushr 8) and 0xFF)
            output.write(len and 0xFF)
            output.write(payload)
        }
        input.copyTo(output, bufferSize = 64 * 1024)
        output.flush()
        return true
    }

    private fun parseVorbisCommentsPreserving(data: ByteArray, out: MutableMap<String, String>): String? {
        if (data.size < 8) return null
        var off = 0
        val vendorLen = le32(data, off)
        off += 4
        if (vendorLen < 0 || off + vendorLen + 4 > data.size) return null
        val vendor = String(data, off, vendorLen, Charsets.UTF_8)
        off += vendorLen
        val count = le32(data, off)
        off += 4
        for (i in 0 until count.coerceIn(0, 1024)) {
            if (off + 4 > data.size) break
            val len = le32(data, off)
            off += 4
            if (len < 0 || off + len > data.size) break
            val entry = String(data, off, len, Charsets.UTF_8)
            off += len
            val eq = entry.indexOf('=')
            if (eq > 0) {
                val k = entry.substring(0, eq).uppercase(Locale.ROOT)
                val v = entry.substring(eq + 1)
                out[k] = v
            }
        }
        return vendor
    }

    private fun encodeVorbisComments(vendor: String, comments: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        val vendorBytes = vendor.toByteArray(Charsets.UTF_8)
        writeLe32(out, vendorBytes.size)
        out.write(vendorBytes)
        writeLe32(out, comments.size)
        for ((k, v) in comments) {
            val bytes = "$k=$v".toByteArray(Charsets.UTF_8)
            writeLe32(out, bytes.size)
            out.write(bytes)
        }
        return out.toByteArray()
    }

    // ── MP3 ID3v2.3 atomic writer ─────────────────────────────────────────

    internal fun writeMp3File(file: File, tags: EditableTags): Boolean {
        val tmp = File(file.parentFile ?: return false, ".${file.name}.rechord.tmp")
        return try {
            val ok = BufferedInputStream(FileInputStream(file), 64 * 1024).use { input ->
                BufferedOutputStream(FileOutputStream(tmp), 64 * 1024).use { output ->
                    rewriteMp3Stream(input, output, tags)
                }
            }
            if (!ok) {
                tmp.delete()
                return false
            }
            replaceAtomically(tmp, file)
        } catch (_: Exception) {
            runCatching { tmp.delete() }
            false
        }
    }

    private val REPLACED_ID3_FRAMES = setOf("TIT2", "TPE1", "TALB", "TPE2", "TRCK", "TPOS", "TCON", "TYER", "TDRC")
    private val FALLBACK_YEAR_ID3_FRAMES = setOf("TDOR", "TORY")

    internal fun rewriteMp3Stream(input: InputStream, output: OutputStream, tags: EditableTags): Boolean {
        val preservedFrames = ArrayList<Pair<String, ByteArray>>()
        val prefix = ByteArray(10)
        val firstRead = readUpTo(input, prefix)
        var pendingPrefix: ByteArray? = null

        if (firstRead == 10 && prefix[0] == 'I'.code.toByte() && prefix[1] == 'D'.code.toByte() && prefix[2] == '3'.code.toByte()) {
            val major = prefix[3].toInt() and 0xFF
            val flags = prefix[5].toInt() and 0xFF
            val tagSize = ((prefix[6].toInt() and 0x7F) shl 21) or
                ((prefix[7].toInt() and 0x7F) shl 14) or
                ((prefix[8].toInt() and 0x7F) shl 7) or
                (prefix[9].toInt() and 0x7F)
            if (tagSize < 0 || tagSize > MAX_TAG_REGION_BYTES) return false
            val tagBody = readExact(input, tagSize) ?: return false
            if (major == 3 || major == 4) {
                var pos = 0
                if ((flags and 0x40) != 0 && pos + 4 <= tagBody.size) {
                    val extSize = if (major == 4) {
                        ((tagBody[pos].toInt() and 0x7F) shl 21) or
                            ((tagBody[pos + 1].toInt() and 0x7F) shl 14) or
                            ((tagBody[pos + 2].toInt() and 0x7F) shl 7) or
                            (tagBody[pos + 3].toInt() and 0x7F)
                    } else {
                        ((tagBody[pos].toInt() and 0xFF) shl 24) or
                            ((tagBody[pos + 1].toInt() and 0xFF) shl 16) or
                            ((tagBody[pos + 2].toInt() and 0xFF) shl 8) or
                            (tagBody[pos + 3].toInt() and 0xFF)
                    }
                    val skip = if (major == 4) extSize else extSize + 4
                    if (skip > 0) pos = minOf(pos + skip, tagBody.size)
                }
                while (pos + 10 <= tagBody.size) {
                    if (tagBody[pos] == 0.toByte()) break
                    val id = String(tagBody, pos, 4, Charsets.ISO_8859_1)
                    val frameSize = if (major == 4) {
                        ((tagBody[pos + 4].toInt() and 0x7F) shl 21) or
                            ((tagBody[pos + 5].toInt() and 0x7F) shl 14) or
                            ((tagBody[pos + 6].toInt() and 0x7F) shl 7) or
                            (tagBody[pos + 7].toInt() and 0x7F)
                    } else {
                        ((tagBody[pos + 4].toInt() and 0xFF) shl 24) or
                            ((tagBody[pos + 5].toInt() and 0xFF) shl 16) or
                            ((tagBody[pos + 6].toInt() and 0xFF) shl 8) or
                            (tagBody[pos + 7].toInt() and 0xFF)
                    }
                    pos += 10
                    if (frameSize <= 0 || pos + frameSize > tagBody.size) break
                    if (id !in REPLACED_ID3_FRAMES && !(tags.year.isBlank() && id in FALLBACK_YEAR_ID3_FRAMES)) {
                        preservedFrames.add(id to tagBody.copyOfRange(pos, pos + frameSize))
                    }
                    pos += frameSize
                }
            }
        } else if (firstRead > 0) {
            pendingPrefix = prefix.copyOf(firstRead)
        }

        val framesOut = ByteArrayOutputStream()
        fun writeId3Frame(id: String, payload: ByteArray) {
            framesOut.write(id.toByteArray(Charsets.ISO_8859_1))
            val sz = payload.size
            framesOut.write((sz ushr 24) and 0xFF)
            framesOut.write((sz ushr 16) and 0xFF)
            framesOut.write((sz ushr 8) and 0xFF)
            framesOut.write(sz and 0xFF)
            framesOut.write(0)
            framesOut.write(0)
            framesOut.write(payload)
        }
        fun writeTextFrame(id: String, value: String?) {
            val v = value?.trim()?.takeIf { it.isNotEmpty() } ?: return
            // ID3v2.3 UTF-16 with BOM (encoding byte = 1) is universally supported by Android & desktop players.
            val encoded = v.toByteArray(Charsets.UTF_16)
            val payload = ByteArray(1 + encoded.size)
            payload[0] = 1
            System.arraycopy(encoded, 0, payload, 1, encoded.size)
            writeId3Frame(id, payload)
        }

        writeTextFrame("TIT2", tags.title)
        writeTextFrame("TPE1", tags.artist)
        writeTextFrame("TALB", tags.album)
        writeTextFrame("TPE2", tags.albumArtist)
        writeTextFrame("TRCK", tags.trackNumber?.toString())
        writeTextFrame("TPOS", tags.discNumber?.toString())
        writeTextFrame("TCON", tags.genre)
        writeTextFrame("TYER", tags.year)
        for ((id, payload) in preservedFrames) {
            writeId3Frame(id, payload)
        }

        val bodyBytes = framesOut.toByteArray()
        val sz = bodyBytes.size
        output.write(
            byteArrayOf(
                'I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(),
                3, 0, 0, // ID3v2.3.0, flags=0
                ((sz ushr 21) and 0x7F).toByte(),
                ((sz ushr 14) and 0x7F).toByte(),
                ((sz ushr 7) and 0x7F).toByte(),
                (sz and 0x7F).toByte(),
            ),
        )
        output.write(bodyBytes)
        if (pendingPrefix != null) output.write(pendingPrefix)
        input.copyTo(output, bufferSize = 64 * 1024)
        output.flush()
        return true
    }

    // ── M4A/MP4 writer (via existing Mp4Tagger) ───────────────────────────

    private fun writeMp4File(file: File, tags: EditableTags): Boolean {
        val rewritten = rewriteMp4Bytes(file, tags) ?: return false
        val tmp = File(file.parentFile ?: return false, ".${file.name}.rechord.tmp")
        return try {
            tmp.writeBytes(rewritten)
            replaceAtomically(tmp, file)
        } catch (_: Exception) {
            runCatching { tmp.delete() }
            false
        }
    }

    private fun rewriteMp4Bytes(file: File, tags: EditableTags): ByteArray? {
        if (file.length() > maxMp4DirectBytes()) return null
        return Mp4Tagger.replaceTagsOrNull(
            bytes = file.readBytes(),
            title = tags.title,
            artist = tags.artist,
            album = tags.album.trim().ifBlank { null },
            albumArtist = tags.albumArtist.trim().ifBlank { null },
            trackNumber = tags.trackNumber,
            discNumber = tags.discNumber,
            genre = tags.genre.trim().ifBlank { null },
            year = tags.year.trim().ifBlank { null },
        )
    }

    // ── Helpers ───────────────────────────────────────────────────────────

    private fun replaceAtomically(tmp: File, target: File): Boolean {
        if (tmp.renameTo(target)) return true
        // Cross-filesystem or Android FUSE fallback: copy bytes in place then delete temp.
        return try {
            FileInputStream(tmp).use { input ->
                FileOutputStream(target, false).use { output -> input.copyTo(output, 64 * 1024) }
            }
            tmp.delete()
            true
        } catch (_: Exception) {
            runCatching { tmp.delete() }
            false
        }
    }

    private fun readExact(stream: InputStream, count: Int): ByteArray? {
        if (count == 0) return ByteArray(0)
        val buf = ByteArray(count)
        var off = 0
        while (off < count) {
            val n = stream.read(buf, off, count - off)
            if (n <= 0) return null
            off += n
        }
        return buf
    }

    private fun readUpTo(stream: InputStream, buf: ByteArray): Int {
        var off = 0
        while (off < buf.size) {
            val n = stream.read(buf, off, buf.size - off)
            if (n <= 0) break
            off += n
        }
        return off
    }

    private fun le32(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or
            ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or
            ((b[o + 3].toInt() and 0xFF) shl 24)

    private fun writeLe32(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 24) and 0xFF)
    }
}
