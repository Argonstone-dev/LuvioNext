package com.argon.luvionxt.playback.queue

import androidx.media3.common.Player
import com.argon.luvionxt.playback.safeCurrentIndex
import androidx.media3.exoplayer.ExoPlayer
import com.argon.luvionxt.data.listentogether.ListenTogether
import com.argon.luvionxt.data.model.QueueTier
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.playback.BoundedContextPersistence
import com.argon.luvionxt.playback.BoundedContextRequests
import com.argon.luvionxt.playback.BoundedQueueEdits
import com.argon.luvionxt.playback.LastPlayed
import com.argon.luvionxt.playback.QueueShuffle
import com.argon.luvionxt.playback.QueueWindow
import com.argon.luvionxt.playback.beginRadioQueue
import com.argon.luvionxt.playback.canonicalIndex
import com.argon.luvionxt.playback.contextCycleId
import com.argon.luvionxt.playback.queueEntryId
import com.argon.luvionxt.playback.queueTier
import com.argon.luvionxt.playback.toMediaItem
import com.argon.luvionxt.playback.toSong
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Serialize only the bounded window needed for a future cold-start resume. */
internal fun SessionQueue.saveQueueSnapshot(player: ExoPlayer) {
    if (ListenTogether.state.value.inParty) return
    if (player.mediaItemCount == 0) {
        persistedQueueStart = 0
        LastPlayed.clear()
        BoundedContextPersistence.clear()
        return
    }
    val range = LastPlayed.window(player.mediaItemCount, player.currentMediaItemIndex)
    if (range.isEmpty()) return
    persistedQueueStart = range.first
    LastPlayed.saveQueue(
        songs = range.map { player.getMediaItemAt(it).toSong() },
        index = player.currentMediaItemIndex - range.first,
    )
    saveBoundedContextSnapshot(player)
    savePlaybackState(player)
}

/** Make the newly installed radio queue the durable cold-start boundary. */
internal fun SessionQueue.saveQueueSnapshotImmediately(player: ExoPlayer) {
    if (ListenTogether.state.value.inParty) return
    if (player.mediaItemCount == 0) {
        persistedQueueStart = 0
        LastPlayed.clearImmediately()
        BoundedContextPersistence.clearImmediately()
        return
    }
    val range = LastPlayed.window(player.mediaItemCount, player.currentMediaItemIndex)
    persistedQueueStart = range.first
    LastPlayed.saveQueueImmediately(
        songs = range.map { player.getMediaItemAt(it).toSong() },
        index = player.currentMediaItemIndex - range.first,
        positionMs = player.currentPosition,
    )
    saveBoundedContextSnapshot(player, immediately = true)
}

/** Capture logical state and only the materialized bounded projection. */
internal fun SessionQueue.saveBoundedContextSnapshot(player: ExoPlayer, immediately: Boolean = false) {
    if (ListenTogether.state.value.inParty) return
    val window = boundedContextWindow ?: return
    val context = boundedContextRegistry.snapshot() ?: return
    val source = boundedContextSource ?: return
    if (context.contextToken != boundedContextToken || context.songs.isEmpty()) return
    val currentIndex = safeCurrentIndex(player.currentMediaItemIndex, player.mediaItemCount)
    val range = LastPlayed.window(player.mediaItemCount, currentIndex)
    if (range.isEmpty()) return
    val entries = range.map { index ->
        val item = player.getMediaItemAt(index)
        BoundedContextPersistence.Entry(
            song = item.toSong(),
            canonicalIndex = if (item.queueTier == QueueTier.CONTEXT) item.canonicalIndex else null,
            cycleId = if (item.queueTier == QueueTier.CONTEXT) item.contextCycleId else null,
        )
    }
    val state = BoundedContextPersistence.State(
        context = context,
        source = source,
        window = window.snapshot(),
        entries = entries,
        currentIndex = currentIndex - range.first,
        positionMs = player.currentPosition,
    )
    if (immediately) BoundedContextPersistence.saveImmediately(state) else BoundedContextPersistence.save(state)
}

/** Drop every service-side reference that could resurrect the former queue. */
internal fun SessionQueue.beginRadioQueue() {
    crossfade?.onSkipRequested()
    clearBoundedContext()
    autoplayLoadJob?.cancel()
    autoplayLoadJob = null
    autoplaySeed = null
    repeatAllStash = emptyList()
    repeatAllStashSeed = null
    sessionSongHistory.clear()
    persistedQueueStart = 0
    LastPlayed.clearImmediately()
}

/** Persist index and position without touching or serializing queue contents. */
internal fun SessionQueue.savePlaybackState(player: ExoPlayer) {
    if (player.mediaItemCount == 0) return
    if (boundedContextWindow != null && !ListenTogether.state.value.inParty) {
        BoundedContextPersistence.savePlaybackState(
            currentEntryId = player.currentMediaItem?.queueEntryId,
            positionMs = player.currentPosition,
        )
    }
    LastPlayed.savePlaybackState(
        index = player.currentMediaItemIndex - persistedQueueStart,
        positionMs = player.currentPosition,
    )
}

