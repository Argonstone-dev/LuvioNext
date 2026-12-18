package com.argon.luvionxt.playback.audio.bitperfect.route

import com.argon.luvionxt.data.settings.BitPerfectMode
import com.argon.luvionxt.data.settings.WiredHiResDriver
import com.argon.luvionxt.playback.AudioRouting
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectDriver
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectDriver.AAUDIO_EXCLUSIVE
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectDriver.ANDROID_MIXER
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectDriver.DIRECT_PCM
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectDriver.USB_DIRECT
import com.argon.luvionxt.playback.audio.bitperfect.DirectRouting
import com.argon.luvionxt.playback.audio.bitperfect.UsbVolumeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The routing matrix of `docs/BITPERFECT-ROUTING.md`. */
class OutputRoutePlannerTest {
    private val usbDirect = UsbDirectSnapshot("/dev/usb", true, true, UsbVolumeMode.HARDWARE)
    private val androidUsb = AndroidUsbSnapshot(
        "android:7", mixerExact = true, mixerConverted = true, directDepths = mapOf(96_000 to setOf(32, 24)),
    )
    private val wired = WiredSnapshot(
        "wired:jack", aaudioExclusive = null, directDepths = mapOf(96_000 to setOf(32, 16, 24)),
    )

    private fun inputs(
        mode: BitPerfectMode = BitPerfectMode.USB_DIRECT,
        sdk: Int = 34,
        usb: UsbDirectSnapshot? = null,
        android: AndroidUsbSnapshot? = null,
        jack: WiredSnapshot? = null,
        driver: WiredHiResDriver = WiredHiResDriver.AUTO,
        convert: Boolean = false,
        bluetooth: Boolean = false,
        selected: AudioRouting.Kind? = null,
        newest: AudioRouting.Kind? = null,
        bits: Int = 24,
    ) = RoutingInputs(
        SettingsSnapshot(mode, driver, convert),
        DeviceSnapshot(sdk, selected, bluetooth, usb, android, jack, newest),
        StreamFormat(96_000, 2, bits),
    )

    private fun route(inputs: RoutingInputs) =
        OutputRoutePlanner.plan(inputs).candidates.map { it.driver to it.bits }

    @Test fun directUsbWithPermissionFallsBackThroughMixerThenDirectPcm() {
        assertEquals(
            listOf(USB_DIRECT to 24, ANDROID_MIXER to 24, DIRECT_PCM to 24, DIRECT_PCM to 32),
            route(inputs(usb = usbDirect, android = androidUsb)),
        )
    }

    @Test fun usbWithoutPermissionStillReachesDirectPcmOnTheDac() {
        val plan = OutputRoutePlanner.plan(
            inputs(sdk = 33, usb = UsbDirectSnapshot("/dev/usb", permitted = false), android = androidUsb),
        )
        assertEquals(listOf(DIRECT_PCM to 24, DIRECT_PCM to 32), plan.candidates.map { it.driver to it.bits })
        assertEquals(RouteSkip(USB_DIRECT, SkipReason.PERMISSION_NEEDED), plan.skipped.first())
    }

    @Test fun unapprovedFixedVolumeSkipsDirectUsbOnly() {
        val plan = OutputRoutePlanner.plan(
            inputs(usb = usbDirect.copy(volumeMode = null), android = androidUsb),
        )
        assertEquals(ANDROID_MIXER, plan.candidates.first().driver)
        assertEquals(SkipReason.VOLUME_APPROVAL_NEEDED, plan.skipped.first().reason)
    }

    @Test fun androidUsbNeverClaimsTheDacItselfAndNeverResamplesOnDirectPcm() {
        val plan = OutputRoutePlanner.plan(
            inputs(BitPerfectMode.USB_ANDROID, usb = usbDirect, android = androidUsb, convert = true),
        )
        assertEquals(listOf(ANDROID_MIXER, DIRECT_PCM, DIRECT_PCM), plan.candidates.map { it.driver })
        assertTrue(plan.candidates.filter { it.driver == DIRECT_PCM }.none { it.convert })
    }

    @Test fun everyExactOutputComesBeforeAnyConvertingOne() {
        val onlyConverting = UsbDirectSnapshot(
            "/dev/usb", permitted = true, convertedSupported = true, convertedVolumeMode = UsbVolumeMode.HARDWARE,
        )
        assertEquals(
            listOf(ANDROID_MIXER to false, DIRECT_PCM to false, DIRECT_PCM to false, USB_DIRECT to true),
            OutputRoutePlanner.plan(inputs(usb = onlyConverting, android = androidUsb, convert = true))
                .candidates.map { it.driver to it.convert },
        )
        assertEquals(
            listOf(DIRECT_PCM to false, DIRECT_PCM to false, ANDROID_MIXER to true),
            OutputRoutePlanner.plan(
                inputs(BitPerfectMode.USB_ANDROID, android = androidUsb.copy(mixerExact = false), convert = true),
            ).candidates.map { it.driver to it.convert },
        )
        val jack = wired.copy(directDepths = linkedMapOf(96_000 to setOf(16, 24), 48_000 to setOf(24)))
        assertEquals(
            listOf(
                Triple(AAUDIO_EXCLUSIVE, 96_000 to 24, false),
                Triple(DIRECT_PCM, 96_000 to 24, false),
                Triple(AAUDIO_EXCLUSIVE, 96_000 to 24, true),
                Triple(DIRECT_PCM, 96_000 to 16, true),
                Triple(DIRECT_PCM, 48_000 to 24, true),
            ),
            OutputRoutePlanner.plan(inputs(jack = jack, convert = true))
                .candidates.map { Triple(it.driver, it.sampleRate to it.bits, it.convert) },
        )
    }

