package dev.raven.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.raven.android.playlists.AddingToWatchlist
import dev.raven.android.playlists.MoveStep
import dev.raven.android.playlists.MovingTitle
import dev.raven.android.playlists.WatchlistLine
import dev.raven.android.playlists.WatchlistStep
import dev.raven.android.words.said
import dev.raven.android.words.text
import dev.raven.core.model.ImageKind
import dev.raven.core.playlists.HeldCard
import dev.raven.core.playlists.ShownTitle
import dev.raven.core.playlists.Watchlist
import dev.raven.core.playlists.WatchlistAction
import dev.raven.core.playlists.WatchlistNameAction
import dev.raven.core.playlists.WatchlistTitle
import dev.raven.core.playlists.WatchlistWords
import dev.raven.core.playlists.Watchlists
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** The user's watchlists, and one of them. */
@Serializable object WatchlistsRoute
@Serializable data class WatchlistRoute(val listId: String)

/** [action] on [shown] (`ShownTitle.actions`), a question at a time. */
@Composable
fun WatchlistActionSheet(actions: AppActions, shown: ShownTitle, action: WatchlistAction, onDismiss: () -> Unit) {
    val lists by actions.container.watchlists.lists.collectAsState()
    when (action) {
        WatchlistAction.ADD -> WatchlistSheet(actions, shown.title, null, onDismiss = onDismiss)
        WatchlistAction.MOVE -> MoveSheet(actions, shown.title, remember { lists.firstOrNull { it.id == shown.listId } }, onDismiss)
        WatchlistAction.REMOVE -> remember { lists.firstOrNull { it.id == shown.listId } }?.let { RemoveSheet(actions, shown.title, it, onDismiss) }
    }
}

