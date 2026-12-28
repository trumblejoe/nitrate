package dev.nitrate.tv.ui.library

import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.PlayArrow
import dev.nitrate.android.words.text
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.focusGroup
import dev.nitrate.android.playlists.PauseReader
import dev.nitrate.android.viewmodel.LibraryGridViewModel
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Card
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.nitrate.core.MediaServer
import dev.nitrate.core.LibrarySort
import dev.nitrate.android.storage.DisplaySettingsStore
import dev.nitrate.core.playlists.PlaylistStack
import dev.nitrate.core.playlists.PlaylistStacks
import dev.nitrate.core.playlists.PlaylistVersion
import dev.nitrate.core.rows.PlaylistLibraryView
import dev.nitrate.core.rows.PlaylistProgress
import dev.nitrate.core.rows.PlaylistTileImage
import dev.nitrate.tv.ui.components.onPlayKey
import kotlinx.coroutines.launch
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.ImageKind
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

private val PagePadding = 58.dp
private const val OTHER_GROUP = "Other"

/** A tag heading and the playlists under it. A playlist with several tags is in each group. */
private data class PlaylistGroup(val name: String, val items: List<PlaylistStackTile>)

/** Groups by tag, sorted case-insensitively, with untagged playlists last under "Other". */
private fun groupByTag(items: List<PlaylistStackTile>): List<PlaylistGroup> {
    val byTag = sortedMapOf<String, MutableList<PlaylistStackTile>>(String.CASE_INSENSITIVE_ORDER)
    val untagged = mutableListOf<PlaylistStackTile>()
    for (item in items) {
        val tags = item.card.tags.map(String::trim).filter(String::isNotEmpty).distinctBy(String::lowercase)
        if (tags.isEmpty()) untagged += item else tags.forEach { byTag.getOrPut(it) { mutableListOf() } += item }
    }
    return byTag.map { (tag, list) -> PlaylistGroup(tag, list) } +
        listOfNotNull(untagged.takeIf { it.isNotEmpty() }?.let { PlaylistGroup(OTHER_GROUP, it) })
}

/**
 * The Playlists library, in the Steady frame whatever the libraries' own view is: the words about the tile in
 * front down one side (which version is being watched, how far through, Continue), the playlists beside, those
 * that are versions of one series as one stacked tile (core `PlaylistStacks`). A stack opens its versions
 * ([PlaylistVersionsPage]), a playlist on its own its page. How far through each is follows View options' Progress.
 */
