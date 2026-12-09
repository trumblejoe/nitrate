package dev.nitrate.mobile.ui

import dev.nitrate.android.words.text
import dev.nitrate.android.words.rememberSay
import dev.nitrate.core.pages.yearOf
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import dev.nitrate.android.viewmodel.BrowseViewModel
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.Browse
import dev.nitrate.core.pages.BrowseOptions
import dev.nitrate.core.pages.BrowseView
import dev.nitrate.core.pages.GridLayout
import dev.nitrate.core.pages.QuerySort
import dev.nitrate.core.pages.ResolutionFilter
import dev.nitrate.core.pages.WatchFilter
import dev.nitrate.core.pages.facts
import kotlinx.coroutines.launch
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.browse_age_rating
import dev.nitrate.mobile.ui.res.browse_all_shown
import dev.nitrate.mobile.ui.res.browse_any
import dev.nitrate.mobile.ui.res.browse_audio_codec
import dev.nitrate.mobile.ui.res.browse_bit_depth
import dev.nitrate.mobile.ui.res.browse_bit_depth_label
import dev.nitrate.mobile.ui.res.browse_choose_tags
import dev.nitrate.mobile.ui.res.browse_clear_filters
import dev.nitrate.mobile.ui.res.browse_clear_tags
import dev.nitrate.mobile.ui.res.browse_collage_lines
import dev.nitrate.mobile.ui.res.browse_decade
import dev.nitrate.mobile.ui.res.browse_decade_label
import dev.nitrate.mobile.ui.res.browse_done
import dev.nitrate.mobile.ui.res.browse_dynamic_range
import dev.nitrate.mobile.ui.res.browse_edit
import dev.nitrate.mobile.ui.res.browse_favourites_only
import dev.nitrate.mobile.ui.res.browse_filters_on
import dev.nitrate.mobile.ui.res.browse_find_tag
import dev.nitrate.mobile.ui.res.browse_genres
import dev.nitrate.mobile.ui.res.browse_load_more_failed
import dev.nitrate.mobile.ui.res.browse_more_tags
import dev.nitrate.mobile.ui.res.browse_next
import dev.nitrate.mobile.ui.res.browse_no_tag_matches
import dev.nitrate.mobile.ui.res.browse_no_titles
import dev.nitrate.mobile.ui.res.browse_nothing_matches
import dev.nitrate.mobile.ui.res.browse_order
import dev.nitrate.mobile.ui.res.browse_order_a_to_z
import dev.nitrate.mobile.ui.res.browse_order_highest_first
import dev.nitrate.mobile.ui.res.browse_order_lowest_first
import dev.nitrate.mobile.ui.res.browse_order_z_to_a
import dev.nitrate.mobile.ui.res.browse_pattern_state
import dev.nitrate.mobile.ui.res.browse_previous
import dev.nitrate.mobile.ui.res.browse_quality
import dev.nitrate.mobile.ui.res.browse_rating
import dev.nitrate.mobile.ui.res.browse_remove_tag
import dev.nitrate.mobile.ui.res.browse_select_to_edit
import dev.nitrate.mobile.ui.res.browse_selected
import dev.nitrate.mobile.ui.res.browse_selected_count
import dev.nitrate.mobile.ui.res.browse_sort_by
import dev.nitrate.mobile.ui.res.browse_sort_filter
import dev.nitrate.mobile.ui.res.browse_tags
import dev.nitrate.mobile.ui.res.browse_tags_all
import dev.nitrate.mobile.ui.res.browse_tags_any
import dev.nitrate.mobile.ui.res.browse_tags_chosen
import dev.nitrate.mobile.ui.res.browse_tags_matching
import dev.nitrate.mobile.ui.res.browse_tags_page
import dev.nitrate.mobile.ui.res.browse_titles_count
import dev.nitrate.mobile.ui.res.browse_try_again
import dev.nitrate.mobile.ui.res.browse_video_codec
import dev.nitrate.mobile.ui.res.browse_view_state
import dev.nitrate.mobile.ui.res.browse_watched
import dev.nitrate.mobile.ui.res.cancel
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Sorts offered when browsing a library (Random and Last watched suit rows better). */
private val BROWSE_SORTS = listOf(QuerySort.NAME, QuerySort.DATE_ADDED, QuerySort.RELEASE_DATE, QuerySort.RATING, QuerySort.CRITIC_RATING, QuerySort.RUNTIME, QuerySort.DATE_PLAYED)

/**
 * A library's full list's options and titles: one per library on a screen, shared by the list and
 * the Customize sheet (which holds its View) so a change there shows at once.
 */
