/*
 * Vinyl (black) and Poster skin concepts inspired by Mochy Music by @realidkroo
 * (https://github.com/realidkroo/Mochy-Music, GPL-3.0).
 * Licensed under the GNU General Public License v3.0 (see LICENSE and NOTICE).
 */
package com.argon.luvionxt.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import kotlin.math.roundToInt
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.width
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.geometry.Rect
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.focusable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.onConsumedWindowInsetsChanged
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.math.atan2
import kotlin.math.PI
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.crossfade
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.model.artworkAt
import com.argon.luvionxt.data.settings.NowPlayingLayout
import com.argon.luvionxt.sharedui.resources.*
import com.argon.luvionxt.ui.components.menuAnchor
import com.argon.luvionxt.ui.haptics.Haptic
import com.argon.luvionxt.ui.haptics.rememberHaptics
import com.argon.luvionxt.ui.theme.stableStatusBarInsets
import com.argon.luvionxt.ui.theme.rememberArtworkPlayerAnalysis
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.min

@Composable
internal fun Modifier.openLayoutOnHold(
    action: (() -> Unit)?,
    maxStartY: () -> Float = { Float.POSITIVE_INFINITY },
): Modifier {
    if (action == null) return this
    val current by rememberUpdatedState(action)
    val latestMaxStartY by rememberUpdatedState(maxStartY)
    val label = stringResource(Res.string.now_playing_layout)
    return semantics {
        onLongClick(label) { current(); true }
    }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            if (down.position.y > latestMaxStartY()) return@awaitEachGesture
            val held = awaitLongPressOrCancellation(down.id)
            if (held != null) {
                held.consume()
                current()
            }
        }
    }
}

internal val LocalPosterTitleTarget = compositionLocalOf<(() -> LayoutCoordinates?)?> { null }

// Remember the last measured portrait vinyl clearance per stage size so maximizing from
// the mini player starts at the exact final radius on Frame 1 with zero mid-open texture redraw.
private val lastVinylMaxDiscBottom = object : LinkedHashMap<Long, Float>(4, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Float>?): Boolean = size > 4
}

private val alternatePlayerHandleHeight = 44.dp

