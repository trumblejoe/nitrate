package dev.nitrate.tv.ui.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.core.pages.PageKeys
import dev.nitrate.android.AppContainer
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/**
 * Asks before a change that reaches past what's in front of you (the Default Layout, a page's own
 * layout removed): [title], what it does in [lines], then [action] and Cancel. Cancel takes focus, so
 * a stray OK changes nothing.
 */
@Composable
internal fun ConfirmChange(title: String, lines: List<String>, action: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val cancel = remember { FocusRequester() }
    dev.nitrate.tv.ui.lists.TvDialog(onDismiss, width = 560) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        lines.forEach { Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRequester(cancel)) { Text(stringResource(R.string.cancel)) }
            Button(onClick = { onConfirm(); onDismiss() }) { Text(action) }
        }
    }
    // The dialog's window comes up a frame or two later: asked until it's there.
    LaunchedEffect(Unit) { repeat(12) { kotlinx.coroutines.android.awaitFrame(); if (runCatching { cancel.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; kotlinx.coroutines.delay(30) } }
}

/** Every page that has a layout (Home, the libraries with pages of rows, your pages, More from… pages), by page key. */
@Composable
internal fun rememberLayoutPages(container: AppContainer): List<Pair<String, String>> {
    val libraries = dev.nitrate.tv.ui.home.rememberLibraries(container)
    val pages = rememberCustomPages(container)
    val homeName = stringResource(R.string.confirm_change_page_home)
    val moreFromName = stringResource(R.string.confirm_change_page_more_from)
    return androidx.compose.runtime.remember(libraries, pages) {
        listOf(PageKeys.HOME to homeName) +
            libraries.filter { it.collection != dev.nitrate.core.model.CollectionKind.LIVE_TV && it.collection != dev.nitrate.core.model.CollectionKind.PLAYLISTS }
                .map { PageKeys.library(it.id) to it.name.orEmpty() } +
            pages.map { PageKeys.custom(it.id) to it.title } +
            (PageKeys.MORE_FROM to moreFromName)
    }
}

/**
 * What a change to the Default Layout changes, in words: the pages using it (but [except], the page
 * it's saved from), and those keeping their own.
 */
@Composable
internal fun defaultLayoutLines(container: AppContainer, prefs: dev.nitrate.core.pages.DisplayPrefs, except: String? = null): List<String> {
    val pages = rememberLayoutPages(container)
    val using = dev.nitrate.core.pages.PageLooks.usingDefault(prefs, pages.map { it.first }).filter { except == null || dev.nitrate.core.pages.PageLooks.ownerOf(it) != dev.nitrate.core.pages.PageLooks.ownerOf(except) }
    val keeping = dev.nitrate.core.pages.PageLooks.ownLayouts(prefs).filter { except == null || it != dev.nitrate.core.pages.PageLooks.ownerOf(except) }
    fun names(keys: List<String>) = keys.mapNotNull { k -> pages.firstOrNull { it.first == k }?.second }.joinToString(", ")
    return buildList {
        if (using.isNotEmpty()) add(stringResource(R.string.confirm_change_using_default, names(using)))
        if (keeping.isNotEmpty()) names(keeping).takeIf { it.isNotEmpty() }?.let { add(stringResource(R.string.confirm_change_keeping_own, it)) }
    }
}
