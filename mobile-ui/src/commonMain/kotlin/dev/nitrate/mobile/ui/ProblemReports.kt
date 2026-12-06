package dev.nitrate.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.android.AppContainer
import dev.nitrate.android.SentReport
import dev.nitrate.core.diagnostics.FiledReport
import dev.nitrate.core.diagnostics.ProblemReport
import dev.nitrate.core.diagnostics.ProblemReportSummary
import dev.nitrate.core.diagnostics.ReportPart
import kotlinx.coroutines.launch

/**
 * Send a problem report: one button for everyone. Opening it gathers the report on this device
 * (nothing leaves it yet); the person may say what happened, and "See what's sent" shows every line
 * first. Send puts it on their own server (the admins' Reports list, or Jellyfin's logs) and gives
 * a short number to quote. [crash]: offered because the app closed on its own ([extra]: what the
 * caller knows about it, [crashAtMs]/[crashedAt]: when).
 */
@Composable
fun SendReportDialog(
    container: AppContainer,
    onDismiss: () -> Unit,
    crash: Boolean = false,
    crashAtMs: Long? = null,
    crashedAt: String? = null,
    extra: List<ReportPart> = emptyList(),
) {
    var report by remember { mutableStateOf<ProblemReport?>(null) }
    var note by remember { mutableStateOf("") }
    var showing by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf<Result<SentReport>?>(null) }
    val scope = rememberCoroutineScope()
    val platform = dev.nitrate.mobile.platform.rememberPlatformActions()
    LaunchedEffect(Unit) { report = container.problemReport(note = "", crash = crash, crashAtMs = crashAtMs, crashedAt = crashedAt, extra = extra) }
    // Rendered when it's asked for (with the words written so far), not again on every keystroke.
    val shown = remember(report, showing) { report?.takeIf { showing }?.let { container.problemReportText(it.copy(note = note)) } }
    val done = sent
    // One dialog from start to finish: on the desktop each dialog is a window of its own, so the
    // result is shown in this one rather than closing it and opening another.
    NitrateDialog(
        onDismissRequest = { if (!sending) onDismiss() },
        title = {
            Text(
                when {
                    done == null -> "Send a report to your server"
                    done.isSuccess -> "Sent · report ${done.getOrNull()?.number}"
                    else -> "Not sent"
                },
            )
        },
        text = {
            if (done != null) {
                Text(done.fold({ "It is in ${it.where}. Tell your server's admin the number." }, { e -> e.message ?: "The server did not accept it." }))
            } else Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Logs and this device's details, for your server's admin. Sign-ins and passwords are removed.")
                OutlinedTextField(
                    note, { note = it },
                    label = { Text("What happened? (optional)") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                )
                when {
                    report == null -> Text("Gathering…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    shown != null -> ReportLines(shown, Modifier.heightIn(max = 320.dp))
                    else -> Text(
                        "See what is sent",
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable(onClickLabel = "Show the report") { showing = true }.padding(vertical = 6.dp),
                    )
                }
            }
        },
        confirmButton = {
            if (done != null) TextButton(onClick = onDismiss) { Text("OK") }
            else TextButton(
                enabled = report != null && !sending,
                onClick = {
                    val r = report ?: return@TextButton
                    sending = true
                    scope.launch {
                        sent = container.sendProblemReport(r.copy(note = note))
                        sending = false
                    }
                },
            ) { Text(if (sending) "Sending…" else "Send") }
        },
        dismissButton = {
            Row {
                when {
                    done != null -> if (done.isFailure) TextButton(onClick = { sent = null }) { Text("Try again") }
                    else -> {
                        report?.takeIf { showing }?.let { r -> TextButton(onClick = { platform.copy(container.problemReportText(r.copy(note = note)), "Nitrate report") }) { Text("Copy") } }
                        TextButton(enabled = !sending, onClick = onDismiss) { Text("Cancel") }
                    }
                }
            }
        },
    )
}

