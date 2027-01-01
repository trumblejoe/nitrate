package dev.raven.tv.ui.watchlists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.raven.android.AppContainer
import dev.raven.android.playlists.AddingToWatchlist
import dev.raven.android.playlists.MoveStep
import dev.raven.android.playlists.MovingTitle
import dev.raven.android.playlists.WatchlistLine
import dev.raven.android.playlists.WatchlistStep
import dev.raven.android.words.said
import dev.raven.android.words.text
import dev.raven.core.model.ImageKind
import dev.raven.core.model.MediaItem
import dev.raven.core.playlists.HeldCard
import dev.raven.core.playlists.ShownTitle
import dev.raven.core.playlists.Watchlist
import dev.raven.core.playlists.WatchlistAction
import dev.raven.core.playlists.WatchlistNameAction
import dev.raven.core.playlists.WatchlistTitle
import dev.raven.core.playlists.WatchlistWords
import dev.raven.core.playlists.Watchlists
import dev.raven.tv.ui.components.TvTextField
import dev.raven.tv.ui.lists.PanelDone
import dev.raven.tv.ui.lists.QuietButton
import dev.raven.tv.ui.lists.TakeFocus
import dev.raven.tv.ui.lists.TvDialog
import dev.raven.tv.ui.lists.TvPanel
import dev.raven.tv.ui.pages.LocalTvContainer
import dev.raven.tv.ui.components.LocalDisplayPrefs
import dev.raven.tv.ui.partners.HeadedButtons
import dev.raven.tv.ui.partners.TitlePicker
import dev.raven.tv.ui.partners.spoilerSafe
import dev.raven.tv.ui.theme.Button
import dev.raven.tv.ui.theme.OutlinedButton
import kotlinx.coroutines.launch

/** [action] on [shown] (`ShownTitle.actions`), a question at a time. */
@Composable
fun WatchlistActionDialog(shown: ShownTitle, action: WatchlistAction, onDismiss: () -> Unit) {
    val container = LocalTvContainer.current ?: return
    val lists by container.watchlists.lists.collectAsState()
    when (action) {
        WatchlistAction.ADD -> WatchlistDialog(container, shown.title, null, onDismiss = onDismiss)
        WatchlistAction.MOVE -> MoveDialog(container, shown.title, remember { lists.firstOrNull { it.id == shown.listId } }, onDismiss)
        WatchlistAction.REMOVE -> remember { lists.firstOrNull { it.id == shown.listId } }?.let { RemoveDialog(container, shown.title, it, onDismiss) }
    }
}

/** What a held card of Continue Watching and Next Up can do: its title's page, the watchlists, Manage for those who may, and the row's own Customize. */
@Composable
private fun HeldCardDialog(container: AppContainer, held: HeldCard, onOpen: (MediaItem) -> Unit, onManage: (String) -> Unit, onCustomize: (() -> Unit)?, onDismiss: () -> Unit) {
    var chosen by remember { mutableStateOf<WatchlistAction?>(null) }
    val action = chosen
    if (action != null && held.shown != null) return WatchlistActionDialog(held.shown!!, action, onDismiss)
    val account by container.account.collectAsState()
    val canManage by produceState(held.managed != null && account?.isAdmin == true, held, account) { value = held.managed?.let { container.canManageMetadata(it) } == true }
    val focus = remember { FocusRequester() }
    TvDialog(onDismiss) {
        Heading(held.title.name, null)
        Choice(WatchlistWords.goToTitle.text(), null, Modifier.focusRequester(focus)) { onDismiss(); onOpen(held.page) }
        held.shown?.let { s -> s.actions.forEach { a -> Choice(s.label(a).text(), null) { chosen = a } } }
        if (canManage) held.managed?.let { id -> Choice(WatchlistWords.manage.text(), null) { onDismiss(); onManage(id) } }
        onCustomize?.let { c -> Choice(WatchlistWords.customize.text(), null) { onDismiss(); c() } }
        TakeFocus(focus)
    }
}

