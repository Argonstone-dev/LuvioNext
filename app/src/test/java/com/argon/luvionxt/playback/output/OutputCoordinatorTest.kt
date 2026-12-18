package com.argon.luvionxt.playback.output

import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OutputCoordinatorTest {
    /** An output that changes under the coordinator's feet. */
    private class FakeHost : OutputCoordinator.Host {
        var wanted = "speaker"
        var applied = "speaker"
        var settled = true
        var floatChanged = false
        var rebuildTakesMs = 0L
        var failuresLeft = 0
        var rebuilds = 0
        var reroutes = 0
        var stops = 0
        var errors = 0
        var running = 0
        var overlapped = false

        override fun isSettled() = settled
        override suspend fun stopSettling() { stops++ }
        override fun needsRebuild() = floatChanged
        override fun reroute() { reroutes++; applied = wanted }
        override suspend fun rebuild() {
            rebuilds++
            if (++running > 1) overlapped = true
            try {
                val target = wanted
                delay(rebuildTakesMs)
                if (failuresLeft > 0) {
                    failuresLeft--
                    error("rebuild failed")
                }
                applied = target
                floatChanged = false
            } finally {
                running--
            }
        }
        override fun onFailure(error: Exception) { errors++ }
    }

    private fun TestScope.coordinator(host: FakeHost) = OutputCoordinator(backgroundScope, host)

    @Test
    fun aPlainChangeOnlyReroutes() = runTest {
        val host = FakeHost()
        val coordinator = coordinator(host)
        host.wanted = "bluetooth"
        coordinator.request()
        runCurrent()
        assertEquals("bluetooth", host.applied)
        assertEquals(0, host.rebuilds)
        assertEquals(1, host.reroutes)
    }

    @Test
    fun aChangedSinkConfigurationRebuilds() = runTest {
        val host = FakeHost().apply { floatChanged = true }
        coordinator(host).request()
        advanceUntilIdle()
        runCurrent()
        assertEquals(1, host.rebuilds)
    }

    @Test
    fun aNewerChangeWaitsForTheRunningOneAndThenWins() = runTest {
        val host = FakeHost().apply { rebuildTakesMs = 1_000 }
        val coordinator = coordinator(host)
        host.wanted = "usb"
        coordinator.request(rebuild = true)
        advanceTimeBy(100)
        for (next in listOf("speaker", "usb", "bluetooth")) {
            host.wanted = next
            coordinator.request(rebuild = true)
        }
        advanceTimeBy(5_000)
        assertEquals("bluetooth", host.applied)
        assertEquals(2, host.rebuilds)
        assertTrue(!host.overlapped)
    }

    @Test
    fun anUnsettledPlayerIsWaitedForOnlySoLong() = runTest {
        val host = FakeHost().apply { settled = false }
        coordinator(host).request(rebuild = true)
        advanceTimeBy(OutputCoordinator.SETTLE_LIMIT_MS - 100)
        assertEquals(0, host.rebuilds)
        advanceTimeBy(200)
        assertEquals(1, host.stops)
        assertEquals(1, host.rebuilds)
    }

    @Test
    fun aFailedRebuildIsTriedAgainOnce() = runTest {
        val host = FakeHost().apply { failuresLeft = 1; wanted = "usb" }
        coordinator(host).request(rebuild = true)
        advanceTimeBy(5_000)
        assertEquals("usb", host.applied)
        assertEquals(2, host.rebuilds)
        assertEquals(1, host.errors)
    }

    @Test
    fun aRebuildThatKeepsFailingStopsAndIsOwedToTheNextChange() = runTest {
        val host = FakeHost().apply { failuresLeft = OutputCoordinator.REBUILD_ATTEMPTS; wanted = "usb" }
        val coordinator = coordinator(host)
        coordinator.request(rebuild = true)
        advanceTimeBy(60_000)
        assertEquals(OutputCoordinator.REBUILD_ATTEMPTS, host.rebuilds)

        coordinator.request()
        advanceTimeBy(5_000)
        assertEquals("usb", host.applied)
        assertEquals(OutputCoordinator.REBUILD_ATTEMPTS + 1, host.rebuilds)
    }

    @Test
    fun nothingRunsWithoutARequest() = runTest {
        val host = FakeHost()
        coordinator(host).request()
        advanceTimeBy(60_000)
        assertEquals(1, host.reroutes)
        assertEquals(0, host.rebuilds)
        assertTrue(currentTime >= 60_000)
    }

    @Test
    fun randomChangesAlwaysEndOnTheNewestOutput() = runTest {
        val outputs = listOf("speaker", "wired", "bluetooth", "usb")
        repeat(200) { seed ->
            val random = Random(seed)
            val host = FakeHost().apply { rebuildTakesMs = random.nextLong(0, 800) }
            val coordinator = coordinator(host)
            repeat(random.nextInt(1, 12)) {
                host.wanted = outputs.random(random)
                if (random.nextInt(5) == 0) host.failuresLeft = 1
                host.settled = random.nextInt(4) != 0
                coordinator.request(rebuild = random.nextBoolean())
                advanceTimeBy(random.nextLong(0, 1_500))
            }
            host.settled = true
            coordinator.request()
            advanceTimeBy(30_000)
            assertEquals("seed $seed", host.wanted, host.applied)
            assertTrue("seed $seed", !host.overlapped)
            assertTrue("seed $seed", host.rebuilds + host.reroutes <= 40)
        }
    }
}
