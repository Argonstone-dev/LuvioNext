package com.argon.luvionxt.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.luminance
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.argon.luvionxt.data.LocalLibraryIndex
import com.argon.luvionxt.ui.components.GLASS_EDGE_COLOR
import com.argon.luvionxt.ui.components.GLASS_EDGE_WIDTH
import com.argon.luvionxt.ui.components.LocalLiquidGlassEnabled
import com.argon.luvionxt.ui.components.glassIndicatorColor
import com.argon.luvionxt.ui.components.isGlassSupported
import com.argon.luvionxt.ui.components.liquidGlassRim
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import com.argon.luvionxt.data.LocalArtwork
import com.argon.luvionxt.ui.graphics.rememberCompactArtworkRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext
import com.argon.luvionxt.R
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.argon.luvionxt.data.LocalAlphabet
import com.argon.luvionxt.data.LocalGroup
import com.argon.luvionxt.data.LocalGroups
import com.argon.luvionxt.data.LocalStorageVolumes
import com.argon.luvionxt.data.OfflinePlaylists
import com.argon.luvionxt.data.model.BrowseType
import com.argon.luvionxt.data.model.CARD_ART_PX
import com.argon.luvionxt.data.model.ROW_ART_PX
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.model.artworkAt
import com.argon.luvionxt.data.model.playingRowMatcher
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.data.settings.LibraryViewType
import com.argon.luvionxt.data.settings.LocalMusicSort
import com.argon.luvionxt.download.DownloadState
import com.argon.luvionxt.download.DownloadedCollection
import com.argon.luvionxt.download.Downloads
import com.argon.luvionxt.ui.components.CoverPlaceholder
import com.argon.luvionxt.ui.components.ExplicitSongTitle
import com.argon.luvionxt.ui.components.GLASS_EDGE_WIDTH
import com.argon.luvionxt.ui.components.LIBRARY_GRID_SPACING
import com.argon.luvionxt.ui.components.MessageState
import com.argon.luvionxt.ui.components.PAGE_GUTTER
import com.argon.luvionxt.ui.components.ROW_DIVIDER_INSET
import com.argon.luvionxt.ui.components.SearchPlayingBars
import com.argon.luvionxt.ui.components.SongRow
import com.argon.luvionxt.ui.components.lightweightLiquidGlass
import com.argon.luvionxt.ui.components.liquidGlassRim
import com.argon.luvionxt.ui.components.longPressMenuClickable
import com.argon.luvionxt.ui.components.menuAnchor
import com.argon.luvionxt.ui.components.rememberRemoteArtworkUrl
import com.argon.luvionxt.ui.components.thumbnailBorder
import com.argon.luvionxt.ui.icons.BitChordIcons
import com.argon.luvionxt.ui.theme.ArtworkPalette

/**
 * What a device folder — Downloads, Local Music, the song cache, a file
 * server — adds to the release page it is drawn on. See `folder` on
 * [DetailScreen].
 *
 * A folder *is* a release page now: a cover (the placeholder, since a folder
 * has none), its name, Play and Shuffle, then its tracks — the same page an
 * album or playlist off YouTube gets, so the two can't drift apart. What a
 * folder has that an album hasn't is a choice of how to look at its tracks,
 * Songs, Artists or Albums, on a segmented control under the header. An album
 * or artist tapped there opens as a release page of its own (see
 * [LocalGroups]), which is what makes a Local Music album look like the album
 * it is.
 */
class LocalFolder(
    /**
     * Held by the caller beside the page's scroll position, not remembered by
     * the page: an album opened from the folder replaces the folder's page
     * until Back, and the tab it was opened from has to still be showing then.
     */
    val state: LocalFolderState,
    /** The running order, from the top bar's sort menu. */
    val sort: LocalMusicSort,
    val viewType: LibraryViewType,
    /** Downloads only: the releases those files were asked for as — see [LocalGroups.albumsOf]. */
    val collections: List<DownloadedCollection> = emptyList(),
    /**
     * Downloads only: holding a song or an album selects it, for [onDelete] and
     * [onUpload] to act on, and the row's ⋮ carries the actions sheet instead.
     */
    val selectable: Boolean = false,
    val onOpenGroup: (LocalGroup) -> Unit,
    /** Opens a Walkman Hub category (`local:cat:<TAB>`) from the Local Music Hub (`local:all`). */
    val onOpenCategory: ((LocalFolderTab, String) -> Unit)? = null,
    /** An album or artist held — its menu, with the rows it covers in hand. */
    val onGroupLongPress: (LocalGroup) -> Unit,
    val onDelete: ((List<Song>) -> Unit)? = null,
    /** Copies the selection to WebDAV; null (no server configured) hides the action. */
    val onUpload: ((List<Song>) -> Unit)? = null,
    /**
     * Cached songs only: saves tracks to Downloads straight from the song
     * cache. Set, it puts a download button on every row, Download all in the
     * header, and Download on the selection.
     */
    val onDownload: ((List<Song>) -> Unit)? = null,
    /** Cached songs only: takes the selection out of the song cache. */
    val onRemoveFromCache: ((List<Song>) -> Unit)? = null,
    /** Which ways of looking at the tracks this folder offers, in order. */
    val tabs: List<LocalFolderTab> = LocalFolderTab.BASIC,
    /**
     * Local Music only: the offline player's own playlists, Liked first, as
     * the Playlists tab lists them — see [com.argon.luvionxt.data.OfflinePlaylists].
     */
    val playlists: List<LocalGroup> = emptyList(),
    /** Puts "New playlist" at the head of the Playlists tab. */
    val onCreatePlaylist: (() -> Unit)? = null,
    /** Puts "Import playlist" (.m3u/.m3u8/.pls/.xspf/.wpl/.cue) beneath "New playlist". */
    val onImportPlaylist: (() -> Unit)? = null,
    val onRefreshIndex: (() -> Unit)? = null,
    val isNotConfigured: Boolean = false,
    val onSearchAllFolders: (() -> Unit)? = null,
    val onSearchSpecificFolders: (() -> Unit)? = null,
    val onCancelScan: (() -> Unit)? = null,
    val onManageFolders: (() -> Unit)? = null,
    val onPlayNext: ((List<Song>) -> Unit)? = null,
    val onAddToQueue: ((List<Song>) -> Unit)? = null,
    val onAddToPlaylist: ((List<Song>) -> Unit)? = null,
    val onFavoriteSelected: ((List<Song>) -> Unit)? = null,
    val onShuffleSelected: ((List<Song>) -> Unit)? = null,
    val onShareSelected: ((List<Song>) -> Unit)? = null,
    val onRemoveFromLibrary: ((List<Song>) -> Unit)? = null,
    val onDeleteFromDevice: ((List<Song>) -> Unit)? = null,
)

enum class LocalFolderTab {
    SONGS,
    HI_RES,
    ALBUMS,
    ARTISTS,
    ALBUM_ARTISTS,
    GENRES,
    YEARS,
    RECENTLY_ADDED,
    RECENTLY_PLAYED,
    MOST_PLAYED,

    /** Playlists made on this device, of files on this device. */
    PLAYLISTS,

    /** The device's own directories, as a file manager shows them. */
    FOLDERS,
    ;

    val isTrackList: Boolean
        get() = this == SONGS || this == HI_RES || this == RECENTLY_ADDED ||
            this == RECENTLY_PLAYED || this == MOST_PLAYED