@Composable
private fun RemoveDialog(container: AppContainer, title: dev.raven.core.playlists.WatchlistTitle, list: Watchlist, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val keep = remember { FocusRequester() }
    var problem by remember { mutableStateOf<String?>(null) }
    TvDialog(onDismiss, width = 640) {
        Heading(WatchlistWords.askRemove(title.name, list.name).text(), WatchlistWords.removeAbout.text())
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onDismiss, modifier = Modifier.focusRequester(keep)) { Text(WatchlistWords.cancel.text()) }
            OutlinedButton(onClick = { scope.launch { runCatching { container.watchlists.remove(list.id, title.id) }.onSuccess { onDismiss() }.onFailure { problem = it.said() } } }) { Text(WatchlistWords.remove.text()) }
        }
        TakeFocus(keep)
    }
}

/** Moving [title] off [from] (null: Individual), a question at a time ([MovingTitle]). */
@Composable
private fun MoveDialog(container: AppContainer, title: dev.raven.core.playlists.WatchlistTitle, from: Watchlist?, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val moving = remember(title.id) { MovingTitle(title, from, container.watchlists, container.playlists, scope) }
    val step by moving.step.collectAsState()
    val busy by moving.busy.collectAsState()
    val failed by moving.failed.collectAsState()
    TvPanel({ if (!moving.back()) onDismiss() }) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val focus = remember(step) { FocusRequester() }
            when (val s = step) {
                MoveStep.Places -> {
                    val lists by container.watchlists.lists.collectAsState()
                    val others = lists.filter { it.id != from?.id }
                    Heading(WatchlistWords.move(from != null).text(), title.name)
                    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (moving.offersIndividual) item(key = "own") { Choice(WatchlistWords.individual.text(), WatchlistWords.individualAbout.text(), Modifier.focusRequester(focus)) { moving.toIndividual() } }
                        itemsIndexed(others, key = { _, l -> l.id }) { i, l ->
                            Choice(l.name, WatchlistWords.count(l.titles.size).text(), if (i == 0 && !moving.offersIndividual) Modifier.focusRequester(focus) else Modifier, l.holds(title.id)) { moving.to(l) }
                        }
                        item(key = "new") {
                            ListItem(
                                selected = false, onClick = { moving.naming() },
                                leadingContent = { Icon(Icons.Filled.Add, null, Modifier.size(20.dp)) }, headlineContent = { Text(WatchlistWords.new.text()) },
                                modifier = if (others.isEmpty() && !moving.offersIndividual) Modifier.focusRequester(focus) else Modifier,
                            )
                        }
                    }
                }
                MoveStep.Naming -> {
                    var name by remember { mutableStateOf("") }
                    Heading(WatchlistWords.new.text(), WatchlistWords.about.text())
                    TvTextField(name, { name = it.take(Watchlists.MAX_NAME) }, WatchlistWords.name.text(), modifier = Modifier.focusRequester(focus))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { moving.create(name) }, enabled = name.isNotBlank() && !busy) { Text(WatchlistWords.create.text()) }
                        OutlinedButton(onClick = { moving.back() }) { Text(WatchlistWords.back.text()) }
                    }
                }
                is MoveStep.Which -> {
                    Heading(WatchlistWords.which(s.name).text(), title.name)
                    Choice(s.previous.label.text(), s.previous.about.text(), Modifier.focusRequester(focus)) { moving.choose(s.previous) }
                    Choice(s.new.label.text(), s.new.about.text()) { moving.choose(s.new) }
                }
                is MoveStep.Done -> {
                    Heading(s.said.text(), null)
                    Button(onClick = onDismiss, modifier = Modifier.focusRequester(focus)) { Text(WatchlistWords.close.text()) }
                }
            }
            failed?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            TakeFocus(focus, step)
        }
    }
}

