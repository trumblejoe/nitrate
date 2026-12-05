package dev.nitrate.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import dev.nitrate.android.AppContainer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

/**
 * Safe mode, for an app that keeps dying as it starts: each start counts itself in a small file
 * and a start that lasts [SETTLED_MS] clears it ([settled]). When the two starts before this one
 * both died before that, this start is a safe one ([begin] says so): the window is drawn without
 * the graphics card (Compose's software renderer), and the player draws its own video, decodes on
 * the processor and leaves Windows' media overlay off — for this run only, unless the person keeps
 * them ([SafeModeNotice]).
 */
object StartGuard {
    /** The log folder, set by `:desktop` at start; null (tests) keeps no count. */
    @Volatile var folder: File? = null

    /** How long a start has to last to count as a good one. */
    const val SETTLED_MS = 20_000L

    /** Starts in a row that died before settling which make the next one safe. */
    const val FAILED_STARTS = 2

    private const val FILE = "starting.txt"

    /** Whether this run is in safe mode (set by [begin]). */
    val safe = MutableStateFlow(false)

    private fun file(): File? = folder?.let { File(it, FILE) }

    /** At start: counts this start, and says whether it's a safe one (the starts before it died). */
    fun begin(): Boolean {
        val f = file() ?: return false
        val failed = runCatching { f.readText().trim().toInt() }.getOrDefault(0)
        runCatching { f.parentFile?.mkdirs(); f.writeText((failed + 1).toString()) }
        safe.value = failed >= FAILED_STARTS
        return safe.value
    }

    /** This start lasted: the count starts again. */
    fun settled() { file()?.delete() }

    /** The player settings for a safe run: Nitrate draws the video, the processor decodes, no media overlay. */
    fun safeValues(v: DesktopPlayerSettings.Values) = v.copy(output = VideoOutput.SOFTWARE, hardwareDecoding = false, mediaOverlay = false)

    /** What a safe run changes, in words. */
    val CHANGES = listOf(
        "The window drawn without the graphics card",
        "Video drawn by Nitrate (no HDR out)",
        "Video decoded by the processor",
        "Windows' media overlay off",
    )
}

/**
 * Said once in a safe start: why, what's different this time, and a report to send (the crash
 * reports from the failed starts are in it). "Keep for the player" saves the player's safe settings;
 * otherwise the next start is a normal one.
 */
@Composable
fun SafeModeNotice(container: AppContainer, settings: DesktopPlayerSettings) {
    val safe by StartGuard.safe.collectAsState()
    var shown by remember { mutableStateOf(true) }
    var reporting by remember { mutableStateOf(false) }
    // A start that lasts counts as a good one, safe or not.
    LaunchedEffect(Unit) { delay(StartGuard.SETTLED_MS); StartGuard.settled() }
    if (!safe) return
    if (reporting) {
        SendReportDialog(
            container, crash = true, onDismiss = { reporting = false },
            extra = listOf(dev.nitrate.core.diagnostics.ReportPart("Safe mode", "Nitrate closed ${StartGuard.FAILED_STARTS} times in a row while starting.\nThis start: " + StartGuard.CHANGES.joinToString("; "), keepEnd = false)),
        )
        return
    }
    if (!shown) return
    NitrateDialog(
        onDismissRequest = { shown = false },
        title = { Text("Nitrate started in safe mode") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("It closed ${StartGuard.FAILED_STARTS} times in a row while starting. This time:")
                StartGuard.CHANGES.forEach { Text("· $it") }
                Text("Next time it starts normally, unless you keep these for the player.")
            }
        },
        confirmButton = { TextButton(onClick = { reporting = true }) { Text("Send report") } },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    settings.update(StartGuard::safeValues)
                    shown = false
                }) { Text("Keep for the player") }
                TextButton(onClick = { shown = false }) { Text("OK") }
            }
        },
    )
}

/**
 * The last run died in Skia's drawing (the Java runtime's crash report names skiko as the
 * problematic frame: the graphics driver failing under Compose, often as a popup opens). Then this
 * run draws with the processor only (`main()`, for this run, as safe mode does) and
 * [DrawingCrashNotice] offers to keep that, or try OpenGL, from the next start.
 */
object DrawingCrash {
    /** The crash report naming skiko, set by `:desktop` at start; null when the last run didn't die drawing. */
    @Volatile var report: String? = null

    /** Whether a crash report's text says it died in Skia's drawing ("# Problematic frame:" then "# C  [skiko-…]"). */
    fun inDrawing(head: String): Boolean {
        val lines = head.lines()
        val i = lines.indexOfFirst { it.contains("Problematic frame") }
        return i >= 0 && lines.drop(i).take(3).any { Regex("(?i)skiko").containsMatchIn(it) }
    }
}

/** Said once after a run that died drawing: this run uses the processor; keep that, try OpenGL, or go back. */
@Composable
fun DrawingCrashNotice(container: AppContainer, settings: DesktopPlayerSettings) {
    val report = DrawingCrash.report ?: return
    var shown by remember { mutableStateOf(true) }
    var reporting by remember { mutableStateOf(false) }
    if (reporting) {
        SendReportDialog(
            container, crash = true, onDismiss = { reporting = false },
            extra = listOf(dev.nitrate.core.diagnostics.ReportPart("Drawing", "Nitrate closed in Skia's drawing ($report): this run draws with the processor only.", keepEnd = false)),
        )
        return
    }
    if (!shown) return
    NitrateDialog(
        onDismissRequest = { shown = false },
        title = { Text("Nitrate closed while drawing its window") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("This PC's graphics card failed under Nitrate's drawing. This time the window is drawn by the processor only.")
                Text("Keep it that way, or try the graphics card through OpenGL, from the next start. Each can be changed in the player's More → This PC.")
            }
        },
        confirmButton = {
            TextButton(onClick = { settings.update { it.copy(windowDrawing = WindowDrawing.PROCESSOR) }; shown = false }) { Text("Keep processor only") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { settings.update { it.copy(windowDrawing = WindowDrawing.OPENGL) }; shown = false }) { Text("Try OpenGL") }
                TextButton(onClick = { reporting = true }) { Text("Send report") }
                TextButton(onClick = { shown = false }) { Text("Not now") }
            }
        },
    )
}
