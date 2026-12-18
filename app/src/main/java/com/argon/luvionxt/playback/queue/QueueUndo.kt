package com.argon.luvionxt.playback.queue

import android.os.Bundle
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import com.argon.luvionxt.R
import com.argon.luvionxt.data.listentogether.ListenTogether
import com.argon.luvionxt.data.model.QueueEntryIdentity
import com.argon.luvionxt.data.model.QueueTier
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.data.sources.SourceRegistry
import com.argon.luvionxt.playback.AudioRouting
import com.argon.luvionxt.playback.BoundedQueueEdits
import com.argon.luvionxt.playback.asSessionPlayer
import com.argon.luvionxt.playback.EXTRA_QUEUE_BULK_ENTRY_IDS
import com.argon.luvionxt.playback.EXTRA_QUEUE_BULK_ENTRY_ID_PRESENT
import com.argon.luvionxt.playback.EXTRA_QUEUE_BULK_MEDIA_IDS
import com.argon.luvionxt.playback.EXTRA_QUEUE_BULK_OCCURRENCES
import com.argon.luvionxt.playback.EXTRA_QUEUE_MOVE_ENTRY
import com.argon.luvionxt.playback.EXTRA_QUEUE_MOVE_INDEX
import com.argon.luvionxt.playback.EXTRA_QUEUE_MOVE_MEDIA
import com.argon.luvionxt.playback.EXTRA_QUEUE_REFRESH_ENTRY_ID
import com.argon.luvionxt.playback.EXTRA_QUEUE_REFRESH_MEDIA_ID
import com.argon.luvionxt.playback.EXTRA_QUEUE_REFRESH_REVISION
import com.argon.luvionxt.playback.EXTRA_QUEUE_REFRESH_TIER
import com.argon.luvionxt.playback.EXTRA_QUEUE_UNDO_TOKEN
import com.argon.luvionxt.playback.QueueCoordinator
import com.argon.luvionxt.playback.QueueScreenUndo
import com.argon.luvionxt.playback.QueueShuffle
import com.argon.luvionxt.playback.QueueUndoNotice
import com.argon.luvionxt.playback.QueueWindow
import com.argon.luvionxt.playback.QueueWindowEntry
import com.argon.luvionxt.playback.SessionTasteFeedback
import com.argon.luvionxt.playback.canonicalIndex
import com.argon.luvionxt.playback.contextCycleId
import com.argon.luvionxt.playback.moveQueueEntryToUser
import com.argon.luvionxt.playback.queueEntryId
import com.argon.luvionxt.playback.queueTier
import com.argon.luvionxt.playback.removeQueueEntriesWithUndo
import com.argon.luvionxt.playback.replayFromHistory
import com.argon.luvionxt.playback.session.SessionPlayer
import com.argon.luvionxt.playback.toSong
import com.argon.luvionxt.playback.undoQueueEdit
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal fun SessionQueue.queueUndoFingerprint(): QueueUndoFingerprint? {
    val raw = player ?: return null
    val party = ListenTogether.state.value
    val context = boundedContextRegistry.snapshot()
    return QueueUndoFingerprint(
        player = raw,
        items = (0 until raw.mediaItemCount).map(raw::getMediaItemAt),
        currentIndex = raw.currentMediaItemIndex,
        repeatMode = raw.repeatMode,
        playWhenReady = if (speakers.active) speakers.playWhenReady else raw.playWhenReady,
        contextToken = boundedContextToken,
        contextRegistryToken = context?.contextToken,
        contextVersion = context?.version,
        window = boundedContextWindow?.snapshot(),
        edits = boundedEditState,
        source = boundedContextSource,
        sourceConfigs = SourceRegistry.configs.value.toList(),
        routeRevision = queueUndoRouteRevision,
        castActive = castPlayback.active,
        watchActive = watchSpeaker.active,
        outputId = outputRouter.activeDevice()?.id,
        selectedOutputId = AudioRouting.selectedId.value,
        partyCode = party.code,
        partyQueueSeq = party.queue.seq,
        partyPlaybackSeq = party.playback.seq,
        partyPlaybackQueueSeq = party.playback.queueSeq,
        controlsLocked = party.controlsLocked,
    )
}

