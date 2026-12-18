package com.argon.luvionxt.playback.audio.bitperfect

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

@androidx.annotation.OptIn(UnstableApi::class)
class BitPerfectAudioSinkTest {

    /** A DAC that plays only when the test says so, holding [capacityFrames]. */
    internal open class FakeTransport(
        override val sampleRate: Int,
        override val channelCount: Int,
        override val outputBits: Int,
        private val capacityFrames: Int = 8192,
        override val driver: BitPerfectDriver = BitPerfectDriver.ANDROID_MIXER,
    ) : BitPerfectTransport {
        override val deviceName = "Fake DAC"
        override val generation = nextTransportGeneration()
        override val bufferSizeFrames = capacityFrames.toLong()
        val frameBytes = channelCount * outputBits / 8
        val bytes = java.io.ByteArrayOutputStream()
        var written = 0L
        var played = 0L
        var playing = false
        var stopped = false
        var released = false
        var failOnWrite = false
        var faultAfterWrite = false
        var fault: TransportFailure? = null
        var maxWriteFrames = Int.MAX_VALUE
        var staleHealth = false
        /** Frames Android threw away while moving the track: accepted, never presented. */
        var lostFrames = 0
        override var startHeadroomFrames = 0

        override fun write(buffer: ByteBuffer, generation: Long, startFrame: Long): WriteResult {
            assertEquals(this.generation, generation)
            assertEquals(written, startFrame)
            if (failOnWrite) return WriteResult.Failed(TransportFailure(FailureKind.ROUTE_CHANGED, "route_changed"))
            val room = (capacityFrames + lostFrames - (written - played)).toInt()
            val frames = minOf(room, buffer.remaining() / frameBytes, maxWriteFrames)
            if (frames == 0) return WriteResult.Backpressure
            val view = buffer.duplicate()
            repeat(frames * frameBytes) { bytes.write(view.get().toInt()) }
            written += frames
            if (faultAfterWrite) fault = TransportFailure(FailureKind.IO, "failed after accepting a prefix")
            return WriteResult.Accepted(frames)
        }

        override fun play() { playing = true }
        override fun pause() { playing = false }
        override fun flush() { written = 0; played = 0; bytes.reset() }
        override fun requestDrain(finalFrame: Long) {
            assertEquals(written, finalFrame)
            stopped = true
        }
        override fun healthCheck(): HealthSnapshot {
            val state = when {
                released -> TransportState.CLOSED
                fault != null -> TransportState.FAILED
                stopped && played == written -> TransportState.DRAINED
                stopped -> TransportState.DRAINING
                playing -> TransportState.RUNNING
                else -> TransportState.PAUSED
            }
            return HealthSnapshot(if (staleHealth) generation - 1 else generation, state, played, fault)
        }
        override fun close() { released = true }

        fun advance(frames: Long) {
            played = minOf(written, played + frames)
        }
    }

    internal class FakeOutputs : BitPerfectOutputs {
        val opened = mutableListOf<FakeTransport>()
        val statuses = mutableListOf<BitPerfectOutput.Status>()
        var available = true
        var failOpen = false
        val normalConfigurations = mutableListOf<Triple<Int, Int, Int>>()

        /** A DAC that stops here, as one on a capped USB-C dongle does. */
        var dacRate: Int? = null
        var dacBits: Int? = null
        var driver = BitPerfectDriver.ANDROID_MIXER
        var releases = 0
        var policyCurrent = true
        var maxWriteFrames = Int.MAX_VALUE
        private var owner: Any? = null

        override fun canOpen(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any) =
            available && (owner == null || owner === requester)

        override fun open(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any): BitPerfectTransport {
            if (failOpen) throw BitPerfectTransportException("unsupported")
            check(owner == null)
            owner = requester
            return FakeTransport(dacRate ?: sampleRate, channels, dacBits ?: maxOf(sourceBits, 24), driver = driver)
                .apply { maxWriteFrames = this@FakeOutputs.maxWriteFrames }
                .also(opened::add)
        }

        override fun release(requester: Any) {
            if (owner === requester) {
                releases++
                owner = null
            }
        }
        override fun publish(status: BitPerfectOutput.Status, requester: Any) { statuses += status }
        override fun publishIdle(requester: Any) = Unit
        override fun isPolicyCurrent(transport: BitPerfectTransport) = policyCurrent
        override fun reportAndroidMixerFallback(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any) {
            normalConfigurations.add(Triple(sampleRate, channels, sourceBits))
        }
        var pendingNormal = false
        override fun normalOutputPending() = pendingNormal

        /** Candidates left on the ladder after the one now open. */
        var remainingCandidates = 0
        val recovered = mutableListOf<TransportFailure>()
        override fun recover(transport: BitPerfectTransport, reason: TransportFailure, requester: Any): Boolean {
            if (remainingCandidates == 0) return false
            remainingCandidates--
            recovered += reason
            return true
        }
    }

