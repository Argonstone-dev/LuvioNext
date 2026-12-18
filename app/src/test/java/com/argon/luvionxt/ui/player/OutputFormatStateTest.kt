package com.argon.luvionxt.ui.player

import com.argon.luvionxt.playback.AudioRouting.Kind
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectOutput.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutputFormatStateTest {
    private val directUsb = Status(active = true, deviceName = "DAC", dacOutputVerified = true)
    private val mixer = Status(active = true, deviceName = "DAC", androidMixerOutputVerified = true)
    private val directPcm = Status(active = true, deviceName = "DAC", exclusiveOutputVerified = true)

    private fun ui(
        status: Status,
        kind: Kind = Kind.USB,
        dsd: Boolean = false,
        elsewhere: Boolean = false,
        name: String = "USB-Audio - DAC",
    ) = outputPathUi(kind, name, status, dsd, elsewhere)

    private fun path(status: Status, dsd: Boolean = false) = ui(status, dsd = dsd).usb?.path

    @Test
    fun exactExclusivePathsAreBitPerfect() {
        for (status in listOf(directUsb, mixer, directPcm)) {
            assertEquals(UsbPath.BITPERFECT, path(status))
            assertTrue(ui(status).bitPerfect)
        }
        assertEquals(UsbPath.BITPERFECT, path(directUsb.copy(appliedGain = 0.4f)))
    }

    @Test
    fun lesserDirectPathsAreDirect() {
        val converting = directUsb.copy(exact = false, dacLimited = true)
        assertEquals(UsbPath.DIRECT, path(converting))
        assertTrue(ui(converting).dacLimited)
        assertEquals(UsbPath.DIRECT, path(directUsb.copy(exact = false)))
        assertEquals(UsbPath.DIRECT, path(directPcm.copy(exact = false)))
        assertEquals(UsbPath.DIRECT, path(directUsb.copy(appliedGain = 0f)))
    }

    @Test
    fun aLesserAndroidMixerPathIsPlainUsbAudio() {
        assertEquals(UsbPath.AUDIO, path(mixer.copy(exact = false, dacLimited = true)))
        assertEquals(UsbPath.AUDIO, path(mixer.copy(appliedGain = 0f)))
    }

    @Test
    fun dsdIsNeverBitPerfectOrShining() {
        for (status in listOf(directUsb, mixer, directPcm)) {
            val result = ui(status.copy(dacLimited = true), dsd = true)
            assertEquals(UsbPath.DIRECT, result.usb?.path)
            assertFalse(result.bitPerfect)
            assertFalse(result.dacLimited)
        }
        assertEquals(UsbPath.AUDIO, path(Status(), dsd = true))
        assertFalse(ui(directPcm, kind = Kind.WIRED, dsd = true).bitPerfect)
    }

    @Test
    fun normalAndOpeningOutputsAreUsbAudio() {
        assertEquals(UsbPath.AUDIO, path(Status()))
        assertEquals(UsbPath.AUDIO, path(Status(openingUsb = true)))
    }

    @Test
    fun otherOutputsAndRemoteSpeakersHaveNoUsbLine() {
        for (kind in listOf(Kind.PHONE, Kind.WIRED, Kind.BLUETOOTH, Kind.HDMI)) {
            assertNull(ui(Status(), kind = kind).usb)
        }
        assertTrue(ui(directPcm, kind = Kind.WIRED).bitPerfect)
        assertNull(ui(directUsb, elsewhere = true).usb)
    }

    @Test
    fun namesDropAndroidsPrefix() {
        assertEquals("FiiO KA13", cleanUsbName("USB-Audio - FiiO KA13"))
        assertEquals("FiiO KA13", cleanUsbName("USB Audio - FiiO KA13"))
        assertEquals("FiiO KA13", cleanUsbName("FiiO KA13"))
        assertEquals("DAC", ui(Status()).usb?.deviceName)
        assertEquals("", ui(Status(), name = "System default").usb?.deviceName)
        assertEquals("", ui(directUsb.copy(deviceName = null), kind = Kind.PHONE).usb?.deviceName)
    }
}