internal fun SessionQueue.invalidateQueueUndo() {
    queueUndoInvalidationRevision++
    queueUndoEdit = null
    queueUndoExpiryJob?.cancel()
    queueUndoExpiryJob = null
    QueueScreenUndo.clear()
}

internal fun SessionQueue.checkQueueUndoValidity() {
    val edit = queueUndoEdit ?: return
    if (SystemClock.elapsedRealtime() >= edit.expiresAt ||
        crossfade?.isTransitioning() == true || versionSwapJob?.isActive == true ||
        queueUndoFingerprint() != edit.after
    ) invalidateQueueUndo()
}

internal fun SessionQueue.isQueueUndoRestoring(raw: ExoPlayer): Boolean = queueUndoRestoreBatch?.let {
    it.player === raw && (it.applying || it.matches(raw))
} == true

internal suspend fun SessionQueue.settleQueueUndoEdit(): Boolean = withTimeoutOrNull(5_000L) {
    versionSwapJob?.join()
    if (crossfade?.isTransitioning() == true) crossfade?.onSkipRequested()
    while (crossfade?.isTransitioning() == true || versionSwapJob?.isActive == true) delay(16L)
    true
} ?: false

internal fun SessionQueue.queueEntryIdentities(args: Bundle): List<QueueEntryIdentity>? {
    val mediaIds = args.getStringArrayList(EXTRA_QUEUE_BULK_MEDIA_IDS) ?: return null
    val entryIds = args.getStringArrayList(EXTRA_QUEUE_BULK_ENTRY_IDS) ?: return null
    val hasEntryIds = args.getBooleanArray(EXTRA_QUEUE_BULK_ENTRY_ID_PRESENT) ?: return null
    val occurrences = args.getIntArray(EXTRA_QUEUE_BULK_OCCURRENCES) ?: return null
    if (mediaIds.isEmpty() || mediaIds.size != entryIds.size ||
        mediaIds.size != hasEntryIds.size || mediaIds.size != occurrences.size
    ) return null
    if (mediaIds.indices.any {
            mediaIds[it].isBlank() || occurrences[it] < 0 ||
                (hasEntryIds[it] && entryIds[it].isEmpty()) ||
                (!hasEntryIds[it] && entryIds[it].isNotEmpty())
        }
    ) return null
    return mediaIds.indices.map { index ->
        QueueEntryIdentity(
            mediaIds[index],
            entryIds[index].takeIf { hasEntryIds[index] },
            occurrences[index],
        )
    }
}

internal fun SessionQueue.resolveQueueEntryIndices(
    before: QueueUndoFingerprint,
    identities: List<QueueEntryIdentity>,
    window: QueueWindow?,
): List<Int> {
    val candidates = HashMap<Pair<String, String?>, MutableList<Int>>()
    before.items.forEachIndexed { index, item ->
        candidates.getOrPut(item.mediaId to item.queueEntryId) { mutableListOf() } += index
    }
    val requested = HashSet<QueueEntryIdentity>()
    val indices = mutableListOf<Int>()
    identities.forEach { identity ->
        if (!requested.add(identity)) return@forEach
        // Keyed by both ids, so the row found is that entry's occurrence.
        val index = candidates[identity.mediaId to identity.queueEntryId]
            ?.getOrNull(identity.occurrence) ?: return@forEach
        val item = before.items[index]
        if (index > before.currentIndex && item.queueTier == QueueTier.CONTEXT) {
            val canonicalIndex = item.canonicalIndex
            val cycleId = item.contextCycleId
            if (window == null || canonicalIndex == null || cycleId == null ||
                !window.exclude(QueueWindowEntry(canonicalIndex, cycleId))
            ) return@forEach
        }
        indices += index
    }
    return indices.sorted()
}

