package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import dev.nitrate.android.playlists.PauseReader
import dev.nitrate.android.playlists.followPauses
import dev.nitrate.android.playlists.rememberWatchOrders
import dev.nitrate.android.viewmodel.GridState
import dev.nitrate.android.viewmodel.LibraryGridViewModel
import dev.nitrate.android.words.text
import dev.nitrate.core.LibrarySort
import dev.nitrate.core.MediaServer
import dev.nitrate.core.details.LookPages
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.formatRuntime
import dev.nitrate.core.playlists.PlaylistGuideWords
import dev.nitrate.core.playlists.PlaylistStack
import dev.nitrate.core.playlists.PlaylistStacks
import dev.nitrate.core.playlists.PlaylistVersion
import dev.nitrate.core.recap.CatchUps
import dev.nitrate.core.rows.PlaylistLibraryView
import dev.nitrate.core.rows.PlaylistProgress
import dev.nitrate.core.words.words
import dev.nitrate.mobile.ui.res.*
import dev.nitrate.showviews.look.LookColours
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The Playlists library's playlists as stacks (core [PlaylistStacks]), by what's in each as kept, then as read again. */
@Composable
private fun playlistStacks(actions: AppActions, libraryId: String, state: GridState, view: PlaylistLibraryView): List<PlaylistStack> {
    var contents by retained<Map<String, List<MediaItem>>>("playlist-contents/$libraryId") { emptyMap() }
    val ids = remember(state.items) { state.items.map { it.id } }
    val versions = remember(state.items) { state.items.mapNotNull { p -> p.version?.let { p.id to it } }.toMap() }
    // Whatever the sort, the same playlists: not read again for a new order.
    LaunchedEffect(ids.toSet(), versions, state.complete) {
        if (state.complete && ids.isNotEmpty()) actions.container.playlists.contentsOf(ids, versions).collect { contents = it }
    }
    return remember(state.items, contents, view.stacks) {
        PlaylistStacks.of(state.items, contents, together = view.stacks)
    }
}

/** The page's view options, the same stored choice as the TV's (per display profile). */
@Composable
private fun playlistsView(actions: AppActions, libraryId: String): PlaylistLibraryView {
    val user = actions.server.userId.orEmpty()
    val view by remember(user, libraryId) { actions.container.displaySettings.view(user, "library/$libraryId", PlaylistLibraryView()) }.collectAsState(PlaylistLibraryView())
    return view
}

/** "Break: 6 days left" while one counts down in it. */
@Composable
private fun PauseReader.lineOf(version: PlaylistVersion): String? = of(currentRun(version.playlist.id), version.entries).nowLine?.text()

