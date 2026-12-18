package com.argon.luvionxt.playback.audio.bitperfect

import com.argon.luvionxt.data.settings.BitPerfectMode
import com.argon.luvionxt.playback.audio.bitperfect.route.RouteCandidate
import com.argon.luvionxt.playback.audio.bitperfect.route.SkipReason
import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DacMemoryTest {
    private class MapStore : DacMemory.Store {
        val values = HashMap<String, String>()
        override fun get(key: String) = values[key]
        override fun put(key: String, value: String) {
            values[key] = value
        }
        override fun clear() = values.clear()
    }

    private val store = MapStore()
    private val memory = DacMemory(store, stamp = "1")
    private val dac = DacId.usb("1:2:maker:dac", "A")
    private val hardware = VolumeKind.DIRECT_HARDWARE
    private val candidate = RouteCandidate(BitPerfectDriver.DIRECT_PCM, "android:7", 96_000, 2, 24, false)

    @Test
    fun theListenersLevelComesFirstAndTheStartingLevelOtherwise() {
        assertEquals(0.4f, DacMemory.startLevel(null))
        assertEquals(0.25f, DacMemory.startLevel(0.25f))
        assertEquals(1f, DacMemory.startLevel(1f))
    }

    @Test
    fun aForgottenLevelGivesTheStartingLevelAgain() {
        memory.saveVolume(dac, hardware, 0.9f)
        memory.forgetVolume(dac, hardware)
        assertNull(memory.volume(dac, hardware))
    }

    @Test
    fun savedLevelReturnsAndSilenceIsNeverSaved() {
        assertNull(memory.volume(dac, hardware))
        memory.saveVolume(dac, hardware, 0.7f)
        memory.saveVolume(dac, hardware, 0f)
        assertEquals(0.7f, memory.volume(dac, hardware))
    }

    @Test
    fun anotherUnitsLevelNeverStartsAboveTheCap() {
        memory.saveVolume(dac, hardware, 0.9f)
        assertNull(memory.volume(DacId.usb("1:2:maker:dac", "B"), hardware))
        // Without the serial number this may be any unit of the model.
        assertEquals(0.4f, memory.volume(DacId.usb("1:2:maker:dac", ""), hardware))
        memory.saveVolume(DacId.usb("1:2:maker:dac", ""), hardware, 0.8f)
        assertEquals(0.4f, memory.volume(DacId.usb("1:2:maker:dac", "B"), hardware))
        assertEquals(0.9f, memory.volume(dac, hardware))
    }

    @Test
    fun whatWasSavedWithoutTheSerialIsFoundOnceItIsReadable() {
        memory.saveDriver(DacId.usb("1:2:maker:dac", ""), BitPerfectMode.USB_ANDROID)
        assertEquals(BitPerfectMode.USB_ANDROID, memory.driver(dac))
    }

    @Test
    fun aNewerChoiceMadeWithoutTheSerialWinsOnceItIsReadable() {
        memory.saveDriver(dac, BitPerfectMode.USB_ANDROID)
        memory.saveMediaVolume(dac, 0.8f)
        val unread = DacId.usb("1:2:maker:dac", "")
        memory.saveDriver(unread, BitPerfectMode.USB_DIRECT)
        memory.saveMediaVolume(unread, 0.3f)
        assertEquals(BitPerfectMode.USB_DIRECT, memory.driver(dac))
        assertEquals(0.3f, memory.mediaVolume(dac))
    }

    @Test
    fun aRefusedVolumeIsRememberedUntilItTakes() {
        assertEquals(false, memory.volumeRefused(dac))
        memory.saveVolumeRefused(DacId.usb("1:2:maker:dac", ""), true)
        assertEquals(true, memory.volumeRefused(dac))
        memory.saveVolumeRefused(dac, false)
        assertEquals(false, memory.volumeRefused(dac))
    }

    @Test
    fun aNewerChoiceWinsWhileTheSerialIsUnreadable() {
        val unread = DacId.usb("1:2:maker:dac", "")
        memory.saveDriver(unread, BitPerfectMode.USB_DIRECT)
        memory.saveLeadInMs(unread, 2_000)
        memory.saveReconnectOnRateChange(unread, true)
        memory.saveDriver(dac, BitPerfectMode.USB_ANDROID)
        memory.saveLeadInMs(dac, 0)
        memory.saveReconnectOnRateChange(dac, false)
        assertEquals(BitPerfectMode.USB_ANDROID, memory.driver(unread))
        assertEquals(0, memory.leadInMs(unread))
        assertEquals(false, memory.reconnectsOnRateChange(unread))
    }

    @Test
    fun failuresAreForgottenAfterAnUpdateAndOnReset() {
        memory.saveFailure(dac, candidate, SkipReason.STALLED)
        // The attachment name changes on every replug and is not part of the memory.
        assertEquals(SkipReason.STALLED, memory.failure(dac, candidate.copy(attachment = "android:9")))
        assertNull(memory.failure(dac, candidate.copy(bits = 32)))
        assertNull(DacMemory(store, stamp = "2").failure(dac, candidate))
        memory.saveVolume(dac, hardware, 0.8f)
        memory.clear()
        assertNull(memory.failure(dac, candidate))
        assertNull(memory.volume(dac, hardware))
    }

    @Test
    fun leadInDefaultsToHalfASecondAndIsForgottenOnReset() {
        assertEquals(500, memory.leadInMs(dac))
        memory.saveLeadInMs(dac, 0)
        assertEquals(0, memory.leadInMs(dac))
        memory.saveLeadInMs(dac, 2_000)
        assertEquals(2_000, memory.leadInMs(dac))
        memory.clear()
        assertEquals(500, memory.leadInMs(dac))
    }

    @Test
    fun aDacIsKeptBetweenRatesUnlessReconnectWasChosen() {
        assertEquals(false, memory.reconnectsOnRateChange(dac))
        memory.saveReconnectOnRateChange(dac, true)
        assertEquals(true, memory.reconnectsOnRateChange(dac))
        memory.saveReconnectOnRateChange(dac, false)
        assertEquals(false, memory.reconnectsOnRateChange(dac))
        memory.saveReconnectOnRateChange(dac, true)
        memory.clear()
        assertEquals(false, memory.reconnectsOnRateChange(dac))
    }

    @Test
    fun theMediaVolumeIsRememberedPerDacApartFromTheVolume() {
        assertNull(memory.mediaVolume(dac))
        memory.saveMediaVolume(dac, 1f)
        memory.saveMediaVolume(dac, 0f)
        assertEquals(1f, memory.mediaVolume(dac))
        assertNull(memory.volume(dac, hardware))
        assertNull(memory.mediaVolume(DacId.usb("3:4:maker:other", "A")))
        // Without the serial number the latest choice for the model stands.
        memory.saveMediaVolume(DacId.usb("1:2:maker:dac", ""), 0.25f)
        memory.saveMediaVolume(dac, 0.8f)
        assertEquals(0.8f, memory.mediaVolume(DacId.usb("1:2:maker:dac", "")))
        memory.clear()
        assertNull(memory.mediaVolume(dac))
        assertEquals(90, DacMemory.mediaIndex(DacMemory.MEDIA_DEFAULT, 150))
        assertEquals(9, DacMemory.mediaIndex(DacMemory.MEDIA_DEFAULT, 15))
        assertEquals(113, DacMemory.mediaIndex(113f / 150f, 150))
    }

    @Test
    fun eachVolumeControlKeepsItsOwnLevel() {
        val levels = mapOf(
            VolumeKind.DIRECT_HARDWARE to 0.7f,
            VolumeKind.DIRECT_SOFTWARE to 0.3f,
        )
        levels.forEach { (kind, level) -> memory.saveVolume(dac, kind, level) }
        memory.saveMediaVolume(dac, 0.8f)
        levels.forEach { (kind, level) -> assertEquals(level, memory.volume(dac, kind)) }
        assertEquals(0.8f, memory.mediaVolume(dac))
        memory.forgetVolume(dac, VolumeKind.ANDROID_MEDIA)
        assertNull(memory.mediaVolume(dac))
        assertEquals(0.7f, memory.volume(dac, VolumeKind.DIRECT_HARDWARE))
        assertEquals(0.3f, memory.volume(dac, VolumeKind.DIRECT_SOFTWARE))
    }

    @Test
    fun legacyMixerVolumeMigratesToSharedMediaVolumeCappedAtDefault() {
        store.values["vol_mixer:" + dac.write[1]] = "0.75"
        assertEquals(DacMemory.MEDIA_DEFAULT, memory.mediaVolume(dac))
        store.values["vol_mixer:" + dac.write[1]] = "0.45"
        assertEquals(0.45f, memory.mediaVolume(dac))
        memory.saveMediaVolume(dac, 0.65f)
        assertEquals(0.65f, memory.mediaVolume(dac))
        memory.forgetVolume(dac, VolumeKind.ANDROID_MEDIA)
        assertNull(memory.mediaVolume(dac))
    }

    @Test
    fun anOldLevelIsTakenOnceByTheFirstDirectUsbControl() {
        // As an earlier version saved it: under the DAC's own name and its model's.
        store.values["vol:" + dac.write[0]] = "0.8"
        store.values["vol:" + dac.write[1]] = "0.8"
        memory.adoptOldVolume(dac, VolumeKind.ANDROID_MEDIA)
        assertNull(memory.mediaVolume(dac))
        // Reading it moves nothing.
        assertEquals(0.8f, memory.oldDirectVolume(dac))
        assertNull(memory.volume(dac, VolumeKind.DIRECT_SOFTWARE))
        memory.adoptOldVolume(dac, VolumeKind.DIRECT_SOFTWARE)
        assertEquals(0.8f, memory.volume(dac, VolumeKind.DIRECT_SOFTWARE))
        assertEquals(0.4f, memory.volume(DacId.usb("1:2:maker:dac", ""), VolumeKind.DIRECT_SOFTWARE))
        assertNull(memory.oldDirectVolume(dac, other = 0.3f))
        memory.adoptOldVolume(dac, VolumeKind.DIRECT_HARDWARE, other = 0.3f)
        assertNull(memory.volume(dac, VolumeKind.DIRECT_HARDWARE))
        memory.forgetVolume(dac, VolumeKind.DIRECT_SOFTWARE)
        assertNull(memory.oldDirectVolume(dac))
    }

    @Test
    fun aLevelKeptElsewhereGoesToOneControlOnly() {
        assertEquals(0.3f, memory.oldDirectVolume(dac, other = 0.3f))
        memory.adoptOldVolume(dac, VolumeKind.DIRECT_HARDWARE, other = 0.3f)
        assertEquals(0.3f, memory.volume(dac, VolumeKind.DIRECT_HARDWARE))
        assertNull(memory.oldDirectVolume(dac, other = 0.3f))
    }

    @Test
    fun theCurrentAndLastVolumeMemoriesAreTracked() {
        val state = VolumeState()
        val direct = VolumeState.Memory(dac, VolumeKind.DIRECT_HARDWARE)
        val media = VolumeState.Memory(dac, VolumeKind.ANDROID_MEDIA)
        assertEquals(true, state.use(direct))
        assertEquals(false, state.use(direct))
        state.leave(VolumeKind.ANDROID_MEDIA)
        assertEquals(direct, state.current)
        state.use(media)
        assertEquals(direct, state.last)
        state.leave(VolumeKind.ANDROID_MEDIA)
        assertNull(state.current)
        assertEquals(media, state.last)
        state.use(direct)
        assertEquals(media, state.last)
    }

    @Test
    fun softwareGainScalesIntegerSamplesAndKeepsFullScaleExact() {
        assertEquals(1.0, BitPerfectPcm.softwareGain(1f), 0.0)
        assertEquals(0.0, BitPerfectPcm.softwareGain(0f), 0.0)
        // -1000 and 1000 as little-endian 16-bit, halved in place.
        val pcm = ByteBuffer.wrap(byteArrayOf(0x18, 0xfc.toByte(), 0xe8.toByte(), 0x03))
        BitPerfectPcm.applyGain(pcm, 0, pcm, 0, 4, outputBits = 16, validBits = 16, gain = 0.5)
        assertArrayEquals(byteArrayOf(0x0c, 0xfe.toByte(), 0xf4.toByte(), 0x01), pcm.array())
    }
}