    @Test fun nothingConvertsWithTheSettingOff() {
        val usb = usbDirect.copy(
            formatSupported = false, convertedSupported = true, convertedVolumeMode = UsbVolumeMode.HARDWARE,
        )
        val jack = wired.copy(directDepths = mapOf(96_000 to setOf(16), 48_000 to setOf(24)))
        for (mode in listOf(BitPerfectMode.USB_DIRECT, BitPerfectMode.USB_ANDROID)) {
            val plan = OutputRoutePlanner.plan(
                inputs(mode, usb = usb, android = androidUsb.copy(mixerExact = false)),
            )
            assertTrue(plan.candidates.none { it.convert })
        }
        assertEquals(
            listOf(AAUDIO_EXCLUSIVE),
            OutputRoutePlanner.plan(inputs(jack = jack)).candidates.map { it.driver },
        )
    }

    @Test fun convertingDirectUsbStillAsksForVolumeApproval() {
        val plan = OutputRoutePlanner.plan(
            inputs(usb = UsbDirectSnapshot("/dev/usb", permitted = true, convertedSupported = true), convert = true),
        )
        assertTrue(plan.candidates.isEmpty())
        assertEquals(SkipReason.VOLUME_APPROVAL_NEEDED, plan.skipped.last().reason)
    }

    @Test fun mixerFallbackFromDirectUsbNeverResamples() {
        val convertOnly = androidUsb.copy(mixerExact = false, directDepths = emptyMap())
        assertEquals(
            listOf(USB_DIRECT to 24),
            route(inputs(usb = usbDirect, android = convertOnly, convert = true)),
        )
    }

    @Test fun androidUsbModeBelowAndroid14UsesTheUsbDirectRow() {
        assertEquals(
            USB_DIRECT,
            route(inputs(BitPerfectMode.USB_ANDROID, sdk = 33, usb = usbDirect)).single().first,
        )
    }

    @Test fun wiredJackTriesExclusiveThenSourceDepthBeforeWider() {
        for (sdk in listOf(29, 33, 34)) {
            assertEquals(
                listOf(AAUDIO_EXCLUSIVE to 24, DIRECT_PCM to 24, DIRECT_PCM to 32),
                route(inputs(sdk = sdk, jack = wired)),
            )
        }
    }

    @Test fun probedLackOfExclusiveModeIsSkippedWithItsReason() {
        val plan = OutputRoutePlanner.plan(inputs(jack = wired.copy(aaudioExclusive = false)))
        assertEquals(listOf(24, 32), plan.candidates.map { it.bits })
        assertEquals(RouteSkip(AAUDIO_EXCLUSIVE, SkipReason.UNSUPPORTED), plan.skipped.single())
    }

    @Test fun blockedDepthIsSkippedAndTheNextOneOffered() {
        val plan = OutputRoutePlanner.plan(inputs(jack = wired.copy(aaudioExclusive = false))) {
            if (it.bits == 24) SkipReason.STALLED else null
        }
        assertEquals(listOf(32), plan.candidates.map { it.bits })
        assertEquals(RouteSkip(DIRECT_PCM, SkipReason.STALLED, 24), plan.skipped.last())
    }

    @Test fun standardDriverOffBluetoothSpeakerAndModeOffStayOnNormalOutput() {
        val cases = listOf(
            inputs(jack = wired, driver = WiredHiResDriver.STANDARD_AUDIO_TRACK),
            inputs(BitPerfectMode.OFF, usb = usbDirect, android = androidUsb, jack = wired),
            inputs(jack = wired, bluetooth = true),
            inputs(usb = usbDirect, bluetooth = true, newest = AudioRouting.Kind.BLUETOOTH),
            inputs(usb = usbDirect, jack = wired, selected = AudioRouting.Kind.BLUETOOTH),
            inputs(usb = usbDirect, jack = wired, selected = AudioRouting.Kind.PHONE),
            inputs(),
        )
        for (case in cases) assertTrue("$case", OutputRoutePlanner.plan(case).steps.isEmpty())
    }

    @Test fun selectedOutputElseUsbPicksTheDevice() {
        assertEquals(
            AAUDIO_EXCLUSIVE,
            route(inputs(usb = usbDirect, jack = wired, selected = AudioRouting.Kind.WIRED)).first().first,
        )
        assertEquals(USB_DIRECT, route(inputs(usb = usbDirect, jack = wired, bluetooth = true)).first().first)
    }

