package dev.raven.mobile.ui

import androidx.compose.runtime.collectAsState
import dev.raven.android.words.string
import androidx.compose.material.icons.filled.DateRange
import dev.raven.android.words.saidText
import dev.raven.android.words.said
import dev.raven.android.words.text
import dev.raven.core.model.ItemKind
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Close
import dev.raven.mobile.ui.res.orders_stop_note
import dev.raven.mobile.ui.res.orders_stop
import dev.raven.mobile.ui.res.orders_title
import dev.raven.mobile.ui.res.catch_up_screen_name
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.collections_page_options
import dev.raven.mobile.ui.res.library_screens_items
import org.jetbrains.compose.resources.pluralStringResource
import dev.raven.mobile.ui.res.cancel
import dev.raven.mobile.ui.res.library_screens_back
import dev.raven.mobile.ui.res.library_screens_change_failed
import dev.raven.mobile.ui.res.library_screens_continue
import dev.raven.mobile.ui.res.library_screens_customize
import dev.raven.mobile.ui.res.library_screens_delete
import dev.raven.mobile.ui.res.library_screens_delete_failed
import dev.raven.mobile.ui.res.library_screens_delete_playlist
import dev.raven.mobile.ui.res.library_screens_delete_text
import dev.raven.mobile.ui.res.library_screens_delete_title
import dev.raven.mobile.ui.res.library_screens_done_editing
import dev.raven.mobile.ui.res.library_screens_edit_order
import dev.raven.mobile.ui.res.library_screens_edit_playlist
import dev.raven.mobile.ui.res.library_screens_list_options
import dev.raven.mobile.ui.res.browse_filters_on
import dev.raven.mobile.ui.res.home_screen_search
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.raven.mobile.ui.res.library_screens_from_start
import dev.raven.mobile.ui.res.library_screens_load_failed
import dev.raven.mobile.ui.res.library_screens_mark_unwatched_from
import dev.raven.mobile.ui.res.library_screens_mark_watched_up_to
import dev.raven.mobile.ui.res.library_screens_more
import dev.raven.mobile.ui.res.library_screens_more_for
import dev.raven.mobile.ui.res.library_screens_move_down
import dev.raven.mobile.ui.res.library_screens_move_up
import dev.raven.mobile.ui.res.library_screens_next_badge
import dev.raven.mobile.ui.res.library_screens_no_collections
import dev.raven.mobile.ui.res.library_screens_no_music_playlists
import dev.raven.mobile.ui.res.library_screens_open
import dev.raven.mobile.ui.res.library_screens_play_all
import dev.raven.mobile.ui.res.library_screens_play_from_here
import dev.raven.mobile.ui.res.library_screens_play_from_start
import dev.raven.mobile.ui.res.library_screens_remove
import dev.raven.mobile.ui.res.library_screens_remove_title
import dev.raven.mobile.ui.res.library_screens_rename
import dev.raven.mobile.ui.res.library_screens_rename_title
import dev.raven.mobile.ui.res.library_screens_reset
import dev.raven.mobile.ui.res.library_screens_reset_title
import dev.raven.mobile.ui.res.library_screens_reset_text
import dev.raven.mobile.ui.res.library_screens_reset_text_group
import dev.raven.mobile.ui.res.library_screens_reset_confirm
import dev.raven.mobile.ui.res.library_screens_watched_hide
import dev.raven.mobile.ui.res.library_screens_watched_line
import dev.raven.mobile.ui.res.library_screens_watched_show
import dev.raven.mobile.ui.res.library_screens_save
import dev.raven.mobile.ui.res.library_screens_shuffle
import dev.raven.mobile.ui.res.library_screens_carry_on_off
import dev.raven.mobile.ui.res.library_screens_carry_on_on
import dev.raven.mobile.ui.res.playlists_page_options
import dev.raven.mobile.ui.res.library_screens_watched
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.filled.Edit
import dev.raven.core.pages.PageKeys
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import dev.raven.android.viewmodel.LibraryGridViewModel
import dev.raven.android.viewmodel.RowsState
import dev.raven.android.viewmodel.RowsViewModel
import dev.raven.core.LibrarySort
import dev.raven.core.model.CollectionKind
import dev.raven.core.model.ImageKind
import dev.raven.core.model.MediaItem
import dev.raven.core.model.MediaKind
import dev.raven.core.model.formatRuntime
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackScaffold(
    title: String,
    onBack: () -> Unit,
    topActions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
    /** Holding Back; null: a page with changes to ask about first. */
    onHome: (() -> Unit)? = LocalGoHome.current,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { BackButton(stringResource(Res.string.library_screens_back), onBack = onBack, onHome = onHome) },
                actions = topActions,
            )
        },
    ) { padding ->
        // A page of one column of lines doesn't stretch across a tablet: centred, up to 1200 dp.
        ReadableWidth(1200.dp) { content(padding) }
    }
}

/** [content] at most [max] wide, centred: single-column pages on a tablet or wide window. */
@Composable
fun ReadableWidth(max: androidx.compose.ui.unit.Dp, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = max).fillMaxSize()) { content() }
    }
}

/**
 * A library: Home's look throughout (the near-black page, one slim bar and Home's cards). Its sections (core `PageSections`: the library's tabs as arranged, the same stored list as
 * the TV's, a music library's All as Albums and Artists) are reached from its name ("Films ⌄", a
 * sheet), or on a wide window from a column down the left; the section showing is named under it.
 * Recommended and the other row sections are rows; All and Unwatched the full list (its bar stays at
 * the top or scrolls away per its own [dev.raven.core.pages.BrowseOptions.gridLayout]); Collections and music Playlists grids.
 */
