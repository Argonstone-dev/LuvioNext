package com.argon.luvionxt.playback.player

import android.net.Uri
import androidx.media3.common.MediaItem
import com.argon.luvionxt.data.remote.RemoteArtworkStore
import com.argon.luvionxt.playback.toSong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lazily extracts embedded artwork for active WebDAV/SMB tracks that arrived
 * without a folder cover, then patches the live [MediaItem]'s `artworkUri`
 * in-place so notifications, lock screen, widgets, Wear OS, and smartwatch
 * companion surfaces display the cover without interrupting playback.
 */
internal class RemoteArtworkResolver(private val host: TrackChangeDispatcherHost) {

    private var activeJob: Job? = null

    fun resolveIfNeeded(mediaItem: MediaItem?) {
        activeJob?.cancel()
        activeJob = null
        if (mediaItem == null) return
        if (mediaItem.mediaMetadata.artworkUri != null) return
        val id = mediaItem.mediaId
        if (!id.startsWith("webdav:") && !id.startsWith("smb:")) return

        val song = mediaItem.toSong()
        activeJob = host.scope.launch {
            val artUri = try {
                RemoteArtworkStore.resolveArt(host.context, song)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                null
            } ?: return@launch

            withContext(Dispatchers.Main) {
                val exo = host.player ?: return@withContext
                val idx = exo.currentMediaItemIndex
                if (idx !in 0 until exo.mediaItemCount) return@withContext
                val current = exo.getMediaItemAt(idx)
                if (current.mediaId != id || current.mediaMetadata.artworkUri != null) return@withContext

                val updated = current.buildUpon()
                    .setMediaMetadata(
                        current.mediaMetadata.buildUpon()
                            .setArtworkUri(Uri.parse(artUri))
                            .build(),
                    )
                    .build()
                host.swappingMediaId = id
                try {
                    exo.replaceMediaItem(idx, updated)
                } finally {
                    if (host.swappingMediaId == id) host.swappingMediaId = null
                }
                host.publishWidgetState()
            }
        }
    }
}
