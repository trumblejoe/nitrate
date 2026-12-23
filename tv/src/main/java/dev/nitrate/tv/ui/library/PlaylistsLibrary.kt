package dev.nitrate.tv.ui.library

import dev.nitrate.android.words.text
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Card
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.nitrate.core.MediaServer
import dev.nitrate.core.LibrarySort
import dev.nitrate.android.storage.DisplaySettingsStore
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
private data class PlaylistGroup(val name: String, val items: List<MediaItem>)

/** Groups by tag, sorted case-insensitively, with untagged playlists last under "Other". */
private fun groupByTag(items: List<MediaItem>): List<PlaylistGroup> {
    val byTag = sortedMapOf<String, MutableList<MediaItem>>(String.CASE_INSENSITIVE_ORDER)
    val untagged = mutableListOf<MediaItem>()
    for (item in items) {
        val tags = item.tags.orEmpty().map(String::trim).filter(String::isNotEmpty).distinctBy(String::lowercase)
        if (tags.isEmpty()) untagged += item else tags.forEach { byTag.getOrPut(it) { mutableListOf() } += item }
    }
    return byTag.map { (tag, list) -> PlaylistGroup(tag, list) } +
        listOfNotNull(untagged.takeIf { it.isNotEmpty() }?.let { PlaylistGroup(OTHER_GROUP, it) })
}

