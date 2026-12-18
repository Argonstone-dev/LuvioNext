package com.argon.luvionxt.data.backup

import android.content.Context
import com.argon.luvionxt.BuildConfig
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.data.settings.SearchHistory
import com.argon.luvionxt.data.stats.Backup
import com.argon.luvionxt.data.stats.BucketMath
import com.argon.luvionxt.data.stats.ListeningStats
import com.argon.luvionxt.data.stats.PeerListening
import com.argon.luvionxt.data.stats.StoredBucket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipException

/**
 * Who this install is, as far as sync is concerned.
 *
 * [deviceId] names the *partition* this phone writes — the only listening it
 * ever uploads — and is null until the listener has chosen to back up as a new
 * device or restore as an existing one. [installId] names this install, and is
 * what a device's manifest records as its owner: when someone restores *as*
 * this device on another phone, the owner changes, and this install finds out
 * on its next sync (see [ReplaySync.sync]).
 */
data class DeviceIdentity(
    val installId: String,
    val deviceId: String? = null,
    val deviceName: String = "",
    /**
     * The manifest's Drive timestamp when this install adopted [deviceId], or
     * null for one it created. A manifest owned by another install and stamped
     * differently means another phone has written it since.
     */
    val adoptedManifestAt: String? = null,
)

/**
 * One device's record in Drive, written *after* its months: a peer reads only
 * the months listed here, so a sync cut off halfway is never half-read.
 */
@Serializable
data class DeviceManifest(
    val schema: Int = SCHEMA,
    val deviceId: String,
    val name: String = "",
    val ownerInstall: String = "",
    val updatedAt: Long = 0L,
    val versionName: String = "",
    /** Month → SHA-256 of its canonical bytes. */
    val months: Map<String, String> = emptyMap(),
    /** That device's settings, restored only by restoring as it. */
    val settings: Map<String, Backup.PrefValue> = emptyMap(),
) {
    companion object {
        const val SCHEMA = 1
    }
}

/** A device found in Drive, for the device list and the chooser. */
data class RemoteDevice(
    val deviceId: String,
    val name: String,
    val updatedAt: Long,
    val months: Int,
    val sizeBytes: Long,
    /** Valid month keys listed in that device's manifest; settings are never retained in RAM. */
    val monthKeys: Set<String> = emptySet(),
)

/**
 * What a sync has to do, worked out from what is here and what is in Drive
 * with no I/O of its own, so it can be tested on its own. See [ReplaySync].
 */
internal object SyncPlanner {

    data class Push(val upload: List<String>, val delete: List<String>)

    /**
     * This device's months to upload — changed since last uploaded, or
     * missing from Drive — and to delete, pruned here but still in Drive.
     */
    fun push(local: Map<String, String>, synced: Map<String, String>, remote: Set<String>): Push = Push(
        upload = local.filter { (month, hash) -> synced[month] != hash || month !in remote }.keys.sorted(),
        delete = (remote - local.keys).sorted(),
    )

    data class Pull(val download: List<String>, val drop: List<String>)

    /**
     * One other device's months to fetch — listed in its manifest, present in
     * Drive, and changed since the copy held — and to drop, held here but no
     * longer listed.
     */
    fun pull(listed: Set<String>, remoteMd5: Map<String, String?>, held: Map<String, String>): Pull {
        val available = listed.filter { it in remoteMd5 }.toSet()
        return Pull(
            download = available.filter { held[it] == null || held[it] != remoteMd5[it] }.sorted(),
            drop = (held.keys - available).sorted(),
        )
    }

    /** Whether another install has restored as this device since this one took it. */
    fun supersededBy(identity: DeviceIdentity, manifest: DeviceManifest?, manifestAt: String?): Boolean =
        manifest != null &&
            manifest.ownerInstall.isNotEmpty() &&
            manifest.ownerInstall != identity.installId &&
            manifestAt != identity.adoptedManifestAt
}