@Composable
internal fun AlternateNowPlaying(
    layout: NowPlayingLayout,
    song: Song,
    previousSong: Song?,
    nextSong: Song?,
    durationMs: Long,
    artwork: Any?,
    artworkUrl: String? = artwork as? String,
    isPlaying: Boolean,
    isLoading: Boolean,
    liked: Boolean,
    previousEnabled: Boolean,
    nextEnabled: Boolean,
    canSeek: Boolean,
    shown: () -> Float,
    onScrub: (Float) -> Unit,
    onScrubFinished: () -> Unit,
    onScrubCanceled: () -> Unit,
    onFavorite: () -> Unit,
    onPrevious: () -> Unit,
    onSwipePrevious: () -> Unit = onPrevious,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onMenu: () -> Unit,
    onOpenPicker: (() -> Unit)?,
    reduceAnimation: Boolean,
    artworkBackdrop: Color,
    recordPalette: Color = artworkBackdrop,
    statusScrimAlpha: Float,
    pane: PlayerPane,
    lyricsPane: @Composable (Boolean) -> Unit,
    queuePane: @Composable (Boolean) -> Unit,
    lyrics: @Composable () -> Unit,
    volume: (@Composable () -> Unit)?,
    quality: @Composable () -> Unit,
    actions: @Composable (compactToFit: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    preview: Boolean = false,
    deckVisible: Boolean = true,
    deckReveal: Animatable<Float, AnimationVector1D>? = null,
    controlsLocked: Boolean = false,
    onBlockedControl: () -> Unit = {},
    panelGestures: Modifier = Modifier,
    onArtworkBand: (Rect) -> Unit = {},
    queuePreview: (() -> Float)? = null,
    onDismissPane: () -> Unit = {},
    playbackOrigin: String? = null,
    onOpenPlaybackOrigin: () -> Unit = {},
    onOpenAlbum: (String) -> Unit = {},
    onOpenArtist: (String?, String) -> Unit = { _, _ -> },
    spinRecord: Boolean = isPlaying,
    dock: PlayerDock? = null,
    landscape: Boolean = false,
    onToggleRotate: (() -> Unit)? = null,
    video: (@Composable () -> Unit)? = null,
    videoAspect: Float = 16f / 9f,
    artPx: Int = ART_PX,
) {
    AlternateNowPlayingBody(
        AlternateNowPlayingArgs(
            layout = layout,
            song = song,
            previousSong = previousSong,
            nextSong = nextSong,
            durationMs = durationMs,
            artwork = artwork,
            artworkUrl = artworkUrl,
            isPlaying = isPlaying,
            isLoading = isLoading,
            liked = liked,
            previousEnabled = previousEnabled,
            nextEnabled = nextEnabled,
            canSeek = canSeek,
            shown = shown,
            onScrub = onScrub,
            onScrubFinished = onScrubFinished,
            onScrubCanceled = onScrubCanceled,
            onFavorite = onFavorite,
            onPrevious = onPrevious,
            onSwipePrevious = onSwipePrevious,
            onPlayPause = onPlayPause,
            onNext = onNext,
            onMenu = onMenu,
            onOpenPicker = onOpenPicker,
            reduceAnimation = reduceAnimation,
            artworkBackdrop = artworkBackdrop,
            recordPalette = recordPalette,
            statusScrimAlpha = statusScrimAlpha,
            pane = pane,
            lyricsPane = lyricsPane,
            queuePane = queuePane,
            lyrics = lyrics,
            volume = volume,
            quality = quality,
            actions = actions,
            modifier = modifier,
            preview = preview,
            deckVisible = deckVisible,
            deckReveal = deckReveal,
            controlsLocked = controlsLocked,
            onBlockedControl = onBlockedControl,
            panelGestures = panelGestures,
            onArtworkBand = onArtworkBand,
            queuePreview = queuePreview,
            onDismissPane = onDismissPane,
            playbackOrigin = playbackOrigin,
            onOpenPlaybackOrigin = onOpenPlaybackOrigin,
            onOpenAlbum = onOpenAlbum,
            onOpenArtist = onOpenArtist,
            spinRecord = spinRecord,
            dock = dock,
            landscape = landscape,
            onToggleRotate = onToggleRotate,
            video = video,
            videoAspect = videoAspect,
            artPx = artPx,
        ),
    )
}

private class AlternateNowPlayingArgs(
    val layout: NowPlayingLayout,
    val song: Song,
    val previousSong: Song?,
    val nextSong: Song?,
    val durationMs: Long,
    val artwork: Any?,
    val artworkUrl: String?,
    val isPlaying: Boolean,
    val isLoading: Boolean,
    val liked: Boolean,
    val previousEnabled: Boolean,
    val nextEnabled: Boolean,
    val canSeek: Boolean,
    val shown: () -> Float,
    val onScrub: (Float) -> Unit,
    val onScrubFinished: () -> Unit,
    val onScrubCanceled: () -> Unit,
    val onFavorite: () -> Unit,
    val onPrevious: () -> Unit,
    val onSwipePrevious: () -> Unit,
    val onPlayPause: () -> Unit,
    val onNext: () -> Unit,
    val onMenu: () -> Unit,
    val onOpenPicker: (() -> Unit)?,
    val reduceAnimation: Boolean,
    val artworkBackdrop: Color,
    val recordPalette: Color,
    val statusScrimAlpha: Float,
    val pane: PlayerPane,
    val lyricsPane: @Composable (Boolean) -> Unit,
    val queuePane: @Composable (Boolean) -> Unit,
    val lyrics: @Composable () -> Unit,
    val volume: (@Composable () -> Unit)?,
    val quality: @Composable () -> Unit,
    val actions: @Composable (compactToFit: Boolean) -> Unit,
    val modifier: Modifier,
    val preview: Boolean,
    val deckVisible: Boolean,
    val deckReveal: Animatable<Float, AnimationVector1D>?,
    val controlsLocked: Boolean,
    val onBlockedControl: () -> Unit,
    val panelGestures: Modifier,
    val onArtworkBand: (Rect) -> Unit,
    val queuePreview: (() -> Float)?,
    val onDismissPane: () -> Unit,
    val playbackOrigin: String?,
    val onOpenPlaybackOrigin: () -> Unit,
    val onOpenAlbum: (String) -> Unit,
    val onOpenArtist: (String?, String) -> Unit,
    val spinRecord: Boolean,
    val dock: PlayerDock?,
    val landscape: Boolean,
    val onToggleRotate: (() -> Unit)?,
    val video: (@Composable () -> Unit)?,
    val videoAspect: Float,
    val artPx: Int,
)

@Composable
private fun AlternateNowPlayingBody(args: AlternateNowPlayingArgs): Unit = with(args) {
    val vinyl = layout == NowPlayingLayout.VINYL
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val platformContext = coil3.compose.LocalPlatformContext.current
    val topHold = Modifier.openLayoutOnHold(onOpenPicker)
    val artHold = Modifier.openLayoutOnHold(onOpenPicker)
    val accent = LocalPlayerAccent.current
    val base = Color(0xFF141417)
    val swipe = rememberAlternateTrackSwipe(
        song, previousSong, nextSong, pane == PlayerPane.Main && !reduceAnimation, record = vinyl,
    )
    val prevArt = rememberRemoteArtworkUrl(previousSong)
    val nextArt = rememberRemoteArtworkUrl(nextSong)
    val prevAnalysis = rememberArtworkPlayerAnalysis(prevArt, artPx)
    val nextAnalysis = rememberArtworkPlayerAnalysis(nextArt, artPx)
    val prevColor = prevAnalysis.accent ?: Color.Unspecified
    val nextColor = nextAnalysis.accent ?: Color.Unspecified
    fun coverModel(rawUrl: String?, fallback: Any? = null): Any? {
        val sized = rawUrl?.artworkAt(artPx) ?: return fallback
        val preloaded = PreloadedCoverKeys.getIfCached(platformContext, sized, artPx)
        return playerCoverRequest(platformContext, sized, artPx)
            .apply { if (preloaded != null) placeholderMemoryCacheKey(preloaded) }
            .crossfade(false)
            .build()
    }
    val currentCoverModel = remember(platformContext, artworkUrl, artwork, artPx) {
        coverModel(artworkUrl, artwork)
    }
    val prevCoverModel = remember(platformContext, prevArt, artPx) { coverModel(prevArt) }
    val nextCoverModel = remember(platformContext, nextArt, artPx) { coverModel(nextArt) }
    // Remember recently resolved neighbor colors by track identity so committing a swipe
    // or track skip transitions straight to the incoming track's real accent on frame 0
    // instead of snapping back to the previous track's color while analysis resolves.
    val knownTrackAccents = remember { LinkedHashMap<String, Color>(8) }
    var lastCommittedTrackId by remember { mutableStateOf<String?>(null) }
    var lastCommittedAccent by remember { mutableStateOf<Color?>(null) }
    val resolvedCurrentAccent = artworkBackdrop.takeUnless { it == Color.Unspecified || it == Color.White }
    val trackJustChanged = lastCommittedTrackId != null && lastCommittedTrackId != song.swipeIdentity
    val stalePrevAccent = trackJustChanged && resolvedCurrentAccent == lastCommittedAccent
    SideEffect {
        previousSong?.swipeIdentity?.let { id ->
            prevColor.takeUnless { it == Color.Unspecified || it == Color.White }?.let { knownTrackAccents[id] = it }
        }
        nextSong?.swipeIdentity?.let { id ->
            nextColor.takeUnless { it == Color.Unspecified || it == Color.White }?.let { knownTrackAccents[id] = it }
        }
        if (knownTrackAccents.size > 8) {
            knownTrackAccents.iterator().let { if (it.hasNext()) { it.next(); it.remove() } }
        }
        if (!stalePrevAccent && resolvedCurrentAccent != null) {
            lastCommittedTrackId = song.swipeIdentity
            lastCommittedAccent = resolvedCurrentAccent
        }
    }
    val backdropTarget = when {
        stalePrevAccent -> knownTrackAccents[song.swipeIdentity] ?: resolvedCurrentAccent ?: Color(0xFF3E4147)
        else -> resolvedCurrentAccent ?: knownTrackAccents[song.swipeIdentity] ?: Color(0xFF3E4147)
    }
    val backdropAnim = remember { androidx.compose.animation.Animatable(backdropTarget) }
    LaunchedEffect(backdropTarget, song.swipeIdentity, reduceAnimation) {
        // When a swipe just committed, drawRect(toward) already blended to the incoming
        // track's color: snap directly so releasing the drag never flashes back to the old track.
        if (reduceAnimation || swipe.consumeLastTrackSwipeCommitted(song.swipeIdentity)) {
            backdropAnim.snapTo(backdropTarget)
        } else {
            backdropAnim.animateTo(backdropTarget, tween(260, easing = FastOutSlowInEasing))
        }
    }
    val smoothBackdrop by backdropAnim.asState()
    val vinylStyle by PlayerSettings.vinylAppearance.collectAsStateWithLifecycle()
    val vinylLandscapeFullDisc by PlayerSettings.vinylLandscapeFullDisc.collectAsStateWithLifecycle()
    val lessBlur by PlayerSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val foreground = com.argon.luvionxt.ui.rememberIsForeground()
    val posterVisualizerEnabled by PlayerSettings.posterVisualizer.collectAsStateWithLifecycle()
    val visualizerActive = foreground && !vinyl && !preview && posterVisualizerEnabled && pane == PlayerPane.Main && video == null
    val visualizerLevels = remember { FloatArray(24) }
    val visualizerRaw = remember { FloatArray(24) }
    val visualizerTick = remember { mutableLongStateOf(0L) }
    val captureVisualizer = visualizerActive && isPlaying && !reduceAnimation
    if (captureVisualizer) {
        DisposableEffect(Unit) {
            PlayerPlatform.host.setVisualizerActive(true)
            onDispose { PlayerPlatform.host.setVisualizerActive(false) }
        }
    }
    LaunchedEffect(visualizerActive, isPlaying, reduceAnimation) {
        if (!visualizerActive || reduceAnimation) {
            visualizerLevels.fill(0f)
            visualizerTick.longValue++
            return@LaunchedEffect
        }
        var lastNs = 0L
        val minStepNs = 14_000_000L // ~60 FPS on 60Hz (avoids 16ms/90Hz aliasing) without pegging 120Hz displays.
        while (true) {
            val now = withFrameNanos { it }
            if (lastNs != 0L && now - lastNs < minStepNs) continue
            val dt = if (lastNs == 0L) 0.016f else ((now - lastNs) / 1e9f).coerceIn(0.001f, 0.08f)
            lastNs = now
            val heard = isPlaying && PlayerPlatform.host.readVisualizerSpectrum(visualizerRaw)
            var maxLevel = 0f
            val attack = 1f - kotlin.math.exp(-dt * 28f)
            val decay = 1f - kotlin.math.exp(-dt * 11f)
            for (i in visualizerLevels.indices) {
                val target = if (heard) visualizerRaw[i] else 0f
                val cur = visualizerLevels[i]
                val next = cur + (target - cur) * if (target > cur) attack else decay
                visualizerLevels[i] = if (next < 0.003f) 0f else next
                if (visualizerLevels[i] > maxLevel) maxLevel = visualizerLevels[i]
            }
            visualizerTick.longValue = now
            if (!isPlaying && maxLevel == 0f) break
        }
    }
    var seekingArm by remember { mutableStateOf(false) }
    var tonearmSeated by remember { mutableStateOf(true) }
    // Derived booleans prevent AlternateNowPlaying from recomposing on every 16ms drag/drop frame.
    val vinylRecordLanded by remember(vinyl, reduceAnimation, swipe, song) {
        androidx.compose.runtime.derivedStateOf {
            if (!vinyl || reduceAnimation) true else swipe.isRecordLanded(song)
        }
    }
    val swipingNow by remember(swipe, song) {
        androidx.compose.runtime.derivedStateOf { abs(swipe.artworkOffset(song)) > 0.001f }
    }
    LaunchedEffect(vinyl, vinylStyle, previousSong?.swipeIdentity, nextSong?.swipeIdentity, prevColor, nextColor, prevArt, nextArt) {
        if (!vinyl) return@LaunchedEffect
        val prev = previousSong
        val next = nextSong
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            if (prev != null) {
                prebakeVinylWax(vinylStyle, prev.videoId, prevColor, prevArt != null)
            }
            if (next != null) {
                prebakeVinylWax(vinylStyle, next.videoId, nextColor, nextArt != null)
            }
        }
    }
    val artworkStride = if (vinyl) 1.64f else 1f
    val gesture = if (preview) Modifier else Modifier.alternateTrackGesture(
        swipe, previousSong, nextSong, artworkStride, reduceAnimation, onSwipePrevious, onNext,
        controlsLocked, onBlockedControl,
    )
    val textOpacity: () -> Float = {
        (1f - abs(swipe.artworkOffset(song)) * 3.5f).coerceIn(0f, 1f)
    }
    val tracks = remember(song, previousSong, nextSong) {
        listOfNotNull(previousSong?.let { -1 to it }, 0 to song, nextSong?.let { 1 to it })
    }
    var dockRoot by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var posterCurveHeight by remember { mutableStateOf<Dp?>(null) }
    var posterSeekFooter by remember { mutableStateOf(POSTER_SEEK_FOOTER) }
    var dockRestOrigin by remember { mutableStateOf<Offset?>(null) }
    var artworkSource by remember(pane) { mutableStateOf<LayoutCoordinates?>(null) }
    var artworkAngle by remember(pane) { mutableStateOf<(() -> Float)?>(null) }
    val reportArtwork: (LayoutCoordinates) -> Unit = {
        if (dock != null && it.isAttached && it.size.width > 0 && it.size.height > 0) {
            artworkSource = it
        }
    }
    if (dock != null && dockRestOrigin != null && artworkSource?.isAttached == true) {
        SideEffect { if (!dock.attached) dock.attached = true }
    }
    // Share only the final sub-pixel frames with the actual cover once the flying cover is locked.
    fun liveCoverAlpha(): Float {
        if (dock == null || !dock.hasMiniArt() || artworkSource?.isAttached != true) return 1f
        return ((dock.openFraction() - 0.96f) / 0.04f).coerceIn(0f, 1f)
    }
    Box(modifier.fillMaxSize().onGloballyPositioned { coordinates ->
        val offset = dock?.offset()?.toInt()?.toFloat() ?: return@onGloballyPositioned
        val origin = coordinates.localToScreen(Offset.Zero)
        if (origin.isSpecified) {
            dockRoot = coordinates
            dockRestOrigin = origin - Offset(0f, offset)
        }
    }) {
        Box(Modifier.fillMaxSize().graphicsLayer {
            val fraction = dock?.openFraction() ?: 1f
            alpha = ((fraction - 0.18f) / 0.82f).coerceIn(0f, 1f)
        }.drawWithCache {
            fun colors(tone: Color): Brush {
                val tint = tone.takeUnless { it == Color.Unspecified || it == Color.White } ?: Color(0xFF3E4147)
                return if (vinyl) {
                    Brush.verticalGradient(listOf(lerp(base, tint, 0.30f), base))
                } else {
                    Brush.linearGradient(
                        0f to lerp(base, tint, 0.26f),
                        0.37f to lerp(base, tint, 0.49f),
                        1f to lerp(base, tint, 0.12f),
                    )
                }
            }
            val currentTone = if (swipe.isSwipeCommittedPending(song.swipeIdentity)) backdropTarget else smoothBackdrop
            val current = colors(currentTone)
            val previous = colors(if (prevColor == Color.Unspecified && !prevAnalysis.unavailable) currentTone else prevColor)
            val next = colors(if (nextColor == Color.Unspecified && !nextAnalysis.unavailable) currentTone else nextColor)
            onDrawBehind {
                drawRect(current)
                val offset = swipe.artworkOffset(song)
                val toward = if (offset > 0f) previous else next
                val strength = kotlin.math.abs(offset)
                if (strength > 0.001f) drawRect(toward, alpha = strength.coerceAtMost(1f))
            }
        }) {
            if (!vinyl) {
                // Keep slot 0's ArtworkMeshBackdrop mounted and unkeyed so track changes
                // crossfade directly from the previous mesh to the new mesh without unmounting.
                val currentMesh = rememberArtworkMesh(artworkUrl, artPx = artPx)
                var hadPosterMesh by remember { mutableStateOf(false) }
                if (currentMesh != null) hadPosterMesh = true
                ArtworkMeshBackdrop(
                    currentMesh,
                    Modifier.graphicsLayer {
                        alpha = if (hadPosterMesh || currentMesh != null) {
                            0.36f * (1f - abs(swipe.artworkOffset(song))).coerceIn(0f, 1f)
                        } else 0f
                    },
                    fallback = Color.Transparent,
                    hasArtwork = isArtworkMeshLoading(artworkUrl),
                    snapImmediate = swipe.isSwipeCommittedPending(song.swipeIdentity),
                )
                if (swipingNow) {
                    for ((slot, track) in tracks) {
                        if (slot == 0) continue
                        key(track.swipeIdentity) {
                            val mesh = rememberArtworkMesh(if (slot == -1) prevArt else nextArt, artPx = artPx)
                            if (mesh != null) {
                                ArtworkMeshBackdrop(
                                    mesh,
                                    Modifier.graphicsLayer {
                                        alpha = 0.36f * (1f - abs(slot + swipe.artworkOffset(song))).coerceIn(0f, 1f)
                                    },
                                )
                            }
                        }
                    }
                }
            }
            val playerSafeInsets = WindowInsets.navigationBars
                .union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            var inheritedInsets by remember { mutableStateOf(WindowInsets(0, 0, 0, 0)) }
            Column(
                Modifier.fillMaxSize().then(
                    if (preview) Modifier else Modifier
                        .onConsumedWindowInsetsChanged { inheritedInsets = it }
                        .windowInsetsPadding(playerSafeInsets),
                ),
            ) {
                BoxWithConstraints(Modifier.fillMaxSize().then(panelGestures)) {
                    val compact = maxHeight < 465.dp
                    val transportHeight = if (compact) 144.dp else 240.dp
                    val posterTransport = !vinyl && !compact
                    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
                    val controlsHeight = if (posterTransport) maxOf(86.dp, 75.dp * fontScale) else transportHeight
                    var footerHeight by remember { mutableStateOf(0) }
                    val layoutHeight = maxHeight
                    var fullDeckHeight by remember { mutableStateOf(0) }
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val artworkLimit = with(density) { (layoutHeight - fullDeckHeight.toDp()).coerceAtLeast(1.dp) }
                    val safeTop = stableStatusBarInsets()
                    val mountTopInset = if (preview) 0 else safeTop.getTop(density)
                    val reveal = deckReveal ?: remember { Animatable(1f) }
                    val showPosterRail = posterTransport && pane == PlayerPane.Main && queuePreview == null && (deckVisible || reveal.value > 0f)
                    val paneEndInset = 18.dp
                    val heartPop = remember { Animatable(1f) }
                    var wasLiked by remember(song.swipeIdentity) { mutableStateOf(liked) }
                    LaunchedEffect(liked) {
                        if (liked && !wasLiked && !reduceAnimation) {
                            heartPop.snapTo(0.82f)
                            heartPop.animateTo(1.22f, spring(dampingRatio = 0.42f, stiffness = 700f))
                            heartPop.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 420f))
                        }
                        wasLiked = liked
                    }
                    val prevNudge = remember { Animatable(0f) }
                    val nextNudge = remember { Animatable(0f) }
                    val menu: @Composable () -> Unit = {
                        PlaybackPill(
                            Icons.Rounded.MoreHoriz, stringResource(Res.string.more), Modifier.menuAnchor(),
                            reduced = reduceAnimation, onClick = onMenu,
                        )
                    }
                    val favorite: @Composable () -> Unit = {
                        PlaybackPill(
                            icon = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            description = stringResource(if (liked) Res.string.remove_from_liked else Res.string.like),
                            reduced = reduceAnimation,
                            extraScale = heartPop.value,
                            onClick = { haptics.play(Haptic.Tap); onFavorite() },
                        )
                    }
                    val previous: @Composable () -> Unit = {
                        PlaybackPill(
                            Res.drawable.ic_player_previous, stringResource(Res.string.widget_previous), previousEnabled,
                            reduced = reduceAnimation,
                            extraOffsetX = prevNudge.value.dp,
                        ) {
                            if (!reduceAnimation) {
                                scope.launch {
                                    prevNudge.animateTo(-4.5f, spring(dampingRatio = 0.5f, stiffness = 900f))
                                    prevNudge.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = 460f))
                                }
                                swipe.expectTrack(previousSong, 1f)
                            }
                            haptics.play(Haptic.SkipPrevious)
                            onPrevious()
                        }
                    }
                    val play: @Composable () -> Unit = {
                        if (isLoading) {
                            val pw = LocalPlaybackPillWidth.current
                            val ph = (pw * 0.92f).coerceIn(38.dp, 48.dp)
                            Box(Modifier.size(pw, ph), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(21.dp), color = LocalPlayerAccent.current, strokeWidth = 2.dp)
                            }
                        } else {
                            PlaybackPill(
                                if (isPlaying) Res.drawable.ic_player_pause else Res.drawable.ic_player_play,
                                stringResource(if (isPlaying) Res.string.pause else Res.string.play),
                                true,
                                reduced = reduceAnimation,
                            ) { haptics.play(if (isPlaying) Haptic.Pause else Haptic.Resume); onPlayPause() }
                        }
                    }
                    val next: @Composable () -> Unit = {
                        PlaybackPill(
                            Res.drawable.ic_player_next, stringResource(Res.string.widget_next), nextEnabled,
                            reduced = reduceAnimation,
                            extraOffsetX = nextNudge.value.dp,
                        ) {
                            if (!reduceAnimation) {
                                scope.launch {
                                    nextNudge.animateTo(4.5f, spring(dampingRatio = 0.5f, stiffness = 900f))
                                    nextNudge.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = 460f))
                                }
                                swipe.expectTrack(nextSong, -1f)
                            }
                            haptics.play(Haptic.SkipNext)
                            onNext()
                        }
                    }
                    val rotatePill: (@Composable () -> Unit)? = if (!preview && onToggleRotate != null) {
                        {
                            PlaybackPill(
                                icon = Icons.Rounded.ScreenRotation,
                                description = stringResource(Res.string.rotate_player),
                                reduced = reduceAnimation,
                                onClick = { haptics.play(Haptic.Tap); onToggleRotate() },
                            )
                        }
                    } else null
                    var stageCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                    var creditsTitleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                    val stageSizeKey = (maxWidth.value.roundToInt().toLong() shl 32) or (maxHeight.value.roundToInt().toLong() and 0xFFFFFFFFL)
                    var vinylMaxDiscBottom by remember(stageSizeKey) { mutableStateOf(lastVinylMaxDiscBottom[stageSizeKey]) }
                    val vinylClearancePx = with(density) { 8.dp.toPx() }
                    val videoRatio = videoAspect.coerceIn(1.2f, 2.4f)
                    val videoActive = video != null

                    val stageMaxWidth = maxWidth
                    val stageMaxHeight = maxHeight
                    var posterSidewaysSeekExpand by remember { mutableStateOf(0f) }
                    CompositionLocalProvider(LocalPosterTitleTarget provides { creditsTitleCoords }) {
                        if (landscape) {
                            Row(Modifier.fillMaxSize()) {
                                val narrowLandscape = stageMaxWidth < 680.dp
                                val shortLandscape = stageMaxHeight < 420.dp
                                val controlsSpacing = if (shortLandscape) 2.dp else 4.dp
                                val leftWidth = stageMaxWidth * if (narrowLandscape) 0.45f else 0.50f
                                Box(
                                    Modifier
                                        .width(leftWidth)
                                        .fillMaxHeight()
                                        .then(if (videoActive) Modifier.clipToBounds() else Modifier)
                                        .onGloballyPositioned { if (pane == PlayerPane.Main) onArtworkBand(it.boundsInRoot()) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (videoActive) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                                .aspectRatio(videoRatio)
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(Color.Black),
                                        ) {
                                            video?.invoke()
                                        }
                                    } else if (vinyl) {
                                        val drag = onScrub.takeIf { canSeek && pane == PlayerPane.Main }
                                        
                                        val landscapeVinylTravelPx = with(density) { (stageMaxWidth * 1.06f).toPx() }
                                        Box(Modifier.fillMaxSize().then(gesture).then(artHold)) {
                                            for ((slot, track) in tracks) {
                                                val current = slot == 0
                                                if (!current && !swipingNow) continue
                                                key(track.swipeIdentity) {
                                                    val request = when (slot) {
                                                        -1 -> prevCoverModel
                                                        1 -> nextCoverModel
                                                        else -> currentCoverModel
                                                    }
                                                    val color = when (slot) {
                                                        -1 -> prevColor
                                                        1 -> nextColor
                                                        else -> recordPalette
                                                    }
                                                    VinylDisc(
                                                        request, track.swipeIdentity, vinylStyle, color,
                                                        spinRecord && tonearmSeated && vinylRecordLanded && !reduceAnimation && current,
                                                        if (current) shown else ({ 0f }),
                                                        { current && seekingArm },
                                                        Modifier.fillMaxSize().graphicsLayer {
                                                            translationX = (slot + swipe.artworkOffset(song)) * landscapeVinylTravelPx
                                                        },
                                                        albumKey = track.videoId,
                                                        labelPlacement = if (pane == PlayerPane.Main && current) ({ coordinates, angle ->
                                                            artworkAngle = angle
                                                            reportArtwork(coordinates)
                                                        }) else null,
                                                        coastOnPause = current && !reduceAnimation,
                                                        coverAlpha = { if (pane == PlayerPane.Main && current) liveCoverAlpha() else 1f },
                                                        mountTopInset = 0,
                                                        landscape = true,
                                                        wholeDisc = vinylLandscapeFullDisc,
                                                        dropElevation = if (current) {
                                                            { swipe.currentDropElevation(song) }
                                                        } else {
                                                            { swipe.neighborDropElevation(song) }
                                                        },
                                                    )
                                                }
                                            }
                                            VinylTonearm(
                                                shown, drag, onScrubFinished, onScrubCanceled, { seekingArm = it },
                                                reduceAnimation, lessBlur, { swipe.artworkOffset(song) }, Modifier.fillMaxSize(),
                                                durationMs = durationMs,
                                                trackKey = song.swipeIdentity,
                                                mountTopInset = 0,
                                                isPlaying = isPlaying,
                                                landscape = true,
                                                wholeDisc = vinylLandscapeFullDisc,
                                                recordLanded = vinylRecordLanded,
                                                onNeedleSeated = { tonearmSeated = it },
                                            )
                                        }
                                    } else {
                                        val drag = onScrub.takeIf { canSeek && pane == PlayerPane.Main }
                                        val layoutDirection = LocalLayoutDirection.current
                                        val leftBleed = if (preview) 0 else (
                                            playerSafeInsets.getLeft(density, layoutDirection) -
                                                inheritedInsets.getLeft(density, layoutDirection)
                                            ).coerceAtLeast(0)
                                        Box(Modifier.fillMaxSize().then(gesture).then(artHold)) {
                                            PosterArtworkSideways(
                                                leftBleed = leftBleed,
                                                shown = shown,
                                                modifier = Modifier.fillMaxSize().onGloballyPositioned {
                                                    if (pane == PlayerPane.Main) reportArtwork(it)
                                                },
                                                onScrub = drag,
                                                onFinish = onScrubFinished,
                                                onCancel = onScrubCanceled,
                                                durationMs = durationMs,
                                                reduced = reduceAnimation,
                                                trackKey = song.swipeIdentity,
                                                isPlaying = isPlaying,
                                                onSeekExpand = { posterSidewaysSeekExpand = it },
                                                visualizer = visualizerActive,
                                                visualizerLevels = { visualizerLevels },
                                                visualizerTick = { visualizerTick.longValue },
                                            ) {
                                                
                                                for ((slot, track) in tracks) {
                                                    if (slot != 0 && !swipingNow) continue
                                                    key(track.swipeIdentity) {
                                                        val art = when (slot) {
                                                            -1 -> prevCoverModel
                                                            1 -> nextCoverModel
                                                            else -> currentCoverModel
                                                        }
                                                        LayoutArtwork(art, Modifier.fillMaxSize().graphicsLayer {
                                                            translationX = (slot + swipe.artworkOffset(song)) * size.width
                                                            if (slot == 0 && pane == PlayerPane.Main) alpha = liveCoverAlpha()
                                                        }, trackId = if (slot == 0) song.videoId else null)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                BoxWithConstraints(
                                    Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .then(
                                            if (preview) Modifier else Modifier.windowInsetsPadding(
                                                WindowInsets.safeDrawing.union(safeTop),
                                            ),
                                        )
                                        .padding(
                                            start = if (narrowLandscape) 8.dp else 14.dp,
                                            end = if (narrowLandscape) 10.dp else 18.dp,
                                        ),
                                ) {
                                    Column(
                                        Modifier.fillMaxSize().padding(
                                            top = if (vinyl) alternatePlayerHandleHeight else 24.dp,
                                            bottom = landscapeFooterBottomPadding(maxHeight),
                                        ),
                                        verticalArrangement = Arrangement.spacedBy(controlsSpacing),
                                    ) {
                                        AnimatedContent(
                                            targetState = pane,
                                            modifier = Modifier.weight(1f).fillMaxWidth(),
                                            transitionSpec = {
                                                if (reduceAnimation) {
                                                    fadeIn(snap()) togetherWith fadeOut(snap())
                                                } else {
                                                    fadeIn(tween(150, delayMillis = 40)) togetherWith fadeOut(tween(90))
                                                }
                                            },
                                            label = "alternateLandscapePane",
                                        ) { shownPane ->
                                            val active = shownPane == pane
                                            val pillCount = if (rotatePill != null) 6 else 5
                                            when (shownPane) {
                                                PlayerPane.Main -> {
                                                    val creditsAndOrigin: @Composable () -> Unit = {
                                                        Column(
                                                            Modifier.fillMaxWidth(),
                                                            verticalArrangement = Arrangement.spacedBy(controlsSpacing),
                                                        ) {
                                                            Box(
                                                                Modifier
                                                                    .fillMaxWidth()
                                                                    .onGloballyPositioned { creditsTitleCoords = it }
                                                                    .graphicsLayer { alpha = textOpacity() },
                                                            ) {
                                                                PlayerLayoutCredits(song, onOpenAlbum, onOpenArtist)
                                                            }
                                                            if (playbackOrigin != null) {
                                                                PlaybackOriginCaption(
                                                                    playbackOrigin, onOpenPlaybackOrigin, TextAlign.Start, PaddingValues(0.dp),
                                                                )
                                                            }
                                                        }
                                                    }
                                                    val mainControls: @Composable () -> Unit = {
                                                        Column(
                                                            Modifier.fillMaxWidth(),
                                                            verticalArrangement = Arrangement.spacedBy(controlsSpacing),
                                                        ) {
                                                            AdaptivePlaybackPillRow(
                                                                buttonCount = pillCount,
                                                                modifier = Modifier.fillMaxWidth().padding(vertical = if (shortLandscape) 0.dp else 2.dp),
                                                            ) {
                                                                previous(); play(); next(); favorite(); menu(); rotatePill?.invoke()
                                                            }
                                                            if (!preview) SleeveNerdStats(song, Modifier.fillMaxWidth(), reserveSpace = false)
                                                            volume?.invoke()
                                                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                                                quality()
                                                            }
                                                        }
                                                    }
                                                    if (vinyl) {
                                                        Box(
                                                            Modifier.fillMaxSize(),
                                                            contentAlignment = Alignment.CenterStart,
                                                        ) {
                                                            Column(
                                                                Modifier
                                                                    .fillMaxWidth()
                                                                    .verticalScroll(rememberScrollState()),
                                                                verticalArrangement = Arrangement.spacedBy(controlsSpacing),
                                                            ) {
                                                                creditsAndOrigin()
                                                                Box(
                                                                    Modifier
                                                                        .fillMaxWidth()
                                                                        .graphicsLayer { alpha = textOpacity() },
                                                                    contentAlignment = Alignment.CenterStart,
                                                                ) {
                                                                    if (active) key(song.swipeIdentity) { lyrics() }
                                                                }
                                                                mainControls()
                                                            }
                                                        }
                                                    } else {
                                                        Column(
                                                            Modifier.fillMaxSize(),
                                                            verticalArrangement = Arrangement.spacedBy(controlsSpacing),
                                                        ) {
                                                            creditsAndOrigin()
                                                            Box(
                                                                Modifier
                                                                    .fillMaxWidth()
                                                                    .weight(1f)
                                                                    .clipToBounds()
                                                                    .graphicsLayer {
                                                                        alpha = textOpacity()
                                                                        val maxShift = if (narrowLandscape) 6.dp else 10.dp
                                                                        translationX = posterSidewaysSeekExpand * maxShift.toPx()
                                                                    },
                                                                contentAlignment = Alignment.CenterStart,
                                                            ) {
                                                                if (active) key(song.swipeIdentity) { lyrics() }
                                                            }
                                                            mainControls()
                                                        }
                                                    }
                                                }
                                                PlayerPane.Lyrics, PlayerPane.Queue -> Box(
                                                    Modifier.fillMaxSize().clipToBounds(),
                                                ) {
                                                    if (shownPane == PlayerPane.Lyrics) lyricsPane(active) else queuePane(active)
                                                }
                                            }
                                        }
                                        actions(true)
                                    }
                                }
                            }
                        } else {
                            val vinylMain = vinyl && pane == PlayerPane.Main && !videoActive
                            val vinylAlpha by animateFloatAsState(
                                if (vinylMain) 1f else 0f,
                                animationSpec = when {
                                    reduceAnimation -> snap()
                                    vinylMain -> tween(durationMillis = 120, delayMillis = 45)
                                    else -> tween(durationMillis = 85)
                                },
                                label = "vinylPaneAlpha",
                            )
                            val vinylSlide by animateFloatAsState(
                                if (vinylMain) 0f else 1f,
                                animationSpec = when {
                                    reduceAnimation -> snap()
                                    vinylMain -> spring(dampingRatio = 0.88f, stiffness = 460f)
                                    else -> spring(dampingRatio = 0.90f, stiffness = 520f)
                                },
                                label = "vinylPaneSlide",
                            )
                            Box(Modifier.fillMaxSize().onGloballyPositioned { stageCoords = it }) {
                                if (vinyl && (vinylMain || vinylAlpha > 0.001f)) {
                                    val drag = onScrub.takeIf { canSeek && vinylMain }
                                    val vinylMaxY: () -> Float = { vinylMaxDiscBottom ?: Float.POSITIVE_INFINITY }
                                    val vinylGesture = if (preview) Modifier else Modifier.alternateTrackGesture(
                                        swipe, previousSong, nextSong, artworkStride, reduceAnimation, onSwipePrevious, onNext,
                                        controlsLocked, onBlockedControl, maxStartY = vinylMaxY,
                                    )
                                    val vinylHold = Modifier.openLayoutOnHold(onOpenPicker, maxStartY = vinylMaxY)
                                    val vinylStageModifier = Modifier
                                        .fillMaxSize()
                                        .then(if (vinylMain) vinylGesture.then(vinylHold) else Modifier.clearAndSetSemantics {})
                                        .graphicsLayer {
                                            alpha = (vinylAlpha * (1f - (queuePreview?.invoke() ?: 0f))).coerceIn(0f, 1f)
                                            translationY = -vinylSlide * (size.height / 12f)
                                        }
                                    Box(vinylStageModifier) {
                                        
                                        for ((slot, track) in tracks) {
                                            val current = slot == 0
                                            if (!current && !swipingNow) continue
                                            key(track.swipeIdentity) {
                                                val request = when (slot) {
                                                    -1 -> prevCoverModel
                                                    1 -> nextCoverModel
                                                    else -> currentCoverModel
                                                }
                                                val color = when (slot) {
                                                    -1 -> prevColor
                                                    1 -> nextColor
                                                    else -> recordPalette
                                                }
                                                VinylDisc(
                                                    request, track.swipeIdentity, vinylStyle, color,
                                                    vinylMain && spinRecord && tonearmSeated && vinylRecordLanded && !reduceAnimation && current,
                                                    if (current) shown else ({ 0f }),
                                                    { current && seekingArm },
                                                    Modifier.fillMaxSize().graphicsLayer {
                                                        translationX = (slot + swipe.artworkOffset(song)) * size.width * artworkStride
                                                    },
                                                    albumKey = track.videoId,
                                                    labelPlacement = if (vinylMain && current) ({ coordinates, angle ->
                                                        artworkAngle = angle
                                                        reportArtwork(coordinates)
                                                    }) else null,
                                                    coastOnPause = vinylMain && current && !reduceAnimation,
                                                    coverAlpha = { if (vinylMain && current) liveCoverAlpha() else 1f },
                                                    mountTopInset = mountTopInset,
                                                    maxDiscBottom = vinylMaxDiscBottom,
                                                    wholeDisc = false,
                                                    dropElevation = if (current) {
                                                        { swipe.currentDropElevation(song) }
                                                    } else {
                                                        { swipe.neighborDropElevation(song) }
                                                    },
                                                )
                                            }
                                        }
                                        VinylTonearm(
                                            shown, drag, onScrubFinished, onScrubCanceled, { seekingArm = it },
                                            reduceAnimation, lessBlur, { swipe.artworkOffset(song) }, Modifier.fillMaxSize(),
                                            durationMs = durationMs,
                                            trackKey = song.swipeIdentity,
                                            mountTopInset = mountTopInset,
                                            maxDiscBottom = vinylMaxDiscBottom,
                                            wholeDisc = false,
                                            isPlaying = isPlaying,
                                            recordLanded = vinylRecordLanded,
                                            onNeedleSeated = { tonearmSeated = it },
                                        )
                                        if (statusScrimAlpha > 0f) {
                                            Box(
                                                Modifier.fillMaxWidth().height(80.dp).background(
                                                    Brush.verticalGradient(
                                                        listOf(Color.Black.copy(alpha = statusScrimAlpha), Color.Transparent),
                                                    ),
                                                ),
                                            )
                                        }
                                    }
                                }
                                Column(Modifier.fillMaxSize()) {
                                    AnimatedContent(
                                        targetState = pane,
                                        modifier = Modifier.fillMaxWidth().weight(1f)
                                            .then(if (vinyl) Modifier else Modifier.clipToBounds())
                                            .onGloballyPositioned { if (pane == PlayerPane.Main) onArtworkBand(it.boundsInRoot()) },
                                        transitionSpec = {
                                            if (reduceAnimation) {
                                                fadeIn(snap()) togetherWith fadeOut(snap())
                                            } else {
                                                val forward = targetState != PlayerPane.Main
                                                val enter = slideInVertically(spring(dampingRatio = 0.88f, stiffness = 460f)) {
                                                    if (forward) min(it / 4, 132) else -it / 12
                                                } + fadeIn(tween(durationMillis = 120, delayMillis = 45))
                                                val exit = slideOutVertically(spring(dampingRatio = 0.90f, stiffness = 520f)) {
                                                    if (forward) -it / 12 else min(it / 4, 132)
                                                } + fadeOut(tween(durationMillis = 85))
                                                enter togetherWith exit
                                            }
                                        },
                                        label = "alternatePlayerPane",
                                    ) { shownPane ->
                                        val active = shownPane == pane
                                        val paneModifier = if (active) Modifier else {
                                            Modifier.clearAndSetSemantics {}.pointerInput(Unit) {
                                                awaitPointerEventScope {
                                                    while (true) {
                                                        awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                                                    }
                                                }
                                            }
                                        }
                                        Box(Modifier.fillMaxSize().then(paneModifier)) {
                                            when (shownPane) {
                                                PlayerPane.Main -> {
                                                    if (vinyl && !videoActive) {
                                                        Spacer(Modifier.fillMaxSize())
                                                    } else if (vinyl && videoActive) {
                                                        Box(
                                                            Modifier
                                                                .fillMaxSize()
                                                                .windowInsetsPadding(stableStatusBarInsets())
                                                                .padding(start = 16.dp, end = 16.dp, top = 46.dp, bottom = 12.dp)
                                                                .graphicsLayer { alpha = 1f - (queuePreview?.invoke() ?: 0f) },
                                                            contentAlignment = Alignment.Center,
                                                        ) {
                                                            Box(
                                                                Modifier
                                                                    .fillMaxWidth()
                                                                    .aspectRatio(videoRatio)
                                                                    .clip(RoundedCornerShape(16.dp))
                                                                    .background(Color.Black),
                                                            ) {
                                                                video?.invoke()
                                                            }
                                                        }
                                                    } else {
                                                        val drag = onScrub.takeIf { canSeek && active }
                                                        var posterSeekExpand by remember { mutableStateOf(0f) }
                                                        val artModifier = Modifier.fillMaxSize().then(gesture).then(artHold)
                                                            .graphicsLayer { alpha = 1f - (queuePreview?.invoke() ?: 0f) }
                                                        Box(artModifier) {
                                                            BoxWithConstraints(Modifier.fillMaxSize()) {
                                                                val stageHeight = minOf(maxHeight, artworkLimit)
                                                                val previousHeight = stageHeight * if (compact) 0.59f else 0.57f
                                                                val curveHeight = (previousHeight - POSTER_SEEK_FOOTER).coerceAtLeast(1.dp)
                                                                val lyricsRoom = minOf(stageHeight * 0.50f, maxOf(112.dp * fontScale, stageHeight * 0.30f))
                                                                val coverHeight = (minOf(
                                                                    stageHeight - lyricsRoom,
                                                                    maxWidth * 1.22f + POSTER_SEEK_FOOTER,
                                                                ) - POSTER_SEEK_FOOTER).coerceAtLeast(1.dp)
                                                                // The rim is lowest at the left. Reserve its gap, the seek
                                                                // touch radius or timestamp height, and a little text clearance.
                                                                val seekFooter = (9.dp + maxOf(23.dp, 16.dp * fontScale) + 4.dp -
                                                                    coverHeight * 0.05f).coerceAtLeast(8.dp)
                                                                if (active) SideEffect {
                                                                    posterCurveHeight = curveHeight
                                                                    posterSeekFooter = seekFooter
                                                                }
                                                                Column(Modifier.fillMaxWidth().height(stageHeight)) {
                                                                    if (videoActive) {
                                                                        Box(
                                                                            Modifier
                                                                                .fillMaxWidth()
                                                                                .windowInsetsPadding(stableStatusBarInsets())
                                                                                .padding(start = 16.dp, end = 16.dp, top = 46.dp, bottom = 10.dp),
                                                                            contentAlignment = Alignment.Center,
                                                                        ) {
                                                                            Box(
                                                                                Modifier
                                                                                    .fillMaxWidth()
                                                                                    .aspectRatio(videoRatio)
                                                                                    .clip(RoundedCornerShape(16.dp))
                                                                                    .background(Color.Black),
                                                                            ) {
                                                                                video?.invoke()
                                                                            }
                                                                        }
                                                                    } else {
                                                                        PosterArtwork(
                                                                            null, shown, Modifier.fillMaxWidth().height(coverHeight + seekFooter)
                                                                                .onGloballyPositioned { if (active) reportArtwork(it) }, drag,
                                                                            onScrubFinished, onScrubCanceled, durationMs, reduceAnimation,
                                                                            curveHeight = curveHeight,
                                                                            seekFooter = seekFooter,
                                                                            onSeekExpand = { posterSeekExpand = it },
                                                                            trackKey = song.swipeIdentity,
                                                                            isPlaying = isPlaying,
                                                                            visualizer = visualizerActive,
                                                                            visualizerLevels = { visualizerLevels },
                                                                            visualizerTick = { visualizerTick.longValue },
                                                                        ) {
                                                                            
                                                                            for ((slot, track) in tracks) {
                                                                                if (slot != 0 && !swipingNow) continue
                                                                                key(track.swipeIdentity) {
                                                                                    val art = when (slot) {
                                                                                        -1 -> prevCoverModel
                                                                                        1 -> nextCoverModel
                                                                                        else -> currentCoverModel
                                                                                    }
                                                                                    LayoutArtwork(art, Modifier.fillMaxSize().graphicsLayer {
                                                                                        translationX = (slot + swipe.artworkOffset(song)) * size.width
                                                                                        if (slot == 0 && active) alpha = liveCoverAlpha()
                                                                                    }, trackId = if (slot == 0) song.videoId else null)
                                                                                }
                                                                            }
                                                                        }
                                                                    }
                                                                    Box(
                                                                        Modifier.fillMaxWidth().weight(1f)
                                                                            .padding(start = 20.dp, end = if (compact) 20.dp else 72.dp)
                                                                            .graphicsLayer {
                                                                                alpha = textOpacity()
                                                                                translationY = posterSeekExpand * 14.dp.toPx()
                                                                            },
                                                                    ) { if (active) key(song.swipeIdentity) { lyrics() } }
                                                                }
                                                            }
                                                        }
                                                        if (statusScrimAlpha > 0f && !videoActive) {
                                                            Box(
                                                                Modifier.fillMaxWidth().height(80.dp).background(
                                                                    Brush.verticalGradient(
                                                                        listOf(Color.Black.copy(alpha = statusScrimAlpha), Color.Transparent),
                                                                    ),
                                                                ),
                                                            )
                                                        }
                                                    }
                                                }
                                                PlayerPane.Lyrics, PlayerPane.Queue -> Box(
                                                    Modifier.fillMaxSize().clipToBounds()
                                                        .windowInsetsPadding(stableStatusBarInsets())
                                                        .padding(start = 18.dp, top = 48.dp, end = paneEndInset),
                                                ) {
                                                    if (shownPane == PlayerPane.Lyrics) lyricsPane(active) else queuePane(active)
                                                }
                                            }
                                            if (queuePreview != null && shownPane == PlayerPane.Main) {
                                                Box(Modifier.fillMaxSize().windowInsetsPadding(stableStatusBarInsets())
                                                    .padding(start = 18.dp, end = paneEndInset, top = 48.dp)
                                                    .graphicsLayer {
                                                        alpha = ((queuePreview() - 0.45f) / 0.55f).coerceIn(0f, 1f)
                                                        translationY = (1f - queuePreview()) * 26.dp.toPx()
                                                    }
                                                    .clearAndSetSemantics {},
                                                ) { queuePane(false) }
                                            }
                                        }
                                    }
                                    SlidingPlayerDeck(
                                        visible = deckVisible,
                                        reveal = reveal,
                                        reduced = reduceAnimation,
                                        blockBehindTouches = !(vinylMain && queuePreview == null),
                                        modifier = Modifier.clipToBounds(),
                                    ) {
                                        val inlinePaneControls = !compact && pane != PlayerPane.Main
                                        Column(Modifier.fillMaxWidth().onSizeChanged { fullDeckHeight = it.height }) {
                                            if (inlinePaneControls) {
                                                Column(
                                                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 4.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Box(
                                                        Modifier
                                                            .fillMaxWidth()
                                                            .onGloballyPositioned { creditsTitleCoords = it },
                                                    ) {
                                                        PlayerLayoutCredits(song, onOpenAlbum, onOpenArtist)
                                                    }
                                                    Row(
                                                        Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        previous(); play(); next(); favorite(); menu()
                                                    }
                                                }
                                            } else {
                                                Row(
                                                    Modifier.fillMaxWidth().height(controlsHeight).padding(start = 20.dp, end = 14.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    Column(
                                                        Modifier
                                                            .weight(1f)
                                                            .align(Alignment.Bottom)
                                                            .padding(bottom = 10.dp)
                                                            .onGloballyPositioned { coords ->
                                                                val root = stageCoords
                                                                if (vinyl && root != null && root.isAttached && coords.isAttached) {
                                                                    val topY = root.localPositionOf(coords, Offset.Zero).y
                                                                    val measured = (topY - vinylClearancePx).coerceAtLeast(1f)
                                                                    val prev = vinylMaxDiscBottom
                                                                    if (prev == null || abs(measured - prev) > 1.5f) {
                                                                        vinylMaxDiscBottom = measured
                                                                        lastVinylMaxDiscBottom[stageSizeKey] = measured
                                                                    }
                                                                }
                                                            },
                                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                                    ) {
                                                        Box(
                                                            Modifier
                                                                .fillMaxWidth()
                                                                .onGloballyPositioned { creditsTitleCoords = it }
                                                                .graphicsLayer {
                                                                    alpha = if (pane == PlayerPane.Main) textOpacity() else 1f
                                                                },
                                                        ) {
                                                            PlayerLayoutCredits(song, onOpenAlbum, onOpenArtist)
                                                        }
                                                        if (playbackOrigin != null && pane == PlayerPane.Main) {
                                                            PlaybackOriginCaption(
                                                                playbackOrigin, onOpenPlaybackOrigin, TextAlign.Start, PaddingValues(0.dp),
                                                            )
                                                        }
                                                        if (vinyl) {
                                                            // Reserve the same placement for the credits across all three panes.
                                                            Box(
                                                                Modifier.fillMaxWidth().height(32.dp).clipToBounds().graphicsLayer {
                                                                    alpha = textOpacity()
                                                                },
                                                                contentAlignment = Alignment.CenterStart,
                                                            ) {
                                                                if (pane == PlayerPane.Main) lyrics()
                                                            }
                                                        }
                                                    }
                                                    if (posterTransport) {
                                                        Spacer(Modifier.width(52.dp))
                                                    } else if (compact) {
                                                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                                            Column { menu(); favorite(); previous() }
                                                            Column(Modifier.align(Alignment.Bottom)) { rotatePill?.invoke(); play(); next() }
                                                        }
                                                    } else {
                                                        Column { menu(); favorite(); previous(); play(); next() }
                                                    }
                                                }
                                            }
                                            Column(
                                                Modifier.fillMaxWidth()
                                                    .onSizeChanged { footerHeight = it.height }
                                                    .then(
                                                        if (vinylMain && queuePreview == null) {
                                                            Modifier.pointerInput(Unit) {
                                                                awaitPointerEventScope {
                                                                    while (true) awaitPointerEvent()
                                                                }
                                                            }
                                                        } else {
                                                            Modifier
                                                        },
                                                    )
                                                    .padding(horizontal = 20.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                            ) {
                                                if (!preview) SleeveNerdStats(song, Modifier.fillMaxWidth(), reserveSpace = true)
                                                volume?.invoke()
                                                quality()
                                                actions(false)
                                                Spacer(Modifier.height(6.dp))
                                            }
                                        }
                                    }
                                }
                                if (showPosterRail) {
                                    Column(Modifier.align(Alignment.BottomEnd).padding(end = 14.dp)
                                        .offset { IntOffset(0, -footerHeight) }
                                        .graphicsLayer {
                                            alpha = reveal.value
                                            translationY = (1f - reveal.value) * footerHeight
                                        }) {
                                        rotatePill?.invoke(); menu(); favorite(); previous(); play(); next()
                                    }
                                } else if (vinyl && !compact && rotatePill != null && pane == PlayerPane.Main && queuePreview == null && (deckVisible || reveal.value > 0f)) {
                                    Box(
                                        Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(end = 14.dp)
                                            .offset { IntOffset(0, -(footerHeight + controlsHeight.roundToPx())) }
                                            .graphicsLayer {
                                                alpha = reveal.value
                                                translationY = (1f - reveal.value) * footerHeight
                                            },
                                    ) {
                                        rotatePill()
                                    }
                                }
                            }
                        }
                    }
                }
            }
            val handlePanel by animateFloatAsState(
                if (pane == PlayerPane.Main) 0f else 1f,
                animationSpec = if (reduceAnimation) snap() else tween(280),
                label = "alternateHandlePosition",
            )
            Box(
                Modifier
                    .then(if (landscape) Modifier.align(Alignment.TopCenter).width(96.dp) else Modifier.fillMaxWidth())
                    .then(if (preview) Modifier else Modifier.windowInsetsPadding(WindowInsets.statusBars))
                    .height(alternatePlayerHandleHeight).then(topHold),
            ) {
                val handleShape = RoundedCornerShape(100)
                Box(Modifier.align(Alignment.TopCenter)
                    .offset { IntOffset(0, playerHandleTop(handlePanel).roundToPx()) }
                    .size(32.dp, 3.5.dp)
                    .background(Color.White.copy(alpha = 0.26f), handleShape))
                if (!landscape && pane == PlayerPane.Lyrics) {
                    LayoutArtwork(currentCoverModel, Modifier.align(Alignment.CenterStart).padding(start = 18.dp)
                        .size(36.dp).onGloballyPositioned(reportArtwork).clip(RoundedCornerShape(7.dp))
                        .clickable(onClick = onDismissPane).graphicsLayer { alpha = liveCoverAlpha() },
                        trackId = song.videoId)
                }
            }
        }
    }
        if (dock != null && artworkSource != null && dockRoot != null && dockRestOrigin != null) {
            val circular = vinyl && pane == PlayerPane.Main
            val curved = !vinyl && pane == PlayerPane.Main
            val roll = remember(pane) { DockCoverRotation() }
            LayoutArtwork(currentCoverModel, Modifier
                .clearAndSetSemantics {}
                .layout { measurable, constraints ->
                    val root = dockRoot
                    val source = artworkSource
                    val atRest = dockRestOrigin
                    val offset = dock.offset()?.toInt()?.toFloat()
                    val fraction = dock.openFraction()
                    val frame = if (root != null && source != null && root.isAttached && source.isAttached &&
                        atRest != null && offset != null && fraction < 1f
                    ) {
                        val sourceInRoot = root.localPositionOf(source, Offset.Zero)
                        val origin = atRest + sourceInRoot
                        val size = Size(source.size.width.toFloat(), source.size.height.toFloat())
                        dock.artworkInFlight(Rect(origin, size))
                    } else null
                    if (frame == null || atRest == null || offset == null) {
                        val invisible = measurable.measure(Constraints.fixed(0, 0))
                        layout(0, 0) { invisible.place(0, 0) }
                    } else {
                        // The layout's coordinates may still describe the preceding placement.
                        val at = frame.topLeft - atRest - Offset(0f, offset)
                        val work = measurable.measure(Constraints.fixed(
                            frame.width.roundToInt().coerceAtLeast(1), frame.height.roundToInt().coerceAtLeast(1),
                        ))
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            work.place(at.x.roundToInt(), at.y.roundToInt())
                        }
                    }
                }
                .graphicsLayer {
                    val fraction = dock.openFraction()
                    if (circular) rotationZ = roll.angle(artworkAngle?.invoke() ?: 0f, fraction)
                    val round = when {
                        circular -> size.minDimension.toDp() / 2
                        curved -> 0.dp
                        else -> 7.dp
                    }
                    shape = RoundedCornerShape(androidx.compose.ui.unit.lerp(dock.miniArtCorner(), round, fraction))
                    clip = true
                    alpha = 1f - liveCoverAlpha()
                }.then(if (!curved) Modifier else Modifier.drawWithCache {
                    val curveFraction = (dock.openFraction() / 0.85f).coerceIn(0f, 1f)
                    val mask = Path().apply {
                        if (landscape) {
                            addPosterSidewaysMask(size, 42.dp.toPx() * curveFraction)
                        } else {
                            addPosterMask(size, posterSeekFooter.toPx() * curveFraction, curveFraction, posterCurveHeight?.toPx())
                        }
                    }
                    onDrawWithContent { clipPath(mask) { this@onDrawWithContent.drawContent() } }
                }), placeholder = dock.miniPainterFor(song.videoId), trackId = song.videoId)
        }
}

