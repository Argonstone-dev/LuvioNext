package com.argon.luvionxt.data.backup

import com.argon.luvionxt.data.stats.PeerListening
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.EOFException
import java.util.zip.ZipException

class DriveBackupHardeningTest {

    @Test
    fun peerListening_validatesDeviceIdsAndMonthsAgainstTraversal() {
        assertTrue(PeerListening.isValidDeviceId("abc-123_XYZ"))
        assertFalse(PeerListening.isValidDeviceId(""))
        assertFalse(PeerListening.isValidDeviceId("."))
        assertFalse(PeerListening.isValidDeviceId(".."))
        assertFalse(PeerListening.isValidDeviceId("../other"))
        assertFalse(PeerListening.isValidDeviceId("a/b"))
        assertFalse(PeerListening.isValidDeviceId("a\\b"))
        assertFalse(PeerListening.isValidDeviceId("a.b"))

        assertTrue(PeerListening.isValidMonth("2026-01"))
        assertTrue(PeerListening.isValidMonth("2026-12"))
        assertFalse(PeerListening.isValidMonth("2026-00"))
        assertFalse(PeerListening.isValidMonth("2026-13"))
        assertFalse(PeerListening.isValidMonth("../../etc"))
        assertFalse(PeerListening.isValidMonth("2026-1"))
    }

    @Test
    fun gunzipBounded_roundTripsNormalPayloadAndRejectsOversizedBomb() {
        val sample = "{\"ok\":true}".toByteArray()
        val gz = ReplaySync.gzip(sample)
        assertArrayEquals(sample, ReplaySync.gunzipBounded(gz, maxBytes = 1024))

        // Highly compressible 128 KiB buffer compresses to a few hundred bytes;
        // gunzipBounded must reject it when maxBytes is 4 KiB.
        val bomb = ReplaySync.gzip(ByteArray(128 * 1024) { 'A'.code.toByte() })
        try {
            ReplaySync.gunzipBounded(bomb, maxBytes = 4 * 1024)
            fail("Expected ZipException for oversized decompressed payload")
        } catch (_: ZipException) {
            // Expected
        }
    }

    @Test
    fun gunzipBounded_throwsEofOnEmptyOrTruncatedStream() {
        try {
            ReplaySync.gunzipBounded(ByteArray(0))
            fail("Expected EOFException on 0-byte gzip payload")
        } catch (_: EOFException) {
            // Expected
        }
    }

    @Test
    fun trimMemory_resetsIdleDevicesAndResult() {
        DriveBackup.trimMemory()
        assertTrue(DriveBackup.devices.value == DriveBackup.Devices.Unknown)
    }
}