/** The same; [again]: starting it again on that list; [onto]: put on that list, closing by itself once it is. */
@Composable
private fun WatchlistDialog(container: AppContainer, title: WatchlistTitle, again: Watchlist?, onto: Watchlist? = null, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val adding = remember(title.id) { AddingToWatchlist(title, container.watchlists, container.playlists, scope, again, onto) }
    val step by adding.step.collectAsState()
    if (onto != null) LaunchedEffect(step) { if (step is WatchlistStep.Done) onDismiss() }
    val busy by adding.busy.collectAsState()
    val failed by adding.failed.collectAsState()
    // Back goes a question back, and closes from the first.
    TvPanel({ if (!adding.back()) onDismiss() }) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val focus = remember(step) { FocusRequester() }
            when (val s = step) {
                WatchlistStep.Reading -> Heading(title.name, WatchlistWords.loading.text().takeIf { failed == null })
                WatchlistStep.Lists -> {
                    val lists by container.watchlists.lists.collectAsState()
                    Heading(WatchlistWords.add.text(), title.name)
                    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        itemsIndexed(lists, key = { _, l -> l.id }) { i, l ->
                            val on = l.holds(title.id)
                            Choice(l.name, WatchlistWords.count(l.titles.size).text(), if (i == 0) Modifier.focusRequester(focus) else Modifier, on) { adding.pick(l) }
                        }
                        item(key = "new") {
                            ListItem(
                                selected = false, onClick = { adding.show(WatchlistStep.Naming) },
                                leadingContent = { Icon(Icons.Filled.Add, null, Modifier.size(20.dp)) }, headlineContent = { Text(WatchlistWords.new.text()) },
                                modifier = if (lists.isEmpty()) Modifier.focusRequester(focus) else Modifier,
                            )
                        }
                    }
                }
                WatchlistStep.Naming -> {
                    var name by remember { mutableStateOf("") }
                    Heading(WatchlistWords.new.text(), WatchlistWords.about.text())
                    TvTextField(name, { name = it.take(Watchlists.MAX_NAME) }, WatchlistWords.name.text(), modifier = Modifier.focusRequester(focus))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { adding.create(name) }, enabled = name.isNotBlank() && !busy) { Text(WatchlistWords.create.text()) }
                        OutlinedButton(onClick = { adding.back() }) { Text(WatchlistWords.back.text()) }
                    }
                }
                is WatchlistStep.There -> {
                    Heading(title.name, WatchlistWords.on(s.list.name).text())
                    Choice(WatchlistWords.again.text(), null, Modifier.focusRequester(focus)) { adding.again(s.list) }
                    Choice(WatchlistWords.remove.text(), WatchlistWords.removeAbout.text()) { adding.remove(s.list) }
                }
                is WatchlistStep.Where -> {
                    Heading(WatchlistWords.whereOn(title.name).text(), WatchlistWords.on(s.list.name).text())
                    s.ways.forEachIndexed { i, way -> Choice(way.label(title.kind).text(), null, if (i == 0) Modifier.focusRequester(focus) else Modifier) { adding.start(s.list, way) } }
                }
                is WatchlistStep.Choose -> {
                    var part by remember(s) { mutableStateOf(s.parts.singleOrNull()) }
                    val inside = remember(part) { FocusRequester() }
                    Heading(WatchlistWords.whereOn(title.name).text(), part?.first?.text() ?: WatchlistWords.on(s.list.name).text())
                    val shown = part
                    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (shown == null) itemsIndexed(s.parts) { i, p -> Choice(p.first?.text().orEmpty(), null, if (i == 0) Modifier.focusRequester(inside) else Modifier) { part = p } }
                        else itemsIndexed(shown.second, key = { i, e -> "$i:${e.id}" }) { i, e ->
                            Choice(spoilerSafe(e).displayTitle, null, if (i == 0) Modifier.focusRequester(inside) else Modifier) { adding.startAt(s.list, e) }
                        }
                    }
                    TakeFocus(inside, part)
                }
                is WatchlistStep.Done -> {
                    Heading(s.said.text(), null)
                    Button(onClick = onDismiss, modifier = Modifier.focusRequester(focus)) { Text(WatchlistWords.close.text()) }
                }
            }
            failed?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (step !is WatchlistStep.Choose) TakeFocus(focus, step)
        }
    }
}

