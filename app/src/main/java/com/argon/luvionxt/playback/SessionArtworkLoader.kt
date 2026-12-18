package com.argon.luvionxt.playback

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import coil3.SingletonImageLoader
import com.argon.luvionxt.data.model.NOTIFICATION_ART_PX
import com.argon.luvionxt.data.webdav.WebDavAuth
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.guava.future

/**
 * Routes local, SMB, cached file, and authenticated WebDAV covers through Coil
 * (which owns our SMB fetcher, LocalArtwork fetcher, and WebDAV auth headers),
 * delegating ordinary public artwork URLs to Media3's default loader.
 */
@UnstableApi
internal class SessionArtworkLoader(
    private val context: Context,
    private val scope: CoroutineScope,
    private val delegate: BitmapLoader = DataSourceBitmapLoader.Builder(context)
        .setMaximumOutputDimension(NOTIFICATION_ART_PX)
        .build(),
) : BitmapLoader by delegate {

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        if (!shouldLoadWithCoil(uri)) return delegate.loadBitmap(uri)
        return scope.future(Dispatchers.IO) {
            val request = ImageRequest.Builder(context)
                .data(uri.toString())
                .size(NOTIFICATION_ART_PX)
                .build()
            val result = SingletonImageLoader.get(context).execute(request)
            (result as? SuccessResult)?.image?.toBitmap()
                ?: error("Session artwork could not be loaded: ${uri.scheme}")
        }
    }

    override fun loadBitmapFromMetadata(metadata: MediaMetadata): ListenableFuture<Bitmap>? {
        val uri = metadata.artworkUri
        return if (metadata.artworkData == null && uri != null && shouldLoadWithCoil(uri)) {
            loadBitmap(uri)
        } else {
            delegate.loadBitmapFromMetadata(metadata)
        }
    }

    companion object {
        internal fun shouldLoadWithCoil(uri: Uri): Boolean {
            val scheme = uri.scheme?.lowercase() ?: return false
            if (scheme == "localcover" || scheme == "smb" || scheme == "file") return true
            if (scheme == "http" || scheme == "https") {
                val host = uri.host ?: return false
                return WebDavAuth.shouldAuthorize(host)
            }
            return false
        }
    }
}