/** An admin's mark on the playlist to watch, for everyone. */
@Composable
internal fun RecommendedPill(modifier: Modifier = Modifier) {
    Text(
        PlaylistGuideWords.recommended.text(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = LookColours.BrightInk, maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(50)).background(LookColours.BrightFace).padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

/** For admins: how many of the playlist's titles aren't in the library. */
@Composable
internal fun MissingPill(count: Int, modifier: Modifier = Modifier) {
    Text(
        PlaylistGuideWords.missing(count).text(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = Color.Black, maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(50)).background(MissingAmber).padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

private val MissingAmber = Color(0xFFFFB74D)

/** What the Watch Order Playlists plugin says of a playlist, as pills side by side; nothing when it says nothing. */
@Composable
internal fun GuidePills(recommended: Boolean, missing: Int, modifier: Modifier = Modifier) {
    if (!recommended && missing <= 0) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (recommended) RecommendedPill()
        if (missing > 0) MissingPill(missing)
    }
}

/** Carries on in [version] where it was left, as a sitting of it; one not under way opens. */
private fun AppActions.carryOn(version: PlaylistVersion) {
    val next = version.carryOn ?: return open(version.playlist)
    val run = container.playlists.currentRun(version.playlist.id)
    container.playlists.startedFrom(run, next.id)
    play(next.copy(playlistId = run), false)
}

/**
 * The Playlists library: those being watched first ("Continue your playlists"), then a tile for each playlist, those that are versions of one
 * series sharing a stacked one, which opens its versions ([PlaylistVersionsScreen]).
 */
@Composable
internal fun PlaylistsPage(actions: AppActions, library: MediaItem, options: Boolean, onOptions: (Boolean) -> Unit) {
    val vm = viewModel(key = "grid-${library.id}") { LibraryGridViewModel(actions.server, library, LibrarySort.NAME, includeTags = true, kept = actions.container.dataCache) }
    val state by vm.state.collectAsStateWithLifecycle()
    // Stacking needs every playlist, not just the first page (again after a new sort).
    LaunchedEffect(state.sort) { vm.loadAll() }
    val changes by actions.container.playlists.changes.collectAsState()
    LaunchedEffect(changes) { vm.changed(changes) }
    val easy = LocalDisplayPrefs.current.easyMode
    val orders = rememberWatchOrders(actions.server, actions.container.playlists, on = !easy)
    val view = playlistsView(actions, library.id)
    val stacks = playlistStacks(actions, library.id, state, view)
    val pauses = followPauses(actions.container.playlists)
    val under = remember(stacks) { PlaylistStacks.underWay(stacks) }
    val grid = rememberLazyGridState()
    // The row can come after the tiles (what's in each is read once they're listed), and the grid would keep
    // to the first tile: until the page is scrolled, it's shown from its top.
    val placed = remember { grid.firstVisibleItemIndex > 0 || under.isNotEmpty() }
    var scrolled by remember { mutableStateOf(placed) }
    LaunchedEffect(grid) { snapshotFlow { grid.isScrollInProgress }.first { it }; scrolled = true }
    LaunchedEffect(under.isNotEmpty()) { if (under.isNotEmpty() && !scrolled) grid.scrollToItem(0) }
    val followed = orders.orders.orEmpty().count { it.following }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 150.dp),
        state = grid,
        contentPadding = screenListPadding(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (under.isNotEmpty()) item(key = "carry-on", span = { GridItemSpan(maxLineSpan) }) { CarryOnRow(actions, under, view.progress, pauses) }
        // Following an order is what makes some of these playlists: its page is one tap away.
        if (!orders.orders.isNullOrEmpty()) item(key = "orders", span = { GridItemSpan(maxLineSpan) }) {
            PlainLine(stringResource(Res.string.orders_yours_title), if (followed > 0) stringResource(Res.string.playlists_page_orders_followed, followed.toString()) else "") { actions.nav.navigate(WatchOrdersRoute()) }
        }
        items(stacks, key = { it.versions.minOf { v -> v.playlist.id } }) { stack ->
            StackTile(actions.server, stack, view.progress, !stack.several && pauses.recommended(stack.front.playlist.id), pauses.missing(stack)) {
                if (stack.several) actions.nav.navigate(PlaylistVersionsRoute(library.id, stack.front.playlist.id)) else actions.open(stack.front.playlist)
            }
        }
    }
    if (options) PlaylistsOptions(actions, library.id, view, state.sort, vm::setSort) { onOptions(false) }
}

/** The artwork a stack carries on over: its playlist's, else what's next's, else the first title's with some. */
private fun artOf(server: MediaServer, version: PlaylistVersion): String? =
    server.backdropUrl(LookPages.listArt(version.playlist, version.entries.orEmpty(), version.carryOn) { server.backdropUrl(it) != null })

/** "Continue your playlists": the last one played the page's width when it's the only one, else a row to swipe through. */
@Composable
private fun CarryOnRow(actions: AppActions, under: List<PlaylistStack>, progress: PlaylistProgress, pauses: PauseReader) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(words("row_continue_playlists").text(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val room = maxWidth
            if (under.size == 1) CarryOnCard(actions, under.single(), progress, pauses, Modifier.fillMaxWidth())
            // The next card shows at the edge, so there's plainly more; the row runs to the screen's edges.
            else LazyRow(Modifier.requiredWidth(room + ScreenPadding * 2), contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(under, key = { it.front.playlist.id }) { CarryOnCard(actions, it, progress, pauses, Modifier.width(minOf(320.dp, room * 0.86f))) }
            }
        }
        Text(stringResource(Res.string.playlists_page_all), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
    }
}

/** A playlist being watched, over its artwork, with Continue; a tap elsewhere on it opens the playlist. */
@Composable
private fun CarryOnCard(actions: AppActions, stack: PlaylistStack, progress: PlaylistProgress, pauses: PauseReader, modifier: Modifier) {
    val version = stack.watching ?: return
    val next = version.carryOn ?: return
    AlwaysDark {
        Box(modifier.clip(RoundedCornerShape(16.dp)).background(LookColours.ButtonGlass).pressable({ actions.open(version.playlist) })) {
            artOf(actions.server, version)?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.matchParentSize()) }
            // Dark only where the words are.
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.1f to Color.Transparent, 0.8f to Color.Black.copy(alpha = 0.85f))))
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 96.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stack.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // A line on every card, so a row's cards are one height.
                val which = if (version.name != stack.name) stringResource(Res.string.playlists_page_watching, version.name)
                else version.entries.orEmpty().size.let { pluralStringResource(Res.plurals.playlists_page_titles, it, it) }
                Text(which, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (progress != PlaylistProgress.NONE) version.status?.let { st ->
                    if (progress == PlaylistProgress.BAR) ProgressLine(st.share, Modifier.fillMaxWidth().padding(vertical = 4.dp))
                    Text(st.line.text(), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f))
                }
                // On a break: how long is left, and the playlist, where it can be passed.
                val onBreak = pauses.lineOf(version)
                Row(
                    Modifier.padding(top = 8.dp).height(48.dp).clip(RoundedCornerShape(24.dp)).background(LookColours.BrightFace).pressable({ if (onBreak != null) actions.open(version.playlist) else actions.carryOn(version) }).padding(start = 14.dp, end = 20.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(if (onBreak != null) Icons.Default.DateRange else Icons.Default.PlayArrow, null, tint = LookColours.BrightInk)
                    Text(onBreak ?: stringResource(Res.string.playlists_page_continue, CatchUps.short(next).text()), color = LookColours.BrightInk, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** A tile: a stack has the edge of another card behind it and says how many versions it holds. */
@Composable
private fun StackTile(server: MediaServer, stack: PlaylistStack, progress: PlaylistProgress, recommended: Boolean, missing: Int, onOpen: () -> Unit) {
    val item = remember(stack) { stack.card { server.imageUrl(it, ImageKind.THUMB, 400) != null || server.backdropUrl(it) != null || server.imageUrl(it, ImageKind.PRIMARY, 400) != null } }
    val picture = server.imageUrl(item, ImageKind.THUMB, 400) ?: server.backdropUrl(item, 640) ?: server.imageUrl(item, ImageKind.PRIMARY, 400)
    val status = stack.watching?.status.takeIf { progress != PlaylistProgress.NONE }
    Column(Modifier.fillMaxWidth().pressable(onOpen).semantics(mergeDescendants = true) {}) {
        // The card behind keeps its room on every tile, so a row's pictures line up.
        Box(Modifier.padding(horizontal = 10.dp).fillMaxWidth().height(5.dp).then(if (stack.several) Modifier.background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.32f), RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)) else Modifier))
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceVariant)) {
            if (picture != null) AsyncImage(picture, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            // One under the other: a tile is too narrow for both side by side.
            Column(Modifier.align(Alignment.TopStart).padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (recommended) RecommendedPill()
                if (missing > 0) MissingPill(missing)
            }
            if (item.user.isFavorite) Icon(Icons.Default.Favorite, null, tint = accentColor(), modifier = Modifier.align(Alignment.TopEnd).padding(8.dp))
            if (progress == PlaylistProgress.BAR && status != null) ProgressLine(status.share, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp))
        }
        Text(stack.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        val size = if (stack.several) pluralStringResource(Res.plurals.playlists_page_versions, stack.versions.size, stack.versions.size)
        else stack.front.entries?.size?.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.playlists_page_titles, it, it) }
        Text(
            listOfNotNull(size, status?.takeIf { progress == PlaylistProgress.COUNT }?.line?.text()).joinToString("  ·  "),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ProgressLine(share: Float, modifier: Modifier, track: Color = Color.White.copy(alpha = 0.3f)) {
    Box(modifier.height(4.dp).clip(RoundedCornerShape(2.dp)).background(track)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(share.coerceIn(0f, 1f)).background(LookColours.Progress))
    }
}

