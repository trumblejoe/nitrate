package dev.nitrate.tv.ui.library

import dev.nitrate.android.words.saidText
import dev.nitrate.android.words.text
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.rows.PageEditor
import dev.nitrate.core.pages.PageKeys
import dev.nitrate.tv.ui.components.tabKeys
import dev.nitrate.android.viewmodel.LibraryGridViewModel
import dev.nitrate.android.viewmodel.RowsState
import dev.nitrate.android.viewmodel.RowsViewModel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.core.MediaServer
import dev.nitrate.core.LibrarySort
import dev.nitrate.android.storage.DisplaySettingsStore
import dev.nitrate.tv.ui.components.MediaCard
import dev.nitrate.tv.ui.rows.RowsPage
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.CollectionKind
import dev.nitrate.core.model.ImageKind

private val PagePadding = 58.dp


@Composable
fun LibraryScreen(
    repository: MediaServer,
    displaySettings: DisplaySettingsStore,
    libraryId: String,
    onOpen: (MediaItem) -> Unit,
    onPlay: (MediaItem) -> Unit,
    changes: kotlinx.coroutines.flow.Flow<Unit> = kotlinx.coroutines.flow.emptyFlow(),
    /** Rows as last loaded, shown at once while fresh ones load. */
    dataCache: dev.nitrate.android.storage.DataCache? = null,
    /** Admins can bulk-edit titles from the All tab. */
    admin: Boolean = false,
    /** Recommended as one title at a time across the screen (as Home can be), else rows. */
    fullArt: Boolean = false,
    /** Room the menu takes over the page (full art only; elsewhere it has its own space). */
    insets: dev.nitrate.tv.ui.home.MenuInsets = dev.nitrate.tv.ui.home.MenuInsets(),
    /** The Playlists library: what's in each playlist, and carrying on in one from an entry. */
    playlists: dev.nitrate.android.playlists.PlaylistPlaying? = null,
    onPlayFrom: ((playlist: MediaItem, item: MediaItem) -> Unit)? = null,
) {
    val library by produceState<Result<MediaItem>?>(null, libraryId) {
        value = runCatching { repository.getItem(libraryId) }
    }
    val lib = library?.getOrNull()
    if (lib == null) {
        val failed = library?.exceptionOrNull()
        if (failed != null) Box(Modifier.fillMaxSize(), Alignment.Center) { Text(failed.saidText() ?: stringResource(R.string.library_screen_could_not_open)) }
        else dev.nitrate.tv.ui.components.RowsPlaceholder()
        return
    }

    if (lib.collection == CollectionKind.LIVE_TV) {
        dev.nitrate.tv.ui.livetv.LiveTvScreen(repository, header = {
            Text(lib.name, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = PagePadding, top = 24.dp, bottom = 8.dp))
        }, onPlay = onPlay)
        return
    }

    if (lib.collection == CollectionKind.PLAYLISTS) {
        PlaylistsLibrary(repository, displaySettings, lib, onOpen, onPlay, playlists, onPlayFrom)
        return
    }

    if (lib.collection == CollectionKind.BOX_SETS) {
        CollectionsLibrary(repository, displaySettings, lib, onOpen, onPlay, changes, dataCache)
        return
    }

    val (hasRecommended, music) = dev.nitrate.tv.ui.home.libraryKinds(lib)
    val stop = dev.nitrate.core.pages.MenuStops.library(lib.id)
    // The sections as arranged in Settings → Display → Pages (Recommended and All until then): the
    // library's tabs as before (same stored list and ids), a music library's All as Albums and Artists.
    // They're shown in the menu and changed on the page from its switcher (SectionSwitcher).
    val userId = repository.userId
    val saved by remember(userId, lib.id) {
        userId?.let { displaySettings.libraryTabs(it, lib.id) } ?: kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsStateWithLifecycle(emptyList())
    val sections = dev.nitrate.core.pages.PageSections.forLibrary(saved, hasRecommended, music)
    // Opened on a section chosen in the menu, else the first; kept with the page (Back from a details page).
    val start = dev.nitrate.tv.ui.home.LocalStartSection.current
    var sectionId by rememberSaveable { mutableStateOf(start.take(stop)) }
    LaunchedEffect(start.version) { start.take(stop)?.let { sectionId = it } }
    val section = dev.nitrate.core.pages.PageSections.showing(sections, sectionId) ?: return
    val tab = section.tab ?: return
    val artists = section.artists
    // The page's own focus: where it starts, and where it goes after a section change or a new view.
    val pageFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    var switched by remember { mutableStateOf<String?>(null) }
    var pageHasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(switched) {
        if (switched == null) return@LaunchedEffect
        // The new section is composed a frame or two later, and a grid's titles may take a few seconds
        // to arrive: focus goes into it as soon as there's something to take it, never left nowhere.
        // Asked again until the page really has it: a first card can take it and then be replaced as
        // the grid fills in, which left focus nowhere.
        repeat(100) {
            kotlinx.coroutines.delay(48)
            if (pageHasFocus) return@LaunchedEffect
            runCatching { pageFocus.enterPage() }
        }
    }
    // From the menu, the Channel keys or the switcher's list: focus goes into the new section. Stepped
    // with ◀▶ on the switcher ([keep]): focus stays on the switcher.
    fun select(id: String, keep: Boolean = false) { if (id != section.id) { sectionId = id; if (!keep) switched = id + "#" + System.nanoTime() } }
    dev.nitrate.tv.ui.home.ReportSections(sections, section.id, ::select, pageFocus)
    // Opening the library: focus starts on the page (its first row or title). Coming back to it (from
    // a details page) leaves focus to the page, which puts it on the title left; a page that can't say
    // where it was (a grid view) still gets focus rather than nothing.
    var opened by rememberSaveable(lib.id) { mutableStateOf(false) }
    LaunchedEffect(lib.id) {
        if (!opened) { opened = true; switched = "open" }
        else {
            kotlinx.coroutines.delay(1_500)
            if (!pageHasFocus) switched = "back"
        }
    }
    // Back on a section other than the first goes to the first (the library's own page); Back there leaves.
    val first = sections.first()
    androidx.activity.compose.BackHandler(enabled = section.id != first.id) { select(first.id) }

    // Where you are and the way to another section: the library's name and the section, small at the
    // top left, reached with ▲ from the page's top.
    val tabs: @Composable () -> Unit = {
        dev.nitrate.tv.ui.home.SectionSwitcher(
            lib.name.orEmpty(), sections, section, onStep = { select(it, keep = true) }, onSelect = { select(it) },
            // 24 dp from the top: inside the TV's overscan margin (Android TV's guidance is about 27 dp).
            Modifier.padding(start = PagePadding, end = PagePadding, top = 24.dp, bottom = 8.dp),
        )
    }
    val padded = Modifier.padding(start = insets.start, top = insets.top, end = insets.end, bottom = insets.bottom)
    val types = dev.nitrate.core.pages.LibraryTabs.typesFor(lib.collection)

    // Channel/Page keys step through the library's sections from anywhere on the page.
    androidx.compose.foundation.layout.Box(Modifier
        .tabKeys(sections.map { it.id }, section.id, ::select)
        .onFocusChanged { pageHasFocus = it.hasFocus }
        .focusRequester(pageFocus).focusGroup()) {
        key(section.id) {
        when (tab.kind) {
            dev.nitrate.core.pages.LibraryTabKind.RECOMMENDED -> TabRows(
                "library-rows-$libraryId", PageKeys.library(lib.id), { repository.libraryRows(lib) }, { skip -> repository.libraryRowsProgress(lib, skip) },
                lib, repository, displaySettings, changes, dataCache, fullArt, insets, tabs, onOpen, onPlay, section.label.text(), pageFocus,
            )
            dev.nitrate.core.pages.LibraryTabKind.GENRES, dev.nitrate.core.pages.LibraryTabKind.STUDIOS, dev.nitrate.core.pages.LibraryTabKind.DECADES -> TabRows(
                "library-rows-$libraryId-${tab.id}", dev.nitrate.core.pages.LibraryTabs.pageKey(lib.id, tab),
                { emptyList() },
                // Hidden genre/studio/decade rows are never asked for.
                { skip ->
                    kotlinx.coroutines.flow.flow {
                        emit(dev.nitrate.core.rows.RowsProgress(dev.nitrate.core.pages.LibraryTabs.rows(
                            lib.id, tab.kind, types,
                            genres = { repository.genres(lib.id) },
                            studios = { repository.studios(lib.id) },
                            years = { repository.libraryFilters(lib.id, types).years },
                            load = repository::queryItems,
                            skip = skip,
                            more = repository::moreOfQuery,
                            limit = repository.rowLimit,
                        ), complete = true))
                    }
                },
                lib, repository, displaySettings, changes, dataCache, fullArt, insets, tabs, onOpen, onPlay, section.label.text(), pageFocus,
            )
            // The user's own page of rows (made in Settings → Display → Pages).
            dev.nitrate.core.pages.LibraryTabKind.OWN -> TabRows(
                "library-rows-$libraryId-${tab.id}", dev.nitrate.core.pages.LibraryTabs.pageKey(lib.id, tab), { emptyList() }, null,
                lib, repository, displaySettings, changes, dataCache, fullArt, insets, tabs, onOpen, onPlay, section.label.text(), pageFocus,
                empty = stringResource(R.string.library_screen_no_rows),
            )
            dev.nitrate.core.pages.LibraryTabKind.COLLECTIONS -> Box(padded) { CollectionsGrid(repository, displaySettings, lib, tabs, onOpen, onPlay, section.label.text(), pageFocus) }
            // The user's music playlists; OK opens one (its page plays it as a queue).
            dev.nitrate.core.pages.LibraryTabKind.PLAYLISTS -> Box(padded) {
                CollectionsGrid(repository, displaySettings, lib, tabs, onOpen, onPlay, section.label.text(), pageFocus,
                    key = "browse/${lib.id}/playlists", empty = stringResource(R.string.library_screen_no_music_playlists),
                    load = { repository.playlists().filter { it.mediaKind == dev.nitrate.core.model.MediaKind.AUDIO } })
            }
            dev.nitrate.core.pages.LibraryTabKind.UNWATCHED -> Box(padded) {
                BrowseLibrary(repository, displaySettings, lib, tabs, onOpen, onPlay, admin = admin, tabName = section.label.text(),
                    viewKey = "browse/${lib.id}/unwatched",
                    startWith = dev.nitrate.core.pages.BrowseOptions(watched = dev.nitrate.core.pages.WatchFilter.UNWATCHED, sort = dev.nitrate.core.pages.QuerySort.DATE_ADDED, descending = true))
            }
            dev.nitrate.core.pages.LibraryTabKind.ALL -> Box(padded) { if (music && artists) ArtistsGrid(repository, lib, tabs, onOpen) else BrowseLibrary(repository, displaySettings, lib, tabs, onOpen, onPlay, admin = admin, tabName = section.label.text()) }
        }
        }
    }
}

