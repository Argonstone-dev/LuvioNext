package com.argon.luvionxt.ui.screens

import com.argon.luvionxt.ui.components.uniqueKeys

import com.argon.luvionxt.ui.components.trackArtSize
import android.os.Build
import com.argon.luvionxt.R

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import com.argon.luvionxt.ui.components.horizontalSafeInsets
import com.argon.luvionxt.ui.components.liquidGlassRim
import com.argon.luvionxt.ui.components.continuous
import com.argon.luvionxt.ui.components.FadingText
import com.argon.luvionxt.ui.components.longPressMenuClickable
import com.argon.luvionxt.ui.components.menuAnchor
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import com.argon.luvionxt.data.model.LibraryState
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import com.argon.luvionxt.ui.components.PullToRefresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.compose.AsyncImagePainter
import coil3.request.ImageRequest
import com.argon.luvionxt.ui.graphics.rememberCompactArtworkRequest
import coil3.request.transformations
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material3.Surface
import com.argon.luvionxt.data.LocalAlphabet
import com.argon.luvionxt.data.YtMusicRepository
import com.argon.luvionxt.data.LocalGroups
import com.argon.luvionxt.data.OfflinePlaylists
import com.argon.luvionxt.data.matchesSearch
import com.argon.luvionxt.data.settings.LocalMusicSort
import com.argon.luvionxt.data.recentlyAddedTracks
import com.argon.luvionxt.data.sortedForDetailPage
import com.argon.luvionxt.data.sortedForLibrary
import com.argon.luvionxt.data.sortedLocalGroups
import com.argon.luvionxt.data.useTrackTags
import com.argon.luvionxt.ui.components.CoverPlaceholder
import com.argon.luvionxt.data.canvas.AppleArtistArt
import com.argon.luvionxt.data.DebugLog as Log
import com.argon.luvionxt.data.canvas.AppleArtistArtRepository
import com.argon.luvionxt.data.canvas.appleCatalogue
import com.argon.luvionxt.data.canvas.ArtistSignature
import com.argon.luvionxt.data.canvas.ArtistSignatureRepository
import com.argon.luvionxt.data.canvas.SignatureInkTransformation
import com.argon.luvionxt.data.canvas.keyColors
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import dev.chrisbanes.haze.materials.HazeMaterials
import com.argon.luvionxt.data.canvas.CanvasArtwork
import com.argon.luvionxt.data.canvas.CanvasSource
import com.argon.luvionxt.data.canvas.CanvasRepository
import com.argon.luvionxt.data.model.BrowseType
import com.argon.luvionxt.data.model.DetailPage
import com.argon.luvionxt.data.model.CARD_ART_PX
import com.argon.luvionxt.data.model.HEADER_ART_PX
import com.argon.luvionxt.data.model.PLAYER_ART_MEMORY_CACHE_KEY_EXTRA
import com.argon.luvionxt.data.model.PLAYER_ART_PX
import com.argon.luvionxt.data.model.ROW_ART_PX
import com.argon.luvionxt.data.model.HomeShelf
import com.argon.luvionxt.data.model.ShelfItem
import com.argon.luvionxt.data.settings.SongSort
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.model.SubscriptionState
import com.argon.luvionxt.data.model.UiState
import com.argon.luvionxt.data.model.artworkAt
import com.argon.luvionxt.data.model.durationMillis
import com.argon.luvionxt.data.model.playingRowMatcher
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.ui.components.DownloadedBadge
import com.argon.luvionxt.ui.components.ExplicitSongTitle
import com.argon.luvionxt.ui.components.LIBRARY_GRID_SPACING
import com.argon.luvionxt.ui.components.MessageState
import com.argon.luvionxt.ui.components.PAGE_GUTTER
import com.argon.luvionxt.ui.components.NUMBERED_ROW_DIVIDER_INSET
import com.argon.luvionxt.ui.components.RowMoreButton
import com.argon.luvionxt.ui.components.ROW_DIVIDER_INSET
import com.argon.luvionxt.ui.components.SHELF_CARD_WIDTH
import com.argon.luvionxt.ui.components.SongRow
import com.argon.luvionxt.ui.components.SearchPlayingBars
import com.argon.luvionxt.ui.components.libraryGrid
import com.argon.luvionxt.ui.components.LocalAppBackdrop
import com.argon.luvionxt.ui.components.LocalLiquidGlassEnabled
import com.argon.luvionxt.ui.components.backdrop.backdrops.layerBackdrop
import com.argon.luvionxt.ui.components.backdrop.backdrops.rememberLayerBackdrop
import com.argon.luvionxt.ui.components.glassIndicatorColor
import com.argon.luvionxt.ui.components.isGlassSupported
import com.argon.luvionxt.ui.components.lightweightLiquidGlass
import com.argon.luvionxt.ui.components.liquidGlass
import com.argon.luvionxt.ui.components.thumbnailBorder
import com.argon.luvionxt.ui.components.detailSkeleton
import com.argon.luvionxt.ui.components.topBarContentPadding
import com.argon.luvionxt.ui.components.trackColumnWidth
import com.argon.luvionxt.ui.haptics.Haptic
import com.argon.luvionxt.ui.haptics.rememberHaptics
import com.argon.luvionxt.ui.icons.BitChordIcons
import com.argon.luvionxt.ui.graphics.FADE_CURVE_STOPS
import com.argon.luvionxt.ui.graphics.smootherStep
import com.argon.luvionxt.ui.player.CanvasArtworkPlayer
import com.argon.luvionxt.ui.theme.ArtworkPalette
import com.argon.luvionxt.ui.theme.rememberArtworkPalette
import kotlin.math.roundToInt
import java.util.Locale

private const val MAX_ARTIST_SONGS = 20
private const val SONGS_PER_COLUMN = 4
private const val ARTIST_ROW_MAX_ITEMS = 5

/** The artist photo, very slightly taller than it is wide. */
private const val ARTIST_PHOTO_RATIO = 0.95f

/** The framed sleeve on a release page, as a fraction of the page width. */
private const val SLEEVE_FRACTION = 0.76f

/** ...and of its height, so a landscape window still shows the title under it. */
private const val SLEEVE_MAX_HEIGHT = 0.5f

private val SLEEVE_SHAPE = RoundedCornerShape(12.dp)
private val SLEEVE_SHADOW = 18.dp

/**
 * The tallest a full-bleed sleeve may be, as a fraction of the page's height.
 * A square the page's width that would stand taller than this — a landscape
 * window, a wide tablet — keeps the framed sleeve, so the title is never
 * pushed off the bottom of the screen.
 */
private const val FULL_BLEED_MAX_HEIGHT = 0.62f

/** How much of a full-bleed sleeve's foot dissolves into the page — the player's banner's share. */
private const val FULL_BLEED_FADE_FRACTION = 0.42f

/** How far the title rides up into that dissolve, where the sleeve has all but gone. */
private val FULL_BLEED_TITLE_OVERLAP = 44.dp

/** Shuffle and Add to Library either side of the release page's Play pill. */
private val RELEASE_SIDE_BUTTON = 50.dp
private val RELEASE_ACTION_GAP = 14.dp

/**
 * The height of the local search's filter row (the 46.dp field and the 10.dp under
 * it), in the list and pinned under the top bar alike. The pinned copy sits this
 * far above the tabs, so every place that compares the real tabs row with the pin
 * line adds it.
 */
private val SEARCH_FIELD_HEIGHT = 46.dp
private val SEARCH_FIELD_GAP = 10.dp
private val SEARCH_BAR_HEIGHT = SEARCH_FIELD_HEIGHT + SEARCH_FIELD_GAP

/** Past this the Play pill stops growing, so a tablet doesn't get a bar. */
private val RELEASE_ACTIONS_MAX_WIDTH = 420.dp
private val PILL_SHAPE = RoundedCornerShape(12.dp)

/**
 * Where the search field sits once it is open — directly under the header,
 * which is item zero. The one place that has to know, so that opening the
 * search can carry the page up to it.
 */
private const val SEARCH_ITEM_INDEX = 1

/** How long the header's Play and Shuffle take to fold away, with a little to settle. */
private const val HEADER_COLLAPSE_MS = 240L

/** The inset the header text and the action pills share. */
private val HEADER_GUTTER = PAGE_GUTTER + 8.dp

/** Extra breathing room for the editorial copy on album and artist pages. */
private val ABOUT_GUTTER = PAGE_GUTTER + 6.dp

/** The artist bio and everything below it: the page edge every page shares. */
private val ARTIST_CONTENT_GUTTER = PAGE_GUTTER

/**
 * How far past the foot of the artist photo the name is allowed to hang.
 *
 * Sat flush to the bottom of the picture it lands wherever the picture happens
 * to be busy, and on a photo with anything going on down there the name reads
 * as part of it rather than as a caption to it. Dropped clear, it sits on the
 * blurred colour instead, which has nothing in it to compete.
 */
private val HEADER_DROP = 44.dp

/** How far the artist name/logo and everything under it sit above the usual [HEADER_DROP]. */
private val ARTIST_HEADER_LIFT = 64.dp

/** The artist action row: a large Play flanked by two smaller glass circles. */
private val ARTIST_PLAY_BUTTON = 70.dp

/** A larger share of a smaller circle than the release headers' 0.44. */
private const val ARTIST_PLAY_ICON_SCALE = 0.56f
private val ARTIST_SIDE_BUTTON = 52.dp
private val ARTIST_ACTION_GAP = 24.dp

/** The title logo's widest share of the page, and tallest share of the photo. */
private const val ARTIST_LOGO_WIDTH = 0.82f

/** The signature closing the About section. */
private val ABOUT_LOGO_HEIGHT = 56.dp

/** A signature is drawn at this share of a title logo's size. */
private const val SIGNATURE_SCALE = 0.7f
private const val ARTIST_LOGO_MAX_HEIGHT = 0.30f

private const val LOGO_RETRIES = 2
private const val LOGO_RETRY_DELAY_MS = 800L

/** Vector signatures decode at this width so small files stay crisp laid out large. */
private const val SVG_DECODE_WIDTH = 1600

private val CREDIT_SEPARATOR = Regex(""",\s|\s&\s|\s(?:x|and|feat\.?|ft\.?|with)\s""", RegexOption.IGNORE_CASE)

/** Whether this reads as several artists credited together rather than one name. */
private fun String.looksLikeCredit() = CREDIT_SEPARATOR.containsMatchIn(this)

