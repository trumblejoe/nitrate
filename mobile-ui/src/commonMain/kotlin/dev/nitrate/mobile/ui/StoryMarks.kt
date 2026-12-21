package dev.nitrate.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.nitrate.android.writing.StoryContext
import dev.nitrate.core.model.formatClock
import dev.nitrate.core.writing.JumpTo
import dev.nitrate.core.writing.TableRead
import dev.nitrate.core.writing.story.Marks
import dev.nitrate.core.writing.story.Reference
import dev.nitrate.core.writing.story.Story
import dev.nitrate.core.writing.story.bookmarks
import dev.nitrate.core.writing.story.references
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** A jump target in words: "Scene 12: INT. KITCHEN - DAY", "Page 4", "Line 120", a bookmark's name. */
@Composable
fun jumpLabel(t: JumpTo.Target): String = when (t.kind) {
    JumpTo.Kind.SCENE -> stringResource(Res.string.jump_scene, t.number, t.label)
    JumpTo.Kind.PAGE -> stringResource(Res.string.jump_page, t.number)
    JumpTo.Kind.LINE -> stringResource(Res.string.jump_line, t.number)
    JumpTo.Kind.BOOKMARK -> t.label
}

/**
 * Jump to (Ctrl+G): a page ("p12"), a scene by number or words, a line ("l120") or a bookmark.
 * Enter goes to the first place found.
 */
