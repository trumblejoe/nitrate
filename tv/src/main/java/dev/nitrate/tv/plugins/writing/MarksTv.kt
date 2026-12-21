package dev.nitrate.tv.plugins.writing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.writing.StoryContext
import dev.nitrate.core.model.formatClock
import dev.nitrate.core.writing.JumpTo
import dev.nitrate.core.writing.story.Marks
import dev.nitrate.core.writing.story.Reference
import dev.nitrate.core.writing.story.Story
import dev.nitrate.core.writing.story.bookmarks
import dev.nitrate.core.writing.story.references
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.TvTextField
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton
import java.util.UUID

private fun markId(prefix: String) = prefix + UUID.randomUUID().toString().take(12)

@Composable
private fun jumpLabelTv(t: JumpTo.Target): String = when (t.kind) {
    JumpTo.Kind.SCENE -> stringResource(R.string.marks_tv_scene, t.number, t.label)
    JumpTo.Kind.PAGE -> stringResource(R.string.marks_tv_page, t.number)
    JumpTo.Kind.LINE -> stringResource(R.string.marks_tv_line, t.number)
    JumpTo.Kind.BOOKMARK -> t.label
}

/** Jump to on TV (Ctrl+G): a page, scene, line or bookmark; OK on a place goes there. */
@Composable
internal fun JumpTv(ctx: StoryContext, onGo: (Int) -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    var query by remember { mutableStateOf("") }
    val found = remember(query, ctx.text, ctx.story) { JumpTo.find(ctx.text, query, ctx.story, ctx.scenes) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvTextField(
                query, { query = it }, stringResource(R.string.marks_tv_jump_hint),
                modifier = Modifier.weight(1f).focusRequester(first),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { found.firstOrNull()?.let { onGo(it.offset) } }),
            )
            OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.marks_tv_back_to_script)) }
        }
        Text(
            when {
                query.isEmpty() && found.isEmpty() -> stringResource(R.string.marks_tv_no_bookmarks)
                found.isEmpty() -> stringResource(R.string.marks_tv_nothing)
                query.isEmpty() -> stringResource(R.string.marks_tv_bookmarks)
                else -> ""
            },
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LazyColumn(Modifier.weight(1f)) {
            items(found) { t ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ListItem(
                        selected = false,
                        onClick = { onGo(t.offset) },
                        headlineContent = { Text(jumpLabelTv(t), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = if (t.kind == JumpTo.Kind.BOOKMARK && t.number.isNotEmpty()) { { Text(stringResource(R.string.marks_tv_in_scene, t.number)) } } else null,
                        modifier = Modifier.weight(1f),
                    )
                    if (t.kind == JumpTo.Kind.BOOKMARK) {
                        val mark = ctx.story.bookmarks().firstOrNull { it.name == t.label && Marks.offsetOf(ctx.text, it, ctx.scenes) == t.offset }
                        if (mark != null) OutlinedButton(onClick = { ctx.changeStory(listOf(Story.deleteRecord(mark.record))) }) { Text(stringResource(R.string.marks_tv_remove)) }
                    }
                }
            }
        }
    }
}

/** Bookmarks the line at [cursor] on TV, or renames or removes its bookmark. */
@Composable
internal fun BookmarkTv(ctx: StoryContext, cursor: Int, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val existing = remember { Marks.bookmarkAt(ctx.text, cursor, ctx.story, ctx.scenes) }
    val at = remember { Marks.lineAt(ctx.text, cursor, ctx.scenes) }
    var name by remember { mutableStateOf(existing?.name ?: at?.second?.take(40).orEmpty().ifEmpty { at?.first?.heading?.take(40).orEmpty() }) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(if (existing != null) R.string.marks_tv_bookmark else R.string.marks_tv_bookmark_line), style = MaterialTheme.typography.titleMedium)
        if (at == null) {
            Text(stringResource(R.string.marks_tv_bookmark_no_scene), color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = onDone, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.marks_tv_back_to_script)) }
            return@Column
        }
        Text(at.first.heading, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        TvTextField(name, { name = it }, stringResource(R.string.marks_tv_bookmark_name), modifier = Modifier.fillMaxWidth().focusRequester(first))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = {
                ctx.changeStory(listOf(Marks.bookmark(existing?.id ?: markId("bm-"), name, at.first.id!!, at.second)))
                onDone()
            }, enabled = name.isNotBlank()) { Text(stringResource(R.string.marks_tv_save)) }
            if (existing != null) OutlinedButton(onClick = { ctx.changeStory(listOf(Story.deleteRecord(existing.record))); onDone() }) { Text(stringResource(R.string.marks_tv_remove_bookmark)) }
            OutlinedButton(onClick = onDone) { Text(stringResource(R.string.marks_tv_cancel)) }
        }
    }
}

/** Saves the moment playing beside the script ([title] at [positionMs]) as a reference for the scene being written. */
@Composable
internal fun MomentTv(ctx: StoryContext, itemId: String, title: String, positionMs: Long, cursor: Int, onDone: () -> Unit, modifier: Modifier = Modifier) {
    var note by remember { mutableStateOf("") }
    val scene = remember { ctx.scenes.lastOrNull { it.start <= cursor && it.id != null } }
    var forScene by remember { mutableStateOf(scene != null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.marks_tv_save_moment), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.marks_tv_moment, title, formatClock(positionMs)), style = MaterialTheme.typography.bodyLarge)
        TvTextField(note, { note = it }, stringResource(R.string.marks_tv_note_optional), modifier = Modifier.fillMaxWidth().focusRequester(first))
        if (scene != null) ListItem(
            selected = forScene,
            onClick = { forScene = !forScene },
            headlineContent = { Text(if (forScene) stringResource(R.string.marks_tv_for_scene, scene.heading) else stringResource(R.string.marks_tv_no_scene), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = {
                ctx.changeStory(listOf(Marks.reference(markId("ref-"), itemId, title, positionMs, note, scene?.id?.takeIf { forScene }, ctx.selfName)))
                onDone()
            }) { Text(stringResource(R.string.marks_tv_save)) }
            OutlinedButton(onClick = onDone) { Text(stringResource(R.string.marks_tv_cancel)) }
        }
    }
}

/** The script's reference clips: OK plays one from its moment. */
@Composable
internal fun ReferencesTv(ctx: StoryContext, refs: List<Reference> = ctx.story.references(), modifier: Modifier = Modifier) {
    LazyColumn(modifier) {
        item {
            Text(
                if (refs.isEmpty()) stringResource(R.string.marks_tv_no_references) else pluralStringResource(R.plurals.marks_tv_reference_count, refs.size, refs.size),
                style = MaterialTheme.typography.labelLarge,
            )
        }
        items(refs, key = { it.id }) { r -> ReferenceRowTv(ctx, r) }
    }
}

/** One reference clip: OK plays it from its moment; Remove takes it off the script. */
@Composable
internal fun ReferenceRowTv(ctx: StoryContext, r: Reference) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ListItem(
            selected = false,
            onClick = { ctx.playReference?.invoke(r) },
            enabled = ctx.playReference != null,
            headlineContent = { Text(stringResource(R.string.marks_tv_moment, r.title, formatClock(r.positionMs)), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            supportingContent = {
                val scene = r.sceneId?.let { id -> ctx.scenes.firstOrNull { it.id == id } }?.heading
                Text(listOfNotNull(r.note.takeIf { it.isNotBlank() }, scene, r.authorName).joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis)
            },
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(onClick = { ctx.changeStory(listOf(Story.deleteRecord(r.record))) }) { Text(stringResource(R.string.marks_tv_remove)) }
    }
}