// Keep the turn continuous if the record crosses zero degrees while docking.
private class DockCoverRotation {
    private var previous = Float.NaN
    private var unwrapped = 0f

    fun angle(current: Float, fraction: Float): Float {
        fun shortest(delta: Float) = (delta + 180f).mod(360f) - 180f
        unwrapped = if (previous.isNaN()) shortest(current) else unwrapped + shortest(current - previous)
        previous = if (fraction in 0.001f..0.999f) current else Float.NaN
        return unwrapped * fraction
    }
}

@Composable
private fun PlayerLayoutCredits(
    song: Song,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String?, String) -> Unit,
) {
    Column {
        MarqueeText(
            text = song.title.orEmpty(),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = LocalPlayerAccent.current,
            enabled = true,
            modifier = Modifier.opensPage(song.albumId, onOpenAlbum),
        )
        ArtistCreditsMarquee(
            text = song.artist,
            credits = remember(song.artist, song.artists, song.artistId) {
                artistCredits(song.artist, song.artists, song.artistId)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = LocalPlayerAccent.current.copy(alpha = 0.74f),
            enabled = true,
            onOpenArtist = onOpenArtist,
        )
    }
}

private val LocalPlaybackPillWidth = compositionLocalOf { 52.dp }

@Composable
private fun AdaptivePlaybackPillRow(
    buttonCount: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier) {
        val count = buttonCount.coerceAtLeast(1)
        val gap = if (maxWidth < 290.dp) 2.dp else 4.dp
        val pillWidth = ((maxWidth - gap * (count - 1)) / count).coerceIn(36.dp, 52.dp)
        CompositionLocalProvider(LocalPlaybackPillWidth provides pillWidth) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                content()
            }
        }
    }
}

