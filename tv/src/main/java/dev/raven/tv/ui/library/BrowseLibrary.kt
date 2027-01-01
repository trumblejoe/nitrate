package dev.raven.tv.ui.library

import dev.raven.android.words.text
import dev.raven.tv.ui.lists.TakeFocus
import dev.raven.tv.ui.partners.spoilerBlur
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.filled.Check
import androidx.tv.material3.ListItem
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.border
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.raven.tv.ui.theme.Button
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import dev.raven.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.raven.android.storage.DisplaySettingsStore
import dev.raven.android.viewmodel.BrowseViewModel
import dev.raven.core.MediaServer
import dev.raven.core.model.ImageKind
import dev.raven.core.model.MediaItem
import dev.raven.android.storage.keepLibraryCount
import dev.raven.core.pages.Browse
import dev.raven.core.pages.BrowseOptions
import dev.raven.core.pages.BrowseView
import dev.raven.core.pages.QuerySort
import dev.raven.core.pages.ResolutionFilter
import dev.raven.core.pages.WatchFilter
import dev.raven.core.pages.facts
import dev.raven.tv.ui.components.LocalDisplayPrefs
import dev.raven.tv.ui.components.MediaCard
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.raven.tv.R

private val PagePadding = 58.dp

/**
 * A library's full list on TV: sort, filters, grid or list, and an A–Z row to jump through
 * when sorted by name. Options are saved per library.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun BrowseLibrary(
    repository: MediaServer,
    displaySettings: DisplaySettingsStore,
    library: MediaItem,
    header: @Composable () -> Unit,
    onOpen: (MediaItem) -> Unit,
    onPlay: (MediaItem) -> Unit,
    /** Admins can select titles and edit them together. */
    admin: Boolean = false,
    /** A tab of its own (Unwatched): its own saved options, starting from these. */
    viewKey: String? = null,
    startWith: dev.raven.core.pages.BrowseOptions = dev.raven.core.pages.BrowseOptions(),
    /** The chosen tab: ▲ from the options bar goes straight to it (not whichever tab is nearest). */
    tabFocus: FocusRequester? = null,
    /** The tab's name, for Customize → View. */
    tabName: String = stringResource(R.string.browse_library_all),
) {
    val vm = viewModel(key = "browse-${library.id}-${viewKey.orEmpty()}") {
        if (viewKey == null) BrowseViewModel(repository, displaySettings, library) else BrowseViewModel(repository, displaySettings, library, viewKey, startWith)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    // The titles as every part of the page shows them: spoiler-safe (an unseen episode "Episode 5", blurred).
    val safeItems = dev.raven.tv.ui.partners.spoilerSafe(state.items)
    // The library's whole list (not a filtered or Unwatched one): a random handful kept on the device
    // as it loads, for the menu's pop-up to show when the library's sections have nothing of their
    // own (a Collections library, which is one list).
    val keeper = dev.raven.tv.ui.pages.LocalTvContainer.current
    val context = LocalContext.current
    LaunchedEffect(library.id, state.items.isNotEmpty(), viewKey == null && state.options.filterCount == 0) {
        val cache = keeper?.dataCache ?: return@LaunchedEffect
        if (viewKey != null || state.options.filterCount > 0 || state.items.isEmpty()) return@LaunchedEffect
        val account = repository.currentAccountKey ?: "${repository.serverUrl}|${repository.userId}"
        val row = dev.raven.core.rows.MediaRow(libraryListPreviewKey(library.id), dev.raven.core.words.Words.plain(library.name.orEmpty()), state.items.shuffled().take(LIST_PREVIEW_KEPT), dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.POSTER))
        runCatching { cache.write(account, libraryListPreviewKey(library.id), dev.raven.android.storage.CachedPage(listOf(row))) }
    }
    // And how many titles it holds, which the pop-up says beside its name.
    val wholeTotal = state.total.takeIf { viewKey == null && state.options.filterCount == 0 && it >= 0 && dev.raven.core.pages.LibraryCount.query(library) != null }
    LaunchedEffect(library.id, wholeTotal) {
        val cache = keeper?.dataCache ?: return@LaunchedEffect
        val account = repository.currentAccountKey ?: "${repository.serverUrl}|${repository.userId}"
        if (wholeTotal != null) runCatching { cache.keepLibraryCount(account, library.id, wholeTotal, dev.raven.android.nowMs()) }
    }
    val genres by vm.genres.collectAsStateWithLifecycle()
    val libraryFilters by vm.filters.collectAsStateWithLifecycle()
    val options = state.options
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val steps = rememberGridSteps(grid, scope) { i -> state.items.getOrNull(i)?.id }
    // New sort, filters or view: a new list, from its top.
    val update: ((dev.raven.core.pages.BrowseOptions) -> dev.raven.core.pages.BrowseOptions) -> Unit = { change ->
        vm.update(change)
        scope.launch { runCatching { grid.scrollToItem(0) } }
    }
    var dialog by remember { mutableStateOf<String?>(null) }
    val canBulkEdit = admin && library.collection != dev.raven.core.model.CollectionKind.MUSIC
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    fun tap(item: MediaItem) {
        if (selecting) selected = if (item.id in selected) selected - item.id else selected + item.id else onOpen(item)
    }
    // The title in focus: its picture behind the page (as on Home), and where Back and a held ▲ start from.
    var focusedIndex by remember { mutableStateOf(-1) }
    // The last title focused: its picture stays while focus is up on the bar or the tabs, and Back from
    // its details page comes back to it (kept with the page: GridReturn).
    var lastFocused by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(-1) }
    val firstTitle = remember { FocusRequester() }
    // Back deep in the grid (or a held ▲): to the first title; Back there goes on as before (the first tab, then out).
    fun toFirstTitle() {
        scope.launch {
            runCatching { grid.scrollToItem(0) }
            repeat(10) { if (runCatching { firstTitle.requestFocus() }.getOrDefault(false)) return@launch; kotlinx.coroutines.delay(32) }
        }
    }
    // Item focus moves here after a letter jump.
    val jumpFocus = remember { FocusRequester() }
    var jumpedTo by remember { mutableStateOf(-1) }
    // Counts jumps, so jumping to the same letter again still moves focus.
    var jumps by remember { mutableStateOf(0) }
    // The chosen title, shared by every view (the grid's last focused, a drawn view's chosen): the jump
    // bar and ⏪ ⏩ move it and keep it when the view changes.
    val chosen = androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(0) }
    // The jump bar's place for the chosen title (Back from a view lands here), and a drawn view's focus.
    val stripFocus = remember { FocusRequester() }
    var stripFocused by remember { mutableStateOf(false) }
    val viewFocus = remember { FocusRequester() }
    // "View: Vortex · 7 of 17" for a moment after ⏪ ⏩ (or a number key's letter).
    var note by remember { mutableStateOf<Pair<String, Long>?>(null) }
    // Number keys: which digit, how many presses running, when.
    var keypad by remember { mutableStateOf(Triple(-1, 0, 0L)) }

    LaunchedEffect(grid) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last -> if (last >= state.items.size - 30) vm.loadMore() }
    }
    LaunchedEffect(jumps) { if (jumpedTo >= 0) runCatching { jumpFocus.requestFocus() } }

    // Album covers are square.
    val music = library.collection == dev.raven.core.model.CollectionKind.MUSIC
    // Posters' columns: the user's number, else Automatic (decided by the room there is, WholeRows).
    val chosenColumns = if (options.view == BrowseView.GRID) options.columnsSet(options.view) else options.columnsFor(options.view, music)
    var columns by remember { androidx.compose.runtime.mutableIntStateOf(options.columnsFor(options.view, music)) }
    // The A–Z bar: above the titles, down one side (the user's choice, away from the menu by
    // default) or off. Above, it's one of the grid's first items.
    val prefs = LocalDisplayPrefs.current
    // Fixed: the focused title's details held at the top (as on Home), the posters scrolling beneath.
    // Posters first (the default): the posters have the page, the focused title's name and facts on one line above them.
    // Steady: the words and artwork down one side in the same place as Home's, the posters beside them.
    val steady = options.view == BrowseView.STEADY
    val wordsEnd = dev.raven.core.pages.Steady.listWordsEnd(prefs)
    val details = !steady && (options.gridDetails ?: prefs.tvGridDetails)
    val hurry = rememberHurry()
    // The page opens on a title, never on the letters (left of the titles or above them, they'd be found first).
    val afterTitles = Modifier.notOnEntering()
    // The jump bar follows the sort (letters, decades, rating bands, how recently added); the Bouncing box keeps its own A–Z.
    val stops = remember(options.sort, options.descending) { dev.raven.core.pages.JumpBar.stops(options) }
    val letterPlace = (if (stops.isNotEmpty() && options.view != BrowseView.BOUNCE) prefs.tvLetterBar.resolve(prefs.tvMenu) else null)
        // Steady has the posters up to the top: letters above them go down the side.
        ?.let { if (steady && it == dev.raven.core.pages.LetterBarPlace.TOP) dev.raven.core.pages.LetterBarPlace.AUTO.resolve(prefs.tvMenu) else it }
    // Beside the titles all the time (details and artwork; Steady when they're as narrow as letters), else over the page while moving.
    val lettersBeside = details || (steady && stops.all { it.short })
    val lettersOnTop = letterPlace == dev.raven.core.pages.LetterBarPlace.TOP
    // The grid's items before the titles: the A–Z row above them (posters first keeps it over the grid, so the rows are sized to what's left).
    val leading = if (lettersOnTop && details) 1 else 0
    val jumpTo: (String) -> Unit = { stop ->
        scope.launch {
            val index = vm.positionOfStop(stop) ?: return@launch
            chosen.intValue = index
            jumps++
            if (options.view.isShow) {
                repeat(10) { if (runCatching { viewFocus.requestFocus() }.getOrDefault(false)) return@launch; kotlinx.coroutines.delay(32) }
            } else {
                grid.scrollToItem(index + leading)
                jumpedTo = index
            }
        }
    }
    // The stop the chosen title is under: lit on the bar, where Back lands.
    val currentStop = state.items.getOrNull(if (options.view.isShow) chosen.intValue else maxOf(lastFocused, 0))?.let { dev.raven.core.pages.JumpBar.stopOf(options, it, dev.raven.android.nowMs()) }
    // ⏪ ⏩: the next or previous view (as Home's rows change style), at the same title.
    fun cycleView(by: Int) {
        val all = BrowseView.entries
        val next = all[(all.indexOf(options.view) + by).mod(all.size)]
        if (!options.view.isShow && lastFocused >= 0) chosen.intValue = lastFocused
        // No note: the bar's view button names the view now showing.
        vm.update { it.copy(view = next) }
        scope.launch {
            kotlinx.coroutines.delay(150)
            if (next.isShow) {
                jumps++
                repeat(12) { if (runCatching { viewFocus.requestFocus() }.getOrDefault(false)) return@launch; kotlinx.coroutines.delay(40) }
            } else {
                runCatching { grid.scrollToItem(chosen.intValue + leading) }
                jumpedTo = chosen.intValue
                jumps++
            }
        }
    }
    // A number key (2 = ABC…; again for the next letter): straight to that letter, when sorted by name.
    fun keyed(digit: Int) {
        if (!options.alphabetical) return
        val now = System.currentTimeMillis()
        val (last, presses, at) = keypad
        val n = if (last == digit && now - at < 1_200) presses + 1 else 1
        keypad = Triple(digit, n, now)
        val letter = dev.raven.core.pages.JumpBar.keypad(digit, n) ?: return
        note = context.getString(R.string.browse_library_jump_to, letter) to System.nanoTime()
        jumpTo(letter)
    }
    // ▲ from the first titles: to Sort, at the end of the tabs bar (scrolled back into sight first).
    val sortButton = remember { FocusRequester() }
    // ▲ held in a drawn view (see the page's keys below): whether focus is in the view, and a hold in progress.
    var viewFocused by remember { mutableStateOf(false) }
    var holdingUp by remember { mutableStateOf(false) }
    fun toBar() {
        scope.launch {
            repeat(10) { if (runCatching { sortButton.requestFocus() }.getOrDefault(false)) return@launch; kotlinx.coroutines.delay(32) }
        }
    }
    // The view is chosen in Customize (the menu's pencil), for this tab: it rebuilds the page around
    // it (a show view isn't a grid), and focus goes to Sort once the panel closes.
    dev.raven.tv.ui.pages.ReportTabView(
        dev.raven.tv.ui.pages.TabViewChoice(
            tabName, rows = null, view = options.view, columns = chosenColumns, onRows = {},
            onView = { v -> update { it.copy(view = v) } },
            onColumns = { n -> vm.update { it.copy(columns = if (n == null) it.columns - it.view else it.columns + (it.view to n)) } },
            composition = options.composition, lines = options.collageLines,
            onComposition = { c -> vm.update { it.copy(composition = c) } }, onLines = { l -> vm.update { it.copy(collageLines = l) } },
            gridDetails = options.gridDetails, onGridDetails = { d -> vm.update { it.copy(gridDetails = d) } }, wholeLibrary = true,
        ),
        refocus = sortButton,
    )
    // Two small buttons at the end of the bar (admins a third): Sort & filter (accented while a filter
    // is on; the count and the sort are inside it) and View. ▲ from them leaves the page for the menu;
    // ◀ from the first goes to the section switcher at the bar's other end.
    val sectionHost = dev.raven.tv.ui.home.LocalSectionHost.current
    val reachMenu = dev.raven.tv.ui.home.LocalMenuEdge.current
    val buttons: @Composable () -> Unit = {
        val viewDescription = stringResource(R.string.browse_library_view_description, options.view.label.text())
        val patternDescription = stringResource(R.string.browse_library_pattern_description, options.composition.label.text())
        val line: @Composable (Modifier, @Composable () -> Unit) -> Unit = { m, content ->
            if (steady) ButtonsWrapped(m, content)
            else Row(m, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { content() }
        }
        // Steady: the page's name is above the first line's buttons, so ▲ goes to it, then to the menu.
        val upToName = Modifier.onPreviewKeyEvent { e ->
            steady && e.type == KeyEventType.KeyDown && e.key == Key.DirectionUp && tabFocus == null &&
                (sectionHost?.toSwitcher() == true || sectionHost?.pastSwitcher(reachMenu) == true)
        }
        line(
            Modifier.focusProperties { if (tabFocus != null) up = tabFocus }.onPreviewKeyEvent { e ->
                !steady && e.type == KeyEventType.KeyDown && e.key == Key.DirectionUp && tabFocus == null && sectionHost?.pastSwitcher(reachMenu) == true
            }.then(if (steady && (state.loading || state.items.isNotEmpty())) afterTitles else Modifier),
        ) {
            BarButton(stringResource(R.string.browse_library_sort_filter), glass = !details, modifier = upToName.focusRequester(sortButton).onPreviewKeyEvent { e ->
                !steady && e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft && sectionHost?.toSwitcher() == true
            }, accented = options.filterCount > 0) { dialog = "filters" }
            // The view, as ⏪ ⏩ change it: here for remotes without those keys.
            BarButton(options.view.label.text(), upToName.semantics { contentDescription = viewDescription }, glass = !details) { dialog = "view" }
            // Composition's pattern and Collage's lines, beside the view while it's chosen, to switch at once.
            if (options.view == BrowseView.COMPOSITION) BarButton(options.composition.label.text(), Modifier.semantics { contentDescription = patternDescription }) { dialog = "pattern" }
            if (options.view == BrowseView.COLLAGE) BarButton(stringResource(R.string.browse_library_lines, options.collageLines.label.text())) { dialog = "lines" }
            if (canBulkEdit) {
                if (!selecting) BarButton(stringResource(R.string.browse_library_select_to_edit), glass = !details) { selecting = true }
                else {
                    Text(pluralStringResource(R.plurals.browse_library_selected, selected.size, selected.size), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    BarButton(stringResource(R.string.browse_library_all_shown), glass = !details) { selected = selected + state.items.map { it.id } }
                    BarButton(stringResource(R.string.browse_library_edit), glass = !details, enabled = selected.isNotEmpty()) { dialog = "bulk" }
                    BarButton(stringResource(R.string.browse_library_done_selecting), glass = !details) { selecting = false; selected = emptySet() }
                }
            }
        }
    }
    // ▼ from the tabs bar: into the grid at the title last used (else the first in sight), not the
    // A–Z bar beside it, which starts higher up the screen and so was "nearer".
    val gridEntry = remember { FocusRequester() }
    val entryIndex by remember(leading) {
        androidx.compose.runtime.derivedStateOf {
            val inSight = grid.layoutInfo.visibleItemsInfo.map { it.index - leading }.filter { it >= 0 && it < state.items.size }
            if (lastFocused in inSight) lastFocused else inSight.firstOrNull() ?: 0
        }
    }
    if (!options.view.isShow) GridReturn(grid, leading, lastFocused, { focusedIndex }, { state.items.size }, vm::loadMore, gridEntry)
    val downToGrid = !options.view.isShow && !lettersOnTop && state.items.isNotEmpty()
    // The tabs bar as on Home and the other tabs: the library's name and tabs, then the buttons at its end.
    // The tabs keep their whole width; when the buttons don't fit beside them (many tabs, filters
    // on), the buttons go on a line of their own below, never squeezing the tabs onto two lines.
    val clockRoom = dev.raven.tv.ui.components.LocalClockRoom.current
    val named = sectionHost?.namedByBar == true
    val bar: @Composable () -> Unit = {
        TabsAndButtons(
            Modifier.fillMaxWidth().focusProperties { if (downToGrid) down = gridEntry },
            // Inside the tabs' own scroll (a focus group of its own) the rule must be said again.
            tabs = { Box(Modifier.focusProperties { if (downToGrid) down = gridEntry }) { header() } },
            // Under a Top bar that names the page there's no label to give the line its height.
            buttons = { Box(Modifier.padding(start = PagePadding, end = PagePadding + clockRoom, top = if (named) 14.dp else 0.dp)) { buttons() } },
        )
    }
    // The same keys in every view: ⏪ ⏩ the view, number keys a letter; Back (nothing open in the view) to the jump bar.
    Box(Modifier.fillMaxSize().onPreviewKeyEvent { e ->
        val digit = when (e.key) {
            Key.Zero -> 0; Key.One -> 1; Key.Two -> 2; Key.Three -> 3; Key.Four -> 4
            Key.Five -> 5; Key.Six -> 6; Key.Seven -> 7; Key.Eight -> 8; Key.Nine -> 9; else -> -1
        }
        when {
            // ▲ held in a drawn view: straight up to the bar's buttons (the jump bar is ▼ from there), the
            // rest of the hold swallowed so it doesn't carry on up to the tabs and the menu. A shortcut:
            // ▲ from the view's top still gets there too.
            e.key == Key.DirectionUp && options.view.isShow && (holdingUp || (viewFocused && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount >= 1)) -> {
                if (e.type == KeyEventType.KeyDown && !holdingUp) { holdingUp = true; toBar() }
                if (e.type == KeyEventType.KeyUp) holdingUp = false
                true
            }
            e.key == Key.MediaFastForward || e.key == Key.MediaRewind -> {
                if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) cycleView(if (e.key == Key.MediaFastForward) 1 else -1)
                true
            }
            digit >= 0 && options.alphabetical -> { if (e.type == KeyEventType.KeyDown) keyed(digit); true }
            else -> false
        }
    }.onKeyEvent { e ->
        // After the view: a peeled card or lightbox takes Back first. The bar itself lets Back go on (out).
        if (e.key != Key.Back || letterPlace == null || stripFocused || state.items.isEmpty()) return@onKeyEvent false
        if (e.type == KeyEventType.KeyUp) scope.launch {
            repeat(10) { if (runCatching { stripFocus.requestFocus() }.getOrDefault(false)) return@launch; kotlinx.coroutines.delay(32) }
        }
        true
    }) {
    if (options.view.isShow) {
        // A show view fills the page under the tabs bar, the jump bar beside or above it as on the grids.
        Column(Modifier.fillMaxSize().padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            bar()
            Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = PagePadding)) {
            if (letterPlace == dev.raven.core.pages.LetterBarPlace.LEFT) JumpColumn(stops, currentStop, stripFocus, { stripFocused = it }, jumpTo, Modifier.padding(end = 10.dp))
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (lettersOnTop) JumpRow(stops, currentStop, stripFocus, { stripFocused = it }, jumpTo)
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().focusRequester(viewFocus).onFocusChanged { viewFocused = it.hasFocus }) {
            when {
                state.error != null && state.items.isEmpty() -> Column { Text(state.error.orEmpty(), color = MaterialTheme.colorScheme.error); Button(onClick = vm::retry) { Text(stringResource(R.string.browse_library_try_again)) } }
                state.loading -> dev.raven.tv.ui.components.GridPlaceholder()
                state.items.isEmpty() -> Text(if (options.filterCount > 0) stringResource(R.string.browse_library_no_matches) else stringResource(R.string.browse_library_no_titles), style = MaterialTheme.typography.titleMedium)
                else -> {
                    val args = ShowArgs(
                        safeItems, repository, music,
                        titleOf = { item -> if (selecting) (if (item.id in selected) "✓ " else "○ ") + item.name else item.name },
                        onOpen = ::tap, onPlay = onPlay, onNeedMore = vm::loadMore,
                        // The Bouncing box fills itself by letter; every other view uses the page's jump bar.
                        letterAt = if (options.alphabetical && options.view == BrowseView.BOUNCE) vm::positionOf else null,
                        total = state.total,
                        chosen = chosen, jumped = jumps,
                        composition = options.composition, lines = options.collageLines, namedInBar = true,
                    )
                    if (options.view == BrowseView.BOUNCE) BounceBox(args, Modifier.fillMaxSize())
                    else ShowView(options.view, args, Modifier.fillMaxSize())
                }
            }
            }
            }
            if (letterPlace == dev.raven.core.pages.LetterBarPlace.RIGHT) JumpColumn(stops, currentStop, stripFocus, { stripFocused = it }, jumpTo, Modifier.padding(start = 10.dp))
            }
        }
    } else Box(Modifier.fillMaxSize()) {
    // The title in focus (else the one last focused, else the first): its name and facts above the posters or,
    // laid out with details and artwork, its picture behind the page and its details at the top, as on Home.
    val shownIndex = when { focusedIndex >= 0 -> focusedIndex; lastFocused >= 0 -> lastFocused; else -> 0 }
    val shown = safeItems.getOrNull(shownIndex)
    val backdropUrl = shown?.let { repository.backdropUrl(it) }
    // With a title theme on for the page, the focused title's cutout stands in the picture above the posters.
    dev.raven.tv.ui.effects.PageBackdropSlot(backdropUrl, clean = true,
        cutout = shown?.takeIf { details }?.let(repository::clearArtUrl), cutoutOwner = shown?.takeIf { it.kind in dev.raven.core.themes.TitleThemes.WITH_ART }?.let { dev.raven.core.themes.themeOwnerId(it) },
        cutoutBottom = dev.raven.tv.ui.effects.GridCutoutBottom, plain = !details, shelf = if (steady) null else dev.raven.tv.ui.effects.gridShelf(details))
    // The picture whole behind the details; darker under the posters so their words read.
    val backdropChoice = dev.raven.tv.ui.pages.LocalLayoutPage.current?.let { dev.raven.core.pages.Atmosphere.backdrop(prefs, it) } ?: dev.raven.core.effects.PageBackdrop.ARTWORK.takeIf { details }
    val wholeArtwork = backdropChoice?.kind == dev.raven.core.effects.PageBackdrop.Kind.ARTWORK && backdropUrl != null
    if (wholeArtwork) GridShade(details)
    // The user's own choice of artwork across the page has the picture already.
    if (steady && !wholeArtwork) SteadyCorner(backdropUrl, wordsEnd)
    Row(Modifier.fillMaxSize().onPreviewKeyEvent { e ->
        val deep = focusedIndex >= columns
        if (!details && focusedIndex >= 0 && e.type == KeyEventType.KeyDown && (e.key == Key.DirectionDown || e.key == Key.DirectionUp || e.key == Key.DirectionLeft || e.key == Key.DirectionRight)) hurry.pressed(held = e.nativeKeyEvent.repeatCount > 0, at = e.nativeKeyEvent.eventTime)
        when {
            // Back deep in the grid: to the first title (taken as a key: left to Compose, Back only moved focus about).
            e.key == Key.Back && deep && letterPlace == null -> { if (e.type == KeyEventType.KeyUp) toFirstTitle(); true }
            // Holding ▲ in the grid: straight to the first title (the first press has moved up one row).
            e.key == Key.DirectionUp && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount > 0 && deep -> {
                if (e.nativeKeyEvent.repeatCount == 1) toFirstTitle()
                true
            }
            // ▲ from the first row: to the bar's buttons (the tabs are one more ▲ away), not whichever tab is above.
            e.key == Key.DirectionUp && e.type == KeyEventType.KeyDown && !lettersOnTop && focusedIndex in 0 until columns -> {
                if (e.nativeKeyEvent.repeatCount == 0) toBar()
                true
            }
            // Steady: off the posters' side towards the words, to the buttons under them (not up to the page's name).
            steady && focusedIndex >= 0 && e.type == KeyEventType.KeyDown && letterPlace.let { it == null || !lettersBeside || (it == dev.raven.core.pages.LetterBarPlace.RIGHT) != wordsEnd } &&
                (if (wordsEnd) e.key == Key.DirectionRight && (focusedIndex % columns == columns - 1 || focusedIndex == state.items.size - 1) else e.key == Key.DirectionLeft && focusedIndex % columns == 0) -> {
                if (e.nativeKeyEvent.repeatCount == 0) toBar()
                true
            }
            // ▼ on the last line (everything loaded): stay put, not off sideways to the A–Z bar's last letters.
            e.key == Key.DirectionDown && e.type == KeyEventType.KeyDown && focusedIndex >= 0 && state.items.size >= state.total &&
                focusedIndex / columns == (state.items.size - 1) / columns -> true
            // ▲ ▼ among the titles: one row in the same column (GridSteps), never the next row's first.
            (e.key == Key.DirectionDown || e.key == Key.DirectionUp) && e.type == KeyEventType.KeyDown && focusedIndex >= 0 ->
                steps.move(focusedIndex, if (e.key == Key.DirectionDown) 1 else -1, columns, state.items.size)
            else -> false
        }
    }) {
    val side: @Composable () -> Unit = {
        val at = if (shown != null && state.total > 0) dev.raven.tv.ui.components.rowCaptionLabel(tabName, shownIndex + 1, state.total) else tabName
        SteadySide(repository, shown, at, wordsEnd, header = { Box(Modifier.focusProperties { down = sortButton }) { header() } }, buttons = {
            // Off the buttons towards the posters, or down past the last line: back to the title last used, not whichever is level with them.
            Box(Modifier.focusProperties {
                onExit = { if ((requestedFocusDirection == FocusDirection.Down || requestedFocusDirection == (if (wordsEnd) FocusDirection.Left else FocusDirection.Right)) && state.items.isNotEmpty()) gridEntry.requestFocus() }
            }.focusGroup()) { buttons() }
        })
    }
    if (steady && !wordsEnd) side()
    if (lettersBeside && letterPlace == dev.raven.core.pages.LetterBarPlace.LEFT) JumpColumn(stops, currentStop, stripFocus, { stripFocused = it }, jumpTo, afterTitles.padding(start = if (steady && !wordsEnd) 14.dp else 36.dp))
    Column(Modifier.weight(1f).fillMaxHeight().then(
        if (steady) Modifier.padding(
            // Clear of the clock, and of the screen's edge where no letters stand.
            top = if (clockRoom > 0.dp && !wordsEnd) SteadyClockRoom else SteadyPostersFoot, bottom = SteadyPostersFoot,
            start = if (wordsEnd && !(lettersBeside && letterPlace == dev.raven.core.pages.LetterBarPlace.LEFT)) PagePadding - SteadyPostersSide else 0.dp,
            end = if (!wordsEnd && !(lettersBeside && letterPlace == dev.raven.core.pages.LetterBarPlace.RIGHT)) PagePadding - SteadyPostersSide else 0.dp,
        ) else Modifier,
    )) {
    // Under a Top bar that names the page, the focused title takes the label's place, level with the buttons.
    val titleLine = options.view == BrowseView.GRID && !music && !details && !steady
    if (named && titleLine) Row(
        Modifier.fillMaxWidth().padding(top = 14.dp).focusProperties { if (downToGrid) down = gridEntry },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { FocusedTitleLine(shown, PagePadding) }
        Box(Modifier.padding(end = PagePadding + clockRoom)) { buttons() }
    } else if (!steady) bar()
    if (details) {
        val tall = prefs.tvCaptionSize == dev.raven.core.pages.CaptionSize.NORMAL
        Box(Modifier.fillMaxWidth().height(if (tall) 156.dp else 112.dp).padding(start = PagePadding, end = PagePadding, bottom = 10.dp), contentAlignment = Alignment.BottomStart) {
            if (shown != null) dev.raven.tv.ui.components.ArtCaption(
                shown, label = null, end = false,
                logoUrl = dev.raven.tv.ui.components.captionLogo(repository, shown),
            )
        }
    } else if (titleLine && !named) FocusedTitleLine(shown, PagePadding)
    if (lettersOnTop && !details) Box(Modifier.padding(start = PagePadding, top = 4.dp).then(afterTitles).focusProperties { up = sortButton }) { JumpRow(stops, currentStop, stripFocus, { stripFocused = it }, jumpTo) }
    val aspect = if (options.view == BrowseView.LIST) null else if (music) 1f else if (options.view == BrowseView.ARTWORK) 16f / 9f else 2f / 3f
    WholeRows(
        grid, prefs.tvCardSpacing.dp, chosenColumns, options.columnsFor(options.view, music), aspect, if (steady) SteadyPostersSide else PagePadding,
        // Posters first: two big rows and the top of the next.
        peek = if (details || steady) 0.dp else NextRowPeek,
        autoRows = if (options.view == BrowseView.GRID && !details) 2 else null, choices = options.view.columnChoices,
        onColumns = { columns = it },
    ) { spacing, gridSize, side, gridColumns, foot, across ->
    LazyVerticalGrid(
        columns = GridCells.Fixed(gridColumns),
        state = grid,
        // Room round the edge, so a focused (grown) card isn't cut off; the first row starts where rows line up.
        contentPadding = PaddingValues(start = side, end = side, top = spacing, bottom = foot),
        horizontalArrangement = Arrangement.spacedBy(across),
        verticalArrangement = Arrangement.spacedBy(spacing),
        modifier = gridSize,
    ) {
        if (lettersOnTop && details) {
            item(key = "letters", span = { GridItemSpan(maxLineSpan) }) {
                Box(afterTitles.focusProperties { up = sortButton }) { JumpRow(stops, currentStop, stripFocus, { stripFocused = it }, jumpTo) }
            }
        }
        when {
            state.error != null && state.items.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                Column { Text(state.error.orEmpty(), color = MaterialTheme.colorScheme.error); Button(onClick = vm::retry) { Text(stringResource(R.string.browse_library_try_again)) } }
            }
            state.loading -> item(span = { GridItemSpan(maxLineSpan) }) { dev.raven.tv.ui.components.GridPlaceholder() }
            state.items.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                Text(if (options.filterCount > 0) stringResource(R.string.browse_library_no_matches) else stringResource(R.string.browse_library_no_titles), style = MaterialTheme.typography.titleMedium)
            }
            else -> items(state.items.size, key = { state.items[it].id }) { i ->
                val item = safeItems.getOrNull(i) ?: state.items[i]
                val focus = (if (i == jumpedTo) Modifier.focusRequester(jumpFocus) else Modifier)
                    .then(if (i == entryIndex) Modifier.focusRequester(gridEntry) else Modifier)
                    .then(if (i == 0) Modifier.focusRequester(firstTitle) else Modifier)
                    .focusRequester(steps.at(i))
                    .onFocusChanged { if (it.hasFocus) { focusedIndex = i; lastFocused = i; chosen.intValue = i } else if (focusedIndex == i) focusedIndex = -1 }
                // Selected titles carry a tick in their name while picking.
                val ticked = if (selecting) (if (item.id in selected) "✓ " else "○ ") + item.name else null
                if (options.view != BrowseView.LIST) {
                    val artwork = options.view == BrowseView.ARTWORK && !music
                    // As Home's rows: posters bare (the line or details above name the focused one), artwork and album covers with their words.
                    val words = ticked != null || artwork || (music && !steady)
                    MediaCard(
                        item = item,
                        title = ticked ?: item.displayTitle.takeIf { words },
                        imageUrl = if (artwork) repository.imageUrl(item, ImageKind.THUMB, 360) ?: repository.backdropUrl(item, 640) else repository.imageUrl(item, ImageKind.PRIMARY, 360),
                        width = null,
                        aspectRatio = if (music) 1f else if (artwork) 16f / 9f else 2f / 3f,
                        subtitle = (if (music) item.albumArtist else item.productionYear?.takeIf { prefs.year }?.toString()).takeIf { ticked == null && words },
                        titleOnFocus = !words,
                        onClick = { tap(item) },
                        onPlay = { if (item.isPlayable) onPlay(item) else onOpen(item) },
                        modifier = focus,
                    )
                } else {
                    ListCard(repository, if (ticked != null) item.copy(name = ticked) else item, focus) { tap(item) }
                }
            }
        }
        // A later page failed: say so, with a retry (it doesn't retry by itself).
        if (state.error != null && state.items.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.browse_library_load_more_failed, state.error.toString()), color = MaterialTheme.colorScheme.error)
                Button(onClick = vm::retry) { Text(stringResource(R.string.browse_library_try_again)) }
            }
        }
    }
    }
    }

    if (lettersBeside && letterPlace == dev.raven.core.pages.LetterBarPlace.RIGHT) JumpColumn(stops, currentStop, stripFocus, { stripFocused = it }, jumpTo, afterTitles.padding(end = if (steady && wordsEnd) 14.dp else 36.dp, top = if (steady && !wordsEnd && clockRoom > 0.dp) SteadyClockRoom else 0.dp))
    if (steady && wordsEnd) side()
    }
    if (!lettersBeside && letterPlace != null && !lettersOnTop) JumpOverlay(letterPlace, hurry, stops, currentStop, stripFocus, { stripFocused = it }, jumpTo, afterTitles)
    }
    // What ⏪ ⏩ (or a number key) just did, for a moment.
    note?.let { (text, at) ->
        LaunchedEffect(at) { kotlinx.coroutines.delay(1_800); if (note?.second == at) note = null }
        Text(
            text, style = MaterialTheme.typography.titleMedium, color = Color.White,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 72.dp).background(MaterialTheme.colorScheme.background.copy(alpha = 0.88f), RoundedCornerShape(50)).padding(horizontal = 22.dp, vertical = 10.dp),
        )
    }
    }

    when (dialog) {
        "bulk" -> BulkEditDialog(repository, state.items.filter { it.id in selected }, genres) { changed ->
            dialog = null
            if (changed) { selecting = false; selected = emptySet(); vm.reload() }
        }
        "view" -> ViewDialog(options.view, onPick = { v ->
            dialog = null
            val all = BrowseView.entries
            cycleView(all.indexOf(v) - all.indexOf(options.view))
        }, onDismiss = { dialog = null })
        "pattern" -> PickDialog(stringResource(R.string.browse_library_pattern), dev.raven.core.pages.Composition.entries.map { it.label.text() to it.note.text() }, options.composition.ordinal, onPick = { i ->
            dialog = null
            vm.update { it.copy(composition = dev.raven.core.pages.Composition.entries[i]) }
        }, onDismiss = { dialog = null })
        "lines" -> PickDialog(stringResource(R.string.browse_library_lines_join), dev.raven.core.pages.CollageLines.entries.map { it.label.text() to it.note.text() }, options.collageLines.ordinal, onPick = { i ->
            dialog = null
            vm.update { it.copy(collageLines = dev.raven.core.pages.CollageLines.entries[i]) }
        }, onDismiss = { dialog = null })
        "filters" -> FilterDialog(
            options, genres, libraryFilters, codecs = dev.raven.core.pages.Codecs.offeredFor(library.collection), onChange = update, onDismiss = { dialog = null },
            total = state.total,
            tagCounts = { repository.tagCounts(library.id, Browse.typesFor(library.collection)) },
        )
    }
}