@Composable
private fun Heading(title: String, under: String?) {
    Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
    under?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable
private fun Choice(label: String, about: String?, modifier: Modifier = Modifier, on: Boolean = false, onClick: () -> Unit) = ListItem(
    selected = false, onClick = onClick, modifier = modifier.semantics { if (on) selected = true },
    headlineContent = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) }, supportingContent = about?.let { { Text(it) } },
    trailingContent = if (on) ({ Icon(Icons.Filled.Check, null, Modifier.size(20.dp)) }) else null,
)

/** Naming a list: a new one ([start] empty), or an old one again. */
@Composable
private fun NameDialog(heading: String, start: String, action: String, onDismiss: () -> Unit, onName: (String) -> Unit) {
    var name by remember { mutableStateOf(start) }
    val focus = remember { FocusRequester() }
    TvDialog(onDismiss) {
        Text(heading, style = MaterialTheme.typography.headlineSmall)
        TvTextField(name, { name = it.take(Watchlists.MAX_NAME) }, WatchlistWords.name.text(), modifier = Modifier.focusRequester(focus))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { onName(name) }, enabled = name.isNotBlank()) { Text(action) }
            OutlinedButton(onClick = onDismiss) { Text(WatchlistWords.cancel.text()) }
        }
        TakeFocus(focus)
    }
}

/** Titles picked for [list], as for a watch group: added together, those the user is part way through asked about one by one. */
@Composable
fun AddTitlesToWatchlistDialog(container: AppContainer, list: Watchlist, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var picked by remember { mutableStateOf(emptyList<WatchlistTitle>()) }
    var asking by remember { mutableStateOf(emptyList<WatchlistTitle>()) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    asking.firstOrNull()?.let { t ->
        key(t.id) { WatchlistDialog(container, t, null, onto = list) { asking = asking.drop(1); if (asking.isEmpty()) onDismiss() } }
        return
    }
    val lists by container.watchlists.lists.collectAsState()
    val now = lists.firstOrNull { it.id == list.id } ?: list
    val waiting = picked.filterNot { now.holds(it.id) }
    fun add() {
        if (busy) return
        busy = true
        problem = null
        scope.launch {
            runCatching { container.watchlists.addAll(list.id, picked) }.onSuccess { if (it.isEmpty()) onDismiss() else asking = it }.onFailure { problem = it.said() }
            busy = false
        }
    }
    val field = remember { FocusRequester() }
    val onward = remember { FocusRequester() }
    TvDialog(onDismiss, width = 900, header = {
        HeadedButtons(WatchlistWords.addTitlesTo(list.name).text()) {
            Button(onClick = ::add, enabled = waiting.isNotEmpty(), modifier = Modifier.focusRequester(onward)) { Text(WatchlistWords.addPicked.text()) }
            QuietButton(onDismiss) { Text(WatchlistWords.cancel.text()) }
        }
    }) {
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        TitlePicker(
            container, { id -> now.holds(id) || picked.any { it.id == id } }, waiting.map { it.name },
            { item -> Watchlists.titleOf(item)?.let { t -> if (!now.holds(t.id)) picked = if (picked.any { it.id == t.id }) picked.filter { it.id != t.id } else picked + t } },
            Modifier.focusRequester(field), onward.takeIf { waiting.isNotEmpty() },
        )
    }
    TakeFocus(field)
}

/** Every list in its order, first at the top, each moved up or down; opens on [on] (null: the first). A moved list keeps focus, so pressing again moves it on. */
@Composable
fun ReorderWatchlistsDialog(container: AppContainer, on: String? = null, onDismiss: () -> Unit) {
    val lists by container.watchlists.lists.collectAsState()
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val opensOn = remember { (lists.firstOrNull { it.id == on } ?: lists.firstOrNull())?.id }
    val opensUp = remember { lists.indexOfFirst { it.id == opensOn } > 0 }
    TvDialog(onDismiss, width = 640) {
        Heading(WatchlistWords.reorder.text(), WatchlistWords.reorderAbout.text())
        lists.forEachIndexed { i, l ->
            key(l.id) {
                val up = WatchlistWords.moveUp(l.name).text()
                val down = WatchlistWords.moveDown(l.name).text()
                fun first(here: Boolean) = if (here && l.id == opensOn) Modifier.focusRequester(focus) else Modifier
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}. ${l.name}", Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    // At an end they still take focus (so a list moved there keeps it), and do nothing.
                    QuietButton({ if (i > 0) scope.launch { container.watchlists.reorder(l.id, -1) } }, first(opensUp).semantics { contentDescription = up }) { Text("▲") }
                    QuietButton({ if (i < lists.lastIndex) scope.launch { container.watchlists.reorder(l.id, 1) } }, first(!opensUp).semantics { contentDescription = down }) { Text("▼") }
                }
            }
        }
        PanelDone(onClose = onDismiss)
        TakeFocus(focus)
    }
}