@Composable
private fun PlaybackPill(
    icon: ImageVector,
    description: String,
    modifier: Modifier = Modifier,
    reduced: Boolean = false,
    extraScale: Float = 1f,
    extraOffsetX: Dp = 0.dp,
    onClick: () -> Unit,
) {
    val iconSize = if (LocalPlaybackPillWidth.current < 44.dp) 20.dp else 23.dp
    PlaybackPillFrame(onClick, true, modifier, reduced = reduced, extraScale = extraScale, extraOffsetX = extraOffsetX) {
        Icon(icon, description, tint = LocalPlayerAccent.current, modifier = Modifier.size(iconSize))
    }
}

@Composable
private fun PlaybackPill(
    icon: DrawableResource,
    description: String,
    enabled: Boolean,
    reduced: Boolean = false,
    extraScale: Float = 1f,
    extraOffsetX: Dp = 0.dp,
    onClick: () -> Unit,
) {
    val iconSize = if (LocalPlaybackPillWidth.current < 44.dp) 19.dp else 22.dp
    PlaybackPillFrame(onClick, enabled, reduced = reduced, extraScale = extraScale, extraOffsetX = extraOffsetX) {
        Icon(
            painterResource(icon), description, modifier = Modifier.size(iconSize),
            tint = LocalPlayerAccent.current.copy(alpha = if (enabled) 1f else 0.32f),
        )
    }
}

