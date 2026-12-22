package dev.nitrate.tv.ui.settings

import dev.nitrate.android.words.saidText
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.android.SentReport
import dev.nitrate.core.diagnostics.ProblemReport
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/**
 * The TV's "Send a report to your server": gathered on the TV as the panel opens, an optional
 * "What happened?" (the keyboard opens only on OK), "See what's sent" with every line, then Send:
 * to the admins' Reports list or the server's logs, with a short number to quote. [crash]: offered
 * because Nitrate closed unexpectedly. [playing]: asked for from the player, with that playback in it.
 * The one way to send anything to the server from the TV: Settings, the crash line, the player, the fixer.
 */
@Composable
fun SendReportPanel(container: AppContainer, onDismiss: () -> Unit, crash: Boolean = false, playing: dev.nitrate.android.PlayerReport? = null) {
    var report by remember { mutableStateOf<ProblemReport?>(null) }
    var note by remember { mutableStateOf("") }
    var showing by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf<Result<SentReport>?>(null) }
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    // Written out when it's asked for (with the words so far), not again on every keystroke.
    val shown = remember(report, showing) { report?.takeIf { showing }?.let { container.problemReportText(it.copy(note = note)) } }
    LaunchedEffect(Unit) { report = container.problemReport(note = "", crash = crash, playing = playing) }
    dev.nitrate.tv.ui.lists.TvDialog(onDismiss = { if (!sending) onDismiss() }, width = 720) {
        val done = sent
        if (done != null) {
            Text(if (done.isSuccess) stringResource(R.string.send_report_panel_sent, done.getOrNull()?.number.toString()) else stringResource(R.string.send_report_panel_not_sent), style = MaterialTheme.typography.headlineSmall)
            val sentWhere = stringResource(R.string.send_report_panel_sent_where)
            val notAccepted = stringResource(R.string.send_report_panel_not_accepted)
            Text(done.fold({ String.format(sentWhere, it.where) }, { e -> e.saidText() ?: notAccepted }))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onDismiss, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.send_report_panel_ok)) }
                if (done.isFailure) OutlinedButton(onClick = { sent = null }) { Text(stringResource(R.string.send_report_panel_try_again)) }
            }
            LaunchedEffect(done) { runCatching { first.requestFocus() } }
            return@TvDialog
        }
        Text(stringResource(R.string.send_report_panel_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.send_report_panel_intro), color = MaterialTheme.colorScheme.onSurfaceVariant)
        dev.nitrate.tv.ui.components.TvTextField(note, { note = it }, placeholder = stringResource(R.string.send_report_panel_note), modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                enabled = report != null && !sending,
                modifier = Modifier.focusRequester(first),
                onClick = {
                    val r = report ?: return@Button
                    sending = true
                    scope.launch { sent = container.sendProblemReport(r.copy(note = note)); sending = false }
                },
            ) { Text(if (sending) stringResource(R.string.send_report_panel_sending) else if (report == null) stringResource(R.string.send_report_panel_gathering) else stringResource(R.string.send_report_panel_send)) }
            if (report != null && !showing) OutlinedButton(onClick = { showing = true }) { Text(stringResource(R.string.send_report_panel_see_sent)) }
            OutlinedButton(enabled = !sending, onClick = onDismiss) { Text(stringResource(R.string.send_report_panel_cancel)) }
        }
        shown?.let { ReportLines(it) }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    }
}

/**
 * A report's text to read on the TV: a list of its lines, so only those in view are laid out (one
 * Text holding a whole report, hundreds of thousands of characters, is more than a screen can draw).
 * Takes focus and moves with ▲▼, handing focus on at its ends.
 */
@Composable
private fun ReportLines(text: String) {
    val lines = remember(text) { text.lines().map { if (it.length > LINE_CHARS) it.take(LINE_CHARS) + "…" else it } }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var focused by remember { mutableStateOf(false) }
    LazyColumn(
        Modifier
            .fillMaxWidth()
            .height(300.dp)
            .border(2.dp, if (focused) MaterialTheme.colorScheme.primary else Color.Transparent, MaterialTheme.shapes.small)
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionDown -> if (list.canScrollForward) { scope.launch { list.animateScrollBy(400f) }; true } else false
                    Key.DirectionUp -> if (list.canScrollBackward) { scope.launch { list.animateScrollBy(-400f) }; true } else false
                    else -> false
                }
            }
            .focusable()
            .padding(10.dp),
        state = list,
    ) {
        items(lines.size) { i -> Text(lines[i], style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
    }
}

private const val LINE_CHARS = 2_000
