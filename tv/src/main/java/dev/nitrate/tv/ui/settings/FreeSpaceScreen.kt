package dev.nitrate.tv.ui.settings

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.android.words.said
import dev.nitrate.android.words.string
import dev.nitrate.android.words.text
import dev.nitrate.core.admin.SpaceAge
import dev.nitrate.core.admin.SpaceAsk
import dev.nitrate.core.admin.SpaceOverview
import dev.nitrate.core.admin.SpaceTitle
import dev.nitrate.core.admin.bytesLabel
import dev.nitrate.core.model.CollectionKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.lists.TvDialog
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton
import kotlinx.coroutines.launch

private val SPACE_LIBRARIES = setOf(CollectionKind.MOVIES, CollectionKind.TV_SHOWS, CollectionKind.MIXED)

/**
 * Settings → Tools → Free up space (admins, Companion feature `space`): the films and shows nobody
 * has watched for a long time and nobody is keeping, biggest first. It only suggests: Delete asks
 * first, and the server checks again before anything goes. OK on a title opens its page.
 */
@Composable
fun FreeSpaceScreen(container: AppContainer, onOpen: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val companion by container.companion.collectAsState()
    val available = companion?.features?.contains(SpaceOverview.FEATURE) == true
    val libraries by produceState(emptyList<MediaItem>()) {
        value = runCatching { container.server.views() }.getOrDefault(emptyList()).filter { it.collection in SPACE_LIBRARIES }
    }
    var ask by remember { mutableStateOf(container.lastSpace?.first ?: SpaceAsk()) }
    var shown by remember { mutableStateOf(container.lastSpace) }
    var tries by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var news by remember { mutableStateOf<String?>(null) }
    var confirming by remember { mutableStateOf<SpaceTitle?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    val lines = remember { mutableMapOf<String, FocusRequester>() }
    LaunchedEffect(available, ask, tries) {
        if (!available || (shown?.first == ask && tries == 0)) return@LaunchedEffect
        shown = null
        error = null
        runCatching { container.spaceOverview(ask) }
            .onSuccess { shown = ask to it }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; error = context.getString(R.string.free_space_failed, it.said() ?: it::class.simpleName.orEmpty()) }
    }
    fun delete(title: SpaceTitle) {
        val (asked, list) = shown ?: return
        val at = list.titles.indexOf(title)
        val beside = list.titles.getOrNull(at + 1) ?: list.titles.getOrNull(at - 1)
        scope.launch {
            deleting = true
            val name = title.title.string()
            news = context.getString(R.string.free_space_deleting, name)
            runCatching { container.deleteForSpace(asked, list, title) }
                .onSuccess { left ->
                    if (shown?.first == asked) shown = asked to left
                    news = context.getString(R.string.free_space_deleted, name, bytesLabel(title.bytes).string())
                    // The line it was on is gone: the one that takes its place has focus, never nowhere.
                    if (runCatching { lines[beside?.id]?.requestFocus() }.getOrNull() != true) runCatching { first.requestFocus() }
                }
                .onFailure { news = context.getString(R.string.free_space_delete_failed, name, it.said() ?: it::class.simpleName.orEmpty()) }
            deleting = false
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 58.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item(key = "head") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.free_space_title), style = MaterialTheme.typography.headlineMedium)
                if (!available) {
                    // Focus has somewhere to be.
                    Text(stringResource(R.string.companion_required), modifier = Modifier.focusRequester(first).focusable())
                    return@Column
                }
                Text(stringResource(R.string.free_space_intro), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 820.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(start = 8.dp, end = 20.dp), modifier = Modifier.offset(x = (-8).dp)) {
                    item { FilterChip(ask.libraryId == null, { ask = ask.copy(libraryId = null) }, modifier = Modifier.focusRequester(first), enabled = !deleting) { Text(stringResource(R.string.free_space_all_libraries)) } }
                    items(libraries, key = { it.id }) { l -> FilterChip(ask.libraryId == l.id, { ask = ask.copy(libraryId = l.id) }, enabled = !deleting) { Text(l.name) } }
                }
                Text(stringResource(R.string.free_space_not_watched_for), style = MaterialTheme.typography.titleSmall)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(start = 8.dp, end = 20.dp), modifier = Modifier.offset(x = (-8).dp)) {
                    items(SpaceAge.entries) { a -> FilterChip(ask.age == a, { ask = ask.aged(a) }, enabled = !deleting) { Text(a.label.text()) } }
                    item { FilterChip(ask.watched, { ask = ask.toggleWatched() }, enabled = !deleting, modifier = Modifier.padding(start = 16.dp)) { Text(stringResource(R.string.free_space_watched_once)) } }
                }
                if (shown == null && error == null) Text(stringResource(R.string.free_space_reading), color = MaterialTheme.colorScheme.onSurfaceVariant)
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = { tries++ }) { Text(stringResource(R.string.free_space_read_again)) }
                }
            }
        }
        val o = shown?.second?.takeIf { available } ?: return@LazyColumn
        item(key = "total") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                Text(bytesLabel(o.freeBytes).text(), style = MaterialTheme.typography.displaySmall)
                Column(Modifier.weight(1f)) {
                    Text(o.summary.text())
                    if (o.kept > 0) Text(pluralStringResource(R.plurals.free_space_kept, o.kept, o.kept), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (o.titles.size < o.freeItems) Text(stringResource(R.string.free_space_first_of, o.titles.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    news?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                }
                OutlinedButton(onClick = { tries++ }, enabled = !deleting) { Text(stringResource(R.string.free_space_read_again)) }
            }
        }
        if (o.titles.isEmpty()) item(key = "none") { Text(stringResource(if (ask.watched) R.string.free_space_nothing_watched else R.string.free_space_nothing)) }
        items(o.titles, key = { it.id }) { t ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                ListItem(
                    selected = false,
                    onClick = { onOpen(t.id) },
                    headlineContent = { Text(t.title.text()) },
                    supportingContent = { Text(listOfNotNull(t.detail.text(), stringResource(R.string.free_space_cannot_delete).takeIf { !t.deletable }).joinToString("\n")) },
                    trailingContent = { Text(bytesLabel(t.bytes).text(), style = MaterialTheme.typography.titleMedium) },
                    modifier = Modifier.weight(1f).focusRequester(lines.getOrPut(t.id) { FocusRequester() }),
                )
                if (t.deletable) {
                    val named = stringResource(R.string.free_space_delete_named, t.title.text())
                    // Not disabled while one is being deleted: it would lose focus.
                    OutlinedButton(onClick = { if (!deleting) confirming = t }, modifier = Modifier.semantics { contentDescription = named }) { Text(stringResource(R.string.free_space_delete)) }
                }
            }
        }
    }
    LaunchedEffect(available) {
        // The list places its first line a frame or more later: asked again until it takes.
        repeat(20) { kotlinx.coroutines.android.awaitFrame(); if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; kotlinx.coroutines.delay(50) }
    }

    confirming?.let { t ->
        val cancel = remember { FocusRequester() }
        TvDialog({ confirming = null }, width = 560) {
            // Asked for inside the dialog: its window has to be there first.
            TakeFocus(cancel, t.id)
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(stringResource(R.string.free_space_confirm_title, t.title.text()), style = MaterialTheme.typography.headlineSmall)
                Text(pluralStringResource(R.plurals.free_space_confirm_text, t.files, t.files, bytesLabel(t.bytes).text()), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    // Cancel has focus: a second press of OK never deletes.
                    OutlinedButton(onClick = { confirming = null }, modifier = Modifier.focusRequester(cancel)) { Text(stringResource(R.string.cancel)) }
                    Button(onClick = { confirming = null; delete(t) }) { Text(stringResource(R.string.free_space_delete)) }
                }
            }
        }
    }
}