/**
 * The jump bar down one side, the same for every view: its stops follow the sort (A–Z, decades,
 * rating bands, how recently added); slim and dimmed until it has focus, the chosen title's stop lit;
 * ▲▼ through them, OK jumps. Back from a view lands on the lit stop ([focus]).
 */
@Composable
internal fun JumpColumn(stops: List<dev.raven.core.pages.JumpStop>, current: String?, focus: FocusRequester, onFocused: (Boolean) -> Unit, onStop: (String) -> Unit, modifier: Modifier,
    /** Over the page ([JumpOverlay]): on a dark strip of its own, seen only while [showing] or in use. */
    overlay: Boolean = false, showing: Boolean = false,
) {
    var inUse by remember { mutableStateOf(false) }
    val alpha by androidx.compose.animation.core.animateFloatAsState(if (inUse || showing) 1f else if (overlay) 0f else 0.5f, label = "jump")
    val narrow = stops.all { it.short }
    // Words over the page: only as tall as they are, under the bar and the title's line, so they cover as little as they can.
    val words = overlay && !narrow
    Column(
        // Kept inside the TV's overscan margins (the callers keep it 36 dp from the side).
        modifier.fillMaxHeight().padding(top = if (words) 100.dp else 28.dp, bottom = 28.dp).then(if (words) Modifier.wrapContentHeight(Alignment.Top) else Modifier)
            .width(if (narrow) 22.dp else if (words) 92.dp else 104.dp)
            .onFocusChanged { inUse = it.hasFocus; onFocused(it.hasFocus) }.graphicsLayer { this.alpha = alpha }
            .then(if (overlay) Modifier.background(Color(if (words) 0xF50E1014 else 0xDB0E1014), RoundedCornerShape(if (narrow) 11.dp else 14.dp)) else Modifier),
        verticalArrangement = Arrangement.spacedBy(if (narrow || words) 1.dp else 6.dp),
    ) {
        val landing = current?.takeIf { c -> stops.any { it.key == c } } ?: stops.firstOrNull()?.key
        // A few short stops (ratings) get bigger type in the same width; a whole A–Z stays small to fit.
        val roomy = dev.raven.core.pages.JumpBar.roomy(stops)
        stops.forEach { stop ->
            val m = (if (narrow) Modifier.weight(1f).fillMaxWidth() else Modifier.fillMaxWidth().height(if (words) 34.dp else 40.dp))
                .then(if (stop.key == landing) Modifier.focusRequester(focus) else Modifier)
            LetterKey(stop, lit = stop.key == current, m, small = true, roomy = roomy) { onStop(stop.key) }
        }
    }
}

