package com.argon.luvionxt.playback.session

import android.os.Bundle
import androidx.media3.session.SessionCommand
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
import com.argon.luvionxt.playback.ACTION_TUNE_RADIO
import com.argon.luvionxt.playback.ACTION_UPGRADE_QUALITY

/** The commands controllers may send the session, as Media3 names them. */
internal object SessionCommands {
    /** Commands exposed as the secondary buttons on the media notification. */
    val boundedContextCommand = SessionCommand(ACTION_START_BOUNDED_CONTEXT, Bundle.EMPTY)
    val clearBoundedContextCommand = SessionCommand(ACTION_CLEAR_BOUNDED_CONTEXT, Bundle.EMPTY)
    val favoriteCommand = SessionCommand(ACTION_TOGGLE_FAVORITE, Bundle.EMPTY)
    val autoplayCommand = SessionCommand(ACTION_TOGGLE_AUTOPLAY, Bundle.EMPTY)
    val pruneArtistAutoplayCommand = SessionCommand(ACTION_PRUNE_ARTIST_AUTOPLAY, Bundle.EMPTY)
    val refreshAutoplayModeCommand = SessionCommand(ACTION_REFRESH_AUTOPLAY_MODE, Bundle.EMPTY)
    val tuneRadioCommand = SessionCommand(ACTION_TUNE_RADIO, Bundle.EMPTY)
    val shuffleCommand = SessionCommand(ACTION_TOGGLE_SHUFFLE, Bundle.EMPTY)
    val startStationCommand = SessionCommand(ACTION_START_STATION, Bundle.EMPTY)
    val revertToOriginalCommand = SessionCommand(ACTION_REVERT_TO_ORIGINAL, Bundle.EMPTY)
    val swapToVersionCommand = SessionCommand(ACTION_SWAP_TO_VERSION, Bundle.EMPTY)
    val beginRadioQueueCommand = SessionCommand(ACTION_BEGIN_RADIO_QUEUE, Bundle.EMPTY)
    val commitRadioQueueCommand = SessionCommand(ACTION_COMMIT_RADIO_QUEUE, Bundle.EMPTY)
    val upgradeQualityCommand = SessionCommand(ACTION_UPGRADE_QUALITY, Bundle.EMPTY)
    val swapVersionCommand = SessionCommand(ACTION_SWAP_VERSION, Bundle.EMPTY)
    val queueDragCommand = SessionCommand(ACTION_QUEUE_DRAG, Bundle.EMPTY)
    val queueMoveToUserCommand = SessionCommand(ACTION_QUEUE_MOVE_TO_USER, Bundle.EMPTY)
    val queueReplayHistoryCommand = SessionCommand(ACTION_QUEUE_REPLAY_HISTORY, Bundle.EMPTY)
    val queueRemoveUndoCommand = SessionCommand(ACTION_QUEUE_REMOVE_WITH_UNDO, Bundle.EMPTY)
    val queueRemoveEntriesUndoCommand = SessionCommand(ACTION_QUEUE_REMOVE_ENTRIES_WITH_UNDO, Bundle.EMPTY)
    val queueClearUndoCommand = SessionCommand(ACTION_QUEUE_CLEAR_WITH_UNDO, Bundle.EMPTY)
    val queueUndoCommand = SessionCommand(ACTION_QUEUE_UNDO, Bundle.EMPTY)
}
