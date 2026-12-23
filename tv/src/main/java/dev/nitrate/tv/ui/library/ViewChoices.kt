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
import dev.nitrate.tv.R

/**
 * The views a list can be shown in, as chips for the caller's row: the recommended few (and the [current] one), then
 * More views, which puts the rest in its place with the first of them focused. [current] takes [first].
 */
@Composable
internal fun ViewChoices(current: BrowseView?, first: FocusRequester, onPick: (BrowseView) -> Unit) {
    var all by rememberSaveable { mutableStateOf(false) }
    // What More views adds: the first of these takes the focus the button had.
    var added by remember { mutableStateOf<BrowseView?>(null) }
    val more = remember { FocusRequester() }
    BrowseView.choices(tv = true, current, all).forEach { v ->
        FilterChip(
            selected = v == current, onClick = { onPick(v) },
            modifier = (if (v == current) Modifier.focusRequester(first) else Modifier).then(if (v == added) Modifier.focusRequester(more) else Modifier),
        ) { Text(v.label.text()) }
    }
    if (!all) FilterChip(selected = false, onClick = {
        added = BrowseView.choices(tv = true, current, all = true).first { it !in BrowseView.RECOMMENDED && it != current }
        all = true
    }) { Text(stringResource(R.string.view_choices_more)) }
    LaunchedEffect(added) { if (added != null) repeat(10) { if (runCatching { more.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; kotlinx.coroutines.delay(32) } }
}