internal fun SessionQueue.sameQueueUndoRoute(
    before: QueueUndoFingerprint,
    current: QueueUndoFingerprint,
): Boolean = before.player === current.player &&
    before.contextToken == current.contextToken &&
    before.contextRegistryToken == current.contextRegistryToken &&
    before.source == current.source &&
    before.sourceConfigs == current.sourceConfigs &&
    before.routeRevision == current.routeRevision &&
    before.castActive == current.castActive &&
    before.watchActive == current.watchActive &&
    before.outputId == current.outputId &&
    before.selectedOutputId == current.selectedOutputId &&
    before.partyCode == current.partyCode &&
    before.controlsLocked == current.controlsLocked

internal suspend fun SessionQueue.finishQueueUndoRemoval(
    before: QueueUndoFingerprint,
    raw: ExoPlayer,
    oldPosition: Long,
    removedCurrent: Boolean,
    mutationSettled: CompletableDeferred<Unit>,
    removedCount: Int,
    softSkippedAutoplay: List<Song> = emptyList(),
    messageForCount: (Int) -> String,
): Boolean {
    partySync?.onLocalIntent()
    saveQueueSnapshotImmediately(raw)
    val synchronousAfter = queueUndoFingerprint() ?: return true
    val settlingRevision = queueUndoInvalidationRevision
    // Complete the transition's own bounded refill before publishing the baseline.
    // External intent, navigation, route/party/source changes still reject the inverse.
    boundedTopUpJob?.join()
    val settled = withTimeoutOrNull(1_000L) { mutationSettled.await(); true } ?: false
    if (queueUndoMutationSettled === mutationSettled) queueUndoMutationSettled = null
    if (!settled) return true
    delay(1L)
    val after = queueUndoFingerprint() ?: return true
    if (queueUndoInvalidationRevision != settlingRevision ||
        after != synchronousAfter.copy(items = after.items, window = after.window, edits = after.edits) ||
        after.edits.contextGeneration != synchronousAfter.edits.contextGeneration ||
        !isQueueUndoSubsequence(synchronousAfter.items, after.items)
    ) return true
    val token = UUID.randomUUID().toString()
    val edit = QueueUndoEdit(
        token, before, oldPosition, removedCurrent, after,
        SystemClock.elapsedRealtime() + 4_500L,
        softSkippedAutoplay = softSkippedAutoplay,
    )
    queueUndoEdit = edit
    QueueScreenUndo.publish(QueueUndoNotice(token, messageForCount(removedCount)))
    queueUndoExpiryJob = scope.launch {
        while (queueUndoEdit === edit) {
            delay(minOf(100L, (edit.expiresAt - SystemClock.elapsedRealtime()).coerceAtLeast(1L)))
            checkQueueUndoValidity()
        }
    }
    return true
}

