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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The two USB fallback chains end to end: real planner, supervisor, sink and router. */
@androidx.annotation.OptIn(UnstableApi::class)
class BitPerfectChainTest {

    /** [BitPerfectOutput] without Android: the DAC leaves Android's list while Direct USB holds it. */
    private class ChainOutputs(private val mode: BitPerfectMode) : BitPerfectOutputs {
        var now = 0L
        private val memory = RouteMemory { now }
        private val supervisor = OutputSupervisor(memory)
        val handback = UsbHandback { now }
        var androidListed = true
        val refuse = mutableSetOf<BitPerfectDriver>()
        val attempts = mutableListOf<BitPerfectDriver>()
        val opened = mutableListOf<BitPerfectAudioSinkTest.FakeTransport>()

        private fun plan(rate: Int, channels: Int, bits: Int) = OutputRoutePlanner.plan(
            RoutingInputs(
                SettingsSnapshot(mode, WiredHiResDriver.AUTO, convert = false),
                DeviceSnapshot(
                    sdkInt = 34,
                    usbDirect = UsbDirectSnapshot("/dev/usb", true, true, UsbVolumeMode.HARDWARE),
                    androidUsb = AndroidUsbSnapshot(
                        "android:7", mixerExact = true, directDepths = mapOf(rate to setOf(16)),
                    ).takeIf { androidListed },
                ),
                StreamFormat(rate, channels, bits),
            ),
            memory::blocked,
        )

        override fun canOpen(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any) =
            plan(sampleRate, channels, sourceBits).candidates.isNotEmpty() || normalOutputPending()

        override fun open(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any): BitPerfectTransport =
            supervisor.open(plan(sampleRate, channels, sourceBits)) { candidate ->
                attempts += candidate.driver
                val claimed = candidate.driver == USB_DIRECT
                if (candidate.driver in refuse) {
                    // A refused claim leaves Android's list a moment later, not at once.
                    if (claimed) handback.start(UsbHandback.FAILED_CLAIM_SETTLE_MS)
                    throw BitPerfectTransportException("refused", awaitsHandback = claimed)
                }
                if (claimed) androidListed = false
                BitPerfectAudioSinkTest.FakeTransport(sampleRate, channels, 16, driver = candidate.driver)
                    .also(opened::add)
            }

        override fun newStream() = supervisor.newStream()

        /** As [BitPerfectOutput] does while the DAC stays attached. */
        var retryDirect = false
        private var retryAt = 0L

        override fun recover(transport: BitPerfectTransport, reason: TransportFailure, requester: Any) =
            supervisor.recordFailure(reason.kind, mayRetry = retryDirect && transport.driver == USB_DIRECT).also {
                if (supervisor.retrying) retryAt = now + UsbHandback.FAILED_CLAIM_SETTLE_MS
            }

        override fun reopenPending() = if (supervisor.retrying) now < retryAt else normalOutputPending()

        override fun release(requester: Any) {
            if (opened.lastOrNull()?.driver == USB_DIRECT) handback.start()
        }

        override fun publish(status: BitPerfectOutput.Status, requester: Any) = Unit
        override fun publishIdle(requester: Any) = Unit
        override fun normalOutputPending() = handback.pending { androidListed }
    }

    private class Playback(mode: BitPerfectMode) {
        val outputs = ChainOutputs(mode)
        val normal = BitPerfectAudioSinkTest.RecordingSink()
        val router = BitPerfectRoutingSink(normal, BitPerfectAudioSink(outputs) { outputs.now })
        val input: ByteBuffer = ByteBuffer.allocateDirect(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            repeat(12) { putShort(it.toShort()) }
            flip()
        }

        fun start() {
            router.configure(
                AudioSink.AudioSinkConfig.Builder(
                    Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(C.ENCODING_PCM_16BIT)
                        .setSampleRate(48_000).setChannelCount(2).build(),
                ).build(),
            )
            router.play()
        }

        fun offer() = router.handleBuffer(input, 0, 1)
        fun tick() = router.getCurrentPositionUs(false)
        val allSamples = (0..11).map(Int::toShort)
    }

    private val stalled = TransportFailure(FailureKind.TIMEOUT, "stalled")

    @Test
    fun directUsbChainFailsStepByStepMidSongWithoutLosingAudio() {
        val play = Playback(BitPerfectMode.USB_DIRECT)
        play.start()
        assertTrue(play.offer())
        for (expected in listOf(USB_DIRECT, ANDROID_MIXER, DIRECT_PCM)) {
            assertEquals(expected, play.outputs.opened.last().driver)
            play.outputs.opened.last().fault = stalled
            play.tick()
            play.outputs.androidListed = true
            play.tick()
        }
        assertFalse(play.router.isBitPerfect)
        assertEquals(listOf(USB_DIRECT, ANDROID_MIXER, DIRECT_PCM), play.outputs.attempts)
        assertEquals(play.allSamples, play.normal.samples)
    }