@Composable
fun browseViewModel(
    actions: AppActions,
    library: MediaItem,
    /** Where the list's options are saved: the library's own, or a section's (Unwatched keeps its own). */
    key: String = "browse/${library.id}",
    startWith: dev.nitrate.core.pages.BrowseOptions = dev.nitrate.core.pages.BrowseOptions(),
): BrowseViewModel =
    viewModel(key = "browse-${library.id}-$key") { BrowseViewModel(actions.server, actions.container.displaySettings, library, key, startWith) }

/**
 * A library's full list: sort, filters (watched, favourites, genres, decade, rating, 4K/HD),
 * and an A–Z strip to jump through when sorted by name. Posters, artwork or lines (its view)
 * is chosen in the page's Customize sheet.
 */
@Composable
fun BrowseLibrary(actions: AppActions, library: MediaItem, header: (@Composable () -> Unit)? = null, vm: BrowseViewModel = browseViewModel(actions, library)) {
    val prefs = LocalDisplayPrefs.current
    val state by vm.state.collectAsStateWithLifecycle()
    // The titles as every part of the page shows them: spoiler-safe (an unseen episode "Episode 5", blurred).
    val safeItems = spoilerSafe(state.items)
    val genres by vm.genres.collectAsStateWithLifecycle()
    val libraryFilters by vm.filters.collectAsStateWithLifecycle()
    val options = state.options
    val scope = rememberCoroutineScope()
    val grid = rememberLazyGridState()
    val list = rememberLazyListState()
    // New sort, filters or view: a new list, from its top.
    val update: ((dev.nitrate.core.pages.BrowseOptions) -> dev.nitrate.core.pages.BrowseOptions) -> Unit = { change ->
        vm.update(change)
        scope.launch { runCatching { grid.scrollToItem(0) }; runCatching { list.scrollToItem(0) } }
    }
    var filtering by remember { mutableStateOf(false) }
    // Admins, and metadata editors whose libraries include this one: pick titles to edit together.
    val account by actions.container.account.collectAsState()
    val canBulkEdit = account?.canEditMetadataIn(library.id) == true && library.collection != dev.nitrate.core.model.CollectionKind.MUSIC
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var editing by remember { mutableStateOf(false) }
    fun tap(item: MediaItem) {
        if (selecting) selected = if (item.id in selected) selected - item.id else selected + item.id else actions.open(item)
    }
    // Album covers are square.
    val square = library.collection == dev.nitrate.core.model.CollectionKind.MUSIC
    val shape = if (square) CardShape.SQUARE else CardShape.POSTER
    // Artwork view: wide pictures (backdrops and thumbs) instead of posters.
    val artwork = options.view == BrowseView.ARTWORK && !square
    val cardShape = if (artwork) CardShape.WIDE else shape

    // Load the next page near the end.
    LaunchedEffect(grid, list, options.view) {
        snapshotFlow {
            if (options.view != BrowseView.LIST) grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            else list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        }.collect { last -> if (last >= state.items.size - 20) vm.loadMore() }
    }
    // The title a letter jump landed on, outlined for a moment: in a grid it's often mid-row,
    // after the previous letter's last titles.
    var jumpedTo by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(jumpedTo) { if (jumpedTo != null) { kotlinx.coroutines.delay(1_800); jumpedTo = null } }
    // The chosen title in a drawn view, held here so the jump bar can move it.
    val chosen = rememberSaveable { androidx.compose.runtime.mutableIntStateOf(0) }
    // The jump bar follows the sort: letters, decades, rating bands, how recently added.
    val stops = remember(options.sort, options.descending) { dev.nitrate.core.pages.JumpBar.stops(options) }
    fun jump(stop: String) {
        scope.launch {
            val index = vm.positionOfStop(stop) ?: return@launch
            if (options.view.shared) { chosen.intValue = index; return@launch }
            // The titles up to it have just loaded: wait until the list shows them (it draws the
            // spoiler-safe copy, made as the page recomposes), else the scroll stops at the old end.
            kotlinx.coroutines.withTimeoutOrNull(2_000) {
                snapshotFlow { if (options.view != BrowseView.LIST) grid.layoutInfo.totalItemsCount else list.layoutInfo.totalItemsCount }.first { it > index }
            }
            if (options.view != BrowseView.LIST) grid.scrollToItem(index) else list.scrollToItem(index)
            jumpedTo = vm.state.value.items.getOrNull(index)?.id
        }
    }
    // [ ] (and a keyboard's ⏪ ⏩): the previous or next view, as the TV's remote does.
    fun cycleView(by: Int) {
        val all = BrowseView.entries.filterNot { it.tvOnly }
        val next = all[(all.indexOf(options.view).coerceAtLeast(0) + by).mod(all.size)]
        vm.update { it.copy(view = next) }
    }

    // Fixed grid: the tabs and the bar stay at the top; Scrolling grid: they scroll away with the posters.
    val pinned = options.gridLayout == GridLayout.FIXED
    // The tabs (from the library page), the Sort/Filters bar and, for admins, picking titles to edit.
    val top: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth()) {
            header?.invoke()
            BrowseBar(options, state.total, onChange = update, onFilters = { filtering = true }, onView = { v -> vm.update { it.copy(view = v) } })
            if (canBulkEdit) Row(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding), verticalAlignment = Alignment.CenterVertically) {
                if (!selecting) {
                    TextButton(onClick = { selecting = true }) { Text(stringResource(Res.string.browse_select_to_edit)) }
                } else {
                    Text(stringResource(Res.string.browse_selected_count, selected.size), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = { selected = selected + state.items.map { it.id } }) { Text(stringResource(Res.string.browse_all_shown)) }
                    TextButton(onClick = { editing = true }, enabled = selected.isNotEmpty()) { Text(stringResource(Res.string.browse_edit)) }
                    TextButton(onClick = { selecting = false; selected = emptySet() }) { Text(stringResource(Res.string.cancel)) }
                }
            }
        }
    }
    // Scrolling grid: how tall the top is, so the A–Z strip starts below it.
    var topHeight by remember { mutableStateOf(0) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    // In the grid or list, the top spans the whole width (the cards keep their side padding).
    val endPad = if (stops.isNotEmpty()) (if (stops.all { it.short }) 34.dp else 70.dp) else ScreenPadding
    val scrollingTop: @Composable () -> Unit = {
        Box(Modifier.fullBleed(ScreenPadding, endPad).onSizeChanged { topHeight = it.height }) { top() }
    }

    // The page holds focus itself (nothing else may have it before a tap), so a keyboard's [ ] always reach it.
    val pageFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { pageFocus.requestFocus() } }
    Column(Modifier.fillMaxSize().focusRequester(pageFocus).focusable().onPreviewKeyEvent { e ->
        val by = when (e.key) {
            androidx.compose.ui.input.key.Key.LeftBracket, androidx.compose.ui.input.key.Key.MediaRewind -> -1
            androidx.compose.ui.input.key.Key.RightBracket, androidx.compose.ui.input.key.Key.MediaFastForward -> 1
            else -> 0
        }
        if (by != 0 && e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) cycleView(by)
        by != 0
    }) {
        if (pinned) top()
        Box(Modifier.fillMaxSize()) {
            val padding = PaddingValues(start = ScreenPadding, end = endPad, top = 4.dp, bottom = bottomInset(24.dp))
            // Loading, empty and failed pages: the top above them either way.
            val withTop: @Composable (@Composable () -> Unit) -> Unit = { content ->
                if (pinned) content() else Column(Modifier.fillMaxSize()) { top(); Box(Modifier.weight(1f)) { content() } }
            }
            when {
                state.error != null && state.items.isEmpty() -> withTop { ErrorMessage(state.error ?: "", vm::retry) }
                state.loading -> withTop { GridPlaceholder(minWidth = if (artwork) 240.dp else if (square) 140.dp else 110.dp, aspect = if (artwork) 16f / 9f else if (square) 1f else 2f / 3f) }
                state.items.isEmpty() -> withTop { EmptyResults(options) { update { it.clearFilters() } } }
                // Vortex, Volumes, Collage: drawn by :show-views, filling the page under the bar.
                options.view.shared -> withTop { SharedView(actions, options.view, state.copy(items = safeItems), vm::loadMore, ::tap, Modifier.fillMaxSize().padding(end = if (stops.isNotEmpty()) endPad else 0.dp), chosen) }
                options.view != BrowseView.LIST -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = if (artwork) 240.dp else if (square) 140.dp else 110.dp),
                    state = grid,
                    contentPadding = padding,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize().then(if (pinned) Modifier.fadeUnderBar { grid.canScrollBackward } else Modifier),
                ) {
                    if (!pinned) item(key = "top", span = { GridItemSpan(maxLineSpan) }, contentType = "top") { scrollingTop() }
                    items(safeItems, key = { it.id }) { item ->
                        Box(if (item.id == jumpedTo) Modifier.border(2.dp, accentColor(), MaterialTheme.shapes.medium) else Modifier) {
                            // Home's card: the same titles, marks and progress, and the same hold.
                            MediaCard(
                                item = item,
                                imageUrl = actions.server.cardImage(item, cardShape),
                                shape = cardShape,
                                title = if (artwork) item.displayTitle else item.name,
                                subtitle = when {
                                    square -> item.albumArtist
                                    artwork -> listOfNotNull(item.episodeLabel ?: prefs.yearOf(item), timeLeft(item)).joinToString(" · ").ifEmpty { null }
                                    else -> prefs.yearOf(item)
                                },
                                onClick = { tap(item) },
                                onLongClick = actions.cards?.takeIf { !selecting && it.shares(item) }?.let { c -> { c.hold(item) } },
                                onPlay = if (selecting) null else actions.cardPlay(item),
                            )
                            if (selecting) SelectMark(item.id in selected, Modifier.align(Alignment.TopEnd).padding(6.dp))
                        }
                    }
                    if (state.error != null) item(span = { GridItemSpan(maxLineSpan) }) { LoadMoreFailed(state.error.orEmpty(), vm::retry) }
                }
                else -> LazyColumn(state = list, contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxSize().then(if (pinned) Modifier.fadeUnderBar { list.canScrollBackward } else Modifier)) {
                    if (!pinned) item(key = "top", contentType = "top") { scrollingTop() }
                    items(safeItems, key = { it.id }) { item ->
                        Box {
                            ListRow(actions, item, onClick = { tap(item) })
                            if (selecting) SelectMark(item.id in selected, Modifier.align(Alignment.TopEnd))
                        }
                    }
                    if (state.error != null) item { LoadMoreFailed(state.error.orEmpty(), vm::retry) }
                }
            }
            if (stops.isNotEmpty() && state.items.isNotEmpty()) {
                // Scrolling grid: the strip starts where the posters do, below the tabs and the bar. Every view has it.
                val below = if (pinned || options.view.shared) 0.dp else with(density) { topHeight.toDp() }
                JumpStrip(stops, Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(top = below + 8.dp, bottom = 8.dp), ::jump)
            }
        }
    }
    if (editing) BulkEditSheet(actions, state.items.filter { it.id in selected }, genres) { changed ->
        editing = false
        if (changed) { selecting = false; selected = emptySet(); vm.reload() }
    }
    if (filtering) FilterSheet(
        options, genres, libraryFilters, codecs = dev.nitrate.core.pages.Codecs.offeredFor(library.collection), onChange = update, onDismiss = { filtering = false },
        tagCounts = { actions.server.tagCounts(library.id, Browse.typesFor(library.collection)) },
        total = state.total,
    )
}