internal suspend fun SessionQueue.removeQueueEntriesWithUndo(args: Bundle): Boolean {
    if (ListenTogether.state.value.controlsLocked) return false
    val requested = queueUndoFingerprint() ?: return false
    val identities = queueEntryIdentities(args) ?: return false
    if (!settleQueueUndoEdit()) return false
    val before = queueUndoFingerprint() ?: return false
    if (!sameQueueUndoRoute(requested, before) || ListenTogether.state.value.controlsLocked) return false
    if (before.window != null &&
        (before.contextToken != before.contextRegistryToken || boundedContextWindow == null)
    ) return false

    val contextWindow = before.window?.let { QueueWindow.restore(it) }
    val indices = resolveQueueEntryIndices(before, identities, contextWindow)
    if (indices.isEmpty()) return false
    val raw = before.player
    val oldPosition = (if (speakers.active) speakers.positionMs else raw.currentPosition).coerceAtLeast(0L)
    val removedCurrent = before.currentIndex in indices
    invalidateQueueUndo()
    boundedContextWindow = contextWindow
    val mutationSettled = CompletableDeferred<Unit>()
    queueUndoMutationSettled = mutationSettled
    try {
        var end = indices.size
        while (end > 0) {
            var start = end - 1
            while (start > 0 && indices[start - 1] == indices[start] - 1) start--
            raw.removeMediaItems(indices[start], indices[end - 1] + 1)
            end = start
        }
    } catch (error: Exception) {
        queueUndoMutationSettled = null
        boundedContextWindow = before.window?.let { QueueWindow.restore(it) }
        throw error
    }
    val removedCount = before.items.size - raw.mediaItemCount
    if (removedCount <= 0) {
        queueUndoMutationSettled = null
        boundedContextWindow = before.window?.let { QueueWindow.restore(it) }
        return false
    }
    val removedAutoplay = indices.mapNotNull { idx ->
        val song = before.items.getOrNull(idx)?.toSong() ?: return@mapNotNull null
        if (song.queueTier == QueueTier.AUTOPLAY && song.localUri == null &&
            !song.videoId.startsWith("content://") && !song.videoId.startsWith("file://")
        ) song else null
    }
    removedAutoplay.forEach(SessionTasteFeedback::recordEarlySkip)
    return finishQueueUndoRemoval(
        before = before,
        raw = raw,
        oldPosition = oldPosition,
        removedCurrent = removedCurrent,
        mutationSettled = mutationSettled,
        removedCount = removedCount,
        softSkippedAutoplay = removedAutoplay,
        messageForCount = { count ->
            context.resources.getQuantityString(R.plurals.queue_removed_count, count, count)
        },
    )
}

/** Same native remove/clear semantics as before; only this command records an inverse. */
internal suspend fun SessionQueue.removeQueueWithUndo(args: Bundle, clear: Boolean): Boolean {
    if (ListenTogether.state.value.controlsLocked) return false
    val requested = queueUndoFingerprint() ?: return false
    val requestedIndex = args.getInt(EXTRA_QUEUE_MOVE_INDEX, -1)
    if (!clear) {
        val item = requested.items.getOrNull(requestedIndex) ?: return false
        if (item.mediaId != args.getString(EXTRA_QUEUE_MOVE_MEDIA) ||
            item.queueEntryId != args.getString(EXTRA_QUEUE_MOVE_ENTRY)
        ) return false
    }
    if (!settleQueueUndoEdit() || queueUndoFingerprint() != requested) return false
    val before = queueUndoFingerprint() ?: return false
    if (before.window != null && before.contextToken != before.contextRegistryToken) return false
    val raw = before.player
    val indices = if (clear) {
        (before.currentIndex + 1 until before.items.size).filter {
            before.items[it].queueTier == QueueTier.USER_QUEUE
        }
    } else listOf(requestedIndex)
    if (indices.isEmpty()) return false
    val oldPosition = (if (speakers.active) speakers.positionMs else raw.currentPosition).coerceAtLeast(0L)
    val removedCurrent = before.currentIndex in indices
    invalidateQueueUndo()
    val mutationSettled = CompletableDeferred<Unit>()
    queueUndoMutationSettled = mutationSettled
    try {
        if (clear) QueueCoordinator.clearUserQueue(raw) else raw.removeMediaItem(requestedIndex)
    } catch (error: Exception) {
        queueUndoMutationSettled = null
        throw error
    }
    if (raw.mediaItemCount == before.items.size) {
        queueUndoMutationSettled = null
        boundedContextWindow = before.window?.let { QueueWindow.restore(it) }
        return false
    }
    val removedCount = before.items.size - raw.mediaItemCount
    val removedAutoplay = if (!clear) {
        val song = before.items.getOrNull(requestedIndex)?.toSong()
        if (song != null && song.queueTier == QueueTier.AUTOPLAY && song.localUri == null &&
            !song.videoId.startsWith("content://") && !song.videoId.startsWith("file://")
        ) {
            SessionTasteFeedback.recordEarlySkip(song)
            listOf(song)
        } else emptyList()
    } else emptyList()
    return finishQueueUndoRemoval(
        before = before,
        raw = raw,
        oldPosition = oldPosition,
        removedCurrent = removedCurrent,
        mutationSettled = mutationSettled,
        removedCount = removedCount,
        softSkippedAutoplay = removedAutoplay,
        messageForCount = {
            if (clear) getString(R.string.queue_cleared)
            else getString(
                R.string.queue_removed_song,
                before.items[requestedIndex].mediaMetadata.title?.toString().orEmpty(),
            )
        },
    )
}

