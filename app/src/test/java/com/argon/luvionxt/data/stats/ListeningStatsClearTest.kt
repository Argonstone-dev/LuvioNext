package com.argon.luvionxt.data.stats

import com.argon.luvionxt.data.LocalPlayHistory
import com.argon.luvionxt.data.model.Song
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ListeningStatsClearTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun clearAllRemovesBucketsResetsSummaryAndBumpsChanges() = runBlocking {
        val dir = tempFolder.newFolder("listening_stats_clear")
        ListeningStats.initForTesting(dir)

        val beforeRevision = ListeningStats.changes.value
        val song = Song(
            videoId = "test-track-1",
            title = "Night Drive",
            artist = "Test Artist",
            thumbnailUrl = null,
            fromAutoplay = false,
            albumName = "Test Album",
            localUri = "content://media/external/audio/media/42",
            localPath = "/storage/emulated/0/Music/night_drive.flac",
        )
        ListeningStats.record(song, playedMs = 90_000L, countsAsPlay = true)
        val beforeClear = ListeningStats.summary(ReplayPeriod.ALL_TIME)
        assertTrue(beforeClear.totalMs >= 90_000L)
        assertTrue(ListeningStats.months().isNotEmpty())
        assertTrue(dir.listFiles()?.any { it.name.endsWith(".json") } == true)

        // Create a leftover .tmp file to verify clearAll cleans temp files too.
        File(dir, "2026-01.json.tmp").writeText("{}")

        ListeningRecorder.resetSession()
        ListeningStats.clearAll()

        assertEquals(beforeRevision + 1L, ListeningStats.changes.value)
        assertTrue(ListeningStats.months().isEmpty())
        assertTrue(dir.listFiles()?.none { it.name.endsWith(".json") || it.name.endsWith(".tmp") } == true)

        val afterClear = ListeningStats.summary(ReplayPeriod.ALL_TIME)
        assertTrue(afterClear.isEmpty)
        assertEquals(0L, afterClear.totalMs)
    }

    @Test
    fun localPlayHistoryClearResetsRecentAndCounts() {
        val localSong = Song(
            videoId = "local:1",
            title = "Lossless Track",
            artist = "Local Artist",
            thumbnailUrl = null,
            fromAutoplay = false,
            localUri = "content://media/external/audio/media/99",
            localPath = "/storage/emulated/0/Music/lossless.flac",
        )
        LocalPlayHistory.recordStart(localSong)
        LocalPlayHistory.recordCountedPlay(localSong)
        assertTrue(LocalPlayHistory.recentKeys.value.isNotEmpty())
        assertTrue(LocalPlayHistory.playCounts.value.isNotEmpty())

        LocalPlayHistory.clear()

        assertTrue(LocalPlayHistory.recentKeys.value.isEmpty())
        assertTrue(LocalPlayHistory.playCounts.value.isEmpty())
    }
}
