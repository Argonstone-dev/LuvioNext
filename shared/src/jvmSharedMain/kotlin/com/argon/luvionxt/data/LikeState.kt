package com.argon.luvionxt.data

import com.argon.luvionxt.data.model.LikeStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Ratings changed during this app session, shared by the UI and playback service.
 *
 * The library remains the source for ratings that were already known at load time;
 * these overrides win over it so a notification tap and a player-screen tap paint
 * the same result immediately.
 */
object LikeState {
    private val _overrides = MutableStateFlow<Map<String, LikeStatus>>(emptyMap())
    val overrides: StateFlow<Map<String, LikeStatus>> = _overrides.asStateFlow()

    fun set(videoId: String, status: LikeStatus) {
        _overrides.value += (videoId to status)
    }

    /**
     * Records a rating read off a track's own menu, but only when the menu
     * actually states one. A missing like button or an absent rating (null)
     * must never overwrite what this session already knows — kept null
     * rather than INDIFFERENT so the two stay distinct — and an explicit
     * override already made this session always wins.
     */
    fun rememberStated(videoId: String, stated: LikeStatus?) {
        if (stated != null && stated != LikeStatus.INDIFFERENT && videoId !in _overrides.value) {
            set(videoId, stated)
        }
    }

    /** Seeds only ratings not already changed explicitly during this session. */
    fun seedLiked(videoIds: Set<String>) {
        if (videoIds.isEmpty()) return
        val next = _overrides.value.toMutableMap()
        videoIds.forEach { next.putIfAbsent(it, LikeStatus.LIKE) }
        if (next != _overrides.value) _overrides.value = next
    }

    /** Applies externally discovered Liked Songs additions/removals so heart icons stay live. */
    fun applyExternalLikedDelta(added: Set<String>, removed: Set<String>) {
        if (added.isEmpty() && removed.isEmpty()) return
        val next = _overrides.value.toMutableMap()
        added.forEach { next[it] = LikeStatus.LIKE }
        removed.forEach { if (next[it] == LikeStatus.LIKE) next[it] = LikeStatus.INDIFFERENT }
        if (next != _overrides.value) _overrides.value = next
    }

    fun dislikedIds(): Set<String> =
        _overrides.value.filterValues { it == LikeStatus.DISLIKE }.keys

    fun clear() {
        _overrides.value = emptyMap()
    }
}
