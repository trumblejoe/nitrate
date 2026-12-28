package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.nitrate.core.writing.FileUpdate
import dev.nitrate.core.writing.FileUpdate.Side
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** A file picked to update the open script from (as Fountain), and what it would change. */
class ScriptUpdate(val file: String, val merge: FileUpdate.Merge)

/**
 * Update from file: every passage the file changes, this script's version and the file's side by
 * side. Passages changed in both come first and each needs a choice; the rest come in unless the
 * writer says otherwise.
 */
@Composable
fun ScriptUpdateDialog(update: ScriptUpdate, onUpdate: (draftName: String, done: String, choose: (FileUpdate.Change) -> Side) -> Unit, title: String = stringResource(Res.string.writing_update_title), onDismiss: () -> Unit) {
    val m = update.merge
    val chosen = remember(update) { mutableStateMapOf<FileUpdate.Change, Side>().apply { m.changes.filter { !it.conflict }.forEach { put(it, Side.FILE) } } }
    val both = m.changes.filter { it.conflict }
    val clean = m.changes.filter { !it.conflict }
    val draftName = stringResource(Res.string.writing_update_draft_name)
    val done = stringResource(Res.string.writing_update_done)
    val same = stringResource(Res.string.writing_update_same)
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(Modifier.heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (m.unrelated) Text(stringResource(Res.string.writing_update_unrelated), color = MaterialTheme.colorScheme.error)
                        if (m.changes.isEmpty()) Text(same)
                        else {
                            Text(stringResource(Res.string.writing_update_note))
                            if (!m.baseKnown) Text(stringResource(Res.string.writing_update_no_base), style = MaterialTheme.typography.bodySmall)
                        }
                        if (m.titleDiffers) Text(stringResource(Res.string.writing_update_title_page), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (both.isNotEmpty()) {
                    item {
                        Column {
                            Text(pluralStringResource(Res.plurals.writing_update_both, both.size, both.size), style = MaterialTheme.typography.titleSmall, color = accentColor())
                            if (both.size > 1) Row2 {
                                TextButton(onClick = { both.forEach { chosen[it] = Side.NITRATE } }) { Text(stringResource(Res.string.writing_update_all_mine)) }
                                TextButton(onClick = { both.forEach { chosen[it] = Side.FILE } }) { Text(stringResource(Res.string.writing_update_all_file)) }
                            }
                        }
                    }
                    items(both) { c -> ChangeCard(c, chosen[c]) { chosen[c] = it } }
                }
                if (clean.isNotEmpty()) {
                    item { Text(pluralStringResource(Res.plurals.writing_update_clean, clean.size, clean.size), style = MaterialTheme.typography.titleSmall, color = accentColor()) }
                    items(clean) { c -> ChangeCard(c, chosen[c]) { chosen[c] = it } }
                }
            }
        },
        confirmButton = {
            if (m.changes.isEmpty()) TextButton(onClick = { onUpdate(draftName, same) { Side.NITRATE } }) { Text(stringResource(Res.string.close)) }
            else TextButton(onClick = { onUpdate(draftName, done) { chosen[it] ?: Side.NITRATE } }, enabled = both.all { it in chosen }) { Text(stringResource(Res.string.writing_update_confirm)) }
        },
        dismissButton = if (m.changes.isEmpty()) null else ({ TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } }),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Row2(content: @Composable () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }

@Composable
private fun ChangeCard(c: FileUpdate.Change, side: Side?, onChoose: (Side) -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.medium).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        c.scene?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Version(stringResource(Res.string.writing_update_mine), c.ours, stringResource(Res.string.writing_update_not_here))
        Version(stringResource(Res.string.writing_update_file), c.theirs, stringResource(Res.string.writing_update_removed))
        Row2 {
            FilterChip(side == Side.NITRATE, { onChoose(Side.NITRATE) }, label = { Text(stringResource(Res.string.writing_update_keep_mine)) })
            FilterChip(side == Side.FILE, { onChoose(Side.FILE) }, label = { Text(stringResource(Res.string.writing_update_use_file)) })
            if (c.ours.isNotEmpty() && c.theirs.isNotEmpty()) FilterChip(side == Side.BOTH, { onChoose(Side.BOTH) }, label = { Text(stringResource(Res.string.writing_update_keep_both)) })
        }
    }
}

@Composable
private fun Version(label: String, lines: List<String>, none: String) = Column {
    Text(label, style = MaterialTheme.typography.labelMedium, color = accentColor())
    if (lines.isEmpty()) Text(none, style = MaterialTheme.typography.bodySmall)
    else Text(lines.joinToString("\n"), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
}
