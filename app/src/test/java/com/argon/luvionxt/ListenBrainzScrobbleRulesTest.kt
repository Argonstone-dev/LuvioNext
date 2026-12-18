package com.argon.luvionxt

import com.argon.luvionxt.data.scrobbling.ListenBrainzManager
import com.argon.luvionxt.data.scrobbling.PendingScrobble
import com.argon.luvionxt.data.scrobbling.ScrobbleDelivery
import com.argon.luvionxt.data.scrobbling.ScrobbleOutbox
import com.argon.luvionxt.data.scrobbling.ScrobbleProvider
import com.argon.luvionxt.data.scrobbling.ScrobbleStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenBrainzScrobbleRulesTest {

    private class FakeStore(var text: String? = null) : ScrobbleStore {
        override fun read(): String? = text
        override fun write(text: String) {
            this.text = text
        }
    }

    @Test
    fun `natural track end always qualifies as a listen`() {
        assertTrue(ListenBrainzManager.qualifiesAsListen(ended = true, playedMs = 0L, durationMs = 200_000L))
        assertTrue(ListenBrainzManager.qualifiesAsListen(ended = true, playedMs = 5_000L, durationMs = null))
    }

    @Test
    fun `track skipped at or after 50 percent qualifies`() {
        assertTrue(ListenBrainzManager.qualifiesAsListen(ended = false, playedMs = 90_000L, durationMs = 180_000L))
        assertTrue(ListenBrainzManager.qualifiesAsListen(ended = false, playedMs = 120_000L, durationMs = 180_000L))
    }

    @Test
    fun `track skipped before 50 percent and under 4 minutes does not qualify`() {
        assertFalse(ListenBrainzManager.qualifiesAsListen(ended = false, playedMs = 89_999L, durationMs = 180_000L))
        assertFalse(ListenBrainzManager.qualifiesAsListen(ended = false, playedMs = 10_000L, durationMs = 200_000L))
        assertFalse(ListenBrainzManager.qualifiesAsListen(ended = false, playedMs = 0L, durationMs = 180_000L))
    }

    @Test
    fun `long track qualifies at 4 minutes even before 50 percent`() {
        val twelveMinutesMs = 12 * 60 * 1_000L
        assertFalse(ListenBrainzManager.qualifiesAsListen(ended = false, playedMs = 239_999L, durationMs = twelveMinutesMs))
        assertTrue(ListenBrainzManager.qualifiesAsListen(ended = false, playedMs = 240_000L, durationMs = twelveMinutesMs))
    }

    @Test
    fun `unknown duration requires 4 minutes unless naturally ended`() {
        assertFalse(ListenBrainzManager.qualifiesAsListen(ended = false, playedMs = 180_000L, durationMs = null))
        assertFalse(ListenBrainzManager.qualifiesAsListen(ended = false, playedMs = 180_000L, durationMs = 0L))
        assertTrue(ListenBrainzManager.qualifiesAsListen(ended = false, playedMs = 240_000L, durationMs = null))
    }

    @Test
    fun `pausing retains queued listens while sign out clears them`() =
        runTest {
            val outbox = ScrobbleOutbox(
                store = FakeStore(),
                clock = { 1_000L },
                jitter = { 0L },
            )
            val account = "listenbrainz:abc123"
            outbox.enqueue(
                PendingScrobble(
                    provider = ScrobbleProvider.LISTENBRAINZ,
                    account = account,
                    artist = "Artist",
                    track = "Song 1",
                    album = "Album",
                    durationSeconds = 200,
                    timestampSeconds = 1_700_000_000L,
                    listenedAtSeconds = 1_700_000_000L,
                    startMs = 1_700_000_000_000L,
                    endMs = 1_700_000_200_000L,
                ),
            )

            // Paused: token still signed in, so retainAccounts keeps the row while nothing is drained.
            outbox.retainAccounts(setOf(account))
            assertEquals(1, outbox.pendingCount())

            // Re-enabled: drain delivers the preserved listen.
            val result = outbox.drain(setOf(account)) { ScrobbleDelivery.Sent }
            assertEquals(1, result.sent)
            assertEquals(0, outbox.pendingCount())

            // Sign out: empty retainedAccounts drops stale rows.
            outbox.enqueue(
                PendingScrobble(
                    provider = ScrobbleProvider.LISTENBRAINZ,
                    account = account,
                    artist = "Artist",
                    track = "Song 2",
                    album = "Album",
                    durationSeconds = 200,
                    timestampSeconds = 1_700_000_300L,
                    listenedAtSeconds = 1_700_000_300L,
                    startMs = 1_700_000_300_000L,
                    endMs = 1_700_000_500_000L,
                ),
            )
            outbox.retainAccounts(emptySet())
            assertEquals(0, outbox.pendingCount())
        }
}
