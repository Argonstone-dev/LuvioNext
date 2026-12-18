package com.argon.luvionxt.data.spotify

import android.content.SharedPreferences
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.ui.components.buildReorderEntries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LocalPlaylistStoreReorderTest {

    private lateinit var prefs: FakeSharedPreferences

    @Before
    fun setUp() {
        prefs = FakeSharedPreferences()
        LocalPlaylistStore.initForTesting(prefs)
    }

    private fun song(id: String, title: String = "Track $id") = Song(
        videoId = id,
        title = title,
        artist = "Artist",
        thumbnailUrl = null,
        fromAutoplay = false,
    )

    @Test
    fun reorderUpdatesOrderAndPersists() {
        val a = song("a")
        val b = song("b")
        val c = song("c")
        val created = LocalPlaylistStore.savePlaylist("Imported", listOf(a, b, c))
        val writesBefore = prefs.applyCount

        val reordered = listOf(c, a, b)
        assertTrue(LocalPlaylistStore.reorder(created.browseId, reordered, originalSnapshot = listOf(a, b, c)))
        assertEquals(listOf("c", "a", "b"), LocalPlaylistStore.getPlaylist(created.browseId)?.songs?.map { it.videoId })
        assertTrue("Expected reorder to persist to SharedPreferences", prefs.applyCount > writesBefore)
    }

    @Test
    fun reorderPreservesDuplicateVideoIds() {
        val a1 = song("a", "Track A")
        val b = song("b", "Track B")
        val a2 = song("a", "Track A")
        val created = LocalPlaylistStore.savePlaylist("Dupes", listOf(a1, b, a2))

        val reordered = listOf(b, a1, a2)
        assertTrue(LocalPlaylistStore.reorder(created.browseId, reordered, originalSnapshot = listOf(a1, b, a2)))
        assertEquals(listOf("b", "a", "a"), LocalPlaylistStore.getPlaylist(created.browseId)?.songs?.map { it.videoId })

        // Dropping a duplicate row must be rejected.
        assertFalse(LocalPlaylistStore.reorder(created.browseId, listOf(b, a1), originalSnapshot = reordered))
        assertEquals(listOf("b", "a", "a"), LocalPlaylistStore.getPlaylist(created.browseId)?.songs?.map { it.videoId })
    }

    @Test
    fun reorderRejectsStaleOriginalSnapshot() {
        val a = song("a")
        val b = song("b")
        val c = song("c")
        val created = LocalPlaylistStore.savePlaylist("Concurrent", listOf(a, b, c))

        // Simulate a concurrent removal while the reorder screen was open.
        LocalPlaylistStore.removeSong(created.browseId, b)
        assertEquals(listOf("a", "c"), LocalPlaylistStore.getPlaylist(created.browseId)?.songs?.map { it.videoId })

        // Attempting to save using the stale 3-song snapshot must fail without clobbering.
        assertFalse(LocalPlaylistStore.reorder(created.browseId, listOf(c, b, a), originalSnapshot = listOf(a, b, c)))
        assertEquals(listOf("a", "c"), LocalPlaylistStore.getPlaylist(created.browseId)?.songs?.map { it.videoId })
    }

    @Test
    fun reorderReturnsFalseForDeletedOrUnknownPlaylist() {
        val a = song("a")
        val b = song("b")
        val created = LocalPlaylistStore.savePlaylist("Temp", listOf(a, b))
        assertTrue(LocalPlaylistStore.isImportedPlaylist(created.browseId))

        LocalPlaylistStore.deletePlaylist(created.browseId)
        assertTrue(LocalPlaylistStore.isImportedPlaylist(created.browseId))
        assertFalse(LocalPlaylistStore.reorder(created.browseId, listOf(b, a), originalSnapshot = listOf(a, b)))
    }

    @Test
    fun buildReorderEntriesAssignsUniqueKeysForDuplicateTracks() {
        val a1 = song("a", "Track A")
        val b = song("b", "Track B")
        val a2 = song("a", "Track A")
        val entries = buildReorderEntries(listOf(a1, b, a2))

        assertEquals(listOf("a", "b", "a#2"), entries.map { it.key })
        assertEquals(listOf(a1, b, a2), entries.map { it.song })
    }

    private class FakeSharedPreferences : SharedPreferences {
        private val data = mutableMapOf<String, Any?>()
        var applyCount: Int = 0
            private set

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (data[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = key in data
        override fun edit(): SharedPreferences.Editor = Editor(this)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        private class Editor(private val prefs: FakeSharedPreferences) : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private val removed = mutableSetOf<String>()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor {
                if (key != null) pending[key] = values?.toSet()
                return this
            }

            override fun putInt(key: String?, value: Int): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun putLong(key: String?, value: Long): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun remove(key: String?): SharedPreferences.Editor {
                if (key != null) removed += key
                return this
            }

            override fun clear(): SharedPreferences.Editor {
                clearAll = true
                return this
            }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                prefs.applyCount++
                if (clearAll) prefs.data.clear()
                removed.forEach { prefs.data.remove(it) }
                prefs.data.putAll(pending)
            }
        }
    }
}
