package com.argon.luvionxt.data.backup

import com.argon.luvionxt.data.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * What ReChord asks of Google Drive — list its files, write one, read one,
 * delete one — as plain REST calls into the hidden `appDataFolder`.
 *
 * Every file is small: a device's manifest, or one month of one device's
 * listening, gzipped to tens of kilobytes. So each goes up as a single
 * multipart request, and a dropped connection costs one small file, retried
 * on the next run, rather than needing an upload that resumes mid-file.
 */
object DriveApi {

    private const val MIME = "application/gzip"
    private const val API = "https://www.googleapis.com/drive/v3"
    private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
    private const val FIELDS = "id,name,md5Checksum,modifiedTime,size,appProperties"
    private const val MAX_JSON_BYTES = 2L * 1024L * 1024L
    const val MAX_DOWNLOAD_BYTES = 4L * 1024L * 1024L
    private const val INITIAL_BUFFER_CAP = 64 * 1024
    private const val MAX_LIST_PAGES = 50
    private const val MAX_LIST_FILES = 10_000

    private val json = Json { ignoreUnknownKeys = true }
    private val jsonType: MediaType = "application/json; charset=UTF-8".toMediaType()

    // Http's client for its connection pool, with longer timeouts than a
    // playback request wants: an upload on a slow uplink takes a while.
    private val client: OkHttpClient by lazy {
        Http.client.newBuilder()
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    /** Drive refused the token: the caller mints another and tries once more. */
    class Unauthorized : IOException("Google Drive refused the sign-in")

    open class DriveError(val code: Int, message: String) : IOException(message)

    /** A remote file or listing exceeded ReChord's safety cap (non-retryable). */
    class SizeLimitExceeded(message: String) : DriveError(413, message)

    /** One file in the app folder. */
    data class DriveFile(
        val id: String,
        val name: String,
        /** Drive's MD5 of the stored bytes — changes exactly when the file does. */
        val md5: String?,
        val modifiedAt: String,
        val sizeBytes: Long,
        val properties: Map<String, String>,
    )

    data class Profile(val email: String?, val name: String?)

    /** Whose Drive the token is for: shown on the screen, and kept to pin the account. */
    suspend fun profile(token: String): Profile = withContext(Dispatchers.IO) {
        val url = "$API/about".toHttpUrl().newBuilder()
            .addQueryParameter("fields", "user(emailAddress,displayName)")
            .build()
        val body = execute(Request.Builder().url(url).authorized(token).build()).use { it.bodyJson() }
        val user = body["user"] as? JsonObject
        Profile(
            email = (user?.get("emailAddress") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() },
            name = (user?.get("displayName") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() },
        )
    }

    /** Every file in this account's app folder, following Drive's pages. */
    suspend fun listAll(token: String): List<DriveFile> = withContext(Dispatchers.IO) {
        val files = mutableListOf<DriveFile>()
        var page: String? = null
        var pages = 0
        do {
            ensureActive()
            if (pages++ >= MAX_LIST_PAGES || files.size >= MAX_LIST_FILES) {
                throw SizeLimitExceeded("Google Drive backup folder exceeded file listing limit")
            }
            val url = "$API/files".toHttpUrl().newBuilder()
                .addQueryParameter("spaces", "appDataFolder")
                .addQueryParameter("q", "trashed = false")
                .addQueryParameter("fields", "nextPageToken,files($FIELDS)")
                .addQueryParameter("pageSize", "1000")
                .apply { page?.let { addQueryParameter("pageToken", it) } }
                .build()
            val body = execute(Request.Builder().url(url).authorized(token).build()).use { it.bodyJson() }
            (body["files"] as? JsonArray)?.forEach { element ->
                if (files.size >= MAX_LIST_FILES) {
                    throw SizeLimitExceeded("Google Drive backup folder exceeded file listing limit")
                }
                (element as? JsonObject)?.toDriveFile()?.let(files::add)
            }
            page = (body["nextPageToken"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        } while (page != null)
        files
    }

    /**
     * Writes [bytes] as [name], over [existingId] when there is one. The
     * [properties] are what other devices find it by without opening it.
     */
    suspend fun put(
        token: String,
        name: String,
        bytes: ByteArray,
        properties: Map<String, String>,
        existingId: String?,
    ): DriveFile = withContext(Dispatchers.IO) {
        val metadata = buildJsonObject {
            put("name", name)
            put("mimeType", MIME)
            put("appProperties", buildJsonObject { properties.forEach { (k, v) -> put(k, v) } })
            if (existingId == null) put("parents", buildJsonArray { add(JsonPrimitive("appDataFolder")) })
        }.toString().toRequestBody(jsonType)
        val body = MultipartBody.Builder()
            .setType("multipart/related".toMediaType())
            .addPart(metadata)
            .addPart(bytes.toRequestBody(MIME.toMediaType()))
            .build()
        val base = if (existingId == null) "$UPLOAD/files" else "$UPLOAD/files/$existingId"
        val url = base.toHttpUrl().newBuilder()
            .addQueryParameter("uploadType", "multipart")
            .addQueryParameter("fields", FIELDS)
            .build()
        val request = Request.Builder()
            .url(url)
            .authorized(token)
            .method(if (existingId == null) "POST" else "PATCH", body)
            .build()
        execute(request).use { it.bodyJson().toDriveFile() ?: error("Drive's reply had no file in it") }
    }

    /** The whole of file [id]. [onProgress] hears bytes received out of [expectedBytes]. */
    suspend fun download(
        token: String,
        id: String,
        expectedBytes: Long = 0L,
        maxBytes: Long = MAX_DOWNLOAD_BYTES,
        onProgress: (received: Long, total: Long) -> Unit = { _, _ -> },
    ): ByteArray = withContext(Dispatchers.IO) {
        val url = "$API/files/$id".toHttpUrl().newBuilder().addQueryParameter("alt", "media").build()
        execute(Request.Builder().url(url).authorized(token).build()).use { response ->
            val body = response.body
            val total = body.contentLength().takeIf { it > 0 } ?: expectedBytes
            if (total > maxBytes) {
                throw SizeLimitExceeded("Backup file exceeds size limit ($total bytes)")
            }
            val initialSize = total.coerceIn(0L, INITIAL_BUFFER_CAP.toLong()).toInt()
            val out = ByteArrayOutputStream(initialSize)
            var received = 0L
            onProgress(0, total)
            body.byteStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    received += read
                    if (received > maxBytes) {
                        throw SizeLimitExceeded("Backup file exceeds size limit ($maxBytes bytes)")
                    }
                    out.write(buffer, 0, read)
                    onProgress(received, total)
                }
            }
            out.toByteArray()
        }
    }

    /** Deletes file [id]. Already gone counts as done. */
    suspend fun delete(token: String, id: String) = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("$API/files/$id").authorized(token).delete().build()
        awaitCall(request).use {
            when {
                it.isSuccessful || it.code == 404 -> Unit
                it.code == 401 -> throw Unauthorized()
                it.code in 500..599 -> throw IOException("Google Drive is having trouble (HTTP ${it.code})")
                else -> throw DriveError(it.code, it.errorMessage() ?: "Google Drive said no (HTTP ${it.code})")
            }
        }
    }