    private fun format(rate: Int = 44100, encoding: Int = C.ENCODING_PCM_16BIT, delay: Int = 0): Format =
        Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_RAW)
            .setPcmEncoding(encoding)
            .setSampleRate(rate)
            .setChannelCount(2)
            .setEncoderDelay(delay)
            .build()

    private fun config(format: Format) = AudioSink.AudioSinkConfig.Builder(format).build()

    /** [frames] stereo 16-bit frames whose samples count up from [start]. */
    private fun pcm16(frames: Int, start: Int = 0): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(frames * 2) { buffer.putShort((start + it).toShort()) }
        buffer.flip()
        return buffer
    }

    @Test
    fun trimmedTracksShareOneTransportAndKeepTheirOwnTrim() {
        val outputs = FakeOutputs().apply { dacBits = 16 }
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(config(trimmed(delay = 1, padding = 2)))
        assertTrue(sink.handleBuffer(pcm16(5), 0, 1))
        sink.configure(config(trimmed(delay = 2, padding = 1)))
        assertTrue(sink.handleBuffer(pcm16(6, start = 100), 1_000, 1))
        sink.playToEndOfStream()

        val transport = outputs.opened.single()
        // Frames 1..2 of the first track, then 2..4 of the second.
        assertEquals(
            listOf(2, 3, 4, 5, 104, 105, 106, 107, 108, 109),
            samples(transport),
        )
    }

    @Test
    fun trackShorterThanItsPaddingLeavesThePreviousTailAlone() {
        val outputs = FakeOutputs().apply { dacBits = 16 }
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(config(trimmed(delay = 0, padding = 1)))
        assertTrue(sink.handleBuffer(pcm16(3), 0, 1))
        sink.configure(config(trimmed(delay = 0, padding = 8)))
        assertTrue(sink.handleBuffer(pcm16(2, start = 100), 1_000, 1))
        sink.configure(config(trimmed(delay = 0, padding = 0)))
        assertTrue(sink.handleBuffer(pcm16(1, start = 200), 2_000, 1))
        sink.playToEndOfStream()

        assertEquals(listOf(0, 1, 2, 3, 200, 201), samples(outputs.opened.single()))
    }

    @Test
    fun aJoinedTrackIsCalledExactOnlyOnceItIsHeard() {
        val outputs = FakeOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        val float = format(encoding = C.ENCODING_PCM_FLOAT)
        sink.configure(config(float))
        val rounded = ByteBuffer.allocateDirect(8).order(ByteOrder.LITTLE_ENDIAN).putFloat(0.1234567f).putFloat(-0.3f)
        rounded.flip()
        assertTrue(sink.handleBuffer(rounded, 0, 1))

        sink.configure(config(float.buildUpon().setId("next").build()))
        val silence = ByteBuffer.allocateDirect(8).order(ByteOrder.LITTLE_ENDIAN)
        assertTrue(sink.handleBuffer(silence, 1_000, 1))
        assertFalse("the rounded track is still playing", outputs.statuses.last().exact)

        outputs.opened.single().advance(2)
        sink.getCurrentPositionUs(false)
        assertTrue(outputs.statuses.last().exact)
    }

    @Test
    fun leadInSilencePrecedesTheMusicAndHoldsThePosition() {
        val fake = FakeOutputs().apply { dacBits = 16 }
        var heard = 0
        val outputs = object : BitPerfectOutputs by fake {
            override fun leadInMs(transport: BitPerfectTransport) = 100
            override fun leadInPlayed(transport: BitPerfectTransport) { heard++ }
        }
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(config(format(rate = 48000)))
        assertTrue(sink.handleBuffer(pcm16(10, start = 1), 2_000_000, 1))
        repeat(4) { sink.tick() }
        val transport = fake.opened.single()
        assertEquals(4_810L, transport.written)
        val written = samples(transport)
        assertTrue(written.take(9_600).all { it == 0 })
        assertEquals((1..20).toList(), written.drop(9_600))

        transport.advance(4_800)
        assertEquals(2_000_000, sink.getCurrentPositionUs(false))
        assertEquals(0, heard)
        assertFalse(fake.statuses.last().androidMixerOutputVerified && heard > 0)
        transport.advance(5)
        assertEquals(2_000_104, sink.getCurrentPositionUs(false))
        assertEquals(1, heard)
    }

    @Test
    fun aTrackShorterThanTheLeadInStillDrains() {
        val fake = FakeOutputs().apply { dacBits = 16 }
        val outputs = object : BitPerfectOutputs by fake {
            override fun leadInMs(transport: BitPerfectTransport) = 100
        }
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(config(format(rate = 48000)))
        assertTrue(sink.handleBuffer(pcm16(10), 0, 1))
        repeat(4) { sink.tick() }
        sink.playToEndOfStream()
        val transport = fake.opened.single()
        transport.advance(4_810)
        sink.tick()
        assertTrue(sink.isEnded())
    }

    /** Keeps a claim when asked, as Direct USB does, and records what became of it. */
    private class ParkingOutputs(val fake: FakeOutputs = FakeOutputs()) : BitPerfectOutputs by fake {
        var parks = 0
        var discards = 0
        override fun park(requester: Any): Boolean {
            parks++
            fake.release(requester)
            return true
        }
        override fun discardParked(requester: Any) { discards++ }
    }

    @Test
    fun aRateChangeAndASeekParkTheOutputInsteadOfClosingIt() {
        val outputs = ParkingOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(config(format(rate = 44100)))
        assertTrue(sink.handleBuffer(pcm16(441), 0, 1))
        val first = outputs.fake.opened.single()
        sink.configure(config(format(rate = 96000)))
        val next = pcm16(960)
        assertFalse(sink.handleBuffer(next, 10_000, 1))
        first.advance(441)
        assertTrue(sink.handleBuffer(next, 10_000, 1))
        assertEquals(1, outputs.parks)
        assertFalse(first.released)

        sink.flush()
        assertEquals(2, outputs.parks)
        assertEquals(0, outputs.discards)
    }

    @Test
    fun resetClosesTheOutputAndDiscardsAnyClaim() {
        val outputs = ParkingOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(config(format()))
        assertTrue(sink.handleBuffer(pcm16(441), 0, 1))
        sink.reset()
        assertEquals(0, outputs.parks)
        assertEquals(1, outputs.discards)
        assertTrue(outputs.fake.opened.single().released)
    }

    @Test
    fun aReductionScalesTheExclusiveStreamWithoutPenalizingBitPerfectStatus() {
        val fake = FakeOutputs()
        val outputs = object : BitPerfectOutputs by fake {
            override fun reductionGain(transport: BitPerfectTransport) = 0.5f
        }
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(config(format()))
        assertTrue(sink.handleBuffer(pcm16(441), 0, 1))
        fake.opened.single().advance(441)
        sink.tick()
        val status = fake.statuses.last()
        assertTrue(status.exact)
        assertEquals(0.5f, status.appliedGain, 0f)
    }

    @Test
    fun trimmedRateChangeStillReopens() {
        val outputs = FakeOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(config(trimmed(delay = 1, padding = 1)))
        assertTrue(sink.handleBuffer(pcm16(4), 0, 1))
        val first = outputs.opened.single()
        sink.configure(config(format(rate = 96000, delay = 1)))
        val next = pcm16(4)
        assertFalse(sink.handleBuffer(next, 10_000, 1))
        first.advance(2)
        assertTrue(sink.handleBuffer(next, 10_000, 1))
        assertTrue(first.released)
        assertEquals(3L, outputs.opened.last().written)
    }

    private fun trimmed(delay: Int, padding: Int): Format =
        format(delay = delay).buildUpon().setEncoderPadding(padding).build()

    private fun samples(transport: FakeTransport): List<Int> {
        val pcm = ByteBuffer.wrap(transport.bytes.toByteArray()).order(ByteOrder.LITTLE_ENDIAN)
        return List(pcm.remaining() / 2) { pcm.short.toInt() }
    }

    @Test
    fun nextTrimmedTrackStaysOnTheOpenTransport() {
        val outputs = FakeOutputs().apply { driver = BitPerfectDriver.USB_DIRECT }
        val sink = BitPerfectAudioSink(outputs)
        sink.configure(config(format(delay = 1)))
        sink.play()
        assertTrue(sink.handleBuffer(pcm16(4), 0, 1))
        val transport = outputs.opened.single()
        assertTrue(outputs.statuses.last().openingUsb)
        transport.advance(3)
        sink.getCurrentPositionUs(false)
        assertTrue(outputs.statuses.last().dacOutputVerified)

        sink.configure(config(format(delay = 2)))
        assertTrue(sink.handleBuffer(pcm16(4, start = 10), 0, 1))
        assertEquals(1, outputs.opened.size)
        assertFalse(transport.released)
        // Four frames, less one of priming, then four less two.
        assertEquals(5L, transport.written)
        assertTrue(outputs.statuses.last().dacOutputVerified)
    }

    @Test
    fun opensAtTheFirstBufferAndWritesSamplesUnchanged() {
        val outputs = FakeOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.configure(config(format()))
        assertTrue("nothing opens before audio arrives", outputs.opened.isEmpty())

        sink.play()
        assertTrue(sink.handleBuffer(pcm16(4), 1_000_000, 1))
        val transport = outputs.opened.single()
        assertTrue(transport.playing)
        val out = ByteBuffer.wrap(transport.bytes.toByteArray()).order(ByteOrder.LITTLE_ENDIAN)
        // 16-bit samples left-aligned into the 24-bit wire format.
        repeat(8) { index ->
            val sample = (out.get().toInt() and 255) or ((out.get().toInt() and 255) shl 8) or (out.get().toInt() shl 16)
            assertEquals(index shl 8, sample)
        }
        assertTrue(outputs.statuses.last().active)
        assertTrue(outputs.statuses.last().exact)
    }

    @Test
    fun positionFollowsFramesTheDeviceActuallyPlayed() {
        val outputs = FakeOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.configure(config(format(rate = 48000)))
        sink.play()
        assertEquals(AudioSink.CURRENT_POSITION_NOT_SET, sink.getCurrentPositionUs(false))
        sink.handleBuffer(pcm16(4800), 2_000_000, 1)
        assertEquals(2_000_000, sink.getCurrentPositionUs(false))
        outputs.opened.single().advance(2400)
        assertEquals(2_050_000, sink.getCurrentPositionUs(false))
    }

    @Test
    fun sameFormatContinuesGaplesslyOnOneTransport() {
        val outputs = FakeOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(config(format()))
        assertTrue(sink.handleBuffer(pcm16(441), 0, 1))
        // The next track: a new configure, same stream shape.
        sink.configure(config(format().buildUpon().setId("next").build()))
        assertTrue(sink.handleBuffer(pcm16(441), 10_000, 1))
        assertEquals(1, outputs.opened.size)
        assertFalse(outputs.opened.single().stopped)
    }

    @Test
    fun formatChangeDrainsTheOldStreamBeforeReopening() {
        val outputs = FakeOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(config(format(rate = 44100)))
        assertTrue(sink.handleBuffer(pcm16(441), 0, 1))
        val first = outputs.opened.single()

        sink.configure(config(format(rate = 96000)))
        val next = pcm16(960)
        assertFalse("must wait for the 44.1 kHz tail", sink.handleBuffer(next, 10_000, 1))
        assertTrue(first.stopped)
        assertEquals(1, outputs.opened.size)

        first.advance(441)
        assertTrue(sink.handleBuffer(next, 10_000, 1))
        assertTrue(first.released)
        assertEquals(96000, outputs.opened.last().sampleRate)
        assertEquals(10_000, sink.getCurrentPositionUs(false))
    }

    @Test
    fun endsOnlyOnceTheDeviceHasPlayedEverything() {
        val outputs = FakeOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(config(format()))
        sink.handleBuffer(pcm16(100), 0, 1)
        sink.playToEndOfStream()
        val transport = outputs.opened.single()
        assertTrue(transport.stopped)
        assertFalse(sink.isEnded())
        assertTrue(sink.hasPendingData())
        transport.advance(100)
        sink.getCurrentPositionUs(true)
        assertTrue(sink.isEnded())
    }

    @Test
    fun backpressureKeepsTheRemainderForTheNextCall() {
        val outputs = FakeOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(config(format()))
        val big = pcm16(20_000)
        assertFalse(sink.handleBuffer(big, 0, 1))
        val transport = outputs.opened.single()
        assertEquals(8192L, transport.written)
        transport.advance(8192)
        // Re-handed the same buffer, as the renderer does.
        while (!sink.handleBuffer(big, 0, 1)) transport.advance(8192)
        assertEquals(20_000L, transport.written)
        assertFalse(big.hasRemaining())
    }

    @Test
    fun flushFencesTheOldGenerationAndRestartsTheClock() {
        val outputs = FakeOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(config(format()))
        sink.handleBuffer(pcm16(441), 0, 1)
        sink.flush()
        assertEquals(AudioSink.CURRENT_POSITION_NOT_SET, sink.getCurrentPositionUs(false))
        sink.handleBuffer(pcm16(441), 30_000_000, 1)
        assertEquals(2, outputs.opened.size)
        assertTrue(outputs.opened.first().released)
        assertEquals(30_000_000, sink.getCurrentPositionUs(false))
    }

    @Test
    fun primedPcmRequestsDedicatedOutputAndTrimsAcrossBuffers() {
        val outputs = FakeOutputs().apply { dacBits = 16 }
        val sink = BitPerfectAudioSink(outputs)
        val decoded = format(rate = 48000, delay = 2).buildUpon().setEncoderPadding(1).build()
        assertTrue(sink.canAccept(decoded))
        sink.configure(config(decoded))
        sink.play()

        assertTrue(sink.handleBuffer(pcm16(1), 0, 1))
        assertTrue(sink.handleBuffer(pcm16(4, start = 2), 21, 1))
        sink.playToEndOfStream()

        val transport = outputs.opened.single()
        assertEquals(2L, transport.written)
        val pcm = ByteBuffer.wrap(transport.bytes.toByteArray()).order(ByteOrder.LITTLE_ENDIAN)
        for (sample in 4..7) assertEquals(sample, pcm.short.toInt())
    }

    @Test
    fun floatThatIsNotIntegerPcmIsReportedNotExact() {
        val outputs = FakeOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(config(format(encoding = C.ENCODING_PCM_FLOAT)))
        val buffer = ByteBuffer.allocateDirect(8).order(ByteOrder.LITTLE_ENDIAN).putFloat(0.1234567f).putFloat(-0.3f)
        buffer.flip()
        sink.handleBuffer(buffer, 0, 1)
        assertFalse(outputs.statuses.last().exact)
    }

    @Test
    fun directUsbVerifiesNative32BitOnlyAfterFramesAdvance() {
        val outputs = FakeOutputs().apply { driver = BitPerfectDriver.USB_DIRECT }
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(config(format(rate = 96000, encoding = C.ENCODING_PCM_32BIT)))
        val pcm = ByteBuffer.allocateDirect(8).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0x71234567).putInt(-0x71234567)
        pcm.flip()
        assertTrue(sink.handleBuffer(pcm, 0, 1))
        val transport = outputs.opened.single()
        assertFalse(outputs.statuses.last().dacOutputVerified)
        transport.advance(1)
        sink.getCurrentPositionUs(false)
        val status = outputs.statuses.last()
        assertTrue(status.dacOutputVerified)
        assertTrue(status.exact)
        assertEquals(32, status.validOutputBits)
        assertEquals(96000, status.sampleRateHz)
        assertEquals(2, status.channelCount)
        assertEquals(0x71234567, ByteBuffer.wrap(transport.bytes.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).int)
    }

    @Test
    fun trackBeyondTheDacIsConvertedAndNotCalledBitPerfect() {
        val outputs = FakeOutputs().apply { dacRate = 48000; dacBits = 16 }
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(config(format(rate = 96000, encoding = C.ENCODING_PCM_24BIT)))
        val frames = 9600
        val buffer = ByteBuffer.allocateDirect(frames * 6).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put(ByteArray(frames * 6))
        buffer.flip()
        assertTrue(sink.handleBuffer(buffer, 0, 1))
        sink.playToEndOfStream()

        val transport = outputs.opened.single()
        assertEquals(frames / 2L, transport.written)
        val status = outputs.statuses.last()
        assertTrue(status.dacLimited)
        assertFalse(status.exact)
        assertEquals(48000, status.sampleRateHz)
        assertEquals(16, status.outputBits)
        assertEquals(96000, status.sourceRateHz)
        assertEquals(24, status.sourceBits)

        // The clock runs at the DAC's rate: half the output frames is 50 ms of the track.
        transport.advance(2400)
        assertEquals(50_000, sink.getCurrentPositionUs(false))
        assertFalse(sink.isEnded())
        transport.advance(2400)
        sink.getCurrentPositionUs(true)
        assertTrue(sink.isEnded())
    }

    @Test
    fun trackTheDacCanTakeIsNotConverted() {
        val outputs = FakeOutputs().apply { dacRate = 44100; dacBits = 24 }
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(config(format(rate = 44100)))
        sink.handleBuffer(pcm16(4), 0, 1)
        assertFalse(outputs.statuses.last().dacLimited)
        assertTrue(outputs.statuses.last().exact)
    }

    @Test
    fun failedOpenIsRaisedAsRecoverable() {
        val outputs = FakeOutputs().apply { failOpen = true }
        val sink = BitPerfectAudioSink(outputs)
        sink.configure(config(format()))
        try {
            sink.handleBuffer(pcm16(10), 0, 1)
            fail("expected an initialization failure")
        } catch (error: AudioSink.InitializationException) {
            assertTrue(error.isRecoverable)
        }
    }

    @Test
    fun routeLossSurfacesAsRecoverableWriteError() {
        val outputs = FakeOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(config(format()))
        sink.handleBuffer(pcm16(10), 0, 1)
        outputs.opened.single().failOnWrite = true
        try {
            sink.handleBuffer(pcm16(10), 226, 1)
            fail("expected a write failure")
        } catch (error: AudioSink.WriteException) {
            assertTrue(error.isRecoverable)
        }
    }

    // ---- Idle release ---------------------------------------------------------------------

    @Test
    fun longPauseReleasesTheDeviceAndResumesAtTheSameFrame() {
        var now = 0L
        val outputs = FakeOutputs().apply { driver = BitPerfectDriver.USB_DIRECT }
        val sink = BitPerfectAudioSink(outputs) { now }
        sink.configure(config(format(rate = 48000)))
        sink.play()
        assertTrue(sink.handleBuffer(pcm16(4800), 0, 1))
        val first = outputs.opened.single()
        first.advance(1200)
        sink.pause()

        // Paused, Media3 keeps offering buffers: taken while there is room, the device kept open.
        now = BitPerfectAudioSink.IDLE_RELEASE_MS - 1
        val more = pcm16(4800, start = 9600)
        assertFalse(sink.handleBuffer(more, 100_000, 1))
        assertFalse(first.released)

        now = BitPerfectAudioSink.IDLE_RELEASE_MS
        assertFalse(sink.handleBuffer(more, 100_000, 1))
        assertTrue(first.released)
        assertEquals(1, outputs.releases)
        assertEquals(1, outputs.opened.size)
        assertTrue(sink.hasPendingData())
        assertFalse(sink.isEnded())

        sink.play()
        // The kept 8192 frames fill the new device; the 208 converted after them wait.
        assertFalse(sink.handleBuffer(more, 100_000, 1))
        val second = outputs.opened.last()
        assertEquals(2, outputs.opened.size)
        assertTrue(second.playing)
        assertEquals(25_000, sink.getCurrentPositionUs(false))
        // The new device starts with exactly what the old one had not played.
        val kept = first.bytes.toByteArray().copyOfRange(1200 * first.frameBytes, first.bytes.size())
        assertTrue(kept.contentEquals(second.bytes.toByteArray()))

        second.advance(2400)
        assertTrue(sink.handleBuffer(more, 100_000, 1))
        assertEquals(8192L + 208, second.written)
        assertEquals(75_000, sink.getCurrentPositionUs(false))
    }

    @Test
    fun anotherAppTakingTheAudioReleasesTheDacQuickly() {
        var now = 0L
        val wakes = mutableListOf<Pair<Long, () -> Unit>>()
        val fake = FakeOutputs().apply { driver = BitPerfectDriver.USB_DIRECT }
        var taken = false
        val outputs = object : BitPerfectOutputs by fake {
            override fun audioTakenByAnotherApp() = taken
        }
        val sink = BitPerfectAudioSink(outputs, { delay, check -> wakes += delay to check }) { now }
        sink.configure(config(format()))
        sink.play()
        sink.handleBuffer(pcm16(441), 0, 1)
        sink.pause()
        taken = true
        now = BitPerfectAudioSink.FOCUS_RELEASE_MS - 1
        sink.tick()
        assertFalse(fake.opened.single().released)

        now = wakes.first().first
        wakes.first().second()
        assertTrue(fake.opened.single().released)
    }

    @Test
    fun aReleasedDacIsClaimedOnlyOnceTheAudioStaysOurs() {
        var now = 0L
        val fake = FakeOutputs().apply { driver = BitPerfectDriver.USB_DIRECT }
        var taken = false
        val outputs = object : BitPerfectOutputs by fake {
            override fun audioTakenByAnotherApp() = taken
        }
        val sink = BitPerfectAudioSink(outputs) { now }
        sink.configure(config(format()))
        sink.play()
        sink.handleBuffer(pcm16(441), 0, 1)
        sink.pause()
        taken = true
        now = BitPerfectAudioSink.FOCUS_RELEASE_MS
        sink.tick()

        // The audio returns, and is taken again inside the wait.
        taken = false
        sink.play()
        now += BitPerfectAudioSink.RECLAIM_DELAY_MS - 1
        assertFalse(sink.handleBuffer(pcm16(441), 10_000, 1))
        sink.pause()
        now += 10
        sink.tick()
        assertEquals(1, fake.opened.size)

        sink.play()
        sink.flush()
        assertFalse(sink.handleBuffer(pcm16(441), 10_000, 1))
        now += BitPerfectAudioSink.RECLAIM_DELAY_MS
        sink.handleBuffer(pcm16(441), 10_000, 1)
        assertEquals(2, fake.opened.size)
    }

    @Test
    fun aListenersPlayClaimsAReleasedDacAtOnce() {
        var now = 0L
        val fake = FakeOutputs().apply { driver = BitPerfectDriver.USB_DIRECT }
        var taken = false
        var presses = 0
        val outputs = object : BitPerfectOutputs by fake {
            override fun audioTakenByAnotherApp() = taken
            override fun listenerActions() = presses
        }
        val sink = BitPerfectAudioSink(outputs) { now }
        sink.configure(config(format()))
        sink.play()
        sink.handleBuffer(pcm16(441), 0, 1)
        sink.pause()
        taken = true
        now = BitPerfectAudioSink.FOCUS_RELEASE_MS
        sink.tick()

        taken = false
        presses++
        sink.play()
        sink.handleBuffer(pcm16(441), 10_000, 1)
        assertEquals(2, fake.opened.size)
    }

    @Test
    fun directPcmOutputIsNeverReleasedIdle() {
        var now = 0L
        val outputs = FakeOutputs().apply { driver = BitPerfectDriver.DIRECT_PCM }
        val sink = BitPerfectAudioSink(outputs) { now }
        sink.configure(config(format()))
        sink.play()
        sink.handleBuffer(pcm16(441), 0, 1)
        sink.pause()
        now = 10 * BitPerfectAudioSink.IDLE_RELEASE_MS
        sink.handleBuffer(pcm16(441), 10_000, 1)
        assertFalse(outputs.opened.single().released)
    }

    @Test
    fun androidMixerOutputReleasesWhenIdleOrFocusTaken() {
        var now = 0L
        var taken = false
        val fake = FakeOutputs().apply { driver = BitPerfectDriver.ANDROID_MIXER }
        val outputs = object : BitPerfectOutputs by fake {
            override fun audioTakenByAnotherApp() = taken
        }
        val sink = BitPerfectAudioSink(outputs) { now }
        sink.configure(config(format()))
        sink.play()
        sink.handleBuffer(pcm16(441), 0, 1)
        sink.pause()
        taken = true
        now = BitPerfectAudioSink.FOCUS_RELEASE_MS
        sink.tick()
        assertTrue(fake.opened.single().released)
    }

    @Test
    fun failoverTimeoutNotifiesOutputsBeforeLatchingFinalFailure() {
        var now = 0L
        var timeouts = 0
        val fake = FakeOutputs().apply {
            driver = BitPerfectDriver.USB_DIRECT
            pendingNormal = true
        }
        val outputs = object : BitPerfectOutputs by fake {
            override fun open(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any): BitPerfectTransport =
                throw BitPerfectTransportException("warming", kind = FailureKind.FORMAT_REJECTED, awaitsHandback = true)
            override fun onFailoverTimeout(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any) {
                timeouts++
            }
        }
        val sink = BitPerfectAudioSink(outputs) { now }
        sink.configure(config(format()))
        sink.play()
        assertFalse(sink.handleBuffer(pcm16(441), 0, 1))
        now = BitPerfectAudioSink.FAILOVER_LIMIT_MS
        sink.tick()
        assertEquals(1, timeouts)
        assertNotNull(sink.pendingFailure())
    }

    @Test
    fun seekDuringALongPauseReopensOnlyAtPlay() {
        var now = 0L
        val outputs = FakeOutputs().apply { driver = BitPerfectDriver.AAUDIO_EXCLUSIVE }
        val sink = BitPerfectAudioSink(outputs) { now }
        sink.configure(config(format()))
        sink.play()
        sink.handleBuffer(pcm16(441), 0, 1)
        sink.pause()
        now = BitPerfectAudioSink.IDLE_RELEASE_MS
        sink.handleBuffer(pcm16(441), 10_000, 1)
        assertTrue(outputs.opened.single().released)

        sink.flush()
        val seeked = pcm16(441)
        assertFalse(sink.handleBuffer(seeked, 60_000_000, 1))
        assertEquals(1, outputs.opened.size)

        sink.play()
        assertTrue(sink.handleBuffer(seeked, 60_000_000, 1))
        assertEquals(2, outputs.opened.size)
        assertEquals(441L, outputs.opened.last().written)
        assertEquals(60_000_000, sink.getCurrentPositionUs(false))
    }

    @Test
    fun newTrackAfterIdleReleaseIsAcceptedWhilePaused() {
        var now = 0L
        val outputs = FakeOutputs().apply { driver = BitPerfectDriver.AAUDIO_EXCLUSIVE }
        val sink = BitPerfectAudioSink(outputs) { now }
        sink.configure(config(format()))
        sink.play()
        sink.handleBuffer(pcm16(441), 0, 1)
        sink.pause()
        now = BitPerfectAudioSink.IDLE_RELEASE_MS
        sink.handleBuffer(pcm16(441), 10_000, 1)
        assertTrue(outputs.opened.single().released)

        // A new track while still paused: the player needs it accepted to reach READY.
        sink.flush()
        sink.configure(config(format()))
        assertTrue(sink.handleBuffer(pcm16(441), 0, 1))
        assertEquals(2, outputs.opened.size)
    }

    // ---- Routing --------------------------------------------------------------------------

    /** Just enough of an AudioSink to see what the router hands it. */
    internal class RecordingSink : AudioSink by NoOpSink() {
        var configured: Format? = null
        var buffers = 0
        var pending = false
        var resets = 0
        var played = false
        val samples = mutableListOf<Short>()
        val timestamps = mutableListOf<Long>()
        var backpressure = false

        override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) { configured = audioSinkConfig.format }
        override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
            if (backpressure) return false
            buffers++
            timestamps += presentationTimeUs
            if (configured?.pcmEncoding == C.ENCODING_PCM_16BIT) {
                while (buffer.remaining() >= 2) samples += buffer.short
            }
            buffer.position(buffer.limit())
            return true
        }
        override fun hasPendingData() = pending
        override fun isEnded() = !pending
        override fun reset() { resets++ }
        override fun play() { played = true }
    }

    @Test
    fun routerForwardsEverythingWhileTheOutputIsUnavailable() {
        val outputs = FakeOutputs().apply { available = false }
        val normal = RecordingSink()
        val router = BitPerfectRoutingSink(normal, BitPerfectAudioSink(outputs))
        router.configure(config(format()))
        assertTrue(router.handleBuffer(pcm16(10), 0, 1))
        assertNotNull(normal.configured)
        assertEquals(1, normal.buffers)
        assertFalse(router.isBitPerfect)
        assertTrue(outputs.opened.isEmpty())
    }

    @Test
    fun routerFallsBackToNormalWhenTheOutputCannotOpen() {
        val outputs = FakeOutputs().apply { failOpen = true }
        val normal = RecordingSink()
        val router = BitPerfectRoutingSink(normal, BitPerfectAudioSink(outputs))
        router.play()
        val format = format()
        router.configure(config(format))
        assertTrue(router.isBitPerfect)
        assertTrue(router.handleBuffer(pcm16(10), 0, 1))
        assertFalse(router.isBitPerfect)
        assertSame(format, normal.configured)
        assertEquals(1, normal.buffers)
        assertTrue(normal.played)
    }

    @Test
    fun routerReportsTheDecodedFallbackFormatOnceWhenNormalPlaybackBegins() {
        val outputs = FakeOutputs().apply { available = false }
        val router = BitPerfectRoutingSink(RecordingSink(), BitPerfectAudioSink(outputs))
        router.configure(config(format(rate = 96000, encoding = C.ENCODING_PCM_24BIT)))
        assertTrue(outputs.normalConfigurations.isEmpty())

        router.play()
        router.handleBuffer(ByteBuffer.allocate(12), 0, 1)
        router.handleBuffer(ByteBuffer.allocate(12), 1_000, 1)
        assertEquals(listOf(Triple(96000, 2, 24)), outputs.normalConfigurations)
        assertFalse(router.isBitPerfect)
    }

    @Test
    fun routerLetsTheOutgoingSinkFinishBeforeSwitching() {
        val outputs = FakeOutputs()
        val normal = RecordingSink()
        val router = BitPerfectRoutingSink(normal, BitPerfectAudioSink(outputs))
        router.play()
        // The USB format was unavailable when the normal path was selected.
        outputs.available = false
        router.configure(config(format()))
        router.handleBuffer(pcm16(10), 0, 1)
        normal.pending = true
        // The ordinary output still has audio when the USB format becomes available.
        outputs.available = true
        router.configure(config(format()))
        assertFalse(router.handleBuffer(pcm16(10), 1_000, 1))
        assertTrue(outputs.opened.isEmpty())
        normal.pending = false
        assertTrue(router.handleBuffer(pcm16(10), 1_000, 1))
        assertEquals(1, normal.resets)
        assertEquals(1, outputs.opened.size)
    }

    /** A local 5.1 file (a Dolby track decoded to PCM, say) after a lossless stereo one. */
    @Test
    fun multichannelLocalTrackPlaysOnNormalOutputAfterBitPerfect() {
        val outputs = FakeOutputs()
        val normal = RecordingSink()
        val router = BitPerfectRoutingSink(normal, BitPerfectAudioSink(outputs))
        router.play()
        router.configure(config(format()))
        assertTrue(router.handleBuffer(pcm16(10), 0, 1))
        assertTrue(router.isBitPerfect)

        val surround = format().buildUpon().setChannelCount(6).build()
        router.configure(config(surround))
        assertFalse(router.isBitPerfect)
        val sixChannels = ByteBuffer.allocateDirect(12 * 4).order(ByteOrder.LITTLE_ENDIAN)
        // The stereo tail plays out on the DAC first.
        assertFalse(router.handleBuffer(sixChannels, 1_000, 1))
        outputs.opened.single().advance(10)
        assertTrue(router.handleBuffer(sixChannels, 1_000, 1))
        assertSame(surround, normal.configured)
        assertTrue(outputs.opened.single().released)
    }

    @Test
    fun failedOpenWaitsForAndroidBeforeConsumingTheFallbackBuffer() {
        val outputs = FakeOutputs().apply { failOpen = true; pendingNormal = true }
        val normal = RecordingSink()
        val router = BitPerfectRoutingSink(normal, BitPerfectAudioSink(outputs))
        router.configure(config(format()))
        router.play()
        val input = pcm16(10)
        assertFalse(router.handleBuffer(input, 0, 1))
        assertEquals(0, normal.buffers)
        assertEquals(0, input.position())
        assertFalse(router.isBitPerfect)
        outputs.pendingNormal = false
        assertTrue(router.handleBuffer(input, 0, 1))
        assertEquals(1, normal.buffers)
        assertTrue(normal.played)
    }

    @Test
    fun failedWriteWaitsForAndroidBeforeHandingOverTheNextBuffer() {
        val outputs = FakeOutputs()
        val normal = RecordingSink()
        val router = BitPerfectRoutingSink(normal, BitPerfectAudioSink(outputs))
        router.configure(config(format()))
        router.play()
        assertTrue(router.handleBuffer(pcm16(10), 0, 1))
        outputs.opened.single().failOnWrite = true
        outputs.pendingNormal = true
        val input = pcm16(10)
        assertFalse(router.handleBuffer(input, 1_000, 1))
        assertEquals(0, normal.buffers)
        outputs.pendingNormal = false
        assertTrue(router.handleBuffer(input, 1_000, 1))
        assertEquals(2, normal.buffers)
    }

    @Test
    fun positiveShortWriteThenFaultReplaysFromConfirmedFrameWithSingleTrim() {
        val outputs = FakeOutputs().apply { dacBits = 16 }
        val normal = RecordingSink()
        val router = BitPerfectRoutingSink(normal, BitPerfectAudioSink(outputs))
        val input = format(rate = 48000, delay = 2).buildUpon().setEncoderPadding(1).build()
        router.configure(config(input))
        router.play()

        assertTrue(router.handleBuffer(pcm16(6), 1_000_000, 1))
        val transport = outputs.opened.single()
        transport.advance(2)
        transport.maxWriteFrames = 1
        transport.faultAfterWrite = true
        assertTrue(router.handleBuffer(pcm16(5, start = 12), 1_000_125, 1))
        assertFalse(router.isBitPerfect)
        assertTrue(transport.released)
        assertEquals(4L, transport.written)
        assertEquals(0, normal.configured?.encoderDelay)
        assertEquals(0, normal.configured?.encoderPadding)

        router.playToEndOfStream()
        assertEquals((8..19).map(Int::toShort), normal.samples)
        assertEquals(1_000_041L, normal.timestamps.first())
        assertTrue(router.isEnded())
    }

    @Test
    fun drainFaultReplaysWithoutAnotherRendererBuffer() {
        val outputs = FakeOutputs().apply { dacBits = 16 }
        val normal = RecordingSink()
        val router = BitPerfectRoutingSink(normal, BitPerfectAudioSink(outputs))
        router.configure(config(format(rate = 48000)))
        router.play()
        assertTrue(router.handleBuffer(pcm16(10), 0, 1))
        val transport = outputs.opened.single()
        transport.advance(4)
        router.playToEndOfStream()
        assertTrue(transport.stopped)
        transport.fault = TransportFailure(FailureKind.TIMEOUT, "drain stalled")
        router.getCurrentPositionUs(true)
        assertEquals((8..19).map(Int::toShort), normal.samples)
        assertEquals(listOf(83L), normal.timestamps)
        assertTrue(router.isEnded())
    }

    @Test
    fun rateConvertedFailureReplaysDecodedSourceAtItsOriginalRate() {
        val outputs = FakeOutputs().apply { dacRate = 48000; dacBits = 16 }
        val normal = RecordingSink()
        val router = BitPerfectRoutingSink(normal, BitPerfectAudioSink(outputs))
        router.configure(config(format(rate = 96000)))
        router.play()
        assertTrue(router.handleBuffer(pcm16(1024), 1_000_000, 1))
        val transport = outputs.opened.single()
        transport.advance(256)
        transport.fault = TransportFailure(FailureKind.IO, "transport disconnected")
        router.getCurrentPositionUs(false)

        assertEquals(96000, normal.configured?.sampleRate)
        assertEquals((1024..2047).map(Int::toShort), normal.samples)
        assertEquals(listOf(1_005_333L), normal.timestamps)
    }

    @Test
    fun retiringTransportReplaysOldFormatBeforeAcceptingNewFormat() {
        val outputs = FakeOutputs().apply { dacBits = 16 }
        val normal = RecordingSink()
        val router = BitPerfectRoutingSink(normal, BitPerfectAudioSink(outputs))
        router.configure(config(format(rate = 48000)))
        router.play()
        assertTrue(router.handleBuffer(pcm16(10), 0, 1))
        val first = outputs.opened.single()
        first.advance(4)

        val nextFormat = format().buildUpon().setChannelCount(6).build()
        val next = ByteBuffer.allocateDirect(12)
        router.configure(config(nextFormat))
        router.getCurrentPositionUs(false)
        assertTrue(first.stopped)
        assertEquals(0, normal.buffers)
        first.fault = TransportFailure(FailureKind.TIMEOUT, "drain stalled")
        router.getCurrentPositionUs(false)
        assertTrue(router.handleBuffer(next, 1_000, 1))
        assertTrue(first.released)
        assertSame(nextFormat, normal.configured)
        assertEquals((8..19).map(Int::toShort), normal.samples.take(12))
        assertEquals(listOf(83L, 1_000L), normal.timestamps)
    }

    @Test
    fun seekDuringHandoffDropsReplayedTailAndStaysOnNormalForTheConfiguration() {
        val outputs = FakeOutputs().apply { dacBits = 16 }
        val normal = RecordingSink().apply { backpressure = true }
        val router = BitPerfectRoutingSink(normal, BitPerfectAudioSink(outputs))
        router.configure(config(format(delay = 2)))
        router.play()
        assertTrue(router.handleBuffer(pcm16(10), 0, 1))
        outputs.policyCurrent = false
        router.getCurrentPositionUs(false)
        assertFalse(router.isBitPerfect)
        assertTrue(normal.samples.isEmpty())

        router.flush()
        normal.backpressure = false
        assertTrue(router.handleBuffer(pcm16(3, start = 100), 100_000, 1))
        assertEquals((100..105).map(Int::toShort), normal.samples)
        assertEquals(listOf(100_000L), normal.timestamps)
        assertEquals(1, outputs.opened.size)
    }

    @Test
    fun policyInvalidationHandsOffAtTheNextPositionTick() {
        val outputs = FakeOutputs().apply { driver = BitPerfectDriver.USB_DIRECT }
        val normal = RecordingSink()
        val router = BitPerfectRoutingSink(normal, BitPerfectAudioSink(outputs))
        router.configure(config(format(rate = 48000)))
        router.play()
        assertTrue(router.handleBuffer(pcm16(12), 1_000_000, 1))
        val transport = outputs.opened.single()
        transport.advance(5)
        outputs.policyCurrent = false

        router.getCurrentPositionUs(false)

        assertFalse(router.isBitPerfect)
        assertTrue(transport.released)
        assertEquals((10..23).map(Int::toShort), normal.samples)
        assertEquals(listOf(1_000_104L), normal.timestamps)
        assertEquals(1, outputs.opened.size)
    }

    @Test
    fun staleGenerationHealthCannotRetireStagedFrames() {
        val outputs = FakeOutputs().apply { dacBits = 16 }
        val normal = RecordingSink()
        val router = BitPerfectRoutingSink(normal, BitPerfectAudioSink(outputs))
        router.configure(config(format()))
        router.play()
        assertTrue(router.handleBuffer(pcm16(6), 0, 1))
        val transport = outputs.opened.single()
        transport.advance(6)
        transport.staleHealth = true
        router.getCurrentPositionUs(false)
        assertTrue(router.hasPendingData())

        outputs.policyCurrent = false
        router.getCurrentPositionUs(false)
        assertEquals((0..11).map(Int::toShort), normal.samples)
        assertTrue(transport.released)
    }

    @Test
    fun firstWriteBackpressureTimesOutOnlyWhilePlaying() {
        var now = 0L
        val outputs = FakeOutputs().apply { maxWriteFrames = 0 }
        val normal = RecordingSink()
        val router = BitPerfectRoutingSink(normal, BitPerfectAudioSink(outputs) { now })
        router.configure(config(format()))
        router.play()
        assertTrue(router.handleBuffer(pcm16(10), 0, 1))
        router.pause()

        now = 60_000L
        router.getCurrentPositionUs(false)
        assertTrue(router.isBitPerfect)
        router.play()
        router.getCurrentPositionUs(false)
        assertTrue(router.isBitPerfect)

        now += 2_000L
        router.getCurrentPositionUs(false)
        assertFalse(router.isBitPerfect)
        assertEquals((0..19).map(Int::toShort), normal.samples)
    }

    @Test
    fun secondRouterCannotFenceTheFirstRoutersLease() {
        val outputs = FakeOutputs()
        val first = BitPerfectRoutingSink(RecordingSink(), BitPerfectAudioSink(outputs))
        first.configure(config(format()))
        first.play()
        assertTrue(first.handleBuffer(pcm16(10), 0, 1))

        val second = BitPerfectRoutingSink(RecordingSink(), BitPerfectAudioSink(outputs))
        second.configure(config(format()))
        second.play()
        assertFalse(second.isBitPerfect)
        assertTrue(second.handleBuffer(pcm16(10), 0, 1))
        second.reset()
        assertTrue(first.isBitPerfect)
        assertFalse(outputs.opened.single().released)
        assertEquals(0, outputs.releases)
    }

    // ---- Outputs that discard their first writes -----------------------------------------

    /** Frames the output ends up holding; it starts only once that fills its buffer. */
    private fun heldAfterFeeding(headroom: Int, lost: Int = 4096): Long {
        val outputs = object : BitPerfectOutputs by FakeOutputs() {
            lateinit var transport: FakeTransport
            override fun open(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any): BitPerfectTransport =
                FakeTransport(sampleRate, channels, 24, capacityFrames = 22_050, driver = BitPerfectDriver.DIRECT_PCM)
                    .apply { lostFrames = lost; startHeadroomFrames = headroom }
                    .also { transport = it }

            override fun release(requester: Any) = Unit
        }
        val sink = BitPerfectAudioSink(outputs)
        sink.configure(config(format()))
        sink.play()
        val input = pcm16(40_000)
        repeat(20) { sink.handleBuffer(input, 0, 1) }
        return outputs.transport.written - outputs.transport.lostFrames
    }

    @Test
    fun headroomLetsAnOutputThatLostItsFirstWritesStillFill() {
        assertTrue(heldAfterFeeding(headroom = 0) < 22_050)
        assertTrue(heldAfterFeeding(headroom = BitPerfectAudioSink.CHUNK_FRAMES) >= 22_050)
        // A whole spare buffer covers losing far more of the start than one chunk.
        assertTrue(heldAfterFeeding(headroom = 22_050, lost = 16_000) >= 22_050)
    }

    @Test
    fun drainEndsWhenOnlyDiscardedFramesRemain() {
        assertTrue(drainedShortOfLostFrames(remaining = 4_096, confirmed = 90_000, bufferFrames = 22_050, idleMs = 500))
        assertFalse("still moving", drainedShortOfLostFrames(4_096, 90_000, 22_050, idleMs = 499))
        assertFalse("never started", drainedShortOfLostFrames(4_096, confirmed = 0, bufferFrames = 22_050, idleMs = 900))
        assertFalse("too much left", drainedShortOfLostFrames(30_000, 90_000, 22_050, idleMs = 900))
    }

    @Test
    fun fallbackToALargerOutputGetsRoomToFillIt() {
        val outputs = object : BitPerfectOutputs by FakeOutputs() {
            val opened = mutableListOf<FakeTransport>()
            override fun open(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any): BitPerfectTransport {
                val first = opened.isEmpty()
                return FakeTransport(
                    sampleRate, channels, 24,
                    capacityFrames = if (first) 2_048 else 22_050,
                    driver = if (first) BitPerfectDriver.USB_DIRECT else BitPerfectDriver.DIRECT_PCM,
                ).apply {
                    if (!first) {
                        lostFrames = 4_096
                        startHeadroomFrames = 22_050
                    }
                }.also(opened::add)
            }

            override fun recover(transport: BitPerfectTransport, reason: TransportFailure, requester: Any) =
                opened.size == 1

            override fun release(requester: Any) = Unit
        }
        val sink = BitPerfectAudioSink(outputs)
        sink.configure(config(format()))
        sink.play()
        val input = pcm16(40_000)
        sink.handleBuffer(input, 0, 1)
        outputs.opened.single().fault = TransportFailure(FailureKind.TIMEOUT, "stalled")
        sink.getCurrentPositionUs(false)
        repeat(20) { sink.handleBuffer(input, 0, 1) }
        val second = outputs.opened.last()
        assertEquals(2, outputs.opened.size)
        assertTrue(second.written - second.lostFrames >= 22_050)
    }

    // ---- Recovery ladder ------------------------------------------------------------------

    private val stalled = TransportFailure(FailureKind.TIMEOUT, "stalled")

    @Test
    fun stalledOutputReplaysUnconfirmedPcmIntoTheNextCandidate() {
        val outputs = FakeOutputs().apply { dacBits = 16; remainingCandidates = 1 }
        val normal = RecordingSink()
        val router = BitPerfectRoutingSink(normal, BitPerfectAudioSink(outputs))
        router.configure(config(format()))
        router.play()
        assertTrue(router.handleBuffer(pcm16(10), 0, 1))
        val first = outputs.opened.single()
        first.advance(4)
        first.fault = stalled

        router.getCurrentPositionUs(false)
        assertTrue(first.released)
        assertTrue(router.isBitPerfect)
        assertTrue(router.hasPendingData())
        assertFalse(router.isEnded())
        router.getCurrentPositionUs(false)

        val second = outputs.opened.last()
        assertEquals(2, outputs.opened.size)
        assertEquals(6L, second.written)
        assertTrue(second.playing)
        assertTrue(first.bytes.toByteArray().copyOfRange(16, 40).contentEquals(second.bytes.toByteArray()))
        assertEquals(listOf(stalled), outputs.recovered)
        assertTrue(normal.samples.isEmpty())
    }

    @Test
    fun exhaustedLadderHandsEveryUnconfirmedFrameToNormalOutput() {
        val outputs = FakeOutputs().apply { dacBits = 16; remainingCandidates = 1 }
        val normal = RecordingSink()
        val router = BitPerfectRoutingSink(normal, BitPerfectAudioSink(outputs))
        router.configure(config(format()))
        router.play()
        assertTrue(router.handleBuffer(pcm16(6), 0, 1))
        outputs.opened.single().fault = stalled
        router.getCurrentPositionUs(false)
        router.getCurrentPositionUs(false)
        outputs.opened.last().fault = stalled
        router.getCurrentPositionUs(false)

        assertFalse(router.isBitPerfect)
        assertEquals(2, outputs.opened.size)
        assertEquals((0..11).map(Int::toShort), normal.samples)
    }

    @Test
    fun nextCandidateThatCannotOpenFallsBackToNormalOutput() {
        val outputs = FakeOutputs().apply { dacBits = 16; remainingCandidates = 1 }
        val normal = RecordingSink()
        val router = BitPerfectRoutingSink(normal, BitPerfectAudioSink(outputs))
        router.configure(config(format()))
        router.play()
        assertTrue(router.handleBuffer(pcm16(6), 0, 1))
        outputs.opened.single().fault = stalled
        router.getCurrentPositionUs(false)
        outputs.failOpen = true
        router.getCurrentPositionUs(false)

        assertFalse(router.isBitPerfect)
        assertEquals((0..11).map(Int::toShort), normal.samples)
        assertEquals(stalled.message, outputs.statuses.last().fallbackReason)
    }

    @Test
    fun recoveryWaitsForTheDacToReturnToAndroid() {
        val outputs = FakeOutputs().apply { dacBits = 16; remainingCandidates = 1 }
        val router = BitPerfectRoutingSink(RecordingSink(), BitPerfectAudioSink(outputs))
        router.configure(config(format()))
        router.play()
        assertTrue(router.handleBuffer(pcm16(6), 0, 1))
        outputs.opened.single().fault = stalled
        outputs.pendingNormal = true
        router.getCurrentPositionUs(false)
        val input = pcm16(6, start = 12)
        assertFalse(router.handleBuffer(input, 136, 1))
        assertEquals(1, outputs.opened.size)

        outputs.pendingNormal = false
        assertTrue(router.handleBuffer(input, 136, 1))
        assertEquals(2, outputs.opened.size)
        assertEquals(12L, outputs.opened.last().written)
    }

    @Test
    fun drainFaultRecoversAndStillEnds() {
        val outputs = FakeOutputs().apply { dacBits = 16; remainingCandidates = 1 }
        val router = BitPerfectRoutingSink(RecordingSink(), BitPerfectAudioSink(outputs))
        router.configure(config(format()))
        router.play()
        assertTrue(router.handleBuffer(pcm16(6), 0, 1))
        router.playToEndOfStream()
        outputs.opened.single().fault = stalled
        router.getCurrentPositionUs(true)
        assertFalse(router.isEnded())
        router.getCurrentPositionUs(true)
        val second = outputs.opened.last()
        assertEquals(6L, second.written)
        second.advance(6)
        router.getCurrentPositionUs(true)
        assertTrue(router.isEnded())
    }

    @Test
    fun aPolicyChangeAsksForAnotherPlanBeforeNormalOutputIsConsidered() {
        val outputs = FakeOutputs().apply { dacBits = 16; remainingCandidates = 1 }
        val router = BitPerfectRoutingSink(RecordingSink(), BitPerfectAudioSink(outputs))
        router.configure(config(format()))
        router.play()
        assertTrue(router.handleBuffer(pcm16(6), 0, 1))
        outputs.policyCurrent = false
        router.getCurrentPositionUs(false)
        // Our own decision replaced the route: it is a re-plan (flagged as policy), not a fall back.
        assertTrue(router.isBitPerfect)
        assertTrue(outputs.recovered.single().policy)
    }

    @Test
    fun normalOutputWaitsWhileTheDacReturnsToAndroid() {
        val outputs = FakeOutputs().apply { available = false; pendingNormal = true }
        val normal = RecordingSink()
        val router = BitPerfectRoutingSink(normal, BitPerfectAudioSink(outputs))
        router.configure(config(format()))
        assertFalse(router.handleBuffer(pcm16(10), 0, 1))
        assertEquals(0, normal.buffers)
        outputs.pendingNormal = false
        assertTrue(router.handleBuffer(pcm16(10), 0, 1))
        assertEquals(1, normal.buffers)
    }

    @Test
    fun resumeDrainsMultiChunkHighRateTailAndKeepsFrameAlignment() {
        listOf(
            Triple(96000, C.ENCODING_PCM_24BIT, 24),
            Triple(384000, C.ENCODING_PCM_32BIT, 32),
        ).forEach { (rate, encoding, bits) ->
            var now = 0L
            val capacityFrames = (rate * 3) / 5 // ~600 ms ring buffer
            val outputs = object : BitPerfectOutputs by FakeOutputs().apply({
                driver = BitPerfectDriver.USB_DIRECT
                dacBits = bits
            }) {
                val opened = mutableListOf<FakeTransport>()
                var releases = 0
                override fun open(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any): BitPerfectTransport =
                    FakeTransport(sampleRate, channels, bits, capacityFrames, BitPerfectDriver.USB_DIRECT)
                        .apply { maxWriteFrames = 256 * 1024 / frameBytes }
                        .also(opened::add)

                override fun release(requester: Any) { releases++ }
            }
            val sink = BitPerfectAudioSink(outputs) { now }
            sink.configure(config(format(rate = rate, encoding = encoding)))
            sink.play()

            val frameBytes = 2 * (bits / 8)
            val prePauseFrames = 50_000
            val initial = ByteBuffer.allocateDirect(prePauseFrames * frameBytes).order(ByteOrder.LITTLE_ENDIAN)
            initial.position(prePauseFrames * frameBytes).flip()
            assertTrue(sink.handleBuffer(initial, 0, 1))
            val first = outputs.opened.single()
            assertTrue(first.written * frameBytes > 256 * 1024)

            sink.pause()
            now = BitPerfectAudioSink.IDLE_RELEASE_MS
            val resumeInput = ByteBuffer.allocateDirect(4096 * frameBytes).order(ByteOrder.LITTLE_ENDIAN)
            resumeInput.position(4096 * frameBytes).flip()
            assertFalse(sink.handleBuffer(resumeInput, 1_000_000, 1))
            assertTrue(first.released)

            sink.play()
            assertTrue(sink.handleBuffer(resumeInput, 1_000_000, 1))
            val second = outputs.opened.last()
            assertEquals(2, outputs.opened.size)
            assertEquals(prePauseFrames.toLong() + 4096L, second.written)
            assertTrue(second.playing)
        }
    }

    @Test
    fun slowTrackSwitchBufferingDoesNotDeadlockDirectUsb() {
        var now = 0L
        val outputs = FakeOutputs().apply { driver = BitPerfectDriver.USB_DIRECT }
        val sink = BitPerfectAudioSink(outputs) { now }

        // Track 1: 44.1 kHz 16-bit playing
        sink.configure(config(format(rate = 44100, encoding = C.ENCODING_PCM_16BIT)))
        sink.play()
        assertTrue(sink.handleBuffer(pcm16(441), 0, 1))
        val first = outputs.opened.single()

        // Skip to Track 2 (96 kHz 24-bit): ExoPlayer pauses, flushes, downloads for 4s (> 500 ms),
        // then configures and offers the first buffer while still in BUFFERING (playing == false).
        sink.pause()
        sink.flush()
        now += 4_000L
        sink.configure(config(format(rate = 96000, encoding = C.ENCODING_PCM_24BIT)))
        val track2Buf = ByteBuffer.allocateDirect(480 * 6).order(ByteOrder.LITTLE_ENDIAN)
        track2Buf.position(480 * 6).flip()
        assertTrue(sink.handleBuffer(track2Buf, 0, 1))
        assertTrue(first.released)
        assertEquals(2, outputs.opened.size)
        val second = outputs.opened.last()
        assertEquals(96000, second.sampleRate)
        assertEquals(480L, second.written)

        // Second buffer 3 ms later while still pre-rolling must NOT immediately re-suspend.
        now += 3L
        val track2Buf2 = ByteBuffer.allocateDirect(480 * 6).order(ByteOrder.LITTLE_ENDIAN)
        track2Buf2.position(480 * 6).flip()
        assertTrue(sink.handleBuffer(track2Buf2, 5_000, 1))
        assertFalse(second.released)

        sink.play()
        assertTrue(second.playing)

        // Skip to Track 3 (same 96 kHz 24-bit format, decoder reused without configure()):
        sink.pause()
        sink.flush()
        now += 4_000L
        val track3Buf = ByteBuffer.allocateDirect(480 * 6).order(ByteOrder.LITTLE_ENDIAN)
        track3Buf.position(480 * 6).flip()
        assertTrue(sink.handleBuffer(track3Buf, 0, 1))
        assertTrue(second.released)
        assertEquals(480L, outputs.opened.last().written)
    }

    @Test
    fun automaticBuiltInHiResAndUsbDacRoutingFollowsNewestOutputAndPicker() {
        // Android 13 DAP with wired headphones/4.4 mm only -> automatically uses built-in Hi-Res (DAP_EXCLUSIVE)
        assertEquals(
            com.argon.luvionxt.data.settings.BitPerfectMode.DAP_EXCLUSIVE,
            BitPerfectOutput.resolveEffectiveMode(
                configuredMode = com.argon.luvionxt.data.settings.BitPerfectMode.USB_DIRECT,
                selectedOutputKind = null,
                hasUsbDirectDevice = false,
                hasAndroidUsbDevice = false,
                hasWiredHiResDevice = true,
                hasBluetoothOutput = false,
                sdkInt = 33,
            ),
        )
        // Same DAP with USB DAC plugged in -> hot-switches automatically to Direct USB
        assertEquals(
            com.argon.luvionxt.data.settings.BitPerfectMode.USB_DIRECT,
            BitPerfectOutput.resolveEffectiveMode(
                configuredMode = com.argon.luvionxt.data.settings.BitPerfectMode.USB_DIRECT,
                selectedOutputKind = null,
                hasUsbDirectDevice = true,
                hasAndroidUsbDevice = true,
                hasWiredHiResDevice = true,
                hasBluetoothOutput = false,
                sdkInt = 33,
            ),
        )
        // Android 14+ phone with USB DAC -> uses Android USB bit-perfect
        assertEquals(
            com.argon.luvionxt.data.settings.BitPerfectMode.USB_ANDROID,
            BitPerfectOutput.resolveEffectiveMode(
                configuredMode = com.argon.luvionxt.data.settings.BitPerfectMode.USB_ANDROID,
                selectedOutputKind = null,
                hasUsbDirectDevice = true,
                hasAndroidUsbDevice = true,
                hasWiredHiResDevice = false,
                hasBluetoothOutput = false,
                sdkInt = 34,
            ),
        )
        // Bluetooth connected last -> the USB DAC and wired jack are left alone
        assertEquals(
            com.argon.luvionxt.data.settings.BitPerfectMode.OFF,
            BitPerfectOutput.resolveEffectiveMode(
                configuredMode = com.argon.luvionxt.data.settings.BitPerfectMode.USB_DIRECT,
                selectedOutputKind = null,
                hasUsbDirectDevice = true,
                hasAndroidUsbDevice = true,
                hasWiredHiResDevice = true,
                hasBluetoothOutput = true,
                sdkInt = 34,
                newestOutputKind = com.argon.luvionxt.playback.AudioRouting.Kind.BLUETOOTH,
            ),
        )
        // Explicit Output Picker choice: Wired wins over USB; Bluetooth/Phone stays standard audio
        assertEquals(
            com.argon.luvionxt.data.settings.BitPerfectMode.DAP_EXCLUSIVE,
            BitPerfectOutput.resolveEffectiveMode(
                configuredMode = com.argon.luvionxt.data.settings.BitPerfectMode.USB_DIRECT,
                selectedOutputKind = com.argon.luvionxt.playback.AudioRouting.Kind.WIRED,
                hasUsbDirectDevice = true,
                hasAndroidUsbDevice = true,
                hasWiredHiResDevice = true,
                hasBluetoothOutput = false,
                sdkInt = 34,
            ),
        )
        assertEquals(
            com.argon.luvionxt.data.settings.BitPerfectMode.OFF,
            BitPerfectOutput.resolveEffectiveMode(
                configuredMode = com.argon.luvionxt.data.settings.BitPerfectMode.USB_DIRECT,
                selectedOutputKind = com.argon.luvionxt.playback.AudioRouting.Kind.BLUETOOTH,
                hasUsbDirectDevice = true,
                hasAndroidUsbDevice = true,
                hasWiredHiResDevice = true,
                hasBluetoothOutput = true,
                sdkInt = 34,
            ),
        )
        // Mode OFF -> always OFF
        assertEquals(
            com.argon.luvionxt.data.settings.BitPerfectMode.OFF,
            BitPerfectOutput.resolveEffectiveMode(
                configuredMode = com.argon.luvionxt.data.settings.BitPerfectMode.OFF,
                selectedOutputKind = null,
                hasUsbDirectDevice = true,
                hasAndroidUsbDevice = true,
                hasWiredHiResDevice = true,
                hasBluetoothOutput = false,
                sdkInt = 34,
            ),
        )
    }

    @Test
    fun shortFiveSecondPauseKeepsUsbDacOpenWhileFocusLossStillReleasesAtHalfSecond() {
        var now = 0L
        var taken = false
        val fake = FakeOutputs().apply { driver = BitPerfectDriver.USB_DIRECT }
        val outputs = object : BitPerfectOutputs by fake {
            override fun audioTakenByAnotherApp() = taken
        }
        val sink = BitPerfectAudioSink(outputs) { now }
        sink.configure(config(format()))
        sink.play()
        assertTrue(sink.handleBuffer(pcm16(480), 0, 1))
        val active = fake.opened.single()

        sink.pause()
        // 5-second and 30-second user pauses must NOT release the DAC.
        now = 5_000L
        sink.getCurrentPositionUs(false)
        assertFalse(active.released)
        now = 30_000L
        sink.getCurrentPositionUs(false)
        assertFalse(active.released)

        // Resuming plays immediately on the same open DAC transport.
        sink.play()
        assertTrue(active.playing)
        assertEquals(1, fake.opened.size)

        // When another app takes focus, release still happens at FOCUS_RELEASE_MS (500 ms).
        sink.pause()
        taken = true
        now += BitPerfectAudioSink.FOCUS_RELEASE_MS
        sink.getCurrentPositionUs(false)
        assertTrue(active.released)
    }

    @Test
    fun transientCannotOpenUsbRetriesWithinFailoverWindowInsteadOfImmediateFallback() {
        var now = 0L
        var attempts = 0
        val fake = FakeOutputs().apply { driver = BitPerfectDriver.USB_DIRECT }
        val outputs = object : BitPerfectOutputs by fake {
            override fun reopenPending() = now < 100L
            override fun open(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any): BitPerfectTransport {
                attempts++
                if (attempts == 1) {
                    throw BitPerfectTransportException(
                        com.argon.luvionxt.playback.audio.bitperfect.usb.UsbDirectTransport.CANNOT_OPEN_MESSAGE,
                        awaitsHandback = true,
                        retrySame = true,
                    )
                }
                return fake.open(sampleRate, channels, sourceBits, requester)
            }
        }
        val sink = BitPerfectAudioSink(outputs) { now }
        sink.configure(config(format()))
        sink.play()
        // First attempt awaits handback instead of failing fatally to normal output.
        assertFalse(sink.handleBuffer(pcm16(480), 0, 1))
        assertEquals(1, attempts)
        assertEquals(null, sink.pendingFailure())

        // Retry succeeds once the DAC wakes up and consumes the staged buffer cleanly.
        now += 150L
        assertTrue(sink.handleBuffer(pcm16(480), 0, 1))
        assertEquals(2, attempts)
        assertEquals(1, fake.opened.size)
        assertEquals(null, sink.pendingFailure())
    }

    @Test
    fun beginHandoffAndResetClearLastFault() {
        var now = 10_000L
        val outputs = FakeOutputs().apply { driver = BitPerfectDriver.DIRECT_PCM }
        val sink = BitPerfectAudioSink(outputs) { now }
        sink.configure(config(format()))
        sink.play()
        assertTrue(sink.handleBuffer(pcm16(441), 0, 1))
        outputs.opened.single().failOnWrite = true
        try {
            sink.handleBuffer(pcm16(441), 10_000, 1)
            fail("expected a write failure")
        } catch (_: AudioSink.WriteException) {
        }
        assertEquals(10_000L, sink.lastFault?.atMs)

        sink.beginHandoff()
        assertEquals(null, sink.lastFault)

        // Reset also clears any latched fault without carrying stale timestamps to later tracks.
        now = 25_000L
        sink.reset()
        sink.configure(config(format()))
        sink.play()
        assertTrue(sink.handleBuffer(pcm16(441), 0, 1))
        outputs.opened.last().failOnWrite = true
        try {
            sink.handleBuffer(pcm16(441), 10_000, 1)
            fail("expected a write failure")
        } catch (_: AudioSink.WriteException) {
        }
        assertEquals(25_000L, sink.lastFault?.atMs)
        sink.reset()
        assertEquals(null, sink.lastFault)
    }
}

