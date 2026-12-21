package dev.nitrate.tv.plugins.writing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.core.writing.FindReplace
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.TvTextField
import dev.nitrate.tv.ui.theme.OutlinedButton

/** What's being looked for, kept by the editor so its keys (F3, Enter on a match) can go on too. */
internal class TvFindState {
    var query by mutableStateOf("")
    var replacement by mutableStateOf("")
    var matchCase by mutableStateOf(false)
    var wholeWord by mutableStateOf(false)
    val q get() = FindReplace.Query(query, matchCase, wholeWord)

    fun onMatch(text: String, selection: TextRange) =
        query.isNotEmpty() && FindReplace.find(text, q).any { it.first == selection.min && it.last + 1 == selection.max }

    fun step(text: String, selection: TextRange, back: Boolean): IntRange? =
        if (back) FindReplace.previous(text, q, selection.min) else FindReplace.next(text, q, if (onMatch(text, selection)) selection.max else selection.min)
}

/**
 * Find and replace above the script (the editor's Find button, or Ctrl+F; Ctrl+H for replace):
 * Previous and Next show a match in the script (focus goes there, so it scrolls to it; Up comes
 * back here), Replace changes the one shown, Replace all every one.
 */
@Composable
internal fun FindTv(
    state: TvFindState,
    text: String,
    selection: TextRange,
    onSelect: (IntRange) -> Unit,
    onReplace: (String, Int) -> Unit,
    onClose: () -> Unit,
) {
    val found = remember(text, state.query, state.matchCase, state.wholeWord) { FindReplace.find(text, state.q) }
    val current = found.indexOfFirst { it.first == selection.min && it.last + 1 == selection.max }
    var replaced by remember { mutableStateOf<Int?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    fun step(back: Boolean) = state.step(text, selection, back)?.let(onSelect)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TvTextField(
                state.query, { state.query = it; replaced = null }, stringResource(R.string.find_tv_find),
                modifier = Modifier.weight(1f).focusRequester(first),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { step(false) }),
            )
            TvTextField(state.replacement, { state.replacement = it }, stringResource(R.string.find_tv_replace_with), modifier = Modifier.weight(1f))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { step(true) }, enabled = found.isNotEmpty()) { Text(stringResource(R.string.find_tv_previous)) }
            OutlinedButton(onClick = { step(false) }, enabled = found.isNotEmpty()) { Text(stringResource(R.string.find_tv_next)) }
            OutlinedButton(onClick = {
                val at = found.getOrNull(current)
                if (at == null) step(false) else onReplace(text.substring(0, at.first) + state.replacement + text.substring(at.last + 1), at.first + state.replacement.length)
            }, enabled = found.isNotEmpty()) { Text(stringResource(R.string.find_tv_replace)) }
            OutlinedButton(onClick = {
                val (t, n) = FindReplace.replaceAll(text, state.q, state.replacement)
                if (n > 0) onReplace(t, selection.min.coerceAtMost(t.length))
                replaced = n
            }, enabled = found.isNotEmpty()) { Text(stringResource(R.string.find_tv_replace_all)) }
            FilterChip(selected = state.matchCase, onClick = { state.matchCase = !state.matchCase }) { Text(stringResource(R.string.find_tv_match_case)) }
            FilterChip(selected = state.wholeWord, onClick = { state.wholeWord = !state.wholeWord }) { Text(stringResource(R.string.find_tv_whole_word)) }
            OutlinedButton(onClick = onClose) { Text(stringResource(R.string.find_tv_close)) }
            Text(
                when {
                    replaced != null -> stringResource(R.string.find_tv_replaced, replaced ?: 0)
                    state.query.isEmpty() -> ""
                    found.isEmpty() -> stringResource(R.string.find_tv_none)
                    current >= 0 -> stringResource(R.string.find_tv_count_at, current + 1, found.size)
                    else -> stringResource(R.string.find_tv_count, found.size)
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(140.dp),
            )
        }
    }
}