/**
 * A report's text to read on screen: a list of its lines, so only the lines in view are laid out
 * and drawn (one Text holding a whole report, hundreds of thousands of characters, crashed the
 * desktop's drawing), each line cut at [LINE_CHARS].
 */
@Composable
internal fun ReportLines(text: String, modifier: Modifier = Modifier) {
    val lines = remember(text) { text.lines().map { if (it.length > LINE_CHARS) it.take(LINE_CHARS) + "…" else it } }
    LazyColumn(modifier.fillMaxWidth()) {
        items(lines.size) { i -> Text(lines[i], style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
    }
}

private const val LINE_CHARS = 2_000

/** Settings → About: "Send a report to your server", for any problem (a crash offers it by itself). */
@Composable
internal fun SendReportRow(container: AppContainer) {
    var open by remember { mutableStateOf(false) }
    ListItem(
        modifier = Modifier.clickable { open = true },
        headlineContent = { Text("Send a report to your server") },
        supportingContent = { Text("Logs and this device's details, for your server's admin") },
    )
    if (open) SendReportDialog(container, onDismiss = { open = false })
}

/** The words for a kept report in the admins' list: who, which device, when, crash or not. */
internal fun reportLine(r: ProblemReportSummary): String =
    listOf(r.userName, r.deviceName, if (r.crash) "closed on its own" else "sent from Settings").filter { it.isNotBlank() }.joinToString(" · ")

/**
 * Reports (admins, Companion feature `reports`): every problem report the household sent, newest
 * first, unread ones marked. Opening one shows what the device sent and the server's own log lines
 * from those minutes, to copy or forget.
 */
@Composable
fun ReportsScreen(container: AppContainer) {
    var reports by remember { mutableStateOf<Result<List<ProblemReportSummary>>?>(null) }
    var open by remember { mutableStateOf<FiledReport?>(null) }
    var reload by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val platform = dev.nitrate.mobile.platform.rememberPlatformActions()
    LaunchedEffect(reload) { reports = runCatching { container.server.problemReports() } }
    val list = reports
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Reports", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                when {
                    list == null -> Text("Loading…", style = MaterialTheme.typography.bodySmall)
                    list.isFailure -> Text("Could not read them: ${list.exceptionOrNull()?.message}. They require the Nitrate Companion plugin on the server.", color = MaterialTheme.colorScheme.error)
                    list.getOrThrow().isEmpty() -> Text("No reports. A device's Settings → Send a report to your server puts one here.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        items(list?.getOrNull().orEmpty(), key = { it.number }) { r ->
            ListItem(
                modifier = Modifier.clickable(onClickLabel = "Open report ${r.number}") {
                    scope.launch { runCatching { container.server.problemReport(r.number) }.onSuccess { open = it; reload++ } }
                },
                overlineContent = { Text(dev.nitrate.mobile.platform.formatDateTime(r.at)) },
                headlineContent = { Text("Report ${r.number}" + if (!r.read) " · New" else "") },
                supportingContent = { Text(listOf(reportLine(r), r.note).filter { it.isNotBlank() }.joinToString("\n")) },
            )
        }
    }
    open?.let { r ->
        val whole = remember(r) { r.text + if (r.serverLines.isNotBlank()) "\n\n===== The server's log from those minutes =====\n" + r.serverLines else "" }
        NitrateDialog(
            onDismissRequest = { open = null },
            title = { Text("Report ${r.summary.number}") },
            text = {
                ReportLines(whole, Modifier.heightIn(max = 480.dp))
            },
            confirmButton = { TextButton(onClick = { platform.copy(whole, "Nitrate report ${r.summary.number}") }) { Text("Copy") } },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        scope.launch { runCatching { container.server.forgetProblemReport(r.summary.number) }; open = null; reload++ }
                    }) { Text("Forget") }
                    TextButton(onClick = { open = null }) { Text("Close") }
                }
            },
        )
    }
}