/**
 * A section that's a page of rows (Recommended, Genres, Studios, Decades, the user's own): as Home
 * is laid out (full art, or rows), the page's label above, each row's look its own.
 */
@Composable
private fun TabRows(
    vmKey: String,
    pageKey: String,
    loadBuiltIn: suspend () -> List<dev.nitrate.core.rows.MediaRow>,
    loadProgress: ((Set<String>) -> kotlinx.coroutines.flow.Flow<dev.nitrate.core.rows.RowsProgress>)?,
    lib: MediaItem,
    repository: MediaServer,
    displaySettings: DisplaySettingsStore,
    changes: kotlinx.coroutines.flow.Flow<Unit>,
    dataCache: dev.nitrate.android.storage.DataCache?,
    fullArt: Boolean,
    insets: dev.nitrate.tv.ui.home.MenuInsets,
    tabs: @Composable () -> Unit,
    onOpen: (MediaItem) -> Unit,
    onPlay: (MediaItem) -> Unit,
    /** The section's name (Customize → View) and the page's focus (after a view changes). */
    tabName: String,
    tabFocus: androidx.compose.ui.focus.FocusRequester,
    empty: String = stringResource(R.string.library_screen_no_titles),
) {
    val vm = viewModel(key = vmKey) {
        RowsViewModel(pageKey, loadBuiltIn, displaySettings, repository, changes, cache = dataCache, loadProgressSkipping = loadProgress)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val overrides by vm.overrides.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    if (editing) PageEditor(lib.name, vm, repository, libraryId = lib.id, onDone = { editing = false })
    when (val s = state) {
        is RowsState.Loaded -> when {
            s.rows.none { it.items.isNotEmpty() } -> Column { tabs(); Text(empty, Modifier.padding(PagePadding), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            // As its rows (laid out as Home can be), or its titles in one of the All tab's views.
            else -> {
                val page: @Composable (header: @Composable () -> Unit) -> Unit = { header ->
                    androidx.compose.runtime.CompositionLocalProvider(dev.nitrate.tv.ui.pages.LocalPageRows provides vm) {
                    if (fullArt) dev.nitrate.tv.ui.home.FullArtPage(
                        rows = s.rows, overrides = overrides, repository = repository, onOpen = onOpen, onPlay = onPlay,
                        onSaveDisplay = vm::save, onEditPage = { editing = true }, insets = insets, header = header,
                    ) else RowsPage(
                        onEditPage = { editing = true }, rows = s.rows, overrides = overrides, repository = repository,
                        onOpen = onOpen, onPlay = onPlay, onSaveDisplay = vm::save, header = header, startOnRows = true,
                    )
                    }
                }
                // The library's main page (Recommended) is always its rows; the other row tabs have a
                // view in Customize (their rows, or their titles in one of the All tab's views).
                if (pageKey == dev.nitrate.core.pages.PageKeys.library(lib.id)) page(tabs)
                else RowsOrTitles("rows/$pageKey", s.rows, repository, displaySettings, tabs, onOpen, onPlay, music = lib.collection == CollectionKind.MUSIC, label = lib.name, tabName = tabName, upTo = tabFocus) { header -> page(header) }
            }
        }
        is RowsState.Error -> Column { tabs(); Text(s.message, Modifier.padding(PagePadding), color = MaterialTheme.colorScheme.error) }
        RowsState.Loading -> Column { tabs(); dev.nitrate.tv.ui.components.RowsPlaceholder(top = 40.dp) }
    }
}

/**
 * The server's collections (box sets), under the tabs, in any of the All tab's views (the grids with
 * their column choice, or a show view), chosen in Customize → View and saved for the tab. ▲ from the
 * grid's first row leaves the page for the menu; [tabFocus] (the page) takes focus after the view changes.
 */
@Composable
private fun CollectionsGrid(
    repository: MediaServer,
    displaySettings: DisplaySettingsStore,
    lib: MediaItem,
    tabs: @Composable () -> Unit,
    onOpen: (MediaItem) -> Unit,
    onPlay: (MediaItem) -> Unit,
    tabName: String,
    tabFocus: androidx.compose.ui.focus.FocusRequester,
    /** Where the view is saved; the Playlists tab (music) uses the same grid with its own. */
    key: String = "browse/${lib.id}/collections",
    empty: String = stringResource(R.string.library_screen_no_collections),
    load: suspend () -> List<MediaItem> = { repository.collections() },
) {
    val collections by produceState<List<MediaItem>?>(null, key) { value = runCatching { load() }.getOrDefault(emptyList()) }
    val userId = repository.userId
    // Until a view is chosen here: posters, or Steady where the libraries are.
    val start = dev.nitrate.core.pages.BrowseOptions(view = dev.nitrate.core.pages.Steady.listView(dev.nitrate.tv.ui.components.LocalDisplayPrefs.current))
    val options by remember(userId, key, start) {
        userId?.let { displaySettings.view(it, key, start) } ?: kotlinx.coroutines.flow.flowOf(start)
    }.collectAsStateWithLifecycle(start)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun save(change: (dev.nitrate.core.pages.BrowseOptions) -> dev.nitrate.core.pages.BrowseOptions) {
        val user = userId ?: return
        scope.launch { displaySettings.updateView(user, key, start, change) }
    }
    val view = options.view
    // Posters: the user's count, else Automatic (null).
    val columns = if (view == dev.nitrate.core.pages.BrowseView.GRID) options.columnsSet(view) else options.columnsFor(view, music = false)
    dev.nitrate.tv.ui.pages.ReportTabView(
        dev.nitrate.tv.ui.pages.TabViewChoice(
            tabName, rows = null, view = view, columns = columns, onRows = {},
            onView = { v -> save { it.copy(view = v) } },
            onColumns = { n -> save { it.copy(columns = if (n == null) it.columns - it.view else it.columns + (it.view to n)) } },
            composition = options.composition, lines = options.collageLines,
            onComposition = { c -> save { it.copy(composition = c) } }, onLines = { l -> save { it.copy(collageLines = l) } },
            gridDetails = options.gridDetails, onGridDetails = { d -> save { it.copy(gridDetails = d) } },
        ),
        refocus = tabFocus,
    )
    val list = collections
    if (view.isShow) {
        Column(Modifier.fillMaxSize().padding(start = PagePadding, end = PagePadding, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            tabs()
            when {
                list == null -> dev.nitrate.tv.ui.components.GridPlaceholder()
                list.isEmpty() -> Text(empty)
                else -> {
                    val args = ShowArgs(list, repository, music = false, titleOf = { it.name }, onOpen = onOpen, onPlay = onPlay, onNeedMore = {}, total = list.size, composition = options.composition, lines = options.collageLines)
                    if (view == dev.nitrate.core.pages.BrowseView.BOUNCE) BounceBox(args, Modifier.weight(1f).fillMaxWidth())
                    else ShowView(view, args, Modifier.weight(1f).fillMaxWidth())
                }
            }
        }
        return
    }
    // As the All tab: the page theme and the focused collection behind, Home's cards, the same grid.
    TitleGrid(
        list, view, columns, repository, tabName,
        bar = { Box(Modifier.fillMaxWidth()) { tabs() } },
        upTo = null, onOpen = onOpen, onPlay = onPlay, empty = empty, gridDetails = options.gridDetails,
    )
}