    val sortOptions: List<LocalMusicSort>
        get() = when (this) {
            SONGS, HI_RES -> listOf(
                LocalMusicSort.TITLE_ASC,
                LocalMusicSort.TITLE_DESC,
                LocalMusicSort.ARTIST_ASC,
                LocalMusicSort.ARTIST_DESC,
                LocalMusicSort.ALBUM_ASC,
                LocalMusicSort.ALBUM_DESC,
                LocalMusicSort.GENRE_ASC,
                LocalMusicSort.GENRE_DESC,
                LocalMusicSort.YEAR_DESC,
                LocalMusicSort.YEAR_ASC,
                LocalMusicSort.DATE_ADDED,
                LocalMusicSort.DATE_ADDED_OLDEST,
                LocalMusicSort.DATE_MODIFIED,
                LocalMusicSort.DATE_MODIFIED_OLDEST,
                LocalMusicSort.DURATION_DESC,
                LocalMusicSort.DURATION_ASC,
                LocalMusicSort.FILENAME_ASC,
                LocalMusicSort.FILENAME_DESC,
                LocalMusicSort.SAMPLE_RATE_DESC,
                LocalMusicSort.SAMPLE_RATE_ASC,
                LocalMusicSort.TRACK_NUMBER_ASC,
                LocalMusicSort.TRACK_NUMBER_DESC,
            )
            ALBUMS -> listOf(
                LocalMusicSort.TITLE_ASC,
                LocalMusicSort.TITLE_DESC,
                LocalMusicSort.ARTIST_ASC,
                LocalMusicSort.ARTIST_DESC,
                LocalMusicSort.YEAR_DESC,
                LocalMusicSort.YEAR_ASC,
                LocalMusicSort.DATE_ADDED,
                LocalMusicSort.DATE_ADDED_OLDEST,
                LocalMusicSort.TRACK_COUNT_DESC,
                LocalMusicSort.TRACK_COUNT_ASC,
            )
            ARTISTS, ALBUM_ARTISTS, GENRES, FOLDERS -> listOf(
                LocalMusicSort.TITLE_ASC,
                LocalMusicSort.TITLE_DESC,
                LocalMusicSort.DATE_ADDED,
                LocalMusicSort.DATE_ADDED_OLDEST,
                LocalMusicSort.TRACK_COUNT_DESC,
                LocalMusicSort.TRACK_COUNT_ASC,
            )
            YEARS -> listOf(
                LocalMusicSort.YEAR_DESC,
                LocalMusicSort.YEAR_ASC,
                LocalMusicSort.DATE_ADDED,
                LocalMusicSort.DATE_ADDED_OLDEST,
                LocalMusicSort.TRACK_COUNT_DESC,
                LocalMusicSort.TRACK_COUNT_ASC,
            )
            PLAYLISTS -> listOf(
                LocalMusicSort.TITLE_ASC,
                LocalMusicSort.TITLE_DESC,
                LocalMusicSort.DATE_ADDED,
                LocalMusicSort.DATE_ADDED_OLDEST,
                LocalMusicSort.TRACK_COUNT_DESC,
                LocalMusicSort.TRACK_COUNT_ASC,
            )
            RECENTLY_ADDED -> listOf(
                LocalMusicSort.DATE_ADDED,
                LocalMusicSort.DATE_ADDED_OLDEST,
                LocalMusicSort.TITLE_ASC,
                LocalMusicSort.TITLE_DESC,
            )
            RECENTLY_PLAYED, MOST_PLAYED -> emptyList()
        }

    fun categoryBrowseId(): String = "$CATEGORY_PREFIX$name"

    companion object {
        const val CATEGORY_PREFIX = "local:cat:"

        fun fromCategoryBrowseId(browseId: String?): LocalFolderTab? {
            if (browseId == null || !browseId.startsWith(CATEGORY_PREFIX)) return null
            val raw = browseId.removePrefix(CATEGORY_PREFIX)
            return entries.firstOrNull { it.name == raw }
        }

        /** Every folder's: the three readings any set of tracks has. */
        val BASIC = listOf(SONGS, ARTISTS, ALBUMS)

        /** Local Music's: the whole device, so its playlists and directories too. */
        val DEVICE = listOf(
            SONGS, HI_RES, ALBUMS, ARTISTS, ALBUM_ARTISTS,
            GENRES, YEARS, FOLDERS, PLAYLISTS,
            RECENTLY_ADDED, RECENTLY_PLAYED, MOST_PLAYED,
        )
    }
}

/**
 * A folder's own state while its page is on the stack: the tab showing, and
 * the Downloads multi-selection.
 *
 * Albums are selected by key as well as by their tracks: different albums can
 * share tracks, so inferring an album's selection from track ids made one held
 * playlist appear to select unrelated albums.
 */
@Stable
class LocalFolderState {
    var tab by mutableStateOf(LocalFolderTab.SONGS)
    var hiResOnly by mutableStateOf(false)
    var groupSorts by mutableStateOf<Map<LocalFolderTab, LocalMusicSort>>(emptyMap())
    var savedScrollByTab by mutableStateOf<Map<LocalFolderTab, Pair<Int, Int>>>(emptyMap())

    /** Whether the position kept from the last run has been tried: once per run, not on every return to the page. */
    var diskScrollApplied = false
    var viewTypes by mutableStateOf<Map<LocalFolderTab, LibraryViewType>>(emptyMap())

    /** One persisted choice per view; only the historical Songs sort uses the old setting. */
    fun sortFor(view: LocalFolderTab, legacySongsSort: LocalMusicSort = LocalMusicSort.TITLE_ASC): LocalMusicSort =
        groupSorts[view] ?: when (view) {
            LocalFolderTab.RECENTLY_ADDED -> LocalMusicSort.DATE_ADDED
            LocalFolderTab.YEARS -> LocalMusicSort.YEAR_DESC
            LocalFolderTab.SONGS -> legacySongsSort
            else -> LocalMusicSort.TITLE_ASC
        }

    var selectedIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var selectedGroups by mutableStateOf<Set<String>>(emptySet())
        private set
    val selecting: Boolean get() = selectedIds.isNotEmpty()

    fun select(song: Song) {
        selectedIds = selectedIds + song.videoId
    }

    fun toggle(song: Song) {
        selectedIds = if (song.videoId in selectedIds) selectedIds - song.videoId else selectedIds + song.videoId
    }

    fun select(group: LocalGroup) {
        selectedGroups = selectedGroups + group.browseId
        selectedIds = selectedIds + group.songs.map { it.videoId }
    }

    fun toggle(group: LocalGroup) {
        if (group.browseId in selectedGroups) {
            selectedGroups = selectedGroups - group.browseId
            selectedIds = selectedIds - group.songs.mapTo(HashSet()) { it.videoId }
        } else {
            select(group)
        }
    }

    fun selectAll(songs: List<Song>) {
        selectedIds = songs.mapTo(linkedSetOf()) { it.videoId }
    }

    /** Selects what was not selected and the other way round; nothing left selected ends selecting. */
    fun invert(songs: List<Song>) {
        selectedIds = songs.mapTo(linkedSetOf()) { it.videoId } - selectedIds
        selectedGroups = emptySet()
    }

    fun clear() {
        selectedIds = emptySet()
        selectedGroups = emptySet()
    }
}

/** Retain the visible result while preparing the newest pending index snapshot. */
@Composable
internal fun <Input, Row> rememberPreparedLocalRows(
    viewKey: Any,
    input: Input,
    initialRows: List<Row>?,
    prepare: (Input) -> List<Row>,
): List<Row>? {
    val latestInput by rememberUpdatedState(input)
    val latestPrepare by rememberUpdatedState(prepare)
    // Keep the currently rendered rows while a new sort or refreshed index is
    // prepared. Resetting this state with [viewKey] made large libraries flash
    // empty and made a sort tap look as if it had done nothing.
    var rows by remember { mutableStateOf(initialRows) }
    LaunchedEffect(viewKey) {
        if (initialRows != null) rows = initialRows
        snapshotFlow { latestInput }.conflate().collect { pending ->
            val prepareRows = latestPrepare
            rows = withContext(Dispatchers.Default) { prepareRows(pending) }
        }
    }
    // A newly selected order already in the in-memory cache must be visible
    // in this composition, rather than one frame after the effect starts.
    return initialRows ?: rows
}

/**
 * The Artists or Albums tab's entries, narrowed by [query]; empty on Songs,
 * which lists the page's own filtered tracks.
 *
 * Grouped off [songs] as listed rather than as sorted, so a grouping comes out
 * in the same order its page reads it back in (see [LocalGroups.songsOf]).
 */
/**
 * Computes Local Music tab groupings off the Main thread (`Dispatchers.Default`)
 * with an in-memory cache per `(songs, tab)` and background pre-warming of
 * Albums/Artists/Folders so switching tabs on 5,000+ tracks is instant (< 16 ms)
 * and never triggers an Android ANR.
 */
