package dev.raven.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import dev.raven.android.AppContainer
import dev.raven.android.words.saidText
import dev.raven.core.diagnostics.MarksChanges
import dev.raven.core.diagnostics.MarksCopies
import dev.raven.core.diagnostics.MarksCopy
import dev.raven.core.diagnostics.MarksJob
import dev.raven.mobile.platform.formatDateTime
import dev.raven.mobile.ui.res.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Settings → Tools: "Restore my marks" (Companion `markscopies`). */
@Composable
internal fun RestoreMarksRow(container: AppContainer) {
    var open by remember { mutableStateOf(false) }
    ListItem(
        modifier = Modifier.clickable { open = true },
        headlineContent = { Text(stringResource(Res.string.marks_title)) },
        supportingContent = { Text(stringResource(Res.string.marks_detail)) },
    )
    if (open) RestoreMarksDialog(container) { open = false }
}

/**
 * The daily copies of the user's own marks: one is chosen, the server says what restoring it would change,
 * and only then is it restored, on the server, whether this stays open or not.
 */
@Composable
fun RestoreMarksDialog(container: AppContainer, onDismiss: () -> Unit) {
    var marks by remember { mutableStateOf<Result<MarksCopies>?>(null) }
    var job by remember { mutableStateOf<MarksJob?>(null) }
    // The server no longer knows of it (it restarted), or can't be asked.
    var interrupted by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun ask(what: suspend () -> Unit) {
        scope.launch {
            try { what() } catch (e: CancellationException) { throw e } catch (e: Exception) { marks = Result.failure(e); job = null }
        }
    }
    LaunchedEffect(Unit) {
        marks = runCatching { container.server.marksCopies() }.onSuccess { m -> job = m.job?.takeIf { it.stage == MarksJob.Stage.RESTORING } }
    }
    LaunchedEffect(job?.copyId, job?.stage) {
        val begun = job ?: return@LaunchedEffect
        if (begun.stage == MarksJob.Stage.DONE) container.marksRestored()
        var misses = 0
        while (job?.working == true) {
            delay(POLL_MS)
            val now = runCatching { container.server.marksJob() }
            if (now.isFailure && ++misses < MISSES) continue
            val next = now.getOrNull()
            if (next == null) { interrupted = true; job = null } else { misses = 0; job = next }
        }
    }
    val shown = job
    val ready = shown?.takeIf { it.stage == MarksJob.Stage.READY && it.total > 0 }
    RavenDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.marks_title)) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (shown != null) {
                    marks?.getOrNull()?.copies?.firstOrNull { it.id == shown.copyId }?.let { Text(name(it), style = MaterialTheme.typography.titleMedium) }
                    JobText(shown)
                } else {
                    if (interrupted) Text(stringResource(Res.string.marks_interrupted), color = MaterialTheme.colorScheme.error)
                    val m = marks
                    when {
                        m == null -> Text(stringResource(Res.string.problem_reports_loading))
                        m.isFailure -> Text(m.exceptionOrNull()?.saidText() ?: stringResource(Res.string.marks_failed))
                        else -> Copies(m.getOrThrow(), onCopy = { c -> interrupted = false; ask { job = container.server.lookAtMarks(c.id) } }, onLeft = { id -> ask { marks = Result.success(container.server.handOverMarks(id)) } })
                    }
                }
            }
        },
        confirmButton = {
            if (ready != null) TextButton(onClick = { ask { job = container.server.restoreMarks(ready.copyId) } }) { Text(stringResource(Res.string.marks_restore)) }
        },
        dismissButton = {
            if (shown != null && !shown.working && shown.stage != MarksJob.Stage.DONE) TextButton(onClick = { job = null }) { Text(stringResource(Res.string.marks_back)) }
            else TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) }
        },
    )
}

@Composable
private fun name(copy: MarksCopy): String = formatDateTime(copy.atMs).let { if (copy.beforeRestore) stringResource(Res.string.marks_before_restore, it) else it }

@Composable
private fun Copies(marks: MarksCopies, onCopy: (MarksCopy) -> Unit, onLeft: (String) -> Unit) {
    Text(stringResource(if (marks.copies.isEmpty()) Res.string.marks_empty else Res.string.marks_intro))
    marks.copies.forEach { c ->
        Choice(name(c), stringResource(Res.string.marks_copy_line, c.watched, c.resuming, c.favourites)) { onCopy(c) }
    }
    if (marks.left.isNotEmpty()) Text(stringResource(Res.string.marks_left_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
    marks.left.forEach { l ->
        Choice(l.name, stringResource(Res.string.marks_left_line, formatDateTime(l.newestAtMs), l.name)) { onLeft(l.accountId) }
    }
}

@Composable
private fun Choice(title: String, detail: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun JobText(job: MarksJob) {
    when (job.stage) {
        MarksJob.Stage.LOOKING -> { Text(stringResource(Res.string.marks_looking)); LinearProgressIndicator(Modifier.fillMaxWidth()) }
        MarksJob.Stage.FAILED -> Text(stringResource(Res.string.marks_look_failed))
        MarksJob.Stage.READY -> {
            if (job.total == 0) Text(stringResource(Res.string.marks_nothing))
            job.changes?.let { Changes(it) }
            if (job.total > 0) Text(stringResource(Res.string.marks_note), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        MarksJob.Stage.RESTORING -> {
            Text(stringResource(Res.string.marks_restoring, job.done, job.total))
            if (job.total > 0) LinearProgressIndicator(progress = { job.done.toFloat() / job.total }, modifier = Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(stringResource(Res.string.marks_restoring_note), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        MarksJob.Stage.DONE -> Text(if (job.failed > 0) stringResource(Res.string.marks_done_failed, job.failed) else stringResource(Res.string.marks_done))
    }
}

/** Only the lines there's something to say in. */
@Composable
private fun Changes(c: MarksChanges) {
    listOf(
        Res.string.marks_change_watched to c.watched,
        Res.string.marks_change_unwatched to c.unwatched,
        Res.string.marks_change_resume to c.resume,
        Res.string.marks_change_favourites to c.favourites,
        Res.string.marks_change_other to c.other,
        Res.string.marks_left_played to c.played,
        Res.string.marks_left_missing to c.missing,
    ).filter { it.second > 0 }.forEach { (line, n) -> Text(stringResource(line, n)) }
}

private const val POLL_MS = 1_000L
private const val MISSES = 5