@Composable
fun PlaylistsLibrary(
    repository: MediaServer,
    settings: DisplaySettingsStore,
    library: MediaItem,
    onOpen: (MediaItem) -> Unit,
    onPlay: (MediaItem) -> Unit,
    /** What's in each playlist and how far through it is, by its own record. Null: names and pictures only. */
    playlists: dev.nitrate.android.playlists.PlaylistPlaying? = null,
    /** Carries on in a video playlist from an entry, as a sitting of it. */
    onPlayFrom: ((playlist: MediaItem, item: MediaItem) -> Unit)? = null,
) {
    val userId = repository.userId.orEmpty()
    val pageKey = "library/${library.id}"
    val view by remember(pageKey) { settings.view(userId, pageKey, PlaylistLibraryView()) }
        .collectAsState(PlaylistLibraryView())
    val scope = rememberCoroutineScope()
    val save: (PlaylistLibraryView) -> Unit = { scope.launch { settings.saveView(userId, pageKey, it) } }
    var showOptions by remember { mutableStateOf(false) }

    val container = dev.nitrate.tv.ui.pages.LocalTvContainer.current
    val vm = viewModel(key = "playlists-${library.id}") {
        LibraryGridViewModel(repository, library, LibrarySort.NAME, includeTags = true, kept = container?.dataCache)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    // One followed, left or deleted since: listed again.
    if (playlists != null) { val changes by playlists.changes.collectAsState(); LaunchedEffect(changes) { vm.changed(changes) } }
    val watchOrders = if (playlists == null) null else dev.nitrate.android.playlists.rememberWatchOrders(repository, playlists, on = !dev.nitrate.tv.ui.components.LocalDisplayPrefs.current.easyMode)
    val openOrders = dev.nitrate.tv.ui.playlist.LocalOpenWatchOrders.current.takeIf { !watchOrders?.orders.isNullOrEmpty() }
    // Stacking and grouping need every playlist, not just the first page.
    LaunchedEffect(Unit) { vm.loadAll() }

    // Kept on the device as the page last showed them (as every page of rows is), so the menu's
    // pop-up can show a few of them without asking the server.
    LaunchedEffect(state.items.take(PLAYLIST_PREVIEW_KEPT).map { it.id }) {
        val cache = container?.dataCache ?: return@LaunchedEffect
        if (state.items.isEmpty()) return@LaunchedEffect
        val account = repository.currentAccountKey ?: "${repository.serverUrl}|${repository.userId}"
        val row = dev.nitrate.core.rows.MediaRow(playlistsPreviewKey(library.id), dev.nitrate.core.words.Words.plain(library.name.orEmpty()), state.items.take(PLAYLIST_PREVIEW_KEPT), dev.nitrate.core.rows.RowDisplay(dev.nitrate.core.rows.RowStyle.POSTER))
        runCatching { cache.write(account, playlistsPreviewKey(library.id), dev.nitrate.android.storage.CachedPage(listOf(row))) }
    }

    // What's in each, read once they're all listed: as kept at once, then again where that's old.
    var contents by dev.nitrate.tv.ui.components.retained<Map<String, List<MediaItem>>>("playlist-contents/${library.id}") { emptyMap() }
    val ids = state.items.map { it.id }
    val versions = remember(state.items) { state.items.mapNotNull { p -> p.version?.let { p.id to it } }.toMap() }
    LaunchedEffect(ids, versions, state.complete) {
        if (playlists != null && state.complete && ids.isNotEmpty()) playlists.contentsOf(ids, versions).collect { contents = it }
    }
    val stacks = remember(state.items, contents, view.stacks) {
        PlaylistStacks.of(state.items, contents, together = view.stacks)
    }
    fun tile(s: PlaylistStack) = PlaylistStackTile(s.card { repository.imageUrl(it, ImageKind.THUMB, 400) != null || repository.backdropUrl(it) != null || repository.imageUrl(it, ImageKind.PRIMARY, 400) != null }, s)
    val tiles = remember(stacks) { stacks.map(::tile) }
    val underWay = remember(stacks) { PlaylistStacks.underWay(stacks).map(::tile) }
    val pauses = dev.nitrate.android.playlists.followPauses(playlists)
    val playVersion: (PlaylistVersion) -> Unit = { v ->
        val next = v.carryOn
        // On a break: its page, with how long is left and passing it.
        if (pauses.of(pauses.currentRun(v.playlist.id), v.entries).now != null) onOpen(v.playlist)
        else if (next != null && onPlayFrom != null) onPlayFrom(v.playlist, next) else onPlay(v.playlist)
    }

    // The stack opened: a playlist in it, so it's found again coming back from that playlist's page.
    var opened by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var backTo by remember { mutableStateOf<String?>(null) }
    val open = opened?.let { id -> stacks.firstOrNull { it.several && it.holds(id) } }
    if (open != null) {
        androidx.activity.compose.BackHandler { backTo = opened; opened = null }
        PlaylistVersionsPage(repository, open, view.progress, pauses, onOpen = { v -> opened = v.playlist.id; onOpen(v.playlist) }, onPlay = playVersion, openedAt = opened)
        return
    }

    // Focus starts on the page (the first playlist, else View options), as on every TV page: with
    // nothing focused the remote had nothing to move from. Asked again once the playlists arrive.
    val pageFocus = remember { FocusRequester() }
    val backFocus = remember { FocusRequester() }
    LaunchedEffect(tiles.isEmpty(), view.groupByTag) {
        repeat(12) {
            if (backTo != null && runCatching { backFocus.requestFocus() }.getOrDefault(false)) { backTo = null; return@LaunchedEffect }
            if (backTo == null && runCatching { pageFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            kotlinx.coroutines.delay(40)
        }
        runCatching { pageFocus.requestFocus() }
    }
    PlaylistsFrame(
        repository, library.name, tiles, underWay, view, pauses, pageFocus, backFocus, backTo, onOptions = { showOptions = true }, onOrders = openOrders,
        onOpen = { t -> if (t.stack.several) opened = t.stack.front.playlist.id else onOpen(t.stack.front.playlist) },
        onPlay = { t -> playVersion(t.stack.front) },
    )
    if (showOptions) PlaylistViewOptions(view, save) { showOptions = false }
}

/** The place in front is in the row "Continue your playlists", not a group (no tag has this name). */
private const val UNDER_WAY = "\u0000under-way"

/** A stack and the card it's drawn as. */
private class PlaylistStackTile(val card: MediaItem, val stack: PlaylistStack)

/**
 * The tiles in the Steady frame ([SteadySide], as a library's list): the words about the one in front in their
 * fixed place, Continue and View options under them, and the tiles beside. Grouped by tag, each group has its
 * heading among the tiles; Groups (and ⏩ ⏪) goes straight to one.
 */
@Composable
private fun PlaylistsFrame(
    repository: MediaServer,
    name: String,
    items: List<PlaylistStackTile>,
    /** "Continue your playlists", the row the page begins with: each playlist being watched, the last played first. */
    underWay: List<PlaylistStackTile>,
    view: PlaylistLibraryView,
    pauses: PauseReader,
    first: FocusRequester,
    /** Takes focus on the tile holding the playlist [backTo] (back from its stack's versions). */
    back: FocusRequester,
    backTo: String?,
    onOptions: () -> Unit,
    /** Opens the user's watch orders; null: there are none. */
    onOrders: (() -> Unit)?,
    onOpen: (PlaylistStackTile) -> Unit,
    onPlay: (PlaylistStackTile) -> Unit,
) {
    val prefs = dev.nitrate.tv.ui.components.LocalDisplayPrefs.current
    val wordsEnd = dev.nitrate.core.pages.Steady.listWordsEnd(prefs)
    val groups = remember(items, view.groupByTag) { if (view.groupByTag) groupByTag(items) else emptyList() }
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    // The tile in front (its group and place): kept as focus goes to the buttons, so the words stay.
    var picked by remember(view.groupByTag) { mutableStateOf<Pair<String?, Int>?>(null) }
    val chosen = picked?.takeIf { it.first != UNDER_WAY || underWay.isNotEmpty() } ?: ((if (underWay.isNotEmpty()) UNDER_WAY else groups.firstOrNull()?.name) to 0)
    val group = groups.firstOrNull { it.name == chosen.first }
    val list = if (chosen.first == UNDER_WAY) underWay else group?.items ?: items
    val shown = list.getOrNull(chosen.second.coerceIn(0, maxOf(list.lastIndex, 0)))
    var choosingGroup by remember { mutableStateOf(false) }
    val inFront = remember { FocusRequester() }

    // The row can come after the tiles (what's in each playlist is read once they're listed): the page then
    // still begins with it, unless the user has moved on by then.
    val rowFirst = remember { FocusRequester() }
    var onTiles by remember { mutableStateOf(false) }
    val rowFromTheStart = remember { underWay.isNotEmpty() }
    // Whether a tile had focus just before these came: tiles joining a stack (or gone from the server's list)
    // take focus with them, and it's then handed on below. Only then, so the menu keeps what it took.
    val hadFocus = remember(items, underWay) { androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { onTiles } }
    LaunchedEffect(underWay.isNotEmpty()) {
        if (underWay.isEmpty() || rowFromTheStart || backTo != null) return@LaunchedEffect
        if (picked != null && (picked?.second != 0 || picked?.first != groups.firstOrNull()?.name)) return@LaunchedEffect
        grid.scrollToItem(0)
        if (onTiles || hadFocus) repeat(10) { if (runCatching { rowFirst.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; kotlinx.coroutines.delay(32) }
    }
    LaunchedEffect(items, underWay) {
        if (!hadFocus) return@LaunchedEffect
        repeat(10) {
            kotlinx.coroutines.delay(32)
            if (onTiles || runCatching { inFront.requestFocus() }.getOrDefault(false) || runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
    }
    // A card in the row stops short of its edges, where a focused one would be cut.
    val edge = with(androidx.compose.ui.platform.LocalDensity.current) { SteadyPostersSide.toPx() }
    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    val rowEdges = remember(edge) {
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = when {
                offset < edge -> offset - edge
                offset + size > containerSize - edge -> offset + size - containerSize + edge
                else -> 0f
            }
        }
    }
    val rowItems = if (underWay.isEmpty()) 0 else 1

    val firstTiles = remember(groups) { groups.map { FocusRequester() } }
    fun jumpTo(to: Int) {
        val g = to.coerceIn(0, maxOf(groups.lastIndex, 0))
        if (groups.isEmpty()) return
        scope.launch {
            grid.scrollToItem(rowItems + groups.take(g).sumOf { it.items.size + 1 })
            repeat(10) { if (runCatching { firstTiles[g].requestFocus() }.getOrDefault(false)) return@launch; kotlinx.coroutines.delay(32) }
        }
    }
    LaunchedEffect(backTo) {
        val at = items.indexOfFirst { t -> backTo != null && t.stack.holds(backTo) }
        if (at >= 0 && !view.groupByTag) grid.scrollToItem(rowItems + at)
    }
    // Back goes to the first tile holding it (one with several tags is in each group).
    val backKey = remember(items, groups, backTo) {
        if (backTo == null) null
        else if (view.groupByTag) groups.firstNotNullOfOrNull { g -> g.items.indexOfFirst { it.stack.holds(backTo) }.takeIf { it >= 0 }?.let { g.name to it } }
        else (null as String?) to items.indexOfFirst { it.stack.holds(backTo) }
    }
    val side: @Composable () -> Unit = {
        SteadySide(
            repository, shown?.card, null, wordsEnd,
            header = { Text(name, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = if (wordsEnd) 0.dp else PagePadding, top = 24.dp)) },
            words = { shown?.let { PlaylistWords(it.stack, view.progress) } },
        ) {
            // Out of the buttons towards the tiles goes back to the one they are about.
            val toTile = Modifier.focusProperties { onExit = { if (requestedFocusDirection == if (wordsEnd) FocusDirection.Left else FocusDirection.Right) runCatching { inFront.requestFocus() } } }
            ButtonsWrapped(if (items.isEmpty()) Modifier.focusRequester(first).focusGroup() else toTile.focusGroup()) {
                shown?.stack?.watching?.carryOn?.let { next ->
                    val onBreak = pauses.lineOf(shown.stack.watching!!)
                    dev.nitrate.tv.ui.details.BrightButton(
                        onBreak ?: stringResource(R.string.playlists_library_continue, dev.nitrate.core.recap.CatchUps.short(next).text()), null,
                        icon = if (onBreak != null) androidx.compose.material.icons.Icons.Filled.DateRange else androidx.compose.material.icons.Icons.Filled.PlayArrow,
                    ) { onPlay(shown) }
                }
                OutlinedButton(onClick = onOptions) { Text(stringResource(R.string.playlists_library_view_options)) }
                if (onOrders != null) OutlinedButton(onClick = onOrders) { Text(stringResource(R.string.orders_title)) }
                if (groups.size > 1) OutlinedButton(onClick = { choosingGroup = true }) { Text(stringResource(R.string.playlists_library_groups)) }
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        SteadyCorner(shown?.card?.let { repository.backdropUrl(it) ?: repository.imageUrl(it, ImageKind.THUMB, 800) ?: repository.imageUrl(it, ImageKind.PRIMARY, 800) }, wordsEnd)
        Row(Modifier.fillMaxSize()) {
            if (!wordsEnd) side()
            LazyVerticalGrid(
                columns = GridCells.Fixed(if (view.image == PlaylistTileImage.WIDE) 3 else 4),
                state = grid,
                contentPadding = PaddingValues(
                    top = if (dev.nitrate.tv.ui.components.LocalClockRoom.current > 0.dp && !wordsEnd) SteadyClockRoom else 24.dp, bottom = 48.dp,
                    start = if (wordsEnd) PagePadding else SteadyPostersSide, end = if (wordsEnd) SteadyPostersSide else PagePadding,
                ),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.weight(1f).fillMaxHeight().onFocusChanged { onTiles = it.hasFocus }.then(if (items.isNotEmpty()) Modifier.focusRequester(first).focusGroup() else Modifier).onPreviewKeyEvent { event ->
                    val by = when (event.key) { Key.MediaFastForward -> 1; Key.MediaRewind -> -1; else -> 0 }
                    if (by == 0 || groups.isEmpty()) return@onPreviewKeyEvent false
                    if (event.type == KeyEventType.KeyUp) jumpTo(groups.indexOf(group) + by) // from the row above them (-1), the first
                    true
                },
            ) {
                if (underWay.isNotEmpty()) item(key = "under-way", span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        Text(dev.nitrate.core.words.words("row_continue_playlists").text(), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 12.dp))
                        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val across = if (view.image == PlaylistTileImage.WIDE) 3 else 4
                            // As wide as the tiles under it; the row runs a little past them each side, so a focused tile's edge isn't cut.
                            val tileWidth = (maxWidth - 20.dp * (across - 1)) / across
                            CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rowEdges) {
                                androidx.compose.foundation.lazy.LazyRow(
                                    Modifier.requiredWidth(maxWidth + SteadyPostersSide * 2),
                                    contentPadding = PaddingValues(horizontal = SteadyPostersSide), horizontalArrangement = Arrangement.spacedBy(20.dp),
                                ) {
                                    items(underWay.size, key = { underWay[it].card.id }) { i ->
                                        PlaylistTile(
                                            underWay[i], repository, view, pauses, onOpen, onPlay,
                                            Modifier.width(tileWidth).then(if (i == 0) Modifier.focusRequester(rowFirst) else Modifier)
                                                .then(if (chosen == UNDER_WAY to i) Modifier.focusRequester(inFront) else Modifier).onFocusChanged { if (it.hasFocus) picked = UNDER_WAY to i },
                                            carryingOn = true,
                                        )
                                    }
                                }
                            }
                        }
                        if (!view.groupByTag) Text(stringResource(R.string.playlists_library_all), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp))
                    }
                }
                if (view.groupByTag) groupedItems(groups, repository, view, pauses, onOpen, onPlay, firstTiles, back, backKey, inFront, chosen) { g, index -> picked = g to index }
                else items(items.size, key = { items[it].card.id }) { i ->
                    PlaylistTile(
                        items[i], repository, view, pauses, onOpen, onPlay,
                        Modifier.then(if (backKey == null to i) Modifier.focusRequester(back) else Modifier).then(if (chosen == null to i) Modifier.focusRequester(inFront) else Modifier).onFocusChanged { if (it.hasFocus) picked = null to i },
                    )
                }
            }
            if (wordsEnd) side()
        }
    }
    if (choosingGroup) dev.nitrate.tv.ui.lists.TvDialog({ choosingGroup = false }, width = 460) {
        Text(stringResource(R.string.playlists_library_groups), style = MaterialTheme.typography.headlineSmall)
        val current = remember { FocusRequester() }
        // The dialog scrolls itself: a lazy list inside it can't be measured.
        groups.forEachIndexed { i, g ->
            ListItem(
                selected = g == group,
                onClick = { choosingGroup = false; jumpTo(i) },
                headlineContent = { Text(g.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingContent = { Text("${g.items.size}") },
                modifier = if (g == group) Modifier.focusRequester(current) else Modifier,
            )
        }
        TakeFocus(current)
    }
}

/** The words about the tile in front: its name, the version being watched, and how far through unless that's hidden. */
@Composable
private fun PlaylistWords(stack: PlaylistStack, progress: PlaylistProgress) {
    val quiet = dev.nitrate.tv.ui.components.steadyQuiet
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stack.name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val watching = stack.watching
        when {
            watching != null && watching.name != stack.name -> Text(stringResource(R.string.playlists_library_watching, watching.name), style = MaterialTheme.typography.titleSmall, color = quiet, maxLines = 2, overflow = TextOverflow.Ellipsis)
            stack.several -> Text(pluralStringResource(R.plurals.playlists_library_versions, stack.versions.size, stack.versions.size), style = MaterialTheme.typography.titleSmall, color = quiet)
            else -> sizeOf(stack.front)?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = quiet) }
        }
        if (progress != PlaylistProgress.NONE) watching?.status?.let { st ->
            if (progress == PlaylistProgress.BAR) ProgressLine(st.share, Modifier.fillMaxWidth().padding(vertical = 4.dp))
            Text(st.line.text(), style = MaterialTheme.typography.titleSmall, color = quiet)
        }
    }
}

/** "Break: 6 days left" while one counts down in it. */
@Composable
private fun PauseReader.lineOf(version: PlaylistVersion): String? = of(currentRun(version.playlist.id), version.entries).nowLine?.text()

/** "64 titles · 55h 30m"; null while what's in it isn't known. */
@Composable
private fun sizeOf(version: PlaylistVersion): String? {
    val n = version.entries?.size?.takeIf { it > 0 } ?: return null
    return listOfNotNull(
        pluralStringResource(R.plurals.playlists_library_titles, n, n),
        version.runtimeMs.takeIf { it > 0 }?.let { dev.nitrate.core.model.formatRuntime(it).text() },
    ).joinToString("  ·  ")
}

/** How far through, as a line: the look every page's progress has. */
@Composable
private fun ProgressLine(share: Float, modifier: Modifier) {
    Box(modifier.height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.3f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(share.coerceIn(0f, 1f)).background(MaterialTheme.colorScheme.primary))
    }
}