@Composable
fun LibraryScreen(actions: AppActions, libraryId: String, startSection: String? = null) {
    val library by produceState<Result<MediaItem>?>(null, libraryId) { value = runCatching { actions.server.getItem(libraryId) } }
    val lib = library?.getOrNull()
    // The page takes its colour from the library's own picture, as Home does from its first artwork.
    val tint by dev.raven.mobile.platform.rememberArtworkColor(lib?.let { actions.server.backdropUrl(it, 320) ?: actions.server.imageUrl(it) })
    val hasRecommended = lib?.collection == CollectionKind.MOVIES || lib?.collection == CollectionKind.TV_SHOWS
    val music = lib?.collection == CollectionKind.MUSIC
    val user = actions.server.userId
    val saved by remember(user, libraryId) {
        user?.let { actions.container.displaySettings.libraryTabs(it, libraryId) } ?: kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsStateWithLifecycle(emptyList())
    // Live TV, the playlists library and the collections are pages of their own, without sections.
    val sectioned = lib != null && lib.collection != CollectionKind.LIVE_TV && lib.collection != CollectionKind.PLAYLISTS && lib.collection != CollectionKind.BOX_SETS
    val sections = if (sectioned) dev.raven.core.pages.PageSections.forLibrary(saved, hasRecommended, music) else emptyList()
    var sectionId by rememberSaveable(libraryId) { mutableStateOf(startSection) }
    val section = dev.raven.core.pages.PageSections.showing(sections, sectionId)
    val tab = section?.tab
    val easy = LocalDisplayPrefs.current.easyMode
    var choosing by remember { mutableStateOf(false) }
    var editingSections by remember { mutableStateOf(false) }
    // Back on a section other than the first goes to the first, then leaves.
    dev.raven.mobile.platform.PlatformBackHandler(enabled = section != null && section.id != sections.firstOrNull()?.id) { sectionId = sections.firstOrNull()?.id }
    // The full list showing (All or Unwatched): the bar's sliders open its sort, filters and view; on a page of rows, Customize.
    val listKey = when {
        tab?.kind == dev.raven.core.pages.LibraryTabKind.UNWATCHED -> "browse/$libraryId/unwatched"
        tab?.kind == dev.raven.core.pages.LibraryTabKind.ALL && section?.artists != true -> "browse/$libraryId"
        else -> null
    }
    var customizing by remember { mutableStateOf(false) }
    val wide = wideDetails()
    val controls = remember(section?.id) { ListControls() }
    val rowsShown = tab != null && listKey == null && tab.kind in ROW_SECTIONS
    PlainBackdrop(tint) {
        Column(Modifier.fillMaxSize()) {
            // The name is the way to the sections (on a wide window they're down the left instead).
            val choose: (() -> Unit)? = if (sections.size > 1 && !wide) ({ choosing = true }) else null
            // A scrolling list's bar goes as its posters move, leaving the status bar's room.
            if (!controls.barShown) Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            AnimatedVisibility(controls.barShown, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { Row(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(start = 4.dp, end = 4.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackButton(stringResource(Res.string.library_screens_back), onBack = { actions.nav.popBackStack() }, tint = onPage())
                Box(Modifier.weight(1f).padding(start = 4.dp)) { SectionTitle(if (lib?.collection == CollectionKind.BOX_SETS) collectionsTitle(lib, startSection) else lib?.name ?: "", section?.label?.text()?.takeIf { sections.size > 1 }, choose, quiet = tab?.kind == dev.raven.core.pages.LibraryTabKind.ALL) }
                // Search is a page of the main screen's, reached from here as from Home.
                IconButton(onClick = { RemoteTabs.ask.value = RemoteTabs.Ask(search = true); actions.nav.popBackStack(MainRoute, inclusive = false) }) {
                    Icon(Icons.Default.Search, stringResource(Res.string.home_screen_search), tint = onPage())
                }
                if (listKey != null) {
                    val filtered = stringResource(Res.string.browse_filters_on)
                    IconButton(onClick = { controls.filtering = true }, modifier = if (controls.filtered) Modifier.semantics { stateDescription = filtered } else Modifier) {
                        Icon(RavenIcons.Tune, stringResource(Res.string.library_screens_list_options), tint = if (controls.filtered) accentTextColor() else onPage())
                    }
                } else if (lib?.collection == CollectionKind.BOX_SETS) IconButton(onClick = { customizing = true }) { Icon(RavenIcons.Tune, stringResource(Res.string.collections_page_options), tint = onPage()) }
                else if (lib?.collection == CollectionKind.PLAYLISTS) IconButton(onClick = { customizing = true }) { Icon(RavenIcons.Tune, stringResource(Res.string.playlists_page_options), tint = onPage()) }
                else if (rowsShown) IconButton(onClick = { customizing = true }) { Icon(RavenIcons.Tune, stringResource(Res.string.library_screens_customize), tint = onPage()) }
            } }
            if (choosing && section != null) SectionSheet(
                lib?.name ?: "", sections, section.id, onChoose = { sectionId = it }, onEdit = if (easy) null else ({ editingSections = true }), onDismiss = { choosing = false },
            )
            if (editingSections && lib != null) EditSectionsSheet(actions, lib, saved, hasRecommended, music) { editingSections = false }
            when {
                library == null -> Loading()
                lib == null -> ErrorMessage(library?.exceptionOrNull()?.saidText() ?: stringResource(Res.string.library_screens_load_failed))
                lib.collection == CollectionKind.LIVE_TV -> Box(Modifier.fillMaxSize()) { LiveTvScreen(actions) }
                lib.collection == CollectionKind.PLAYLISTS -> PlaylistsPage(actions, lib, options = customizing, onOptions = { customizing = it })
                lib.collection == CollectionKind.BOX_SETS -> CollectionsPage(actions, lib, startSection, options = customizing, onOptions = { customizing = it })
                section == null || tab == null -> Loading()
                else -> Row(Modifier.fillMaxSize()) {
                    if (wide && sections.size > 1) SectionColumn(sections, section.id, onChoose = { sectionId = it }, onEdit = if (easy) null else ({ editingSections = true }))
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        androidx.compose.runtime.key(section.id) {
                            PageFacts(PageKeys.library(lib.id)) { SectionPage(actions, lib, tab, section.artists, listKey, controls, customizing) { customizing = it } }
                        }
                    }
                }
            }
        }
    }
}

/** Sections that are pages of rows, each arranged by its Customize. */
private val ROW_SECTIONS = setOf(
    dev.raven.core.pages.LibraryTabKind.RECOMMENDED, dev.raven.core.pages.LibraryTabKind.GENRES, dev.raven.core.pages.LibraryTabKind.STUDIOS,
    dev.raven.core.pages.LibraryTabKind.DECADES, dev.raven.core.pages.LibraryTabKind.OWN,
)

/** What a library's [tab] shows: rows, the full list, a grid or the artists. */
@Composable
private fun SectionPage(actions: AppActions, lib: MediaItem, tab: dev.raven.core.pages.LibraryTab, artists: Boolean, listKey: String?, controls: ListControls, customizing: Boolean, onCustomizing: (Boolean) -> Unit) {
    val onCustomized = { onCustomizing(false) }
    val server = actions.server
    val types = dev.raven.core.pages.LibraryTabs.typesFor(lib.collection)
    val list = listKey?.let { key ->
        val unwatched = tab.kind == dev.raven.core.pages.LibraryTabKind.UNWATCHED
        browseViewModel(actions, lib, key, if (unwatched) dev.raven.core.pages.BrowseOptions(watched = dev.raven.core.pages.WatchFilter.UNWATCHED, sort = dev.raven.core.pages.QuerySort.DATE_ADDED, descending = true) else dev.raven.core.pages.BrowseOptions())
    }
    if (customizing && list != null) CustomizeSheet(null, null, onDismiss = onCustomized, list = ListPanel(lib.name, lib.id, list))
    when (tab.kind) {
        dev.raven.core.pages.LibraryTabKind.RECOMMENDED -> LibraryRows(actions, lib, customizing, onCustomized)
        dev.raven.core.pages.LibraryTabKind.ALL -> if (artists) ArtistsGrid(actions, lib) else BrowseLibrary(actions, lib, vm = list!!, controls = controls, onView = { onCustomizing(true) })
        dev.raven.core.pages.LibraryTabKind.UNWATCHED -> BrowseLibrary(actions, lib, vm = list!!, controls = controls, onView = { onCustomizing(true) })
        dev.raven.core.pages.LibraryTabKind.GENRES, dev.raven.core.pages.LibraryTabKind.STUDIOS, dev.raven.core.pages.LibraryTabKind.DECADES -> SectionRows(
            actions, "section-rows-${lib.id}-${tab.id}", dev.raven.core.pages.LibraryTabs.pageKey(lib.id, tab), "${lib.name} · ${tab.label.text()}", lib.id,
            loadBuiltIn = { emptyList() }, customizing = customizing, onCustomized = onCustomized,
            // Hidden genre/studio/decade rows are never asked for.
            loadProgress = { skip ->
                kotlinx.coroutines.flow.flow {
                    emit(dev.raven.core.rows.RowsProgress(dev.raven.core.pages.LibraryTabs.rows(
                        lib.id, tab.kind, types,
                        genres = { server.genres(lib.id) },
                        studios = { server.studios(lib.id) },
                        years = { server.libraryFilters(lib.id, types).years },
                        load = server::queryItems,
                        skip = skip,
                        more = server::moreOfQuery,
                    ), complete = true))
                }
            },
        )
        dev.raven.core.pages.LibraryTabKind.OWN -> SectionRows(
            actions, "section-rows-${lib.id}-${tab.id}", dev.raven.core.pages.LibraryTabs.pageKey(lib.id, tab), "${lib.name} · ${tab.label.text()}", lib.id,
            loadBuiltIn = { emptyList() }, loadProgress = null, customizing = customizing, onCustomized = onCustomized,
        )
        dev.raven.core.pages.LibraryTabKind.COLLECTIONS -> ItemsGrid(actions, "collections-${lib.id}", empty = stringResource(Res.string.library_screens_no_collections)) { server.collections() }
        dev.raven.core.pages.LibraryTabKind.PLAYLISTS -> ItemsGrid(actions, "music-playlists-${lib.id}", square = true, empty = stringResource(Res.string.library_screens_no_music_playlists)) {
            server.playlists().filter { it.mediaKind == MediaKind.AUDIO }
        }
    }
}

/** Home's kind of top: no bar of its own, a back arrow and the page's name in bold, over the tinted background. */
@Composable
fun PageTopBar(title: String, onBack: () -> Unit, actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BackButton(stringResource(Res.string.library_screens_back), onBack = onBack, tint = onPage())
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = onPage(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 4.dp))
        actions()
    }
}

