package com.argon.luvionxt.playback

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * The shape of one filter in [EqLayout].
 *
 * Shelves rather than bells at the two ends of the manual tab: a bell centred
 * at 60 Hz leaves 40 Hz almost untouched, so "turn the bass up" doesn't turn up
 * the part of the bass people mean. A shelf lifts everything below its corner,
 * which is what the bottom slider is asked for, and the same argument upside
 * down applies to 14 kHz.
 */
enum class FilterKind { BELL, LOW_SHELF, HIGH_SHELF }

/** A slot's fixed identity: its shape and where on the spectrum it sits. */
class FilterSlot(val kind: FilterKind, val frequencyHz: Float)

/**
 * Every filter either tab can ask for, in one fixed list.
 *
 * Both tabs drive the *same* ten slots, and a slot the current tab doesn't use
 * is held at 0 dB rather than removed. That costs nothing — a section at 0 dB
 * is skipped outright by [EqualizerProcessor] — and it buys the thing that
 * matters: the set of running filters never changes shape, so switching tab or
 * preset is a gain change like any other and glides silently. Rebuilding the
 * cascade instead would drop filter state on the floor mid-signal, which is a
 * click every time.
 */
object EqLayout {

    /** Legacy 7-band centers used before the 12-band upgrade, for acoustic curve migration. */
    val LEGACY_7_BANDS_HZ = floatArrayOf(60f, 150f, 400f, 1_000f, 2_500f, 6_000f, 14_000f)

    /**
     * Twelve logarithmically spaced centres (~0.82 octaves per step from 31 Hz to 16 kHz)
     * so adjacent bands sum cleanly without treble pile-up.
     */
    val MANUAL_BANDS_HZ = floatArrayOf(
        31f, 55f, 100f, 175f, 315f, 560f, 1_000f, 1_800f, 3_200f, 5_600f, 10_000f, 16_000f,
    )

    /**
     * Calibrated bell Q for ~0.82-octave band spacing so setting all 12 sliders equally
     * yields a flat summed response within ±1.5 dB of the slider value across centers and midpoints.
     */
    const val MANUAL_Q = 2.95f

    /** Slightly wider Q on the two bells adjacent to the low/high shelves so shelf corners sum flat. */
    const val MANUAL_EDGE_BELL_Q = 1.75f

    /** Butterworth Q for the low/high end shelves so they stay flat without resonant overshoot. */
    const val MANUAL_SHELF_Q = 0.707f

    /** Slots 0..11: the 12-band manual tab. */
    const val MANUAL_FIRST = 0
    const val MANUAL_COUNT = 12

    /** Slots 12..14: the tone pad's tilt pair and its mid contour. */
    const val TONE_LOW = 12
    const val TONE_MID = 13
    const val TONE_HIGH = 14

    const val SLOTS = 15

    val slots: List<FilterSlot> = buildList {
        MANUAL_BANDS_HZ.forEachIndexed { index, hz ->
            val kind = when (index) {
                0 -> FilterKind.LOW_SHELF
                MANUAL_BANDS_HZ.lastIndex -> FilterKind.HIGH_SHELF
                else -> FilterKind.BELL
            }
            add(FilterSlot(kind, hz))
        }
        add(FilterSlot(FilterKind.LOW_SHELF, 250f))
        add(FilterSlot(FilterKind.BELL, 1_000f))
        add(FilterSlot(FilterKind.HIGH_SHELF, 4_000f))
    }

    /** How far a manual slider or preamp travels either way. */
    const val MANUAL_RANGE_DB = 12f
    const val PREAMP_RANGE_DB = 12f

    /** How far the tone pad travels on each axis, in whole steps. */
    const val TONE_STEPS = 5

    /** Decibels per step of the pad, so a corner is ±6 dB. */
    const val TONE_DB_PER_STEP = 1.2f

    /** Frequency of the tone pad's tilt pair, for the UI to describe. */
    val TONE_TILT_HZ = floatArrayOf(250f, 4_000f)
}

/**
 * A tuning, rendered: what every slot in [EqLayout] is set to right now.
 *
 * Gains and Qs both, because Broad/Focused moves Q while the pad stays put —
 * see [toneCurve].
 */