@Composable
private fun RenameWatchlistDialog(container: AppContainer, list: Watchlist, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    NameDialog(WatchlistWords.rename.text(), list.name, WatchlistWords.save.text(), onDismiss) { scope.launch { container.watchlists.rename(list.id, it); onDismiss() } }
}

@Composable
private fun NewWatchlistDialog(container: AppContainer, onDismiss: () -> Unit, onMade: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    NameDialog(WatchlistWords.new.text(), "", WatchlistWords.create.text(), onDismiss) { name ->
        scope.launch { val made = runCatching { container.watchlists.create(name) }.getOrNull(); onDismiss(); made?.let { onMade(it.id) } }
    }
}

/** Deleting [list], asked first. */
@Composable
private fun DeleteWatchlistDialog(container: AppContainer, list: Watchlist, onDismiss: () -> Unit, onGone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val keep = remember { FocusRequester() }
    var problem by remember { mutableStateOf<String?>(null) }
    TvDialog(onDismiss, width = 640) {
        Heading(WatchlistWords.askDelete(list.name).text(), WatchlistWords.deleteAbout.text())
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onDismiss, modifier = Modifier.focusRequester(keep)) { Text(WatchlistWords.cancel.text()) }
            OutlinedButton(onClick = { scope.launch { runCatching { container.watchlists.delete(list.id) }.onSuccess { onGone() }.onFailure { problem = it.said() } } }) { Text(WatchlistWords.delete.text()) }
        }
        TakeFocus(keep)
    }
}

/** What a held name above Continue Watching and Next Up offers: [list]'s, or (null) Individual's. */
@Composable
private fun WatchlistNameDialog(container: AppContainer, list: Watchlist?, onCustomize: (() -> Unit)?, onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    var chosen by remember { mutableStateOf<WatchlistNameAction?>(null) }
    when (chosen) {
        WatchlistNameAction.ADD_TITLES -> list?.let { AddTitlesToWatchlistDialog(container, it, onDismiss) }
        WatchlistNameAction.REORDER -> ReorderWatchlistsDialog(container, list?.id, onDismiss)
        WatchlistNameAction.RENAME -> list?.let { RenameWatchlistDialog(container, it, onDismiss) }
        WatchlistNameAction.NEW -> NewWatchlistDialog(container, onDismiss, onOpen)
        WatchlistNameAction.DELETE -> list?.let { DeleteWatchlistDialog(container, it, onDismiss, onGone = onDismiss) }
        WatchlistNameAction.OPEN, WatchlistNameAction.CUSTOMIZE, null -> {
            val focus = remember { FocusRequester() }
            val lists by container.watchlists.lists.collectAsState()
            TvDialog(onDismiss) {
                Heading(list?.name ?: WatchlistWords.individual.text(), if (list == null) WatchlistWords.individualAbout.text() else WatchlistWords.count(list.titles.size).text())
                Watchlists.nameActions(list != null, lists.size, onCustomize != null).forEachIndexed { i, a ->
                    Choice(a.label.text(), null, if (i == 0) Modifier.focusRequester(focus) else Modifier) {
                        when (a) {
                            WatchlistNameAction.OPEN -> { onDismiss(); list?.let { onOpen(it.id) } }
                            WatchlistNameAction.CUSTOMIZE -> { onDismiss(); onCustomize?.invoke() }
                            else -> chosen = a
                        }
                    }
                }
                TakeFocus(focus)
            }
        }
    }
}