@Composable
private fun BrowseBar(options: BrowseOptions, total: Int, onChange: ((BrowseOptions) -> BrowseOptions) -> Unit, onFilters: () -> Unit, onView: (BrowseView) -> Unit = {}) {
    var viewMenu by remember { mutableStateOf(false) }
    // Two small glass pills: Sort & filter (accent-tinted while a filter is on, never a count; the
    // count and the sort are inside it, as on the TV) and the view, named.
    Row(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        BarPill(stringResource(Res.string.browse_sort_filter), onClick = onFilters, active = options.filterCount > 0, state = if (options.filterCount > 0) stringResource(Res.string.browse_filters_on) else null)
        // The view (Posters, Vortex…), as the TV's ⏪ ⏩ and a keyboard's [ ] change it.
        Box {
            val view = options.view.let { if (it.tvOnly) BrowseView.GRID else it }
            BarPill(view.label.text(), onClick = { viewMenu = true }, trailing = Icons.Default.KeyboardArrowDown, state = stringResource(Res.string.browse_view_state, view.label))
            DropdownMenu(viewMenu, onDismissRequest = { viewMenu = false }) {
                BrowseView.entries.filterNot { it.tvOnly }.forEach { v ->
                    DropdownMenuItem(text = { Text(v.label.text()) }, trailingIcon = { if (v == view) Icon(Icons.Default.Check, null) }, onClick = { onView(v); viewMenu = false })
                }
            }
        }
        // Composition's pattern and Collage's lines, beside the view while it's chosen, to switch at once.
        if (options.view == BrowseView.COMPOSITION) Box {
            var open by remember { mutableStateOf(false) }
            BarPill(options.composition.label.text(), onClick = { open = true }, trailing = Icons.Default.KeyboardArrowDown, state = stringResource(Res.string.browse_pattern_state, options.composition.label))
            DropdownMenu(open, onDismissRequest = { open = false }) {
                dev.nitrate.core.pages.Composition.entries.forEach { c ->
                    DropdownMenuItem(text = { Text(c.label.text()) }, trailingIcon = { if (c == options.composition) Icon(Icons.Default.Check, null) }, onClick = { onChange { it.copy(composition = c) }; open = false })
                }
            }
        }
        if (options.view == BrowseView.COLLAGE) Box {
            var open by remember { mutableStateOf(false) }
            BarPill(stringResource(Res.string.browse_collage_lines, options.collageLines.label.text()), onClick = { open = true }, trailing = Icons.Default.KeyboardArrowDown)
            DropdownMenu(open, onDismissRequest = { open = false }) {
                dev.nitrate.core.pages.CollageLines.entries.forEach { l ->
                    DropdownMenuItem(text = { Text(l.label.text()) }, trailingIcon = { if (l == options.collageLines) Icon(Icons.Default.Check, null) }, onClick = { onChange { it.copy(collageLines = l) }; open = false })
                }
            }
        }
    }
}