@Composable
fun rememberLocalFolderGroups(
    browseId: String,
    folder: LocalFolder,
    tab: LocalFolderTab,
    songs: List<Song>,
    query: String,
    scanActive: Boolean,
): Pair<List<LocalGroup>, Boolean> {
    val singlesTitle = if (LocalGroups.isArtist(browseId)) stringResource(R.string.local_singles_other) else null
    val hiResTag = if (folder.state.hiResOnly) "1" else "0"
    val locale = LocalConfiguration.current.locales[0]
    val context = LocalContext.current
    val externalFallback = stringResource(R.string.local_storage_external)
    val unknownGenreLabel = stringResource(R.string.local_unknown_genre)
    val unknownYearLabel = stringResource(R.string.local_unknown_year)
    val volumeLabels by produceState(
        initialValue = LocalStorageVolumes.peekExternalDisplayLabels(),
        key1 = context,
        key2 = locale,
    ) {
        value = withContext(Dispatchers.IO) { LocalStorageVolumes.externalDisplayLabels(context) }
        LocalStorageVolumes.volumeChanges(context).collect {
            value = withContext(Dispatchers.IO) { LocalStorageVolumes.externalDisplayLabels(context) }
        }
    }
    val groupRoot = if (LocalFolderTab.fromCategoryBrowseId(browseId) != null) {
        "local:all"
    } else {
        LocalGroups.folderOf(browseId) ?: browseId
    }
    fun cacheKey(
        targetTab: LocalFolderTab,
        source: Triple<List<Song>, List<DownloadedCollection>, List<LocalGroup>>,
    ): String =
        "$groupRoot|${targetTab.name}|$hiResTag|${System.identityHashCode(source.second)}|${System.identityHashCode(source.third)}|${singlesTitle.orEmpty()}|${locale.toLanguageTag()}|${volumeLabels.hashCode()}"

    val hiResOnly = folder.state.hiResOnly
    val input = Triple(songs, folder.collections, folder.playlists)
    fun computeRaw(targetTab: LocalFolderTab, source: Triple<List<Song>, List<DownloadedCollection>, List<LocalGroup>>): List<LocalGroup> {
        val (tracks, collections, playlists) = source
        return when (targetTab) {
            LocalFolderTab.SONGS, LocalFolderTab.HI_RES, LocalFolderTab.RECENTLY_ADDED,
            LocalFolderTab.RECENTLY_PLAYED, LocalFolderTab.MOST_PLAYED -> emptyList()
            LocalFolderTab.ALBUM_ARTISTS -> LocalGroups.artistsOf(groupRoot, tracks, albumArtists = true)
            LocalFolderTab.ARTISTS -> LocalGroups.artistsOf(groupRoot, tracks)
            LocalFolderTab.GENRES -> LocalGroups.genresOf(groupRoot, tracks, unknownGenreLabel)
            LocalFolderTab.YEARS -> LocalGroups.yearsOf(groupRoot, tracks, unknownYearLabel)
            LocalFolderTab.ALBUMS -> LocalGroups.albumsOf(
                groupRoot,
                tracks,
                collections,
                singlesTitle,
            )
            LocalFolderTab.PLAYLISTS -> {
                val base = if (hiResOnly) {
                    playlists.mapNotNull { g ->
                        val hiResSongs = g.songs.filter { it.sourceHiRes }
                        if (hiResSongs.isEmpty()) null else g.copy(songs = hiResSongs)
                    }
                } else {
                    playlists
                }
                base.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
            }
            LocalFolderTab.FOLDERS -> LocalGroups.folderRootsOf(groupRoot, tracks, volumeLabels, externalFallback)
        }
    }

    fun sortFor(t: LocalFolderTab): LocalMusicSort = folder.state.sortFor(t, folder.sort)
    fun alphabetFor(t: LocalFolderTab): LocalAlphabet = LocalAlphabet(
        locale,
        ignoreThe = t == LocalFolderTab.ALBUMS || t == LocalFolderTab.ARTISTS || t == LocalFolderTab.ALBUM_ARTISTS,
    )

    fun sortedFor(
        t: LocalFolderTab,
        source: Triple<List<Song>, List<DownloadedCollection>, List<LocalGroup>>,
        sort: LocalMusicSort,
    ): List<LocalGroup> =
        LocalGroups.getOrComputeSortedTabGroups(source.first, cacheKey(t, source), sort, alphabetFor(t)) { computeRaw(t, source) }

    // Pre-warm only the two heaviest primary tabs (Albums & Artists) after navigation settles
    // so entering Local Music never fights page-transition animations or Coil decoders.
    val sortsKey = folder.state.groupSorts
    LaunchedEffect(browseId, input, singlesTitle, hiResTag, sortsKey, scanActive) {
        // Skip eager background prewarming on huge (>10k track) libraries to avoid
        // multiplying peak RAM; tabs compute on demand when opened.
        if (scanActive || songs.isEmpty() || songs.size > 10_000) return@LaunchedEffect
        kotlinx.coroutines.delay(400L)
        withContext(Dispatchers.Default) {
            for (t in folder.tabs) {
                if (t == LocalFolderTab.ALBUMS || t == LocalFolderTab.ARTISTS) {
                    sortedFor(t, input, sortsKey[t] ?: LocalMusicSort.TITLE_ASC)
                }
            }
        }
    }

    if (tab.isTrackList) return emptyList<LocalGroup>() to false

    val cachedForTab = LocalGroups.peekCachedSortedTabGroups(songs, cacheKey(tab, input), sortFor(tab))
        ?: if ((!scanActive && songs.size <= 600) ||
                LocalGroups.peekCachedTabGroups(songs, cacheKey(tab, input)) != null) {
            // Changing the sort of a visible view only reorders its existing
            // groups; it does not regroup or rescan the library.
            sortedFor(tab, input, sortFor(tab))
        } else null

    val syncFiltered = remember(cachedForTab, query, tab) {
        when {
            tab == LocalFolderTab.FOLDERS && query.isNotBlank() -> null
            cachedForTab == null -> null
            query.isBlank() -> cachedForTab
            cachedForTab.size <= 400 -> {
                val term = com.argon.luvionxt.data.SearchTerm(query)
                cachedForTab.filter { term.matches(it.title) || term.matches(it.subtitle) }
            }
            else -> null
        }
    }

    val sort = sortFor(tab)
    val prepared = rememberPreparedLocalRows(
        viewKey = listOf(browseId, tab, query, hiResTag, sort, locale, singlesTitle),
        input = input,
        initialRows = syncFiltered,
    ) { pending ->
        if (tab == LocalFolderTab.FOLDERS && query.isNotBlank()) {
            // Search across ALL nested folders so typing a subfolder name always finds it.
            val term = com.argon.luvionxt.data.SearchTerm(query)
            LocalGroups.foldersOf(groupRoot, pending.first, volumeLabels, externalFallback)
                .filter { term.matches(it.title) || term.matches(it.subtitle) }
        } else {
            val base = sortedFor(tab, pending, sort)
            if (query.isBlank()) base else {
                val term = com.argon.luvionxt.data.SearchTerm(query)
                base.filter { term.matches(it.title) || term.matches(it.subtitle) }
            }
        }
    }
    val result = if (songs.isEmpty() && tab != LocalFolderTab.PLAYLISTS) syncFiltered.orEmpty() else prepared
    return result.orEmpty() to (result == null)
}

/**
 * The folder's part of the release page's list, from the tab control down.
 *
 * [songs] is what the Songs tab lists and a tap there plays: the page's own
 * running order, already narrowed by the filter box. A grid is laid out as rows
 * of cards inside the page's one list, so the header scrolls away with it the
 * way it does on every other release page.
 */
