package com.argon.luvionxt.playback.audio.bitperfect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaVolumeTest {
    /** A phone's media volume, which may refuse to move to some steps. */
    private class Phone(var index: Int, private val takes: (Int) -> Boolean = { true }) {
        val asked = mutableListOf<Int>()
        fun set(value: Int) {
            asked += value
            if (takes(value)) index = value
        }
    }

    private val request = MediaVolumeRequest()

    private fun attempt(phone: Phone, target: Int, targetsDac: Boolean = true) =
        request.attempt("dac", targetsDac, target, 90, { phone.index }, phone::set)

    @Test
    fun theListenersLevelIsSetEvenWhenThatRaisesIt() {
        val phone = Phone(60)
        request.arm("dac")
        assertEquals(MediaVolumeRequest.Outcome.Applied, attempt(phone, 150))
        assertEquals(150, phone.index)
        assertEquals(listOf(150), phone.asked)
    }

    @Test
    fun aRefusedLevelIsFollowedByTheDefaultOnceAndNeverAThirdRequest() {
        val phone = Phone(150) { false }
        request.arm("dac")
        assertEquals(MediaVolumeRequest.Outcome.Refused(150), attempt(phone, 120))
        repeat(100) {
            request.arm("dac")
            assertEquals(MediaVolumeRequest.Outcome.NotDue, attempt(phone, 120))
        }
        assertEquals(listOf(120, 90), phone.asked)
    }

    @Test
    fun theDefaultStandsInForALevelThatThrowsOrDoesNotTake() {
        val phone = Phone(150) { it == 90 }
        request.arm("dac")
        assertEquals(MediaVolumeRequest.Outcome.Applied, attempt(phone, 120))
        assertEquals(90, phone.index)

        request.clear()
        request.arm("dac")
        var now = 150
        val outcome = request.attempt("dac", true, 120, 90, { now }, set = {
            if (it == 120) throw SecurityException() else now = it
        })
        assertEquals(MediaVolumeRequest.Outcome.Applied, outcome)
        assertEquals(90, now)
    }

    @Test
    fun theRequestWaitsForTheDacAndIsDueAgainAfterItLeaves() {
        val phone = Phone(150)
        request.arm("dac")
        assertEquals(MediaVolumeRequest.Outcome.NotTargeted, attempt(phone, 90, targetsDac = false))
        assertFalse(request.isSettled("dac"))
        assertTrue(phone.asked.isEmpty())
        attempt(phone, 90)
        assertTrue(request.isSettled("dac"))
        request.arm("dac")
        assertFalse(request.pending)
        request.clear()
        request.arm("dac")
        assertTrue(request.pending)
    }

    @Test
    fun anUncertainDacIsOnlyEverLowered() {
        val quiet = Phone(20)
        request.arm("dac")
        assertEquals(
            MediaVolumeRequest.Outcome.Applied,
            request.attempt("dac", true, 150, 90, { quiet.index }, quiet::set, mayRaise = false),
        )
        assertTrue(quiet.asked.isEmpty())

        request.clear()
        request.arm("dac")
        val loud = Phone(150)
        request.attempt("dac", true, 90, 90, { loud.index }, loud::set, mayRaise = false)
        assertEquals(90, loud.index)
    }

    @Test
    fun theReductionHoldsAboveTheDefaultAndLetsGoAtIt() {
        val guard = MediaVolumeGuard { current, target -> target.toFloat() / current }
        guard.engage(current = 90, defaultIndex = 90)
        assertFalse(guard.engaged)
        guard.engage(current = 150, defaultIndex = 90)
        assertEquals(0.6f, guard.gain)
        assertFalse(guard.onVolume(120))
        assertEquals(0.75f, guard.gain)
        assertTrue(guard.onVolume(90))
        assertEquals(1f, guard.gain)
        assertFalse(guard.onVolume(150))
        assertEquals(1f, guard.gain)
    }

    @Test
    fun theLoudnessHeldIsTheTargetStepWhileReducing() {
        val guard = MediaVolumeGuard { current, target -> target.toFloat() / current }
        assertEquals(null, guard.targetIndex)
        guard.engage(current = 150, defaultIndex = 90)
        assertEquals(90, guard.targetIndex)
        guard.release()
        assertEquals(null, guard.targetIndex)
    }

    @Test
    fun theReductionFollowsAndroidsDecibelsElseTheAppsCurve() {
        assertEquals(0.1f, MediaVolumeGuard.gainFor(150, 90, 150, currentDb = 0f, targetDb = -20f), 1e-6f)
        val curve = MediaVolumeGuard.gainFor(150, 90, 150, currentDb = null, targetDb = null)
        assertEquals(BitPerfectPcm.softwareGain(0.6f).toFloat(), curve, 1e-4f)
        // Decibels that say nothing are not trusted.
        assertEquals(curve, MediaVolumeGuard.gainFor(150, 90, 150, 0f, 0f))
        assertEquals(curve, MediaVolumeGuard.gainFor(150, 90, 150, 0f, Float.NEGATIVE_INFINITY * 1f))
    }

    @Test
    fun mixerVolumeCurveMatchesAndroidDecibelsAndStaysExactAtBounds() {
        // 10-step curve: step 0 is -Inf, steps 1..10 rise linearly from -36 dB to 0 dB (4 dB/step).
        val steps = floatArrayOf(
            Float.NEGATIVE_INFINITY, -36f, -32f, -28f, -24f, -20f, -16f, -12f, -8f, -4f, 0f,
        )
        assertEquals(0.0, MediaVolumeCurve.gainFor(0f, 10) { steps[it] }, 0.0)
        assertEquals(1.0, MediaVolumeCurve.gainFor(1f, 10) { steps[it] }, 0.0)
        // Exact step 5 (-20 dB = 0.1 linear gain).
        assertEquals(0.1, MediaVolumeCurve.gainFor(0.5f, 10) { steps[it] }, 1e-6)
        // Midpoint between step 5 (-20 dB) and step 6 (-16 dB) = -18 dB.
        assertEquals(Math.pow(10.0, -18.0 / 20.0), MediaVolumeCurve.gainFor(0.55f, 10) { steps[it] }, 1e-6)
        // Halfway between silence (step 0) and step 1 (-36 dB) ramps linearly in gain without NaN.
        val step1Gain = Math.pow(10.0, -36.0 / 20.0)
        assertEquals(step1Gain * 0.5, MediaVolumeCurve.gainFor(0.05f, 10) { steps[it] }, 1e-6)
        // Non-zero maxDb (shifted by -3 dB) still yields exact relative attenuation.
        val shifted = FloatArray(steps.size) { if (steps[it].isFinite()) steps[it] - 3f else steps[it] }
        assertEquals(0.1, MediaVolumeCurve.gainFor(0.5f, 10) { shifted[it] }, 1e-6)
        // Flat or unusable curves fall back to ReChord's software curve.
        assertEquals(
            BitPerfectPcm.softwareGain(0.6f),
            MediaVolumeCurve.gainFor(0.6f, 10) { 0f },
            1e-6,
        )
        assertEquals(
            BitPerfectPcm.softwareGain(0.6f),
            MediaVolumeCurve.gainFor(0.6f, 10) { null },
            1e-6,
        )
        // Flat top (steps 9 and 10 both 0 dB) remains monotonic instead of dropping mid-slider.
        val flatTop = floatArrayOf(Float.NEGATIVE_INFINITY, -32f, -28f, -24f, -20f, -16f, -12f, -8f, -4f, 0f, 0f)
        val validatedFlatTop = MediaVolumeCurve.validate(flatTop)
        assertTrue(validatedFlatTop != null)
        assertEquals(1.0, MediaVolumeCurve.gainForTable(0.95f, validatedFlatTop), 1e-6)
        // Single NaN step rejects the whole table so no segment switches curves mid-slider.
        val brokenStep = steps.copyOf().apply { this[4] = Float.NaN }
        assertEquals(null, MediaVolumeCurve.validate(brokenStep))
    }
}