/**
 * Album / artist / playlist page. Rendered inside the main content area
 * rather than as a sheet, so the tab bar and mini player stay visible.
 *
 * The page paints itself in the artwork's own colours — one solid tint behind
 * everything, secondary text in a lighter shade of the same hue, and an accent
 * taken off the sleeve for whatever is playing. See [rememberArtworkPalette]
 * for how those are derived and kept legible.
 *
 * A release is one layer: the list, sleeve and all, on a flat colour. An
 * artist page adds [PageBackground] under it — the photograph, dissolving into
 * the tint — since that picture runs edge to edge up under the bar. Nothing in
 * either is re-blurred while the page scrolls.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    page: DetailPage,
    currentSong: Song?,
    isPlaying: Boolean,
    onSongClick: (List<Song>, Int) -> Unit,
    onSongLongPress: (Song) -> Unit,
    onSongSwipe: (Song) -> Unit,
    onShuffle: (List<Song>) -> Unit,
    /** The Play button: the songs from the top, in order. */
    onPlay: (List<Song>) -> Unit,
    onSectionItemClick: (ShelfItem) -> Unit,
    onArtistClick: (String, String) -> Unit,
    onAddSuggested: (Song) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    activeShelf: HomeShelf? = null,
    onActiveShelfChange: (HomeShelf?) -> Unit = {},
    /**
     * Holding one of the album cards on an artist page — the same menu the
     * shelves on every other tab open, so a release can be queued from
     * wherever it is seen rather than only from its own page.
     */
    onSectionItemLongPress: ((ShelfItem) -> Unit)? = null,
    /**
     * Whether the filter box is open under the header. Owned by the caller
     * because the control that opens it sits in the top bar, beside the sort
     * and overflow buttons, not on this page.
     */
    searching: Boolean = false,
    onSearchingChange: (Boolean) -> Unit = {},
    /**
     * Saves this release to the account's library, or takes it out —
     * [DetailPage.library] says which way round. Null hides the control
     * entirely, which is the answer for a guest and for the pages YouTube never
     * offers to save; there is nothing to show a signed-out user here that
     * wouldn't just be refused.
     */
    onToggleLibrary: (() -> Unit)? = null,
    /**
     * Subscribes to this artist's channel, or unsubscribes —
     * [DetailPage.subscription] says which way round. The artist page's answer
     * to [onToggleLibrary], and null in the same circumstances: a guest, or a
     * page whose header never offered the button.
     */
    onToggleSubscription: (() -> Unit)? = null,
    /** Library state of releases shown as cards on this page, by browse id. */
    releaseLibrary: Map<String, LibraryState> = emptyMap(),
    onLoadReleaseLibrary: ((String) -> Unit)? = null,
    /** Null where saving isn't offered — a guest. */
    onToggleReleaseLibrary: ((String) -> Unit)? = null,
    /**
     * How the track list is ordered — the release's own running order by
     * default, or alphabetical. Owned by the caller rather than this page
     * because the control for it lives in the top bar, alongside the account
     * photo, not in this header.
     */
    songSort: SongSort = SongSort.DEFAULT,
    /**
     * Set when this page is a device folder — Downloads, Local Music and the
     * like. The header is the same as any playlist's; under it, instead of one
     * running order, come the folder's Songs / Artists / Albums tabs. See
     * [LocalFolder].
     */
    folder: LocalFolder? = null,
    floatingBarsHeightPx: () -> Int = { 0 },
    /** Pull-to-refresh callback for cached online playlists (null for local/album/artist pages). */
    onRefreshPlaylist: (() -> Unit)? = null,
    /** Opens a nested LocalGroup (local album from artist shelf, child subfolder or breadcrumb). */
    onOpenLocalGroup: ((com.argon.luvionxt.data.LocalGroup) -> Unit)? = null,
    /** Opens the action menu for a nested LocalGroup (child subfolder or local artist album). */
    onLocalGroupLongPress: ((com.argon.luvionxt.data.LocalGroup) -> Unit)? = null,
    /**
     * Set while this playlist's songs are being rearranged: drawn in place of
     * the track list, over the same page colour, and handed the page's
     * [ArtworkPalette] so it reads as this page rather than a sheet over it.
     */
    reorder: (@Composable (ArtworkPalette) -> Unit)? = null,
) {
    val syncingPlaylistIds by com.argon.luvionxt.data.PlaylistSnapshotCache.syncingBrowseIds.collectAsStateWithLifecycle()
    val isPlaylistSyncing = onRefreshPlaylist != null && page.browseId in syncingPlaylistIds
    var manualPlaylistRefreshing by remember(page.browseId) { mutableStateOf(false) }
    LaunchedEffect(manualPlaylistRefreshing, isPlaylistSyncing) {
        if (!manualPlaylistRefreshing) return@LaunchedEffect
        if (!isPlaylistSyncing) {
            delay(350)
            if (!isPlaylistSyncing) manualPlaylistRefreshing = false
        }
    }
    val rawSongs = (page.songs as? UiState.Success)?.data.orEmpty()
    val localRoot = LocalGroups.folderOf(page.browseId)
    val isLocalDeviceRoot = page.browseId == "local:all"
    val localMusicLayout by AppSettings.localMusicLayout.collectAsStateWithLifecycle()
    val localHubHidden by AppSettings.localHubHiddenCategories.collectAsStateWithLifecycle()
    val isLocalHub = isLocalDeviceRoot && localMusicLayout == com.argon.luvionxt.data.settings.LocalMusicLayout.HUB
    val isLocalCategory = LocalFolderTab.fromCategoryBrowseId(page.browseId) != null
    val localArtistPage = localRoot != null && LocalGroups.isArtist(page.browseId)
    val localDirectoryPath = remember(page.browseId) { LocalGroups.directoryPathOf(page.browseId) }
    val localPage = isLocalDeviceRoot || isLocalCategory || localRoot == "local:all" ||
        page.browseId.startsWith(OfflinePlaylists.PREFIX)
    // For nested folder tree navigation, observe the live library index only while viewing a directory.
    val allLocalForTree = if (localDirectoryPath != null) {
        com.argon.luvionxt.data.LocalLibraryIndex.songs.collectAsStateWithLifecycle().value
    } else emptyList()
    val context = androidx.compose.ui.platform.LocalContext.current
    val externalFallbackLabel = stringResource(R.string.local_storage_external)
    val internalStorageLabel = stringResource(R.string.local_storage_internal)
    val volumeLabels by produceState(
        initialValue = com.argon.luvionxt.data.LocalStorageVolumes.peekExternalDisplayLabels(),
        key1 = localDirectoryPath != null,
    ) {
        if (localDirectoryPath != null) {
            value = withContext(Dispatchers.IO) {
                com.argon.luvionxt.data.LocalStorageVolumes.detectVolumes(context)
                    .associate { it.canonicalPath to it.label }
            }
        }
    }
    val folderTree = rememberFolderTree(
        localDirectoryPath = localDirectoryPath,
        localRoot = localRoot,
        source = allLocalForTree.ifEmpty { rawSongs },
        volumeLabels = volumeLabels,
        externalFallbackLabel = externalFallbackLabel,
        internalStorageLabel = internalStorageLabel,
    )
    val localArtistAlbums = remember(localArtistPage, localRoot, rawSongs) {
        if (localArtistPage) {
            LocalGroups.albumsOf(localRoot ?: "local:all", rawSongs, emptyList())
                .filter { it.songs.firstOrNull()?.albumName != null }
        } else emptyList()
    }
    val localArtistAlbumById = remember(localArtistAlbums) {
        localArtistAlbums.associateBy { it.browseId }
    }
    val localArtistTopRelease = remember(localArtistPage, localArtistAlbums) {
        if (!localArtistPage || localArtistAlbums.isEmpty()) {
            null
        } else {
            val latest = localArtistAlbums.maxWithOrNull(
                compareBy<com.argon.luvionxt.data.LocalGroup>(
                    { g -> g.songs.maxOfOrNull { it.localYear ?: 0 } ?: 0 },
                    { g -> g.songs.maxOfOrNull { it.localDateAddedSeconds ?: 0L } ?: 0L },
                ),
            ) ?: localArtistAlbums.first()
            val year = latest.songs.mapNotNull { it.localYear?.takeIf { y -> y > 0 } }.maxOrNull()
            ShelfItem(
                title = latest.title,
                subtitle = year?.toString() ?: latest.subtitle,
                thumbnailUrl = latest.thumbnailUrl,
                videoId = null,
                browseId = latest.browseId,
            )
        }
    }
    val albumsSectionTitle = stringResource(R.string.albums)
    val localArtistAlbumsShelf = remember(localArtistPage, localArtistAlbums, albumsSectionTitle) {
        if (!localArtistPage || localArtistAlbums.isEmpty()) {
            null
        } else {
            HomeShelf(
                title = albumsSectionTitle,
                items = localArtistAlbums.map { album ->
                    val year = album.songs.mapNotNull { it.localYear?.takeIf { y -> y > 0 } }.maxOrNull()
                    ShelfItem(
                        title = album.title,
                        subtitle = year?.toString() ?: album.subtitle,
                        thumbnailUrl = album.thumbnailUrl,
                        videoId = null,
                        browseId = album.browseId,
                    )
                },
            )
        }
    }
    var showAllLocalArtistSongs by remember(page.browseId) { mutableStateOf(false) }
    BackHandler(enabled = showAllLocalArtistSongs && !searching && activeShelf == null) {
        showAllLocalArtistSongs = false
    }
    val locale = LocalConfiguration.current.locales[0]
    val trackAlphabet = remember(locale) { LocalAlphabet(locale, ignoreThe = false) }
    val groupAlphabet = remember(locale, folder?.state?.tab) {
        LocalAlphabet(locale, ignoreThe = folder?.state?.tab in setOf(
            LocalFolderTab.ALBUMS, LocalFolderTab.ARTISTS, LocalFolderTab.ALBUM_ARTISTS,
        ))
    }
    val artistId = remember(localArtistPage, rawSongs, page.title) {
        if (!localArtistPage) null else rawSongs.asSequence()
            .flatMap { song ->
                val refs = song.artists.asSequence().filter { it.name.equals(page.title, ignoreCase = true) }
                    .mapNotNull { it.browseId }
                if (song.artist.equals(page.title, ignoreCase = true)) refs + listOfNotNull(song.artistId).asSequence() else refs
            }
            .filter { it.startsWith("UC") }.distinct().take(2).toList().singleOrNull()
    }
    var localArtistPhoto by remember(artistId, page.title) { mutableStateOf<String?>(null) }
    LaunchedEffect(artistId, page.title) {
        val id = artistId ?: return@LaunchedEffect
        localArtistPhoto = YtMusicRepository.artistLanding(id).getOrNull()
            ?.takeIf { it.name?.equals(page.title, ignoreCase = true) == true }
            ?.thumbnailUrl
    }
    // A folder keeps its own sort — the one its top bar menu sets — rather
    // than the per-page one a release takes.
    val folderSort = folder?.let { it.state.sortFor(it.state.tab, it.sort) }
    val groupSort = folderSort ?: LocalMusicSort.TITLE_ASC
    val hiResActive = folder?.state?.let { it.tab == LocalFolderTab.HI_RES || it.hiResOnly } == true
    val filteredRawSongs = remember(rawSongs, hiResActive) {
        if (hiResActive) rawSongs.filter { it.sourceHiRes } else rawSongs
    }
    val recentPlayedKeys by com.argon.luvionxt.data.LocalPlayHistory.recentKeys.collectAsStateWithLifecycle()
    val localPlayCounts by com.argon.luvionxt.data.LocalPlayHistory.playCounts.collectAsStateWithLifecycle()
    val activeTab = folder?.state?.tab
    val recent = activeTab == LocalFolderTab.RECENTLY_ADDED
    val preservePlayedOrder = activeTab == LocalFolderTab.RECENTLY_PLAYED || activeTab == LocalFolderTab.MOST_PLAYED
    // Snapshot play-history ordering when entering Recently/Most Played so tapping a row
    // does not jump tracks out from under the user's finger while browsing the list.
    val snapshotRecentKeys = remember(page.browseId, activeTab, filteredRawSongs) { recentPlayedKeys }
    val snapshotPlayCounts = remember(page.browseId, activeTab, filteredRawSongs) { localPlayCounts }
    val recentSongs = remember(filteredRawSongs, activeTab, snapshotRecentKeys, snapshotPlayCounts) {
        when (activeTab) {
            LocalFolderTab.RECENTLY_ADDED -> recentlyAddedTracks(filteredRawSongs)
            LocalFolderTab.RECENTLY_PLAYED -> com.argon.luvionxt.data.LocalPlayHistory.resolveRecentlyPlayed(filteredRawSongs, snapshotRecentKeys)
            LocalFolderTab.MOST_PLAYED -> com.argon.luvionxt.data.LocalPlayHistory.resolveMostPlayed(filteredRawSongs, snapshotPlayCounts, snapshotRecentKeys)
            else -> filteredRawSongs
        }
    }
    val playlistCount = folder?.playlists?.size ?: 0
    val initialStaticHubCounts = remember(rawSongs, playlistCount, isLocalHub) {
        if (isLocalHub && rawSongs.size <= 400) computeStaticHubCounts(rawSongs, playlistCount) else LocalHubCounts()
    }
    val staticHubCounts by produceState(
        initialValue = initialStaticHubCounts,
        key1 = rawSongs,
        key2 = playlistCount,
        key3 = isLocalHub,
    ) {
        value = if (!isLocalHub) {
            LocalHubCounts()
        } else if (rawSongs.size <= 400) {
            initialStaticHubCounts
        } else {
            withContext(Dispatchers.Default) { computeStaticHubCounts(rawSongs, playlistCount) }
        }
    }
    val initialHubCounts = remember(staticHubCounts, rawSongs, recentPlayedKeys, localPlayCounts, isLocalHub) {
        if (isLocalHub && rawSongs.size <= 400) {
            staticHubCounts.withPlayHistory(rawSongs, recentPlayedKeys, localPlayCounts)
        } else {
            staticHubCounts
        }
    }
    val hubCounts by produceState(
        initialValue = initialHubCounts,
        key1 = staticHubCounts,
        key2 = rawSongs,
        key3 = Triple(recentPlayedKeys, localPlayCounts, isLocalHub),
    ) {
        value = if (!isLocalHub) {
            LocalHubCounts()
        } else if (rawSongs.size <= 400) {
            initialHubCounts
        } else {
            withContext(Dispatchers.Default) {
                staticHubCounts.withPlayHistory(rawSongs, recentPlayedKeys, localPlayCounts)
            }
        }
    }
    val sortCacheKey = "${page.browseId}|${folderSort?.name}|${songSort.name}|${activeTab?.name}|$hiResActive|${locale.toLanguageTag()}"
    fun computeSorted(source: List<Song>): List<Song> =
        if (preservePlayedOrder) source
        else LocalGroups.getOrComputeSortedSongs(source, sortCacheKey) {
            val ascending = folderSort == LocalMusicSort.TITLE_ASC || (folderSort == null && songSort == SongSort.TITLE_ASC)
            val descending = folderSort == LocalMusicSort.TITLE_DESC || (folderSort == null && songSort == SongSort.TITLE_DESC)
            if (localPage && (ascending || descending)) source.sortedWith { a, b ->
                if (ascending) trackAlphabet.compare(a.title, b.title) else trackAlphabet.compare(b.title, a.title)
            }
            else if (folderSort != null) source.sortedForLibrary(folderSort) else source.sortedForDetail(songSort, trackAlphabet)
        }
    val scanProgress = if (folder?.onRefreshIndex != null) {
        val phases = remember {
            com.argon.luvionxt.data.LocalLibraryIndex.progress
                .map { it.copy(processed = 0, total = 0, discovered = 0) }
                .distinctUntilChanged()
        }
        val initialPhase = com.argon.luvionxt.data.LocalLibraryIndex.progress.value
            .copy(processed = 0, total = 0, discovered = 0)
        phases.collectAsStateWithLifecycle(initialValue = initialPhase).value
    } else com.argon.luvionxt.data.LocalLibraryIndex.ScanProgress()
    // The initial index can be large, so prepare it off-thread. Once that
    // snapshot has appeared, a menu change only sorts the same in-memory rows.
    val hasPreparedThisInput = remember(recentSongs) { mutableStateOf(false) }
    val cachedSorted = LocalGroups.peekCachedSortedSongs(recentSongs, sortCacheKey)
        ?: if ((!scanProgress.isActive && recentSongs.size <= 400) || hasPreparedThisInput.value) {
            computeSorted(recentSongs)
        } else null
    val preparedLocalSongs = if (localPage && recentSongs.isNotEmpty()) {
        rememberPreparedLocalRows(sortCacheKey, recentSongs, cachedSorted, ::computeSorted)
    } else null
    SideEffect {
        if (!hasPreparedThisInput.value &&
            LocalGroups.peekCachedSortedSongs(recentSongs, sortCacheKey) != null
        ) hasPreparedThisInput.value = true
    }
    val localSongsPreparing = localPage && recentSongs.isNotEmpty() && preparedLocalSongs == null
    val songs = if (localPage) {
        preparedLocalSongs.orEmpty()
    } else {
        var asyncSorted by remember(recentSongs, sortCacheKey) { mutableStateOf<List<Song>?>(cachedSorted) }
        LaunchedEffect(recentSongs, sortCacheKey, cachedSorted) {
            asyncSorted = cachedSorted ?: withContext(Dispatchers.Default) { computeSorted(recentSongs) }
        }
        cachedSorted ?: asyncSorted ?: recentSongs
    }
    // What a numbered row shows regardless of [songSort] — an album's track
    // numbers are the sleeve's own and must not relabel themselves to match
    // wherever a sort put the row. An album grouped off a device's files
    // numbers from its tags where they say, since a release with a track
    // missing must not renumber the rest.
    val originalTrackNumbers = remember(rawSongs, folder != null) {
        if (folder != null) emptyMap()
        else {
            val byTag = rawSongs.useTrackTags()
            rawSongs.withIndex().associate { (i, s) -> s.videoId to ((if (byTag) s.trackNumber else null) ?: (i + 1)) }
        }
    }
    val isArtist = page.type == BrowseType.ARTIST
    val isArtistLayout = isArtist || localArtistPage
    val isLocalAlbum = localRoot != null && LocalGroups.isAlbum(page.browseId)
    // Whether the top release card's album is already saved isn't on the shelf
    // item; it is read off the album once, as soon as the card is known.
    val topReleaseId = if (isArtist) page.sections.topRelease()?.browseId else null
    LaunchedEffect(topReleaseId) { topReleaseId?.let { onLoadReleaseLibrary?.invoke(it) } }
    // Apple Music's hero photo and title logo for this artist, found by name and
    // confirmed by a shared title in both catalogues — so it waits for the
    // page's songs. Works for both online and local artist/album-artist pages
    // (including in Pure Local Mode) and falls back silently when offline.
    val isGenericArtistName = remember(page.title) {
        val norm = page.title.trim().lowercase(java.util.Locale.ROOT)
        norm.isEmpty() || norm in GENERIC_ARTIST_NAMES
    }
    var appleArt by remember(page.browseId) {
        mutableStateOf(if (isArtistLayout && !isGenericArtistName) AppleArtistArtRepository.cached(page.browseId) else null)
    }
    val songsLoading = page.songs is UiState.Loading
    LaunchedEffect(page.browseId, page.title, songsLoading, localArtistPage, rawSongs.size, isGenericArtistName) {
        if (isArtistLayout && !songsLoading && !isGenericArtistName) {
            val lookupName = if (localArtistPage) {
                primaryArtistForArtworkLookup(page.title).ifBlank { page.title }
            } else {
                page.title
            }
            val catalogue: () -> List<String> = if (localArtistPage) {
                { localArtistAppleCatalogue(rawSongs, localArtistAlbums) }
            } else {
                { page.appleCatalogue() }
            }
            appleArt = AppleArtistArtRepository.artFor(page.browseId, lookupName, catalogue) ?: appleArt
        }
    }
    // Secondary provider: handwritten signature from the user's own
    // artist-signature API. Drawn only when Apple has no title logo.
    val signatureEnabled by AppSettings.signatureApiEnabled.collectAsStateWithLifecycle()
    val signatureBaseUrl by AppSettings.signatureApiUrl.collectAsStateWithLifecycle()
    val signatureUpdates by ArtistSignatureRepository.updates.collectAsStateWithLifecycle()
    var signature by remember(page.browseId) { mutableStateOf<ArtistSignature?>(null) }
    // Opened from a track, the title is the whole credit ("A, B & C") until the
    // page loads and swaps in the one artist's name. Searching a credit finds
    // nobody, so a title that reads as several artists waits for that swap; any
    // other name starts the moment the page opens.
    val nameSettled = !page.title.looksLikeCredit() || page.songs !is UiState.Loading
    LaunchedEffect(page.browseId, page.title, nameSettled, signatureEnabled, signatureBaseUrl, signatureUpdates, isGenericArtistName) {
        if (!isArtistLayout || !nameSettled || isGenericArtistName) return@LaunchedEffect
        val base = ArtistSignatureRepository.effectiveBaseUrl(signatureEnabled, signatureBaseUrl)
        if (base == null) {
            signature = null
            return@LaunchedEffect
        }
        // Bounded retries with backoff: a sleeping self-hosted API needs
        // ~30-60s to wake (Render free tier), and a single miss here would
        // otherwise stand until the page is reopened. Genuine misses aren't
        // cached, so retrying is cheap. Covers roughly a full wake cycle.
        val backoff = listOf(0L, 5_000L, 15_000L, 30_000L)
        for (wait in backoff) {
            if (wait > 0) delay(wait)
            signature = ArtistSignatureRepository.cached(page.title, base)
                ?: ArtistSignatureRepository.signatureFor(page.title, base)
                ?: signature
            if (signature != null) return@LaunchedEffect
        }
    }
    val localArtistFallbackCover = remember(localArtistPage, rawSongs) {
        if (localArtistPage) LocalGroups.bestCover(rawSongs) else null
    }
    val effectiveLocalArtistHero = localArtistPhoto ?: page.thumbnailUrl ?: localArtistFallbackCover
    val isLocalPlaylist = OfflinePlaylists.isOfflinePlaylist(page.browseId) && !OfflinePlaylists.isLikedPage(page.browseId)
    val isLocalDirectory = localDirectoryPath != null
    val hasCustomPlaylistCover = isLocalPlaylist && OfflinePlaylists.get(page.browseId)?.customCoverUrl() != null
    val collageCovers = remember(isLocalPlaylist, hasCustomPlaylistCover, isLocalDirectory, rawSongs, folderTree) {
        val src = folderTree?.allRecursiveSongs ?: rawSongs
        if ((isLocalPlaylist && !hasCustomPlaylistCover) || isLocalDirectory) {
            LocalGroups.latestUniqueCovers(src, newestFirst = false, byDateAdded = isLocalDirectory, limit = 4)
        } else emptyList()
    }
    val localBestCover = remember(isLocalDeviceRoot, isLocalCategory, page.thumbnailUrl, rawSongs) {
        if (isLocalDeviceRoot || isLocalCategory || page.thumbnailUrl != null) null
        else LocalGroups.bestCover(rawSongs)
    }
    val detailArtworkUrl = appleArt?.heroUrl
        ?: if (collageCovers.isNotEmpty()) collageCovers.first()
        else (effectiveLocalArtistHero ?: page.thumbnailUrl ?: localBestCover)
    val paletteState = rememberDetailPalette(
        imageUrl = detailArtworkUrl,
        keyColors = appleArt?.keyColors(),
        canUseMesh = !isLocalHub && (isArtistLayout || page.type == BrowseType.ALBUM || isLocalAlbum),
    )
    val palette = paletteState.palette

    // Narrowing the running order in place — the release equivalent of the
    // filter box on the Local Music tab, and the one thing a long track list
    // needs that scrolling can't give it. [searching] says whether it is open;
    // the text itself is the page's, and goes when the box does: a filter left
    // on an album that was closed and reopened would be a page that appears to
    // have lost most of its tracks.
    var query by rememberSaveable(page.browseId) { mutableStateOf("") }
    // Whether the field still owes the keyboard an appearance. Held here rather
    // than in the field, which is a row in a lazy list: scrolled out of sight it
    // is disposed, and a field that asks for focus every time it is composed
    // would throw the keyboard back up each time it scrolled into view.
    var focusSearch by remember(page.browseId) { mutableStateOf(false) }
    val closeSearch = { onSearchingChange(false) }
    // Back closes the search first — this handler is registered after the one
    // that pops the page, so it is the one that answers while it's enabled.
    BackHandler(enabled = searching) { closeSearch() }

    // Each surviving row still knows where it sat in the full running order, so
    // an album's track numbers stay the album's rather than becoming positions
    // in the filtered list.
    // Debounce search on large libraries (> 400 tracks) so typing never blocks the UI thread on DAPs/Head-Units.
    val effectiveQuery by produceState(initialValue = query, key1 = query, key2 = songs.size > 400) {
        if (query.isBlank() || songs.size <= 400) {
            value = query
        } else {
            delay(120L)
            value = query
        }
    }
    // With nothing typed this is the whole list, on a device folder too. A state
    // that is produced keeps its last value while the next is computed, so the
    // first letter finds the full list still standing here for the frame it takes
    // to filter it; held empty, it read as "Nothing matches" for that frame.
    // The first value is worked out once: the parameter would be evaluated on every
    // recomposition and thrown away, a full copy of a big library each time.
    val needsIndexedMatches = folder == null || effectiveQuery.isNotBlank()
    val firstMatches = remember {
        if (!needsIndexedMatches) emptyList()
        else if (effectiveQuery.isBlank()) songs.withIndex().toList()
        else songs.matching(effectiveQuery)
    }
    val matches by produceState(
        initialValue = firstMatches,
        key1 = songs,
        key2 = effectiveQuery,
        key3 = needsIndexedMatches,
    ) {
        if (!needsIndexedMatches) {
            value = emptyList()
            return@produceState
        }
        fun compute() = if (effectiveQuery.isBlank()) songs.withIndex().toList() else songs.matching(effectiveQuery)
        value = if (songs.size > 400) withContext(Dispatchers.Default) { compute() } else compute()
    }
    val hubPlaylists = folder?.playlists.orEmpty()
    val hubSearchResult by produceState(
        initialValue = LocalHubSearchResult(),
        key1 = rawSongs,
        key2 = hubPlaylists,
        key3 = if (isLocalHub && searching) effectiveQuery else "",
    ) {
        if (!isLocalHub || !searching || effectiveQuery.isBlank()) {
            value = LocalHubSearchResult()
        } else {
            value = withContext(Dispatchers.Default) {
                computeLocalHubSearch(rawSongs, hubPlaylists, effectiveQuery)
            }
        }
    }
    // What a tap plays: the filtered set of tracks currently standing in the
    // list. When no filter is active, use `songs` directly (zero wrapper allocations).
    val queue = remember(songs, matches, effectiveQuery) {
        if (effectiveQuery.isBlank()) songs else matches.map { it.value }
    }
    // A tap on a search result plays that song and carries on through the whole
    // library in its running order, not only through the matches; the songs
    // narrowed to are listed, the library is what plays on.
    val playFromLibrary: (List<Song>, Int) -> Unit = { list, index ->
        // `matches` is rebuilt after the library changes (a sort, a rescan), so
        // an index it still holds from the old list is only trusted when it
        // lands on the very song that was tapped.
        val tapped = list.getOrNull(index)
        val original = if (localPage && effectiveQuery.isNotBlank()) {
            matches.getOrNull(index)?.index?.takeIf { songs.getOrNull(it)?.videoId == tapped?.videoId }
        } else null
        if (original != null) onSongClick(songs, original) else onSongClick(list, index)
    }
    // A local search's filter field stays pinned under the top bar while the list
    // scrolls, on every tab, so the text can be changed from anywhere in it.
    val pinSearch = searching && localPage
    // Play and Shuffle sit inside that field: only for a list of songs, not on the
    // Albums or Artists tabs, which list groups. Present from the moment the search
    // opens, playing the whole list while nothing is typed.
    val searchPlays = pinSearch && folder?.state?.tab?.isTrackList != false
    val localSongKeys = remember(queue) { uniqueKeys(queue) { "local-song:${it.videoId}" } }
    // Resolve the highlighted track only when the queue or current song changes,
    // not whenever the lazy list recomposes while scrolling.
    val currentQueueRow = remember(queue, currentSong) { playingRowMatcher(queue, currentSong) }
    val suggested = remember(page.suggestedSongs, effectiveQuery) {
        page.suggestedSongs.matching(effectiveQuery).map { it.value }
    }

    val suggestedKeys = remember(suggested) { uniqueKeys(suggested) { it.videoId } }
    val displayedSections = remember(page.sections, localArtistPage, searching, localArtistAlbumsShelf) {
        if (localArtistPage && !searching && localArtistAlbumsShelf != null) {
            listOf(localArtistAlbumsShelf)
        } else {
            page.sections
        }
    }
    val sectionKeys = remember(displayedSections) { uniqueKeys(displayedSections) { it.title } }
    val handleSectionItemClick: (ShelfItem) -> Unit = { item ->
        val localGroup = item.browseId?.let { localArtistAlbumById[it] }
        if (localGroup != null && onOpenLocalGroup != null) {
            onOpenLocalGroup(localGroup)
        } else {
            onSectionItemClick(item)
        }
    }
    val handleSectionItemLongPress: ((ShelfItem) -> Unit)? =
        if (onSectionItemLongPress != null || (localArtistPage && onLocalGroupLongPress != null)) {
            { item ->
                val localGroup = item.browseId?.let { localArtistAlbumById[it] }
                if (localGroup != null && onLocalGroupLongPress != null) {
                    onLocalGroupLongPress(localGroup)
                } else {
                    onSectionItemLongPress?.invoke(item)
                }
            }
        } else null

    // A device folder's tab and Downloads selection. The selection answers
    // Back before the search does: it is registered after it, so it is asked
    // first while it is on.
    val folderState = folder?.state
    val (folderGroups, folderGroupsLoading) = if (folder != null && folderState != null) {
        rememberLocalFolderGroups(page.browseId, folder, folderState.tab, filteredRawSongs, effectiveQuery, scanProgress.isActive)
    } else {
        emptyList<com.argon.luvionxt.data.LocalGroup>() to false
    }
    BackHandler(enabled = folderState?.selecting == true) { folderState?.clear() }

    // What marks a row as already downloaded, tinted from the sleeve like the
    // rest of the page. Null on any page that is itself a reading of this
    // device — the Downloads folder, one downloaded playlist — where every row
    // qualifies and the badge would be decoration rather than information.
    val downloadedTint = palette.accent.takeUnless { page.browseId.startsWith("local:") }

    // Animated cover art on the header, the same feature the player has.
    // Albums only: a playlist's artwork is a collage and an artist page's is a
    // photograph, and neither is something a label publishes a canvas for.
    val canvasEnabled by AppSettings.animatedCanvas.collectAsStateWithLifecycle()
    val fullBleedArtwork by AppSettings.fullBleedDetailArtwork.collectAsStateWithLifecycle()
    val prioritizeSpotifyCanvas by AppSettings.effectivePrioritizeSpotifyCanvas.collectAsStateWithLifecycle()
    val disableSpotifyCanvas by AppSettings.disableSpotifyCanvas.collectAsStateWithLifecycle()
    // The credit line the header shows is the artist as far as the catalogue
    // services are concerned. A browse card's subtitle sometimes omits it, in
    // which case the tracks themselves know who it is.
    val credit = if (isLocalAlbum) {
        resolveLocalAlbumCanvasCredit(rawSongs)
            .ifBlank { page.headerLines(songs.size).first.ifBlank { songs.firstOrNull()?.artist.orEmpty() } }
    } else {
        page.headerLines(songs.size).first.ifBlank { songs.firstOrNull()?.artist.orEmpty() }
    }
    var canvas by remember(page.browseId) { mutableStateOf<CanvasArtwork?>(null) }
    LaunchedEffect(page.browseId, page.title, credit, songsLoading, canvasEnabled, prioritizeSpotifyCanvas, disableSpotifyCanvas) {
        // An artist's clip is set below, by the lookup that finds it.
        if (isArtistLayout) return@LaunchedEffect
        val isAlbumPage = page.type == BrowseType.ALBUM || isLocalAlbum
        if (!canvasEnabled || !isAlbumPage) {
            canvas = null
            return@LaunchedEffect
        }
        // Wait for local album tracks to populate before looking up so a
        // placeholder subtitle never locks a permanent miss in CanvasRepository.
        if (isLocalAlbum && songsLoading && rawSongs.isEmpty()) return@LaunchedEffect
        // As on the player: the credit fills in once the tracks load, so this
        // can run twice. Keep a clip that is already playing if the second
        // pass comes back empty.
        if (disableSpotifyCanvas && canvas?.source == CanvasSource.SPOTIFY) canvas = null
        val lookupCredit = if (isLocalAlbum) primaryArtistForArtworkLookup(credit).ifBlank { credit } else credit
        canvas = CanvasRepository.canvasForAlbum(page.title, lookupCredit) ?: canvas
    }
    // An artist's clip comes with the same Apple lookup as its photograph.
    val artistVideo = appleArt?.videoUrl
    LaunchedEffect(artistVideo, canvasEnabled, isArtistLayout) {
        if (isArtistLayout) canvas = artistVideo?.takeIf { canvasEnabled }?.let { CanvasArtwork(url = it) }
    }
    val visibleCanvas = canvas?.takeIf { !disableSpotifyCanvas || it.source != CanvasSource.SPOTIFY }

    // Opening the search carries the page up to it, so the field lands just
    // clear of the frosted bar with the tracks under it rather than at the foot
    // of a screen still filled with artwork. Done as an effect rather than in
    // the tap, so the row it scrolls to is already in the list by the time it
    // runs.
    val searchStop = with(LocalDensity.current) { topBarContentPadding().roundToPx() }
    val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val showAllSongsListState = androidx.compose.runtime.saveable.rememberSaveable(
        page.browseId,
        saver = LazyListState.Saver,
    ) { LazyListState() }
    val activeDetailListState = if (showAllLocalArtistSongs) showAllSongsListState else listState
    LaunchedEffect(searching, activeDetailListState) {
        if (searching) {
            focusSearch = true
            // A local page folds its Play and Shuffle away as the search opens:
            // let that finish, or the scroll chases a header still changing height.
            if (localPage && !reduceAnimation) delay(HEADER_COLLAPSE_MS)
            activeDetailListState.animateScrollToItem(SEARCH_ITEM_INDEX, -searchStop)
        } else {
            query = ""
        }
    }

    AnimatedContent(
        targetState = activeShelf to showAllLocalArtistSongs,
        transitionSpec = {
            val isPush = (targetState.first != null && initialState.first == null) ||
                (targetState.second && !initialState.second)
            if (reduceAnimation) {
                if (isPush) {
                    ContentTransform(
                        targetContentEnter = slideInHorizontally(tween(160, easing = FastOutSlowInEasing)) { it },
                        initialContentExit = slideOutHorizontally(tween(160, easing = FastOutSlowInEasing)) { -it / 4 },
                        targetContentZIndex = 1f,
                    )
                } else {
                    ContentTransform(
                        targetContentEnter = slideInHorizontally(tween(160, easing = FastOutSlowInEasing)) { -it / 4 },
                        initialContentExit = slideOutHorizontally(tween(160, easing = FastOutSlowInEasing)) { it },
                        targetContentZIndex = 0f,
                    )
                }
            } else if (isPush) {
                ContentTransform(
                    targetContentEnter = fadeIn(tween(150, easing = FastOutSlowInEasing)),
                    initialContentExit = ExitTransition.KeepUntilTransitionsFinished,
                    targetContentZIndex = 1f,
                )
            } else {
                ContentTransform(
                    targetContentEnter = EnterTransition.None,
                    initialContentExit = fadeOut(tween(140, easing = FastOutSlowInEasing)),
                    targetContentZIndex = 0f,
                )
            }
        },
        label = "artist_shelf_transition",
        modifier = modifier.fillMaxSize().clipToBounds(),
    ) { (targetShelf, targetShowAllLocalSongs) ->
        if (targetShelf == null) {
            val effectiveListState = if (targetShowAllLocalSongs) showAllSongsListState else listState
            // An artist's photograph dissolves into [ArtworkPalette.wash]; a
            // release's sleeve sits framed on one flat colour with nothing to
            // dissolve, so it takes the same [ArtworkPalette.background] the
            // bars at either end of the screen are already fading into.
            val pageColor = if (isArtistLayout) palette.wash else palette.background
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides palette.onBackground) {
            BoxWithConstraints(Modifier.fillMaxSize().background(pageColor)) {
                if (paletteState.useMesh) {
                    DetailMeshBackdrop(
                        imageUrl = detailArtworkUrl,
                        fallback = pageColor,
                        modifier = Modifier.matchParentSize(),
                    )
                }
                val layoutDir = LocalLayoutDirection.current
                val safeHorizontal = horizontalSafeInsets.asPaddingValues()
                val safeStart = safeHorizontal.calculateStartPadding(layoutDir)
                val safeEnd = safeHorizontal.calculateEndPadding(layoutDir)
                val safeWidth = (maxWidth - safeStart - safeEnd).coerceAtLeast(240.dp)
                // Measured rather than read off the window. The player runs
                // full-screen at every window size, so this page's own width in
                // landscape is the *whole* window. Straight off that width, the ratio hands back
                // a picture taller than the window itself — the artwork and track list
                // end up scrolled out of sight beneath what reads as a blank page.
                // Capping against the window's own height is what keeps the ratio's
                // math honest once the width it's fed is no longer guaranteed to be
                // the narrow one it was written for.
                val artHeight = (maxWidth / ARTIST_PHOTO_RATIO).coerceAtMost(maxHeight * 0.6f)
                val sleeveSize = (maxWidth * SLEEVE_FRACTION).coerceAtMost(maxHeight * SLEEVE_MAX_HEIGHT)
                val fullBleedSleeve = fullBleedArtwork && maxWidth <= maxHeight * FULL_BLEED_MAX_HEIGHT
                val isCompactLandscape = maxWidth > maxHeight && maxHeight < 480.dp
                // A folder's grid view: the same column count the Library's
                // "Show all" grids reach at this width.
                val tab = folderState?.tab
                val grouped = tab != null && !tab.isTrackList
                val titleSort = if (grouped) groupSort else folderSort
                val alphabetic = titleSort == LocalMusicSort.TITLE_ASC || titleSort == LocalMusicSort.TITLE_DESC ||
                    (titleSort == null && songSort in setOf(SongSort.TITLE_ASC, SongSort.TITLE_DESC))
                val indexAlphabet = if (grouped) groupAlphabet else trackAlphabet
                val libraryScrollStyle by AppSettings.libraryScrollStyle.collectAsStateWithLifecycle()
                val useScrollBar = libraryScrollStyle == com.argon.luvionxt.data.settings.LibraryScrollStyle.SCROLL_BAR
                val isImmersiveArtistOrAlbum = isArtistLayout || page.type == BrowseType.ALBUM || isLocalAlbum
                val suppressFastScroll = isLocalHub || isImmersiveArtistOrAlbum
                val totalScrollItems = if (grouped) folderGroups.size else queue.size
                val letterCacheKey = remember(alphabetic, grouped, folderGroups, queue, indexAlphabet, useScrollBar, suppressFastScroll) {
                    if (!alphabetic || useScrollBar || suppressFastScroll) {
                        ""
                    } else if (grouped) {
                        "g:${System.identityHashCode(folderGroups)}:${folderGroups.size}:${folderGroups.firstOrNull()?.browseId.orEmpty()}:${folderGroups.lastOrNull()?.browseId.orEmpty()}:${indexAlphabet.hashCode()}"
                    } else {
                        "s:${System.identityHashCode(queue)}:${queue.size}:${queue.firstOrNull()?.videoId.orEmpty()}:${queue.lastOrNull()?.videoId.orEmpty()}:${indexAlphabet.hashCode()}"
                    }
                }
                val initialLetterOffsets = remember(letterCacheKey) {
                    if (letterCacheKey.isEmpty()) emptyMap()
                    else LocalGroups.peekLetterPositions(letterCacheKey)
                        ?: if (totalScrollItems <= 400) {
                            LocalGroups.getOrComputeLetterPositions(letterCacheKey) {
                                val titles = if (grouped) folderGroups.map { it.title } else queue.map { it.title }
                                localLetterPositions(titles, 0, 1, indexAlphabet)
                            }
                        } else emptyMap()
                }
                val baseLetterOffsets by produceState(
                    initialValue = initialLetterOffsets,
                    key1 = letterCacheKey,
                ) {
                    if (letterCacheKey.isEmpty()) {
                        value = emptyMap()
                        return@produceState
                    }
                    LocalGroups.peekLetterPositions(letterCacheKey)?.let {
                        value = it
                        return@produceState
                    }
                    value = withContext(Dispatchers.Default) {
                        LocalGroups.getOrComputeLetterPositions(letterCacheKey) {
                            val titles = if (grouped) folderGroups.map { it.title } else queue.map { it.title }
                            localLetterPositions(titles, 0, 1, indexAlphabet)
                        }
                    }
                }
                val sections = baseLetterOffsets.size
                val listScrollable by remember(effectiveListState) {
                    derivedStateOf { effectiveListState.canScrollForward || effectiveListState.canScrollBackward }
                }
                val totalLazyItems by remember(effectiveListState) {
                    derivedStateOf { effectiveListState.layoutInfo.totalItemsCount }
                }
                var letterPreview by remember(page.browseId, tab) { mutableStateOf<String?>(null) }
                // Guarantee zero dead-zones on scrollable lists and playlists, while keeping
                // immersive Artist, Album Artist, and Album screens (both Local and Online)
                // completely clean with zero vertical scroll bar, A–Z rail, or 32dp gutter overlap.
                val showAlphabetRail = !suppressFastScroll && !useScrollBar && alphabetic && sections > 1
                val showContinuousBar = !suppressFastScroll && !showAlphabetRail && (totalScrollItems >= 12 || listScrollable)
                val hasFastScroll = !suppressFastScroll && (showAlphabetRail || showContinuousBar)
                // Keep the 32.dp right gutter strictly deterministic before layout so rows and
                // grid column counts never jump sideways after the first frame.
                val reserveGutter = !suppressFastScroll && reorder == null && (
                    showAlphabetRail || totalScrollItems >= 12
                    )
                val wantedGutter = if (reserveGutter) 32.dp else 0.dp
                // Kept as it was while a search is open: the letters come from the
                // matches, so a few of them leave one section and the gutter would
                // switch off, widening every row sideways as the text is typed.
                // Per tab, and while searching it only grows: a search restored already
                // open (a rotation) or a list still loading starts from what is wanted
                // then, and widens to it once it is known, never the other way round.
                var keptGutter by remember(page.browseId, tab) { mutableStateOf(wantedGutter) }
                if (keptGutter != wantedGutter && (!searching || wantedGutter > keptGutter)) {
                    SideEffect { keptGutter = wantedGutter }
                }
                val gutter = if (searching) keptGutter else wantedGutter
                val gridColumns = libraryGrid(safeWidth - PAGE_GUTTER * 2 - gutter).columns
                val tabFadeAlpha = remember(page.browseId) { Animatable(1f) }
                val tabSlideOffset = remember(page.browseId) { Animatable(0f) }
                var previousFolderTab by remember(page.browseId) { mutableStateOf(folderState?.tab) }
                val currentFolderTab = folderState?.tab
                LaunchedEffect(currentFolderTab, reduceAnimation) {
                    val prev = previousFolderTab
                    previousFolderTab = currentFolderTab
                    if (prev != null && currentFolderTab != null && prev != currentFolderTab) {
                        if (reduceAnimation) {
                            val dir = if (currentFolderTab.ordinal >= prev.ordinal) 1f else -1f
                            tabFadeAlpha.snapTo(1f)
                            tabSlideOffset.snapTo(dir * 28f)
                            tabSlideOffset.animateTo(0f, tween(150, easing = FastOutSlowInEasing))
                        } else {
                            tabSlideOffset.snapTo(0f)
                            tabFadeAlpha.snapTo(0.25f)
                            tabFadeAlpha.animateTo(1f, tween(150, easing = FastOutSlowInEasing))
                        }
                    }
                }
                val tabTransitionModifier = if (currentFolderTab != null) {
                    Modifier.graphicsLayer {
                        if (reduceAnimation) {
                            translationX = tabSlideOffset.value
                        } else {
                            alpha = tabFadeAlpha.value
                        }
                    }
                } else {
                    Modifier
                }
                val tabScrollScope = rememberCoroutineScope()
                val tabStickyPx = with(LocalDensity.current) { topBarContentPadding().roundToPx() }
                // The pinned search field, when a local search has one, sits above the pinned tabs.
                val searchBarPx = if (pinSearch) with(LocalDensity.current) { SEARCH_BAR_HEIGHT.roundToPx() } else 0
                // The pill bar's row is fixed by what sits above it, so it is computed
                // rather than remembered from when it last happened to be on screen.
                val tabsRowIndex = 1 + (if (searching) 1 else 0) +
                    (if (!page.description.isNullOrBlank() && page.type == BrowseType.ALBUM) 1 else 0)
                // The device library keeps where each tab was left across restarts: a
                // long list should not drop back to the top with every launch.
                val keepsScroll = folder != null && folderState != null && (page.browseId == "local:all" || isLocalCategory)
                val scrollPrefs = LocalContext.current.getSharedPreferences("local_music_view", 0)
                fun keepScroll(scrollTab: LocalFolderTab, index: Int, offset: Int) {
                    val key = "scroll:${page.browseId}:${scrollTab.name}"
                    if (index == 0 && offset == 0) scrollPrefs.edit().remove(key).apply()
                    else scrollPrefs.edit().putString(key, "$index:$offset").apply()
                }
                // False until the position kept from the last run has been tried.
                var scrollSettled by remember(page.browseId) { mutableStateOf(folderState?.diskScrollApplied == true) }
                // A restore that gave up leaves the top of its tab showing; that top is
                // not the listener's choice, so it is not saved over the position kept.
                var gaveUpTab by remember(page.browseId) { mutableStateOf<LocalFolderTab?>(null) }
                val searchingNow by rememberUpdatedState(searching)
                // Rows still being prepared leave the list short, so a position read
                // from it then is a clamped one, not where the listener was.
                val rowsLoading by rememberUpdatedState(folderGroupsLoading || localSongsPreparing)
                fun savableScroll(scrollTab: LocalFolderTab, index: Int, offset: Int): Boolean =
                    keepsScroll && scrollSettled && !searchingNow && !rowsLoading &&
                        !(gaveUpTab == scrollTab && index == 0 && offset == 0)
                val folderTabsScroll = rememberScrollState()
                val onSelectFolderTab: (LocalFolderTab) -> Unit = { nextTab ->
                    if (folderState != null && folderState.tab != nextTab) {
                        val prev = folderState.tab
                        val tabsInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "folder-tabs" }
                        val pinned = if (tabsInfo != null) tabsInfo.offset < tabStickyPx + searchBarPx
                        else listState.firstVisibleItemIndex > 0
                        val leftIndex = listState.firstVisibleItemIndex
                        val leftOffset = listState.firstVisibleItemScrollOffset
                        // On the device library a position is only taken while it can be
                        // trusted: not mid-restore, mid-search or while rows still load.
                        if (!keepsScroll || savableScroll(prev, leftIndex, leftOffset)) {
                            folderState.savedScrollByTab = folderState.savedScrollByTab + (prev to (leftIndex to leftOffset))
                            if (keepsScroll) {
                                if (gaveUpTab == prev) gaveUpTab = null
                                keepScroll(prev, leftIndex, leftOffset)
                            }
                        }
                        val saved = folderState.savedScrollByTab[nextTab]
                        folderState.tab = nextTab
                        // Request the target scroll position synchronously in the exact same
                        // state change so Frame 1 of the new tab lays out directly at its
                        // destination without rendering an intermediate frame at the old offset.
                        if (saved != null && (saved.first > 0 || saved.second > 0)) {
                            listState.requestScrollToItem(saved.first, saved.second)
                        } else if (pinned) {
                            // The search field is pinned on every tab, so the tabs row sits in the
                            // same place whichever tab is opened.
                            listState.requestScrollToItem(tabsRowIndex, -(tabStickyPx + searchBarPx))
                        }
                    }
                }
                val onReselectFolderTab: (LocalFolderTab) -> Unit = { tab ->
                    if (folderState != null) {
                        folderState.savedScrollByTab = folderState.savedScrollByTab - tab
                        if (keepsScroll) keepScroll(tab, 0, 0)
                        if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
                            tabScrollScope.launch {
                                if (listState.firstVisibleItemIndex > 12) listState.scrollToItem(12)
                                listState.animateScrollToItem(0)
                            }
                        }
                    }
                }
                // Once per run, when the library opens: back to where the open tab was
                // left, as soon as its rows exist. A list the listener has already
                // scrolled, one that never fills, or a position cleared meanwhile is
                // left alone. Cancelled mid-wait (the page closed), it tries again
                // next time, because the run is only marked done once it has ended.
                LaunchedEffect(page.browseId, folderState) {
                    if (!keepsScroll || folderState == null) return@LaunchedEffect
                    if (!folderState.diskScrollApplied) {
                        val targetTab = folderState.tab
                        val saved = folderState.savedScrollByTab[targetTab]
                        if (saved != null && (saved.first > 0 || saved.second > 0)) {
                            val total = withTimeoutOrNull(4_000) {
                                snapshotFlow { if (rowsLoading) 0 else listState.layoutInfo.totalItemsCount }
                                    .first { it > saved.first }
                            }
                            val stillWanted = folderState.tab == targetTab &&
                                folderState.savedScrollByTab[targetTab] == saved
                            if (total != null && stillWanted && listState.firstVisibleItemIndex == 0 &&
                                listState.firstVisibleItemScrollOffset == 0
                            ) {
                                listState.scrollToItem(saved.first.coerceAtMost(total - 1), saved.second)
                            } else if (total == null && stillWanted) {
                                gaveUpTab = targetTab
                            }
                        }
                        folderState.diskScrollApplied = true
                    }
                    scrollSettled = true
                }
                // Only after that, so the top of the list is not saved over the position being restored.
                LaunchedEffect(scrollSettled, folderState, listState) {
                    if (!keepsScroll || folderState == null || !scrollSettled) return@LaunchedEffect
                    snapshotFlow {
                        Triple(folderState.tab, listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
                    }.collectLatest { (scrollTab, index, offset) ->
                        delay(400)
                        if (!savableScroll(scrollTab, index, offset)) return@collectLatest
                        if (gaveUpTab == scrollTab) gaveUpTab = null
                        keepScroll(scrollTab, index, offset)
                    }
                }

                // The artist photo is drawn behind the list rather than in it, so
                // both need to agree on its height without being able to ask each
                // other — see [artHeight]. A release has no such layer: its sleeve
                // is an ordinary item at the top of the list.
                if (isArtistLayout) {
                    PageBackground(
                        page = page,
                        palette = palette,
                        canvas = visibleCanvas,
                        artHeight = artHeight,
                        listState = effectiveListState,
                        heroUrl = appleArt?.heroUrl ?: if (isArtist) null else effectiveLocalArtistHero,
                        overMesh = paletteState.useMesh,
                        modifier = Modifier.matchParentSize(),
                    )
                }

                // Foreground content (song lists, headers, grids, fast-scroll rails)
                // stays strictly inside horizontal safe insets so the front camera
                // cutout or side navigation bar never blocks interactive rows in landscape.
                val canPinTabs = !isLocalHub && folder != null && folderState != null && folder.tabs.size > 1 &&
                    !folder.isNotConfigured && !folderState.selecting
                val stickyTopPx = with(LocalDensity.current) { topBarContentPadding().roundToPx() }
                val pinnedBarHeight = if (isCompactLandscape) 48.dp else 56.dp
                val pinnedBarHeightPx = with(LocalDensity.current) { pinnedBarHeight.toPx().coerceAtLeast(1f) }
                val showStickyTabs by remember(effectiveListState, stickyTopPx, searchBarPx, canPinTabs, tabsRowIndex) {
                    derivedStateOf {
                        if (!canPinTabs) {
                            false
                        } else {
                            val tabsInfo = effectiveListState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "folder-tabs" }
                            if (tabsInfo != null) {
                                // With a search field above the tabs, the pinned tabs sit
                                // below the pinned field, so the real ones are taken over there.
                                tabsInfo.offset <= stickyTopPx + searchBarPx
                            } else {
                                effectiveListState.firstVisibleItemIndex >= tabsRowIndex
                            }
                        }
                    }
                }
                val reduceDynamicBlurTabs by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
                val progressiveBlurTabs by AppSettings.progressiveBlur.collectAsStateWithLifecycle()
                val glassTabsActive = LocalLiquidGlassEnabled.current &&
                    isGlassSupported() &&
                    !reduceDynamicBlurTabs
                val stickyTabsBackdrop = if (canPinTabs && glassTabsActive) {
                    val backdropDraw = remember(pageColor) {
                        val draw: androidx.compose.ui.graphics.drawscope.ContentDrawScope.() -> Unit = {
                            drawRect(pageColor)
                            drawContent()
                        }
                        draw
                    }
                    rememberLayerBackdrop(onDraw = backdropDraw)
                } else {
                    null
                }
                if (reorder != null) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .windowInsetsPadding(horizontalSafeInsets),
                    ) {
                        reorder(palette)
                    }
                } else {
                    val playlistPullState = rememberPullToRefreshState()
                    val listContent: @Composable () -> Unit = {
                        com.argon.luvionxt.ui.components.ProvideShimmerClock(
                            active = page.songs is UiState.Loading && page.browseId != "local:all",
                        ) {
                        LazyColumn(
                            state = effectiveListState,
                            modifier = Modifier
                                .fillMaxSize()
                                .then(
                                    if (stickyTabsBackdrop != null) {
                                        Modifier.layerBackdrop(
                                            backdrop = stickyTabsBackdrop,
                                            frozen = { !showStickyTabs },
                                        )
                                    } else {
                                        Modifier
                                    },
                                )
                                .windowInsetsPadding(horizontalSafeInsets),
                            // The artist photo runs edge-to-edge up under the glass bar;
                            // a release header clears the bar itself, see [ReleaseHeader].
                            contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding()),
                        ) {
            item(key = "header") {
                if (isArtistLayout) {
                    ArtistHeader(
                        page = page,
                        palette = palette,
                        artHeight = artHeight,
                        appleArt = appleArt,
                        signature = signature,
                    )
                } else {
                    ReleaseHeader(
                        page = page,
                        palette = palette,
                        sleeveSize = sleeveSize,
                        fullBleed = fullBleedSleeve,
                        showSleeve = !isLocalDeviceRoot && !isLocalCategory,
                        compactLandscape = isCompactLandscape && folder != null,
                        isSyncing = isPlaylistSyncing,
                        manualRefreshing = manualPlaylistRefreshing,
                        localArtistPhoto = null,
                        collageCovers = collageCovers,
                        artistAlbumCount = null,
                        canvas = visibleCanvas,
                        songs = folderTree?.allRecursiveSongs ?: songs,
                        onPlay = { onPlay(folderTree?.allRecursiveSongs ?: songs) },
                        onShuffle = { onShuffle(folderTree?.allRecursiveSongs ?: songs) },
                        // Searching a local page gives the pills' room back; the
                        // results bar below the field plays what was found.
                        showActions = !(localPage && searching),
                        // A folder's credit says where its tracks live, not who made them.
                        onArtistClick = onArtistClick.takeIf { folder == null },
                        onToggleLibrary = onToggleLibrary,
                        onDownloadAll = folder?.onDownload?.let { download -> { download(songs) } },
                    )
                }
            }

            if (searching) {
                item(key = "search") {
                    DetailSearchField(
                        query = query,
                        onQueryChange = { query = it },
                        onClose = closeSearch,
                        autoFocus = focusSearch,
                        onFocused = { focusSearch = false },
                        palette = palette,
                        type = page.type,
                        // Play and Shuffle for just what was found; a tap on a result
                        // plays on through the whole library instead — see
                        // [playFromLibrary]. Nothing to play when nothing matches.
                        onPlay = if (searchPlays && queue.isNotEmpty()) ({ onPlay(queue) }) else null,
                        onShuffle = if (searchPlays && queue.isNotEmpty()) ({ onShuffle(queue) }) else null,
                    )
                }
            }

            val description = page.description

            if (songs.isNotEmpty() && isArtistLayout && !(localPage && searching)) {
                item(key = "actions") {
                    ActionRow(
                        onPlay = { onPlay(songs) },
                        onShuffle = { onShuffle(songs) },
                        subscription = if (isArtist) page.subscription?.takeIf { onToggleSubscription != null } else null,
                        onToggleSubscription = if (isArtist) onToggleSubscription else null,
                        bottomSpace = 22.dp,
                        playColor = if (isArtist) appleArt?.keyColor?.let { Color(it) } else null,
                    )
                }
            }

            // The first release on the shelves below, pulled out as a card of its own.
            val topRelease = when {
                isArtist -> page.sections.topRelease()
                localArtistPage && !searching -> localArtistTopRelease
                else -> null
            }
            if (topRelease != null) {
                item(key = "top-release") {
                    TopReleaseCard(
                        item = topRelease,
                        palette = palette,
                        onClick = { handleSectionItemClick(topRelease) },
                        onLongPress = handleSectionItemLongPress?.let { { it(topRelease) } },
                        saved = if (isArtist) topRelease.browseId?.let { releaseLibrary[it]?.saved } else null,
                        onToggleSaved = if (isArtist) {
                            onToggleReleaseLibrary?.let { toggle ->
                                topRelease.browseId?.let { id -> { toggle(id) } }
                            }
                        } else null,
                    )
                }
            }

            // YouTube's own editorial blurb — an album or an artist only, per
            // [DetailPage.description]. A playlist never carries one, and the
            // section is skipped for it even on the rare response that does.
            //
            // On an artist page it closes the page, after the shelves, rather
            // than sitting between the action row and the songs.
            // The artist's counts close it, under the text, so a page whose blurb is
            // empty still gets the section for them.
            val hasStats = isArtist &&
                (page.subscriberCountText != null || page.monthlyListenerCount != null)
            // The header holds Apple's logo here, so the ink goes at the foot of the page instead.
            val aboutSignature = if (isArtistLayout && appleArt?.logoUrl != null) signature else null
            val showAbout = (!description.isNullOrBlank() &&
                (page.type == BrowseType.ALBUM || isArtist)) || hasStats || aboutSignature != null
            fun LazyListScope.aboutItem() {
                if (!showAbout) return
                item(key = "about") {
                    // Clear of the last shelf above it.
                    Box(Modifier.padding(top = if (isArtistLayout) 28.dp else 0.dp)) {
                    AboutSection(
                        title = stringResource(
                            if (isArtistLayout) R.string.about_artist else R.string.about_album,
                        ),
                        text = description?.takeIf { it.isNotBlank() },
                        palette = palette,
                        horizontalPadding = if (isArtist) ARTIST_CONTENT_GUTTER else ABOUT_GUTTER,
                        stats = if (hasStats) {
                            {
                                ArtistStatsRow(
                                    subscriberCountText = page.subscriberCountText,
                                    monthlyListenerCount = page.monthlyListenerCount,
                                    palette = palette,
                                )
                            }
                        } else {
                            null
                        },
                        footer = aboutSignature?.let { sig ->
                            {
                                AboutSignature(
                                    signature = sig,
                                    name = page.title,
                                    palette = palette,
                                    horizontalPadding = ARTIST_CONTENT_GUTTER,
                                )
                            }
                        },
                    )
                    }
                }
            }
            if (!isArtist) aboutItem()

            when (val state = page.songs) {
                is UiState.Loading -> if (isLocalHub && folder != null && folderState != null) {
                    localMusicHubItems(
                        folder = folder,
                        allSongs = emptyList(),
                        counts = hubCounts,
                        query = query,
                        searching = searching,
                        searchResult = LocalHubSearchResult(),
                        scanProgress = scanProgress,
                        palette = palette,
                        currentSong = currentSong,
                        isPlaying = isPlaying,
                        hiddenCategories = localHubHidden,
                        compactHeight = isCompactLandscape,
                        availableWidth = safeWidth,
                        onOpenCategory = { t, title -> folder.onOpenCategory?.invoke(t, title) },
                        onSongClick = onSongClick,
                        onSongLongPress = onSongLongPress,
                        onSongSwipe = onSongSwipe,
                    )
                } else {
                    detailSkeleton(isArtist)
                }
                is UiState.Error -> if (isLocalHub && folder != null && folderState != null &&
                    (folder.isNotConfigured || scanProgress.isActive)
                ) {
                    localMusicHubItems(
                        folder = folder,
                        allSongs = emptyList(),
                        counts = hubCounts,
                        query = query,
                        searching = searching,
                        searchResult = LocalHubSearchResult(),
                        scanProgress = scanProgress,
                        palette = palette,
                        currentSong = currentSong,
                        isPlaying = isPlaying,
                        hiddenCategories = localHubHidden,
                        compactHeight = isCompactLandscape,
                        availableWidth = safeWidth,
                        onOpenCategory = { t, title -> folder.onOpenCategory?.invoke(t, title) },
                        onSongClick = onSongClick,
                        onSongLongPress = onSongLongPress,
                        onSongSwipe = onSongSwipe,
                    )
                } else {
                    item { MessageState(state.message) }
                }
                is UiState.Success -> if (isLocalHub && folder != null && folderState != null) {
                    localMusicHubItems(
                        folder = folder,
                        allSongs = rawSongs,
                        counts = hubCounts,
                        query = effectiveQuery,
                        searching = searching,
                        searchResult = hubSearchResult,
                        scanProgress = scanProgress,
                        palette = palette,
                        currentSong = currentSong,
                        isPlaying = isPlaying,
                        hiddenCategories = localHubHidden,
                        compactHeight = isCompactLandscape,
                        availableWidth = safeWidth,
                        onOpenCategory = { t, title -> folder.onOpenCategory?.invoke(t, title) },
                        onSongClick = onSongClick,
                        onSongLongPress = onSongLongPress,
                        onSongSwipe = onSongSwipe,
                    )
                } else if (folder != null && folderState != null) {
                    localFolderItems(
                        folder = folder,
                        state = folderState,
                        songs = queue,
                        groups = folderGroups,
                        query = effectiveQuery,
                        searching = searching,
                        columns = gridColumns,
                        indexGutter = gutter,
                        scanProgress = scanProgress,
                        palette = palette,
                        currentSong = currentSong,
                        isPlaying = isPlaying,
                        songKeys = localSongKeys,
                        isCurrentSong = currentQueueRow,
                        groupsLoading = folderGroupsLoading || (folderState.tab.isTrackList && localSongsPreparing),
                        compactTabs = isCompactLandscape,
                        tabsScrollState = folderTabsScroll,
                        onTabReselected = onReselectFolderTab,
                        onTabSelected = onSelectFolderTab,
                        itemTransitionModifier = tabTransitionModifier,
                        onSongClick = playFromLibrary,
                        onSongLongPress = onSongLongPress,
                        onSongSwipe = onSongSwipe,
                    )
                } else if (isArtist || (localArtistPage && !searching && !targetShowAllLocalSongs)) {
                    // An artist's full song list would bury the album shelves, so
                    // it pages sideways four at a time and stops at twenty.
                    item(key = "artist-songs-pager") {
                        val sourceSongs = if (localArtistPage) queue else state.data
                        val top = sourceSongs.take(MAX_ARTIST_SONGS)
                        val isCurrentRow = playingRowMatcher(top, currentSong)
                        SectionHeading(
                            title = stringResource(if (isArtist) R.string.top_songs else R.string.songs),
                            palette = palette,
                            onShowAll = if (localArtistPage && sourceSongs.size > MAX_ARTIST_SONGS) {
                                { showAllLocalArtistSongs = true }
                            } else null,
                            horizontalPadding = ARTIST_CONTENT_GUTTER,
                            modifier = Modifier.padding(end = gutter),
                        )
                        BoxWithConstraints {
                            val columnWidth = trackColumnWidth(maxWidth - gutter)
                            val topSongsState = rememberLazyListState()
                            LazyRow(
                                state = topSongsState,
                                contentPadding = PaddingValues(
                                    start = ARTIST_CONTENT_GUTTER,
                                    end = ARTIST_CONTENT_GUTTER + gutter,
                                ),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                flingBehavior = rememberSnapFlingBehavior(lazyListState = topSongsState),
                            ) {
                                items(top.chunked(SONGS_PER_COLUMN)) { column ->
                                    Column(Modifier.width(columnWidth)) {
                                        column.forEach { song ->
                                            CompactSongRow(
                                                song = song,
                                                palette = palette,
                                                onClick = { onSongClick(top, top.indexOf(song)) },
                                                onLongPress = { onSongLongPress(song) },
                                                downloadedTint = downloadedTint,
                                                isCurrent = isCurrentRow(song),
                                                isPlaying = isCurrentRow(song) && isPlaying,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    if (localArtistPage && !searching && targetShowAllLocalSongs) {
                        item(key = "local-artist-all-songs-hdr") {
                            SectionHeading(
                                title = stringResource(R.string.songs),
                                palette = palette,
                                horizontalPadding = ARTIST_CONTENT_GUTTER,
                            )
                        }
                    }

                    // Nested Folder Tree: breadcrumbs + immediate child subfolders above direct tracks.
                    val activeTree = folderTree
                    if (activeTree != null && !searching && onOpenLocalGroup != null) {
                        if (activeTree.breadcrumbs.size > 1) {
                            item(key = "folder-breadcrumbs") {
                                FolderBreadcrumbsRow(
                                    breadcrumbs = activeTree.breadcrumbs,
                                    palette = palette,
                                    onSelectPath = { targetPath, targetLabel ->
                                        if (targetPath != activeTree.path) {
                                            // Pass empty songs so MainViewModel loads recursive tracks via songsOf off-thread
                                            // instead of scanning the whole library on the UI thread inside the tap handler.
                                            onOpenLocalGroup(
                                                com.argon.luvionxt.data.LocalGroup(
                                                    browseId = LocalGroups.directoryPageId(localRoot ?: "local:all", targetPath),
                                                    title = targetLabel,
                                                    subtitle = "",
                                                    thumbnailUrl = LocalGroups.bestCover(activeTree.allRecursiveSongs),
                                                    type = BrowseType.PLAYLIST,
                                                    songs = emptyList(),
                                                ),
                                            )
                                        }
                                    },
                                )
                            }
                        }
                        if (activeTree.childFolders.isNotEmpty()) {
                            items(activeTree.childFolders, key = { "child-dir:${it.browseId}" }) { child ->
                                LocalChildFolderRow(
                                    group = child,
                                    palette = palette,
                                    onClick = { onOpenLocalGroup(child) },
                                    onMore = onLocalGroupLongPress?.let { { it(child) } },
                                )
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = ROW_DIVIDER_INSET),
                                    thickness = 0.5.dp,
                                    color = palette.divider,
                                )
                            }
                        }
                    }

                    // Every row on an album carries the same sleeve, which is
                    // already the largest thing on the page — Apple Music
                    // numbers those rows instead, and so does this.
                    val numbered = page.type == BrowseType.ALBUM
                    val displayedMatches = if (activeTree != null && effectiveQuery.isBlank()) {
                        val directUris = activeTree.directSongs.mapTo(HashSet()) { it.videoId }
                        matches.filter { it.value.videoId in directUris }
                    } else matches
                    val displayedQueue = if (activeTree != null && effectiveQuery.isBlank()) {
                        displayedMatches.map { it.value }
                    } else queue
                    val showDiscHeaders = numbered && localPage && songSort == SongSort.DEFAULT && effectiveQuery.isBlank() &&
                        displayedMatches.map { it.value.localDiscNumber ?: 1 }.distinct().size >= 2
                    val isCurrentRow = currentQueueRow
                    if (displayedMatches.isEmpty() && state.data.isNotEmpty() && (activeTree == null || activeTree.childFolders.isEmpty())) {
                        item(key = "no-matches") {
                            MessageState(stringResource(R.string.nothing_matches, query))
                        }
                    }
                    itemsIndexed(
                        items = displayedMatches,
                        key = { _, entry -> entry.value.setVideoId ?: "${entry.index}_${entry.value.videoId}" },
                        contentType = { _, _ -> "track" },
                    ) { position, entry ->
                        val song = entry.value
                        val isCurrent = isCurrentRow(song)
                        if (showDiscHeaders) {
                            val disc = song.localDiscNumber ?: 1
                            val prevDisc = if (position > 0) (displayedMatches[position - 1].value.localDiscNumber ?: 1) else null
                            if (position == 0 || disc != prevDisc) {
                                Text(
                                    text = stringResource(R.string.local_disc_header, disc),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.onBackgroundVariant,
                                    modifier = Modifier.padding(
                                        start = PAGE_GUTTER,
                                        end = PAGE_GUTTER,
                                        top = if (position == 0) 6.dp else 16.dp,
                                        bottom = 6.dp,
                                    ),
                                )
                            }
                        }
                        // Artwork fallback is identical for every scroll frame;
                        // don't create another Song object on each recomposition.
                        val displaySong = remember(song, numbered, page.thumbnailUrl) {
                            if (numbered || song.thumbnailUrl != null || page.thumbnailUrl == null) song
                            else song.copy(thumbnailUrl = page.thumbnailUrl)
                        }
                        SongRow(
                            song = displaySong,
                            modifier = Modifier.padding(end = gutter),
                            onClick = {
                                playFromLibrary(displayedQueue, position)
                            },
                            onLongPress = { onSongLongPress(song) },
                            onSwipeToQueue = { onSongSwipe(song) },
                            rowBackground = Color.Transparent,
                            // The track's place on the release, not its place in
                            // what the filter — or a sort — left standing.
                            trackNumber = originalTrackNumbers[song.videoId].takeIf { numbered },
                            titleColor = palette.onBackground,
                            subtitleColor = palette.onBackgroundVariant,
                            downloadedTint = downloadedTint,
                            isCurrent = isCurrent,
                            isPlaying = isCurrent && isPlaying,
                            activeTint = palette.accent,
                            searchPlayingStyle = true,
                        )
                        if (position < displayedMatches.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(
                                    start = if (numbered) NUMBERED_ROW_DIVIDER_INSET else ROW_DIVIDER_INSET,
                                ),
                                thickness = 0.5.dp,
                                color = palette.divider,
                            )
                        }
                    }
                }
            }

            // Tracks YouTube offers to round the playlist out, never folded
            // into the list above — see [DetailPage.suggestedSongs].
            if (suggested.isNotEmpty()) {
                item(key = "suggested-heading") {
                    SectionHeading(stringResource(R.string.suggested), palette)
                }
                val isSuggestedCurrent = playingRowMatcher(suggested, currentSong)
                itemsIndexed(
                    suggested,
                    key = { index, _ -> "suggested:${suggestedKeys[index]}" },
                    contentType = { _, _ -> "track" },
                ) { index, song ->
                    SuggestedSongRow(
                        song = song,
                        palette = palette,
                        onClick = { onSongClick(suggested, index) },
                        onLongPress = { onSongLongPress(song) },
                        onAdd = { onAddSuggested(song) },
                        downloadedTint = downloadedTint,
                        isCurrent = isSuggestedCurrent(song),
                        isPlaying = isSuggestedCurrent(song) && isPlaying,
                    )
                    if (index < suggested.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = ROW_DIVIDER_INSET),
                            thickness = 0.5.dp,
                            color = palette.divider,
                        )
                    }
                }
            }

            // Albums / Singles & EPs carousels (online and local artist pages).
            items(displayedSections.size, key = { "section:${sectionKeys[it]}" }, contentType = { "shelf" }) { sectionIndex ->
                val shelf = displayedSections[sectionIndex]
                val canShowAll = shelf.items.size > ARTIST_ROW_MAX_ITEMS
                val displayItems = remember(shelf.items) {
                    if (canShowAll) shelf.items.take(ARTIST_ROW_MAX_ITEMS) else shelf.items
                }
                val cardKeys = remember(displayItems) { uniqueKeys(displayItems) { it.browseId ?: it.videoId ?: it.title } }
                Column(Modifier.padding(top = 22.dp)) {
                    SectionHeading(
                        title = shelf.title,
                        palette = palette,
                        onShowAll = if (canShowAll) { { onActiveShelfChange(shelf) } } else null,
                        horizontalPadding = ARTIST_CONTENT_GUTTER,
                        modifier = Modifier.padding(end = gutter),
                    )
                    val carouselState = rememberLazyListState()
                    LazyRow(
                        state = carouselState,
                        contentPadding = PaddingValues(
                            start = ARTIST_CONTENT_GUTTER,
                            end = ARTIST_CONTENT_GUTTER + gutter,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        flingBehavior = rememberSnapFlingBehavior(lazyListState = carouselState),
                    ) {
                        items(displayItems.size, key = { cardKeys[it] }, contentType = { "card" }) { index ->
                            val item = displayItems[index]
                            SectionCard(
                                item = item,
                                palette = palette,
                                onClick = { handleSectionItemClick(item) },
                                onLongPress = handleSectionItemLongPress?.let { { it(item) } },
                                modifier = Modifier.width(if (item.isVideo) VIDEO_CARD_WIDTH else SHELF_CARD_WIDTH),
                            )
                        }
                    }
                }
            }
            if (isArtist) aboutItem()
                        }
                        }
                    }
                    if (onRefreshPlaylist != null) {
                        PullToRefresh(
                            refreshing = manualPlaylistRefreshing && isPlaylistSyncing,
                            onRefresh = {
                                manualPlaylistRefreshing = true
                                onRefreshPlaylist()
                            },
                            state = playlistPullState,
                        ) {
                            listContent()
                        }
                    } else {
                        listContent()
                    }
                }

                // The filter field's own pin, for a local search: it takes over from the
                // one in the list as that one reaches the top bar. Not while a selection
                // is under way, whose bar occupies the same place.
                val showPinnedSearch by remember(effectiveListState, stickyTopPx, pinSearch, folderState, showStickyTabs) {
                    derivedStateOf {
                        if (!pinSearch || folderState?.selecting == true) {
                            false
                        } else if (showStickyTabs) {
                            // The tabs are pinned below it, so it is always up with them.
                            true
                        } else {
                            val field = effectiveListState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "search" }
                            if (field != null) field.offset < stickyTopPx else effectiveListState.firstVisibleItemIndex > 0
                        }
                    }
                }
                // Continuous top-bar backdrop fade over the final pinnedBarHeight of scroll
                // before the pill bar pins. Kept as a State object and read only inside
                // drawBehind so scrolling never triggers recomposition of DetailScreen.
                val topShieldAlphaState = remember(
                    effectiveListState,
                    stickyTopPx,
                    searchBarPx,
                    canPinTabs,
                    tabsRowIndex,
                    pinnedBarHeightPx,
                    showPinnedSearch,
                ) {
                    derivedStateOf {
                        if (showPinnedSearch) {
                            1f
                        } else if (!canPinTabs) {
                            0f
                        } else {
                            val tabsInfo = effectiveListState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "folder-tabs" }
                            if (tabsInfo != null) {
                                val pinY = stickyTopPx + searchBarPx
                                ((pinY + pinnedBarHeightPx - tabsInfo.offset) / pinnedBarHeightPx).coerceIn(0f, 1f)
                            } else if (effectiveListState.firstVisibleItemIndex >= tabsRowIndex) {
                                1f
                            } else {
                                0f
                            }
                        }
                    }
                }
                // Typing in the pinned field narrows the list, which can bring it back to
                // the top and take the pinned copy away mid-word. The keyboard still being
                // up says the listener was typing, so the field in the list takes the focus.
                @OptIn(ExperimentalLayoutApi::class)
                val keyboardUp by rememberUpdatedState(WindowInsets.isImeVisible)
                // The same going down: the field in the list leaves the screen as the
                // pinned one arrives, so the typing carries over to it.
                var focusPinned by remember(page.browseId) { mutableStateOf(false) }
                LaunchedEffect(showPinnedSearch) {
                    if (!showPinnedSearch) focusPinned = false
                    if (showPinnedSearch) {
                        if (keyboardUp) focusPinned = true
                    } else if (pinSearch && keyboardUp && folderState?.selecting != true) {
                        // Not for a selection starting, which also takes the pinned copy
                        // away while the field in the list is far off screen.
                        focusSearch = true
                    }
                }
                // Stay clear of Play/Shuffle at scroll=0 (especially on 320-360dp DAPs),
                // and keep the rail alive while actively dragging (letterPreview != null)
                // so scrubbing back to the top never drops the gesture mid-drag.
                val showLetterIndex by remember(effectiveListState, showStickyTabs, canPinTabs, isLocalHub) {
                    derivedStateOf {
                        when {
                            isLocalHub -> false
                            letterPreview != null -> true
                            canPinTabs -> showStickyTabs || effectiveListState.firstVisibleItemIndex > 0
                            else -> effectiveListState.firstVisibleItemIndex > 0
                        }
                    }
                }

                // Render the rail/bar whenever the view is scrollable (even if fewer than 12
                // items overflow on a compact or landscape screen where gutter stayed 0.dp).
                if (hasFastScroll && reorder == null) {
                    val about = !page.description.isNullOrBlank() && page.type == BrowseType.ALBUM
                    val hasTabNote = (folder?.tabs?.size ?: 0) <= 1 && !searching && queue.isNotEmpty() &&
                        tab in setOf(LocalFolderTab.RECENTLY_ADDED, LocalFolderTab.RECENTLY_PLAYED, LocalFolderTab.MOST_PLAYED)
                    val dirPrefix = if (localDirectoryPath != null && folderTree != null && !searching) {
                        1 + (folderTree?.childFolders?.size ?: 0)
                    } else 0
                    val start = 1 + (if (searching) 1 else 0) + (if (about) 1 else 0) +
                        (if ((folder?.tabs?.size ?: 0) > 1 || hasTabNote) 1 else 0) +
                        (if (scanProgress.phase != com.argon.luvionxt.data.LocalLibraryIndex.ScanPhase.IDLE ||
                                scanProgress.revokedFolders.isNotEmpty()
                            ) 1 else 0) +
                        (if (folder?.onManageFolders != null) 1 else 0) +
                        (if (tab == LocalFolderTab.PLAYLISTS && !searching && folder?.onCreatePlaylist != null) 1 else 0) +
                        (if (tab == LocalFolderTab.PLAYLISTS && !searching && folder?.onImportPlaylist != null) 1 else 0) +
                        dirPrefix
                    val activeViewType = folderState?.let { it.viewTypes[it.tab] } ?: folder?.viewType
                    val columns = (if (activeViewType == com.argon.luvionxt.data.settings.LibraryViewType.GRID) gridColumns else 1).coerceAtLeast(1)
                    val positions = remember(baseLetterOffsets, start, columns) {
                        baseLetterOffsets.mapValues { (_, rawIdx) -> start + rawIdx / columns }
                    }
                    val pinnedHeaderExtra = when {
                        canPinTabs -> pinnedBarHeight + if (pinSearch) SEARCH_BAR_HEIGHT else 0.dp
                        showPinnedSearch -> SEARCH_BAR_HEIGHT
                        folderState?.selecting == true -> pinnedBarHeight
                        else -> 0.dp
                    }
                    val railTopInset = topBarContentPadding() + pinnedHeaderExtra
                    val railScrollOffsetPx = with(LocalDensity.current) { railTopInset.roundToPx() }
                    if (!showAlphabetRail) {
                        val scrollFullList = isArtistLayout || totalScrollItems == 0
                        val barItemCount = if (scrollFullList) totalLazyItems.coerceAtLeast(1) else totalScrollItems
                        val barColumns = if (scrollFullList) 1 else columns
                        val barFirstRow = if (scrollFullList) 0 else start
                        LocalFastScrollBar(
                            itemCount = barItemCount,
                            columns = barColumns,
                            list = effectiveListState,
                            firstRowIndex = barFirstRow,
                            topInset = railTopInset,
                            bottomInset = contentPadding.calculateBottomPadding(),
                            scrollOffsetPx = railScrollOffsetPx,
                            visible = showLetterIndex,
                            reduceAnimation = reduceAnimation,
                            floatingBarsHeightPx = floatingBarsHeightPx,
                            previewLabelForIndex = { idx ->
                                if (!scrollFullList && alphabetic) {
                                    val title = if (grouped) folderGroups.getOrNull(idx)?.title else queue.getOrNull(idx)?.title
                                    title?.let(indexAlphabet::label) ?: "${((idx + 1) * 100 / barItemCount.coerceAtLeast(1))}%"
                                } else {
                                    "${((idx + 1) * 100 / barItemCount.coerceAtLeast(1))}%"
                                }
                            },
                            onPreview = { letterPreview = it },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .windowInsetsPadding(horizontalSafeInsets)
                                .padding(end = if (maxWidth > maxHeight) 8.dp else 6.dp)
                                .width(24.dp),
                        )
                    } else {
                        LocalLetterIndex(
                            positions = positions,
                            list = effectiveListState,
                            firstRowIndex = start,
                            topInset = railTopInset,
                            bottomInset = contentPadding.calculateBottomPadding(),
                            scrollOffsetPx = railScrollOffsetPx,
                            visible = showLetterIndex,
                            floatingBarsHeightPx = floatingBarsHeightPx,
                            onPreview = { letterPreview = it },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .windowInsetsPadding(horizontalSafeInsets)
                                .padding(end = if (maxWidth > maxHeight) 8.dp else 6.dp)
                                .width(24.dp),
                        )
                    }
                }

                letterPreview?.takeIf { hasFastScroll && reorder == null }?.let { label ->
                    Surface(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .windowInsetsPadding(horizontalSafeInsets)
                            .padding(end = (if (gutter > 0.dp) gutter else 32.dp) + 12.dp),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.inverseSurface,
                        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    ) {
                        Text(label, Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            style = MaterialTheme.typography.titleLarge)
                    }
                }

                // Continuous top-bar backdrop shield fades in gradually as the pill bar approaches
                // its sticky resting position. Under Liquid Glass + Progressive Blur (when not
                // searching), TopFadeBlur provides real progressive blur so we skip the opaque shield.
                val floatingGlassTabs = glassTabsActive && stickyTabsBackdrop != null && !showPinnedSearch
                if (folderState?.selecting != true &&
                    (canPinTabs || showPinnedSearch) &&
                    !(floatingGlassTabs && progressiveBlurTabs)
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .height(topBarContentPadding())
                            .drawBehind {
                                val a = topShieldAlphaState.value
                                if (a > 0f) drawRect(pageColor.copy(alpha = a))
                            },
                    )
                }

                // Sticky tab pill bar: header (title + Play/Shuffle) scrolls away naturally while
                // the pill strip pins right below the top bar sharing the same horizontal ScrollState.
                // Under Liquid Glass (when not searching), the pinned pill floats directly over the
                // scrolling content using a dedicated sibling LayerBackdrop instead of an opaque slab.
                val pinTabs = showStickyTabs && folder != null && folderState != null
                if (pinTabs || showPinnedSearch) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(top = topBarContentPadding())
                            .then(if (floatingGlassTabs) Modifier else Modifier.background(pageColor))
                            .windowInsetsPadding(horizontalSafeInsets),
                    ) {
                        // The local search's filter field stays on screen with the tabs: a
                        // long result list should not need a scroll back up to change the
                        // text or to play what it found.
                        if (showPinnedSearch) {
                            DetailSearchField(
                                query = query,
                                onQueryChange = { query = it },
                                onClose = closeSearch,
                                autoFocus = focusPinned,
                                onFocused = { focusPinned = false },
                                palette = palette,
                                type = page.type,
                                onPlay = if (searchPlays && queue.isNotEmpty()) ({ onPlay(queue) }) else null,
                                onShuffle = if (searchPlays && queue.isNotEmpty()) ({ onShuffle(queue) }) else null,
                            )
                        }
                        if (pinTabs && folder != null && folderState != null) {
                            val isLightSurface = MaterialTheme.colorScheme.surface.luminance() > 0.5f
                            val pillContent: @Composable () -> Unit = {
                                SegmentedControl(
                                    options = folder.tabs.map { it.label() },
                                    selectedIndex = folder.tabs.indexOf(folderState.tab).coerceAtLeast(0),
                                    onSelect = { onSelectFolderTab(folder.tabs[it]) },
                                    onReselect = { onReselectFolderTab(folder.tabs[it]) },
                                    scrollState = folderTabsScroll,
                                    pillColor = if (floatingGlassTabs) {
                                        if (isLightSurface) Color.White else glassIndicatorColor()
                                    } else {
                                        null
                                    },
                                    trackModifier = if (floatingGlassTabs) Modifier.liquidGlass(CircleShape) else Modifier,
                                    modifier = Modifier.padding(
                                        horizontal = PAGE_GUTTER,
                                        vertical = if (isCompactLandscape) 4.dp else 8.dp,
                                    ),
                                )
                            }
                            if (floatingGlassTabs && stickyTabsBackdrop != null) {
                                androidx.compose.runtime.CompositionLocalProvider(
                                    LocalAppBackdrop provides stickyTabsBackdrop,
                                    content = pillContent,
                                )
                            } else {
                                pillContent()
                                HorizontalDivider(thickness = 0.5.dp, color = palette.divider)
                            }
                        }
                    }
                }

                if (folder != null && folderState != null && folderState.selecting) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .background(pageColor)
                            .windowInsetsPadding(horizontalSafeInsets)
                            .padding(top = topBarContentPadding(), start = PAGE_GUTTER, end = PAGE_GUTTER, bottom = 6.dp),
                    ) {
                        LocalFolderSelectionBar(
                            folder = folder,
                            state = folderState,
                            songs = songs,
                        )
                    }
                }

    }
            }
} else {
    ArtistShelfGridPage(
        shelf = targetShelf,
        palette = palette,
        onItemClick = handleSectionItemClick,
        onItemLongPress = handleSectionItemLongPress,
        contentPadding = contentPadding,
    )
}
}
}