/** Whether reinsertion alone can recover the snapshot without touching the decoder/clock. */
internal fun SessionQueue.isQueueUndoSubsequence(held: List<MediaItem>, original: List<MediaItem>): Boolean {
    var next = 0
    original.forEach { if (next < held.size && held[next] === it) next++ }
    return next == held.size
}

internal suspend fun SessionQueue.undoQueueEdit(args: Bundle): Boolean {
    checkQueueUndoValidity()
    val edit = queueUndoEdit ?: return false
    if (args.getString(EXTRA_QUEUE_UNDO_TOKEN) != edit.token) return false
    if (!settleQueueUndoEdit()) return false
    checkQueueUndoValidity()
    if (queueUndoEdit !== edit) return false
    val raw = player ?: return false
    val before = edit.before
    val restoredWindow = before.window?.let { QueueWindow.restore(it) }
    val reinsertOnly = !edit.removedCurrent &&
        isQueueUndoSubsequence(edit.after.items, before.items)
    val position = if (edit.removedCurrent) edit.positionMs else
        (if (speakers.active) speakers.positionMs else raw.currentPosition).coerceAtLeast(0L)
    edit.softSkippedAutoplay.forEach(SessionTasteFeedback::undoEarlySkip)
    invalidateQueueUndo() // Consume before any callbacks: an inverse is never itself undoable.
    boundedTopUpJob?.cancel()
    boundedTopUpJob = null
    boundedContextWindow = restoredWindow
    boundedEditState = before.edits
    val batch = QueueUndoRestoreBatch(raw, before.items, before.currentIndex)
    queueUndoRestoreBatch = batch
    try {
        if (reinsertOnly) {
            var index = 0
            while (index < before.items.size) {
                if (index < raw.mediaItemCount && raw.getMediaItemAt(index) === before.items[index]) {
                    index++
                } else {
                    val start = index
                    val nextHeld = if (index < raw.mediaItemCount) raw.getMediaItemAt(index) else null
                    while (index < before.items.size && before.items[index] !== nextHeld) index++
                    raw.addMediaItems(start, before.items.subList(start, index))
                }
            }
        } else {
            // Never use the session wrapper's indexed seek: that is a semantic jump.
            raw.setMediaItems(before.items, before.currentIndex, position)
            raw.prepare()
            raw.playWhenReady = !speakers.active && before.playWhenReady
            if (speakers.active &&
                !speakers.restoreQueueCurrent(raw.currentMediaItem, position, before.playWhenReady)
            ) return false
        }
        // Keep the guard through the queued onEvents batch, not just the setters.
        batch.applying = false
        val settled = withTimeoutOrNull(1_000L) { batch.settled.await(); true } ?: false
        if (!settled) return false
        if (!batch.matches(raw) || player !== raw) return false
        saveQueueSnapshotImmediately(raw)
        partySync?.onLocalIntent()
        return true
    } finally {
        if (queueUndoRestoreBatch === batch) queueUndoRestoreBatch = null
    }
}

/**
 * A queue-screen tap on a history row. Outside a party and a bounded
 * context, the row is played again at the playhead (see
 * [QueueCoordinator.replayFromHistory]). A bounded context's cursor follows
 * its CONTEXT rows' source order and a party's queue is the server's, so
 * there it stays the plain backward seek it always was. False means the
 * row could not be found or the caller should fall back to that seek.
 */