/** The jump bar above the titles: the same stops in a row. */
@Composable
internal fun JumpRow(stops: List<dev.raven.core.pages.JumpStop>, current: String?, focus: FocusRequester, onFocused: (Boolean) -> Unit, onStop: (String) -> Unit) {
    val landing = current?.takeIf { c -> stops.any { it.key == c } } ?: stops.firstOrNull()?.key
    Row(Modifier.onFocusChanged { onFocused(it.hasFocus) }, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        stops.forEach { stop ->
            val narrow = stop.short
            LetterKey(stop, lit = stop.key == current, Modifier.size(width = if (narrow) 28.dp else 104.dp, height = 34.dp).then(if (stop.key == landing) Modifier.focusRequester(focus) else Modifier)) { onStop(stop.key) }
        }
    }
}

@Composable
private fun LetterKey(stop: dev.raven.core.pages.JumpStop, lit: Boolean, modifier: Modifier, small: Boolean = false, roomy: Boolean = false, onClick: () -> Unit) {
    val spoken = stop.spoken.text()
    Surface(
        onClick = onClick, shape = ClickableSurfaceDefaults.shape(androidx.tv.material3.MaterialTheme.shapes.small),
        // No box round each stop until it's focused: a quiet strip; the chosen title's stop in the accent.
        colors = if (small) ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, contentColor = if (lit) MaterialTheme.colorScheme.primary else Color.White) else ClickableSurfaceDefaults.colors(),
        modifier = modifier.semantics { contentDescription = spoken },
    ) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            Text(stop.label.text(), style = when {
                small && roomy -> MaterialTheme.typography.titleMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                small -> MaterialTheme.typography.labelSmall.let { it.copy(fontSize = it.fontSize * 0.9f) }
                else -> MaterialTheme.typography.labelLarge
            }, maxLines = 1, softWrap = false)
        }
    }
}