/**
 * An album or playlist, laid out as Apple Music does: the sleeve framed in the
 * middle of the page, the title, credit and meta under it, then Shuffle, a
 * labelled Play pill and Add to Library across one row.
 *
 * One flat page colour behind all of it — the sleeve is a picture *on* the
 * page, not the page's top edge, so there is nothing to blend into and no
 * layer drawn behind the list. Search, sort and the overflow menu are the top
 * bar's, not this header's.
 */
@Composable
private fun ReleaseHeader(
    page: DetailPage,
    palette: ArtworkPalette,
    sleeveSize: Dp,
    /**
     * Runs the sleeve the page's width off the top of the screen, dissolving
     * into the page colour like the player's banner, in place of the framed
     * one. Everything under it is unchanged.
     */
    fullBleed: Boolean,
    showSleeve: Boolean,
    localArtistPhoto: String?,
    collageCovers: List<String> = emptyList(),
    artistAlbumCount: Int?,
    canvas: CanvasArtwork?,
    songs: List<Song>,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onArtistClick: ((String, String) -> Unit)?,
    onToggleLibrary: (() -> Unit)?,
    /** The Cached songs folder's: saves every track on it to Downloads. Null hides it. */
    onDownloadAll: (() -> Unit)? = null,
    compactLandscape: Boolean = false,
    isSyncing: Boolean = false,
    manualRefreshing: Boolean = false,
    /** Play and Shuffle fold away while a local page is being searched. */
    showActions: Boolean = true,
) {
    val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val sleeveMaxPx = with(LocalDensity.current) {
        val targetDp = if (fullBleed) LocalConfiguration.current.screenWidthDp.dp else sleeveSize
        targetDp.roundToPx().coerceIn(HEADER_ART_PX, PLAYER_ART_PX)
    }
    val actionsEnter = if (reduceAnimation) EnterTransition.None else expandVertically(tween(220)) + fadeIn(tween(180))
    val actionsExit = if (reduceAnimation) ExitTransition.None else shrinkVertically(tween(200)) + fadeOut(tween(140))
    var showUpdating by remember(page.browseId) { mutableStateOf(false) }
    LaunchedEffect(isSyncing, manualRefreshing) {
        if (!isSyncing) {
            showUpdating = false
        } else if (manualRefreshing) {
            showUpdating = true
        } else {
            delay(250)
            showUpdating = true
        }
    }
    val (credit, details) = page.headerLines(songs.size, songs.playtime())
    val meta = artistAlbumCount?.let { count ->
        listOf(pluralStringResource(R.plurals.album_count, count, count), details)
            .filter { it.isNotBlank() }.joinToString(" · ")
    } ?: details
    // Every row on a release carries the same credit — see [pageCredit] — so
    // the first one speaks for the whole page, the same source the rows'
    // own long-press "Open artist" already reads from.
    val artist = songs.firstOrNull()
    val localRoot = LocalGroups.folderOf(page.browseId)
    val artistTargetId = if (localRoot != null && page.type == BrowseType.ALBUM && credit.isNotBlank()) {
        if (credit.equals(LocalGroups.VARIOUS_ARTISTS, ignoreCase = true)) {
            LocalGroups.albumArtistPageId(localRoot, LocalGroups.VARIOUS_ARTISTS)
        } else {
            LocalGroups.artistPageId(localRoot, credit)
        }
    } else {
        artist?.artistId
    }
    val artistTargetName = if (localRoot != null && page.type == BrowseType.ALBUM) {
        credit
    } else {
        artist?.artist?.takeIf { artist.artistId != null } ?: credit
    }
    var artFailed by remember(page.thumbnailUrl, localArtistPhoto) { mutableStateOf(false) }
    // A placeholder is a sleeve or it is nothing, as on the player: blown out
    // to the page's width it would only tint the top of the screen.
    val bleed = showSleeve && fullBleed && page.thumbnailUrl != null && !artFailed

    if (compactLandscape && showSleeve && page.browseId.startsWith("local:")) {
        val sideSleeveSize = 96.dp
        val buttonSize = 42.dp
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    top = topBarContentPadding(),
                    start = HEADER_GUTTER,
                    end = HEADER_GUTTER,
                    bottom = 12.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(sideSleeveSize)
                    .shadow(10.dp, SLEEVE_SHAPE)
                    .background(palette.elevated)
                    .thumbnailBorder(SLEEVE_SHAPE),
            ) {
                CoverPlaceholder(
                    icon = page.placeholderIcon(),
                    base = palette.elevated,
                    tint = palette.onBackgroundVariant,
                    modifier = Modifier.matchParentSize(),
                )
                if (page.thumbnailUrl != null) {
                    AsyncImage(
                        model = rememberHighResArtRequest(page.thumbnailUrl, maxPx = sleeveMaxPx),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        onState = { artFailed = it is AsyncImagePainter.State.Error },
                        modifier = Modifier.matchParentSize(),
                    )
                }
                canvas?.let { clip ->
                    CanvasArtworkPlayer(
                        canvas = clip,
                        isPlaying = true,
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = page.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = palette.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (credit.isNotBlank()) {
                    Text(
                        text = credit,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.onBackgroundVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.let { m ->
                            if (artistTargetId == null || onArtistClick == null) m
                            else m.clip(RoundedCornerShape(6.dp)).clickable { onArtistClick(artistTargetId, artistTargetName) }
                        },
                    )
                }
                if (meta.isNotBlank() || showUpdating) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (meta.isNotBlank()) {
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.onBackgroundVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                        AnimatedVisibility(
                            visible = showUpdating,
                            enter = fadeIn(tween(180)),
                            exit = fadeOut(tween(220)),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(11.dp),
                                    strokeWidth = 1.5.dp,
                                    color = palette.accent,
                                )
                                Text(
                                    text = stringResource(R.string.playlist_updating),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.onBackgroundVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                // Visible from the start, so a page whose songs arrive late draws
                // its pills as before; only a search opening or closing animates.
                AnimatedVisibility(
                    visible = showActions,
                    enter = actionsEnter,
                    exit = actionsExit,
                ) {
                    if (songs.isNotEmpty()) Column {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(RELEASE_ACTION_GAP),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ActionPill(
                                icon = BitChordIcons.Play,
                                label = stringResource(R.string.play),
                                onClick = onPlay,
                                filled = true,
                                size = buttonSize,
                                modifier = Modifier.weight(1f),
                            )
                            ActionPill(
                                icon = BitChordIcons.Shuffle,
                                label = stringResource(R.string.shuffle),
                                onClick = onShuffle,
                                filled = false,
                                size = buttonSize,
                                modifier = Modifier.weight(1f),
                            )
                            onDownloadAll?.let {
                                CircleIconButton(
                                    icon = Icons.Rounded.Download,
                                    contentDescription = stringResource(R.string.download_all),
                                    onClick = it,
                                    size = buttonSize,
                                )
                            }
                        }
                    }
                }
            }
        }
        return
    }

    val actionButtonSize = if (compactLandscape) 42.dp else RELEASE_SIDE_BUTTON

    Column(
        modifier = Modifier
            .fillMaxWidth()
            // Clear of the floating bar, which only a full-bleed sleeve runs under.
            .padding(
                top = if (bleed) 0.dp else topBarContentPadding(),
                bottom = if (compactLandscape) 10.dp else 18.dp,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (bleed) {
            Box(
                Modifier
                    .fillMaxWidth()
                    // Laid out shorter than it draws, so the title rides up into
                    // the dissolve rather than starting under a band of page
                    // colour where the sleeve has already gone.
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        val height = (placeable.height - FULL_BLEED_TITLE_OVERLAP.roundToPx()).coerceAtLeast(0)
                        layout(placeable.width, height) { placeable.place(0, 0) }
                    }
                    .aspectRatio(1f),
            ) {
                var canvasCover by remember(canvas) { mutableStateOf(0f) }
                AsyncImage(
                    model = rememberHighResArtRequest(page.thumbnailUrl, maxPx = sleeveMaxPx),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    onState = { artFailed = it is AsyncImagePainter.State.Error },
                    modifier = Modifier
                        .matchParentSize()
                        // The mask below erases part of what this layer drew,
                        // which it can only do in a buffer of its own.
                        .graphicsLayer {
                            compositingStrategy = CompositingStrategy.Offscreen
                            // Hand off to the clip so its dissolve reveals the
                            // page colour, not the still sleeve underneath.
                            alpha = 1f - canvasCover
                        }
                        .drawWithContent {
                            drawContent()
                            // The player banner's dissolve, along smootherstep so
                            // neither end of it shows as a line.
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colorStops = Array(FADE_CURVE_STOPS + 1) { i ->
                                        val t = i / FADE_CURVE_STOPS.toFloat()
                                        t to Color.Black.copy(alpha = 1f - smootherStep(t))
                                    },
                                    startY = size.height * (1f - FULL_BLEED_FADE_FRACTION),
                                    endY = size.height,
                                ),
                                blendMode = BlendMode.DstIn,
                            )
                        }
                        .background(palette.elevated),
                )
                // Beside the still rather than inside its layer: a clip's
                // TextureView takes no Compose mask, so it dissolves itself.
                canvas?.let { clip ->
                    CanvasArtworkPlayer(
                        canvas = clip,
                        isPlaying = true,
                        bottomFade = FULL_BLEED_FADE_FRACTION,
                        onCoverChanged = { canvasCover = it },
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }
        } else if (showSleeve) Box(
            Modifier
                .size(sleeveSize)
                .shadow(SLEEVE_SHADOW, SLEEVE_SHAPE)
                .background(palette.elevated)
                .thumbnailBorder(SLEEVE_SHAPE),
        ) {
            val isLikedOffline = OfflinePlaylists.isLikedPage(page.browseId)
            val fallbackBestCover = remember(page.thumbnailUrl, collageCovers, songs) {
                if (collageCovers.isNotEmpty() || !page.thumbnailUrl.isNullOrBlank()) null
                else LocalGroups.bestCover(songs)
            }
            val singleCoverUrl = if (collageCovers.isNotEmpty()) {
                collageCovers.first()
            } else {
                page.thumbnailUrl ?: fallbackBestCover
            }
            when {
                isLikedOffline -> {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFFE91E63), Color(0xFF8E24AA)),
                                ),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Favorite,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(sleeveSize * 0.42f),
                        )
                    }
                }
                collageCovers.size >= 4 -> {
                    ArtworkCollageSleeve(
                        covers = collageCovers,
                        modifier = Modifier.matchParentSize(),
                    )
                }
                else -> {
                    CoverPlaceholder(
                        icon = page.placeholderIcon(),
                        base = palette.elevated,
                        tint = palette.onBackgroundVariant,
                        modifier = Modifier.matchParentSize(),
                    )
                    if (singleCoverUrl != null) {
                        AsyncImage(
                            model = rememberHighResArtRequest(singleCoverUrl, maxPx = sleeveMaxPx),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            onState = { artFailed = it is AsyncImagePainter.State.Error },
                            modifier = Modifier.matchParentSize(),
                        )
                    }
                }
            }
            // Animated cover art, inside the same frame. Always running:
            // unlike the player's sleeve there is no transport here to follow,
            // and the page is only up while it's being read.
            canvas?.let { clip ->
                CanvasArtworkPlayer(
                    canvas = clip,
                    isPlaying = true,
                    modifier = Modifier.matchParentSize(),
                )
            }
        }

        if (!showSleeve && localArtistPhoto != null && !artFailed) {
            AsyncImage(
                model = rememberHighResArtRequest(localArtistPhoto, maxPx = HEADER_ART_PX),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onState = { artFailed = it is AsyncImagePainter.State.Error },
                modifier = Modifier.size(if (compactLandscape) 48.dp else 64.dp).clip(CircleShape),
            )
        }
        Spacer(Modifier.height(if (showSleeve) 20.dp else if (compactLandscape) 4.dp else 8.dp))
        Text(
            text = page.title,
            style = if (compactLandscape) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
            color = palette.onBackground,
            textAlign = TextAlign.Center,
            maxLines = if (compactLandscape) 1 else 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = HEADER_GUTTER),
        )
        if (credit.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = credit,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Normal,
                    fontSize = if (compactLandscape) 15.sp else 19.sp,
                ),
                color = palette.onBackgroundVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(horizontal = HEADER_GUTTER)
                    .let { m ->
                        if (artistTargetId == null || onArtistClick == null) {
                            m
                        } else {
                            m.clip(RoundedCornerShape(6.dp))
                                .clickable { onArtistClick(artistTargetId, artistTargetName) }
                        }
                    },
            )
        }
        if (meta.isNotBlank() || showUpdating) {
            Spacer(Modifier.height(if (compactLandscape) 2.dp else 4.dp))
            Row(
                modifier = Modifier.padding(horizontal = HEADER_GUTTER),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            ) {
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.onBackgroundVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                AnimatedVisibility(
                    visible = showUpdating,
                    enter = fadeIn(tween(180)),
                    exit = fadeOut(tween(220)),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(11.dp),
                            strokeWidth = 1.5.dp,
                            color = palette.accent,
                        )
                        Text(
                            text = stringResource(R.string.playlist_updating),
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.onBackgroundVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showActions,
            enter = actionsEnter,
            exit = actionsExit,
        ) {
            if (songs.isNotEmpty()) Column {
                // Only where YouTube said the release can be saved and the caller
                // is willing to take the write — see [onToggleLibrary].
                val library = page.library?.takeIf { onToggleLibrary != null }
                Spacer(Modifier.height(if (compactLandscape) 10.dp else 18.dp))
                Row(
                    modifier = Modifier
                        .widthIn(max = RELEASE_ACTIONS_MAX_WIDTH)
                        .fillMaxWidth()
                        .padding(horizontal = HEADER_GUTTER),
                    horizontalArrangement = Arrangement.spacedBy(RELEASE_ACTION_GAP),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (page.browseId.startsWith("local:") || (onToggleLibrary != null && page.library == null)) {
                        // Either already on this device (folder, download, local playlist) or a
                        // signed-in view that YouTube never offered to bookmark (own playlists,
                        // Liked Music, auto-playlists, Spotify/WebDAV/SMB): show Play and Shuffle
                        // cleanly side by side instead of a dead greyed-out plus button.
                        ActionPill(
                            icon = BitChordIcons.Play,
                            label = stringResource(R.string.play),
                            onClick = onPlay,
                            filled = true,
                            size = actionButtonSize,
                            modifier = Modifier.weight(1f),
                        )
                        ActionPill(
                            icon = BitChordIcons.Shuffle,
                            label = stringResource(R.string.shuffle),
                            onClick = onShuffle,
                            filled = false,
                            size = actionButtonSize,
                            modifier = Modifier.weight(1f),
                        )
                        // The song cache's copies, saved to Downloads in one go —
                        // from disk, so it works offline. See [LocalFolder.onDownload].
                        onDownloadAll?.let {
                            CircleIconButton(
                                icon = Icons.Rounded.Download,
                                contentDescription = stringResource(R.string.download_all),
                                onClick = it,
                                size = actionButtonSize,
                            )
                        }
                        return@Row
                    }
                    CircleIconButton(
                        icon = BitChordIcons.Shuffle,
                        contentDescription = stringResource(R.string.shuffle),
                        onClick = onShuffle,
                        haptic = Haptic.Resume,
                        size = actionButtonSize,
                    )
                    ActionPill(
                        icon = BitChordIcons.Play,
                        label = stringResource(R.string.play),
                        onClick = onPlay,
                        filled = true,
                        size = actionButtonSize,
                        modifier = Modifier.weight(1f),
                    )
                    if (library != null) {
                        CircleIconButton(
                            // A tick, not a filled-in plus: the pair reads as
                            // "not yet / done", which is what the state is.
                            icon = if (library.saved) BitChordIcons.Check else BitChordIcons.Plus,
                            contentDescription = if (library.saved) {
                                stringResource(R.string.remove_from_library)
                            } else {
                                stringResource(R.string.add_to_library)
                            },
                            onClick = { onToggleLibrary?.invoke() },
                            haptic = if (library.saved) Haptic.ToggleOff else Haptic.ToggleOn,
                            size = actionButtonSize,
                        )
                    } else {
                        // Shown but greyed out for a guest, rather than leaving a
                        // hole beside Play.
                        CircleIconButton(
                            icon = BitChordIcons.Plus,
                            contentDescription = stringResource(R.string.add_to_library),
                            onClick = {},
                            size = actionButtonSize,
                            enabled = false,
                        )
                    }
                }
            }
        }
    }
}