internal suspend fun SessionQueue.replayFromHistory(args: Bundle): Boolean {
    if (ListenTogether.state.value.controlsLocked || ListenTogether.state.value.inParty) return false
    val before = mediaSession?.player ?: return false
    val requestedIndex = args.getInt(EXTRA_QUEUE_MOVE_INDEX, -1)
    val entryId = args.getString(EXTRA_QUEUE_MOVE_ENTRY)
    val mediaId = args.getString(EXTRA_QUEUE_MOVE_MEDIA)
    val candidates = (0 until before.mediaItemCount).filter { index ->
        val candidate = before.getMediaItemAt(index)
        candidate.mediaId == mediaId && candidate.queueEntryId == entryId
    }
    val originalIndex = if (entryId != null) {
        candidates.singleOrNull() ?: candidates.firstOrNull { it == requestedIndex }
    } else candidates.firstOrNull { it == requestedIndex }
    if (originalIndex == null || originalIndex >= before.currentMediaItemIndex) return false
    val original = before.getMediaItemAt(originalIndex)
    if (boundedContextWindow != null && original.queueTier == QueueTier.CONTEXT) return false
    val contextGeneration = boundedEditState.contextGeneration
    // A standby owns a snapshot of the old running order. Settle it before
    // editing, then reacquire the player in case the handoff adopted it.
    if (!settleQueueUndoEdit() || ListenTogether.state.value.controlsLocked ||
        ListenTogether.state.value.inParty || boundedEditState.contextGeneration != contextGeneration
    ) return false
    val activePlayer = mediaSession?.player.asSessionPlayer() ?: return false
    val from = (0 until activePlayer.mediaItemCount)
        .filter { activePlayer.getMediaItemAt(it) === original }.singleOrNull() ?: return false
    if (!activePlayer.replayFromHistory(from)) return false
    player?.let(::saveQueueSnapshotImmediately)
    return true
}