internal fun LazyListScope.localFolderItems(
    folder: LocalFolder,
    state: LocalFolderState,
    songs: List<Song>,
    groups: List<LocalGroup>,
    query: String,
    /**
     * Whether the page's search is open. What the list shows around its rows is
     * decided by this and not by the text: a note or a row that left on the first
     * letter shifted everything under it as the text was typed.
     */
    searching: Boolean = false,
    columns: Int,
    indexGutter: Dp,
    scanProgress: LocalLibraryIndex.ScanProgress,
    palette: ArtworkPalette,
    currentSong: Song?,
    isPlaying: Boolean,
    songKeys: List<String> = emptyList(),
    isCurrentSong: ((Song) -> Boolean)? = null,
    groupsLoading: Boolean = false,
    tabsPinned: Boolean = false,
    compactTabs: Boolean = false,
    tabsScrollState: ScrollState? = null,
    onTabReselected: (LocalFolderTab) -> Unit = {},
    onTabSelected: (LocalFolderTab) -> Unit = { state.tab = it },
    itemTransitionModifier: Modifier = Modifier,
    onSongClick: (List<Song>, Int) -> Unit,
    onSongLongPress: (Song) -> Unit,
    onSongSwipe: (Song) -> Unit,
) {
    // First-time opt-in view: shown when Local Music has not been configured yet
    // and no scan is running. Never auto-scans on first visit.
    if (folder.isNotConfigured && !scanProgress.isActive && songs.isEmpty() && query.isBlank()) {
        item(key = "local-setup-optin") {
            LocalMusicSetupView(
                palette = palette,
                onSearchAll = folder.onSearchAllFolders,
                onSearchSpecific = folder.onSearchSpecificFolders,
            )
        }
        return
    }

    val tabs = folder.tabs
    val tabNoteRes = when (state.tab) {
        LocalFolderTab.RECENTLY_ADDED -> R.string.local_recently_added_note
        LocalFolderTab.RECENTLY_PLAYED -> R.string.local_recently_played_note
        LocalFolderTab.MOST_PLAYED -> R.string.local_most_played_note
        else -> null
    }
    if (tabs.size > 1) item(key = "folder-tabs") {
        // The note is part of this row, not a row of its own: the A-Z rail and
        // the tab jumps count the rows above the list, and one more would shift them.
        val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
        val useGlass = LocalLiquidGlassEnabled.current && isGlassSupported() && !reduceDynamicBlur
        val isLight = MaterialTheme.colorScheme.surface.luminance() > 0.5f
        val glassRim = if (useGlass) Modifier.liquidGlassRim(CircleShape) else Modifier
        val restingGlassModifier = remember(useGlass, isLight, glassRim) {
            if (useGlass) {
                val trackBg = if (isLight) {
                    Color(0xFF767680).copy(alpha = 0.14f)
                } else {
                    Color(0xFF141414).copy(alpha = 0.58f)
                }
                Modifier
                    .clip(CircleShape)
                    .background(trackBg, CircleShape)
                    .then(glassRim)
                    .border(GLASS_EDGE_WIDTH, GLASS_EDGE_COLOR, CircleShape)
            } else {
                Modifier
            }
        }
        val restingPillColor = when {
            !useGlass -> null
            isLight -> Color.White
            else -> glassIndicatorColor()
        }
        Column {
            SegmentedControl(
                options = tabs.map { it.label() },
                selectedIndex = tabs.indexOf(state.tab).coerceAtLeast(0),
                onSelect = { onTabSelected(tabs[it]) },
                onReselect = { onTabReselected(tabs[it]) },
                scrollState = tabsScrollState ?: rememberScrollState(),
                pillColor = restingPillColor,
                trackModifier = restingGlassModifier,
                modifier = Modifier
                    .padding(horizontal = PAGE_GUTTER, vertical = if (compactTabs) 4.dp else 8.dp),
            )
            if (tabNoteRes != null && !searching && songs.isNotEmpty()) {
                Text(
                    text = stringResource(tabNoteRes, com.argon.luvionxt.data.RECENT_LIMIT),
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.onBackgroundVariant,
                    modifier = Modifier.padding(start = PAGE_GUTTER, end = PAGE_GUTTER, top = 2.dp, bottom = 10.dp),
                )
            }
        }
    } else if (tabNoteRes != null && !searching && songs.isNotEmpty()) {
        item(key = "folder-tab-note") {
            Text(
                text = stringResource(tabNoteRes, com.argon.luvionxt.data.RECENT_LIMIT),
                style = MaterialTheme.typography.labelMedium,
                color = palette.onBackgroundVariant,
                modifier = Modifier.padding(start = PAGE_GUTTER, end = PAGE_GUTTER, bottom = 10.dp),
            )
        }
    }

    val showScanBanner = scanProgress.phase != LocalLibraryIndex.ScanPhase.IDLE ||
        scanProgress.revokedFolders.isNotEmpty()
    if (showScanBanner) {
        item(key = "local-scan-status") {
            LocalScanProgressBanner(
                progress = LocalLibraryIndex.progress.collectAsStateWithLifecycle().value,
                palette = palette,
                onRetry = folder.onRefreshIndex,
                onCancel = folder.onCancelScan,
                onManageFolders = folder.onManageFolders,
            )
        }
    }
    if (folder.onManageFolders != null) {
        item(key = "local-bg-status") {
            LocalBackgroundStatusLine(
                palette = palette,
                scanActive = scanProgress.isActive,
            )
        }
    }

    // Ahead of the list rather than in the top bar: making a playlist is the
    // one thing this tab is for before there is anything on it.
    if (state.tab == LocalFolderTab.PLAYLISTS && !searching) {
        folder.onCreatePlaylist?.let { create ->
            item(key = "folder-new-playlist") {
                NewPlaylistRow(palette, onClick = create)
                FolderDivider(palette)
            }
        }
        folder.onImportPlaylist?.let { importFile ->
            item(key = "folder-import-playlist") {
                ImportPlaylistRow(palette, onClick = importFile)
                FolderDivider(palette)
            }
        }
    }

    val grid = (state.viewTypes[state.tab] ?: folder.viewType) == LibraryViewType.GRID
    val empty = when {
        state.tab.isTrackList -> songs.isEmpty()
        else -> groups.isEmpty()
    }
    if (empty) {
        if (!scanProgress.isActive && !groupsLoading) {
            item(key = "folder-empty") {
                MessageState(
                    if (query.isNotBlank()) {
                        stringResource(R.string.nothing_matches, query)
                    } else if (state.tab == LocalFolderTab.HI_RES || state.hiResOnly) {
                        stringResource(R.string.no_hi_res_tracks)
                    } else if (state.tab == LocalFolderTab.ALBUMS) {
                        // A device library says what groups it into albums; the
                        // Downloads wording is about downloading, which a device is not.
                        stringResource(
                            if (folder.onRefreshIndex != null) R.string.no_local_albums_device else R.string.no_local_albums,
                        )
                    } else if (state.tab == LocalFolderTab.FOLDERS) {
                        stringResource(R.string.no_local_folders)
                    } else if (state.tab == LocalFolderTab.RECENTLY_PLAYED) {
                        stringResource(R.string.local_recently_played_empty)
                    } else if (state.tab == LocalFolderTab.MOST_PLAYED) {
                        stringResource(R.string.local_most_played_empty)
                    } else {
                        stringResource(
                            if (folder.onRefreshIndex != null) R.string.no_tracks_device else R.string.no_tracks_here,
                        )
                    },
                )
            }
        }
        return
    }

    // Downloads redefines the hold as "select", so the ⋮ has to carry the
    // actions sheet itself or the page loses it.
    val songClick: (Int) -> Unit = { index ->
        if (state.selecting) state.toggle(songs[index]) else onSongClick(songs, index)
    }
    val songHold: (Song) -> Unit = { song ->
        if (folder.selectable) state.select(song) else onSongLongPress(song)
    }
    val groupClick: (LocalGroup) -> Unit = { group ->
        if (state.selecting) state.toggle(group) else folder.onOpenGroup(group)
    }
    val groupHold: (LocalGroup) -> Unit = { group ->
        if (folder.selectable) state.select(group) else folder.onGroupLongPress(group)
    }

    val isCurrentRow = isCurrentSong ?: playingRowMatcher(songs, currentSong)
    when (state.tab) {
        LocalFolderTab.SONGS, LocalFolderTab.HI_RES, LocalFolderTab.RECENTLY_ADDED,
        LocalFolderTab.RECENTLY_PLAYED, LocalFolderTab.MOST_PLAYED -> if (grid) {
            val keys = if (songKeys.size == songs.size) songKeys else com.argon.luvionxt.ui.components.uniqueKeys(songs) { "local-song:${it.videoId}" }
            gridRowsIndexed(songs.size, columns, indexGutter, key = { keys[it] }) { index ->
                val song = songs[index]
                val isSelected = state.selecting && song.videoId in state.selectedIds
                SongGridCard(
                    song = song,
                    selected = isSelected,
                    selecting = state.selecting,
                    isCurrent = isCurrentRow(song),
                    isPlaying = isCurrentRow(song) && isPlaying,
                    palette = palette,
                    onClick = { songClick(index) },
                    onLongPress = { songHold(song) },
                    onMore = { onSongLongPress(song) },
                    modifier = itemTransitionModifier,
                )
            }
        } else {
            val keys = if (songKeys.size == songs.size) songKeys else com.argon.luvionxt.ui.components.uniqueKeys(songs) { "local-song:${it.videoId}" }
            items(songs.size, key = { keys[it] }, contentType = { "local-song" }) { index ->
                val song = songs[index]
                val isSelected = state.selecting && song.videoId in state.selectedIds
                Column(Modifier.fillMaxWidth().then(itemTransitionModifier).padding(end = indexGutter)) {
                    SongRow(
                        song = song,
                        selected = isSelected,
                        isCurrent = isCurrentRow(song),
                        isPlaying = isCurrentRow(song) && isPlaying,
                        searchPlayingStyle = true,
                        activeTint = palette.accent,
                        titleColor = palette.onBackground,
                        subtitleColor = palette.onBackgroundVariant,
                        rowBackground = Color.Transparent,
                        // Every row here is on the device already.
                        downloadedTint = null,
                        showDuration = false,
                        showHiRes = !state.selecting,
                        onClick = { songClick(index) },
                        onLongPress = { songHold(song) },
                        onMore = { onSongLongPress(song) },
                        onSwipeToQueue = if (state.selecting) null else ({ onSongSwipe(song) }),
                        trailing = folder.onDownload?.let { download ->
                            { RowDownloadButton(song, palette) { download(listOf(song)) } }
                        },
                    )
                    if (index < songs.lastIndex) FolderDivider(palette)
                }
            }
        }

        LocalFolderTab.ARTISTS, LocalFolderTab.ALBUM_ARTISTS -> if (grid) {
            gridRows(groups, columns, indexGutter, key = { it.browseId }) { group ->
                val isSelected = state.selecting && group.browseId in state.selectedGroups
                ArtistGridCard(
                    group = group,
                    palette = palette,
                    selected = isSelected,
                    selecting = state.selecting,
                    onClick = { groupClick(group) },
                    onLongPress = { groupHold(group) },
                    onMore = { folder.onGroupLongPress(group) },
                    modifier = itemTransitionModifier,
                )
            }
        } else {
            items(groups, key = { it.browseId }, contentType = { "local-artist" }) { group ->
                val isSelected = state.selecting && group.browseId in state.selectedGroups
                Column(Modifier.fillMaxWidth().then(itemTransitionModifier).padding(end = indexGutter)) {
                    ArtistRow(
                        group = group,
                        palette = palette,
                        selected = isSelected,
                        selecting = state.selecting,
                        onClick = { groupClick(group) },
                        onLongPress = { groupHold(group) },
                        onMore = { folder.onGroupLongPress(group) },
                    )
                    FolderDivider(palette)
                }
            }
        }

        LocalFolderTab.ALBUMS, LocalFolderTab.PLAYLISTS, LocalFolderTab.FOLDERS,
        LocalFolderTab.GENRES, LocalFolderTab.YEARS -> if (grid) {
            gridRows(groups, columns, indexGutter, key = { it.browseId }) { group ->
                val isSelected = state.selecting && group.browseId in state.selectedGroups
                AlbumGridCard(
                    group = group,
                    palette = palette,
                    selected = isSelected,
                    selecting = state.selecting,
                    onClick = groupClick,
                    onLongPress = { groupHold(group) },
                    onMore = { folder.onGroupLongPress(group) },
                    modifier = itemTransitionModifier,
                )
            }
        } else {
            items(groups, key = { it.browseId }, contentType = { "local-album" }) { group ->
                val isSelected = state.selecting && group.browseId in state.selectedGroups
                Column(Modifier.fillMaxWidth().then(itemTransitionModifier).padding(end = indexGutter)) {
                    AlbumRow(
                        group = group,
                        palette = palette,
                        selected = isSelected,
                        selecting = state.selecting,
                        onClick = groupClick,
                        onLongPress = { groupHold(group) },
                        onMore = { folder.onGroupLongPress(group) },
                    )
                    FolderDivider(palette)
                }
            }
        }
    }
}