/**
 * The filter box, shown under the header while the top bar's search button is on.
 *
 * Live rather than submit-on-enter, and for the same reason the Local Music
 * one is (see `LocalSearchField`): the list it narrows is already in memory, so
 * there is nothing for a submit action to wait for.
 *
 * Glass rather than a filled field — it is one of the header's controls that
 * happens to be typed into, and it sits close enough to the circles that a
 * Material text field beside them would read as a different app's furniture.
 */
@Composable
private fun DetailSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    autoFocus: Boolean,
    onFocused: () -> Unit,
    palette: ArtworkPalette,
    type: BrowseType,
    /** Play and Shuffle for what the filter left, kept inside the field to save the row they used to take. */
    onPlay: (() -> Unit)? = null,
    onShuffle: (() -> Unit)? = null,
) {
    // Opened by a tap on a button, which is as clear a statement of intent as
    // the keyboard is going to get — so it comes up with the field rather than
    // making the tap land twice. Once only: see [autoFocus]'s owner.
    val focus = remember { FocusRequester() }
    // A fresh field starts its cursor at the front; one taking over mid-word
    // from the pinned copy has to start it at the end of what was typed.
    var field by remember { mutableStateOf(TextFieldValue(query, TextRange(query.length))) }
    // Only an outside change (the clear button) is copied in, after the fact, so
    // typing never has its own composing text rewritten mid-keystroke.
    LaunchedEffect(query) {
        if (field.text != query) field = TextFieldValue(query, TextRange(query.length))
    }
    LaunchedEffect(autoFocus) {
        if (autoFocus) {
            focus.requestFocus()
            onFocused()
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = HEADER_GUTTER)
            .padding(bottom = SEARCH_FIELD_GAP)
            .height(SEARCH_FIELD_HEIGHT)
            .clip(PILL_SHAPE)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f))
            .border(0.5.dp, Color.White.copy(alpha = 0.10f), PILL_SHAPE)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = BitChordIcons.Search,
            contentDescription = null,
            tint = palette.onBackgroundVariant,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(
                    text = stringResource(R.string.search_this_list),
                    style = MaterialTheme.typography.bodyLarge,
                    color = palette.onBackgroundVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = field,
                onValueChange = {
                    field = it
                    if (it.text != query) onQueryChange(it.text)
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = palette.onBackground),
                cursorBrush = SolidColor(palette.accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus),
            )
        }
        if (onPlay != null) SearchFieldAction(BitChordIcons.Play, R.string.play, palette.accent, onPlay)
        if (onShuffle != null) SearchFieldAction(BitChordIcons.Shuffle, R.string.shuffle, palette.accent, onShuffle)
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                // Clearing and closing are the same gesture: an empty filter
                // showing an unfiltered list is a row of furniture with nothing
                // left to do.
                .clickable { if (query.isEmpty()) onClose() else onQueryChange("") },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(
                    if (query.isEmpty()) R.string.close_search else R.string.clear_search,
                ),
                tint = palette.onBackgroundVariant,
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

