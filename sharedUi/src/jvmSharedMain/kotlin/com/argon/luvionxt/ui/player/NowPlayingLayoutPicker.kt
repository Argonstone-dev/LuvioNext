package com.argon.luvionxt.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.ui.input.pointer.pointerInput
import com.argon.luvionxt.data.lyrics.LyricLine
import com.argon.luvionxt.data.model.LikeStatus
import com.argon.luvionxt.playback.PlaybackPosition
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.ui.theme.rememberArtworkPlayerAnalysis
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.argon.luvionxt.data.settings.LyricsStyle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import com.argon.luvionxt.data.settings.PlayerTheme
import com.argon.luvionxt.data.settings.NowPlayingLayout
import com.argon.luvionxt.sharedui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@Composable
fun nowPlayingLayoutLabel(layout: NowPlayingLayout): String = stringResource(
    when (layout) {
        NowPlayingLayout.DEFAULT -> Res.string.layout_default
        NowPlayingLayout.VINYL -> Res.string.layout_vinyl
        NowPlayingLayout.POSTER -> Res.string.layout_poster
    },
)

@Composable
fun lyricsStyleLabel(style: LyricsStyle): String = stringResource(
    when (style) {
        LyricsStyle.DEFAULT -> Res.string.lyrics_style_default
        LyricsStyle.MOTION -> Res.string.lyrics_style_motion
        LyricsStyle.WAVE -> Res.string.lyrics_style_wave
        LyricsStyle.LIFT -> Res.string.lyrics_style_lift
        LyricsStyle.PLAIN -> Res.string.lyrics_style_plain
    },
)

