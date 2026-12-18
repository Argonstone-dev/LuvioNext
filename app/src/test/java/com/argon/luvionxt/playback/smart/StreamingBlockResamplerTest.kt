package com.argon.luvionxt.playback.smart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingBlockResamplerTest {
    @Test
    fun streamsInTwoSecondBlocksAndTracksExactInputSampleCount() {
        val seenBlockSizes = mutableListOf<Int>()
        val resampler = TrackAnalyzer.StreamingBlockResampler(targetRate = 11_025.0) { block, inRate, outRate ->
            seenBlockSizes += block.size
            // Simple 4:1 decimation stand-in for test determinism.
            val step = (inRate / outRate).toInt().coerceAtLeast(1)
            FloatArray((block.size + step - 1) / step) { i -> block[minOf(i * step, block.lastIndex)] }
        }
        // Push 5.5 seconds of 44.1 kHz audio in 1024-sample chunks.
        val totalSamples = (44_100 * 5.5).toInt()
        var pushed = 0
        while (pushed < totalSamples) {
            val size = minOf(1024, totalSamples - pushed)
            assertTrue(resampler.push(FloatArray(size) { 0.5f }, 44_100))
            pushed += size
        }
        assertEquals(totalSamples.toLong(), resampler.totalInputSamples)
        assertEquals(5.5, resampler.totalInputSeconds, 1e-6)
        val out = resampler.finish()
        assertNotNull(out)
        // Two full 2-second blocks (88,200 each) + one 1.5-second remainder (66,150).
        assertEquals(listOf(88_200, 88_200, 66_150), seenBlockSizes)
        assertTrue(out!!.size in 60_000..61_000)
    }

    @Test
    fun abortsCleanlyWhenBlockResampleFails() {
        val resampler = TrackAnalyzer.StreamingBlockResampler(targetRate = 11_025.0) { _, _, _ -> null }
        // Exceeding 2 seconds triggers flushScratch which returns false.
        assertTrue(resampler.push(FloatArray(44_100), 44_100))
        assertFalse(resampler.push(FloatArray(44_100), 44_100))
    }

    @Test
    fun passesThroughWithoutResamplingWhenRatesAlreadyMatch() {
        var resampleCalls = 0
        val resampler = TrackAnalyzer.StreamingBlockResampler(targetRate = 11_025.0) { _, _, _ ->
            resampleCalls++
            null
        }
        assertTrue(resampler.push(FloatArray(1_000) { 0.25f }, 11_025))
        val out = resampler.finish()
        assertNotNull(out)
        assertEquals(0, resampleCalls)
        assertEquals(1_000, out!!.size)
        assertEquals(0.25f, out[0], 1e-6f)
    }

    @Test
    fun returnsNullWhenNoAudioWasPushed() {
        val resampler = TrackAnalyzer.StreamingBlockResampler(targetRate = 11_025.0) { b, _, _ -> b }
        assertNull(resampler.finish())
    }

    @Test
    fun countsDurationAccuratelyAcrossMidStreamSampleRateChanges() {
        val resampler = TrackAnalyzer.StreamingBlockResampler(targetRate = 11_025.0) { b, _, _ -> b }
        // 1 s at 24 kHz + 1 s at 48 kHz = 2.0 s total.
        assertTrue(resampler.push(FloatArray(24_000), 24_000))
        assertTrue(resampler.push(FloatArray(48_000), 48_000))
        assertEquals(2.0, resampler.totalInputSeconds, 1e-6)
    }
}
