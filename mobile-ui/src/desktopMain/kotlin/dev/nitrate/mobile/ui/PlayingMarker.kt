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
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.playing_marker_crash_report_in
import dev.nitrate.mobile.ui.res.playing_marker_last_time
import dev.nitrate.mobile.ui.res.playing_marker_last_time_title
import dev.nitrate.mobile.ui.res.playing_marker_not_now
import dev.nitrate.mobile.ui.res.playing_marker_nothing_changed
import dev.nitrate.mobile.ui.res.playing_marker_open_log_folder
import dev.nitrate.mobile.ui.res.playing_marker_send_report
import dev.nitrate.mobile.ui.res.playing_marker_title
import org.jetbrains.compose.resources.stringResource

/**
 * Whether the app's last run ended while something was playing: a small file written as playback
 * starts and removed when the player closes cleanly. If it's still there at the next start, the
 * run died mid-play (a crash in the player's native parts, or an error nothing caught), and
 * [LastRunNotice] says so and offers a report: what played and how goes into it. Nothing is switched.
 */
object PlayingMarker {
    /** The log folder, set by `:desktop` at start; null (tests, nothing set) keeps no marker. */
    @Volatile var folder: File? = null

    private const val FILE = "playing.properties"

    /** What was on while it played. */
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
}

/**
 * Shown once at start when the last run died while playing ([PlayingMarker.lastRun]): what was
 * playing, and a report to send (what played and how, the logs, this PC and Windows' records, to
 * the user's own server) or the log folder to open. Nothing is changed: the next play is the same,
 * so the crash can be seen again and fixed rather than worked around.
 */
@Composable
fun LastRunNotice(container: AppContainer) {
    val note by PlayingMarker.lastRun.collectAsState()
    val n = note ?: return
    val log = container.platform.appLog()
    fun close() { PlayingMarker.lastRun.value = null }
    var reporting by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    if (reporting) {
        SendReportDialog(container, crash = true, crashAtMs = n.atMs(), crashedAt = n.at.replace('T', ' ').ifBlank { null }, extra = listOf(n.reportPart()), onDismiss = { reporting = false; close() })
        return
    }
    NitrateDialog(
        onDismissRequest = ::close,
        title = { Text(stringResource(Res.string.playing_marker_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (n.title.isNotBlank()) stringResource(Res.string.playing_marker_last_time_title, n.title) else stringResource(Res.string.playing_marker_last_time))
                Text(stringResource(Res.string.playing_marker_nothing_changed))
                if (log != null) Text(stringResource(Res.string.playing_marker_crash_report_in, log.folder))
            }
        },
        confirmButton = { TextButton(onClick = { reporting = true }) { Text(stringResource(Res.string.playing_marker_send_report)) } },
        dismissButton = {
            androidx.compose.foundation.layout.Row {
                if (log != null) TextButton(onClick = { log.openFolder() }) { Text(stringResource(Res.string.playing_marker_open_log_folder)) }
                TextButton(onClick = ::close) { Text(stringResource(Res.string.playing_marker_not_now)) }
            }
        },
    )
}