/** What a [held] card of Continue Watching and Next Up can do: its title's page, the watchlists, and Manage for those who may. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HeldCardSheet(actions: AppActions, held: HeldCard, onDismiss: () -> Unit) {
    var chosen by remember { mutableStateOf<WatchlistAction?>(null) }
    val action = chosen
    if (action != null && held.shown != null) return WatchlistActionSheet(actions, held.shown!!, action, onDismiss)
    val account by actions.container.account.collectAsState()
    val canManage by produceState(held.managed != null && account?.isAdmin == true, held, account) { value = held.managed?.let { actions.container.canManageMetadata(it) } == true }
    RavenSheet(onDismiss) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Heading(held.title.name, null)
            ListChoice(WatchlistWords.goToTitle.text(), null) { onDismiss(); actions.open(held.page) }
            held.shown?.let { s -> s.actions.forEach { a -> ListChoice(s.label(a).text(), null) { chosen = a } } }
            if (canManage) held.managed?.let { id -> ListChoice(WatchlistWords.manage.text(), null) { onDismiss(); actions.nav.navigate(ManageItemRoute(id)) } }
        }
    }
}

@Composable
private fun RemoveSheet(actions: AppActions, title: WatchlistTitle, list: Watchlist, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }
    RavenDialog(
        onDismissRequest = onDismiss, title = { Text(WatchlistWords.askRemove(title.name, list.name).text()) }, text = { Text(problem ?: WatchlistWords.removeAbout.text()) },
        confirmButton = {
            TextButton(onClick = { scope.launch { runCatching { actions.container.watchlists.remove(list.id, title.id) }.onSuccess { onDismiss() }.onFailure { problem = it.said() } } }) { Text(WatchlistWords.remove.text()) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(WatchlistWords.cancel.text()) } },
    )
}

/** Moving [title] off [from] (null: Individual), a question at a time ([MovingTitle]). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoveSheet(actions: AppActions, title: WatchlistTitle, from: Watchlist?, onDismiss: () -> Unit) {
    val container = actions.container
    val scope = rememberCoroutineScope()
    val moving = remember(title.id) { MovingTitle(title, from, container.watchlists, container.playlists, scope) }
    val step by moving.step.collectAsState()
    val busy by moving.busy.collectAsState()
    val failed by moving.failed.collectAsState()
    RavenSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when (val s = step) {
                MoveStep.Places -> {
                    val lists by container.watchlists.lists.collectAsState()
                    Heading(WatchlistWords.move(from != null).text(), title.name)
                    LazyColumn(Modifier.weight(1f, fill = false)) {
                        if (moving.offersIndividual) item(key = "own") { ListChoice(WatchlistWords.individual.text(), WatchlistWords.individualAbout.text()) { moving.toIndividual() } }
                        items(lists.filter { it.id != from?.id }, key = { it.id }) { l -> ListChoice(l.name, WatchlistWords.count(l.titles.size).text(), on = l.holds(title.id)) { moving.to(l) } }
                        item(key = "new") { ListChoice(WatchlistWords.new.text(), null, icon = Icons.Default.Add) { moving.naming() } }
                    }
                }
                MoveStep.Naming -> {
                    var name by remember { mutableStateOf("") }
                    Heading(WatchlistWords.new.text(), WatchlistWords.about.text())
                    NameField(name, Modifier.fillMaxWidth().padding(horizontal = ScreenPadding)) { name = it }
                    Row(Modifier.padding(horizontal = 8.dp)) {
                        TextButton(onClick = { moving.create(name) }, enabled = name.isNotBlank() && !busy) { Text(WatchlistWords.create.text()) }
                        TextButton(onClick = { moving.back() }) { Text(WatchlistWords.back.text()) }
                    }
                }
                is MoveStep.Which -> {
                    Heading(WatchlistWords.which(s.name).text(), title.name)
                    listOf(s.previous, s.new).forEach { p -> ListChoice(p.label.text(), p.about.text()) { moving.choose(p) } }
                }
                is MoveStep.Done -> {
                    Heading(s.said.text(), null)
                    TextButton(onClick = onDismiss, modifier = Modifier.padding(horizontal = 8.dp)) { Text(WatchlistWords.close.text()) }
                }
            }
            failed?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = ScreenPadding)) }
        }
    }
}

/** The same; [again]: starting it again on that list; [onto]: put on that list, closing by itself once it is. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WatchlistSheet(actions: AppActions, title: WatchlistTitle, again: Watchlist?, onto: Watchlist? = null, onDismiss: () -> Unit) {
    val container = actions.container
    val scope = rememberCoroutineScope()
    val adding = remember(title.id) { AddingToWatchlist(title, container.watchlists, container.playlists, scope, again, onto) }
    val step by adding.step.collectAsState()
    if (onto != null) LaunchedEffect(step) { if (step is WatchlistStep.Done) onDismiss() }
    val busy by adding.busy.collectAsState()
    val failed by adding.failed.collectAsState()
    RavenSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when (val s = step) {
                WatchlistStep.Reading -> Heading(title.name, WatchlistWords.loading.text().takeIf { failed == null })
                WatchlistStep.Lists -> {
                    val lists by container.watchlists.lists.collectAsState()
                    Heading(WatchlistWords.add.text(), title.name)
                    LazyColumn(Modifier.weight(1f, fill = false)) {
                        items(lists, key = { it.id }) { l -> ListChoice(l.name, WatchlistWords.count(l.titles.size).text(), on = l.holds(title.id)) { adding.pick(l) } }
                        item(key = "new") { ListChoice(WatchlistWords.new.text(), null, icon = Icons.Default.Add) { adding.show(WatchlistStep.Naming) } }
                    }
                }
                WatchlistStep.Naming -> {
                    var name by remember { mutableStateOf("") }
                    Heading(WatchlistWords.new.text(), WatchlistWords.about.text())
                    NameField(name, Modifier.fillMaxWidth().padding(horizontal = ScreenPadding)) { name = it }
                    Row(Modifier.padding(horizontal = 8.dp)) {
                        TextButton(onClick = { adding.create(name) }, enabled = name.isNotBlank() && !busy) { Text(WatchlistWords.create.text()) }
                        TextButton(onClick = { adding.back() }) { Text(WatchlistWords.back.text()) }
                    }
                }
                is WatchlistStep.There -> {
                    Heading(title.name, WatchlistWords.on(s.list.name).text())
                    ListChoice(WatchlistWords.again.text(), null) { adding.again(s.list) }
                    ListChoice(WatchlistWords.remove.text(), WatchlistWords.removeAbout.text()) { adding.remove(s.list) }
                }
                is WatchlistStep.Where -> {
                    Heading(WatchlistWords.whereOn(title.name).text(), WatchlistWords.on(s.list.name).text())
                    s.ways.forEach { way -> ListChoice(way.label(title.kind).text(), null) { adding.start(s.list, way) } }
                }
                is WatchlistStep.Choose -> {
                    var part by remember(s) { mutableStateOf(s.parts.singleOrNull()) }
                    Heading(WatchlistWords.whereOn(title.name).text(), part?.first?.text() ?: WatchlistWords.on(s.list.name).text())
                    val shown = part
                    LazyColumn(Modifier.weight(1f, fill = false)) {
                        if (shown == null) items(s.parts.size) { i -> ListChoice(s.parts[i].first?.text().orEmpty(), null) { part = s.parts[i] } }
                        else itemsIndexed(shown.second, key = { i, e -> "$i:${e.id}" }) { _, e -> ListChoice(spoilerSafe(e).displayTitle, null) { adding.startAt(s.list, e) } }
                    }
                }
                is WatchlistStep.Done -> {
                    Heading(s.said.text(), null)
                    TextButton(onClick = onDismiss, modifier = Modifier.padding(horizontal = 8.dp)) { Text(WatchlistWords.close.text()) }
                }
            }
            failed?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = ScreenPadding)) }
        }
    }
}

@Composable
private fun Heading(title: String, under: String?) = Column(Modifier.padding(horizontal = ScreenPadding, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
    under?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable
private fun ListChoice(label: String, about: String?, on: Boolean = false, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) = ListItem(
    modifier = Modifier.pressable(onClick).semantics { if (on) selected = true }, colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    headlineContent = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) }, supportingContent = about?.takeIf { it.isNotEmpty() }?.let { { Text(it) } },
    leadingContent = icon?.let { { Icon(it, null) } }, trailingContent = if (on) ({ Icon(Icons.Default.Check, null) }) else null,
)

@Composable
private fun NameField(name: String, modifier: Modifier = Modifier, onName: (String) -> Unit) =
    OutlinedTextField(name, { onName(it.take(Watchlists.MAX_NAME)) }, modifier, label = { Text(WatchlistWords.name.text()) }, singleLine = true)

/** Naming a list: a new one ([start] empty), or an old one again. */
@Composable
private fun NameDialog(heading: String, start: String, action: String, onDismiss: () -> Unit, onName: (String) -> Unit) {
    var name by remember { mutableStateOf(start) }
    RavenDialog(
        onDismissRequest = onDismiss, title = { Text(heading) }, text = { NameField(name) { name = it } },
        confirmButton = { TextButton(onClick = { onName(name) }, enabled = name.isNotBlank()) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(WatchlistWords.cancel.text()) } },
    )
}