@Composable
private fun PlaybackPillFrame(
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    reduced: Boolean = false,
    extraScale: Float = 1f,
    extraOffsetX: Dp = 0.dp,
    icon: @Composable () -> Unit,
) {
    val pillW = LocalPlaybackPillWidth.current
    val pillH = (pillW * 0.92f).coerceIn(38.dp, 48.dp)
    val capsuleW = (pillW - 6.dp).coerceAtLeast(32.dp)
    val capsuleH = (pillH - 9.dp).coerceAtLeast(31.dp)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.84f else 1f,
        animationSpec = if (reduced) snap() else spring(dampingRatio = 0.54f, stiffness = 720f),
        label = "pillPressScale",
    )
    IconButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        modifier = modifier.size(pillW, pillH),
    ) {
        Box(
            Modifier
                .size(capsuleW, capsuleH)
                .graphicsLayer {
                    val s = pressScale * extraScale
                    scaleX = s
                    scaleY = s
                    translationX = extraOffsetX.toPx()
                }
                .background(LocalPlayerAccent.current.copy(alpha = 0.13f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { icon() }
    }
}

@Composable
internal fun LayoutArtwork(
    artwork: Any?,
    modifier: Modifier,
    placeholder: Painter? = null,
    trackId: String? = null,
) {
    val accent = LocalPlayerAccent.current
    val context = coil3.compose.LocalPlatformContext.current
    val dock = LocalPlayerDock.current
    val model = remember(artwork, context) {
        if (artwork is String) playerCoverRequest(context, artwork, ART_PX).build() else artwork
    }
    Box(modifier.background(Brush.linearGradient(listOf(lerp(Color(0xFF242332), accent, 0.46f), Color(0xFF292023))))) {
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                placeholder = placeholder,
                contentScale = ContentScale.Crop,
                onSuccess = { state ->
                    if (trackId != null) dock?.reportFullImage(trackId, state.painter)
                    val req = state.result.request
                    val dataUrl = req.data as? String
                    val px = req.memoryCacheKeyExtras[com.argon.luvionxt.data.model.PLAYER_ART_MEMORY_CACHE_KEY_EXTRA]?.toIntOrNull()
                    if (dataUrl != null && px != null) {
                        PreloadedCoverKeys.record(dataUrl, px, state.result.memoryCacheKey)
                    }
                },
            )
        }
    }
}

