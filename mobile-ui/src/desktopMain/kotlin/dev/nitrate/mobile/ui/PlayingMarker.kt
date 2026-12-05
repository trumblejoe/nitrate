package dev.nitrate.mobile.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.unit.dp
import dev.nitrate.android.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.Properties

/**
 * Whether the app's last run ended while something was playing: a small file written as playback
 * starts and removed when the player closes cleanly. If it's still there at the next start, the
 * run died mid-play (a crash in the player's native parts, or an error nothing caught), and
 * [LastRunOffer] offers to switch off the parts most likely to blame, saying what each was.
 */
object PlayingMarker {
    /** The log folder, set by `:desktop` at start; null (tests, nothing set) keeps no marker. */
    @Volatile var folder: File? = null

    private const val FILE = "playing.properties"

    /** What was on while it played: the parts the offer can switch off. */
    data class Note(
        val title: String,
        val output: VideoOutput,
        val mediaOverlay: Boolean,
        val refreshSwitched: Boolean = false,
        val at: String = "",
        /** The file as it played ([dev.nitrate.core.diagnostics.PlayedFile]), once known. */
        val format: String = "",
    ) {
        /** When playback started, if [at] reads. */
        fun atMs(): Long? = runCatching { java.time.LocalDateTime.parse(at).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()

        /** This note as a problem report's part. */
        fun reportPart() = dev.nitrate.core.diagnostics.ReportPart(
            "Closed while playing",
            buildString {
                appendLine("Playing: ${title.ifBlank { "(not known yet)" }}")
                if (format.isNotBlank()) appendLine("File: $format")
                appendLine("Video: " + if (output == VideoOutput.WINDOW) "mpv's own window (HDR out)" else "drawn by Nitrate")
                appendLine("Windows' media overlay: " + if (mediaOverlay) "on" else "off")
                if (refreshSwitched) appendLine("The display's refresh rate was switched for it")
                if (at.isNotBlank()) appendLine("Started: ${at.replace('T', ' ')}")
            }.trim(),
            keepEnd = false,
        )

        /** What switching to the safer way would change, in words, in order; empty when it's already that way. */
        fun risky(): List<String> = buildList {
            if (mediaOverlay) add("Windows' media overlay: off (the keyboard's media keys stop reaching the player)")
            if (output == VideoOutput.WINDOW) add("Video drawn by Nitrate instead of in a window of its own (no HDR out)")
            if (refreshSwitched) add("Refresh-rate switching: only when seamless (Windows' display stays as it is)")
        }
    }

    /** The last run's note when it died while playing, until the offer's answered (read once at start, [takeLast]). */
    val lastRun = MutableStateFlow<Note?>(null)

    private fun file(): File? = folder?.let { File(it, FILE) }

    /** At start, before anything plays: the last run's note (if it died playing) into [lastRun], and the file gone. */
    fun takeLast(): Note? {
        val f = file()?.takeIf { it.exists() } ?: return null
        val note = runCatching {
            val p = Properties().apply { f.inputStream().use { load(it) } }
            Note(
                title = p.getProperty("title").orEmpty(),
                output = VideoOutput.entries.firstOrNull { it.name == p.getProperty("output") } ?: VideoOutput.SOFTWARE,
                mediaOverlay = p.getProperty("mediaOverlay") == "true",
                refreshSwitched = p.getProperty("refreshSwitched") == "true",
                at = p.getProperty("at").orEmpty(),
                format = p.getProperty("format").orEmpty(),
            )
        }.getOrNull()
        f.delete()
        lastRun.value = note
        return note
    }

    /** Playback is starting with [note]'s parts on. */
    fun started(note: Note) = write(note)

    /** How the file plays, once it's known (in the report). */
    fun described(format: String) = change("format", format)

    /** The display was switched for this film (refresh-rate matching). */
    fun refreshSwitched() = change("refreshSwitched", "true")

    /** What's playing, once it's known (shown in the offer). */
    fun titled(title: String) = change("title", title)

    private fun change(key: String, value: String) {
        val f = file()?.takeIf { it.exists() } ?: return
        runCatching {
            val p = Properties().apply { f.inputStream().use { load(it) } }
            p.setProperty(key, value)
            f.outputStream().use { p.store(it, null) }
        }
    }

    /** The player closed cleanly. */
    fun stopped() {
        file()?.delete()
    }

    private fun write(note: Note) {
        val f = file() ?: return
        runCatching {
            f.parentFile?.mkdirs()
            Properties().apply {
                setProperty("title", note.title)
                setProperty("output", note.output.name)
                setProperty("mediaOverlay", note.mediaOverlay.toString())
                setProperty("refreshSwitched", note.refreshSwitched.toString())
                setProperty("at", note.at.ifEmpty { java.time.LocalDateTime.now().withNano(0).toString() })
            }.let { p -> f.outputStream().use { p.store(it, "Nitrate: playing (removed when the player closes cleanly)") } }
        }
    }

    /** Switches off what [note] names: the media overlay, mpv's own window, display switching. What was switched, in words. */
    suspend fun playSafely(note: Note, settings: DesktopPlayerSettings, container: AppContainer?): List<String> {
        val switched = note.risky()
        settings.update { it.copy(mediaOverlay = false, output = VideoOutput.SOFTWARE) }
        if (note.refreshSwitched) container?.playbackSettings?.update { it.copy(frameRateMatch = dev.nitrate.core.playback.FrameRateMatch.SEAMLESS) }
        return switched
    }
}

/**
 * Shown once at start when the last run died while playing ([PlayingMarker.lastRun]): what was
 * playing, the parts that would be switched off to play the safer way, and the log folder (the
 * crash report for a bug report is there). Nothing changes unless the user says so.
 */
@Composable
fun LastRunOffer(container: AppContainer, settings: DesktopPlayerSettings) {
    val note by PlayingMarker.lastRun.collectAsState()
    val n = note ?: return
    val scope = rememberCoroutineScope()
    val log = container.platform.appLog()
    val risky = n.risky()
    fun close() { PlayingMarker.lastRun.value = null }
    var reporting by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    // What was playing and how, the logs, this PC and Windows' records, to the user's own server.
    if (reporting) {
        SendReportDialog(container, crash = true, crashAtMs = n.atMs(), crashedAt = n.at.replace('T', ' ').ifBlank { null }, extra = listOf(n.reportPart()), onDismiss = { reporting = false })
        return
    }
    NitrateDialog(
        onDismissRequest = ::close,
        title = { Text("Nitrate closed while playing") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (n.title.isNotBlank()) "Last time it closed while ${n.title} was playing." else "Last time it closed while something was playing.")
                if (risky.isEmpty()) Text("It already plays the safer way. What happened is in the log folder.")
                else {
                    Text("Play the safer way from now on? This switches:")
                    risky.forEach { Text("· $it") }
                    Text("Each can be switched back in the player's More → This PC.")
                }
                if (log != null) Text("The crash report is in ${log.folder}")
            }
        },
        confirmButton = {
            if (risky.isNotEmpty()) TextButton(onClick = {
                scope.launch {
                    val switched = PlayingMarker.playSafely(n, settings, container)
                    dev.nitrate.mobile.platform.DesktopToasts.show("Switched: " + switched.joinToString("; ") { it.substringBefore(" (") })
                    close()
                }
            }) { Text("Play the safer way") }
            else TextButton(onClick = ::close) { Text("OK") }
        },
        dismissButton = {
            androidx.compose.foundation.layout.Row {
                TextButton(onClick = { reporting = true }) { Text("Send report") }
                if (log != null) TextButton(onClick = { log.openFolder() }) { Text("Open log folder") }
                if (risky.isNotEmpty()) TextButton(onClick = ::close) { Text("Keep as it is") }
            }
        },
    )
}