@Composable
fun NowPlayingLayoutPicker(
    selected: NowPlayingLayout,
    onApply: (NowPlayingLayout) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    artwork: Any? = null,
    showTitle: Boolean = true,
    initialPage: NowPlayingLayout = selected,
    hideVolumeFor: ((NowPlayingLayout) -> Boolean)? = null,
    options: (@Composable (NowPlayingLayout) -> Unit)? = null,
    defaultArtworkFullBleed: Boolean? = null,
    defaultPlayerTheme: PlayerTheme? = null,
    availableHeight: androidx.compose.ui.unit.Dp? = null,
) {
    val layouts = NowPlayingLayout.entries
    val pages = rememberPagerState(initialPage = initialPage.ordinal) { layouts.size }
    val scope = rememberCoroutineScope()

    val layoutLabels = layouts.map { nowPlayingLayoutLabel(it) }
    val layoutTabs: @Composable (Modifier) -> Unit = { tabModifier ->
        com.argon.luvionxt.ui.components.PillSegmentedControl(
            options = layoutLabels,
            selectedIndex = pages.currentPage,
            onSelect = { index -> scope.launch { pages.animateScrollToPage(index) } },
            modifier = tabModifier,
        )
    }

    val actionButtons: @Composable (Modifier) -> Unit = { rowModifier ->
        Row(
            modifier = rowModifier,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
            Button(
                onClick = { onApply(layouts[pages.settledPage]) },
                enabled = !pages.isScrollInProgress,
            ) { Text(stringResource(Res.string.apply_layout)) }
        }
    }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val viewportHeight = availableHeight ?: if (maxHeight != androidx.compose.ui.unit.Dp.Infinity) maxHeight else null
        val minWideWidth = if (options == null) 460.dp else 520.dp
        val useWideLandscape = maxWidth >= minWideWidth && (viewportHeight == null || maxWidth > viewportHeight || viewportHeight < 520.dp)

        if (useWideLandscape && options == null) {
            // In-player landscape picker (no per-layout options): full-width centered
            // horizontal pager + compact bottom bar (pill tabs + Cancel/Apply), zero wasted space.
            val paneHeight = if (maxHeight != androidx.compose.ui.unit.Dp.Infinity) maxHeight
            else ((viewportHeight ?: 360.dp) - 32.dp).coerceAtLeast(220.dp)
            Column(
                Modifier.fillMaxWidth().height(paneHeight).padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                    val cardHeight = minOf(maxHeight, (maxWidth * 0.76f) / LANDSCAPE_PREVIEW_RATIO).coerceAtLeast(120.dp)
                    val cardWidth = (cardHeight * LANDSCAPE_PREVIEW_RATIO).coerceAtMost((maxWidth - 24.dp).coerceAtLeast(180.dp))
                    HorizontalPager(
                        state = pages,
                        pageSize = PageSize.Fixed(cardWidth),
                        contentPadding = PaddingValues(horizontal = ((maxWidth - cardWidth) / 2).coerceAtLeast(0.dp)),
                        pageSpacing = 14.dp,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxSize(),
                    ) { page ->
                        Box(
                            Modifier.size(cardWidth, cardHeight)
                                .clickable { scope.launch { pages.animateScrollToPage(page) } },
                        ) {
                            LayoutPreview(
                                layout = layouts[page],
                                artwork = artwork,
                                hideVolume = hideVolumeFor?.invoke(layouts[page]),
                                fullBleed = defaultArtworkFullBleed,
                                playerTheme = defaultPlayerTheme,
                                modifier = Modifier.fillMaxSize(),
                                landscape = true,
                                highlighted = pages.currentPage == page,
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    layoutTabs(Modifier.weight(1f))
                    actionButtons(Modifier)
                }
            }
        } else if (useWideLandscape) {
            // Settings landscape picker (with per-layout options): balanced 2-pane layout.
            val paneHeight = if (maxHeight != androidx.compose.ui.unit.Dp.Infinity) maxHeight
            else ((viewportHeight ?: 360.dp) - 40.dp).coerceAtLeast(220.dp)
            Column(
                Modifier.fillMaxWidth().height(paneHeight).padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (showTitle && paneHeight >= 480.dp) {
                    Text(
                        stringResource(Res.string.now_playing_layout),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(top = 6.dp, bottom = 8.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    BoxWithConstraints(Modifier.weight(0.54f).fillMaxHeight()) {
                        // Short of the full height, so the neighbouring skins peek in.
                        val cardHeight = minOf(maxWidth / LANDSCAPE_PREVIEW_RATIO, maxHeight * 0.78f)
                        val cardWidth = cardHeight * LANDSCAPE_PREVIEW_RATIO
                        VerticalPager(
                            state = pages,
                            pageSize = PageSize.Fixed(cardHeight),
                            contentPadding = PaddingValues(vertical = ((maxHeight - cardHeight) / 2).coerceAtLeast(0.dp)),
                            pageSpacing = 10.dp,
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxSize(),
                        ) { page ->
                            Box(
                                Modifier.size(cardWidth, cardHeight)
                                    .clickable { scope.launch { pages.animateScrollToPage(page) } },
                            ) {
                                LayoutPreview(
                                    layout = layouts[page],
                                    artwork = artwork,
                                    hideVolume = hideVolumeFor?.invoke(layouts[page]),
                                    fullBleed = defaultArtworkFullBleed,
                                    playerTheme = defaultPlayerTheme,
                                    modifier = Modifier.fillMaxSize(),
                                    landscape = true,
                                    highlighted = pages.currentPage == page,
                                )
                            }
                        }
                    }
                    Column(
                        Modifier.weight(0.46f).fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        layoutTabs(Modifier.fillMaxWidth())
                        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
                            options?.invoke(layouts[pages.currentPage])
                        }
                        actionButtons(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp))
                    }
                }
            }
        } else {
            // A host that bounds the height cannot scroll this for us; one that
            // leaves it unbounded already scrolls.
            val ownScroll = if (maxHeight != androidx.compose.ui.unit.Dp.Infinity) {
                Modifier.verticalScroll(rememberScrollState())
            } else {
                Modifier
            }
            Column(Modifier.fillMaxWidth().then(ownScroll), horizontalAlignment = Alignment.CenterHorizontally) {
                if (showTitle) {
                    Text(
                        stringResource(Res.string.now_playing_layout),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(top = 18.dp, bottom = 12.dp),
                    )
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val widthBasedHeight = (maxWidth * 0.90f).coerceIn(200.dp, 370.dp)
                    val cardHeight = if (viewportHeight != null) {
                        minOf(widthBasedHeight, (viewportHeight * 0.48f).coerceAtLeast(180.dp))
                    } else {
                        widthBasedHeight
                    }
                    val cardWidth = (cardHeight * PORTRAIT_PREVIEW_RATIO).coerceAtMost((maxWidth - 24.dp).coerceAtLeast(120.dp))
                    HorizontalPager(
                        state = pages,
                        pageSize = PageSize.Fixed(cardWidth),
                        contentPadding = PaddingValues(horizontal = ((maxWidth - cardWidth) / 2).coerceAtLeast(0.dp)),
                        pageSpacing = 12.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) { page ->
                        LayoutPreview(
                            layout = layouts[page],
                            artwork = artwork,
                            hideVolume = hideVolumeFor?.invoke(layouts[page]),
                            fullBleed = defaultArtworkFullBleed,
                            playerTheme = defaultPlayerTheme,
                            modifier = Modifier.fillMaxWidth().height(cardHeight),
                            highlighted = pages.currentPage == page,
                        )
                    }
                }
                layoutTabs(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp))
                options?.invoke(layouts[pages.currentPage])
                actionButtons(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 16.dp))
            }
        }
    }
}

/** The phone-sized screen a preview draws before scaling it into its card. */
private val STAGE_SHORT_SIDE = 408.dp
private val STAGE_LONG_SIDE = 776.dp
private val PORTRAIT_PREVIEW_RATIO = STAGE_SHORT_SIDE / STAGE_LONG_SIDE
private val LANDSCAPE_PREVIEW_RATIO = STAGE_LONG_SIDE / STAGE_SHORT_SIDE