/** Titles picked for [list], over the whole screen as for a watch group; those the user is part way through are then asked about one by one. */
@Composable
private fun AddTitlesToWatchlist(actions: AppActions, list: Watchlist, onDismiss: () -> Unit) {
    var asking by remember { mutableStateOf(emptyList<WatchlistTitle>()) }
    val title = asking.firstOrNull()
    if (title != null) key(title.id) { WatchlistSheet(actions, title, null, onto = list) { asking = asking.drop(1); if (asking.isEmpty()) onDismiss() } }
    else androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss, properties = dev.raven.mobile.platform.fullScreenDialog()) {
        AddTitlesToWatchlistPage(actions, list, onDismiss) { if (it.isEmpty()) onDismiss() else asking = it }
    }
}

/** [AddTitlesToWatchlist]'s page (also shot on its own in the screenshot tests); [onAdded]: what's left to ask about. */
@Composable
fun AddTitlesToWatchlistPage(actions: AppActions, list: Watchlist, onDismiss: () -> Unit, onAdded: (List<WatchlistTitle>) -> Unit) {
    val book = actions.container.watchlists
    val scope = rememberCoroutineScope()
    var picked by remember { mutableStateOf(emptyList<WatchlistTitle>()) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val lists by book.lists.collectAsState()
    val now = lists.firstOrNull { it.id == list.id } ?: list
    val waiting = picked.filterNot { now.holds(it.id) }
    dev.raven.mobile.platform.PlatformBackHandler(enabled = true) { onDismiss() }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Text(WatchlistWords.addTitlesTo(list.name).text(), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 14.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        Column(Modifier.weight(1f).fadingScroll().padding(horizontal = ScreenPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TitlePicker(actions, { id -> now.holds(id) || picked.any { it.id == id } }, waiting.map { it.name }) { item ->
                Watchlists.titleOf(item)?.let { t -> if (!now.holds(t.id)) picked = if (picked.any { it.id == t.id }) picked.filter { it.id != t.id } else picked + t }
            }
        }
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = ScreenPadding)) }
        Row(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
            TextButton(onClick = onDismiss) { Text(WatchlistWords.cancel.text()) }
            Button(onClick = {
                busy = true
                problem = null
                scope.launch { runCatching { book.addAll(list.id, picked) }.onSuccess(onAdded).onFailure { problem = it.said() }; busy = false }
            }, enabled = waiting.isNotEmpty() && !busy) { Text(WatchlistWords.addPicked.text()) }
        }
    }
}