/** The view, as ⏪ ⏩ change it: the one showing chosen. */
@Composable
private fun ViewDialog(current: BrowseView, onPick: (BrowseView) -> Unit, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    dev.raven.tv.ui.lists.TvDialog(onDismiss, width = 460) {
        Text(stringResource(R.string.browse_library_view), style = MaterialTheme.typography.headlineSmall)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ViewChoices(current, first, onPick)
        }
        TakeFocus(first)
    }
}

/** One of a few named choices ([choices]: label and a line saying what it does), the [current] one focused; the focused one's line shown under them. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PickDialog(title: String, choices: List<Pair<String, String>>, current: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    var focused by remember { mutableStateOf(current) }
    dev.raven.tv.ui.lists.TvDialog(onDismiss, width = 560) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            choices.forEachIndexed { i, (label, _) ->
                FilterChip(
                    selected = i == current, onClick = { onPick(i) },
                    modifier = (if (i == current) Modifier.focusRequester(first) else Modifier).onFocusChanged { if (it.isFocused) focused = i },
                ) { Text(label) }
            }
        }
        Text(choices.getOrNull(focused)?.second.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TakeFocus(first)
    }
}

/**
 * The tabs bar's two parts: [tabs] at their own width on the left and [buttons] at the right end
 * when both fit on one line, else the buttons on a line below, from the left. Neither is squeezed.
 */