private val POSTER_SEEK_FOOTER = 38.dp
private const val POSTER_START_PEEK_MS = 3_000L
private const val POSTER_RELEASE_HOLD_MS = 1_400L

@Composable
private fun rememberPosterRimExpand(
    seeking: Boolean,
    isPlaying: Boolean,
    trackKey: String?,
    enabled: Boolean,
    reduced: Boolean,
): Float {
    val expand = remember { Animatable(0f) }
    var wasSeeking by remember { mutableStateOf(false) }
    var lastPeekTrack by remember { mutableStateOf<String?>(null) }
    var wasPlaying by remember { mutableStateOf(false) }

    LaunchedEffect(seeking, reduced) {
        if (seeking) {
            wasSeeking = true
            if (reduced) expand.snapTo(1f) else expand.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 340f))
        } else if (wasSeeking) {
            wasSeeking = false
            if (reduced) {
                expand.snapTo(0f)
            } else {
                delay(POSTER_RELEASE_HOLD_MS)
                expand.animateTo(0f, spring(dampingRatio = 0.88f, stiffness = 420f))
            }
        }
    }

    LaunchedEffect(trackKey, isPlaying, enabled, reduced) {
        if (!enabled || reduced || trackKey == null) {
            wasPlaying = isPlaying
            return@LaunchedEffect
        }
        val started = isPlaying && (!wasPlaying || trackKey != lastPeekTrack)
        wasPlaying = isPlaying
        if (started && !seeking) {
            lastPeekTrack = trackKey
            expand.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 340f))
            delay(POSTER_START_PEEK_MS)
            if (!seeking) {
                expand.animateTo(0f, spring(dampingRatio = 0.88f, stiffness = 420f))
            }
        }
    }

    return expand.value
}