/** A small glass pill in the bar: its words, an optional arrow or icon, accent-tinted when [active]. */
@Composable
private fun BarPill(label: String, onClick: () -> Unit, active: Boolean = false, trailing: androidx.compose.ui.graphics.vector.ImageVector? = null, state: String? = null) {
    val accent = accentColor()
    val fg = if (active) accentTextColor() else onPage()
    Row(
        Modifier.clip(MaterialTheme.shapes.large)
            .background(if (active) accent.copy(alpha = 0.22f) else pageWash(0.10f))
            .border(1.dp, pageWash(0.10f), MaterialTheme.shapes.large)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .then(if (state != null) Modifier.semantics { stateDescription = state } else Modifier)
            .heightIn(min = 32.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (trailing != null) Icon(trailing, null, tint = fg, modifier = Modifier.size(16.dp))
    }
}

/**
 * Widens a full-span item in a padded grid or list back out to the page's edges, so a bar inside it
 * lines up with the same bar pinned above the grid.
 */
private fun Modifier.fullBleed(start: androidx.compose.ui.unit.Dp, end: androidx.compose.ui.unit.Dp): Modifier = layout { measurable, constraints ->
    val extra = (start + end).roundToPx()
    val wide = constraints.copy(minWidth = (constraints.minWidth + extra), maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth + extra else constraints.maxWidth)
    val placeable = measurable.measure(wide)
    val width = (placeable.width - extra).coerceAtLeast(0)
    layout(width, placeable.height) { placeable.place(-start.roundToPx(), 0) }
}

/** One row of the list view: poster, title, facts and overview, as the display settings allow. */
@Composable
private fun ListRow(actions: AppActions, item: MediaItem, onClick: () -> Unit = { actions.open(item) }) {
    // Spoiler-safe: an episode not seen yet is "Episode 5", blurred, without its description.
    @Suppress("NAME_SHADOWING") val item = spoilerSafe(item)
    val prefs = LocalDisplayPrefs.current
    Row(Modifier.fillMaxWidth().pressable(onClick), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.width(72.dp).aspectRatio(2f / 3f).clip(MaterialTheme.shapes.small).background(Color.White.copy(alpha = 0.08f))) {
            actions.server.imageUrl(item, ImageKind.PRIMARY, 240)?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().spoilerBlur(item)) }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            factsOf(item).takeIf { it.isNotEmpty() }?.let {
                Text(it.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            plotOf(item)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.copyOnLongPress(it, onClick))
            }
        }
        if (prefs.watchedMarks && item.user.played) Icon(Icons.Default.Check, stringResource(Res.string.browse_watched), tint = accentColor())
    }
}