/** Sort, how progress shows (or that it doesn't), and stacking. */
@OptIn(ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistsOptions(actions: AppActions, libraryId: String, view: PlaylistLibraryView, sort: LibrarySort, onSort: (LibrarySort) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    fun change(to: (PlaylistLibraryView) -> PlaylistLibraryView) {
        val user = actions.server.userId ?: return
        scope.launch { actions.container.displaySettings.updateView(user, "library/$libraryId", PlaylistLibraryView(), to) }
    }
    NitrateSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().fadingScroll().padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.playlists_page_options), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            SettingLines {
                ChoiceLine(stringResource(Res.string.playlists_page_progress), PlaylistProgress.entries.map { it to it.label.text() }, view.progress) { p -> change { it.copy(progress = p) } }
                ChoiceLine(stringResource(Res.string.playlists_page_sort), LibrarySort.entries.map { it to it.label.text() }, sort, onPick = onSort)
            }
            Row(
                Modifier.fillMaxWidth().toggleable(view.stacks, role = Role.Switch) { on -> change { it.copy(stacks = on) } }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.playlists_page_stacks), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(Res.string.playlists_page_stacks_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = view.stacks, onCheckedChange = null)
            }
        }
    }
}

/** A stack's versions: a line for each saying what tells it from the others, how much is in it and how far through it is. */
@Composable
fun PlaylistVersionsScreen(actions: AppActions, libraryId: String, playlistId: String) {
    val library = remember(libraryId) { MediaItem(libraryId, "", dev.nitrate.core.model.ItemKind.LIBRARY, collection = dev.nitrate.core.model.CollectionKind.PLAYLISTS) }
    val vm = viewModel(key = "grid-$libraryId") { LibraryGridViewModel(actions.server, library, LibrarySort.NAME, includeTags = true, kept = actions.container.dataCache) }
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.loadAll() }
    val view = playlistsView(actions, libraryId)
    val pauses = followPauses(actions.container.playlists)
    val stack = playlistStacks(actions, libraryId, state, view).firstOrNull { it.holds(playlistId) }
    BackScaffold(stack?.name.orEmpty(), onBack = { actions.nav.popBackStack() }) { padding ->
        when {
            stack != null -> LazyColumn(
                Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = 4.dp, bottom = bottomInset(ScreenPadding)),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                artOf(actions.server, stack.front)?.let { url ->
                    item(key = "art") { AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(if (wideDetails()) 4f else 16f / 9f).clip(RoundedCornerShape(16.dp))) }
                }
                items(stack.versions, key = { it.playlist.id }) { VersionLine(it, view.progress, pauses.recommended(it.playlist.id), pauses.missing(it.playlist.id)) { actions.open(it.playlist) } }
            }
            state.error != null -> Box(Modifier.padding(padding)) { ErrorMessage(state.error!!, vm::loadMore) }
            else -> ListPlaceholder(Modifier.padding(padding))
        }
    }
}

