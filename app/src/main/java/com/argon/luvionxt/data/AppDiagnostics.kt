package com.argon.luvionxt.data

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.util.AtomicFile
import com.argon.luvionxt.BuildConfig
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Collects bounded diagnostics for an explicit user export or submission. */
internal object AppDiagnostics {
    private const val MAX_EVENTS = 24
    private const val MAX_FRAMES = 16
    private val events = ArrayDeque<String>()
    private val handlingCrash = AtomicBoolean()

    private const val MAX_USB_EVENTS = 64
    private const val MAX_USB_FILE_CHARS = 16 * 1024
    private val usbEvents = ArrayDeque<String>()
    private val shownLayouts = HashSet<String>()
    private var pendingOpen: String? = null
    private var pendingLayoutKey: String? = null
    private var pendingLayout: (() -> String)? = null
    private var usbFile: File? = null
    private var previousUsb: String = ""
    private val startMs = System.nanoTime() / 1_000_000
    @Volatile private var snapshot: (() -> String)? = null
    private val writer by lazy {
        Executors.newSingleThreadExecutor { task -> Thread(task, "usb-diagnostics").apply { isDaemon = true } }
    }

    // Tests run the file write inline.
    internal var runOffThread: (Runnable) -> Unit = { task -> writer.execute(task) }
    internal var nowMs: () -> Long = { System.nanoTime() / 1_000_000 }