@Composable
internal fun LocalFolderTab.label(): String = stringResource(
    when (this) {
        LocalFolderTab.SONGS -> R.string.songs
        LocalFolderTab.HI_RES -> R.string.local_tab_hi_res
        LocalFolderTab.ARTISTS -> R.string.artists
        LocalFolderTab.ALBUMS -> R.string.albums
        LocalFolderTab.PLAYLISTS -> R.string.playlists
        LocalFolderTab.FOLDERS -> R.string.folders
        LocalFolderTab.ALBUM_ARTISTS -> R.string.local_album_artists
        LocalFolderTab.GENRES -> R.string.local_tab_genres
        LocalFolderTab.YEARS -> R.string.local_tab_years
        LocalFolderTab.RECENTLY_ADDED -> R.string.local_recently_added
        LocalFolderTab.RECENTLY_PLAYED -> R.string.local_recently_played
        LocalFolderTab.MOST_PLAYED -> R.string.local_most_played
    },
)

/**
 * First-time opt-in view shown before Local Music has been scanned.
 * Features a centered search icon with "Search all folders" and "Search specific
 * folders" actions below it, adapting cleanly to Landscape DAPs and Car Head-Units.
 */
@Composable
internal fun LocalMusicSetupView(
    palette: ArtworkPalette,
    onSearchAll: (() -> Unit)?,
    onSearchSpecific: (() -> Unit)?,
) {
    val scheme = MaterialTheme.colorScheme
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER, vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        val compactLandscape = maxWidth >= 520.dp
        Column(
            modifier = Modifier
                .widthIn(max = if (compactLandscape) 520.dp else 360.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(
                modifier = Modifier
                    .size(if (compactLandscape) 64.dp else 80.dp)
                    .liquidGlassRim(CircleShape),
                shape = CircleShape,
                color = palette.onBackground.copy(alpha = 0.09f),
                border = androidx.compose.foundation.BorderStroke(1.dp, palette.onBackground.copy(alpha = 0.14f)),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = palette.onBackground,
                        modifier = Modifier.size(if (compactLandscape) 32.dp else 40.dp),
                    )
                }
            }

            Spacer(Modifier.height(if (compactLandscape) 12.dp else 18.dp))

            Text(
                text = stringResource(R.string.local_setup_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = palette.onBackground,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(6.dp))

            Text(
                text = stringResource(R.string.local_setup_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.onBackgroundVariant,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(if (compactLandscape) 16.dp else 24.dp))

            if (onSearchAll != null) {
                Button(
                    onClick = onSearchAll,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = scheme.primary,
                        contentColor = scheme.onPrimary,
                    ),
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp),
                ) {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = null,
                        tint = scheme.onPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.local_search_all_folders),
                        color = scheme.onPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (onSearchSpecific != null) {
                Spacer(Modifier.height(10.dp))
                androidx.compose.material3.OutlinedButton(
                    onClick = onSearchSpecific,
                    shape = CircleShape,
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = palette.onBackground.copy(alpha = 0.10f),
                        contentColor = palette.onBackground,
                    ),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        palette.onBackground.copy(alpha = 0.16f),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .liquidGlassRim(CircleShape),
                ) {
                    Icon(
                        Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = palette.onBackground,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.local_search_specific_folders),
                        color = palette.onBackground,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Prominent progress card shown at the top of Local Music while discovering or
 * indexing tracks (e.g. "Adding music 124 out of 2,480"), or when external
 * storage is temporarily unmounted / SAF permissions have expired.
 */
@Composable
internal fun LocalScanProgressBanner(
    progress: LocalLibraryIndex.ScanProgress,
    palette: ArtworkPalette,
    onRetry: (() -> Unit)?,
    onCancel: (() -> Unit)?,
    onManageFolders: (() -> Unit)?,
) {
    val cardShape = RoundedCornerShape(16.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER, vertical = 8.dp)
            .liquidGlassRim(cardShape),
        shape = cardShape,
        color = palette.onBackground.copy(alpha = 0.08f),
        contentColor = palette.onBackground,
        border = androidx.compose.foundation.BorderStroke(1.dp, palette.onBackground.copy(alpha = 0.14f)),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (progress.phase) {
                    LocalLibraryIndex.ScanPhase.DISCOVERING -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = palette.onBackground,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = if (progress.discovered > 0) {
                                stringResource(R.string.local_scan_discovering, progress.discovered)
                            } else {
                                stringResource(R.string.local_scan_running)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = palette.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    LocalLibraryIndex.ScanPhase.INDEXING -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = palette.onBackground,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = stringResource(
                                R.string.local_scan_adding_progress,
                                progress.processed.coerceAtLeast(1).coerceAtMost(progress.total.coerceAtLeast(1)),
                                progress.total.coerceAtLeast(1),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = palette.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    LocalLibraryIndex.ScanPhase.BUILDING_INDEX -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = palette.onBackground,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.local_scan_building_index),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = palette.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    LocalLibraryIndex.ScanPhase.UNAVAILABLE -> {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = com.argon.luvionxt.ui.theme.AccentRed,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.local_scan_unavailable),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = palette.onBackground,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (onRetry != null) {
                            TextButton(
                                onClick = onRetry,
                                colors = ButtonDefaults.textButtonColors(contentColor = palette.onBackground),
                            ) {
                                Text(stringResource(R.string.retry))
                            }
                        }
                    }
                    LocalLibraryIndex.ScanPhase.IDLE -> {
                        if (progress.revokedFolders.isNotEmpty()) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = com.argon.luvionxt.ui.theme.AccentRed,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.local_folder_permission_expired),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = palette.onBackground,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (onManageFolders != null) {
                                TextButton(
                                    onClick = onManageFolders,
                                    colors = ButtonDefaults.textButtonColors(contentColor = palette.onBackground),
                                ) {
                                    Text(stringResource(R.string.local_manage_folders))
                                }
                            }
                        }
                    }
                }

                if (progress.isActive && onCancel != null) {
                    TextButton(
                        onClick = onCancel,
                        colors = ButtonDefaults.textButtonColors(contentColor = palette.onBackgroundVariant),
                    ) {
                        Text(stringResource(R.string.local_scan_cancel))
                    }
                }
            }

            if (progress.phase == LocalLibraryIndex.ScanPhase.DISCOVERING ||
                progress.phase == LocalLibraryIndex.ScanPhase.BUILDING_INDEX
            ) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = palette.onBackground,
                    trackColor = palette.onBackground.copy(alpha = 0.18f),
                )
            } else if (progress.phase == LocalLibraryIndex.ScanPhase.INDEXING && progress.total > 0) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (progress.processed.toFloat() / progress.total.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = palette.onBackground,
                    trackColor = palette.onBackground.copy(alpha = 0.18f),
                )
            }
            val bigLibrary = progress.total > 1_000 || progress.discovered > 1_000
            if (bigLibrary && progress.isActive) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.local_scan_large_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.onBackgroundVariant,
                )
            }
        }
    }
}