@Composable
internal fun TabsAndButtons(modifier: Modifier, tabs: @Composable () -> Unit, buttons: @Composable () -> Unit) {
    // More tabs than fit: they slide sideways (a focused tab scrolls into sight) rather than wrap.
    val scroll = rememberScrollState()
    androidx.compose.ui.layout.Layout(content = { Box(Modifier.horizontalScroll(scroll)) { tabs() }; Box { buttons() } }, modifier = modifier) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val t = measurables[0].measure(loose)
        val b = measurables[1].measure(loose)
        val width = constraints.maxWidth
        if (t.width + b.width <= width) {
            val height = maxOf(t.height, b.height)
            layout(width, height) {
                t.place(0, (height - t.height) / 2)
                b.place(width - b.width, (height - b.height) / 2)
            }
        } else {
            layout(width, t.height + b.height) {
                t.place(0, 0)
                b.place(0, t.height)
            }
        }
    }
}

/** A small button at the end of the tabs bar (Sort, Filters and the like). */
@Composable
internal fun BarButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, accented: Boolean = false, glass: Boolean = false, onClick: () -> Unit) {
    // Accented (amber, as chosen chips are) while what it opens is in use: no count needed.
    val filtersOn = stringResource(R.string.browse_library_filters_on)
    if (accented) dev.raven.tv.ui.theme.Button(
        onClick = onClick, enabled = enabled,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
        colors = androidx.tv.material3.ButtonDefaults.colors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
        modifier = modifier.height(32.dp).semantics { stateDescription = filtersOn },
    ) { Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
    else OutlinedButton(
        onClick = onClick, enabled = enabled,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
        // Dark glass where the page is plain (Posters first), as buttons are elsewhere; else the theme's outline.
        colors = if (glass) androidx.tv.material3.OutlinedButtonDefaults.colors(containerColor = dev.raven.tv.ui.details.ButtonGlass, contentColor = Color.White) else androidx.tv.material3.OutlinedButtonDefaults.colors(),
        border = if (glass) dev.raven.tv.ui.theme.glassEdge() else dev.raven.tv.ui.theme.themedOutline(),
        modifier = modifier.height(32.dp),
    ) { Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
}

/**
 * The shade over the focused title's picture: light behind the details at the top (details and artwork), darker
 * under the posters, so their words and focus read over any picture.
 */
@Composable
internal fun GridShade(details: Boolean) {
    val dark = dev.raven.tv.ui.theme.scrim()
    val brush = if (details) androidx.compose.ui.graphics.Brush.verticalGradient(
        0f to dark.copy(alpha = 0.55f), 0.3f to dark.copy(alpha = 0.25f), 0.45f to dark.copy(alpha = 0.55f), 1f to dark.copy(alpha = 0.88f),
    ) else androidx.compose.ui.graphics.Brush.verticalGradient(0f to dark.copy(alpha = 0.6f), 1f to dark.copy(alpha = 0.85f))
    Box(Modifier.fillMaxSize().background(brush))
    if (details && !LocalDisplayPrefs.current.tvCaptionBox) Box(
        Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.horizontalGradient(0f to dark.copy(alpha = 0.45f), 0.55f to Color.Transparent)),
    )
}

/**
 * Back on a grid from a title's details page: focus to the title left ([lastFocused], kept with the
 * page), never the first in sight. Its row is scrolled into view first and more titles are loaded
 * when it's further down than the grid has loaded yet; [entry] is the requester the grid gives the
 * title last used when it's in sight. Asked until that title has focus (a few seconds at most).
 */
@Composable
internal fun GridReturn(
    grid: androidx.compose.foundation.lazy.grid.LazyGridState,
    leading: Int,
    lastFocused: Int,
    focusedIndex: () -> Int,
    count: () -> Int,
    loadMore: () -> Unit,
    entry: FocusRequester,
) {
    val cameBackTo = remember { lastFocused }
    LaunchedEffect(cameBackTo) {
        if (cameBackTo < 0) return@LaunchedEffect
        repeat(100) {
            kotlinx.coroutines.delay(50)
            if (focusedIndex() == cameBackTo) return@LaunchedEffect
            if (count() <= cameBackTo) { loadMore(); return@repeat }
            if (grid.layoutInfo.visibleItemsInfo.none { it.index == cameBackTo + leading }) runCatching { grid.scrollToItem(cameBackTo + leading) }
            runCatching { entry.requestFocus() }
        }
    }
}

/**
 * A grid of titles shown in whole rows only: it moves a row at a time, rows lined up under its top with
 * room for a focused card's growth, and it's as tall as the whole rows that fit, so no sliver of a row
 * shows above or below ([RowsInSight]). A row's height is the whole title, its words under the picture
 * included.
 *
 * How many across: [chosen] when the user picked a number; else, with [autoRows] (posters with the
 * page to themselves), as many as fit with the posters sized so exactly that many rows fill the height
 * ([RowsInSight.autoColumns]); else [fallback]. When most of one more row would fit, the cards are made a
 * little smaller so it does (never more than 15%), rather than leave that space empty
 * ([RowsInSight.fit]). The grid is narrowed (centred) to make cards smaller. [onColumns] hears the
 * count used, for the page's own keys; [content] lays out the grid with the row spacing, its size, its
 * side padding and the count.
 */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal fun androidx.compose.foundation.layout.ColumnScope.WholeRows(
    grid: androidx.compose.foundation.lazy.grid.LazyGridState,
    cardSpacing: Int,
    chosen: Int?,
    fallback: Int,
    /** The cards' picture shape (width over height); null when the cards aren't pictures (the list). */
    aspect: Float?,
    side: androidx.compose.ui.unit.Dp,
    autoRows: Int? = null,
    /** How much of the next row shows below the whole ones (none: the grid is only as tall as its whole rows). */
    peek: androidx.compose.ui.unit.Dp = 0.dp,
    choices: IntRange = 1..12,
    onColumns: (Int) -> Unit = {},
    content: @Composable (spacing: androidx.compose.ui.unit.Dp, gridSize: Modifier, side: androidx.compose.ui.unit.Dp, columns: Int, foot: androidx.compose.ui.unit.Dp, across: androidx.compose.ui.unit.Dp) -> Unit,
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val spacing = (cardSpacing + 4).dp
    val room = with(density) { spacing.toPx() }
    val across = with(density) { cardSpacing.dp.toPx() }
    val measured by remember(grid, room) {
        androidx.compose.runtime.derivedStateOf {
            val cards = grid.layoutInfo.visibleItemsInfo.filter { it.key != "bar" && it.key != "letters" && it.span == 1 }
            val tops = cards.map { it.offset.y }.distinct().sorted()
            val tallest = cards.maxByOrNull { it.size.height } ?: return@derivedStateOf null
            RowSize(tallest.size.height.toFloat(), if (tops.size > 1) (tops[1] - tops[0]).toFloat() else tallest.size.height + room) to tallest.size.width.toFloat()
        }
    }
    val spec = remember(room, peek) { RowsInSight(room, with(density) { peek.toPx() }) { measured?.first } }
    val heldWords = remember(aspect) { arrayOfNulls<Float>(1) }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val sidePx = with(density) { side.toPx() }
            val width = constraints.maxWidth - 2 * sidePx
            val height = constraints.maxHeight - with(density) { peek.toPx() }
            // What a card has besides its picture (its words under it), measured: the same at any card size.
            // Held steady against rounding to whole pixels, or a grid could go on resizing itself by one for ever.
            val words = measured?.let { (r, w) -> if (aspect == null) 0f else RowsInSight.steadyWords(heldWords[0], (r.height - w / aspect).coerceAtLeast(0f)).also { heldWords[0] = it } }
            val auto = if (chosen == null && autoRows != null && aspect != null && words != null) RowsInSight.autoColumns(width, height, autoRows, across, room, aspect, words, choices) else null
            val columns = chosen ?: auto?.first ?: fallback
            val inset = when {
                auto != null -> auto.second
                aspect != null && words != null && measured != null -> RowsInSight.fit(width, height, columns, across, room, aspect, words)
                else -> 0f
            }
            androidx.compose.runtime.SideEffect { onColumns(columns) }
            val whole = measured?.first?.let { r -> with(density) { RowsInSight.height(height, r, room).toDp() } }
            // With the next row showing, the grid runs to the page's foot, and the last row still ends where the last whole row does.
            val foot = if (peek > 0.dp && whole != null) with(density) { constraints.maxHeight.toDp() } - whole + spacing else 48.dp
            // Posters first: a little width left over goes between the posters, so they line up with the words above; more stays at the sides.
            val spread = if (peek > 0.dp && auto != null && columns > 1) (2 * inset / (columns - 1)).takeIf { it <= with(density) { 12.dp.toPx() } } else null
            content(spacing, Modifier.fillMaxWidth().then(if (whole != null && peek == 0.dp) Modifier.height(whole) else Modifier.fillMaxHeight()), side + with(density) { (if (spread != null) 0f else inset).toDp() }, columns, foot, cardSpacing.dp + with(density) { (spread ?: 0f).toDp() })
        }
    }
}

