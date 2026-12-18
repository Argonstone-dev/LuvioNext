package com.argon.luvionxt.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkPaletteTest {
    @Test
    fun grayscaleDoesNotAcquireTheDefaultRedHue() {
        assertEquals(0f, adaptedArtworkSaturation(0f, minimum = 0.20f, maximum = 0.62f), 0f)
        assertEquals(0f, adaptedArtworkSaturation(0f, minimum = 0.55f, maximum = 1f), 0f)
    }

    @Test
    fun nearlyNeutralArtworkKeepsItsSubtleSaturation() {
        assertEquals(0.08f, adaptedArtworkSaturation(0.08f, minimum = 0.20f, maximum = 0.62f), 0f)
    }

    @Test
    fun genuinelyChromaticArtworkIsStillStrengthenedAndCapped() {
        assertEquals(0.55f, adaptedArtworkSaturation(0.25f, minimum = 0.55f, maximum = 1f), 0f)
        assertEquals(0.62f, adaptedArtworkSaturation(0.90f, minimum = 0.20f, maximum = 0.62f), 0f)
    }

    @Test
    fun darkAccentLiftClearsMinimumLuminanceForSaturatedHues() {
        val darkHues = listOf(
            Color(0xFF7B3FE4), // saturated purple
            Color(0xFF3F51B5), // indigo
            Color(0xFF1E40AF), // deep blue
            Color(0xFFD32F2F), // crimson red
        )
        for (color in darkHues) {
            val lifted = color.liftLuminance(DARK_ACCENT_MIN_LUMINANCE)
            assertTrue(
                "Expected luminance >= $DARK_ACCENT_MIN_LUMINANCE for $color, got ${lifted.luminance()}",
                lifted.luminance() >= DARK_ACCENT_MIN_LUMINANCE - 0.01f,
            )
        }
    }
}