@Composable
fun JumpDialog(ctx: StoryContext, onGo: (Int) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val found = remember(query, ctx.text, ctx.story) { JumpTo.find(ctx.text, query, ctx.story, ctx.scenes) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.jump_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    query, { query = it }, singleLine = true,
                    label = { Text(stringResource(Res.string.jump_hint)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { found.firstOrNull()?.let { onGo(it.offset) } }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                if (query.isEmpty() && found.isEmpty()) {
                    Text(stringResource(Res.string.jump_no_bookmarks), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (found.isEmpty()) {
                    Text(stringResource(Res.string.jump_nothing), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (query.isEmpty() && found.isNotEmpty()) Text(stringResource(Res.string.jump_bookmarks), style = MaterialTheme.typography.labelLarge)
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(found) { t ->
                        Row(Modifier.fillMaxWidth().clickable { onGo(t.offset) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(jumpLabel(t), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (t.kind == JumpTo.Kind.BOOKMARK && t.number.isNotEmpty()) {
                                    Text(stringResource(Res.string.jump_in_scene, t.number), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (t.kind == JumpTo.Kind.BOOKMARK) {
                                val mark = ctx.story.bookmarks().firstOrNull { it.name == t.label && Marks.offsetOf(ctx.text, it, ctx.scenes) == t.offset }
                                if (mark != null) IconButton(onClick = { ctx.changeStory(listOf(Story.deleteRecord(mark.record))) }) {
                                    Icon(Icons.Default.Close, stringResource(Res.string.jump_remove_bookmark, t.label))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/** Bookmarks the line at [cursor] (Ctrl+B), or takes the bookmark off it when it has one. */
@Composable
fun BookmarkDialog(ctx: StoryContext, cursor: Int, onDismiss: () -> Unit) {
    val existing = remember { Marks.bookmarkAt(ctx.text, cursor, ctx.story, ctx.scenes) }
    val at = remember { Marks.lineAt(ctx.text, cursor, ctx.scenes) } ?: return onDismiss()
    var name by remember { mutableStateOf(existing?.name ?: at.second.take(40).ifEmpty { at.first.heading.take(40) }) }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (existing != null) Res.string.bookmark_edit_title else Res.string.bookmark_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(at.first.heading, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(stringResource(Res.string.bookmark_name)) }, modifier = Modifier.fillMaxWidth())
                if (existing != null) TextButton(onClick = { ctx.changeStory(listOf(Story.deleteRecord(existing.record))); onDismiss() }) {
                    Text(stringResource(Res.string.bookmark_remove), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                ctx.changeStory(listOf(Marks.bookmark(existing?.id ?: ("bm-" + newId()), name, at.first.id!!, at.second)))
                onDismiss()
            }, enabled = name.isNotBlank()) { Text(stringResource(Res.string.bookmark_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/**
 * Saves the moment playing beside the script ([title] at [positionMs]) as a reference clip, with
 * a note and the scene it's for (the one being written, unless another is chosen).
 */
@Composable
fun ReferenceDialog(ctx: StoryContext, itemId: String, title: String, positionMs: Long, cursor: Int, onDismiss: () -> Unit) {
    var note by remember { mutableStateOf("") }
    var sceneId by remember { mutableStateOf(ctx.scenes.lastOrNull { it.start <= cursor && it.id != null }?.id) }
    var choosing by remember { mutableStateOf(false) }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.reference_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.reference_moment, title, formatClock(positionMs)), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(note, { note = it }, label = { Text(stringResource(Res.string.reference_note)) }, modifier = Modifier.fillMaxWidth())
                val scene = ctx.scenes.firstOrNull { it.id == sceneId }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(scene?.heading ?: stringResource(Res.string.reference_no_scene), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    TextButton(onClick = { choosing = !choosing }) { Text(stringResource(Res.string.reference_change_scene)) }
                }
                if (choosing) LazyColumn(Modifier.heightIn(max = 220.dp)) {
                    item { FilterChip(sceneId == null, { sceneId = null; choosing = false }, label = { Text(stringResource(Res.string.reference_no_scene)) }) }
                    items(ctx.scenes.filter { it.id != null }) { s ->
                        Text(s.heading, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().clickable { sceneId = s.id; choosing = false }.padding(vertical = 8.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                ctx.changeStory(listOf(Marks.reference("ref-" + newId(), itemId, title, positionMs, note, sceneId, ctx.selfName)))
                onDismiss()
            }) { Text(stringResource(Res.string.reference_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/** The script's reference clips (all of them, or one scene's), each played from its moment. */
@Composable
fun ReferenceRows(ctx: StoryContext, refs: List<Reference>) {
    Column {
        refs.forEach { r ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.reference_moment, r.title, formatClock(r.positionMs)), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val scene = r.sceneId?.let { id -> ctx.scenes.firstOrNull { it.id == id } }?.heading
                    val details = listOfNotNull(r.note.takeIf { it.isNotBlank() }, scene, r.authorName).joinToString(" · ")
                    if (details.isNotEmpty()) Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                ctx.playReference?.let { play ->
                    IconButton(onClick = { play(r) }) { Icon(Icons.Default.PlayArrow, stringResource(Res.string.reference_play, r.title)) }
                }
                IconButton(onClick = { ctx.changeStory(listOf(Story.deleteRecord(r.record))) }) { Icon(Icons.Default.Close, stringResource(Res.string.reference_remove, r.title)) }
            }
        }
    }
}

/** The script's reference clips, for the Lists tab. */
@Composable
fun ReferencesList(ctx: StoryContext, modifier: Modifier = Modifier) {
    val refs = ctx.story.references()
    LazyColumn(modifier) {
        item {
            Text(
                if (refs.isEmpty()) stringResource(Res.string.reference_none) else pluralStringResource(Res.plurals.reference_count, refs.size, refs.size),
                style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        item { ReferenceRows(ctx, refs) }
    }
}

/** The words a table-read line is noted against: its first line in the script, as a comment's quote. */
fun tableReadQuote(text: String, line: TableRead.Line): String {
    val end = text.indexOf('\n', line.start).let { if (it < 0) text.length else it }
    return Marks.lineAt(text, line.start)?.second ?: dev.nitrate.core.writing.story.Outline.stripMarkers(text.substring(line.start.coerceAtMost(end), end)).trim()
}

/** A note on the line being read in a table read, kept as a comment on its scene quoting the line. */
@Composable
fun TableNoteDialog(ctx: StoryContext, line: TableRead.Line, onDismiss: () -> Unit) {
    val scene = ctx.scenes.lastOrNull { it.start <= line.start && it.id != null } ?: return onDismiss()
    val quote = remember { tableReadQuote(ctx.text, line) }
    var note by remember { mutableStateOf("") }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.table_note_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(listOfNotNull(line.speaker, quote).joinToString(": "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                OutlinedTextField(note, { note = it }, label = { Text(stringResource(Res.string.table_note_hint)) }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = {
                ctx.changeStory(listOf(Story.comment("c-" + newId(), "scene:${scene.id}", note.trim(), ctx.selfName, quote = quote.takeIf { it.isNotEmpty() })))
                onDismiss()
            }, enabled = note.isNotBlank()) { Text(stringResource(Res.string.table_note_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/** Which table-read lines have notes: those a comment on their scene quotes. */
fun notedLines(ctx: StoryContext, lines: List<TableRead.Line>): Set<Int> {
    val quotes = ctx.story.comments().mapNotNull { c -> c.quote?.takeIf { !c.resolved && c.parentId == null } }.toSet()
    if (quotes.isEmpty()) return emptySet()
    return lines.indices.filter { tableReadQuote(ctx.text, lines[it]) in quotes }.toSet()
}
