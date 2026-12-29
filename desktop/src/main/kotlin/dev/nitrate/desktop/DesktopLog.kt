package dev.nitrate.desktop

import dev.nitrate.android.AppLog
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.PrintStream

/**
 * The desktop app's own log, kept on the PC only (Windows: %LOCALAPPDATA%\Raven\logs):
 *
 * - `raven.log`: everything the app prints (its notes and errors), this run; the run before is
 *   `raven-previous.log`. An installed app has no console, so without this its output is lost.
 * - Errors nothing caught, with when and where, in the log and in `last-crash.txt` beside the
 *   settings, so Settings → Tools shows "Raven closed unexpectedly" next time (as on Android).
 * - `mpv.log`: the player's own detailed log (mpv's log-file), the last run's kept as `mpv-previous.log`.
 * - The Java runtime's own crash reports (`hs_err_pid<n>.log`, written when native code such as
 *   libmpv, Windows' media overlay or the graphics driver takes the process down) are written where
 *   the app was started (for the Start menu's shortcut, the install folder, %LOCALAPPDATA%\Raven
 *   for a per-user MSI), else in %TEMP%; at the next start any new ones are copied in here.
 */
object DesktopLog {
    const val APP_LOG = "raven.log"
    const val APP_LOG_PREVIOUS = "raven-previous.log"
    const val MPV_LOG = "mpv.log"
    const val MPV_LOG_PREVIOUS = "mpv-previous.log"

    /** The folder this run logs to, once [start]ed. */
    @Volatile var folder: File? = null
        private set

    /**
     * Starts the log for this run: the last run's files put aside, the app's output written to
     * [APP_LOG] as well as where it went before, errors nothing caught recorded, and the runtime's
     * crash reports from earlier runs gathered. [dataDir] holds `last-crash.txt`. Never throws.
     */
    fun start(logs: File, dataDir: File, version: String, searchCrashes: List<File> = crashReportPlaces()) {
        runCatching {
            logs.mkdirs()
            // The last ones from before the app was called Raven.
            listOf("nitrate.log", "nitrate-previous.log").forEach { File(logs, it).delete() }
            rotate(File(logs, APP_LOG), File(logs, APP_LOG_PREVIOUS))
            rotate(File(logs, MPV_LOG), File(logs, MPV_LOG_PREVIOUS))
            val file = FileOutputStream(File(logs, APP_LOG), true)
            // Flushed line by line: what was written before a native crash is on disk.
            System.setOut(PrintStream(Tee(System.out, file), true, Charsets.UTF_8))
            System.setErr(PrintStream(Tee(System.err, file), true, Charsets.UTF_8))
            folder = logs
            println("Raven $version on ${System.getProperty("os.name")} ${System.getProperty("os.version")} (${System.getProperty("os.arch")}), Java ${System.getProperty("java.version")}, started ${now()}")
        }
        installCrashHandler(dataDir, version)
        runCatching { gatherCrashReports(logs, dataDir, searchCrashes) }
    }

    /** Where mpv writes its own log this run, or null before [start]. */
    fun mpvLog(): String? = folder?.let { File(it, MPV_LOG).absolutePath }

