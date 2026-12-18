package com.argon.luvionxt.playback.library

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import com.argon.luvionxt.playback.ControllerAccess
import com.argon.luvionxt.playback.LastPlayed
import com.argon.luvionxt.playback.TRANSPORT_ONLY_PLAYER_COMMANDS
import com.argon.luvionxt.playback.resolveControllerAccess
import com.argon.luvionxt.playback.safeCurrentIndex
import android.os.Bundle
import android.util.LruCache
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.argon.luvionxt.R
import com.argon.luvionxt.data.LikeState
import com.argon.luvionxt.data.LocalMediaRepository
import com.argon.luvionxt.data.OfflinePlaylists
import com.argon.luvionxt.data.TrackLog
import com.argon.luvionxt.data.YtMusicRepository
import com.argon.luvionxt.data.model.PlaybackSourceType
import com.argon.luvionxt.data.model.QueueTier
import com.argon.luvionxt.data.model.SearchFilter
import com.argon.luvionxt.data.model.SearchResult
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.model.isUnresolvedSpotify
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.download.Downloads
import com.argon.luvionxt.playback.ACTION_BEGIN_RADIO_QUEUE
import com.argon.luvionxt.playback.ACTION_CLEAR_BOUNDED_CONTEXT
import com.argon.luvionxt.playback.ACTION_COMMIT_RADIO_QUEUE
import com.argon.luvionxt.playback.ACTION_PRUNE_ARTIST_AUTOPLAY
import com.argon.luvionxt.playback.ACTION_QUEUE_CLEAR_WITH_UNDO
import com.argon.luvionxt.playback.ACTION_QUEUE_DRAG
import com.argon.luvionxt.playback.ACTION_QUEUE_MOVE_TO_USER
import com.argon.luvionxt.playback.ACTION_QUEUE_REMOVE_ENTRIES_WITH_UNDO
import com.argon.luvionxt.playback.ACTION_QUEUE_REMOVE_WITH_UNDO
import com.argon.luvionxt.playback.ACTION_QUEUE_REPLAY_HISTORY
import com.argon.luvionxt.playback.ACTION_QUEUE_UNDO
import com.argon.luvionxt.playback.ACTION_REFRESH_AUTOPLAY_MODE
import com.argon.luvionxt.playback.ACTION_REVERT_TO_ORIGINAL
import com.argon.luvionxt.playback.ACTION_START_BOUNDED_CONTEXT
import com.argon.luvionxt.playback.ACTION_START_STATION
import com.argon.luvionxt.playback.ACTION_SWAP_TO_VERSION
import com.argon.luvionxt.playback.ACTION_SWAP_VERSION
import com.argon.luvionxt.playback.ACTION_TOGGLE_AUTOPLAY
import com.argon.luvionxt.playback.ACTION_TOGGLE_FAVORITE
import com.argon.luvionxt.playback.ACTION_TOGGLE_SHUFFLE
import com.argon.luvionxt.playback.ACTION_UPGRADE_QUALITY
import com.argon.luvionxt.playback.AutoplayRadio
import com.argon.luvionxt.playback.BoundedContextRequests
import com.argon.luvionxt.playback.BoundedQueuePlanner
import com.argon.luvionxt.playback.EXTRA_ARTIST_RADIO_CURSOR
import com.argon.luvionxt.playback.EXTRA_PRUNE_ARTIST_KEY
import com.argon.luvionxt.playback.EXTRA_QUEUE_DRAG_ACTIVE
import com.argon.luvionxt.playback.EXTRA_SWAP_MEDIA_ITEM
import com.argon.luvionxt.playback.MAX_QUEUED_AUTOPLAY
import com.argon.luvionxt.playback.MusicOnlyPlayback
import com.argon.luvionxt.playback.PartySync
import com.argon.luvionxt.playback.QueueBuilder
import com.argon.luvionxt.playback.QueueShuffle
import com.argon.luvionxt.playback.QueueSource
import com.argon.luvionxt.playback.SessionTasteFeedback
import com.argon.luvionxt.playback.beginRadioQueue
import com.argon.luvionxt.playback.cast.CastController
import com.argon.luvionxt.playback.cast.CastPlayback
import com.argon.luvionxt.playback.fromAutoplay
import com.argon.luvionxt.playback.moveQueueEntryToUser
import com.argon.luvionxt.playback.queue.SessionQueue
import com.argon.luvionxt.playback.queue.beginRadioQueue
import com.argon.luvionxt.playback.queue.clearBoundedContext
import com.argon.luvionxt.playback.queue.dropAutoplayTracksFromQueue
import com.argon.luvionxt.playback.queue.loadAutoplayForCurrentTrack
import com.argon.luvionxt.playback.queue.moveQueueEntryToUser
import com.argon.luvionxt.playback.queue.prepareBoundedContext
import com.argon.luvionxt.playback.queue.removeQueueEntriesWithUndo
import com.argon.luvionxt.playback.queue.removeQueueWithUndo
import com.argon.luvionxt.playback.queue.replayFromHistory
import com.argon.luvionxt.playback.queue.saveQueueSnapshotImmediately
import com.argon.luvionxt.playback.queue.startBoundedContext
import com.argon.luvionxt.playback.queue.toggleAutoplayFromNotification
import com.argon.luvionxt.playback.queue.toggleShuffleFromSession
import com.argon.luvionxt.playback.queue.undoQueueEdit
import com.argon.luvionxt.playback.queueTier
import com.argon.luvionxt.playback.removeQueueEntriesWithUndo
import com.argon.luvionxt.playback.replayFromHistory
import com.argon.luvionxt.playback.songFromBundle
import com.argon.luvionxt.playback.toMediaItem
import com.argon.luvionxt.playback.toSong
import com.argon.luvionxt.playback.undoQueueEdit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.argon.luvionxt.playback.session.SessionCommands

