package dev.nitrate.mobile.ui

import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.MediaKind
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateListOf
import dev.nitrate.core.lists.AddToLists
import dev.nitrate.core.lists.ListChoices
import dev.nitrate.core.lists.ListKind
import dev.nitrate.core.lists.ListResult
import dev.nitrate.core.lists.ListTarget
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.lists_add
import dev.nitrate.mobile.ui.res.lists_add_to_selection
import dev.nitrate.mobile.ui.res.lists_added_title
import dev.nitrate.mobile.ui.res.lists_adding
import dev.nitrate.mobile.ui.res.lists_back
import dev.nitrate.mobile.ui.res.lists_done
import dev.nitrate.mobile.ui.res.lists_loading
import dev.nitrate.mobile.ui.res.lists_name
import dev.nitrate.mobile.ui.res.lists_name_new
import dev.nitrate.mobile.ui.res.lists_new_kind
import dev.nitrate.mobile.ui.res.lists_new_row
import dev.nitrate.mobile.ui.res.lists_none
import dev.nitrate.mobile.ui.res.lists_result
import dev.nitrate.mobile.ui.res.lists_result_failed
import dev.nitrate.mobile.ui.res.lists_review
import dev.nitrate.mobile.ui.res.lists_review_count
import dev.nitrate.mobile.ui.res.lists_review_title
import dev.nitrate.mobile.ui.res.lists_title
import dev.nitrate.mobile.ui.res.lists_tab_playlists
import dev.nitrate.mobile.ui.res.lists_tab_collections
import dev.nitrate.mobile.ui.res.lists_tab_playlists_count
import dev.nitrate.mobile.ui.res.lists_tab_collections_count
import dev.nitrate.mobile.ui.res.lists_tab_playlists_picked
import dev.nitrate.mobile.ui.res.lists_tab_collections_picked
import dev.nitrate.mobile.ui.res.lists_will_be_added
import org.jetbrains.compose.resources.stringResource

/**
 * Adds [item] to any number of playlists and collections (collections only for accounts allowed
 * to manage them), new or existing: tick them on two tabs (counts on each, so collections are never
 * hidden behind a long playlist list), review where it will go, then add.
 */
