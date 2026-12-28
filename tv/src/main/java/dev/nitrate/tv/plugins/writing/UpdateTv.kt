package dev.nitrate.tv.plugins.writing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.words.text
import dev.nitrate.core.writing.FileUpdate
import dev.nitrate.core.writing.FileUpdate.Side
import dev.nitrate.core.writing.WritingDoc
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton

/** A file to update the open script from (as Fountain), and what it would change. */
internal class ScriptUpdateTv(val file: String, val merge: FileUpdate.Merge)

/**
 * Update from file on TV: first where from (a file, or another script in Documents, as many TVs
 * have no file picker), then every passage the file changes with both versions and a choice.
 */
@Composable
internal fun UpdateTv(
    update: ScriptUpdateTv?,
    others: List<WritingDoc>,
    onChooseFile: () -> Unit,
    onChooseScript: (String) -> Unit,
    onUpdate: (ScriptUpdateTv, (FileUpdate.Change) -> Side) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = stringResource(R.string.writing_update_tv_title),
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(update) { runCatching { first.requestFocus() } }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        if (update == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onChooseFile, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.writing_update_tv_choose_file)) }
                OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.writing_update_tv_cancel)) }
            }
            Text(stringResource(R.string.writing_update_tv_from_documents), style = MaterialTheme.typography.bodyMedium)
            LazyColumn(Modifier.weight(1f)) {
                items(others, key = { it.id }) { doc ->
                    ListItem(selected = false, onClick = { onChooseScript(doc.id) }, headlineContent = { Text(doc.shownTitle.text()) }, supportingContent = { Text(doc.placeLabel.text()) })
                }
            }
            return@Column
        }
        val m = update.merge
        val chosen = remember(update) { mutableStateMapOf<FileUpdate.Change, Side>().apply { m.changes.filter { !it.conflict }.forEach { put(it, Side.FILE) } } }
        val both = m.changes.filter { it.conflict }
        val clean = m.changes.filter { !it.conflict }
        if (m.unrelated) Text(stringResource(R.string.writing_update_tv_unrelated), color = MaterialTheme.colorScheme.error)
        Text(stringResource(if (m.changes.isEmpty()) R.string.writing_update_tv_same else R.string.writing_update_tv_note), style = MaterialTheme.typography.bodyMedium)
        if (!m.baseKnown && m.changes.isNotEmpty()) Text(stringResource(R.string.writing_update_tv_no_base), style = MaterialTheme.typography.bodySmall)
        if (m.titleDiffers) Text(stringResource(R.string.writing_update_tv_title_page), style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { if (m.changes.isEmpty()) onUpdate(update) { Side.NITRATE } else onCancel() }, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.writing_update_tv_cancel)) }
            if (both.size > 1) {
                OutlinedButton(onClick = { both.forEach { chosen[it] = Side.NITRATE } }) { Text(stringResource(R.string.writing_update_tv_all_mine)) }
                OutlinedButton(onClick = { both.forEach { chosen[it] = Side.FILE } }) { Text(stringResource(R.string.writing_update_tv_all_file)) }
            }
            if (m.changes.isNotEmpty()) Button(onClick = { onUpdate(update) { chosen[it] ?: Side.NITRATE } }, enabled = both.all { it in chosen }) { Text(stringResource(R.string.writing_update_tv_confirm)) }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (both.isNotEmpty()) item { Text(pluralStringResource(R.plurals.writing_update_tv_both, both.size, both.size), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary) }
            items(both) { c -> ChangeTv(c, chosen[c]) { chosen[c] = it } }
            if (clean.isNotEmpty()) item { Text(pluralStringResource(R.plurals.writing_update_tv_clean, clean.size, clean.size), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary) }
            items(clean) { c -> ChangeTv(c, chosen[c]) { chosen[c] = it } }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ChangeTv(c: FileUpdate.Change, side: Side?, onChoose: (Side) -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(10.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        c.scene?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            VersionTv(stringResource(R.string.writing_update_tv_mine), c.ours, stringResource(R.string.writing_update_tv_not_here), Modifier.weight(1f))
            VersionTv(stringResource(R.string.writing_update_tv_file), c.theirs, stringResource(R.string.writing_update_tv_removed), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(side == Side.NITRATE, { onChoose(Side.NITRATE) }) { Text(stringResource(R.string.writing_update_tv_keep_mine)) }
            FilterChip(side == Side.FILE, { onChoose(Side.FILE) }) { Text(stringResource(R.string.writing_update_tv_use_file)) }
            if (c.ours.isNotEmpty() && c.theirs.isNotEmpty()) FilterChip(side == Side.BOTH, { onChoose(Side.BOTH) }) { Text(stringResource(R.string.writing_update_tv_keep_both)) }
        }
    }
}

@Composable
private fun VersionTv(label: String, lines: List<String>, none: String, modifier: Modifier) = Column(modifier) {
    Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    if (lines.isEmpty()) Text(none, style = MaterialTheme.typography.bodySmall)
    else Text(lines.joinToString("\n"), fontFamily = FontFamily.Monospace, fontSize = 14.sp)
}
