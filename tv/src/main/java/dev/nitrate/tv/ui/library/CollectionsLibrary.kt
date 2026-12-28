package dev.nitrate.tv.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButtonDefaults
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.nitrate.android.storage.CachedPage
import dev.nitrate.android.storage.DataCache
import dev.nitrate.android.storage.DisplaySettingsStore
import dev.nitrate.android.viewmodel.CollectionsViewModel
import dev.nitrate.android.words.text
import dev.nitrate.core.MediaServer
import dev.nitrate.core.collections.CollectionFacts
import dev.nitrate.core.collections.CollectionShelf
import dev.nitrate.core.collections.CollectionSort
import dev.nitrate.core.collections.CollectionsView
import dev.nitrate.core.collections.ShelfCollection
import dev.nitrate.core.details.LookPages
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.rows.MediaRow
import dev.nitrate.core.rows.RowDisplay
import dev.nitrate.core.rows.RowStyle
import dev.nitrate.core.words.Words
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.Backdrop
import dev.nitrate.tv.ui.components.LocalClockRoom
import dev.nitrate.tv.ui.components.LocalDisplayPrefs
import dev.nitrate.tv.ui.components.MediaCard
import dev.nitrate.tv.ui.components.cardFocusLook
import dev.nitrate.tv.ui.components.onPlayKey
import dev.nitrate.tv.ui.details.QuietChoice
import dev.nitrate.tv.ui.details.ShareLine
import dev.nitrate.tv.ui.theme.OutlinedButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow

private val Edge = 48.dp

/**
 * The Collections library. It opens on the collections being watched, one at a time over the whole screen
 * (its artwork, what's next in it, the row Continue at the foot); ▼ goes on to all of them, in sections
 * (franchises, film series…) with the one in front told down the left, and ▲ or Back comes back. With
 * nothing under way it opens on all of them. OK opens a collection, Play carries on in it.
 */
@Composable
internal fun CollectionsLibrary(
    repository: MediaServer,
    settings: DisplaySettingsStore,
    library: MediaItem,
    onOpen: (MediaItem) -> Unit,
    onPlay: (MediaItem) -> Unit,
    changes: Flow<Unit>,
    cache: DataCache?,
) {
    val vm = viewModel(key = "collections") { CollectionsViewModel(repository, settings, cache, changes) }
    val state by vm.state.collectAsStateWithLifecycle()
    val kept by vm.view.collectAsStateWithLifecycle()
    var resumed by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) { if (resumed) vm.load(); resumed = true; onPauseOrDispose { } }
    val shelf = state.shelf
    val view = kept
    if (shelf == null || view == null) {
        if (state.error != null) Box(Modifier.fillMaxSize(), Alignment.Center) { Text(state.error.orEmpty(), style = MaterialTheme.typography.titleMedium) }
        else dev.nitrate.tv.ui.components.RowsPlaceholder()
        return
    }
    KeepForMenu(repository, library, shelf, cache)

    var all by rememberSaveable { mutableStateOf(false) }
    val underWay = shelf.underWay
    val showAll = all || underWay.isEmpty()
    BackHandler(all && underWay.isNotEmpty()) { all = false }
    Crossfade(showAll, label = "collections") { everything ->
        if (everything) AllCollections(repository, shelf, view, state, library.name, vm::set, onOpen, onPlay, onUp = if (underWay.isEmpty()) null else ({ all = false }))
        else UnderWay(repository, underWay, shelf, view, state, vm, library.name, onOpen, onPlay, onDown = { all = true })
    }
}

/** Kept on the device for the menu's pop-up, as every library's list is ([libraryListPreviewKey]). */
@Composable
private fun KeepForMenu(repository: MediaServer, library: MediaItem, shelf: CollectionShelf, cache: DataCache?) {
    val keeper = cache ?: dev.nitrate.tv.ui.pages.LocalTvContainer.current?.dataCache
    LaunchedEffect(library.id, shelf.collections.size) {
        if (keeper == null || shelf.collections.isEmpty()) return@LaunchedEffect
        val account = repository.currentAccountKey ?: "${repository.serverUrl}|${repository.userId}"
        val row = MediaRow(libraryListPreviewKey(library.id), Words.plain(library.name), shelf.collections.map { it.item }.shuffled().take(LIST_PREVIEW_KEPT), RowDisplay(RowStyle.POSTER))
        runCatching { keeper.write(account, libraryListPreviewKey(library.id), CachedPage(listOf(row))) }
    }
}

