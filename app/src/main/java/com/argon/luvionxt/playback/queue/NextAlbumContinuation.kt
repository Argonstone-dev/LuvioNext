package com.argon.luvionxt.playback.queue

import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.argon.luvionxt.data.LocalAlphabet
import com.argon.luvionxt.data.LocalGroup
import com.argon.luvionxt.data.LocalGroups
import com.argon.luvionxt.data.LocalLibraryIndex
import com.argon.luvionxt.data.TrackLog
import com.argon.luvionxt.data.YtMusicRepository
import com.argon.luvionxt.data.listentogether.ListenTogether
import com.argon.luvionxt.data.model.HomeShelf
import com.argon.luvionxt.data.model.PlaybackSourceType
import com.argon.luvionxt.data.model.ShelfItem
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.data.sortedLocalGroups
import com.argon.luvionxt.download.Downloads
import com.argon.luvionxt.playback.QueueBuilder
import com.argon.luvionxt.playback.fromAutoplay
import com.argon.luvionxt.playback.shouldResumeAutoplay
import com.argon.luvionxt.playback.toMediaItem
import com.argon.luvionxt.playback.toSong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private const val TAG = "NextAlbum"

/** Whether [browseId] identifies a local or online album page. */
internal fun isAlbumBrowseId(browseId: String?): Boolean {
    if (browseId.isNullOrBlank()) return false
    return LocalGroups.isAlbum(browseId) ||
        browseId.startsWith("MPREb_") ||
        browseId.startsWith("OLAK5uy_")
}

/**
 * Picks the next unvisited local album after [currentBrowseId] in [albums].
 * Returns `null` once all albums after [currentBrowseId] have been played (no infinite wrap).
 */
internal fun pickNextLocalAlbum(
    currentBrowseId: String,
    albums: List<LocalGroup>,
    visitedIds: Set<String>,
): LocalGroup? {
    if (albums.isEmpty()) return null
    val currentIndex = albums.indexOfFirst { it.browseId == currentBrowseId }
    val candidates = if (currentIndex >= 0) {
        albums.subList(currentIndex + 1, albums.size)
    } else {
        albums
    }
    return candidates.firstOrNull { it.browseId !in visitedIds && it.songs.isNotEmpty() }
}

/**
 * Picks the next unvisited online album from an artist's landing [sections].
 * Matches [currentBrowseId] (or [currentTitle] as fallback) and returns the next unvisited
 * album after it, or the first unvisited album if the current album was not listed.
 */
internal fun pickNextOnlineAlbum(
    currentBrowseId: String,
    currentTitle: String?,
    sections: List<HomeShelf>,
    visitedIds: Set<String>,
): ShelfItem? {
    val albums = buildList {
        val seen = HashSet<String>()
        for (shelf in sections) {
            for (item in shelf.items) {
                val id = item.browseId ?: continue
                if (id.startsWith("MPREb_") || id.startsWith("OLAK5uy_")) {
                    if (seen.add(id)) add(item)
                }
            }
        }
    }
    if (albums.isEmpty()) return null
    val currentIndex = albums.indexOfFirst { item ->
        item.browseId == currentBrowseId ||
            (!currentTitle.isNullOrBlank() && item.title.equals(currentTitle.trim(), ignoreCase = true))
    }
    if (currentIndex >= 0) {
        return albums.subList(currentIndex + 1, albums.size)
            .firstOrNull { it.browseId != null && it.browseId !in visitedIds }
    }
    return albums.firstOrNull {
        val id = it.browseId
        id != null && id != currentBrowseId && id !in visitedIds
    }
}

/** Whether a completed next-album lookup still belongs to the active playback context. */
internal fun shouldApplyNextAlbumResult(
    enabled: Boolean,
    repeatMode: Int,
    inParty: Boolean,
    contextMatches: Boolean,
    radioMatches: Boolean,
    activeAlbumNow: String?,
    startedAlbumId: String,
): Boolean = enabled &&
    repeatMode == Player.REPEAT_MODE_OFF &&
    !inParty &&
    contextMatches &&
    radioMatches &&
    activeAlbumNow == startedAlbumId