@Composable
private fun LayoutPreview(
    layout: NowPlayingLayout, artwork: Any?, hideVolume: Boolean?,
    fullBleed: Boolean?, playerTheme: PlayerTheme?, modifier: Modifier,
    landscape: Boolean = false, highlighted: Boolean = false,
) {
    val savedHideVolume by PlayerSettings.hideVolumeBarFor(layout).collectAsStateWithLifecycle()
    val volumeHidden = hideVolume ?: savedHideVolume
    val shape = RoundedCornerShape(22.dp)
    val tint = MaterialTheme.colorScheme.primary
    val ink = MaterialTheme.colorScheme.onSurface
    val track = Song("layout-preview", nowPlayingLayoutLabel(layout), "", artwork as? String)
    val palette = rememberArtworkPlayerAnalysis(track.thumbnailUrl).accent ?: tint
    val line = stringResource(Res.string.lyrics_style_sample)
    Layout(
        modifier = modifier.clip(shape).background(MaterialTheme.colorScheme.surface)
            .border(
                if (highlighted) 2.dp else 1.dp,
                if (highlighted) tint else ink.copy(alpha = 0.16f),
                shape,
            ).clearAndSetSemantics {},
        content = {
            BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
                if (layout == NowPlayingLayout.DEFAULT) {
                    val position = remember { PlaybackPosition().apply { report(85_500L) } }
                    NowPlayingScreen(
                        song = track, isPlaying = false, isLoading = false, position = position,
                        durationMs = 225_000L, audioVersionSwitching = false, qualityUpgraded = false,
                        queue = listOf(track), queueIndex = 0, hasPrevious = true, hasNext = true,
                        repeatMode = 0, shuffleEnabled = false, autoplayEnabled = false,
                        signedIn = false, accountName = null, likeStatus = LikeStatus.INDIFFERENT,
                        onToggleLike = {}, onPlayPause = {}, onNext = {}, onPrevious = {},
                        onBlockedControl = {}, onSeek = {}, onSeekFraction = {},
                        onToggleShuffle = {}, onCycleRepeat = {}, onToggleAutoplay = {},
                        onJumpTo = {}, onRemoveFromQueue = {}, onMoveInQueue = { _, _ -> },
                        onClearQueue = {}, onOpenMenu = {}, onOpenAlbum = {}, onOpenArtist = { _, _ -> },
                        onOpenPlaybackSource = {}, onListenTogether = {},
                        lyrics = remember(line) { listOf(LyricLine(0L, line)) },
                        lyricsSource = null, lyricsProviderStates = emptyMap(), onSelectLyricsProvider = {},
                        lyricsUnavailable = false, lyricsOffsetOpen = false, onDismissLyricsOffset = {},
                        windowWidth = maxWidth, windowHeight = maxHeight, layoutPreview = true,
                        previewHideVolume = volumeHidden,
                        previewFullBleedArtwork = fullBleed,
                        previewPlayerTheme = playerTheme,
                    )
                } else androidx.compose.runtime.CompositionLocalProvider(LocalPlayerAccent provides palette) {
                    AlternateNowPlaying(
                        layout = layout, song = track, previousSong = null, nextSong = null,
                        artwork = artwork, durationMs = 225_000L, isPlaying = false, isLoading = false,
                        liked = false, previousEnabled = true, nextEnabled = true, canSeek = false,
                        shown = { 0.38f }, onScrub = {}, onScrubFinished = {}, onScrubCanceled = {},
                        onFavorite = {}, onPrevious = {}, onPlayPause = {}, onNext = {}, onMenu = {},
                        onOpenPicker = null, reduceAnimation = true, artworkBackdrop = palette,
                        statusScrimAlpha = 0f, pane = PlayerPane.Main, lyricsPane = {}, queuePane = {},
                        lyrics = {
                            Text(
                                line, color = palette, maxLines = if (layout == NowPlayingLayout.VINYL) 1 else 3,
                                style = if (layout == NowPlayingLayout.VINYL) MaterialTheme.typography.titleMedium
                                else MaterialTheme.typography.headlineLarge,
                            )
                        },
                        volume = if (volumeHidden) null else {
                            { VolumeRow({ 0.5f }, {}, {}) }
                        },
                        quality = {},
                        actions = { Box(Modifier.height(44.dp)) },
                        preview = true,
                        landscape = landscape,
                    )
                }
                // Keep the preview inert while leaving horizontal paging to its parent.
                Box(Modifier.matchParentSize().pointerInput(Unit) {
                    awaitPointerEventScope { while (true) awaitPointerEvent() }
                })
            }
        },
    ) { children, bounds ->
        val height = (if (landscape) STAGE_SHORT_SIDE else STAGE_LONG_SIDE).roundToPx()
        val longestWidth = (if (landscape) STAGE_LONG_SIDE else STAGE_SHORT_SIDE).roundToPx()
        val width = minOf(longestWidth, (height * bounds.maxWidth.toFloat() / bounds.maxHeight).toInt())
            .coerceAtLeast(1)
        val stage = children.single().measure(Constraints.fixed(width, height))
        val factor = minOf(bounds.maxWidth.toFloat() / width, bounds.maxHeight.toFloat() / height)
        layout(bounds.maxWidth, bounds.maxHeight) {
            stage.placeRelativeWithLayer(((bounds.maxWidth - width * factor) / 2f).toInt(), 0) {
                scaleX = factor
                scaleY = factor
                transformOrigin = TransformOrigin(0f, 0f)
            }
        }
    }
}