@Composable
internal fun LocalBackgroundStatusLine(
    palette: ArtworkPalette,
    scanActive: Boolean,
) {
    val isClearing by LocalLibraryIndex.clearing.collectAsStateWithLifecycle()
    val artworkProgress by LocalLibraryIndex.artworkProgress.collectAsStateWithLifecycle()
    val text = when {
        isClearing -> stringResource(R.string.local_clearing_library)
        !scanActive && artworkProgress != null -> {
            val (done, total) = artworkProgress!!
            stringResource(R.string.local_caching_artwork, done, total)
        }
        else -> null
    } ?: return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(12.dp),
            strokeWidth = 1.5.dp,
            color = palette.onBackgroundVariant,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = palette.onBackgroundVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun NewPlaylistRow(palette: ArtworkPalette, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = PAGE_GUTTER, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(shape)
                .background(palette.accent.copy(alpha = 0.16f), shape)
                .liquidGlassRim(shape)
                .border(GLASS_EDGE_WIDTH, palette.accent.copy(alpha = 0.24f), shape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                BitChordIcons.Plus,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.width(16.dp))
        Text(
            text = stringResource(R.string.new_playlist),
            style = MaterialTheme.typography.titleMedium,
            color = palette.onBackground,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ImportPlaylistRow(palette: ArtworkPalette, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = PAGE_GUTTER, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(shape)
                .background(palette.accent.copy(alpha = 0.16f), shape)
                .liquidGlassRim(shape)
                .border(GLASS_EDGE_WIDTH, palette.accent.copy(alpha = 0.24f), shape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.FolderOpen,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.import_playlist),
                style = MaterialTheme.typography.titleMedium,
                color = palette.onBackground,
            )
            Text(
                text = stringResource(R.string.import_playlist_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = palette.onBackgroundVariant,
            )
        }
    }
}

/** Document picker launcher for importing `.m3u`/`.m3u8`/`.pls`/`.xspf`/`.wpl`/`.cue` files. */
@Composable
internal fun rememberLocalPlaylistImportLauncher(): () -> Unit {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val message = com.argon.luvionxt.data.PlaylistFileParser.importFromUri(context, uri)
            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
        }
    }
    return {
        runCatching { launcher.launch(arrayOf("*/*")) }.onFailure {
            android.widget.Toast.makeText(
                context,
                context.getString(R.string.import_playlist_failed),
                android.widget.Toast.LENGTH_SHORT,
            ).show()
        }
    }
}