    @Test
    fun directUsbFailingMidSongIsClaimedOnceMoreBeforeTheLadderMovesOn() {
        val play = Playback(BitPerfectMode.USB_DIRECT)
        play.outputs.retryDirect = true
        play.start()
        assertTrue(play.offer())
        play.outputs.opened.last().fault = stalled
        play.tick()
        // Only the short settle: Android need not take the DAC back first.
        assertEquals(listOf(USB_DIRECT), play.outputs.attempts)
        play.outputs.androidListed = true
        play.outputs.now = UsbHandback.FAILED_CLAIM_SETTLE_MS
        play.tick()
        assertEquals(listOf(USB_DIRECT, USB_DIRECT), play.outputs.attempts)
        assertTrue(play.router.isBitPerfect)

        // A second failure is not retried: the ladder moves on.
        play.outputs.opened.last().fault = stalled
        play.tick()
        play.outputs.androidListed = true
        play.tick()
        assertEquals(listOf(USB_DIRECT, USB_DIRECT, ANDROID_MIXER), play.outputs.attempts)
        assertTrue(play.normal.samples.isEmpty())
    }

    @Test
    fun noOutputConfirmingAudioInTimeEndsOnNormalOutput() {
        val play = Playback(BitPerfectMode.USB_DIRECT)
        play.start()
        assertTrue(play.offer())
        play.outputs.opened.last().fault = stalled
        play.tick()
        // Past the limit no further bit-perfect output is tried: normal output plays
        // as soon as Android has the DAC back.
        play.outputs.now = BitPerfectAudioSink.FAILOVER_LIMIT_MS
        play.tick()
        play.outputs.androidListed = true
        assertTrue(play.offer())
        assertFalse(play.router.isBitPerfect)
        assertEquals(listOf(USB_DIRECT), play.outputs.attempts)
        assertEquals(play.allSamples, play.normal.samples)
    }

    @Test
    fun androidUsbChainFailsStepByStepAtOpen() {
        val play = Playback(BitPerfectMode.USB_ANDROID)
        play.outputs.refuse += listOf(ANDROID_MIXER, DIRECT_PCM)
        play.start()
        assertTrue(play.offer())
        assertFalse(play.router.isBitPerfect)
        assertEquals(listOf(ANDROID_MIXER, DIRECT_PCM), play.outputs.attempts)
        assertEquals(play.allSamples, play.normal.samples)
    }

    @Test
    fun failedClaimWaitsForTheDacBeforeTheNextStep() {
        val play = Playback(BitPerfectMode.USB_DIRECT)
        play.outputs.refuse += USB_DIRECT
        play.start()
        assertFalse(play.offer())
        // Android has not yet noticed the DAC leaving: the settle time still holds.
        assertFalse(play.offer())
        assertEquals(listOf(USB_DIRECT), play.outputs.attempts)
        play.outputs.androidListed = false
        play.outputs.now = 1_000
        assertFalse(play.offer())
        assertTrue(play.router.isBitPerfect)

        play.outputs.androidListed = true
        assertTrue(play.offer())
        assertEquals(listOf(USB_DIRECT, ANDROID_MIXER), play.outputs.attempts)
        assertEquals(12L, play.outputs.opened.single().written * 2)
        assertTrue(play.normal.samples.isEmpty())
    }

    @Test
    fun trackStartingDuringTheHandbackWaitsToo() {
        val play = Playback(BitPerfectMode.USB_DIRECT)
        play.outputs.refuse += USB_DIRECT
        play.start()
        assertFalse(play.offer())
        play.router.flush()
        play.outputs.androidListed = false
        play.start()
        assertTrue(play.router.isBitPerfect)
        assertFalse(play.offer())
        assertTrue(play.normal.samples.isEmpty())

        // The new stream starts from the top again: Direct USB is claimed once the DAC is back.
        play.outputs.refuse.clear()
        play.outputs.now = 1_000
        play.outputs.androidListed = true
        assertTrue(play.offer())
        assertEquals(USB_DIRECT, play.outputs.opened.single().driver)
    }

    @Test
    fun dacThatNeverReturnsEndsOnNormalOutput() {
        val play = Playback(BitPerfectMode.USB_DIRECT)
        play.outputs.refuse += USB_DIRECT
        play.start()
        assertFalse(play.offer())
        play.outputs.androidListed = false
        play.outputs.now = UsbHandback.LIMIT_MS + 1
        assertTrue(play.offer())
        assertFalse(play.router.isBitPerfect)
        assertEquals(play.allSamples, play.normal.samples)
    }
}