/** Every list in its order, first at the top, each moved up or down. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReorderWatchlistsSheet(actions: AppActions, onDismiss: () -> Unit) {
    val book = actions.container.watchlists
    val lists by book.lists.collectAsState()
    val scope = rememberCoroutineScope()
    RavenSheet(onDismiss) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Heading(WatchlistWords.reorder.text(), WatchlistWords.reorderAbout.text())
            LazyColumn(Modifier.weight(1f, fill = false)) {
                itemsIndexed(lists, key = { _, l -> l.id }) { i, l ->
                    Row(Modifier.animateItem().fillMaxWidth().padding(start = ScreenPadding, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}. ${l.name}", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        IconButton(onClick = { scope.launch { book.reorder(l.id, -1) } }, enabled = i > 0) { Icon(Icons.Default.KeyboardArrowUp, WatchlistWords.moveUp(l.name).text()) }
                        IconButton(onClick = { scope.launch { book.reorder(l.id, 1) } }, enabled = i < lists.lastIndex) { Icon(Icons.Default.KeyboardArrowDown, WatchlistWords.moveDown(l.name).text()) }
                    }
                }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.padding(horizontal = 8.dp)) { Text(WatchlistWords.close.text()) }
        }
    }
}

@Composable
private fun RenameWatchlistDialog(actions: AppActions, list: Watchlist, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    NameDialog(WatchlistWords.rename.text(), list.name, WatchlistWords.save.text(), onDismiss) { scope.launch { actions.container.watchlists.rename(list.id, it); onDismiss() } }
}

/** A new list, named, then its own page. */
@Composable
private fun NewWatchlistDialog(actions: AppActions, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    NameDialog(WatchlistWords.new.text(), "", WatchlistWords.create.text(), onDismiss) { name ->
        scope.launch { val made = runCatching { actions.container.watchlists.create(name) }.getOrNull(); onDismiss(); made?.let { actions.nav.navigate(WatchlistRoute(it.id)) } }
    }
}

/** Deleting [list], asked first. */
@Composable
private fun DeleteWatchlistDialog(actions: AppActions, list: Watchlist, onDismiss: () -> Unit, onGone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }
    RavenDialog(
        onDismissRequest = onDismiss, title = { Text(WatchlistWords.askDelete(list.name).text()) }, text = { Text(problem ?: WatchlistWords.deleteAbout.text()) },
        confirmButton = {
            TextButton(onClick = { scope.launch { runCatching { actions.container.watchlists.delete(list.id) }.onSuccess { onGone() }.onFailure { problem = it.said() } } }) { Text(WatchlistWords.delete.text()) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(WatchlistWords.cancel.text()) } },
    )
}