    /** Errors nothing caught: written to the log and to `last-crash.txt`, then handled as before (the thread ends). */
    private fun installCrashHandler(dataDir: File, version: String) {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            uncaught(thread, error, dataDir, version)
            before?.uncaughtException(thread, error)
        }
    }

    /** Records an error nothing caught (also from Compose's window, which would otherwise close silently). */
    fun uncaught(thread: Thread, error: Throwable, dataDir: File, version: String) {
        runCatching {
            val text = buildString {
                appendLine("Raven $version, ${System.getProperty("os.name")} ${System.getProperty("os.version")}, Java ${System.getProperty("java.version")}")
                appendLine("At ${now()}, thread ${thread.name}")
                append(error.stackTraceToString())
            }
            System.err.println("Raven: an error nothing caught\n$text")
            File(dataDir, LAST_CRASH).writeText(text.take(MAX_CRASH_CHARS))
        }
    }

    /**
     * Copies the runtime's crash reports (`hs_err_pid*.log`) from [places] into [logs], the ones not
     * copied before and less than 30 days old; the newest one's opening (what crashed, and where)
     * becomes `last-crash.txt` when there isn't one already. The names copied.
     */
    internal fun gatherCrashReports(logs: File, dataDir: File, places: List<File>, nowMs: Long = System.currentTimeMillis()): List<String> {
        val fresh = places.asSequence().filter { it.isDirectory }.distinctBy { it.canonicalPath }
            .flatMap { dir -> dir.listFiles { f -> f.isFile && f.name.startsWith("hs_err_pid") && f.name.endsWith(".log") }.orEmpty().asSequence() }
            .filter { nowMs - it.lastModified() < 30L * 24 * 60 * 60 * 1000 }
            .filter { !File(logs, it.name).exists() }
            .sortedBy { it.lastModified() }
            .toList()
        fresh.forEach { it.copyTo(File(logs, it.name), overwrite = false) }
        val newest = fresh.lastOrNull() ?: return emptyList()
        val head = newest.useLines { lines -> lines.take(CRASH_HEAD_LINES).joinToString("\n") }
        val note = File(dataDir, LAST_CRASH)
        if (!note.exists()) {
            note.writeText(("Raven's player or the Java runtime crashed (${newest.name}, copied to ${logs.absolutePath})\n\n$head").take(MAX_CRASH_CHARS))
        }
        println("Raven: crash reports from earlier runs copied to the log folder: ${fresh.joinToString { it.name }}")
        return fresh.map { it.name }
    }

    /** Where the runtime may have put its crash reports: the folder the app started in, the install folder, the temporary folder. */
    fun crashReportPlaces(): List<File> = listOfNotNull(
        System.getProperty("user.dir")?.let(::File),
        // jpackage's launcher: <install>\Raven.exe; Compose's resources: <install>\app\resources.
        System.getProperty("jpackage.app-path")?.let { File(it).parentFile },
        System.getProperty("compose.application.resources.dir")?.let { File(it).parentFile?.parentFile },
        System.getProperty("java.io.tmpdir")?.let(::File),
    )

    /** The log as Settings → About offers it. */
    fun files(logs: File): AppLog = object : AppLog {
        override val folder: String get() = logs.absolutePath

        override fun text(): String = buildString {
            appendLine("Raven's log (${logs.absolutePath})")
            listOf(APP_LOG to 60_000, APP_LOG_PREVIOUS to 40_000, MPV_LOG to 30_000, MPV_LOG_PREVIOUS to 20_000).forEach { (name, max) ->
                val f = File(logs, name)
                if (f.isFile && f.length() > 0) {
                    appendLine()
                    appendLine("===== $name =====")
                    appendLine(tail(f, max))
                }
            }
            val crashes = logs.listFiles { f -> f.name.startsWith("hs_err_pid") }.orEmpty().sortedByDescending { it.lastModified() }
            if (crashes.isNotEmpty()) {
                appendLine()
                appendLine("===== Crash reports in the folder: ${crashes.joinToString { it.name }} =====")
                appendLine(crashes.first().useLines { it.take(CRASH_HEAD_LINES).joinToString("\n") })
            }
        }

        override fun openFolder(): Boolean = runCatching {
            logs.mkdirs()
            java.awt.Desktop.getDesktop().open(logs)
            true
        }.getOrDefault(false)
    }

    /**
     * The logs as a problem report's parts: this run's and the last run's (Nitrate's and the
     * player's), and the opening of the newest crash report the runtime wrote. Each keeps its end
     * when the report has to be trimmed, except the crash report, whose opening says what failed.
     */
    fun reportParts(logs: File): List<dev.nitrate.core.diagnostics.ReportPart> = buildList {
        listOf(APP_LOG to "Raven's log (this run)", APP_LOG_PREVIOUS to "Raven's log (the run before)", MPV_LOG to "The player's log (this run)", MPV_LOG_PREVIOUS to "The player's log (the run before)")
            .forEach { (name, heading) ->
                File(logs, name).takeIf { it.isFile && it.length() > 0 }?.let { add(dev.nitrate.core.diagnostics.ReportPart(heading, tail(it, 4_000_000))) }
            }
        logs.listFiles { f -> f.name.startsWith("hs_err_pid") }.orEmpty().maxByOrNull { it.lastModified() }?.let { f ->
            add(dev.nitrate.core.diagnostics.ReportPart("Java's crash report (${f.name})", f.useLines { crashSummary(it) }, keepEnd = false))
        }
    }

    /**
     * A crash report's useful opening: what failed, where (the problematic frame), on which thread
     * and the Java frames that led there, up to the registers (after them come memory dumps and
     * machine code no reader needs); at most [CRASH_SUMMARY_LINES] lines.
     */
    internal fun crashSummary(lines: Sequence<String>): String =
        lines.takeWhile { !it.startsWith("Registers:") }.take(CRASH_SUMMARY_LINES).joinToString("\n").trimEnd()

    /** The end of [file], at most [max] characters (the start of a long log matters less than how it ended). */
    internal fun tail(file: File, max: Int): String {
        val text = runCatching { file.readText() }.getOrDefault("")
        return if (text.length <= max) text else "…\n" + text.takeLast(max)
    }

    private fun rotate(current: File, previous: File) {
        if (!current.exists()) return
        previous.delete()
        current.renameTo(previous)
    }

    private fun now() = java.time.ZonedDateTime.now().withNano(0).toString()

    private const val LAST_CRASH = "last-crash.txt"
    private const val MAX_CRASH_CHARS = 20_000
    private const val CRASH_HEAD_LINES = 60
    private const val CRASH_SUMMARY_LINES = 150

    /** Writes to both: where output went before (a console, if any) and the log file. */
    private class Tee(private val first: OutputStream, private val second: OutputStream) : OutputStream() {
        override fun write(b: Int) {
            runCatching { first.write(b) }
            runCatching { second.write(b) }
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            runCatching { first.write(b, off, len) }
            runCatching { second.write(b, off, len) }
        }

        override fun flush() {
            runCatching { first.flush() }
            runCatching { second.flush() }
        }
    }
}
