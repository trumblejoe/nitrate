package dev.nitrate.desktop

import dev.nitrate.android.writing.Speech
import dev.nitrate.android.writing.Voice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The computer's own text-to-speech for table reads: Windows' voices (through PowerShell's
 * System.Speech), macOS's `say`, and eSpeak NG on Linux where it's installed. Each line is one
 * short run of the tool; stopping ends it.
 */
class DesktopSpeech(private val os: String = System.getProperty("os.name").orEmpty().lowercase()) : Speech {
    @Volatile private var running: Process? = null

    private val windows get() = os.contains("win")
    private val mac get() = os.contains("mac")

    // English on purpose: the PowerShell scripts below are code run by the tool, not words on screen.
    private val psVoices = "Add-Type -AssemblyName System.Speech; (New-Object System.Speech.Synthesis.SpeechSynthesizer).GetInstalledVoices() | " +
        "Where-Object { \$_.Enabled } | ForEach-Object { \$_.VoiceInfo.Name + '|' + \$_.VoiceInfo.Culture.Name }"
    private val psSay = "[Console]::InputEncoding = [Text.Encoding]::UTF8; Add-Type -AssemblyName System.Speech; " +
        "\$s = New-Object System.Speech.Synthesis.SpeechSynthesizer; if (\$env:NITRATE_VOICE) { \$s.SelectVoice(\$env:NITRATE_VOICE) }; " +
        "\$s.Rate = [int]\$env:NITRATE_RATE; \$s.Speak([Console]::In.ReadToEnd())"

    private fun output(vararg command: String): List<String> = runCatching {
        val p = ProcessBuilder(*command).redirectErrorStream(true).start()
        p.outputStream.close()
        val lines = p.inputStream.bufferedReader().readLines()
        p.waitFor()
        lines
    }.getOrDefault(emptyList())

    private val espeak: String? by lazy { listOf("espeak-ng", "espeak").firstOrNull { output(it, "--version").isNotEmpty() } }

    override suspend fun voices(): List<Voice> = withContext(Dispatchers.IO) {
        val language = Locale.getDefault().language
        val all = when {
            windows -> output("powershell", "-NoProfile", "-NonInteractive", "-Command", psVoices).mapNotNull { l ->
                l.split('|').takeIf { it.size == 2 }?.let { (name, culture) -> Voice(name, name, culture) }
            }
            mac -> output("say", "-v", "?").mapNotNull { l ->
                Regex("""^(.+?)\s{2,}([A-Za-z]{2,3}[_-][A-Za-z0-9]+)\s""").find(l)?.let { m -> Voice(m.groupValues[1].trim(), m.groupValues[1].trim(), m.groupValues[2].replace('_', '-')) }
            }
            else -> espeak?.let { tool ->
                output(tool, "--voices").drop(1).mapNotNull { l ->
                    val parts = l.trim().split(Regex("\\s+"))
                    if (parts.size >= 5) Voice(parts[4], parts[3].replace('_', ' '), parts[1]) else null
                }
            }.orEmpty()
        }
        all.sortedWith(compareBy({ !it.language.startsWith(language) }, { it.language }, { it.name }))
    }

    override suspend fun say(text: String, voice: String?, rate: Float): Boolean {
        val command = when {
            windows -> listOf("powershell", "-NoProfile", "-NonInteractive", "-Command", psSay)
            mac -> listOfNotNull("say", "-r", (175 * rate).roundToInt().toString()) + (voice?.let { listOf("-v", it) } ?: emptyList()) + listOf("-f", "-")
            else -> listOf(espeak ?: return false, "-s", (165 * rate).roundToInt().toString()) + (voice?.let { listOf("-v", it) } ?: emptyList()) + listOf("--stdin")
        }
        val process = runCatching {
            ProcessBuilder(command).redirectErrorStream(true).apply {
                if (windows) {
                    environment()["NITRATE_VOICE"] = voice.orEmpty()
                    environment()["NITRATE_RATE"] = ((rate - 1f) * 8).roundToInt().coerceIn(-10, 10).toString()
                }
            }.start()
        }.getOrNull() ?: return false
        running = process
        return try {
            runInterruptible(Dispatchers.IO) {
                process.outputStream.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                process.inputStream.readAllBytes()
                process.waitFor() == 0
            }
        } finally {
            process.destroy()
            if (running === process) running = null
        }
    }

    override fun stop() {
        running?.destroy()
    }
}
