package dev.nitrate.mobile.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.companion_required
import dev.nitrate.mobile.ui.res.free_space_all_libraries
import dev.nitrate.mobile.ui.res.free_space_cannot_delete
import dev.nitrate.mobile.ui.res.free_space_confirm_text
import dev.nitrate.mobile.ui.res.free_space_confirm_title
import dev.nitrate.mobile.ui.res.free_space_delete
import dev.nitrate.mobile.ui.res.free_space_delete_failed
import dev.nitrate.mobile.ui.res.free_space_delete_named
import dev.nitrate.mobile.ui.res.free_space_deleted
import dev.nitrate.mobile.ui.res.free_space_deleting
import dev.nitrate.mobile.ui.res.free_space_failed
import dev.nitrate.mobile.ui.res.free_space_first_of
import dev.nitrate.mobile.ui.res.free_space_intro
import dev.nitrate.mobile.ui.res.free_space_kept
import dev.nitrate.mobile.ui.res.free_space_not_watched_for
import dev.nitrate.mobile.ui.res.free_space_nothing
import dev.nitrate.mobile.ui.res.free_space_nothing_watched
import dev.nitrate.mobile.ui.res.free_space_read_again
import dev.nitrate.mobile.ui.res.free_space_reading
import dev.nitrate.mobile.ui.res.free_space_title
import dev.nitrate.mobile.ui.res.free_space_watched_once
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private val SPACE_LIBRARIES = setOf(CollectionKind.MOVIES, CollectionKind.TV_SHOWS, CollectionKind.MIXED)

/**
 * Settings → Tools → Free up space (admins, Companion feature `space`): the films and shows nobody
 * has watched for a long time and nobody is keeping, biggest first. It only suggests: Delete asks
 * first, and the server checks again before anything goes. A title opens its page.
 */
@Composable
fun FreeSpaceScreen(actions: AppActions) {
    val container = actions.container
    val scope = rememberCoroutineScope()
    val companion by container.companion.collectAsState()
    val available = companion?.features?.contains(SpaceOverview.FEATURE) == true
    val libraries by produceState(emptyList<MediaItem>()) {
        value = runCatching { actions.server.views() }.getOrDefault(emptyList()).filter { it.collection in SPACE_LIBRARIES }
    }
    var ask by remember { mutableStateOf(container.lastSpace?.first ?: SpaceAsk()) }
    var shown by remember { mutableStateOf(container.lastSpace) }
    var tries by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var news by remember { mutableStateOf<String?>(null) }
    var confirming by remember { mutableStateOf<SpaceTitle?>(null) }
    var deleting by remember { mutableStateOf(false) }
    LaunchedEffect(available, ask, tries) {
        if (!available || (shown?.first == ask && tries == 0)) return@LaunchedEffect
        shown = null
        error = null
        runCatching { container.spaceOverview(ask) }
            .onSuccess { shown = ask to it }
            .onFailure { if (it is CancellationException) throw it; error = getString(Res.string.free_space_failed, it.said() ?: it::class.simpleName.orEmpty()) }
    }
    fun delete(title: SpaceTitle) {
        val (asked, list) = shown ?: return
        scope.launch {
            deleting = true
            val name = title.title.string()
            news = getString(Res.string.free_space_deleting, name)
            runCatching { container.deleteForSpace(asked, list, title) }
                .onSuccess { left ->
                    if (shown?.first == asked) shown = asked to left
                    news = getString(Res.string.free_space_deleted, name, bytesLabel(title.bytes).string())
                }
                .onFailure { news = getString(Res.string.free_space_delete_failed, name, it.said() ?: it::class.simpleName.orEmpty()) }
            deleting = false
        }
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item("head") {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(Res.string.free_space_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (!available) {
                    Text(stringResource(Res.string.companion_required), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    return@Column
                }
                Text(stringResource(Res.string.free_space_intro), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(ask.libraryId == null, { ask = ask.copy(libraryId = null) }, enabled = !deleting, label = { Text(stringResource(Res.string.free_space_all_libraries)) })
                    libraries.forEach { l -> FilterChip(ask.libraryId == l.id, { ask = ask.copy(libraryId = l.id) }, enabled = !deleting, label = { Text(l.name) }) }
                }
                Text(stringResource(Res.string.free_space_not_watched_for), style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SpaceAge.entries.forEach { a -> FilterChip(ask.age == a, { ask = ask.aged(a) }, enabled = !deleting, label = { Text(a.label.text()) }) }
                }
                FilterChip(ask.watched, { ask = ask.toggleWatched() }, enabled = !deleting, label = { Text(stringResource(Res.string.free_space_watched_once)) })
                if (shown == null && error == null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(Modifier.padding(4.dp))
                    Text(stringResource(Res.string.free_space_reading), style = MaterialTheme.typography.bodySmall)
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = { tries++ }) { Text(stringResource(Res.string.free_space_read_again)) }
                }
            }
        }
        val o = shown?.second?.takeIf { available } ?: return@LazyColumn
        item("total") {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(bytesLabel(o.freeBytes).text(), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                Text(o.summary.text(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (o.kept > 0) Text(pluralStringResource(Res.plurals.free_space_kept, o.kept, o.kept), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (o.titles.size < o.freeItems) Text(stringResource(Res.string.free_space_first_of, o.titles.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { tries++ }, enabled = !deleting) { Text(stringResource(Res.string.free_space_read_again)) }
                news?.let { Text(it, color = accentColor()) }
            }
        }
        if (o.titles.isEmpty()) item("none") { Text(stringResource(if (ask.watched) Res.string.free_space_nothing_watched else Res.string.free_space_nothing), Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp)) }
        items(o.titles, key = { it.id }) { t ->
            Row(
                Modifier.fillMaxWidth().pressable({ actions.nav.navigate(DetailsRoute(t.id)) }).padding(horizontal = ScreenPadding, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(t.title.text(), style = MaterialTheme.typography.titleSmall)
                    Text(t.detail.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!t.deletable) Text(stringResource(Res.string.free_space_cannot_delete), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(bytesLabel(t.bytes).text(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    if (t.deletable) {
                        val named = stringResource(Res.string.free_space_delete_named, t.title.text())
                        TextButton(onClick = { confirming = t }, enabled = !deleting, modifier = Modifier.semantics { contentDescription = named }) { Text(stringResource(Res.string.free_space_delete)) }
                    }
                }
            }
        }
    }

    confirming?.let { t ->
        NitrateDialog(
            onDismissRequest = { confirming = null },
            title = { Text(stringResource(Res.string.free_space_confirm_title, t.title.text())) },
            text = { Text(pluralStringResource(Res.plurals.free_space_confirm_text, t.files, t.files, bytesLabel(t.bytes).text())) },
            confirmButton = { TextButton(onClick = { confirming = null; delete(t) }) { Text(stringResource(Res.string.free_space_delete), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirming = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}