internal suspend fun SessionQueue.moveQueueEntryToUser(args: Bundle): Boolean {
    if (ListenTogether.state.value.controlsLocked) return false
    val before = mediaSession?.player ?: return false
    val requestedIndex = args.getInt(EXTRA_QUEUE_MOVE_INDEX, -1)
    val entryId = args.getString(EXTRA_QUEUE_MOVE_ENTRY)
    val mediaId = args.getString(EXTRA_QUEUE_MOVE_MEDIA)
    val candidates = (0 until before.mediaItemCount).filter { index ->
        val candidate = before.getMediaItemAt(index)
        candidate.mediaId == mediaId && candidate.queueEntryId == entryId
    }
    val originalIndex = if (entryId != null) {
        candidates.singleOrNull() ?: candidates.firstOrNull { it == requestedIndex }
    } else candidates.firstOrNull { it == requestedIndex }
    if (originalIndex == null || originalIndex == before.currentMediaItemIndex) return false
    val original = before.getMediaItemAt(originalIndex)
    val wasHistory = originalIndex < before.currentMediaItemIndex
    val contextGeneration = boundedEditState.contextGeneration
    val partyCode = ListenTogether.state.value.code
    // A standby owns a snapshot of the old running order. Settle it before
    // editing, then reacquire the player in case the handoff adopted it.
    if (!settleQueueUndoEdit() || ListenTogether.state.value.controlsLocked ||
        ListenTogether.state.value.code != partyCode || boundedEditState.contextGeneration != contextGeneration
    ) return false
    val activePlayer = mediaSession?.player ?: return false
    val from = (0 until activePlayer.mediaItemCount)
        .filter { activePlayer.getMediaItemAt(it) === original }.singleOrNull() ?: return false
    if (from == activePlayer.currentMediaItemIndex ||
        (from < activePlayer.currentMediaItemIndex) != wasHistory
    ) return false
    val item = activePlayer.getMediaItemAt(from)
    val timeline = (0 until activePlayer.mediaItemCount).map { activePlayer.getMediaItemAt(it).toSong() }
    val insertion = QueueCoordinator.findUserQueueInsertionIndex(
        timeline = timeline,
        currentIndex = activePlayer.currentMediaItemIndex,
        isNext = AppSettings.swipeToPlayNext.value,
    )
    val target = if (from < insertion) insertion - 1 else insertion
    if (item.queueTier == QueueTier.USER_QUEUE && from == target) return false
    val window = boundedContextWindow
    if (!wasHistory && item.queueTier == QueueTier.CONTEXT && window != null &&
        !ListenTogether.state.value.inParty
    ) {
        if (boundedContextToken == null ||
            boundedContextRegistry.snapshot()?.contextToken != boundedContextToken
        ) return false
        val canonicalIndex = item.canonicalIndex ?: return false
        val cycleId = item.contextCycleId ?: return false
        // The canonical index identifies this source occurrence, even when
        // other source positions have the same media id. Filtering this
        // cycle prevents refill/refresh from recreating the promoted row.
        val excluded = window.snapshot().excludedEntries
        val lastPlannedOccurrence = cycleId > window.cycleId &&
            (0 until window.canonicalSize).none { index ->
                index != canonicalIndex && QueueWindowEntry(index, cycleId) !in excluded
            }
        // Materialization and commit admit only the immediately following
        // cycle. Retain its last source occurrence rather than strand refill;
        // the move still succeeds, so this one occurrence can appear twice.
        if (!lastPlannedOccurrence &&
            !window.exclude(QueueWindowEntry(canonicalIndex, cycleId))
        ) return false
    }
    // This is the session's native player, not a controller round-trip through
    // resolveMediaItems: retain canonical metadata, URI, and occurrence identity.
    activePlayer.replaceMediaItem(from, QueueShuffle.withQueueMetadata(item, newTier = QueueTier.USER_QUEUE))
    if (from != target) activePlayer.moveMediaItem(from, target)
    if (from == target) {
        val entryId = item.queueEntryId
        if (entryId != null) {
            mediaSession?.let { session ->
                val extras = Bundle(session.sessionExtras)
                val revision = extras.getLong(EXTRA_QUEUE_REFRESH_REVISION, 0L) + 1L
                extras.putLong(EXTRA_QUEUE_REFRESH_REVISION, revision)
                extras.putString(EXTRA_QUEUE_REFRESH_ENTRY_ID, entryId)
                extras.putString(EXTRA_QUEUE_REFRESH_MEDIA_ID, item.mediaId)
                extras.putString(EXTRA_QUEUE_REFRESH_TIER, QueueTier.USER_QUEUE.name)
                session.setSessionExtras(extras)
            }
        }
    }
    // Retiering the first context row can leave its index unchanged; that
    // still counts as an explicit queue edit for a listening party.
    partySync?.onLocalIntent()
    player?.let(::saveQueueSnapshotImmediately)
    return true
}

internal fun SessionQueue.toggleShuffleFromSession() {
    crossfade?.cancelAutoMixVisual()
    val window = boundedContextWindow
    if (window != null && !ListenTogether.state.value.inParty) {
        val target = !(boundedEditState.desiredShuffle ?: window.isShuffleEnabled)
        boundedEditState = BoundedQueueEdits.requestShuffle(
            boundedEditState,
            desiredShuffle = target,
        )
        if (crossfade?.isTransitioning() != true) applyDeferredBoundedQueueEdit()
        return
    }
    // A party's queue is the server's, not the album last played here.
    // A stale canonical order would let turning shuffle off splice that
    // album back in whenever the party plays one of its tracks.
    if (ListenTogether.state.value.inParty) QueueShuffle.clearCanonicalContext()
    player?.let(QueueShuffle::toggle)
    refreshCustomLayouts()
}
