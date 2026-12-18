package com.argon.luvionxt.playback.output

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerRebuilderTest {
    private class Player(var queue: List<String> = emptyList(), var playWhenReady: Boolean = false) {
        var released = false
    }

    private class FakeHost : PlayerRebuilder.Host<Player, String> {
        var active = Player(listOf("a", "b"), playWhenReady = true)
        private var retiring: Player? = null
        var direct = false
        var failures = mutableSetOf<String>()
        val steps = mutableListOf<String>()
        var duringWait: () -> Unit = {}

        private fun step(name: String) {
            steps += name
            if (failures.remove(name)) error("$name failed")
        }

        override fun activePlayer(): Player {
            retiring = active
            return active
        }
        override fun isReadable(player: Player) = !player.released
        override fun capture(player: Player) =
            PlayerRebuilder.Snapshot(player.queue, 0, 1_000L, player.playWhenReady, 0)
        override fun detach(player: Player) {
            step("detach")
            player.playWhenReady = false
        }
        override fun leavingDirect() = direct
        override fun releaseOld() {
            step("release")
            retiring?.released = true
        }
        override suspend fun awaitNormalOutput() {
            step("wait")
            duringWait()
        }
        override fun build(afterDirect: Boolean): Player {
            step("build")
            return Player().also { active = it }
        }
        override fun restore(player: Player, snapshot: PlayerRebuilder.Snapshot<String>) {
            step("restore")
            player.queue = snapshot.items
        }
        var duringRoute: () -> Unit = {}
        override fun applyRoute() {
            step("route")
            duringRoute()
        }
        override fun start(player: Player, playWhenReady: Boolean) {
            step("start")
            player.playWhenReady = playWhenReady
        }
    }

    private val host = FakeHost()
    private val rebuilder = PlayerRebuilder(host)

    @Test
    fun theOldPlayerIsReleasedAfterTheNewOneIsInPlace() = runTest {
        rebuilder.rebuild()
        assertEquals(listOf("detach", "build", "restore", "release", "route", "start"), host.steps)
        assertEquals(listOf("a", "b"), host.active.queue)
        assertTrue(host.active.playWhenReady)
        assertFalse(rebuilder.isBusy)
    }

    @Test
    fun leavingDirectUsbReleasesAndWaitsBeforeBuilding() = runTest {
        host.direct = true
        rebuilder.rebuild()
        assertEquals(listOf("detach", "release", "wait", "build", "restore", "route", "start"), host.steps)
    }

    @Test
    fun aPausePressedDuringTheRebuildWins() = runTest {
        host.direct = true
        host.duringWait = {
            assertTrue(rebuilder.isRunning)
            rebuilder.onPlayIntent(false)
        }
        rebuilder.rebuild()
        assertFalse(host.active.playWhenReady)
        // Outside a rebuild a press goes to the player itself and is not kept.
        rebuilder.onPlayIntent(false)
        host.active.playWhenReady = true
        host.duringWait = {}
        rebuilder.rebuild()
        assertTrue(host.active.playWhenReady)
    }

    @Test
    fun aPauseBroughtOnByTheNewRouteWins() = runTest {
        host.duringRoute = { rebuilder.onPlayIntent(false) }
        rebuilder.rebuild()
        assertFalse(host.active.playWhenReady)
    }

    @Test
    fun aRetryRestoresWhatTheFirstAttemptSawWhenItsPlayersAreGone() = runTest {
        for (failing in listOf("build", "restore")) {
            val fake = FakeHost().apply { direct = true; failures = mutableSetOf(failing) }
            val under = PlayerRebuilder(fake)
            runCatching { under.rebuild() }
            assertTrue(under.isBusy)
            assertFalse(under.isRunning)
            under.rebuild()
            assertEquals(failing, listOf("a", "b"), fake.active.queue)
            assertTrue(failing, fake.active.playWhenReady)
            assertFalse(under.isBusy)
        }
    }

    @Test
    fun aRetryFollowsTheQueueOfAPlayerStillAlive() = runTest {
        host.failures = mutableSetOf("build")
        runCatching { rebuilder.rebuild() }
        host.active.queue = emptyList()
        rebuilder.rebuild()
        assertEquals(emptyList<String>(), host.active.queue)
        // The choice to play survives the pause the first attempt made.
        assertTrue(host.active.playWhenReady)
    }
}