/**
 * Pre-computed `(x, y, nx, ny)` anchors for every curved rim visualizer bar,
 * built once per size inside `drawWithCache` so per-frame drawing makes zero
 * native `PathMeasure` JNI calls and zero allocations.
 */
private class RimBarAnchors(val count: Int, val data: FloatArray)

private fun buildRimBarAnchors(measure: PathMeasure, count: Int, outwardSign: Float): RimBarAnchors? {
    val totalLen = measure.length
    if (totalLen <= 1f || count <= 0) return null
    val pad = totalLen * 0.03f
    val span = (totalLen - pad * 2f).coerceAtLeast(1f)
    val data = FloatArray(count * 4)
    for (i in 0 until count) {
        val dist = pad + span * (i + 0.5f) / count
        val pt = measure.getPosition(dist)
        val tan = measure.getTangent(dist)
        val base = i * 4
        data[base] = pt.x
        data[base + 1] = pt.y
        data[base + 2] = -tan.y * outwardSign
        data[base + 3] = tan.x * outwardSign
    }
    return RimBarAnchors(count, data)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCurvedRimVisualizer(
    anchors: RimBarAnchors?,
    levels: FloatArray,
    color: Color,
    expandAmount: Float,
    maxBarPx: Float,
    baseOffsetPx: Float,
    barStrokePx: Float,
) {
    if (anchors == null || levels.isEmpty()) return
    val count = minOf(anchors.count, levels.size)
    val data = anchors.data
    val push = baseOffsetPx + expandAmount * 6.dp.toPx()
    val minLen = 2.dp.toPx()
    for (i in 0 until count) {
        val level = levels[i].coerceIn(0f, 1f)
        if (level <= 0.005f) continue
        val base = i * 4
        val px = data[base]
        val py = data[base + 1]
        val nx = data[base + 2]
        val ny = data[base + 3]
        val sx = px + nx * push
        val sy = py + ny * push
        val len = minLen + level * maxBarPx
        drawLine(
            color = color.copy(alpha = (0.28f + level * 0.44f).coerceIn(0f, 0.78f)),
            start = Offset(sx, sy),
            end = Offset(sx + nx * len, sy + ny * len),
            strokeWidth = barStrokePx,
            cap = StrokeCap.Round,
        )
    }
}

private fun posterRimPoint(size: Size, fraction: Float, curveHeight: Float) =
    Offset(size.width * fraction, size.height * 0.95f - curveHeight * 0.33f * fraction * fraction)

private fun Path.addPosterMask(bounds: Size, footer: Float, fraction: Float, referenceHeight: Float? = null) {
    val size = Size(bounds.width, (bounds.height - footer).coerceAtLeast(1f))
    val curveHeight = (referenceHeight ?: size.height).coerceAtMost(size.height)
    fun y(target: Float) = bounds.height + (target - bounds.height) * fraction
    val left = y(posterRimPoint(size, 0f, curveHeight).y)
    moveTo(0f, left)
    cubicTo(size.width / 3f, left, size.width * 2f / 3f, y(size.height * 0.95f - curveHeight * 0.11f),
        size.width, y(posterRimPoint(size, 1f, curveHeight).y))
    lineTo(size.width, 0f)
    lineTo(0f, 0f)
    close()
}

private class PosterArc(size: Size, inward: Float, horizontalInset: Float, curveHeight: Float) {
    private val points = Array(49) { index ->
        val x = horizontalInset + (size.width - horizontalInset * 2f) * index / 48f
        posterRimPoint(size, x / size.width.coerceAtLeast(1f), curveHeight) - Offset(0f, inward)
    }
    private val distance = FloatArray(points.size).apply {
        for (i in 1 until this.size) this[i] = this[i - 1] + (points[i] - points[i - 1]).getDistance()
    }
    val length get() = distance.last()
    val path = Path().apply {
        moveTo(points.first().x, points.first().y)
        for (point in points.drop(1)) lineTo(point.x, point.y)
    }

    fun project(position: Offset): Pair<Float, Float> {
        var best = Float.POSITIVE_INFINITY
        var at = 0f
        for (i in 1 until points.size) {
            val delta = position - points[i - 1]
            val edge = points[i] - points[i - 1]
            val t = ((delta.x * edge.x + delta.y * edge.y) /
                (edge.x * edge.x + edge.y * edge.y).coerceAtLeast(1f)).coerceIn(0f, 1f)
            val miss = (delta - edge * t).getDistanceSquared()
            if (miss < best) {
                best = miss
                at = distance[i - 1] + (distance[i] - distance[i - 1]) * t
            }
        }
        return at / length.coerceAtLeast(1f) to best
    }
}

@Composable
internal fun PosterArtwork(
    artwork: Any?,
    shown: () -> Float,
    modifier: Modifier,
    onScrub: ((Float) -> Unit)? = null,
    onFinish: () -> Unit = {},
    onCancel: () -> Unit = {},
    durationMs: Long = 0L,
    reduced: Boolean = true,
    curveHeight: Dp? = null,
    seekFooter: Dp = POSTER_SEEK_FOOTER,
    onSeekExpand: (Float) -> Unit = {},
    trackKey: String? = null,
    isPlaying: Boolean = false,
    visualizer: Boolean = false,
    visualizerLevels: (() -> FloatArray)? = null,
    visualizerTick: (() -> Long)? = null,
    coverLayers: (@Composable () -> Unit)? = null,
) {
    val accent = LocalPlayerAccent.current
    val ink = if (accent.luminance() < 0.33f) lerp(accent, Color.White, 0.48f) else lerp(accent, Color.White, 0.25f)
    val timeColor = accent.copy(alpha = 0.65f)
    val measurer = rememberTextMeasurer()
    val timeStyle = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 11.sp)
    val endpointLabel = if (durationMs > 0L) measurer.measure(formatTime(durationMs), timeStyle) else null
    var seeking by remember { mutableStateOf(false) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val gap = with(density) { 9.dp.toPx() }
    val footer = with(density) { seekFooter.toPx() }
    val referenceHeight = with(density) { curveHeight?.toPx() }
    fun coverSize(size: Size) = Size(size.width, (size.height - footer).coerceAtLeast(1f))
    fun seekArc(size: Size): PosterArc {
        val inset = if (endpointLabel == null) size.width * 0.047f else {
            (endpointLabel.size.width + gap * 1.7f).coerceAtMost(size.width * 0.25f)
        }
        val cover = coverSize(size)
        return PosterArc(cover, -gap, inset, minOf(referenceHeight ?: cover.height, cover.height))
    }
    val expanded = rememberPosterRimExpand(
        seeking = seeking,
        isPlaying = isPlaying,
        trackKey = trackKey,
        enabled = onScrub != null && durationMs > 0L,
        reduced = reduced,
    )
    SideEffect { onSeekExpand(expanded) }
    val mask = remember(footer, referenceHeight) {
        androidx.compose.foundation.shape.GenericShape { bounds, _ -> addPosterMask(bounds, footer, 1f, referenceHeight) }
    }
    Box(modifier.clipToBounds()) {
        Box(Modifier.fillMaxSize().clip(mask)) {
            if (coverLayers == null) LayoutArtwork(artwork, Modifier.fillMaxSize()) else coverLayers()
        }
        val rimGesture = Modifier.seekArtwork(
            shown, onScrub, onFinish, onCancel,
            accepts = { size, down, tolerance, _ ->
                seekArc(size).project(down).second <= tolerance * tolerance
            },
            along = { size, down, motion ->
                val height = coverSize(size).height
                val slope = -0.66f * minOf(referenceHeight ?: height, height) * down.x / (size.width * size.width)
                abs(motion.y - slope * motion.x) < abs(motion.x) * 1.3f
            },
            fraction = { size, _, current, _ ->
                seekArc(size).project(current).first
            },
            onDragging = { seeking = it },
        )
        if (visualizer && visualizerLevels != null) {
            Box(
                Modifier.fillMaxSize().graphicsLayer {}.drawWithCache {
                    val arc = seekArc(size)
                    val measure = PathMeasure().apply { setPath(arc.path, false) }
                    val anchors = buildRimBarAnchors(measure, visualizerLevels().size, outwardSign = 1f)
                    val maxBarPx = 18.dp.toPx()
                    val baseOffsetPx = 5.dp.toPx()
                    val barStrokePx = 3.dp.toPx()
                    onDrawBehind {
                        visualizerTick?.invoke()
                        drawCurvedRimVisualizer(
                            anchors = anchors,
                            levels = visualizerLevels(),
                            color = ink,
                            expandAmount = expanded.coerceIn(0f, 1f),
                            maxBarPx = maxBarPx,
                            baseOffsetPx = baseOffsetPx,
                            barStrokePx = barStrokePx,
                        )
                    }
                },
            )
        }
        Box(Modifier.fillMaxSize().then(rimGesture)
            .artworkSeekControls(shown, durationMs, onScrub, onFinish).drawWithCache {
            val arc = seekArc(size)
            val measure = PathMeasure().apply { setPath(arc.path, false) }
            val played = Path()
            onDrawBehind {
                val amount = expanded.coerceIn(0f, 1f)
                val progress = shown().coerceIn(0f, 1f)
                val width = (2.1f + 2.6f * amount).dp.toPx()
                drawPath(arc.path, ink.copy(alpha = 0.59f), style = Stroke(width, cap = StrokeCap.Round))
                played.reset()
                if (measure.getSegment(0f, measure.length * progress, played, true)) {
                    drawPath(played, ink, style = Stroke(width, cap = StrokeCap.Round))
                }
                if (endpointLabel != null && measure.length > 0f) {
                    val elapsed = measurer.measure(formatTime((durationMs * progress).toLong()), timeStyle)
                    for ((at, label) in listOf(0f to elapsed, measure.length to endpointLabel)) {
                        val point = measure.getPosition(at)
                        val tangent = measure.getTangent(at)
                        val angle = (atan2(tangent.y, tangent.x) * 180f / PI).toFloat()
                        val x = if (at == 0f) point.x - label.size.width - gap else point.x + gap
                        val topLeft = Offset(x, point.y - label.size.height / 2f)
                        rotate(angle, pivot = point) {
                            drawText(label, color = timeColor, topLeft = topLeft)
                        }
                    }
                }
            }
        })
    }
}

private fun posterSidewaysRimPoint(size: Size, fraction: Float): Offset =
    Offset(size.width * 0.90f - size.width * 0.24f * fraction * fraction, size.height * fraction)

private fun Path.addPosterSidewaysMask(bounds: Size, gutter: Float, leftBleed: Float = 0f) {
    val cover = Size((bounds.width - gutter - leftBleed).coerceAtLeast(1f), bounds.height)
    val top = leftBleed + posterSidewaysRimPoint(cover, 0f).x
    moveTo(0f, 0f)
    lineTo(top, 0f)
    cubicTo(
        top,
        cover.height / 3f,
        top - cover.width * 0.08f,
        cover.height * 2f / 3f,
        leftBleed + posterSidewaysRimPoint(cover, 1f).x,
        cover.height,
    )
    lineTo(0f, cover.height)
    close()
}

private class PosterSidewaysArc(size: Size, outward: Float, verticalInset: Float) {
    private val points = Array(49) { index ->
        val y = (size.height - verticalInset) - (size.height - verticalInset * 2f) * index / 48f
        posterSidewaysRimPoint(size, y / size.height.coerceAtLeast(1f)) + Offset(outward, 0f)
    }
    private val distance = FloatArray(points.size).apply {
        for (i in 1 until this.size) this[i] = this[i - 1] + (points[i] - points[i - 1]).getDistance()
    }
    val length get() = distance.last()
    val path = Path().apply {
        moveTo(points.first().x, points.first().y)
        for (point in points.drop(1)) lineTo(point.x, point.y)
    }

    fun project(position: Offset): Pair<Float, Float> {
        var best = Float.POSITIVE_INFINITY
        var at = 0f
        for (i in 1 until points.size) {
            val delta = position - points[i - 1]
            val edge = points[i] - points[i - 1]
            val t = ((delta.x * edge.x + delta.y * edge.y) /
                (edge.x * edge.x + edge.y * edge.y).coerceAtLeast(1f)).coerceIn(0f, 1f)
            val miss = (delta - edge * t).getDistanceSquared()
            if (miss < best) {
                best = miss
                at = distance[i - 1] + (distance[i] - distance[i - 1]) * t
            }
        }
        return at / length.coerceAtLeast(1f) to best
    }
}

@Composable
private fun PosterArtworkSideways(
    shown: () -> Float,
    modifier: Modifier,
    leftBleed: Int,
    onScrub: ((Float) -> Unit)? = null,
    onFinish: () -> Unit = {},
    onCancel: () -> Unit = {},
    durationMs: Long = 0L,
    reduced: Boolean = true,
    trackKey: String? = null,
    isPlaying: Boolean = false,
    onSeekExpand: (Float) -> Unit = {},
    visualizer: Boolean = false,
    visualizerLevels: (() -> FloatArray)? = null,
    visualizerTick: (() -> Long)? = null,
    coverLayers: @Composable () -> Unit,
) {
    val accent = LocalPlayerAccent.current
    val ink = if (accent.luminance() < 0.33f) lerp(accent, Color.White, 0.48f) else lerp(accent, Color.White, 0.25f)
    val timeColor = accent.copy(alpha = 0.72f)
    val measurer = rememberTextMeasurer()
    val timeStyle = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 10.sp)
    val endpointLabel = if (durationMs > 0L) measurer.measure(formatTime(durationMs), timeStyle) else null
    var seeking by remember { mutableStateOf(false) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val gap = with(density) { 9.dp.toPx() }
    val gutter = with(density) { 42.dp.toPx() }
    val labelMargin = with(density) { 4.dp.toPx() }
    val labelGap = gap * 0.55f
    fun seekArc(size: Size): PosterSidewaysArc {
        val cover = Size((size.width - gutter).coerceAtLeast(1f), size.height)
        val originalInset = (endpointLabel?.let { it.size.height + gap * 2.2f } ?: (cover.height * 0.08f))
            .coerceAtLeast(18f).coerceAtMost(cover.height * 0.22f)
        val labelClearance = (endpointLabel?.size?.height ?: 0) + labelMargin + labelGap
        val inset = maxOf(originalInset, labelClearance).coerceAtMost(cover.height * 0.45f)
        return PosterSidewaysArc(cover, gap, inset)
    }
    val expanded = rememberPosterRimExpand(
        seeking = seeking,
        isPlaying = isPlaying,
        trackKey = trackKey,
        enabled = onScrub != null && durationMs > 0L,
        reduced = reduced,
    )
    SideEffect { onSeekExpand(expanded) }
    val mask = remember(gutter, leftBleed) {
        androidx.compose.foundation.shape.GenericShape { bounds, _ ->
            addPosterSidewaysMask(bounds, gutter, leftBleed.toFloat())
        }
    }
    Box(modifier) {
        // The cover widens into the left inset while the seek arc and its hit target
        // keep the original pane's coordinate system.
        Box(
            Modifier.fillMaxSize()
                .layout { measurable, constraints ->
                    val width = constraints.maxWidth
                    val height = constraints.maxHeight
                    val cover = measurable.measure(Constraints.fixed(width + leftBleed, height))
                    layout(width, height) { cover.place(-leftBleed, 0) }
                }
                .clip(mask),
        ) { coverLayers() }
        val rimGesture = Modifier.seekArtwork(
            shown, onScrub, onFinish, onCancel,
            accepts = { size, down, tolerance, _ ->
                seekArc(size).project(down).second <= tolerance * tolerance
            },
            along = { _, _, motion -> abs(motion.y) >= abs(motion.x) * 0.6f },
            fraction = { size, _, current, _ ->
                seekArc(size).project(current).first
            },
            onDragging = { seeking = it },
        )
        if (visualizer && visualizerLevels != null) {
            Box(
                Modifier.fillMaxSize().clipToBounds().graphicsLayer {}.drawWithCache {
                    val arc = seekArc(size)
                    val measure = PathMeasure().apply { setPath(arc.path, false) }
                    val anchors = buildRimBarAnchors(measure, visualizerLevels().size, outwardSign = 1f)
                    val maxBarPx = 15.dp.toPx()
                    val baseOffsetPx = 5.dp.toPx()
                    val barStrokePx = 2.8.dp.toPx()
                    onDrawBehind {
                        visualizerTick?.invoke()
                        drawCurvedRimVisualizer(
                            anchors = anchors,
                            levels = visualizerLevels(),
                            color = ink,
                            expandAmount = expanded.coerceIn(0f, 1f),
                            maxBarPx = maxBarPx,
                            baseOffsetPx = baseOffsetPx,
                            barStrokePx = barStrokePx,
                        )
                    }
                },
            )
        }
        Box(
            Modifier.fillMaxSize().clipToBounds().then(rimGesture)
                .artworkSeekControls(shown, durationMs, onScrub, onFinish)
                .drawWithCache {
                    val arc = seekArc(size)
                    val measure = PathMeasure().apply { setPath(arc.path, false) }
                    val played = Path()
                    onDrawBehind {
                        val amount = expanded.coerceIn(0f, 1f)
                        val progress = shown().coerceIn(0f, 1f)
                        val width = (2.1f + 2.6f * amount).dp.toPx()
                        drawPath(arc.path, ink.copy(alpha = 0.59f), style = Stroke(width, cap = StrokeCap.Round))
                        played.reset()
                        if (measure.getSegment(0f, measure.length * progress, played, true)) {
                            drawPath(played, ink, style = Stroke(width, cap = StrokeCap.Round))
                        }
                        if (endpointLabel != null && measure.length > 0f) {
                            val elapsed = measurer.measure(formatTime((durationMs * progress).toLong()), timeStyle)
                            val botPt = measure.getPosition(0f)
                            val topPt = measure.getPosition(measure.length)
                            val bottomPosition = posterTimeLabelPosition(
                                Offset(botPt.x + gap * 0.35f, botPt.y + labelGap),
                                size, elapsed.size.width, elapsed.size.height, labelMargin,
                            )
                            val topPosition = posterTimeLabelPosition(
                                Offset(topPt.x + gap * 0.35f, topPt.y - endpointLabel.size.height - labelGap),
                                size, endpointLabel.size.width, endpointLabel.size.height, labelMargin,
                            )
                            drawText(elapsed, color = timeColor, topLeft = bottomPosition)
                            drawText(endpointLabel, color = timeColor, topLeft = topPosition)
                        }
                    }
                },
        )
    }
}

private fun posterTimeLabelPosition(
    preferred: Offset,
    bounds: Size,
    labelWidth: Int,
    labelHeight: Int,
    margin: Float,
): Offset {
    val horizontalMargin = margin.coerceAtMost(((bounds.width - labelWidth) / 2).coerceAtLeast(0f))
    val verticalMargin = margin.coerceAtMost(((bounds.height - labelHeight) / 2).coerceAtLeast(0f))
    return Offset(
        preferred.x.coerceIn(horizontalMargin, (bounds.width - labelWidth - horizontalMargin).coerceAtLeast(horizontalMargin)),
        preferred.y.coerceIn(verticalMargin, (bounds.height - labelHeight - verticalMargin).coerceAtLeast(verticalMargin)),
    )
}

internal fun Modifier.artworkSeekControls(
    shown: () -> Float,
    durationMs: Long,
    onScrub: ((Float) -> Unit)?,
    onFinish: () -> Unit,
): Modifier {
    if (onScrub == null || durationMs <= 0L) return this
    fun seek(value: Float): Boolean {
        onScrub(value.coerceIn(0f, 1f))
        onFinish()
        return true
    }
    return semantics {
        val fraction = shown().coerceIn(0f, 1f)
        progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
        stateDescription = "\${formatTime((fraction * durationMs).toLong())} / \${formatTime(durationMs)}"
        setProgress(action = ::seek)
    }.onKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
        val step = 5_000f / durationMs
        when (event.key) {
            Key.DirectionLeft -> seek(shown() - step)
            Key.DirectionRight -> seek(shown() + step)
            else -> false
        }
    }.focusable()
}

