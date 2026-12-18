package com.argon.luvionxt.playback.queue

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.playback.AutoplayRadio
import com.argon.luvionxt.playback.BoundedContextRequests
import com.argon.luvionxt.playback.BoundedQueueEditState
import com.argon.luvionxt.playback.ContextRegistry
import com.argon.luvionxt.playback.CrossfadeController
import com.argon.luvionxt.playback.PartySync
import com.argon.luvionxt.playback.QueueSource
import com.argon.luvionxt.playback.QueueWindow
import com.argon.luvionxt.playback.QueueWindowSnapshot
import com.argon.luvionxt.playback.cast.CastPlayback
import com.argon.luvionxt.playback.cast.RemoteSpeaker
import com.argon.luvionxt.playback.cast.Speakers
import com.argon.luvionxt.playback.output.OutputRouter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

/**
 * The state of the session's queue: the bounded context it was started from,
 * AutoPlay, repeat-all, undo and what has been saved. The work on it is in
 * this package, one file per concern.
 */
internal class SessionQueue(
    val context: Context,
    val scope: CoroutineScope,
    private val host: Host,
) {
    /** What the queue needs from the player's owner, on the main thread. */
    interface Host {
        val player: ExoPlayer?
        val crossfade: CrossfadeController?
        val mediaSession: MediaLibrarySession?
        val partySync: PartySync?
        val versionSwapJob: Job?
        val outputRouter: OutputRouter
        val castPlayback: CastPlayback
        val watchSpeaker: RemoteSpeaker
        val speakers: Speakers
        fun refreshCustomLayouts()
    }

    val player: ExoPlayer?
        get() = host.player
    val crossfade: CrossfadeController?
        get() = host.crossfade
    val mediaSession: MediaLibrarySession?
        get() = host.mediaSession
    val partySync: PartySync?
        get() = host.partySync
    val versionSwapJob: Job?
        get() = host.versionSwapJob
    val outputRouter: OutputRouter
        get() = host.outputRouter
    val castPlayback: CastPlayback
        get() = host.castPlayback
    val watchSpeaker: RemoteSpeaker
        get() = host.watchSpeaker
    val speakers: Speakers
        get() = host.speakers

    fun refreshCustomLayouts() = host.refreshCustomLayouts()

    fun getString(id: Int, vararg args: Any): String = context.getString(id, *args)

    /** Index in the live queue represented by entry zero of the persisted window. */
    var persistedQueueStart = 0

    var queueUndoEdit: QueueUndoEdit? = null

    var queueUndoExpiryJob: Job? = null

    var queueUndoRestoreBatch: QueueUndoRestoreBatch? = null

    var queueUndoRouteRevision = 0L

    var queueUndoInvalidationRevision = 0L

    var queueUndoMutationSettled: CompletableDeferred<Unit>? = null

    val queueMoveMutex = Mutex()

    /** Canonical context owner for the active local bounded album/playlist. */
    val boundedContextRegistry = ContextRegistry { snapshot ->
        scope.launch {
            val window = boundedContextWindow ?: return@launch
            if (snapshot.contextToken != boundedContextToken) return@launch
            window.extendTo(snapshot.songs.size)
            boundedContextRequest?.let { BoundedContextRequests.publish(it, snapshot) }
            player?.let(::saveBoundedContextSnapshot)
            scheduleBoundedContextTopUp()
        }
    }

    var boundedContextWindow: QueueWindow? = null

    var boundedContextToken: String? = null

    var boundedContextSource: QueueSource? = null

    var boundedContextRequest: BoundedContextRequests.Request? = null

    var boundedCanonicalJob: Job? = null

    var boundedContinuationJob: Job? = null

    var boundedTopUpJob: Job? = null

    /** Coalesced bounded edits waiting for CrossfadeController settlement. */
    var boundedEditState = BoundedQueueEditState()

    /** One party top-up at a time; see [topUpPartyAutoplay]. */
    val partyAutoplayLock = Mutex()

    /** AutoPlay tracks ahead of the current one as of the last queue edit. */
    var autoplayAheadSeen = 0

    var autoplayLoadJob: Job? = null

    /** In-flight lookup for the next album when Continue to Next Album is enabled. */
    var nextAlbumJob: Job? = null

    /** Album browseIds already queued in the current album-to-album chain. */
    val visitedNextAlbums = LinkedHashSet<String>()

    /** Album browseId for which no further album was found (lets Autoplay take over cleanly). */
    var nextAlbumExhaustedFor: String? = null

    var autoplayRadio = AutoplayRadio()

    var autoplaySeed: String? = null

    val autoplayModeStash = mutableMapOf<com.argon.luvionxt.data.model.AutoplayMode, List<Song>>()

    var autoplayModeStashSeed: String? = null

    /**
     * What AutoPlay had queued when repeat-all was switched on, held so
     * switching it off again puts back the same tracks rather than a fresh
     * mix.
     *
     * Repeat-all loops the queue as it stands, so AutoPlay's endless supply of
     * new tracks comes out of it first — see [onRepeatModeChanged]. Fetching a
     * replacement mix afterwards is the obvious thing to do and the wrong one:
     * the track that was queued next has usually been analysed for the
     * transition into it by then (see
     * [com.argon.luvionxt.playback.smart.TrackAnalyzer]), and a different track
     * in its place means that several-second decode is spent again, on a song
     * that is now much closer than it was. Turning repeat on and back off
     * should leave the queue where it found it.
     */
    var repeatAllStash: List<MediaItem> = emptyList()

    /**
     * The track that was playing when [repeatAllStash] was taken. The stash
     * describes what came after *that* track, so it is only put back if the
     * queue has not moved on in the meantime.
     */
    var repeatAllStashSeed: String? = null

    /**
     * The last repeat mode seen, so [onRepeatModeChanged] can tell which
     * direction the change went in: the callback reports where the player has
     * arrived, and leaving repeat-all is the half that has to restore.
     */
    var lastRepeatMode = Player.REPEAT_MODE_OFF

    /**
     * Every song AutoPlay has offered or played this service instance, kept
     * only so "don't repeat suggestions" has something to check against once
     * a song scrolls out of the live queue or the queue itself is replaced.
     * Never persisted — a fresh process means a fresh session.
     */
    val sessionSongHistory = mutableListOf<Song>()
}