/** A grid row's height (the whole title, words included) and the distance from one row's top to the next's. */
internal data class RowSize(val height: Float, val pitch: Float)

/**
 * Brings a focused title into sight a whole row at a time: going up, its row comes to the top with
 * [room] above it (the row before it just out of sight); going down, far enough for its row and [room]
 * below, and on to where a row's top lines up under the top, so the top never shows a sliver. With the
 * grid [height] whole rows tall, the bottom never does either (posters first shows [peek] of the next row there on purpose). Before rows are measured: just into sight.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal class RowsInSight(private val room: Float, private val peek: Float = 0f, private val rows: () -> RowSize?) : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val r = rows()
        val height = maxOf(size, r?.height ?: 0f)
        if (r == null || r.pitch <= 0f || height + 2 * room > containerSize) return when {
            offset < 0f -> offset
            offset + size > containerSize -> offset + size - containerSize
            else -> 0f
        }
        return when {
            offset < room -> offset - room
            offset + height + room > containerSize -> {
                val need = offset + height + room - containerSize
                need + (offset - room - need).mod(r.pitch)
            }
            // With the next row showing ([peek]) a row fits before the rows line up: asked again on each frame
            // of the scroll, it carries on until they do.
            peek > 0f -> (offset - room).mod(r.pitch).takeIf { it > 0.25f && it <= peek + 1f } ?: 0f
            else -> 0f
        }
    }

    companion object {
        /**
         * Automatic columns: posters sized so exactly [rows] rows fill [available] (cards [aspect] wide over
         * high with [words] under them, [room] between rows and above and below), and as many across as fit
         * in [width] ([choices] at most and at least): the count, and how much narrower (px each side) the
         * grid is so they're exactly that size.
         */
        fun autoColumns(width: Float, available: Float, rows: Int, across: Float, room: Float, aspect: Float, words: Float, choices: IntRange): Pair<Int, Float>? {
            if (rows < 1 || width <= 0f || available <= 0f) return null
            val cardHeight = (available - 2 * room - (rows - 1) * room) / rows - words - 1f
            if (cardHeight <= 0f) return null
            val cardWidth = cardHeight * aspect
            val count = ((width + across) / (cardWidth + across)).toInt().coerceIn(choices.first, choices.last)
            val inset = ((width - count * cardWidth - (count - 1) * across) / 2).coerceAtLeast(0f)
            return count to inset
        }

        /**
         * How much narrower (px each side) a grid [width] wide, [columns] across, must be for one more
         * whole row to fit in [available] (cards [aspect] wide over high with [words] under them, rows
         * [room] apart and room above and below): 0 when the rows fit already or most of a row wouldn't.
         */
        fun fit(width: Float, available: Float, columns: Int, across: Float, room: Float, aspect: Float, words: Float): Float {
            if (columns < 1 || width <= 0f || available <= 0f) return 0f
            val cardWidth = (width - (columns - 1) * across) / columns
            val pitch = cardWidth / aspect + words + room
            val rows = (available - room) / pitch
            val whole = rows.toInt()
            if (rows - whole < 0.5f) return 0f
            val target = whole + 1
            val cardHeight = (available - 2 * room - (target - 1) * room) / target - words - 1f
            val narrower = cardHeight * aspect
            if (narrower <= 0f || narrower < cardWidth * 0.85f) return 0f
            return ((width - columns * narrower - (columns - 1) * across) / 2).coerceAtLeast(0f)
        }

        /**
         * The words' height to size cards by, from the one [held] and the one just measured ([now]). Cards
         * are measured in whole pixels, so the same words come out a pixel or two apart as cards change
         * size; following each reading changed the size again. Taller is always taken, shorter only when
         * it's more than rounding.
         */
        fun steadyWords(held: Float?, now: Float): Float = if (held == null || now > held || now < held - 4f) now else held

        /** As many whole rows as fit in [available], with [room] above and below. */
        fun height(available: Float, r: RowSize, room: Float): Float {
            val gap = r.pitch - r.height
            val count = ((available - 2 * room + gap) / r.pitch).toInt().coerceAtLeast(1)
            return minOf(available, room + count * r.pitch - gap + room)
        }
    }
}

