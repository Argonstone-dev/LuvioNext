package com.argon.luvionxt.playback.audio

import com.argon.luvionxt.playback.AudioRouting
import com.argon.luvionxt.playback.audio.bitperfect.UsbVolumeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioFidelityTest {
    private fun input(
        route: AudioRouting.Kind = AudioRouting.Kind.USB,
        verified: Boolean = false,
        exact: Boolean = true,
        bypass: Boolean = false,
        direct: Boolean = false,
        equalizer: Boolean = false,
        spatial: Boolean = false,
        dsd: Boolean = false,
        rate: Int? = 96_000,
        outputRate: Int? = 96_000,
        bits: Int? = 24,
        outputBits: Int? = 24,
        dacLimited: Boolean = false,
    ) = AudioFidelity.Inputs(
        routeKind = route,
        verifiedTransportActive = verified,
        verifiedTransportExact = exact,
        dspBypassed = bypass,
        directPlaybackActual = direct,
        outputExact = exact,
        dacLimited = dacLimited,
        sourceBits = bits,
        outputBits = outputBits,
        equalizerActive = equalizer,
        spatialActive = spatial,
        dsd = dsd,
        sourceRateHz = rate,
        outputRateHz = outputRate,
    )

    @Test fun verifiedDirectUsbIs100() {
        val a = AudioFidelity.assess(input(verified = true, bypass = true))
        assertEquals(100, a.score)
        assertEquals(AudioFidelity.Verification.VERIFIED, a.verification)
        assertEquals("Bit-Perfect", a.grade)
        assertEquals("Direct USB", a.outputLabel)
        assertTrue(a.bitPerfectVerified)
    }

    @Test fun usbVolumeFidelityFollowsTheAppliedGain() {
        val exact = input(verified = true, bypass = true)
        for (mode in UsbVolumeMode.entries) {
            val assessment = AudioFidelity.assess(exact.copy(selectedVolumeMode = mode))
            assertEquals(100, assessment.score)
            assertTrue(assessment.bitPerfectVerified)
        }
        val software = exact.copy(selectedVolumeMode = UsbVolumeMode.SOFTWARE)
        val attenuated = AudioFidelity.assess(software.copy(appliedGain = 0.5f))
        assertEquals(100, attenuated.score)
        assertTrue(attenuated.deductions.isEmpty())
        assertTrue(attenuated.bitPerfectVerified)
        val muted = AudioFidelity.assess(software.copy(appliedGain = 0f))
        assertEquals("USB software volume muted", muted.deductions.single().label)
        assertEquals(0, muted.score)
    }

    @Test fun androidBitPerfectMixerAlsoGets100WithoutPenalty() {
        val a = AudioFidelity.assess(
            input(verified = true, bypass = true).copy(transportDescription = "Android 14+ USB")
        )
        assertEquals(100, a.score)
        assertEquals(AudioFidelity.Verification.VERIFIED, a.verification)
        assertEquals("Bit-Perfect", a.grade)
        assertEquals("Android 14+ USB", a.outputLabel)
    }

    @Test fun openingUsbDoesNotUseStaleNormalOutputFormat() {
        val a = AudioFidelity.assess(input(exact = false, outputRate = 44_100).copy(usbOpening = true))
        assertEquals("USB output pending", a.outputLabel)
        assertEquals(AudioFidelity.Verification.UNVERIFIED, a.verification)
        assertTrue(a.deductions.isEmpty())
    }

    @Test fun ordinaryMixerCanBe100ButUnverified() {
        val a = AudioFidelity.assess(input(route = AudioRouting.Kind.USB))
        assertEquals(100, a.score)
        assertEquals("Original Quality", a.grade)
        assertEquals("USB Audio", a.outputLabel)
        assertEquals(AudioFidelity.Verification.UNVERIFIED, a.verification)
        assertFalse(a.bitPerfectVerified)
        assertTrue(a.deductions.isEmpty())
    }

    @Test fun openDirectUsbPathWithoutKnownFormatsIsDirectUsb() {
        val a = AudioFidelity.assess(input(verified = true, bypass = true, rate = null))
        assertEquals("Direct USB", a.outputLabel)
        assertEquals(AudioFidelity.Verification.UNVERIFIED, a.verification)
    }

    @Test fun directAudioTrackOffUsbKeepsDirectOutput() {
        val a = AudioFidelity.assess(input(route = AudioRouting.Kind.WIRED, direct = true))
        assertEquals("Original Quality", a.grade)
        assertEquals("Direct Output", a.outputLabel)
    }

    @Test fun directAudioTrackOnUsbStaysUsbAudio() {
        val a = AudioFidelity.assess(input(direct = true))
        assertEquals(100, a.score)
        assertEquals("Original Quality", a.grade)
        assertEquals("USB Audio", a.outputLabel)
        assertEquals(AudioFidelity.Verification.UNVERIFIED, a.verification)
    }

    @Test fun missingTransitionExactnessDoesNotInventPrecisionLoss() {
        val a = AudioFidelity.assess(
            input(direct = true, exact = false).copy(outputExactKnown = false)
        )
        assertEquals(100, a.score)
        assertEquals(AudioFidelity.Verification.UNVERIFIED, a.verification)
        assertTrue(a.deductions.isEmpty())
        assertEquals("Checking Output", a.grade)
        assertEquals("USB Audio", a.outputLabel)
    }

    @Test fun confirmedNormalSinkPrecisionLossStillDeductsTwelve() {
        val a = AudioFidelity.assess(
            input(direct = true, exact = false).copy(outputExactKnown = true)
        )
        assertEquals(88, a.score)
        assertEquals(AudioFidelity.Verification.MODIFIED, a.verification)
        assertEquals("Modified", a.outputLabel)
        assertTrue(a.deductions.any { it.label.contains("precision") })
    }

    @Test fun stalePhoneRouteDoesNotPenalizeVerifiedUsbDriver() {
        val a = AudioFidelity.assess(input(route = AudioRouting.Kind.PHONE, verified = true, bypass = true))
        assertEquals(100, a.score)
        assertEquals(AudioFidelity.Verification.VERIFIED, a.verification)
    }

    @Test fun nonExactUsbOutputIsModified() {
        val a = AudioFidelity.assess(input(verified = true, exact = false, bypass = true))
        assertTrue(a.score < 100)
        assertEquals(AudioFidelity.Verification.MODIFIED, a.verification)
    }

    @Test fun dacLimitedPrecisionConvertsAndLowersScore() {
        val a = AudioFidelity.assess(input(verified = true, bypass = true, exact = false,
            dacLimited = true, outputBits = 16))
        assertTrue(a.score < 100)
        assertEquals(AudioFidelity.Verification.MODIFIED, a.verification)
    }

    @Test fun resamplingLowersScore() {
        val a = AudioFidelity.assess(input(verified = true, bypass = true, outputRate = 48_000))
        assertTrue(a.deductions.any { it.label.startsWith("Resampled") })
        assertEquals(AudioFidelity.Verification.MODIFIED, a.verification)
    }

    @Test fun rateUnknownIsNotPenalizedButCannotBeVerified() {
        val a = AudioFidelity.assess(input(verified = true, bypass = true, rate = null))
        assertEquals(100, a.score)
        assertEquals(AudioFidelity.Verification.UNVERIFIED, a.verification)
    }

    @Test fun widenedContainerPreservingSamplesIsValid() {
        val a = AudioFidelity.assess(input(verified = true, bypass = true, bits = 16, outputBits = 24))
        assertEquals(100, a.score)
        assertEquals(AudioFidelity.Verification.VERIFIED, a.verification)
    }

    @Test fun narrowingPrecisionModifiesSamples() {
        val a = AudioFidelity.assess(input(verified = true, bypass = true, bits = 24, outputBits = 16))
        assertTrue(a.score < 100)
    }

    @Test fun activeEqualizerModifiesPcm() {
        val a = AudioFidelity.assess(input(equalizer = true))
        assertTrue(a.score < 100)
        assertEquals(AudioFidelity.Verification.MODIFIED, a.verification)
    }

    @Test fun bitPerfectDriverBypassesEnabledButInactiveEffects() {
        val a = AudioFidelity.assess(input(verified = true, bypass = true, spatial = true))
        assertEquals(100, a.score)
        assertTrue(a.activeEffects.isEmpty())
    }

    @Test fun dsdConversionIsReportedAsModification() {
        val a = AudioFidelity.assess(input(verified = true, bypass = true, dsd = true))
        assertEquals(AudioFidelity.Verification.MODIFIED, a.verification)
    }

    @Test fun lossyCodecNeverAppearsInScoringInputs() {
        // This API has deliberately no codec, source bitrate or lossless flag.
        val a = AudioFidelity.assess(input(verified = true, bypass = true))
        assertEquals(100, a.score)
    }
}
