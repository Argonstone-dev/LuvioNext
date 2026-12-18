package com.argon.luvionxt

import androidx.media3.common.Player
import com.argon.luvionxt.playback.session.TransportFadeController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class TransportFadeControllerTest {

    private class FakeClockAndScheduler {
        var nowMs: Long = 0L
        private var nextId = 0L
        private val tasks = mutableListOf<Scheduled>()

        private data class Scheduled(val id: Long, val runAtMs: Long, val runnable: Runnable, var cancelled: Boolean = false)

        val scheduler: (Long, Runnable) -> TransportFadeController.Cancellable = { delayMs, runnable ->
            val task = Scheduled(nextId++, nowMs + delayMs, runnable)
            tasks += task
            TransportFadeController.Cancellable { task.cancelled = true }
        }

        fun advanceBy(ms: Long) {
            val target = nowMs + ms
            while (true) {
                val next = tasks
                    .filter { !it.cancelled && it.runAtMs <= target }
                    .minByOrNull { it.runAtMs } ?: break
                tasks.remove(next)
                nowMs = next.runAtMs
                if (!next.cancelled) next.runnable.run()
            }
            nowMs = target
        }
    }

    private class FakePlayerState {
        var volume: Float = 1f
        var playWhenReady: Boolean = false
        var isPlaying: Boolean = false
        val volumeHistory = mutableListOf<Float>()

        val proxy: Player = Proxy.newProxyInstance(
            Player::class.java.classLoader,
            arrayOf(Player::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getVolume" -> volume
                "setVolume" -> {
                    val v = (args?.get(0) as Float)
                    volume = v
                    volumeHistory += v
                    Unit
                }
                "getPlayWhenReady" -> playWhenReady
                "isPlaying" -> isPlaying
                "hashCode" -> System.identityHashCode(this)
                "equals" -> false
                "toString" -> "FakePlayer"
                else -> defaultReturn(method.returnType)
            }
        } as Player

        private fun defaultReturn(type: Class<*>): Any? = when (type) {
            Boolean::class.javaPrimitiveType -> false
            Int::class.javaPrimitiveType -> 0
            Long::class.javaPrimitiveType -> 0L
            Float::class.javaPrimitiveType -> 0f
            Double::class.javaPrimitiveType -> 0.0
            else -> null
        }
    }

    @Test
    fun zeroDurationPassesThroughWithoutTouchingVolume() {
        val clock = FakeClockAndScheduler()
        val player = FakePlayerState().apply { playWhenReady = true; isPlaying = true }
        val controller = TransportFadeController(
            durationMsProvider = { 0 },
            isOutputBypassed = { false },
            isExternalVolumeOwner = { false },
            schedule = clock.scheduler,
            clockMs = { clock.nowMs },
        )
        var paused = false
        controller.fadeOutPause(player.proxy) { paused = true }
        assertTrue(paused)
        assertTrue(player.volumeHistory.isEmpty())
    }

    @Test
    fun bitPerfectBypassPassesThroughWithoutTouchingVolume() {
        val clock = FakeClockAndScheduler()
        val player = FakePlayerState().apply { playWhenReady = true; isPlaying = true }
        val controller = TransportFadeController(
            durationMsProvider = { 400 },
            isOutputBypassed = { true },
            isExternalVolumeOwner = { false },
            schedule = clock.scheduler,
            clockMs = { clock.nowMs },
        )
        var skipped = false
        controller.fadeSkip(player.proxy) { skipped = true }
        assertTrue(skipped)
        assertTrue(player.volumeHistory.isEmpty())
    }

    @Test
    fun playFadesInFromZeroToUnity() {
        val clock = FakeClockAndScheduler()
        val player = FakePlayerState()
        val controller = TransportFadeController(
            durationMsProvider = { 300 },
            isOutputBypassed = { false },
            isExternalVolumeOwner = { false },
            schedule = clock.scheduler,
            clockMs = { clock.nowMs },
        )
        var started = false
        controller.fadeInPlay(player.proxy) {
            started = true
            player.playWhenReady = true
            player.isPlaying = true
        }
        assertTrue(started)
        assertEquals(0f, player.volume, 1e-4f)
        clock.advanceBy(150)
        assertTrue("Expected mid-ramp volume, got ${player.volume}", player.volume in 0.25f..0.75f)
        clock.advanceBy(200)
        assertEquals(1f, player.volume, 1e-4f)
    }

    @Test
    fun pauseFadesOutCommitsPauseAndRestoresUnity() {
        val clock = FakeClockAndScheduler()
        val player = FakePlayerState().apply { playWhenReady = true; isPlaying = true }
        val controller = TransportFadeController(
            durationMsProvider = { 300 },
            isOutputBypassed = { false },
            isExternalVolumeOwner = { false },
            schedule = clock.scheduler,
            clockMs = { clock.nowMs },
        )
        var paused = false
        controller.fadeOutPause(player.proxy) {
            paused = true
            player.playWhenReady = false
            player.isPlaying = false
        }
        clock.advanceBy(150)
        assertTrue(!paused)
        assertTrue("Expected mid-fade volume, got ${player.volume}", player.volume in 0.25f..0.75f)
        clock.advanceBy(200)
        assertTrue(paused)
        assertEquals(1f, player.volume, 1e-4f)
    }

    @Test
    fun rapidPauseThenPlayCancelsPauseAndRampsBackUp() {
        val clock = FakeClockAndScheduler()
        val player = FakePlayerState().apply { playWhenReady = true; isPlaying = true }
        val controller = TransportFadeController(
            durationMsProvider = { 400 },
            isOutputBypassed = { false },
            isExternalVolumeOwner = { false },
            schedule = clock.scheduler,
            clockMs = { clock.nowMs },
        )
        var paused = false
        controller.fadeOutPause(player.proxy) { paused = true }
        clock.advanceBy(200)
        val levelAtCancel = player.volume
        assertTrue(levelAtCancel in 0.2f..0.8f)

        controller.fadeInPlay(player.proxy) { player.playWhenReady = true; player.isPlaying = true }
        assertTrue("Must not jump down to 0 on mid-fade resume", player.volume >= levelAtCancel - 0.01f)
        clock.advanceBy(500)
        assertTrue("Pause must remain cancelled", !paused)
        assertEquals(1f, player.volume, 1e-4f)
    }

    @Test
    fun skipFadesOutSkipsAndFadesInAndRapidDoubleSkipIsImmediate() {
        val clock = FakeClockAndScheduler()
        val player = FakePlayerState().apply { playWhenReady = true; isPlaying = true }
        val controller = TransportFadeController(
            durationMsProvider = { 400 },
            isOutputBypassed = { false },
            isExternalVolumeOwner = { false },
            schedule = clock.scheduler,
            clockMs = { clock.nowMs },
        )
        var skips = 0
        controller.fadeSkip(player.proxy) { skips++ }
        clock.advanceBy(100)
        assertEquals(0, skips)
        // Second tap mid-fade executes both the pending first skip and the second skip immediately.
        controller.fadeSkip(player.proxy) { skips++ }
        assertEquals(2, skips)
        clock.advanceBy(300)
        assertEquals(2, skips)
        assertEquals(1f, player.volume, 1e-4f)
    }

    @Test
    fun cancelAndRestoreCommitsPendingPauseAndBailoutCommitsPendingSkip() {
        val clock = FakeClockAndScheduler()
        val player = FakePlayerState().apply { playWhenReady = true; isPlaying = true }
        var bypassed = false
        val controller = TransportFadeController(
            durationMsProvider = { 400 },
            isOutputBypassed = { bypassed },
            isExternalVolumeOwner = { false },
            schedule = clock.scheduler,
            clockMs = { clock.nowMs },
        )
        var paused = false
        controller.fadeOutPause(player.proxy) {
            paused = true
            player.playWhenReady = false
            player.isPlaying = false
        }
        clock.advanceBy(100)
        assertTrue(!paused)
        // Seek or player switch mid-pause-fade must still commit the pause and restore unity.
        val hadPendingPause = controller.cancelAndRestore(player.proxy, commitPending = true)
        assertTrue(hadPendingPause)
        assertTrue(paused)
        assertEquals(1f, player.volume, 1e-4f)

        // Mid-fade Bit-Perfect engagement must still commit a pending skip.
        player.playWhenReady = true
        player.isPlaying = true
        var skipped = false
        controller.fadeSkip(player.proxy) { skipped = true }
        clock.advanceBy(50)
        assertTrue(!skipped)
        bypassed = true
        clock.advanceBy(32)
        assertTrue(skipped)
        assertEquals(1f, player.volume, 1e-4f)
    }

    @Test
    fun playDuringSkipFadePreservesPendingSkip() {
        val clock = FakeClockAndScheduler()
        val player = FakePlayerState().apply { playWhenReady = true; isPlaying = true }
        val controller = TransportFadeController(
            durationMsProvider = { 400 },
            isOutputBypassed = { false },
            isExternalVolumeOwner = { false },
            schedule = clock.scheduler,
            clockMs = { clock.nowMs },
        )
        var skipped = false
        controller.fadeSkip(player.proxy) { skipped = true }
        clock.advanceBy(80)
        assertTrue(!skipped)
        controller.fadeInPlay(player.proxy) { player.playWhenReady = true; player.isPlaying = true }
        assertTrue("Play during skip fade must not drop the pending skip", skipped)
        clock.advanceBy(500)
        assertEquals(1f, player.volume, 1e-4f)
    }

    @Test
    fun cancelPendingSkipDropsStaleSkipWithoutDroppingPendingPause() {
        val clock = FakeClockAndScheduler()
        val player = FakePlayerState().apply { playWhenReady = true; isPlaying = true }
        val controller = TransportFadeController(
            durationMsProvider = { 400 },
            isOutputBypassed = { false },
            isExternalVolumeOwner = { false },
            schedule = clock.scheduler,
            clockMs = { clock.nowMs },
        )
        var skipped = false
        controller.fadeSkip(player.proxy) { skipped = true }
        clock.advanceBy(80)
        controller.cancelPendingSkip(player.proxy)
        clock.advanceBy(500)
        assertTrue("Direct seek must cancel pending skip without firing it", !skipped)
        assertEquals(1f, player.volume, 1e-4f)

        var paused = false
        controller.fadeOutPause(player.proxy) {
            paused = true
            player.playWhenReady = false
            player.isPlaying = false
        }
        clock.advanceBy(80)
        controller.cancelPendingSkip(player.proxy)
        assertTrue("Direct seek must not silently drop a pending pause", paused)
        assertEquals(1f, player.volume, 1e-4f)
    }

    @Test
    fun fadeFuturesStayPendingUntilCommitAndResolveImmediatelyOnInterruption() {
        val clock = FakeClockAndScheduler()
        val player = FakePlayerState().apply { playWhenReady = true; isPlaying = true }
        val controller = TransportFadeController(
            durationMsProvider = { 400 },
            isOutputBypassed = { false },
            isExternalVolumeOwner = { false },
            schedule = clock.scheduler,
            clockMs = { clock.nowMs },
        )

        // Skip fade future completes right when performSkip commits (not before, and before fade-in finishes).
        var skipped = false
        val skipFuture = controller.fadeSkip(player.proxy) { skipped = true }
        assertTrue(!skipFuture.isDone)
        clock.advanceBy(100)
        assertTrue(!skipFuture.isDone)
        assertTrue(!skipped)
        clock.advanceBy(120)
        assertTrue(skipped)
        assertTrue("Skip future must complete once skip commits so SimpleBasePlayer never bounces", skipFuture.isDone)
        clock.advanceBy(300)
        assertEquals(1f, player.volume, 1e-4f)

        // Pause fade future completes right when commitPause executes.
        var paused = false
        val pauseFuture = controller.fadeOutPause(player.proxy) {
            paused = true
            player.playWhenReady = false
            player.isPlaying = false
        }
        assertTrue(!pauseFuture.isDone)
        clock.advanceBy(200)
        assertTrue(!pauseFuture.isDone)
        clock.advanceBy(250)
        assertTrue(paused)
        assertTrue(pauseFuture.isDone)

        // Interrupting a pause fade with Play resolves the superseded pause future immediately.
        player.playWhenReady = true
        player.isPlaying = true
        val interruptedPause = controller.fadeOutPause(player.proxy) { player.playWhenReady = false }
        assertTrue(!interruptedPause.isDone)
        clock.advanceBy(100)
        controller.fadeInPlay(player.proxy) { player.playWhenReady = true; player.isPlaying = true }
        assertTrue("Interrupted pause future must resolve immediately so SimpleBasePlayer never stalls", interruptedPause.isDone)
        clock.advanceBy(500)
        assertEquals(1f, player.volume, 1e-4f)
    }
}