/**
 * Handles browsing and content resolution for Android Auto and other MediaBrowser clients.
 */
internal class LibraryCallback(
    private val context: Context,
    private val scope: CoroutineScope,
    private val songCache: LruCache<String, Song>,
    private val catalog: AutoBrowseCatalog,
    private val queue: SessionQueue,
    private val host: Host,
) : MediaLibrarySession.Callback {
    /** What session commands ask of the player's owner, on the main thread. */
    interface Host {
        val mediaSession: MediaLibrarySession?
        val player: ExoPlayer?
        val partySync: PartySync?
        val castPlayback: CastPlayback

        /** The controllers shown the car's buttons. */
        val carControllers: MutableSet<MediaSession.ControllerInfo>

        fun canLike(item: MediaItem?): Boolean
        fun refreshCustomLayouts()
        fun startStationFromSession()
        fun swapVersion(replacement: MediaItem, onSwapCommitted: (() -> Unit)? = null)
        fun revertCurrentToOriginal()
        fun swapCurrentToVersion(args: Bundle)
        fun toggleFavorite(videoId: String)
        fun upgradeQualityNow()
    }

    private val mediaSession: MediaLibrarySession?
        get() = host.mediaSession
    private val player: ExoPlayer?
        get() = host.player
    private val partySync: PartySync?
        get() = host.partySync
    private val castPlayback: CastPlayback
        get() = host.castPlayback
    private val carControllers: MutableSet<MediaSession.ControllerInfo>
        get() = host.carControllers


    override fun onConnect(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
    ): MediaSession.ConnectionResult {
        val access = resolveControllerAccess(
            packageName = controller.packageName,
            ownPackage = context.packageName,
            trusted = controller.isTrusted,
            mediaNotification = session.isMediaNotificationController(controller),
            automotive = session.isAutomotiveController(controller),
            autoCompanion = session.isAutoCompanionController(controller),
            notificationListener = runCatching {
                controller.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
            }.getOrDefault(false),
        )
        when (access) {
            ControllerAccess.REJECT -> return MediaSession.ConnectionResult.reject()
            ControllerAccess.TRANSPORT_ONLY -> {
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailablePlayerCommands(TRANSPORT_ONLY_PLAYER_COMMANDS)
                    .setAvailableSessionCommands(androidx.media3.session.SessionCommands.EMPTY)
                    .build()
            }
            ControllerAccess.FULL -> Unit
        }
        val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
            .buildUpon()
            .add(SessionCommands.favoriteCommand)
            .add(SessionCommands.boundedContextCommand)
            .add(SessionCommands.clearBoundedContextCommand)
            .add(SessionCommands.autoplayCommand)
            .add(SessionCommands.pruneArtistAutoplayCommand)
            .add(SessionCommands.refreshAutoplayModeCommand)
            .add(SessionCommands.tuneRadioCommand)
            .add(SessionCommands.shuffleCommand)
            .add(SessionCommands.startStationCommand)
            .add(SessionCommands.revertToOriginalCommand)
            .add(SessionCommands.swapToVersionCommand)
            .add(SessionCommands.beginRadioQueueCommand)
            .add(SessionCommands.commitRadioQueueCommand)
            .add(SessionCommands.upgradeQualityCommand)
            .add(SessionCommands.swapVersionCommand)
            .add(SessionCommands.queueDragCommand)
            .add(SessionCommands.queueMoveToUserCommand)
            .add(SessionCommands.queueReplayHistoryCommand)
            .add(SessionCommands.queueRemoveUndoCommand)
            .add(SessionCommands.queueRemoveEntriesUndoCommand)
            .add(SessionCommands.queueClearUndoCommand)
            .add(SessionCommands.queueUndoCommand)
            .build()
        return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            .setAvailablePlayerCommands(MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS)
            .setAvailableSessionCommands(sessionCommands)
            .build()
    }

    override fun onPostConnect(session: MediaSession, controller: MediaSession.ControllerInfo) {
        if (session.isAutoCompanionController(controller) || session.isAutomotiveController(controller)) {
            carControllers += controller
            host.refreshCustomLayouts()
        }
    }

    override fun onDisconnected(session: MediaSession, controller: MediaSession.ControllerInfo) {
        if (carControllers.remove(controller)) host.refreshCustomLayouts()
    }

    override fun onCustomCommand(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        customCommand: SessionCommand,
        args: Bundle,
    ): ListenableFuture<SessionResult> {
        when (customCommand.customAction) {
            ACTION_QUEUE_REMOVE_WITH_UNDO, ACTION_QUEUE_REMOVE_ENTRIES_WITH_UNDO,
            ACTION_QUEUE_CLEAR_WITH_UNDO, ACTION_QUEUE_UNDO -> {
                val editArgs = Bundle(args)
                return scope.future {
                    queue.queueMoveMutex.withLock {
                        val success = when (customCommand.customAction) {
                            ACTION_QUEUE_UNDO -> queue.undoQueueEdit(editArgs)
                            ACTION_QUEUE_REMOVE_ENTRIES_WITH_UNDO ->
                                queue.removeQueueEntriesWithUndo(editArgs)
                            else -> queue.removeQueueWithUndo(
                                editArgs,
                                customCommand.customAction == ACTION_QUEUE_CLEAR_WITH_UNDO,
                            )
                        }
                        SessionResult(if (success) SessionResult.RESULT_SUCCESS else SessionError.ERROR_INVALID_STATE)
                    }
                }
            }
            ACTION_QUEUE_MOVE_TO_USER -> {
                val moveArgs = Bundle(args)
                return scope.future {
                    queue.queueMoveMutex.withLock {
                        SessionResult(
                            if (queue.moveQueueEntryToUser(moveArgs)) SessionResult.RESULT_SUCCESS
                            else SessionError.ERROR_INVALID_STATE,
                        )
                    }
                }
            }
            ACTION_QUEUE_REPLAY_HISTORY -> {
                val replayArgs = Bundle(args)
                return scope.future {
                    queue.queueMoveMutex.withLock {
                        SessionResult(
                            if (queue.replayFromHistory(replayArgs)) SessionResult.RESULT_SUCCESS
                            else SessionError.ERROR_INVALID_STATE,
                        )
                    }
                }
            }
            ACTION_START_BOUNDED_CONTEXT -> queue.startBoundedContext(args)
            ACTION_CLEAR_BOUNDED_CONTEXT -> queue.clearBoundedContext()
            ACTION_TOGGLE_AUTOPLAY -> queue.toggleAutoplayFromNotification()
            ACTION_PRUNE_ARTIST_AUTOPLAY -> {
                val artistKey = args.getString(EXTRA_PRUNE_ARTIST_KEY).orEmpty()
                val exoPlayer = player
                if (exoPlayer != null && artistKey.isNotBlank()) {
                    val currentIdx = exoPlayer.currentMediaItemIndex
                    for (i in exoPlayer.mediaItemCount - 1 downTo currentIdx + 1) {
                        val upcoming = exoPlayer.getMediaItemAt(i).toSong()
                        if (upcoming.queueTier == com.argon.luvionxt.data.model.QueueTier.AUTOPLAY &&
                            SessionTasteFeedback.primaryArtistKey(upcoming) == artistKey
                        ) {
                            exoPlayer.removeMediaItem(i)
                        }
                    }
                }
            }
            ACTION_REFRESH_AUTOPLAY_MODE -> {
                val exoPlayer = player
                val current = exoPlayer?.currentMediaItem?.toSong()
                val targetMode = AppSettings.autoplayMode.value
                val previousMode = if (targetMode == com.argon.luvionxt.data.model.AutoplayMode.FAMILIAR) {
                    com.argon.luvionxt.data.model.AutoplayMode.DISCOVERY
                } else {
                    com.argon.luvionxt.data.model.AutoplayMode.FAMILIAR
                }
                if (exoPlayer != null && current != null) {
                    if (queue.autoplayModeStashSeed != current.videoId) {
                        queue.autoplayModeStash.clear()
                        queue.autoplayModeStashSeed = current.videoId
                    }
                    val currentIdx = exoPlayer.currentMediaItemIndex
                    val upcomingAutoplay = (currentIdx + 1 until exoPlayer.mediaItemCount)
                        .map { exoPlayer.getMediaItemAt(it) }
                        .filter { it.fromAutoplay }
                        .map { it.toSong() }
                    if (upcomingAutoplay.isNotEmpty()) {
                        queue.autoplayModeStash[previousMode] = upcomingAutoplay
                        val reclaimedIds = upcomingAutoplay.mapTo(HashSet()) { it.videoId }
                        queue.sessionSongHistory.removeAll { it.videoId in reclaimedIds }
                    }
                }
                queue.autoplayLoadJob?.cancel()
                queue.autoplayLoadJob = null
                queue.autoplaySeed = null
                queue.autoplayRadio = AutoplayRadio()
                queue.dropAutoplayTracksFromQueue()
                val stashed = if (current != null && queue.autoplayModeStashSeed == current.videoId) {
                    queue.autoplayModeStash.remove(targetMode)
                } else {
                    null
                }
                if (exoPlayer != null && !stashed.isNullOrEmpty()) {
                    val disliked = com.argon.luvionxt.data.LikeState.dislikedIds()
                    val queuedNow = (0 until exoPlayer.mediaItemCount)
                        .map { exoPlayer.getMediaItemAt(it).toSong() }
                    val restored = stashed.filter { song ->
                        song.videoId !in disliked &&
                            !SessionTasteFeedback.isSongCooled(song) &&
                            queuedNow.none { QueueBuilder.isSameRecording(it, song) }
                    }.take(MAX_QUEUED_AUTOPLAY)
                    if (restored.isNotEmpty()) {
                        exoPlayer.addMediaItems(restored.map { it.toMediaItem() })
                        if (AppSettings.dontRepeatSuggestions.value) queue.sessionSongHistory += restored
                    }
                    if (restored.size < MAX_QUEUED_AUTOPLAY) {
                        queue.loadAutoplayForCurrentTrack()
                    }
                } else {
                    queue.loadAutoplayForCurrentTrack()
                }
            }
            ACTION_TOGGLE_SHUFFLE -> queue.toggleShuffleFromSession()
            ACTION_START_STATION -> host.startStationFromSession()
            ACTION_REVERT_TO_ORIGINAL -> host.revertCurrentToOriginal()
            ACTION_SWAP_TO_VERSION -> host.swapCurrentToVersion(args)
            ACTION_BEGIN_RADIO_QUEUE -> queue.beginRadioQueue()
            ACTION_COMMIT_RADIO_QUEUE -> player?.let(queue::saveQueueSnapshotImmediately)
            ACTION_UPGRADE_QUALITY -> host.upgradeQualityNow()
            ACTION_SWAP_VERSION -> {
                val bundle = args.getBundle(EXTRA_SWAP_MEDIA_ITEM)
                if (bundle != null) {
                    val targetSong = songFromBundle(bundle)
                    val currentId = session.player.currentMediaItem?.mediaId
                    if (targetSong.isVideo) {
                        TrackLog.w("BitChord", "blocked video version request from replacing the audio item", currentId)
                    } else {
                        currentId?.let(MusicOnlyPlayback::letGo)
                        TrackLog.d("BitChord", "requested audio version swap to ${targetSong.videoId}", currentId)
                        host.swapVersion(targetSong.toMediaItem())
                    }
                }
            }
            ACTION_QUEUE_DRAG -> {
                if (args.getBoolean(EXTRA_QUEUE_DRAG_ACTIVE, false)) {
                    partySync?.beginQueueDrag()
                } else {
                    partySync?.endQueueDrag()
                }
            }
            // A widget or watch drawn before the track changed can still
            // send this for one the player offers no Like on.
            ACTION_TOGGLE_FAVORITE -> session.player.currentMediaItem
                ?.takeIf(host::canLike)
                ?.let { item ->
                    val song = item.toSong()
                    if (song.localUri != null) {
                        // On the device and nowhere else: nothing to
                        // reconcile, and the button follows [OfflinePlaylists.liked].
                        OfflinePlaylists.toggleLike(song)
                    } else {
                        host.toggleFavorite(item.mediaId)
                    }
                }
            else -> return Futures.immediateFuture(
                SessionResult(SessionError.ERROR_NOT_SUPPORTED),
            )
        }
        // The actual YouTube rating is asynchronous. The command itself has been accepted;
        // the notification is refreshed when the network write completes.
        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
    }

    override fun onGetLibraryRoot(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<MediaItem>> {
        val isRecent = params?.isRecent == true ||
            params?.extras?.getBoolean("android.service.media.extra.RECENT") == true ||
            params?.extras?.getBoolean("androidx.media.MediaBrowserCompat.EXTRA_RECENT") == true

        val rootId = if (isRecent) MEDIA_RECENTS_ID else MEDIA_ROOT_ID
        val rootExtras = catalog.buildContentStyleBundle(
            CONTENT_STYLE_GRID_ITEM_HINT_VALUE,
            CONTENT_STYLE_LIST_ITEM_HINT_VALUE,
        )
        val rootItem = MediaItem.Builder()
            .setMediaId(rootId)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(context.getString(R.string.app_name))
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setFolderType(MediaMetadata.FOLDER_TYPE_MIXED)
                    .setExtras(rootExtras)
                    .build(),
            )
            .build()
        val rootParams = LibraryParams.Builder()
            .setExtras(rootExtras)
            .build()
        scope.launch(Dispatchers.IO) {
            try {
                catalog.cachedHomeFeed()
            } catch (_: Exception) {}
        }

        return Futures.immediateFuture(LibraryResult.ofItem(rootItem, rootParams))
    }

    override fun onGetChildren(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        parentId: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future(Dispatchers.IO) {
        val isGridFolder = parentId == MEDIA_ROOT_ID || parentId == MEDIA_PLAYLISTS_ID
        val returnParams = LibraryParams.Builder().setExtras(
            catalog.buildContentStyleBundle(
                if (isGridFolder) CONTENT_STYLE_GRID_ITEM_HINT_VALUE else CONTENT_STYLE_LIST_ITEM_HINT_VALUE,
                CONTENT_STYLE_LIST_ITEM_HINT_VALUE,
            ),
        ).build()
        val items: List<MediaItem> = when (parentId) {
            MEDIA_ROOT_ID -> listOf(
                catalog.createFolderItem(MEDIA_QUICK_PICKS_ID, context.getString(R.string.auto_quick_picks), folderType = MediaMetadata.FOLDER_TYPE_PLAYLISTS),
                catalog.createFolderItem(MEDIA_RECENTS_ID, context.getString(R.string.auto_recents), folderType = MediaMetadata.FOLDER_TYPE_PLAYLISTS),
                catalog.createFolderItem(MEDIA_PLAYLISTS_ID, context.getString(R.string.playlists), folderType = MediaMetadata.FOLDER_TYPE_PLAYLISTS, isGrid = true),
                catalog.createFolderItem(MEDIA_LIKED_ID, context.getString(R.string.auto_liked), folderType = MediaMetadata.FOLDER_TYPE_PLAYLISTS),
                catalog.createFolderItem(MEDIA_MORE_ID, context.getString(R.string.more), folderType = MediaMetadata.FOLDER_TYPE_MIXED),
            )
            MEDIA_MORE_ID -> listOf(
                catalog.createFolderItem(MEDIA_DOWNLOADS_ID, context.getString(R.string.downloads), folderType = MediaMetadata.FOLDER_TYPE_MIXED),
                catalog.createFolderItem(MEDIA_LOCAL_MUSIC_ID, context.getString(R.string.local_music), folderType = MediaMetadata.FOLDER_TYPE_MIXED),
            )
            MEDIA_RECENTS_ID -> {
                val snapshot = catalog.snapshotRecents()
                val songs = if (snapshot.isNotEmpty()) {
                    if (!catalog.isRecentsFresh()) {
                        catalog.refreshFolderInBackground(session, browser, parentId, params) {
                            catalog.cachedRecentsSongs().size
                        }
                    }
                    snapshot
                } else {
                    catalog.cachedRecentsSongs()
                }
                songs.forEach { songCache.put(it.videoId, it) }
                if (songs.isNotEmpty()) catalog.autoBrowseItems(songs, QueueSource(context.getString(R.string.auto_recents), PlaybackSourceType.BROWSE, parentId)) else listOf(
                    catalog.createInfoItem(
                        "msg:empty_recents",
                        context.getString(R.string.auto_empty_recents_title),
                        context.getString(R.string.auto_empty_recents_subtitle),
                    ),
                )
            }
            MEDIA_QUICK_PICKS_ID -> {
                val snapshot = catalog.snapshotQuickPicks()
                val songs = if (snapshot.isNotEmpty()) {
                    if (!catalog.isQuickPicksFresh()) {
                        catalog.refreshFolderInBackground(session, browser, parentId, params) {
                            catalog.cachedQuickPicksSongs().size
                        }
                    }
                    snapshot
                } else {
                    catalog.cachedQuickPicksSongs().ifEmpty {
                        catalog.snapshotHome()?.shelves?.flatMap { it.items }
                            ?.mapNotNull { with(catalog) { it.toSongOrNull() } }
                            ?.distinctBy { it.videoId }
                            .orEmpty()
                    }
                }
                songs.forEach { songCache.put(it.videoId, it) }
                if (songs.isNotEmpty()) catalog.autoBrowseItems(songs, QueueSource(context.getString(R.string.auto_quick_picks), PlaybackSourceType.BROWSE, parentId)) else listOf(
                    catalog.createInfoItem(
                        "msg:empty_quick_picks",
                        context.getString(R.string.auto_empty_quick_picks_title),
                        context.getString(R.string.auto_empty_quick_picks_subtitle),
                    ),
                )
            }
            MEDIA_LIKED_ID -> {
                if (com.argon.luvionxt.data.innertube.Innertube.cookie == null) {
                    listOf(catalog.createLoginPromptItem())
                } else {
                    val snapshot = catalog.snapshotLiked()
                    val songs = if (snapshot.isNotEmpty()) {
                        if (!catalog.isLikedFresh()) {
                            catalog.refreshFolderInBackground(session, browser, parentId, params) {
                                catalog.cachedLikedSongs().size
                            }
                        }
                        snapshot
                    } else {
                        catalog.cachedLikedSongs()
                    }
                    songs.forEach { songCache.put(it.videoId, it) }
                    if (songs.isNotEmpty()) {
                        catalog.likedMutex.withLock {
                            val page = catalog.cachedLikedPage
                            if (catalog.cachedLikedCookie != com.argon.luvionxt.data.innertube.Innertube.cookie) emptyList()
                            else catalog.autoBrowseItems(
                                page?.songs ?: songs,
                                QueueSource(context.getString(R.string.auto_liked), PlaybackSourceType.BROWSE, YtMusicRepository.LIKED_MUSIC),
                                page?.continuation,
                                catalog.cachedLikedCookie,
                            )
                        }
                    } else {
                        listOf(
                            catalog.createInfoItem(
                                "msg:empty_liked",
                                context.getString(R.string.auto_empty_liked_title),
                                context.getString(R.string.auto_empty_liked_subtitle),
                            ),
                        )
                    }
                }
            }
            MEDIA_DOWNLOADS_ID -> {
                val downloaded = Downloads.getDownloadedSongs(context)
                downloaded.forEach { songCache.put(it.videoId, it) }
                if (downloaded.isNotEmpty()) catalog.autoBrowseItems(downloaded, QueueSource(context.getString(R.string.downloads), PlaybackSourceType.BROWSE, parentId), cookie = null) else listOf(
                    catalog.createInfoItem(
                        "msg:empty_downloads",
                        context.getString(R.string.auto_empty_offline_title),
                        context.getString(R.string.auto_empty_offline_subtitle),
                    ),
                )
            }
            MEDIA_PLAYLISTS_ID -> {
                if (com.argon.luvionxt.data.innertube.Innertube.cookie == null) {
                    listOf(catalog.createLoginPromptItem())
                } else {
                    val snapshot = catalog.snapshotPlaylistCards()
                    val playlists = if (snapshot.isNotEmpty()) {
                        if (!catalog.isPlaylistsFresh()) {
                            catalog.refreshFolderInBackground(session, browser, parentId, params) {
                                catalog.cachedPlaylistCards().size
                            }
                        }
                        snapshot
                    } else {
                        catalog.cachedPlaylistCards()
                    }
                    if (playlists.isNotEmpty()) playlists.map(catalog::shelfToGridPlaylistItem) else listOf(
                        catalog.createInfoItem(
                            "msg:empty_playlists",
                            context.getString(R.string.auto_empty_playlists_title),
                            context.getString(R.string.auto_empty_playlists_subtitle),
                        ),
                    )
                }
            }
            MEDIA_LOCAL_MUSIC_ID -> {
                val local = LocalMediaRepository.getLocalMusic(context)
                if (local.isNotEmpty()) {
                    catalog.paginate(local, page, pageSize).forEach { songCache.put(it.videoId, it) }
                    catalog.autoBrowseItems(local, QueueSource(context.getString(R.string.local_music), PlaybackSourceType.BROWSE, parentId), cookie = null)
                } else listOf(
                    catalog.createInfoItem(
                        "msg:empty_local",
                        context.getString(R.string.auto_empty_offline_title),
                        context.getString(R.string.auto_empty_offline_subtitle),
                    ),
                )
            }
            else -> {
                when {
                    parentId.startsWith("playlist:") || parentId.startsWith("browse:") -> {
                        val id = parentId.substringAfter(':')
                        val browseId = if (parentId.startsWith("playlist:")) "VL$id" else id
                        val cookie = com.argon.luvionxt.data.innertube.Innertube.cookie
                        val songPage = withTimeoutOrNull(2500L) {
                            YtMusicRepository.browseSongs(browseId).getOrNull()
                                ?: if (browseId != id) YtMusicRepository.browseSongs(id).getOrNull() else null
                        }
                        if (songPage == null) emptyList() else {
                            songPage.songs.forEach { songCache.put(it.videoId, it) }
                            val source = QueueSource(
                                songPage.header?.title ?: context.getString(R.string.playlists),
                                PlaybackSourceType.BROWSE,
                                browseId,
                            )
                            catalog.autoBrowseItems(songPage.songs, source, songPage.continuation, cookie)
                        }
                    }
                    else -> {
                        val cachedSong = songCache[parentId]
                        if (cachedSong != null) {
                            listOf(cachedSong.toMediaItem())
                        } else {
                            emptyList()
                        }
                    }
                }
            }
        }
        val pageItems = catalog.paginate(items, page, pageSize)
        catalog.rememberBrowsePage(pageItems)
        LibraryResult.ofItemList(ImmutableList.copyOf(pageItems), returnParams)
    }

    override fun onGetItem(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        mediaId: String,
    ): ListenableFuture<LibraryResult<MediaItem>> = scope.future(Dispatchers.IO) {
        if (mediaId.startsWith("auto-browse:")) {
            val selection = runCatching { autoBrowseSelection(mediaId) }.getOrNull()
            if (selection != null) {
                val (context, index) = selection
                return@future LibraryResult.ofItem(
                    context.page.songs[index].toMediaItem().buildUpon().setMediaId(mediaId).build(), null,
                )
            }
        }
        val item = when (mediaId) {
            MEDIA_ROOT_ID -> MediaItem.Builder()
                .setMediaId(MEDIA_ROOT_ID)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(context.getString(R.string.app_name))
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .setFolderType(MediaMetadata.FOLDER_TYPE_MIXED)
                        .build(),
                ).build()
            MEDIA_RECENTS_ID -> catalog.createFolderItem(MEDIA_RECENTS_ID, context.getString(R.string.auto_recents), folderType = MediaMetadata.FOLDER_TYPE_PLAYLISTS)
            MEDIA_QUICK_PICKS_ID -> catalog.createFolderItem(MEDIA_QUICK_PICKS_ID, context.getString(R.string.auto_quick_picks), folderType = MediaMetadata.FOLDER_TYPE_PLAYLISTS)
            MEDIA_PLAYLISTS_ID -> catalog.createFolderItem(MEDIA_PLAYLISTS_ID, context.getString(R.string.playlists), folderType = MediaMetadata.FOLDER_TYPE_PLAYLISTS, isGrid = true)
            MEDIA_MORE_ID -> catalog.createFolderItem(MEDIA_MORE_ID, context.getString(R.string.more), folderType = MediaMetadata.FOLDER_TYPE_MIXED)
            MEDIA_LIKED_ID -> catalog.createFolderItem(MEDIA_LIKED_ID, context.getString(R.string.auto_liked), folderType = MediaMetadata.FOLDER_TYPE_PLAYLISTS)
            MEDIA_DOWNLOADS_ID -> catalog.createFolderItem(MEDIA_DOWNLOADS_ID, context.getString(R.string.downloads))
            MEDIA_LOCAL_MUSIC_ID -> catalog.createFolderItem(MEDIA_LOCAL_MUSIC_ID, context.getString(R.string.local_music))
            "msg:login_required" -> catalog.createLoginPromptItem()
            else -> {
                if (mediaId.startsWith("msg:")) {
                    catalog.createInfoItem(
                        mediaId,
                        context.getString(R.string.auto_unavailable_title),
                        context.getString(R.string.auto_unavailable_subtitle),
                    )
                } else {
                    val cached = catalog.findBrowseSong(mediaId)
                    if (cached != null) {
                        cached.toMediaItem()
                    } else if (mediaId.startsWith("playlist:") || mediaId.startsWith("browse:")) {
                        catalog.createGridPlaylistItem(
                            mediaId = mediaId,
                            title = if (mediaId.contains("MPREb_")) "Album" else context.getString(R.string.playlists),
                            folderType = if (mediaId.contains("MPREb_")) MediaMetadata.FOLDER_TYPE_ALBUMS else MediaMetadata.FOLDER_TYPE_PLAYLISTS,
                        )
                    } else {
                        catalog.createInfoItem(
                            "msg:unavailable|$mediaId",
                            context.getString(R.string.auto_unavailable_title),
                            context.getString(R.string.auto_unavailable_subtitle),
                        )
                    }
                }
            }
        }
        LibraryResult.ofItem(item, null)
    }

    override fun onPlaybackResumption(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future(Dispatchers.IO) {
        // 1. If player currently holds items in its queue, resume from it
        val activePlayer = player
        if (activePlayer != null && activePlayer.mediaItemCount > 0) {
            // A head unit gets the same bounded window used for queue
            // restoration, not a multi-megabyte Binder payload of thousands
            // of fully-described MediaItems.
            val count = activePlayer.mediaItemCount
            val currentIndex = safeCurrentIndex(activePlayer.currentMediaItemIndex, count)
            val window = LastPlayed.window(count, currentIndex)
            val currentItems = window.map { activePlayer.getMediaItemAt(it) }
            val startIndex = currentIndex - window.first
            val startPositionMs = activePlayer.currentPosition.coerceAtLeast(0L)
            return@future MediaSession.MediaItemsWithStartPosition(
                ImmutableList.copyOf(currentItems),
                startIndex,
                startPositionMs,
            )
        }

        // 2. Fallback to local downloaded songs (offline-ready). Capped, as is
        // the device library below: this answers a headset's play button
        // with nothing queued, which has no use for the whole collection.
        val downloaded = Downloads.getDownloadedSongs(context)
        if (downloaded.isNotEmpty()) {
            val items = downloaded.take(BoundedQueuePlanner.MAX_PHYSICAL_CONTEXT).map { it.toMediaItem() }
            return@future MediaSession.MediaItemsWithStartPosition(
                ImmutableList.copyOf(items),
                0,
                0L,
            )
        }

        // 3. Fallback to device local music
        val localSongs = LocalMediaRepository.getLocalMusic(context)
        if (localSongs.isNotEmpty()) {
            val items = localSongs.take(BoundedQueuePlanner.MAX_PHYSICAL_CONTEXT).map { it.toMediaItem() }
            return@future MediaSession.MediaItemsWithStartPosition(
                ImmutableList.copyOf(items),
                0,
                0L,
            )
        }

        // 5. Fallback to Quick Picks / Home shelves
        val fallbackSongs = try {
            withTimeoutOrNull(2500L) {
                val home = YtMusicRepository.home().getOrNull()
                home?.shelves?.flatMap { shelf ->
                    shelf.items.mapNotNull { with(catalog) { it.toMediaItemOrNull() } }
                }?.distinctBy { it.mediaId }
            } ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        if (fallbackSongs.isNotEmpty()) {
            return@future MediaSession.MediaItemsWithStartPosition(
                ImmutableList.copyOf(fallbackSongs),
                0,
                0L,
            )
        }

        // Return empty instead of throwing an unhandled exception to prevent crash
        MediaSession.MediaItemsWithStartPosition(
            ImmutableList.of(),
            0,
            0L,
        )
    }

    override fun onSearch(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<Void>> = scope.future(Dispatchers.IO) {
        val (songs, browses) = catalog.searchAll(query)
        catalog.storeSearchResults(query, songs, browses)
        session.notifySearchResultChanged(browser, query, songs.size + browses.size, params)
        LibraryResult.ofVoid(params)
    }

    override fun onGetSearchResult(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future(Dispatchers.IO) {
        val cachedSongs = catalog.searchResults[query]
        val cachedBrowses = catalog.searchBrowseResults[query]
        val (songs, browses) = if (cachedSongs != null || cachedBrowses != null) {
            cachedSongs.orEmpty() to cachedBrowses.orEmpty()
        } else {
            catalog.searchAll(query).also { catalog.storeSearchResults(query, it.first, it.second) }
        }
        songs.forEach { songCache.put(it.videoId, it) }
        val items = songs.map { it.toMediaItem() } + browses.map(catalog::browseItemToGridItem)
        val pageItems = catalog.paginate(items, page, pageSize)
        catalog.rememberBrowsePage(pageItems)
        LibraryResult.ofItemList(ImmutableList.copyOf(pageItems), params)
    }

    override fun onSetMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future(Dispatchers.IO) {
        val selected = (if (startIndex in mediaItems.indices) mediaItems[startIndex] else null)
            ?: mediaItems.singleOrNull()
            ?: mediaItems.firstOrNull { it.mediaId.startsWith("auto-browse:") }
        if (selected?.mediaId?.startsWith("auto-browse:") == true) {
            val (context, index) = try {
                autoBrowseSelection(selected.mediaId)
            } catch (expired: AutoBrowseCatalog.ExpiredBrowseContextException) {
                // Report the stale row to the requesting controller. Failing the
                // future rejects the request before it can replace the active queue.
                withContext(Dispatchers.Main) {
                    mediaSession.sendError(
                        controller,
                        SessionError(SessionError.ERROR_BAD_VALUE, "Reopen the folder and select the track again"),
                    )
                }
                throw expired
            }
            val bounded = withContext(Dispatchers.Main) {
                if (context.cookie != null) {
                    check(context.cookie == com.argon.luvionxt.data.innertube.Innertube.cookie) {
                        "Account changed; reopen the folder"
                    }
                }
                if (CastController.state.value.casting || castPlayback.active) return@withContext null
                val token = BoundedContextRequests.put(
                    BoundedContextRequests.Request(
                        songs = context.page.songs,
                        startIndex = index,
                        source = context.source,
                        continuationToken = context.page.continuation,
                        shuffle = QueueShuffle.enabled.value,
                    ),
                )
                val request = checkNotNull(BoundedContextRequests.take(token))
                val result = queue.prepareBoundedContext(request)
                if (result == null) {
                    BoundedContextRequests.discard(token)
                    error("Player unavailable or browse context contains no playable tracks")
                }
                MediaSession.MediaItemsWithStartPosition(
                    result.mediaItems, result.startIndex, startPositionMs.coerceAtLeast(0L),
                )
            }
            if (bounded != null) return@future bounded
            // Cast uses an explicit queue. Resolve browser-only ids to real tracks.
            val songs = context.page.songs
            require(!songs[index].isUnresolvedSpotify) { "Selected track is unavailable" }
            val castIndex = (0 until index).count { !songs[it].isUnresolvedSpotify }
            val items = songs.filterNot { it.isUnresolvedSpotify }.map { it.toMediaItem() }
            return@future MediaSession.MediaItemsWithStartPosition(
                ImmutableList.copyOf(items), castIndex, startPositionMs.coerceAtLeast(0L),
            )
        }
        val resolved = resolveMediaItems(mediaItems)
        val validIndex = startIndex.coerceIn(0, (resolved.size - 1).coerceAtLeast(0))
        MediaSession.MediaItemsWithStartPosition(
            ImmutableList.copyOf(resolved),
            validIndex,
            startPositionMs.coerceAtLeast(0L),
        )
    }

    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: List<MediaItem>,
    ): ListenableFuture<List<MediaItem>> = scope.future(Dispatchers.IO) {
        resolveMediaItems(mediaItems)
    }

    private fun autoBrowseSelection(mediaId: String): Pair<AutoBrowseCatalog.AutoBrowseContext, Int> {
        val parts = mediaId.split(':')
        require(parts.size == 3 && parts[0] == "auto-browse") { "Invalid browse id" }
        val context = synchronized(catalog.autoBrowseContexts) { catalog.autoBrowseContexts[parts[1]] }
        if (context == null) throw AutoBrowseCatalog.ExpiredBrowseContextException()
        if (context.cookie != null) {
            require(context.cookie == com.argon.luvionxt.data.innertube.Innertube.cookie) {
                "Account changed; reopen the folder"
            }
        }
        val index = parts[2].toIntOrNull()
        require(index != null && index in context.page.songs.indices) { "Invalid browse index" }
        return context to index
    }

    private suspend fun resolveMediaItems(mediaItems: List<MediaItem>): List<MediaItem> {
        val resolved = mutableListOf<MediaItem>()
        for (item in mediaItems) {
            val id = item.mediaId
            val searchQuery = item.requestMetadata.searchQuery
            val remembered = songCache[id]
            when {
                // Adding one browsed track to an existing queue must resolve
                // the browser-only id too, without replacing that queue.
                id.startsWith("auto-browse:") -> {
                    val selection = runCatching { autoBrowseSelection(id) }.getOrNull()
                    if (selection != null) {
                        val (context, index) = selection
                        resolved.add(context.page.songs[index].toMediaItem())
                    }
                }
                !searchQuery.isNullOrBlank() -> {
                    val cached = catalog.searchResults[searchQuery]
                    val songs = if (!cached.isNullOrEmpty()) {
                        cached
                    } else {
                        try {
                            withTimeoutOrNull(3000L) {
                                YtMusicRepository.search(searchQuery, SearchFilter.SONGS).getOrNull()
                                    ?.mapNotNull { if (it is SearchResult.Track) it.song else null }
                            } ?: emptyList()
                        } catch (_: Exception) {
                            emptyList()
                        }
                    }
                    songs.forEach { songCache.put(it.videoId, it) }
                    if (songs.isNotEmpty()) {
                        resolved.addAll(songs.map { it.toMediaItem() })
                    }
                }
                id.startsWith("playlist:") -> {
                    val playlistId = id.removePrefix("playlist:")
                    val songs = try {
                        withTimeoutOrNull(3000L) {
                            YtMusicRepository.browseSongs("VL$playlistId").getOrNull()?.songs
                                ?: YtMusicRepository.browseSongs(playlistId).getOrNull()?.songs
                        } ?: emptyList()
                    } catch (_: Exception) {
                        emptyList()
                    }
                    songs.forEach { songCache.put(it.videoId, it) }
                    resolved.addAll(songs.map { it.toMediaItem() })
                }
                id.startsWith("browse:") -> {
                    val browseId = id.removePrefix("browse:")
                    val songs = try {
                        withTimeoutOrNull(3000L) {
                            YtMusicRepository.browseSongs(browseId).getOrNull()?.songs
                        } ?: emptyList()
                    } catch (_: Exception) {
                        emptyList()
                    }
                    songs.forEach { songCache.put(it.videoId, it) }
                    resolved.addAll(songs.map { it.toMediaItem() })
                }
                id == MEDIA_ROOT_ID || id == MEDIA_RECENTS_ID -> {
                    val songs = catalog.cachedRecentsSongs()
                    resolved.addAll(songs.map { it.toMediaItem() })
                }
                id == MEDIA_QUICK_PICKS_ID -> {
                    val songs = catalog.cachedQuickPicksSongs()
                    resolved.addAll(songs.map { it.toMediaItem() })
                }
                id == MEDIA_LIKED_ID -> {
                    val songs = catalog.cachedLikedSongs()
                    if (songs.isNotEmpty()) {
                        resolved.addAll(songs.map { it.toMediaItem() })
                    }
                }
                id == MEDIA_DOWNLOADS_ID -> {
                    val downloaded = Downloads.getDownloadedSongs(context)
                    downloaded.forEach { songCache.put(it.videoId, it) }
                    resolved.addAll(downloaded.map { it.toMediaItem() })
                }
                id == MEDIA_PLAYLISTS_ID -> {
                    val songs = try {
                        withTimeoutOrNull(2500L) {
                            val playlists = YtMusicRepository.userPlaylists().getOrNull() ?: emptyList()
                            val first = playlists.firstOrNull()
                            if (first != null) {
                                YtMusicRepository.browseSongs("VL${first.playlistId}").getOrNull()?.songs
                                    ?: YtMusicRepository.browseSongs(first.playlistId).getOrNull()?.songs
                            } else null
                        } ?: emptyList()
                    } catch (_: Exception) {
                        emptyList()
                    }
                    songs.forEach { songCache.put(it.videoId, it) }
                    resolved.addAll(songs.map { it.toMediaItem() })
                }
                id == MEDIA_LOCAL_MUSIC_ID -> {
                    val local = LocalMediaRepository.getLocalMusic(context)
                    local.forEach { songCache.put(it.videoId, it) }
                    resolved.addAll(local.map { it.toMediaItem() })
                }
                item.mediaMetadata.extras?.containsKey(EXTRA_ARTIST_RADIO_CURSOR) == true -> {
                    // Keep the cursor and the selected queue entry when the controller's
                    // MediaItem crosses the session without its local URI.
                    val playable = if (item.localConfiguration != null) item else item.toSong().toMediaItem()
                    resolved.add(playable.buildUpon().setMediaMetadata(item.mediaMetadata).build())
                }
                remembered != null -> {
                    resolved.add(remembered.toMediaItem())
                }
                item.localConfiguration != null -> {
                    resolved.add(item)
                }
                item.requestMetadata.mediaUri != null -> {
                    val uri = item.requestMetadata.mediaUri!!
                    val videoId = uri.getQueryParameter("v") ?: uri.lastPathSegment.orEmpty()
                    if (videoId.isNotEmpty() && !videoId.startsWith("http")) {
                        val cached = songCache[videoId]
                        if (cached != null) {
                            resolved.add(cached.toMediaItem())
                        } else {
                            resolved.add(Song(videoId = videoId, title = item.mediaMetadata.title?.toString() ?: "Track", artist = item.mediaMetadata.artist?.toString() ?: "Artist", thumbnailUrl = null).toMediaItem())
                        }
                    } else {
                        resolved.add(item.buildUpon().setUri(uri).build())
                    }
                }
                else -> {
                    val song = if (item.mediaMetadata.title.isNullOrBlank()) catalog.findBrowseSong(id) else null
                    resolved.add((song ?: item.toSong()).toMediaItem())
                }
            }
        }
        return if (resolved.isEmpty()) mediaItems else resolved
    }
}