@Composable
fun AddToListDialog(actions: AppActions, item: MediaItem, onDismiss: () -> Unit) {
    val server = actions.server
    val scope = rememberCoroutineScope()
    val account by actions.container.account.collectAsState()
    val canCollect = account?.canManageCollections == true
    val choices by rememberListChoices(server, canCollect)
    val selected = remember { mutableStateListOf<ListTarget>() }
    val created = remember { mutableStateListOf<ListTarget>() }
    var tab by remember { mutableStateOf(ListKind.PLAYLIST) }
    var naming by remember { mutableStateOf<ListKind?>(null) }
    var reviewing by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<ListResult>?>(null) }
    fun toggle(t: ListTarget) { if (selected.any { it.key == t.key }) selected.removeAll { it.key == t.key } else selected += t }

    results?.let { done ->
        NitrateDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(Res.string.lists_added_title, item.displayTitle)) },
            text = {
                Column(Modifier.heightIn(max = 420.dp).fadingScroll(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    done.forEach { r ->
                        Text(
                            (if (r.error == null) "✓  " else "✗  ") + (r.error?.let { stringResource(Res.string.lists_result_failed, r.target.kind.label.replaceFirstChar(Char::uppercase), r.target.name, it) } ?: stringResource(Res.string.lists_result, r.target.kind.label.replaceFirstChar(Char::uppercase), r.target.name)),
                            color = if (r.error == null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.lists_done)) } },
        )
        return
    }
    if (reviewing) {
        NitrateDialog(
            onDismissRequest = { if (!working) reviewing = false },
            title = { Text(stringResource(Res.string.lists_review_title, AddToLists.summary(selected))) },
            text = {
                Column(Modifier.heightIn(max = 420.dp).fadingScroll(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(Res.string.lists_will_be_added, item.displayTitle), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    ListKind.entries.forEach { kind ->
                        val these = selected.filter { it.kind == kind }
                        if (these.isNotEmpty()) {
                            Text(kind.plural, style = MaterialTheme.typography.labelLarge, color = accentColor(), modifier = Modifier.padding(top = 8.dp))
                            these.forEach { t -> Text("•  " + if (t.isNew) stringResource(Res.string.lists_name_new, t.name) else t.name) }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !working, onClick = {
                    working = true
                    scope.launch { results = AddToLists.apply(server, item, selected.toList(), item.mediaKind == MediaKind.AUDIO); working = false }
                }) { Text(if (working) stringResource(Res.string.lists_adding) else stringResource(Res.string.lists_add)) }
            },
            dismissButton = { TextButton(enabled = !working, onClick = { reviewing = false }) { Text(stringResource(Res.string.lists_back)) } },
        )
        return
    }
    naming?.let { kind ->
        var name by remember(kind) { mutableStateOf("") }
        NitrateDialog(
            onDismissRequest = { naming = null },
            title = { Text(stringResource(Res.string.lists_new_kind, kind.label)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(stringResource(Res.string.lists_name)) }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    val t = ListTarget(kind, null, name.trim())
                    if (created.none { it.key == t.key }) created += t
                    if (selected.none { it.key == t.key }) selected += t
                    naming = null
                }) { Text(stringResource(Res.string.lists_add_to_selection)) }
            },
            dismissButton = { TextButton(onClick = { naming = null }) { Text(stringResource(Res.string.cancel)) } },
        )
        return
    }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.lists_title, item.displayTitle)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (canCollect) {
                    TaskTabs(
                        ListKind.entries.map { kind ->
                            val count = choices?.let { if (kind == ListKind.PLAYLIST) it.playlists.size else it.collections.size }
                            val picked = selected.count { it.kind == kind }
                            val playlists = kind == ListKind.PLAYLIST
                            when {
                                count == null -> stringResource(if (playlists) Res.string.lists_tab_playlists else Res.string.lists_tab_collections)
                                picked == 0 -> stringResource(if (playlists) Res.string.lists_tab_playlists_count else Res.string.lists_tab_collections_count, count)
                                else -> stringResource(if (playlists) Res.string.lists_tab_playlists_picked else Res.string.lists_tab_collections_picked, count, picked)
                            }
                        },
                        tab.ordinal, onSelect = { tab = ListKind.entries[it] }, edge = 0.dp,
                    )
                }
                val existing = choices?.let { if (tab == ListKind.PLAYLIST) it.playlists else it.collections }
                FadingLazyColumn(Modifier.heightIn(max = 380.dp)) {
                    item(key = "new") { Row({ naming = tab }, stringResource(Res.string.lists_new_row, tab.label)) }
                    val all = created.filter { it.kind == tab } + existing.orEmpty()
                    items(all.size, key = { all[it].key }) { i ->
                        val t = all[i]
                        val on = selected.any { it.key == t.key }
                        ListItem(
                            modifier = Modifier.fillMaxWidth().toggleable(value = on, role = androidx.compose.ui.semantics.Role.Checkbox) { toggle(t) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = { androidx.compose.material3.Checkbox(checked = on, onCheckedChange = null) },
                            headlineContent = { Text(if (t.isNew) stringResource(Res.string.lists_name_new, t.name) else t.name) },
                        )
                    }
                    if (existing == null) item(key = "loading") {
                        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(stringResource(Res.string.lists_loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else if (all.isEmpty()) item(key = "none") {
                        Text(stringResource(Res.string.lists_none), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = selected.isNotEmpty(), onClick = { reviewing = true }) { Text(if (selected.isEmpty()) stringResource(Res.string.lists_review) else stringResource(Res.string.lists_review_count, selected.size)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Row(onClick: () -> Unit, label: String) {
    ListItem(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        headlineContent = { Text(label) },
    )
}
