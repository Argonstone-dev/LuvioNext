package com.argon.luvionxt.ui.screens

import com.argon.luvionxt.data.SearchTerm
import com.argon.luvionxt.data.matchesSearch
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.settings.LocalMusicSort
import com.argon.luvionxt.data.sortedForLibrary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalMusicPolishTest {
    private fun song(
        id: String,
        title: String = id,
        artist: String = "Artist",
        album: String? = null,
        path: String? = null,
        added: Long? = null,
    ) = Song(id, title, artist, null, albumName = album, localPath = path, localDateAddedSeconds = added)

    @Test fun searchIgnoresAccentsInBothDirections() {
        val accented = song("a", title = "Halo", artist = "Beyoncé")
        assertTrue(accented.matchesSearch("beyonce"))
        assertTrue(accented.matchesSearch("BEYONCÉ"))
        assertTrue(song("b", artist = "Beyonce").matchesSearch("Beyoncé"))
        assertTrue(song("c", title = "Café del Mar").matchesSearch("cafe"))
    }

    @Test fun searchStillMatchesPlainTextAndRejectsOtherSongs() {
        val plain = song("a", title = "Hello", artist = "Adele", album = "25")
        assertTrue(plain.matchesSearch("hell"))
        assertTrue(plain.matchesSearch("ADELE"))
        assertTrue(plain.matchesSearch("25"))
        assertFalse(plain.matchesSearch("goodbye"))
        assertFalse(plain.matchesSearch("   "))
    }

    @Test fun searchFindsAnUntaggedFileByItsFileName() {
        val untagged = song("u", title = "Unknown", artist = "Unknown", path = "/storage/Music/Mixes/summer-set.flac")
        assertTrue(untagged.matchesSearch("summer-set"))
        // Only the file name counts, not the folders on the way to it.
        assertFalse(untagged.matchesSearch("Mixes"))
    }

    @Test fun oneTermServesEveryRow() {
        val term = SearchTerm("  Éclat ")
        assertTrue(song("a", title = "Eclat du jour").matchesSearch(term))
        assertTrue(song("b", title = "Un éclat").matchesSearch(term))
        assertFalse(song("c", title = "Other").matchesSearch(term))
    }

    @Test fun titleOrderPlacesAccentedTitlesAmongTheirLettersOnEverySort() {
        val sameMoment = listOf(
            song("1", title = "Zebra", added = 5),
            song("2", title = "Éclat", added = 5),
            song("3", title = "Eagle", added = 5),
        )
        val expected = listOf("Eagle", "Éclat", "Zebra")
        assertEquals(expected, sameMoment.sortedForLibrary(LocalMusicSort.TITLE_ASC).map { it.title })
        assertEquals(expected, sameMoment.sortedForLibrary(LocalMusicSort.DATE_ADDED).map { it.title })
        assertEquals(expected, sameMoment.sortedForLibrary(LocalMusicSort.DATE_ADDED_OLDEST).map { it.title })
        assertEquals(expected.reversed(), sameMoment.sortedForLibrary(LocalMusicSort.TITLE_DESC).map { it.title })
    }

    @Test fun invertSelectsWhatWasNotSelected() {
        val songs = listOf(song("a"), song("b"), song("c"), song("d"))
        val state = LocalFolderState()
        state.select(songs[0])
        state.toggle(songs[2])

        state.invert(songs)

        assertEquals(setOf("b", "d"), state.selectedIds)
        assertTrue(state.selecting)
    }

    @Test fun invertingEverythingEndsSelecting() {
        val songs = listOf(song("a"), song("b"))
        val state = LocalFolderState()
        state.selectAll(songs)

        state.invert(songs)

        assertTrue(state.selectedIds.isEmpty())
        assertFalse(state.selecting)
    }
}
