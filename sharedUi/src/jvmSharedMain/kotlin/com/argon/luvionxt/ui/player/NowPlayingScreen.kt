package com.argon.luvionxt.ui.player

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.unit.Constraints
import com.argon.luvionxt.ui.graphics.FADE_CURVE_STOPS
import com.argon.luvionxt.ui.graphics.smootherStep
import com.argon.luvionxt.playback.PlaybackPosition
import com.argon.luvionxt.sharedui.resources.*

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.draw.alpha
import kotlinx.coroutines.delay
import kotlin.math.abs
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.stringArrayResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import com.argon.luvionxt.ui.components.ExplicitBadge
import com.argon.luvionxt.ui.components.VideoThumbnails
import com.argon.luvionxt.ui.components.menuAnchor
import com.argon.luvionxt.ui.theme.HideStatusBar
import com.argon.luvionxt.ui.theme.StatusBarIcons
import com.argon.luvionxt.ui.theme.stableStatusBarInsets
import com.argon.luvionxt.ui.theme.rememberArtworkTopBandLuminance
import com.argon.luvionxt.ui.theme.topBandScrimAlpha
import com.argon.luvionxt.ui.LyricsProviderState
import com.argon.luvionxt.ui.haptics.Haptic
import com.argon.luvionxt.ui.haptics.rememberHaptics
import com.argon.luvionxt.ui.icons.BitChordIcons
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.argon.luvionxt.data.canvas.CanvasArtwork
import com.argon.luvionxt.data.canvas.CanvasSource
import com.argon.luvionxt.data.lyrics.LyricLine
import com.argon.luvionxt.data.lyrics.LyricsSource
import com.argon.luvionxt.data.settings.LastPlayerScreen
import com.argon.luvionxt.data.settings.LyricsStyle
import com.argon.luvionxt.data.settings.NowPlayingLayout
import com.argon.luvionxt.data.settings.PlayerTheme
import com.argon.luvionxt.data.model.LikeStatus
import com.argon.luvionxt.data.model.PlaybackSourceType
import com.argon.luvionxt.data.model.playerArtPx
import com.argon.luvionxt.data.model.PLAYER_ART_PX
import com.argon.luvionxt.data.model.QueueEntryIdentity
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.playback.BACK_RESTARTS_AFTER_MS
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import com.argon.luvionxt.ui.components.optimizedHazeEffect
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt


/** Collapsed-header geometry, shared by the layout and its animation. */
/**
 * Comfortably over the sleeve's drawn size on a phone, without wasting bytes.
 *
 * A rung on the app-wide ladder rather than a number of the player's own, so a
 * large home-screen widget asks for the same copy — see [PLAYER_ART_PX].
 */
internal const val ART_PX = PLAYER_ART_PX

/**
 * How many further goes a cover that failed to load gets.
 *
 * Small on purpose. This is here for the connection that drops for a moment or
 * the request that loses a race with the app coming back to the foreground, not
 * for a track whose artwork has genuinely gone: past a few tries the answer is
 * not going to change, and the placeholder tile is the honest thing to draw.
 */
internal const val ART_RETRIES = 3

/** How long to leave it before trying a failed cover again. */
internal const val ART_RETRY_DELAY_MS = 1_500L

/**
 * How long a canvas lookup waits for the track's album name before giving up
 * on it. Long enough to cover the album lookup on a normal connection, short
 * enough not to be noticed on a track that has no album to find.
 */
internal const val ALBUM_SETTLE_MS = 700L

/** Long enough for the post-upgrade rollback cue to be noticed without lingering. */
private const val REVERT_CUE_MS = 2_600L

/**
 * How close the player's reported position has to get to a released scrub
 * handle before the handle stops being drawn where it was dropped. Wide enough
 * to swallow a coarse progress tick, tight enough that the handle doesn't hand
 * over while it is still visibly wrong.
 */
internal const val SEEK_SETTLE_TOLERANCE_MS = 1_500L

/**
 * How long that handle is held at the drop point regardless. A backstop, not a
 * schedule: a seek normally settles in a tick or two, and this only decides how
 * long a seek that never settles can freeze the bar for. Generous enough that a
 * slow buffer still hands over smoothly rather than snapping back.
 */
internal const val SEEK_SETTLE_TIMEOUT_MS = 4_000L

private val THUMB_SIZE = 54.dp
private val HEADER_HEIGHT = 60.dp
private val ART_TITLE_GAP = 20.dp

/** How much lower the sleeve's foot (stats, Best Part) sits over full-screen art than on the card. */
private val BANNER_FOOT_DROP = 26.dp
/**
 * How long the sleeve takes to travel the whole way between the full player and
 * the queue's header.
 *
 * Spent in proportion rather than in full: a drag released four fifths of the
 * way up has a fifth of the journey left and gets a fifth of the time for it.
 * Only the toggle, which travels end to end, ever spends all of it.
 */
private const val QUEUE_TRAVEL_MS = 280
/**
 * How far up the sleeve has to have been dragged for a release to carry on
 * opening the queue rather than falling back, as a share of the sleeve's travel.
 *
 * Well under half, because the gesture is only ever *started* deliberately —
 * there is nothing else an upward drag on the artwork could have meant — so the
 * doubt a halfway line exists to settle isn't there.
 */
private const val QUEUE_CARRY_FRACTION = 0.3f
/**
 * How fast a release has to be moving, in pixels a second, to decide the queue
 * on its own and overrule [QUEUE_CARRY_FRACTION].
 *
 * A flick is a whole gesture in its own right: it says "open" without ever
 * asking the finger to travel, and the distance it covered is beside the point.
 */
private const val QUEUE_FLICK_VELOCITY = 450f
/**
 * The handle strip above the artwork, which always hands drags to the sheet.
 *
 * It isn't the only place that does — the artwork and the credits under it pass
 * theirs on as well, which is what makes the whole top of the player closable
 * rather than just its topmost 32dp. See the dismiss band in `NowPlayingScreen`.
 */
internal val DISMISS_STRIP_HEIGHT = 32.dp

internal fun playerHandleTop(panelFraction: Float) =
    lerp(6.dp, (DISMISS_STRIP_HEIGHT - 5.dp) / 2, panelFraction)
/** The breathing room above the sleeve, needed twice: once to apply, once to measure past. */
private val ART_BOX_TOP_PAD = 8.dp
/**
 * How far below the sleeve's top edge the video/audio pill floats.
 *
 * Far enough to clear the artwork's rounded corners, so the pill reads as
 * something laid on the cover rather than something clipped by it.
 */
private val VERSION_PILL_ART_INSET = 12.dp
/**
 * Share of the motion-artwork banner's height given over to its dissolve.
 *
 * Generous on purpose: the banner has no card edge to stop at, so anything
 * short enough to still be reading as artwork where it ends reads as a picture
 * that was cut off rather than one that ran out.
 */
private const val HERO_FADE_FRACTION = 0.42f

/** How far the sleeve shrinks back while paused: the Apple Music touch. */
private const val PAUSED_ART_SCALE = 0.86f

/**
 * How much the stats line is held at its paused position: only on a short
 * portrait window, where the title is close under it, and only with the
 * full-bleed banner behind the card ([bannerShown]) and no Spotify Canvas. A
 * phone with room to spare is left exactly as it is.
 */
internal fun sleeveFootShare(bannerShown: Float, spotifyCanvas: Boolean, shortPortrait: Boolean): Float =
    if (spotifyCanvas || !shortPortrait) 0f else bannerShown

/**
 * What a line that sits on the sleeve's foot has to add, in pixels, so that it
 * stays where it is drawn while paused instead of riding the sleeve's shrink.
 *
 * The line is a child of the card, which the paused shrink scales about its
 * centre, so its own offset is scaled with it: this is the offset that lands it
 * on the same screen position at every [cardScale] as when paused
 * ([PAUSED_ART_SCALE]), the farther from the title. [restingFromCentre] is where
 * it is laid out, from the card's centre, before any scaling. Zero when
 * [share] is zero, so a card without a banner behind it is unchanged.
 */
internal fun sleeveFootHold(restingFromCentre: Float, cardScale: Float, share: Float): Float =
    if (share <= 0f || cardScale <= 0f) 0f
    else share * restingFromCentre * (PAUSED_ART_SCALE / cardScale - 1f)

/**
 * The size that undoes the sleeve's own scaling on that line, so it reads the
 * same whether the sleeve is full size or shrunk.
 */
internal fun sleeveFootCounterScale(cardScale: Float, share: Float): Float =
    if (share <= 0f || cardScale <= 0f) 1f else 1f + (1f / cardScale - 1f) * share

/**
 * How tall the full-bleed banner is aimed to be on a short portrait window, as a
 * share of the player's width. A 16:9 screen leaves the square sleeve less room
 * than the width, so the banner stopped at about three quarters of it and cut
 * the cover; running it on behind the credits shows the cover as a phone does.
 */
private const val SHORT_BANNER_ASPECT = 0.90f

/**
 * Where the full-bleed banner ends. Today that is the bottom of the sleeve
 * ([bannerBottom]); on a short portrait window it runs on past it, towards
 * [SHORT_BANNER_ASPECT] of [playerWidth], and never further than the credits row
 * is tall, so the album link and the scrubber stay on their own background.
 * Anything else, and an unmeasured width, keeps [bannerBottom] exactly.
 */
internal fun shortPortraitBannerBottom(
    bannerBottom: Dp,
    playerWidth: Dp,
    creditsHeight: Dp,
    shortPortrait: Boolean,
): Dp {
    if (!shortPortrait || playerWidth <= 0.dp) return bannerBottom
    val wanted = playerWidth * SHORT_BANNER_ASPECT
    return bannerBottom + (wanted - bannerBottom).coerceIn(0.dp, creditsHeight)
}

/** Kept transparent so the cover remains edge-to-edge, while aiding icon contrast. */
/** A modest floor while a subview replaces the hero with its blurred artwork backdrop. */
private const val SUBVIEW_STATUS_SCRIM_MIN_ALPHA = 0.40f

/**
 * How often the legacy mesh re-reads the colours of a playing Canvas clip.
 *
 * Every three seconds, with the mesh's own fade easing each read into the last
 * so the backdrop arrives at its new colour rather than cutting to it. The read is
 * the expensive half — a texture readback off the GPU — and this is the number
 * that decides how many of them there are; the fade is the cheap half and is
 * over well inside the gap, which leaves the backdrop still for most of it.
 */
private const val MESH_REFRESH_MS = 3_000L

/** How long the mesh's seam takes to reach a clip's edge, in step with the clip's own fade. */
private const val MESH_SEAM_MOVE_MS = 220

/**
 * The widest portrait clip that still gets [PortraitClipScrim]. Narrower than a
 * 3:4 cover, which stops above the controls and has the mesh to stand on there.
 */
private const val PORTRAIT_SCRIM_MAX_ASPECT = 0.7f

private val PortraitClipScrim = Brush.verticalGradient(
    0f to Color.Transparent,
    0.40f to Color.Transparent,
    1f to Color.Black.copy(alpha = 0.70f),
)

/**
 * The default theme's backdrop — see [ArtworkMeshBackdrop] — in a scope of its
 * own: a clip's new frame every few seconds, and the seam moving, reach only
 * this rather than the whole of the player.
 */
@Composable
private fun PlayerMeshBackdrop(
    trackKey: String,
    artPx: Int,
    imageUrl: String?,
    canvasFrame: () -> ImageBitmap?,
    canvasKey: Any?,
    seamTarget: () -> Dp,
    alpha: () -> Float,
    modifier: Modifier = Modifier,
    ambient: AutoMixAmbient,
    entry: QueueEntryIdentity?,
) {
    val seed = ambient.incoming?.mesh
    val snapKey = rememberAmbientSnapKey(ambient.snapKey(seed != null))
    val mix = ambient.mixFor(seed != null)
    val url = imageUrl ?: ambient.incoming?.resolvedUrl
    val frame = canvasFrame()
    val mesh = key(entry ?: trackKey, snapKey) { rememberArtworkMesh(url, frame, artPx, seed, canvasKey) }
    val currentSeamTarget by rememberUpdatedState(seamTarget)
    val seam = remember { Animatable(Snapshot.withoutReadObservation { seamTarget() }, Dp.VectorConverter) }
    // Glides to a clip's edge as the clip fades in, and is put straight where
    // the first measure says: nothing should be seen settling as the player opens.
    LaunchedEffect(seam) {
        snapshotFlow { currentSeamTarget() }.collectLatest { target ->
            if (seam.value == 0.dp || target == 0.dp) {
                seam.snapTo(target)
            } else {
                seam.animateTo(target, tween(MESH_SEAM_MOVE_MS, easing = FastOutSlowInEasing))
            }
        }
    }
    key(snapKey) {
        ArtworkMeshBackdrop(
            mesh = mesh,
            seam = { seam.value },
            modifier = modifier.graphicsLayer { this.alpha = alpha() },
            mix = mix,
            currentIsOutgoing = entry == mix?.outgoing,
            directSelection = ambient.direct,
            directStill = ambient.direct != null && frame == null,
            hasArtwork = isArtworkMeshLoading(url),
        )
    }
}

/** The legacy theme's backdrop, in a scope of its own for the same reason. */
@Composable
private fun LegacyMeshBackdrop(
    imageUrl: String?,
    canvasFrame: () -> ImageBitmap?,
    canvasKey: Any?,
    trackKey: String,
    modifier: Modifier,
    ambient: AutoMixAmbient,
    entry: QueueEntryIdentity?,
) {
    val url = imageUrl ?: ambient.incoming?.resolvedUrl
    val settled = ambient.incoming?.palette
    val requestedSnap = ambient.snapKey(settled != null)
    val snapKey = rememberAmbientSnapKey(requestedSnap)
    val seed = settled ?: cachedArtworkPalette(url).takeIf { ambient.cancelled || ambient.direct != null }
    val frame = canvasFrame()
    val palette = key(snapKey) { rememberArtworkColors(url, frame, seed, canvasKey) }
    val mix = ambient.mixFor(settled != null)
    MeshGradientBackground(
        palette = palette,
        trackKey = trackKey,
        modifier = modifier,
        colorFadeMillis = 420,
        mix = mix,
        snapKey = snapKey,
        settled = requestedSnap != null,
        currentIsOutgoing = entry == mix?.outgoing,
        directStill = ambient.direct != null && frame == null,
    )
}

/** How long a full-screen Spotify Canvas holds still after the player has opened. */
private const val SPOTIFY_CANVAS_RESUME_DELAY_MS = 1_000L

/** How long an outgoing Spotify Canvas takes to fade back to its cover once an AutoMix starts. */
private const val AUTOMIX_CANVAS_RETIRE_MS = 700

/** [image] filling this scope, centred and cropped as [ContentScale.Crop] would. */
/** Draws as usual, and keeps what it drew in [layer] for a still taken later. */
private fun Modifier.recordBackdrop(layer: GraphicsLayer): Modifier = drawWithContent {
    layer.record { this@drawWithContent.drawContent() }
    drawLayer(layer)
}

internal fun DrawScope.drawCropped(image: ImageBitmap, alpha: Float = 1f, alignTop: Boolean = false) {
    if (size.width <= 0f || size.height <= 0f) return
    val scale = maxOf(size.width / image.width, size.height / image.height)
    val srcWidth = (size.width / scale).roundToInt().coerceIn(1, image.width)
    val srcHeight = (size.height / scale).roundToInt().coerceIn(1, image.height)
    drawImage(
        image = image,
        srcOffset = IntOffset((image.width - srcWidth) / 2, if (alignTop) 0 else (image.height - srcHeight) / 2),
        srcSize = IntSize(srcWidth, srcHeight),
        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
        alpha = alpha,
    )
}

/** An animated cover's frame, and where in its clip it was taken. */
@Immutable
internal class CanvasStill(val url: String, val image: ImageBitmap, val positionMs: Long)

/**
 * The animated cover's frame from where it last held still for the player
 * moving, kept outside the player so it outlives the player closing. One at a
 * time: it is only ever wanted for the clip that is on screen.
 */
internal object CanvasStills {
    var current by mutableStateOf<CanvasStill?>(null)

    /** Whether [current] is still the clip's frame, rather than one it has played on from. */
    var fresh by mutableStateOf(false)
}

/** The player's side margin. Scrollable panels reach back across it. */
internal val PLAYER_GUTTER = 30.dp
/**
 * How wide the player's content is ever allowed to get. A sleeve and a volume
 * slider stretched right across a tablet aren't a bigger player, just a coarser
 * one; past this the column stops growing and centres itself instead. Phones
 * are narrower than this, so for them it does nothing.
 */
internal val PLAYER_MAX_WIDTH = 560.dp
/**
 * The width from which the player counts as tablet-sized: its backdrop is
 * the full-cover blur in every state, legacy mesh or not, and Settings keeps
 * the full-bleed artwork switch listed — see
 * [fullBleedArtworkAvailable].
 *
 * 700dp is the figure the docked-player layout used to call "tablet sized"
 * (a 360dp page beside a 340dp pane). That layout is gone; the number stays,
 * so removing it moved no breakpoint.
 */
private val TABLET_PLAYER_MIN_WIDTH = 700.dp

/**
 * The least a landscape window has to offer before the player splits into its
 * two columns: enough that each half still holds what it is given — the sleeve
 * above the lyrics / output / queue row on the left, the credits and transport
 * on the right — with the bottom row's three-up capsule still fitting across
 * the narrower half.
 *
 * Low enough to take in a phone turned sideways, which is the point: a phone in
 * landscape and a tablet in landscape are the same shape, and they get the same
 * layout rather than the portrait player squashed into a window it was never
 * drawn for.
 */
private val LANDSCAPE_PLAYER_MIN_WIDTH = 560.dp

/**
 * The artwork's own play/pause/scrub pose in the landscape layout. Three flat
 * scales and one priority rule: paused always wins outright over a scrub in
 * progress, rather than the two combining — there is one artwork, in one of
 * three settled poses, never a blend of two.
 */
private const val ARTWORK_EXPANDED_SCALE = 1f
private const val ARTWORK_PAUSE_SHRINK_SCALE = 0.88f
private const val ARTWORK_DRAG_SHRINK_SCALE = 0.94f

/**
 * The curve and duration those three poses move between — an ease-out cubic
 * over 500ms rather than a spring. A spring reads wrong for a press-and-release
 * gesture specifically: it visibly lags a quick scrub and keeps settling after
 * the finger has already lifted.
 *
 * The phone layout keeps its own bouncy spring ([artScale]) — it is answering a
 * different thing there, a sleeve that also collapses into a header, and the
 * bounce is the signature.
 */
private val ArtworkScaleEasing = CubicBezierEasing(0.215f, 0.61f, 0.355f, 1f)
private const val ARTWORK_SCALE_DURATION_MS = 250

/**
 * How far a tall screen is allowed to push the transport from the blocks either
 * side of it.
 *
 * The spare height has to land somewhere, and above and below the play button is
 * where it reads as room rather than as a hole. Past this it stops reading as one
 * group of controls, so the rest goes back to the artwork block.
 */
private val CONTROL_GAP_SPREAD_MAX = 24.dp
/**
 * The spread [NowPlayingScreen] settled on the last time it was laid out.
 *
 * It follows from the window, so it is very nearly the same answer on every open
 * — and the player is torn down with its sheet, so without this the first frame
 * of each open would show the unspread gaps and then step to the real ones. Only
 * a head start: the frame after re-derives it either way. A plain var because
 * that is all it is, a cache of a measurement, not state anything observes.
 */
private var lastControlSpread: Dp = 0.dp

/**
 * Whether the full-bleed banner had settled the last time the player was open
 * — the same kind of head start as [lastControlSpread], for the same reason:
 * the player is torn down with its sheet, and without this every open would
 * start on the card and then grow it out into the banner it was a moment ago.
 */
private var lastHeroSettled = false

/**
 * How much of the sheet's travel the rest of the player has gone by before
 * the artwork arrives at the mini player: it is fully faded with this share of
 * the way still to go.
 */
private const val DOCK_FADE_LEAD = 0.15f

/** The least the faded player is drawn at while docking — see the player's fade. */
private const val DOCK_FADE_FLOOR = 1f / 255f

/**
 * What one frame of docking into the mini player worked out — see
 * [PlayerDock]. Written while the sleeve is laid out and read further down
 * the same frame, by the tile inside the sleeve and by the player's draw; plain
 * fields rather than state, because nothing should recompose or re-lay out for
 * them — the sheet's offset already drives every frame that reads them.
 */
private class DockFrame {
    /**
     * Where the player sits on screen with the sheet fully open. State, the
     * one field here that is: it arrives a frame after the sheet first lays
     * out, and the frame it arrives in has to hear about it.
     */
    var anchor: Offset? by mutableStateOf(null)
    /** The player's size [anchor] was measured at. */
    var anchorFor = IntSize.Zero
    /** The mini player's cover, in the sleeve's box. */
    var miniInBox: Rect? = null
    /** The sheet's offset this frame, in the whole pixels it is placed at. */
    var offset = 0f
    /** How much of that the artwork rides — see `dockRide`. */
    var ride = 0f
    /** The sleeve as laid out, in the same box. */
    var sleeve: Rect = Rect.Zero
    /**
     * The sleeve's corner as a shape, made again only when its radius moves:
     * both of the sleeve's clipping layers ask for it, on every frame of any
     * transition, and an unchanged radius needs no new shape.
     */
    private var cornerRadius = Dp.Unspecified
    private var corner: Shape = RectangleShape
    fun cornerShape(radius: Dp): Shape {
        if (radius != cornerRadius) {
            cornerRadius = radius
            corner = RoundedCornerShape(radius)
        }
        return corner
    }
    /** Where the sleeve's pixels land in the player, for drawing it on top. */
    var portalLeft = 0f
    var portalTop = 0f
    /**
     * How much smaller than laid out the sleeve is drawn there. Always 1 for
     * the portrait sleeve, which is re-laid out at its size each frame; the
     * landscape one keeps its layout and is scaled down onto the cover.
     */
    var portalScale = 1f
    /** The player itself, for placing the landscape sleeve within it. */
    var host: LayoutCoordinates? = null
    /** The landscape sleeve, as last placed. */
    var landscapeArt: LayoutCoordinates? = null
}

/**
 * One frame of the landscape sleeve's trip to the mini player: where it is
 * drawn in the player, and how small. See `landscapeDockPose`.
 */
private class LandscapeDockPose(val left: Float, val top: Float, val scale: Float)

/** The placeholder tile's corners — one shape, not a new one every frame it moves. */
private val TileShape = RoundedCornerShape(8.dp)

/** The endpoint of the ordinary sleeve, not the animated clip's current share. */
internal fun autoMixStaticSleeveShare(fullBleed: Boolean, settledShare: Float, revealing: Boolean): Float =
    if (!revealing) settledShare else if (fullBleed) 1f else 0f

/** The same bottom feather for the sleeve and a still drawn below the hero host. */
private fun Modifier.artworkBottomFade(shown: () -> Float, fraction: () -> Float): Modifier = drawWithContent {
    drawContent()
    val share = shown()
    if (share > 0f) {
        drawRect(
            brush = Brush.verticalGradient(
                colorStops = Array(FADE_CURVE_STOPS + 1) { i ->
                    val t = i / FADE_CURVE_STOPS.toFloat()
                    t to Color.Black.copy(alpha = 1f - share * smootherStep(t))
                },
                startY = size.height * (1f - fraction()),
                endY = size.height,
            ),
            blendMode = BlendMode.DstIn,
        )
    }
}

/**
 * [content], for as long as [shown] says so.
 *
 * Asked in a scope of its own, which is the whole point: the player's
 * collapse thresholds flip partway through a moving sleeve, and read where the
 * gated thing sits — in the player's own body, or in the box around the
 * artwork — each flip recomposed all of that on a frame of the movement, for
 * one caption or one line of stats coming or going.
 */
@Composable
private fun WhileShown(shown: () -> Boolean, content: @Composable () -> Unit) {
    if (shown()) content()
}

/**
 * Whether the full-bleed artwork switch is worth listing in Settings for a
 * window this wide. Public so the settings sheet can leave the switch out
 * entirely where it would do nothing.
 *
 * A window narrow enough that the player fills it is where the setting
 * acts: edge to edge there means the artwork *is* the screen. The tablet
 * half is left from the docked player, whose phone-width pane ran the
 * artwork edge to edge too; with the pane gone the portrait player no
 * longer goes full bleed at these widths, but the switch is still listed
 * there, unchanged, until that is decided on its own.
 */
fun fullBleedArtworkAvailable(windowWidth: Dp): Boolean =
    playerFillsWindow(windowWidth) || tabletSizedPlayer(windowWidth)

/**
 * Whether a player given the whole of a window this wide is still narrow enough
 * to run its artwork edge to edge.
 */
private fun playerFillsWindow(windowWidth: Dp): Boolean =
    windowWidth <= PLAYER_MAX_WIDTH + PLAYER_GUTTER * 2

/**
 * Whether the player is tablet-sized — see [TABLET_PLAYER_MIN_WIDTH].
 *
 * [windowWidth] is the width of the *window*, measured rather than read off
 * `Configuration.screenWidthDp`: in a freeform or desktop window that can
 * report the display instead of the window, and it lands a beat late when
 * the window is dragged.
 */
private fun tabletSizedPlayer(windowWidth: Dp): Boolean =
    windowWidth >= TABLET_PLAYER_MIN_WIDTH

/**
 * Whether the player takes its landscape shape: the sleeve and the lyrics /
 * output / queue row in the left column, and the right column showing the
 * credits and transport, the lyrics or the queue — one of the three at a time.
 *
 * The same answer for a tablet and a phone on its side. Both are asked the
 * same question, the window's own proportions, rather than what kind of
 * device this is.
 *
 * Width alone isn't enough: a tablet held upright can be as wide as a phone
 * held sideways, and the two-column layout is a landscape shape, not a "wide
 * enough" one. Upright, every device gets the portrait player — a tall window
 * is the shape it was drawn for.
 */
fun landscapePlayerAvailable(windowWidth: Dp, windowHeight: Dp): Boolean =
    windowWidth > windowHeight && windowWidth >= LANDSCAPE_PLAYER_MIN_WIDTH

/**
 * The smallest window side from which a music video's full screen is a layout
 * switched in place rather than a turn of the screen: Android's large-screen
 * line, past which it ignores an app's orientation requests anyway.
 */
private val IN_PLACE_VIDEO_FULLSCREEN_MIN_SIDE = 600.dp

/**
 * Whether a music video goes full screen where it stands — a tablet, an
 * unfolded foldable — rather than by turning the screen, as on a phone. Asked
 * of the window's shorter side, so the answer doesn't flip with the device.
 */
private fun videoFullscreenInPlace(windowWidth: Dp, windowHeight: Dp): Boolean =
    minOf(windowWidth, windowHeight) >= IN_PLACE_VIDEO_FULLSCREEN_MIN_SIDE

/** How long the player stands under the lyrics untouched before standing down. */
private const val LYRICS_CONTROLS_IDLE_MS = 5_000L
/** Default Spotify Canvas delay before its optional automatic collapse. */
private const val SPOTIFY_CANVAS_CONTROLS_IDLE_MS = 5_000L
/** One shared travel time keeps the deck, credits and stats moving as a unit. */
private const val SPOTIFY_CANVAS_CONTROLS_ANIMATION_MS = 280
/** The deck's fade back in on returning from lyrics or the queue. */
private const val PLAYER_DECK_FADE_IN_MS = 320
/** Shared top-only scrim transition for the Canvas lower deck. */
private const val SPOTIFY_DECK_TOP_FADE_FRACTION = 0.28f

// The lower glass and the controls use one piece of motion. Keeping the slide
// specification here prevents a busy frame from exposing slightly different
// timings between the surface and the player drawn over it.
private fun playerDeckSlideIn() = slideInVertically(
    animationSpec = tween(
        SPOTIFY_CANVAS_CONTROLS_ANIMATION_MS,
        easing = FastOutSlowInEasing,
    ),
    initialOffsetY = { it },
)

private fun playerDeckSlideOut() = slideOutVertically(
    animationSpec = tween(
        SPOTIFY_CANVAS_CONTROLS_ANIMATION_MS,
        easing = FastOutSlowInEasing,
    ),
    targetOffsetY = { it },
)

/**
 * One lower-deck component, with one animation value owning both its pixels
 * and the space it occupies.
 *
 * A slide-only AnimatedVisibility kept the full height until its last frame;
 * combining slide and size transitions fixed that but let two transition
 * layers overlap when the presentation mode changed while returning to main.
 * This layout reports a fraction of the deck's real height instead. Since the
 * weighted player/panel above it consumes the remainder, the deck's top and
 * everything drawn from it move together. The subtree is removed only after
 * the exit reaches zero, retaining neither an invisible player nor a duplicate.
 *
 * [fadeIn], read at the moment [visible] turns true, reveals the deck at its
 * full height at once and fades it up instead. Returning to the main player
 * with the deck stood down, the sleeve sized itself against the deck's missing
 * height and was then squeezed as the deck slid up under it — the artwork
 * swelling to fill the screen and shrinking back over one 420ms trip.
 */
