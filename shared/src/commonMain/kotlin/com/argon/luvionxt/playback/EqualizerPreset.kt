package com.argon.luvionxt.playback

/** A user-saved custom equalizer preset (12 bands + manual preamp). */
data class CustomEqualizerPreset(
    val id: String,
    val name: String,
    val bandsDb: List<Float>,
    val preampDb: Float = 0f,
) {
    fun matches(bands: List<Float>, preamp: Float): Boolean =
        bandsDb.size == bands.size &&
            kotlin.math.abs(preampDb - preamp) < 0.05f &&
            bandsDb.indices.all { kotlin.math.abs(bandsDb[it] - bands[it]) < 0.05f }
}

/**
 * The manual tab's starting points, one gain per centre in
 * [EqLayout.MANUAL_BANDS_HZ] (31, 62, 125, 250, 500, 1k, 2k, 4k, 6k, 8k, 12k, 16k Hz).
 */
enum class EqualizerPreset(vararg val bandsDb: Float) {
    FLAT(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
    ACOUSTIC(3f, 2.5f, 1.5f, 1f, 0f, 1.5f, 2f, 2.5f, 2f, 2f, 1.5f, 1f),
    BASS_BOOST(6f, 5.5f, 4f, 2.5f, 1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
    BASS_CUT(-6f, -5.5f, -4f, -2.5f, -1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
    VOCAL(-3f, -2.5f, -1.5f, 0f, 1.5f, 3.5f, 3.5f, 2.5f, 1.5f, 0.5f, -0.5f, -1f),
    TREBLE_BOOST(0f, 0f, 0f, 0f, 0f, 0f, 1f, 2f, 3f, 4f, 4.5f, 5f),
    TREBLE_CUT(0f, 0f, 0f, 0f, 0f, 0f, -1f, -2f, -3f, -4f, -4.5f, -5f),
    LOUDNESS(6f, 5f, 3.5f, 1.5f, 0f, -1.5f, -1.5f, 0f, 1.5f, 3f, 4f, 5f),
    SPOKEN_WORD(-5f, -4.5f, -2.5f, 0f, 2f, 4f, 3.5f, 2.5f, 1.5f, 0f, -1.5f, -2.5f),
    ELECTRONIC(5.5f, 4.5f, 3f, 0.5f, -1f, 0f, 0.5f, 1.5f, 2.5f, 3.5f, 4f, 4f),
    ROCK(4.5f, 3.5f, 2.5f, 0.5f, -1f, -1.5f, 0f, 1.5f, 2.5f, 3f, 3.5f, 3.5f),
    HIP_HOP(6f, 5.5f, 4f, 2f, 0f, -1f, 0f, 1f, 2f, 2.5f, 2.5f, 2.5f),
    JAZZ(3f, 2.5f, 1.5f, 0.5f, 0f, 1f, 1.5f, 1.5f, 2f, 2f, 2.5f, 2.5f),
    CLASSICAL(3f, 2.5f, 2f, 1f, 0f, 0f, 0.5f, 1.5f, 2f, 2.5f, 3f, 3f),
    SMALL_SPEAKERS(5f, 4.5f, 4f, 3f, 1.5f, 0.5f, 0f, -0.5f, -1f, -1.5f, -2f, -2f),
    LATE_NIGHT(3f, 2.5f, 1f, 0.5f, 0f, 1.5f, 1.5f, 0.5f, -0.5f, -1.5f, -2.5f, -3f),
    CUSTOM,
    ;

    val bands: List<Float> get() = bandsDb.toList()

    companion object {
        /**
         * The preset whose curve these bands are, or [CUSTOM] if they are
         * nobody's. Lets a restored backup name what it restored, and lets a
         * slider dragged back to where it started stop saying "Custom".
         */
        fun matching(bandsDb: List<Float>): EqualizerPreset = entries.firstOrNull { preset ->
            preset != CUSTOM && preset.bandsDb.size == bandsDb.size &&
                preset.bandsDb.indices.all { kotlin.math.abs(preset.bandsDb[it] - bandsDb[it]) < 0.05f }
        } ?: CUSTOM
    }
}