@Composable
private fun LibraryRows(actions: AppActions, library: MediaItem, customizing: Boolean, onCustomized: () -> Unit) {
    val c = actions.container
    val vm = viewModel(key = "rows-${library.id}") { RowsViewModel(PageKeys.library(library.id), { c.server.libraryRows(library) }, c.displaySettings, c.server, c.serverChanges, cache = c.dataCache, loadProgressSkipping = { c.server.libraryRowsProgress(library, it) }) }
    val state by vm.state.collectAsStateWithLifecycle()
    val overrides by vm.overrides.collectAsStateWithLifecycle()
    if (customizing) CustomizeSheet(null, PagePanel(library.name, vm, library.id), onDismiss = onCustomized)
    when (val s = state) {
        RowsState.Loading -> RowsPlaceholder()
        is RowsState.Error -> ErrorMessage(s.message, vm::refresh)
        is RowsState.Loaded -> {
            val list = androidx.compose.foundation.lazy.rememberLazyListState()
            PrefetchRows(list, s.rows, overrides, actions.server)
            FollowCustomizedRow(list, s.rows)
            LazyColumn(state = list, contentPadding = PaddingValues(top = 16.dp, bottom = bottomInset(16.dp)), verticalArrangement = Arrangement.spacedBy(26.dp)) {
            items(s.rows, key = { it.key }) { row -> Box(Modifier.animateItem()) { androidx.compose.runtime.CompositionLocalProvider(LocalPagePanel provides remember(vm) { PagePanel(library.name, vm, library.id) }) { CinematicRow(row, overrides[row.key] ?: row.defaultDisplay, actions, onDisplay = { vm.save(row, it) }) } } }
            }
        }
    }
}

@Composable
private fun LibraryGrid(actions: AppActions, library: MediaItem) {
    val vm = viewModel(key = "grid-${library.id}") { LibraryGridViewModel(actions.server, library, LibrarySort.NAME) }
    val state by vm.state.collectAsStateWithLifecycle()
    val grid = rememberLazyGridState()
    LaunchedEffect(grid) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last -> if (last >= state.items.size - 20) vm.loadMore() }
    }
    val shape = CardShape.POSTER
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = POSTER_MIN),
        state = grid,
        contentPadding = screenListPadding(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(LibrarySort.entries) { sort -> FilterChip(selected = state.sort == sort, onClick = { vm.setSort(sort) }, label = { Text(sort.label.text()) }) }
            }
        }
        items(state.items, key = { it.id }) { item ->
            MediaCard(
                item = item,
                imageUrl = actions.server.cardImage(item, shape),
                shape = shape,
                title = item.name,
                subtitle = item.productionYear?.toString(),
                onClick = { actions.open(item) },
                onPlay = actions.cardPlay(item),
            )
        }
    }
}

@Composable
fun PlaylistScreen(actions: AppActions, playlistId: String, group: String? = null, at: String? = null, from: String? = null) {
    // Group (entered from a watch group, or picked in the page's pill) or Individual: its parts' marks and plays follow it.
    var viewing by androidx.compose.runtime.saveable.rememberSaveable(playlistId) { mutableStateOf(group ?: playlistId.takeIf(dev.raven.core.playlists.PlaylistRuns::isListed)) }
    val records by actions.container.playlists.recordsNow.collectAsStateWithLifecycle()
    // On one of the user's watchlists: its place there.
    val onList = actions.container.playlists.shownApart(records, viewing)
    val inGroup = viewing?.takeUnless(dev.raven.core.playlists.PlaylistRuns::isApart)
    val here = remember(actions, inGroup) { actions.fromGroup(inGroup) }
    val switch = { to: String? ->
        // A group watches its own copy of a playlist everyone has their own of: the page gives way to that one's.
        val own = dev.raven.core.playlists.PlaylistRuns.playlist(playlistId)
        val page = dev.raven.core.partners.Viewing.playlistFor(own, to?.takeUnless(dev.raven.core.playlists.PlaylistRuns::isApart), actions.container.partners.value)
        if (page == own) viewing = to
        else actions.nav.navigate(PlaylistRoute(page, group = to, collection = from)) { popUpTo<PlaylistRoute> { inclusive = true } }
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalViewing provides Viewing(inGroup, switch, onList)) {
        PlaylistPage(here, playlistId, at, from)
    }
}