internal data class QueueUndoFingerprint(
    val player: ExoPlayer,
    val items: List<MediaItem>,
    val currentIndex: Int,
    val repeatMode: Int,
    val playWhenReady: Boolean,
    val contextToken: String?,
    val contextRegistryToken: String?,
    val contextVersion: Long?,
    val window: QueueWindowSnapshot?,
    val edits: BoundedQueueEditState,
    val source: QueueSource?,
    val sourceConfigs: List<*>,
    val routeRevision: Long,
    val castActive: Boolean,
    val watchActive: Boolean,
    val outputId: Int?,
    val selectedOutputId: Int?,
    val partyCode: String?,
    val partyQueueSeq: Long,
    val partyPlaybackSeq: Long,
    val partyPlaybackQueueSeq: Long,
    val controlsLocked: Boolean,
)

internal data class QueueUndoEdit(
    val token: String,
    val before: QueueUndoFingerprint,
    val positionMs: Long,
    val removedCurrent: Boolean,
    val after: QueueUndoFingerprint,
    val expiresAt: Long,
    val softSkippedAutoplay: List<Song> = emptyList(),
)

/** Only a matching restoration event batch may bypass pruning/cursor advancement. */
internal data class QueueUndoRestoreBatch(val player: ExoPlayer, val items: List<MediaItem>, val index: Int) {
    var applying = true
    val settled = CompletableDeferred<Unit>()
    fun matches(active: ExoPlayer): Boolean = player === active &&
        active.currentMediaItemIndex == index && active.mediaItemCount == items.size &&
        items.indices.all { active.getMediaItemAt(it) === items[it] }
}