/**
 * Date added uses our cached entry insertion sequence when known. YouTube does
 * not expose reliable historical add timestamps; unindexed rows use the remote
 * playlist's current order as the initial baseline (front = newest).
 */
/** Preserve per-playlist order while its page exits through AnimatedContent. */
internal fun songSortForBrowseId(
    browseId: String,
    preferences: Map<String, SongSort>,
): SongSort = preferences[browseId] ?: SongSort.DEFAULT

internal fun List<Song>.sortedForDetail(
    sort: SongSort,
    alphabet: LocalAlphabet = LocalAlphabet(Locale.getDefault(), ignoreThe = false),
): List<Song> = sortedForDetailPage(sort, alphabet)

/**
 * The rows a typed query leaves standing, each still carrying its place in the
 * full list — see the track numbers on an album, which are the release's own
 * and not positions in whatever the filter left.
 */
internal fun List<Song>.matching(query: String): List<IndexedValue<Song>> {
    val all = withIndex().toList()
    if (query.isBlank()) return all
    val term = com.argon.luvionxt.data.SearchTerm(query)
    return all.filter { (_, song) -> song.matchesSearch(term) }
}

/**
 * A plain accent-coloured glyph at the right of [DetailSearchField]: Play or
 * Shuffle for just what the filter left. The header's big pair is folded away
 * while the search is open, and it would have played the whole page anyway.
 */
