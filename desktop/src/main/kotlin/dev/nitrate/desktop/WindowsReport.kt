package dev.nitrate.desktop

import dev.nitrate.core.diagnostics.ReportPart
import java.io.File
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * What a problem report says about the PC itself, read by the app so nobody has to look it up:
 * the graphics card and its driver, Windows' version, the processor, memory, displays and sound
 * devices ([details]), and Windows' own records of Nitrate closing ([crashRecords]: the event log's
 * "Application Error" entries, which name the part that failed even when Java wrote no crash
 * report, and Windows Error Reporting's saved reports). Read only when a report is made.
 */
object WindowsReport {
    private val isWindows = System.getProperty("os.name").orEmpty().startsWith("Windows")

    /** The parts this PC adds to a report. */
    fun parts(): List<ReportPart> = buildList {
        add(ReportPart("This PC", details(), keepEnd = false))
        crashRecords().takeIf { it.isNotBlank() }?.let { add(ReportPart("Windows' records of Raven closing", it, keepEnd = false)) }
    }

    /** The PC's hardware and system, one line each. */
    fun details(): String = buildString {
        appendLine("System: ${System.getProperty("os.name")} ${System.getProperty("os.version")} (${System.getProperty("os.arch")}), Java ${System.getProperty("java.version")}")
        appendLine("Processors: ${Runtime.getRuntime().availableProcessors()}, Java memory ${Runtime.getRuntime().maxMemory() / (1024 * 1024)} MB")
        runCatching {
            java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.forEachIndexed { i, d ->
                val m = d.displayMode
                val scale = d.defaultConfiguration.defaultTransform.scaleX
                appendLine("Screen ${i + 1}: ${m.width}×${m.height}, ${m.refreshRate} Hz, scaled ${(scale * 100).toInt()}%")
            }
        }
        if (isWindows) powerShell(DETAILS_SCRIPT)?.let { append(it.trim()) }
    }.trim()

    /** Windows' event log entries and saved error reports about Nitrate (or the Java it runs in) from the last two weeks. */
    fun crashRecords(): String = if (!isWindows) "" else buildString {
        powerShell(EVENTS_SCRIPT)?.trim()?.takeIf { it.isNotEmpty() }?.let { appendLine(it) }
        val local = System.getenv("LOCALAPPDATA")?.let(::File)
        werReports(local).forEach { appendLine("---- Windows Error Reporting: ${it.first}"); appendLine(it.second) }
    }.trim()

    /** Windows Error Reporting's saved reports about Nitrate or Java (newest first, at most 5): folder name and the report's main lines. */
    internal fun werReports(localAppData: File?, nowMs: Long = System.currentTimeMillis()): List<Pair<String, String>> {
        val root = localAppData?.let { File(it, "Microsoft/Windows/WER") } ?: return emptyList()
        return listOf("ReportArchive", "ReportQueue").flatMap { File(root, it).listFiles().orEmpty().toList() }
            .filter { d -> d.isDirectory && Regex("(?i)^(AppCrash|AppHang|BEX64|BEX)_(raven|nitrate|java)").containsMatchIn(d.name) }
            .filter { nowMs - it.lastModified() < 14L * 24 * 60 * 60 * 1000 }
            .sortedByDescending { it.lastModified() }
            .take(5)
            .mapNotNull { d -> File(d, "Report.wer").takeIf { it.isFile }?.let { d.name to werSummary(readWer(it.readBytes())) } }
    }

    /** A Report.wer file's text: Windows writes them as UTF-16 with a byte-order mark, older ones as plain text. */
    internal fun readWer(bytes: ByteArray): String = when {
        bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        else -> String(bytes, Charsets.UTF_8)
    }

    /**
     * The lines of a Report.wer that say what failed: the event type, its signature (application,
     * fault module and its version, exception code, offset) as "name: value", when it happened.
     */
    internal fun werSummary(text: String): String {
        val values = text.lineSequence().mapNotNull { line -> line.indexOf('=').takeIf { it > 0 }?.let { line.substring(0, it).trim() to line.substring(it + 1).trim() } }.toMap()
        return buildList {
            values["EventType"]?.let { add("Event: $it") }
            values["EventTime"]?.toLongOrNull()?.let { add("When: ${fileTime(it)}") }
            (0..12).forEach { i ->
                val name = values["Sig[$i].Name"] ?: return@forEach
                values["Sig[$i].Value"]?.let { add("$name: $it") }
            }
            values["AppPath"]?.let { add("Program: $it") }
        }.joinToString("\n")
    }