    // ---- Plumbing -----------------------------------------------------------

    private fun Request.Builder.authorized(token: String) = header("Authorization", "Bearer $token")

    private suspend fun awaitCall(request: Request): Response = suspendCancellableCoroutine { cont ->
        val call = client.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) {
                    cont.resume(response)
                } else {
                    response.close()
                }
            }
        })
    }

    /** Runs [request], turning a refusal into the exception that says what it was. */
    private suspend fun execute(request: Request): Response {
        val response = awaitCall(request)
        if (response.isSuccessful) return response
        response.use {
            when (it.code) {
                401 -> throw Unauthorized()
                in 500..599 -> throw IOException("Google Drive is having trouble (HTTP ${it.code})")
                else -> throw DriveError(it.code, it.errorMessage() ?: "Google Drive said no (HTTP ${it.code})")
            }
        }
    }

    private fun Response.bodyJson(): JsonObject {
        val len = body.contentLength()
        if (len > MAX_JSON_BYTES) throw IOException("Google Drive reply too large ($len bytes)")
        val source = body.source()
        if (source.request(MAX_JSON_BYTES + 1L)) {
            throw IOException("Google Drive reply exceeded size limit")
        }
        val text = source.readUtf8()
        return try {
            (json.parseToJsonElement(text) as? JsonObject)
                ?: throw IOException("Unexpected Google Drive JSON reply")
        } catch (e: SerializationException) {
            throw IOException("Unreadable Google Drive reply", e)
        } catch (e: IllegalArgumentException) {
            throw IOException("Malformed Google Drive reply", e)
        }
    }

    /** Drive's own words for a refusal — "storage quota exceeded" and the like. */
    private fun Response.errorMessage(): String? = runCatching {
        ((bodyJson()["error"] as? JsonObject)?.get("message") as? JsonPrimitive)?.contentOrNull
    }.getOrNull()

    private fun JsonObject.toDriveFile(): DriveFile? {
        val id = (get("id") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        return DriveFile(
            id = id,
            name = (get("name") as? JsonPrimitive)?.contentOrNull.orEmpty(),
            md5 = (get("md5Checksum") as? JsonPrimitive)?.contentOrNull,
            modifiedAt = (get("modifiedTime") as? JsonPrimitive)?.contentOrNull.orEmpty(),
            sizeBytes = (get("size") as? JsonPrimitive)?.longOrNull ?: 0L,
            properties = (get("appProperties") as? JsonObject)
                ?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }
                ?.toMap()
                .orEmpty(),
        )
    }
}