@Composable
internal fun SlidingPlayerDeck(
    visible: Boolean,
    reveal: Animatable<Float, AnimationVector1D>,
    modifier: Modifier = Modifier,
    fadeIn: () -> Boolean = { false },
    reduced: Boolean = false,
    blockBehindTouches: Boolean = true,
    content: @Composable () -> Unit,
) {
    var mounted by remember { mutableStateOf(visible) }
    val alpha = remember { Animatable(1f) }

    LaunchedEffect(visible, reduced) {
        if (reduced) {
            alpha.snapTo(1f)
            reveal.snapTo(if (visible) 1f else 0f)
            mounted = visible
            return@LaunchedEffect
        }
        if (visible) {
            if (fadeIn() && reveal.value < 1f) {
                alpha.snapTo(0f)
                reveal.snapTo(1f)
                mounted = true
                // Slower than the slide, and linear: on FastOutSlowIn the deck
                // was most of the way up within a few frames and read as
                // simply being there.
                alpha.animateTo(
                    1f,
                    tween(PLAYER_DECK_FADE_IN_MS, easing = LinearEasing),
                )
            } else {
                // Hidden part-way through a fade: the slide starts from
                // wherever the height is, with the pixels whole again.
                alpha.snapTo(1f)
                mounted = true
                reveal.animateTo(
                    1f,
                    tween(
                        SPOTIFY_CANVAS_CONTROLS_ANIMATION_MS,
                        easing = FastOutSlowInEasing,
                    ),
                )
            }
        } else {
            reveal.animateTo(
                0f,
                tween(
                    SPOTIFY_CANVAS_CONTROLS_ANIMATION_MS,
                    easing = FastOutSlowInEasing,
                ),
            )
            mounted = false
        }
    }

    if (mounted) {
        Box(
            modifier = modifier
                .graphicsLayer {
                    this.alpha = alpha.value
                    // No buffer of its own to fade through: one would cut the
                    // glyphs' blend off from the backdrop, and they would jump
                    // brighter on the fade's last frame.
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minHeight = 0))
                    val animatedHeight = (placeable.height * reveal.value)
                        .roundToInt()
                        .coerceIn(constraints.minHeight, constraints.maxHeight)
                    layout(placeable.width, animatedHeight) {
                        // No second translation: the weighted sibling above moves
                        // this component's origin as its reported height changes.
                        placeable.placeRelative(0, 0)
                    }
                }
                // A hit target across the whole deck, gaps included. The queue
                // and the lyrics are laid out full height, running on behind
                // the deck, and Compose hands a touch nothing on top claims to
                // whatever sits under it — so a tap in the space round the
                // transport went straight through to a queue row hidden there
                // and played a song five or six places down. Only observed,
                // never consumed: the glyphs and sliders inside still take
                // their own taps, and the player's tap and swipe handlers
                // further up still see every gesture that starts here.
                .then(
                    if (blockBehindTouches) {
                        Modifier.pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) awaitPointerEvent()
                            }
                        }
                    } else {
                        Modifier
                    },
                ),
        ) {
            content()
        }
    }
}

/**
 * Apple Music's Now Playing, closely: artwork that shrinks when paused, a
 * hairline scrubber with elapsed / remaining either side, oversized transport
 * glyphs, a volume capsule flanked by speaker icons, and lyrics / AirPlay /
 * queue along the bottom.
 */
@Composable
@OptIn(ExperimentalHazeApi::class, ExperimentalHazeMaterialsApi::class)
fun NowPlayingScreen(
    song: Song,
    /** Who selected this track in the active Listen Together session. */
    playedBy: String? = null,
    isPlaying: Boolean,
    isLoading: Boolean,
    /**
     * The playhead, read only where it is drawn — never here. Passed as the
     * object rather than its value because a value read at this level is a
     * read in this function's own scope, and it ticks twice a second: the whole
     * player recomposed with it. See [PlaybackPosition].
     */
    position: PlaybackPosition,
    durationMs: Long,
    /** A version switch (video vs audio-only), triggered from the player's
     * menu, is fetching and measuring the target cut. */
    audioVersionSwitching: Boolean,
    /** The player has just swapped this item to a higher-quality source. */
    qualityUpgraded: Boolean,
    queue: List<Song>,
    queueIndex: Int,
    hasPrevious: Boolean,
    hasNext: Boolean,
    repeatMode: Int,
    shuffleEnabled: Boolean,
    autoplayEnabled: Boolean,
    autoplayMode: com.argon.luvionxt.data.model.AutoplayMode = com.argon.luvionxt.data.model.AutoplayMode.FAMILIAR,
    onAutoplayModeChange: ((com.argon.luvionxt.data.model.AutoplayMode) -> Unit)? = null,
    signedIn: Boolean,
    accountName: String?,
    likeStatus: LikeStatus,
    onToggleLike: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSwipePrevious: () -> Unit = onPrevious,
    /** The live transport decision, including the receiver's position when casting. */
    previousRestarts: () -> Boolean = { false },
    /** Read at dispatch so automatic advance cannot turn one swipe into two skips. */
    currentPlaybackSong: () -> Song? = { null },
    /**
     * A control the host has taken away was reached for anyway.
     *
     * The buttons are gone while a party is locked, but a swipe has no button
     * to remove — so the gesture answers instead of silently doing nothing.
     */
    onBlockedControl: () -> Unit,
    onSeek: (Long) -> Unit,
    /**
     * Seek to a fraction of the track, for the scrubber.
     *
     * Separate from [onSeek] because the scrubber is the one caller that knows
     * *where along the bar* it wants to go rather than a time. Converting that
     * here would use this screen's cached duration, which lags a track change by
     * however long the session takes to report the new one — long enough to drop
     * the handle on a bar still scaled to the previous song and seek to the
     * wrong fraction of the current one. The conversion belongs wherever the
     * freshest duration is.
     */
    onSeekFraction: (Float) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleAutoplay: () -> Unit,
    onJumpTo: (Int) -> Unit,
    onRemoveFromQueue: (Int) -> Unit,
    onMoveInQueue: (Int, Int) -> Unit,
    /**
     * A queue row started or stopped being dragged.
     *
     * Lets the caller tell a jam's party sync that a reorder is in progress, so
     * it can hold its publish until the row is dropped instead of sending one
     * for every neighbour the drag crosses. See [PartySync.beginQueueDrag].
     */
    onQueueDragActiveChange: (Boolean) -> Unit = {},
    onClearQueue: () -> Unit,
    onQueueSongMenu: (Int, Song) -> Unit = { _, _ -> },
    onQueueSwipeToQueue: suspend (Int, Song) -> Boolean = { _, _ -> false },
    queueUndoNotice: @Composable (HazeState) -> Unit = {},
    onQueueBulkAction: suspend (List<Song>, QueueBulkAction) -> Boolean = { _, _ -> false },
    onQueueRemoveEntries: suspend (List<QueueEntryIdentity>) -> Unit = {},
    onQueueAddAllToPlaylist: (List<Song>) -> Unit = {},
    queueSelectTarget: Pair<Int, Song>? = null,
    onConsumeQueueSelect: () -> Unit = {},
    onOpenMenu: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    /**
     * Opens an artist's page. [browseId] is null for anyone but the lead credit:
     * a track carries a channel id for its main artist and nothing for the rest,
     * so the host resolves those by [name].
     */
    onOpenArtist: (browseId: String?, name: String) -> Unit,
    /** Return to the queue-level page named by the caption above the player. */
    onOpenPlaybackSource: () -> Unit,
    /**
     * Open Listen Together, from the party half of the output capsule.
     *
     * The player does not decide whether it has to get out of the way first:
     * the settings page it opens is drawn under the player sheet, and closing
     * the sheet is the caller's business.
     */
    onListenTogether: () -> Unit,
    lyrics: List<LyricLine>?,
    lyricsSource: LyricsSource?,
    lyricsProviderStates: Map<LyricsSource, LyricsProviderState>,
    onSelectLyricsProvider: (LyricsSource) -> Unit,
    lyricsUnavailable: Boolean,
    lyricsOffsetOpen: Boolean,
    onDismissLyricsOffset: () -> Unit,
    /** The width of the window the player is in — see [fullBleedArtworkAvailable]. */
    windowWidth: Dp,
    /**
     * The window's height, alongside [windowWidth] — needed for exactly one
     * thing: telling a portrait window apart from a landscape one, in
     * [landscapePlayerAvailable]. Width alone can't; a big tablet's portrait
     * width comfortably clears a phone's landscape width.
     */
    windowHeight: Dp,
    /**
     * Whether the host's ⋯ menu is up over the player. Like the player's own
     * drawers it pauses a canvas — see [overlayOpen]. Asked rather than
     * passed: as a value, every open and close of the menu re-ran all of this
     * screen, on the very frame the menu starts to grow.
     */
    menuOpen: () -> Boolean = { false },
    /**
     * Whether a full-screen Spotify Canvas is the player's picture. It keeps
     * playing under the host's ⋯ menu, so that menu blurs the player live
     * rather than a still of it.
     */
    onLiveCanvasChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    companionVideoId: String? = null,
    layout: NowPlayingLayout = NowPlayingLayout.DEFAULT,
    onOpenLayoutPicker: (() -> Unit)? = null,
    onToggleRotate: (() -> Unit)? = null,
    fullVideoMode: Boolean = false,
    fullVideoSearching: Boolean = false,
    onExitVideoMode: () -> Unit = {},
    layoutPreview: Boolean = false,
    previewHideVolume: Boolean? = null,
    previewFullBleedArtwork: Boolean? = null,
    previewPlayerTheme: PlayerTheme? = null,
    wantsPlayback: Boolean = isPlaying,
) {
    NowPlayingScreenBody(
        NowPlayingArgs(
            song = song,
            playedBy = playedBy,
            isPlaying = isPlaying,
            isLoading = isLoading,
            position = position,
            durationMs = durationMs,
            audioVersionSwitching = audioVersionSwitching,
            qualityUpgraded = qualityUpgraded,
            queue = queue,
            queueIndex = queueIndex,
            hasPrevious = hasPrevious,
            hasNext = hasNext,
            repeatMode = repeatMode,
            shuffleEnabled = shuffleEnabled,
            autoplayEnabled = autoplayEnabled,
            autoplayMode = autoplayMode,
            onAutoplayModeChange = onAutoplayModeChange,
            signedIn = signedIn,
            accountName = accountName,
            likeStatus = likeStatus,
            onToggleLike = onToggleLike,
            onPlayPause = onPlayPause,
            onNext = onNext,
            onPrevious = onPrevious,
            onSwipePrevious = onSwipePrevious,
            previousRestarts = previousRestarts,
            currentPlaybackSong = currentPlaybackSong,
            onBlockedControl = onBlockedControl,
            onSeek = onSeek,
            onSeekFraction = onSeekFraction,
            onToggleShuffle = onToggleShuffle,
            onCycleRepeat = onCycleRepeat,
            onToggleAutoplay = onToggleAutoplay,
            onJumpTo = onJumpTo,
            onRemoveFromQueue = onRemoveFromQueue,
            onMoveInQueue = onMoveInQueue,
            onQueueDragActiveChange = onQueueDragActiveChange,
            onClearQueue = onClearQueue,
            onQueueSongMenu = onQueueSongMenu,
            onQueueSwipeToQueue = onQueueSwipeToQueue,
            queueUndoNotice = queueUndoNotice,
            onQueueBulkAction = onQueueBulkAction,
            onQueueRemoveEntries = onQueueRemoveEntries,
            onQueueAddAllToPlaylist = onQueueAddAllToPlaylist,
            queueSelectTarget = queueSelectTarget,
            onConsumeQueueSelect = onConsumeQueueSelect,
            onOpenMenu = onOpenMenu,
            onOpenAlbum = onOpenAlbum,
            onOpenArtist = onOpenArtist,
            onOpenPlaybackSource = onOpenPlaybackSource,
            onListenTogether = onListenTogether,
            lyrics = lyrics,
            lyricsSource = lyricsSource,
            lyricsProviderStates = lyricsProviderStates,
            onSelectLyricsProvider = onSelectLyricsProvider,
            lyricsUnavailable = lyricsUnavailable,
            lyricsOffsetOpen = lyricsOffsetOpen,
            onDismissLyricsOffset = onDismissLyricsOffset,
            windowWidth = windowWidth,
            windowHeight = windowHeight,
            menuOpen = menuOpen,
            onLiveCanvasChanged = onLiveCanvasChanged,
            modifier = modifier,
            companionVideoId = companionVideoId,
            layout = layout,
            onOpenLayoutPicker = onOpenLayoutPicker,
            onToggleRotate = onToggleRotate,
            fullVideoMode = fullVideoMode,
            fullVideoSearching = fullVideoSearching,
            onExitVideoMode = onExitVideoMode,
            layoutPreview = layoutPreview,
            previewHideVolume = previewHideVolume,
            previewFullBleedArtwork = previewFullBleedArtwork,
            previewPlayerTheme = previewPlayerTheme,
            wantsPlayback = wantsPlayback,
        ),
    )
}

private class NowPlayingArgs(
    val song: Song,
    val playedBy: String?,
    val isPlaying: Boolean,
    val isLoading: Boolean,
    val position: PlaybackPosition,
    val durationMs: Long,
    val audioVersionSwitching: Boolean,
    val qualityUpgraded: Boolean,
    val queue: List<Song>,
    val queueIndex: Int,
    val hasPrevious: Boolean,
    val hasNext: Boolean,
    val repeatMode: Int,
    val shuffleEnabled: Boolean,
    val autoplayEnabled: Boolean,
    val autoplayMode: com.argon.luvionxt.data.model.AutoplayMode,
    val onAutoplayModeChange: ((com.argon.luvionxt.data.model.AutoplayMode) -> Unit)?,
    val signedIn: Boolean,
    val accountName: String?,
    val likeStatus: LikeStatus,
    val onToggleLike: () -> Unit,
    val onPlayPause: () -> Unit,
    val onNext: () -> Unit,
    val onPrevious: () -> Unit,
    val onSwipePrevious: () -> Unit,
    val previousRestarts: () -> Boolean,
    val currentPlaybackSong: () -> Song?,
    val onBlockedControl: () -> Unit,
    val onSeek: (Long) -> Unit,
    val onSeekFraction: (Float) -> Unit,
    val onToggleShuffle: () -> Unit,
    val onCycleRepeat: () -> Unit,
    val onToggleAutoplay: () -> Unit,
    val onJumpTo: (Int) -> Unit,
    val onRemoveFromQueue: (Int) -> Unit,
    val onMoveInQueue: (Int, Int) -> Unit,
    val onQueueDragActiveChange: (Boolean) -> Unit,
    val onClearQueue: () -> Unit,
    val onQueueSongMenu: (Int, Song) -> Unit,
    val onQueueSwipeToQueue: suspend (Int, Song) -> Boolean,
    val queueUndoNotice: @Composable (HazeState) -> Unit,
    val onQueueBulkAction: suspend (List<Song>, QueueBulkAction) -> Boolean,
    val onQueueRemoveEntries: suspend (List<QueueEntryIdentity>) -> Unit,
    val onQueueAddAllToPlaylist: (List<Song>) -> Unit,
    val queueSelectTarget: Pair<Int, Song>?,
    val onConsumeQueueSelect: () -> Unit,
    val onOpenMenu: () -> Unit,
    val onOpenAlbum: (String) -> Unit,
    val onOpenArtist: (browseId: String?, name: String) -> Unit,
    val onOpenPlaybackSource: () -> Unit,
    val onListenTogether: () -> Unit,
    val lyrics: List<LyricLine>?,
    val lyricsSource: LyricsSource?,
    val lyricsProviderStates: Map<LyricsSource, LyricsProviderState>,
    val onSelectLyricsProvider: (LyricsSource) -> Unit,
    val lyricsUnavailable: Boolean,
    val lyricsOffsetOpen: Boolean,
    val onDismissLyricsOffset: () -> Unit,
    val windowWidth: Dp,
    val windowHeight: Dp,
    val menuOpen: () -> Boolean,
    val onLiveCanvasChanged: (Boolean) -> Unit,
    val modifier: Modifier,
    val companionVideoId: String?,
    val layout: NowPlayingLayout,
    val onOpenLayoutPicker: (() -> Unit)?,
    val onToggleRotate: (() -> Unit)?,
    val fullVideoMode: Boolean,
    val fullVideoSearching: Boolean,
    val onExitVideoMode: () -> Unit,
    val layoutPreview: Boolean,
    val previewHideVolume: Boolean?,
    val previewFullBleedArtwork: Boolean?,
    val previewPlayerTheme: PlayerTheme?,
    val wantsPlayback: Boolean,
)

private class NowPlayingModals {
    var showAudioPipeline by mutableStateOf(false)
    var showCast by mutableStateOf(false)
    var showAudioOutput by mutableStateOf(false)
    var showVideoQuality by mutableStateOf(false)
    var showLyricsProviders by mutableStateOf(false)
    var showListenTogetherMembers by mutableStateOf(false)
}

private class NowPlayingPrefs(
    val hideStatusBar: Boolean,
    val syncedLyricsEnabled: Boolean,
    val hideLyricsPreview: Boolean,
    val lyricsOffsetMs: Int,
    val lyricsStyle: LyricsStyle,
    val reduceAnimation: Boolean,
    val hideVolumeBar: Boolean,
    val disableBlendEffects: Boolean,
    val lyricSlotHeight: Dp,
    val hideSongStatus: Boolean,
    val spotifyCanvasAutoHide: Boolean,
    val mixing: Boolean,
    val sideways: Boolean,
    val compactPortrait: Boolean,
    val heroFadeFraction: Float,
    val artTitleGap: Dp,
    val deckBottomPadding: Dp,
    val transportTopGap: Dp,
    val transportBottomGap: Dp,
    val volumeBottomGap: Dp,
    val portraitHeaderHeight: Dp,
    val fullBleedArt: Boolean,
    val playerTheme: PlayerTheme,
)

@Composable
private fun rememberNowPlayingPrefs(args: NowPlayingArgs): NowPlayingPrefs {
    val density = LocalDensity.current
    val hideStatusBar by PlayerSettings.hideStatusBar.collectAsStateWithLifecycle()
    val syncedLyricsEnabled by PlayerSettings.syncedLyrics.collectAsStateWithLifecycle()
    val hideLyricsPreview by PlayerSettings.hideLyricsPreview.collectAsStateWithLifecycle()
    val perSongOffsets by PlayerSettings.perSongLyricsOffsets.collectAsStateWithLifecycle()
    val lyricsStyle by PlayerSettings.lyricsStyle.collectAsStateWithLifecycle()
    val reduceAnimation by PlayerSettings.reduceAnimation.collectAsStateWithLifecycle()
    val savedHideVolumeBar by PlayerSettings.hideVolumeBarFor(args.layout).collectAsStateWithLifecycle()
    val disableBlendEffects by PlayerSettings.disableBlendEffects.collectAsStateWithLifecycle()
    val hideSongStatus by PlayerSettings.hideSongStatus.collectAsStateWithLifecycle()
    val spotifyCanvasAutoHide by PlayerSettings.spotifyCanvasAutoHide.collectAsStateWithLifecycle()
    val mixing by PlayerSettings.smartMixInProgress.collectAsStateWithLifecycle()
    val savedFullBleed by PlayerSettings.fullBleedArtwork.collectAsStateWithLifecycle()
    val savedPlayerTheme by PlayerSettings.playerTheme.collectAsStateWithLifecycle()

    val lyricSlotHeight = with(density) {
        MaterialTheme.typography.titleMedium.lineHeight.takeIf { it.isSpecified }?.toDp() ?: 24.dp
    } + 8.dp
    val sideways = landscapePlayerAvailable(args.windowWidth, args.windowHeight)
    val compactPortrait = !sideways && args.windowHeight < 680.dp
    val portraitHeaderHeight = with(density) {
        val lineHeight = MaterialTheme.typography.titleLarge.lineHeight
        maxOf(HEADER_HEIGHT, (lineHeight.takeIf { it.isSpecified }?.toDp() ?: 28.dp) * 2)
    }

    return NowPlayingPrefs(
        hideStatusBar = hideStatusBar,
        syncedLyricsEnabled = syncedLyricsEnabled,
        hideLyricsPreview = hideLyricsPreview,
        lyricsOffsetMs = perSongOffsets[args.song.videoId] ?: 0,
        lyricsStyle = lyricsStyle,
        reduceAnimation = reduceAnimation,
        hideVolumeBar = args.previewHideVolume ?: savedHideVolumeBar,
        disableBlendEffects = disableBlendEffects,
        lyricSlotHeight = lyricSlotHeight,
        hideSongStatus = hideSongStatus,
        spotifyCanvasAutoHide = spotifyCanvasAutoHide,
        mixing = mixing,
        sideways = sideways,
        compactPortrait = compactPortrait,
        heroFadeFraction = if (compactPortrait) 0.30f else HERO_FADE_FRACTION,
        artTitleGap = if (compactPortrait) 8.dp else ART_TITLE_GAP,
        deckBottomPadding = if (compactPortrait) 6.dp else 18.dp,
        transportTopGap = if (compactPortrait) 4.dp else 8.dp,
        transportBottomGap = if (compactPortrait) 6.dp else 12.dp,
        volumeBottomGap = if (compactPortrait) 3.dp else 6.dp,
        portraitHeaderHeight = portraitHeaderHeight,
        fullBleedArt = args.previewFullBleedArtwork ?: savedFullBleed,
        playerTheme = args.previewPlayerTheme ?: savedPlayerTheme,
    )
}

private class NowPlayingMediaState(
    val playerHaze: HazeState,
    val queueHaze: HazeState,
    val openAudioOutput: () -> Unit,
    val controlsLocked: Boolean,
    val openListenTogetherMembers: () -> Unit,
    val lyricsPlayhead: LyricPlayhead,
    val seekToLyric: (Long) -> Unit,
    val alternateLayout: Boolean,
    val pictureId: String,
    val videoAllowed: Boolean,
    val videoMode: Boolean,
    val videoPresentation: Boolean,
    val squareVideo: Boolean,
    val fullCanvasWindow: Boolean,
    val sessionCanvas: CanvasArtwork?,
    val coverEntry: QueueEntryIdentity?,
    val videoRenderedState: androidx.compose.runtime.MutableState<Boolean>,
    val videoAspectState: State<Float>,
    val artworkGate: AutoMixArtworkGate,
    val canvasPair: AutoMixCanvasPair,
    val pair: AutoMixCanvasTracks?,
    val promotedCanvas: AutoMixCanvasTracks?,
    val retiringCanvas: CanvasArtwork?,
    val canvasRetire: Animatable<Float, AnimationVector1D>,
    val canvasRetiring: Boolean,
    val retiringCanvasAlpha: () -> Float,
    val canvas: CanvasArtwork?,
    val staticCanvasMix: Boolean,
    val freezeOutgoingCanvas: Boolean,
    val incomingFullWindow: Boolean,
    val fullscreenInPlace: Boolean,
    val fullscreenRequested: Boolean,
    val videoFullscreen: Boolean,
    val enterFullscreen: () -> Unit,
    val exitFullscreen: () -> Unit,
    val videoStatus: String?,
    val canvasAspectState: MutableFloatState,
    val canvasRenderedState: androidx.compose.runtime.MutableState<Boolean>,
    val canvasRendered: Boolean,
    val canvasFrameState: androidx.compose.runtime.MutableState<ImageBitmap?>,
    val canvasOwnsAmbient: Boolean,
    val ambientCanvasKey: Triple<QueueEntryIdentity?, String?, String>?,
    val spotifyCanvasControlsOpenState: androidx.compose.runtime.MutableState<Boolean>,
    val spotifyCanvasDeckHeightState: androidx.compose.runtime.MutableState<Dp>,
    val spotifyCanvasExpandedTopHeightState: androidx.compose.runtime.MutableState<Dp>,
    val canvasCover: MutableFloatState,
    val tintsOffClip: Boolean,
    val meshRefreshMs: Long?,
    val scrub: PlayerScrub,
    val shown: () -> Float,
    val pastRestartPoint: Boolean,
    val restoredPlayerScreen: LastPlayerScreen,
    val queueOpenState: androidx.compose.runtime.MutableState<Boolean>,
    val queueSelection: QueueSelectionState,
    val lyricsOpenState: androidx.compose.runtime.MutableState<Boolean>,
    val queueSlide: MutableFloatState,
    val playerPrewarmStageState: androidx.compose.runtime.MutableIntState,
) {
    var videoRendered by videoRenderedState
    var canvasAspect by canvasAspectState
    var canvasSurfaceRendered by canvasRenderedState
    var canvasFrame by canvasFrameState
    var spotifyCanvasControlsOpen by spotifyCanvasControlsOpenState
    var spotifyCanvasDeckHeight by spotifyCanvasDeckHeightState
    var spotifyCanvasExpandedTopHeight by spotifyCanvasExpandedTopHeightState
    var queueOpen by queueOpenState
    var lyricsOpen by lyricsOpenState
    var playerPrewarmStage by playerPrewarmStageState
}