private fun MediaServer.artOf(c: ShelfCollection): MediaItem = LookPages.listArt(c.item, c.titles, c.status.next) { backdropUrl(it) != null }

/** Focus on the page's own card, asked until it's there: as it opens, and again when a reload took the card focus was on. */
@Composable
private fun HoldFocus(ids: List<String>, hasFocus: () -> Boolean, on: FocusRequester) {
    LaunchedEffect(Unit) { repeat(25) { if (hasFocus()) return@LaunchedEffect; runCatching { on.requestFocus() }; delay(40) } }
    val had = remember(ids) { androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { hasFocus() } }
    LaunchedEffect(ids) { if (had) repeat(10) { delay(32); if (hasFocus()) return@LaunchedEffect; runCatching { on.requestFocus() } } }
}

/** The collections being watched: the one in front over the whole screen, and the row they're chosen in. */
@Composable
private fun UnderWay(
    repository: MediaServer, underWay: List<ShelfCollection>, shelf: CollectionShelf, view: CollectionsView, state: CollectionsViewModel.State, vm: CollectionsViewModel,
    name: String, onOpen: (MediaItem) -> Unit, onPlay: (MediaItem) -> Unit, onDown: () -> Unit,
) {
    var at by rememberSaveable { mutableStateOf<String?>(null) }
    val shown = underWay.firstOrNull { it.id == at } ?: underWay.first()
    val focus = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    HoldFocus(underWay.map { it.id }, { hasFocus }, focus)
    LaunchedEffect(shown.id, shown.status.next?.id, state.episodes) { delay(250); vm.findNext(shown) }
    val row = rememberLazyListState(underWay.indexOf(shown).coerceAtLeast(0))
    Box(Modifier.fillMaxSize()) {
        Backdrop(repository.backdropUrl(repository.artOf(shown)), Modifier.fillMaxSize(), strength = 0.85f)
        Column(Modifier.fillMaxSize()) {
            Text(name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = Edge, top = 26.dp))
            Column(Modifier.weight(1f).padding(start = Edge, bottom = 24.dp).fillMaxWidth(0.55f), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom)) {
                Text(shown.item.name, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                shown.facts?.let { Text(it.text(), style = MaterialTheme.typography.titleMedium) }
                // Two lines' room whatever it says, so nothing above it moves as the row does.
                Text(
                    state.next(shown)?.let { CollectionFacts.upNext(it, shown.status.total - shown.status.watched).text() }.orEmpty(),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Normal, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            Text(stringResource(R.string.collections_library_continue), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = Edge))
            LazyRow(
                Modifier.fillMaxWidth().onFocusChanged { hasFocus = it.hasFocus }.onPreviewKeyEvent { e ->
                    if (e.key != Key.DirectionDown) return@onPreviewKeyEvent false
                    if (e.type == KeyEventType.KeyDown) onDown()
                    true
                }.focusProperties { onEnter = { runCatching { focus.requestFocus() } } }.focusGroup(),
                state = row, contentPadding = PaddingValues(start = Edge, end = Edge, top = 12.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                itemsIndexed(underWay, key = { _, c -> c.id }) { _, c ->
                    WideCard(
                        repository, c, onClick = { onOpen(c.item) }, onPlay = { state.next(c)?.let(onPlay) }, onFocus = { at = c.id },
                        modifier = if (c.id == shown.id) Modifier.focusRequester(focus) else Modifier,
                    )
                }
            }
            // What ▼ goes to.
            val section = shelf.sections.firstOrNull { it.first == view.section }
            Row(Modifier.padding(start = Edge, top = 14.dp, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
                val quiet = MaterialTheme.colorScheme.onSurfaceVariant
                Text(section?.first?.label?.text() ?: stringResource(R.string.collections_library_all), style = MaterialTheme.typography.titleLarge, color = quiet)
                Text("${section?.second ?: shelf.collections.size}", style = MaterialTheme.typography.titleMedium, color = quiet)
            }
        }
    }
}

/** A collection being watched: its artwork, name, "10 of 14" and how far that is. */
@Composable
private fun WideCard(repository: MediaServer, c: ShelfCollection, onClick: () -> Unit, onPlay: () -> Unit, onFocus: () -> Unit, modifier: Modifier) {
    val prefs = LocalDisplayPrefs.current
    val look = cardFocusLook(prefs.tvFocusStyle, square = prefs.tvCardCorners == dev.nitrate.core.pages.CardCorners.SQUARE)
    val art = repository.artOf(c)
    val short = c.short?.text().orEmpty()
    Card(
        onClick = onClick, shape = look.shape, scale = look.scale, border = look.border, glow = look.glow,
        modifier = modifier.width(210.dp).aspectRatio(16f / 9f).onFocusChanged { if (it.isFocused) onFocus() }.onPlayKey(onPlay).semantics { contentDescription = "${c.item.name}, $short" },
    ) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
            AsyncImage(repository.backdropUrl(art) ?: repository.imageUrl(art, ImageKind.PRIMARY, 360), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().fillMaxHeight(0.6f).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f)))))
            Column(Modifier.align(Alignment.BottomStart).padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(c.item.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(short, style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1)
                }
                ShareLine(c.status.share, Modifier.fillMaxWidth())
            }
        }
    }
}

