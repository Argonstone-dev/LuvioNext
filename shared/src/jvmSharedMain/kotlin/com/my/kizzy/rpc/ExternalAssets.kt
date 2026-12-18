package com.my.kizzy.rpc

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.readByteArray
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
private data class ExternalAssetRequest(
    val urls: List<String>,
)

@Serializable
private data class ExternalAssetResponse(
    val url: String? = null,
    @SerialName("external_asset_path")
    val externalAssetPath: String? = null,
)

private val externalAssetJson = Json { ignoreUnknownKeys = true }
private const val ATTEMPT_TIMEOUT_MS = 4_500L
private const val RETRY_DELAY_MS = 250L
private const val MAX_ATTEMPTS = 2
private const val MAX_EXTERNAL_ASSET_BYTES = 64L * 1024L

suspend fun fetchExternalAsset(
    client: HttpClient,
    applicationId: String,
    token: String,
    imageUrl: String,
    userAgent: String? = null,
    superPropertiesBase64: String? = null,
    onRetry: (() -> Unit)? = null,
): String? {
    if (imageUrl.startsWith("mp:")) return imageUrl
    val api = "https://discord.com/api/v9/applications/$applicationId/external-assets"
    val payload = externalAssetJson.encodeToString(ExternalAssetRequest(urls = listOf(imageUrl)))

    for (attempt in 0 until MAX_ATTEMPTS) {
        var shouldRetry = false
        var timedOut = true
        val result = withTimeoutOrNull(ATTEMPT_TIMEOUT_MS) {
            try {
                client.preparePost(api) {
                    header("Authorization", token)
                    header("User-Agent", userAgent ?: "Discord-Android/314013;RNA")
                    if (superPropertiesBase64 != null) header("X-Super-Properties", superPropertiesBase64)
                    header("Content-Type", "application/json")
                    setBody(payload)
                }.execute { response ->
                    val code = response.status.value
                    if (code !in 200..299) {
                        timedOut = false
                        shouldRetry = code >= 500
                        return@execute null
                    }
                    if ((response.contentLength() ?: 0L) > MAX_EXTERNAL_ASSET_BYTES) {
                        timedOut = false
                        return@execute null
                    }
                    val packet = response.bodyAsChannel().readRemaining(MAX_EXTERNAL_ASSET_BYTES + 1L)
                    val bytes = packet.readByteArray()
                    timedOut = false
                    if (bytes.size.toLong() > MAX_EXTERNAL_ASSET_BYTES) return@execute null
                    val text = bytes.decodeToString()
                    val list = externalAssetJson.decodeFromString<List<ExternalAssetResponse>>(text)
                    list.firstOrNull()?.externalAssetPath?.takeIf { it.isNotBlank() }?.let { "mp:$it" }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                timedOut = false
                shouldRetry = true
                null
            }
        }
        if (result != null) return result
        if (attempt + 1 >= MAX_ATTEMPTS || (!timedOut && !shouldRetry)) return null
        delay(RETRY_DELAY_MS)
        onRetry?.invoke()
    }
    return null
}
