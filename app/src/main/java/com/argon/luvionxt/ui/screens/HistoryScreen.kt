package com.argon.luvionxt.ui.screens

import com.argon.luvionxt.ui.components.uniqueKeys

import com.argon.luvionxt.R

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.model.UiState
import com.argon.luvionxt.data.model.playingRowMatcher
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.ui.components.MessageState
import com.argon.luvionxt.ui.components.ROW_DIVIDER_INSET
import com.argon.luvionxt.ui.components.SongRow
import com.argon.luvionxt.ui.components.songListSkeleton
import com.argon.luvionxt.ui.components.topBarContentPadding

/**
 * What the account has been listening to, most recent first.
 *
 * A plain list rather than a page with a header: no single cover stands for a
 * history, and borrowing one — the newest track's, say — would claim the page
 * belonged to it.
 *
 * Tapping a row plays it with the rest of the history behind it, so the list
 * doubles as a queue that has already been approved once. That is the useful
 * reading of a history: not a receipt, but everything worth playing again.
 */
@Composable
fun HistoryScreen(
    state: UiState<List<Song>>,
    listState: LazyListState,
    onSongClick: (List<Song>, Int) -> Unit,
    onSongLongPress: (Song) -> Unit,
    onSongSwipe: (Song) -> Unit,
    onRetry: () -> Unit,
    contentPadding: PaddingValues,
    currentSong: Song? = null,
    isPlaying: Boolean = false,
    floatingBarsHeightPx: () -> Int = { 0 },
    modifier: Modifier = Modifier,
) {
    val rows = (state as? UiState.Success)?.data.orEmpty()
    val keys = remember(rows) { uniqueKeys(rows) { it.videoId } }
    val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    var scrollPreview by remember { mutableStateOf<String?>(null) }
    val canScroll by remember(listState, rows.size) {
        derivedStateOf { rows.size >= 12 || listState.canScrollForward || listState.canScrollBackward }
    }
    val showBar by remember(listState) {
        derivedStateOf {
            scrollPreview != null || listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 36
        }
    }
    val topInset = topBarContentPadding()
    val scrollOffsetPx = with(LocalDensity.current) { topInset.roundToPx() }
    val layoutDirection = LocalLayoutDirection.current
    val safeEndInset = WindowInsets.navigationBars.union(WindowInsets.displayCutout)
        .asPaddingValues()
        .calculateEndPadding(layoutDirection)
    val gutter = if (rows.size >= 12) 32.dp else 0.dp
    com.argon.luvionxt.ui.components.ProvideShimmerClock(active = state is UiState.Loading) {
        BoxWithConstraints(modifier.fillMaxSize()) {
            val endMargin = safeEndInset + if (maxWidth > maxHeight) 8.dp else 6.dp
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(end = gutter),
                contentPadding = contentPadding,
            ) {
                when (state) {
                    is UiState.Loading -> songListSkeleton(count = 10, keyPrefix = "skeleton:history")

                    is UiState.Error -> item(key = "history:message") {
                        MessageState(
                            message = state.message,
                            actionLabel = stringResource(R.string.try_again),
                            onAction = onRetry,
                        )
                    }

                    is UiState.Success -> {
                        val songs = state.data
                        val isCurrentRow = playingRowMatcher(songs, currentSong)
                        itemsIndexed(songs, keys) { index, song ->
                            SongRow(
                                song = song,
                                onClick = { onSongClick(songs, index) },
                                onLongPress = { onSongLongPress(song) },
                                onSwipeToQueue = { onSongSwipe(song) },
                                isCurrent = isCurrentRow(song),
                                isPlaying = isCurrentRow(song) && isPlaying,
                                searchPlayingStyle = true,
                            )
                            if (index < songs.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = ROW_DIVIDER_INSET),
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                )
                            }
                        }
                    }
                }
            }
            if (canScroll && rows.isNotEmpty()) {
                LocalFastScrollBar(
                    itemCount = rows.size,
                    columns = 1,
                    list = listState,
                    firstRowIndex = 0,
                    topInset = topInset,
                    bottomInset = contentPadding.calculateBottomPadding(),
                    scrollOffsetPx = scrollOffsetPx,
                    visible = showBar,
                    reduceAnimation = reduceAnimation,
                    floatingBarsHeightPx = floatingBarsHeightPx,
                    previewLabelForIndex = { idx -> "${((idx + 1) * 100 / rows.size.coerceAtLeast(1))}%" },
                    onPreview = { scrollPreview = it },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = endMargin)
                        .width(24.dp),
                )
            }
            scrollPreview?.let { label ->
                Surface(
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = safeEndInset + 44.dp),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 6.dp,
                    shadowElevation = 4.dp,
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

/** Repeated plays keep distinct slots without tying every row to its index. */
private fun androidx.compose.foundation.lazy.LazyListScope.itemsIndexed(
    songs: List<Song>,
    keys: List<String>,
    row: @Composable (Int, Song) -> Unit,
) {
    items(count = songs.size, key = { keys[it] }, contentType = { "track" }) { index ->
        row(index, songs[index])
    }
}