/** Resets in-flight and visited album continuation state when a new queue replaces the player. */
internal fun SessionQueue.resetNextAlbumContinuation() {
    nextAlbumJob?.cancel()
    nextAlbumJob = null
    visitedNextAlbums.clear()
    nextAlbumExhaustedFor = null
}

/**
 * Handles **Continue to next album** independently of Autoplay:
 * - Runs BEFORE checking `autoplayEnabled`, so it works even when Autoplay is OFF.
 * - Returns `true` when it owns the album continuation (holding Autoplay off so random
 *   radio tracks are never injected between albums).
 * - Returns `false` when disabled, in Repeat All/One, not playing an album, or once no
 *   further album exists — letting Autoplay take over seamlessly (if ON) or stop (if OFF).
 */
internal fun SessionQueue.tryContinueNextAlbum(exoPlayer: ExoPlayer): Boolean {
    if (!AppSettings.continueNextAlbum.value) return false
    if (exoPlayer.repeatMode != Player.REPEAT_MODE_OFF) return false
    if (ListenTogether.state.value.inParty) return false

    val currentItem = exoPlayer.currentMediaItem ?: return false
    val current = currentItem.toSong()
    val activeAlbumId: String? = current.playbackSourceId?.takeIf(::isAlbumBrowseId)
        ?: boundedContextSource?.id?.takeIf(::isAlbumBrowseId)

    if (activeAlbumId == null) {
        nextAlbumJob?.cancel()
        nextAlbumJob = null
        visitedNextAlbums.clear()
        nextAlbumExhaustedFor = null
        return false
    }

    if (activeAlbumId !in visitedNextAlbums) {
        nextAlbumJob?.cancel()
        nextAlbumJob = null
        visitedNextAlbums.clear()
        visitedNextAlbums.add(activeAlbumId)
        nextAlbumExhaustedFor = null
    }

    if (nextAlbumExhaustedFor == activeAlbumId) {
        return false
    }

    // Hold Autoplay off while the current album still has unplayed tracks ahead.
    if (boundedContextWindow != null && !boundedAutoplayEligible(exoPlayer)) {
        return true
    }
    val remainingNonAutoplayAhead = (exoPlayer.currentMediaItemIndex + 1 until exoPlayer.mediaItemCount)
        .count { !exoPlayer.getMediaItemAt(it).fromAutoplay }
    if (remainingNonAutoplayAhead > 1) {
        return true
    }

    if (nextAlbumJob?.isActive == true) {
        return true
    }

    val visitedSnapshot = visitedNextAlbums.toSet()
    val contextAtStart = boundedContextToken
    val radioAtStart = autoplayRadio
    val albumTitle = current.playbackSource ?: current.albumName
    val artistId = current.artistId
        ?: current.artists.firstOrNull { !it.browseId.isNullOrBlank() }?.browseId

    nextAlbumJob = scope.launch {
        try {
            val lookupResult: Result<Pair<String, Pair<String, List<Song>>>?> = runCatching {
                if (LocalGroups.isAlbum(activeAlbumId)) {
                    withContext(Dispatchers.Default) {
                        val folderId = LocalGroups.folderOf(activeAlbumId) ?: "local:all"
                        val (allSongs, sort) = when (folderId) {
                            "local:all" -> LocalLibraryIndex.songs.value to AppSettings.localMusicSort.value
                            "local:downloads" -> Downloads.getDownloadedSongs(context) to AppSettings.downloadedMusicSort.value
                            else -> LocalLibraryIndex.songs.value to AppSettings.localMusicSort.value
                        }
                        if (allSongs.isEmpty()) return@withContext null
                        val alphabet = LocalAlphabet(Locale.getDefault(), ignoreThe = true)
                        val albums = LocalGroups.albumsOf(folderId, allSongs, emptyList())
                            .sortedLocalGroups(sort, alphabet)
                        val next = pickNextLocalAlbum(activeAlbumId, albums, visitedSnapshot)
                            ?: return@withContext null
                        next.browseId to (next.title to next.songs)
                    }
                } else if (AppSettings.appMode.value != com.argon.luvionxt.data.settings.AppMode.LOCAL_ONLY &&
                    !artistId.isNullOrBlank()
                ) {
                    withContext(Dispatchers.IO) {
                        val landing = YtMusicRepository.artistLanding(artistId).getOrThrow()
                        val nextItem = pickNextOnlineAlbum(activeAlbumId, albumTitle, landing.sections, visitedSnapshot)
                            ?: return@withContext null
                        val nextId = nextItem.browseId ?: return@withContext null
                        val nextSongs = YtMusicRepository.allSongs(nextId).getOrThrow()
                            .takeIf { it.isNotEmpty() }
                            ?: return@withContext null
                        nextId to (nextItem.title to nextSongs)
                    }
                } else {
                    null
                }
            }

            val activePlayer = player ?: return@launch
            val currentNow = activePlayer.currentMediaItem?.toSong()
            val activeAlbumNow = currentNow?.playbackSourceId?.takeIf(::isAlbumBrowseId)
                ?: boundedContextSource?.id?.takeIf(::isAlbumBrowseId)
            if (!shouldApplyNextAlbumResult(
                    enabled = AppSettings.continueNextAlbum.value,
                    repeatMode = activePlayer.repeatMode,
                    inParty = ListenTogether.state.value.inParty,
                    contextMatches = boundedContextToken == contextAtStart,
                    radioMatches = autoplayRadio === radioAtStart,
                    activeAlbumNow = activeAlbumNow,
                    startedAlbumId = activeAlbumId,
                )
            ) {
                return@launch
            }

            if (lookupResult.isFailure) {
                TrackLog.w(TAG, "transient next album lookup failure for $activeAlbumId: ${lookupResult.exceptionOrNull()?.message}")
                // Mark exhausted for this album before handing off so tryContinueNextAlbum yields
                // immediately to Autoplay instead of suppressing it or looping on an offline network.
                nextAlbumExhaustedFor = activeAlbumId
                loadAutoplayForCurrentTrack()
                return@launch
            }

            val nextResult = lookupResult.getOrNull()
            if (nextResult == null) {
                nextAlbumExhaustedFor = activeAlbumId
                // Now that no next album remains, let Autoplay take over if enabled.
                loadAutoplayForCurrentTrack()
                return@launch
            }

            val (nextBrowseId, titleAndSongs) = nextResult
            val (nextTitle, nextSongs) = titleAndSongs
            val queuedNow = (0 until activePlayer.mediaItemCount).map { activePlayer.getMediaItemAt(it).toSong() }
            val fresh = nextSongs
                .filterNot { song -> queuedNow.any { QueueBuilder.isSameRecording(it, song) } }
                .map { song ->
                    song.copy(
                        queueTier = com.argon.luvionxt.data.model.QueueTier.CONTEXT,
                        playbackSourceType = PlaybackSourceType.BROWSE,
                        playbackSource = nextTitle,
                        playbackSourceId = nextBrowseId,
                    )
                }

            visitedNextAlbums.add(nextBrowseId)
            if (fresh.isEmpty()) {
                nextAlbumExhaustedFor = activeAlbumId
                loadAutoplayForCurrentTrack()
                return@launch
            }

            // Remove any stale Autoplay tail before appending the next album cleanly.
            dropAutoplayTracksFromQueue()
            val ended = activePlayer.playbackState == Player.STATE_ENDED
            activePlayer.addMediaItems(fresh.map { it.toMediaItem() })
            if (shouldResumeAutoplay(ended, activePlayer.playWhenReady, activePlayer.hasNextMediaItem())) {
                activePlayer.seekToNextMediaItem()
                if (activePlayer.playbackState == Player.STATE_IDLE) activePlayer.prepare()
            }
            TrackLog.i(TAG, "queued next album '$nextTitle' ($nextBrowseId, ${fresh.size} tracks)")
        } finally {
            if (nextAlbumJob === coroutineContext[Job]) {
                nextAlbumJob = null
            }
        }
    }
    return true
}
