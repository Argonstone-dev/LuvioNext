package com.argon.luvionxt

import com.argon.luvionxt.data.AppDiagnostics
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class AppDiagnosticsTest {
    private var clock = 0L

    @Before
    fun setUp() {
        AppDiagnostics.resetUsbForTest()
        AppDiagnostics.runOffThread = { it.run() }
        clock = AppDiagnostics.nowMs()
        AppDiagnostics.nowMs = { clock }
    }

    @After
    fun tearDown() = AppDiagnostics.resetUsbForTest()

    @Test
    fun usbEventsKeepOrderBoundAndElapsedPrefix() {
        repeat(70) { AppDiagnostics.recordUsb("event $it") }
        val section = AppDiagnostics.usbSection()
        assertFalse(section.contains("event 5\n"))
        assertTrue(section.contains("event 6\n"))
        assertTrue(section.indexOf("event 6\n") < section.indexOf("event 69"))
        assertTrue(Regex("\\+\\d+s event 69").containsMatchIn(section))
    }

    @Test
    fun usbRingKeepsRepeatedLines() {
        AppDiagnostics.recordUsb("same")
        AppDiagnostics.recordUsb("same")
        assertEquals(2, Regex("s same").findAll(AppDiagnostics.usbSection()).count())
    }

    @Test
    fun cleanPlaybackWritesNothing() {
        val file = File.createTempFile("usb", ".txt").apply { delete() }
        AppDiagnostics.configureUsbStore(file)
        AppDiagnostics.noteUsbOpen("path=fresh usb=1:2", "1:2") { "layout" }
        assertFalse(file.exists())
        assertEquals("", AppDiagnostics.usbSection().trim())
    }

    @Test
    fun firstIssueCarriesOpenContextAndLayoutOnce() {
        AppDiagnostics.noteUsbOpen("path=fresh usb=1:2", "1:2") { "uac2 a1" }
        AppDiagnostics.recordUsb("first")
        AppDiagnostics.noteUsbOpen("path=retune usb=1:2", "1:2") { "uac2 a1" }
        AppDiagnostics.recordUsb("second")
        val section = AppDiagnostics.usbSection()
        assertTrue(section.contains("first\n  open: path=fresh usb=1:2\n  dac: uac2 a1"))
        assertTrue(section.contains("second\n  open: path=retune usb=1:2"))
        assertEquals(1, Regex("dac: uac2 a1").findAll(section).count())
    }

    @Test
    fun issuesAreSavedAndReloadedAsPreviousRunWithinCap() {
        val file = File.createTempFile("usb", ".txt")
        AppDiagnostics.configureUsbStore(file)
        AppDiagnostics.recordUsb("before restart")
        assertTrue(file.readText().contains("before restart"))
        AppDiagnostics.resetUsbForTest()
        AppDiagnostics.configureUsbStore(file)
        assertTrue(AppDiagnostics.usbSection().contains("USB events from the previous run"))
        repeat(40) { AppDiagnostics.recordUsb("x".repeat(900) + it) }
        assertTrue(file.readText().length <= 16 * 1024)
        file.delete()
    }

    @Test
    fun aCrashFromAnotherBuildIsDroppedAndOneFromThisBuildKept() {
        val file = File.createTempFile("crash", ".txt")
        file.writeText("ReChord 1.10.12 (72, release)\nAndroid SDK 37\n\nUncaught exception", Charsets.UTF_8)
        AppDiagnostics.dropStaleCrash(file, "ReChord 1.10.14 (74, release) build 142")
        assertFalse(file.exists())
        file.writeText("ReChord 1.10.14 (74, release) build 142\nAndroid SDK 37", Charsets.UTF_8)
        AppDiagnostics.dropStaleCrash(file, "ReChord 1.10.14 (74, release) build 142")
        assertTrue(file.exists())
        file.delete()
        AppDiagnostics.dropStaleCrash(file, "anything")
    }

    @Test
    fun snapshotIsPrintedAtExport() {
        AppDiagnostics.setSnapshot { "opens 3" }
        assertTrue(AppDiagnostics.usbSection().contains("Output snapshot\nopens 3"))
    }

    @Test
    fun headerShowsBuildNumberOnlyWhenPresent() {
        assertTrue(AppDiagnostics.header("138", 34).lines().first().endsWith(" build 138"))
        assertFalse(AppDiagnostics.header("", 34).contains("build"))
    }

    @Test
    fun reportKeepsCodeLocationsAndOmitsExceptionAndFileContents() {
        val error = IllegalStateException(
            "Account user@example.test",
            IllegalArgumentException("https://example.test/audio?token=secret"),
        ).apply {
            stackTrace = arrayOf(StackTraceElement("com.music.Player", "open", "/private/library.flac", 42))
        }

        val event = AppDiagnostics.formatEvent("Playback error", error)

        assertTrue(event.contains("java.lang.IllegalStateException"))
        assertTrue(event.contains("java.lang.IllegalArgumentException"))
        assertTrue(event.contains("com.music.Player.open:42"))
        assertFalse(event.contains("example.test"))
        assertFalse(event.contains("secret"))
        assertFalse(event.contains("library.flac"))
    }
}
