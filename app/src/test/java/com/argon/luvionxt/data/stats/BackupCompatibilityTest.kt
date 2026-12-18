package com.argon.luvionxt.data.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCompatibilityTest {

    @Test
    fun `rechord backup round-trips new settings and local view prefs`() {
        val original = Backup.BackupFile(
            versionName = "1.20.0",
            exportedAt = "2026-12-12T00:00:00Z",
            settings = mapOf(
                "replaygain_mode" to Backup.PrefValue.of("SMART")!!,
                "replaygain_preamp_db" to Backup.PrefValue.of(2.5f)!!,
                "playback_fade_ms" to Backup.PrefValue.of(350)!!,
                "continue_next_album" to Backup.PrefValue.of(true)!!,
                "app_mode" to Backup.PrefValue.of("LOCAL_ONLY")!!,
                "local_music_layout" to Backup.PrefValue.of("HUB")!!,
                "equalizer_limiter" to Backup.PrefValue.of(true)!!,
                "local_hub_hidden_categories" to Backup.PrefValue.of(setOf("FOLDERS", "GENRES"))!!,
            ),
            localViewPrefs = mapOf(
                "scroll_style" to Backup.PrefValue.of("BAR")!!,
            ),
        )
        val encoded = Backup.encodeBackup(original)
        val decoded = Backup.decodeBackup(encoded)

        assertEquals("rechord", decoded.app)
        assertEquals(1, decoded.version)
        assertEquals("SMART", decoded.settings["replaygain_mode"]?.decoded())
        assertEquals(2.5f, decoded.settings["replaygain_preamp_db"]?.decoded())
        assertEquals(350, decoded.settings["playback_fade_ms"]?.decoded())
        assertEquals(true, decoded.settings["continue_next_album"]?.decoded())
        assertEquals("LOCAL_ONLY", decoded.settings["app_mode"]?.decoded())
        assertEquals(setOf("FOLDERS", "GENRES"), decoded.settings["local_hub_hidden_categories"]?.decoded())
        assertEquals("BAR", decoded.localViewPrefs["scroll_style"]?.decoded())
    }

    @Test
    fun `imports bitchord and other fork backups cleanly`() {
        val bitchordJson = """
            {
              "app": "bitchord",
              "version": 1,
              "versionName": "1.10.1",
              "exportedAt": "2026-10-01T12:00:00Z",
              "settings": {
                "theme_mode": { "type": "string", "value": "AMOLED" },
                "equalizer_enabled": { "type": "bool", "value": "true" }
              },
              "listening": []
            }
        """.trimIndent()
        val bitchord = Backup.decodeBackup(bitchordJson)
        assertEquals("bitchord", bitchord.app)
        assertEquals("AMOLED", bitchord.settings["theme_mode"]?.decoded())
        assertTrue(bitchord.localViewPrefs.isEmpty())

        val forkJson = """
            {
              "app": "auris",
              "version": 1,
              "versionName": "1.12.0",
              "settings": {
                "crossfade_seconds": { "type": "int", "value": "4" }
              },
              "unknownForkField": true
            }
        """.trimIndent()
        val fork = Backup.decodeBackup(forkJson)
        assertEquals("auris", fork.app)
        assertEquals(4, fork.settings["crossfade_seconds"]?.decoded())
    }

    @Test
    fun `rejects unrelated json and future schema versions`() {
        val unrelated = runCatching { Backup.decodeBackup("""{"hello": "world"}""") }
        assertTrue(unrelated.isFailure)

        val future = runCatching {
            Backup.decodeBackup("""{"app": "rechord", "version": 99, "settings": {"a": {"type": "bool", "value": "true"}}}""")
        }
        assertTrue(future.isFailure)
    }
}
