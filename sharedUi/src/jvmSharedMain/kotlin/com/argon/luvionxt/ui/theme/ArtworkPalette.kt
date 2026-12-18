package com.argon.luvionxt.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.ImageBitmap
import coil3.compose.LocalPlatformContext
import com.argon.luvionxt.ui.graphics.ColorUtils
import com.argon.luvionxt.ui.graphics.forPixelAccess
import com.argon.luvionxt.ui.graphics.paletteSwatches
import com.argon.luvionxt.ui.graphics.toImageBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.argon.luvionxt.data.model.CARD_ART_PX
import com.argon.luvionxt.data.model.artworkAt
import com.argon.luvionxt.ui.player.PlayerPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * The colours an album, playlist or artist page paints itself in.
 *
 * Apple Music's release pages are not one design tinted five ways — the whole
 * page is derived from the sleeve, down to which grey the metadata line is. So
 * rather than hand callers a raw swatch and let each of them guess, this is the
 * finished set: a page tint, an accent that is legible *on that tint*, and the
 * two text colours and hairline that go with them.
 *
 * Every value is theme-aware. The same sleeve yields a near-black tint in dark
 * mode and a pale wash of the same hue in light mode, which is the only way the
 * pages stay readable when the app's theme disagrees with the artwork's.
 */
@Immutable
data class ArtworkPalette(
    /** The page's background wash. */
    val background: Color,
    /**
     * The colour the artwork's own bottom edge blurs down to.
     *
     * A blur wide enough to lose the picture leaves the mean of what it
     * sampled, so a page that starts from this colour where the artwork stops
     * reads as that blur carrying on rather than as a second surface beginning.
     * Lighter than [background]. An artist page is this colour, flat, all the
     * way down under its photograph; a release page, whose sleeve sits in a
     * frame rather than bleeding into the page, is [background] instead.
     */
    val wash: Color,
    /** Fill for the glass buttons and chips that sit on [background]. */
    val elevated: Color,
    /** The artwork's own colour, contrast-corrected — titles, icons, Play. */
    val accent: Color,
    val onBackground: Color,
    val onBackgroundVariant: Color,
    val divider: Color,
)

/**
 * Colours that came with the artwork rather than from decoding it — Apple
 * Music publishes a background and a text colour for every artist photograph.
 */
@Immutable
data class ArtworkKeyColors(val background: Color, val accent: Color)

/**
 * Pulls [ArtworkPalette] out of the artwork at [imageUrl], or out of
 * [keyColors] when the source already supplied them and there is nothing to
 * decode.
 *
 * Artwork that has already been read once is tinted on the very first frame,
 * off [seedCache] — a sheet opened from a page it shares a cover with, or a
 * page opened twice, has nothing to wait for and nothing to fade. Only a sleeve
 * genuinely being seen for the first time starts from the theme's own colours
 * and warms into the artwork's, so it never flashes a placeholder tint.
 * "Reduce animation" turns that crossfade into a cut.
 */
@Composable
fun rememberArtworkPalette(
    imageUrl: String?,
    dark: Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f,
    /**
     * The artwork size to read, which should be whichever one the surface
     * already has on screen, matching the backdrop drawn from it.
     *
     * A quantiser cares about a thumbnail's resolution no more than a blur
     * does, so the only thing this choice decides is whether the read comes
     * out of the cache or off the network.
     */
    artPx: Int = CARD_ART_PX,
    keyColors: ArtworkKeyColors? = null,
): ArtworkPalette {
    val scheme = MaterialTheme.colorScheme
    val reduceAnimation by PlayerPlatform.host.settings.reduceAnimation.collectAsStateWithLifecycle()
    // Always asked, so the composable call is unconditional; handed nothing to
    // read when the colours are already in hand.
    val decoded = rememberArtworkSeed(if (keyColors == null) imageUrl else null, artPx)
    val seed = keyColors?.toSeed() ?: decoded
    // Whether the colours were there from the first frame. If they were, there
    // is nothing to crossfade *from* and animating would only put a delay in
    // front of a surface that could already be right.
    val knownUpFront = remember(imageUrl) { decoded != null }

    val target = seed?.toPalette(dark) ?: ArtworkPalette(
        background = scheme.background,
        wash = scheme.background,
        elevated = scheme.surfaceVariant,
        accent = scheme.primary,
        onBackground = scheme.onBackground,
        onBackgroundVariant = scheme.onSurfaceVariant,
        divider = scheme.outline,
    )

    val spec: AnimationSpec<Color> = if (reduceAnimation || knownUpFront) {
        snap()
    } else {
        tween(TINT_FADE_MS)
    }
    return ArtworkPalette(
        background = animateColorAsState(target.background, spec, label = "tintBackground").value,
        wash = animateColorAsState(target.wash, spec, label = "tintWash").value,
        elevated = animateColorAsState(target.elevated, spec, label = "tintElevated").value,
        accent = animateColorAsState(target.accent, spec, label = "tintAccent").value,
        onBackground = animateColorAsState(target.onBackground, spec, label = "tintOn").value,
        onBackgroundVariant = animateColorAsState(
            target.onBackgroundVariant, spec, label = "tintOnVariant",
        ).value,
        divider = animateColorAsState(target.divider, spec, label = "tintDivider").value,
    )
}