/** Every collection, by section, with the one in front told down the left. */
@Composable
private fun AllCollections(
    repository: MediaServer, shelf: CollectionShelf, view: CollectionsView, state: CollectionsViewModel.State, name: String,
    set: ((CollectionsView) -> CollectionsView) -> Unit, onOpen: (MediaItem) -> Unit, onPlay: (MediaItem) -> Unit, onUp: (() -> Unit)?,
) {
    val easy = LocalDisplayPrefs.current.easyMode
    val sections = shelf.sections
    val section = view.section?.takeIf { s -> sections.any { it.first == s } }
    val list = remember(shelf, section, view.sort) { shelf.shown(section, view.sort) }
    var at by rememberSaveable { mutableStateOf<String?>(null) }
    val shown = list.firstOrNull { it.id == at } ?: list.firstOrNull()
    val focus = remember { FocusRequester() }
    val tabs = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    HoldFocus(list.map { it.id }, { hasFocus }, if (list.isEmpty()) tabs else focus)
    val grid = rememberLazyGridState(list.indexOf(shown).coerceAtLeast(0))
    LaunchedEffect(section, view.sort) { if (at == null) grid.scrollToItem(0) }
    fun pick(change: (CollectionsView) -> CollectionsView) { at = null; set(change) }
    Column(Modifier.fillMaxSize().onFocusChanged { hasFocus = it.hasFocus }) {
        // The sections, or with only one kind of collection the page's name.
        Row(
            Modifier.fillMaxWidth().padding(start = Edge - 12.dp, end = maxOf(LocalClockRoom.current, Edge - 12.dp), top = 20.dp, bottom = 12.dp)
                .onPreviewKeyEvent { e ->
                    if (e.key != Key.DirectionUp || onUp == null) return@onPreviewKeyEvent false
                    if (e.type == KeyEventType.KeyDown) onUp()
                    true
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (sections.isEmpty()) Text(name, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 12.dp).weight(1f))
            else LazyRow(Modifier.weight(1f).focusProperties { onEnter = { runCatching { tabs.requestFocus() } } }.focusGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                item { SectionTab(stringResource(R.string.collections_library_everything), shelf.collections.size, section == null, if (section == null) Modifier.focusRequester(tabs) else Modifier) { pick { it.copy(section = null) } } }
                itemsIndexed(sections) { _, (s, n) -> SectionTab(s.label.text(), n, s == section, if (s == section) Modifier.focusRequester(tabs) else Modifier) { pick { it.copy(section = s) } } }
            }
            if (!easy) QuietChoice(
                stringResource(R.string.collections_library_sort), view.sort.label.text(),
                CollectionSort.entries.filter { shelf.detailed || it == CollectionSort.NAME || it == view.sort }.map { Triple(it, it.label.text(), it == view.sort) },
                modifier = if (sections.isEmpty()) Modifier.focusRequester(tabs) else Modifier,
            ) { s -> pick { it.copy(sort = s) } }
        }
        if (list.isEmpty()) { Text(stringResource(R.string.collections_library_empty), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = Edge, top = 24.dp)); return@Column }
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.width(304.dp).fillMaxHeight().padding(start = Edge, top = 14.dp)) { shown?.let { AboutCollection(it, state.next(it)) } }
            LazyVerticalGrid(
                GridCells.Fixed(5), state = grid, modifier = Modifier.weight(1f).fillMaxHeight().focusProperties { onEnter = { runCatching { focus.requestFocus() } } }.focusGroup(),
                contentPadding = PaddingValues(start = 32.dp, end = Edge, top = 6.dp, bottom = 40.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                itemsIndexed(list, key = { _, c -> c.id }) { _, c ->
                    StackedPoster(
                        repository, c, onClick = { onOpen(c.item) }, onPlay = { state.next(c)?.let(onPlay) ?: onOpen(c.item) }, onFocus = { at = c.id },
                        modifier = if (c.id == shown?.id) Modifier.focusRequester(focus) else Modifier,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionTab(name: String, count: Int, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onBackground
    OutlinedButton(
        onClick = onClick, modifier = modifier.height(32.dp), contentPadding = PaddingValues(horizontal = 12.dp),
        colors = OutlinedButtonDefaults.colors(
            containerColor = if (chosen) ink.copy(alpha = 0.2f) else Color.Transparent, contentColor = if (chosen) ink else ink.copy(alpha = 0.7f),
            focusedContainerColor = ink.copy(alpha = 0.3f), focusedContentColor = ink,
        ),
        border = OutlinedButtonDefaults.border(border = Border.None, focusedBorder = Border(androidx.compose.foundation.BorderStroke(2.dp, ink))),
    ) { Text(stringResource(R.string.collections_library_tab, name, count), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

/** The collection in front: its facts, how far through, its titles around what's next, and what Play carries on with. */
@Composable
private fun AboutCollection(c: ShelfCollection, next: MediaItem?) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val status = c.status
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(c.item.name, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        c.facts?.let { Text(it.text(), style = MaterialTheme.typography.titleSmall) }
        if (c.titles.isEmpty()) c.item.overview?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 8, overflow = TextOverflow.Ellipsis) }
        if (c.underWay || status.watched > 0) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            ShareLine(status.share, Modifier.weight(1f))
            Text(status.line.text(), style = MaterialTheme.typography.titleSmall, maxLines = 1)
        }
        val from = c.titles.indexOfFirst { it.id == status.next?.id }.let { (it - 3).coerceIn(0, (c.titles.size - LINES).coerceAtLeast(0)) }
        Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            c.titles.drop(from).take(LINES).forEach { t ->
                val seen = t.user.played && LocalDisplayPrefs.current.watchedMarks
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t.productionYear?.toString().orEmpty(), style = MaterialTheme.typography.bodyMedium, color = quiet, modifier = Modifier.width(44.dp))
                    Text(t.name, style = MaterialTheme.typography.bodyMedium, color = if (seen) quiet else MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (seen) Icon(Icons.Filled.Check, stringResource(R.string.collection_page_watched), Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary) else Spacer(Modifier.width(16.dp))
                }
            }
            (c.titles.size - from - LINES).takeIf { it > 0 }?.let { Text(pluralStringResource(R.plurals.collections_library_more, it, it), style = MaterialTheme.typography.bodyMedium, color = quiet) }
        }
        if (c.underWay && next != null) Text(
            stringResource(R.string.collections_library_plays, CollectionFacts.next(next).text()), style = MaterialTheme.typography.bodyMedium, color = quiet,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** How many of its titles the words beside the grid name. */
private const val LINES = 8

/** A collection as a poster with others behind it, its name and "10 of 14" (or "9 titles") under it. */
@Composable
private fun StackedPoster(repository: MediaServer, c: ShelfCollection, onClick: () -> Unit, onPlay: () -> Unit, onFocus: () -> Unit, modifier: Modifier) {
    val poster = remember(c) { LookPages.listPoster(c.item, c.titles, c.status.next) }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth(0.78f).height(4.dp).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)).background(quiet.copy(alpha = 0.3f)))
        Box(Modifier.fillMaxWidth(0.9f).height(4.dp).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)).background(quiet.copy(alpha = 0.55f)))
        MediaCard(
            c.item.copy(user = c.item.user.copy(playedPercentage = (c.status.share * 100.0).takeIf { c.underWay }?.coerceAtLeast(1.0))),
            repository.imageUrl(poster, ImageKind.PRIMARY, 360), width = null, aspectRatio = 2f / 3f, onClick = onClick, onPlay = onPlay, onFocus = onFocus, modifier = modifier,
        )
        Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text(c.item.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            c.short?.let { Text(it.text(), style = MaterialTheme.typography.labelMedium, color = quiet, maxLines = 1) }
        }
    }
}