class EqCurve(
    val gainsDb: FloatArray,
    val qs: FloatArray,
    /**
     * Make-up attenuation, always at or below zero: half of however far the
     * curve's loudest point was pushed up.
     *
     * Half rather than all of it. Taking the whole boost back assumes the
     * music has full-scale content sitting exactly on the boosted frequency,
     * which almost nothing does, and the price of that assumption was every
     * boost reading as "the track got quieter" — a +6 dB bass lift left the
     * bass where it was and turned everything else down 6 dB. The overs the
     * remaining half lets through are rare and brief, and [PeakLimiter] takes
     * them instead.
     */
    val preampDb: Float,
) {
    companion object {
        val FLAT = of(FloatArray(EqLayout.SLOTS), FloatArray(EqLayout.SLOTS) { 0.707f })

        /** Builds a curve and works out the attenuation it needs. */
        fun of(gainsDb: FloatArray, qs: FloatArray): EqCurve =
            EqCurve(gainsDb, qs, preampFor(gainsDb, qs))
    }
}

private fun sanitizeDb(value: Float, range: Float): Float =
    if (!value.isFinite()) 0f else value.coerceIn(-range, range)

/**
 * Log-frequency interpolates a saved curve from legacy 7-band storage (or any shorter/longer
 * backup) onto [EqLayout.MANUAL_BANDS_HZ] so existing listeners keep their EQ shape intact.
 */
fun migrateEqualizerBands(saved: List<Float>): List<Float> {
    if (saved.isEmpty()) return List(EqLayout.MANUAL_COUNT) { 0f }
    if (saved.size == EqLayout.MANUAL_COUNT) {
        return saved.map { sanitizeDb(it, EqLayout.MANUAL_RANGE_DB) }
    }
    if (saved.size == EqLayout.LEGACY_7_BANDS_HZ.size) {
        val cleanSaved = saved.map { sanitizeDb(it, EqLayout.MANUAL_RANGE_DB) }
        val oldLog = EqLayout.LEGACY_7_BANDS_HZ.map { log10(it.toDouble()) }
        return EqLayout.MANUAL_BANDS_HZ.map { targetHz ->
            val x = log10(targetHz.toDouble())
            val raw = when {
                x <= oldLog.first() -> cleanSaved.first()
                x >= oldLog.last() -> cleanSaved.last()
                else -> {
                    var i = 0
                    while (i < oldLog.lastIndex - 1 && x > oldLog[i + 1]) i++
                    val span = (oldLog[i + 1] - oldLog[i]).coerceAtLeast(1e-6)
                    val t = ((x - oldLog[i]) / span).toFloat().coerceIn(0f, 1f)
                    cleanSaved[i] + (cleanSaved[i + 1] - cleanSaved[i]) * t
                }
            }
            val snapped = kotlin.math.round(raw * 2f) / 2f
            sanitizeDb(snapped, EqLayout.MANUAL_RANGE_DB)
        }
    }
    return List(EqLayout.MANUAL_COUNT) {
        sanitizeDb(saved.getOrElse(it) { 0f }, EqLayout.MANUAL_RANGE_DB)
    }
}

/** The twelve sliders (plus optional manual/auto preamp), as a curve. Tone-pad slots stay flat. */
fun manualCurve(
    bandsDb: List<Float>,
    manualPreampDb: Float = 0f,
    autoPreamp: Boolean = true,
): EqCurve {
    val gains = FloatArray(EqLayout.SLOTS)
    val qs = FloatArray(EqLayout.SLOTS) { 0.707f }
    for (band in 0 until EqLayout.MANUAL_COUNT) {
        val slot = EqLayout.MANUAL_FIRST + band
        gains[slot] = sanitizeDb(bandsDb.getOrElse(band) { 0f }, EqLayout.MANUAL_RANGE_DB)
        qs[slot] = when {
            EqLayout.slots[slot].kind != FilterKind.BELL -> EqLayout.MANUAL_SHELF_Q
            band == 1 || band == EqLayout.MANUAL_COUNT - 2 -> EqLayout.MANUAL_EDGE_BELL_Q
            else -> EqLayout.MANUAL_Q
        }
    }
    val userPreamp = sanitizeDb(manualPreampDb, EqLayout.PREAMP_RANGE_DB)
    val effectivePreamp = if (autoPreamp) {
        (preampFor(gains, qs) + userPreamp).coerceIn(-EqLayout.PREAMP_RANGE_DB * 2f, EqLayout.PREAMP_RANGE_DB)
    } else {
        userPreamp
    }
    return EqCurve(gains, qs, effectivePreamp)
}

