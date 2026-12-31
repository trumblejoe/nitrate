package dev.raven.tv.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.raven.android.AppContainer
import dev.raven.android.words.saidText
import dev.raven.core.diagnostics.MarksChanges
import dev.raven.core.diagnostics.MarksCopy
import dev.raven.core.diagnostics.MarksJob
import dev.raven.tv.R
import dev.raven.tv.ui.lists.TakeFocus
import dev.raven.tv.ui.lists.TvDialog
import dev.raven.tv.ui.theme.Button
import dev.raven.tv.ui.theme.OutlinedButton
import java.text.DateFormat
import java.util.Date

/**
 * Settings → Tools → Restore my marks (Companion `markscopies`): the daily copies of the user's own marks;
 * OK on one opens what restoring it would change, and only Restore there changes anything.
 */
@Composable
fun RestoreMarksScreen(container: AppContainer) {
    val marks = container.marksRestoring
    val state by marks.state.collectAsState()
    LaunchedEffect(marks) { marks.open() }
    // The panel closed over a restore: it carries on.
    var closed by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    val copies = state.copies?.getOrNull()
    val job = state.job

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 58.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Column(Modifier.padding(bottom = 12.dp).widthIn(max = 820.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.marks_title), style = MaterialTheme.typography.headlineMedium)
                val failure = state.copies?.exceptionOrNull()
                Text(
                    when {
                        failure != null -> failure.saidText() ?: stringResource(R.string.marks_failed)
                        copies == null -> stringResource(R.string.marks_loading)
                        copies.copies.isEmpty() -> stringResource(R.string.marks_empty)
                        else -> stringResource(R.string.marks_intro)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.interrupted) Text(stringResource(R.string.marks_interrupted), color = MaterialTheme.colorScheme.error)
                if (state.copies != null && copies?.copies.isNullOrEmpty()) {
                    Button(onClick = { marks.open() }, modifier = Modifier.padding(top = 6.dp).focusRequester(first)) { Text(stringResource(R.string.marks_check_again)) }
                }
            }
        }
        itemsIndexed(copies?.copies.orEmpty(), key = { _, c -> c.id }) { i, c ->
            ListItem(
                selected = false,
                onClick = { closed = false; marks.look(c.id) },
                headlineContent = { Text(name(c)) },
                supportingContent = { Text(stringResource(R.string.marks_copy_line, c.watched, c.resuming, c.favourites)) },
                modifier = Modifier.widthIn(max = 900.dp).then(if (i == 0) Modifier.focusRequester(first) else Modifier),
            )
        }
        val left = copies?.left.orEmpty()
        if (left.isNotEmpty()) item { Text(stringResource(R.string.marks_left_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp)) }
        itemsIndexed(left, key = { _, l -> "left/${l.accountId}" }) { _, l ->
            ListItem(
                selected = false,
                onClick = { marks.handOver(l.accountId) },
                headlineContent = { Text(l.name) },
                supportingContent = { Text(stringResource(R.string.marks_left_line, at(l.newestAtMs), l.name)) },
                modifier = Modifier.widthIn(max = 900.dp),
            )
        }
    }
    // Once, as the copies arrive: the panel closing leaves focus on the copy it was opened from.
    if (state.copies != null) TakeFocus(first, copies?.copies?.isEmpty())
    if (job != null && !closed) JobPanel(job, copies?.copies?.firstOrNull { it.id == job.copyId }, onRestore = marks::restore) { closed = job.stage == MarksJob.Stage.RESTORING; marks.back() }
}

@Composable
private fun JobPanel(job: MarksJob, copy: MarksCopy?, onRestore: () -> Unit, onDismiss: () -> Unit) {
    val back = remember { FocusRequester() }
    TvDialog(onDismiss) {
        Text(stringResource(R.string.marks_title), style = MaterialTheme.typography.headlineSmall)
        copy?.let { Text(name(it), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        when (job.stage) {
            MarksJob.Stage.LOOKING -> Text(stringResource(R.string.marks_looking))
            MarksJob.Stage.FAILED -> Text(stringResource(R.string.marks_look_failed))
            MarksJob.Stage.READY -> {
                if (job.total == 0) Text(stringResource(R.string.marks_nothing))
                job.changes?.let { Changes(it) }
                if (job.total > 0) Text(stringResource(R.string.marks_note), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            MarksJob.Stage.RESTORING -> {
                Text(stringResource(R.string.marks_restoring, job.done, job.total))
                Text(stringResource(R.string.marks_restoring_note), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            MarksJob.Stage.DONE -> Text(if (job.failed > 0) stringResource(R.string.marks_done_failed, job.failed) else stringResource(R.string.marks_done))
        }
        // The same button throughout, first and focused: a second press of OK never restores.
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRequester(back)) {
                Text(stringResource(if (job.stage == MarksJob.Stage.RESTORING || job.stage == MarksJob.Stage.DONE) R.string.close else R.string.cancel))
            }
            if (job.stage == MarksJob.Stage.READY && job.total > 0) Button(onClick = onRestore) { Text(stringResource(R.string.marks_restore)) }
        }
        TakeFocus(back, job.stage)
    }
}

/** Only the lines there's something to say in. */
@Composable
private fun Changes(c: MarksChanges) {
    listOf(
        R.string.marks_change_watched to c.watched,
        R.string.marks_change_unwatched to c.unwatched,
        R.string.marks_change_resume to c.resume,
        R.string.marks_change_favourites to c.favourites,
        R.string.marks_change_other to c.other,
        R.string.marks_left_played to c.played,
        R.string.marks_left_missing to c.missing,
    ).filter { it.second > 0 }.forEach { (line, n) -> Text(stringResource(line, n)) }
}

@Composable
private fun name(copy: MarksCopy): String = at(copy.atMs).let { if (copy.beforeRestore) stringResource(R.string.marks_before_restore, it) else it }

private fun at(ms: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))