@Composable
private fun rememberNowPlayingMediaState(
    args: NowPlayingArgs,
    prefs: NowPlayingPrefs,
    modals: NowPlayingModals,
    remoteArt: String?,
): NowPlayingMediaState = with(args) {
    with(prefs) {
        val playerHaze = remember { HazeState() }
        val queueHaze = remember { HazeState() }
        val openAudioOutput = rememberOutputPicker { modals.showAudioOutput = true }
        val controlsLocked = rememberControlsLocked()
        val openListenTogetherMembers: () -> Unit = { modals.showListenTogetherMembers = true }
        val lyricsPlayhead = rememberLyricPlayhead(position, song.videoId)
        val seekToLyric: (Long) -> Unit = { lineTimeMs ->
            onSeek(adjustedLyricsSeekTarget(lineTimeMs, lyricsOffsetMs))
        }
        val alternateLayout = layout != NowPlayingLayout.DEFAULT
        val pictureId = companionVideoId ?: song.videoId
        val videoAllowed = layout == NowPlayingLayout.DEFAULT && !layoutPreview
        val videoMode = videoAllowed && (companionVideoId != null || showsMusicVideo(song))
        val videoPresentation = videoAllowed && (videoMode || fullVideoMode)
        val squareVideo = videoMode && VideoThumbnails.square
        val fullCanvasWindow = playerFillsWindow(windowWidth)
        val sessionCanvas = if (!layoutPreview && !alternateLayout && !videoPresentation) {
            rememberCanvasArtwork(song)?.nowPlayingRendition(fullCanvasWindow)
        } else null
        val coverEntry = remember(song.videoId, song.queueEntryId, queue, queueIndex) {
            coverOccurrence(song, queue, queueIndex)
        }
        val videoRenderedState = remember(pictureId) { mutableStateOf(false) }
        val videoAspectState = PlayerPlatform.host.musicVideoAspect.collectAsStateWithLifecycle()
        var fullscreenRequested by remember(song.swipeIdentity) { mutableStateOf(false) }
        val baseArtworkGate = autoMixArtworkGate()
        val artworkGate = if (!alternateLayout && !videoPresentation && !layoutPreview) {
            baseArtworkGate
        } else {
            AutoMixArtworkGate(enabled = false)
        }
        val canvasPair = rememberAutoMixCanvasPair(coverEntry, queue, isPlaying, sideways, fullCanvasWindow, fullBleedArt, artworkGate)
        val pair = canvasPair.visual?.takeIf { artworkGate.allows(it.generation) && it.contains(coverEntry) }
        val promotedCanvas = canvasPair.promoted?.takeIf { it.incoming == coverEntry && !videoPresentation && !alternateLayout }
        val retiringCanvas = pair?.retiringClip?.takeIf { pair.started }
        val canvasRetire = remember { Animatable(0f) }
        LaunchedEffect(retiringCanvas?.url) {
            canvasRetire.snapTo(0f)
            if (retiringCanvas != null) {
                canvasRetire.animateTo(1f, tween(AUTOMIX_CANVAS_RETIRE_MS, easing = FastOutSlowInEasing))
            }
        }
        val canvasRetired by remember { derivedStateOf { canvasRetire.value >= 1f } }
        val canvasRetiring = retiringCanvas != null && !canvasRetired
        val retiringCanvasAlpha: () -> Float = { 1f - canvasRetire.value }
        val canvas = if (pair?.started == true) {
            pair.pinnedClip ?: retiringCanvas.takeIf { canvasRetiring }
        } else promotedCanvas?.incomingClip ?: sessionCanvas
        val staticCanvasMix = pair?.started == true && !pair.liveOutgoing
        val freezeOutgoingCanvas = pair?.liveOutgoing == true && pair.freezeOutgoing
        val incomingFullWindow = !sideways && fullCanvasWindow && pair?.incomingClip?.source == CanvasSource.SPOTIFY
        val fullscreenInPlace = videoFullscreenInPlace(windowWidth, windowHeight)
        var inPlaceFullscreen by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(fullscreenInPlace, videoPresentation) {
            if (!fullscreenInPlace || !videoPresentation) inPlaceFullscreen = false
        }
        val videoFullscreen = videoPresentation && if (fullscreenInPlace) inPlaceFullscreen else fullscreenRequested
        val enterFullscreen = {
            if (fullscreenInPlace) inPlaceFullscreen = true else fullscreenRequested = true
        }
        val exitFullscreen = {
            if (fullscreenInPlace) inPlaceFullscreen = false else fullscreenRequested = false
        }
        val videoStatus = if (fullVideoMode && !videoMode) stringResource(
            if (fullVideoSearching) Res.string.video_searching else Res.string.video_missing,
        ) else null
        val canvasAspectState = remember(canvas?.url) { mutableFloatStateOf(promotedCanvas?.incomingAspect ?: 0f) }
        val canvasRenderedState = remember(canvas?.url) { mutableStateOf(promotedCanvas?.incomingReady == true) }
        val canvasRendered = canvasRenderedState.value && !staticCanvasMix
        RememberDisplayedAutoMixCanvas(canvasPair, coverEntry, canvas, canvasRendered)
        val canvasFrameState = remember(coverEntry, remoteArt, canvas?.url) { mutableStateOf<ImageBitmap?>(null) }
        val canvasOwnsAmbient = pair?.started != true
        val ambientCanvasKey = canvas?.url?.takeIf { canvasOwnsAmbient }?.let { Triple(coverEntry, remoteArt, it) }
        val spotifyCanvasControlsOpenState = remember(canvas?.url) { mutableStateOf(true) }
        val spotifyCanvasDeckHeightState = remember(canvas?.url) { mutableStateOf(0.dp) }
        val spotifyCanvasExpandedTopHeightState = remember(canvas?.url) { mutableStateOf(0.dp) }
        val canvasCover = remember(canvas?.url) { mutableFloatStateOf(if (promotedCanvas?.incomingReady == true) 1f else 0f) }
        val tintsOffClip = playerTheme != PlayerTheme.SIMPLE
        val meshRefreshMs = MESH_REFRESH_MS.takeIf { tintsOffClip }
        val scrub = rememberPlayerScrub(song.videoId, position, durationMs)
        val shown: () -> Float = { scrub.shown(position.positionMs, durationMs) }
        val pastRestartPoint by remember(position) {
            derivedStateOf { position.positionMs > BACK_RESTARTS_AFTER_MS }
        }
        val restoredPlayerScreen = remember { PlayerSettings.lastPlayerScreen.value }
        val queueOpenState = remember {
            mutableStateOf(restoredPlayerScreen == LastPlayerScreen.QUEUE)
        }
        val queueSelection = remember { QueueSelectionState() }
        LaunchedEffect(queueOpenState.value, controlsLocked) {
            if (!queueOpenState.value || controlsLocked) queueSelection.clear()
        }
        val lyricsOpenState = remember {
            mutableStateOf(restoredPlayerScreen == LastPlayerScreen.LYRICS)
        }
        val queueSlide = remember { mutableFloatStateOf(0f) }
        val playerPrewarmStageState = remember(song.videoId) { mutableIntStateOf(0) }
        LaunchedEffect(song.videoId, alternateLayout, layoutPreview) {
            if (alternateLayout || layoutPreview) return@LaunchedEffect
            delay(600)
            playerPrewarmStageState.intValue = 1
            delay(650)
            playerPrewarmStageState.intValue = 2
            delay(650)
            playerPrewarmStageState.intValue = 3
        }
        NowPlayingMediaState(
            playerHaze = playerHaze,
            queueHaze = queueHaze,
            openAudioOutput = openAudioOutput,
            controlsLocked = controlsLocked,
            openListenTogetherMembers = openListenTogetherMembers,
            lyricsPlayhead = lyricsPlayhead,
            seekToLyric = seekToLyric,
            alternateLayout = alternateLayout,
            pictureId = pictureId,
            videoAllowed = videoAllowed,
            videoMode = videoMode,
            videoPresentation = videoPresentation,
            squareVideo = squareVideo,
            fullCanvasWindow = fullCanvasWindow,
            sessionCanvas = sessionCanvas,
            coverEntry = coverEntry,
            videoRenderedState = videoRenderedState,
            videoAspectState = videoAspectState,
            artworkGate = artworkGate,
            canvasPair = canvasPair,
            pair = pair,
            promotedCanvas = promotedCanvas,
            retiringCanvas = retiringCanvas,
            canvasRetire = canvasRetire,
            canvasRetiring = canvasRetiring,
            retiringCanvasAlpha = retiringCanvasAlpha,
            canvas = canvas,
            staticCanvasMix = staticCanvasMix,
            freezeOutgoingCanvas = freezeOutgoingCanvas,
            incomingFullWindow = incomingFullWindow,
            fullscreenInPlace = fullscreenInPlace,
            fullscreenRequested = fullscreenRequested,
            videoFullscreen = videoFullscreen,
            enterFullscreen = enterFullscreen,
            exitFullscreen = exitFullscreen,
            videoStatus = videoStatus,
            canvasAspectState = canvasAspectState,
            canvasRenderedState = canvasRenderedState,
            canvasRendered = canvasRendered,
            canvasFrameState = canvasFrameState,
            canvasOwnsAmbient = canvasOwnsAmbient,
            ambientCanvasKey = ambientCanvasKey,
            spotifyCanvasControlsOpenState = spotifyCanvasControlsOpenState,
            spotifyCanvasDeckHeightState = spotifyCanvasDeckHeightState,
            spotifyCanvasExpandedTopHeightState = spotifyCanvasExpandedTopHeightState,
            canvasCover = canvasCover,
            tintsOffClip = tintsOffClip,
            meshRefreshMs = meshRefreshMs,
            scrub = scrub,
            shown = shown,
            pastRestartPoint = pastRestartPoint,
            restoredPlayerScreen = restoredPlayerScreen,
            queueOpenState = queueOpenState,
            queueSelection = queueSelection,
            lyricsOpenState = lyricsOpenState,
            queueSlide = queueSlide,
            playerPrewarmStageState = playerPrewarmStageState,
        )
    }
}