/**
 * The tone pad, as a curve. Slots the manual tab owns stay flat.
 *
 * [x] tilts: left is warm (low shelf up, high shelf down), right is bright, and
 * the two move by the same amount in opposite directions so the middle of the
 * spectrum — where most of a mix lives — keeps its level whichever way the puck
 * goes. [y] is the contour: down scoops the mids into a V, up pushes them
 * forward.
 *
 * [focused] narrows all three. Apple describes the two settings as wider ranges
 * with a richer sound against specific ranges with less distraction, which is a
 * description of bandwidth and nothing else, so that is the only thing it
 * changes.
 */
fun toneCurve(x: Int, y: Int, focused: Boolean): EqCurve {
    val gains = FloatArray(EqLayout.SLOTS)
    val qs = FloatArray(EqLayout.SLOTS) { 0.707f }
    val steps = EqLayout.TONE_STEPS
    val tilt = x.coerceIn(-steps, steps) * EqLayout.TONE_DB_PER_STEP
    val contour = y.coerceIn(-steps, steps) * EqLayout.TONE_DB_PER_STEP

    gains[EqLayout.TONE_LOW] = -tilt
    gains[EqLayout.TONE_HIGH] = tilt
    gains[EqLayout.TONE_MID] = contour

    val shelfQ = if (focused) 0.9f else 0.5f
    val bellQ = if (focused) 2.2f else 0.7f
    qs[EqLayout.TONE_LOW] = shelfQ
    qs[EqLayout.TONE_HIGH] = shelfQ
    qs[EqLayout.TONE_MID] = bellQ
    return EqCurve.of(gains, qs)
}

/**
 * How far down the curve is pulled: [MAKEUP_FRACTION] of its peak boost.
 *
 * Taking the largest single band gain would under-read it: the bands overlap,
 * so two neighbours at +6 dB are worth more than +6 dB between them. This walks
 * the summed response instead — magnitudes multiply through a cascade, so
 * decibels add — and takes its actual peak. Runs on whoever changed the
 * setting, never on the audio thread.
 */
private fun preampFor(gainsDb: FloatArray, qs: FloatArray): Float {
    var peak = 0f
    for (point in 0 until RESPONSE_POINTS) {
        val hz = responseFrequency(point)
        var sum = 0f
        for (slot in 0 until EqLayout.SLOTS) {
            sum += sectionGainDb(EqLayout.slots[slot], gainsDb[slot], qs[slot], hz)
        }
        if (sum > peak) peak = sum
    }
    return -peak * MAKEUP_FRACTION
}

/** Log-spaced across the audible band: 20 Hz to 20 kHz. */
private fun responseFrequency(point: Int): Float {
    val fraction = point.toDouble() / (RESPONSE_POINTS - 1)
    return (20.0 * (1_000.0).pow(fraction)).toFloat()
}

/**
 * One section's contribution at [hz], in decibels.
 *
 * The analog prototypes these are the magnitudes of are exactly what
 * [EqualizerProcessor]'s state-variable mixes realise — the bilinear transform
 * only bends the frequency axis near Nyquist, which is nowhere near where a
 * peak worth attenuating for lands.
 */
internal fun sectionGainDb(slot: FilterSlot, gainDb: Float, q: Float, hz: Float): Float {
    if (abs(gainDb) < 0.01f) return 0f
    val a = 10.0.pow(gainDb / 40.0)
    val a2 = a * a
    val x = (hz / slot.frequencyHz).toDouble()
    val x2 = x * x
    val qq = (q * q).toDouble()
    val magnitude = when (slot.kind) {
        FilterKind.BELL -> {
            val flat = (1 - x2) * (1 - x2)
            sqrt((flat + x2 * a2 / qq) / (flat + x2 / (a2 * qq)))
        }
        FilterKind.LOW_SHELF -> {
            val common = x2 * a / qq
            a * sqrt(((a - x2) * (a - x2) + common) / ((1 - a * x2) * (1 - a * x2) + common))
        }
        FilterKind.HIGH_SHELF -> {
            val common = x2 * a / qq
            a * sqrt(((1 - a * x2) * (1 - a * x2) + common) / ((a - x2) * (a - x2) + common))
        }
    }
    return (20.0 * log10(magnitude)).toFloat()
}

/** How much of a curve's peak boost [preampFor] takes back; [PeakLimiter] covers the rest. */
private const val MAKEUP_FRACTION = 0.5f

/** Enough to find the peak of a curve this smooth without wasting time on it. */
private const val RESPONSE_POINTS = 96