/** A tick on a title picked for editing (an empty ring when not). */
@Composable
private fun SelectMark(on: Boolean, modifier: Modifier) {
    Box(
        modifier.size(26.dp).background(if (on) accentColor() else scrim(0.5f), androidx.compose.foundation.shape.CircleShape)
            .border(2.dp, Color.White, androidx.compose.foundation.shape.CircleShape),
        Alignment.Center,
    ) { if (on) Icon(Icons.Default.Check, stringResource(Res.string.browse_selected), tint = contentOn(accentColor()), modifier = Modifier.size(16.dp)) }
}

/**
 * # and A–Z down the edge: tap or drag to jump. Each letter has an equal slice of the strip and
 * sits in the middle of it, so the slice a touch falls in is always the letter drawn there.
 */
@Composable
fun AlphabetStrip(modifier: Modifier, onLetter: (String) -> Unit) =
    JumpStrip(Browse.LETTERS.map { dev.nitrate.core.pages.JumpStop(it, dev.nitrate.core.words.Words.plain(it), dev.nitrate.core.words.Words.plain(it)) }, modifier, onLetter)

/**
 * The jump bar down the right of every library view (phone, iPad, desktop): its stops follow the
 * sort (A–Z, decades, rating bands, how recently added); drag along it or tap a stop.
 */