@Composable
private fun SearchFieldAction(
    icon: ImageVector,
    description: Int,
    tint: Color,
    onClick: () -> Unit,
) {
    // Wider than the 30.dp clear button beside it: the row is only 46.dp tall, so
    // the room for a bigger target is across, and two of these sit side by side.
    Box(
        modifier = Modifier
            .size(width = 38.dp, height = SEARCH_FIELD_HEIGHT)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = stringResource(description),
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * An artist: their name across the foot of the photo [PageBackground] is
 * drawing behind this.
 *
 * The photograph itself is not here — it is pinned behind the list while this
 * scrolls over it. What this item holds in its place is a spacer of exactly
 * the picture's height, which is what keeps the two in step: the list
 * reserves the room, the background fills it.
 */
@Composable
private fun ArtistHeader(
    page: DetailPage,
    palette: ArtworkPalette,
    artHeight: Dp,
    appleArt: AppleArtistArt?,
    signature: ArtistSignature?,
) {
    Box(Modifier.fillMaxWidth()) {
        Spacer(Modifier.fillMaxWidth().height(artHeight + HEADER_DROP - ARTIST_HEADER_LIFT))
        val logoUrl = appleArt?.logoUrl
        // Secondary provider: drawn only when Apple has no title logo.
        val signatureUrl = signature?.imageUrl.takeIf { logoUrl == null }
        val imageUrl = logoUrl ?: signatureUrl
        // Signature vectors are dark ink on transparency — over a dark artist
        // photo they vanish, so they are tinted white like the web UI's
        // inverted plate. Scanned photos (jpeg/png) keep their own pixels:
        // tinting an opaque light scan would flatten it into a white blob.
        val tint = if (logoUrl == null && signature?.format == "svg") {
            ColorFilter.tint(Color.White)
        } else {
            null
        }
        // Whether the logo has actually been drawn. Until it has — a first fetch
        // of an Apple logo is a few hundred KB the CDN may still be resizing — the
        // name stands in for it, so the header is never left with nothing in it.
        var logoShown by remember(imageUrl) { mutableStateOf(false) }
        if (imageUrl != null) {
            val context = LocalPlatformContext.current
            var attempt by remember(imageUrl) { mutableIntStateOf(0) }
            var failed by remember(imageUrl) { mutableStateOf(false) }
            val isSignatureSvg = logoUrl == null && signature?.format == "svg"
            // Scanned paper (jpeg/png) goes through the ink transformation
            // (white paper to transparency, strokes to white); vectors are
            // tinted at draw time instead.
            val isSignatureScan = logoUrl == null && signature != null && !isSignatureSvg
            val aspect = (if (logoUrl != null) appleArt?.logoAspect else signature?.aspect)
                ?.coerceIn(0.4f, 6f) ?: 1f
            // Remembered, and at the size the URL already names: nothing about the
            // load waits on layout to decide how big to decode, and a recomposition
            // can't hand Coil a new request that cancels the one in flight.
            // Vectors decode small (Charlie Puth's is 213px) and would upscale
            // ~3x into a blur, so SVGs render large; rasters keep ORIGINAL
            // since decoding past their pixels only spends memory.
            val request = remember(imageUrl, attempt) {
                ImageRequest.Builder(context).data(imageUrl).apply {
                    if (isSignatureSvg) {
                        size(SVG_DECODE_WIDTH, (SVG_DECODE_WIDTH / aspect).roundToInt())
                    } else if (isSignatureScan) {
                        size(1024, 512)
                    } else {
                        size(coil3.size.Size.ORIGINAL)
                    }
                    if (isSignatureScan) transformations(SignatureInkTransformation)
                }.build()
            }
            // A dropped fetch gets two more tries before the name is left in place.
            LaunchedEffect(failed) {
                if (failed && attempt < LOGO_RETRIES) {
                    delay(LOGO_RETRY_DELAY_MS)
                    failed = false
                    attempt++
                }
            }
            // Apple's own title logo stands in for the name, laid over its photo.
            // Capped in height as well as width: a logo set on two or three
            // lines is nearly square, and by width alone it would swallow the
            // photograph it is meant to sit on. A signature is a panoramic ink
            // strip and reads best smaller than a title logo.
            val isSignature = logoUrl == null && signature != null
            val sizeFactor = if (isSignature) SIGNATURE_SCALE else 1f
            val maxLogoHeight = artHeight * ARTIST_LOGO_MAX_HEIGHT * sizeFactor
            Column(
                modifier = Modifier.align(Alignment.BottomCenter),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
            AsyncImage(
                model = request,
                contentDescription = page.title,
                contentScale = ContentScale.Fit,
                colorFilter = tint,
                onState = { state ->
                    when (state) {
                        is AsyncImagePainter.State.Success -> logoShown = true
                        is AsyncImagePainter.State.Error -> {
                            val cause = (state as? AsyncImagePainter.State.Error)
                                ?.result?.throwable?.let { "${it.javaClass.simpleName}: ${it.message}" }
                            Log.d("ArtistHeader", "image load failed: $imageUrl attempt $attempt cause=$cause")
                            failed = true
                        }
                        else -> Unit
                    }
                },
                modifier = Modifier
                    .padding(top = 14.dp, bottom = if (isSignature) 6.dp else 20.dp)
                    // Sized from the incoming width in layout rather than through a
                    // BoxWithConstraints, which would subcompose the image.
                    .layout { measurable, constraints ->
                        val widest = constraints.maxWidth * ARTIST_LOGO_WIDTH * sizeFactor
                        val height = minOf(widest / aspect, maxLogoHeight.toPx()).roundToInt()
                        val width = (height * aspect).roundToInt()
                        val placeable = measurable.measure(Constraints.fixed(width, height))
                        layout(width, height) { placeable.place(0, 0) }
                    },
            )
            if (isSignature && logoShown) {
                SignedByCaption(
                    name = page.title,
                    palette = palette,
                    modifier = Modifier.padding(horizontal = HEADER_GUTTER).padding(bottom = 20.dp),
                )
            }
            }
        }
        if (!logoShown) Text(
            text = page.title,
            style = MaterialTheme.typography.displayLarge,
            color = palette.onBackground,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                // Bottom is half the top inset — the stats pills (or, absent
                // those, the action row) sit closer under the name than the
                // name sits under the artwork.
                .padding(start = HEADER_GUTTER, end = HEADER_GUTTER, top = 14.dp, bottom = 7.dp),
        )
    }
}

private class DetailPaletteState(
    val palette: ArtworkPalette,
    val useMesh: Boolean,
)

@Composable
private fun rememberDetailPalette(
    imageUrl: String?,
    keyColors: com.argon.luvionxt.ui.theme.ArtworkKeyColors?,
    canUseMesh: Boolean,
): DetailPaletteState {
    val meshEnabled by AppSettings.detailMeshBackground.collectAsStateWithLifecycle()
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val useMesh = canUseMesh && meshEnabled && !reduceDynamicBlur && imageUrl != null
    val darkScheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val palette = rememberArtworkPalette(
        imageUrl = imageUrl,
        dark = darkScheme || useMesh,
        keyColors = keyColors,
    )
    return DetailPaletteState(palette = palette, useMesh = useMesh)
}

@Composable
private fun DetailMeshBackdrop(
    imageUrl: String?,
    fallback: Color,
    modifier: Modifier = Modifier,
) {
    val mesh = com.argon.luvionxt.ui.player.rememberArtworkMesh(
        imageUrl = imageUrl,
        artPx = HEADER_ART_PX,
    )
    Box(modifier) {
        com.argon.luvionxt.ui.player.ArtworkMeshBackdrop(
            mesh = mesh,
            fallback = fallback,
            modifier = Modifier.matchParentSize(),
        )
        // Keeps white text/icons above WCAG contrast even on pure-white dominant covers
        // (ArtworkMeshBackdrop already caps mesh cells at MESH_CEILING = 0.46).
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0.00f to Color.Black.copy(alpha = 0.18f),
                        0.45f to Color.Black.copy(alpha = 0.24f),
                        1.00f to Color.Black.copy(alpha = 0.36f),
                    ),
                ),
        )
    }
}