/** Every AudioSink method as a harmless default, for fakes to override selectively. */
@androidx.annotation.OptIn(UnstableApi::class)
private class NoOpSink : AudioSink {
    override fun setListener(listener: AudioSink.Listener) = Unit
    override fun supportsFormat(format: Format) = true
    override fun getFormatSupport(format: Format) = AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
    override fun getCurrentPositionUs(sourceEnded: Boolean) = AudioSink.CURRENT_POSITION_NOT_SET
    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) = Unit
    override fun play() = Unit
    override fun handleDiscontinuity() = Unit
    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int) = true
    override fun playToEndOfStream() = Unit
    override fun isEnded() = true
    override fun hasPendingData() = false
    override fun setPlaybackParameters(playbackParameters: androidx.media3.common.PlaybackParameters) = Unit
    override fun getPlaybackParameters() = androidx.media3.common.PlaybackParameters.DEFAULT
    override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) = Unit
    override fun getSkipSilenceEnabled() = false
    override fun setAudioAttributes(audioAttributes: androidx.media3.common.AudioAttributes) = Unit
    override fun getAudioAttributes() = androidx.media3.common.AudioAttributes.DEFAULT
    override fun setAudioSessionId(audioSessionId: Int) = Unit
    override fun setAuxEffectInfo(auxEffectInfo: androidx.media3.common.AuxEffectInfo) = Unit
    override fun getAudioTrackBufferSizeUs() = C.TIME_UNSET
    override fun enableTunnelingV21() = Unit
    override fun disableTunneling() = Unit
    override fun setVolume(volume: Float) = Unit
    override fun pause() = Unit
    override fun flush() = Unit
    override fun reset() = Unit
}