@Composable
fun JumpStrip(stops: List<dev.nitrate.core.pages.JumpStop>, modifier: Modifier, onStop: (String) -> Unit) {
    var height by remember { mutableStateOf(1) }
    var last by remember { mutableStateOf<String?>(null) }
    fun at(y: Float) {
        val i = (y / height * stops.size).toInt().coerceIn(0, stops.lastIndex)
        val stop = stops[i].key
        if (stop != last) {
            last = stop
            onStop(stop)
        }
    }
    val narrow = stops.all { it.short }
    // A few short stops (ratings) get bigger type in the same width; a whole A–Z stays small to fit.
    val size = if (dev.nitrate.core.pages.JumpBar.roomy(stops)) 16.sp else 10.sp
    Column(
        modifier.width(if (narrow) 30.dp else 66.dp)
            .onSizeChanged { height = it.height.coerceAtLeast(1) }
            .pointerInput(Unit) { detectVerticalDragGestures(onDragEnd = { last = null }) { change, _ -> at(change.position.y) } }
            .pointerInput(Unit) { detectTapGestures { at(it.y); last = null } },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        stops.forEach {
            val spoken = it.spoken.text()
            Box(Modifier.weight(1f).fillMaxWidth().semantics { contentDescription = spoken }, contentAlignment = Alignment.Center) {
                Text(it.label.text(), fontSize = size, fontWeight = FontWeight.Bold, color = accentColor(), maxLines = 1)
            }
        }
    }
}

@Composable
private fun EmptyResults(options: BrowseOptions, onClear: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(if (options.filterCount > 0) stringResource(Res.string.browse_nothing_matches) else stringResource(Res.string.browse_no_titles), style = MaterialTheme.typography.titleMedium)
        if (options.filterCount > 0) TextButton(onClick = onClear) { Text(stringResource(Res.string.browse_clear_filters)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(
    options: BrowseOptions, genres: List<String>, available: dev.nitrate.core.model.LibraryFilters, codecs: Boolean,
    onChange: ((BrowseOptions) -> BrowseOptions) -> Unit, onDismiss: () -> Unit,
    /** How many titles carry each tag, for the tag sheet's most used first. */
    tagCounts: suspend () -> Map<String, Int> = { emptyMap() },
    /** How many titles the list holds as sorted and filtered now (-1 until known). */
    total: Int = -1,
) {
    var choosingTags by remember { mutableStateOf(false) }
    if (choosingTags) {
        TagSheet(available.tags, options.tags, tagCounts, onToggle = { t -> onChange { it.toggleTag(t) } }, onClear = { onChange { it.copy(tags = emptyList()) } }, onDismiss = { choosingTags = false })
        return
    }
    NitrateSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fadingScroll().padding(horizontal = ScreenPadding).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.browse_sort_filter), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    if (total >= 0) Text(pluralStringResource(Res.plurals.browse_titles_count, total, total), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (options.filterCount > 0) TextButton(onClick = { onChange { it.clearFilters() } }) { Text(stringResource(Res.string.browse_clear_filters)) }
            }
            // The sort first: what it's ordered by, and which way round.
            Group(stringResource(Res.string.browse_sort_by)) {
                BROWSE_SORTS.forEach { sort -> FilterChip(sort == options.sort, { onChange { it.withSort(sort) } }, label = { Text(sort.label.text()) }) }
            }
            Group(stringResource(Res.string.browse_order)) {
                val byName = options.sort == dev.nitrate.core.pages.QuerySort.NAME
                FilterChip(!options.descending, { onChange { it.copy(descending = false) } }, label = { Text(if (byName) stringResource(Res.string.browse_order_a_to_z) else stringResource(Res.string.browse_order_lowest_first)) })
                FilterChip(options.descending, { onChange { it.copy(descending = true) } }, label = { Text(if (byName) stringResource(Res.string.browse_order_z_to_a) else stringResource(Res.string.browse_order_highest_first)) })
            }
            Group(stringResource(Res.string.browse_watched)) {
                WatchFilter.entries.forEach { w -> FilterChip(options.watched == w, { onChange { it.copy(watched = w) } }, label = { Text(w.label.text()) }) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.browse_favourites_only), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(options.favoritesOnly, { on -> onChange { it.copy(favoritesOnly = on) } }, Modifier.labelled(stringResource(Res.string.browse_favourites_only)))
            }
            Group(stringResource(Res.string.browse_quality)) {
                ResolutionFilter.choices.forEach { r -> FilterChip(options.resolution == r, { onChange { it.copy(resolution = r) } }, label = { Text(r.label.text()) }) }
            }
            Group(stringResource(Res.string.browse_rating)) {
                ResolutionFilter.ratingSteps.forEach { r -> FilterChip(options.minRating == r, { onChange { it.copy(minRating = r) } }, label = { Text(r?.let { "★ ${it.toInt()}+" } ?: stringResource(Res.string.browse_any)) }) }
            }
            Group(stringResource(Res.string.browse_decade)) {
                FilterChip(options.decade == null, { onChange { it.copy(decade = null) } }, label = { Text(stringResource(Res.string.browse_any)) })
                Browse.decadesFor(available.years).forEach { d -> FilterChip(options.decade == d, { onChange { it.copy(decade = if (it.decade == d) null else d) } }, label = { Text(stringResource(Res.string.browse_decade_label, d)) }) }
            }
            if (available.officialRatings.isNotEmpty()) Group(stringResource(Res.string.browse_age_rating)) {
                available.officialRatings.forEach { r -> FilterChip(r in options.officialRatings, { onChange { it.toggleRating(r) } }, label = { Text(r) }) }
            }
            if (genres.isNotEmpty()) Group(stringResource(Res.string.browse_genres)) {
                genres.forEach { g ->
                    FilterChip(g in options.genres, { onChange { o -> o.copy(genres = if (g in o.genres) o.genres - g else o.genres + g) } }, label = { Text(g) })
                }
            }
            if (codecs) {
                // Read from each file's streams (shows by their episodes); the first use takes a moment.
                // Video choices combine per stream: codec, bit depth and range all on the same video.
                Group(stringResource(Res.string.browse_video_codec)) {
                    dev.nitrate.core.pages.Codecs.VIDEO.forEach { (id, label) -> FilterChip(id in options.videoCodecs, { onChange { it.toggleVideoCodec(id) } }, label = { Text(label) }) }
                }
                Group(stringResource(Res.string.browse_bit_depth)) {
                    dev.nitrate.core.pages.Codecs.BIT_DEPTHS.forEach { d -> FilterChip(d in options.bitDepths, { onChange { it.toggleBitDepth(d) } }, label = { Text(stringResource(Res.string.browse_bit_depth_label, d)) }) }
                }
                Group(stringResource(Res.string.browse_dynamic_range)) {
                    dev.nitrate.core.pages.Codecs.RANGES.forEach { (id, label) -> FilterChip(id in options.videoRanges, { onChange { it.toggleRange(id) } }, label = { Text(label) }) }
                }
                Group(stringResource(Res.string.browse_audio_codec)) {
                    dev.nitrate.core.pages.Codecs.AUDIO.forEach { (id, label) -> FilterChip(id in options.audioCodecs, { onChange { it.toggleAudioCodec(id) } }, label = { Text(label) }) }
                }
            }
            // Tags can run to hundreds: the chosen ones here, the rest in a sheet of their own.
            if (available.tags.isNotEmpty()) Group(stringResource(Res.string.browse_tags_any)) {
                options.tags.forEach { t -> FilterChip(true, { onChange { it.toggleTag(t) } }, label = { Text(t) }, trailingIcon = { Icon(Icons.Default.Close, stringResource(Res.string.browse_remove_tag, t), Modifier.size(16.dp)) }) }
                androidx.compose.material3.AssistChip(onClick = { choosingTags = true }, label = { Text(if (options.tags.isEmpty()) stringResource(Res.string.browse_choose_tags, available.tags.size) else stringResource(Res.string.browse_more_tags)) })
            }
        }
    }
}