/**
 * Everything on an artist page that is colour rather than words: the photo,
 * with its foot dissolved into the solid [ArtworkPalette.wash] the page is
 * painted in. A release page has no such layer — its sleeve is framed.
 *
 * A layer of its own so the list can be scrolled over it rather than carry it.
 * It follows the scroll instead of being scrolled: the list owns the gesture
 * and reserves the room, and the picture is offset to follow whatever the list
 * did with item zero. Read in a placement block, so a scroll moves it without
 * recomposing anything.
 *
 * The join used to be hidden by a live blur laid across it, re-run on every
 * frame of every scroll. A blurred copy of the sleeve does the same job here
 * drawn once: nothing about it changes as the page moves, so it is rasterised
 * on the first frame and only composited after that.
 */
@Composable
private fun PageBackground(
    page: DetailPage,
    palette: ArtworkPalette,
    canvas: CanvasArtwork?,
    artHeight: Dp,
    listState: LazyListState,
    heroUrl: String? = null,
    overMesh: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    // Not under a canvas: a still blurred over the foot of a moving clip would
    // freeze the bottom of the video into the wrong picture.
    val softenFoot = !overMesh && canvas == null && !reduceDynamicBlur &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val heroMaxPx = with(LocalDensity.current) {
        maxOf(LocalConfiguration.current.screenWidthDp.dp.roundToPx(), artHeight.roundToPx())
            .coerceIn(HEADER_ART_PX, 1600)
    }
    val art = rememberHighResArtRequest(heroUrl ?: page.thumbnailUrl, maxPx = heroMaxPx)

    Box(modifier.clipToBounds()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(artHeight)
                .offset { IntOffset(0, listState.headerTop(artHeight.toPx()).roundToInt()) },
        ) {
            var canvasCover by remember(canvas) { mutableStateOf(0f) }
            AsyncImage(
                model = art,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .then(
                        if (overMesh) {
                            Modifier
                                .graphicsLayer {
                                    compositingStrategy = CompositingStrategy.Offscreen
                                    // Hand off to the motion clip so its bottom fade
                                    // reveals the mesh, not the still photo underneath.
                                    alpha = 1f - canvasCover
                                }
                                .drawWithContent {
                                    drawContent()
                                    drawRect(
                                        Brush.verticalGradient(
                                            0.00f to Color.Black,
                                            0.48f to Color.Black,
                                            0.74f to Color.Black.copy(alpha = 0.55f),
                                            0.90f to Color.Black.copy(alpha = 0.14f),
                                            1.00f to Color.Transparent,
                                        ),
                                        blendMode = BlendMode.DstIn,
                                    )
                                }
                        } else {
                            Modifier
                                .graphicsLayer { alpha = 1f - canvasCover }
                                .background(palette.elevated)
                        },
                    ),
            )

            // Above the still art but below the scrim, so the scrim that
            // settles the header into the page still sits over it. Always
            // running: unlike the player's sleeve there is no transport here
            // to follow, and the page is only up while it's being read.
            canvas?.let { clip ->
                CanvasArtworkPlayer(
                    canvas = clip,
                    isPlaying = true,
                    bottomFade = if (overMesh) 0.52f else 0f,
                    onCoverChanged = { canvasCover = it },
                    modifier = Modifier.matchParentSize(),
                )
            }

            // The same sleeve, blurred and faded in over the lower half, so the
            // picture loses its detail before it loses its colour — a merge
            // rather than a fade to a flat tint. The same request as the sharp
            // copy, so it is a memory-cache hit and lands on the same frame.
            if (softenFoot) {
                AsyncImage(
                    model = art,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .matchParentSize()
                        // Offscreen so the mask cuts the blurred result rather
                        // than each draw beneath it.
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            drawRect(SOFT_FOOT_MASK, blendMode = BlendMode.DstIn)
                        }
                        // Rectangle keeps the edges clamped to the picture's own
                        // colour rather than fading to transparent at the foot.
                        .blur(SOFT_FOOT_BLUR, BlurredEdgeTreatment.Rectangle),
                )
            }

            if (!overMesh) {
                // Ends on the page colour at full strength, so there is no edge
                // left where the artwork stops. Eased rather than run straight: a
                // gradient that changes slope at a stop shows a line at that stop,
                // however close the colours either side of it are.
                Box(
                    Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                0.45f to Color.Transparent,
                                0.65f to palette.wash.copy(alpha = 0.30f),
                                0.82f to palette.wash.copy(alpha = 0.72f),
                                0.94f to palette.wash.copy(alpha = 0.95f),
                                1.00f to palette.wash,
                            ),
                        ),
                )
            }
        }
    }
}

/**
 * Where the top of the artwork currently is.
 *
 * The list is the one being scrolled; the background only has to agree with it.
 * While the header is item zero and on screen, how far it has been scrolled off
 * the top is exactly the offset the picture behind it needs. Once it isn't,
 * there is nothing to agree with, and the picture parks two artwork-heights up
 * — far enough that no part of it comes back down.
 */
private fun LazyListState.headerTop(artHeightPx: Float): Float =
    if (firstVisibleItemIndex == 0) -firstVisibleItemScrollOffset.toFloat() else -artHeightPx * 2f

/** Where the blurred copy starts to show and where it has fully taken over. */
private val SOFT_FOOT_MASK = Brush.verticalGradient(
    0.55f to Color.Transparent,
    0.85f to Color.Black,
)

/**
 * Wide enough that no shapes survive where the blurred copy is at full
 * strength — a blur that leaves them reads as a blurred photograph, and a
 * blurred photograph next to a flat colour is still two surfaces.
 */
private val SOFT_FOOT_BLUR = 48.dp

/**
 * Shuffle • Play • Star — the artist page's action row, as Apple Music lays
 * it out: a large Play circle with a small glass circle either side.
 *
 * The star is the page's existing subscribe toggle. Where the page offers none
 * (a guest) it stays, greyed out and untappable, so Play keeps the middle.
 */
@Composable
private fun ActionRow(
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    bottomSpace: Dp = 22.dp,
    /** The artist header's subscribe state, or null where it isn't offered. */
    subscription: SubscriptionState? = null,
    onToggleSubscription: (() -> Unit)? = null,
    /** Apple's fill for the Play circle; null leaves it white. */
    playColor: Color? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = HEADER_GUTTER),
        horizontalArrangement = Arrangement.spacedBy(ARTIST_ACTION_GAP, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircleIconButton(
            icon = BitChordIcons.Shuffle,
            contentDescription = stringResource(R.string.shuffle),
            onClick = onShuffle,
            haptic = Haptic.Resume,
            size = ARTIST_SIDE_BUTTON,
        )

        PlayCircle(
            onClick = onPlay,
            size = ARTIST_PLAY_BUTTON,
            iconScale = ARTIST_PLAY_ICON_SCALE,
            containerColor = playColor ?: Color.White,
        )

        if (subscription != null) {
            CircleIconButton(
                icon = if (subscription.subscribed) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                contentDescription = stringResource(
                    if (subscription.subscribed) R.string.unsubscribe else R.string.subscribe,
                ),
                onClick = { onToggleSubscription?.invoke() },
                haptic = if (subscription.subscribed) Haptic.ToggleOff else Haptic.ToggleOn,
                size = ARTIST_SIDE_BUTTON,
            )
        } else {
            CircleIconButton(
                icon = Icons.Rounded.StarBorder,
                contentDescription = stringResource(R.string.subscribe),
                onClick = {},
                size = ARTIST_SIDE_BUTTON,
                enabled = false,
            )
        }
    }
    Spacer(Modifier.height(bottomSpace))
}

/**
 * A labelled pill in the release page's action row. [filled] is Play: white
 * with black content, so the primary action survives every palette, filling
 * whatever width the row leaves it. Otherwise it wears the light veil and glass
 * rim of the circles beside it — Shuffle, on a page with no Add to sit opposite.
 */
@Composable
private fun ActionPill(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    filled: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 50.dp,
    horizontalPadding: Dp = 24.dp,
) {
    // Resume rather than a flat tap: both start a queue, and the rising pair
    // says so.
    val haptics = rememberHaptics()
    val content = if (filled) Color.Black else androidx.compose.material3.LocalContentColor.current
    Row(
        modifier = modifier
            .height(size)
            .clip(CircleShape)
            .then(
                if (filled) {
                    Modifier.background(Color.White)
                } else {
                    Modifier
                        .background(Color.White.copy(alpha = LIGHT_FILL_ALPHA), CircleShape)
                        .liquidGlassRim(CircleShape)
                        .border(1.dp, Color.White.copy(alpha = TOP_RELEASE_EDGE_ALPHA), CircleShape)
                },
            )
            .clickable {
                haptics.play(Haptic.Resume)
                onClick()
            }
            .padding(horizontal = horizontalPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = content,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = content,
            maxLines = 1,
        )
    }
}

/**
 * The artist page's Play: a filled circle with the triangle punched out of it,
 * so the page shows through, as Apple's does.
 */
@Composable
private fun PlayCircle(
    onClick: () -> Unit,
    size: Dp,
    iconScale: Float,
    containerColor: Color,
) {
    val haptics = rememberHaptics()
    val description = stringResource(R.string.play)
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .clickable {
                haptics.play(Haptic.Resume)
                onClick()
            }
            // Offscreen so the clear below cuts the circle drawn under it,
            // not whatever the page has behind.
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawCircle(containerColor)
                val box = this.size.minDimension * iconScale
                val unit = box / 24f
                val origin = Offset((this.size.width - box) / 2f, (this.size.height - box) / 2f)
                val triangle = androidx.compose.ui.graphics.Path().apply {
                    moveTo(origin.x + 6.8f * unit, origin.y + 4.8f * unit)
                    lineTo(origin.x + 19.2f * unit, origin.y + 12f * unit)
                    lineTo(origin.x + 6.8f * unit, origin.y + 19.2f * unit)
                    close()
                }
                drawPath(triangle, Color.Black, blendMode = BlendMode.Clear)
                // The same round-joined pen the icon is drawn with.
                drawPath(
                    triangle,
                    Color.Black,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = 2f * unit,
                        cap = androidx.compose.ui.graphics.StrokeCap.Round,
                        join = androidx.compose.ui.graphics.StrokeJoin.Round,
                    ),
                    blendMode = BlendMode.Clear,
                )
            }
            .semantics { contentDescription = description },
    )
}

/**
 * Small circular icon-only button — Shuffle and its partner either side of
 * Play, on both the release and the artist page. A light veil with a hairline
 * edge, Apple's look for these, rather than the dark glass.
 */
@Composable
private fun CircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    haptic: Haptic = Haptic.Tap,
    size: Dp = 50.dp,
    /**
     * False greys the button out and stops it taking taps, for an action the
     * page offers but this user can't take — a guest's Add or Subscribe.
     * Dimmed rather than dropped, so the row keeps its shape.
     */
    enabled: Boolean = true,
) {
    val haptics = rememberHaptics()
    Box(
        modifier = Modifier
            .size(size)
            .alpha(if (enabled) 1f else DISABLED_ACTION_ALPHA)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = LIGHT_FILL_ALPHA), CircleShape)
            // The glass rim the floating bars wear, with Liquid Glass on. Rim
            // only: over the page's flat tint a blurred fill would look the same.
            .liquidGlassRim(CircleShape)
            .border(1.dp, Color.White.copy(alpha = TOP_RELEASE_EDGE_ALPHA), CircleShape)
            .clickable(enabled = enabled) {
                haptics.play(haptic)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = androidx.compose.material3.LocalContentColor.current,
            modifier = Modifier.size(size * 0.44f),
        )
    }
}

/** "1.2M subscribers" and "3.4M monthly listeners", off the artist header. */
@Composable
private fun ArtistStatsRow(
    subscriberCountText: String?,
    monthlyListenerCount: String?,
    palette: ArtworkPalette,
) {
    // Stacked and left-aligned with the text under it, since this now sits in
    // the About section rather than across the header.
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = ARTIST_CONTENT_GUTTER, end = ARTIST_CONTENT_GUTTER, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        // YouTube's own count text already reads "1.2M subscribers" in full,
        // so only the number is kept and the label re-said in the app's own
        // words — the one way to fit both stats on one line on a narrow
        // screen without either wrapping into two.
        subscriberCountText?.let {
            StatChip(
                icon = Icons.Rounded.Person,
                text = stringResource(R.string.subscribers, it.substringBefore(' ')),
                palette = palette,
            )
        }
        monthlyListenerCount?.let {
            StatChip(
                icon = Icons.Rounded.GraphicEq,
                text = stringResource(R.string.monthly_listeners, it.substringBefore(' ')),
                palette = palette,
            )
        }
    }
}

@Composable
private fun StatChip(icon: ImageVector, text: String, palette: ArtworkPalette) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .lightweightLiquidGlass(
                shape = CircleShape,
                fallbackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = palette.onBackgroundVariant,
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = palette.onBackgroundVariant,
        )
    }
}

/**
 * YouTube's own editorial note for a release or an artist, collapsed to a
 * few lines with a tap to read the rest — the same "About" block Apple
 * Music and YouTube Music itself show under the header.
 *
 * Whether there's anything to expand is only knowable once the text has
 * been laid out at the collapsed line count, so the "More" toggle is held
 * back until that measurement says the clipped text actually lost
 * something — otherwise a two-line bio would show a toggle with nothing
 * behind it to reveal.
 */
/** "Signed by **Name**" — the artist's name in bold, whatever order the language puts it in. */
@Composable
private fun SignedByCaption(
    name: String,
    palette: ArtworkPalette,
    modifier: Modifier = Modifier,
    textAlign: TextAlign = TextAlign.Center,
) {
    val signed = stringResource(R.string.signed_by, name)
    val nameAt = signed.indexOf(name)
    Text(
        text = buildAnnotatedString {
            append(signed)
            if (nameAt >= 0) {
                addStyle(SpanStyle(fontWeight = FontWeight.Bold), nameAt, nameAt + name.length)
            }
        },
        style = MaterialTheme.typography.bodyMedium,
        color = palette.onBackground.copy(alpha = 0.8f),
        textAlign = textAlign,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/**
 * The handwritten signature with its signed-by line, closing the About section of an artist whose
 * header already carries Apple's title logo.
 */
@Composable
private fun AboutSignature(
    signature: ArtistSignature,
    name: String,
    palette: ArtworkPalette,
    horizontalPadding: Dp,
) {
    val context = LocalPlatformContext.current
    val isSvg = signature.format == "svg"
    val aspect = signature.aspect.coerceIn(0.4f, 6f)
    val request = remember(signature.imageUrl) {
        ImageRequest.Builder(context).data(signature.imageUrl).apply {
            if (isSvg) {
                size(SVG_DECODE_WIDTH, (SVG_DECODE_WIDTH / aspect).roundToInt())
            } else {
                size(1024, 512)
                transformations(SignatureInkTransformation)
            }
        }.build()
    }
    var loaded by remember(signature.imageUrl) { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = horizontalPadding),
        horizontalAlignment = Alignment.Start,
    ) {
        AsyncImage(
            model = request,
            contentDescription = name,
            contentScale = ContentScale.Fit,
            colorFilter = if (isSvg) ColorFilter.tint(Color.White) else null,
            onState = { if (it is AsyncImagePainter.State.Success) loaded = true },
            modifier = Modifier
                .padding(top = 20.dp, bottom = 6.dp)
                .height(ABOUT_LOGO_HEIGHT)
                .aspectRatio(aspect),
        )
        if (loaded) SignedByCaption(name = name, palette = palette, textAlign = TextAlign.Start)
    }
}

@Composable
private fun AboutSection(
    title: String,
    text: String?,
    palette: ArtworkPalette,
    horizontalPadding: Dp = ABOUT_GUTTER,
    /** Drawn under the text. */
    stats: (@Composable () -> Unit)? = null,
    /** Drawn last, under the stats. */
    footer: (@Composable () -> Unit)? = null,
) {
    var expanded by remember(text) { mutableStateOf(false) }
    var clipped by remember(text) { mutableStateOf(false) }
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = palette.onBackground,
            modifier = Modifier.padding(
                start = horizontalPadding,
                end = horizontalPadding,
                top = 2.dp,
                bottom = 6.dp,
            ),
        )
        if (text != null) Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = palette.onBackgroundVariant,
            maxLines = if (expanded) Int.MAX_VALUE else 2,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { result -> if (!expanded) clipped = result.hasVisualOverflow },
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize()
                .padding(horizontal = horizontalPadding)
                .let { m -> if (clipped || expanded) m.clickable { expanded = !expanded } else m },
        )
        if (clipped || expanded) {
            Text(
                text = stringResource(if (expanded) R.string.less else R.string.more),
                style = MaterialTheme.typography.labelLarge,
                color = palette.accent,
                modifier = Modifier
                    .padding(horizontal = horizontalPadding, vertical = 4.dp)
                    .clickable { expanded = !expanded },
            )
        }
        if (stats != null) {
            Spacer(Modifier.height(if (text != null) 12.dp else 4.dp))
            stats()
        }
        footer?.invoke()
    }
}

private const val SYNC_FOLDER_TREE_LIMIT = 1_500

@Composable
private fun rememberFolderTree(
    localDirectoryPath: String?,
    localRoot: String?,
    source: List<Song>,
    volumeLabels: Map<String, String>,
    externalFallbackLabel: String,
    internalStorageLabel: String,
): LocalGroups.FolderTreeNode? {
    if (localDirectoryPath == null) return null
    val syncTree = remember(
        localDirectoryPath,
        localRoot,
        source,
        volumeLabels,
        externalFallbackLabel,
        internalStorageLabel,
    ) {
        if (source.size <= SYNC_FOLDER_TREE_LIMIT) {
            LocalGroups.folderTreeOf(
                folderId = localRoot ?: "local:all",
                dirPath = localDirectoryPath,
                allSongs = source,
                volumeLabels = volumeLabels,
                externalFallback = externalFallbackLabel,
                internalLabel = internalStorageLabel,
            )
        } else {
            null
        }
    }
    if (syncTree != null) return syncTree
    var retained by remember(localDirectoryPath) { mutableStateOf<LocalGroups.FolderTreeNode?>(null) }
    val asyncTree by produceState<LocalGroups.FolderTreeNode?>(
        initialValue = retained,
        keys = arrayOf(
            localDirectoryPath,
            localRoot,
            source,
            volumeLabels,
            externalFallbackLabel,
            internalStorageLabel,
        ),
    ) {
        val computed = withContext(Dispatchers.Default) {
            LocalGroups.folderTreeOf(
                folderId = localRoot ?: "local:all",
                dirPath = localDirectoryPath,
                allSongs = source,
                volumeLabels = volumeLabels,
                externalFallback = externalFallbackLabel,
                internalLabel = internalStorageLabel,
            )
        }
        retained = computed
        value = computed
    }
    return asyncTree
}

@Composable
private fun rememberCompactThumbRequest(url: String?, decodePx: Int): ImageRequest? =
    rememberCompactArtworkRequest(url?.artworkAt(decodePx), decodePx)

@Composable
internal fun ArtworkCollageSleeve(
    covers: List<String>,
    modifier: Modifier = Modifier,
    decodePx: Int = CARD_ART_PX,
) {
    Column(modifier = modifier) {
        Row(Modifier.weight(1f).fillMaxWidth()) {
            AsyncImage(
                model = rememberCompactThumbRequest(covers[0], decodePx),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.weight(1f).fillMaxSize(),
            )
            AsyncImage(
                model = rememberCompactThumbRequest(covers[1], decodePx),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.weight(1f).fillMaxSize(),
            )
        }
        Row(Modifier.weight(1f).fillMaxWidth()) {
            AsyncImage(
                model = rememberCompactThumbRequest(covers[2], decodePx),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.weight(1f).fillMaxSize(),
            )
            AsyncImage(
                model = rememberCompactThumbRequest(covers[3], decodePx),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.weight(1f).fillMaxSize(),
            )
        }
    }
}

