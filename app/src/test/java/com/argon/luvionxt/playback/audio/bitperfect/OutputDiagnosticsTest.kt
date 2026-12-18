package com.argon.luvionxt.playback.audio.bitperfect

import com.argon.luvionxt.data.settings.BitPerfectMode
import com.argon.luvionxt.playback.audio.bitperfect.route.RouteCandidate
import com.argon.luvionxt.playback.audio.bitperfect.route.RoutePlan
import com.argon.luvionxt.playback.audio.bitperfect.route.RouteSkip
import com.argon.luvionxt.playback.audio.bitperfect.route.RouteStep
import com.argon.luvionxt.playback.audio.bitperfect.route.SkipReason
import com.argon.luvionxt.playback.audio.bitperfect.usb.UsbDescriptors
import com.argon.luvionxt.playback.audio.bitperfect.usb.UsbDescriptors.Alternate
import com.argon.luvionxt.playback.audio.bitperfect.usb.UsbDescriptors.ClockSelector
import com.argon.luvionxt.playback.audio.bitperfect.usb.UsbDescriptors.Device
import com.argon.luvionxt.playback.audio.bitperfect.usb.UsbDescriptors.Endpoint
import com.argon.luvionxt.playback.audio.bitperfect.usb.UsbHealth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutputDiagnosticsTest {
    @Test
    fun nativeMessageSplitsReasonFromAttempts() {
        val (reason, attempts) = OutputDiagnostics.splitNative("USB startup timed out | c0:44100/24/alt1=USB error@set-rate;")
        assertEquals("USB startup timed out", reason)
        assertEquals("c0:44100/24/alt1=USB error@set-rate;", attempts)
        assertEquals("USB rate not offered" to null, OutputDiagnostics.splitNative("USB rate not offered"))
    }

    @Test
    fun sanitizeKeepsFixedCodesAndBoundsLength() {
        assertEquals("a1:b;c", OutputDiagnostics.sanitize("a1:b;c\n?#<>"))
        assertFalse(OutputDiagnostics.sanitize("user@example <tag> \u0000 é").contains("<"))
        assertEquals(10, OutputDiagnostics.sanitize("a".repeat(100), 10).length)
    }

    @Test
    fun openFailureLineNamesCodeKindAndAttempts() {
        val cause = IllegalStateException("usb_x | c0:96000/24/alt2=USB clock rate could not be verified@clock-valid;")
        val error = BitPerfectTransportException("unsupported", cause, FailureKind.IO, awaitsHandback = true)
        val line = OutputDiagnostics.openFailureLine(BitPerfectDriver.USB_DIRECT, 96_000, 24, false, error)
        assertTrue(line.contains("USB_DIRECT 96000Hz/24bit convert=no"))
        assertTrue(line.contains("code=unsupported, kind=IO, awaitsHandback=yes"))
        assertTrue(line.contains("attempts=c0:96000/24/alt2=USB clock rate could not be verified@clock-valid;"))
    }

    @Test
    fun fallbackNoteUsesFirstFaultOrErrorClass() {
        val fault = FaultNote(1_000, "USB_DIRECT", "IO", "USB worker failed")
        val error = BitPerfectTransportException("x", kind = FailureKind.IO)
        assertEquals(
            "fell back to normal output 640 ms after the first fault: driver=USB_DIRECT, kind=IO, code=USB worker failed",
            fallbackNote(fault, error, 1_640),
        )
        assertTrue(fallbackNote(null, error, 5).contains("kind=IO"))
    }

    @Test
    fun cleanHealthNeedsNoLineAndAHealDoes() {
        assertFalse(UsbHealth.of(IntArray(9)).needsLine)
        val health = UsbHealth.of(intArrayOf(1, 5, 240, 0, 3, 1, 1, 0, 0))
        assertTrue(health.needsLine)
        assertEquals(
            "USB self-heal: recoveries=1, reason=clock_looked_off, took=240ms, clockReady=no, " +
                "rateCheck=wrong, layoutShift=1, reprogrammed=1",
            health.line(),
        )
    }

    @Test
    fun healthReportsFaultDetailAndAdaptiveRingSlots() {
        val soft = UsbHealth.of(intArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 101, 12, 12, 2))
        assertTrue(soft.needsLine)
        assertEquals(
            "USB self-heal: recoveries=0, reason=none, took=0ms, clockReady=no, " +
                "rateCheck=none, layoutShift=0, reprogrammed=0, detail=pkt_ERROR, slots=12/12, glitches=2",
            soft.line(),
        )
        val submit = UsbHealth.of(intArrayOf(1, 2, 23, 1, 0, 0, 0, 0, 0, 0, 0, 0, -1, 8, 8, 0))
        assertTrue(submit.needsLine)
        assertEquals(
            "USB self-heal: recoveries=1, reason=submit_failed, took=23ms, clockReady=yes, " +
                "rateCheck=none, layoutShift=0, reprogrammed=0, detail=submit_IO, slots=8/8",
            submit.line(),
        )
        assertEquals("urb_TIMED_OUT", UsbHealth.faultDetailName(2))
        assertEquals("short_out", UsbHealth.faultDetailName(200))
        assertEquals("submit_NO_MEM", UsbHealth.faultDetailName(-11))
        // Clean steady stream with active/ceiling slots reported does not trigger a diagnostic line.
        val cleanWithSlots = UsbHealth.of(intArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 16, 32, 0))
        assertFalse(cleanWithSlots.needsLine)
    }

    @Test
    fun silentKeepAliveStartsProactivelyOnAndroid14PlusAndVivo() {
        assertTrue(com.argon.luvionxt.playback.audio.bitperfect.usb.SilentKeepAlive.shouldStartProactively(34, "Samsung"))
        assertTrue(com.argon.luvionxt.playback.audio.bitperfect.usb.SilentKeepAlive.shouldStartProactively(36, "Google"))
        assertTrue(com.argon.luvionxt.playback.audio.bitperfect.usb.SilentKeepAlive.shouldStartProactively(31, "vivo"))
        assertTrue(com.argon.luvionxt.playback.audio.bitperfect.usb.SilentKeepAlive.shouldStartProactively(33, "iQOO"))
        assertFalse(com.argon.luvionxt.playback.audio.bitperfect.usb.SilentKeepAlive.shouldStartProactively(33, "Google"))
    }

    @Test
    fun speedRatioShowsADacPlayingAtAnotherSpeed() {
        assertEquals(1.0, UsbHealth.speedRatio(192_000, 4_000_000_000L, 48_000), 1e-9)
        assertEquals(0.5, UsbHealth.speedRatio(96_000, 4_000_000_000L, 48_000), 1e-9)
        assertEquals(1.0, UsbHealth.speedRatio(0, 0, 48_000), 0.0)
    }

    @Test
    fun speedRatioIsOneAtEveryRateForFramesPlayedAtThatRate() {
        // Frames confirmed in 4 s at the rate itself: 44.1 and 96 kHz, and the 32-bit-only DAC's rates.
        for (rate in intArrayOf(44_100, 48_000, 88_200, 96_000, 176_400, 192_000)) {
            assertEquals(1.0, UsbHealth.speedRatio(rate * 4L, 4_000_000_000L, rate), 1e-9)
        }
        // A real shortfall shows as itself: 6.5 % missing frames read as 0.935.
        assertEquals(0.935, UsbHealth.speedRatio((96_000 * 4L * 0.935).toLong(), 4_000_000_000L, 96_000), 1e-4)
    }

    @Test
    fun speedWindowReportsOnlyOutsideTheToleranceAndRestartsEachWindow() {
        val window = com.argon.luvionxt.playback.audio.bitperfect.usb.SpeedWindow()
        val s = 1_000_000_000L
        window.tick(s, 0, advanced = true, steady = true, rate = 44_100)
        window.tick(2 * s, 44_100, advanced = true, steady = true, rate = 44_100)
        // 2.9 % short is inside the tolerance; 3.1 % short is outside it.
        val inside = window.tick(6 * s, 44_100 + (44_100 * 4 * 0.971).toLong(), advanced = true, steady = true, rate = 44_100)!!
        assertTrue(kotlin.math.abs(inside.ratio - 1.0) <= UsbHealth.SPEED_TOLERANCE)
        val base = 44_100 + (44_100 * 4 * 0.971).toLong()
        val outside = window.tick(10 * s, base + (44_100 * 4 * 0.969).toLong(), advanced = true, steady = true, rate = 44_100)!!
        assertTrue(kotlin.math.abs(outside.ratio - 1.0) > UsbHealth.SPEED_TOLERANCE)
        // The next window starts where the last one ended.
        assertEquals(null, window.tick(11 * s, base + (44_100 * 4 * 0.969).toLong() + 44_100, advanced = true, steady = true, rate = 44_100))
    }

    @Test
    fun healthReadsFeedbackCounters() {
        val health = UsbHealth.of(intArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 7, 1923))
        assertEquals(7, health.feedbackOff)
        assertEquals(1923, health.feedbackRatioMilli)
        assertFalse(health.needsLine)
    }

    @Test
    fun speedWindowIgnoresPrimingAndJudgesASteadyStream() {
        val window = com.argon.luvionxt.playback.audio.bitperfect.usb.SpeedWindow()
        val s = 1_000_000_000L
        // Playing but nothing confirmed yet (priming): never starts.
        assertEquals(null, window.tick(s / 4, 0, advanced = false, steady = true, rate = 48_000))
        assertEquals(null, window.tick(s / 2, 0, advanced = false, steady = true, rate = 48_000))
        // First advance arms it; warm-up second, then a 4 s window of full-rate audio.
        assertEquals(null, window.tick(s, 1_000, advanced = true, steady = true, rate = 48_000))
        assertEquals(null, window.tick(2 * s, 49_000, advanced = true, steady = true, rate = 48_000))
        assertEquals(null, window.tick(5 * s, 193_000, advanced = true, steady = true, rate = 48_000))
        val ok = window.tick(6 * s, 241_000, advanced = true, steady = true, rate = 48_000)!!
        assertEquals(1.0, ok.ratio, 0.01)
    }

    @Test
    fun speedWindowReportsHalfSpeedAndResetsOnPause() {
        val window = com.argon.luvionxt.playback.audio.bitperfect.usb.SpeedWindow()
        val s = 1_000_000_000L
        window.tick(s, 100, advanced = true, steady = true, rate = 48_000)
        window.tick(2 * s, 100, advanced = true, steady = true, rate = 48_000)
        val half = window.tick(6 * s, 100 + 96_000, advanced = true, steady = true, rate = 48_000)!!
        assertEquals(0.5, half.ratio, 0.01)
        // A pause drops the window: the next steady tick starts over.
        assertEquals(null, window.tick(7 * s, 0, advanced = false, steady = false, rate = 48_000))
        assertEquals(null, window.tick(8 * s, 0, advanced = true, steady = true, rate = 48_000))
    }

    @Test
    fun speedWindowFlagsSchedulerStallAndFeedbackOkSuffixIsClear() {
        val window = com.argon.luvionxt.playback.audio.bitperfect.usb.SpeedWindow()
        val s = 1_000_000_000L
        window.tick(s, 0, advanced = true, steady = true, rate = 44_100)
        window.tick(2 * s, 44_100, advanced = true, steady = true, rate = 44_100)
        // A 16.7 s gap (far beyond 4 s window + 1.5 s slack) is classified as a scheduler stall, not DAC drift.
        val stalled = window.tick(18_700_000_000L, 44_100 + 105_840, advanced = true, steady = true, rate = 44_100)!!
        assertTrue(stalled.stalled)
        assertEquals(", feedback ok, 0 underruns", UsbHealth.speedDetailSuffix(UsbHealth.of(IntArray(12)), hasFeedback = true))
        assertEquals(", feedback none, 0 underruns", UsbHealth.speedDetailSuffix(UsbHealth.of(IntArray(12)), hasFeedback = false))
        val off = UsbHealth.of(intArrayOf(0, 0, 0, 0, 0, 0, 0, 2, 0, 6, 1089, 0))
        assertEquals(", feedback 1.089 of nominal (6 off), 2 underruns", UsbHealth.speedDetailSuffix(off, hasFeedback = true))
    }

    @Test
    fun androidUsbDetailNamesMixerStatusRatesAndVolume() {
        val line = OutputDiagnostics.androidUsbDetail(
            usbIds = "20b1:3008",
            mixerStatus = "bitperfect 0 of 2",
            mixer = null,
            encodings = listOf("float", "32"),
            profiles = listOf("32@44100,48000,88200"),
            directDepths = setOf(32, 24),
            opened = 32,
            rateListed = "yes",
            volume = "7/15",
            guardEngaged = false,
        )
        assertEquals(
            "android usb usb=20b1:3008, mixer=bitperfect 0 of 2, encodings=[float,32], " +
                "profiles=[32@44100,48000,88200], directDepths=[24,32], opened=32, rateListed=yes, volume=7/15, " +
                "mediaGuard=off",
            line,
        )
    }

    @Test
    fun underrunLinesAreReportedOnFirstAndOnGrowth() {
        assertFalse(OutputDiagnostics.shouldReportUnderruns(0, 0))
        assertTrue(OutputDiagnostics.shouldReportUnderruns(1, 0))
        assertFalse(OutputDiagnostics.shouldReportUnderruns(3, 1))
        assertTrue(OutputDiagnostics.shouldReportUnderruns(6, 1))
        assertEquals(
            "AudioTrack underruns: 2 on DIRECT_PCM 44100Hz/24bit, 120 ms after open",
            OutputDiagnostics.audioTrackUnderrunLine("DIRECT_PCM", 44_100, 24, 2, 120),
        )
    }

    @Test
    fun slowStartLineSplitsTheWait() {
        assertEquals(
            "slow start: USB_DIRECT took 1916 ms from open to first audio " +
                "(open to play 600 ms, play to audio 1316 ms, lead-in silence 500 ms)",
            OutputDiagnostics.slowStartLine("USB_DIRECT", 1916, 600, 1316, 500),
        )
    }

    @Test
    fun encodingNamesAreBitsOrFloat() {
        assertEquals("16", OutputDiagnostics.encodingName(android.media.AudioFormat.ENCODING_PCM_16BIT))
        assertEquals("float", OutputDiagnostics.encodingName(android.media.AudioFormat.ENCODING_PCM_FLOAT))
        assertEquals("24", OutputDiagnostics.encodingName(21))
        assertEquals("32", OutputDiagnostics.encodingName(22))
        assertEquals("x99", OutputDiagnostics.encodingName(99))
    }

    @Test
    fun snapshotIsEmptyUntilAnOpenHappens() {
        OutputDiagnostics.resetForTest()
        assertEquals("", OutputDiagnostics.snapshot())
        OutputDiagnostics.noteOpened(BitPerfectDriver.USB_DIRECT, "USB_DIRECT usb=1234:abcd")
        assertTrue(OutputDiagnostics.snapshot().contains("opens: USB_DIRECT 1"))
        assertTrue(OutputDiagnostics.snapshot().contains("last open: USB_DIRECT usb=1234:abcd"))
        OutputDiagnostics.resetForTest()
    }

    @Test
    fun deviceSummaryIsBoundedAndHasNoNames() {
        val data = Endpoint(address = 0x01, attributes = 0x05, maxPacket = 392, interval = 1)
        val feedback = Endpoint(address = 0x81, attributes = 0x11, maxPacket = 4, interval = 4)
        val alternates = (1..10).map {
            Alternate(
                alternate = it, uac2 = true, clock = 5, channels = 2, bits = 24, subslot = 3, pcm = true,
                endpoints = listOf(data, feedback), selectors = listOf(ClockSelector(7, 2, false)), multiplied = it == 1,
            )
        }
        val summary = Device(vendor = 0x152a, product = 0x8750, alternates = alternates).summary()
        assertTrue(summary.startsWith("usb=152a:8750 uac2 10 alts a1[24/3 2ch ep1 sync1 pkt392 int1 fb81/4 clk5 sel7:2 mul]"))
        assertTrue(summary.contains("+2 more"))
        assertTrue(summary.length <= 600)
        assertEquals("0001", UsbDescriptors.hex4(1))
    }
    @Test
    fun theLadderListsEveryStepWithItsReason() {
        val plan = RoutePlan(
            BitPerfectMode.USB_DIRECT,
            listOf(
                RouteStep.Skip(RouteSkip(BitPerfectDriver.USB_DIRECT, SkipReason.PERMISSION_NEEDED)),
                RouteStep.Skip(RouteSkip(BitPerfectDriver.DIRECT_PCM, SkipReason.UNSUPPORTED, bits = 24)),
                RouteStep.Try(RouteCandidate(BitPerfectDriver.DIRECT_PCM, "android:7", 44_100, 2, 32, false)),
                RouteStep.Try(RouteCandidate(BitPerfectDriver.USB_DIRECT, "usb", 44_100, 2, 16, true)),
            ),
        )
        assertEquals(
            listOf("USB_DIRECT:PERMISSION_NEEDED", "DIRECT_PCM:UNSUPPORTED@24b", "DIRECT_PCM@44100/32", "USB_DIRECT@44100/16c"),
            OutputDiagnostics.ladder(plan),
        )
    }

    @Test
    fun normalOutputWithADacAttachedSaysWhyInFixedCodesAndIsWrittenOncePerCause() {
        OutputDiagnostics.resetForTest()
        com.argon.luvionxt.data.AppDiagnostics.resetUsbForTest()
        val line = OutputDiagnostics.normalWithDacLine(
            reason = "no output of the plan can open", configured = "USB_ANDROID", effective = "OFF",
            picked = "PHONE", newest = "USB", sdk = 34, androidListed = false, directPermission = null,
            ladder = listOf("ANDROID_MIXER:UNSUPPORTED", "DIRECT_PCM:FAILED@24b"),
        )
        assertEquals(
            "normal output with a DAC attached: reason=no output of the plan can open, configured=USB_ANDROID, " +
                "effective=OFF, picked=PHONE, newest=USB, sdk=34, androidUsbListed=no, directPermission=unknown, " +
                "ladder=ANDROID_MIXER:UNSUPPORTED;DIRECT_PCM:FAILED@24b",
            line,
        )
        OutputDiagnostics.recordOnce(line)
        OutputDiagnostics.recordOnce(line)
        assertEquals(1, com.argon.luvionxt.data.AppDiagnostics.usbSection().lines().count { it.contains("normal output with a DAC attached") })
    }

    @Test
    fun theLineSaysWhatAndroidAnsweredForTheAndroidSteps() {
        val detail = OutputDiagnostics.androidSkipDetail(
            mixerStatus = "bitperfect 0 of 3", mixerHasFormat = false,
            directProbe = linkedMapOf(16 to false, 24 to false, 32 to true), activeRoute = "PHONE",
        )
        assertEquals("mixer bitperfect 0 of 3|mixerFormat no|probe 16=no 24=no 32=yes|route PHONE", detail)
        val line = OutputDiagnostics.normalWithDacLine(
            reason = "no output of the plan can open", configured = "USB_ANDROID", effective = "USB_ANDROID",
            picked = "none", newest = "USB", sdk = 37, androidListed = true, directPermission = false,
            ladder = listOf("ANDROID_MIXER:UNSUPPORTED", "DIRECT_PCM:UNSUPPORTED"), android = detail,
        )
        assertTrue(line.endsWith(", android=$detail"))
    }

    @Test
    fun theAndroidDetailSaysUnknownWhereAndroidWasNotAsked() {
        assertEquals(
            "mixer unavailable (api)|mixerFormat unknown|probe none|route USB",
            OutputDiagnostics.androidSkipDetail("unavailable (api)", null, emptyMap(), "USB"),
        )
    }

    @Test
    fun usbProgressWatchdogToleratesSchedulerStallWakeupButStillTimesOutDeadDac() {
        val watchdog = com.argon.luvionxt.playback.audio.bitperfect.usb.UsbProgressWatchdog()
        val ok = com.argon.luvionxt.playback.audio.bitperfect.usb.UsbProgressWatchdog.TickResult.OK
        val reanchored = com.argon.luvionxt.playback.audio.bitperfect.usb.UsbProgressWatchdog.TickResult.STALL_REANCHORED
        val timedOut = com.argon.luvionxt.playback.audio.bitperfect.usb.UsbProgressWatchdog.TickResult.TIMED_OUT
        val s = 1_000_000_000L
        watchdog.reset(s)

        // Normal tick with advance.
        assertEquals(ok, watchdog.onTick(nowNs = 2 * s, playing = true, hasPendingFrames = true, advanced = true))

        // OS freezes process for 52.5 s; first wake-up tick has no confirmed advance yet -> re-anchor, no timeout.
        val wakeup = 54_500_000_000L
        assertEquals(reanchored, watchdog.onTick(nowNs = wakeup, playing = true, hasPendingFrames = true, advanced = false))

        // Next tick 200 ms later advances -> stall counter resets cleanly.
        assertEquals(ok, watchdog.onTick(nowNs = wakeup + 200_000_000L, playing = true, hasPendingFrames = true, advanced = true))

        // Genuinely hung DAC: regular 500 ms ticks without advance time out at 2.5 s.
        var t = wakeup + 200_000_000L
        repeat(4) {
            t += 500_000_000L
            assertEquals(ok, watchdog.onTick(nowNs = t, playing = true, hasPendingFrames = true, advanced = false))
        }
        t += 500_000_000L
        assertEquals(timedOut, watchdog.onTick(nowNs = t, playing = true, hasPendingFrames = true, advanced = false))

        // Repeated OS stalls with zero advance cap at 2 grace re-anchors and trip on the 3rd stall.
        watchdog.reset(s)
        assertEquals(reanchored, watchdog.onTick(nowNs = 5 * s, playing = true, hasPendingFrames = true, advanced = false))
        assertEquals(reanchored, watchdog.onTick(nowNs = 10 * s, playing = true, hasPendingFrames = true, advanced = false))
        assertEquals(timedOut, watchdog.onTick(nowNs = 15 * s, playing = true, hasPendingFrames = true, advanced = false))
    }
}
