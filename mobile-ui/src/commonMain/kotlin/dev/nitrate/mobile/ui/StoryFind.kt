package dev.nitrate.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.nitrate.android.writing.StoryContext
import dev.nitrate.android.writing.renameCharacter
import dev.nitrate.core.writing.FindReplace
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.*
import org.jetbrains.compose.resources.stringResource

/** What's being looked for, kept by the editor so its keys can go on to the next match too. */
class FindState {
    var query by mutableStateOf("")
    var replacement by mutableStateOf("")
    var matchCase by mutableStateOf(false)
    var wholeWord by mutableStateOf(false)
    val q get() = FindReplace.Query(query, matchCase, wholeWord)

    /** The next (or previous) match from [selection] in [text]. */
    fun step(text: String, selection: TextRange, back: Boolean): IntRange? {
        val onMatch = FindReplace.find(text, q).any { it.first == selection.min && it.last + 1 == selection.max }
        return if (back) FindReplace.previous(text, q, selection.min) else FindReplace.next(text, q, if (onMatch) selection.max else selection.min)
    }
}

/**
 * Find (Ctrl+F) and replace (Ctrl+H) above the script: [text] searched, [selection] where the
 * writer is; [onSelect] shows a match, [onReplace] changes the text (and where the cursor goes).
 * Enter finds the next match, Shift+Enter the one before, Escape closes.
 */
@Composable
fun FindBar(
    state: FindState,
    text: String,
    selection: TextRange,
    replacing: Boolean,
    onSelect: (IntRange) -> Unit,
    onReplace: (String, Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val query = state.query
    val replacement = state.replacement
    val matchCase = state.matchCase
    val wholeWord = state.wholeWord
    var showReplace by remember(replacing) { mutableStateOf(replacing) }
    var replaced by remember { mutableStateOf<Int?>(null) }
    val q = FindReplace.Query(query, matchCase, wholeWord)
    val found = remember(text, query, matchCase, wholeWord) { FindReplace.find(text, q) }
    val current = found.indexOfFirst { it.first == selection.min && it.last + 1 == selection.max }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    fun next() = state.step(text, selection, back = false)?.let(onSelect)
    fun previous() = state.step(text, selection, back = true)?.let(onSelect)

    val keys = Modifier.onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (e.key) {
            Key.Enter, Key.NumPadEnter -> { if (e.isShiftPressed) previous() else next(); true }
            Key.Escape -> { onClose(); true }
            else -> false
        }
    }
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                query, { state.query = it; replaced = null },
                label = { Text(stringResource(Res.string.story_find_find)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { next() }),
                modifier = Modifier.weight(1f).focusRequester(focus).then(keys),
            )
            IconButton(onClick = ::previous, enabled = found.isNotEmpty()) { Icon(Icons.Default.KeyboardArrowUp, stringResource(Res.string.story_find_previous)) }
            IconButton(onClick = ::next, enabled = found.isNotEmpty()) { Icon(Icons.Default.KeyboardArrowDown, stringResource(Res.string.story_find_next)) }
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, stringResource(Res.string.story_find_close)) }
        }
        if (showReplace) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedTextField(replacement, { state.replacement = it }, label = { Text(stringResource(Res.string.story_find_replace_with)) }, singleLine = true, modifier = Modifier.weight(1f).then(keys))
            TextButton(onClick = {
                // Replaces the match being shown, then shows the next.
                val at = found.getOrNull(current)
                if (at == null) next() else onReplace(text.substring(0, at.first) + replacement + text.substring(at.last + 1), at.first + replacement.length)
            }, enabled = found.isNotEmpty()) { Text(stringResource(Res.string.story_find_replace)) }
            TextButton(onClick = {
                val (t, n) = FindReplace.replaceAll(text, q, replacement)
                if (n > 0) onReplace(t, selection.min.coerceAtMost(t.length))
                replaced = n
            }, enabled = found.isNotEmpty()) { Text(stringResource(Res.string.story_find_replace_all)) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(matchCase, { state.matchCase = !matchCase }, label = { Text(stringResource(Res.string.story_find_match_case)) })
            FilterChip(wholeWord, { state.wholeWord = !wholeWord }, label = { Text(stringResource(Res.string.story_find_whole_word)) })
            if (!showReplace) FilterChip(false, { showReplace = true }, label = { Text(stringResource(Res.string.story_find_replace)) })
            Text(
                when {
                    replaced != null -> stringResource(Res.string.story_find_replaced, replaced ?: 0)
                    query.isEmpty() -> ""
                    found.isEmpty() -> stringResource(Res.string.story_find_none)
                    current >= 0 -> stringResource(Res.string.story_find_count_at, current + 1, found.size)
                    else -> stringResource(Res.string.story_find_count, found.size)
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Renames a character everywhere in the script and in the Characters list. */
@Composable
fun RenameCharacterDialog(ctx: StoryContext, name: String, onMessage: (String) -> Unit, onDismiss: () -> Unit) {
    var to by remember { mutableStateOf(name) }
    val preview = remember(ctx.text, name, to) { FindReplace.renameCharacter(ctx.text, name, to, ctx.story) }
    val done = stringResource(Res.string.story_find_renamed, preview.cues, preview.mentions)
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.story_find_rename_title, name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(to, { to = it }, label = { Text(stringResource(Res.string.story_find_new_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (to.isNotBlank() && to.trim() != name) Text(
                    stringResource(Res.string.story_find_rename_preview, preview.cues, preview.mentions),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { ctx.renameCharacter(name, to); onMessage(done); onDismiss() }, enabled = to.isNotBlank() && to.trim() != name) {
                Text(stringResource(Res.string.story_find_rename))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}