/** A wide row for the list view: poster, title, facts and overview (as display settings allow). */
@Composable
internal fun ListCard(repository: MediaServer, item: MediaItem, modifier: Modifier, onClick: () -> Unit) {
    // Spoiler-safe: an episode not seen yet is "Episode 5", blurred, without its description.
    @Suppress("NAME_SHADOWING") val item = dev.raven.tv.ui.partners.spoilerSafe(item)
    val prefs = LocalDisplayPrefs.current
    // The page's card corners, see-through over the picture behind, framed when focused.
    val square = prefs.tvCardCorners == dev.raven.core.pages.CardCorners.SQUARE
    val shape = if (square) androidx.compose.ui.graphics.RectangleShape else androidx.tv.material3.MaterialTheme.shapes.medium
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), contentColor = Color.White, focusedContainerColor = Color(0x33FFFFFF), focusedContentColor = Color.White),
        border = ClickableSurfaceDefaults.border(focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(dev.raven.tv.ui.theme.LocalThemeTokens.current.focusWidth.dp, Color(dev.raven.tv.ui.theme.LocalThemeTokens.current.focus)), shape = shape)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = when (prefs.tvFocusStyle) { dev.raven.core.pages.FocusStyle.GROW -> 1.02f; dev.raven.core.pages.FocusStyle.THEME -> dev.raven.showviews.look.cardMark(dev.raven.tv.ui.theme.LocalThemeTokens.current).scale.coerceAtMost(1.02f); else -> 1f }),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.width(90.dp).aspectRatio(2f / 3f).clip(if (square) androidx.compose.ui.graphics.RectangleShape else androidx.tv.material3.MaterialTheme.shapes.small).background(Color.White.copy(alpha = 0.08f))) {
                repository.imageUrl(item, ImageKind.PRIMARY, 270)?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().spoilerBlur(item)) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                dev.raven.tv.ui.components.factsOf(item).takeIf { it.isNotEmpty() }?.let {
                    Text(it.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                dev.raven.tv.ui.partners.plotOf(item)?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                if (prefs.watchedMarks && item.user.played) Text(stringResource(R.string.browse_library_watched_mark), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FilterDialog(
    options: BrowseOptions, genres: List<String>, available: dev.raven.core.model.LibraryFilters, codecs: Boolean,
    onChange: ((BrowseOptions) -> BrowseOptions) -> Unit, onDismiss: () -> Unit,
    /** How many titles carry each tag, for the tag panel's most used first. */
    tagCounts: suspend () -> Map<String, Int> = { emptyMap() },
    /** How many titles the list holds as sorted and filtered now (-1 until known). */
    total: Int = -1,
) {
    val first = remember { FocusRequester() }
    var choosingTags by remember { mutableStateOf(false) }
    if (choosingTags) {
        TagPanel(available.tags, options.tags, tagCounts, onToggle = { t -> onChange { it.toggleTag(t) } }, onClear = { onChange { it.copy(tags = emptyList()) } }, onDismiss = { choosingTags = false })
        return
    }
    // Two columns: the parts on the left, each with what it's set to; the focused part's choices on the right.
    val sections = dev.raven.core.pages.FilterPanel.sections(options, genres, available, codecs)
    val active = dev.raven.core.pages.FilterPanel.active(options)
    var current by remember { mutableStateOf(dev.raven.core.pages.FilterPart.SORT) }
    val section = sections.firstOrNull { it.part == current } ?: sections.first()
    val partFocus = remember { mutableMapOf<dev.raven.core.pages.FilterPart, FocusRequester>() }
    fun focusOf(part: dev.raven.core.pages.FilterPart) = partFocus.getOrPut(part) { FocusRequester() }
    dev.raven.tv.ui.lists.TvPanel(onDismiss, width = 860) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // The panel's own controls together at the top: Clear filters beside Done.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.browse_library_sort_filter), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
                    if (total >= 0) Text(pluralStringResource(R.plurals.browse_library_titles, total, total), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (options.filterCount > 0) OutlinedButton(onClick = { onChange { it.clearFilters() } }) { Text(stringResource(R.string.browse_library_clear_filters)) }
                // ▼ from Done goes into the parts (the chips above them are ▲ from there).
                OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRequester(first).focusProperties { down = focusOf(current) }) { Text(stringResource(R.string.browse_library_done)) }
            }
            // The filters that are on, each taken off with OK.
            if (active.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                active.forEach { a ->
                    val words = a.label.text()
                    val remove = stringResource(R.string.browse_library_remove_filter, words)
                    FilterChip(true, { onChange(a.remove) }, modifier = Modifier.semantics { contentDescription = remove }) { Text("$words  ✕") }
                }
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                // At most fourteen parts: all composed, so focus always finds the one it left.
                Column(
                    Modifier.width(300.dp).fillMaxHeight().focusRestorer(focusOf(current)).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    sections.forEach { s ->
                        ListItem(
                            selected = s.part == current,
                            onClick = { current = s.part },
                            headlineContent = { Text(s.part.label.text()) },
                            supportingContent = { Text(s.value.text(), maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (s.narrows) dev.raven.tv.ui.theme.accentText() else Color.Unspecified) },
                            modifier = Modifier.focusRequester(focusOf(s.part)).onFocusChanged { if (it.isFocused) current = s.part },
                        )
                    }
                }
                // ▶ from a part lands on its chosen choice (else its first).
                val chosenFocus = remember(section.part) { FocusRequester() }
                val landing = section.choices.indexOfFirst { it.chosen }.coerceAtLeast(0)
                androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f).fillMaxHeight().focusRestorer(chosenFocus), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item(key = "heading-${section.part.name}") {
                        Column(Modifier.padding(start = 16.dp, bottom = 4.dp)) {
                            Text(section.part.label.text(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                            if (section.part.many) Text(stringResource(R.string.browse_library_any_of), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    items(section.choices.size, key = { "${section.part.name}-$it" }) { i ->
                        val c = section.choices[i]
                        ListItem(
                            selected = false,
                            onClick = { onChange(c.pick) },
                            leadingContent = { ChoiceMark(section.part.many, c.chosen) },
                            headlineContent = { Text(c.label.text()) },
                            modifier = Modifier.selectableChoice(c.chosen).then(if (i == landing) Modifier.focusRequester(chosenFocus) else Modifier),
                        )
                    }
                    // Tags can run to hundreds: the chosen ones here, the rest in a panel of their own.
                    if (section.part == dev.raven.core.pages.FilterPart.TAGS) item(key = "more-tags") {
                        ListItem(
                            selected = false,
                            onClick = { choosingTags = true },
                            headlineContent = { Text(if (options.tags.isEmpty()) stringResource(R.string.browse_library_choose_tags, available.tags.size) else stringResource(R.string.browse_library_more_tags)) },
                        )
                    }
                }
            }
            TakeFocus(first)
        }
    }
}

/** A choice's mark: a ring with a dot for one of several, a box with a tick for any of. */
@Composable
private fun ChoiceMark(many: Boolean, chosen: Boolean) {
    val accent = dev.raven.tv.ui.theme.accentText()
    val shape = if (many) androidx.compose.foundation.shape.RoundedCornerShape(5.dp) else androidx.compose.foundation.shape.CircleShape
    Box(
        Modifier.size(22.dp).clip(shape)
            .background(if (chosen && many) accent else Color.Transparent)
            .border(2.dp, if (chosen) accent else androidx.tv.material3.LocalContentColor.current.copy(alpha = 0.6f), shape),
        contentAlignment = Alignment.Center,
    ) {
        if (chosen && !many) Box(Modifier.size(10.dp).clip(androidx.compose.foundation.shape.CircleShape).background(accent))
        if (chosen && many) androidx.tv.material3.Icon(androidx.compose.material.icons.Icons.Filled.Check, null, tint = Color.Black, modifier = Modifier.size(16.dp))
    }
}

/** Read out as chosen or not, as a radio button or checkbox would be. */
private fun Modifier.selectableChoice(chosen: Boolean) = semantics { selected = chosen }

/**
 * Filter by tags: type to find one (names starting with what's typed first), or page through them
 * most used first (counted over the library's titles), the chosen ones leading. OK on a tag adds or
 * removes it; Done (or Back) goes back to the filters.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagPanel(all: List<String>, chosen: List<String>, counts: suspend () -> Map<String, Int>, onToggle: (String) -> Unit, onClear: () -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var page by remember { mutableStateOf(0) }
    val tagCounts by androidx.compose.runtime.produceState(emptyMap<String, Int>()) { value = runCatching { counts() }.getOrDefault(emptyMap()) }
    // Ranked once per opening (and when the counts arrive): choosing a tag doesn't reshuffle the page.
    val ranked = remember(all, tagCounts) { dev.raven.core.pages.TagChoices.rank(all, tagCounts, chosen) }
    val pages = dev.raven.core.pages.TagChoices.pages(ranked.size)
    val typed = query.isNotBlank()
    val shown = if (typed) dev.raven.core.pages.TagChoices.matches(all, query, tagCounts, limit = 24) else dev.raven.core.pages.TagChoices.page(ranked, page)
    val done = remember { FocusRequester() }
    val firstTag = remember { FocusRequester() }
    val box = remember { FocusRequester() }
    dev.raven.tv.ui.lists.TvPanel(onDismiss, width = 860) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (chosen.isEmpty()) stringResource(R.string.browse_library_tags) else stringResource(R.string.browse_library_tags_chosen, chosen.size), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                if (chosen.isNotEmpty()) OutlinedButton(onClick = onClear) { Text(stringResource(R.string.browse_library_clear_tags)) }
                // ▼ to the box below, not past it to the tag nearest underneath.
                OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRequester(done).focusProperties { down = box }) { Text(stringResource(R.string.browse_library_done)) }
            }
            // ▼ from the box: the first tag (the best match, or the most used), not whichever is nearest.
            Box(Modifier.onPreviewKeyEvent { e ->
                if (e.key == Key.DirectionDown && shown.isNotEmpty()) {
                    if (e.type == KeyEventType.KeyDown) runCatching { firstTag.requestFocus() }
                    true
                } else false
            }) {
                dev.raven.tv.ui.components.TvTextField(query, { query = it; page = 0 }, placeholder = stringResource(R.string.browse_library_find_tag), modifier = Modifier.focusRequester(box).width(380.dp))
            }
            Text(
                when {
                    typed && shown.isEmpty() -> stringResource(R.string.browse_library_no_tag_match, query.trim())
                    typed -> stringResource(R.string.browse_library_tag_matching, query.trim())
                    tagCounts.isEmpty() -> stringResource(R.string.browse_library_all_tags, all.size)
                    else -> stringResource(R.string.browse_library_tags_page, page + 1, pages)
                },
                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                shown.forEachIndexed { i, t ->
                    val n = tagCounts[t]
                    FilterChip(t in chosen, { onToggle(t) }, modifier = if (i == 0) Modifier.focusRequester(firstTag) else Modifier) {
                        Text(if (n != null) "$t  ·  $n" else t)
                    }
                }
            }
            if (!typed && pages > 1) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(enabled = page > 0, onClick = { page-- }) { Text(stringResource(R.string.browse_library_previous)) }
                Text("${page + 1} / $pages", color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(enabled = page < pages - 1, onClick = { page++ }) { Text(stringResource(R.string.browse_library_next)) }
            }
        }
    }
    TakeFocus(done)
    // A new page: focus on its first tag (the buttons that turned it stay where they are otherwise).
    var turned by remember { mutableStateOf(false) }
    LaunchedEffect(page) { if (turned) runCatching { firstTag.requestFocus() } else turned = true }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
    }
}


/** A music library's artists, a page at a time. */
@Composable
fun ArtistsGrid(repository: MediaServer, library: MediaItem, header: @Composable () -> Unit, onOpen: (MediaItem) -> Unit) {
    val vm = viewModel(key = "artists-${library.id}") { dev.raven.android.viewmodel.PagedViewModel { start, limit -> repository.albumArtists(library.id, start, limit) } }
    val state by vm.state.collectAsStateWithLifecycle()
    val grid = rememberLazyGridState()
    LaunchedEffect(grid) { snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { if (it >= state.items.size - 30) vm.loadMore() } }
    LazyVerticalGrid(
        columns = GridCells.Fixed(6),
        state = grid,
        contentPadding = PaddingValues(start = PagePadding, end = PagePadding, bottom = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "header", span = { GridItemSpan(maxLineSpan) }) { header() }
        if (state.total < 0) item(span = { GridItemSpan(maxLineSpan) }) { Text(state.error ?: stringResource(R.string.browse_library_loading)) }
        items(state.items, key = { it.id }) { artist ->
            MediaCard(item = artist, imageUrl = repository.imageUrl(artist, ImageKind.PRIMARY, 360), width = null, aspectRatio = 1f, title = artist.name, onClick = { onOpen(artist) })
        }
    }
}

/** How many of a library's titles are kept on the device for the menu's preview row. */
internal const val LIST_PREVIEW_KEPT = 48

/** Where a random handful of a library's whole list is kept on the device (the menu's preview row reads it). */
fun libraryListPreviewKey(libraryId: String): String = "library-list/$libraryId"