/** Restore the bounded queue without preparing or resolving a stream. */
internal fun SessionQueue.restoreLastQueue(player: ExoPlayer): Boolean {
    val last = LastPlayed.load() ?: return false
    val localOnly = com.argon.luvionxt.data.settings.AppSettings.appMode.value ==
        com.argon.luvionxt.data.settings.AppMode.LOCAL_ONLY
    val songs = if (localOnly) {
        last.songs.filter { isLocalOnlyQueueMediaId(it.videoId) }
    } else {
        last.songs
    }
    if (songs.isEmpty()) {
        if (localOnly) LastPlayed.clear()
        return false
    }
    val restoredIndex = if (localOnly) {
        val prevId = last.songs.getOrNull(last.index)?.videoId
        songs.indexOfFirst { it.videoId == prevId }.takeIf { it >= 0 } ?: 0
    } else {
        last.index
    }
    val restoredPos = if (localOnly && last.songs.getOrNull(last.index)?.videoId != songs[restoredIndex].videoId) {
        0L
    } else {
        last.positionMs
    }
    persistedQueueStart = 0
    player.setMediaItems(songs.map { it.toMediaItem() }, restoredIndex, restoredPos)
    return true
}

/**
 * Restore the logical bounded context first, falling back to the unchanged
 * LastPlayed physical snapshot when the new record is absent or unsafe.
 */
internal fun SessionQueue.restoreBoundedQueueOrLast(player: ExoPlayer): Boolean {
    val persisted = BoundedContextPersistence.load()
    if (persisted != null && restoreBoundedQueue(player, persisted)) {
        if (com.argon.luvionxt.data.settings.AppSettings.appMode.value ==
            com.argon.luvionxt.data.settings.AppMode.LOCAL_ONLY
        ) {
            purgeOnlineTracksForLocalOnlyMode()
            if (player.mediaItemCount > 0) return true
        } else {
            return true
        }
    }
    if (persisted != null) BoundedContextPersistence.clearImmediately()
    return restoreLastQueue(player)
}

internal fun SessionQueue.restoreBoundedQueue(
    exoPlayer: ExoPlayer,
    persisted: BoundedContextPersistence.State,
): Boolean {
    val projected = BoundedContextPersistence.restoreProjection(
        persisted,
        repeatAll = exoPlayer.repeatMode == Player.REPEAT_MODE_ALL,
    ) ?: return false
    val restoredWindow = runCatching { QueueWindow.restore(projected.window) }.getOrNull()
        ?: return false
    if (restoredWindow.canonicalSize != projected.context.songs.size) return false
    val restoredCurrent = restoredWindow.currentCanonicalIndex ?: return false
    if (projected.currentIndex !in projected.entries.indices) return false

    val restoredContext = runCatching {
        boundedContextRegistry.restore(projected.context)
    }.getOrNull() ?: return false
    if (restoredContext.songs.isEmpty()) return false

    val contextToken = restoredContext.contextToken
    val canonicalMediaItems = restoredContext.songs.mapIndexed { index, song ->
        val canonical = song.copy(queueEntryId = "context:$contextToken:$index")
        QueueShuffle.withQueueMetadata(
            canonical.toMediaItem(),
            newEntryId = canonical.queueEntryId,
            newCanonicalIndex = index,
            newTier = QueueTier.CONTEXT,
        )
    }
    QueueShuffle.setCanonicalContext(canonicalMediaItems)

    val items = projected.entries.map { entry ->
        val canonicalIndex = entry.canonicalIndex
        if (canonicalIndex == null) {
            entry.song.toMediaItem()
        } else {
            boundedMediaItem(
                entry.song.copy(queueTier = QueueTier.CONTEXT),
                canonicalIndex,
                entry.cycleId ?: restoredWindow.cycleId,
            )
        }
    }
    if (items.size != projected.entries.size) return false

    boundedContextWindow = restoredWindow
    if (boundedContextToken != contextToken) resetAutoplayRadio()
    boundedContextToken = contextToken
    boundedContextSource = persisted.source
    boundedContextRequest = BoundedContextRequests.restore(
        BoundedContextRequests.Request(
            songs = restoredContext.songs,
            startIndex = restoredCurrent,
            source = persisted.source,
            continuationToken = restoredContext.continuationToken,
            shuffle = restoredWindow.isShuffleEnabled,
        ),
    )
    boundedEditState = BoundedQueueEdits.invalidateContext(boundedEditState)
    persistedQueueStart = 0
    // The restored physical queue is authoritative: keep the button and
    // persisted preference aligned instead of showing a stale Shuffle state.
    QueueShuffle.setEnabled(restoredWindow.isShuffleEnabled)
    AppSettings.setShuffleEnabled(restoredWindow.isShuffleEnabled)
    exoPlayer.setMediaItems(items, projected.currentIndex, projected.positionMs)
    startBoundedContinuationLoading(contextToken)
    return true
}