@Composable
private fun VersionLine(version: PlaylistVersion, progress: PlaylistProgress, recommended: Boolean, missing: Int, onOpen: () -> Unit) {
    val words = MaterialTheme.colorScheme.onSurface
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(words.copy(alpha = 0.08f)).pressable(onOpen).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(version.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = words, maxLines = 2, overflow = TextOverflow.Ellipsis)
        GuidePills(recommended, missing, Modifier.padding(vertical = 2.dp))
        version.difference?.let { Text(it.text(), style = MaterialTheme.typography.bodyMedium, color = words.copy(alpha = 0.8f)) }
        val status = version.status.takeIf { progress != PlaylistProgress.NONE }
        val started = version.lastPlayedMs != null || (version.status?.watched ?: 0) > 0
        val facts = listOfNotNull(
            version.entries?.size?.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.playlists_page_titles, it, it) },
            version.runtimeMs.takeIf { it > 0 }?.let { formatRuntime(it).text() },
            status?.let { if (started) it.line.text() else stringResource(Res.string.playlists_page_not_started) },
        )
        if (facts.isNotEmpty()) Text(facts.joinToString("  ·  "), style = MaterialTheme.typography.labelLarge, color = words)
        if (status != null && started && progress == PlaylistProgress.BAR) ProgressLine(status.share, Modifier.fillMaxWidth().padding(top = 6.dp), track = words.copy(alpha = 0.25f))
    }
}