/**
 * Filter by tags: type to find one (names starting with what's typed first), or page through them
 * most used first (counted over the library's titles), the chosen ones leading. Back or Done
 * returns to the filters.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TagSheet(all: List<String>, chosen: List<String>, counts: suspend () -> Map<String, Int>, onToggle: (String) -> Unit, onClear: () -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var page by remember { mutableStateOf(0) }
    val tagCounts by androidx.compose.runtime.produceState(emptyMap<String, Int>()) { value = runCatching { counts() }.getOrDefault(emptyMap()) }
    // Ranked once per opening (and when the counts arrive): choosing a tag doesn't reshuffle the page.
    val ranked = remember(all, tagCounts) { dev.nitrate.core.pages.TagChoices.rank(all, tagCounts, chosen) }
    val pages = dev.nitrate.core.pages.TagChoices.pages(ranked.size)
    val typed = query.isNotBlank()
    val shown = if (typed) dev.nitrate.core.pages.TagChoices.matches(all, query, tagCounts, limit = 24) else dev.nitrate.core.pages.TagChoices.page(ranked, page)
    NitrateSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fadingScroll().padding(horizontal = ScreenPadding).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (chosen.isEmpty()) stringResource(Res.string.browse_tags) else stringResource(Res.string.browse_tags_chosen, chosen.size), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (chosen.isNotEmpty()) TextButton(onClick = onClear) { Text(stringResource(Res.string.browse_clear_tags)) }
                TextButton(onClick = onDismiss) { Text(stringResource(Res.string.browse_done)) }
            }
            androidx.compose.material3.OutlinedTextField(
                query, { query = it; page = 0 }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(Res.string.browse_find_tag)) },
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                // Done on the keyboard picks the best match.
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { shown.firstOrNull()?.takeIf { typed && it !in chosen }?.let(onToggle) }),
            )
            Text(
                when {
                    typed && shown.isEmpty() -> stringResource(Res.string.browse_no_tag_matches, query.trim())
                    typed -> stringResource(Res.string.browse_tags_matching, query.trim())
                    tagCounts.isEmpty() -> stringResource(Res.string.browse_tags_all, all.size)
                    else -> stringResource(Res.string.browse_tags_page, page + 1, pages)
                },
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                shown.forEach { t ->
                    val n = tagCounts[t]
                    FilterChip(t in chosen, { onToggle(t) }, label = { Text(if (n != null) "$t · $n" else t) })
                }
            }
            if (!typed && pages > 1) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = page > 0, onClick = { page-- }) { Text(stringResource(Res.string.browse_previous)) }
                Text("${page + 1} / $pages", color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(enabled = page < pages - 1, onClick = { page++ }) { Text(stringResource(Res.string.browse_next)) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
    }
}


/** A music library's artists, a page at a time. */
@Composable
fun ArtistsGrid(actions: AppActions, library: MediaItem) {
    val vm = viewModel(key = "artists-${library.id}") { dev.nitrate.android.viewmodel.PagedViewModel { start, limit -> actions.server.albumArtists(library.id, start, limit) } }
    val state by vm.state.collectAsStateWithLifecycle()
    // The titles as every part of the page shows them: spoiler-safe (an unseen episode "Episode 5", blurred).
    val safeItems = spoilerSafe(state.items)
    val grid = rememberLazyGridState()
    LaunchedEffect(grid) { snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { if (it >= state.items.size - 20) vm.loadMore() } }
    when {
        state.error != null && state.items.isEmpty() -> ErrorMessage(state.error ?: "", vm::loadMore)
        state.total < 0 -> GridPlaceholder(minWidth = 120.dp, aspect = 1f)
        else -> LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 120.dp),
            state = grid,
            contentPadding = screenListPadding(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(state.items, key = { it.id }) { artist ->
                MediaCard(item = artist, imageUrl = actions.server.cardImage(artist, CardShape.SQUARE), shape = CardShape.SQUARE, title = artist.name, onClick = { actions.open(artist) })
            }
        }
    }
}

