package com.argon.luvionxt.data

import com.argon.luvionxt.data.model.CARD_ART_PX
import com.argon.luvionxt.data.model.HEADER_ART_PX
import com.argon.luvionxt.data.model.NOTIFICATION_ART_PX
import com.argon.luvionxt.data.model.ROW_ART_PX
import com.argon.luvionxt.data.model.playerArtPx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalArtworkSizeTest {
    @Test
    fun rowsAndCardsUseTheThumbnail() {
        listOf(ROW_ART_PX, CARD_ART_PX).forEach { assertTrue(LocalArtwork.usesThumbnail(it, it)) }
    }

    @Test
    fun playerHeadersAndNotificationReadTheFullCover() {
        listOf(NOTIFICATION_ART_PX, playerArtPx(360f, 1f), playerArtPx(360f, 2f), HEADER_ART_PX, playerArtPx(360f, 4f)).forEach {
            assertFalse("$it", LocalArtwork.usesThumbnail(it, it))
        }
        assertFalse("original size", LocalArtwork.usesThumbnail(null, null))
    }

    @Test
    fun cacheKeySeparatesThumbnailsFromFullCoversAppWide() {
        val url = "localcover:r3:1:2:|embedded%3Acontent%3A%2F%2F1"
        assertEquals("$url#thumb", LocalArtwork.cacheKey(url, CARD_ART_PX, CARD_ART_PX))
        assertEquals("$url#thumb", LocalArtwork.cacheKey(url, ROW_ART_PX, ROW_ART_PX))
        assertEquals("$url#full", LocalArtwork.cacheKey(url, HEADER_ART_PX, HEADER_ART_PX))
        assertEquals("$url#full", LocalArtwork.cacheKey(url, null, null))
        assertEquals(null, LocalArtwork.cacheKey("https://example.com/art.jpg", CARD_ART_PX, CARD_ART_PX))
    }
}
