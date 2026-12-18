package com.argon.luvionxt.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.argon.luvionxt.data.model.CARD_ART_PX
import com.argon.luvionxt.data.model.HomeShelf
import com.argon.luvionxt.data.model.KeyedMix
import com.argon.luvionxt.data.model.ShelfItem
import com.argon.luvionxt.data.model.UiState
import com.argon.luvionxt.data.model.artworkAt
import com.argon.luvionxt.sharedui.resources.Res
import com.argon.luvionxt.sharedui.resources.ic_logo
import com.argon.luvionxt.sharedui.resources.mixes_none
import com.argon.luvionxt.sharedui.resources.mixes_yours
import com.argon.luvionxt.sharedui.resources.retry
import com.argon.luvionxt.ui.components.MessageState
import com.argon.luvionxt.ui.components.PAGE_GUTTER
import com.argon.luvionxt.ui.components.PullToRefresh
import com.argon.luvionxt.ui.components.ShelfRow
import com.argon.luvionxt.ui.components.SignInBanner
import com.argon.luvionxt.ui.components.contextClick
import com.argon.luvionxt.ui.components.feedSkeleton
import com.argon.luvionxt.ui.components.longPressMenuClickable
import com.argon.luvionxt.ui.components.thumbnailBorder
import com.argon.luvionxt.ui.components.uniqueKeys
import com.argon.luvionxt.ui.graphics.rememberBrowseArtworkRequest
import com.argon.luvionxt.ui.player.PlayerSettings
import com.argon.luvionxt.ui.player.renderEffectBlurSupported
import com.argon.luvionxt.ui.theme.rememberArtworkPalette
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * YouTube Music's "Mixed for you" cards, laid out the way Apple Music lays out
 * its stations rather than as the web player's one undivided grid.
 *
 * The page is a single flat list of mixes, and it sorts itself into three kinds
 * by name (see [groupMixes]): the handful of named mixes everyone gets, the
 * My Mixes made from this listener's taste, and the mood mixes. Each kind gets
 * the shape that suits how many there are and how personal they are — tiles,
 * a feature carousel, and a shelf per mood.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MixesScreen(
    /** The large heading, drawn where Explore and Library draw theirs; null for none. */
    title: String?,
    state: UiState<List<KeyedMix>>,
    signedIn: Boolean,
    listState: LazyListState,
    onItemClick: (ShelfItem) -> Unit,
    onRetry: () -> Unit,
    onSignIn: () -> Unit,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    pullState: PullToRefreshState,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    /** Holding a card: the playlist menu, as on Home. */
    onItemLongPress: ((ShelfItem) -> Unit)? = null,
) {
    val sections = remember(state) { (state as? UiState.Success)?.data?.let(::groupMixes) }
    val reduceDynamicBlur by PlayerSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    PullToRefresh(
        refreshing = refreshing,
        onRefresh = onRefresh,
        state = pullState,
        modifier = modifier,
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
        ) {
            if (title != null) {
                item(key = "title") {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.displayLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(
                            start = PAGE_GUTTER,
                            end = PAGE_GUTTER,
                            top = 8.dp,
                            bottom = 14.dp,
                        ),
                    )
                }
            }
            // Every mix here is made from an account's listening; signed out
            // there is nothing to show but the way in.
            if (!signedIn) {
                item(key = "sign-in") {
                    SignInBanner(
                        onSignIn = onSignIn,
                        motion = LocalArtworkMotion.current && !listState.isScrollInProgress,
                    )
                }
                return@LazyColumn
            }
            when (state) {
                is UiState.Loading -> feedSkeleton()
                is UiState.Error -> item(key = "error") {
                    MessageState(state.message, actionLabel = stringResource(Res.string.retry), onAction = onRetry)
                }
                is UiState.Success -> {
                    if (sections == null || sections.isEmpty) {
                        item(key = "empty") { MessageState(stringResource(Res.string.mixes_none)) }
                    } else {
                        if (sections.stations.isNotEmpty()) {
                            item(key = "stations") {
                                StationGrid(
                                    items = sections.stations,
                                    reduceDynamicBlur = reduceDynamicBlur,
                                    onItemClick = onItemClick,
                                    onItemLongPress = onItemLongPress,
                                )
                            }
                        }
                        if (sections.yours.isNotEmpty()) {
                            item(key = "yours") {
                                FeatureCarousel(
                                    title = stringResource(Res.string.mixes_yours),
                                    items = sections.yours,
                                    onItemClick = onItemClick,
                                    onItemLongPress = onItemLongPress,
                                )
                            }
                        }
                        // A shelf per mood, its Supermix first — Home's own shelf,
                        // so these rows read exactly like the feed's.
                        sections.moods.forEach { mood ->
                            item(key = "mood:${mood.key}") {
                                Shelf(
                                    shelf = HomeShelf(title = mood.name, items = mood.items),
                                    onItemClick = onItemClick,
                                    onItemLongPress = onItemLongPress,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The named mixes as square tiles: 3 across on phones/DAPs, 4 on medium
 * car/landscape widths, and 6 on wide screens.
 */
@Composable
private fun StationGrid(
    items: List<ShelfItem>,
    reduceDynamicBlur: Boolean,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: ((ShelfItem) -> Unit)?,
) {
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER)
            .padding(bottom = 26.dp),
    ) {
        val columns = when {
            maxWidth >= WIDE_GRID_WIDTH -> 6
            maxWidth >= MEDIUM_GRID_WIDTH -> 4
            else -> 3
        }
        Column(verticalArrangement = Arrangement.spacedBy(TILE_SPACING)) {
            items.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(TILE_SPACING)) {
                    row.forEach { item ->
                        StationTile(
                            item = item,
                            reduceDynamicBlur = reduceDynamicBlur,
                            onClick = { onItemClick(item) },
                            onLongPress = onItemLongPress?.let { { it(item) } },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    // Keeps a short last row's tiles the same size as the rest.
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/**
 * One named mix, as a station: its artwork blurred down to colour alone, the
 * ReChord mark in the middle, and its name along the foot.
 *
 * When dynamic blur is reduced or below API 31 (where [blur] is a no-op), the
 * tiny stretched artwork wash stays without a GPU blur pass and a deeper veil
 * preserves legibility under the white mark and title.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StationTile(
    item: ShelfItem,
    reduceDynamicBlur: Boolean,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(TILE_CORNER)
    val useBlur = renderEffectBlurSupported && !reduceDynamicBlur
    val veilAlpha = if (useBlur) TILE_VEIL_ALPHA else TILE_VEIL_FALLBACK_ALPHA
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(shape)
            .thumbnailBorder(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .contextClick(onLongPress),
    ) {
        AsyncImage(
            model = rememberBrowseArtworkRequest(item.thumbnailUrl.artworkAt(TILE_BLUR_ART_PX), TILE_BLUR_ART_PX),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = TILE_BLUR_OVERSCAN
                    scaleY = TILE_BLUR_OVERSCAN
                }
                .then(if (useBlur) Modifier.blur(TILE_BLUR_RADIUS) else Modifier),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = veilAlpha)),
        )
        // The mark is centred in the room the name leaves above it, not in the
        // whole tile, so it sits in the middle of what is actually empty.
        Column(Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_logo),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier
                        .fillMaxWidth(TILE_LOGO_FRACTION)
                        .aspectRatio(LOGO_ASPECT),
                )
            }
            Text(
                text = item.title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .padding(bottom = 9.dp),
            )
        }
    }
}

/**
 * Cards a size up from Home's, each with its caption on a band tinted from its
 * own artwork — fixed width so a tablet shows more of them rather than the
 * same few blown up.
 */
@Composable
private fun FeatureCarousel(
    title: String,
    items: List<ShelfItem>,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: ((ShelfItem) -> Unit)?,
) {
    val keys = remember(items) { uniqueKeys(items) { it.browseId ?: it.title } }
    Column(Modifier.padding(bottom = 26.dp)) {
        SectionHeader(title)
        ShelfRow(
            contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            itemsIndexed(items, key = { index, _ -> keys[index] }) { _, item ->
                FeatureCard(
                    item = item,
                    onClick = { onItemClick(item) },
                    onLongPress = onItemLongPress?.let { { it(item) } },
                    modifier = Modifier.width(FEATURE_CARD_WIDTH),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FeatureCard(
    item: ShelfItem,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val palette = rememberArtworkPalette(item.thumbnailUrl, artPx = CARD_ART_PX)
    val shape = RoundedCornerShape(FEATURE_CORNER)
    Column(
        modifier = modifier
            .clip(shape)
            .thumbnailBorder(shape)
            .background(palette.wash)
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .contextClick(onLongPress),
    ) {
        AsyncImage(
            model = com.argon.luvionxt.ui.graphics.rememberCompactArtworkRequest(
                url = item.thumbnailUrl.artworkAt(CARD_ART_PX),
                sizePx = CARD_ART_PX,
                opaque = true,
            ),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
                color = palette.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = localizeCardSubtitle(item.subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.onBackgroundVariant,
                // Two lines held even when the credit is short, so every card
                // in the row stands the same height.
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * One mood's mixes: its Supermix first, then the numbered ones in order.
 *
 * @property key the mood's English name, lower-case — stable across languages.
 * @property name the heading, in the language the mixes are shown in.
 */
internal data class MoodMixes(val key: String, val name: String, val items: List<ShelfItem>)

/** The mixes sorted into the page's three kinds; see [groupMixes]. */
internal class MixSections(
    val stations: List<ShelfItem>,
    val yours: List<ShelfItem>,
    val moods: List<MoodMixes>,
) {
    val isEmpty: Boolean get() = stations.isEmpty() && yours.isEmpty() && moods.isEmpty()
}

/**
 * Sorts the "Mixed for you" cards by name, since the page itself lists them in
 * one undivided run.
 *
 * Sorted by each card's English title, which says what kind of mix it is in
 * every language the app is shown in; the cards keep their own titles to show.
 *
 * - The named mixes ([SIGNATURE_MIXES]) become the tiles, in a fixed order.
 * - A mood's mixes — "Feel Good Supermix", "Feel Good Mix 1", "Feel Good Mix
 *   2" — are gathered under the name in front of them, in the order the page
 *   first names each mood; the heading is worked out from the shown titles
 *   (see [moodHeading]).
 * - Everything else is the listener's own: the My Mixes, which YouTube titles
 *   by what they sound like ("Modern Punjabi Beats") rather than by number.
 */
internal fun groupMixes(mixes: List<KeyedMix>): MixSections {
    val unique = mixes.distinctBy { it.item.browseId ?: it.item.title }
    val stations = mutableListOf<Pair<Int, ShelfItem>>()
    val yours = mutableListOf<ShelfItem>()
    val moods = LinkedHashMap<String, Pair<String, MutableList<Pair<Int, ShelfItem>>>>()
    fun addMood(name: String, order: Int, item: ShelfItem) {
        moods.getOrPut(name.lowercase()) { name to mutableListOf() }.second += order to item
    }
    unique.forEach { mix ->
        val key = mix.englishTitle.trim()
        val rank = SIGNATURE_MIXES.indexOf(key.lowercase())
        val supermix = MOOD_SUPERMIX.matchEntire(key)
        val numbered = NUMBERED_MIX.matchEntire(key)
        when {
            rank >= 0 -> stations += rank to mix.item
            supermix != null -> addMood(supermix.groupValues[1], 0, mix.item)
            numbered != null && !numbered.groupValues[1].equals("My", ignoreCase = true) ->
                addMood(numbered.groupValues[1], numbered.groupValues[2].toIntOrNull() ?: Int.MAX_VALUE, mix.item)
            else -> yours += mix.item
        }
    }
    val englishByItem = unique.associate { it.item to it.englishTitle.trim() }
    return MixSections(
        stations = stations.sortedBy { it.first }.map { it.second },
        yours = yours,
        moods = moods.map { (key, entry) ->
            val (englishName, members) = entry
            val sorted = members.sortedBy { it.first }
            MoodMixes(
                key = key,
                name = moodHeading(englishName, sorted, englishByItem),
                items = sorted.map { it.second },
            )
        },
    )
}

/**
 * A mood row's heading, in the language its mixes are shown in.
 *
 * Shown in English, it is the mood's own name ("Feel Good"). In any other
 * language there is no word list to look the mood up in, so it is read off
 * the mixes themselves: what their shown titles have in common up to the
 * number — "Chill-Mix 1" and "Chill-Mix 2" give "Chill-Mix", "Mix Détente 1"
 * and "Mix Détente 2" give "Mix Détente". Wherever the language puts the
 * mood's name, the numbered mixes all carry it and differ only in the number.
 * With one numbered mix, its title loses the number; with none, the
 * Supermix's title is the heading as it stands.
 */
private fun moodHeading(
    englishName: String,
    members: List<Pair<Int, ShelfItem>>,
    englishByItem: Map<ShelfItem, String>,
): String {
    val shownInEnglish = members.all { (_, item) -> item.title.trim() == englishByItem[item] }
    if (shownInEnglish) return englishName
    val numbered = members.filter { it.first > 0 }.map { it.second.title.trim() }
    val heading = when {
        numbered.size >= 2 -> numbered.reduce { acc, title -> acc.commonPrefixWith(title) }
        numbered.size == 1 -> numbered.single()
        else -> members.firstOrNull()?.second?.title?.trim().orEmpty()
    }.trimEnd { !it.isLetter() }
    return heading.takeIf { it.length >= 2 }
        ?: members.firstOrNull()?.second?.title?.trim()
        ?: englishName
}

/** The named mixes' English titles, lower-case, in the order the tiles show them. */
private val SIGNATURE_MIXES = listOf(
    "my supermix", "discover mix", "new release mix", "replay mix", "archive mix", "liked music",
)

/** "Feel Good Supermix" → "Feel Good". "My Supermix" is a tile, matched before this. */
private val MOOD_SUPERMIX = Regex("""^(.+?)\s+supermix$""", RegexOption.IGNORE_CASE)

/** "Feel Good Mix 2" → "Feel Good", 2. */
private val NUMBERED_MIX = Regex("""^(.+?)\s+mix\s*(\d+)$""", RegexOption.IGNORE_CASE)

private val TILE_SPACING = 12.dp
private val TILE_CORNER = 12.dp
private val MEDIUM_GRID_WIDTH = 480.dp
private val WIDE_GRID_WIDTH = 600.dp

/** Small enough that stretching it to a tile leaves only colour. */
private const val TILE_BLUR_ART_PX = 48
private val TILE_BLUR_RADIUS = 24.dp

/** How far past the tile the blurred art is drawn, so its soft rim is clipped off. */
private const val TILE_BLUR_OVERSCAN = 1.5f
private const val TILE_VEIL_ALPHA = 0.18f
private const val TILE_VEIL_FALLBACK_ALPHA = 0.38f

/** The mark's width against the tile's. */
private const val TILE_LOGO_FRACTION = 0.42f

/** ReChord's ic_logo viewport is 256 x 256 (square). */
private const val LOGO_ASPECT = 1f

/** One fixed width on every screen; about one and a half Home cards. */
private val FEATURE_CARD_WIDTH = 240.dp
private val FEATURE_CORNER = 14.dp
