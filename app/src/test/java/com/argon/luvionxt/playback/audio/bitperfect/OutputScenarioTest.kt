package com.argon.luvionxt.playback.audio.bitperfect

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import com.argon.luvionxt.data.settings.BitPerfectMode
import com.argon.luvionxt.data.settings.WiredHiResDriver
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectDriver.ANDROID_MIXER
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectDriver.DIRECT_PCM
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectDriver.USB_DIRECT
import com.argon.luvionxt.playback.audio.bitperfect.route.AndroidUsbSnapshot
import com.argon.luvionxt.playback.audio.bitperfect.route.AndroidWarmup
import com.argon.luvionxt.playback.audio.bitperfect.route.DeviceSnapshot
import com.argon.luvionxt.playback.audio.bitperfect.route.OutputRoutePlanner
import com.argon.luvionxt.playback.audio.bitperfect.route.OutputSupervisor
import com.argon.luvionxt.playback.audio.bitperfect.route.RouteMemory
import com.argon.luvionxt.playback.audio.bitperfect.route.RoutingInputs
import com.argon.luvionxt.playback.audio.bitperfect.route.SettingsSnapshot
import com.argon.luvionxt.playback.audio.bitperfect.route.StreamFormat
import com.argon.luvionxt.playback.audio.bitperfect.route.UsbDirectSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Sequences of real events (mode switches, permission, plugs, faults, track changes) through the
 * real planner, supervisor, memory and sink. The two paths that must keep playing are Direct USB
 * and Direct Hi-Res PCM: normal output is only ever reached when the whole ladder of the chosen
 * mode failed, or the mode is OFF.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class OutputScenarioTest {

    /** [BitPerfectOutput] without Android: the planner, supervisor and memory are the real ones. */
    private class World(var mode: BitPerfectMode, var sdk: Int = 34) : BitPerfectOutputs {
        var now = 0L
        val memory = RouteMemory { now }
        private val supervisor = OutputSupervisor(memory)
        val handback = UsbHandback { now }
        var androidListed = true

        /** Android lists the DAC before it offers its mixer profiles and direct depths. */
        var androidOffered = true

        /** When the DAC was plugged in, null for a DAC that was already there. */
        var attachedAtMs: Long? = null

        /** The DAC is physically attached, whether or not Android lists it. */
        var usbPresent = true
        private var pollAt = 0L
        var permission = true
        var revision = 0
        val refuse = mutableMapOf<BitPerfectDriver, FailureKind>()
        /** When true, a Direct USB refusal skips handback (simulating a pre-claim wake error). */
        var refuseWithoutClaim = false
        var refuseRate: Int? = null
        val attempts = mutableListOf<BitPerfectDriver>()
        val opened = mutableListOf<BitPerfectAudioSinkTest.FakeTransport>()
        val recovered = mutableListOf<TransportFailure>()
        private var openedMode: BitPerfectMode? = null
        private var openedRevision = 0
        private var policyReopenDirect = false
        private var retryAt = 0L

        fun plan(rate: Int, channels: Int, bits: Int, ignoreTransient: Boolean = false) = OutputRoutePlanner.plan(
            RoutingInputs(
                SettingsSnapshot(mode, WiredHiResDriver.AUTO, convert = false),
                DeviceSnapshot(
                    sdkInt = sdk,
                    usbDirect = UsbDirectSnapshot("/dev/usb", permission, true, UsbVolumeMode.HARDWARE),
                    androidUsb = AndroidUsbSnapshot(
                        "android:7", mixerExact = androidOffered,
                        directDepths = if (androidOffered) mapOf(rate to setOf(16, 24, 32)) else emptyMap(),
                    ).takeIf { androidListed },
                ),
                StreamFormat(rate, channels, bits),
            ),
        ) { memory.blocked(it, ignoreTransient) }

        /** As [BitPerfectOutput.plan]: when everything is held back for a while, the best gets its try. */
        private fun planned(rate: Int, channels: Int, bits: Int) =
            plan(rate, channels, bits).takeIf { it.candidates.isNotEmpty() }
                ?: plan(rate, channels, bits, ignoreTransient = true)

        /** As [BitPerfectOutput]: an empty plan just after a release or a plug is not yet an answer. */
        private fun warming(plan: com.argon.luvionxt.playback.audio.bitperfect.route.RoutePlan) = AndroidWarmup.waits(
            plan.mode, usbPresent, plan.candidates.isNotEmpty(),
            AndroidWarmup.sinceChange(handback.sinceReleaseMs, attachedAtMs?.let { now - it }),
        )

        override fun canOpen(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any): Boolean {
            val plan = planned(sampleRate, channels, sourceBits)
            return plan.candidates.isNotEmpty() || normalOutputPending() || warming(plan)
        }

        override fun open(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any): BitPerfectTransport {
            policyReopenDirect = false
            val plan = planned(sampleRate, channels, sourceBits)
            val warming = warming(plan)
            return try {
                openPlan(plan, sampleRate, channels)
            } catch (error: BitPerfectTransportException) {
                if (!error.awaitsHandback && warming) {
                    pollAt = now + AndroidWarmup.POLL_MS
                    throw BitPerfectTransportException(error.message.orEmpty(), error, error.kind, awaitsHandback = true)
                }
                if (!error.awaitsHandback &&
                    (plan.mode == BitPerfectMode.USB_DIRECT || plan.mode == BitPerfectMode.USB_ANDROID) &&
                    normalOutputPending()
                ) {
                    throw BitPerfectTransportException(error.message.orEmpty(), error, error.kind, awaitsHandback = true)
                }
                throw error
            }
        }

        private fun openPlan(
            plan: com.argon.luvionxt.playback.audio.bitperfect.route.RoutePlan,
            sampleRate: Int,
            channels: Int,
        ): BitPerfectTransport {
            return supervisor.open(plan) { candidate ->
                attempts += candidate.driver
                val claimed = candidate.driver == USB_DIRECT
                val kind = refuse[candidate.driver] ?: FailureKind.FORMAT_REJECTED.takeIf { refuseRate == sampleRate }
                if (kind != null) {
                    val didClaim = claimed && !refuseWithoutClaim
                    if (didClaim) {
                        androidListed = false
                        handback.start(UsbHandback.FAILED_CLAIM_SETTLE_MS)
                    }
                    throw BitPerfectTransportException("refused", kind = kind, awaitsHandback = didClaim)
                }
                if (claimed) androidListed = false
                openedMode = mode
                openedRevision = revision
                BitPerfectAudioSinkTest.FakeTransport(sampleRate, channels, 16, driver = candidate.driver)
                    .also(opened::add)
            }
        }

        override fun newStream() {
            pollAt = 0L
            supervisor.newStream()
        }

        /** As [BitPerfectOutput] decides it for a Direct USB stream. */
        override fun policyChange(transport: BitPerfectTransport): String? = when {
            transport.driver != USB_DIRECT -> null
            mode != USB_DIRECT_MODE -> "mode now ${mode.name}"
            revision != openedRevision -> "usb settings changed"
            else -> null
        }

        override fun isPolicyCurrent(transport: BitPerfectTransport) = policyChange(transport) == null

        override fun recover(transport: BitPerfectTransport, reason: TransportFailure, requester: Any): Boolean {
            recovered += reason
            if (reason.policy) {
                policyReopenDirect = mode == USB_DIRECT_MODE
                if (policyReopenDirect) retryAt = now + UsbHandback.FAILED_CLAIM_SETTLE_MS
                return true
            }
            return supervisor.recordFailure(reason.kind, mayRetry = false)
        }

        override fun reopenPending() = when {
            now < pollAt -> true
            supervisor.retrying || policyReopenDirect -> now < retryAt
            else -> normalOutputPending()
        }

        override fun release(requester: Any) {
            if (opened.lastOrNull()?.driver == USB_DIRECT) handback.start()
        }

        override fun publish(status: BitPerfectOutput.Status, requester: Any) = Unit
        override fun publishIdle(requester: Any) = Unit
        override fun normalOutputPending() = handback.pending { androidListed }
    }

    private class Playback(val world: World, private val rate: Int = 48_000) {
        val normal = BitPerfectAudioSinkTest.RecordingSink()
        val router = BitPerfectRoutingSink(normal, BitPerfectAudioSink(world) { world.now })
        private val input: ByteBuffer = ByteBuffer.allocateDirect(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            repeat(12) { putShort(it.toShort()) }
            flip()
        }

        fun start() {
            router.configure(
                AudioSink.AudioSinkConfig.Builder(
                    Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(C.ENCODING_PCM_16BIT)
                        .setSampleRate(rate).setChannelCount(2).build(),
                ).build(),
            )
            router.play()
        }

        fun offer() = router.handleBuffer(input, 0, 1)

        /** The next decoded buffer of the track, after what was heard has been retired. */
        fun offerNext() = router.handleBuffer(
            ByteBuffer.allocateDirect(24).order(ByteOrder.LITTLE_ENDIAN).apply {
                repeat(12) { putShort(it.toShort()) }
                flip()
            },
            0, 1,
        )

        fun tick() = router.getCurrentPositionUs(false)

        fun pump(times: Int = 3, step: Long = UsbHandback.FAILED_CLAIM_SETTLE_MS + 1) {
            repeat(times) {
                world.now += step
                tick()
            }
        }

        val allSamples = (0..11).map(Int::toShort)
    }

    private companion object {
        val USB_DIRECT_MODE = BitPerfectMode.USB_DIRECT
    }

    // ---- Direct USB: our own decisions never cost the track its exclusive output ----------------

    @Test
    fun modeSwitchedToAndroidUsbMidTrackReopensOnTheAndroidPathNotNormalOutput() {
        val play = Playback(World(BitPerfectMode.USB_DIRECT))
        play.start()
        assertTrue(play.offer())
        assertEquals(USB_DIRECT, play.world.opened.last().driver)

        play.world.mode = BitPerfectMode.USB_ANDROID
        play.tick()
        assertTrue(play.world.recovered.single().policy)
        play.world.androidListed = true
        play.pump()

        assertEquals(listOf(USB_DIRECT, ANDROID_MIXER), play.world.attempts)
        assertTrue(play.router.isBitPerfect)
        assertTrue(play.normal.samples.isEmpty())
    }

    @Test
    fun usbSettingsChangedMidTrackReopensDirectUsbAndBlocksNothing() {
        val play = Playback(World(BitPerfectMode.USB_DIRECT))
        play.start()
        assertTrue(play.offer())
        val first = play.world.plan(48_000, 2, 16).candidates.first()

        play.world.revision++
        play.tick()
        play.pump()

        assertEquals(listOf(USB_DIRECT, USB_DIRECT), play.world.attempts)
        assertTrue(play.router.isBitPerfect)
        assertTrue(play.normal.samples.isEmpty())
        assertNull(play.world.memory.blocked(first))
    }

    @Test
    fun modeSwitchedToOffIsTheOneChangeThatEndsOnNormalOutput() {
        val play = Playback(World(BitPerfectMode.USB_DIRECT))
        play.start()
        assertTrue(play.offer())

        play.world.mode = BitPerfectMode.OFF
        play.tick()
        play.world.androidListed = true
        play.pump()
        assertTrue(play.offer())

        assertFalse(play.router.isBitPerfect)
        assertEquals(play.allSamples, play.normal.samples)
    }

    @Test
    fun aRouteThatKeepsBeingReplacedWithinOneStreamEndsOnNormalOutput() {
        val play = Playback(World(BitPerfectMode.USB_DIRECT))
        play.start()
        assertTrue(play.offer())
        repeat(6) {
            // Audio is heard between the changes, so the silence cap never runs.
            play.world.opened.last().advance(3)
            play.tick()
            play.world.revision++
            play.tick()
            play.pump()
        }
        play.world.androidListed = true
        play.pump()
        assertTrue(play.offerNext())
        assertFalse(play.router.isBitPerfect)
        assertEquals(play.allSamples, play.normal.samples)
        // Three re-plans were granted before the fourth change became final.
        assertEquals(4, play.world.attempts.count { it == USB_DIRECT })
    }

    // ---- The permission dialog -----------------------------------------------------------------

    @Test
    fun cancelledPermissionPlaysTheAndroidPathAtOnceAndALateGrantReturnsToDirectUsb() {
        val world = World(BitPerfectMode.USB_DIRECT).apply { permission = false }
        val first = Playback(world)
        first.start()
        assertTrue(first.offer())
        // Direct USB never claimed the DAC: no handback, no silence, no normal output.
        assertEquals(listOf(ANDROID_MIXER), world.attempts)
        assertTrue(first.router.isBitPerfect)
        assertTrue(first.normal.samples.isEmpty())

        world.permission = true
        world.revision++
        first.router.reset()
        val next = Playback(world)
        next.start()
        assertTrue(next.offer())
        assertEquals(USB_DIRECT, world.opened.last().driver)
    }

    // ---- Android lists the DAC before it offers its outputs --------------------------------------

    @Test
    fun androidOfferingItsOutputsAfterADirectUsbReleaseStillPlaysTheMixerNotNormalOutput() {
        val play = Playback(World(BitPerfectMode.USB_DIRECT))
        play.start()
        assertTrue(play.offer())

        play.world.mode = BitPerfectMode.USB_ANDROID
        play.world.androidListed = true
        play.world.androidOffered = false
        play.tick()
        play.pump(times = 1)
        // Listed but nothing offered yet: the stream holds, it does not go to normal output.
        assertEquals(listOf(USB_DIRECT), play.world.attempts)
        assertTrue(play.normal.samples.isEmpty())

        play.world.androidOffered = true
        play.pump(times = 2)
        assertEquals(listOf(USB_DIRECT, ANDROID_MIXER), play.world.attempts)
        assertTrue(play.router.isBitPerfect)
        assertTrue(play.normal.samples.isEmpty())
    }

    @Test
    fun androidNeverOfferingAnythingEndsOnNormalOutputWithinTheSilenceCap() {
        val play = Playback(World(BitPerfectMode.USB_DIRECT))
        play.start()
        assertTrue(play.offer())

        play.world.mode = BitPerfectMode.USB_ANDROID
        play.world.androidListed = true
        play.world.androidOffered = false
        play.tick()
        play.pump(times = 8)
        assertTrue(play.offer())

        assertFalse(play.router.isBitPerfect)
        assertEquals(play.allSamples, play.normal.samples)
        assertEquals(listOf(USB_DIRECT), play.world.attempts)
    }

    @Test
    fun aDacPluggedInWhileAndroidHasNotOfferedItsOutputsYetIsPlayedOnceItDoes() {
        val world = World(BitPerfectMode.USB_ANDROID).apply {
            androidOffered = false
            attachedAtMs = 0L
        }
        val play = Playback(world)
        play.start()
        assertFalse(play.offer())
        assertTrue(play.normal.samples.isEmpty())

        world.androidOffered = true
        play.pump(times = 2)
        assertTrue(play.offer())
        assertEquals(listOf(ANDROID_MIXER), world.attempts)
        assertTrue(play.router.isBitPerfect)
        assertTrue(play.normal.samples.isEmpty())
    }

    @Test
    fun aCancelledPermissionWithAndroidStillWarmingUpPlaysTheAndroidPathWhenItIsOffered() {
        val world = World(BitPerfectMode.USB_DIRECT).apply {
            permission = false
            androidOffered = false
            attachedAtMs = 0L
        }
        val play = Playback(world)
        play.start()
        assertFalse(play.offer())

        world.androidOffered = true
        play.pump(times = 2)
        assertTrue(play.offer())
        assertEquals(listOf(ANDROID_MIXER), world.attempts)
        assertTrue(play.router.isBitPerfect)
    }

    @Test
    fun aDacUnpluggedDuringTheWaitEndsItAtOnceOnNormalOutput() {
        val world = World(BitPerfectMode.USB_ANDROID).apply {
            androidOffered = false
            attachedAtMs = 0L
        }
        val play = Playback(world)
        play.start()
        assertFalse(play.offer())

        world.usbPresent = false
        world.androidListed = false
        play.pump(times = 1)
        assertTrue(play.offer())

        assertFalse(play.router.isBitPerfect)
        assertEquals(play.allSamples, play.normal.samples)
        assertTrue(world.attempts.isEmpty())
    }

    @Test
    fun longAfterTheChangeAnEmptyPlanGoesToNormalOutputAtOnceWithNoDelayPerTrack() {
        val world = World(BitPerfectMode.USB_ANDROID).apply {
            androidOffered = false
            attachedAtMs = 0L
            now = 60_000L
        }
        val play = Playback(world)
        play.start()
        assertTrue(play.offer())

        assertFalse(play.router.isBitPerfect)
        assertEquals(play.allSamples, play.normal.samples)
        assertTrue(world.attempts.isEmpty())
    }

    // ---- Ladders and memory across tracks --------------------------------------------------------

    @Test
    fun androidChainThatFailedOnOneTrackStartsFromTheTopOnTheNextOne() {
        val world = World(BitPerfectMode.USB_ANDROID).apply {
            refuse[ANDROID_MIXER] = FailureKind.IO
            refuse[DIRECT_PCM] = FailureKind.IO
        }
        val first = Playback(world)
        first.start()
        assertTrue(first.offer())
        assertFalse(first.router.isBitPerfect)
        // The mixer, then every depth Direct PCM offers for the 16-bit track.
        assertEquals(listOf(ANDROID_MIXER, DIRECT_PCM, DIRECT_PCM, DIRECT_PCM), world.attempts)

        world.refuse.clear()
        first.router.reset()
        val second = Playback(world)
        second.start()
        assertTrue(second.offer())
        assertEquals(ANDROID_MIXER, world.opened.last().driver)
        assertTrue(second.router.isBitPerfect)
    }

    @Test
    fun androidModeNeverFallsBackToDirectUsb() {
        val world = World(BitPerfectMode.USB_ANDROID).apply {
            refuse[ANDROID_MIXER] = FailureKind.IO
            refuse[DIRECT_PCM] = FailureKind.IO
        }
        val play = Playback(world)
        play.start()
        assertTrue(play.offer())
        assertFalse(USB_DIRECT in world.attempts)
        assertEquals(play.allSamples, play.normal.samples)
    }

    @Test
    fun aRateTheDacRejectedDoesNotPinTracksOfOtherRates() {
        val world = World(BitPerfectMode.USB_ANDROID).apply { refuseRate = 96_000 }
        val high = Playback(world, rate = 96_000)
        high.start()
        assertTrue(high.offer())
        assertFalse(high.router.isBitPerfect)
        high.router.reset()

        world.refuseRate = null
        val normalRate = Playback(world, rate = 48_000)
        normalRate.start()
        assertTrue(normalRate.offer())
        assertEquals(ANDROID_MIXER, world.opened.last().driver)
        assertTrue(normalRate.router.isBitPerfect)
    }

    // ---- A long pause (a cast, a call) and the way back ----------------------------------------------

    @Test
    fun aLongPauseReleasesTheDacAndTheNextPlayOpensTheTopOfTheLadderAgain() {
        val world = World(BitPerfectMode.USB_DIRECT)
        val play = Playback(world)
        play.start()
        assertTrue(play.offer())
        play.router.pause()
        world.now = BitPerfectAudioSink.IDLE_RELEASE_MS
        play.tick()
        assertTrue(world.opened.single().released)

        world.androidListed = false
        world.now += UsbHandback.LIMIT_MS
        play.router.play()
        assertTrue(play.offer())
        play.pump()
        assertEquals(USB_DIRECT, world.opened.last().driver)
        assertTrue(play.normal.samples.isEmpty())
    }

    @Test
    fun directUsbFailedClaimWaitsForHandbackBeforeNormalOutputWhenNoAndroidBitPerfectExists() {
        // Reproduces Shanling UP6 (+2539s): Android listed the DAC before Direct USB claimed
        // and detached its kernel driver, and this phone offers no Android bit-perfect profiles.
        val world = World(BitPerfectMode.USB_DIRECT, sdk = 37).apply {
            androidListed = true
            androidOffered = false
            refuse[USB_DIRECT] = FailureKind.IO
        }
        val play = Playback(world)
        play.start()

        // Must NOT fall straight to normal output while the DAC is mid-handback (would play on speaker).
        assertFalse(play.offer())
        assertTrue(play.router.isBitPerfect)
        assertTrue(play.normal.samples.isEmpty())

        // Still mid-handback at 250 ms: normal output remains held back.
        world.now = 250L
        assertFalse(play.offer())
        assertTrue(play.normal.samples.isEmpty())

        // Once settle elapses and Android lists the USB DAC again, normal output takes over on the DAC.
        world.now = UsbHandback.FAILED_CLAIM_SETTLE_MS
        world.androidListed = true
        play.tick()
        assertTrue(play.offer())
        assertFalse(play.router.isBitPerfect)
        assertEquals(play.allSamples, play.normal.samples)
    }

    @Test
    fun directUsbStartupTimeoutIsClearedOnTheNextTrack() {
        val world = World(BitPerfectMode.USB_DIRECT, sdk = 37).apply {
            androidListed = true
            androidOffered = false
            refuse[USB_DIRECT] = FailureKind.IO
        }
        val first = Playback(world)
        first.start()
        assertFalse(first.offer())
        world.now = UsbHandback.FAILED_CLAIM_SETTLE_MS
        world.androidListed = true
        first.tick()
        assertTrue(first.offer())
        assertFalse(first.router.isBitPerfect)

        // Next track: a transient startup timeout (FailureKind.IO) must not ban USB_DIRECT for 5 minutes.
        world.refuse.clear()
        first.router.reset()
        val second = Playback(world)
        second.start()
        assertTrue(second.offer())
        assertEquals(USB_DIRECT, world.opened.last().driver)
        assertTrue(second.router.isBitPerfect)
        assertTrue(second.normal.samples.isEmpty())
    }

    @Test
    fun longPauseResumeRecoversFromTransientWakeFailureWithoutFallingBackToNormal() {
        val world = World(BitPerfectMode.USB_DIRECT, sdk = 37).apply {
            androidListed = true
            androidOffered = false
        }
        val play = Playback(world)
        play.start()
        assertTrue(play.offer())
        assertEquals(USB_DIRECT, world.opened.single().driver)

        // Pause past IDLE_RELEASE_MS so Direct USB is released and Android lists the DAC again.
        play.router.pause()
        world.now = BitPerfectAudioSink.IDLE_RELEASE_MS
        play.tick()
        assertTrue(world.opened.single().released)
        world.androidListed = true

        // Simulate a single transient wake failure (no handback) when the user presses Play.
        world.refuse[USB_DIRECT] = FailureKind.IO
        world.refuseWithoutClaim = true
        world.now += UsbHandback.LIMIT_MS + 1
        play.router.play()
        assertFalse(play.offer())
        assertTrue(play.router.isBitPerfect)
        assertTrue(play.normal.samples.isEmpty())

        // After RESUME_RETRY_DELAY_MS the DAC has woken: retry succeeds directly onto USB_DIRECT.
        world.refuse.clear()
        world.refuseWithoutClaim = false
        world.now += BitPerfectAudioSink.RESUME_RETRY_DELAY_MS
        play.tick()
        assertTrue(play.offer())
        play.pump()
        assertEquals(2, world.opened.size)
        assertEquals(USB_DIRECT, world.opened.last().driver)
        assertTrue(play.router.isBitPerfect)
        assertTrue(play.normal.samples.isEmpty())
    }

    @Test
    fun longPauseResumeClearsEarlierStreamFailuresAndOpensTopOfLadder() {
        val world = World(BitPerfectMode.USB_DIRECT).apply {
            refuse[USB_DIRECT] = FailureKind.IO
            refuseWithoutClaim = true
        }
        val play = Playback(world)
        play.start()
        assertTrue(play.offer())
        assertEquals(ANDROID_MIXER, world.opened.single().driver)

        // Pause past IDLE_RELEASE_MS so ANDROID_MIXER releases idle.
        play.router.pause()
        world.now = BitPerfectAudioSink.IDLE_RELEASE_MS
        play.tick()
        assertTrue(world.opened.single().released)

        // Resume with Direct USB healthy again: newStream = true clears earlier supervisor failures.
        world.refuse.clear()
        world.refuseWithoutClaim = false
        play.router.play()
        assertTrue(play.offer())
        play.pump()
        assertEquals(USB_DIRECT, world.opened.last().driver)
        assertTrue(play.router.isBitPerfect)
        assertTrue(play.normal.samples.isEmpty())
    }
}
