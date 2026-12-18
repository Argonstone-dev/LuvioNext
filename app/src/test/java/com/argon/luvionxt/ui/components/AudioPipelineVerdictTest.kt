package com.argon.luvionxt.ui.components

import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectOutput
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioPipelineVerdictTest {

    private fun verdict(
        outputExact: Boolean,
        outputExactDetail: String?,
        bluetooth: Boolean = false,
        bluetoothCodec: String? = null,
    ) = bitExactVerdict(
        dsd = false,
        bitPerfect = BitPerfectOutput.Status(),
        outputExact = outputExact,
        outputExactDetail = outputExactDetail,
        decodedRateHz = null,
        outputRateHz = null,
        channelChanged = false,
        loudnessActive = false,
        eqActive = false,
        spatialActive = false,
        bluetooth = bluetooth,
        bluetoothCodec = bluetoothCodec,
    )

    @Test
    fun lossyBluetoothCodecIsNeverReportedAsBitExact() {
        assertEquals(
            "No — lossy Bluetooth (LDAC) re-encode",
            verdict(true, "24-bit PCM to Float32", bluetooth = true, bluetoothCodec = "LDAC"),
        )
    }

    @Test
    fun bluetoothWithoutAKnownCodecIsStillLossy() {
        assertEquals(
            "No — lossy Bluetooth re-encode",
            verdict(true, "16-bit PCM", bluetooth = true, bluetoothCodec = null),
        )
    }

    @Test
    fun directAudioTrackIsNotReportedAsVerifiedActive() {
        val text = directStatusText(
            bitPerfectDriver = null,
            directPlaybackActual = true,
            directPlaybackRejected = false,
            directPlaybackSupported = true,
        )
        assertEquals("Requested (Direct AudioTrack; mixer bypass unverified)", text)
    }

    @Test
    fun wiredIntegerExactOutputKeepsThePositiveVerdict() {
        assertEquals("Yes (16-bit PCM)", verdict(true, "16-bit PCM"))
    }
}