@Composable
private fun FolderBreadcrumbsRow(
    breadcrumbs: List<Pair<String, String>>,
    palette: ArtworkPalette,
    onSelectPath: (String, String) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = PAGE_GUTTER, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        itemsIndexed(breadcrumbs, key = { i, item -> "crumb:$i:${item.first}" }) { index, (path, label) ->
            val isLast = index == breadcrumbs.lastIndex
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (isLast) palette.accent.copy(alpha = 0.16f) else palette.onBackground.copy(alpha = 0.08f),
                    modifier = Modifier.clip(RoundedCornerShape(999.dp)).clickable(enabled = !isLast) {
                        onSelectPath(path, label)
                    },
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isLast) palette.accent else palette.onBackground,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
                if (!isLast) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = palette.onBackgroundVariant.copy(alpha = 0.6f),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LocalChildFolderRow(
    group: com.argon.luvionxt.data.LocalGroup,
    palette: ArtworkPalette,
    onClick: () -> Unit,
    onMore: (() -> Unit)? = null,
) {
    val collage = remember(group.browseId, group.songs) {
        LocalGroups.latestUniqueCovers(group.songs, newestFirst = false, byDateAdded = true, limit = 4)
    }
    val coverArt = remember(collage, group.thumbnailUrl, group.songs) {
        collage.firstOrNull() ?: group.thumbnailUrl ?: LocalGroups.bestCover(group.songs)
    }
    val thumbShape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onMore != null) {
                    Modifier.longPressMenuClickable(
                        onClick = onClick,
                        onLongClick = onMore,
                        liftPadding = PaddingValues(horizontal = PAGE_GUTTER),
                    )
                } else {
                    Modifier.clickable(onClick = onClick)
                },
            )
            .padding(start = PAGE_GUTTER, end = if (onMore != null) 6.dp else PAGE_GUTTER, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(thumbShape)
                .background(palette.onBackground.copy(alpha = 0.08f))
                .thumbnailBorder(thumbShape),
            contentAlignment = Alignment.Center,
        ) {
            when {
                collage.size >= 4 -> ArtworkCollageSleeve(
                    covers = collage,
                    decodePx = 128,
                    modifier = Modifier.fillMaxSize(),
                )
                else -> {
                    Icon(
                        imageVector = Icons.Rounded.Folder,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(24.dp),
                    )
                    if (coverArt != null) {
                        AsyncImage(
                            model = rememberCompactThumbRequest(coverArt, 160),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = group.title,
                style = MaterialTheme.typography.bodyLarge,
                color = palette.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = pluralStringResource(R.plurals.song_count_plural, group.songs.size, group.songs.size),
                style = MaterialTheme.typography.bodySmall,
                color = palette.onBackgroundVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onMore != null) {
            IconButton(
                onClick = onMore,
                modifier = Modifier.menuAnchor(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.local_more_actions),
                    tint = palette.onBackgroundVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        } else {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = palette.onBackgroundVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun SectionHeading(
    title: String,
    palette: ArtworkPalette,
    onShowAll: (() -> Unit)? = null,
    horizontalPadding: Dp = PAGE_GUTTER,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = horizontalPadding,
                end = horizontalPadding,
                top = 10.dp,
                bottom = 8.dp,
            ),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = palette.onBackground,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (onShowAll != null) {
            Text(
                text = stringResource(R.string.show_all),
                style = MaterialTheme.typography.titleSmall,
                color = palette.accent,
                modifier = Modifier
                    .clickable(onClick = onShowAll)
                    .padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
            )
        }
    }
}

/** Compact row used inside the artist song grid; no swipe, to keep the
 *  horizontal pager's gestures unambiguous. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactSongRow(
    song: Song,
    palette: ArtworkPalette,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    downloadedTint: Color? = null,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.trackArtSize(48.dp, song.isVideo)) {
            AsyncImage(
                model = rememberCompactArtworkRequest(song.artworkAt(ROW_ART_PX), ROW_ART_PX),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(7.dp))
                    .thumbnailBorder(RoundedCornerShape(7.dp))
                    .background(palette.elevated),
            )
            if (isCurrent && isPlaying) SearchPlayingBars(Modifier.align(Alignment.Center))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            ExplicitSongTitle(
                song = song,
                style = MaterialTheme.typography.titleMedium,
                color = if (isCurrent) palette.accent else palette.onBackground,
            )
            Text(
                text = song.artist,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.onBackgroundVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (downloadedTint != null) {
            DownloadedBadge(song.videoId, downloadedTint)
        }
        RowMoreButton(onClick = onLongPress, tint = palette.onBackgroundVariant)
    }
}

/**
 * A row under "Suggested" — a track YouTube offers to round the playlist
 * out but that was never added. [onAdd] is the point of the row, so it gets
 * the trailing spot a track already on the playlist spends on "more"; the
 * long-press sheet is still one gesture away for anything else.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SuggestedSongRow(
    song: Song,
    palette: ArtworkPalette,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onAdd: () -> Unit,
    downloadedTint: Color? = null,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .longPressMenuClickable(
                onClick = onClick,
                onLongClick = onLongPress,
                liftPadding = PaddingValues(horizontal = PAGE_GUTTER),
            )
            .padding(horizontal = PAGE_GUTTER, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.trackArtSize(52.dp, song.isVideo)) {
            AsyncImage(
                model = rememberCompactArtworkRequest(song.artworkAt(ROW_ART_PX), ROW_ART_PX),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(8.dp))
                    .thumbnailBorder(RoundedCornerShape(8.dp))
                    .background(palette.elevated),
            )
            if (isCurrent && isPlaying) SearchPlayingBars(Modifier.align(Alignment.Center))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            ExplicitSongTitle(
                song = song,
                style = MaterialTheme.typography.titleMedium,
                color = if (isCurrent) palette.accent else palette.onBackground,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = song.artist,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.onBackgroundVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (downloadedTint != null) {
            DownloadedBadge(song.videoId, downloadedTint)
        }
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(palette.accent.copy(alpha = 0.16f))
                .clickable(onClick = onAdd),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.Add,
                contentDescription = stringResource(R.string.add_to_playlist),
                tint = palette.accent,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * The newest release on an artist's shelves — an album, or a single or EP that
 * came out after it. Playlists, videos and related artists share these shelves
 * and are skipped: only an `MPRE…` browse id is a release.
 *
 * Newest by the year in the card's subtitle, which is all a shelf item says
 * about when. Ties and releases with no year keep YouTube's own order, which
 * lists albums first.
 */
private fun List<HomeShelf>.topRelease(): ShelfItem? =
    asSequence()
        .flatMap { it.items.asSequence() }
        .filter { it.browseId?.startsWith("MPRE") == true }
        .withIndex()
        .maxWithOrNull(
            compareBy<IndexedValue<ShelfItem>> { it.value.releaseYear() ?: 0 }
                .thenByDescending { it.index },
        )?.value

private val RELEASE_YEAR = Regex("""\b(19|20)\d{2}\b""")

private fun ShelfItem.releaseYear(): Int? =
    RELEASE_YEAR.find(subtitle)?.value?.toIntOrNull()

/** "Recent Single" and "Recent EP" where the card says so, otherwise "Recent Album". */
@androidx.annotation.StringRes
private fun ShelfItem.recentLabel(): Int {
    val kind = subtitle.lowercase()
    return when {
        kind.contains("single") -> R.string.recent_single
        Regex("""\bep\b""").containsMatchIn(kind) -> R.string.recent_ep
        else -> R.string.recent_album
    }
}

/**
 * The artist page's top-release card: sleeve, what it is and when, and its
 * title, in a squircle panel the width of the page.
 *
 * Proportioned off Apple Music's: a 24pt continuous corner, a 96pt sleeve 12pt
 * in from the edge, the text 12pt after it, and a 32pt add button 19pt in
 * from the end. The panel and its button are a light veil with a light
 * hairline, as Apple's containers read slightly white against the page.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TopReleaseCard(
    item: ShelfItem,
    palette: ArtworkPalette,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)?,
    /** Whether the album is in the library; null while that is still being read. */
    saved: Boolean?,
    /** Null hides the button. */
    onToggleSaved: (() -> Unit)?,
) {
    val shape = remember { RoundedCornerShape(TOP_RELEASE_CORNER).continuous() }
    // Concentric with the panel: its corner less the inset the sleeve sits at.
    val coverShape = remember { RoundedCornerShape(TOP_RELEASE_CORNER - TOP_RELEASE_INSET).continuous() }
    val haptics = rememberHaptics()
    val hasButton = onToggleSaved != null && saved != null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ARTIST_CONTENT_GUTTER)
            .padding(bottom = 22.dp)
            // A light veil rather than the dark glass: Apple's containers read
            // slightly white against the page, and a dark panel reads as a hole.
            .clip(shape)
            .background(Color.White.copy(alpha = LIGHT_FILL_ALPHA), shape)
            .border(1.dp, Color.White.copy(alpha = TOP_RELEASE_EDGE_ALPHA), shape)
            .clip(shape)
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .padding(
                start = TOP_RELEASE_INSET,
                top = TOP_RELEASE_INSET,
                bottom = TOP_RELEASE_INSET,
                end = if (hasButton) 19.dp else TOP_RELEASE_INSET,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = rememberCompactArtworkRequest(item.thumbnailUrl.artworkAt(CARD_ART_PX), CARD_ART_PX),
            contentDescription = null,
            modifier = Modifier
                .size(96.dp)
                .clip(coverShape)
                .border(1.dp, Color.White.copy(alpha = TOP_RELEASE_COVER_EDGE_ALPHA), coverShape)
                .background(palette.elevated),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            // The lines either side of the title in the player's secondary
            // treatment, the artist line's: the page's own colour, partly
            // transparent.
            val secondary = palette.onBackground.copy(alpha = TOP_RELEASE_SECONDARY_ALPHA)
            Text(
                text = item.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // Faded out at the end of its last line, as the player's title is,
            // and set a little tighter than the scale for when it takes two.
            FadingText(
                text = item.title,
                style = MaterialTheme.typography.titleLarge.copy(
                    lineHeight = TOP_RELEASE_TITLE_LINE_HEIGHT,
                    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
                ),
                color = palette.onBackground,
                maxLines = 2,
            )
            Text(
                text = stringResource(item.recentLabel()),
                style = MaterialTheme.typography.bodyMedium,
                color = secondary,
                maxLines = 1,
            )
        }
        if (onToggleSaved != null && saved != null) {
            Spacer(Modifier.width(10.dp))
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = LIGHT_FILL_ALPHA), CircleShape)
                    .border(1.dp, Color.White.copy(alpha = TOP_RELEASE_EDGE_ALPHA), CircleShape)
                    .clickable {
                        haptics.play(if (saved) Haptic.ToggleOff else Haptic.ToggleOn)
                        onToggleSaved()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (saved) Icons.Rounded.Check else Icons.Rounded.Add,
                    contentDescription = stringResource(
                        if (saved) R.string.remove_from_library else R.string.add_to_library,
                    ),
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}

/** The top-release panel's continuous corner, and the inset its sleeve sits at. */
private val TOP_RELEASE_CORNER = 24.dp
private val TOP_RELEASE_INSET = 12.dp

/** The panel's secondary lines, at the player's artist line's strength. */
private const val TOP_RELEASE_SECONDARY_ALPHA = 0.55f

/** The panel's title on two lines: a little under titleLarge's natural 24sp. */
private val TOP_RELEASE_TITLE_LINE_HEIGHT = 22.sp

/** The white veil under Apple-style containers and their buttons. */
private const val LIGHT_FILL_ALPHA = 0.07f
/** A side button this user can't use — a guest's Add or Subscribe. */
private const val DISABLED_ACTION_ALPHA = 0.38f

/** Brighter than the default 0.15 hairlines, as on Apple Music's own card. */
private const val TOP_RELEASE_EDGE_ALPHA = 0.10f
private const val TOP_RELEASE_COVER_EDGE_ALPHA = 0.215f

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SectionCard(
    item: ShelfItem,
    palette: ArtworkPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier.width(SHELF_CARD_WIDTH),
    onLongPress: (() -> Unit)? = null,
) {
    // An artist's Videos shelf: widescreen, as on the web player.
    if (item.isVideo) {
        VideoShelfCard(
            item = item,
            onClick = onClick,
            onLongPress = onLongPress,
            modifier = modifier,
            titleColor = palette.onBackground,
            subtitleColor = palette.onBackgroundVariant,
            placeholderColor = palette.elevated,
        )
        return
    }
    Column(
        modifier = modifier
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress),
    ) {
        AsyncImage(
            model = rememberCompactArtworkRequest(item.thumbnailUrl.artworkAt(CARD_ART_PX), CARD_ART_PX),
            contentDescription = null,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(10.dp))
                .thumbnailBorder(RoundedCornerShape(10.dp))
                .background(palette.elevated),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleMedium,
            color = palette.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = item.subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.onBackgroundVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ArtistShelfGridPage(
    shelf: HomeShelf,
    palette: ArtworkPalette,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: ((ShelfItem) -> Unit)?,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val gridState = rememberLazyGridState()
    val cardKeys = remember(shelf.items) { uniqueKeys(shelf.items) { it.browseId ?: it.videoId ?: it.title } }
    BoxWithConstraints(modifier.fillMaxSize().background(palette.background)) {
        val layoutDir = LocalLayoutDirection.current
        val safeH = horizontalSafeInsets.asPaddingValues()
        val safeW = (maxWidth - safeH.calculateStartPadding(layoutDir) - safeH.calculateEndPadding(layoutDir))
            .coerceAtLeast(240.dp)
        val grid = libraryGrid(safeW - PAGE_GUTTER * 2)
        LazyVerticalGrid(
            columns = GridCells.Fixed(grid.columns),
            state = gridState,
            contentPadding = PaddingValues(
                top = topBarContentPadding(),
                bottom = contentPadding.calculateBottomPadding() + 16.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(LIBRARY_GRID_SPACING),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(horizontalSafeInsets)
                .padding(horizontal = PAGE_GUTTER),
        ) {
            items(shelf.items.size, key = { cardKeys[it] }, contentType = { "card" }) { index ->
                val item = shelf.items[index]
                SectionCard(
                    item = item,
                    palette = palette,
                    onClick = { onItemClick(item) },
                    onLongPress = onItemLongPress?.let { { it(item) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/**
 * Splits the one subtitle a browse row hands over — "Album • Travis Scott •
 * 2023", or sometimes just "Travis Scott" — into the credit line and the
 * metadata line the header shows separately.
 *
 * Everything is optional, because every caller supplies a different amount of
 * it: the player knows an album's artist but not its year, search knows both,
 * and a home card frequently knows neither.
 */
@Composable
private fun rememberHighResArtRequest(
    rawUrl: String?,
    maxPx: Int = PLAYER_ART_PX,
): ImageRequest? {
    val context = LocalPlatformContext.current
    val url = rawUrl.artworkAt(maxPx)
    return remember(context, url, maxPx) {
        url?.let {
            ImageRequest.Builder(context)
                .data(it)
                .size(maxPx, maxPx)
                .precision(coil3.size.Precision.INEXACT)
                .memoryCacheKeyExtra(PLAYER_ART_MEMORY_CACHE_KEY_EXTRA, maxPx.toString())
                .build()
        }
    }
}

@Composable
private fun DetailPage.headerLines(trackCount: Int, playtime: String? = null): Pair<String, String> {
    val parts = subtitle.split("•", "·").map { it.trim() }.filter { it.isNotEmpty() }
    val year = parts.lastOrNull { it.length == 4 && it.all(Char::isDigit) }
    val kind = parts.firstOrNull { it.lowercase(Locale.ROOT) in KIND_WORDS }
    val credit = parts.filter { it != year && it != kind }.joinToString(", ")
    // Title case, "Playlist · 2022 · 10 Tracks · 38 min" — except the
    // playtime, whose "min" and "1h 25m" are units, not words.
    // An artist grouped out of a device folder is a plain track list, not an
    // artist page, but it is still billed as the artist it is.
    // A device directory plays like a playlist, but it is billed as a folder.
    val localKind = when {
        LocalGroups.isArtist(browseId) -> stringResource(R.string.artist)
        LocalGroups.isDirectory(browseId) -> stringResource(R.string.folder)
        else -> null
    }
    val kindLabel = if (browseId == "local:all") {
        null
    } else {
        (kind ?: localKind ?: type.localizedLabel())?.capitalizeWords()
    }
    val meta = listOfNotNull(
        kindLabel,
        year,
        trackCount.takeIf { it > 0 }?.let {
            // A device's own library says songs, as its Albums and Artists cards do.
            val count = if (browseId.startsWith("local:")) R.plurals.song_count_plural else R.plurals.track_count_plural
            pluralStringResource(count, it, it).capitalizeWords()
        },
        playtime,
    ).joinToString(" · ")
    return credit to meta
}

/** The glyph on a release page's placeholder sleeve: what kind of thing has no cover. */
private fun DetailPage.placeholderIcon(): ImageVector = deviceFolderIcon(browseId) ?: when {
    LocalGroups.isArtist(browseId) -> Icons.Rounded.Person
    OfflinePlaylists.isLikedPage(browseId) -> Icons.Rounded.Favorite
    LocalGroups.isDirectory(browseId) -> Icons.Rounded.Folder
    type == BrowseType.ALBUM -> Icons.Rounded.Album
    type == BrowseType.PLAYLIST -> Icons.AutoMirrored.Rounded.QueueMusic
    else -> BitChordIcons.MusicNote
}

/** "10 tracks" → "10 Tracks", "playlist" → "Playlist". */
private fun String.capitalizeWords(): String =
    split(' ').joinToString(" ") { word ->
        word.replaceFirstChar { it.titlecase(Locale.getDefault()) }
    }

/** Subtitle words that name what a page *is* rather than who made it. */
private val KIND_WORDS = setOf(
    "album", "single", "ep", "playlist", "artist", "podcast", "episode", "song", "video",
)

@Composable
private fun BrowseType.localizedLabel(): String? = when (this) {
        BrowseType.ALBUM -> stringResource(R.string.album)
        BrowseType.PLAYLIST -> stringResource(R.string.playlist)
        BrowseType.ARTIST -> stringResource(R.string.artist)
        BrowseType.OTHER -> null
    }

/**
 * How long the page plays for — "41 min", "1h 25m" — summed over the rows
 * on it, or null when none of them carry a duration. A playlist still filling
 * in counts up with it, so the figure is never ahead of the list it sits over.
 */
@Composable
private fun List<Song>.playtime(): String? {
    val minutes = remember(this) { sumOf { it.durationMillis() } / 60_000 }
    return when {
        minutes <= 0 -> null
        minutes < 60 -> stringResource(R.string.minutes_short, minutes.toInt())
        else -> stringResource(R.string.hours_minutes_short, (minutes / 60).toInt(), (minutes % 60).toInt())
    }
}

/**
 * Builds a deduplicated catalogue of local album and track titles for a Local Artist or
 * Local Album Artist page so [AppleArtistArtRepository] can confirm an artist match safely.
 */
internal fun primaryArtistForArtworkLookup(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val stripped = trimmed
        .split(ARTIST_CREDIT_SPLIT_REGEX, limit = 2)
        .first()
        .trim()
        .trimEnd(',', ';', '/', '&', '-')
        .trim()
    val norm = stripped.lowercase(java.util.Locale.ROOT)
    return if (norm in GENERIC_ARTIST_NAMES) "" else stripped
}

private fun resolveLocalAlbumCanvasCredit(songs: List<Song>): String {
    if (LocalGroups.resolvedAlbumCredit(songs) == LocalGroups.VARIOUS_ARTISTS) {
        return LocalGroups.VARIOUS_ARTISTS
    }
    val albumArtist = songs
        .mapNotNull { it.localAlbumArtist?.let(::primaryArtistForArtworkLookup)?.takeIf(String::isNotEmpty) }
        .groupingBy { it }
        .eachCount()
        .maxByOrNull { it.value }
        ?.key
    if (!albumArtist.isNullOrBlank()) return albumArtist
    return songs
        .mapNotNull { primaryArtistForArtworkLookup(it.artist).takeIf(String::isNotEmpty) }
        .groupingBy { it }
        .eachCount()
        .maxByOrNull { it.value }
        ?.key
        .orEmpty()
}

private val ARTIST_CREDIT_SPLIT_REGEX = Regex(
    """(?i)(?:\s*;\s*|\s+/\s+|\s+\bfeat\.?\b|\s+\bft\.?\b|\s+\bfeaturing\b)""",
)
private val TRACK_NUMBER_PREFIX_REGEX = Regex("""^\d{1,3}\s*(?:[-._)]\s+)""")
private val GENERIC_ARTIST_NAMES = setOf(
    "unknown",
    "unknown artist",
    "various",
    "various artists",
    "va",
    "v.a.",
    "v.a",
    "<unknown>",
)

internal fun localArtistAppleCatalogue(
    songs: List<Song>,
    albums: List<com.argon.luvionxt.data.LocalGroup>,
): List<String> = buildList {
    val seen = LinkedHashSet<String>()
    fun addTitle(raw: String?) {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (seen.add(trimmed.lowercase(java.util.Locale.ROOT))) add(trimmed)
        val stripped = trimmed.replace(TRACK_NUMBER_PREFIX_REGEX, "").trim()
        if (stripped.isNotEmpty() && seen.add(stripped.lowercase(java.util.Locale.ROOT))) add(stripped)
    }
    albums.forEach { addTitle(it.title) }
    songs.forEach {
        addTitle(it.albumName)
        addTitle(it.title)
    }
}