@Composable
fun PlaylistsLibrary(
    repository: MediaServer,
    settings: DisplaySettingsStore,
    library: MediaItem,
    onOpen: (MediaItem) -> Unit,
    onPlay: (MediaItem) -> Unit,
) {
    val userId = repository.userId.orEmpty()
    val pageKey = "library/${library.id}"
    val view by remember(pageKey) { settings.view(userId, pageKey, PlaylistLibraryView()) }
        .collectAsState(PlaylistLibraryView())
    val scope = rememberCoroutineScope()
    val save: (PlaylistLibraryView) -> Unit = { scope.launch { settings.saveView(userId, pageKey, it) } }
    var showOptions by remember { mutableStateOf(false) }

    val vm = viewModel(key = "playlists-${library.id}") {
        LibraryGridViewModel(repository, library, LibrarySort.NAME, includeTags = true)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    // Grouping needs every playlist, not just the first page.
    LaunchedEffect(view.groupByTag) { if (view.groupByTag) vm.loadAll() }

    val header: @Composable () -> Unit = {
        Row(
            Modifier.padding(top = 24.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(library.name.orEmpty(), style = MaterialTheme.typography.headlineMedium)
            OutlinedButton(onClick = { showOptions = true }) { Text(stringResource(R.string.playlists_library_view_options)) }
        }
    }

    // Kept on the device as the page last showed them (as every page of rows is), so the menu's
    // pop-up can show a few of them without asking the server.
    val container = dev.nitrate.tv.ui.pages.LocalTvContainer.current
    LaunchedEffect(state.items.take(PLAYLIST_PREVIEW_KEPT).map { it.id }) {
        val cache = container?.dataCache ?: return@LaunchedEffect
        if (state.items.isEmpty()) return@LaunchedEffect
        val account = repository.currentAccountKey ?: "${repository.serverUrl}|${repository.userId}"
        val row = dev.nitrate.core.rows.MediaRow(playlistsPreviewKey(library.id), dev.nitrate.core.words.Words.plain(library.name.orEmpty()), state.items.take(PLAYLIST_PREVIEW_KEPT), dev.nitrate.core.rows.RowDisplay(dev.nitrate.core.rows.RowStyle.POSTER))
        runCatching { cache.write(account, playlistsPreviewKey(library.id), dev.nitrate.android.storage.CachedPage(listOf(row))) }
    }
    // Focus starts on the page (the first playlist, else View options), as on every TV page: with
    // nothing focused the remote had nothing to move from. Asked again once the playlists arrive.
    val pageFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(state.items.isEmpty(), view.groupByTag) {
        repeat(12) { if (runCatching { pageFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; kotlinx.coroutines.delay(40) }
    }
    // Steady (the libraries' view, core `Steady.listView`): the focused playlist's words and artwork down one side, the playlists beside.
    val prefs = dev.nitrate.tv.ui.components.LocalDisplayPrefs.current
    if (dev.nitrate.core.pages.Steady.listView(prefs) == dev.nitrate.core.pages.BrowseView.STEADY) SteadyPlaylists(
        repository, library.name.orEmpty(), state.items, view, pageFocus, vm::loadMore, onOptions = { showOptions = true }, onOpen, onPlay,
    )
    else Box(Modifier.fillMaxSize().focusRequester(pageFocus).focusGroup()) {
    if (view.groupByTag) {
        GroupedGrid(repository, view, groupByTag(state.items), header, onOpen, onPlay)
    } else {
        val gridState = rememberLazyGridState()
        LaunchedEffect(gridState) {
            snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
                .collect { last -> if (last >= state.items.size - 20) vm.loadMore() }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(view.image.columns),
            state = gridState,
            contentPadding = PaddingValues(start = PagePadding, end = PagePadding, bottom = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "header", span = { GridItemSpan(maxLineSpan) }) { header() }
            items(state.items, key = { it.id }) { PlaylistTile(it, repository, view, onOpen, onPlay) }
        }
    }
    }

    if (showOptions) PlaylistViewOptions(view, save) { showOptions = false }
}

/**
 * The playlists in the Steady frame ([SteadySide], as every library's list): the focused one's words and artwork in
 * their fixed place, View options under them, and the playlists beside. Grouped by tag, each group has its heading
 * among the playlists; Groups (and ⏩ ⏪) goes straight to one.
 */
@Composable
private fun SteadyPlaylists(
    repository: MediaServer,
    name: String,
    items: List<MediaItem>,
    view: PlaylistLibraryView,
    first: FocusRequester,
    onMore: () -> Unit,
    onOptions: () -> Unit,
    onOpen: (MediaItem) -> Unit,
    onPlay: (MediaItem) -> Unit,
) {
    val prefs = dev.nitrate.tv.ui.components.LocalDisplayPrefs.current
    val wordsEnd = dev.nitrate.core.pages.Steady.listWordsEnd(prefs)
    val groups = remember(items, view.groupByTag) { if (view.groupByTag) groupByTag(items) else emptyList() }
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    // The playlist in front (its group and place): kept as focus goes to the buttons, so the words stay.
    var chosen by remember(view.groupByTag) { mutableStateOf<Pair<String?, Int>>(null to 0) }
    val group = groups.firstOrNull { it.name == chosen.first } ?: groups.firstOrNull()
    val list = group?.items ?: items
    val place = chosen.second.coerceIn(0, maxOf(list.lastIndex, 0))
    val shown = list.getOrNull(place)
    val label = group?.name ?: name
    var choosingGroup by remember { mutableStateOf(false) }

    LaunchedEffect(grid, items.size) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last -> if (last >= items.size - 20) onMore() }
    }
    val firstTiles = remember(groups) { groups.map { FocusRequester() } }
    fun jumpTo(to: Int) {
        val g = to.coerceIn(0, maxOf(groups.lastIndex, 0))
        if (groups.isEmpty()) return
        scope.launch {
            grid.scrollToItem(groups.take(g).sumOf { it.items.size + 1 })
            repeat(10) { if (runCatching { firstTiles[g].requestFocus() }.getOrDefault(false)) return@launch; kotlinx.coroutines.delay(32) }
        }
    }
    val side: @Composable () -> Unit = {
        SteadySide(
            repository, shown, if (shown != null) dev.nitrate.tv.ui.components.rowCaptionLabel(label, place + 1, list.size) else null, wordsEnd,
            header = { Text(name, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = if (wordsEnd) 0.dp else PagePadding, top = 24.dp)) },
        ) {
            ButtonsWrapped(if (items.isEmpty()) Modifier.focusRequester(first).focusGroup() else Modifier) {
                OutlinedButton(onClick = onOptions) { Text(stringResource(R.string.playlists_library_view_options)) }
                if (groups.size > 1) OutlinedButton(onClick = { choosingGroup = true }) { Text(stringResource(R.string.playlists_library_groups)) }
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        SteadyCorner(shown?.let { repository.backdropUrl(it) ?: repository.imageUrl(it, ImageKind.THUMB, 800) ?: repository.imageUrl(it, ImageKind.PRIMARY, 800) }, wordsEnd)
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
                modifier = Modifier.weight(1f).fillMaxHeight().then(if (items.isNotEmpty()) Modifier.focusRequester(first).focusGroup() else Modifier).onPreviewKeyEvent { event ->
                    val by = when (event.key) { Key.MediaFastForward -> 1; Key.MediaRewind -> -1; else -> 0 }
                    if (by == 0 || group == null) return@onPreviewKeyEvent false
                    if (event.type == KeyEventType.KeyUp) jumpTo(groups.indexOf(group) + by)
                    true
                },
            ) {
                if (view.groupByTag) groupedItems(groups, repository, view, onOpen, onPlay, firstTiles) { g, index -> chosen = g to index }
                else items(items.size, key = { items[it].id }) { i ->
                    PlaylistTile(items[i], repository, view, onOpen, onPlay, Modifier.onFocusChanged { if (it.hasFocus) chosen = null to i })
                }
            }
            if (wordsEnd) side()
        }
    }
    if (choosingGroup) dev.nitrate.tv.ui.lists.TvDialog({ choosingGroup = false }, width = 460) {
        Text(stringResource(R.string.playlists_library_groups), style = MaterialTheme.typography.headlineSmall)
        val current = remember { FocusRequester() }
        LazyColumn(Modifier.fillMaxWidth()) {
            itemsIndexed(groups, key = { _, g -> g.name }) { i, g ->
                ListItem(
                    selected = g == group,
                    onClick = { choosingGroup = false; jumpTo(i) },
                    headlineContent = { Text(g.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingContent = { Text("${g.items.size}") },
                    modifier = if (g == group) Modifier.focusRequester(current) else Modifier,
                )
            }
        }
        LaunchedEffect(Unit) { runCatching { current.requestFocus() } }
    }
}

@Composable
private fun GroupedGrid(
    repository: MediaServer,
    view: PlaylistLibraryView,
    groups: List<PlaylistGroup>,
    header: @Composable () -> Unit,
    onOpen: (MediaItem) -> Unit,
    onPlay: (MediaItem) -> Unit,
) {
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    var focused by remember { mutableStateOf<Pair<String, Int>?>(null) }

    // Grid index of each group's heading: header item, then per group a heading plus its items.
    val headingIndex = remember(groups) {
        var index = 1
        groups.map { group -> index.also { index += 1 + group.items.size } }
    }
    val currentGroup by remember(groups) {
        derivedStateOf {
            val first = gridState.firstVisibleItemIndex
            headingIndex.indexOfLast { it <= first + 1 }.coerceAtLeast(0)
        }
    }
    // The first playlist of each group, to take focus when fast-forward/rewind jump there.
    val firstTiles = remember(groups) { groups.map { FocusRequester() } }
    fun jumpTo(group: Int, moveFocus: Boolean = false) {
        val g = group.coerceIn(0, groups.lastIndex)
        val target = headingIndex.getOrNull(g) ?: return
        scope.launch {
            gridState.animateScrollToItem(target)
            // Focus goes with the jump, so it isn't left on a tile scrolled out of view.
            if (moveFocus) runCatching { firstTiles[g].requestFocus() }
        }
    }

    Row(Modifier.fillMaxSize()) {
        // Side list of groups: shows where you are and jumps on select.
        LazyColumn(
            Modifier.width(200.dp).fillMaxHeight().padding(start = 24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            itemsIndexed(groups, key = { _, g -> g.name }) { i, group ->
                ListItem(
                    selected = i == currentGroup,
                    onClick = { jumpTo(i) },
                    headlineContent = { Text(group.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text("${group.items.size}") },
                )
            }
        }
        Box(Modifier.weight(1f)) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(view.image.columns),
                state = gridState,
                contentPadding = PaddingValues(start = 24.dp, end = PagePadding, bottom = 72.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
                modifier = Modifier.fillMaxSize().onPreviewKeyEvent { event ->
                    // Fast-forward / rewind jump between groups.
                    val up = event.type == KeyEventType.KeyUp
                    when (event.key) {
                        Key.MediaFastForward -> { if (up) jumpTo(currentGroup + 1, moveFocus = true); true }
                        Key.MediaRewind -> { if (up) jumpTo(currentGroup - 1, moveFocus = true); true }
                        else -> false
                    }
                },
            ) {
                item(key = "header", span = { GridItemSpan(maxLineSpan) }) { header() }
                groupedItems(groups, repository, view, onOpen, onPlay, firstTiles) { group, index -> focused = group to index }
            }
            focused?.let { (name, index) ->
                val size = groups.firstOrNull { it.name == name }?.items?.size ?: 0
                Text(
                    "$name · ${index + 1} / $size",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = PagePadding, bottom = 24.dp),
                )
            }
        }
    }
}

private fun LazyGridScope.groupedItems(
    groups: List<PlaylistGroup>,
    repository: MediaServer,
    view: PlaylistLibraryView,
    onOpen: (MediaItem) -> Unit,
    onPlay: (MediaItem) -> Unit,
    firstTiles: List<FocusRequester>,
    onFocus: (group: String, index: Int) -> Unit,
) {
    for ((g, group) in groups.withIndex()) {
        // Each heading spans the line, so a group always starts on a fresh row.
        item(key = "group-${group.name}", span = { GridItemSpan(maxLineSpan) }) {
            Text(group.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp))
        }
        items(group.items.size, key = { "${group.name}-${group.items[it].id}" }) { i ->
            val item = group.items[i]
            PlaylistTile(
                item, repository, view, onOpen, onPlay,
                Modifier.then(if (i == 0) Modifier.focusRequester(firstTiles[g]) else Modifier).onFocusChanged { if (it.hasFocus) onFocus(group.name, i) },
            )
        }
    }
}

@Composable
private fun PlaylistTile(
    item: MediaItem,
    repository: MediaServer,
    view: PlaylistLibraryView,
    onOpen: (MediaItem) -> Unit,
    onPlay: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val wide = view.image == PlaylistTileImage.WIDE
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Card(
            onClick = { onOpen(item) },
            // A picture card: read out by its name (the words under it sit outside the card).
            modifier = Modifier.fillMaxWidth().aspectRatio(if (wide) 16f / 9f else 1f).onPlayKey { onPlay(item) }
                .semantics { contentDescription = item.spokenTitle },
        ) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
                val ownWide = repository.imageUrl(item, ImageKind.THUMB, 400) ?: repository.backdropUrl(item)
                val primary = repository.imageUrl(item, ImageKind.PRIMARY, 400)
                when {
                    wide && ownWide != null -> TileImage(ownWide)
                    wide && primary != null -> StylizedArt(primary)
                    primary != null -> TileImage(primary)
                    else -> Text(item.name.orEmpty(), Modifier.align(Alignment.Center).padding(12.dp), textAlign = TextAlign.Center)
                }
                if (item.user.isFavorite) {
                    Text("♥", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.align(Alignment.TopEnd).padding(10.dp))
                }
                if (view.progress == PlaylistProgress.BAR) ProgressBar(item, Modifier.align(Alignment.BottomStart))
            }
        }
        Text(
            item.name.orEmpty(),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 10.dp),
        )
        if (view.progress == PlaylistProgress.COUNT) {
            val unwatched = item.user.unplayedCount
            val text = when {
                unwatched == null -> null
                unwatched == 0 -> stringResource(R.string.playlists_library_all_watched)
                else -> pluralStringResource(R.plurals.playlists_library_unwatched, unwatched, unwatched)
            }
            text?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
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
private fun ProgressBar(item: MediaItem, modifier: Modifier) {
    val fraction = (item.user.playedPercentage ?: 0.0).toFloat() / 100f
    if (fraction <= 0f) return
    val accent = MaterialTheme.colorScheme.primary
    Column(modifier.fillMaxWidth()) {
        // Soft glow above the bar so it reads over bright artwork.
        Box(
            Modifier.fillMaxWidth(fraction).height(10.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, accent.copy(alpha = 0.35f)))),
        )
        Box(Modifier.fillMaxWidth(fraction).height(4.dp).background(accent))
    }
}