/** A later page failed: said under the list, with a retry (it doesn't retry by itself). */
@Composable
private fun LoadMoreFailed(error: String, onRetry: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(Res.string.browse_load_more_failed, error), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = onRetry) { Text(stringResource(Res.string.browse_try_again)) }
    }
}

/**
 * Fixed grid: what scrolls up under the pinned bar fades out over [FADE] rather than being cut off
 * at a hard edge; nothing fades until the list has moved ([scrolled]), so the first row sits whole.
 */
private fun Modifier.fadeUnderBar(scrolled: () -> Boolean) = graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        if (scrolled()) {
            val fade = (FADE.toPx() / size.height).coerceIn(0f, 1f)
            drawRect(Brush.verticalGradient(0f to Color.Transparent, fade to Color.Black), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
        }
    }

private val FADE = 28.dp

/** A view every app draws the same way (`:show-views`): the phone's type, accent, Back and display settings handed in. */
@Composable
internal fun SharedView(actions: AppActions, view: BrowseView, state: dev.nitrate.android.viewmodel.BrowseState, more: () -> Unit, open: (MediaItem) -> Unit, modifier: Modifier, chosen: androidx.compose.runtime.MutableIntState? = null) {
    val prefs = LocalDisplayPrefs.current
    // The facts line builder with this device's clock format, for the view to call outside composition.
    val say = rememberSay("dp_ends_at", "dp_critics")
    val factsLine = androidx.compose.runtime.rememberUpdatedState<(MediaItem) -> String> { item ->
        val now = dev.nitrate.android.nowMs()
        prefs.facts(item) { left -> dev.nitrate.mobile.platform.formatTime(now + left) }.map(say).filter { it.isNotEmpty() }.joinToString(" · ")
    }
    val type = MaterialTheme.typography
    val source = dev.nitrate.showviews.ShowSource(
        items = state.items, server = actions.server, titleOf = { it.name },
        overviewOf = @Composable { item: MediaItem -> plotOf(item) },
        onOpen = open, onPlay = { actions.play(it, false) }, onNeedMore = more,
        complete = state.complete, lines = state.options.collageLines, tv = false, chosen = chosen, composition = state.options.composition,
        // What's written about a title, as What's shown has it.
        factsOf = { item -> factsLine.value(item) }, yearOf = { prefs.yearOf(it) },
        genres = prefs.genres, cast = prefs.cast, similar = prefs.similar,
        // The full list's bar names the lines and the pattern.
        namedInBar = true,
    )
    val style = dev.nitrate.showviews.ShowStyle(
        display = type.headlineSmall, title = type.titleMedium, body = type.bodyMedium, label = type.labelMedium, accent = accentColor(),
    )
    val host = dev.nitrate.showviews.ShowHost(backHandler = @Composable { on: Boolean, back: () -> Unit -> dev.nitrate.mobile.platform.PlatformBackHandler(on, back) })
    dev.nitrate.showviews.SharedShowView(view, source, style, host, modifier)
}