    fun install(context: Context) {
        dropStaleCrash(File(context.noBackupFilesDir, "last-app-crash.txt"), reportHeader().lineSequence().first())
        val crash = crashFile(context)
        configureUsbStore(File(context.noBackupFilesDir, "usb-events.txt"))
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                if (handlingCrash.compareAndSet(false, true)) {
                    runCatching {
                        val snapshot = reportHeader() + "\n\n" +
                            formatEvent("Uncaught exception", error) + "\n" + recentEvents() + usbSection()
                        val stream = crash.startWrite()
                        try {
                            stream.write(snapshot.toByteArray(Charsets.UTF_8))
                            crash.finishWrite(stream)
                        } catch (failure: Throwable) {
                            crash.failWrite(stream)
                            throw failure
                        }
                    }
                }
            } finally {
                previous?.uncaughtException(thread, error)
            }
        }
    }

    // Callers provide fixed labels. Exception messages and filenames can contain
    // paths, account data or signed URLs, so only code symbols are included.
    fun record(label: String, error: Throwable? = null) {
        val event = formatEvent(label, error)
        synchronized(events) {
            if (events.lastOrNull() == event) return
            if (events.size == MAX_EVENTS) events.removeFirst()
            events.addLast(event)
        }
    }

    /**
     * Records a Direct USB or output-route issue in its own ring. Call only when something went wrong,
     * never per playback. The first issue after an open carries that open's context (and the DAC layout
     * once per DAC), then the ring is saved so it survives a restart.
     */
    fun recordUsb(label: String) {
        val text: String
        synchronized(usbEvents) {
            val line = buildString {
                append("+").append((nowMs() - startMs) / 1000).append("s ").append(safeText(label))
                pendingOpen?.let { append("\n  open: ").append(it) }
                pendingOpen = null
                val key = pendingLayoutKey
                val layout = pendingLayout
                if (key != null && layout != null && shownLayouts.add(key)) {
                    runCatching(layout).getOrNull()?.let { append("\n  dac: ").append(safeText(it)) }
                }
                pendingLayoutKey = null
                pendingLayout = null
            }
            if (usbEvents.size == MAX_USB_EVENTS) usbEvents.removeFirst()
            usbEvents.addLast(line)
            text = persistText()
        }
        val file = usbFile ?: return
        runOffThread(Runnable { writeUsbFile(file, text) })
    }

    /** Remembers how the last Direct USB open went; nothing is written until an issue is recorded. */
    fun noteUsbOpen(open: String, dacKey: String, layout: () -> String) {
        synchronized(usbEvents) {
            pendingOpen = safeText(open)
            pendingLayoutKey = dacKey
            pendingLayout = layout
        }
    }

    /** Replaces the remembered open context, keeping the DAC layout that is still waiting to be shown. */
    fun updateUsbOpen(open: String) {
        synchronized(usbEvents) { pendingOpen = safeText(open) }
    }

    /** A snapshot of in-memory counters, built only when the user exports. */
    fun setSnapshot(provider: (() -> String)?) {
        snapshot = provider
    }

    internal fun configureUsbStore(file: File?) {
        usbFile = file
        previousUsb = file?.let { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }.orEmpty().trim()
    }

    internal fun resetUsbForTest() {
        synchronized(usbEvents) {
            usbEvents.clear()
            shownLayouts.clear()
            pendingOpen = null
            pendingLayoutKey = null
            pendingLayout = null
        }
        usbFile = null
        previousUsb = ""
        snapshot = null
    }

    internal fun usbSection(): String = buildString {
        val current = synchronized(usbEvents) { usbEvents.toList() }
        if (previousUsb.isNotBlank()) {
            appendLine()
            appendLine("USB events from the previous run")
            appendLine(previousUsb)
        }
        if (current.isNotEmpty()) {
            appendLine()
            appendLine("Recent USB events")
            appendLine(current.joinToString("\n"))
        }
        val summary = runCatching { snapshot?.invoke() }.getOrNull()
        if (!summary.isNullOrBlank()) {
            appendLine()
            appendLine("Output snapshot")
            appendLine(summary)
        }
    }

    // Caller holds the usbEvents lock. Older lines first, trimmed to the newest file-size worth.
    private fun persistText(): String = capTail(
        listOf(previousUsb, usbEvents.joinToString("\n")).filter { it.isNotBlank() }.joinToString("\n"),
        MAX_USB_FILE_CHARS,
    )

    internal fun capTail(text: String, max: Int): String {
        if (text.length <= max) return text
        val tail = text.takeLast(max)
        val newline = tail.indexOf('\n')
        return if (newline in 0 until tail.length - 1) tail.substring(newline + 1) else tail
    }

    private fun writeUsbFile(file: File, text: String) {
        runCatching {
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeText(text, Charsets.UTF_8)
            if (!temp.renameTo(file)) {
                file.delete()
                temp.renameTo(file)
            }
        }
    }

    // USB labels carry only fixed codes and numbers, but keep the line printable and bounded anyway.
    private fun safeText(text: String): String = text.filter { it == '\n' || it >= ' ' }.take(1200)

    fun report(context: Context): String = buildString {
        appendLine(reportHeader())
        val crash = runCatching { crashFile(context).readFully().toString(Charsets.UTF_8) }.getOrNull()
        if (!crash.isNullOrBlank()) {
            appendLine()
            appendLine("Last recorded crash")
            appendLine(crash)
        }
        val exits = systemExits(context)
        if (exits.isNotEmpty()) {
            appendLine()
            appendLine("Recent Android process exits")
            exits.forEach { appendLine(it) }
        }
        val recent = recentEvents()
        if (recent.isNotBlank()) {
            appendLine()
            appendLine("Recent app events")
            appendLine(recent)
        }
        append(usbSection())
    }

    internal fun formatEvent(label: String, error: Throwable?): String = buildString {
        appendLine(label)
        var cause = error
        repeat(3) {
            val current = cause ?: return@buildString
            appendLine(safeSymbol(current.javaClass.name))
            current.stackTrace.take(MAX_FRAMES).forEach { frame ->
                appendLine("  ${safeSymbol(frame.className)}.${safeSymbol(frame.methodName)}:${frame.lineNumber}")
            }
            cause = current.cause?.takeUnless { it === current }
        }
    }.trimEnd()

    private fun recentEvents(): String = synchronized(events) { events.reversed().joinToString("\n\n") }

    /**
     * A stored crash belongs to the build that wrote it: its first line is that build's header. Once the
     * app is another build (a newer release, or a newer Preview) the record is removed, so an export shows
     * only crashes of the build in use.
     */
    internal fun dropStaleCrash(file: File, currentHeaderLine: String) {
        runCatching {
            if (!file.exists()) {
                File(file.parentFile, "${file.name}.bak").delete()
                return
            }
            val first = file.bufferedReader(Charsets.UTF_8).use { it.readLine() }.orEmpty()
            if (first != currentHeaderLine) {
                file.delete()
                File(file.parentFile, "${file.name}.bak").delete()
            }
        }
    }

    private fun crashFile(context: Context) = AtomicFile(File(context.noBackupFilesDir, "last-app-crash.txt"))

    private fun reportHeader(): String = header(BuildConfig.BUILD_NUMBER, Build.VERSION.SDK_INT)

    // Preview builds carry the CI run number; release builds leave it empty.
    internal fun header(buildNumber: String, sdk: Int): String {
        val build = if (buildNumber.isNotEmpty()) " build $buildNumber" else ""
        return "ReChord ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}, ${BuildConfig.BUILD_TYPE})$build\n" +
            "Android SDK $sdk"
    }

    private fun systemExits(context: Context): List<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
        return runCatching {
            context.getSystemService(ActivityManager::class.java)
                ?.getHistoricalProcessExitReasons(context.packageName, 0, 8).orEmpty().mapNotNull { exit ->
                    val reason = when (exit.reason) {
                        ApplicationExitInfo.REASON_CRASH -> "App crash"
                        ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native crash"
                        ApplicationExitInfo.REASON_ANR -> "App not responding"
                        ApplicationExitInfo.REASON_LOW_MEMORY -> "Low memory kill"
                        else -> return@mapNotNull null
                    }
                    "$reason (time: ${exit.timestamp})"
                }
        }.getOrDefault(emptyList())
    }

    private val symbol = Regex("[a-zA-Z0-9_.$<>-]{1,180}")

    private fun safeSymbol(name: String): String = if (symbol.matches(name)) name else "unknown"
}