/**
 * Keeps this account's devices' listening in step through Google Drive.
 *
 * Each device writes only its own partition — `replay-<deviceId>-<month>` plus
 * `device-<deviceId>` — and downloads everybody else's into [PeerListening],
 * which the Replay adds in when it is read. Because nothing is ever folded
 * into anyone else's partition, every play is in exactly one place, and a
 * sync can run any number of times in any order without changing the totals.
 */
object ReplaySync {

    private const val KIND = "kind"
    private const val KIND_DEVICE = "device"
    private const val KIND_REPLAY = "replay"
    private const val DEVICE_ID = "deviceId"
    private const val MONTH = "month"
    private const val SYNCED_DIR = "listening-synced"
    internal const val MAX_DECOMPRESSED_BYTES = 8 * 1024 * 1024
    private const val MAX_SYNCED_FILE_BYTES = 8L * 1024L * 1024L

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    sealed interface Step {
        data object Preparing : Step
        data class Uploading(val done: Int, val total: Int) : Step
        data class Downloading(val device: String, val done: Int, val total: Int) : Step
        data object Restoring : Step
    }

    data class Report(
        val identity: DeviceIdentity,
        val uploaded: Int,
        val downloaded: Int,
        val devices: List<RemoteDevice>,
        /** Set when another phone restored as this device: the name this one forked to. */
        val forkedTo: String? = null,
    )

    // ---- Listing ------------------------------------------------------------