/** Artwork-dependent controls distinguish loading from a final missing cover. */
@Immutable
data class ArtworkPlayerAnalysis(
    val accent: Color?,
    val topBandLuminance: Float?,
    val unavailable: Boolean,
)

/**
 * Loading a new cover must keep the current control tint. Only a permanently
 * missing/failed cover switches to white, with the same color interpolation.
 */
@Composable
fun rememberArtworkPlayerAnalysis(
    imageUrl: String?,
    artPx: Int = CARD_ART_PX,
): ArtworkPlayerAnalysis {
    val resolution = rememberArtworkSeedResolution(imageUrl, artPx)
    return ArtworkPlayerAnalysis(
        accent = resolution.seed?.toPalette(dark = true)?.accent,
        topBandLuminance = resolution.seed?.topBandLuminance,
        unavailable = resolution.finished && resolution.seed == null,
    )
}

/**
 * Reads top-band relative luminance from the cached palette decode.
 * Returns raw artwork luminance without applying top scrim calculations.
 */
@Composable
fun rememberArtworkTopBandLuminance(
    imageUrl: String?,
    artPx: Int = CARD_ART_PX,
): Float? = rememberArtworkSeed(imageUrl, artPx)?.topBandLuminance

/**
 * Populates [seedCache] from an already-decoded software [bitmap] on [Dispatchers.Default]
 * so neighbor backdrop pre-warming shares a single image decode across palette, mesh, and blur.
 */
internal suspend fun seedPlayerAnalysisFromBitmap(imageUrl: String, bitmap: ImageBitmap) {
    if (seedCache.containsKey(imageUrl)) return
    val found = withContext(Dispatchers.Default) { seedOf(bitmap) }
    if (found != null) seedCache[imageUrl] = found
}

internal fun hasCachedPlayerAnalysis(imageUrl: String): Boolean = seedCache.containsKey(imageUrl)

private data class SeedResolution(val seed: Seed?, val finished: Boolean)

@Composable
private fun rememberArtworkSeed(imageUrl: String?, artPx: Int): Seed? =
    rememberArtworkSeedResolution(imageUrl, artPx).seed