/** What a held name above Continue Watching and Next Up offers: [list]'s, or (null) Individual's. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WatchlistNameSheet(actions: AppActions, list: Watchlist?, onDismiss: () -> Unit) {
    var chosen by remember { mutableStateOf<WatchlistNameAction?>(null) }
    when (chosen) {
        WatchlistNameAction.ADD_TITLES -> list?.let { AddTitlesToWatchlist(actions, it, onDismiss) }
        WatchlistNameAction.REORDER -> ReorderWatchlistsSheet(actions, onDismiss)
        WatchlistNameAction.RENAME -> list?.let { RenameWatchlistDialog(actions, it, onDismiss) }
        WatchlistNameAction.NEW -> NewWatchlistDialog(actions, onDismiss)
        WatchlistNameAction.DELETE -> list?.let { DeleteWatchlistDialog(actions, it, onDismiss, onGone = onDismiss) }
        WatchlistNameAction.OPEN, WatchlistNameAction.CUSTOMIZE, null -> {
            val lists by actions.container.watchlists.lists.collectAsState()
            RavenSheet(onDismiss) {
                Column(Modifier.fadingScroll().padding(bottom = 24.dp)) {
                    Heading(list?.name ?: WatchlistWords.individual.text(), if (list == null) WatchlistWords.individualAbout.text() else WatchlistWords.count(list.titles.size).text())
                    Watchlists.nameActions(list != null, lists.size, customize = false).forEach { a ->
                        ListChoice(a.label.text(), null) { if (a == WatchlistNameAction.OPEN) { onDismiss(); list?.let { actions.nav.navigate(WatchlistRoute(it.id)) } } else chosen = a }
                    }
                }
            }
        }
    }
}

/** You › Watchlists: the user's lists in their order, New watchlist and Reorder watchlists. */
@Composable
fun WatchlistsScreen(actions: AppActions) {
    val book = actions.container.watchlists
    val lists by book.lists.collectAsState()
    var naming by remember { mutableStateOf(false) }
    var reordering by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { runCatching { actions.container.settingsSync.syncNow() } }
    BackScaffold(WatchlistWords.watchlists.text(), onBack = { actions.nav.popBackStack() }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "about") {
                Column(Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (lists.isEmpty()) Text(WatchlistWords.none.text())
                    Text(WatchlistWords.about.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    PillButton(WatchlistWords.new.text(), Icons.Default.Add, primary = true, onClick = { naming = true })
                    if (lists.size > 1) PillButton(WatchlistWords.reorder.text(), null, primary = false, onClick = { reordering = true })
                }
            }
            items(lists, key = { it.id }) { l ->
                ListChoice(l.name, listOf(WatchlistWords.count(l.titles.size).text(), l.titles.take(3).joinToString { it.name }).filter { it.isNotEmpty() }.joinToString("  ·  ")) { actions.nav.navigate(WatchlistRoute(l.id)) }
            }
        }
    }
    if (naming) NewWatchlistDialog(actions) { naming = false }
    if (reordering) ReorderWatchlistsSheet(actions) { reordering = false }
}