/** SAF Save-document launcher for exporting a local playlist as UTF-8 `.m3u8`. */
@Composable
internal fun rememberLocalPlaylistExportLauncher(): (String, String, List<Song>) -> Unit {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var pendingBrowseId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var pendingName by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("Playlist") }
    var pendingFallbackSongs by remember { mutableStateOf<List<Song>>(emptyList()) }
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.CreateDocument("audio/x-mpegurl"),
    ) { uri ->
        val browseId = pendingBrowseId
        val name = pendingName
        val fallbackSongs = pendingFallbackSongs
        pendingBrowseId = null
        pendingFallbackSongs = emptyList()
        if (uri == null) return@rememberLauncherForActivityResult
        // Re-resolve live playlist tracks from OfflinePlaylists so Activity recreation during SAF dialog still exports.
        val songs = browseId?.let { OfflinePlaylists.get(it)?.songs }?.takeIf { it.isNotEmpty() } ?: fallbackSongs
        if (songs.isEmpty()) {
            android.widget.Toast.makeText(
                context,
                context.getString(R.string.export_playlist_failed),
                android.widget.Toast.LENGTH_SHORT,
            ).show()
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val ok = com.argon.luvionxt.data.PlaylistFileParser.exportToUri(context, uri, songs)
            val msg = if (ok) {
                context.getString(R.string.export_playlist_success, name)
            } else {
                context.getString(R.string.export_playlist_failed)
            }
            android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()
        }
    }
    return { browseId, title, songs ->
        if (songs.isNotEmpty()) {
            val safeName = title.trim().ifEmpty { "Playlist" }.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            pendingBrowseId = browseId
            pendingName = title.trim().ifEmpty { "Playlist" }
            pendingFallbackSongs = songs
            runCatching { launcher.launch("$safeName.m3u8") }.onFailure {
                pendingBrowseId = null
                pendingFallbackSongs = emptyList()
                android.widget.Toast.makeText(
                    context,
                    context.getString(R.string.export_playlist_failed),
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }
}

/**
 * [items] as rows of [columns] cards, each row one item of the page's list.
 * A short last row keeps its cards the width of the rest rather than
 * stretching them across the gap.
 */
private fun LazyListScope.gridRowsIndexed(
    count: Int,
    columns: Int,
    indexGutter: Dp,
    key: (Int) -> Any,
    card: @Composable (Int) -> Unit,
) {
    if (count <= 0) return
    val cols = columns.coerceAtLeast(1)
    val rowCount = (count + cols - 1) / cols
    items(rowCount, key = { row -> "grid-${key(row * cols)}" }, contentType = { "local-grid" }) { row ->
        val start = row * cols
        val end = minOf(start + cols, count)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = PAGE_GUTTER, end = PAGE_GUTTER + indexGutter, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(LIBRARY_GRID_SPACING),
        ) {
            for (idx in start until end) {
                androidx.compose.runtime.key(key(idx)) {
                    Box(Modifier.weight(1f)) { card(idx) }
                }
            }
            repeat(cols - (end - start)) {
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

private fun <T> LazyListScope.gridRows(
    items: List<T>,
    columns: Int,
    indexGutter: Dp,
    key: (T) -> Any,
    card: @Composable (T) -> Unit,
) {
    val rows = items.chunked(columns.coerceAtLeast(1))
    items(rows.size, key = { "grid-${key(rows[it].first())}" }, contentType = { "local-grid" }) { row ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = PAGE_GUTTER, end = PAGE_GUTTER + indexGutter, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(LIBRARY_GRID_SPACING),
        ) {
            rows[row].forEach { entry ->
                androidx.compose.runtime.key(key(entry)) {
                    Box(Modifier.weight(1f)) { card(entry) }
                }
            }
            repeat(columns - rows[row].size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun FolderDivider(palette: ArtworkPalette) {
    HorizontalDivider(
        modifier = Modifier.padding(start = ROW_DIVIDER_INSET),
        thickness = 0.5.dp,
        color = palette.divider,
    )
}

/** Tinted behind a card that is part of the Downloads selection. */
@Composable
private fun selectionFill(selected: Boolean): Color =
    if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent

private val CARD_SHAPE = RoundedCornerShape(12.dp)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongGridCard(
    song: Song,
    selected: Boolean,
    selecting: Boolean,
    isCurrent: Boolean,
    isPlaying: Boolean,
    palette: ArtworkPalette,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(CARD_SHAPE)
            .background(selectionFill(selected))
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .padding(4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(CARD_SHAPE)
                .thumbnailBorder(CARD_SHAPE),
            contentAlignment = Alignment.Center,
        ) {
            CoverPlaceholder(Icons.Rounded.MusicNote, Modifier.fillMaxSize())
            if (song.thumbnailUrl != null) {
                AsyncImage(
                    model = rememberLocalThumbModel(song.thumbnailUrl, 256),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (isCurrent && isPlaying) {
                SearchPlayingBars(Modifier.align(Alignment.Center))
            } else if (isCurrent) {
                Icon(
                    Icons.Rounded.GraphicEq,
                    contentDescription = stringResource(R.string.now_playing),
                    tint = palette.accent,
                    modifier = Modifier.size(28.dp),
                )
            }
            GridCardCornerAction(
                selected = selected,
                selecting = selecting,
                onMore = onMore,
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        ExplicitSongTitle(
            song = song,
            style = MaterialTheme.typography.titleMedium,
            color = if (isCurrent) palette.accent else palette.onBackground,
        )
        Text(
            text = song.artist.ifBlank { stringResource(R.string.unknown_artist) },
            style = MaterialTheme.typography.bodySmall,
            color = palette.onBackgroundVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** An artist's avatar: real artwork from the artist's tracks, in a circle. */
@Composable
private fun ArtistAvatar(group: LocalGroup, modifier: Modifier) {
    val art = group.coverArt()
    Box(modifier.clip(CircleShape).thumbnailBorder(CircleShape)) {
        CoverPlaceholder(Icons.Rounded.Person, Modifier.fillMaxSize(), iconFraction = 0.5f)
        if (art != null) {
            AsyncImage(
                model = rememberLocalThumbModel(art, 256),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArtistRow(
    group: LocalGroup,
    palette: ArtworkPalette,
    selected: Boolean,
    selecting: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onMore: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(selectionFill(selected))
            .longPressMenuClickable(
                onClick = onClick,
                onLongClick = onLongPress,
                liftPadding = PaddingValues(horizontal = PAGE_GUTTER),
            )
            .padding(start = PAGE_GUTTER, end = if (selecting) PAGE_GUTTER else 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtistAvatar(group, Modifier.size(52.dp))
        Spacer(Modifier.width(16.dp))
        GroupLabels(
            title = group.title,
            subtitle = pluralStringResource(R.plurals.song_count_plural, group.songs.size, group.songs.size),
            palette = palette,
            modifier = Modifier.weight(1f),
        )
        RowTrailingAction(selected = selected, selecting = selecting, palette = palette, onMore = onMore)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArtistGridCard(
    group: LocalGroup,
    palette: ArtworkPalette,
    selected: Boolean,
    selecting: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(CARD_SHAPE)
            .background(selectionFill(selected))
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            ArtistAvatar(group, Modifier.fillMaxWidth(0.88f).aspectRatio(1f))
            GridCardCornerAction(
                selected = selected,
                selecting = selecting,
                onMore = onMore,
                modifier = Modifier.align(Alignment.TopEnd).padding(2.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = group.title,
            style = MaterialTheme.typography.titleMedium,
            color = palette.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        Text(
            text = pluralStringResource(R.plurals.song_count_plural, group.songs.size, group.songs.size),
            style = MaterialTheme.typography.bodySmall,
            color = palette.onBackgroundVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * "Artist · 12 songs", or "Playlist · 40 songs" — a playlist's tracks are off
 * forty different releases, so the kind of thing it is says more than any one
 * of their artists would.
 */
@Composable
private fun LocalGroup.albumSubtitle(): String {
    val count = pluralStringResource(R.plurals.song_count_plural, songs.size, songs.size)
    return when {
        // A directory's subtitle is where it is, which is what tells two
        // "Music" folders apart.
        LocalGroups.isDirectory(browseId) -> if (subtitle.isNotBlank()) "$subtitle · $count" else count
        type == BrowseType.PLAYLIST -> "${stringResource(R.string.playlist)} · $count"
        subtitle.isNotBlank() && subtitle != title -> "$subtitle · $count"
        else -> count
    }
}

/**
 * The cover an album/playlist/artist/folder row or card shows: the group's own, else
 * any local track artwork across its songs, else — for a remote track — embedded art.
 */
@Composable
private fun LocalGroup.coverArt(): String? {
    if (!thumbnailUrl.isNullOrBlank()) return thumbnailUrl
    val localBest = remember(songs) { LocalGroups.bestCover(songs) }
    if (localBest != null) return localBest
    val first = songs.firstOrNull() ?: return null
    if (first.localUri != null) return null
    return rememberRemoteArtworkUrl(first)
}

private fun LocalGroup.usesFourTileCollage(): Boolean =
    (OfflinePlaylists.isOfflinePlaylist(browseId) &&
        !OfflinePlaylists.isLikedPage(browseId) &&
        OfflinePlaylists.get(browseId)?.customCoverUrl() == null) ||
        LocalGroups.isDirectory(browseId)

@Composable
private fun rememberLocalThumbModel(url: String?, px: Int): Any? {
    if (url == null || LocalArtwork.isKnownMissing(url)) return null
    val isLocalCover = url.startsWith("localcover:")
    val resolved = if (isLocalCover) url else url.artworkAt(px)
    return rememberCompactArtworkRequest(resolved, px, opaque = isLocalCover)
}

private fun LocalGroup.placeholderIcon(): ImageVector = when {
    OfflinePlaylists.isLikedPage(browseId) -> Icons.Rounded.Favorite
    LocalGroups.isDirectory(browseId) -> Icons.Rounded.Folder
    type == BrowseType.PLAYLIST -> Icons.AutoMirrored.Rounded.QueueMusic
    else -> Icons.Rounded.Album
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumGridCard(
    group: LocalGroup,
    palette: ArtworkPalette,
    selected: Boolean,
    selecting: Boolean,
    /** Handed the group with the cover this card found, so its page opens on the same one. */
    onClick: (LocalGroup) -> Unit,
    onLongPress: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val collage = remember(group.browseId, group.songs) {
        if (group.usesFourTileCollage()) {
            LocalGroups.getOrComputeCollageCovers(
                group = group,
                byDateAdded = LocalGroups.isDirectory(group.browseId),
                limit = 4,
            )
        } else emptyList()
    }
    val art = collage.firstOrNull() ?: group.coverArt()
    val isLikedOffline = OfflinePlaylists.isLikedPage(group.browseId)
    Column(
        modifier = modifier
            .clip(CARD_SHAPE)
            .background(selectionFill(selected))
            .longPressMenuClickable(onClick = { onClick(group.copy(thumbnailUrl = art)) }, onLongClick = onLongPress)
            .padding(4.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(CARD_SHAPE)
                .thumbnailBorder(CARD_SHAPE),
        ) {
            when {
                isLikedOffline -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.linearGradient(listOf(Color(0xFFE91E63), Color(0xFF8E24AA)))),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(44.dp),
                    )
                }
                collage.size >= 4 -> ArtworkCollageSleeve(
                    covers = collage,
                    decodePx = 192,
                    modifier = Modifier.fillMaxSize(),
                )
                else -> {
                    CoverPlaceholder(group.placeholderIcon(), Modifier.fillMaxSize())
                    if (art != null) {
                        AsyncImage(
                            model = rememberLocalThumbModel(art, 256),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            GridCardCornerAction(
                selected = selected,
                selecting = selecting,
                onMore = onMore,
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = group.title,
            style = MaterialTheme.typography.titleMedium,
            color = palette.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = group.albumSubtitle(),
            style = MaterialTheme.typography.bodySmall,
            color = palette.onBackgroundVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumRow(
    group: LocalGroup,
    palette: ArtworkPalette,
    selected: Boolean,
    selecting: Boolean,
    onClick: (LocalGroup) -> Unit,
    onLongPress: () -> Unit,
    onMore: () -> Unit,
) {
    val collage = remember(group.browseId, group.songs) {
        if (group.usesFourTileCollage()) {
            LocalGroups.getOrComputeCollageCovers(
                group = group,
                byDateAdded = LocalGroups.isDirectory(group.browseId),
                limit = 4,
            )
        } else emptyList()
    }
    val art = collage.firstOrNull() ?: group.coverArt()
    val isLikedOffline = OfflinePlaylists.isLikedPage(group.browseId)
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(selectionFill(selected))
            .longPressMenuClickable(
                onClick = { onClick(group.copy(thumbnailUrl = art)) },
                onLongClick = onLongPress,
                liftPadding = PaddingValues(horizontal = PAGE_GUTTER),
            )
            .padding(start = PAGE_GUTTER, end = if (selecting) PAGE_GUTTER else 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(52.dp).clip(shape).thumbnailBorder(shape)) {
            when {
                isLikedOffline -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.linearGradient(listOf(Color(0xFFE91E63), Color(0xFF8E24AA)))),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(24.dp),
                    )
                }
                collage.size >= 4 -> ArtworkCollageSleeve(
                    covers = collage,
                    decodePx = 128,
                    modifier = Modifier.fillMaxSize(),
                )
                else -> {
                    CoverPlaceholder(group.placeholderIcon(), Modifier.fillMaxSize(), iconFraction = 0.46f)
                    if (art != null) {
                        AsyncImage(
                            model = rememberLocalThumbModel(art, 160),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(16.dp))
        GroupLabels(
            title = group.title,
            subtitle = group.albumSubtitle(),
            palette = palette,
            modifier = Modifier.weight(1f),
        )
        RowTrailingAction(selected = selected, selecting = selecting, palette = palette, onMore = onMore)
    }
}

@Composable
private fun RowTrailingAction(
    selected: Boolean,
    selecting: Boolean,
    palette: ArtworkPalette,
    onMore: () -> Unit,
) {
    if (selecting) {
        Icon(
            imageVector = Icons.Rounded.CheckCircle,
            contentDescription = if (selected) stringResource(R.string.selected) else null,
            tint = if (selected) MaterialTheme.colorScheme.primary else palette.onBackgroundVariant.copy(alpha = 0.28f),
            modifier = Modifier.size(22.dp),
        )
    } else {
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
    }
}

@Composable
private fun GridCardCornerAction(
    selected: Boolean,
    selecting: Boolean,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (selecting) {
        if (selected) {
            Box(
                modifier = modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = stringResource(R.string.selected),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    } else {
        Box(
            modifier = modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.45f))
                .menuAnchor()
                .clickable(onClick = onMore),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = stringResource(R.string.local_more_actions),
                tint = Color.White,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun GroupLabels(title: String, subtitle: String, palette: ArtworkPalette, modifier: Modifier) {
    Column(modifier) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = palette.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.onBackgroundVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A chevron, since the row opens a page — or a tick while it is part of the selection. */
@Composable
private fun TrailingGlyph(selected: Boolean, palette: ArtworkPalette) {
    Icon(
        imageVector = if (selected) Icons.Rounded.CheckCircle else BitChordIcons.ChevronRight,
        contentDescription = if (selected) stringResource(R.string.selected) else null,
        tint = if (selected) MaterialTheme.colorScheme.primary else palette.onBackgroundVariant,
        modifier = Modifier.size(if (selected) 22.dp else 16.dp),
    )
}

/**
 * The Downloads selection's actions, floated under the top bar while anything
 * is selected — over the list rather than in it, so it stays in reach however
 * far down the selection was made.
 */
@Composable
internal fun LocalFolderSelectionBar(
    folder: LocalFolder,
    state: LocalFolderState,
    /** Every track in the folder, for Select all and to resolve the selection against. */
    songs: List<Song>,
    modifier: Modifier = Modifier,
) {
    val count = state.selectedIds.size
    val allSelected = songs.isNotEmpty() && songs.all { it.videoId in state.selectedIds }
    fun chosen() = songs.filter { it.videoId in state.selectedIds }.also { state.clear() }
    val shape = RoundedCornerShape(14.dp)
    val scheme = MaterialTheme.colorScheme
    var overflowOpen by remember { mutableStateOf(false) }
    // Invert needs tracks to flip, so it is not offered while albums or artists are selected.
    val canInvert = state.selectedGroups.isEmpty() && songs.isNotEmpty()
    val hasOverflow = canInvert ||
        folder.onPlayNext != null ||
        folder.onShuffleSelected != null ||
        folder.onFavoriteSelected != null ||
        folder.onShareSelected != null ||
        folder.onRemoveFromLibrary != null ||
        folder.onDeleteFromDevice != null

    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .shadow(10.dp, shape)
            .then(
                if (reduceDynamicBlur) {
                    Modifier
                        .background(scheme.surface, shape)
                        .border(1.dp, scheme.outline, shape)
                } else {
                    Modifier.lightweightLiquidGlass(shape, fallbackColor = scheme.surface)
                },
            )
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { state.selectAll(songs) }, enabled = !allSelected) {
            Icon(
                Icons.Rounded.Check,
                contentDescription = stringResource(R.string.select_all),
                tint = if (allSelected) scheme.onSurface.copy(alpha = 0.35f) else scheme.onSurface,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            text = "$count ${stringResource(R.string.selected)}",
            style = MaterialTheme.typography.titleSmall,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        folder.onAddToPlaylist?.let { addPlaylist ->
            SelectionAction(
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                label = stringResource(R.string.add_to_playlist),
                color = scheme.onSurface,
                enabled = count > 0,
                onClick = { addPlaylist(chosen()) },
            )
        }
        folder.onAddToQueue?.let { addQueue ->
            SelectionAction(
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                label = stringResource(R.string.add_to_queue),
                color = scheme.onSurface,
                enabled = count > 0,
                onClick = { addQueue(chosen()) },
            )
        }
        folder.onUpload?.let { upload ->
            SelectionAction(
                icon = Icons.Rounded.FileUpload,
                label = stringResource(R.string.upload_to_webdav),
                color = scheme.onSurface,
                enabled = count > 0,
                onClick = { upload(chosen()) },
            )
        }
        folder.onDownload?.let { download ->
            SelectionAction(
                icon = Icons.Rounded.Download,
                label = stringResource(R.string.download),
                color = scheme.onSurface,
                enabled = count > 0,
                onClick = { download(chosen()) },
            )
        }
        folder.onRemoveFromCache?.let { remove ->
            SelectionAction(
                icon = Icons.Rounded.Delete,
                label = stringResource(R.string.cached_song_remove),
                color = DESTRUCTIVE,
                enabled = count > 0,
                onClick = { remove(chosen()) },
            )
        }
        folder.onDelete?.let { delete ->
            SelectionAction(
                icon = Icons.Rounded.Delete,
                label = stringResource(R.string.delete),
                color = DESTRUCTIVE,
                enabled = count > 0,
                onClick = { delete(chosen()) },
            )
        }
        if (hasOverflow) {
            Box {
                IconButton(
                    onClick = { overflowOpen = true },
                    enabled = count > 0,
                    modifier = Modifier.menuAnchor(),
                ) {
                    Icon(
                        Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.local_more_actions),
                        tint = if (count > 0) scheme.onSurface else scheme.onSurface.copy(alpha = 0.35f),
                        modifier = Modifier.size(20.dp),
                    )
                }
                androidx.compose.material3.DropdownMenu(
                    expanded = overflowOpen,
                    onDismissRequest = { overflowOpen = false },
                    containerColor = scheme.surface,
                ) {
                    if (canInvert) {
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(stringResource(R.string.local_invert_selection), color = scheme.onSurface) },
                            onClick = { overflowOpen = false; state.invert(songs) },
                        )
                    }
                    folder.onPlayNext?.let { playNext ->
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(stringResource(R.string.play_next), color = scheme.onSurface) },
                            onClick = { overflowOpen = false; playNext(chosen()) },
                        )
                    }
                    folder.onShuffleSelected?.let { shuffle ->
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(stringResource(R.string.local_shuffle_selected), color = scheme.onSurface) },
                            onClick = { overflowOpen = false; shuffle(chosen()) },
                        )
                    }
                    folder.onFavoriteSelected?.let { fav ->
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(stringResource(R.string.local_favorite_selected), color = scheme.onSurface) },
                            onClick = { overflowOpen = false; fav(chosen()) },
                        )
                    }
                    folder.onShareSelected?.let { share ->
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(stringResource(R.string.local_share_files), color = scheme.onSurface) },
                            onClick = { overflowOpen = false; share(chosen()) },
                        )
                    }
                    folder.onRemoveFromLibrary?.let { remove ->
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(stringResource(R.string.local_remove_from_library), color = scheme.onSurface) },
                            onClick = { overflowOpen = false; remove(chosen()) },
                        )
                    }
                    folder.onDeleteFromDevice?.let { del ->
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(stringResource(R.string.local_delete_from_device), color = DESTRUCTIVE) },
                            onClick = { overflowOpen = false; del(chosen()) },
                        )
                    }
                }
            }
        }
        TextButton(
            onClick = state::clear,
            colors = ButtonDefaults.textButtonColors(contentColor = scheme.onSurfaceVariant),
        ) {
            Text(stringResource(R.string.cancel))
        }
    }
}

/**
 * A Cached songs row's own download button, showing where that track's download
 * stands: tap to save it, a ring while it is queued or saving (tap again to
 * call it off), a tick once it is in Downloads, and a retry after a failure.
 *
 * Read straight from [Downloads] where it is drawn, as the song menu's download
 * row does, so it moves as the download does without the page reloading.
 */
@Composable
private fun RowDownloadButton(song: Song, palette: ArtworkPalette, onDownload: () -> Unit) {
    val active by Downloads.active.collectAsStateWithLifecycle()
    val saved by Downloads.saved.collectAsStateWithLifecycle()
    val state = active[song.videoId]
    val done = state == null && song.videoId in saved
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .clickable(enabled = !done) {
                when (state) {
                    is DownloadState.Queued, is DownloadState.Running -> Downloads.cancel(song.videoId)
                    else -> onDownload()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        when (state) {
            is DownloadState.Queued -> CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = palette.accent,
            )
            is DownloadState.Running -> if (state.fraction > 0f) {
                CircularProgressIndicator(
                    progress = { state.fraction },
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = palette.accent,
                )
            } else {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = palette.accent,
                )
            }
            is DownloadState.Failed -> Icon(
                Icons.Rounded.ErrorOutline,
                contentDescription = stringResource(R.string.retry),
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp),
            )
            null -> Icon(
                if (done) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                contentDescription = stringResource(if (done) R.string.downloaded else R.string.download),
                tint = if (done) palette.accent else palette.onBackgroundVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun SelectionAction(icon: ImageVector, label: String, color: Color, enabled: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, color = color)
    }
}

private val DESTRUCTIVE = Color(0xFFFF453A)

@Composable
internal fun LocalMusicSort.localizedLabel(): String = when (this) {
    LocalMusicSort.TITLE_ASC -> stringResource(R.string.sort_title_ascending)
    LocalMusicSort.TITLE_DESC -> stringResource(R.string.sort_title_descending)
    LocalMusicSort.DATE_ADDED -> stringResource(R.string.sort_date_added)
    LocalMusicSort.DATE_ADDED_OLDEST -> stringResource(R.string.sort_date_added_oldest)
    LocalMusicSort.DATE_MODIFIED, LocalMusicSort.DATE_MODIFIED_OLDEST -> stringResource(R.string.sort_date_modified_toggle)
    LocalMusicSort.ARTIST_ASC, LocalMusicSort.ARTIST_DESC -> stringResource(R.string.sort_artist)
    LocalMusicSort.ALBUM_ASC, LocalMusicSort.ALBUM_DESC -> stringResource(R.string.sort_album)
    LocalMusicSort.GENRE_ASC, LocalMusicSort.GENRE_DESC -> stringResource(R.string.sort_genre)
    LocalMusicSort.YEAR_DESC -> stringResource(R.string.sort_year_newest)
    LocalMusicSort.YEAR_ASC -> stringResource(R.string.sort_year_oldest)
    LocalMusicSort.DURATION_DESC -> stringResource(R.string.sort_duration_longest)
    LocalMusicSort.DURATION_ASC -> stringResource(R.string.sort_duration_shortest)
    LocalMusicSort.FILENAME_ASC, LocalMusicSort.FILENAME_DESC -> stringResource(R.string.sort_filename)
    LocalMusicSort.SAMPLE_RATE_DESC, LocalMusicSort.SAMPLE_RATE_ASC -> stringResource(R.string.sort_sample_rate_label)
    LocalMusicSort.TRACK_NUMBER_ASC, LocalMusicSort.TRACK_NUMBER_DESC -> stringResource(R.string.sort_track_number)
    LocalMusicSort.TRACK_COUNT_DESC, LocalMusicSort.TRACK_COUNT_ASC -> stringResource(R.string.sort_track_count)
}