    /** What Drive holds, sorted into devices (ignoring invalid ids/months, newest duplicate wins). */
    private class Listing(files: List<DriveApi.DriveFile>) {
        val manifests: Map<String, DriveApi.DriveFile> = files
            .filter { it.properties[KIND] == KIND_DEVICE }
            .mapNotNull { file ->
                val id = file.properties[DEVICE_ID]?.takeIf(PeerListening::isValidDeviceId) ?: return@mapNotNull null
                id to file
            }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, list) -> list.maxBy { it.modifiedAt } }

        /** Device → month → newest file. */
        val months: Map<String, Map<String, DriveApi.DriveFile>> = files
            .filter { it.properties[KIND] == KIND_REPLAY }
            .mapNotNull { file ->
                val id = file.properties[DEVICE_ID]?.takeIf(PeerListening::isValidDeviceId) ?: return@mapNotNull null
                val month = file.properties[MONTH]?.takeIf(PeerListening::isValidMonth) ?: return@mapNotNull null
                Triple(id, month, file)
            }
            .groupBy { it.first }
            .mapValues { (_, list) ->
                list.groupBy({ it.second }, { it.third })
                    .mapValues { (_, dupes) -> dupes.maxBy { it.modifiedAt } }
            }

        /** Every Drive file belonging to a device (including any orphaned duplicates), for [remove]. */
        val allFilesByDevice: Map<String, List<DriveApi.DriveFile>> = files
            .mapNotNull { file ->
                val id = file.properties[DEVICE_ID]?.takeIf(PeerListening::isValidDeviceId) ?: return@mapNotNull null
                id to file
            }
            .groupBy({ it.first }, { it.second })
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun decodeManifest(compressed: ByteArray): DeviceManifest {
        val raw = gunzipBounded(compressed)
        return raw.inputStream().use { json.decodeFromStream(DeviceManifest.serializer(), it) }
    }

    private suspend fun readManifest(token: String, file: DriveApi.DriveFile): DeviceManifest =
        decodeManifest(DriveApi.download(token, file.id, file.sizeBytes))

    /** Every device in Drive, this one included, newest sync first. */
    suspend fun devices(token: String): List<RemoteDevice> {
        val listing = Listing(DriveApi.listAll(token))
        return devicesOf(token, listing)
    }

    private suspend fun devicesOf(token: String, listing: Listing): List<RemoteDevice> =
        listing.manifests.mapNotNull { (id, file) ->
            // Download outside the decode-error catch so transient network
            // EOF/IO blips propagate instead of silently dropping a device.
            val compressed = try {
                DriveApi.download(token, file.id, file.sizeBytes)
            } catch (e: CancellationException) {
                throw e
            } catch (_: DriveApi.SizeLimitExceeded) {
                return@mapNotNull null
            }
            val manifest = try {
                decodeManifest(compressed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: SerializationException) {
                return@mapNotNull null
            } catch (_: ZipException) {
                return@mapNotNull null
            } catch (_: EOFException) {
                return@mapNotNull null
            } catch (_: IllegalArgumentException) {
                return@mapNotNull null
            }
            val files = listing.months[id].orEmpty()
            val validMonths = manifest.months.keys.filterTo(LinkedHashSet(), PeerListening::isValidMonth)
            RemoteDevice(
                deviceId = id,
                name = manifest.name,
                updatedAt = manifest.updatedAt,
                months = validMonths.count { it in files },
                sizeBytes = files.values.sumOf { it.sizeBytes } + file.sizeBytes,
                monthKeys = validMonths,
            )
        }.sortedByDescending { it.updatedAt }

    // ---- Sync ---------------------------------------------------------------

    /**
     * One sync. With [push], this device's changed months and its manifest go
     * up first; then every other device's changed months come down.
     */
    suspend fun sync(
        context: Context,
        token: String,
        identity: DeviceIdentity,
        push: Boolean,
        onIdentityForked: (DeviceIdentity, String) -> Unit = { _, _ -> },
        onStep: (Step) -> Unit,
    ): Report = withContext(Dispatchers.IO) {
        onStep(Step.Preparing)
        var me = identity
        val deviceId = me.deviceId ?: error("Choose this phone's device first")
        var listing = Listing(DriveApi.listAll(token))
        var forkedTo: String? = null

        val ownManifestFile = listing.manifests[deviceId]
        // Download outside the decode catch so transient network EOF/IO errors
        // propagate and never bypass the takeover check; recover only if the
        // downloaded bytes themselves are permanently corrupt/truncated/oversized.
        val ownManifest = ownManifestFile?.let { file ->
            val compressed = try {
                DriveApi.download(token, file.id, file.sizeBytes)
            } catch (e: CancellationException) {
                throw e
            } catch (_: DriveApi.SizeLimitExceeded) {
                null
            }
            compressed?.let { bytes ->
                try {
                    decodeManifest(bytes)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: SerializationException) {
                    null
                } catch (_: ZipException) {
                    null
                } catch (_: EOFException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                }
            }
        }
        if (SyncPlanner.supersededBy(me, ownManifest, ownManifestFile?.modifiedAt)) {
            ListeningStats.flushForSync()
            val unsynced = ListeningStats.months().mapNotNull { ym ->
                val monthKey = ym.toString()
                val month = ListeningStats.readOwnMonth(monthKey) ?: return@mapNotNull null
                val before = synced(context, monthKey)
                val left = if (before != null) BucketMath.minus(month, before) else month
                left.takeUnless(BucketMath::isEmpty)
            }
            ListeningStats.importAll(unsynced)
            clearSynced(context)
            val name = "${me.deviceName.ifBlank { DriveBackup.deviceName() }} (2)"
            me = me.copy(deviceId = UUID.randomUUID().toString(), deviceName = name, adoptedManifestAt = null)
            forkedTo = name
            // Persist the forked identity before uploading any months so an
            // interrupted push or 401 retry never forks twice and subtracts
            // already-uploaded unsynced months away.
            onIdentityForked(me, name)
        }
        val myId = me.deviceId!!

        var uploaded = 0
        if (push) {
            ListeningStats.flushForSync()
            val monthKeys = ListeningStats.months().map { it.toString() }
            val hashes = LinkedHashMap<String, String>(monthKeys.size)
            val syncedHashes = HashMap<String, String>(monthKeys.size)
            val unreadableLocal = HashSet<String>()
            for (month in monthKeys) {
                val bucket = ListeningStats.readOwnMonth(month)
                if (bucket == null) {
                    unreadableLocal.add(month)
                    continue
                }
                hashes[month] = BucketMath.hash(BucketMath.canonicalBytes(bucket))
                syncedHash(context, month)?.let { syncedHashes[month] = it }
            }
            val remoteOwn = listing.months[myId].orEmpty()
            val plan = SyncPlanner.push(
                local = hashes,
                synced = syncedHashes,
                remote = remoteOwn.keys - unreadableLocal,
            )
            plan.upload.forEachIndexed { index, month ->
                onStep(Step.Uploading(index, plan.upload.size))
                val bucket = ListeningStats.readOwnMonth(month) ?: return@forEachIndexed
                val canonical = BucketMath.canonicalBytes(bucket)
                hashes[month] = BucketMath.hash(canonical)
                DriveApi.put(
                    token = token,
                    name = "replay-$myId-$month.json.gz",
                    bytes = gzip(canonical),
                    properties = mapOf(KIND to KIND_REPLAY, DEVICE_ID to myId, MONTH to month),
                    existingId = remoteOwn[month]?.id,
                )
                writeSynced(context, month, canonical)
                uploaded++
            }
            plan.delete.forEach { month ->
                remoteOwn[month]?.let { DriveApi.delete(token, it.id) }
                if (PeerListening.isValidMonth(month)) {
                    File(syncedDir(context), "$month.json").delete()
                }
            }
            // Carry forward previous manifest hashes for unreadable local months
            // that are still in Drive so peers and restoreAs keep seeing them.
            unreadableLocal.forEach { month ->
                if (month in remoteOwn) {
                    ownManifest?.months?.get(month)?.let { prevHash -> hashes[month] = prevHash }
                }
            }
            // Last, so a peer never reads a month list ahead of its months.
            onStep(Step.Uploading(plan.upload.size, plan.upload.size))
            val manifest = DeviceManifest(
                deviceId = myId,
                name = me.deviceName,
                ownerInstall = me.installId,
                updatedAt = System.currentTimeMillis(),
                versionName = BuildConfig.VERSION_NAME,
                months = hashes,
                settings = AppSettings.exportPrefs().mapNotNull { (k, v) -> Backup.PrefValue.of(v)?.let { k to it } }.toMap(),
            )
            val written = DriveApi.put(
                token = token,
                name = "device-$myId.json.gz",
                bytes = gzip(json.encodeToString(DeviceManifest.serializer(), manifest).toByteArray()),
                properties = mapOf(KIND to KIND_DEVICE, DEVICE_ID to myId),
                existingId = listing.manifests[myId]?.id,
            )
            // This install now owns the manifest outright.
            me = me.copy(adoptedManifestAt = written.modifiedAt)
            listing = Listing(DriveApi.listAll(token))
        }

        val devices = devicesOf(token, listing)
        val downloaded = pull(context, token, listing, devices, myId, onStep)
        Report(identity = me, uploaded = uploaded, downloaded = downloaded, devices = devices, forkedTo = forkedTo)
    }

    /** Brings every other device's changed months down, and drops what has gone. */
    private suspend fun pull(
        context: Context,
        token: String,
        listing: Listing,
        devices: List<RemoteDevice>,
        myId: String,
        onStep: (Step) -> Unit,
    ): Int {
        var downloaded = 0
        var changed = false
        val held = PeerListening.peers().associateBy { it.deviceId }
        val heldIds = PeerListening.deviceIds()
        // Only drop a peer when it is now this phone's own partition or its
        // manifest file is actually gone from Drive — a transient manifest read
        // failure keeps the cached copy intact until the next sync.
        heldIds.filter { id -> id == myId || id !in listing.manifests }.forEach {
            PeerListening.removeDevice(it)
            changed = true
        }
        devices.filter { it.deviceId != myId }.forEach { device ->
            val files = listing.months[device.deviceId].orEmpty()
            val plan = SyncPlanner.pull(
                listed = device.monthKeys,
                remoteMd5 = files.mapValues { it.value.md5 },
                held = held[device.deviceId]?.months.orEmpty(),
            )
            PeerListening.touch(device.deviceId, device.name, device.updatedAt)
            plan.download.forEachIndexed { index, month ->
                onStep(Step.Downloading(device.name, index, plan.download.size))
                val file = files.getValue(month)
                val compressed = try {
                    DriveApi.download(token, file.id, file.sizeBytes)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: DriveApi.SizeLimitExceeded) {
                    return@forEachIndexed
                }
                val decodedBytes = try {
                    val raw = gunzipBounded(compressed)
                    val decoded = BucketMath.decode(raw)
                    if (decoded.month == month) raw else null
                } catch (e: CancellationException) {
                    throw e
                } catch (_: ZipException) {
                    null
                } catch (_: EOFException) {
                    null
                } catch (_: SerializationException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                }
                if (decodedBytes != null) {
                    PeerListening.putMonth(device.deviceId, device.name, device.updatedAt, month, decodedBytes, file.md5.orEmpty())
                    downloaded++
                    changed = true
                }
            }
            plan.drop.forEach {
                PeerListening.removeMonth(device.deviceId, it)
                changed = true
            }
        }
        if (changed) ListeningStats.peersChanged()
        return downloaded
    }

    // ---- Restore as ---------------------------------------------------------

    /**
     * Makes this phone [device]: its months and settings replace this phone's,
     * and this install becomes the one that writes them.
     */
    suspend fun restoreAs(
        context: Context,
        token: String,
        identity: DeviceIdentity,
        device: RemoteDevice,
        keepLocal: Boolean,
        onStep: (Step) -> Unit,
    ): Pair<DeviceIdentity, Backup.Summary> = withContext(Dispatchers.IO) {
        val listing = Listing(DriveApi.listAll(token))
        val manifestFile = listing.manifests[device.deviceId] ?: error("That device is no longer in Google Drive")
        val manifest = readManifest(token, manifestFile)
        val files = listing.months[device.deviceId].orEmpty()
        val months = manifest.months.keys.filter { PeerListening.isValidMonth(it) && it in files }.sorted()

        val stagingRoot = File(context.cacheDir, "drive-restore-${UUID.randomUUID()}")
        val remoteStage = File(stagingRoot, "remote").apply { mkdirs() }
        val combinedStage = File(stagingRoot, "combined").apply { mkdirs() }
        try {
            val remoteMonths = LinkedHashSet<String>(months.size)
            months.forEachIndexed { index, month ->
                onStep(Step.Downloading(manifest.name, index, months.size))
                val file = files.getValue(month)
                val raw = gunzipBounded(DriveApi.download(token, file.id, file.sizeBytes))
                val decoded = BucketMath.decode(raw)
                require(decoded.month == month) { "Backup month mismatch ($month vs ${decoded.month})" }
                File(remoteStage, "$month.json").writeBytes(BucketMath.canonicalBytes(decoded))
                remoteMonths.add(month)
            }
            onStep(Step.Restoring)

            ListeningStats.flushForSync()
            val localMonths = ListeningStats.months().map { it.toString() }.toSet()
            val allMonths = (remoteMonths + localMonths).sorted()
            var combinedCount = 0
            for (month in allMonths) {
                val remoteBucket = File(remoteStage, "$month.json")
                    .takeIf { it.exists() }
                    ?.let { BucketMath.decode(it.readBytes()) }
                val rawLocal = ListeningStats.readOwnMonth(month)
                val localBucket = when {
                    rawLocal == null -> null
                    keepLocal -> rawLocal
                    else -> {
                        val before = synced(context, month)
                        val delta = if (before != null) BucketMath.minus(rawLocal, before) else rawLocal
                        delta.takeUnless(BucketMath::isEmpty)
                    }
                }
                val merged = when {
                    remoteBucket != null && localBucket != null && keepLocal ->
                        BucketMath.plus(remoteBucket, BucketMath.minus(localBucket, remoteBucket))
                    remoteBucket != null && localBucket != null ->
                        BucketMath.plus(remoteBucket, localBucket)
                    else -> remoteBucket ?: localBucket
                } ?: continue
                File(combinedStage, "$month.json").writeBytes(BucketMath.canonicalBytes(merged))
                combinedCount++
            }

            ListeningStats.importFromDirectory(combinedStage)
            AppSettings.importPrefs(manifest.settings.mapValues { it.value.decoded() })
            SearchHistory.reload()

            clearSynced(context)
            remoteMonths.forEach { month ->
                val staged = File(remoteStage, "$month.json")
                if (staged.exists()) writeSynced(context, month, staged.readBytes())
            }
            PeerListening.removeDevice(device.deviceId)
            ListeningStats.peersChanged()

            val adopted = identity.copy(
                deviceId = device.deviceId,
                deviceName = manifest.name,
                adoptedManifestAt = manifestFile.modifiedAt,
            )
            adopted to Backup.Summary(
                months = combinedCount,
                settings = manifest.settings.size,
                from = manifest.versionName,
                at = manifest.updatedAt.toString(),
            )
        } finally {
            stagingRoot.deleteRecursively()
        }
    }

    /** Deletes [device]'s files from Drive (months first, manifest last so orphans never hide). */
    suspend fun remove(token: String, device: RemoteDevice) = withContext(Dispatchers.IO) {
        val listing = Listing(DriveApi.listAll(token))
        val (manifests, others) = listing.allFilesByDevice[device.deviceId].orEmpty()
            .partition { it.properties[KIND] == KIND_DEVICE }
        others.forEach { DriveApi.delete(token, it.id) }
        manifests.forEach { DriveApi.delete(token, it.id) }
        PeerListening.removeDevice(device.deviceId)
        ListeningStats.peersChanged()
    }

    /** Forgets what was last uploaded: a new partition starts from nothing. */
    fun clearSynced(context: Context) {
        syncedDir(context).deleteRecursively()
    }

    /** Whether this phone has uploaded any listening as its current device. */
    fun hasSynced(context: Context): Boolean = syncedDir(context).listFiles()?.isNotEmpty() == true

    // ---- Last-uploaded copies ----------------------------------------------

    private fun syncedDir(context: Context) = File(context.filesDir, SYNCED_DIR)

    @OptIn(ExperimentalSerializationApi::class)
    private fun synced(context: Context, month: String): StoredBucket? {
        if (!PeerListening.isValidMonth(month)) return null
        val file = File(syncedDir(context), "$month.json")
        if (!file.exists() || file.length() > MAX_SYNCED_FILE_BYTES) return null
        return runCatching {
            BufferedInputStream(file.inputStream()).use { stream ->
                json.decodeFromStream(StoredBucket.serializer(), stream)
            }
        }.getOrNull()
    }

    private fun syncedHash(context: Context, month: String): String? {
        if (!PeerListening.isValidMonth(month)) return null
        val file = File(syncedDir(context), "$month.json")
        if (!file.exists() || file.length() > MAX_SYNCED_FILE_BYTES) return null
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            BufferedInputStream(file.inputStream()).use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    digest.update(buf, 0, n)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }

    private fun writeSynced(context: Context, month: String, bytes: ByteArray) {
        if (!PeerListening.isValidMonth(month)) return
        val dir = syncedDir(context).apply { mkdirs() }
        val temporary = File(dir, "$month.json.tmp")
        temporary.writeBytes(bytes)
        val file = File(dir, "$month.json")
        val moved = temporary.renameTo(file) || (file.delete() && temporary.renameTo(file))
        if (!moved) {
            temporary.delete()
            throw IOException("Failed to write synced copy for $month")
        }
    }

    // ---- Bytes --------------------------------------------------------------

    internal fun gzip(bytes: ByteArray): ByteArray =
        ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()

    internal fun gunzipBounded(bytes: ByteArray, maxBytes: Int = MAX_DECOMPRESSED_BYTES): ByteArray {
        val out = ByteArrayOutputStream(bytes.size.coerceIn(256, 64 * 1024))
        GZIPInputStream(bytes.inputStream()).use { input ->
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) {
                    throw ZipException("Decompressed backup exceeded limit ($maxBytes bytes)")
                }
                out.write(buf, 0, n)
            }
        }
        return out.toByteArray()
    }
}