/**
 * A stack's versions: its name on the left over the artwork, and a line for each saying what tells it from the
 * others, how much is in it and (unless hidden) how far through it is. OK opens a playlist; Play carries on in it.
 */
@Composable
private fun PlaylistVersionsPage(
    repository: MediaServer,
    stack: PlaylistStack,
    progress: PlaylistProgress,
    pauses: PauseReader,
    onOpen: (PlaylistVersion) -> Unit,
    onPlay: (PlaylistVersion) -> Unit,
    /** The playlist to start on: the one being watched, or the one come back from. */
    openedAt: String?,
) {
    val front = stack.front
    val art = remember(stack) { dev.nitrate.core.details.LookPages.listArt(front.playlist, front.entries.orEmpty(), front.carryOn) { repository.backdropUrl(it) != null } }
    val focus = remember { FocusRequester() }
    val startAt = remember { stack.versions.indexOfFirst { it.playlist.id == openedAt }.coerceAtLeast(0) }
    val list = androidx.compose.foundation.lazy.rememberLazyListState(startAt)
    LaunchedEffect(Unit) { repeat(12) { if (runCatching { focus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; kotlinx.coroutines.delay(40) } }
    Box(Modifier.fillMaxSize()) {
        dev.nitrate.tv.ui.components.Backdrop(repository.backdropUrl(art), Modifier.fillMaxSize())
        Row(Modifier.fillMaxSize()) {
            Column(
                Modifier.width(SteadySideWidth).padding(start = PagePadding, top = dev.nitrate.tv.ui.components.SteadyFrame.WordsTop),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(stack.name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(pluralStringResource(R.plurals.playlists_library_versions, stack.versions.size, stack.versions.size), style = MaterialTheme.typography.titleSmall, color = dev.nitrate.tv.ui.components.steadyQuiet)
            }
            LazyColumn(
                state = list,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                contentPadding = PaddingValues(start = 28.dp, end = PagePadding, top = 40.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            ) {
                itemsIndexed(stack.versions, key = { _, v -> v.playlist.id }) { i, v ->
                    VersionCard(v, progress, pauses.recommended(v.playlist.id), pauses.missing(v.playlist.id), { onOpen(v) }, { onPlay(v) }, if (i == startAt) Modifier.focusRequester(focus) else Modifier)
                }
            }
        }
    }
}

@Composable
private fun VersionCard(version: PlaylistVersion, progress: PlaylistProgress, recommended: Boolean, missing: Int, onOpen: () -> Unit, onPlay: () -> Unit, modifier: Modifier) {
    Card(
        onClick = onOpen,
        modifier = modifier.fillMaxWidth().onPlayKey(onPlay),
        colors = androidx.tv.material3.CardDefaults.colors(
            containerColor = dev.nitrate.tv.ui.details.ButtonGlass, contentColor = Color.White,
            focusedContainerColor = dev.nitrate.tv.ui.details.ButtonGlass, focusedContentColor = Color.White,
        ),
        scale = androidx.tv.material3.CardDefaults.scale(focusedScale = 1.02f),
        border = androidx.tv.material3.CardDefaults.border(focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(3.dp, Color.White))),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                // One pill fits beside the name; two would cut it short, so they go under it.
                val both = recommended && missing > 0
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(version.name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!both) dev.nitrate.tv.ui.playlist.GuidePills(recommended, missing)
                }
                if (both) dev.nitrate.tv.ui.playlist.GuidePills(recommended, missing, Modifier.padding(vertical = 2.dp))
                version.difference?.let { Text(it.text(), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.8f), maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            Column(Modifier.width(150.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                sizeOf(version)?.let { Text(it, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
                if (progress != PlaylistProgress.NONE) version.status?.let { st ->
                    val started = version.lastPlayedMs != null || st.watched > 0
                    Text(if (started) st.line.text() else stringResource(R.string.playlists_library_not_started), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.8f), maxLines = 1)
                    if (started && progress == PlaylistProgress.BAR) ProgressLine(st.share, Modifier.fillMaxWidth().padding(top = 2.dp))
                }
            }
        }
    }
}

private fun LazyGridScope.groupedItems(
    groups: List<PlaylistGroup>,
    repository: MediaServer,
    view: PlaylistLibraryView,
    pauses: PauseReader,
    onOpen: (PlaylistStackTile) -> Unit,
    onPlay: (PlaylistStackTile) -> Unit,
    firstTiles: List<FocusRequester>,
    back: FocusRequester,
    backKey: Pair<String?, Int>?,
    /** On the tile the words are about ([chosen]: its group and place). */
    inFront: FocusRequester,
    chosen: Pair<String?, Int>,
    onFocus: (group: String, index: Int) -> Unit,
) {
    for ((g, group) in groups.withIndex()) {
        // Each heading spans the line, so a group always starts on a fresh row.
        item(key = "group-${group.name}", span = { GridItemSpan(maxLineSpan) }) {
            Text(group.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp))
        }
        items(group.items.size, key = { "${group.name}-${group.items[it].card.id}" }) { i ->
            val item = group.items[i]
            PlaylistTile(
                item, repository, view, pauses, onOpen, onPlay,
                Modifier.then(if (i == 0) Modifier.focusRequester(firstTiles[g]) else Modifier).then(if (backKey == group.name to i) Modifier.focusRequester(back) else Modifier).then(if (chosen == group.name to i) Modifier.focusRequester(inFront) else Modifier).onFocusChanged { if (it.hasFocus) onFocus(group.name, i) },
            )
        }
    }
}

/** A tile: a stack has the edge of another card behind it and says how many versions it holds. */
@Composable
private fun PlaylistTile(
    tile: PlaylistStackTile,
    repository: MediaServer,
    view: PlaylistLibraryView,
    pauses: PauseReader,
    onOpen: (PlaylistStackTile) -> Unit,
    onPlay: (PlaylistStackTile) -> Unit,
    modifier: Modifier = Modifier,
    /** In "Continue your playlists": which version it is and what's next, in place of how much is in it. */
    carryingOn: Boolean = false,
) {
    val item = tile.card
    val stack = tile.stack
    val wide = view.image == PlaylistTileImage.WIDE
    val versions = if (stack.several) pluralStringResource(R.plurals.playlists_library_versions, stack.versions.size, stack.versions.size) else null
    val status = stack.watching?.status.takeIf { view.progress != PlaylistProgress.NONE }
    // On a break, how long is left alone: a tile has no room for the version too.
    val next = if (!carryingOn) null else pauses.lineOf(stack.front) ?: listOfNotNull(stack.front.name.takeIf { it != stack.name }, stack.front.carryOn?.let { dev.nitrate.core.recap.CatchUps.short(it).text() }).joinToString("  ·  ")
    // A stack says it of the version, on its page.
    val recommended = !stack.several && !carryingOn && pauses.recommended(stack.front.playlist.id)
    val missing = if (carryingOn) 0 else pauses.missing(stack)
    val said = listOfNotNull(item.spokenTitle, if (recommended) dev.nitrate.core.playlists.PlaylistGuideWords.recommended.text() else null, if (missing > 0) dev.nitrate.core.playlists.PlaylistGuideWords.missingSaid(missing).text() else null, versions, next, status?.line?.text()).joinToString(", ")
    Column(modifier.fillMaxWidth()) {
        // The card behind keeps its room on every tile, so a row's pictures line up.
        Box(Modifier.padding(horizontal = 10.dp).fillMaxWidth().height(5.dp).then(if (stack.several) Modifier.background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.32f), RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)) else Modifier))
        Card(
            onClick = { onOpen(tile) },
            // A picture card: read out by its name (the words under it sit outside the card).
            modifier = Modifier.fillMaxWidth().aspectRatio(if (wide) 16f / 9f else 1f).onPlayKey { onPlay(tile) }
                .semantics { contentDescription = said },
        ) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
                val ownWide = repository.imageUrl(item, ImageKind.THUMB, 400) ?: repository.backdropUrl(item)
                val primary = repository.imageUrl(item, ImageKind.PRIMARY, 400)
                when {
                    wide && ownWide != null -> TileImage(ownWide)
                    wide && primary != null -> StylizedArt(primary)
                    primary != null -> TileImage(primary)
                    else -> Text(item.name, Modifier.align(Alignment.Center).padding(12.dp), textAlign = TextAlign.Center)
                }
                // One under the other: a tile is too narrow for both side by side.
                Column(Modifier.align(Alignment.TopStart).padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (recommended) dev.nitrate.tv.ui.playlist.RecommendedPill()
                    if (missing > 0) dev.nitrate.tv.ui.playlist.MissingPill(missing)
                }
                if (item.user.isFavorite) {
                    Text("♥", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.align(Alignment.TopEnd).padding(10.dp))
                }
                if (view.progress == PlaylistProgress.BAR && status != null) ProgressLine(status.share, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp))
            }
        }
        Text(
            item.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp),
        )
        val under = listOfNotNull(
            next ?: versions ?: stack.front.entries?.size?.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.playlists_library_titles, it, it) },
            status?.takeIf { view.progress == PlaylistProgress.COUNT }?.line?.text(),
        ).joinToString("  ·  ")
        // Its room is kept while what's in them is being read.
        Text(under, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TileImage(url: String) {
    AsyncImage(url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
}

/**
 * For playlists without wide art: the square cover, sharp and centred, over a blurred, dimmed
 * copy of itself. Blur needs Android 12+; older devices just get the dimmed copy.
 */
@Composable
private fun StylizedArt(url: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AsyncImage(url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().blur(24.dp))
        Box(Modifier.fillMaxSize().background(dev.nitrate.tv.ui.theme.scrim(0.45f)))
        AsyncImage(
            url,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxHeight(0.8f).aspectRatio(1f).clip(androidx.tv.material3.MaterialTheme.shapes.small),
        )
    }
}

@Composable
private fun PlaylistViewOptions(view: PlaylistLibraryView, onChange: (PlaylistLibraryView) -> Unit, onDismiss: () -> Unit) {
    dev.nitrate.tv.ui.lists.TvDialog(onDismiss, width = 460) {
        val first = remember { FocusRequester() }
        Column(
            Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.playlists_library_view_options), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))
            ListItem(
                selected = false,
                onClick = { onChange(view.copy(image = PlaylistTileImage.entries[(view.image.ordinal + 1) % PlaylistTileImage.entries.size])) },
                headlineContent = { Text(stringResource(R.string.playlists_library_tiles)) },
                trailingContent = { Text("${view.image.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
                modifier = Modifier.focusRequester(first),
            )
            ListItem(
                selected = false,
                onClick = { onChange(view.copy(progress = PlaylistProgress.entries[(view.progress.ordinal + 1) % PlaylistProgress.entries.size])) },
                headlineContent = { Text(stringResource(R.string.playlists_library_progress)) },
                trailingContent = { Text("${view.progress.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
            )
            ListItem(
                selected = false,
                onClick = { onChange(view.copy(stacks = !view.stacks)) },
                headlineContent = { Text(stringResource(R.string.playlists_library_stacks)) },
                supportingContent = { Text(stringResource(R.string.playlists_library_stacks_note)) },
                trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = view.stacks, onCheckedChange = null) },
            )
            ListItem(
                selected = false,
                onClick = { onChange(view.copy(groupByTag = !view.groupByTag)) },
                headlineContent = { Text(stringResource(R.string.playlists_library_group_by_tag)) },
                supportingContent = { Text(stringResource(R.string.playlists_library_untagged_note, OTHER_GROUP)) },
                trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = view.groupByTag, onCheckedChange = null) },
            )
        }
        TakeFocus(first)
    }
}

/** How many playlists are kept on the device for the menu's preview row. */
internal const val PLAYLIST_PREVIEW_KEPT = 24

/** Where a Playlists library's playlists are kept on the device (the menu's preview row reads them). */
fun playlistsPreviewKey(libraryId: String): String = "playlists-library/$libraryId"