@Composable
internal fun Modifier.seekArtwork(
    shown: () -> Float,
    onScrub: ((Float) -> Unit)?,
    onFinish: () -> Unit,
    onCancel: () -> Unit,
    accepts: (Size, Offset, Float, Float) -> Boolean,
    along: (Size, Offset, Offset) -> Boolean,
    fraction: (Size, Offset, Offset, Float) -> Float,
    claimDown: Boolean = false,
    onDragging: (Boolean) -> Unit = {},
): Modifier {
    if (onScrub == null) return this
    val currentShown by rememberUpdatedState(shown)
    val currentScrub by rememberUpdatedState(onScrub)
    val finish by rememberUpdatedState(onFinish)
    val cancel by rememberUpdatedState(onCancel)
    val currentAccepts by rememberUpdatedState(accepts)
    val currentAlong by rememberUpdatedState(along)
    val currentFraction by rememberUpdatedState(fraction)
    val reportDragging by rememberUpdatedState(onDragging)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val bounds = Size(size.width.toFloat(), size.height.toFloat())
            if (bounds.isEmpty()) return@awaitEachGesture
            val initial = currentShown()
            if (!currentAccepts(bounds, down.position, 23.dp.toPx(), initial)) return@awaitEachGesture
            if (claimDown) down.consume()

            var dragging = false
            var committed = false
            try {
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (change.isConsumed) break
                    if (!change.pressed) {
                        if (dragging) {
                            finish()
                            committed = true
                        }
                        break
                    }
                    if (!dragging) {
                        val delta = change.position - down.position
                        if (delta.getDistance() < viewConfiguration.touchSlop) {
                            if (claimDown) change.consume()
                            continue
                        }
                        if (!currentAlong(bounds, down.position, delta)) break
                        dragging = true
                        reportDragging(true)
                    }
                    change.consume()
                    currentScrub(currentFraction(bounds, down.position, change.position, initial).coerceIn(0f, 1f))
                }
            } finally {
                if (dragging) {
                    reportDragging(false)
                    if (!committed) cancel()
                }
            }
        }
    }
}