/** You › Watchlists: the user's lists in their order, New watchlist and Reorder watchlists. */
@Composable
fun WatchlistsScreen(container: AppContainer, onOpen: (String) -> Unit) {
    val lists by container.watchlists.lists.collectAsState()
    val first = remember { FocusRequester() }
    var naming by remember { mutableStateOf(false) }
    var reordering by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { runCatching { container.settingsSync.syncNow() } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 58.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item(key = "top") {
            Column(Modifier.padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(WatchlistWords.watchlists.text(), style = MaterialTheme.typography.headlineMedium)
                Text(if (lists.isEmpty()) WatchlistWords.none.text() + " " + WatchlistWords.about.text() else WatchlistWords.about.text(), Modifier.width(720.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { naming = true }, modifier = if (lists.isEmpty()) Modifier.focusRequester(first) else Modifier) { Text(WatchlistWords.new.text()) }
                    if (lists.size > 1) OutlinedButton(onClick = { reordering = true }) { Text(WatchlistWords.reorder.text()) }
                }
            }
        }
        items(lists, key = { it.id }) { l -> Choice(l.name, listOf(WatchlistWords.count(l.titles.size).text(), l.titles.take(3).joinToString { it.name }).filter { it.isNotEmpty() }.joinToString("  ·  "), if (l.id == lists.first().id) Modifier.focusRequester(first) else Modifier) { onOpen(l.id) } }
    }
    TakeFocus(first)
    if (naming) NewWatchlistDialog(container, { naming = false }, onOpen)
    if (reordering) ReorderWatchlistsDialog(container) { reordering = false }
}