@Composable
private fun rememberArtworkSeedResolution(imageUrl: String?, artPx: Int): SeedResolution {
    val context = LocalPlatformContext.current
    var resolution by remember(imageUrl, artPx) {
        mutableStateOf(
            SeedResolution(
                seed = imageUrl?.let(seedCache::get),
                finished = imageUrl == null || (imageUrl != null && seedCache.containsKey(imageUrl)),
            ),
        )
    }

    LaunchedEffect(imageUrl, artPx) {
        if (imageUrl == null || resolution.seed != null) return@LaunchedEffect
        val request = ImageRequest.Builder(context)
            .data(imageUrl.artworkAt(artPx))
            .size(PALETTE_PX)
            .forPixelAccess()
            .build()
        // A transient miss is not failure. Keep the previous player's accent
        // while we retry. Once retries are exhausted, report a final miss so
        // only then do the controls smoothly interpolate to white.
        repeat(3) { attempt ->
            val result = try {
                SingletonImageLoader.get(context).execute(request)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            val bitmap = (result as? SuccessResult)?.image?.toImageBitmap()
            val found = bitmap?.let { withContext(Dispatchers.Default) { seedOf(it) } }
            if (found != null) {
                seedCache[imageUrl] = found
                resolution = SeedResolution(seed = found, finished = true)
                return@LaunchedEffect
            }
            if (attempt < 2) kotlinx.coroutines.delay(350L * (attempt + 1))
        }
        resolution = SeedResolution(seed = null, finished = true)
    }
    return resolution
}

/**
 * Colours already read, keyed by artwork URL.
 *
 * Reading them again costs a decode and a quantise for an answer that cannot
 * have changed — the artwork at a URL is the artwork at that URL. Access is
 * from composition and from the resumption of [rememberArtworkPalette]'s
 * effect, both on the main thread, so it needs no locking of its own.
 */
private val seedCache = object : LinkedHashMap<String, Seed>(0, 0.75f, true) {
    override fun removeEldestEntry(eldest: Map.Entry<String, Seed>) = size > SEED_CACHE_ENTRIES
}

/** Deep enough to cover a session's browsing without holding a screenful of colours. */
private const val SEED_CACHE_ENTRIES = 128

private const val PALETTE_PX = 128

/** Short: this is a surface settling into its colour, not an effect in itself. */
private const val TINT_FADE_MS = 260

/**
 * The raw artwork colours: what the page is mostly made of, its brightest
 * note, and what its bottom edge averages out to.
 */
private data class Seed(
    val dominant: Color,
    val vibrant: Color,
    val edge: Color,
    val topBandLuminance: Float,
)

private fun seedOf(bitmap: ImageBitmap): Seed? {
    fun swatches(clearFilters: Boolean) =
        paletteSwatches(bitmap, SWATCH_COUNT, clearFilters)

    // The default filter deliberately throws away near-black and near-white.
    // That is useful while looking for an accent, but it is the wrong answer
    // to "what colour is this page mostly made of?" A dark photograph would
    // otherwise be reduced to whatever warm face or tiny coloured detail
    // survived the filter, and a monochrome sleeve to an anti-aliased fringe.
    // Both cases used to turn into the same maroon page.
    val all = swatches(clearFilters = true)
    if (all.isEmpty()) return null
    val accentCandidates = swatches(clearFilters = false).ifEmpty { all }

    val dominant = all.maxBy { it.population }
    // The accent has to earn its place twice over: a colour nobody sees enough
    // of reads as arbitrary, and a grey one isn't an accent at all. Scoring on
    // saturation against the *square root* of population is what stops a sleeve
    // that is four-fifths black sky from accenting in black.
    val vibrant = accentCandidates.maxBy { swatch ->
        val hsl = FloatArray(3).also { ColorUtils.colorToHSL(swatch.rgb, it) }
        hsl[1] * sqrt(swatch.population.toFloat())
    }
    return Seed(
        dominant = Color(dominant.rgb),
        vibrant = Color(vibrant.rgb),
        edge = bitmap.bottomEdgeColor(),
        topBandLuminance = bitmap.topBandRelativeLuminance(),
    )
}

/**
 * A seed with every note taken from the supplied colours: the page is the
 * background from top to edge, and the accent is the supplied one.
 */
private fun ArtworkKeyColors.toSeed() = Seed(
    dominant = background,
    vibrant = accent,
    edge = background,
    topBandLuminance = relativeLuminance(background.toArgb()),
)

private const val SWATCH_COUNT = 24

/**
 * The mean of the artwork's bottom band — what a blur wide enough to lose the
 * picture leaves behind at that edge.
 *
 * A flat mean rather than a quantised swatch on purpose: a blur has no notion
 * of which colour is *important*, and the page under the artwork has to match
 * what the blur actually produced, not what the picture is about.
 */
private fun ImageBitmap.bottomEdgeColor(): Color {
    val band = (height * EDGE_BAND).toInt().coerceIn(1, height)
    val pixels = IntArray(width * band)
    readPixels(pixels, startX = 0, startY = height - band, width = width, height = band)

    var red = 0L
    var green = 0L
    var blue = 0L
    pixels.forEach { pixel ->
        red += (pixel shr 16) and 0xFF
        green += (pixel shr 8) and 0xFF
        blue += pixel and 0xFF
    }
    val count = pixels.size.coerceAtLeast(1)
    return Color(
        red = (red / count).toInt(),
        green = (green / count).toInt(),
        blue = (blue / count).toInt(),
    )
}

/** How much of the artwork's height the edge colour is read from. */
private const val EDGE_BAND = 0.18f

/**
 * The status inset occupies only the upper sliver of the full-bleed hero on a
 * phone. Keep this tight so titles or faces lower in the cover do not decide
 * the icon colour for pixels that are never behind the system bar.
 */
private const val TOP_BAND = 0.10f

private fun ImageBitmap.topBandRelativeLuminance(): Float {
    val band = (height * TOP_BAND).toInt().coerceIn(1, height)
    val pixels = IntArray(width * band)
    readPixels(pixels, startX = 0, startY = 0, width = width, height = band)
    return averageRelativeLuminance(pixels)
}

/** WCAG relative luminance: average in linear light, never gamma-encoded RGB. */
internal fun averageRelativeLuminance(pixels: IntArray): Float {
    if (pixels.isEmpty()) return 0f
    return pixels.sumOf { relativeLuminance(it).toDouble() }.div(pixels.size).toFloat()
}

internal fun relativeLuminance(argb: Int): Float {
    fun linear(channel: Int): Float {
        val srgb = channel / 255f
        return if (srgb <= 0.04045f) srgb / 12.92f else ((srgb + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()
    }
    return 0.2126f * linear((argb shr 16) and 0xFF) +
        0.7152f * linear((argb shr 8) and 0xFF) +
        0.0722f * linear(argb and 0xFF)
}

/**
 * Maps artwork luminance to top scrim opacity to keep white status bar
 * icons legible over light album covers while staying subtle on dark ones.
 */
internal fun topBandScrimAlpha(artworkLuminance: Float?): Float {
    val luminance = artworkLuminance?.coerceIn(0f, 1f) ?: 0f
    return PLAYER_STATUS_SCRIM_MIN_ALPHA +
        (PLAYER_STATUS_SCRIM_MAX_ALPHA - PLAYER_STATUS_SCRIM_MIN_ALPHA) * luminance
}

private const val PLAYER_STATUS_SCRIM_MIN_ALPHA = 0.16f
private const val PLAYER_STATUS_SCRIM_MAX_ALPHA = 0.65f

private fun Seed.toPalette(dark: Boolean): ArtworkPalette {
    // Blend 70% bottom-edge mean with 30% dominant so artist hero seams stay smooth
    // without turning grey/muddy on busy photographs.
    val washSource = lerp(edge, dominant, 0.30f)
    return if (dark) {
        ArtworkPalette(
            // Adaptive lightness follows the cover's own brightness within a contrast-safe
            // band so vivid records carry a rich Apple Music-style wash while white text
            // stays crisp. Neutral/B&W covers remain neutral via adaptedArtworkSaturation.
            background = dominant.withHsl(
                saturation = { adaptedArtworkSaturation(it, minimum = 0.22f, maximum = 0.74f) },
                lightness = { (it * 0.36f).coerceIn(0.14f, 0.23f) },
            ),
            wash = washSource.withHsl(
                saturation = { adaptedArtworkSaturation(it, minimum = 0.20f, maximum = 0.68f) },
                lightness = { it.coerceIn(0.15f, 0.25f) },
            ),
            elevated = dominant.withHsl(
                saturation = { adaptedArtworkSaturation(it, minimum = 0.22f, maximum = 0.74f) },
                lightness = { (it * 0.36f + 0.08f).coerceIn(0.22f, 0.31f) },
            ),
            accent = vibrant.withHsl(
                saturation = { adaptedArtworkSaturation(it, minimum = 0.55f, maximum = 1f) },
                lightness = { it.coerceIn(0.62f, 0.78f) },
            ).liftLuminance(DARK_ACCENT_MIN_LUMINANCE),
            onBackground = Color.White,
            onBackgroundVariant = dominant.withHsl(
                saturation = { adaptedArtworkSaturation(it, minimum = 0.22f, maximum = 0.52f) },
                lightness = { 0.84f },
            ),
            divider = Color.White.copy(alpha = 0.12f),
        )
    } else {
        ArtworkPalette(
            background = dominant.withHsl(
                saturation = { adaptedArtworkSaturation(it, minimum = 0.16f, maximum = 0.60f) },
                lightness = { (0.83f + it * 0.08f).coerceIn(0.83f, 0.91f) },
            ),
            wash = washSource.withHsl(
                saturation = { adaptedArtworkSaturation(it, minimum = 0.14f, maximum = 0.56f) },
                lightness = { it.coerceIn(0.78f, 0.89f) },
            ),
            elevated = dominant.withHsl(
                saturation = { adaptedArtworkSaturation(it, minimum = 0.16f, maximum = 0.60f) },
                lightness = { (0.76f + it * 0.07f).coerceIn(0.76f, 0.84f) },
            ),
            accent = vibrant.withHsl(
                saturation = { adaptedArtworkSaturation(it, minimum = 0.55f, maximum = 1f) },
                lightness = { it.coerceIn(0.30f, 0.44f) },
            ),
            onBackground = Color.Black,
            onBackgroundVariant = dominant.withHsl(
                saturation = { adaptedArtworkSaturation(it, minimum = 0.22f, maximum = 0.55f) },
                lightness = { 0.30f },
            ),
            divider = Color.Black.copy(alpha = 0.10f),
        )
    }
}

/**
 * Keeps neutral artwork neutral instead of inventing a hue for it.
 *
 * HSL represents grey with hue zero. Raising that grey to a saturation floor
 * therefore does not make it "more colourful"; it manufactures red, which
 * becomes brown/maroon once the page lightness is lowered. A small real amount
 * of colour is kept as-is, while an unmistakably chromatic swatch can still be
 * strengthened enough to make controls legible and the page recognisable.
 */
internal fun adaptedArtworkSaturation(source: Float, minimum: Float, maximum: Float): Float {
    val saturation = source.coerceIn(0f, 1f)
    return if (saturation < CHROMATIC_SATURATION_THRESHOLD) {
        saturation
    } else {
        saturation.coerceIn(minimum, maximum)
    }
}

/** Below this, boosting saturation makes quantisation noise visible as a tint. */
private const val CHROMATIC_SATURATION_THRESHOLD = 0.12f

private fun Color.withHsl(
    saturation: (Float) -> Float = { it },
    lightness: (Float) -> Float = { it },
): Color {
    val hsl = FloatArray(3).also { ColorUtils.colorToHSL(toArgb(), it) }
    hsl[1] = saturation(hsl[1]).coerceIn(0f, 1f)
    hsl[2] = lightness(hsl[2]).coerceIn(0f, 1f)
    return Color(ColorUtils.HSLToColor(hsl))
}

/** Minimum WCAG relative luminance for dark-theme [ArtworkPalette.accent] over matching gradients. */
internal const val DARK_ACCENT_MIN_LUMINANCE = 0.56f

/**
 * Raises HSL lightness (preserving hue & saturation) until the color clears [minLuminance].
 * Keeps saturated purple, indigo, blue, and red accents crisp over matching gradients.
 */
internal fun Color.liftLuminance(minLuminance: Float): Color {
    if (luminance() >= minLuminance) return this
    val hsl = FloatArray(3).also { ColorUtils.colorToHSL(toArgb(), it) }
    var lo = hsl[2]
    var hi = 0.96f
    repeat(10) {
        val mid = (lo + hi) * 0.5f
        hsl[2] = mid
        val candidate = Color(ColorUtils.HSLToColor(hsl))
        if (candidate.luminance() < minLuminance) lo = mid else hi = mid
    }
    hsl[2] = hi
    return Color(ColorUtils.HSLToColor(hsl))
}

/** Perceived brightness, used only to tell a dark theme from a light one. */
private fun Color.luminance(): Float = ColorUtils.calculateLuminance(toArgb()).toFloat()

/** Release only derived artwork data; active images and persistent caches remain intact. */
fun clearArtworkAnalysisCache() { seedCache.clear() }