@Composable
@OptIn(ExperimentalHazeApi::class, ExperimentalHazeMaterialsApi::class)
private fun NowPlayingScreenBody(args: NowPlayingArgs): Unit = with(args) {
    val prefs = rememberNowPlayingPrefs(args)
    val modals = remember { NowPlayingModals() }
    with(prefs) {
    with(modals) {
    val density = LocalDensity.current
    val artPx = remember(windowWidth, density.density) { playerArtPx(windowWidth.value, density.density) }
    val haptics = rememberHaptics()

    // Remote tracks whose art lives inside the file resolve it here, once —
    // every surface below reads the same value rather than each triggering
    // its own extraction.
    val presentation = rememberPlayerArtworkPresentation(
        song.swipeIdentity, rememberRemoteArtworkUrl(song), artPx, layoutPreview,
    )
    val remoteArt = presentation.url
    val art = presentation.art
    // A new sleeve may still be decoding when the queue advances. Never
    // animate toward theme.primary or white during that gap: keep the last
    // RESOLVED artwork ink, then interpolate directly old -> new once ready.
    // The shared cache is reused, and reopening the player retains its ink.
    val artworkAnalysis = presentation.analysis
    val resolvedAccent = artworkAnalysis.accent
    val accentTarget = when {
        resolvedAccent != null -> resolvedAccent
        artworkAnalysis.unavailable -> Color.White
        else -> PlayerAccentMemory.lastResolved
    }
    val trackAccent by animateColorAsState(
        targetValue = accentTarget,
        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
        label = "trackArtworkAccent",
    )
    LaunchedEffect(accentTarget, artworkAnalysis.unavailable, resolvedAccent) {
        // Do not save an interim loading color; save white on a definitive
        // failure so closing and reopening the player stays consistent.
        if (!layoutPreview && (resolvedAccent != null || artworkAnalysis.unavailable)) {
            PlayerAccentMemory.lastResolved = accentTarget
        }
    }
    // This is produced by the palette's existing 128 px decode and cache. It
    // samples the upper band rather than the whole sleeve because that is what
    // lies beneath the status bar when the player expands to full bleed.
    val artTopLuminance = artworkAnalysis.topBandLuminance
    val artworkStatusScrimAlpha = topBandScrimAlpha(artTopLuminance)

    // Media-player convention: the player always owns light status icons. The
    // top treatment below, rather than a window-flag flip per cover, provides
    // their contrast and stays visually stable through artwork transitions.
    if (!layoutPreview) StatusBarIcons(dark = false)
    // Composed only while the player is, so closing it brings the bar back.
    // The layout below reads [stableStatusBarInsets] and keeps its place.
    HideStatusBar(hideStatusBar)

    val media = rememberNowPlayingMediaState(args, prefs, modals, remoteArt)
    with(media) {
    // Whether the lyrics or queue list is actively mid-scroll. The player's own
    // swipe gestures — skip-by-drag and the dismiss band — are suppressed for
    // as long as either is true, so a scroll that grazes past a list's edge
    // can never be misread as a drag meant for the player underneath it. Reset
    // whenever the owning panel closes, since a list scrolled mid-transition
    // out never gets a matching "stopped scrolling" event of its own.
    var lyricsScrolling by remember { mutableStateOf(false) }
    var queueScrolling by remember { mutableStateOf(false) }
    LaunchedEffect(lyricsOpen) { if (!lyricsOpen) lyricsScrolling = false }
    LaunchedEffect(queueOpen) { if (!queueOpen) queueScrolling = false }
    val panelScrolling = lyricsScrolling || queueScrolling
    var lyricsControlsOpen by remember {
        mutableStateOf(restoredPlayerScreen == LastPlayerScreen.LYRICS)
    }
    var queueControlsOpen by remember { mutableStateOf(true) }
    var queuePaneMounted by remember { mutableStateOf(false) }
    LaunchedEffect(queueSelection.active) {
        // Leave it hidden on exit; the normal scroll-up reveal resumes then.
        if (queueSelection.active) queueControlsOpen = false
    }
    LaunchedEffect(queueSelectTarget) {
        val (timelineIndex, targetSong) = queueSelectTarget ?: return@LaunchedEffect
        if (!controlsLocked && queueOpen && !lyricsOpen) {
            val rows = splitQueue(queue, queueIndex, PlayerSettings.showQueueHistory.value).rows
            queueSelection.startWithEntry(rows, timelineIndex, targetSong)
        }
        onConsumeQueueSelect()
    }
    // Shared with Spotify's title placement below. The deck and credits must
    // read one clock: the weighted region changes size as this value moves, so
    // independently animating the title towards that moving target makes it
    // trail behind and overlap the deck on the way back in.
    val playerDeckReveal = remember { Animatable(1f) }
    val playerDeckSettledOpen by remember(playerDeckReveal) {
        derivedStateOf { playerDeckReveal.value >= 0.999f }
    }
    LaunchedEffect(lyricsOpen, queueOpen) {
        PlayerSettings.setLastPlayerScreen(
            when {
                lyricsOpen -> LastPlayerScreen.LYRICS
                queueOpen -> LastPlayerScreen.QUEUE
                else -> LastPlayerScreen.MAIN
            },
        )
        // A fresh visit always starts with the half player present. Scrolling
        // the queue can then dismiss it without this effect firing again.
        if (queueOpen) queueControlsOpen = true
    }
    // Change the panel and its controls in the same snapshot. Driving the
    // controls from a LaunchedEffect left one composed frame where lyrics were
    // open but the half-player was not, so every trip into lyrics briefly
    // started an exit animation and reversed it on the following frame.
    val openLyrics: () -> Unit = {
        lyricsControlsOpen = true
        lyricsOpen = true
        queueOpen = false
    }
    val closeLyrics: () -> Unit = {
        lyricsControlsOpen = false
        lyricsOpen = false
    }
    val toggleLyrics: () -> Unit = {
        if (lyricsOpen) closeLyrics() else openLyrics()
    }
    val toggleQueue: () -> Unit = {
        val opening = !queueOpen
        if (opening && lyricsOpen) queueSlide.floatValue = 1f
        // With the queue rather than after it, for the reason [openLyrics]
        // gives: left to the effect above, it was a second recomposition of
        // the whole player on the sleeve's first frame of moving.
        if (opening) queueControlsOpen = true
        queueOpen = opening
        if (opening) closeLyrics()
    }
    val lyricsLoadingText = "..."
    val lyricsTranslation = rememberLyricsTranslation(
        trackId = song.videoId,
        lyrics = lyrics,
        lyricsSource = lyricsSource,
        lyricsUnavailable = lyricsUnavailable,
        loadingText = lyricsLoadingText,
        haptics = haptics,
    )
    // The drawer holding the finished card, set the moment Share is confirmed.
    // Nothing is drawn here: the picture is a bitmap and a canvas, which is the
    // phone's to make, so the request is handed down and the sheet comes back
    // through [PlayerHost.LyricsShareSheet].
    var lyricsShare by remember { mutableStateOf<LyricsShareRequest?>(null) }
    // The backdrop the lyrics and queue sit on, kept as it draws, so a shared
    // card carries the player's own background rather than a redrawing of it.
    val backdropLayer = rememberGraphicsLayer()
    val shareScope = rememberCoroutineScope()
    // Whether anything is up over the player: a drawer, a popup, the ⋯ menu.
    // A canvas holds still under them, as it does for the lyrics and the
    // queue — each blurs a still of the player, and a clip playing on behind
    // it is decoding and compositing for nothing anyone can see.
    //
    // Derived, and read only where it is used: read here, opening any of them
    // re-ran this whole screen on the frame it starts to animate in.
    val currentMenuOpen by rememberUpdatedState(menuOpen)
    val currentLyricsOffsetOpen by rememberUpdatedState(lyricsOffsetOpen)
    val overlayOpen = remember {
        derivedStateOf {
            currentMenuOpen() || showAudioPipeline || showCast || showAudioOutput || showVideoQuality ||
                showLyricsProviders || showListenTogetherMembers || lyricsShare != null || currentLyricsOffsetOpen
        }
    }
    // Available on any platform that supports turning picked lyrics into a card or video.
    val lyricsShareEnabled = lyricsShareAvailable
    val lyricPicker = rememberLyricsPicker(
        song = song,
        lines = lyrics,
        subLines = lyricsTranslation.subLines,
        artworkUrl = remoteArt,
        haptics = haptics,
        onCard = { request ->
            shareScope.launch {
                val backdrop = runCatching { backdropLayer.toImageBitmap() }.getOrNull()
                lyricsShare = request.copy(backdrop = backdrop)
            }
        },
    )
    // A pick lives in the lyrics panel. Leaving it any way — the cover in the
    // header, a swipe, the queue — ends the pick, or its bar stays up over the
    // main player and keeps the transport hidden (see [SlidingPlayerDeck]).
    // Also ends if sharing becomes unavailable underneath it.
    LaunchedEffect(lyricsOpen, lyricsShareEnabled) {
        if ((!lyricsOpen || !lyricsShareEnabled) && lyricPicker.picking) lyricPicker.cancel()
        if (!lyricsShareEnabled) lyricsShare = null
    }
    // Nothing here resets [lyricsOpen] on a track change, deliberately. The
    // panel is a place, not a property of the track: someone reading along who
    // skips — or who simply lets the queue run on — means to carry on reading,
    // so the words change underneath them and the panel stays. Closing it
    // dropped them back onto the artwork every few minutes with no gesture of
    // their own behind it.
    // A brief, non-modal confirmation that the three-dot menu now contains a
    // way back to the original YouTube rendition. The control keeps its usual
    // action — opening the menu — so the cue teaches rather than surprises.
    var showRevertCue by remember(song.videoId) { mutableStateOf(false) }
    LaunchedEffect(song.videoId, qualityUpgraded) {
        if (!qualityUpgraded) {
            showRevertCue = false
            return@LaunchedEffect
        }
        showRevertCue = true
        delay(REVERT_CUE_MS)
        showRevertCue = false
    }

    // Lyrics are meant to be read continuously, so hold off the device's normal
    // screen timeout — but only while the panel is actually up. Closing it hands
    // the screen back, and the system starts its own timeout from that moment
    // rather than from whenever the panel was opened.
    //
    // Keyed to [lyricsOpen] rather than written from a SideEffect on every
    // recomposition: this is a piece of state on the window, not a per-frame
    // value, and the panel now outlives a track change (see above), so there is
    // no longer a whole-player recomposition standing behind it as a backstop.
    if (!layoutPreview) KeepScreenOn(enabled = lyricsOpen)

    PlayerBackHandler(enabled = fullVideoMode && !videoFullscreen, onBack = onExitVideoMode)
    PlayerBackHandler(
        enabled = if (fullscreenInPlace) videoFullscreen else (videoFullscreen || (sideways && fullscreenRequested)),
        onBack = exitFullscreen,
    )

    // Back out of the lyrics panel to the player, and only from the player
    // itself out to the mini player.
    //
    // See [PlayerBackHandler] for why this needs more than a BackHandler.
    // Controls being visible must not insert an extra navigation level. Back
    // always leaves lyrics in one step, whether it starts over the lyrics list
    // or over the half-player at the bottom.
    PlayerBackHandler(enabled = lyricsOpen, onBack = closeLyrics)

    // Back out of the queue to the player.
    PlayerBackHandler(enabled = queueOpen) {
        if (queueSelection.active) queueSelection.clear() else queueOpen = false
    }

    // Registered ahead of the pipeline dialog's own handler below: the
    // pipeline is now only ever opened from the row at the bottom of this
    // drawer, so it is always the topmost of the two when both are up, and
    // back has to close it first rather than taking the drawer out from
    // under it.
    PlayerBackHandler(enabled = showAudioOutput) { showAudioOutput = false }

    PlayerBackHandler(enabled = showVideoQuality) { showVideoQuality = false }

    PlayerBackHandler(enabled = showLyricsProviders) { showLyricsProviders = false }

    PlayerBackHandler(enabled = showListenTogetherMembers) { showListenTogetherMembers = false }

    PlayerBackHandler(enabled = showAudioPipeline) { showAudioPipeline = false }

    PlayerBackHandler(enabled = showCast) { showCast = false }

    PlayerBackHandler(enabled = lyricsOffsetOpen, onBack = onDismissLyricsOffset)

    // Both of these sit ahead of [lyricsOpen]'s own handler — see the note on
    // the queue above — because both are drawn *over* the panel rather than
    // instead of it: back should take away whichever of them is up and leave the
    // lyrics underneath exactly where the reader left them.
    PlayerBackHandler(enabled = lyricsShare != null) { lyricsShare = null }

    // Backing out of a pick drops the pick, not the panel: somebody who changed
    // their mind lands on the same verses they started from rather than having
    // to open the whole panel again.
    PlayerBackHandler(enabled = lyricPicker.picking) { lyricPicker.cancel() }

    // 0 = full sleeve, 1 = queue. Everything that moves reads off this.
    //
    // Plain state driven by an animation rather than [animateFloatAsState],
    // because it has two drivers and only one of them is an animation: the
    // toggle at the foot of the player, which travels end to end, and a finger
    // dragging the sleeve upward, which sets it outright. An animation keyed on
    // [queueOpen] cannot be pushed around mid-flight by a drag — and a drag that
    // could only move the *target* would have nothing to show for itself until
    // it was released, then jump from wherever the animation had got to.
    //
    // Read only inside layout and draw lambdas and the thresholds below, never
    // as a value here — see [p].
    // Whether a finger is on the sleeve right now. Parks the settle below rather
    // than leaving the two to write the same value on alternate frames.
    var queueDragging by remember { mutableStateOf(false) }
    // Bumped when a drag hands the value back, so the settle runs again even
    // though [queueOpen] may not have moved: a swipe that gave up short of
    // [QUEUE_CARRY_FRACTION] has to fall back to 0 just as surely as one that
    // carried has to finish reaching 1.
    var queueReleased by remember { mutableIntStateOf(0) }
    LaunchedEffect(queueOpen, queueDragging, queueReleased) {
        if (queueDragging) return@LaunchedEffect
        val target = if (queueOpen) 1f else 0f
        val from = queueSlide.floatValue
        if (from == target) return@LaunchedEffect
        animate(
            initialValue = from,
            targetValue = target,
            animationSpec = tween(
                durationMillis = (QUEUE_TRAVEL_MS * abs(target - from)).roundToInt(),
                easing = FastOutSlowInEasing,
            ),
        ) { value, _ -> queueSlide.floatValue = value }
    }

    // Horizontal fling anywhere on the player skips tracks; the artwork
    // follows the finger so the gesture has something to hold on to.
    val swipeThreshold = with(density) { 72.dp.toPx() }
    val infoScope = rememberCoroutineScope()
    val infoTransition = remember(infoScope) { SongInfoTransition(infoScope) }
    SideEffect { infoTransition.observe(song) }
    DisposableEffect(infoTransition) { onDispose { infoTransition.clear() } }
    // Where the finger has dragged the sleeve to, and the sleeve springing
    // after it. What animateFloatAsState does inside — a conflated channel of
    // targets, each chased from the current velocity — but fed straight from
    // the gesture: as state read here, every pointer move recomposed the whole
    // player just to hand the spring a new target, when the only readers are
    // draw-phase layers.
    val swipeSettle = remember { Animatable(0f) }
    val swipeTargets = remember { Channel<Float>(Channel.CONFLATED) }
    LaunchedEffect(swipeTargets) {
        for (target in swipeTargets) {
            val newest = swipeTargets.tryReceive().getOrNull() ?: target
            launch {
                if (newest != swipeSettle.targetValue) {
                    swipeSettle.animateTo(newest, spring(stiffness = Spring.StiffnessMediumLow))
                }
            }
        }
    }
    val setSwipeOffset: (Float) -> Unit = { swipeTargets.trySend(it) }

    // Signature Apple Music touch: the sleeve shrinks back while paused.
    val artScale by animateFloatAsState(
        targetValue = if (isPlaying) 1f else PAUSED_ART_SCALE,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = 420f,
        ),
        label = "artScale",
    )

    val volume = rememberPlayerVolume()
    // Present when you arrive, out of the way once you are actually reading.
    //
    // The panel opens with the player under it so the scrubber and transport
    // are there to be reached, and this is the other half of that bargain: left
    // alone for [LYRICS_CONTROLS_IDLE_MS] it stands down and gives the words the
    // whole screen. Scrolling up brings it back and restarts the wait, since
    // that write to [lyricsControlsOpen] re-keys this effect.
    //
    // Never while a finger is on the scrubber or the volume bar: those are the
    // two controls that are *being used* while nothing else on screen moves,
    // and timing out underneath them would take the thing away mid-gesture.
    LaunchedEffect(lyricsOpen, lyricsControlsOpen, scrub.scrubbing, volume.dragging) {
        if (lyricsOpen && lyricsControlsOpen && !scrub.scrubbing && !volume.dragging) {
            delay(LYRICS_CONTROLS_IDLE_MS)
            lyricsControlsOpen = false
        }
    }
    // How collapsed the sleeve is when Lyrics owns the transition (280ms,
    // matching QUEUE_TRAVEL_MS). When Queue owns the transition, this parks at
    // 1f while open and snaps to 0f on close so handing off at the end of
    // queueSlide never jumps back to a slower trailing animation.
    val animatedCollapse = rememberSleeveCollapse(
        lyricsOpen = lyricsOpen,
        queueOpen = queueOpen,
        queueSlide = queueSlide,
    )
    // A queue tap/drag already owns a 420ms progress value. Reusing it avoids
    // driving this large layout from two independent animations on every frame.
    // Lyrics retain the ordinary collapse animation; switching queue -> lyrics
    // stays at one because its target never changed.
    //
    // A function rather than a value. It moves on every frame of a 420ms
    // collapse and of a finger dragging the queue, and read here as a value it
    // recomposed this whole function on each of those frames — the sleeve, the
    // credits, both panels and the controls, just to move a few of them. Layout
    // and draw lambdas call it where they place or paint; composition only asks
    // the thresholds below, each of which changes once per collapse.
    val p: () -> Float = {
        val queueOwnsCollapse = !lyricsOpen &&
            (queueOpen || queueDragging || queueSlide.floatValue > 0.001f)
        if (queueOwnsCollapse) queueSlide.floatValue else animatedCollapse.value
    }
    val collapseStarted by remember { derivedStateOf { p() > 0f } }
    val collapseAtRest by remember { derivedStateOf { p() == 0f } }
    val collapsePastSettling by remember { derivedStateOf { p() >= 0.01f } }
    val collapsePastHalf by remember { derivedStateOf { p() >= 0.5f } }
    val collapseAlmostDone by remember { derivedStateOf { p() >= 0.999f } }
    val collapseDone by remember { derivedStateOf { p() >= 1f } }
    val queueShowing by remember { derivedStateOf { queueSlide.floatValue > 0.01f } }

    // Whether the sleeve has finished getting out of the way, and how far the
    // panel that replaces it has faded up since.
    //
    // The lyric sheet and the queue list are the two most expensive things this
    // screen can compose — measuring every line of a song, or building a lazy
    // list with drag-reorder state per row — and both used to be composed on
    // the frame the panel was asked for, which is the frame the 420ms collapse
    // above starts on. That put the single heaviest composition of the whole
    // screen directly on top of the one animation the eye is following, and it
    // read as the open stuttering.
    //
    // Held back until [p] has actually arrived, the expensive frame lands while
    // nothing is moving, where a dropped frame costs nothing to look at, and
    // the panel then fades up on its own short curve. The open is a little
    // longer end to end and visibly smoother for it.
    //
    // Declared out here rather than beside either panel on purpose: an
    // [animateFloatAsState] created at the moment its target becomes true is
    // created *at* that target and has nothing left to animate. Living above
    // both panels, this one is already at 0 when they mount.
    //
    // Followed off the snapshot rather than handed a target in composition:
    // read here, [collapseDone] recomposed this whole screen on the first frame
    // of every close — a sleeve already moving, and the heaviest pass this
    // player has, landing on its second frame.
    val panelFade = remember {
        // Already up for a player opened onto a panel, as the animated value
        // this replaces started at its first target.
        Animatable(if (Snapshot.withoutReadObservation { collapseDone }) 1f else 0f)
    }
    LaunchedEffect(Unit) {
        snapshotFlow { collapseDone }.collectLatest { settled ->
            panelFade.animateTo(
                if (settled) 1f else 0f,
                tween(durationMillis = 200, easing = FastOutSlowInEasing),
            )
        }
    }
    // Full-bleed is a phone idiom. What the width has to rule out is a player
    // running a foot wider than the column of controls under it — edge to edge
    // meaning "a picture, and separately some controls" rather than "the
    // artwork *is* the player".
    //
    // One question for the still cover and the clip both, rather than two that
    // could disagree — and they did, twice over. Dissolving a TextureView's
    // bottom edge needs a RenderEffect, so below API 31 the clip was held in its
    // sleeve while the cover behind it went edge to edge, and the artwork
    // changed shape the moment a clip arrived. In the other direction the clip
    // ignored [fullBleedArt] entirely, so turning the setting off still left a
    // clip running the full screen. CanvasArtworkPlayer masks itself on every
    // API level now, and both layers answer to this.
    val spotifyCanvasOnPhone = canvas?.source == CanvasSource.SPOTIFY &&
        playerFillsWindow(windowWidth)
    // Spotify Canvas is the player background on a phone, independent of the
    // still-art full-bleed preference. Other providers and static artwork keep
    // answering to that preference exactly as before.
    // A music video sits in the card's place at its own 16:9, never full bleed.
    val heroMode = !videoPresentation && (
        spotifyCanvasOnPhone ||
            (fullBleedArt && playerFillsWindow(windowWidth))
        )

    // Whether there's a still image to blow out — a placeholder tile is a card
    // or it is nothing, and going full-bleed with one would just tint the top
    // third of the screen.
    //
    // Keyed on the artwork rather than on the track, because that is what it
    // actually describes and because only Coil can set it back to true. Two
    // tracks off one album share a cover, so skipping between them leaves the
    // request below byte-identical: the painter keeps the Success it already
    // had and never re-emits, so the `onState` that is the sole writer here
    // never fires again. Keyed on the cover there is nothing to reset: the
    // bitmap really is still loaded, so the state stays true.
    val autoMixCover = rememberAutoMixCover(coverEntry, art, artworkGate)
    val autoMixFrames = autoMixCover.framesFor(coverEntry, artworkGate)
    val heroIncomingStill = autoMixFrames?.incoming.takeIf {
        heroMode && pair?.liveOutgoing == true && !pair.liveIncoming
    }
    fun coverLoaded() = autoMixFrames != null || art.loaded
    // Sticky, unlike [PlayerArtwork.loaded]: the banner is the shape of the player rather
    // than a property of the track in it. Waiting on each new cover would
    // collapse the banner into a card and blow it back out on every skip —
    // twice the length of the whole screen's worth of movement for a change the
    // artwork itself already announces. The frame stays; the cover arrives in
    // it, fading in as Coil fades in everywhere else.
    //
    // Latched off the clip as well as the still art, for a cover that never
    // arrives at all and leaves the banner standing on the clip alone: the clip
    // gives its frame up and takes it back every time the app leaves the screen,
    // and a banner that answered only to that would collapse behind the user's
    // back and blow itself out again in front of them on the way in.
    //
    // Carried across opens too — see [lastHeroSettled]. Settling afresh on
    // every open would be the card visibly growing into the banner each time.
    var heroSettled by remember { mutableStateOf(lastHeroSettled) }
    // Listened for rather than keyed on. As keys, a clip's first frame — which
    // can land in the middle of the sleeve coming back out of a panel —
    // recomposed this whole screen to run a block that, every time after the
    // first, had nothing left to do.
    LaunchedEffect(art, coverEntry, canvasRenderedState, artworkGate) {
        if (heroSettled) return@LaunchedEffect
        snapshotFlow {
            autoMixCover.framesFor(coverEntry, artworkGate) != null || art.loaded || canvasRenderedState.value
        }.first { it }
        heroSettled = true
        lastHeroSettled = true
    }
    // The clip that gets the banner, if any. Hoisted because the sleeve keys
    // its opacity on exactly what is mounted here: both are decided in the same
    // composition pass, so the still art is whole again in the very frame the
    // clip goes, rather than a frame later with no artwork anywhere.
    val heroClip = canvas?.takeIf { heroMode && !collapsePastHalf }
    val spotifyCanvasFullscreen = spotifyCanvasOnPhone &&
        heroClip?.source == CanvasSource.SPOTIFY
    val spotifyCanvasPresentation = spotifyCanvasFullscreen && canvasRendered
    // The clip's player, which outlives [heroClip] by the second half of a
    // collapse: mounted from the moment the player is asked back, and let go
    // of once the sleeve has settled into the header. Faded out by the half
    // either way (see its `presentationAlpha`), so nothing on screen tells
    // the two apart — but tearing a decoder and its TextureView down at the
    // half, and building them again there on the way back, blocked the main
    // thread in the middle of the one movement the eye was following. At rest
    // it costs a frame nobody is watching; on the way back it rides the
    // composition the tap already pays for.
    //
    // Everything it is handed is worked out for this clip rather than read off
    // [heroClip], which has gone by the time it is still lingering: re-read
    // off that, its last few frames would resize the view and rebuild its
    // fade for a picture nobody can see.
    val heroClipMounted = canvas?.takeIf {
        heroMode && (!(lyricsOpen || queueOpen) || !collapseDone)
    }
    val clipFullscreen = spotifyCanvasOnPhone &&
        heroClipMounted?.source == CanvasSource.SPOTIFY
    val clipPortrait = !clipFullscreen &&
        heroClipMounted != null && canvasAspect > 0f && canvasAspect < 1f

    // The setting defaults on, restoring the five-second stand-down, but the
    // listener can keep the deck open indefinitely from Spotify integration.
    // Pausing or interacting with a continuous control suspends the countdown;
    // it starts fresh once playback/interaction resumes.
    LaunchedEffect(
        spotifyCanvasPresentation,
        spotifyCanvasControlsOpen,
        spotifyCanvasAutoHide,
        isPlaying,
        scrub.scrubbing,
        volume.dragging,
        lyricsOpen,
        queueOpen,
        mixing,
    ) {
        if (!spotifyCanvasPresentation || !spotifyCanvasControlsOpen ||
            !spotifyCanvasAutoHide || !isPlaying || scrub.scrubbing || volume.dragging ||
            lyricsOpen || queueOpen || mixing
        ) return@LaunchedEffect
        delay(SPOTIFY_CANVAS_CONTROLS_IDLE_MS)
        spotifyCanvasControlsOpen = false
    }

    // Returning from a subview, or regaining the TextureView after backgrounding,
    // is a fresh visit, so show the deck again before any optional countdown.
    LaunchedEffect(spotifyCanvasPresentation, lyricsOpen, queueOpen) {
        if (spotifyCanvasPresentation && !lyricsOpen && !queueOpen) {
            spotifyCanvasControlsOpen = true
        }
    }
    // A transition can begin while Canvas is standing alone. Restore and pin
    // the compact deck so both the outgoing and incoming song are identified;
    // normal tap/idle collapsing resumes as soon as the mix finishes.
    LaunchedEffect(spotifyCanvasPresentation, mixing) {
        if (spotifyCanvasPresentation && mixing) spotifyCanvasControlsOpen = true
    }
    // Whether the banner is the presentation at all: full-bleed is on, and there
    // is something to blow out. The collapse is deliberately *not* part of this:
    // the sleeve goes from banner to thumbnail as one movement, rather than the
    // banner waiting on a threshold and then dissolving into a finished
    // thumbnail — see `sleeveRect` down in the layout.
    val settlingToSquare = !fullBleedArt && pair?.selectedStill == true && heroIncomingStill != null
    val heroT = animateFloatAsState(
        targetValue = if (
            // Latched first, so a clip coming and going isn't listened for
            // once the banner has settled — see [heroSettled].
            heroMode && (heroSettled || coverLoaded() || canvasRendered) &&
                !settlingToSquare
        ) 1f else 0f,
        // Keep the ordinary sleeve at the square endpoint after promotion, too.
        animationSpec = if (settlingToSquare) snap() else tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "heroCanvas",
    )
    val spotifyChromeAlpha by animateFloatAsState(
        targetValue = if (!spotifyCanvasPresentation || spotifyCanvasControlsOpen) 1f else 0f,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "spotifyCanvasChrome",
    )
    // How tall that banner is, worked out down in the layout where the sleeve's
    // own geometry is known. Zero until the first measure, which is fine: there
    // is nothing to show that early either.
    var heroHeight by remember { mutableStateOf(0.dp) }
    var playerBounds by remember { mutableStateOf(IntSize.Zero) }
    var expandedSquare by remember { mutableStateOf(Rect.Zero) }
    // The bottom of a top-aligned, contained clip in the full-player view.
    // Use measured pixels and the decoded display aspect, never screen constants.
    fun canvasBottom(aspect: Float): Dp =
        if (aspect > 0f && aspect < 1f && playerBounds.width > 0 && playerBounds.height > 0) {
            val viewAspect = playerBounds.width.toFloat() / playerBounds.height
            val videoHeight = if (aspect >= viewAspect) playerBounds.width / aspect
                else playerBounds.height.toFloat()
            with(density) { videoHeight.toDp() }
        } else 0.dp
    // For the mounted clip — see [heroClipMounted].
    val clipBottom = if (clipPortrait) canvasBottom(canvasAspect) else 0.dp
    // Match the old hero's fade height in physical pixels, not its much larger
    // percentage of a portrait video. The mask ends at the real video bottom.
    fun clipFadeFraction(bottom: Dp): Float = if (bottom > 0.dp) {
        (heroHeight.value * heroFadeFraction / bottom.value).coerceIn(0f, 1f)
    } else 0f
    val statusBarTop = stableStatusBarInsets().asPaddingValues().calculateTopPadding()
    // What sits between the status bar and the artwork: the drag strip. Read
    // in three places — the strip itself,
    // the scrim drawn over it and the banner's own height — which all have to
    // agree or the artwork and the credits under it move.
    val topStrip = DISMISS_STRIP_HEIGHT

    // The band of the player a vertical drag belongs to rather than to whatever
    // is under it: from the top of the artwork to the bottom of the credits, in
    // root coordinates. Everything in between is one block — the full sleeve
    // with the title and artist beneath it — and a drag on it closes the player
    // downwards and opens the queue upwards.
    //
    // Read off the layout rather than recomputed, so it stays the block's own
    // shape whatever the screen: a height-bound sleeve on a tablet, a full-bleed
    // banner on a phone.
    //
    // Only ever the *expanded* block, though. Once a panel is up the band is not
    // this pair at all but the header, worked out from the state instead — see
    // the gesture below. The two edges do travel with the sleeve as it collapses,
    // which reads like the band could simply follow them the whole way, and that
    // is exactly what went wrong: the sleeve takes [QUEUE_TRAVEL_MS] to get
    // there, and for that whole half second the queue was already listed and
    // scrollable underneath a band still lying across it. A drag on a row came
    // out as the player closing.
    //
    // Bare numbers rather than a rect: the band runs the full width of the
    // player either way, and on a height-bound sleeve the bare backdrop down
    // each side of it should close the player too — it is part of the same
    // gesture, and a hole there would be a strip the finger mysteriously
    // slides off.
    //
    // Both start at zero, which is a band with no height and so no hole at all
    // until the first layout pass. There is nothing on screen to drag then
    // either.
    var dismissBandTop by remember { mutableFloatStateOf(0f) }
    var dismissBandBottom by remember { mutableFloatStateOf(0f) }
    // The suppressing Column's own coordinates, to put a pointer's local
    // position into the same space as the two edges above.
    var dismissBandSpace by remember { mutableStateOf<LayoutCoordinates?>(null) }

    // Where the caption above the credits leads: the party for a track someone
    // else queued, the queue itself for a queue-built session, and otherwise
    // back to the album or playlist the session was started from.
    val openPlaybackOrigin: () -> Unit = {
        if (playedBy != null) {
            onListenTogether()
        } else if (song.playbackSourceType == PlaybackSourceType.QUEUE) {
            queueOpen = true
            closeLyrics()
        } else {
            onOpenPlaybackSource()
        }
    }

    // Horizontal fling skips tracks. The portrait player hangs it on the whole
    // screen, the landscape one on the sleeve alone — the right column there is
    // full of horizontal sliders and a lyric list that should not be one stray
    // sideways drag away from changing the song.
    val defaultCoverSwipe = rememberDefaultCoverSwipeState(
        song = song,
        queue = queue,
        queueIndex = queueIndex,
        hasPrevious = hasPrevious,
        hasNext = hasNext,
        animate = !reduceAnimation && !videoPresentation,
        artPx = artPx,
        prefetch = !layoutPreview && !videoPresentation,
    )
    // Pre-warm palette accent, mesh, and 64px full-blur backdrops for next & previous tracks
    // in a single 120px software decode so all 3 skins crossfade gradients on frame 0.
    val prewarmNextRawUrl = rememberRemoteArtworkUrl(defaultCoverSwipe.nextSong)
    val prewarmPrevRawUrl = rememberRemoteArtworkUrl(defaultCoverSwipe.previousSong)
    val prewarmContext = coil3.compose.LocalPlatformContext.current
    LaunchedEffect(prewarmContext, prewarmNextRawUrl, prewarmPrevRawUrl, artPx, layoutPreview, videoPresentation, layout) {
        if (layoutPreview || videoPresentation) return@LaunchedEffect
        // Let the current track's transition animation finish before using CPU for neighbor prewarm.
        delay(350L)
        val needFullBlur = layout == NowPlayingLayout.DEFAULT
        if (prewarmNextRawUrl != null) {
            prewarmTrackBackdrop(prewarmContext, prewarmNextRawUrl, artPx, includeFullBlur = needFullBlur)
        }
        if (prewarmPrevRawUrl != null) {
            prewarmTrackBackdrop(prewarmContext, prewarmPrevRawUrl, artPx, includeFullBlur = needFullBlur)
        }
    }

    val startInfoDrag by rememberUpdatedState {
        infoTransition.beginDrag(
            song = song,
            next = songInfoNeighbour(queue, queueIndex, next = true, available = hasNext && !controlsLocked),
            // Freeze the preview decision for this gesture, not the transport's
            // existing release-time restart decision.
            previous = songInfoNeighbour(
                queue, queueIndex, next = false,
                available = !controlsLocked && !previousRestarts(),
            ),
        )
    }
    val releaseInfoDrag by rememberUpdatedState { total: Float ->
        val crossed = total <= -swipeThreshold || total >= swipeThreshold
        when {
            controlsLocked -> {
                defaultCoverSwipe.swipe.end(0f, 0f, null, reduceAnimation) {}
                infoTransition.cancelDrag()
                if (crossed) onBlockedControl()
            }
            total <= -swipeThreshold -> {
                defaultCoverSwipe.swipe.end(-1f, 0f, defaultCoverSwipe.nextSong, reduceAnimation) {}
                haptics.play(Haptic.SkipNext)
                infoTransition.finishDrag(
                    next = true, currentSong = currentPlaybackSong, canSlide = { true }, action = onNext,
                )
            }
            total >= swipeThreshold -> {
                val restarts = previousRestarts()
                defaultCoverSwipe.swipe.end(
                    if (restarts) 0f else 1f, 0f,
                    if (restarts) null else defaultCoverSwipe.previousSong, reduceAnimation,
                ) {}
                haptics.play(Haptic.SkipPrevious)
                infoTransition.finishDrag(
                    next = false, currentSong = currentPlaybackSong,
                    canSlide = { !previousRestarts() }, action = onPrevious,
                )
            }
            else -> {
                defaultCoverSwipe.swipe.end(0f, 0f, null, reduceAnimation) {}
                infoTransition.cancelDrag()
            }
        }
    }
    val skipSwipeGesture = Modifier.pointerInput(showAudioPipeline, showCast, panelScrolling, controlsLocked, queueOpen) {
        if (showAudioPipeline || showCast || panelScrolling || queueOpen) return@pointerInput
        var total = 0f
        var acceptsDrag = false
        detectHorizontalDragGestures(
            onDragStart = {
                total = 0f
                acceptsDrag = startInfoDrag()
                if (acceptsDrag && !videoPresentation) defaultCoverSwipe.swipe.start()
            },
            onDragCancel = {
                if (!acceptsDrag) return@detectHorizontalDragGestures
                defaultCoverSwipe.swipe.end(0f, 0f, null, reduceAnimation) {}
                setSwipeOffset(0f)
                infoTransition.cancelDrag()
            },
            onDragEnd = {
                if (!acceptsDrag) return@detectHorizontalDragGestures
                releaseInfoDrag(total)
                setSwipeOffset(0f)
            },
            onHorizontalDrag = { _, delta ->
                if (!acceptsDrag) return@detectHorizontalDragGestures
                total += delta
                if (videoPresentation) {
                    // Damped: it's a hint, not a drag-to-position.
                    setSwipeOffset(total * 0.35f)
                } else {
                    val stride = defaultCoverSwipe.artworkWidthPx.coerceAtLeast(300f)
                    defaultCoverSwipe.swipe.drag(
                        delta = delta / stride,
                        canPrevious = !controlsLocked && !previousRestarts(),
                        canNext = !controlsLocked && hasNext,
                    )
                }
                infoTransition.dragBy(total)
            },
        )
    }

    // The scrubber's two halves, shared by both layouts so a drop point is held
    // the same way in each — see [PlayerScrub.pendingSeek].
    val scrubControlsLocked = rememberUpdatedState(controlsLocked)
    val onScrub: (Float) -> Unit = { fraction ->
        if (!scrubControlsLocked.value) PlayerPlatform.host.onAutoMixScrubIntent()
        scrub.drag(fraction)
    }
    val onScrubFinished: () -> Unit = {
        // On release only. Ticking the whole way along the bar turns a scrub
        // into a rattle, and the beat that matters is the one that says where
        // the playhead landed.
        haptics.play(Haptic.Select)
        scrub.release(onSeekFraction)
    }
    val playerPanelGestures = Modifier
        .onGloballyPositioned { dismissBandSpace = it }
        .pointerInput(showAudioPipeline, showCast, panelScrolling) {
            if (showAudioPipeline || showCast || panelScrolling) return@pointerInput
            awaitEachGesture {
                // Unconsumed on purpose, as the blanket version was:
                // the collapsed sleeve's own clickable — the way back
                // out of the queue — has taken the press by the time
                // an ancestor sees it.
                val down = awaitFirstDown(requireUnconsumed = false)
                val space = dismissBandSpace
                val y = space?.localToRoot(down.position)?.y
                    ?: down.position.y
                // A panel is up from the moment it is asked for to
                // the moment the sleeve has finished growing back —
                // never mind where the sleeve is in between.
                val panelUp = queueOpen || lyricsOpen ||
                    queueSlide.floatValue > 0.01f
                val bandTop: Float
                val bandBottom: Float
                if (panelUp) {
                    bandTop = space?.positionInRoot()?.y ?: 0f
                    bandBottom = bandTop +
                        (ART_BOX_TOP_PAD + portraitHeaderHeight).toPx()
                } else {
                    bandTop = dismissBandTop
                    bandBottom = dismissBandBottom
                }
                if (y >= bandTop && y <= bandBottom) {
                    if (!panelUp && !down.isConsumed) {
                        dragQueueIn(
                            down = down,
                            travel = bandBottom - bandTop -
                                portraitHeaderHeight.toPx(),
                            slide = queueSlide,
                            onHold = { queueDragging = it },
                            onSettle = { open ->
                                if (open != queueOpen) {
                                    haptics.play(
                                        if (open) Haptic.Expand else Haptic.Tap,
                                    )
                                    if (open) queueControlsOpen = true
                                    queueOpen = open
                                }
                                queueReleased++
                            },
                        )
                    }
                    return@awaitEachGesture
                }
                // A down already taken means the sheet grabbed it
                // while "settling" after a scroll (see
                // guardSheetFromContentTouches), and the guard is
                // about to hand it back to the list under the
                // finger. Holding it here would strand that list
                // mid-handback, and the list would never scroll.
                if (down.isConsumed) return@awaitEachGesture
                // What detectVerticalDragGestures does, minus the
                // callbacks: cross the slop, then hold the gesture
                // to the end so nothing downstream of the first
                // event reaches the sheet either.
                val drag = awaitVerticalTouchSlopOrCancellation(down.id) { change, _ ->
                    change.consume()
                }
                if (drag != null) verticalDrag(drag.id) { it.consume() }
            }
        }

    val onVolumeChange: (Float) -> Unit = volume::drag
    val onVolumeChangeFinished: () -> Unit = volume::release

    // Lyrics, output and queue, with the output name under them — the row both
    // layouts end on, and the only thing in the landscape player's left column
    // besides the sleeve.
    val openLayoutPicker = onOpenLayoutPicker?.takeIf { !lyricsOpen && !queueOpen && !fullVideoMode }?.let { open ->
        { haptics.play(Haptic.Select); open() }
    }
    val layoutHold = Modifier.openLayoutOnHold(openLayoutPicker)
    val playerActions: @Composable (Boolean) -> Unit = { compactToFit ->
        PlayerActionRow(
            lyricsOpen = lyricsOpen,
            queueOpen = queueOpen,
            shuffleEnabled = shuffleEnabled,
            repeatMode = repeatMode,
            autoplayEnabled = autoplayEnabled,
            onToggleLyrics = toggleLyrics,
            onToggleQueue = toggleQueue,
            onToggleShuffle = onToggleShuffle,
            onCycleRepeat = onCycleRepeat,
            onToggleAutoplay = onToggleAutoplay,
            onOpenOutput = openAudioOutput,
            compactToFit = compactToFit,
        )
        if (!(sideways && !fullscreenInPlace)) {
            Spacer(Modifier.height(if (compactPortrait) 8.dp else 18.dp))
            Box(
                modifier = Modifier.fillMaxWidth().height(20.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                OutputCaption(
                    accountName = accountName,
                    onOpenOutput = openAudioOutput,
                    onOpenMembers = openListenTogetherMembers,
                    isPlaying = isPlaying,
                )
            }
        }
    }

    // The drawers and dialogs the player raises over itself. Mounted beside
    // whichever layout is on screen, by [FrostedPlayerFrame] — they are
    // overlays over the player, not part of any shape of it.
    val playerOverlays: @Composable () -> Unit = {
        if (showVideoQuality) {
            VideoQualitySheet(
                hazeState = playerHaze,
                onDismiss = { showVideoQuality = false },
            )
        }
        if (showAudioOutput) {
            AudioOutputSheet(
                hazeState = playerHaze,
                accountName = accountName,
                onDismiss = { showAudioOutput = false },
                onOpenPipeline = {
                    showAudioOutput = false
                    showAudioPipeline = true
                },
                onOpenCast = { showCast = true },
                onListenTogether = {
                    showAudioOutput = false
                    onListenTogether()
                },
                castAllowed = song.localUri == null &&
                    !song.videoId.startsWith("content://") &&
                    !song.videoId.startsWith("file://"),
            )
        }
        if (showLyricsProviders) {
            LyricsProviderSheet(
                hazeState = playerHaze,
                currentSource = lyricsSource,
                states = lyricsProviderStates,
                onSelect = onSelectLyricsProvider,
                onDismiss = { showLyricsProviders = false },
            )
        }
        if (showAudioPipeline) {
            AudioPipelineDialog(
                hazeState = playerHaze,
                isPlaying = isPlaying,
                onDismiss = { showAudioPipeline = false },
            )
        }
        if (showCast) {
            PlayerPlatform.host.CastDialog(
                hazeState = playerHaze,
                onDismiss = { showCast = false },
            )
        }
        if (showListenTogetherMembers) {
            ListenTogetherMembersSheet(
                hazeState = playerHaze,
                onDismiss = { showListenTogetherMembers = false },
                onManage = {
                    showListenTogetherMembers = false
                    onListenTogether()
                },
            )
        }
        if (lyricsOffsetOpen) {
            LyricsOffsetSheet(
                songId = song.videoId,
                lyrics = lyrics.orEmpty(),
                isPlaying = isPlaying && position.advancing,
                currentPositionMs = { position.positionMs },
                hazeState = playerHaze,
                onDismiss = onDismissLyricsOffset,
            )
        }
        lyricsShare?.let { request ->
            PlayerPlatform.host.LyricsShareSheet(
                hazeState = playerHaze,
                request = request,
                onDismiss = { lyricsShare = null },
            )
        }
        MixViewOverlay(hazeState = playerHaze)
    }

    // A landscape window — a tablet, or a phone on its side — takes an entirely
    // different shape from the portrait player below: two columns rather than
    // one, see [landscapePlayerAvailable] and [LandscapePlayerLayout].
    //
    // A separate branch rather than something woven into the layout below:
    // the portrait player's collapsing sleeve, hero banner and vertical drag
    // gesture exist to let one tall column be the player, the lyrics and the
    // queue in turn, and in landscape none of them has anything to do — the
    // sleeve never has to get out of anything's way.
    val landscape = sideways
    // Tablet-sized players use the full-cover blur in all three states, and so
    // does the phone under the simple theme — see the backdrop.
    val tabletArtworkBackdrop = tabletSizedPlayer(windowWidth)
    // Owned by the song-level player composition, not by any one screen state.
    // Opening lyrics/queue, and rotating into or out of landscape, therefore
    // reuse the same tiny pre-blurred bitmap instead of running a screen-sized
    // effect.
    val ambient = rememberAutoMixAmbient(coverEntry, remoteArt, artworkGate)
    val ambientBlurUrl = remoteArt ?: ambient.incoming?.resolvedUrl
    val blurSeed = ambient.incoming?.blur
    val blurSnapKey = rememberAmbientSnapKey(ambient.snapKey(blurSeed != null))
    val fullArtworkBlurImage = rememberFullArtworkBlurImage(
        imageUrl = ambientBlurUrl,
        artPx = artPx,
        seed = blurSeed,
        currentSelectionOnly = ambient.direct != null,
        prepare = playerTheme == PlayerTheme.SIMPLE || landscape || tabletArtworkBackdrop ||
            lyricsOpen || queueOpen || playerPrewarmStage >= 1,
    )
    val blurMix = ambient.mixFor(blurSeed != null)
    val heldBlurAvailable = remember(blurMix) {
        blurMix != null && (cachedFullArtworkBlur(blurMix.outgoingUrl) != null ||
            (coverEntry == blurMix.outgoing && fullArtworkBlurImage != null))
    }
    val blurAvailable = if (blurMix != null) heldBlurAvailable else
        ambient.direct != null || blurSeed != null || fullArtworkBlurImage != null
    // One movable Image node, not two backdrop call sites. Compose carries it
    // between the portrait and landscape players; only the cached bitmap
    // changes when the artwork preparation above completes for another song.
    val currentFullArtworkBlurImage = rememberUpdatedState(
        blurSeed ?: (if (ambient.cancelled) cachedFullArtworkBlur(ambientBlurUrl) else null) ?: fullArtworkBlurImage,
    )
    val currentBlurMix = rememberUpdatedState(blurMix)
    val currentBlurSnapKey = rememberUpdatedState(blurSnapKey)
    val currentBlurIsOutgoing = rememberUpdatedState(coverEntry == blurMix?.outgoing)
    val directBlur = rememberUpdatedState(ambient.direct != null)
    val fullArtworkBlurContent = remember {
        movableContentOf<Modifier> { backdropModifier ->
            key(currentBlurSnapKey.value) {
                FullArtworkBlurBackdrop(
                    currentFullArtworkBlurImage.value, backdropModifier,
                    currentBlurMix.value, currentBlurIsOutgoing.value,
                    immediate = directBlur.value,
                )
            }
        }
    }

    // Docking into the mini player — see [PlayerDock]. Both shapes of the
    // player take part: the portrait sleeve morphs into the cover (see the
    // sleeve), the landscape one is carried and scaled onto it (see
    // [landscapeDockPose]).
    val dock = LocalPlayerDock.current.takeUnless { layoutPreview }
    if (dock != null) {
        // Attached on first placement below rather than here: until then the
        // sheet's window may not have drawn anything, and the mini player's
        // cover is the only artwork on screen.
        DisposableEffect(dock) {
            onDispose { dock.attached = false }
        }
    }
    val dockFrame = remember { DockFrame() }
    // 1 with the player fully open, falling to 0 as the sheet reaches the mini
    // player. Held at 1 — the player exactly as it always was — with no dock,
    // no cover to dock into, or before the sheet's first placement has told
    // this where on screen it is.
    //
    // The sheet's fraction is read first and always, whatever comes of it: the
    // layout and draw blocks calling this are re-run only for the state they
    // read, and one that bailed out before reading it would never hear the
    // sheet move.
    val dockT: () -> Float = {
        if (dock == null) {
            1f
        } else {
            val open = dock.openFraction()
            if (dockFrame.anchor != null && dock.hasMiniArt()) open else 1f
        }
    }
    val docking: () -> Boolean = { dockT() < 1f }
    // The same, for composition: derived, so it recomposes the player twice a
    // trip — as the sheet leaves fully open and as it gets back — rather than
    // on each frame between.
    //
    // What it is for: a clip decoding behind the player while the artwork is
    // flying is work nobody can see — the player is fading out round it — and
    // it was costing frames of exactly the movement the eye is on. Paused for
    // the trip, as for the collapse into the lyrics or the queue; a paused
    // clip keeps its last frame, so nothing blinks.
    val dockMoving by remember { derivedStateOf { docking() } }
    // The rest of the player gets out of the way a little ahead of the artwork,
    // so the cover lands on the bar rather than on a ghost of the player.
    val dockFade: () -> Float = { ((dockT() - DOCK_FADE_LEAD) / (1f - DOCK_FADE_LEAD)).coerceIn(0f, 1f) }
    val clipTransitionAlpha: () -> Float = { (1f - 2f * p()).coerceIn(0f, 1f) * dockFade() }

    // The clip's own frame, standing in for it while the sleeve moves — so
    // opening, closing, and collapsing into the lyrics or the queue carry
    // the frame that was on screen rather than swapping to the still cover
    // and back. The clip already holds still for each of these; this is a copy
    // of that held frame, taken as it pauses (see [CanvasArtworkPlayer]'s
    // captureStill) and drawn by the sleeve, which is what actually moves.
    // Kept across the player closing, so the next open starts on it and the
    // clip is started from the same point, taking over unseen when it paints.
    //
    // Not for a full-screen Spotify Canvas: the sleeve is not where that is.
    //
    // Everything below is read where it is drawn, laid out or handed to the
    // clip's view, never here in composition: a still lands a few frames into
    // the movement, and reading it here would recompose this whole screen in
    // the middle of it.
    // The song's clip, not the banner's mounted player: that one is let go of
    // once the lyrics or the queue are up, and the header thumbnail they leave
    // is the still too.
    val stillClip = canvas?.takeIf { !clipFullscreen }
    val stillUrl = stillClip?.url
    fun still(): CanvasStill? = CanvasStills.current?.takeIf { it.url == stillUrl }
    // The moves the still is for. Not the drawers and popups, under which the
    // clip pauses but nothing moves.
    val stillMoving = collapseStarted || dockMoving || lyricsOpen || queueOpen || queueDragging
    val queueArtworkMoving by remember { derivedStateOf { queueSlide.floatValue > 0f } }
    val gestureArtwork = dockMoving || (!lyricsOpen && (queueDragging || queueOpen || queueArtworkMoving))
    val gesturePair = pair?.takeIf { it.usesGestureSleeve(gestureArtwork) }

    fun captureStandby(clip: CanvasArtwork): Boolean {
        val tracks = pair ?: return false
        return gestureArtwork && !collapseDone && tracks.incomingClip?.url == clip.url &&
            tracks.incomingReady && tracks.gestureIncoming == null
    }

    fun retainGestureStill(clip: CanvasArtwork, standby: Boolean, image: ImageBitmap?, position: Long) {
        val tracks = pair ?: return
        if (image == null || canvasPair.visual !== tracks) return
        val still = CanvasStill(clip.url, image, position)
        if (standby) {
            if (tracks.incomingClip?.url == clip.url && tracks.incomingReady) tracks.gestureIncoming = still
        } else if (tracks.pinnedClip?.url == clip.url) {
            tracks.gestureOutgoing = still
        }
    }

    // In-place promotion keeps the existing decoder. If the gesture is still
    // held, hand its last frame to the ordinary current-clip still path.
    SideEffect {
        val captured = promotedCanvas?.gestureIncoming ?: return@SideEffect
        if (gestureArtwork && captured.url == stillUrl) {
            CanvasStills.current = captured
            CanvasStills.fresh = true
        }
        promotedCanvas.gestureIncoming = null
    }
    // The hero TextureView sits behind the control/sleeve subtree. Move only the
    // frozen still pixels below that host; the live slot stays where it will be promoted.
    val staticHeroUnderlay = autoMixFrames?.takeIf { frames ->
        pair?.liveIncoming == true && pair.pinnedClip == null && frames.generation == pair.generation &&
            !canvasRetiring && !stillMoving && !overlayOpen.value &&
            (if (heroMode) heroHeight > 0.dp else incomingFullWindow && !expandedSquare.isEmpty)
    }?.base
    // Whether the still is on screen in the clip's place: while it moves, and
    // until the clip has painted the same frame again.
    fun stillTakesOver(): Boolean = still() != null && CanvasStills.fresh &&
        (collapseStarted || dockMoving || lyricsOpen || queueOpen || queueDragging || !canvasRendered)
    // A portrait still is the clip's whole picture, not the banner's square:
    // top-aligned across the player's width, as the clip is contained, and as
    // tall. Read off the still, which is there before a reopened clip knows
    // its own shape.
    fun stillBottomPx(): Float {
        val image = still()?.image ?: return 0f
        if (!heroMode || image.width >= image.height || playerBounds.width <= 0) return 0f
        return minOf(playerBounds.width * image.height / image.width.toFloat(), playerBounds.height.toFloat())
    }
    // The clip's dissolve, held at the banner's height in pixels — see [clipFadeFraction].
    fun sleeveStillBottomPx(): Float = if (heroIncomingStill != null || gesturePair != null) 0f else stillBottomPx()
    fun stillFadeFraction(): Float {
        val bottom = sleeveStillBottomPx()
        if (bottom <= 0f) return heroFadeFraction
        return (with(density) { heroHeight.toPx() } * heroFadeFraction / bottom).coerceIn(0f, 1f)
    }
    // Where a clip starts, read once as it mounts — see each — from its still,
    // so the first frame it paints is the one already on screen.
    fun stillAtMount(): CanvasStill? = Snapshot.withoutReadObservation { still() }
    val onStillCaptured: (ImageBitmap?, Long) -> Unit = { image, position ->
        val url = stillClip?.url
        if (image != null && url != null) {
            CanvasStills.current = CanvasStill(url, image, position)
            CanvasStills.fresh = true
        } else {
            CanvasStills.current = null
        }
    }
    val onClipResumed: () -> Unit = { CanvasStills.fresh = false }
    // The sleeve, drawn over the faded player while it docks — see the sleeve.
    val sleeveLayer = rememberGraphicsLayer()

    // The player's own end of the docking, for whichever shape it takes: where
    // it sits on screen, the fade, and the artwork drawn over that fade.
    val dockHost: Modifier = Modifier
        .then(
            if (dock != null) {
                Modifier.onGloballyPositioned { coordinates ->
                    dockFrame.host = coordinates
                    // Where the player would be fully open, on screen: its
                    // position now, less the sheet's offset that placed it
                    // there. Constant for the life of the sheet, and that
                    // plus the offset of any later frame is where the
                    // player is in that frame.
                    //
                    // Measured once, and again only if the player's size
                    // changes: this is called on every frame the sheet
                    // moves, with the same answer each time. Measuring it
                    // each time also walked the artwork back and forth by a
                    // pixel, the sheet rounding its offset its own way.
                    if (dockFrame.anchor != null && dockFrame.anchorFor == coordinates.size) {
                        return@onGloballyPositioned
                    }
                    val offset = dock.offset() ?: return@onGloballyPositioned
                    dockFrame.anchorFor = coordinates.size
                    dockFrame.anchor = coordinates.positionOnScreen() - Offset(0f, offset.toInt().toFloat())
                    if (!alternateLayout && !dock.attached) dock.attached = true
                }
            } else {
                Modifier
            },
        )
        // Outside the fade below, so the artwork is the one thing on the
        // player that doesn't fade on its way to the bar. Drawn on top of
        // everything while it travels, as the one thing still moving.
        .drawWithContent {
            drawContent()
            if (docking() && !alternateLayout) {
                translate(dockFrame.portalLeft, dockFrame.portalTop) {
                    val portalScale = dockFrame.portalScale
                    scale(portalScale, portalScale, pivot = Offset.Zero) { drawLayer(sleeveLayer) }
                }
            }
        }
        // Never quite zero while docking. A layer at alpha 0 is skipped
        // outright, children and all — and the sleeve records itself for
        // the draw above from inside it, so for the last stretch of the
        // way home the cover went on being drawn from a stale recording,
        // bigger and higher than the bar's. One step of 255 is nothing to
        // look at and keeps the subtree drawing.
        .graphicsLayer { alpha = if (docking() && !alternateLayout) dockFade().coerceAtLeast(DOCK_FADE_FLOOR) else 1f }

    // The ⋯ menu's frost for the drawers and popups over the player — see
    // [FrostedPlayerFrame], which records the player for it and draws them
    // beside it. None under "reduce dynamic blur": the panels go opaque, and a
    // recording nothing reads is the cost that setting exists to remove.
    val reportLiveCanvas by rememberUpdatedState(onLiveCanvasChanged)
    LaunchedEffect(spotifyCanvasPresentation) { reportLiveCanvas(spotifyCanvasPresentation) }
    DisposableEffect(Unit) { onDispose { reportLiveCanvas(false) } }
    val frostOff by PlayerSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val frost = if (frostOff) null else PlayerPlatform.host.rememberPlayerFrost()
    val plainInk = disableBlendEffects
    CompositionLocalProvider(LocalPlayerAccent provides if (plainInk) Color.White else trackAccent) {
    FrostedPlayerFrame(
        modifier = modifier,
        // Off where a music video is the backdrop: it can go bright under the
        // controls. On over a Canvas: the controls only show with its dim and
        // glass deck up, so the glyphs blend into the blurred, darkened clip.
        // And off everywhere with "Disable blend effects".
        chrome = !plainInk && !videoFullscreen,
        softened = !spotifyCanvasPresentation &&
            (playerTheme == PlayerTheme.DEFAULT || playerTheme == PlayerTheme.LEGACY),
        frost = frost,
        live = spotifyCanvasPresentation,
        // Not the host's ⋯ menu: that takes its own still, of everything.
        overlayOpen = { overlayOpen.value && !currentMenuOpen() },
        overlays = playerOverlays,
    ) {
        val embeddedLyrics: @Composable (Boolean, (Boolean) -> Unit) -> Unit = { active, onScroll ->
            LandscapeLyricsPane(
                hasLyrics = lyricsTranslation.displayedLyrics.isNotEmpty(),
                placeholder = if (lyricsUnavailable) {
                    stringResource(Res.string.lyrics_not_available)
                } else {
                    lyricsLoadingText
                },
                status = lyricsTranslation.status,
                onStatusClick = { showLyricsProviders = true },
                picking = lyricPicker.picking,
                pickBar = {
                    LyricsPickBar(
                        shareEnabled = lyricPicker.picks.isNotEmpty() &&
                            !lyricPicker.overBudget,
                        onCancel = lyricPicker.cancel,
                        onShare = lyricPicker.share,
                        hazeState = queueHaze,
                    )
                },
                romanizationToggle = {
                    RomanizationToggleButton(
                        state = lyricsTranslation.romanizationState,
                        showingRomanization = lyricsTranslation.showingRomanization,
                        enabled = !lyrics.isNullOrEmpty(),
                        onClick = lyricsTranslation.toggleRomanization,
                    )
                },
                translationToggle = {
                    TranslationToggleButton(
                        state = lyricsTranslation.translationState,
                        showingTranslation = lyricsTranslation.showingTranslation,
                        enabled = !lyrics.isNullOrEmpty(),
                        onClick = lyricsTranslation.toggleTranslation,
                    )
                },
            ) { panelModifier ->
                LyricsTranslationMotion(
                    trigger = lyricsTranslation.transition,
                    reduceMotion = lyricsTranslation.reduceMotion,
                    modifier = panelModifier,
                ) { particleProgress ->
                    LyricsPanel(
                        lines = lyrics.orEmpty(),
                        subLines = lyricsTranslation.subLines,
                        trackKey = song.videoId,
                        playhead = lyricsPlayhead,
                        looking = !lyricsUnavailable,
                        isPlaying = isPlaying && position.advancing,
                        active = active,
                        onSeekToLine = seekToLyric,
                        controlsOpen = if (alternateLayout && !sideways) lyricsControlsOpen else true,
                        onRevealControls = { if (alternateLayout && !sideways) lyricsControlsOpen = true },
                        onHideControls = { if (alternateLayout && !sideways) lyricsControlsOpen = false },
                        translationProgress = particleProgress,
                        canPick = lyricsShareEnabled,
                        picking = lyricPicker.picking,
                        picked = lyricPicker.picks,
                        onPickLine = lyricPicker.pick,
                        onTogglePick = lyricPicker.toggle,
                        centerFocus = true,
                        onScrollingChange = onScroll,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        val embeddedQueue: @Composable (Boolean, (Boolean) -> Unit) -> Unit = { active, onScroll ->
            InlineQueue(
                queue = queue,
                currentIndex = queueIndex,
                autoplayEnabled = autoplayEnabled,
                autoplayMode = autoplayMode,
                onAutoplayModeChange = onAutoplayModeChange,
                controlsLocked = controlsLocked || !active,
                hazeState = queueHaze,
                onJumpTo = onJumpTo,
                onRemove = onRemoveFromQueue,
                onMove = onMoveInQueue,
                onClear = onClearQueue,
                onSongMenu = onQueueSongMenu,
                onDragActiveChange = onQueueDragActiveChange,
                onSwipeToQueue = onQueueSwipeToQueue,
                gesturesEnabled = active && queueOpen && !lyricsOpen && !queueDragging,
                undoNotice = queueUndoNotice,
                selection = queueSelection,
                onBulkAction = onQueueBulkAction,
                onRemoveSelected = onQueueRemoveEntries,
                onAddAllToPlaylist = onQueueAddAllToPlaylist,
                collapsePlayerOnScroll = alternateLayout && !sideways && active,
                onRevealPlayer = { if (!queueSelection.active) queueControlsOpen = true },
                onHidePlayer = { queueControlsOpen = false },
                onScrollingChange = onScroll,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (videoFullscreen) {
            val versionAligning by PlayerSettings.versionAlignmentInProgress.collectAsStateWithLifecycle()
            val transitionWindow by PlayerSettings.smartTransitionWindow.collectAsStateWithLifecycle()
            Box(modifier = Modifier.fillMaxSize().then(dockHost)) {
                FullscreenVideoPlayer(
                    song = song,
                    pictureId = pictureId.takeIf { videoMode },
                    status = videoStatus,
                    showArtworkUntilReady = fullVideoMode,
                    isPlaying = isPlaying,
                    artRequest = art.request,
                    rendered = videoRendered,
                    onRenderedChanged = { videoRendered = it },
                    onExitFullscreen = {
                        exitFullscreen()
                        if (fullVideoMode) onExitVideoMode()
                    },
                    onOpenQuality = { showVideoQuality = true },
                    scrubber = {
                        PlayerScrubber(
                            shown = shown,
                            durationMs = durationMs,
                            loading = versionAligning || audioVersionSwitching,
                            mixing = mixing && !scrub.scrubbing,
                            transitionWindow = transitionWindow
                                ?.takeIf { !scrub.scrubbing && it.end > it.start }
                                ?.let { it.start..it.end },
                            onScrub = onScrub,
                            onScrubFinished = onScrubFinished,
                        ) {
                            PlaybackQualityLabel(
                                song = song,
                                isLoading = isLoading,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(horizontal = 8.dp),
                            )
                        }
                    },
                    transport = {
                        TransportRow(
                            isPlaying = isPlaying,
                            isLoading = isLoading || audioVersionSwitching,
                            previousEnabled = !controlsLocked && (hasPrevious || pastRestartPoint),
                            nextEnabled = !controlsLocked && hasNext,
                            onPrevious = onPrevious,
                            onPlayPause = onPlayPause,
                            onNext = onNext,
                            compact = true,
                        )
                    },
                )
            }
        } else if (alternateLayout) {
            Box(Modifier.fillMaxSize().then(dockHost)) {
                AlternateNowPlaying(
                    layout = layout,
                    song = song,
                    previousSong = queue.getOrNull(queueIndex - 1).takeIf { queueIndex > 0 && hasPrevious },
                    nextSong = queue.getOrNull(queueIndex + 1).takeIf { queueIndex >= 0 && hasNext },
                    durationMs = durationMs,
                    artwork = art.request.takeIf { remoteArt != null },
                    artworkUrl = remoteArt,
                    artPx = artPx,
                    isPlaying = isPlaying,
                    isLoading = isLoading || audioVersionSwitching,
                    liked = likeStatus == LikeStatus.LIKE,
                    previousEnabled = !controlsLocked && (hasPrevious || pastRestartPoint),
                    nextEnabled = !controlsLocked && hasNext,
                    canSeek = durationMs > 0L && !controlsLocked,
                    shown = shown,
                    onScrub = onScrub,
                    onScrubFinished = onScrubFinished,
                    onScrubCanceled = scrub::cancel,
                    onFavorite = onToggleLike,
                    onPrevious = onPrevious,
                    onSwipePrevious = onSwipePrevious,
                    onPlayPause = onPlayPause,
                    onNext = onNext,
                    onMenu = onOpenMenu,
                    onOpenPicker = openLayoutPicker,
                    reduceAnimation = reduceAnimation,
                    artworkBackdrop = accentTarget,
                    recordPalette = resolvedAccent ?: Color.Unspecified,
                    statusScrimAlpha = artworkStatusScrimAlpha,
                    pane = when {
                        lyricsOpen -> PlayerPane.Lyrics
                        queueOpen -> PlayerPane.Queue
                        else -> PlayerPane.Main
                    },
                    lyricsPane = { active -> embeddedLyrics(active) { lyricsScrolling = it } },
                    queuePane = { active -> embeddedQueue(active) { queueScrolling = it } },
                    deckVisible = !lyricPicker.picking &&
                        (!lyricsOpen || lyricsControlsOpen) &&
                        (!queueOpen || (queueControlsOpen && !queueSelection.active)),
                    deckReveal = playerDeckReveal,
                    controlsLocked = controlsLocked,
                    onBlockedControl = onBlockedControl,
                    panelGestures = playerPanelGestures,
                    onArtworkBand = { bounds ->
                        dismissBandTop = bounds.top
                        dismissBandBottom = bounds.bottom
                    },
                    queuePreview = if (queueDragging) ({ queueSlide.floatValue }) else null,
                    onDismissPane = { queueSelection.clear(); queueOpen = false; closeLyrics() },
                    playbackOrigin = if (hideSongStatus) null else playbackOriginText(song, playedBy),
                    onOpenPlaybackOrigin = openPlaybackOrigin,
                    onOpenAlbum = onOpenAlbum,
                    onOpenArtist = onOpenArtist,
                    spinRecord = wantsPlayback,
                    dock = dock,
                    lyrics = {
                        key(song.videoId) {
                            if (layout == NowPlayingLayout.POSTER) {
                                PosterLyricsSlot(
                                    spotlightLines = (if (lyricsTranslation.subLines != null) lyrics.orEmpty() else lyricsTranslation.displayedLyrics)
                                        .takeIf { syncedLyricsEnabled }.orEmpty(),
                                    spotlightSubLines = lyricsTranslation.subLines.takeIf { syncedLyricsEnabled },
                                    subAlpha = if (lyricsTranslation.showingRomanization) 0.74f else 0.56f,
                                    displayedLines = lyricsTranslation.displayedLyrics,
                                    syncedLyricsEnabled = syncedLyricsEnabled,
                                    hideLyricsPreview = hideLyricsPreview,
                                    title = song.title,
                                    trackKey = song.videoId,
                                    playhead = lyricsPlayhead,
                                    isPlaying = isPlaying && position.advancing,
                                    lyricsUnavailable = lyricsUnavailable,
                                    loadingText = lyricsLoadingText,
                                    onOpenLyrics = openLyrics,
                                    titleTargetCoords = LocalPosterTitleTarget.current,
                                    landscape = sideways,
                                )
                            } else if (syncedLyricsEnabled && !hideLyricsPreview) {
                                CurrentLyricStrip(
                                    lines = lyricsTranslation.displayedLyrics,
                                    trackKey = song.videoId,
                                    playhead = lyricsPlayhead,
                                    isPlaying = isPlaying && position.advancing,
                                    lyricsUnavailable = lyricsUnavailable,
                                    loadingText = lyricsLoadingText,
                                    onClick = openLyrics,
                                    verticalNudge = 0.dp,
                                )
                            }
                        }
                    },
                    volume = if (hideVolumeBar) null else {
                        { VolumeRow({ volume.level.value }, onVolumeChange, onVolumeChangeFinished) }
                    },
                    quality = { PlaybackQualityLabel(song = song, isLoading = isLoading, reserveSpace = true) },
                    actions = playerActions,
                    landscape = sideways,
                    onToggleRotate = onToggleRotate,
                    videoAspect = videoAspectState.value,
                    video = if (videoPresentation) {
                        {
                            Box(Modifier.fillMaxSize()) {
                                if (!videoRendered || !videoMode) {
                                    LayoutArtwork(art.request.takeIf { remoteArt != null }, Modifier.fillMaxSize())
                                }
                                if (videoMode) {
                                    MusicVideoSurface(
                                        videoId = pictureId,
                                        fit = true,
                                        onRenderedChanged = { videoRendered = it },
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                VideoCornerControls(
                                    fullscreen = false,
                                    onToggleFullscreen = enterFullscreen,
                                    onOpenQuality = { showVideoQuality = true },
                                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                                )
                                if (videoStatus != null) {
                                    Text(
                                        videoStatus,
                                        color = Color.White,
                                        modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp),
                                    )
                                }
                            }
                        }
                    } else null,
                )
            }
        } else if (landscape) {
            // Paused always wins outright over a scrub in progress — see
            // [ARTWORK_PAUSE_SHRINK_SCALE]. Keep video mode unscaled.
            val landscapeArtScale by animateFloatAsState(
                targetValue = when {
                    videoPresentation -> ARTWORK_EXPANDED_SCALE
                    !isPlaying -> ARTWORK_PAUSE_SHRINK_SCALE
                    scrub.scrubbing -> ARTWORK_DRAG_SHRINK_SCALE
                    else -> ARTWORK_EXPANDED_SCALE
                },
                animationSpec = tween(durationMillis = ARTWORK_SCALE_DURATION_MS, easing = ArtworkScaleEasing),
                label = "landscapeArtworkScale",
            )
            val versionAligning by PlayerSettings.versionAlignmentInProgress.collectAsStateWithLifecycle()
            val transitionWindow by PlayerSettings.smartTransitionWindow.collectAsStateWithLifecycle()
            val panelOpen = lyricsOpen || queueOpen

            // Where the sleeve is drawn this frame on its way to or from the mini
            // player's cover, or null when it can't be worked out.
            //
            // Unlike the portrait sleeve, this one keeps its layout and is carried:
            // it is square and so is the cover, so a move and a scale take it the
            // whole way, with nothing about the picture's crop to re-lay out. It
            // rides as much of the sheet's travel as it can without passing the
            // cover — the same share, for the same reason, as the portrait
            // sleeve's `dockRide`.
            fun landscapeDockPose(): LandscapeDockPose? {
                if (dock == null) return null
                val anchor = dockFrame.anchor ?: return null
                val host = dockFrame.host?.takeIf { it.isAttached } ?: return null
                val sleeve = dockFrame.landscapeArt?.takeIf { it.isAttached } ?: return null
                val offset = (dock.offset() ?: return null).toInt().toFloat()
                if (sleeve.size.width <= 0) return null
                val open = Rect(
                    offset = anchor + host.localPositionOf(sleeve, Offset.Zero),
                    size = Size(sleeve.size.width.toFloat(), sleeve.size.height.toFloat()),
                )
                val rect = dock.artworkInFlight(open) ?: return null
                // In the player's own pixels, where it sits this frame.
                return LandscapeDockPose(
                    left = rect.left - anchor.x,
                    top = rect.top - anchor.y - offset,
                    scale = rect.width / open.width,
                )
            }
            // The sleeve's corner as laid out, rounding off into the cover's as it
            // lands. Laid out at full size and drawn scaled, so asked for as the
            // radius that comes out right once it has been scaled.
            val landscapeArtShape: () -> Shape = {
                val t = dockT()
                if (dock == null || t >= 1f) {
                    dockFrame.cornerShape(LANDSCAPE_ART_CORNER)
                } else {
                    val scale = landscapeDockPose()?.scale?.takeIf { it > 0f } ?: 1f
                    dockFrame.cornerShape(lerp(dock.miniArtCorner(), LANDSCAPE_ART_CORNER, t) / scale)
                }
            }

            Box(modifier = Modifier.fillMaxSize().then(dockHost)) {
                LandscapePlayerLayout(
                    pane = when {
                        lyricsOpen -> PlayerPane.Lyrics
                        queueOpen -> PlayerPane.Queue
                        else -> PlayerPane.Main
                    },
                    artworkAspect = if (videoPresentation) videoAspectState.value.coerceIn(1.2f, 2.4f) else 1f,
                    background = { backgroundModifier ->
                        // The whole screen is the sheets' frost source: there is
                        // no full-bleed banner here to be it instead.
                        fullArtworkBlurContent(
                            backgroundModifier
                                .recordBackdrop(backdropLayer)
                                .then(
                                    if (frostOff) Modifier else Modifier
                                        .hazeSource(playerHaze)
                                        .hazeSource(queueHaze, zIndex = -1f),
                                ),
                        )
                    },
                    artwork = { artworkModifier ->
                        LandscapeArtwork(
                            art = art,
                            autoMixFrames = autoMixFrames,
                            artLoaded = coverLoaded(),
                            canvas = canvas,
                            canvasPair = pair,
                            canvasRendered = canvasRendered,
                            isPlaying = isPlaying,
                            onCanvasRenderedChange = { canvasSurfaceRendered = it },
                            hideCanvas = staticCanvasMix,
                            hiddenCanvasAlpha = { if (canvasRetiring) retiringCanvasAlpha() else 0f },
                            freezeCanvas = freezeOutgoingCanvas,
                            transitionAlpha = dockFade,
                            transitionStill = { still()?.image },
                            transitionStillVisible = { dockMoving && stillTakesOver() },
                            captureStill = dockMoving,
                            onStillCaptured = onStillCaptured,
                            onClipResumed = onClipResumed,
                            // A clip decoding behind a player on its way to the
                            // bar is work nobody sees — see [dockMoving].
                            pausedForTransition = dockMoving || overlayOpen.value,
                            sleeveShape = landscapeArtShape,
                            // Let go of on the way to the mini player, whose
                            // cover sits flat in its bar.
                            shadowFraction = dockT,
                            videoRendered = videoRendered && videoMode,
                            video = if (videoPresentation) {
                                {
                                    WhileShown({ !docking() }) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(Color.Black),
                                        ) {
                                            if (!videoRendered && (videoMode || fullVideoSearching)) {
                                                VideoLoadingBackdrop(Modifier.fillMaxSize())
                                            }
                                            if (videoMode) {
                                                MusicVideoSurface(
                                                    videoId = pictureId,
                                                    fit = !squareVideo,
                                                    onRenderedChanged = { videoRendered = it },
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            }
                                            if (!panelOpen) {
                                                VideoCornerControls(
                                                    fullscreen = false,
                                                    onToggleFullscreen = enterFullscreen,
                                                    onOpenQuality = { showVideoQuality = true },
                                                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                                                )
                                            }
                                            if (videoStatus != null) {
                                                Text(
                                                    videoStatus,
                                                    color = Color.White,
                                                    modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            } else null,
                            coverOffsetFraction = if (!videoPresentation) ({ if (docking()) 0f else defaultCoverSwipe.swipe.artworkOffset(song) }) else null,
                            prevCover = defaultCoverSwipe.previousRequest ?: defaultCoverSwipe.previousArt,
                            nextCover = defaultCoverSwipe.nextRequest ?: defaultCoverSwipe.nextArt,
                            prevKey = defaultCoverSwipe.previousSong?.swipeIdentity,
                            nextKey = defaultCoverSwipe.nextSong?.swipeIdentity,
                            modifier = artworkModifier
                                .onSizeChanged { defaultCoverSwipe.artworkWidthPx = it.width.toFloat() }
                                .then(
                                    if (dock != null) {
                                        Modifier.onGloballyPositioned { dockFrame.landscapeArt = it }
                                    } else {
                                        Modifier
                                    },
                                )
                                // While it docks the sleeve is drawn by the player
                                // itself, over everything and outside the player's
                                // fade — see [dockHost] — at the place and size
                                // [landscapeDockPose] gives it.
                                .drawWithContent {
                                    val pose = if (docking()) landscapeDockPose() else null
                                    if (pose != null) {
                                        dockFrame.portalLeft = pose.left
                                        dockFrame.portalTop = pose.top
                                        dockFrame.portalScale = pose.scale
                                        sleeveLayer.record { this@drawWithContent.drawContent() }
                                    } else {
                                        if (docking()) {
                                            // Nowhere to fly to this frame: the
                                            // portal draws nothing rather than a
                                            // stale copy.
                                            dockFrame.portalScale = 0f
                                        }
                                        drawContent()
                                    }
                                }
                                .then(skipSwipeGesture)
                                .graphicsLayer {
                                    // The paused shrink and the swipe nudge are
                                    // let go of on the way, as the portrait
                                    // sleeve's are: the cover does neither.
                                    val t = dockT()
                                    val scale = if (t >= 1f) landscapeArtScale else 1f + (landscapeArtScale - 1f) * t
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = if (t >= 1f) swipeSettle.value else swipeSettle.value * t
                                }
                                // With a panel up the sleeve is the way back to
                                // the player, as the portrait thumbnail is.
                                .clickable(
                                    enabled = panelOpen,
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    queueOpen = false
                                    closeLyrics()
                                },
                        ) {
                            // The stats belong to the player, not to the sleeve, so
                            // they leave it along with the rest of the player.
                            SleeveNerdStats(
                                song = song,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                                    // Faded with the player rather than flown with
                                    // the sleeve: the cover in the bar has none.
                                    .graphicsLayer { alpha = if (panelOpen) 0f else dockFade() },
                                bestPart = { BestPartPill(song, position, playerHaze, onSeek, overlayOpen = { overlayOpen.value }) },
                            )
                        }
                    },
                    actions = { playerActions(false) },
                    mainPane = { compact ->
                        LandscapeMainPane(
                            compact = compact,
                            caption = if (hideSongStatus) null else playbackOriginText(song, playedBy),
                            onOpenCaption = openPlaybackOrigin,
                            credits = {
                                LandscapeCredits(
                                    song = song,
                                    infoTransition = infoTransition,
                                    signedIn = signedIn,
                                    likeStatus = likeStatus,
                                    showRevertCue = showRevertCue,
                                    onToggleLike = onToggleLike,
                                    onOpenMenu = onOpenMenu,
                                    onOpenAlbum = onOpenAlbum,
                                    onOpenArtist = onOpenArtist,
                                    hazeState = playerHaze,
                                    overlayOpen = { overlayOpen.value },
                                )
                            },
                            lyricStrip = if (syncedLyricsEnabled && !hideLyricsPreview) {
                                {
                                    CurrentLyricStrip(
                                        lines = lyricsTranslation.displayedLyrics,
                                        trackKey = song.videoId,
                                        playhead = lyricsPlayhead,
                                        isPlaying = isPlaying && position.advancing,
                                        lyricsUnavailable = lyricsUnavailable,
                                        loadingText = lyricsLoadingText,
                                        onClick = openLyrics,
                                    )
                                }
                            } else {
                                null
                            },
                            scrubber = {
                                PlayerScrubber(
                                    shown = shown,
                                    durationMs = durationMs,
                                    loading = versionAligning || audioVersionSwitching,
                                    mixing = mixing && !scrub.scrubbing,
                                    transitionWindow = transitionWindow
                                        ?.takeIf { !scrub.scrubbing && it.end > it.start }
                                        ?.let { it.start..it.end },
                                    onScrub = onScrub,
                                    onScrubFinished = onScrubFinished,
                                ) {
                                    PlaybackQualityLabel(
                                        song = song,
                                        isLoading = isLoading,
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                            .padding(horizontal = 8.dp),
                                    )
                                }
                            },
                            transport = {
                                TransportRow(
                                    isPlaying = isPlaying,
                                    isLoading = isLoading || audioVersionSwitching,
                                    previousEnabled = !controlsLocked &&
                                        (hasPrevious || pastRestartPoint),
                                    nextEnabled = !controlsLocked && hasNext,
                                    onPrevious = onPrevious,
                                    onPlayPause = onPlayPause,
                                    onNext = onNext,
                                    compact = compact,
                                    animationsActive = !panelOpen,
                                )
                            },
                            volume = if (hideVolumeBar) {
                                null
                            } else {
                                {
                                    VolumeRow(
                                        value = { volume.level.value },
                                        onValueChange = onVolumeChange,
                                        onValueChangeFinished = onVolumeChangeFinished,
                                    )
                                }
                            },
                        )
                    },
                    lyricsPane = { embeddedLyrics(true) {} },
                    queuePane = { embeddedQueue(true) {} },
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { playerBounds = it }
                    .then(dockHost)
                    .background(Color.Black),
            ) {
                // Three themes, one rule between them: a full-screen Spotify Canvas
                // is its own backdrop until a panel opens.
                //
                // Simple: the blurred still cover the lyrics and queue use, under the
                // main player as well — square or portrait clip, or still art. The
                // banner and the clip each feather their own bottom edge into it.
                // It is one image blurred once per song off the main thread, so
                // nothing here is re-blurred while the player opens, closes or
                // collapses, or while a clip plays over it.
                //
                // Legacy mesh is the whole backdrop on every page, so the lyrics and
                // queue panels must not crossfade the blurred artwork over it.
                //
                // Default: the artwork's own mesh under the main player, with the
                // blurred cover fading in over it for the lyrics and queue, which
                // have no sleeve for a mesh to carry on from.
                val legacyMeshBackdrop = !tabletArtworkBackdrop && !spotifyCanvasPresentation &&
                    playerTheme == PlayerTheme.LEGACY
                val artworkMeshBackdrop = !tabletArtworkBackdrop && playerTheme == PlayerTheme.DEFAULT
                val fullArtworkBackdropAlpha by animateFloatAsState(
                    targetValue = if (
                        !legacyMeshBackdrop &&
                        (tabletArtworkBackdrop || blurAvailable) &&
                        (!spotifyCanvasPresentation || lyricsOpen || queueOpen) &&
                        (!artworkMeshBackdrop || lyricsOpen || queueOpen)
                    ) 1f else 0f,
                    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                    label = "fullArtworkBackdropCrossfade",
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .recordBackdrop(backdropLayer)
                        .then(if (frostOff) Modifier else Modifier.hazeSource(playerHaze, zIndex = -1f)),
                ) {
                    if (legacyMeshBackdrop) {
                        LegacyMeshBackdrop(
                            ambient = ambient,
                            entry = coverEntry,
                            imageUrl = remoteArt,
                            canvasFrame = { canvasFrame.takeIf { canvasOwnsAmbient } },
                            canvasKey = ambientCanvasKey,
                            trackKey = song.videoId,
                            modifier = Modifier
                                .then(if (!frostOff) Modifier.hazeSource(queueHaze, zIndex = -1f) else Modifier)
                                .graphicsLayer { alpha = 1f - fullArtworkBackdropAlpha },
                        )
                    }
                    if (artworkMeshBackdrop) {
                        PlayerMeshBackdrop(
                            artPx = artPx,
                            ambient = ambient,
                            entry = coverEntry,
                            trackKey = song.videoId,
                            imageUrl = remoteArt,
                            canvasFrame = { canvasFrame.takeIf { canvasOwnsAmbient } },
                            canvasKey = ambientCanvasKey,
                            modifier = if (!frostOff) Modifier.hazeSource(queueHaze, zIndex = -1f) else Modifier,
                            seamTarget = {
                                val stillBottom = stillBottomPx()
                                when {
                                    clipPortrait -> clipBottom
                                    stillBottom > 0f -> with(density) { stillBottom.toDp() }
                                    heroMode -> heroHeight
                                    else -> 0.dp
                                }
                            },
                            alpha = {
                                if (spotifyCanvasPresentation || fullArtworkBackdropAlpha >= 1f) 0f else 1f
                            },
                        )
                    }
                    fullArtworkBlurContent(
                        Modifier
                            .then(if (!frostOff) Modifier.hazeSource(queueHaze, zIndex = -1f) else Modifier)
                            .graphicsLayer { alpha = fullArtworkBackdropAlpha },
                    )
                }

                // Mount once, behind the controls. A known portrait aspect changes the
                // invisible view to full-player bounds before its first frame is shown.
                if ((heroMode && heroHeight > 0.dp) || incomingFullWindow || clipFullscreen) {
                    val standbyClip = pair?.incomingClip?.takeIf { !(lyricsOpen || queueOpen) || !collapseDone }
                    val matchedLiveHero = pair?.liveOutgoing == true && pair.liveIncoming &&
                        sharesHeroRevealFootprint(clipFullscreen, incomingFullWindow, canvasAspect, pair.incomingAspect)
                    if (staticHeroUnderlay != null && pair != null) {
                        val frame = if (heroMode) Modifier.fillMaxWidth().height(heroHeight) else Modifier.layout { measurable, constraints ->
                            val rect = expandedSquare
                            val placeable = measurable.measure(Constraints.fixed(rect.width.roundToInt(), rect.height.roundToInt()))
                            layout(constraints.maxWidth, 0) { placeable.place(rect.left.roundToInt(), rect.top.roundToInt()) }
                        }
                        DecodedCover(
                            staticHeroUnderlay,
                            frame
                                .graphicsLayer {
                                    alpha = outgoingArtworkTailAlpha(pair.standbyOpacity())
                                    if (heroMode) {
                                        compositingStrategy = CompositingStrategy.Offscreen
                                    } else {
                                        scaleX = artScale
                                        scaleY = artScale
                                        translationX = swipeSettle.value
                                        shadowElevation = 10.dp.toPx()
                                        shape = TileShape
                                        clip = true
                                    }
                                }
                                .then(if (heroMode) Modifier.artworkBottomFade({ 1f }, { heroFadeFraction }) else Modifier)
                                .hazeSource(playerHaze),
                            alignment = if (heroMode) Alignment.TopCenter else Alignment.Center,
                        )
                    }
                    CanvasPresentationHost(heroClipMounted, standbyClip) { clip, standby ->
                        val stillStart = remember(clip.url) { if (standby) null else stillAtMount() }
                        var slotAspect by remember { mutableFloatStateOf(0f) }
                        val fullscreen = fullCanvasWindow && clip.source == CanvasSource.SPOTIFY
                        val portrait = !fullscreen && slotAspect > 0f && slotAspect < 1f
                        val bottom = if (portrait) canvasBottom(slotAspect) else 0.dp

                        CanvasArtworkPlayer(
                            canvas = clip,
                            isPlaying = isPlaying,
                            // Paused for the whole collapse into the queue/lyrics panel
                            // and back, not just once it hands off to the still frame at
                            // p >= 0.5 — see [CanvasArtworkPlayer.pausedForTransition].
                            // And for the whole trip to or from the mini player.
                            //
                            // The panels asked first: a collapse a tap asked for is
                            // paused from the tap, and this screen doesn't then listen
                            // for the sleeve's first frame of movement as well.
                            //
                            // Not for the drawers, popups and ⋯ menu over a
                            // full-screen Spotify Canvas, though: that is the whole
                            // screen, and keeps playing under them, blurred live.
                            pausedForTransition = lyricsOpen || queueOpen || queueDragging ||
                                collapseStarted || dockMoving || (overlayOpen.value && !fullscreen) ||
                                (standby && pair?.started != true) || (!standby && freezeOutgoingCanvas),
                            // Spotify's 9:16 Canvas is the phone background, so it
                            // covers every edge. Other providers retain the contained
                            // portrait treatment introduced for motion cover art.
                            contentMode = if (fullscreen) {
                                CanvasContentMode.CROP
                            } else {
                                CanvasContentMode.FIT_PORTRAIT
                            },
                            alignPortraitTop = portrait,
                            onAspectRatioChanged = {
                                slotAspect = it
                                if (standby) pair?.incomingAspect = it else canvasAspect = it
                            },
                            portraitRevealBounds = playerBounds,
                            // Gone by the half, where [heroClip] lets it go — and the
                            // still sleeve collapsing over it takes exactly the cover
                            // this gives up, so the two never leave a gap or a pop
                            // between them.
                            // And with the rest of the player as it docks: a
                            // TextureView doesn't reliably take the fade from a
                            // Compose layer around it.
                            //
                            // Out of sight altogether while its still stands in for it.
                            presentationAlpha = {
                                if (gesturePair != null || stillTakesOver()) 0f
                                else if (standby) clipTransitionAlpha()
                                else if (staticCanvasMix) {
                                    if (clip.url == retiringCanvas?.url) retiringCanvasAlpha() * clipTransitionAlpha() else 0f
                                }
                                else if (matchedLiveHero && !pair.sharesClip && !fullscreen) {
                                    // A shared, translucent bottom edge would otherwise show
                                    // the outgoing clip until the exact promotion frame.
                                    outgoingArtworkTailAlpha(pair.reveal()) * clipTransitionAlpha()
                                }
                                else if (pair?.liveOutgoing == true && !pair.liveIncoming && autoMixFrames?.incoming != null && !stillMoving) {
                                    outgoingArtworkTailAlpha(pair.reveal()) * clipTransitionAlpha()
                                }
                                else if (pair != null && !pair.sharesClip && (portrait || fullscreen) &&
                                    pair.incomingClip?.source != CanvasSource.SPOTIFY &&
                                    (pair.liveIncoming || autoMixFrames?.incoming != null)
                                ) (1f - pair.reveal()) * clipTransitionAlpha()
                                else clipTransitionAlpha()
                            },
                            // A full-screen Spotify Canvas holds its frame for a beat
                            // once the player has come all the way up, rather than
                            // setting off with the end of the movement.
                            resumeDelayMs = if (!standby && fullscreen) SPOTIFY_CANVAS_RESUME_DELAY_MS else 0L,
                            startPositionMs = stillStart?.positionMs ?: 0L,
                            revealInstantly = standby || stillStart != null,
                            captureStill = if (standby) captureStandby(clip) else
                                !staticCanvasMix && stillMoving && (!fullscreen || (gesturePair != null && gesturePair.gestureOutgoing == null)),
                            onStillCaptured = { image, position ->
                                if (standby || fullscreen) retainGestureStill(clip, standby, image, position)
                                else onStillCaptured(image, position)
                            },
                            onResumed = {
                                if (standby) pair?.gestureIncoming = null
                                else if (fullscreen) pair?.gestureOutgoing = null
                                else onClipResumed()
                            },
                            onRenderedChanged = {
                                if (standby) pair?.reportIncoming(it) else {
                                    canvasSurfaceRendered = it
                                    pair?.reportOutgoing(it)
                                }
                            },
                            nowPlaying = true,
                            organicReveal = if (standby) {
                                pair?.standbyReveal(staticHeroUnderlay != null || (matchedLiveHero && !stillMoving))
                            } else if (fullBleedArt && heroIncomingStill != null && !stillMoving && gesturePair == null) {
                                pair?.outgoingStillBannerReveal(
                                    autoMixFrames,
                                    IntSize(playerBounds.width, with(density) { heroHeight.roundToPx() }),
                                    heroFadeFraction,
                                    clipTransitionAlpha,
                                )
                            } else null,
                            // Frames only for a mesh that will use them.
                            frameCapturePx = if (!standby && canvasOwnsAmbient && tintsOffClip && !fullscreen && !tabletArtworkBackdrop) {
                                CANVAS_FRAME_CAPTURE_PX
                            } else {
                                0
                            },
                            onFrameCaptured = {
                                if (!standby && canvasOwnsAmbient && !fullscreen && !tabletArtworkBackdrop &&
                                    !lyricsOpen && !queueOpen && !queueDragging
                                ) canvasFrame = it
                            },
                            // The full-screen Spotify video has no mesh to re-tint.
                            // Keeping this null also removes the old three-second GPU
                            // readback cadence from this provider alone.
                            refreshFrameEveryMs = if (
                                standby || !canvasOwnsAmbient || fullscreen || tabletArtworkBackdrop || lyricsOpen || queueOpen ||
                                queueDragging || dockMoving
                            ) {
                                null
                            } else {
                                meshRefreshMs
                            },
                            onCoverChanged = { if (!standby) canvasCover.floatValue = it },
                            bottomFade = when {
                                fullscreen -> 0f
                                portrait -> clipFadeFraction(bottom)
                                else -> heroFadeFraction
                            },
                            bottomFadeEndPx = if (portrait) with(density) { bottom.toPx() }
                                else null,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .then(
                                    if (fullscreen || portrait) Modifier.fillMaxSize()
                                    else Modifier.fillMaxWidth().height(heroHeight),
                                )
                                .hazeSource(playerHaze),
                        )
                    }
                }

                // This transparent top gradient is always present while the modal
                // player owns the system bar. Its opacity follows the actual top-band
                // artwork, rather than changing the status-bar glyph colour per cover.
                // A subview replaces that hero with the blurred artwork backdrop, so it gets
                // only a modest floor rather than an opaque status-bar surface.
                val playerSubviewOpen = lyricsOpen || queueOpen || lyricsOffsetOpen ||
                    showAudioPipeline || showCast || showAudioOutput || showVideoQuality || showLyricsProviders ||
                    lyricsShare != null
                val topGradientAlpha = if (playerSubviewOpen) {
                    maxOf(artworkStatusScrimAlpha, SUBVIEW_STATUS_SCRIM_MIN_ALPHA)
                } else {
                    artworkStatusScrimAlpha
                }

                val steps = 8
                val gradientColors = remember(topGradientAlpha) {
                    List(steps) { index ->
                        val progress = index / (steps - 1).toFloat()
                        val factor = (1f - progress).toDouble().pow(1.5).toFloat()
                        Color.Black.copy(alpha = topGradientAlpha * factor)
                    }
                }
                val topScrimBrush = remember(gradientColors) {
                    Brush.verticalGradient(gradientColors)
                }
                // Painted by the handle strip rather than laid out here — see there.

                if (artworkMeshBackdrop && clipPortrait && canvasAspect < PORTRAIT_SCRIM_MAX_ASPECT) {
                    // A clip tall enough to run on under the controls stays visible
                    // through them; a plain scrim protects text and touch targets
                    // without erasing the video. A 3:4 cover has stopped by then.
                    Box(
                        Modifier.matchParentSize()
                            .graphicsLayer {
                                alpha = canvasCover.floatValue * (1f - 2f * p()).coerceIn(0f, 1f) * dockFade()
                            }
                            .background(PortraitClipScrim),
                    )
                }

                // Spotify Canvas keeps its pixels sharp across the whole phone. Pure
                // glass blur belongs only under the temporary lower control deck,
                // above the video. When the deck slides away this layer leaves with
                // it as well.
                AnimatedVisibility(
                    visible = spotifyCanvasPresentation && spotifyCanvasControlsOpen,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(0.56f),
                    enter = fadeIn(tween(SPOTIFY_CANVAS_CONTROLS_ANIMATION_MS)) + playerDeckSlideIn(),
                    exit = fadeOut(tween(SPOTIFY_CANVAS_CONTROLS_ANIMATION_MS)) + playerDeckSlideOut(),
                ) {
                    // Subscribe only while Spotify's glass layer exists. Static art and
                    // non-Spotify motion covers do not observe this new state at all.
                    val reduceDynamicBlur by PlayerSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                // Flat, too, while a drawer or the ⋯ menu is up: those
                                // blur the playing Canvas live themselves, and the
                                // deck's glass under them would be a second live blur
                                // of the same video for a deck nobody can see.
                                if (reduceDynamicBlur || !renderEffectBlurSupported || overlayOpen.value) {
                                    // A real backdrop RenderEffect is unavailable on
                                    // older Android versions and intentionally skipped
                                    // when dynamic blur is reduced. Retain the deck's
                                    // contrast without paying for a fake blur path,
                                    // while keeping the same progressive top edge as
                                    // the live glass surface.
                                    Modifier.background(
                                        Brush.verticalGradient(
                                            0.00f to Color.Transparent,
                                            SPOTIFY_DECK_TOP_FADE_FRACTION to Color.Black.copy(alpha = 0.40f),
                                            1.00f to Color.Black.copy(alpha = 0.40f),
                                        ),
                                    )
                                } else {
                                    Modifier.optimizedHazeEffect(
                                        state = playerHaze,
                                        // Do not use HazeMaterials with Transparent:
                                        // that preset treats transparent RGB as black
                                        // and replaces its alpha with a dark 0.8 tint.
                                        style = HazeStyle(
                                            backgroundColor = Color.Transparent,
                                            tints = emptyList(),
                                            // Canvas stays sharp above the deck; the
                                            // lower glass needs stronger separation
                                            // from a moving video than static artwork.
                                            blurRadius = 48.dp,
                                            noiseFactor = 0f,
                                            fallbackTint = HazeTint(Color.Transparent),
                                        ),
                                    ) {
                                        // This is a continuously changing video, so a
                                        // full third-resolution backdrop is still more
                                        // detail than a 48dp blur can preserve. At 18%
                                        // this processes roughly 30% of the pixels used
                                        // by optimizedHazeEffect's normal 33% path.
                                        inputScale = HazeInputScale.Fixed(0.18f)
                                        canDrawArea = { true }
                                        mask = Brush.verticalGradient(
                                            0.00f to Color.Transparent,
                                            SPOTIFY_DECK_TOP_FADE_FRACTION to Color.Black,
                                            1.00f to Color.Black,
                                        )
                                    }
                                },
                            ),
                    )
                }

                // While the control deck is up, the whole Canvas sits under a flat 50%
                // dim so the buttons and text read against any clip. It fades out as
                // the deck collapses to the full-screen video, and back in with the
                // deck, on the deck's own timing. Alpha is read in the draw phase, so
                // the fade never recomposes the player. Drawn above the glass deck, not
                // under it: the deck's blur samples the video layer itself, so a dim
                // beneath it never reached the glass and the deck stayed bright.
                val spotifyCanvasDim = animateFloatAsState(
                    targetValue = if (spotifyCanvasPresentation && spotifyCanvasControlsOpen) 0.5f else 0f,
                    animationSpec = tween(SPOTIFY_CANVAS_CONTROLS_ANIMATION_MS),
                    label = "spotifyCanvasDim",
                )
                val spotifyCanvasDimShowing by remember { derivedStateOf { spotifyCanvasDim.value > 0f } }
                if (spotifyCanvasPresentation || spotifyCanvasDimShowing) {
                    Box(
                        Modifier.matchParentSize()
                            .graphicsLayer { alpha = spotifyCanvasDim.value }
                            .background(Color.Black),
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(stableStatusBarInsets())
                        .navigationBarsPadding()
                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                        // Observe unclaimed taps across the whole Canvas. Buttons and
                        // the compact metadata row consume their own taps first; empty
                        // video above or below them toggles the lower deck either way.
                        .toggleSpotifyCanvasControlsOnTap(
                            enabled = spotifyCanvasPresentation && !mixing,
                            onToggle = { spotifyCanvasControlsOpen = !spotifyCanvasControlsOpen },
                        )
                        .then(skipSwipeGesture),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // The only strip that passes drags through to the sheet, so the
                    // player closes from the handle and the space around it — not from
                    // a stray downward swipe on the artwork or the controls.
                    //
                    // Drawn above the column under it, and the status-bar scrim with
                    // it: the full-bleed sleeve lives in that column and runs up behind
                    // both, and the handle, the caption and the scrim all belong on
                    // top of the artwork. The scrim reaches up past the strip's own
                    // top to the screen's, the band it always covered.
                    Box(
                        modifier = Modifier
                            .zIndex(1f)
                            .fillMaxWidth()
                            .height(topStrip)
                            .then(layoutHold)
                            .drawBehind {
                                // Translated rather than offset: the gradient is laid
                                // out from the canvas origin, not from the rect's.
                                val above = statusBarTop.toPx()
                                translate(top = -above) {
                                    drawRect(
                                        brush = topScrimBrush,
                                        size = Size(size.width, size.height + above),
                                    )
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        // While the origin caption is present the handle belongs at
                        // the top of the strip. As lyrics or the queue replace the
                        // album-cover player, it glides into the now-empty strip's
                        // vertical centre alongside the caption's fade.
                        Box(
                            Modifier
                                .align(Alignment.TopCenter)
                                .offset {
                                    IntOffset(
                                        x = 0,
                                        y = playerHandleTop(p()).roundToPx(),
                                    )
                                }
                                .width(38.dp)
                                .height(5.dp)
                                .graphicsLayer { alpha = spotifyChromeAlpha }
                                .shadow(2.dp, RoundedCornerShape(3.dp), clip = false)
                                .clip(RoundedCornerShape(3.dp))
                                .additiveChrome(LocalPlayerChrome.current)
                                .background(chromeWhite(0.70f)),
                        )
                        // [p] is the shared album-to-panel transition. Keeping this in
                        // composition until its final frame gives the caption a real
                        // fade on both entry and exit, but removes its click target
                        // entirely once lyrics or the queue owns the player.
                        if (!hideSongStatus) {
                            WhileShown({ !collapseAlmostDone }) {
                                PlaybackOriginCaption(
                                    text = playbackOriginText(song, playedBy),
                                    onClick = openPlaybackOrigin,
                                    textAlign = TextAlign.Center,
                                    contentPadding = PaddingValues(start = PLAYER_GUTTER, end = PLAYER_GUTTER, bottom = 1.dp),
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .graphicsLayer { alpha = (1f - p()) * spotifyChromeAlpha },
                                )
                            }
                        }
                    }

                    // The queue measures against this host, not the shrinking space
                    // above SlidingPlayerDeck. The deck still lays out and animates normally.
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        val queueHostHeight = maxHeight
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(layoutHold)
                            // Swallow vertical drags before the sheet can read them as
                            // "dismiss me". Children that scroll consume first, so the
                            // lists are unaffected. This sits outside the side padding
                            // on purpose: inside it, the two gutters were left as bare
                            // sheet, and a swipe that strayed into one closed the whole
                            // player instead of scrolling the lyrics or the queue.
                            //
                            // With one hole in it, and where that hole is depends on
                            // which screen of the player is up:
                            //
                            //  * The main player — the artwork-and-credits block. Down is
                            //    left unconsumed for the sheet to dismiss with, so the
                            //    player closes from the picture as well as from the
                            //    handle; up is taken here and drags the queue in.
                            //  * The queue or the lyrics — the header those panels sit
                            //    below, and nothing else. Down closes the player, up does
                            //    nothing: there is no sleeve left to pull away from.
                            //
                            // The header is worked out from the state rather than read
                            // off the sleeve, which is the whole point of doing it here:
                            // the sleeve is still on its way for [QUEUE_TRAVEL_MS] after
                            // the queue opens, and a hole that waited for it spent that
                            // half second lying across a list the finger was already
                            // scrolling.
                            .then(playerPanelGestures)
                            .padding(horizontal = PLAYER_GUTTER),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                    // ---- Top and centre: artwork, then the credits ----
                    // Everything that changes between the artwork and the queue lives
                    // in this one weighted box, so the controls below it never move.
                    // The loading state the scrubber wears for the length of a version
                    // switch — see [ThinSlider.loading]. The flag is the alignment
                    // half (fetch + measure); [audioVersionSwitching] is the resolve.
                    // Both named here, so there is no frame of the switch with nothing
                    // on screen saying the player is still working.
                    val versionAligning by PlayerSettings.versionAlignmentInProgress.collectAsStateWithLifecycle()
                    val versionSwitching = versionAligning || audioVersionSwitching
                    // Height the artwork block below turns out not to need, spent by the
                    // controls at the foot of the screen. Filled in from inside the box,
                    // where the sleeve's real size is known; see [lastControlSpread].
                    var controlSpread by remember(compactPortrait) {
                        mutableStateOf(if (compactPortrait) 0.dp else lastControlSpread)
                    }
                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .widthIn(max = PLAYER_MAX_WIDTH)
                            .fillMaxWidth()
                            .padding(top = ART_BOX_TOP_PAD, bottom = deckBottomPadding)
                            .then(if (compactPortrait && !heroMode) Modifier.clipToBounds() else Modifier),
                    ) {
                        if (spotifyCanvasPresentation && playerDeckSettledOpen &&
                            maxHeight != spotifyCanvasExpandedTopHeight
                        ) {
                            SideEffect { spotifyCanvasExpandedTopHeight = maxHeight }
                        }
                        // The height this box would have if the controls at the foot of
                        // the screen were at their natural size. They aren't: they are
                        // holding [controlSpread] of extra gap, which came out of here,
                        // so adding it back cancels the only thing down there that
                        // depends on what is decided up here.
                        //
                        // The sleeve and the slack below are both worked out from this
                        // rather than from the box as it actually stands, and that is
                        // what keeps the hand-off from creeping. Measured off the real
                        // height, granting the gaps 20dp came back as a box 20dp
                        // shorter and read as a *further* 20dp going spare — so any
                        // moment the controls were briefly shorter than usual (a track
                        // change, where the lyric strip drops back to its loading line,
                        // or coming back from the lyrics panel, where the strip is
                        // rebuilt from scratch) was pocketed for good. The gaps
                        // ratcheted open a little at a time and the sleeve paid for it.
                        val roomy = maxHeight + controlSpread
                        // The sleeve is square, so it is bounded by whichever of the
                        // two axes runs out first: the player's width on a phone, or —
                        // on a tablet, where there is width to spare — the height left
                        // over once the credits row and the gap above it have had
                        // theirs. Sizing it off the width alone is what pushed the
                        // credits down across the scrubber on anything but a phone.
                        val wantArt = minOf(maxWidth, roomy - artTitleGap - portraitHeaderHeight)
                        // Held to what the box has actually got, for the single frame it
                        // takes the gaps below to catch up with a change in their own
                        // height: a sleeve a few dp under for one frame is a better
                        // failure than a credits row overhanging the lyric strip.
                        val fullArt = minOf(wantArt, maxHeight - artTitleGap - portraitHeaderHeight)
                            .coerceAtLeast(0.dp)
                        // What's left over once the sleeve, the gap and the credits have
                        // had theirs. A few dp on a phone; the better part of a
                        // centimetre on anything taller, and since the group is centred,
                        // half of it used to land between the credits and the lyric strip
                        // as one wide hole in the middle of the controls.
                        val slack = (roomy - wantArt - artTitleGap - portraitHeaderHeight)
                            .coerceAtLeast(0.dp)
                        // Handed to the two gaps around the transport row instead, which
                        // is where a tall screen should be doing its breathing.
                        //
                        // Assigned, not added to: [slack] is stated in terms the spread
                        // cannot move, so this is the whole answer in one step, and it
                        // gives the room back just as readily when the controls grow
                        // into it again.
                        //
                        // The settled spread is retained while either panel is up. It is
                        // part of the controls' footprint, not part of the artwork, and
                        // removing it only for lyrics made the half-player jump shorter
                        // at the exact moment the sleeve started collapsing.
                        //
                        // Granted in whole even pixels, and only when it actually moves.
                        // This is a measurement feeding the layout it was measured from,
                        // and [roomy] cancels that by adding the grant back — but only if
                        // this pass's [maxHeight] already reflects the grant about to be
                        // written, which needs the Column above to have re-measured the
                        // controls at that grant already. It doesn't always have: on some
                        // aspect ratios
                        // the cancellation lands a pass late, the grant overshoots, the
                        // next pass corrects past it the other way, and the two chase
                        // each other through the same handful of values forever instead
                        // of settling — a full-amplitude standing oscillation, not the
                        // single-pixel shiver this rounding alone was built to absorb.
                        // See [granted] below for the fix.
                        // Do not feed transitional artwork measurements back into the controls.
                        // The settled player's spread is retained throughout the return animation.
                        // Spotify's compact Canvas state removes the entire deck, making this
                        // weighted box much taller. That newly empty space is not control slack:
                        // recording it here inflated both transport gaps when a queue swipe
                        // brought the deck back. Only measure while the deck is actually present.
                        val controlDeckIsMeasured = !spotifyCanvasPresentation || playerDeckSettledOpen
                        // The panels asked about first, so a collapse on its way in
                        // — whose sleeve leaves rest on its first frame — isn't
                        // listened for here at all.
                        if (!compactPortrait && !lyricsOpen && !queueOpen && !queueDragging &&
                            collapseAtRest && controlDeckIsMeasured
                        ) {
                            val target = with(density) {
                                val half = slack
                                    .coerceAtMost(CONTROL_GAP_SPREAD_MAX * 2)
                                    .toPx()
                                    .div(2f)
                                    .roundToInt()
                                (half * 2).toDp()
                            }
                            // Stepped towards [target] rather than jumped there in one
                            // grant, so a late cancellation (see above) decays instead of
                            // standing: still one pass to settle when the cancellation
                            // does land on time, and a fast-converging approach rather
                            // than a full-amplitude swing on the passes where it doesn't.
                            val granted = with(density) {
                                val steppedPx = (controlSpread.toPx() +
                                    (target.toPx() - controlSpread.toPx()) * 0.4f)
                                    .roundToInt()
                                steppedPx.toDp()
                            }
                            if (granted != controlSpread) {
                                SideEffect {
                                    controlSpread = granted
                                    lastControlSpread = granted
                                }
                            }
                        }
                        // Artwork and the title row travel together as one block, so
                        // the pair sits centred while the queue is closed — in whatever
                        // the controls couldn't take, which on all but the tallest
                        // screens is nothing.
                        val groupTop = (maxHeight - fullArt - artTitleGap - portraitHeaderHeight)
                            .coerceAtLeast(0.dp) / 2
                        // Functions of the collapse, called at placement and measure
                        // — see [p]. Composition never reads them.
                        fun artSize(): Dp = lerp(fullArt, THUMB_SIZE, p())
                        fun artTop(): Dp = lerp(groupTop, 0.dp, p())
                        // Expanded and height-bound, the sleeve is narrower than the
                        // player and has to be centred in it; collapsed, it belongs
                        // hard against the left edge with the credits beside it.
                        fun artStart(): Dp = lerp((maxWidth - fullArt) / 2, 0.dp, p())
                        fun regularTitleTop(): Dp = lerp(groupTop + fullArt + artTitleGap, 0.dp, p())
                        // Once Spotify's control deck has left, keep the only remaining
                        // player chrome against the bottom edge instead of stranding it
                        // where the artwork's title normally sits near mid-screen.
                        val spotifyTitleRange = if (spotifyCanvasPresentation) {
                            val expandedTopHeight = spotifyCanvasExpandedTopHeight
                                .takeIf { it > 0.dp }
                                ?: maxHeight
                            val collapsedTitleTop = (
                                expandedTopHeight + spotifyCanvasDeckHeight - portraitHeaderHeight
                            ).coerceAtLeast(0.dp)
                            collapsedTitleTop
                        } else {
                            null
                        }
                        fun currentTitleTop(): Dp = spotifyTitleRange?.let { collapsedTitleTop ->
                            // Read in the placement lambda below. This invalidates only
                            // placement, not composition or measurement, and keeps the
                            // credits on the deck's exact reveal frame.
                            lerp(collapsedTitleTop, regularTitleTop(), playerDeckReveal.value)
                        } ?: regularTitleTop()
                        // Collapsed, the thumbnail is a music video's own shape at
                        // the header's height, as every list shows one — see
                        // [trackArtSize] — and the credits start past it.
                        val thumbWidth = if (videoMode && !squareVideo) THUMB_SIZE * (16f / 9f) else THUMB_SIZE
                        fun titleStart(): Dp = lerp(0.dp, thumbWidth + 12.dp, p())

                        // How far down the *screen* the sleeve's bottom edge sits, which
                        // is where the full-bleed banner has to stop for the credits
                        // below it not to move when it appears. Everything between the
                        // screen's top and this box's own top is fixed padding, so it
                        // can simply be added back up rather than measured.
                        val bannerBottom = statusBarTop + topStrip + ART_BOX_TOP_PAD +
                            groupTop + fullArt + artTitleGap / 2
                        // Frozen while lyrics are up. The controls now retain their full
                        // footprint across the transition, so this answer is identical
                        // on both sides; avoiding writes during the panel keeps the
                        // backdrop independent of its animation. The first pass is
                        // exempt so a player composed with lyrics already open still
                        // receives an anchor.
                        //
                        // Guarded, like the spread above: this runs on every pass, and a
                        // state write from inside a layout is a recomposition asked for
                        // from inside a layout. Writing the same answer back costs a
                        // comparison here and a whole frame if it is left to the snapshot
                        // to notice.
                        // On a short portrait window (the DAP's 16:9) the banner runs on
                        // behind the credits, under the same bottom fade as always, so the
                        // cover is not cut to the strip the sleeve leaves. Only with the
                        // full-bleed banner itself on, and not under a clip or video.
                        val shortBannerBottom = shortPortraitBannerBottom(
                            bannerBottom = bannerBottom,
                            // The box's own width until the player has been measured, so the
                            // banner does not open short and grow a frame later.
                            playerWidth = if (playerBounds.width > 0) {
                                with(density) { playerBounds.width.toDp() }
                            } else maxWidth,
                            creditsHeight = portraitHeaderHeight,
                            shortPortrait = compactPortrait && heroMode && canvas == null && !videoPresentation &&
                                !spotifyCanvasPresentation,
                        )
                        val bannerSettled = !lyricsOpen || heroHeight == 0.dp
                        if (bannerSettled && shortBannerBottom != heroHeight) {
                            SideEffect { heroHeight = shortBannerBottom }
                        }

                        // Where the sleeve is drawn, as a function of the collapse — see
                        // [p] — in this box's own pixels. Called at measure, placement
                        // and draw; composition never reads it.
                        //
                        // Three rects rather than two. The card is the square sleeve
                        // ([artStart], [artTop], [artSize]); the banner is the
                        // full-bleed artwork — the player's whole width, up behind the
                        // status bar, down to [heroHeight]; the thumbnail is the header.
                        // [heroT] carries the expanded sleeve from the card to the
                        // banner, and the collapse carries either one down to the
                        // thumbnail. One layer the whole way: opening the queue or the
                        // lyrics shrinks the full-bleed artwork itself into the header,
                        // instead of dissolving it over a second, card-sized copy that
                        // shrinks underneath.
                        //
                        // The banner is placed off this box's own edges: above it is
                        // fixed padding (see [bannerBottom]), and either side the
                        // gutter, which the two widths give back between them.
                        val bannerTopPx = with(density) {
                            -(statusBarTop.roundToPx() + topStrip.roundToPx() + ART_BOX_TOP_PAD.roundToPx())
                        }
                        val boxWidthPx = constraints.maxWidth
                        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                        val square = with(density) {
                            val side = fullArt.roundToPx()
                            val start = ((maxWidth - fullArt) / 2).roundToPx()
                            val left = if (rtl) boxWidthPx - start - side else start
                            val x = ((playerBounds.width - boxWidthPx) / 2f).roundToInt() + left
                            val y = groupTop.roundToPx() - bannerTopPx
                            Rect(Offset(x.toFloat(), y.toFloat()), Size(side.toFloat(), side.toFloat()))
                        }
                        if (square != expandedSquare) SideEffect { expandedSquare = square }
                        // The sleeve's rects are in left-to-right pixels, but
                        // [artStart] is an inset from the start edge, as the card's
                        // slot and the title row take it. Right to left, the card and
                        // the header thumbnail are measured in from the right.
                        fun fromStart(start: Float, width: Float): Float =
                            if (rtl) boxWidthPx - start - width else start
                        // How far the expanded sleeve is the banner rather than the
                        // card. Zero until there is a banner to be, which is to say
                        // until [heroHeight] and the player's width have been measured.
                        fun bannerShare(): Float = if (heroHeight > 0.dp && playerBounds.width > 0) {
                            autoMixStaticSleeveShare(fullBleedArt, heroT.value, heroIncomingStill != null)
                        } else 0f
                        // How much of the banner is on screen: its share, given up as
                        // the sleeve collapses — the same movement as the collapse
                        // rather than a fade chained after it.
                        fun bannerShown(): Float = bannerShare() * (1f - p())
                        // The card's paused shrink, let go of as it collapses.
                        // None for a music video: a video doesn't breathe.
                        fun cardScale(): Float = if (videoMode) 1f else artScale + (1f - artScale) * p()
                        fun inlineVideoRect(): Rect = with(density) {
                            val side = artSize().toPx()
                            val top = artTop().toPx()
                            if (squareVideo) {
                                return@with Rect(Offset(fromStart(artStart().toPx(), side), top), Size(side, side))
                            }
                            val aspect = videoAspectState.value.takeIf { it.isFinite() && it > 0f } ?: (16f / 9f)
                            val height = minOf(boxWidthPx / aspect, (side - 24.dp.toPx()).coerceAtLeast(1f))
                            val width = minOf(boxWidthPx.toFloat(), height * aspect)
                            Rect(Offset((boxWidthPx - width) / 2f, top + (side - height) / 2f), Size(width, height))
                        }
                        fun cardRect(): Rect = with(density) {
                            val side = artSize().roundToPx().toFloat()
                            val square = Rect(
                                offset = Offset(
                                    fromStart(artStart().roundToPx().toFloat(), side),
                                    artTop().roundToPx().toFloat(),
                                ),
                                size = Size(side, side),
                            )
                            if (!videoMode || squareVideo) return@with square
                            val video = inlineVideoRect()
                            val thumbW = thumbWidth.roundToPx().toFloat()
                            val thumbH = THUMB_SIZE.roundToPx().toFloat()
                            val thumb = Rect(Offset(fromStart(0f, thumbW), 0f), Size(thumbW, thumbH))
                            lerp(video, thumb, p())
                        }
                        fun sleeveRect(): Rect {
                            val card = cardRect()
                            val share = bannerShare()
                            if (share == 0f) return card
                            val banner = with(density) {
                                Rect(
                                    offset = Offset(-(playerBounds.width - boxWidthPx) / 2f, bannerTopPx.toFloat()),
                                    // A portrait clip's still is as tall as the clip
                                    // is, from the same top edge.
                                    size = Size(
                                        playerBounds.width.toFloat(),
                                        sleeveStillBottomPx().takeIf { it > 0f } ?: heroHeight.roundToPx().toFloat(),
                                    ),
                                )
                            }
                            val thumbSide = with(density) { THUMB_SIZE.roundToPx().toFloat() }
                            val thumb = Rect(Offset(fromStart(0f, thumbSide), 0f), Size(thumbSide, thumbSide))
                            return lerp(card, lerp(banner, thumb, p()), share)
                        }
                        // The box's left edge in the player — the gutter, which the two
                        // widths give back between them.
                        val boxLeftPx = ((playerBounds.width - boxWidthPx) / 2f).roundToInt()
                        // The mini player's cover in this box's own pixels, this frame,
                        // or null when the player isn't docking. The box sits a fixed
                        // padding below the player's top (see [bannerBottom]), and the
                        // player wherever the sheet has put it this frame.
                        fun miniInBox(): Rect? {
                            if (dock == null || !docking()) return null
                            val mini = dock.miniArtOnScreen() ?: return null
                            val anchor = dockFrame.anchor ?: return null
                            val offset = dock.offset() ?: return null
                            dockFrame.offset = offset.toInt().toFloat()
                            return mini.translate(
                                -(anchor.x + boxLeftPx),
                                -(anchor.y + dockFrame.offset - bannerTopPx),
                            )
                        }
                        // How much of the sheet's own travel the artwork rides on its
                        // way between the player and the cover.
                        //
                        // Riding all of it — blending from the cover to where the sleeve
                        // sits on the moving sheet — sent the cover past its mark: that
                        // end of the blend is off the bottom of the screen as the sheet
                        // goes, and for the last stretch it dragged the artwork a good
                        // twenty pixels below the bar before it climbed back. Riding
                        // none of it leaves the artwork standing still under a finger
                        // dragging the player down. This much is the most it can ride and
                        // still never pass the cover — it lands tangentially, its speed
                        // run down to nothing exactly on the cover — and on the way it
                        // still follows the finger most of the way.
                        //
                        // Worked out off the sleeve, once a frame, and shared with the
                        // tile inside it so the two travel together.
                        fun dockRide(sleeve: Rect, mini: Rect): Float {
                            val travel = dock?.sheetTravel ?: return 0f
                            if (travel <= 0f) return 0f
                            // The cover's distance below where the sleeve sits with the
                            // sheet fully open, as a share of the sheet's travel.
                            return ((mini.top + dockFrame.offset - sleeve.top) / travel).coerceIn(0f, 1f)
                        }
                        // A rect of the sleeve's, carried as far towards the cover as
                        // the sheet has gone.
                        fun towardsDock(rect: Rect, mini: Rect?): Rect {
                            if (mini == null) return rect
                            val unridden = dockFrame.offset * (1f - dockFrame.ride)
                            return lerp(mini, rect.translate(0f, -unridden), dockT())
                        }
                        // The banner's dissolve, firmed up into the cover's hard edge as
                        // it docks.
                        fun sleeveShown(): Float = bannerShown() * dockT()
                        fun sleeveCorner(): Dp {
                            val corner = 8.dp * (1f - sleeveShown())
                            val t = dockT()
                            return if (dock == null || t >= 1f) corner else lerp(dock.miniArtCorner(), corner, t)
                        }

                        // The sleeve proper — card, banner and thumbnail in turn, see
                        // [sleeveRect]. Separate from the slot below, which keeps the
                        // card's place for the stats line and the gestures: a banner
                        // is not where the stats sit, nor where a drag should start.
                        Box(
                            modifier = Modifier
                                // Measured and placed at layout time rather than in
                                // composition, so the collapse costs a layout pass and
                                // not a recomposition per frame. Reports no height and
                                // only the box's width: the banner is wider than this
                                // box, and a child measured past its constraints gets
                                // re-centred on them. The width is so a right-to-left
                                // layout still places this at the box's left edge — a
                                // zero-wide node lands on its right, and the rect below,
                                // in left-to-right pixels, would start from there.
                                .layout { measurable, constraints ->
                                    // Stashed for the tile inside, which is measured
                                    // within this, and for the player's own draw.
                                    val mini = miniInBox()
                                    val open = sleeveRect()
                                    if (mini != null) dockFrame.ride = dockRide(open, mini)
                                    val rect = towardsDock(open, mini)
                                    dockFrame.miniInBox = mini
                                    dockFrame.sleeve = rect
                                    val placeable = measurable.measure(
                                        Constraints.fixed(rect.width.roundToInt(), rect.height.roundToInt()),
                                    )
                                    layout(constraints.maxWidth, 0) {
                                        val x = rect.left.roundToInt()
                                        val y = rect.top.roundToInt()
                                        dockFrame.portalLeft = (boxLeftPx + x).toFloat()
                                        dockFrame.portalScale = 1f
                                        dockFrame.portalTop = (y - bannerTopPx).toFloat()
                                        placeable.place(x, y)
                                    }
                                }
                                // While it docks the sleeve is drawn by the player
                                // itself, over everything and outside the player's
                                // fade, rather than here among the things fading
                                // around it. The same node, laid out right here: only
                                // where its pixels land changes.
                                .drawWithContent {
                                    if (docking()) {
                                        sleeveLayer.record { this@drawWithContent.drawContent() }
                                    } else {
                                        drawContent()
                                    }
                                }
                                .graphicsLayer {
                                    // The paused shrink and the swipe nudge belong to
                                    // the full card alone. A banner shrinking or sliding
                                    // would open bare backdrop down the screen's edges,
                                    // and the mini player's cover does neither.
                                    val share = bannerShare()
                                    val idle = cardScale()
                                    val t = dockT()
                                    val open = idle + (1f - idle) * share
                                    val scale = if (t >= 1f) open else 1f + (open - 1f) * t
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = swipeSettle.value * (1f - p()) * (1f - share) * t
                                }
                                // Haze must observe the drawable layer itself, the
                                // banner included — a source on the surrounding layout
                                // only captured its mesh backdrop.
                                .hazeSource(playerHaze)
                                .graphicsLayer {
                                    // Hands its opacity to a full-bleed clip as the clip
                                    // takes over, and takes it straight back if there
                                    // is no clip mounted to hand it to. The clip is gone
                                    // by the collapse's half, so the sleeve is whole
                                    // again by the time it unmounts.
                                    // Whole while the clip's still is standing in for it.
                                    alpha = (
                                        if (gesturePair != null || stillTakesOver()) 1f
                                        else if (canvasRetiring) canvasRetire.value
                                        else if (staticHeroUnderlay != null) 0f
                                        else if (heroMode && pair?.liveOutgoing == true) 1f
                                        else if ((heroMode || incomingFullWindow) && pair?.liveIncoming == true) 1f - pair.standbyOpacity()
                                        else if (staticCanvasMix) 1f
                                        else if (heroClip != null) 1f - canvasCover.floatValue
                                        else 1f
                                        ) *
                                        // A music video has no square sleeve: its
                                        // picture box stands in, still frame first.
                                        // The sleeve is only the collapsed header's
                                        // thumbnail, and what flies to the mini player.
                                        (if (!videoMode || docking()) 1f else (p() * 2f - 1f).coerceIn(0f, 1f))
                                }
                                .graphicsLayer {
                                    val shown = sleeveShown()
                                    // A drop shadow grounds a photo; on the flat
                                    // placeholder tile it has nothing to sit behind, so
                                    // it just reads as a second, darker square ringing
                                    // the first. Only cast it once there's actually art,
                                    // and only as a card: the banner has no edge to cast
                                    // one from, so it comes in over the second half of a
                                    // collapse, once the dissolve has all but gone. Let
                                    // go of on the way to the mini player, whose cover
                                    // sits flat in its bar.
                                    shadowElevation = if (coverLoaded()) {
                                        10.dp.toPx() * (1f - 2f * shown).coerceAtLeast(0f) * dockT()
                                    } else {
                                        0f
                                    }
                                    shape = dockFrame.cornerShape(sleeveCorner())
                                    // What `.shadow` did: it clips only when it casts.
                                    clip = coverLoaded()
                                }
                                .graphicsLayer {
                                    // Clipped a second time, as `.shadow` and then
                                    // `.clip` always did: a card's anti-aliased corners
                                    // come out as they did before the banner moved in.
                                    shape = dockFrame.cornerShape(sleeveCorner())
                                    clip = true
                                    // The mask below erases part of what this layer
                                    // drew, which it can only do in a buffer of its own.
                                    compositingStrategy = if (sleeveShown() > 0f) {
                                        CompositingStrategy.Offscreen
                                    } else {
                                        CompositingStrategy.Auto
                                    }
                                }
                                // The banner dissolves into the backdrop where the
                                // card's bottom edge would have been, and firms back
                                // up into that edge as it collapses.
                                .artworkBottomFade(::sleeveShown, ::stillFadeFraction),
                        ) {
                            // Empty state lives on this tile, not the AsyncImage: a
                            // background *and* a painter both trying to fill the same
                            // clipped shape is what read as two overlapping squares
                            // whenever there was nothing to paint. One layer, one square.
                            //
                            // Kept at the card's place and size however much of the
                            // banner the sleeve is standing in for: a placeholder is a
                            // card or it is nothing, and blown out to the banner it
                            // would only tint the top third of the screen. Under the
                            // cover, which hides it the moment there is one.
                            Box(
                                modifier = Modifier
                                    // As wide as the sleeve, for the same reason the
                                    // sleeve is as wide as its box: right to left.
                                    .layout { measurable, constraints ->
                                        val card = towardsDock(cardRect(), dockFrame.miniInBox)
                                        val sleeve = dockFrame.sleeve
                                        val placeable = measurable.measure(
                                            Constraints.fixed(card.width.roundToInt(), card.height.roundToInt()),
                                        )
                                        layout(constraints.maxWidth, 0) {
                                            placeable.place(
                                                (card.left - sleeve.left).roundToInt(),
                                                (card.top - sleeve.top).roundToInt(),
                                            )
                                        }
                                    }
                                    .graphicsLayer {
                                        // The card's own shrink and nudge, where the
                                        // sleeve around it is not taking them.
                                        val share = bannerShare()
                                        val idle = cardScale()
                                        val t = dockT()
                                        val scale = if (t >= 1f) {
                                            idle / (idle + (1f - idle) * share)
                                        } else {
                                            (1f + (idle - 1f) * t) / (1f + (idle + (1f - idle) * share - 1f) * t)
                                        }
                                        scaleX = scale
                                        scaleY = scale
                                        translationX = swipeSettle.value * (1f - p()) * share * t
                                        // Its own corners only once it is smaller than
                                        // the sleeve; as the whole card it takes the
                                        // sleeve's clip, as it always did.
                                        shape = TileShape
                                        clip = share > 0f
                                    }
                                    .drawWithContent {
                                        // A live hero is behind this sleeve. AutoMix makes the
                                        // sleeve visible again for the incoming still, not its
                                        // square empty-state tile over the outgoing video.
                                        if (!heroMode || pair?.liveOutgoing != true || stillTakesOver() || gesturePair != null) {
                                            drawRect(Color.Black.copy(alpha = 0.18f))
                                            drawContent()
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (!coverLoaded() && (!canvasRendered || gesturePair != null)) {
                                    Icon(
                                        imageVector = BitChordIcons.MusicNote,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.35f),
                                        modifier = Modifier
                                            .size(40.dp)
                                            .graphicsLayer {
                                                val scale = 1f - 0.5f * p()
                                                scaleX = scale
                                                scaleY = scale
                                            },
                                    )
                                }
                            }
                            if (gesturePair != null) {
                                AutoMixGestureCover(art, autoMixFrames, gesturePair) {
                                    gesturePair.gestureOutgoing?.image ?: still()?.takeIf { CanvasStills.fresh }?.image
                                }
                            } else if (heroIncomingStill != null && pair != null) {
                                AutoMixIncomingStill(
                                    heroIncomingStill, pair::reveal, pair.generation, polish = !stillMoving,
                                )
                            } else {
                                val portraitSwipeOffset = if (!videoPresentation && !heroMode && !docking()) {
                                    defaultCoverSwipe.swipe.artworkOffset(song)
                                } else 0f
                                DefaultSwipeNeighborCovers(defaultCoverSwipe, portraitSwipeOffset)
                                AutoMixPlayerCover(
                                // Decode at the sleeve's *expanded* size, always.
                                // Coil otherwise sizes the decode to however large
                                // this is when the request goes out — and changing
                                // track from the queue does that while the sleeve is
                                // collapsed to a thumbnail, leaving a thumbnail-sized
                                // bitmap to be blown back up when the queue closes.
                                // Skipping tracks with the transport keeps it sharp
                                // only because the sleeve happens to be full size at
                                // that moment.
                                //
                                // Asked for at the source's own size rather than the
                                // sleeve's: the banner is taller than the card is
                                // wide, and the one bitmap has to serve both shapes
                                // with nothing to upscale between them.
                                art = art,
                                frames = autoMixFrames.baseUnderCanvas(pair),
                                alignment = if (heroMode) Alignment.TopCenter else Alignment.Center,
                                // TextureView-backed canvas frames can arrive
                                // before Coil has decoded the sleeve. Alpha alone
                                // doesn't hide this layer for that window: a
                                // TextureView composites through its own hardware
                                // layer, and on some devices that layer wins the
                                // stacking order against a sibling Compose layer
                                // even when that layer's alpha is zero — so the
                                // still image's empty placeholder still shows
                                // through, above a perfectly healthy animated
                                // cover. Skipping the draw call outright leaves
                                // nothing there to composite, in the wrong order
                                // or otherwise; the request stays mounted so
                                // loading still finishes in the background and
                                // [PlayerArtwork.loaded] still flips the moment it does.
                                modifier = Modifier
                                    .fillMaxSize()
                                    .onSizeChanged { defaultCoverSwipe.artworkWidthPx = it.width.toFloat() }
                                    .graphicsLayer {
                                        val o = if (!videoPresentation && !heroMode && !docking()) {
                                            defaultCoverSwipe.swipe.artworkOffset(song)
                                        } else 0f
                                        translationX = o * size.width
                                    }
                                    .drawWithContent {
                                        if (heroMode && pair?.liveOutgoing == true && !stillTakesOver()) return@drawWithContent
                                        if (staticCanvasMix) {
                                            drawContent()
                                            return@drawWithContent
                                        }
                                        val frame = still()
                                        if (frame == null) {
                                            if (coverLoaded() || !canvasRendered) drawContent()
                                        } else if (
                                            // The clip's still in place of the cover —
                                            // see [stillTakesOver] — and, for the reason
                                            // above, drawn only while it can be seen.
                                            stillTakesOver() || !canvasRendered ||
                                            (heroMode && canvasCover.floatValue < 1f)
                                        ) {
                                            if (canvas?.source == CanvasSource.APPLE && stillTakesOver() && coverLoaded()) {
                                                drawContent()
                                                drawCropped(frame.image, alpha = clipTransitionAlpha(), alignTop = heroMode)
                                            } else {
                                                drawCropped(frame.image, alignTop = heroMode)
                                            }
                                        }
                                    },
                                )
                            }

                            // Where the clip plays when it can't have the banner:
                            // inside the same clip as the still art, taking the
                            // sleeve's corners, shadow and paused shrink for free.
                            if (!heroMode) {
                                // Keep the standby in its original slot while the queue moves.
                                // Do not remount an outgoing decoder past the ordinary cutoff.
                                WhileShown({ !collapsePastHalf || (gestureArtwork && !collapseDone && pair?.incomingClip != null) }) {
                                    CanvasPresentationHost(canvas.takeUnless { collapsePastHalf }, pair?.incomingClip.takeUnless { incomingFullWindow }) { clip, standby ->
                                        val stillStart = remember(clip.url) { if (standby) null else stillAtMount() }
                                        CanvasArtworkPlayer(
                                            canvas = clip,
                                            isPlaying = isPlaying,
                                            // Pause as soon as the panels ask for the collapse.
                                            pausedForTransition = lyricsOpen || queueOpen || queueDragging ||
                                                collapseStarted || dockMoving || overlayOpen.value ||
                                                (standby && pair?.started != true) || (!standby && freezeOutgoingCanvas),
                                            presentationAlpha = {
                                                if (gesturePair != null || stillTakesOver()) 0f
                                                else if (standby) 1f
                                                else if (staticCanvasMix) {
                                                    if (clip.url == retiringCanvas?.url) retiringCanvasAlpha() else 0f
                                                }
                                                else if (incomingFullWindow) 1f - (pair?.standbyOpacity() ?: 0f)
                                                else if (clip.source == CanvasSource.APPLE && coverLoaded()) clipTransitionAlpha()
                                                else 1f
                                            },
                                            startPositionMs = stillStart?.positionMs ?: 0L,
                                            revealInstantly = standby || stillStart != null,
                                            captureStill = if (standby) captureStandby(clip) else !staticCanvasMix && stillMoving,
                                            onStillCaptured = { image, position ->
                                                if (standby) retainGestureStill(clip, true, image, position)
                                                else onStillCaptured(image, position)
                                            },
                                            onResumed = { if (standby) pair?.gestureIncoming = null else onClipResumed() },
                                            onRenderedChanged = {
                                                if (standby) pair?.reportIncoming(it) else {
                                                    canvasSurfaceRendered = it
                                                    pair?.reportOutgoing(it)
                                                }
                                            },
                                            nowPlaying = true,
                                            organicReveal = if (standby) pair?.standbyReveal(!stillMoving) else null,
                                            frameCapturePx = if (!standby && canvasOwnsAmbient && tintsOffClip && !tabletArtworkBackdrop) {
                                                CANVAS_FRAME_CAPTURE_PX
                                            } else 0,
                                            onFrameCaptured = {
                                                if (!standby && canvasOwnsAmbient && !tabletArtworkBackdrop && !lyricsOpen && !queueOpen) {
                                                    canvasFrame = it
                                                }
                                            },
                                            refreshFrameEveryMs = if (
                                                standby || !canvasOwnsAmbient || tabletArtworkBackdrop || lyricsOpen || queueOpen || dockMoving
                                            ) null else meshRefreshMs,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    val incoming = autoMixFrames?.incoming
                                    if (gesturePair == null && incoming != null && pair?.liveOutgoing == true && !pair.liveIncoming) {
                                        AutoMixIncomingStill(incoming, pair::reveal, pair.generation)
                                    }
                                }
                            }
                        }

                        // The card's slot: where the sleeve sits as a card, whether or
                        // not it is being drawn as one. Holds the stats line and takes
                        // the gestures, both of which belong to the card's place even
                        // while the artwork runs full bleed around it.
                        Box(
                            modifier = Modifier
                                // The lambda overload deliberately: the Dp one reads
                                // its arguments at composition, so an animated offset
                                // recomposes and re-measures this Box once per frame.
                                // Read at placement instead, the same movement costs a
                                // placement pass.
                                .offset { IntOffset(artStart().roundToPx(), artTop().roundToPx()) }
                                // What `.size(artSize)` measured, asked at measure
                                // time instead of composition.
                                .layout { measurable, constraints ->
                                    val side = artSize().roundToPx()
                                    val placeable = measurable.measure(
                                        constraints.constrain(Constraints.fixed(side, side)),
                                    )
                                    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
                                }
                                // Where the dismiss band starts. Read here, above the
                                // paused shrink below, so the band covers the sleeve's
                                // slot rather than the 86% of it that is drawn while
                                // paused — the ring of backdrop the shrink opens up is
                                // still the artwork as far as a finger is concerned, and
                                // a band that breathed with the shrink would hand it
                                // back and forth on every play and pause.
                                .onGloballyPositioned { dismissBandTop = it.boundsInRoot().top }
                                .graphicsLayer {
                                    // The paused shrink and the swipe nudge only make
                                    // sense on the full sleeve.
                                    val idle = cardScale()
                                    scaleX = idle
                                    scaleY = idle
                                    translationX = swipeSettle.value * (1f - p())
                                }
                                // Collapsed, the sleeve is the way back: tapping the
                                // thumbnail puts the queue or the lyrics away again.
                                .then(
                                    if (queueOpen || lyricsOpen) {
                                        Modifier.clickable {
                                            queueOpen = false
                                            closeLyrics()
                                        }
                                    } else {
                                        Modifier
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            // Measured stats stay on the sleeve's bottom centre. They
                            // fade away with Spotify's lower control deck rather than
                            // following the compact credits to the bottom edge.
                            WhileShown({ !collapsePastHalf }) {
                                SleeveNerdStats(
                                    song = song,
                                    modifier = (if (videoMode) {
                                        Modifier.align(Alignment.TopCenter).offset {
                                            IntOffset(0, (inlineVideoRect().bottom - artTop().toPx() + 4.dp.toPx()).roundToInt())
                                        }.padding(horizontal = 10.dp)
                                    } else {
                                        Modifier.align(Alignment.BottomCenter).padding(horizontal = 10.dp, vertical = 8.dp)
                                    }).graphicsLayer {
                                        alpha = (1f - p() * 2f) * spotifyChromeAlpha
                                        if (!videoMode) {
                                            val drop = BANNER_FOOT_DROP.toPx() * if (spotifyCanvasPresentation) {
                                                1f - p()
                                            } else {
                                                bannerShown()
                                            }
                                            // With the banner behind it, the cover does not shrink
                                            // when paused, only the card slot this line sits in
                                            // does: so the line is held where it is drawn paused,
                                            // at full size, and no longer slides towards the title
                                            // on play and pause. A bare card keeps its behaviour.
                                            val share = sleeveFootShare(bannerShown(), spotifyCanvasPresentation, compactPortrait)
                                            val scale = cardScale()
                                            val laidOutFromCentre = artSize().toPx() / 2f - 8.dp.toPx() - size.height / 2f + drop
                                            translationY = drop + sleeveFootHold(laidOutFromCentre, scale, share)
                                            val counter = sleeveFootCounterScale(scale, share)
                                            scaleX = counter
                                            scaleY = counter
                                        }
                                    },
                                    bestPart = {
                                        if (!videoMode) {
                                            BestPartPill(song, position, playerHaze, onSeek, overlayOpen = { overlayOpen.value })
                                        }
                                    },
                                )
                            }
                        }

                        // Fit the picture inside both axes of the sleeve area.
                        if (videoPresentation) {
                            WhileShown({ !collapsePastHalf && !docking() }) {
                                Box(
                                    modifier = Modifier
                                        .offset {
                                            val bounds = inlineVideoRect()
                                            IntOffset(bounds.left.roundToInt(), bounds.top.roundToInt())
                                        }
                                        .layout { measurable, _ ->
                                            val bounds = inlineVideoRect()
                                            val width = bounds.width.roundToInt().coerceAtLeast(1)
                                            val height = bounds.height.roundToInt().coerceAtLeast(1)
                                            val placeable = measurable.measure(Constraints.fixed(width, height))
                                            layout(width, height) { placeable.placeRelative(0, 0) }
                                        }
                                        .graphicsLayer {
                                            alpha = (1f - p() * 2f).coerceIn(0f, 1f)
                                            translationX = swipeSettle.value * (1f - p())
                                        },
                                ) {
                                    // Black with a spinner under the picture until
                                    // its first frame lands.
                                    if (!videoRendered && (videoMode || fullVideoSearching)) {
                                        VideoLoadingBackdrop(
                                            Modifier
                                                .fillMaxSize()
                                                .clip(RoundedCornerShape(10.dp)),
                                        )
                                    } else if (!videoRendered) {
                                        Box(
                                            Modifier
                                                .fillMaxSize()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Color.Black),
                                        )
                                    }
                                    if (videoMode) {
                                        MusicVideoSurface(
                                            videoId = pictureId,
                                            fit = !squareVideo,
                                            onRenderedChanged = { videoRendered = it },
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .clip(RoundedCornerShape(10.dp)),
                                        )
                                    } else if (videoStatus != null) {
                                        Text(videoStatus, color = Color.White,
                                            modifier = Modifier.align(Alignment.Center).padding(8.dp))
                                    }
                                    VideoCornerControls(
                                        fullscreen = false,
                                        onToggleFullscreen = enterFullscreen,
                                        onOpenQuality = { showVideoQuality = true },
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(8.dp),
                                    )
                                }
                            }
                        }

                        // ---- Title + menu ----
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                // Collapsed, this row shares the header with the sleeve
                                // rather than sitting under it, and the two are not the
                                // same height — centring the credits in the taller of
                                // the two boxes left them riding low against the
                                // artwork they belong to. Only as it collapses: opened
                                // out, the row is below the sleeve and owns its band.
                                // Read the animated value during placement. The Dp
                                // overload would recompose and remeasure this whole
                                // weighted player region on every animation frame.
                                .offset {
                                    IntOffset(
                                        x = 0,
                                        y = (
                                            currentTitleTop() -
                                                lerp(0.dp, (portraitHeaderHeight - THUMB_SIZE) / 2, p())
                                        ).roundToPx(),
                                    )
                                }
                                // What `.padding(start = titleStart)` laid out, asked at
                                // measure time instead of composition.
                                .layout { measurable, constraints ->
                                    val start = titleStart().roundToPx()
                                    val placeable = measurable.measure(constraints.offset(horizontal = -start))
                                    layout(
                                        constraints.constrainWidth(placeable.width + start),
                                        constraints.constrainHeight(placeable.height),
                                    ) { placeable.placeRelative(start, 0) }
                                }
                                .height(portraitHeaderHeight)
                                // Where the dismiss band ends — see its top on the
                                // artwork above. Taken from the row rather than added up
                                // from the sleeve so the gap between the two is inside
                                // the band as well: it is a gap in one block, not a seam
                                // between two, and a finger should not be able to find it.
                                .onGloballyPositioned { dismissBandBottom = it.boundsInRoot().bottom },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                Modifier
                                    .weight(1f)
                                    // Scaling the already measured type is a draw-only
                                    // operation. Animating fontSize forced both marquee
                                    // texts through shaping and measurement every frame.
                                    .graphicsLayer {
                                        val scale = 1f - 0.2f * p()
                                        scaleX = scale
                                        scaleY = scale
                                        transformOrigin = TransformOrigin(0f, 0.5f)
                                    },
                            ) {

                                // Only while these credits are the screen. Collapsed into
                                // a header over the queue or the lyrics they are a label
                                // on a list, and a label that crawls pulls the eye off
                                // whatever is being read below it.
                                //
                                // Asked inside each sliding block's content, so the
                                // switch recomposes the two lines and not the box
                                // round the whole sleeve — and asked of the panels
                                // first, so a collapse a tap asked for stops the crawl
                                // with the tap, instead of a frame into the movement.
                                val scrolls = {
                                    !(lyricsOpen || queueOpen || queueDragging) && !collapsePastSettling
                                }
                                SlidingSongInfo(
                                    song = song,
                                    transition = infoTransition,
                                    modifier = Modifier,
                                ) { infoSong ->
                                    val song = infoSong
                                    var titleOverflowing by remember { mutableStateOf(false) }
                                    val scrolling = scrolls()
                                    val artistColor = LocalPlayerAccent.current.copy(alpha = 0.72f)
                                    Column {
                                        MarqueeText(
                                            text = song.title,
                                            style = MaterialTheme.typography.titleLarge.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 20.sp,
                                                shadow = Shadow(Color.Black.copy(alpha = 0.35f), Offset(0f, 1f), 4f),
                                            ),
                                            color = LocalPlayerAccent.current,
                                            enabled = scrolling,
                                            // Before the title, in the artist line's
                                            // colour.
                                            leading = if (song.isExplicit == true) {
                                                { ExplicitBadge(color = artistColor) }
                                            } else {
                                                null
                                            },
                                            onOverflowChange = { titleOverflowing = it },
                                            // Only the tracks YouTube hands us a browse id for
                                            // lead anywhere; the rest stay plain text.
                                            modifier = Modifier.opensPage(song.albumId, onOpenAlbum),
                                        )
                                        ArtistCreditsMarquee(
                                            text = song.artist,
                                            credits = remember(song.artist, song.artists, song.artistId) {
                                                artistCredits(song.artist, song.artists, song.artistId)
                                            },
                                            style = MaterialTheme.typography.titleLarge.copy(
                                                fontWeight = FontWeight.W500,
                                                fontSize = 20.sp,
                                                shadow = Shadow(Color.Black.copy(alpha = 0.35f), Offset(0f, 1f), 4f),
                                            ),
                                            color = artistColor,
                                            enabled = scrolling,
                                            // A title that's also scrolling gets to go first —
                                            // starting together reads as clutter, so the artist
                                            // waits a beat before it joins in.
                                            startDelayMillis = if (titleOverflowing) MARQUEE_ARTIST_STAGGER_MS else 0L,
                                            onOpenArtist = onOpenArtist,
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            // Beside the credits rather than down in the toggle row:
                            // liking is about *this song*, and the row below is about
                            // how the queue plays. Guests get nothing to tap, since
                            // there's no account to record it against — except on a
                            // local file or a finished download, whose star is the
                            // device's own Liked playlist and needs no account.
                            // One frost behind both discs — see [GlassDiscPair].
                            GlassDiscPair(
                                hazeState = playerHaze,
                                overlayOpen = { overlayOpen.value },
                            ) {
                                if (signedIn || song.localUri != null) {
                                    val liked = likeStatus == LikeStatus.LIKE
                                    CircleGlyph(
                                        icon = if (liked) BitChordIcons.StarFilled else BitChordIcons.Star,
                                        contentDescription = stringResource(
                                            if (liked) Res.string.remove_from_liked else Res.string.like,
                                        ),
                                        onClick = onToggleLike,
                                        active = liked,
                                        haptic = if (liked) Haptic.ToggleOff else Haptic.ToggleOn,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                }
                                // While the lyrics are up the menu glyph becomes the share
                                // entry: the same pick mode a long-press on a line opens,
                                // only on phones where a card can actually be made. While
                                // picking it is the way back out again — the bar below
                                // already holds Share.
                                // Only once the sleeve has fully collapsed: the moment it starts
                                // coming back the glyph is the menu again.
                                // And only while the half player under the lyrics is tucked
                                // away: with it up, the screen is the player again and the
                                // glyph is its menu. A pick in progress keeps its Close
                                // whichever way the controls are.
                                val lyricsShareGlyphVisible = lyricsOpen && collapseDone && lyricsShareEnabled &&
                                    !lyrics.isNullOrEmpty() && (!lyricsControlsOpen || lyricPicker.picking)
                                CircleGlyph(
                                    icon = when {
                                        showRevertCue -> Icons.AutoMirrored.Rounded.Undo
                                        lyricsShareGlyphVisible && lyricPicker.picking -> Icons.Rounded.Close
                                        lyricsShareGlyphVisible -> Icons.Rounded.IosShare
                                        else -> Icons.Rounded.MoreHoriz
                                    },
                                    contentDescription = stringResource(
                                        when {
                                            showRevertCue -> Res.string.more
                                            lyricsShareGlyphVisible && lyricPicker.picking -> Res.string.cancel
                                            lyricsShareGlyphVisible -> Res.string.share
                                            else -> Res.string.more
                                        },
                                    ),
                                    onClick = when {
                                        showRevertCue -> onOpenMenu
                                        lyricsShareGlyphVisible && lyricPicker.picking -> lyricPicker.cancel
                                        lyricsShareGlyphVisible -> lyricPicker.beginPicking
                                        else -> onOpenMenu
                                    },
                                    haptic = if (lyricsShareGlyphVisible && !showRevertCue) {
                                        Haptic.Select
                                    } else {
                                        Haptic.Tap
                                    },
                                    modifier = Modifier.menuAnchor(),
                                )
                            }
                        }

                        // [lyricsOpen] asked first: a close has already hidden the
                        // panel, and doesn't then listen for the sleeve leaving the
                        // header — which is its first frame of moving.
                        val lyricsPanelVisible = lyricsOpen && collapseDone
                        if (lyricsPanelVisible || playerPrewarmStage >= 2) {
                                LyricsTranslationMotion(
                                    trigger = lyricsTranslation.transition,
                                    reduceMotion = lyricsTranslation.reduceMotion,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(top = portraitHeaderHeight)
                                        // Keep the prepared list measured but completely
                                        // outside hit-testing/drawing until it is needed.
                                        .offset {
                                            if (lyricsPanelVisible) IntOffset.Zero else IntOffset(100_000, 0)
                                        }
                                        // Arrives after the sleeve has finished collapsing
                                        // into the header rather than during — see
                                        // [collapseDone]. Fading lyrics in over a sleeve
                                        // still mid-collapse doubled the same movement in
                                        // two places on screen at once, and composing them
                                        // there was what made the collapse stutter.
                                        .graphicsLayer { alpha = if (lyricsPanelVisible) panelFade.value else 0f }
                                        // Above the mesh, so the share bar frosts the words
                                        // under it and not just the backdrop.
                                        .then(if (!frostOff) Modifier.hazeSource(queueHaze, zIndex = 1f) else Modifier),
                                ) { particleProgress ->
                                    LyricsPanel(
                                        lines = lyrics.orEmpty(),
                                        subLines = lyricsTranslation.subLines,
                                        trackKey = song.videoId,
                                        playhead = lyricsPlayhead,
                                        looking = !lyricsUnavailable,
                                        isPlaying = isPlaying && position.advancing,
                                        active = lyricsPanelVisible,
                                        onSeekToLine = seekToLyric,
                                        controlsOpen = lyricsControlsOpen,
                                        onRevealControls = { lyricsControlsOpen = true },
                                        onHideControls = { lyricsControlsOpen = false },
                                        translationProgress = particleProgress,
                                        onScrollingChange = { lyricsScrolling = it },
                                        canPick = lyricsShareEnabled,
                                        picking = lyricPicker.picking,
                                        picked = lyricPicker.picks,
                                        onPickLine = lyricPicker.pick,
                                        onTogglePick = lyricPicker.toggle,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }

                            // Floated over the foot of the lyrics rather than placed in
                            // the controls below them. In the controls it was a row of
                            // layout like any other, and the bottom block is measured at
                            // its natural height — so the button's 34dp came straight
                            // off the panel above it and the lyrics lost a line. Drawn
                            // here it costs the panel nothing and still reads as sitting
                            // on top of the half player, because that is where it is.
                            //
                            // Arrives and leaves on the controls' own fade: the panel is
                            // for reading, and a control parked over the words when
                            // nobody asked for the controls is one more thing between
                            // the reader and them.
                            val translateShown = lyricsPanelVisible && lyricsControlsOpen
                            val translateFade by animateFloatAsState(
                                targetValue = if (translateShown) 1f else 0f,
                                animationSpec = tween(if (translateShown) 220 else 160),
                                label = "translateFade",
                            )
                            if (translateFade > 0.01f && !lyricPicker.picking) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .graphicsLayer { alpha = translateFade },
                                ) {
                                    RomanizationToggleButton(
                                        state = lyricsTranslation.romanizationState,
                                        showingRomanization = lyricsTranslation.showingRomanization,
                                        enabled = translateShown && !lyrics.isNullOrEmpty(),
                                        onClick = lyricsTranslation.toggleRomanization,
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .graphicsLayer { alpha = translateFade },
                                ) {
                                    TranslationToggleButton(
                                        state = lyricsTranslation.translationState,
                                        showingTranslation = lyricsTranslation.showingTranslation,
                                        // Not tappable on the way out: a disc at 20%
                                        // opacity is on its way to gone, not a target.
                                        enabled = translateShown && !lyrics.isNullOrEmpty(),
                                        onClick = lyricsTranslation.toggleTranslation,
                                    )
                                }
                            }
                            // The bar arrives and leaves without a transition of its own:
                            // it is an instruction over the words, and one that has to
                            // be legible the instant it is on. Anything that animated
                            // would be over the reader's first pick anyway.
                            if (lyricPicker.picking) {
                                LyricsPickBar(
                                    shareEnabled = lyricPicker.picks.isNotEmpty() &&
                                        !lyricPicker.overBudget,
                                    onCancel = lyricPicker.cancel,
                                    onShare = lyricPicker.share,
                                    hazeState = queueHaze,
                                    modifier = Modifier.align(Alignment.BottomCenter),
                                )
                            }
                        }

                        // Toggles and the queue arrive after the sleeve has finished
                        // travelling, and leave before it starts coming back.
                        // Held back until the sleeve has settled, exactly as the lyric
                        // sheet above is — except while a finger is actually dragging
                        // the queue in. A drag is direct manipulation: the queue has to
                        // be under the finger the whole way for the gesture to mean
                        // anything, and the person doing it is setting the pace, so
                        // there is no animation of ours for the composition to trip up.
                        //
                        // Gone with [queueOpen], as the lyrics are with theirs, rather
                        // than a frame later when the sleeve first moves: listening
                        // for that frame was a recomposition on it.
                        val queueContentHeight = (queueHostHeight - ART_BOX_TOP_PAD - 18.dp)
                            .coerceAtLeast(0.dp)
                        val queueDeckInset = (queueContentHeight - maxHeight).coerceAtLeast(0.dp)
                        val queuePanelVisible = !lyricsOpen &&
                            (queueDragging || (queueOpen && queueShowing && collapseDone))
                        if (queuePanelVisible || playerPrewarmStage >= 3 || queuePaneMounted) {
                            // Retain the list's state even if it was opened before prewarm.
                            SideEffect { queuePaneMounted = true }
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .layout { measurable, constraints ->
                                        val height = queueContentHeight.roundToPx()
                                        val placeable = measurable.measure(
                                            constraints.copy(minHeight = height, maxHeight = height),
                                        )
                                        // Keep the parent's allocation for deck placement, but
                                        // never resize the queue's measured viewport mid-fling.
                                        layout(placeable.width, constraints.maxHeight) {
                                            placeable.placeRelative(0, 0)
                                        }
                                    }
                                    .padding(top = portraitHeaderHeight)
                                    .offset {
                                        if (queuePanelVisible) IntOffset.Zero else IntOffset(100_000, 0)
                                    }
                                    .graphicsLayer {
                                        alpha = if (!queuePanelVisible) {
                                            0f
                                        } else if (queueDragging) {
                                            ((queueSlide.floatValue - 0.45f) / 0.55f).coerceIn(0f, 1f)
                                        } else {
                                            panelFade.value
                                        }
                                        translationY = if (queuePanelVisible) {
                                            (1f - queueSlide.floatValue) * 26.dp.toPx()
                                        } else {
                                            0f
                                        }
                                    },
                            ) {
                                InlineQueue(
                                    queue = queue,
                                    currentIndex = queueIndex,
                                    autoplayEnabled = autoplayEnabled,
                                    autoplayMode = autoplayMode,
                                    onAutoplayModeChange = onAutoplayModeChange,
                                    controlsLocked = controlsLocked,
                                    hazeState = queueHaze,
                                    onJumpTo = onJumpTo,
                                    onRemove = onRemoveFromQueue,
                                    onMove = onMoveInQueue,
                                    onClear = onClearQueue,
                                    onSongMenu = onQueueSongMenu,
                                    onScrollingChange = { queueScrolling = it },
                                    onSwipeToQueue = onQueueSwipeToQueue,
                                    gesturesEnabled = queuePanelVisible && queueOpen && !queueDragging,
                                    undoNotice = queueUndoNotice,
                                    selection = queueSelection,
                                    onBulkAction = onQueueBulkAction,
                                    onRemoveSelected = onQueueRemoveEntries,
                                    onDragActiveChange = onQueueDragActiveChange,
                                    onAddAllToPlaylist = onQueueAddAllToPlaylist,
                                    playerDeckInset = queueDeckInset,
                                    collapsePlayerOnScroll = true,
                                    onRevealPlayer = { if (!queueSelection.active) queueControlsOpen = true },
                                    onHidePlayer = { queueControlsOpen = false },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }

                    // ---- Bottom: lyric strip, scrubber, transport, volume, toggles ----
                    // One block, measured at its natural height and pinned to the foot
                    // of the player. Whatever is left over above it is the artwork's,
                    // which is what keeps this row of controls in the same place on
                    // every screen instead of being shoved off the bottom of a tall one.
                    SlidingPlayerDeck(
                        // A pick owns the screen: the transport is hidden for as long
                        // as it is on, and a scroll that would reveal it is refused
                        // (see [LyricsPanel]'s bottom-half tap), so nothing brings the
                        // player back under somebody choosing lines.
                        visible = !lyricPicker.picking &&
                            (!lyricsOpen || lyricsControlsOpen) &&
                            (!queueOpen || (queueControlsOpen && !queueSelection.active)) &&
                            (!spotifyCanvasPresentation || spotifyCanvasControlsOpen || mixing),
                        reveal = playerDeckReveal,
                        // Back to the main player from lyrics or the queue with the
                        // deck stood down: the sleeve is about to come back out, so
                        // the deck has to hold its full height from the first frame.
                        // Asked when the deck is shown rather than read here — [p]
                        // read in this scope recomposes the whole player with it.
                        fadeIn = { !lyricsOpen && !queueOpen && p() > 0f },
                    ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.onSizeChanged { size ->
                            if (spotifyCanvasPresentation) {
                                val measuredHeight = with(density) { size.height.toDp() }
                                if (measuredHeight != spotifyCanvasDeckHeight) {
                                    spotifyCanvasDeckHeight = measuredHeight
                                }
                            }
                        },
                    ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = PLAYER_MAX_WIDTH)
                            .fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                    // Current lyric, one line, directly above the scrubber. It stays in
                    // the layout — and stays fully visible — whether or not the queue
                    // is open: dropping it would shorten this block and the controls
                    // under it would jump the moment the queue started sliding in, and
                    // fading it away behind the queue left this the one place in the
                    // player where the current line simply vanished.
                    //
                    // Switched off in Settings it goes entirely, rather than sitting
                    // there saying no lyrics were found: none were looked for. It is
                    // accompanied by a dedicated lyrics button in the bottom row. Its
                    // one-line slot remains, invisibly, so opening lyrics cannot grow
                    // the half-player merely to make room for the source label.
                    // One fixed slot for whichever line fills it. They were each
                    // left to their own height — the sung line a 20sp box, the
                    // loading, "not available", status and blank lines titleMedium's
                    // 24sp, taller again in Devanagari or Thai — so every track change
                    // (sung line → loading line) grew the deck and shrank the sleeve.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(lyricSlotHeight)
                            .then(if (lyricsStyle != LyricsStyle.DEFAULT) Modifier.clipToBounds() else Modifier),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                    if (!lyricsOpen && syncedLyricsEnabled && !hideLyricsPreview) {
                        CurrentLyricStrip(
                            lines = lyricsTranslation.displayedLyrics,
                            trackKey = song.videoId,
                            playhead = lyricsPlayhead,
                            isPlaying = isPlaying && position.advancing,
                            lyricsUnavailable = lyricsUnavailable,
                            loadingText = lyricsLoadingText,
                            // Still visible over the queue, so still a valid way in:
                            // opens the same full lyrics panel it always has, closing
                            // the queue behind it the same way the "Up next" glyph
                            // closes lyrics behind the queue.
                            onClick = openLyrics,
                        )
                    }
                    if (!lyricsOpen && !syncedLyricsEnabled) {
                        Text(
                            text = "\u00A0",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            modifier = Modifier
                                .fillMaxWidth()
                                .offset(y = 6.dp)
                                .padding(vertical = 4.dp),
                        )
                    }
                    if (lyricsOpen) {
                        LyricsStatusWithChange(
                            status = lyricsTranslation.status,
                            onStatusClick = { showLyricsProviders = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .offset(y = 6.dp)
                                .padding(vertical = 4.dp),
                        )
                    }
                    }
                    val transitionWindow by PlayerSettings.smartTransitionWindow.collectAsStateWithLifecycle()
                    PlayerScrubber(
                        shown = shown,
                        durationMs = durationMs,
                        loading = versionSwitching,
                        mixing = mixing && !scrub.scrubbing,
                        // Hidden while scrubbing: the planner is still describing
                        // where the transition *would* be, and a marker sitting under
                        // a finger that is moving the playhead invites reading it as
                        // a drag target.
                        transitionWindow = transitionWindow
                            ?.takeIf { !scrub.scrubbing && it.end > it.start }
                            ?.let { it.start..it.end },
                        onScrub = onScrub,
                        onScrubFinished = onScrubFinished,
                    ) {
                        PlaybackQualityLabel(
                            song = song,
                            isLoading = isLoading,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(horizontal = 8.dp),
                        )
                    }

                    val transport: @Composable () -> Unit = {
                        TransportRow(
                            compact = compactPortrait,
                            isPlaying = isPlaying,
                            isLoading = isLoading || audioVersionSwitching,
                            previousEnabled = !controlsLocked &&
                                (hasPrevious || pastRestartPoint),
                            nextEnabled = !controlsLocked && hasNext,
                            onPrevious = onPrevious,
                            onPlayPause = onPlayPause,
                            onNext = onNext,
                            animationsActive = !lyricPicker.picking &&
                                (!lyricsOpen || lyricsControlsOpen) &&
                                (!queueOpen || queueControlsOpen) &&
                                (!spotifyCanvasPresentation || spotifyCanvasControlsOpen || mixing),
                        )
                    }
                    if (!hideVolumeBar) {
                        // The transport rides midway between the two blocks it
                        // separates: the scrubber above it, and the volume bar and
                        // toggle row below, which sit close enough together to read
                        // as one. Both of its own gaps take half the spread, so on a
                        // tall screen it holds the centre rather than drifting up
                        // under the seek bar.
                        Spacer(Modifier.height(transportTopGap + controlSpread / 2))
                        transport()
                        Spacer(Modifier.height(transportBottomGap + controlSpread / 2))
                        VolumeRow(
                            value = { volume.level.value },
                            onValueChange = onVolumeChange,
                            onValueChangeFinished = onVolumeChangeFinished,
                        )
                        // The volume slider already has 13dp below its drawn track.
                        // Balance that invisible inset with the caption gap below the icons.
                        Spacer(Modifier.height(volumeBottomGap))
                    } else {
                        // No volume bar: the transport centres itself in the whole run
                        // between the scrubber and the bottom row instead. The run is
                        // exactly as tall as with the bar, so the half-player's height
                        // never depends on the setting — only where the transport sits.
                        // The scrubber draws its times 9dp above their slot, which
                        // leaves that much more visible room above; half of it moves
                        // from the top gap to the bottom one.
                        val run = transportTopGap + transportBottomGap + volumeBottomGap + controlSpread + VOLUME_ROW_HEIGHT
                        val lift = SCRUBBER_LABEL_LIFT / 2
                        Spacer(Modifier.height(run / 2 - lift))
                        transport()
                        Spacer(Modifier.height(run / 2 + lift))
                    }

                    playerActions(false)
                    Spacer(Modifier.height(deckBottomPadding))
                    }
                    }
                    }
                    }
                    }
                }
            }
        }
    }
    }
    }
    }
    }
}

/**
 * The upward half of the sleeve's vertical gesture: dragged up, the artwork
 * block pulls the queue in behind it, following the finger the whole way and
 * settling to whichever end it was nearer on release.
 *
 * Downward is deliberately not ours. The sheet the player sits in is what closes
 * when the sleeve is dragged that way, and it can only read a drag it was
 * allowed to see — so a downward crossing of the touch slop is left entirely
 * alone and this returns having consumed nothing at all.
 *
 * Which of the two it is can only be known at the crossing, which is why the
 * decision is made there rather than at the press. A pointer event reaches a
 * child before its parent, so consuming the very event that crossed the slop is
 * enough to keep the sheet out of an upward drag, and letting that one event
 * through is enough to hand it a downward one — the sheet's own slop detector
 * gives up the moment it sees a change already spoken for.
 *
 * @param travel how far the sleeve has to be dragged for the queue to arrive.
 * @param slide the 0..1 the player's whole layout reads off.
 * @param onHold true while the finger owns [slide] and false when it hands it
 *   back; the settling animation is parked in between so the two never write the
 *   same value on alternate frames.
 * @param onSettle the state the release decided on, which that animation then
 *   finishes reaching from wherever the finger left off.
 */
private suspend fun AwaitPointerEventScope.dragQueueIn(
    down: PointerInputChange,
    travel: Float,
    slide: MutableFloatState,
    onHold: (Boolean) -> Unit,
    onSettle: (Boolean) -> Unit,
) {
    // A block with nowhere to travel — a player not yet measured — would divide
    // by nothing and snap the queue open on the first pixel of movement.
    if (travel < 1f) return

    var pulled = 0f
    val drag = awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
        if (overSlop < 0f) {
            pulled = -overSlop
            change.consume()
        }
    }
    if (drag == null || pulled <= 0f) return

    onHold(true)
    val velocity = VelocityTracker()
    velocity.addPointerInputChange(drag)
    slide.floatValue = (pulled / travel).coerceIn(0f, 1f)
    verticalDrag(drag.id) { change ->
        velocity.addPointerInputChange(change)
        pulled -= change.positionChange().y
        slide.floatValue = (pulled / travel).coerceIn(0f, 1f)
        change.consume()
    }

    // A flick decides on its own — it says "open" without asking the finger to
    // travel at all. Anything slower goes to whichever end it got nearer to.
    val flick = -velocity.calculateVelocity().y
    val open = when {
        flick >= QUEUE_FLICK_VELOCITY -> true
        flick <= -QUEUE_FLICK_VELOCITY -> false
        else -> slide.floatValue >= QUEUE_CARRY_FRACTION
    }
    onHold(false)
    onSettle(open)
}

@Composable
private fun PosterLyricsSlot(
    spotlightLines: List<LyricLine>,
    spotlightSubLines: List<LyricLine>?,
    subAlpha: Float,
    displayedLines: List<LyricLine>,
    syncedLyricsEnabled: Boolean,
    hideLyricsPreview: Boolean,
    title: String,
    trackKey: String,
    playhead: LyricPlayhead,
    isPlaying: Boolean,
    lyricsUnavailable: Boolean,
    loadingText: String,
    onOpenLyrics: () -> Unit,
    titleTargetCoords: (() -> androidx.compose.ui.layout.LayoutCoordinates?)?,
    landscape: Boolean,
) {
    val interactiveLyrics by PlayerSettings.posterInteractiveLyrics.collectAsStateWithLifecycle()
    if (interactiveLyrics) {
        PosterLyricSpotlight(
            lines = spotlightLines,
            subLines = spotlightSubLines,
            subAlpha = subAlpha,
            title = title,
            trackKey = trackKey,
            playhead = playhead,
            isPlaying = isPlaying,
            onOpenLyrics = onOpenLyrics,
            titleTargetCoords = titleTargetCoords,
            landscape = landscape,
        )
    } else if (syncedLyricsEnabled && !hideLyricsPreview) {
        PosterPlainLyricsPreview(
            lines = displayedLines,
            trackKey = trackKey,
            playhead = playhead,
            isPlaying = isPlaying,
            lyricsUnavailable = lyricsUnavailable,
            loadingText = loadingText,
            onClick = onOpenLyrics,
            landscape = landscape,
        )
    }
}

@Composable
private fun rememberSleeveCollapse(
    lyricsOpen: Boolean,
    queueOpen: Boolean,
    queueSlide: MutableFloatState,
): State<Float> {
    val collapse = remember {
        Animatable(if (lyricsOpen || queueOpen) 1f else 0f)
    }
    var prevLyricsOpen by remember { mutableStateOf(lyricsOpen) }
    LaunchedEffect(lyricsOpen, queueOpen) {
        val wasLyricsOpen = prevLyricsOpen
        prevLyricsOpen = lyricsOpen
        val target = if (lyricsOpen || queueOpen) 1f else 0f
        if (queueOpen) {
            // Queue drives the sleeve via queueSlide; park at 1f so Queue -> Lyrics stays seamless.
            collapse.snapTo(1f)
            return@LaunchedEffect
        }
        if (!lyricsOpen && !wasLyricsOpen) {
            // Closing Queue -> Main: queueSlide owns the return animation; park at 0f
            // so handing off at the end of queueSlide never jumps to a trailing animation.
            collapse.snapTo(0f)
            return@LaunchedEffect
        }
        if (lyricsOpen) {
            // If Lyrics opened while Queue was open, mid-open, or mid-close, seed from
            // queueSlide so the sleeve continues smoothly from its current height and
            // clear queueSlide so closing Lyrics later won't hit a stale non-zero slide.
            val seed = queueSlide.floatValue
            if (seed > 0f) {
                collapse.snapTo(seed)
                queueSlide.floatValue = 0f
            }
        }
        if (collapse.value == target) return@LaunchedEffect
        collapse.animateTo(
            targetValue = target,
            animationSpec = tween(
                durationMillis = (QUEUE_TRAVEL_MS * abs(target - collapse.value)).roundToInt(),
                easing = FastOutSlowInEasing,
            ),
        )
    }
    return collapse.asState()
}