/** One watchlist: what's on it, where the user is in each, and what can be done with it (OK on a title: play, its page, start again, remove). */
@Composable
fun WatchlistScreen(container: AppContainer, listId: String, onPlay: (MediaItem) -> Unit, onOpen: (MediaItem) -> Unit, onGone: () -> Unit) {
    val lists by container.watchlists.lists.collectAsState()
    val list = lists.firstOrNull { it.id == listId } ?: return
    val records by container.playlists.recordsNow.collectAsState()
    var lines by dev.raven.tv.ui.components.retained<List<WatchlistLine>?>("watchlist/$listId") { null }
    LaunchedEffect(list.titles, records) { runCatching { container.watchlists.lines(list) }.getOrNull()?.let { lines = it } }
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    var chosen by remember { mutableStateOf<WatchlistLine?>(null) }
    var restarting by remember { mutableStateOf<WatchlistLine?>(null) }
    var moving by remember { mutableStateOf<WatchlistLine?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 58.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item(key = "top") {
            Column(Modifier.padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(list.name, style = MaterialTheme.typography.headlineMedium)
                Text(if (list.titles.isEmpty()) WatchlistWords.empty.text() else WatchlistWords.count(list.titles.size).text(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { adding = true }, modifier = if (list.titles.isEmpty()) Modifier.focusRequester(first) else Modifier) { Text(WatchlistWords.addTitles.text()) }
                    OutlinedButton(onClick = { renaming = true }) { Text(WatchlistWords.rename.text()) }
                    OutlinedButton(onClick = { deleting = true }) { Text(WatchlistWords.delete.text()) }
                }
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
        items(lines?.filter { list.holds(it.title.id) } ?: list.titles.map { WatchlistLine(it, list.run(it), null, null, null) }, key = { it.title.id }) { line ->
            ListItem(
                selected = false, onClick = { chosen = line },
                modifier = if (line.title.id == list.titles.first().id) Modifier.focusRequester(first) else Modifier,
                leadingContent = {
                    Box(Modifier.size(width = 44.dp, height = 66.dp).clip(MaterialTheme.shapes.small)) {
                        AsyncImage(line.item?.let { container.server.imageUrl(it, ImageKind.PRIMARY, 200) }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                },
                headlineContent = { Text(line.title.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = { Text((line.place ?: WatchlistWords.loading).text()) },
            )
        }
    }
    TakeFocus(first)

    chosen?.let { line ->
        val focus = remember(line) { FocusRequester() }
        TvDialog({ chosen = null }) {
            Heading(line.title.name, line.place?.text())
            line.next?.let { n -> Choice(WatchlistWords.play.text(), spoilerSafe(n).displayTitle, Modifier.focusRequester(focus)) { chosen = null; onPlay(n) } }
            line.item?.let { i -> Choice(WatchlistWords.open.text(), null, if (line.next == null) Modifier.focusRequester(focus) else Modifier) { chosen = null; onOpen(i) } }
            Choice(WatchlistWords.again.text(), null, if (line.next == null && line.item == null) Modifier.focusRequester(focus) else Modifier) { chosen = null; restarting = line }
            Choice(WatchlistWords.move(true).text(), null) { chosen = null; moving = line }
            Choice(WatchlistWords.remove.text(), WatchlistWords.removeAbout.text()) {
                chosen = null
                scope.launch { problem = runCatching { container.watchlists.remove(listId, line.title.id) }.exceptionOrNull()?.said() }
            }
            TakeFocus(focus)
        }
    }
    restarting?.let { line -> WatchlistDialog(container, line.title, list) { restarting = null } }
    moving?.let { line -> MoveDialog(container, line.title, list) { moving = null } }
    if (adding) AddTitlesToWatchlistDialog(container, list) { adding = false }
    if (renaming) RenameWatchlistDialog(container, list) { renaming = false }
    if (deleting) DeleteWatchlistDialog(container, list, { deleting = false }, onGone)
}

/** Gives Home the user's watchlists' names ([dev.raven.showviews.LocalWatchlistNames]); [onOpen] opens a list's page, [onOpenTitle] a held card's title's, [onManage] its Manage. */
@Composable
fun ProvideWatchlistNames(container: AppContainer, onOpen: (String) -> Unit, onOpenTitle: (MediaItem) -> Unit, onManage: (String) -> Unit, content: @Composable () -> Unit) {
    val lists by container.watchlists.lists.collectAsState()
    val chosen by container.watchlists.chosen.collectAsState()
    var held by remember { mutableStateOf<Pair<HeldCard, (() -> Unit)?>?>(null) }
    var heldName by remember { mutableStateOf<HeldName?>(null) }
    val names = remember(lists, chosen) {
        dev.raven.showviews.WatchlistNames(lists, chosen, container.watchlists::choose, hold = { item, customize -> Watchlists.heldOn(item, lists)?.let { held = it to customize } ?: customize?.invoke() },
            holdName = { id, customize -> lists.firstOrNull { it.id == id }.let { if (it != null || id == null) heldName = HeldName(it, customize) } }, open = onOpen)
    }
    androidx.compose.runtime.CompositionLocalProvider(dev.raven.showviews.LocalWatchlistNames provides names) { content() }
    held?.let { (card, customize) -> HeldCardDialog(container, card, onOpenTitle, onManage, customize) { held = null } }
    heldName?.let { WatchlistNameDialog(container, it.list, it.customize, onOpen) { heldName = null } }
}

/** A name held: [list]'s, or (null) Individual's, with the row's own Customize. */
private class HeldName(val list: Watchlist?, val customize: (() -> Unit)?)