@Composable
private fun PlaylistViewOptions(view: PlaylistLibraryView, onChange: (PlaylistLibraryView) -> Unit, onDismiss: () -> Unit) {
    dev.nitrate.tv.ui.lists.TvDialog(onDismiss, width = 460) {
        Column(
            Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.playlists_library_view_options), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))
            ListItem(
                selected = false,
                onClick = { onChange(view.copy(image = PlaylistTileImage.entries[(view.image.ordinal + 1) % PlaylistTileImage.entries.size])) },
                headlineContent = { Text(stringResource(R.string.playlists_library_tiles)) },
                trailingContent = { Text("${view.image.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
            )
            ListItem(
                selected = false,
                onClick = { onChange(view.copy(progress = PlaylistProgress.entries[(view.progress.ordinal + 1) % PlaylistProgress.entries.size])) },
                headlineContent = { Text(stringResource(R.string.playlists_library_progress)) },
                trailingContent = { Text("${view.progress.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
            )
            ListItem(
                selected = false,
                onClick = { onChange(view.copy(groupByTag = !view.groupByTag)) },
                headlineContent = { Text(stringResource(R.string.playlists_library_group_by_tag)) },
                supportingContent = { Text(stringResource(R.string.playlists_library_untagged_note, OTHER_GROUP)) },
                trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = view.groupByTag, onCheckedChange = null) },
            )
        }
    }
}

/** How many playlists are kept on the device for the menu's preview row. */
internal const val PLAYLIST_PREVIEW_KEPT = 24

/** Where a Playlists library's playlists are kept on the device (the menu's preview row reads them). */
fun playlistsPreviewKey(libraryId: String): String = "playlists-library/$libraryId"
