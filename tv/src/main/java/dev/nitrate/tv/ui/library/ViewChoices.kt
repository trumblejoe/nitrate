package dev.nitrate.tv.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.FilterChip
import androidx.tv.material3.Text
import dev.nitrate.android.words.text
import dev.nitrate.core.pages.BrowseView
import dev.nitrate.core.pages.shortList
import dev.nitrate.tv.R

/**
 * The views a list can be shown in, as chips for the caller's row: the recommended few (and the [current] one), then
 * More views, which puts the rest in its place with the first of them focused. [current] takes [first].
 */
@Composable
internal fun ViewChoices(current: BrowseView?, first: FocusRequester, onPick: (BrowseView) -> Unit) =
    ShortChoices(BrowseView.entries, BrowseView.RECOMMENDED, current, stringResource(R.string.view_choices_more), first, { it.label.text() }, onPick)

/** A long list of choices as chips for the caller's row: core [shortList], then [more], which puts the rest in its place with the first of them focused. */
@Composable
internal fun <T : Any> ShortChoices(all: List<T>, recommended: List<T>, current: T?, more: String, first: FocusRequester?, label: @Composable (T) -> String, onPick: (T) -> Unit) {
    var everything by rememberSaveable { mutableStateOf(false) }
    // What More adds: the first of these takes the focus the button had.
    var added by remember { mutableStateOf<T?>(null) }
    val moreFocus = remember { FocusRequester() }
    // More stays until that focus has moved: going first would drop focus out of the row for a moment.
    var moved by rememberSaveable { mutableStateOf(false) }
    shortList(all, recommended, current, everything).forEach { v ->
        FilterChip(
            selected = v == current, onClick = { onPick(v) },
            modifier = (if (v == current && first != null) Modifier.focusRequester(first) else Modifier).then(if (v == added) Modifier.focusRequester(moreFocus) else Modifier),
        ) { Text(label(v)) }
    }
    if (!moved) FilterChip(selected = false, onClick = {
        added = all.first { it !in recommended && it != current }
        everything = true
    }) { Text(more) }
    LaunchedEffect(added) { if (added != null) {
        for (i in 1..10) { if (runCatching { moreFocus.requestFocus() }.getOrDefault(false)) break; kotlinx.coroutines.delay(32) }
        moved = true
    } }
}
