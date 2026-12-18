package com.argon.luvionxt.ui.screens

import com.argon.luvionxt.data.model.KeyedMix
import com.argon.luvionxt.data.model.ShelfItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MixesGroupingTest {

    private fun mix(id: String, shown: String, english: String = shown) = KeyedMix(
        item = ShelfItem(title = shown, subtitle = "Mix", thumbnailUrl = null, videoId = null, browseId = id),
        englishTitle = english,
    )

    @Test
    fun groupMixes_separatesStationsPersonalAndOrderedMoodShelves() {
        val grouped = groupMixes(
            listOf(
                mix("m1", "Replay Mix"),
                mix("m2", "My Supermix"),
                mix("m3", "Chill Mix 2"),
                mix("m4", "Chill Supermix"),
                mix("m5", "Chill Mix 1"),
                mix("m6", "My Mix 1"),
                mix("m7", "Indie Acoustic"),
                mix("m2", "My Supermix"), // duplicate browseId
            ),
        )

        assertEquals(listOf("My Supermix", "Replay Mix"), grouped.stations.map { it.title })
        assertEquals(listOf("My Mix 1", "Indie Acoustic"), grouped.yours.map { it.title })
        assertEquals(1, grouped.moods.size)
        val chill = grouped.moods.single()
        assertEquals("chill", chill.key)
        assertEquals("Chill", chill.name)
        assertEquals(listOf("Chill Supermix", "Chill Mix 1", "Chill Mix 2"), chill.items.map { it.title })
    }

    @Test
    fun groupMixes_extractsLocalizedMoodHeadingFromNumberedTitles() {
        val grouped = groupMixes(
            listOf(
                mix("f0", "Supermix Détente", "Chill Supermix"),
                mix("f1", "Mix Détente 1", "Chill Mix 1"),
                mix("f2", "Mix Détente 2", "Chill Mix 2"),
            ),
        )

        assertTrue(grouped.stations.isEmpty())
        assertTrue(grouped.yours.isEmpty())
        assertEquals("Mix Détente", grouped.moods.single().name)
    }

    @Test
    fun groupMixes_handlesOverflowNumbersWithoutThrowing() {
        val grouped = groupMixes(
            listOf(
                mix("m1", "Chill Mix 999999999999999"),
                mix("m2", "Chill Mix 1"),
            ),
        )
        val chill = grouped.moods.single()
        assertEquals(listOf("Chill Mix 1", "Chill Mix 999999999999999"), chill.items.map { it.title })
    }
}