@Composable
private fun PlaylistPage(actions: AppActions, openedAs: String, at: String? = null, /** The collection it was opened from (Watch orders): its artwork stays behind the page. */ from: String? = null) {
    val server = actions.server
    val playlistId = dev.raven.core.playlists.PlaylistRuns.playlist(openedAs)
    // At the user's own pace, or on its broadcast schedule, each with a record of its own: a card says which,
    // else the one watched last; the page's switch changes it.
    val records by actions.container.playlists.recordsNow.collectAsStateWithLifecycle()
    var chosenRun by androidx.compose.runtime.saveable.rememberSaveable(openedAs) { mutableStateOf(openedAs.takeIf { !dev.raven.core.playlists.PlaylistRuns.isListed(it) && (at != null || dev.raven.core.playlists.PlaylistRuns.isBroadcast(it)) }) }
    val onList = LocalViewing.current?.rewatch?.playlistId
    val sitting = remember(records, chosenRun, playlistId, onList) {
        onList ?: (chosenRun ?: actions.container.playlists.currentRun(playlistId)).takeIf { it == playlistId || actions.container.playlists.followedFrom(it) != null } ?: playlistId
    }
    val scope = rememberCoroutineScope()
    // Entered from a watch group (its card, or Watch groups): each part has the group's own mark too.
    val marker = rememberGroupMarker(actions)
    GroupMarkQuestion(marker)
    var refresh by remember { mutableIntStateOf(0) }
    // Kept while the page is in the back stack: coming back shows it at once, then refreshes quietly.
    var playlist by retained<MediaItem?>("playlist/$playlistId") { null }
    var items by retained<List<MediaItem>?>("playlist-items/$playlistId") { null }
    // A video playlist's whole run (shows put in whole as their episodes), for where the user is.
    var entries by retained<List<MediaItem>?>("playlist-entries/$sitting") { null }
    // The run was asked for: the list waits for it, as it says what's watched and so what folds away.
    var read by remember(playlistId, sitting) { mutableStateOf(false) }
    var franchise by retained<MediaItem?>("playlist-from/$from") { null }
    LaunchedEffect(playlistId, sitting, refresh) {
        // Before the page is drawn, so the artwork never changes under it.
        if (from != null && franchise == null) franchise = runCatching { server.getItem(from) }.getOrNull()
        runCatching { server.getItem(playlistId) }.getOrNull()?.let { playlist = it }
        items = runCatching { server.playlistItems(playlistId) }.getOrElse { items ?: emptyList() }
        if (items.orEmpty().any { it.mediaKind != MediaKind.AUDIO }) {
            val playing = actions.container.playlists
            if (entries == null) entries = playing.cached(sitting)
            entries = runCatching { playing.entries(sitting, fresherThanMs = if (refresh > 0) 0 else dev.raven.android.playlists.PlaylistPlaying.KEEP_MS) }.getOrNull() ?: entries
        }
        read = true
    }
    // Recommended and the breaks the Watch Order Playlists plugin puts in (core `PlaylistGuide`); one counting down stands in Continue's place.
    // Watched in a group: its marks say what's watched and what's next; else the playlist's own record.
    val group = groupWatching(actions, playlistId)
    val reader = dev.raven.android.playlists.followPauses(actions.container.playlists, fresh = true, group = group)
    val marked = entries?.let { if (group != null) dev.raven.core.partners.GroupMarks.playlistAsGroupSees(group, it) else it }
    // On its broadcast schedule (the user's, or the group's): in the order titles come round, its dates saying what's next.
    val pace = reader.pace(sitting, marked, group)
    val run = pace?.entries ?: marked
    val pauses = reader.of(sitting, run, group)
    val recommended = reader.recommended(playlistId)
    val missing = reader.missing(playlistId)
    val companion by actions.container.companion.collectAsStateWithLifecycle()
    val schedules = companion?.features?.contains(dev.raven.core.playlists.BroadcastSchedule.FEATURE) == true
    // Changing it is its maker's; one the Watch Order Playlists plugin keeps, an admin's.
    val mayEdit by androidx.compose.runtime.produceState(false, playlistId) { value = actions.container.mayEditPlaylist(playlistId) }
    var comingShown by remember { mutableStateOf(false) }
    var scheduling by remember { mutableStateOf(false) }
    val suits by androidx.compose.runtime.produceState(false, playlistId, schedules) { value = schedules && actions.container.playlists.suited(listOf(playlistId)).isNotEmpty() }
    // Whose watching the page shows, in one pill: Individual (while its broadcast schedule is followed, at one's own
    // pace or on that) or one of the user's groups. Beside it, that way's schedule: the user's own only where the playlist has one to follow.
    val viewingPill: @Composable (MediaItem) -> Unit = { pl ->
        ViewingPill(
            actions, pl, onSchedule = if (reader.followedFrom(playlistId) != null) dev.raven.core.playlists.PlaylistRuns.isBroadcast(sitting) else null,
            onScheduled = { chosenRun = if (it) dev.raven.core.playlists.PlaylistRuns.broadcast(playlistId) else playlistId },
            onSetSchedule = if (schedules && marked.orEmpty().any { it.mediaKind != MediaKind.AUDIO } && (suits || reader.followedFrom(playlistId) != null)) ({ scheduling = true }) else null,
        )
    }
    // Nothing due: when the next one is, in Continue's place, opening the coming weeks.
    val waits = pace != null && !pace.isDue
    val paceLine = pace?.line?.text()
    var breakShown by remember { mutableStateOf<dev.raven.core.playlists.PlaylistBreak?>(null) }
    var menuFor by remember { mutableStateOf<MediaItem?>(null) }
    var listing by remember { mutableStateOf<dev.raven.core.playlists.WatchlistAction?>(null) }
    val viewed = LocalViewing.current
    val listShown = playlist?.let { dev.raven.core.playlists.Watchlists.shownOn(it, viewed?.rewatch?.playlistId, viewed?.groupId != null) }
    listing?.let { a -> listShown?.let { WatchlistActionSheet(actions, it, a) { listing = null } } }
    var editing by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // Made by following a watch order: stopped here, and the others found.
    val kept = reader.kept(playlistId) && !LocalDisplayPrefs.current.easyMode
    val orders = dev.raven.android.playlists.rememberWatchOrders(server, actions.container.playlists, on = kept)
    val order = orders.orders?.firstOrNull { it.following && it.playlistId == dev.raven.core.playlists.PlaylistRuns.playlist(playlistId) }
    fun change(block: suspend () -> Unit) {
        scope.launch {
            runCatching { block() }.onFailure { error = it.said() ?: getString(Res.string.library_screens_change_failed) }
            refresh++
        }
    }
    // Customize this page → Look: the playlist drawn as titles are (core `LookPages`), Classic as before.
    val lookStyle = LocalDisplayPrefs.current.detailsStyle.takeIf { playlist != null && dev.raven.core.details.LookPages.draws(it, dev.raven.core.details.LookPage.PLAYLIST) }
    val lookArt = playlist?.let { pl -> dev.raven.core.details.LookPages.listArt(franchise?.takeIf { server.backdropUrl(it) != null } ?: pl, items.orEmpty(), null) { server.backdropUrl(it) != null } }
    PlaylistFrame(actions, lookStyle, lookArt, playlist?.name ?: "") { padding ->
        // On its broadcast schedule, the titles stand as they come round; put in order as the playlist itself is.
        val list = pace?.entries?.takeIf { !editing } ?: items
        if (list == null) {
            ListPlaceholder(Modifier.padding(padding))
            return@PlaylistFrame
        }
        // A video playlist plays as itself: from where it was left, carrying on in its order
        // (Up Next, Continue Watching, Home) and resuming rather than starting over.
        val video = list.any { it.mediaKind != MediaKind.AUDIO }
        fun playFrom(item: MediaItem) {
            scope.launch {
                // Watched in a group, the play is the group's (said as it starts, `playStartMs`).
                if (group == null) actions.container.playlists.startedFrom(sitting, item.id)
                // A sitting of the playlist: at its own resume point, counted in its own record.
                actions.play(item.copy(playlistId = sitting), false)
            }
        }
        // Where the user is: how much is watched and what's next (carrying on from the entry played most recently, in any app).
        val all = run ?: if (group != null) dev.raven.core.partners.GroupMarks.playlistAsGroupSees(group, list) else list
        // Only once something is watched: before, there is no progress to show.
        val status = if (video) dev.raven.core.playlists.PlaylistPlaces.progress(all).takeIf { it.watched > 0 } else null
        val placeAt = if (video) dev.raven.core.playlists.PlaylistPlaces.lastPlayed(all) else null
        val videoNext = if (video) dev.raven.core.playlists.PlaylistPlaces.nextUp(all) else null
        // The playlist's own entry holding what's next (a whole show or season stands for its episodes).
        val nextEntry = videoNext?.let { n -> list.indexOfFirst { it.id == n.id || it.id == n.seriesId || it.id == n.seasonId } }?.takeIf { it >= 0 }
        // Spoiler-safe entries: an episode not seen yet is "Episode 5", blurred.
        // Spoilers by everything the user has seen (their own marks too); then ticked by the playlist's own record.
        val safeList = spoilerSafe(list).let { safe -> if (video && entries != null) dev.raven.core.playlists.PlaylistPlaces.asListed(safe, all) else safe }
        // What's watched is one line, so what's next comes first (never while editing: moving needs every entry).
        val fold = if (video && entries != null && !editing) dev.raven.core.playlists.PlaylistPlaces.fold(safeList, nextEntry) else null
        val asked = at?.let { dev.raven.core.playlists.PlaylistPlaces.pageIndexOf(list, all, it) } ?: -1
        // Opened by its line, or as the page was opened at one of them.
        var unfolded by androidx.compose.runtime.saveable.rememberSaveable(sitting) { mutableStateOf<Boolean?>(null) }
        val open = unfolded ?: (fold != null && fold.watched.any { it.index == asked })
        val shownEntries = when {
            video && entries == null && !read -> emptyList()
            fold != null && !open -> fold.left
            else -> safeList.withIndex().toList()
        }
        val foldLine = fold != null && fold.watched.isNotEmpty()
        // Opened at a title (a "Continue your playlists" card): scrolled to its entry once the playlist's
        // run is known (an episode of a show put in whole is found through it), the one before it above.
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        val target = shownEntries.indexOfFirst { it.index == asked }
        var placed by androidx.compose.runtime.saveable.rememberSaveable(playlistId, at) { mutableStateOf(false) }
        LaunchedEffect(target) {
            // The list's first item is the header (then the watched line), so the entry's own place is one further on.
            // After a frame: the entries come together with where to go.
            if (!placed && target >= 0) { androidx.compose.runtime.withFrameNanos { }; listState.scrollToItem(target + if (foldLine) 1 else 0); placed = true }
        }
        // The watched line opened: to the last one watched, the earlier ones above it.
        var jump by remember { mutableStateOf<Int?>(null) }
        LaunchedEffect(jump) {
            val to = shownEntries.indexOfFirst { it.index == jump }.takeIf { it >= 0 } ?: return@LaunchedEffect
            androidx.compose.runtime.withFrameNanos { }
            listState.animateScrollToItem(to + 1)
            jump = null
        }

        // As on a details page: one big button for what you most likely want, round ones for the rest, More for editing.
        val prefs = LocalDisplayPrefs.current
        val inOrder = playlist != null && playlist!!.id in prefs.recapPlaylists
        // A video playlist carries on from where it was left; in story order, from its first unwatched.
        val next = if (video) videoNext else list.firstOrNull { !it.user.played }
        val notTheStart = if (video) placeAt != null || next?.id != all.firstOrNull()?.id else next != list.firstOrNull()
        val canContinue = !editing && playlist != null && next != null && (notTheStart || pace != null) && (video || inOrder)
        fun fromStart() { if (video) playFrom(list.first()) else actions.playItems(list) }
        // From the playlist, so what's ahead of the user in it is asked about first (a group goes by its own place).
        fun shuffled() = (if (video && group == null) actions.fromPlaylist(sitting) else actions).playItems(list, shuffle = true)
        fun carryOn(n: MediaItem) {
            if (video) playFrom(n) else actions.playQueue(list.dropWhile { it.id != n.id }.map { it.id })
        }
        // From the start, Shuffle, then More (Catch up, editing, resetting). One the Watch Order Playlists plugin
        // keeps is watched in its order: the first two are in More.
        val tucked = video && reader.kept(playlistId)
        val otherButtons: @Composable () -> Unit = {
            if (!waits && paceLine != null) RoundAction(Icons.Default.DateRange, paceLine, onClick = { comingShown = true })
            if (canContinue && pace == null && !tucked) RoundAction(Icons.Default.Refresh, stringResource(Res.string.library_screens_from_start), iconOnly = true, onClick = ::fromStart)
            if (list.isNotEmpty() && pace == null && !tucked) RoundAction(RavenIcons.Shuffle, stringResource(Res.string.library_screens_shuffle), iconOnly = true, onClick = { shuffled() })
            var more by remember { mutableStateOf(false) }
            RoundAction(Icons.Default.MoreVert, stringResource(Res.string.library_screens_more), iconOnly = true, onClick = { more = true })
            if (more) PlaylistMoreSheet(
                onOrders = if (kept) ({ actions.nav.navigate(WatchOrdersRoute()) }) else null,
                onStopFollowing = order?.let { o -> { orders.follow(o, false) { actions.nav.popBackStack() } } },
                name = playlist?.name.orEmpty(),
                onCatchUp = videoNext?.takeIf { actions.container.canCatchUp(all, it) }?.let { n -> { actions.container.openingCatchUp(n, sitting); actions.nav.navigate(CatchUpRoute) } },
                onFromStart = if (tucked && pace == null && canContinue) ::fromStart else null,
                onShuffle = if (tucked && pace == null && list.isNotEmpty()) ({ shuffled() }) else null,
                carryOn = inOrder,
                onCarryOn = if (video) null else { on -> playlist?.let { pl -> scope.launch { actions.container.setRecapPlaylist(pl.id, on) } } },
                listShown = listShown.takeIf { video },
                onWatchlist = { listing = it },
                onEdit = if (mayEdit) ({ editing = true }) else null,
                // Only once something in it was watched, by the record the page shows.
                onReset = if (video && run != null && dev.raven.core.playlists.PlaylistPlaces.started(run)) ({ resetting = true }) else null,
                onRename = { renaming = true },
                onDelete = { deleting = true },
                onDismiss = { more = false },
            )
        }
        val look = lookStyle
        LazyColumn(Modifier.padding(padding).fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = bottomInset(24.dp))) {
            item {
                val pl = playlist
                if (look != null && pl != null) {
                    // A page in a look: the playlist's poster or artwork, its name in the look's type, how much
                    // is watched, then Continue as the one bright button with the rest beside it.
                    val letterbox = look.top == dev.raven.core.details.DetailsTop.LETTERBOX
                    val title: @Composable () -> Unit = { LookTitle(pl, pl.name, look.title, null, null, null, centred = letterbox) }
                    LookFrame(
                        look, poster = dev.raven.core.details.LookPages.listPoster(pl, list, videoNext), art = lookArt ?: pl, server = server, wide = wideDetails(), title = title,
                        words = { inBand ->
                            if (!inBand) title()
                            val runtime = list.sumOf { it.runtimeMs ?: 0L }
                            Text(
                                listOfNotNull(pluralStringResource(Res.plurals.library_screens_items, list.size, list.size), runtime.takeIf { it > 0 }?.let { formatRuntime(it).text() }).joinToString("  ·  "),
                                style = LocalLookType.current?.fact ?: MaterialTheme.typography.titleSmall, color = LocalLookType.current?.quiet ?: androidx.compose.ui.graphics.Color.White.copy(alpha = 0.72f),
                            )
                            GuidePills(recommended, missing)
                            status?.takeIf { it.total > 0 }?.let { st ->
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.18f))) {
                                        Box(Modifier.fillMaxWidth(st.share).height(4.dp).background(dev.raven.showviews.look.LookColours.Progress))
                                    }
                                    Text(st.line.text(), style = MaterialTheme.typography.labelLarge, color = androidx.compose.ui.graphics.Color.White)
                                }
                            }
                            pl.overview?.takeIf { it.isNotBlank() }?.let { Text(it, style = LocalLookType.current?.story ?: MaterialTheme.typography.bodyMedium, color = androidx.compose.ui.graphics.Color.White, textAlign = LocalLookAlign.current, maxLines = 4, overflow = TextOverflow.Ellipsis) }
                            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        },
                        actions = {
                            viewingPill(pl)
                            when {
                                editing -> LookPlayButton(stringResource(Res.string.library_screens_done_editing), null, null) { editing = false }
                                waits -> LookPlayButton(paceLine!!, null, null, icon = Icons.Default.DateRange) { comingShown = true }
                                pauses.now != null -> LookPlayButton(pauses.nowLine!!.text(), null, null, icon = Icons.Default.DateRange) { breakShown = pauses.now?.pause }
                                canContinue -> LookPlayButton(
                                    stringResource(Res.string.library_screens_continue, dev.raven.core.recap.CatchUps.label(next!!).text()),
                                    dev.raven.core.details.LookPages.left(next, next.user.positionMs)?.text(), dev.raven.core.details.LookPages.progress(next),
                                ) { carryOn(next) }
                                list.isNotEmpty() -> LookPlayButton(if (video) stringResource(Res.string.library_screens_play_from_start) else stringResource(Res.string.library_screens_play_all), null, null, onClick = ::fromStart)
                            }
                            if (!editing) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, if (letterbox) Alignment.CenterHorizontally else Alignment.Start), verticalArrangement = Arrangement.spacedBy(8.dp)) { otherButtons() }
                            if (!editing && list.isNotEmpty() && list.all { it.kind == ItemKind.AUDIO }) MusicDownloadButton(actions, list, playlist = true)
                        },
                    )
                    androidx.compose.foundation.layout.Spacer(Modifier.height(12.dp))
                } else Column(Modifier.padding(ScreenPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Title theme: the cutout of what's NEXT standing over the playlist's buttons.
                    val themePrefs = LocalDisplayPrefs.current
                    val themed = videoNext?.takeIf { it.kind in dev.raven.core.themes.TitleThemes.WITH_ART && dev.raven.core.themes.TitleThemes.on(themePrefs, dev.raven.core.pages.PageKeys.PLAYLISTS) }
                    if (themed != null) androidx.compose.runtime.key(dev.raven.core.themes.themeOwnerId(themed)) {
                        val owner = dev.raven.core.themes.themeOwnerId(themed)
                        server.clearArtUrl(themed)?.let { cutout ->
                            val tint by dev.raven.mobile.platform.rememberArtworkColor(server.backdropUrl(themed, 320))
                            val treatment = dev.raven.showviews.look.rememberTitleTreatment(actions.container.titleThemes, owner, owner)
                            dev.raven.showviews.look.TitleCutout(cutout, tint, Modifier.fillMaxWidth().height(220.dp), treatment = treatment,
                                alignment = Alignment.BottomCenter, rim = 4.dp, still = dev.raven.core.themes.TitleThemes.still(themePrefs))
                        }
                    }
                    playlist?.let { viewingPill(it) }
                    GuidePills(recommended, missing)
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    status?.takeIf { it.total > 0 }?.let { s ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            androidx.compose.material3.LinearProgressIndicator(
                                progress = { s.share }, modifier = Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)),
                                drawStopIndicator = {},
                            )
                            Text(s.line.text(), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    when {
                        editing -> PillButton(stringResource(Res.string.library_screens_done_editing), Icons.Default.Check, primary = true, onClick = { editing = false }, modifier = Modifier.fillMaxWidth())
                        waits -> PillButton(paceLine!!, Icons.Default.DateRange, primary = true, modifier = Modifier.fillMaxWidth(), onClick = { comingShown = true })
                        pauses.now != null -> PillButton(pauses.nowLine!!.text(), Icons.Default.DateRange, primary = true, modifier = Modifier.fillMaxWidth(), onClick = { breakShown = pauses.now?.pause })
                        canContinue -> PillButton(stringResource(Res.string.library_screens_continue, dev.raven.core.recap.CatchUps.label(next!!).text()), Icons.Default.PlayArrow, primary = true, modifier = Modifier.fillMaxWidth(), onClick = { carryOn(next) })
                        list.isNotEmpty() -> PillButton(if (video) stringResource(Res.string.library_screens_play_from_start) else stringResource(Res.string.library_screens_play_all), Icons.Default.PlayArrow, primary = true, onClick = ::fromStart, modifier = Modifier.fillMaxWidth())
                    }
                    if (!editing) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { otherButtons() }
                    if (!editing && list.isNotEmpty() && list.all { it.kind == ItemKind.AUDIO }) MusicDownloadButton(actions, list, playlist = true)
                }
            }
            // What's watched as one line, opened and closed by a tap; the break just before what's next stays under it.
            if (fold != null && foldLine) item(key = "watched") {
                Row(
                    Modifier.fillMaxWidth().clickable { unfolded = !open; jump = if (open) null else fold.openAt(nextEntry) }.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(pluralStringResource(Res.plurals.library_screens_watched_line, fold.watched.size, fold.watched.size), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(if (open) Res.string.library_screens_watched_hide else Res.string.library_screens_watched_show), style = MaterialTheme.typography.labelLarge)
                    Icon(if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null)
                }
                if (!open) pauses.guide?.breaks?.forEach { b ->
                    if (fold.showsBreak(list.indexOfLast { it.id == b.afterId }, nextEntry, now = pauses.now?.pause?.id == b.id)) BreakLine(b, pauses.line(b).text(), isNow = pauses.now?.pause?.id == b.id) { breakShown = b }
                }
            }
            items(shownEntries, key = { (i, it) -> it.playlistEntryId ?: "$i-${it.id}" }) { (index, item) ->
                val audio = item.mediaKind == MediaKind.AUDIO
                val thumb = if (audio) server.imageUrl(item, ImageKind.PRIMARY, 120) else server.cardImage(item, CardShape.WIDE, 160)
                val entry = item.playlistEntryId
                ListItem(
                    // Clear, so the page's ground (a look's colour) shows through.
                    colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    // A tap plays from there; a long press offers the rest (a video playlist's entries).
                    modifier = Modifier.combinedClickable(
                        enabled = !editing,
                        onLongClick = if (!audio && video) ({ menuFor = item }) else null,
                    ) { if (!audio && video) playFrom(item) else actions.playQueue(list.drop(index).map { it.id }) }
                        // A mouse's right-click offers the same as the long press.
                        .then(if (!editing && !audio && video) Modifier.secondaryClick { menuFor = item } else Modifier),
                    leadingContent = {
                        Box(Modifier.height(48.dp).aspectRatio(if (audio) 1f else 16f / 9f).clip(MaterialTheme.shapes.small)) {
                            if (thumb != null) AsyncImage(thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().spoilerBlur(item))
                        }
                    },
                    headlineContent = { Text(item.displayTitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        // On its broadcast schedule, the day it comes round first.
                        val airs = pace?.schedule?.dayOf(item.id)?.let { dev.raven.core.words.Words("", listOf(dev.raven.core.words.DayDate(it, short = true))).text() }
                        Text(listOfNotNull(airs, item.episodeLabel ?: item.productionYear?.toString()).joinToString(" · "), maxLines = if (airs != null) 2 else 1, overflow = TextOverflow.Ellipsis)
                    },
                    trailingContent = {
                        if (editing && entry != null) {
                            Row {
                                IconButton(onClick = { change { server.movePlaylistItem(playlistId, entry, index - 1) } }, enabled = index > 0) { Icon(Icons.Default.KeyboardArrowUp, stringResource(Res.string.library_screens_move_up)) }
                                IconButton(onClick = { change { server.movePlaylistItem(playlistId, entry, index + 1) } }, enabled = index < list.lastIndex) { Icon(Icons.Default.KeyboardArrowDown, stringResource(Res.string.library_screens_move_down)) }
                                // Easy mode asks first.
                                var asking by remember { mutableStateOf(false) }
                                val easy = LocalDisplayPrefs.current.easyMode
                                IconButton(onClick = { if (easy) asking = true else change { server.removeFromPlaylist(playlistId, listOf(entry)) } }) { Icon(Icons.Default.Close, stringResource(Res.string.library_screens_remove)) }
                                if (asking) RavenDialog(
                                    onDismissRequest = { asking = false },
                                    title = { Text(stringResource(Res.string.library_screens_remove_title)) },
                                    text = { Text(item.displayTitle) },
                                    confirmButton = { androidx.compose.material3.TextButton(onClick = { asking = false; change { server.removeFromPlaylist(playlistId, listOf(entry)) } }) { Text(stringResource(Res.string.library_screens_remove)) } },
                                    dismissButton = { androidx.compose.material3.TextButton(onClick = { asking = false }) { Text(stringResource(Res.string.cancel)) } },
                                )
                            }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (index == nextEntry && pauses.now == null) Text(
                                    stringResource(Res.string.library_screens_next_badge), style = MaterialTheme.typography.labelSmall, color = androidx.compose.ui.graphics.Color.Black,
                                    modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(androidx.compose.ui.graphics.Color.White).padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                                // Group: the people mark; Individual: the check. Never both.
                                if (groupMarkFor(actions, item) != null) GroupMarkToggle(actions, item, marker)
                                else if (item.user.played && LocalDisplayPrefs.current.watchedMarks) Icon(Icons.Default.Check, stringResource(Res.string.library_screens_watched), tint = MaterialTheme.colorScheme.primary)
                                item.runtimeMs?.takeIf { LocalDisplayPrefs.current.runtime }?.let { Text(formatRuntime(it).text(), style = MaterialTheme.typography.labelMedium) }
                                // The visible way to what a long press offers (play from here, mark watched up to here…).
                                if (!audio && video) IconButton(onClick = { menuFor = item }) { Icon(Icons.Default.MoreVert, stringResource(Res.string.library_screens_more_for, item.spokenTitle)) }
                            }
                        }
                    },
                )
                // A break comes after this entry: how long, where the user is with it, and its page at a tap.
                pauses.guide?.breaks?.firstOrNull { b -> list.indexOfLast { it.id == b.afterId } == index }?.let { b ->
                    BreakLine(b, pauses.line(b).text(), isNow = pauses.now?.pause?.id == b.id) { breakShown = b }
                }
            }
        }
    }
    if (comingShown && pace != null) BroadcastSheet(
        pace, actions.container.playlists.today(),
        onWatchNow = { item ->
            scope.launch {
                if (group == null) actions.container.playlists.startedFrom(sitting, item.id)
                actions.play(item.copy(playlistId = sitting), false)
            }
        },
        onJoinNow = { item ->
            change {
                if (group != null) actions.container.markUpToForGroup(group.id, run.orEmpty(), item.id, true).getOrThrow()
                else actions.container.playlists.markUpTo(sitting, item.id, true)
            }
        },
        onChange = { scheduling = true },
        onDismiss = { comingShown = false },
    )
    // A group's is the group's to agree.
    if (scheduling && group != null) ScheduleChangeDialog(actions, group) { scheduling = false }
    playlist?.takeIf { scheduling && group == null }?.let { pl -> PlaylistScheduleSheet(actions.container, pl, onChanged = { following -> chosenRun = if (following) dev.raven.core.playlists.PlaylistRuns.broadcast(playlistId) else playlistId }) { scheduling = false } }
    // As it is now: changed meanwhile, or gone.
    breakShown?.let { b -> pauses.guide?.breaks?.firstOrNull { it.id == b.id } }?.let { b ->
        BreakSheet(
            b, pauses,
            onWatched = { watched ->
                if (group != null) change { actions.container.passGroupBreak(group.id, b.afterId, watched).getOrThrow() }
                else scope.launch { actions.container.playlists.markBreak(sitting, b.id, watched) }
            },
            onDismiss = { breakShown = null },
        )
    }
    menuFor?.let { item ->
        val playing = actions.container.playlists
        // In the group's record on its page, else the playlist's own.
        suspend fun markUpTo(watched: Boolean) {
            if (group != null) actions.container.markUpToForGroup(group.id, run ?: items.orEmpty(), item.id, watched).getOrThrow() else playing.markUpTo(sitting, item.id, watched)
        }
        ChoiceSheet(item.displayTitle, onDismiss = { menuFor = null }) { choice ->
            choice(stringResource(Res.string.library_screens_play_from_here), null) { scope.launch { if (group == null) playing.startedFrom(sitting, item.id); actions.play(item.copy(playlistId = sitting), false) } }
            choice(stringResource(Res.string.library_screens_open), null) { actions.open(item.copy(playlistId = sitting)) }
            choice(stringResource(Res.string.library_screens_mark_watched_up_to), null) { change { markUpTo(true) } }
            choice(stringResource(Res.string.library_screens_mark_unwatched_from), null) { change { markUpTo(false) } }
        }
    }
    if (renaming) {
        var name by remember { mutableStateOf(playlist?.name.orEmpty()) }
        RavenDialog(
            onDismissRequest = { renaming = false },
            title = { Text(stringResource(Res.string.library_screens_rename_title)) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { renaming = false; change { server.renamePlaylist(playlistId, name.trim()) } }) { Text(stringResource(Res.string.library_screens_save)) } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
    if (resetting) {
        val name = playlist?.name.orEmpty()
        RavenDialog(
            onDismissRequest = { resetting = false },
            title = { Text(stringResource(Res.string.library_screens_reset_title)) },
            text = {
                Text(
                    if (group != null) stringResource(Res.string.library_screens_reset_text_group, name, dev.raven.core.partners.GroupMarks.caption(group).text())
                    else stringResource(Res.string.library_screens_reset_text, name),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    resetting = false
                    change {
                        if (group != null) actions.container.resetForGroup(group, run.orEmpty(), pauses.guide?.breaks.orEmpty().map { it.afterId }).getOrThrow()
                        else actions.container.playlists.reset(sitting)
                    }
                }) { Text(stringResource(Res.string.library_screens_reset_confirm)) }
            },
            dismissButton = { TextButton(onClick = { resetting = false }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
    if (deleting) {
        RavenDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(Res.string.library_screens_delete_title, playlist?.name.toString())) },
            text = { Text(stringResource(Res.string.library_screens_delete_text)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    scope.launch {
                        runCatching { server.deleteList(playlistId) }
                            .onSuccess { actions.nav.popBackStack() }
                            .onFailure { error = it.said() ?: getString(Res.string.library_screens_delete_failed) }
                    }
                }) { Text(stringResource(Res.string.library_screens_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

/** A playlist's page around its list: in a look, its ground and artwork with Back over it; Classic, the bar with its name. */
@Composable
private fun PlaylistFrame(actions: AppActions, look: dev.raven.core.details.DetailsStyle?, art: MediaItem?, name: String, content: @Composable (PaddingValues) -> Unit) {
    if (look == null || art == null) { BackScaffold(name, onBack = { actions.nav.popBackStack() }) { padding -> content(padding) }; return }
    val tint by dev.raven.mobile.platform.rememberArtworkColor(actions.server.backdropUrl(art))
    dev.raven.showviews.look.DrenchFrom(tint)
    AlwaysDark {
        LookTint(tint) {
            LookBackdrop(look, art, actions.server, tint) {
                content(PaddingValues())
                LookBack(actions)
            }
        }
    }
}

/** A playlist's More: its schedule, Catch up, editing it (one step in: its titles, its name, deleting it) and resetting what was watched in it. */
@Composable
private fun PlaylistMoreSheet(
    name: String,
    /** At one's own pace, or on its broadcast schedule; null: music, or a server without them. */
    onCatchUp: (() -> Unit)?,
    /** One made to be watched in its order: these are here, not among the page's buttons; null: they are there, or don't apply. */
    onFromStart: (() -> Unit)?,
    onShuffle: (() -> Unit)?,
    /** Music: carries on from the first track not played yet; null: video, which always carries on. */
    carryOn: Boolean,
    onCarryOn: ((Boolean) -> Unit)?,
    /** On one of the user's watchlists; null: music. */
    listShown: dev.raven.core.playlists.ShownTitle?,
    onWatchlist: (dev.raven.core.playlists.WatchlistAction) -> Unit,
    /** Its titles, its name and deleting it; null: not the user's to change. */
    onEdit: (() -> Unit)?,
    /** From the beginning again; null: nothing watched in it. */
    onReset: (() -> Unit)?,
    /** The user's watch orders, and stopping this one; null: it isn't one (of theirs). */
    onOrders: (() -> Unit)?,
    onStopFollowing: (() -> Unit)?,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var changing by remember { mutableStateOf(false) }
    if (changing && onEdit != null) {
        ChoiceSheet(stringResource(Res.string.library_screens_edit_playlist), onDismiss) { choice ->
            choice(stringResource(Res.string.library_screens_edit_order), null, onEdit)
            choice(stringResource(Res.string.library_screens_rename), null, onRename)
            choice(stringResource(Res.string.library_screens_delete_playlist), null, onDelete)
        }
        return
    }
    // Each choice closes the sheet, but for editing, whose own choices take its place.
    ChoiceSheet(name, onDismiss, onChoose = {}) { choice ->
        fun closing(act: () -> Unit): () -> Unit = { onDismiss(); act() }
        if (onCatchUp != null) choice(stringResource(Res.string.catch_up_screen_name), null, closing(onCatchUp))
        if (onFromStart != null) choice(stringResource(Res.string.library_screens_play_from_start), null, closing(onFromStart))
        if (onShuffle != null) choice(stringResource(Res.string.library_screens_shuffle), null, closing(onShuffle))
        if (onCarryOn != null) choice(if (carryOn) stringResource(Res.string.library_screens_carry_on_on) else stringResource(Res.string.library_screens_carry_on_off), null, closing { onCarryOn(!carryOn) })
        listShown?.let { s -> s.actions.forEach { a -> choice(s.label(a).text(), null, closing { onWatchlist(a) }) } }
        if (onEdit != null) choice(stringResource(Res.string.library_screens_edit_playlist), null) { changing = true }
        if (onReset != null) choice(stringResource(Res.string.library_screens_reset), null, closing(onReset))
        if (onOrders != null) choice(stringResource(Res.string.orders_title), null, closing(onOrders))
        if (onStopFollowing != null) choice(stringResource(Res.string.orders_stop), stringResource(Res.string.orders_stop_note), closing(onStopFollowing))
    }
}