/** One watchlist: what's on it, where the user is in each, and what can be done with it (a tap on a title: play, its page, start again, remove). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchlistScreen(actions: AppActions, listId: String) {
    val container = actions.container
    val book = container.watchlists
    val lists by book.lists.collectAsState()
    val list = lists.firstOrNull { it.id == listId } ?: return
    val records by container.playlists.recordsNow.collectAsState()
    var lines by retained<List<WatchlistLine>?>("watchlist/$listId") { null }
    LaunchedEffect(list.titles, records) { runCatching { book.lines(list) }.getOrNull()?.let { lines = it } }
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf<WatchlistLine?>(null) }
    var restarting by remember { mutableStateOf<WatchlistLine?>(null) }
    var moving by remember { mutableStateOf<WatchlistLine?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    BackScaffold(list.name, onBack = { actions.nav.popBackStack() }, topActions = {
        TextButton(onClick = { renaming = true }) { Text(WatchlistWords.rename.text()) }
    }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "top") {
                Column(Modifier.padding(horizontal = ScreenPadding, vertical = 6.dp)) {
                    Text(if (list.titles.isEmpty()) WatchlistWords.empty.text() else WatchlistWords.count(list.titles.size).text(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    PillButton(WatchlistWords.addTitles.text(), Icons.Default.Add, primary = true, onClick = { adding = true }, modifier = Modifier.padding(top = 10.dp))
                    problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
            items(lines?.filter { list.holds(it.title.id) } ?: list.titles.map { WatchlistLine(it, list.run(it), null, null, null) }, key = { it.title.id }) { line ->
                ListItem(
                    modifier = Modifier.pressable({ chosen = line }), colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = {
                        Box(Modifier.size(width = 48.dp, height = 72.dp).clip(MaterialTheme.shapes.small)) {
                            AsyncImage(line.item?.let { container.server.imageUrl(it, ImageKind.PRIMARY, 200) }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                    },
                    headlineContent = { Text(line.title.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text((line.place ?: WatchlistWords.loading).text()) },
                )
            }
            item(key = "delete") { TextButton(onClick = { deleting = true }, modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp)) { Text(WatchlistWords.delete.text(), color = MaterialTheme.colorScheme.error) } }
        }
    }

    chosen?.let { line ->
        RavenSheet({ chosen = null }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Heading(line.title.name, line.place?.text())
                line.next?.let { n -> ListChoice(WatchlistWords.play.text(), spoilerSafe(n).displayTitle) { chosen = null; actions.play(n, false) } }
                line.item?.let { i -> ListChoice(WatchlistWords.open.text(), null) { chosen = null; actions.fromPlaylist(line.run).open(i) } }
                ListChoice(WatchlistWords.again.text(), null) { chosen = null; restarting = line }
                ListChoice(WatchlistWords.move(true).text(), null) { chosen = null; moving = line }
                ListChoice(WatchlistWords.remove.text(), WatchlistWords.removeAbout.text()) {
                    chosen = null
                    scope.launch { problem = runCatching { book.remove(listId, line.title.id) }.exceptionOrNull()?.said() }
                }
            }
        }
    }
    restarting?.let { line -> WatchlistSheet(actions, line.title, list) { restarting = null } }
    moving?.let { line -> MoveSheet(actions, line.title, list) { moving = null } }
    if (adding) AddTitlesToWatchlist(actions, list) { adding = false }
    if (renaming) RenameWatchlistDialog(actions, list) { renaming = false }
    if (deleting) DeleteWatchlistDialog(actions, list, { deleting = false }) { actions.nav.popBackStack() }
}

/** Gives Home the user's watchlists' names ([dev.raven.showviews.LocalWatchlistNames]). */
@Composable
fun ProvideWatchlistNames(actions: AppActions, content: @Composable () -> Unit) {
    val book = actions.container.watchlists
    val lists by book.lists.collectAsState()
    val chosen by book.chosen.collectAsState()
    var held by remember { mutableStateOf<HeldCard?>(null) }
    var heldName by remember { mutableStateOf<HeldName?>(null) }
    val names = remember(lists, chosen, actions) { dev.raven.showviews.WatchlistNames(lists, chosen, book::choose, hold = { item, _ -> held = Watchlists.heldOn(item, lists) },
        holdName = { id, _ -> lists.firstOrNull { it.id == id }.let { if (it != null || id == null) heldName = HeldName(it) } }) { actions.nav.navigate(WatchlistRoute(it)) } }
    androidx.compose.runtime.CompositionLocalProvider(dev.raven.showviews.LocalWatchlistNames provides names) { content() }
    held?.let { HeldCardSheet(actions, it) { held = null } }
    heldName?.let { WatchlistNameSheet(actions, it.list) { heldName = null } }
}

/** A name held: [list]'s, or (null) Individual's. */
private class HeldName(val list: Watchlist?)
