package dev.nitrate.mobile.ui

import dev.nitrate.android.words.saidText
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
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.problem_reports_copy
import dev.nitrate.mobile.ui.res.problem_reports_crashed
import dev.nitrate.mobile.ui.res.problem_reports_forget
import dev.nitrate.mobile.ui.res.problem_reports_from_settings
import dev.nitrate.mobile.ui.res.problem_reports_gathering
import dev.nitrate.mobile.ui.res.problem_reports_loading
import dev.nitrate.mobile.ui.res.problem_reports_new
import dev.nitrate.mobile.ui.res.problem_reports_none
import dev.nitrate.mobile.ui.res.problem_reports_not_accepted
import dev.nitrate.mobile.ui.res.problem_reports_not_sent
import dev.nitrate.mobile.ui.res.problem_reports_ok
import dev.nitrate.mobile.ui.res.problem_reports_open_report
import dev.nitrate.mobile.ui.res.problem_reports_read_failed
import dev.nitrate.mobile.ui.res.problem_reports_report_number
import dev.nitrate.mobile.ui.res.problem_reports_save
import dev.nitrate.mobile.ui.res.problem_reports_see_sent
import dev.nitrate.mobile.ui.res.problem_reports_send
import dev.nitrate.mobile.ui.res.problem_reports_send_note
import dev.nitrate.mobile.ui.res.problem_reports_send_row_detail
import dev.nitrate.mobile.ui.res.problem_reports_send_title
import dev.nitrate.mobile.ui.res.problem_reports_open
import dev.nitrate.mobile.ui.res.settings_rows_forget
import dev.nitrate.mobile.ui.res.problem_reports_sending
import dev.nitrate.mobile.ui.res.problem_reports_sent
import dev.nitrate.mobile.ui.res.problem_reports_sent_where
import dev.nitrate.mobile.ui.res.problem_reports_server_log_heading
import dev.nitrate.mobile.ui.res.problem_reports_show_report
import dev.nitrate.mobile.ui.res.problem_reports_title
import dev.nitrate.mobile.ui.res.problem_reports_try_again
import dev.nitrate.mobile.ui.res.problem_reports_what_happened
import dev.nitrate.mobile.ui.res.watch_log_detail
import dev.nitrate.mobile.ui.res.watch_log_empty
import dev.nitrate.mobile.ui.res.watch_log_failed
import dev.nitrate.mobile.ui.res.watch_log_title
import org.jetbrains.compose.resources.stringResource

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
    /** Asked for from the player: that playback, as it was when pressed. */
    playing: dev.nitrate.android.PlayerReport? = null,
    /** The crash line: forgets the crash note instead of sending it (null: not offered). */
    onForget: (() -> Unit)? = null,
) {
    var report by remember { mutableStateOf<ProblemReport?>(null) }
    var note by remember { mutableStateOf("") }
    var showing by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf<Result<SentReport>?>(null) }
    val scope = rememberCoroutineScope()
    val platform = dev.nitrate.mobile.platform.rememberPlatformActions()
    LaunchedEffect(Unit) { report = container.problemReport(note = "", crash = crash, crashAtMs = crashAtMs, crashedAt = crashedAt, extra = extra, playing = playing) }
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
                    done == null -> stringResource(Res.string.problem_reports_send_title)
                    done.isSuccess -> stringResource(Res.string.problem_reports_sent, done.getOrNull()?.number.toString())
                    else -> stringResource(Res.string.problem_reports_not_sent)
                },
            )
        },
        text = {
            if (done != null) {
                Text(done.fold({ stringResource(Res.string.problem_reports_sent_where, it.where) }, { e -> e.saidText() ?: stringResource(Res.string.problem_reports_not_accepted) }))
            } else Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(Res.string.problem_reports_send_note))
                OutlinedTextField(
                    note, { note = it },
                    label = { Text(stringResource(Res.string.problem_reports_what_happened)) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                )
                when {
                    report == null -> Text(stringResource(Res.string.problem_reports_gathering), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    shown != null -> ReportLines(shown, Modifier.heightIn(max = 320.dp))
                    else -> Text(
                        stringResource(Res.string.problem_reports_see_sent),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable(onClickLabel = stringResource(Res.string.problem_reports_show_report)) { showing = true }.padding(vertical = 6.dp),
                    )
                }
            }
        },
        confirmButton = {
            if (done != null) TextButton(onClick = onDismiss) { Text(stringResource(Res.string.problem_reports_ok)) }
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
            ) { Text(if (sending) stringResource(Res.string.problem_reports_sending) else stringResource(Res.string.problem_reports_send)) }
        },
        dismissButton = {
            Row {
                when {
                    done != null -> if (done.isFailure) TextButton(onClick = { sent = null }) { Text(stringResource(Res.string.problem_reports_try_again)) }
                    else -> {
                        report?.takeIf { showing }?.let { r -> TextButton(onClick = { platform.copy(container.problemReportText(r.copy(note = note)), "Nitrate report") }) { Text(stringResource(Res.string.problem_reports_copy)) } }
                        if (onForget != null) TextButton(enabled = !sending, onClick = onForget) { Text(stringResource(Res.string.settings_rows_forget)) }
                        TextButton(enabled = !sending, onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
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

/**
 * Settings → Tools: "Send a report…", for any problem: the one way to send anything to the server
 * (the crash line, the players' Info and the fixer open the same dialog).
 */
@Composable
internal fun SendReportRow(container: AppContainer) {
    var open by remember { mutableStateOf(false) }
    ListItem(
        modifier = Modifier.clickable { open = true },
        headlineContent = { Text(stringResource(Res.string.problem_reports_open)) },
        supportingContent = { Text(stringResource(Res.string.problem_reports_send_row_detail)) },
    )
    if (open) SendReportDialog(container, onDismiss = { open = false })
}

/**
 * Settings → Tools: "Watched marks log" (Companion `watchlog`): the user's own, to find out why a title is
 * marked watched or on Continue Watching. Read here, copied, or saved to a file to pass on.
 */
@Composable
internal fun WatchLogRow(container: AppContainer) {
    var open by remember { mutableStateOf(false) }
    ListItem(
        modifier = Modifier.clickable { open = true },
        headlineContent = { Text(stringResource(Res.string.watch_log_title)) },
        supportingContent = { Text(stringResource(Res.string.watch_log_detail)) },
    )
    if (open) WatchLogDialog(container) { open = false }
}

@Composable
fun WatchLogDialog(container: AppContainer, onDismiss: () -> Unit) {
    var log by remember { mutableStateOf<Result<String?>?>(null) }
    val platform = dev.nitrate.mobile.platform.rememberPlatformActions()
    // Nothing in it: said in words, with nothing to copy.
    LaunchedEffect(Unit) { log = runCatching { container.watchLogText().takeIf { '\n' in it } } }
    val text = log?.getOrNull()
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.watch_log_title)) },
        text = {
            when {
                log == null -> Text(stringResource(Res.string.problem_reports_loading))
                log?.isFailure == true -> Text(log?.exceptionOrNull()?.saidText() ?: stringResource(Res.string.watch_log_failed))
                text == null -> Text(stringResource(Res.string.watch_log_empty))
                else -> ReportLines(text, Modifier.heightIn(max = 480.dp))
            }
        },
        confirmButton = {
            if (text != null) Row {
                TextButton(onClick = { platform.copy(text, "Nitrate watched marks log") }) { Text(stringResource(Res.string.problem_reports_copy)) }
                SaveText("nitrate-watched-marks.txt", text)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
    )
}

/** "Save to a file": [text] as [fileName], wherever the system's own save or share sheet puts it. */
@Composable
private fun SaveText(fileName: String, text: String) {
    val platform = dev.nitrate.mobile.platform.rememberPlatformActions()
    val files = dev.nitrate.mobile.platform.rememberFilePickers(onOpened = {}, onResult = { platform.toast(it) })
    TextButton(onClick = { files.save(fileName, "text/plain", text.encodeToByteArray()) }) { Text(stringResource(Res.string.problem_reports_save)) }
}

/** The words for a kept report in the admins' list: who, which device, when, crash or not. */
@Composable
internal fun reportLine(r: ProblemReportSummary): String =
    listOf(r.userName, r.deviceName, if (r.crash) stringResource(Res.string.problem_reports_crashed) else stringResource(Res.string.problem_reports_from_settings)).filter { it.isNotBlank() }.joinToString(" · ")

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
                Text(stringResource(Res.string.problem_reports_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                when {
                    list == null -> Text(stringResource(Res.string.problem_reports_loading), style = MaterialTheme.typography.bodySmall)
                    list.isFailure -> Text(stringResource(Res.string.problem_reports_read_failed, list.exceptionOrNull()?.message.toString()), color = MaterialTheme.colorScheme.error)
                    list.getOrThrow().isEmpty() -> Text(stringResource(Res.string.problem_reports_none), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        items(list?.getOrNull().orEmpty(), key = { it.number }) { r ->
            ListItem(
                modifier = Modifier.clickable(onClickLabel = stringResource(Res.string.problem_reports_open_report, r.number)) {
                    scope.launch { runCatching { container.server.problemReport(r.number) }.onSuccess { open = it; reload++ } }
                },
                overlineContent = { Text(dev.nitrate.mobile.platform.formatDateTime(r.at)) },
                headlineContent = { Text(stringResource(Res.string.problem_reports_report_number, r.number) + if (!r.read) " · " + stringResource(Res.string.problem_reports_new) else "") },
                supportingContent = { Text(listOf(reportLine(r), r.note).filter { it.isNotBlank() }.joinToString("\n")) },
            )
        }
    }
    open?.let { r ->
        val serverLogHeading = stringResource(Res.string.problem_reports_server_log_heading)
        val whole = remember(r) { r.text + if (r.serverLines.isNotBlank()) serverLogHeading + r.serverLines else "" }
        NitrateDialog(
            onDismissRequest = { open = null },
            title = { Text(stringResource(Res.string.problem_reports_report_number, r.summary.number)) },
            text = {
                ReportLines(whole, Modifier.heightIn(max = 480.dp))
            },
            confirmButton = {
                Row {
                    TextButton(onClick = { platform.copy(whole, "Nitrate report ${r.summary.number}") }) { Text(stringResource(Res.string.problem_reports_copy)) }
                    // A long report is more than some clipboards hold.
                    SaveText("nitrate-report-${r.summary.number}.txt", whole)
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        scope.launch { runCatching { container.server.forgetProblemReport(r.summary.number) }; open = null; reload++ }
                    }) { Text(stringResource(Res.string.problem_reports_forget)) }
                    TextButton(onClick = { open = null }) { Text(stringResource(Res.string.close)) }
                }
            },
        )
    }
}