    /** A Windows FILETIME (100 ns since 1601) as local time. */
    private fun fileTime(ticks: Long): String = runCatching {
        val ms = ticks / 10_000 - 11_644_473_600_000L
        java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().withNano(0).toString().replace('T', ' ')
    }.getOrDefault(ticks.toString())

    /** Runs [script] in Windows PowerShell (at most 15 seconds): what it printed, or null when it couldn't run. */
    private fun powerShell(script: String): String? = runCatching {
        val encoded = Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
        val process = ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-EncodedCommand", encoded)
            .redirectErrorStream(true).start()
        process.outputStream.close()
        val out = StringBuilder()
        val reader = Thread { runCatching { process.inputStream.bufferedReader().forEachLine { out.appendLine(it) } } }.apply { isDaemon = true; start() }
        if (!process.waitFor(15, TimeUnit.SECONDS)) process.destroyForcibly()
        reader.join(1_000)
        synchronized(out) { withoutClixml(out.toString()) }
    }.getOrNull()

    /**
     * PowerShell's own progress records ("#< CLIXML" then `<Objs …>`, "Preparing modules for first
     * use") that it writes to the output when it isn't a console: taken out, leaving what the script said.
     */
    internal fun withoutClixml(text: String): String =
        text.replace("#< CLIXML", "").replace(Regex("""<Objs Version=.*?</Objs>""", RegexOption.DOT_MATCHES_ALL), "")
            .lines().filter { it.isNotBlank() }.joinToString("\n")

    // No computer or user names: the graphics card, driver, Windows build, displays and sound devices only.
    private val DETAILS_SCRIPT = """
        ${'$'}ErrorActionPreference = 'SilentlyContinue'
        ${'$'}ProgressPreference = 'SilentlyContinue'
        ${'$'}os = Get-CimInstance Win32_OperatingSystem
        "Windows: ${'$'}(${'$'}os.Caption) ${'$'}(${'$'}os.Version), ${'$'}(${'$'}os.OSArchitecture)"
        ${'$'}nt = Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion'
        "Windows release: ${'$'}(${'$'}nt.DisplayVersion), build ${'$'}(${'$'}nt.CurrentBuild).${'$'}(${'$'}nt.UBR)"
        Get-CimInstance Win32_VideoController | ForEach-Object {
          ${'$'}date = if (${'$'}_.DriverDate) { ${'$'}_.DriverDate.ToString('yyyy-MM-dd') } else { '?' }
          "Graphics: ${'$'}(${'$'}_.Name), driver ${'$'}(${'$'}_.DriverVersion) of ${'$'}date, ${'$'}(${'$'}_.VideoModeDescription), ${'$'}(${'$'}_.CurrentRefreshRate) Hz"
        }
        Get-CimInstance Win32_Processor | ForEach-Object { "Processor: ${'$'}(${'$'}_.Name.Trim()), ${'$'}(${'$'}_.NumberOfCores) cores" }
        ${'$'}cs = Get-CimInstance Win32_ComputerSystem
        "Memory: ${'$'}([math]::Round(${'$'}cs.TotalPhysicalMemory / 1GB, 1)) GB · ${'$'}(${'$'}cs.Manufacturer) ${'$'}(${'$'}cs.Model)"
        Get-CimInstance -Namespace root\wmi WmiMonitorID | ForEach-Object {
          ${'$'}make = (${'$'}_.ManufacturerName | Where-Object { ${'$'}_ } | ForEach-Object { [char]${'$'}_ }) -join ''
          ${'$'}name = (${'$'}_.UserFriendlyName | Where-Object { ${'$'}_ } | ForEach-Object { [char]${'$'}_ }) -join ''
          "Display: ${'$'}make ${'$'}name"
        }
        Get-CimInstance Win32_SoundDevice | ForEach-Object { "Sound device: ${'$'}(${'$'}_.Name)" }
    """.trimIndent()

    // Application Error (1000), Windows Error Reporting (1001), hangs (1002) about Nitrate or Java, newest first.
    private val EVENTS_SCRIPT = """
        ${'$'}ErrorActionPreference = 'SilentlyContinue'
        ${'$'}ProgressPreference = 'SilentlyContinue'
        Get-WinEvent -FilterHashtable @{ LogName = 'Application'; Id = 1000, 1001, 1002; StartTime = (Get-Date).AddDays(-14) } -MaxEvents 500 |
          Where-Object { ${'$'}_.Message -match '(?i)raven|nitrate|java' } | Select-Object -First 6 | ForEach-Object {
            "---- Event log: ${'$'}(${'$'}_.TimeCreated.ToString('yyyy-MM-dd HH:mm:ss')) ${'$'}(${'$'}_.ProviderName) (event ${'$'}(${'$'}_.Id))"
            ${'$'}_.Message
          }
    """.trimIndent()
}