    @Test fun android8OffersOnlyTheDriversItHas() {
        assertEquals(listOf(AAUDIO_EXCLUSIVE), route(inputs(sdk = 27, jack = wired)).map { it.first })
        assertTrue(route(inputs(sdk = 26, jack = wired)).isEmpty())
    }

    @Test fun depthLadderClimbsFromTheSourceAndNarrowsOnlyWhenConverting() {
        val all = setOf(16, 24, 32)
        assertEquals(listOf(16, 24, 32), OutputRoutePlanner.directDepthLadder(16, all, convert = false))
        assertEquals(listOf(24, 32), OutputRoutePlanner.directDepthLadder(24, all, convert = false))
        assertEquals(listOf(32), OutputRoutePlanner.directDepthLadder(32, all, convert = false))
        assertEquals(listOf(32, 24, 16), OutputRoutePlanner.directDepthLadder(32, all, convert = true))
        assertEquals(listOf(24, 32, 16), OutputRoutePlanner.directDepthLadder(24, all, convert = true))
        assertEquals(emptyList<Int>(), OutputRoutePlanner.directDepthLadder(24, setOf(16), convert = false))
        assertEquals(listOf(32, 24), OutputRoutePlanner.directDepthLadder(24, all, false, preferred = listOf(32)))
        // The output's own containers first.
        assertEquals(listOf(32, 16, 24), OutputRoutePlanner.directDepthLadder(16, all, false, native = setOf(32)))
        assertEquals(listOf(32, 24), OutputRoutePlanner.directDepthLadder(24, all, false, native = setOf(32)))
        assertEquals(listOf(16, 32, 24), OutputRoutePlanner.directDepthLadder(16, all, false, native = setOf(16, 32)))
        assertEquals(listOf(32, 24), OutputRoutePlanner.directDepthLadder(24, all, false, native = setOf(16, 32)))
        assertEquals(listOf(24, 32), OutputRoutePlanner.directDepthLadder(24, all, false, native = setOf(16, 24, 32)))
        assertEquals(listOf(24, 32), OutputRoutePlanner.directDepthLadder(24, all, false, native = emptySet()))
        // A named device profile still wins.
        assertEquals(listOf(24, 32), OutputRoutePlanner.directDepthLadder(24, all, false, preferred = listOf(24), native = setOf(32)))
    }

    @Test fun convertingDirectPcmWalksTheRankedRates() {
        val jack = wired.copy(
            aaudioExclusive = false,
            directDepths = linkedMapOf(96_000 to emptySet(), 48_000 to setOf(16)),
        )
        val converted = OutputRoutePlanner.plan(inputs(jack = jack, convert = true)).candidates.single()
        assertEquals(48_000 to 16, converted.sampleRate to converted.bits)
        assertTrue(OutputRoutePlanner.plan(inputs(jack = jack)).candidates.isEmpty())
    }

    @Test fun volumePolicyRequiresAnApprovedWayToControlOrBypassVolume() {
        assertEquals(UsbVolumeMode.HARDWARE, OutputRoutePlanner.volumeMode(true, true, true))
        assertEquals(UsbVolumeMode.SOFTWARE, OutputRoutePlanner.volumeMode(false, true, true))
        assertEquals(UsbVolumeMode.FIXED, OutputRoutePlanner.volumeMode(false, false, true))
        assertNull(OutputRoutePlanner.volumeMode(false, false, false))
    }

    @Test fun channelCountsBeyondStereoHaveNoRoute() {
        val surround = inputs(jack = wired).let { it.copy(format = it.format.copy(channels = 6)) }
        assertTrue(OutputRoutePlanner.plan(surround).steps.isEmpty())
    }

    @Test fun onlyAStereoPlanMovesTheReadyIndicator() {
        val none = OutputRoutePlanner.plan(inputs(jack = wired)) { SkipReason.STALLED }
        val some = OutputRoutePlanner.plan(inputs(jack = wired))
        assertTrue(OutputRoutePlanner.exhausted(none, 2, previous = false))
        assertFalse(OutputRoutePlanner.exhausted(some, 2, previous = true))
        val surround = inputs(jack = wired).let { it.copy(format = it.format.copy(channels = 6)) }
        assertFalse(OutputRoutePlanner.exhausted(OutputRoutePlanner.plan(surround), 6, previous = false))
        assertFalse(OutputRoutePlanner.exhausted(OutputRoutePlanner.plan(inputs(BitPerfectMode.OFF)), 2, true))
    }

    @Test fun directPcmSteeringDependsOnACompetingUsbDac() {
        assertEquals(DirectRouting.USB, DirectRouting.of(wired = false, usbAttached = true))
        assertEquals(DirectRouting.PINNED, DirectRouting.of(wired = false, usbAttached = true, competing = true))
        assertEquals(DirectRouting.REQUESTED, DirectRouting.of(wired = true, usbAttached = true))
        assertEquals(DirectRouting.SYSTEM, DirectRouting.of(wired = true, usbAttached = false))
        assertTrue(DirectRouting.REQUESTED.requiresReportedRoute)
        assertFalse(DirectRouting.SYSTEM.requiresReportedRoute)
    }
}
