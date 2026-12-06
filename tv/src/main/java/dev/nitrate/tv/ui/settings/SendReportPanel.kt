package dev.nitrate.tv.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.android.SentReport
import dev.nitrate.core.diagnostics.ProblemReport
import kotlinx.coroutines.launch

/**
 * The TV's "Send a report to your server": gathered on the TV as the panel opens, an optional
 * "What happened?" (the keyboard opens only on OK), "See what's sent" with every line, then Send:
 * to the admins' Reports list or the server's logs, with a short number to quote. [crash]: offered
 * because Nitrate closed unexpectedly.
 */
@Composable
fun SendReportPanel(container: AppContainer, onDismiss: () -> Unit, crash: Boolean = false) {
    var report by remember { mutableStateOf<ProblemReport?>(null) }
    var note by remember { mutableStateOf("") }
    var showing by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf<Result<SentReport>?>(null) }
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { report = container.problemReport(note = "", crash = crash) }
    dev.nitrate.tv.ui.lists.TvDialog(onDismiss = { if (!sending) onDismiss() }, width = 720) {
        val done = sent
        if (done != null) {
            Text(if (done.isSuccess) "Sent · report ${done.getOrNull()?.number}" else "Not sent", style = MaterialTheme.typography.headlineSmall)
            Text(done.fold({ "It is in ${it.where}. Tell your server's admin the number." }, { e -> e.message ?: "The server did not accept it." }))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onDismiss, modifier = Modifier.focusRequester(first)) { Text("OK") }
                if (done.isFailure) OutlinedButton(onClick = { sent = null }) { Text("Try again") }
            }
            LaunchedEffect(done) { runCatching { first.requestFocus() } }
            return@TvDialog
        }
        Text("Send a report to your server", style = MaterialTheme.typography.headlineSmall)
        Text("Logs and this TV's details, for your server's admin. Sign-in details and passwords are removed.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        dev.nitrate.tv.ui.components.TvTextField(note, { note = it }, placeholder = "What happened? (optional)", modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                enabled = report != null && !sending,
                modifier = Modifier.focusRequester(first),
                onClick = {
                    val r = report ?: return@Button
                    sending = true
                    scope.launch { sent = container.sendProblemReport(r.copy(note = note)); sending = false }
                },
            ) { Text(if (sending) "Sending…" else if (report == null) "Gathering…" else "Send") }
            if (report != null && !showing) OutlinedButton(onClick = { showing = true }) { Text("See what is sent") }
            OutlinedButton(enabled = !sending, onClick = onDismiss) { Text("Cancel") }
        }
        report?.takeIf { showing }?.let { r ->
            Text(container.problemReportText(r.copy(note = note)), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    }
}
